package com.watchcompanion.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ConnectionTestResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.dto.UserCreateRequestDto
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncOutcome
import com.watchcompanion.app.data.sync.SyncProgress
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

data class OnboardingUiState(
    val localServerUrl: String = "",
    val remoteServerUrl: String = "",
    val apiToken: String = "",
    val isTestingConnection: Boolean = false,
    val connectionTestResult: ConnectionTestResult? = null,
    val testedBaseUrl: String? = null,
    val serverProfiles: List<UserProfileDto> = emptyList(),
    val selectedProfileId: Long? = null,
    val createProfileName: String = "",
    val createProfileUnitSystem: String = "metric",
    val createProfileTimezone: String = ZoneId.systemDefault().id,
    val isCreatingProfile: Boolean = false,
    val createProfileError: String? = null,
    val homeWifiSsids: Set<String> = emptySet(),
    val currentWifiSsid: String? = null,
    val retentionDays: Int = AppPreferences.DEFAULT_RETENTION_DAYS,
    val localDisplayName: String = "",
    val localUnitSystem: String = "metric",
    val localTimezone: String = ZoneId.systemDefault().id,
    val syncProgress: SyncProgress = SyncProgress.Idle,
    val initialSyncError: String? = null
) {
    val canProceedFromServerSetup: Boolean
        get() = connectionTestResult is ConnectionTestResult.Success

    val selectedProfile: UserProfileDto?
        get() = serverProfiles.firstOrNull { it.userId == selectedProfileId }
}

data class OnboardingDependencies(
    val database: WatchDatabase,
    val preferencesRepository: PreferencesRepository,
    val secureTokenStore: SecureTokenStore,
    val tokenProvider: BearerTokenProvider,
    val endpointResolver: ServerEndpointResolver,
    val apiClientFactory: WatchApiClientFactory,
    val avatarStorage: AvatarStorage,
    val syncCoordinator: SyncCoordinator,
    val bleHandoffController: BleHandoffController,
    val clock: Clock
) {
    constructor(container: AppContainer) : this(
        database = container.database,
        preferencesRepository = container.preferencesRepository,
        secureTokenStore = container.secureTokenStore,
        tokenProvider = container.tokenProvider,
        endpointResolver = container.endpointResolver,
        apiClientFactory = container.apiClientFactory,
        avatarStorage = container.avatarStorage,
        syncCoordinator = container.syncCoordinator,
        bleHandoffController = container.bleHandoffController,
        clock = container.clock
    )
}

class OnboardingViewModel(private val deps: OnboardingDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(OnboardingDependencies(container))

    private val database get() = deps.database
    private val preferencesRepository get() = deps.preferencesRepository
    private val secureTokenStore get() = deps.secureTokenStore
    private val tokenProvider get() = deps.tokenProvider
    private val endpointResolver get() = deps.endpointResolver
    private val apiClientFactory get() = deps.apiClientFactory
    private val avatarStorage get() = deps.avatarStorage
    private val syncCoordinator get() = deps.syncCoordinator
    private val bleHandoffController get() = deps.bleHandoffController
    private val clock get() = deps.clock
    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            bleHandoffController.currentWifiSsid.collect { ssid ->
                _uiState.update { it.copy(currentWifiSsid = ssid) }
            }
        }
        viewModelScope.launch {
            syncCoordinator.syncProgress.collect { progress ->
                _uiState.update { it.copy(syncProgress = progress) }
            }
        }
        viewModelScope.launch {
            val offlineProfile = database.profileDao().getProfile(OFFLINE_USER_ID)
            if (offlineProfile != null) {
                _uiState.update {
                    it.copy(
                        createProfileName = offlineProfile.displayName,
                        createProfileUnitSystem = offlineProfile.unitSystem,
                        createProfileTimezone = offlineProfile.timezone
                    )
                }
            }
        }
    }

    fun updateLocalServerUrl(url: String) {
        _uiState.update { it.copy(localServerUrl = url, connectionTestResult = null) }
    }

    fun updateRemoteServerUrl(url: String) {
        _uiState.update { it.copy(remoteServerUrl = url, connectionTestResult = null) }
    }

    fun updateApiToken(token: String) {
        _uiState.update { it.copy(apiToken = token, connectionTestResult = null) }
    }

    fun testConnection() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestResult = null) }
            val result = endpointResolver.testConnection(
                localUrl = state.localServerUrl,
                remoteUrl = state.remoteServerUrl,
                token = state.apiToken.trim().takeIf { it.isNotEmpty() }
            )
            _uiState.update { current ->
                when (result) {
                    is ConnectionTestResult.Success -> {
                        val defaultSelection = result.profiles.firstOrNull { it.isDefault }?.userId
                            ?: result.profiles.firstOrNull()?.userId
                        current.copy(
                            isTestingConnection = false,
                            connectionTestResult = result,
                            testedBaseUrl = result.baseUrl,
                            serverProfiles = result.profiles,
                            selectedProfileId = defaultSelection
                        )
                    }
                    else -> current.copy(
                        isTestingConnection = false,
                        connectionTestResult = result,
                        serverProfiles = emptyList(),
                        selectedProfileId = null
                    )
                }
            }
        }
    }

    fun selectServerProfile(userId: Long) {
        _uiState.update { it.copy(selectedProfileId = userId) }
    }

    fun updateCreateProfileName(name: String) {
        _uiState.update { it.copy(createProfileName = name, createProfileError = null) }
    }

    fun updateCreateProfileUnitSystem(unitSystem: String) {
        _uiState.update { it.copy(createProfileUnitSystem = unitSystem) }
    }

    fun createProfileOnServer() {
        val state = _uiState.value
        val baseUrl = state.testedBaseUrl ?: return
        val trimmedName = state.createProfileName.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { it.copy(createProfileError = "Enter a display name.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingProfile = true, createProfileError = null) }
            try {
                val service = apiClientFactory.createServiceWithTokenOverride(
                    baseUrl = baseUrl,
                    overrideToken = state.apiToken.trim().takeIf { it.isNotEmpty() }
                )
                val created = service.createUser(
                    UserCreateRequestDto(
                        displayName = trimmedName,
                        timezone = state.createProfileTimezone.ifBlank { "UTC" },
                        unitSystem = state.createProfileUnitSystem,
                        isDefault = true
                    )
                )
                _uiState.update { current ->
                    val updated = current.serverProfiles + created
                    current.copy(
                        isCreatingProfile = false,
                        serverProfiles = updated,
                        selectedProfileId = created.userId
                    )
                }
            } catch (exc: HttpException) {
                _uiState.update {
                    it.copy(isCreatingProfile = false, createProfileError = "Server error (HTTP ${exc.code()}).")
                }
            } catch (exc: IOException) {
                _uiState.update {
                    it.copy(isCreatingProfile = false, createProfileError = exc.message ?: "Network error.")
                }
            }
        }
    }

    fun toggleCurrentWifiAsHome() {
        val ssid = _uiState.value.currentWifiSsid ?: return
        _uiState.update { state ->
            val updated = if (ssid in state.homeWifiSsids) {
                state.homeWifiSsids - ssid
            } else {
                state.homeWifiSsids + ssid
            }
            state.copy(homeWifiSsids = updated)
        }
    }

    fun refreshCurrentWifiSsid() {
        bleHandoffController.refreshWifiSsid()
    }

    fun selectRetentionDays(days: Int) {
        if (days in AppPreferences.ALLOWED_RETENTION_DAYS) {
            _uiState.update { it.copy(retentionDays = days) }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    fun startInitialServerSync(onFinished: () -> Unit) {
        val state = _uiState.value
        val selected = state.selectedProfile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(initialSyncError = null) }
            preferencesRepository.setServerUrls(state.localServerUrl, state.remoteServerUrl)
            preferencesRepository.setHomeWifiSsids(state.homeWifiSsids)
            preferencesRepository.setRetentionDays(state.retentionDays)
            val cleanToken = state.apiToken.trim()
            if (cleanToken.isNotEmpty()) {
                secureTokenStore.saveToken(cleanToken)
                tokenProvider.updateCachedToken(cleanToken)
            } else {
                secureTokenStore.clearToken()
                tokenProvider.updateCachedToken(null)
            }

            // Migrate any pre-existing offline-only sentinel profile (-1L) before initial sync
            if (database.profileDao().getProfile(OFFLINE_USER_ID) != null) {
                database.userMigrationDao().remapLocalUserId(OFFLINE_USER_ID, selected.userId)
                avatarStorage.renameAvatar(OFFLINE_USER_ID, selected.userId)
                preferencesRepository.migrateOpenFoodFactsPreference(OFFLINE_USER_ID, selected.userId)
            }

            val now = clock.nowEpochSeconds()
            val profilesToCache = (state.serverProfiles + selected).distinctBy { it.userId }
            val entities = profilesToCache.map { dto ->
                val existing = database.profileDao().getProfile(dto.userId)
                UserProfileEntity(
                    userId = dto.userId,
                    slug = dto.slug,
                    displayName = dto.displayName,
                    timezone = dto.timezone,
                    unitSystem = dto.unitSystem,
                    mergeStrategy = dto.mergeStrategy,
                    birthYear =
                    dto.birthYear
                        ?: com.watchcompanion.app.data.sync.ProfileDirectorySync.parseBirthYearFromDate(
                            dto.birthDate
                        ),
                    birthDate = dto.birthDate,
                    sex = dto.sex,
                    heightCm = dto.heightCm,
                    localAvatarPath = existing?.localAvatarPath,
                    avatarUpdatedUtc = existing?.avatarUpdatedUtc,
                    avatarSyncState =
                    existing?.avatarSyncState ?: com.watchcompanion.app.data.local.entity.AvatarSyncState.SYNCED,
                    isDefault = dto.isDefault,
                    createdUtc = if (dto.createdUtc > 0L) dto.createdUtc else (existing?.createdUtc ?: now),
                    updatedUtc = if (dto.updatedUtc > 0L) dto.updatedUtc else (existing?.updatedUtc ?: now),
                    profileSyncState = SyncState.SYNCED
                )
            }
            database.profileDao().upsertProfiles(entities)
            preferencesRepository.setActiveProfile(selected.userId, selected.slug)

            when (val outcome = syncCoordinator.syncNow(forceFullBackfill = true)) {
                is SyncOutcome.Success -> {
                    preferencesRepository.setOnboardingCompleted(true)
                    onFinished()
                }
                is SyncOutcome.AuthError -> _uiState.update { it.copy(initialSyncError = outcome.message) }
                is SyncOutcome.Offline -> _uiState.update { it.copy(initialSyncError = outcome.reason) }
                is SyncOutcome.Failed -> _uiState.update { it.copy(initialSyncError = outcome.message) }
                SyncOutcome.Skipped -> {
                    preferencesRepository.setOnboardingCompleted(true)
                    onFinished()
                }
            }
        }
    }

    fun finishOnboardingDespiteSyncError(onFinished: () -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setOnboardingCompleted(true)
            onFinished()
        }
    }

    fun updateLocalDisplayName(name: String) {
        _uiState.update { it.copy(localDisplayName = name) }
    }

    fun updateLocalUnitSystem(unitSystem: String) {
        _uiState.update { it.copy(localUnitSystem = unitSystem) }
    }

    fun updateLocalTimezone(timezone: String) {
        _uiState.update { it.copy(localTimezone = timezone) }
    }

    fun completeOfflineOnboarding(onFinished: () -> Unit) {
        val state = _uiState.value
        val displayName = state.localDisplayName.trim()
        if (displayName.isEmpty()) return
        viewModelScope.launch {
            val now = clock.nowEpochSeconds()
            database.profileDao().upsertProfile(
                UserProfileEntity(
                    userId = OFFLINE_USER_ID,
                    slug = "local",
                    displayName = displayName,
                    timezone = state.localTimezone.ifBlank { "UTC" },
                    unitSystem = state.localUnitSystem,
                    isDefault = true,
                    createdUtc = now,
                    updatedUtc = now,
                    profileSyncState = SyncState.PENDING_PUSH
                )
            )
            preferencesRepository.setActiveProfile(OFFLINE_USER_ID, "local")
            preferencesRepository.setOnboardingCompleted(true)
            onFinished()
        }
    }
}
