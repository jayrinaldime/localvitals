package com.watchcompanion.app.data.sync

import androidx.room.withTransaction
import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.core.DefaultCoroutineDispatchers
import com.watchcompanion.app.core.SystemClock
import com.watchcompanion.app.data.diet.MealPhotoStorage
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.SyncCursorEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.WatchApiService
import com.watchcompanion.app.data.remote.dto.AssignDeviceRequestDto
import com.watchcompanion.app.data.remote.dto.MobileAssignedWatchDto
import com.watchcompanion.app.data.remote.dto.MobileProfileSnapshotDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto
import com.watchcompanion.app.data.remote.dto.MobileTelemetryPushDto
import com.watchcompanion.app.data.remote.dto.ScaleInfoDto
import com.watchcompanion.app.data.remote.dto.ScaleSyncNowResponseDto
import com.watchcompanion.app.data.remote.dto.UserCreateRequestDto
import com.watchcompanion.app.notifications.BatteryAlertNotifier
import com.watchcompanion.app.notifications.NoOpBatteryAlertNotifier
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

enum class SyncStep {
    DAILY_SUMMARIES_AND_ENERGY,
    DAILY_NOTES_AND_BODY,
    INTRADAY_VITALS_AND_SLEEP
}

sealed interface SyncProgress {
    data object Idle : SyncProgress

    data object Pushing : SyncProgress

    data class Pulling(
        val progressPercent: Int,
        val completedSteps: Set<SyncStep> = emptySet(),
        val pagesPulled: Int = 0
    ) : SyncProgress

    data class Synced(val syncedAtUtc: Long, val isLan: Boolean) : SyncProgress

    data class Error(val message: String, val isAuthError: Boolean = false) : SyncProgress
}

sealed interface SyncOutcome {
    data class Success(val syncedAtUtc: Long, val isLan: Boolean, val pagesPulled: Int) : SyncOutcome

    data class Offline(val reason: String) : SyncOutcome

    data class AuthError(val httpCode: Int, val message: String) : SyncOutcome

    data object Skipped : SyncOutcome

    data class Failed(val message: String) : SyncOutcome
}

data class SyncCoordinatorDependencies(
    val database: WatchDatabase,
    val preferencesRepository: PreferencesRepository,
    val endpointResolver: ServerEndpointResolver,
    val apiClientFactory: WatchApiClientFactory,
    val avatarStorage: AvatarStorage,
    val mealPhotoStorage: MealPhotoStorage? = null,
    val retentionPruner: RetentionPruner,
    val bleHandoffController: BleHandoffController,
    val applicationScope: CoroutineScope,
    val clock: Clock = SystemClock(),
    val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers(),
    val deviceLabelProvider: () -> String = { "Android" },
    val appVersionProvider: () -> String = { BuildConfig.VERSION_NAME },
    val batteryAlertNotifier: BatteryAlertNotifier = NoOpBatteryAlertNotifier,
    val secureTokenStore: SecureTokenStore? = null
)

/**
 * Foreground-triggered bidirectional sync coordinator (`AD-005`).
 * Guarded by a single [Mutex] so overlapping resume/pull-to-refresh/post-save triggers coalesce safely.
 */
class SyncCoordinator(private val deps: SyncCoordinatorDependencies) {
    private val database get() = deps.database
    private val preferencesRepository get() = deps.preferencesRepository
    private val endpointResolver get() = deps.endpointResolver
    private val apiClientFactory get() = deps.apiClientFactory
    private val avatarStorage get() = deps.avatarStorage
    private val retentionPruner get() = deps.retentionPruner
    private val bleHandoffController get() = deps.bleHandoffController
    private val applicationScope get() = deps.applicationScope
    private val clock get() = deps.clock
    private val dispatchers get() = deps.dispatchers
    private val deviceLabelProvider get() = deps.deviceLabelProvider
    private val appVersionProvider get() = deps.appVersionProvider

    private val syncMutex = Mutex()

    private val _syncProgress = MutableStateFlow<SyncProgress>(SyncProgress.Idle)
    val syncProgress: StateFlow<SyncProgress> = _syncProgress.asStateFlow()

    fun triggerForegroundSync(forceFullBackfill: Boolean = false) {
        if (syncMutex.isLocked) return
        applicationScope.launch(dispatchers.io) {
            syncNow(forceFullBackfill = forceFullBackfill)
        }
    }

    suspend fun onRetentionDaysChanged(oldDays: Int, newDays: Int) {
        preferencesRepository.setRetentionDays(newDays)
        val activeUserId = preferencesRepository.preferencesFlow.first().activeUserId
        if (newDays < oldDays) {
            retentionPruner.prune(newDays)
        } else if (newDays > oldDays && activeUserId != null && activeUserId > 0L) {
            database.profileDao().resetSyncCursor(activeUserId)
            triggerForegroundSync(forceFullBackfill = true)
        }
    }

    suspend fun syncNow(forceFullBackfill: Boolean = false): SyncOutcome = withContext(dispatchers.io) {
        if (!syncMutex.tryLock()) {
            return@withContext SyncOutcome.Skipped
        }
        try {
            executeSyncLocked(forceFullBackfill)
        } catch (exc: HttpException) {
            val isAuth = exc.code() == ServerEndpointResolver.HTTP_UNAUTHORIZED ||
                exc.code() == ServerEndpointResolver.HTTP_FORBIDDEN
            val message = if (isAuth) {
                "Authentication failed (HTTP ${exc.code()})."
            } else {
                "Server error (HTTP ${exc.code()})."
            }
            _syncProgress.value = SyncProgress.Error(message, isAuthError = isAuth)
            if (isAuth) SyncOutcome.AuthError(exc.code(), message) else SyncOutcome.Failed(message)
        } catch (exc: IOException) {
            val message = exc.message ?: "Network unreachable."
            _syncProgress.value = SyncProgress.Error(message)
            SyncOutcome.Offline(message)
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun executeSyncLocked(forceFullBackfill: Boolean): SyncOutcome {
        val prefs = preferencesRepository.preferencesFlow.first()
        val activeUserId = prefs.activeUserId
        if (activeUserId == null || activeUserId == OFFLINE_USER_ID) {
            bleHandoffController.evaluateHandoff()
            _syncProgress.value = SyncProgress.Idle
            return SyncOutcome.Skipped
        }

        val reachability = endpointResolver.resolveEndpoint()
        bleHandoffController.evaluateHandoff()
        val resolved = resolveSyncEndpoint(reachability) ?: return mapUnreachableOutcome(reachability)

        val service = apiClientFactory.createService(resolved.first)
        val clientId = preferencesRepository.getOrCreateClientId()
        val userSlug = prefs.activeUserSlug
            ?: database.profileDao().getProfile(activeUserId)?.slug
            ?: activeUserId.toString()

        _syncProgress.value = SyncProgress.Pushing
        pushPendingProfileAndAssignments(service, activeUserId)
        HelioAuthKeySyncHelper.reconcile(service, database, deps.secureTokenStore, activeUserId)
        pushPendingMutationsAndTelemetry(service, activeUserId, userSlug, clientId)
        DietSyncHandler.uploadPendingMealPhotoImages(
            service = service,
            database = database,
            mealPhotoStorage = deps.mealPhotoStorage,
            userId = activeUserId,
            userSlug = userSlug
        )

        val (lastPull, pagesPulled) = pullPaginatedAndMerge(
            service = service,
            userId = activeUserId,
            userSlug = userSlug,
            clientId = clientId,
            retentionDays = prefs.retentionDays,
            forceFullBackfill = forceFullBackfill
        )
        DietSyncHandler.downloadMissingMealPhotoImages(
            service = service,
            database = database,
            mealPhotoStorage = deps.mealPhotoStorage,
            userId = activeUserId,
            userSlug = userSlug
        )

        AvatarSyncHelper.reconcileProfileAvatar(
            service = service,
            database = database,
            avatarStorage = avatarStorage,
            userId = activeUserId,
            serverAvatarUpdatedUtc = lastPull.profile.avatarUpdatedUtc
        )
        ProfileDirectorySync.refreshProfileDirectory(service, database.profileDao(), clock)
        retentionPruner.prune(prefs.retentionDays)

        _syncProgress.value = SyncProgress.Synced(syncedAtUtc = lastPull.serverUtc, isLan = resolved.second)
        return SyncOutcome.Success(
            syncedAtUtc = lastPull.serverUtc,
            isLan = resolved.second,
            pagesPulled = pagesPulled
        )
    }

    private fun resolveSyncEndpoint(reachability: ReachabilityResult): Pair<String, Boolean>? = when (reachability) {
        is ReachabilityResult.LocalLan -> reachability.baseUrl to true
        is ReachabilityResult.RemoteVpn -> reachability.baseUrl to false
        else -> null
    }

    private fun mapUnreachableOutcome(reachability: ReachabilityResult): SyncOutcome = when (reachability) {
        is ReachabilityResult.AuthFailed -> {
            val msg = "Authentication failed (HTTP ${reachability.httpCode})."
            _syncProgress.value = SyncProgress.Error(msg, isAuthError = true)
            SyncOutcome.AuthError(reachability.httpCode, msg)
        }
        is ReachabilityResult.Unreachable -> {
            val msg = reachability.localError ?: reachability.remoteError ?: "Server unreachable."
            _syncProgress.value = SyncProgress.Error(msg)
            SyncOutcome.Offline(msg)
        }
        else -> {
            _syncProgress.value = SyncProgress.Idle
            SyncOutcome.Skipped
        }
    }

    private suspend fun pushPendingProfileAndAssignments(service: WatchApiService, userId: Long) {
        val profileDao = database.profileDao()
        val profile = profileDao.getProfile(userId)
        if (profile != null && profile.profileSyncState == SyncState.PENDING_PUSH) {
            service.updateUser(
                userId = userId,
                request = ProfileDirectorySync.buildUserUpdatePayload(profile)
            )
            profileDao.markProfileSynced(userId)
        }

        val pendingAssignments = profileDao.getPendingAssignments(userId)
        for (assignment in pendingAssignments) {
            val device = profileDao.getDevice(assignment.deviceMac)
            service.assignDevice(
                userId = userId,
                request = AssignDeviceRequestDto(
                    deviceMac = assignment.deviceMac,
                    deviceName = device?.name,
                    osAddress = device?.osBleAddress,
                    label = assignment.label,
                    priority = assignment.priority
                )
            )
            profileDao.markAssignmentSynced(userId, assignment.deviceMac)
        }
    }

    private suspend fun pushPendingMutationsAndTelemetry(
        service: WatchApiService,
        userId: Long,
        userSlug: String,
        clientId: String
    ) {
        val assignedMacs = database.bleSyncQueryDao().getActiveAssignments(userId).map { it.deviceMac }.toSet()
        val pendingNotes = database.dailyNoteDao().getPendingPush(userId)
        val pendingWeights = database.bodyLogDao().getPendingWeightPush(userId)
        val pendingHeights = database.bodyLogDao().getPendingHeightPush(userId)
        val pendingDesired = database.deviceConfigDao().getPendingDesiredPush()
            .filter { it.deviceMac in assignedMacs }
        val dietBatch = DietSyncHandler.collectPending(database, userId)
        val workoutBatch = WorkoutSyncHandler.collectPending(database, userId)
        val tapeBatch = BodyMeasurementSyncHandler.collectPending(database, userId)
        val telemetryByMac = collectPendingTelemetryByMac(userId, assignedMacs)

        val hasEditable = pendingNotes.isNotEmpty() ||
            pendingWeights.isNotEmpty() ||
            pendingHeights.isNotEmpty() ||
            pendingDesired.isNotEmpty() ||
            dietBatch.isNotEmpty ||
            workoutBatch.isNotEmpty ||
            tapeBatch.isNotEmpty

        if (!hasEditable && telemetryByMac.isEmpty()) {
            return
        }

        val macBatches: List<MobileTelemetryPushDto?> = if (telemetryByMac.isEmpty()) {
            listOf(null)
        } else {
            telemetryByMac.values.toList()
        }

        macBatches.forEachIndexed { index, telemetryBatch ->
            val includeEditable = index == 0
            val request = DietSyncHandler.buildMobilePushRequest(
                clientId = clientId,
                deviceLabel = deviceLabelProvider(),
                appVersion = appVersionProvider(),
                includeEditable = includeEditable,
                notes = pendingNotes,
                weights = pendingWeights,
                heights = pendingHeights,
                desired = pendingDesired,
                dietBatch = dietBatch,
                workoutBatch = workoutBatch,
                tapeBatch = tapeBatch,
                telemetryBatch = telemetryBatch
            )
            service.mobilePush(userSlug = userSlug, request = request)

            if (includeEditable) {
                markEditableSynced(userId, pendingNotes, pendingWeights, pendingHeights, pendingDesired)
                DietSyncHandler.markSynced(database, userId, dietBatch)
                WorkoutSyncHandler.markSynced(database, userId, workoutBatch)
                BodyMeasurementSyncHandler.markSynced(database, userId, tapeBatch)
            }
            if (telemetryBatch != null) {
                database.telemetrySyncDao().markAllTelemetrySynced(userId, telemetryBatch.sourceDeviceMac)
                val configKeys = telemetryBatch.deviceConfigs.map { it.configKey }
                if (configKeys.isNotEmpty()) {
                    database.deviceConfigDao().markActualSynced(telemetryBatch.sourceDeviceMac, configKeys)
                }
            }
        }
    }

    private suspend fun markEditableSynced(
        userId: Long,
        notes: List<com.watchcompanion.app.data.local.entity.DailyNoteEntity>,
        weights: List<com.watchcompanion.app.data.local.entity.BodyWeightEntity>,
        heights: List<com.watchcompanion.app.data.local.entity.BodyHeightEntity>,
        desired: List<com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity>
    ) {
        if (notes.isNotEmpty()) {
            database.dailyNoteDao().markSynced(userId, notes.map { it.localDate })
        }
        if (weights.isNotEmpty()) {
            database.bodyLogDao().markWeightsSynced(userId, weights.map { it.clientUuid })
        }
        if (heights.isNotEmpty()) {
            database.bodyLogDao().markHeightsSynced(userId, heights.map { it.clientUuid })
        }
        desired.groupBy { it.deviceMac }.forEach { (mac, items) ->
            database.deviceConfigDao().markDesiredSynced(mac, items.map { it.configKey })
        }
    }

    private suspend fun collectPendingTelemetryByMac(
        userId: Long,
        assignedMacs: Set<String>
    ): Map<String, MobileTelemetryPushDto> {
        val telemetryDao = database.telemetryDao()
        val syncDao = database.telemetrySyncDao()
        val hrByMac = telemetryDao.getPendingHeartRate(userId).groupBy { it.sourceDeviceMac }
        val actByMac = telemetryDao.getPendingActivity15m(userId).groupBy { it.sourceDeviceMac }
        val summaryByMac = telemetryDao.getPendingDailyActivitySummaries(userId).groupBy { it.sourceDeviceMac }
        val spo2ByMac = telemetryDao.getPendingSpo2Hourly(userId).groupBy { it.sourceDeviceMac }
        val stressByMac = telemetryDao.getPendingStress30m(userId).groupBy { it.sourceDeviceMac }
        val hrvByMac = telemetryDao.getPendingHrv30m(userId).groupBy { it.sourceDeviceMac }
        val sleepByMac = syncDao.getPendingSleepSessions(userId).groupBy { it.sourceDeviceMac }
        val pointsByMac = syncDao.getPendingPointMeasurements(userId).groupBy { it.sourceDeviceMac }
        val batteryByMac = syncDao.getPendingBatteryReadings()
            .filter { it.deviceMac in assignedMacs }
            .groupBy { it.deviceMac }
        val configsByMac = database.deviceConfigDao().getAllPendingActualPush()
            .filter { it.deviceMac in assignedMacs }
            .groupBy { it.deviceMac }

        val allMacs = buildSet {
            addAll(hrByMac.keys)
            addAll(actByMac.keys)
            addAll(summaryByMac.keys)
            addAll(spo2ByMac.keys)
            addAll(stressByMac.keys)
            addAll(hrvByMac.keys)
            addAll(sleepByMac.keys)
            addAll(pointsByMac.keys)
            addAll(batteryByMac.keys)
            addAll(configsByMac.keys)
        }

        return allMacs.associateWith { mac ->
            val sleepDtos = sleepByMac[mac].orEmpty().map { session ->
                session.toPushDto(syncDao.getSegmentsForSession(session.sessionKey))
            }
            MobileTelemetryPushDto(
                sourceDeviceMac = mac,
                heartRate5m = hrByMac[mac].orEmpty().map { it.toPushDto() },
                activity15m = actByMac[mac].orEmpty().map { it.toPushDto() },
                dailyActivitySummary = summaryByMac[mac].orEmpty().map { it.toPushDto() },
                spo2Hourly = spo2ByMac[mac].orEmpty().map { it.toPushDto() },
                stress30m = stressByMac[mac].orEmpty().map { it.toPushDto() },
                hrv30m = hrvByMac[mac].orEmpty().map { it.toPushDto() },
                sleepSessions = sleepDtos,
                pointMeasurements = pointsByMac[mac].orEmpty().map { it.toPushDto() },
                batteryReadings = batteryByMac[mac].orEmpty().map { it.toPushDto() },
                deviceConfigs = configsByMac[mac].orEmpty().map { it.toPushDto() }
            )
        }
    }

    private suspend fun pullPaginatedAndMerge(
        service: WatchApiService,
        userId: Long,
        userSlug: String,
        clientId: String,
        retentionDays: Int,
        forceFullBackfill: Boolean
    ): Pair<MobileSyncPullResponseDto, Int> {
        val existingCursor = database.profileDao().getSyncCursor(userId)
        val sinceUtc = if (forceFullBackfill) 0L else existingCursor?.sinceUtc ?: 0L
        val estimatedPages = ((retentionDays + PULL_PAGE_DAYS - 1) / PULL_PAGE_DAYS).coerceAtLeast(1)

        var cursor: String? = null
        var pagesPulled = 0
        var latestResponse: MobileSyncPullResponseDto? = null

        _syncProgress.value = SyncProgress.Pulling(progressPercent = 10)

        do {
            val page = service.mobilePull(
                userSlug = userSlug,
                sinceUtc = sinceUtc,
                retentionDays = retentionDays,
                includeIntraday = true,
                cursor = cursor,
                pageDays = PULL_PAGE_DAYS,
                clientId = clientId,
                deviceLabel = deviceLabelProvider(),
                appVersion = appVersionProvider()
            )
            pagesPulled++
            mergePullPageIntoRoom(userId, page)
            latestResponse = page
            cursor = if (page.hasMore) page.nextCursor else null

            val completedSteps = buildSet {
                add(SyncStep.DAILY_SUMMARIES_AND_ENERGY)
                if (pagesPulled >= 1) add(SyncStep.DAILY_NOTES_AND_BODY)
                if (!page.hasMore) add(SyncStep.INTRADAY_VITALS_AND_SLEEP)
            }
            val pct = if (page.hasMore) {
                ((pagesPulled * 85) / estimatedPages).coerceIn(20, 90)
            } else {
                100
            }
            _syncProgress.value = SyncProgress.Pulling(
                progressPercent = pct,
                completedSteps = completedSteps,
                pagesPulled = pagesPulled
            )
        } while (cursor != null && pagesPulled < MAX_PULL_PAGES)

        val finalPage = requireNotNull(latestResponse)
        database.profileDao().upsertSyncCursor(
            SyncCursorEntity(
                userId = userId,
                sinceUtc = finalPage.serverUtc,
                lastServerSyncUtc = finalPage.serverUtc,
                lastSyncVersion = finalPage.syncVersion,
                lastPullCursor = null
            )
        )
        return finalPage to pagesPulled
    }

    private suspend fun mergePullPageIntoRoom(userId: Long, page: MobileSyncPullResponseDto) {
        database.withTransaction {
            upsertProfileSnapshot(page.profile, page.serverUtc)
            upsertAssignedWatches(page.profile.userId, page.profile.assignedWatches)
            mergeUserEditablePage(userId, page)
            mergeTelemetryPage(userId, page)
        }
    }

    private suspend fun mergeUserEditablePage(userId: Long, page: MobileSyncPullResponseDto) {
        val noteDao = database.dailyNoteDao()
        if (page.dailyNotes.isNotEmpty()) {
            noteDao.upsertAll(
                page.dailyNotes.map { incoming ->
                    ConflictMerger.mergeDailyNote(
                        local = noteDao.getNoteIncludingDeleted(userId, incoming.localDate),
                        incoming = incoming,
                        userId = userId
                    )
                }
            )
        }
        val bodyDao = database.bodyLogDao()
        if (page.bodyWeightLogs.isNotEmpty()) {
            bodyDao.upsertWeights(
                page.bodyWeightLogs.map { incoming ->
                    ConflictMerger.mergeBodyWeight(
                        local = bodyDao.getWeightIncludingDeleted(userId, incoming.clientUuid),
                        incoming = incoming,
                        userId = userId
                    )
                }
            )
        }
        if (page.bodyHeightLogs.isNotEmpty()) {
            bodyDao.upsertHeights(
                page.bodyHeightLogs.map { incoming ->
                    ConflictMerger.mergeBodyHeight(
                        local = bodyDao.getHeightIncludingDeleted(userId, incoming.clientUuid),
                        incoming = incoming,
                        userId = userId
                    )
                }
            )
        }
        val configDao = database.deviceConfigDao()
        if (page.desiredDeviceConfigs.isNotEmpty()) {
            configDao.upsertDesiredConfigs(
                page.desiredDeviceConfigs.map { incoming ->
                    ConflictMerger.mergeDesiredConfig(
                        local = configDao.getDesiredConfigIncludingDeleted(incoming.deviceMac, incoming.configKey),
                        incoming = incoming
                    )
                }
            )
        }
        if (page.deviceConfigs.isNotEmpty()) {
            configDao.upsertActualConfigs(page.deviceConfigs.map { it.toSyncedEntity() })
        }
        DietSyncHandler.mergePulledPage(database, userId, page, deps.mealPhotoStorage)
        WorkoutSyncHandler.mergePulledPage(database, userId, page)
        BodyMeasurementSyncHandler.mergePulledPage(database, userId, page)
        HelioSyncHandler.mergePull(database, userId, page)
    }

    private suspend fun mergeTelemetryPage(userId: Long, page: MobileSyncPullResponseDto) {
        val dashboardDao = database.dashboardDao()
        if (page.dailyRollups.isNotEmpty()) {
            dashboardDao.upsertDailyRollups(page.dailyRollups.map { it.toEntity(userId) })
        }
        if (page.energyScores5m.isNotEmpty()) {
            dashboardDao.upsertEnergyScores(page.energyScores5m.map { it.toEntity(userId) })
        }
        val telemetryDao = database.telemetryDao()
        if (page.heartRate5m.isNotEmpty()) {
            telemetryDao.upsertHeartRate(page.heartRate5m.map { it.toEntity(userId) })
        }
        if (page.activity15m.isNotEmpty()) {
            telemetryDao.upsertActivity15m(page.activity15m.map { it.toEntity(userId) })
        }
        if (page.spo2Hourly.isNotEmpty()) {
            telemetryDao.upsertSpo2Hourly(page.spo2Hourly.map { it.toEntity(userId) })
        }
        if (page.stress30m.isNotEmpty()) {
            telemetryDao.upsertStress30m(page.stress30m.map { it.toEntity(userId) })
        }
        if (page.hrv30m.isNotEmpty()) {
            telemetryDao.upsertHrv30m(page.hrv30m.map { it.toEntity(userId) })
        }
        for (sleepDto in page.sleepSessions) {
            val (session, segments) = sleepDto.toEntities(userId)
            telemetryDao.upsertSleepSessionWithSegments(session, segments)
        }
        if (page.batteryReadings.isNotEmpty()) {
            val entities = page.batteryReadings.map { it.toEntity() }
            telemetryDao.upsertBatteryReadings(entities)
            val latest = entities.maxByOrNull { it.recordedTsUtc }
            if (latest != null) {
                deps.batteryAlertNotifier.onBatteryReading(latest.levelPct, latest.isCharging)
            }
        }
    }

    private suspend fun upsertProfileSnapshot(snapshot: MobileProfileSnapshotDto, serverUtc: Long) {
        val profileDao = database.profileDao()
        val existing = profileDao.getProfile(snapshot.userId)
        if (existing != null && existing.profileSyncState == SyncState.PENDING_PUSH) {
            return
        }
        profileDao.upsertProfile(
            UserProfileEntity(
                userId = snapshot.userId,
                slug = snapshot.slug,
                displayName = snapshot.displayName,
                timezone = snapshot.timezone,
                unitSystem = snapshot.unitSystem,
                weightUnit = snapshot.weightUnit ?: existing?.weightUnit,
                heightUnit = snapshot.heightUnit ?: existing?.heightUnit,
                tapeUnit = snapshot.tapeUnit ?: existing?.tapeUnit,
                mergeStrategy = existing?.mergeStrategy ?: "max",
                birthYear = snapshot.birthYear ?: ProfileDirectorySync.parseBirthYearFromDate(snapshot.birthDate),
                birthDate = snapshot.birthDate,
                sex = snapshot.sex,
                heightCm = snapshot.heightCm,
                localAvatarPath = existing?.localAvatarPath,
                avatarUpdatedUtc = existing?.avatarUpdatedUtc,
                avatarSyncState = existing?.avatarSyncState ?: AvatarSyncState.SYNCED,
                isDefault = existing?.isDefault ?: false,
                createdUtc = existing?.createdUtc ?: serverUtc,
                updatedUtc = maxOf(existing?.updatedUtc ?: 0L, serverUtc),
                profileSyncState = existing?.profileSyncState ?: SyncState.SYNCED
            )
        )
    }

    private suspend fun upsertAssignedWatches(userId: Long, watches: List<MobileAssignedWatchDto>) {
        val profileDao = database.profileDao()
        val now = clock.nowEpochSeconds()
        database.bleSyncQueryDao().deactivateStaleSyncedAssignments(
            userId = userId,
            activeMacs = watches.map { it.deviceMac }.ifEmpty { listOf("") },
            unassignedAtUtc = now
        )
        for (watch in watches) {
            val existing = profileDao.getDevice(watch.deviceMac)
            profileDao.upsertDevice(
                DeviceEntity(
                    deviceMac = watch.deviceMac,
                    name = watch.name ?: existing?.name,
                    osBleAddress = existing?.osBleAddress,
                    firmwareRev = watch.firmwareRev ?: existing?.firmwareRev,
                    hardwareRev = watch.hardwareRev ?: existing?.hardwareRev,
                    capPrimaryHex = existing?.capPrimaryHex,
                    capExtendedHex = existing?.capExtendedHex,
                    capabilitiesJson = existing?.capabilitiesJson,
                    isArchived = false,
                    firstSeenUtc = existing?.firstSeenUtc ?: now,
                    lastSeenUtc = maxOf(existing?.lastSeenUtc ?: 0L, watch.lastSyncUtc ?: now),
                    lastServerWatchSyncUtc = watch.lastSyncUtc ?: existing?.lastServerWatchSyncUtc,
                    driverId = watch.driverId ?: existing?.driverId,
                    configSchemaJson = watch.configSchemaJson ?: existing?.configSchemaJson,
                    syncIntervalMinutes = watch.syncIntervalMinutes ?: existing?.syncIntervalMinutes
                )
            )
            profileDao.upsertDeviceAssignment(
                DeviceAssignmentEntity(
                    userId = userId,
                    deviceMac = watch.deviceMac,
                    label = watch.label,
                    priority = watch.priority,
                    assignedAtUtc = now,
                    isActive = true,
                    syncState = SyncState.SYNCED
                )
            )
        }
    }

    /**
     * Fetches the full server profile directory (`GET /api/v1/users`) and caches it in Room,
     * preserving any local `PENDING_PUSH` profile edits and avatar state.
     */
    suspend fun refreshProfilesFromServer(): Result<List<UserProfileEntity>> = withContext(dispatchers.io) {
        val resolved = resolveReachableBaseUrl().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val service = apiClientFactory.createService(resolved)
            ProfileDirectorySync.refreshProfileDirectory(service, database.profileDao(), clock)
        }
    }

    /**
     * Creates a new profile on the configured server (`POST /api/v1/users`) and caches it in Room.
     */
    suspend fun createProfileOnServer(
        displayName: String,
        unitSystem: String,
        timezone: String,
        birthYear: Int? = null,
        sex: String? = null,
        birthDate: String? = null,
        weightUnit: String? = null,
        heightUnit: String? = null,
        tapeUnit: String? = null
    ): Result<UserProfileEntity> = withContext(dispatchers.io) {
        val resolved = resolveReachableBaseUrl().getOrElse { return@withContext Result.failure(it) }
        val resolvedBirthYear = ProfileDirectorySync.parseBirthYearFromDate(birthDate) ?: birthYear
        runCatching {
            ProfileDirectorySync.createProfile(
                service = apiClientFactory.createService(resolved),
                profileDao = database.profileDao(),
                clock = clock,
                request = UserCreateRequestDto(
                    displayName = displayName.trim(),
                    timezone = timezone.trim().ifEmpty { "UTC" },
                    unitSystem = unitSystem,
                    weightUnit = weightUnit,
                    heightUnit = heightUnit,
                    tapeUnit = tapeUnit,
                    birthYear = resolvedBirthYear,
                    birthDate = birthDate,
                    sex = sex
                )
            )
        }
    }

    suspend fun fetchScales(): Result<List<ScaleInfoDto>> = withContext(dispatchers.io) {
        val resolved = resolveReachableBaseUrl().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            apiClientFactory.createService(resolved).getScales().scales
        }
    }

    suspend fun triggerRemoteScaleSync(mac: String): Result<ScaleSyncNowResponseDto> = withContext(dispatchers.io) {
        val resolved = resolveReachableBaseUrl().getOrElse { return@withContext Result.failure(it) }
        try {
            val res = apiClientFactory.createService(resolved).syncScaleNow(mac)
            triggerForegroundSync()
            Result.success(res)
        } catch (exc: HttpException) {
            Result.failure(IOException(extractScaleSyncErrorDetail(exc), exc))
        } catch (exc: IOException) {
            Result.failure(exc)
        }
    }

    private suspend fun resolveReachableBaseUrl(): Result<String> {
        val reachability = endpointResolver.resolveEndpoint()
        val resolved = resolveSyncEndpoint(reachability)
        if (resolved != null) return Result.success(resolved.first)
        val message = when (reachability) {
            is ReachabilityResult.AuthFailed -> "Authentication failed (HTTP ${reachability.httpCode})."
            is ReachabilityResult.Unreachable ->
                reachability.localError ?: reachability.remoteError ?: "Server unreachable."
            else -> "Server not configured."
        }
        return Result.failure(IOException(message))
    }

    companion object {
        const val PULL_PAGE_DAYS = 30
        private const val MAX_PULL_PAGES = 60
    }
}

private fun extractScaleSyncErrorDetail(exc: HttpException): String {
    val rawBody = runCatching { exc.response()?.errorBody()?.string() }.getOrNull()
    if (!rawBody.isNullOrBlank()) {
        val detail = runCatching {
            Json.parseToJsonElement(rawBody)
                .jsonObject["detail"]
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()
        if (!detail.isNullOrBlank()) {
            return detail
        }
    }
    return "Server error (HTTP ${exc.code()})."
}
