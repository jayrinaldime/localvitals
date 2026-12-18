package com.watchcompanion.app.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.TapeDao
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.BodyMetricsCalculator
import com.watchcompanion.app.domain.HeightUnit
import com.watchcompanion.app.domain.ProfileUnits
import com.watchcompanion.app.domain.TapeUnit
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.domain.WeightTrendPoint
import com.watchcompanion.app.domain.WeightUnit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.round
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

data class BodyLogsDependencies(
    val bodyLogDao: BodyLogDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
    val tapeDao: TapeDao? = null
) {
    constructor(container: AppContainer) : this(
        bodyLogDao = container.database.bodyLogDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock,
        tapeDao = container.database.tapeDao()
    )
}

enum class BodyHistoryFilter {
    WEIGHT,
    TAPE,
    HEIGHT
}

enum class BodyValidationError {
    INVALID_WEIGHT,
    INVALID_BODY_FAT,
    INVALID_HEIGHT,
    INVALID_FEET_INCHES
}

data class BodyLogsUiState(
    val activeUserId: Long? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val heightUnit: HeightUnit = HeightUnit.CM,
    val tapeUnit: TapeUnit = TapeUnit.CM,
    val sex: String? = null,
    val latestWeight: BodyWeightEntity? = null,
    val latestScaleEntry: BodyWeightEntity? = null,
    val latestHeight: BodyHeightEntity? = null,
    val effectiveHeightCm: Double? = null,
    val bmi: Double? = null,
    val bmiCategory: BmiCategory? = null,
    val weightDelta30dKg: Double? = null,
    val sparklinePoints: List<WeightTrendPoint> = emptyList(),
    val weightLogs: List<BodyWeightEntity> = emptyList(),
    val heightLogs: List<BodyHeightEntity> = emptyList(),
    val tapeSessions: List<BodyMeasurementSessionEntity> = emptyList(),
    val tapeMeasurementsBySession: Map<String, Map<String, Double>> = emptyMap(),
    val tapeCustomParts: Map<String, String> = emptyMap(),
    val selectedFilter: BodyHistoryFilter = BodyHistoryFilter.WEIGHT,
    val todayDate: LocalDate = LocalDate.now()
)

@OptIn(ExperimentalCoroutinesApi::class)
class BodyLogsViewModel(private val deps: BodyLogsDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(BodyLogsDependencies(container))

    private val selectedFilterFlow = MutableStateFlow(BodyHistoryFilter.WEIGHT)
    private val _uiState = MutableStateFlow(BodyLogsUiState(todayDate = currentTodayDate()))
    val uiState: StateFlow<BodyLogsUiState> = _uiState.asStateFlow()

    init {
        observeBodyLogs()
    }

    private fun currentTodayDate(): LocalDate =
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()).atZone(deps.zoneId).toLocalDate()

    private fun observeBodyLogs() {
        val activeProfileFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            profiles.firstOrNull { it.userId == prefs.activeUserId }
                ?: profiles.firstOrNull { it.isDefault }
                ?: profiles.firstOrNull()
        }.distinctUntilChanged()

        viewModelScope.launch {
            activeProfileFlow.flatMapLatest { profile ->
                if (profile == null) {
                    flowOf(BodySnapshot(null, emptyList(), emptyList()))
                } else {
                    val tapeSessionsFlow = deps.tapeDao?.observeSessions(profile.userId)
                        ?: flowOf(emptyList())
                    val tapeMeasFlow = deps.tapeDao?.observeMeasurements(profile.userId)
                        ?: flowOf(emptyList())
                    val tapeCustomFlow = deps.tapeDao?.observeCustomParts(profile.userId)
                        ?: flowOf(emptyList())
                    combine(
                        deps.bodyLogDao.observeWeightLogs(profile.userId),
                        deps.bodyLogDao.observeHeightLogs(profile.userId),
                        tapeSessionsFlow,
                        tapeMeasFlow,
                        tapeCustomFlow
                    ) { weights, heights, tapeSessions, tapeMeas, tapeCustom ->
                        BodySnapshot(
                            profile = profile,
                            weights = weights,
                            heights = heights,
                            tapeSessions = tapeSessions,
                            tapeMeasurements = tapeMeas,
                            tapeCustomParts = tapeCustom
                        )
                    }
                }
            }.combine(selectedFilterFlow) { snapshot, filter ->
                buildUiState(snapshot, filter)
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    private fun buildUiState(snapshot: BodySnapshot, filter: BodyHistoryFilter): BodyLogsUiState {
        val profile = snapshot.profile
        val weights = snapshot.weights
        val heights = snapshot.heights
        val latestWeight = weights.firstOrNull()
        val latestHeight = heights.firstOrNull()
        val effectiveHeightCm = latestHeight?.heightCm ?: profile?.heightCm
        val bmi = BodyMetricsCalculator.computeBmi(latestWeight?.weightKg, effectiveHeightCm)
        val bmiCategory = BodyMetricsCalculator.classifyBmi(bmi)
        val delta30d = BodyMetricsCalculator.computeWeightDelta30dKg(weights)
        val sparkline = BodyMetricsCalculator.recent30dTrend(weights)
        val units = ProfileUnits.resolve(
            unitSystem = profile?.unitSystem,
            weightUnit = profile?.weightUnit,
            heightUnit = profile?.heightUnit,
            tapeUnit = profile?.tapeUnit
        )

        return BodyLogsUiState(
            activeUserId = profile?.userId,
            unitSystem = UnitSystem.fromDbValue(profile?.unitSystem),
            weightUnit = units.weightUnit,
            heightUnit = units.heightUnit,
            tapeUnit = units.tapeUnit,
            sex = profile?.sex,
            latestWeight = latestWeight,
            latestScaleEntry = weights.firstOrNull { it.source == "ble_scale" },
            latestHeight = latestHeight,
            effectiveHeightCm = effectiveHeightCm,
            bmi = bmi,
            bmiCategory = bmiCategory,
            weightDelta30dKg = delta30d,
            sparklinePoints = sparkline,
            weightLogs = weights,
            heightLogs = heights,
            tapeSessions = snapshot.tapeSessions,
            tapeMeasurementsBySession = snapshot.tapeMeasurements
                .groupBy { it.sessionClientUuid }
                .mapValues { (_, list) -> list.associate { it.partKey to it.valueCm } },
            tapeCustomParts = snapshot.tapeCustomParts.associate { it.slotKey to it.label },
            selectedFilter = filter,
            todayDate = currentTodayDate()
        )
    }

    fun setFilter(filter: BodyHistoryFilter) {
        selectedFilterFlow.value = filter
    }

    fun saveWeight(
        existingClientUuid: String?,
        localDate: String,
        weightInputInUnit: Double?,
        bodyFatPct: Double?,
        notes: String
    ): BodyValidationError? {
        val uid = _uiState.value.activeUserId ?: return null
        val wUnit = _uiState.value.weightUnit
        val validationError = validateWeightInput(weightInputInUnit, bodyFatPct, wUnit)
        if (validationError != null) return validationError

        val weightKg = normalizeWeightKg(requireNotNull(weightInputInUnit), wUnit)
        val normalizedBodyFat = bodyFatPct?.let { round(it * 100.0) / 100.0 }
        val now = deps.clock.nowEpochSeconds()

        viewModelScope.launch {
            val existing = existingClientUuid?.let { deps.bodyLogDao.getWeightIncludingDeleted(uid, it) }
            val entity = BodyWeightEntity(
                clientUuid = existing?.clientUuid ?: deps.uuidGenerator(),
                userId = uid,
                localDate = localDate,
                measuredTsUtc = resolveMeasuredTsUtc(localDate, existing?.localDate, existing?.measuredTsUtc, now),
                weightKg = weightKg,
                bmi = existing?.bmi,
                bodyFatPct = normalizedBodyFat,
                source = existing?.source ?: "manual",
                sourceDeviceMac = existing?.sourceDeviceMac,
                scaleSlotIndex = existing?.scaleSlotIndex,
                skeletalMusclePct = existing?.skeletalMusclePct,
                visceralFatLevel = existing?.visceralFatLevel,
                bmrKcal = existing?.bmrKcal,
                bodyAgeYears = existing?.bodyAgeYears,
                subcutaneousFatPct = existing?.subcutaneousFatPct,
                skeletalMuscleArmsPct = existing?.skeletalMuscleArmsPct,
                skeletalMuscleTrunkPct = existing?.skeletalMuscleTrunkPct,
                skeletalMuscleLegsPct = existing?.skeletalMuscleLegsPct,
                subcutaneousFatArmsPct = existing?.subcutaneousFatArmsPct,
                subcutaneousFatTrunkPct = existing?.subcutaneousFatTrunkPct,
                subcutaneousFatLegsPct = existing?.subcutaneousFatLegsPct,
                ratingsJson = existing?.ratingsJson,
                notes = notes.trim(),
                createdUtc = existing?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            deps.bodyLogDao.upsertWeight(entity)
            deps.onTriggerForegroundSync()
        }
        return null
    }

    fun updateScaleNotes(clientUuid: String, notes: String) {
        val uid = _uiState.value.activeUserId ?: return
        val now = deps.clock.nowEpochSeconds()
        viewModelScope.launch {
            val existing = deps.bodyLogDao.getWeightIncludingDeleted(uid, clientUuid) ?: return@launch
            deps.bodyLogDao.upsertWeight(
                existing.copy(
                    notes = notes.trim(),
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun deleteWeight(clientUuid: String) {
        val uid = _uiState.value.activeUserId ?: return
        val now = deps.clock.nowEpochSeconds()
        viewModelScope.launch {
            deps.bodyLogDao.softDeleteWeight(
                userId = uid,
                clientUuid = clientUuid,
                deletedUtc = now,
                updatedUtc = now
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun saveHeightMetric(
        existingClientUuid: String?,
        localDate: String,
        heightCmInput: Double?,
        notes: String
    ): BodyValidationError? {
        if (heightCmInput == null || !heightCmInput.isFinite()) {
            return BodyValidationError.INVALID_HEIGHT
        }
        val roundedCm = round(heightCmInput * 100.0) / 100.0
        if (roundedCm !in BodyMetricsCalculator.MIN_HEIGHT_CM..BodyMetricsCalculator.MAX_HEIGHT_CM) {
            return BodyValidationError.INVALID_HEIGHT
        }
        persistHeight(existingClientUuid, localDate, roundedCm, notes)
        return null
    }

    fun saveHeightImperial(
        existingClientUuid: String?,
        localDate: String,
        feet: Int?,
        inches: Double?,
        notes: String
    ): BodyValidationError? {
        val validFeet = feet != null && feet in 1..MAX_FEET
        val validInches =
            inches != null && inches.isFinite() && inches in 0.0..<UnitFormatter.INCHES_PER_FOOT.toDouble()
        if (!validFeet || !validInches) {
            return BodyValidationError.INVALID_FEET_INCHES
        }
        val convertedCm = round(UnitFormatter.feetInchesToCm(feet, inches) * 100.0) / 100.0
        if (convertedCm !in BodyMetricsCalculator.MIN_HEIGHT_CM..BodyMetricsCalculator.MAX_HEIGHT_CM) {
            return BodyValidationError.INVALID_FEET_INCHES
        }
        persistHeight(existingClientUuid, localDate, convertedCm, notes)
        return null
    }

    private fun persistHeight(existingClientUuid: String?, localDate: String, heightCm: Double, notes: String) {
        val uid = _uiState.value.activeUserId ?: return
        val now = deps.clock.nowEpochSeconds()
        viewModelScope.launch {
            val existing = existingClientUuid?.let { deps.bodyLogDao.getHeightIncludingDeleted(uid, it) }
            val entity = BodyHeightEntity(
                clientUuid = existing?.clientUuid ?: deps.uuidGenerator(),
                userId = uid,
                localDate = localDate,
                measuredTsUtc = resolveMeasuredTsUtc(localDate, existing?.localDate, existing?.measuredTsUtc, now),
                heightCm = heightCm,
                source = existing?.source ?: "manual",
                notes = notes.trim(),
                createdUtc = existing?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            deps.bodyLogDao.upsertHeight(entity)
            syncProfileHeight(uid, now)
            deps.onTriggerForegroundSync()
        }
    }

    fun deleteHeight(clientUuid: String) {
        val uid = _uiState.value.activeUserId ?: return
        val now = deps.clock.nowEpochSeconds()
        viewModelScope.launch {
            deps.bodyLogDao.softDeleteHeight(
                userId = uid,
                clientUuid = clientUuid,
                deletedUtc = now,
                updatedUtc = now
            )
            syncProfileHeight(uid, now)
            deps.onTriggerForegroundSync()
        }
    }

    private suspend fun syncProfileHeight(userId: Long, nowUtc: Long) {
        val profile = deps.profileDao.getProfile(userId) ?: return
        val latestHeight = deps.bodyLogDao.observeLatestHeight(userId).first()
        deps.profileDao.upsertProfile(
            profile.copy(
                heightCm = latestHeight?.heightCm,
                updatedUtc = nowUtc
            )
        )
    }

    private fun validateWeightInput(
        weightInputInUnit: Double?,
        bodyFatPct: Double?,
        weightUnit: WeightUnit
    ): BodyValidationError? {
        if (weightInputInUnit == null || !weightInputInUnit.isFinite()) {
            return BodyValidationError.INVALID_WEIGHT
        }
        val weightKg = normalizeWeightKg(weightInputInUnit, weightUnit)
        return when {
            weightKg !in BodyMetricsCalculator.MIN_WEIGHT_KG..BodyMetricsCalculator.MAX_WEIGHT_KG ->
                BodyValidationError.INVALID_WEIGHT
            bodyFatPct != null && (!bodyFatPct.isFinite() || bodyFatPct <= 0.0 || bodyFatPct >= 100.0) ->
                BodyValidationError.INVALID_BODY_FAT
            else -> null
        }
    }

    private fun normalizeWeightKg(weightInputInUnit: Double, weightUnit: WeightUnit): Double {
        val rawKg = if (weightUnit == WeightUnit.LB) {
            UnitFormatter.lbToKg(weightInputInUnit)
        } else {
            weightInputInUnit
        }
        return round(rawKg * 100.0) / 100.0
    }

    private fun resolveMeasuredTsUtc(
        localDate: String,
        existingLocalDate: String?,
        existingMeasuredTsUtc: Long?,
        nowEpochSeconds: Long
    ): Long {
        if (existingMeasuredTsUtc != null && existingLocalDate == localDate) {
            return existingMeasuredTsUtc
        }
        val today = currentTodayDate().toString()
        return if (localDate == today) {
            nowEpochSeconds
        } else {
            LocalDate.parse(localDate).atTime(NOON_HOUR, 0).atZone(deps.zoneId).toEpochSecond()
        }
    }

    fun deleteTapeSession(sessionClientUuid: String) {
        val dao = deps.tapeDao ?: return
        viewModelScope.launch {
            val userId = _uiState.value.activeUserId ?: return@launch
            dao.softDeleteSessionCascade(userId, sessionClientUuid, deps.clock.nowEpochSeconds())
            deps.onTriggerForegroundSync()
        }
    }

    private data class BodySnapshot(
        val profile: UserProfileEntity?,
        val weights: List<BodyWeightEntity>,
        val heights: List<BodyHeightEntity>,
        val tapeSessions: List<BodyMeasurementSessionEntity> = emptyList(),
        val tapeMeasurements: List<BodyMeasurementEntity> = emptyList(),
        val tapeCustomParts: List<BodyTapeCustomPartEntity> = emptyList()
    )

    private companion object {
        const val MAX_FEET = 9
        const val NOON_HOUR = 12
    }
}
