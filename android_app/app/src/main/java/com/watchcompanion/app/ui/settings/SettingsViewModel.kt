package com.watchcompanion.app.ui.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.tape.RenphoTapeClient
import com.watchcompanion.app.ble.tape.TapeConnectionState
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ConnectionTestResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.dto.ScaleInfoDto
import com.watchcompanion.app.data.sync.RetentionPruner
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncProgress
import com.watchcompanion.app.ui.theme.ThemeMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsDependencies(
    val database: WatchDatabase,
    val preferencesRepository: PreferencesRepository,
    val secureTokenStore: SecureTokenStore,
    val tokenProvider: BearerTokenProvider,
    val endpointResolver: ServerEndpointResolver,
    val avatarStorage: AvatarStorage,
    val retentionPruner: RetentionPruner,
    val syncCoordinator: SyncCoordinator,
    val bleHandoffController: BleHandoffController,
    val clock: Clock,
    val renphoTapeClient: RenphoTapeClient? = null
) {
    constructor(container: AppContainer) : this(
        database = container.database,
        preferencesRepository = container.preferencesRepository,
        secureTokenStore = container.secureTokenStore,
        tokenProvider = container.tokenProvider,
        endpointResolver = container.endpointResolver,
        avatarStorage = container.avatarStorage,
        retentionPruner = container.retentionPruner,
        syncCoordinator = container.syncCoordinator,
        bleHandoffController = container.bleHandoffController,
        clock = container.clock,
        renphoTapeClient = container.renphoTapeClient
    )
}

data class SettingsUiState(
    val activeProfile: UserProfileEntity? = null,
    val profiles: List<UserProfileEntity> = emptyList(),
    val avatarFile: File? = null,
    val localServerUrl: String = "",
    val remoteServerUrl: String = "",
    val hasApiToken: Boolean = false,
    val pendingCount: Int = 0,
    val homeWifiSsids: Set<String> = emptySet(),
    val currentWifiSsid: String? = null,
    val handoffState: BleHandoffState = BleHandoffState.LocalOnly,
    val retentionDays: Int = AppPreferences.DEFAULT_RETENTION_DAYS,
    val localDbSizeBytes: Long = 0L,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val openFoodFactsEnabled: Boolean = true,
    val syncProgress: SyncProgress = SyncProgress.Idle,
    val lastWatchSyncUtc: Long? = null,
    val lastServerSyncUtc: Long? = null,
    val nowEpochSeconds: Long = 0L,
    val currentYear: Int = SettingsViewModel.DEFAULT_CURRENT_YEAR,
    val isRefreshingProfiles: Boolean = false,
    val isCreatingProfile: Boolean = false,
    val profileActionError: String? = null,
    val isTestingServer: Boolean = false,
    val serverTestResult: ConnectionTestResult? = null,
    val scales: List<ScaleInfoDto> = emptyList(),
    val isLoadingScales: Boolean = false,
    val isSyncingScale: Boolean = false,
    val scaleSyncMessage: String? = null,
    val scaleError: String? = null,
    val tapeHapticChimeEnabled: Boolean = true,
    val tapeOfflinePolicy: String = AppPreferences.TAPE_OFFLINE_POLICY_ASK,
    val tapeLastSeenEpochSec: Long? = null,
    val tapeNearby: Boolean = false,
    val tapeCustomParts: Map<String, String> = emptyMap()
)

@Suppress("TooManyFunctions")
class SettingsViewModel(private val deps: SettingsDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(SettingsDependencies(container))

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        observeState()
        refreshDiagnostics()
    }

    @Suppress("LongMethod")
    private fun observeState() {
        viewModelScope.launch {
            combine(
                deps.preferencesRepository.preferencesFlow,
                deps.database.profileDao().observeProfiles(),
                deps.secureTokenStore.hasTokenFlow,
                deps.database.dashboardDao().getPendingCount(),
                deps.bleHandoffController.handoffState
            ) { prefs, profiles, hasToken, pendingCount, handoff ->
                val active = profiles.firstOrNull { it.userId == prefs.activeUserId }
                    ?: profiles.firstOrNull { it.isDefault }
                    ?: profiles.firstOrNull()
                val avatarFile = active?.let { deps.avatarStorage.getAvatarFile(it.userId) }
                _uiState.value.copy(
                    activeProfile = active,
                    profiles = profiles,
                    avatarFile = avatarFile,
                    localServerUrl = prefs.localServerUrl,
                    remoteServerUrl = prefs.remoteServerUrl,
                    hasApiToken = hasToken,
                    pendingCount = pendingCount,
                    homeWifiSsids = prefs.homeWifiSsids,
                    handoffState = handoff,
                    retentionDays = prefs.retentionDays,
                    themeMode = prefs.themeMode,
                    openFoodFactsEnabled = active?.let { prefs.isOpenFoodFactsEnabled(it.userId) } ?: true,
                    tapeHapticChimeEnabled = prefs.tapeHapticChimeEnabled,
                    tapeOfflinePolicy = prefs.tapeOfflinePolicy,
                    tapeLastSeenEpochSec = prefs.tapeLastSeenEpochSec,
                    lastWatchSyncUtc = prefs.lastWatchSyncUtc,
                    nowEpochSeconds = deps.clock.nowEpochSeconds(),
                    currentYear = Instant.ofEpochSecond(deps.clock.nowEpochSeconds())
                        .atZone(ZoneId.systemDefault())
                        .year
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
        viewModelScope.launch {
            deps.bleHandoffController.currentWifiSsid.collect { ssid ->
                _uiState.update { it.copy(currentWifiSsid = ssid) }
            }
        }
        deps.renphoTapeClient?.let { client ->
            viewModelScope.launch {
                client.connectionState.collect { state ->
                    val nearby = state is TapeConnectionState.Nearby || state is TapeConnectionState.Connected
                    _uiState.update { it.copy(tapeNearby = nearby) }
                }
            }
        }
        viewModelScope.launch {
            var observedUserId: Long? = null
            var customPartsJob: kotlinx.coroutines.Job? = null
            _uiState.collect { st ->
                val uid = st.activeProfile?.userId
                if (uid != null && uid != observedUserId) {
                    observedUserId = uid
                    customPartsJob?.cancel()
                    customPartsJob = viewModelScope.launch {
                        deps.database.tapeDao().observeCustomParts(uid).collect { rows ->
                            _uiState.update { cur ->
                                cur.copy(tapeCustomParts = rows.associate { it.slotKey to it.label })
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            deps.syncCoordinator.syncProgress.collect { progress ->
                _uiState.update { current ->
                    current.copy(
                        syncProgress = progress,
                        lastServerSyncUtc = (progress as? SyncProgress.Synced)?.syncedAtUtc
                            ?: current.lastServerSyncUtc,
                        nowEpochSeconds = deps.clock.nowEpochSeconds()
                    )
                }
                if (progress is SyncProgress.Synced) {
                    refreshDiagnostics()
                }
            }
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val sizeBytes = deps.retentionPruner.getLocalDatabaseSizeBytes()
            _uiState.update { it.copy(localDbSizeBytes = sizeBytes) }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            deps.preferencesRepository.setThemeMode(mode)
        }
    }

    fun setOpenFoodFactsEnabled(enabled: Boolean) {
        val userId = _uiState.value.activeProfile?.userId ?: return
        viewModelScope.launch {
            deps.preferencesRepository.setOpenFoodFactsEnabled(userId, enabled)
        }
    }

    fun setTapeHapticChimeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            deps.preferencesRepository.setTapeHapticChimeEnabled(enabled)
        }
    }

    fun setTapeOfflinePolicy(policy: String) {
        viewModelScope.launch {
            deps.preferencesRepository.setTapeOfflinePolicy(policy)
        }
    }

    fun saveCustomTapeParts(labelsBySlot: Map<String, String>) {
        val userId = _uiState.value.activeProfile?.userId ?: return
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val dao = deps.database.tapeDao()
            for (i in 1..6) {
                val slotKey = "custom_$i"
                val clean = labelsBySlot[slotKey]?.trim().orEmpty()
                val existing = dao.findCustomPartBySlot(userId, slotKey)
                if (clean.isEmpty()) {
                    if (existing != null && existing.deletedUtc == null) {
                        dao.softDeleteCustomPart(userId, slotKey, now)
                    }
                } else {
                    dao.upsertCustomPart(
                        BodyTapeCustomPartEntity(
                            userId = userId,
                            clientUuid = existing?.clientUuid ?: java.util.UUID.randomUUID().toString(),
                            slotKey = slotKey,
                            label = clean,
                            createdUtc = existing?.createdUtc ?: now,
                            updatedUtc = now,
                            deletedUtc = null,
                            syncState = SyncState.PENDING_PUSH
                        )
                    )
                }
            }
            deps.syncCoordinator.triggerForegroundSync()
        }
    }

    fun setRetentionDays(newDays: Int) {
        val oldDays = _uiState.value.retentionDays
        if (newDays == oldDays || newDays !in AppPreferences.ALLOWED_RETENTION_DAYS) return
        viewModelScope.launch {
            deps.syncCoordinator.onRetentionDaysChanged(oldDays, newDays)
            refreshDiagnostics()
        }
    }

    fun switchProfile(profile: UserProfileEntity) {
        if (profile.userId == _uiState.value.activeProfile?.userId) return
        viewModelScope.launch {
            _uiState.update { it.copy(profileActionError = null) }
            val hasCursor = deps.database.profileDao().getSyncCursor(profile.userId) != null
            deps.preferencesRepository.setActiveProfile(profile.userId, profile.slug)
            deps.syncCoordinator.triggerForegroundSync(forceFullBackfill = !hasCursor)
        }
    }

    fun updateActiveProfileDetails(
        displayName: String,
        unitSystem: String,
        timezone: String,
        birthYear: Int? = null,
        sex: String? = null,
        weightUnit: String? = null,
        heightUnit: String? = null,
        tapeUnit: String? = null,
        birthDate: String? = null
    ) {
        val current = _uiState.value.activeProfile ?: return
        val trimmedName = displayName.trim()
        if (trimmedName.isEmpty()) return
        val normalizedBirthDate = birthDate?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedBirthDate != null && !isValidBirthDate(normalizedBirthDate)) return
        val resolvedBirthYear = normalizedBirthDate?.take(4)?.toIntOrNull() ?: birthYear
        if (resolvedBirthYear != null && resolvedBirthYear !in MIN_BIRTH_YEAR..MAX_BIRTH_YEAR) return
        val normalizedSex = sex?.takeIf { it in ALLOWED_SEX_VALUES }
        viewModelScope.launch {
            val updated = current.copy(
                displayName = trimmedName,
                unitSystem = unitSystem,
                weightUnit = weightUnit ?: current.weightUnit,
                heightUnit = heightUnit ?: current.heightUnit,
                tapeUnit = tapeUnit ?: current.tapeUnit,
                timezone = timezone.trim().ifEmpty { current.timezone },
                birthYear = resolvedBirthYear,
                birthDate = normalizedBirthDate,
                sex = normalizedSex,
                updatedUtc = deps.clock.nowEpochSeconds(),
                profileSyncState = SyncState.PENDING_PUSH
            )
            deps.database.profileDao().upsertProfile(updated)
            deps.syncCoordinator.triggerForegroundSync()
        }
    }

    fun refreshScales() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingScales = true, scaleError = null) }
            deps.syncCoordinator.fetchScales().fold(
                onSuccess = { list ->
                    _uiState.update { it.copy(isLoadingScales = false, scales = list, scaleError = null) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingScales = false, scaleError = err.message)
                    }
                }
            )
        }
    }

    fun syncScaleNow(mac: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isSyncingScale = true, scaleError = null, scaleSyncMessage = null)
            }
            deps.syncCoordinator.triggerRemoteScaleSync(mac).fold(
                onSuccess = { res ->
                    val inserted = res.stats["inserted"] ?: 0
                    val updatedList = res.scale?.let { updatedScale ->
                        _uiState.value.scales.map {
                            if (it.deviceMac == updatedScale.deviceMac) updatedScale else it
                        }
                    } ?: _uiState.value.scales
                    _uiState.update {
                        it.copy(
                            isSyncingScale = false,
                            scales = updatedList,
                            scaleSyncMessage = "inserted:$inserted"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSyncingScale = false, scaleError = err.message)
                    }
                }
            )
        }
    }

    fun refreshProfiles(silent: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingProfiles = true, profileActionError = null) }
            val result = deps.syncCoordinator.refreshProfilesFromServer()
            _uiState.update { current ->
                current.copy(
                    isRefreshingProfiles = false,
                    profileActionError = if (!silent) {
                        result.exceptionOrNull()?.message
                    } else {
                        current.profileActionError
                    }
                )
            }
        }
    }

    fun createProfile(
        displayName: String,
        unitSystem: String,
        timezone: String,
        birthYear: Int?,
        sex: String?,
        weightUnit: String? = null,
        heightUnit: String? = null,
        tapeUnit: String? = null,
        birthDate: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        val trimmedName = displayName.trim()
        if (trimmedName.isEmpty()) return
        val normalizedBirthDate = birthDate?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedBirthDate != null && !isValidBirthDate(normalizedBirthDate)) return
        val resolvedBirthYear = normalizedBirthDate?.take(4)?.toIntOrNull() ?: birthYear
        if (resolvedBirthYear != null && resolvedBirthYear !in MIN_BIRTH_YEAR..MAX_BIRTH_YEAR) return
        val normalizedSex = sex?.takeIf { it in ALLOWED_SEX_VALUES }
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingProfile = true, profileActionError = null) }
            val result = deps.syncCoordinator.createProfileOnServer(
                displayName = trimmedName,
                unitSystem = unitSystem,
                timezone = timezone,
                birthYear = resolvedBirthYear,
                birthDate = normalizedBirthDate,
                sex = normalizedSex,
                weightUnit = weightUnit,
                heightUnit = heightUnit,
                tapeUnit = tapeUnit
            )
            result.fold(
                onSuccess = { created ->
                    _uiState.update { it.copy(isCreatingProfile = false) }
                    deps.preferencesRepository.setActiveProfile(created.userId, created.slug)
                    deps.syncCoordinator.triggerForegroundSync(forceFullBackfill = true)
                    onSuccess()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCreatingProfile = false,
                            profileActionError = err.message ?: "Failed to create profile."
                        )
                    }
                }
            )
        }
    }

    fun linkOfflineProfileToServer(targetProfile: UserProfileEntity, onSuccess: () -> Unit = {}) {
        if (_uiState.value.activeProfile?.userId != OFFLINE_USER_ID || targetProfile.userId <= 0L) return
        viewModelScope.launch {
            _uiState.update { it.copy(profileActionError = null) }
            if (deps.database.profileDao().getProfile(targetProfile.userId) != null) {
                deps.database.userMigrationDao().deleteUser(OFFLINE_USER_ID)
            }
            deps.database.userMigrationDao().remapLocalUserId(OFFLINE_USER_ID, targetProfile.userId)
            deps.avatarStorage.renameAvatar(OFFLINE_USER_ID, targetProfile.userId)
            deps.preferencesRepository.migrateOpenFoodFactsPreference(OFFLINE_USER_ID, targetProfile.userId)
            deps.database.profileDao().upsertProfile(targetProfile)
            deps.preferencesRepository.setActiveProfile(targetProfile.userId, targetProfile.slug)
            deps.syncCoordinator.triggerForegroundSync(forceFullBackfill = true)
            onSuccess()
        }
    }

    fun clearProfileActionError() {
        _uiState.update { it.copy(profileActionError = null) }
    }

    fun updateAvatarFromPickedUri(contentResolver: ContentResolver, uri: Uri) {
        val current = _uiState.value.activeProfile ?: return
        viewModelScope.launch {
            val savedFile = deps.avatarStorage.savePickedAvatar(contentResolver, uri, current.userId)
            val now = deps.clock.nowEpochSeconds()
            deps.database.profileDao().upsertProfile(
                current.copy(
                    localAvatarPath = deps.avatarStorage.relativePathFor(current.userId),
                    avatarUpdatedUtc = now,
                    avatarSyncState = AvatarSyncState.PENDING_UPLOAD,
                    updatedUtc = now
                )
            )
            _uiState.update { it.copy(avatarFile = savedFile) }
            deps.syncCoordinator.triggerForegroundSync()
        }
    }

    fun removeAvatar() {
        val current = _uiState.value.activeProfile ?: return
        viewModelScope.launch {
            deps.avatarStorage.deleteAvatar(current.userId)
            val now = deps.clock.nowEpochSeconds()
            deps.database.profileDao().upsertProfile(
                current.copy(
                    localAvatarPath = null,
                    avatarSyncState = AvatarSyncState.PENDING_DELETE,
                    updatedUtc = now
                )
            )
            _uiState.update { it.copy(avatarFile = null) }
            deps.syncCoordinator.triggerForegroundSync()
        }
    }

    fun testServerConnection(localUrl: String, remoteUrl: String, tokenInput: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingServer = true, serverTestResult = null) }
            val effectiveToken = tokenInput.trim().takeIf { it.isNotEmpty() }
                ?: deps.secureTokenStore.getToken()
            val result = deps.endpointResolver.testConnection(
                localUrl = localUrl,
                remoteUrl = remoteUrl,
                token = effectiveToken
            )
            _uiState.update { it.copy(isTestingServer = false, serverTestResult = result) }
        }
    }

    fun clearServerTestResult() {
        _uiState.update { it.copy(serverTestResult = null) }
    }

    fun saveServerConfig(localUrl: String, remoteUrl: String, newTokenInput: String, clearToken: Boolean) {
        viewModelScope.launch {
            deps.preferencesRepository.setServerUrls(localUrl, remoteUrl)
            when {
                clearToken -> {
                    deps.secureTokenStore.clearToken()
                    deps.tokenProvider.updateCachedToken(null)
                }
                newTokenInput.isNotBlank() -> {
                    val trimmed = newTokenInput.trim()
                    deps.secureTokenStore.saveToken(trimmed)
                    deps.tokenProvider.updateCachedToken(trimmed)
                }
            }
            deps.bleHandoffController.evaluateHandoff()
            deps.syncCoordinator.triggerForegroundSync()
        }
    }

    fun addHomeWifiSsid(ssid: String) {
        val cleaned = ssid.trim().removeSurrounding("\"")
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val current = deps.preferencesRepository.preferencesFlow.first().homeWifiSsids
            deps.preferencesRepository.setHomeWifiSsids(current + cleaned)
            deps.bleHandoffController.evaluateHandoff()
        }
    }

    fun refreshCurrentWifiSsid() {
        deps.bleHandoffController.refreshWifiSsid()
    }

    fun removeHomeWifiSsid(ssid: String) {
        viewModelScope.launch {
            val current = deps.preferencesRepository.preferencesFlow.first().homeWifiSsids
            deps.preferencesRepository.setHomeWifiSsids(current - ssid)
            deps.bleHandoffController.evaluateHandoff()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            deps.syncCoordinator.syncNow()
            refreshDiagnostics()
        }
    }

    companion object {
        const val MIN_BIRTH_YEAR = 1900
        const val MAX_BIRTH_YEAR = 2100
        const val DEFAULT_CURRENT_YEAR = 2026
        val ALLOWED_SEX_VALUES = setOf("male", "female", "other")

        fun isValidBirthDate(raw: String): Boolean {
            if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(raw)) return false
            return try {
                val parsed = LocalDate.parse(raw)
                parsed.year in MIN_BIRTH_YEAR..MAX_BIRTH_YEAR
            } catch (_: DateTimeParseException) {
                false
            }
        }
    }
}
