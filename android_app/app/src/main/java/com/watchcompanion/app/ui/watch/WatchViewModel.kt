package com.watchcompanion.app.ui.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.ble.LiveMeasurementState
import com.watchcompanion.app.ble.SensorApplyOutcome
import com.watchcompanion.app.ble.SensorConfigUpdate
import com.watchcompanion.app.ble.WatchBleManager
import com.watchcompanion.app.ble.protocol.ConfigSyncStatus
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.ble.transport.WatchScanner
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.DeviceConfigDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WatchDependencies(
    val profileDao: ProfileDao,
    val dashboardDao: DashboardDao,
    val deviceConfigDao: DeviceConfigDao,
    val preferencesRepository: PreferencesRepository,
    val bleHandoffController: BleHandoffController,
    val watchBleManager: WatchBleManager,
    val watchScanner: WatchScanner,
    val clock: Clock
) {
    constructor(container: AppContainer) : this(
        profileDao = container.database.profileDao(),
        dashboardDao = container.database.dashboardDao(),
        deviceConfigDao = container.database.deviceConfigDao(),
        preferencesRepository = container.preferencesRepository,
        bleHandoffController = container.bleHandoffController,
        watchBleManager = container.watchBleManager,
        watchScanner = container.watchScanner,
        clock = container.clock
    )
}

data class SensorItemUiModel(
    val configKey: String,
    val enabled: Boolean,
    val intervalMin: Int? = null,
    val status: ConfigSyncStatus = ConfigSyncStatus.UNCONFIGURED
)

data class WatchSensorSettingsUiModel(
    val hrContinuous: SensorItemUiModel = SensorItemUiModel(
        configKey = SensorConfigCodecs.CONFIG_KEY_HR,
        enabled = true,
        intervalMin = 10
    ),
    val spo2Timed: SensorItemUiModel = SensorItemUiModel(
        configKey = SensorConfigCodecs.CONFIG_KEY_SPO2,
        enabled = false
    ),
    val stressContinuous: SensorItemUiModel = SensorItemUiModel(
        configKey = SensorConfigCodecs.CONFIG_KEY_STRESS,
        enabled = false
    ),
    val hrvContinuous: SensorItemUiModel = SensorItemUiModel(
        configKey = SensorConfigCodecs.CONFIG_KEY_HRV,
        enabled = false
    )
)

sealed interface WatchFeedback {
    data class SyncCompleted(val updatedRows: Int) : WatchFeedback
    data object FindWatchSent : WatchFeedback
    data object ConfigQueuedHome : WatchFeedback
    data object ConfigAppliedBle : WatchFeedback
    data object ConfigQueuedOffline : WatchFeedback
    data class Error(val message: String) : WatchFeedback
}

data class WatchUiState(
    val pairedWatch: DeviceEntity? = null,
    val latestBattery: BatteryReadingEntity? = null,
    val handoffState: BleHandoffState = BleHandoffState.LocalOnly,
    val currentWifiSsid: String? = null,
    val bleSyncStatus: BleSyncStatus = BleSyncStatus.Idle,
    val lastPhoneSyncUtc: Long? = null,
    val nowEpochSeconds: Long = 0L,
    val sensorSettings: WatchSensorSettingsUiModel = WatchSensorSettingsUiModel(),
    val showPairingSheet: Boolean = false,
    val isScanning: Boolean = false,
    val scanResults: List<ScannedWatch> = emptyList(),
    val scanError: String? = null,
    val blePermissionDenied: Boolean = false,
    val isActionBusy: Boolean = false,
    val activeLiveMetric: LiveMetricType? = null,
    val liveMeasurementState: LiveMeasurementState? = null,
    val feedback: WatchFeedback? = null,
    val lowBatteryAlertEnabled: Boolean = true,
    val lowBatteryThresholdPct: Int = AppPreferences.DEFAULT_LOW_BATTERY_THRESHOLD_PCT
) {
    val isWatchPaired: Boolean get() = pairedWatch != null
    val isAtHome: Boolean get() = handoffState is BleHandoffState.AtHome
}

private data class LocalWatchOverlay(
    val showPairingSheet: Boolean = false,
    val isScanning: Boolean = false,
    val scanResults: List<ScannedWatch> = emptyList(),
    val scanError: String? = null,
    val blePermissionDenied: Boolean = false,
    val isActionBusy: Boolean = false,
    val activeLiveMetric: LiveMetricType? = null,
    val liveMeasurementState: LiveMeasurementState? = null,
    val feedback: WatchFeedback? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class WatchViewModel(private val deps: WatchDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(WatchDependencies(container))

    private val overlayFlow = MutableStateFlow(LocalWatchOverlay())
    private val _uiState = MutableStateFlow(WatchUiState(nowEpochSeconds = deps.clock.nowEpochSeconds()))
    val uiState: StateFlow<WatchUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var liveJob: Job? = null

    init {
        observeWatchState()
    }

    private fun observeWatchState() {
        val activeUserFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            prefs.activeUserId
                ?: profiles.firstOrNull { it.isDefault }?.userId
                ?: profiles.firstOrNull()?.userId
                ?: OFFLINE_USER_ID
        }.distinctUntilChanged()

        val primaryWatchFlow = activeUserFlow.flatMapLatest { userId ->
            combine(
                deps.profileDao.observeActiveAssignments(userId),
                deps.profileDao.observeActiveDevices()
            ) { assignments, devices ->
                val byMac = devices.associateBy { it.deviceMac }
                assignments.firstNotNullOfOrNull { byMac[it.deviceMac] }
            }
        }.distinctUntilChanged()

        val deviceDetailsFlow = primaryWatchFlow.flatMapLatest { device ->
            if (device == null) {
                flowOf(DeviceBundle(null, null, emptyList(), emptyList()))
            } else {
                combine(
                    deps.dashboardDao.observeLatestBattery(device.deviceMac),
                    deps.deviceConfigDao.observeDesiredConfigs(device.deviceMac),
                    deps.deviceConfigDao.observeActualConfigs(device.deviceMac)
                ) { battery, desired, actual ->
                    DeviceBundle(device, battery, desired, actual)
                }
            }
        }

        val environmentFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.bleHandoffController.handoffState,
            deps.bleHandoffController.currentWifiSsid,
            deps.watchBleManager.bleSyncStatus
        ) { prefs, handoff, ssid, bleStatus ->
            EnvironmentSnapshot(
                lastPhoneSyncUtc = prefs.lastWatchSyncUtc,
                handoffState = handoff,
                currentWifiSsid = ssid,
                bleSyncStatus = bleStatus,
                lowBatteryAlertEnabled = prefs.lowBatteryAlertEnabled,
                lowBatteryThresholdPct = prefs.lowBatteryThresholdPct
            )
        }

        viewModelScope.launch {
            combine(deviceDetailsFlow, environmentFlow, overlayFlow) { bundle, env, overlay ->
                buildUiState(bundle, env, overlay)
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    private fun buildUiState(bundle: DeviceBundle, env: EnvironmentSnapshot, overlay: LocalWatchOverlay): WatchUiState =
        WatchUiState(
            pairedWatch = bundle.device,
            latestBattery = bundle.battery,
            handoffState = env.handoffState,
            currentWifiSsid = env.currentWifiSsid,
            bleSyncStatus = env.bleSyncStatus,
            lastPhoneSyncUtc = env.lastPhoneSyncUtc,
            nowEpochSeconds = deps.clock.nowEpochSeconds(),
            sensorSettings = buildSensorUiModel(bundle.desired, bundle.actual),
            showPairingSheet = overlay.showPairingSheet,
            isScanning = overlay.isScanning,
            scanResults = overlay.scanResults,
            scanError = overlay.scanError,
            blePermissionDenied = overlay.blePermissionDenied,
            isActionBusy = overlay.isActionBusy,
            activeLiveMetric = overlay.activeLiveMetric,
            liveMeasurementState = overlay.liveMeasurementState,
            feedback = overlay.feedback,
            lowBatteryAlertEnabled = env.lowBatteryAlertEnabled,
            lowBatteryThresholdPct = env.lowBatteryThresholdPct
        )

    private fun buildSensorUiModel(
        desiredList: List<DesiredDeviceConfigEntity>,
        actualList: List<DeviceConfigEntity>
    ): WatchSensorSettingsUiModel {
        val desiredMap = desiredList.associateBy { it.configKey }
        val actualMap = actualList.associateBy { it.configKey }

        fun hrEntry(): SensorItemUiModel {
            val d = desiredMap[SensorConfigCodecs.CONFIG_KEY_HR]
            val a = actualMap[SensorConfigCodecs.CONFIG_KEY_HR]
            val parsed = SensorConfigCodecs.parseHrConfigJson(d?.configJson)
                ?: SensorConfigCodecs.parseHrConfigJson(a?.configJson)
            return SensorItemUiModel(
                configKey = SensorConfigCodecs.CONFIG_KEY_HR,
                enabled = parsed?.enabled ?: true,
                intervalMin = parsed?.intervalMin ?: 10,
                status = SensorConfigCodecs.computeConfigStatus(
                    configKey = SensorConfigCodecs.CONFIG_KEY_HR,
                    desiredJson = d?.configJson,
                    actualJson = a?.configJson,
                    desiredUpdatedUtc = d?.updatedUtc,
                    appliedUtc = d?.appliedUtc
                )
            )
        }

        fun simpleEntry(key: String): SensorItemUiModel {
            val d = desiredMap[key]
            val a = actualMap[key]
            val parsed = SensorConfigCodecs.parseSimpleConfigJson(d?.configJson)
                ?: SensorConfigCodecs.parseSimpleConfigJson(a?.configJson)
            return SensorItemUiModel(
                configKey = key,
                enabled = parsed?.enabled ?: false,
                intervalMin = parsed?.intervalMin,
                status = SensorConfigCodecs.computeConfigStatus(
                    configKey = key,
                    desiredJson = d?.configJson,
                    actualJson = a?.configJson,
                    desiredUpdatedUtc = d?.updatedUtc,
                    appliedUtc = d?.appliedUtc
                )
            )
        }

        return WatchSensorSettingsUiModel(
            hrContinuous = hrEntry(),
            spo2Timed = simpleEntry(SensorConfigCodecs.CONFIG_KEY_SPO2),
            stressContinuous = simpleEntry(SensorConfigCodecs.CONFIG_KEY_STRESS),
            hrvContinuous = simpleEntry(SensorConfigCodecs.CONFIG_KEY_HRV)
        )
    }

    fun openPairingSheet() {
        overlayFlow.update {
            it.copy(showPairingSheet = true, scanError = null, blePermissionDenied = false)
        }
    }

    fun dismissPairingSheet() {
        stopBleScan()
        overlayFlow.update { it.copy(showPairingSheet = false, scanError = null) }
    }

    fun startBleScan() {
        scanJob?.cancel()
        val foundByMac = linkedMapOf<String, ScannedWatch>()
        overlayFlow.update {
            it.copy(isScanning = true, scanResults = emptyList(), scanError = null, blePermissionDenied = false)
        }
        scanJob = viewModelScope.launch {
            runCatching {
                deps.watchScanner.scan().collect { scanned ->
                    if (shouldReplaceScannedWatch(foundByMac[scanned.deviceMac], scanned)) {
                        foundByMac[scanned.deviceMac] = scanned
                        val sorted = foundByMac.values.sortedWith(
                            compareByDescending<ScannedWatch> { it.isLikelyWatch }.thenByDescending { it.rssi }
                        )
                        overlayFlow.update { it.copy(scanResults = sorted) }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                overlayFlow.update {
                    it.copy(isScanning = false, scanError = err.message ?: "BLE scan failed.")
                }
            }
        }
    }

    private fun shouldReplaceScannedWatch(prev: ScannedWatch?, candidate: ScannedWatch): Boolean =
        prev == null || candidate.rssi > prev.rssi || (prev.name == null && candidate.name != null)

    fun stopBleScan() {
        scanJob?.cancel()
        scanJob = null
        overlayFlow.update { it.copy(isScanning = false) }
    }

    fun onBlePermissionDenied() {
        stopBleScan()
        overlayFlow.update {
            it.copy(
                blePermissionDenied = true,
                isScanning = false,
                feedback = if (it.showPairingSheet) {
                    it.feedback
                } else {
                    WatchFeedback.Error("Bluetooth permission is required to talk to the watch.")
                }
            )
        }
    }

    fun pairScannedWatch(watch: ScannedWatch) {
        stopBleScan()
        viewModelScope.launch {
            deps.watchBleManager.pairWatch(watch)
            overlayFlow.update { it.copy(showPairingSheet = false, scanResults = emptyList()) }
        }
    }

    fun findWatch() {
        viewModelScope.launch {
            overlayFlow.update { it.copy(isActionBusy = true, feedback = null) }
            val res = deps.watchBleManager.findWatch()
            val feedback = res.fold(
                onSuccess = { WatchFeedback.FindWatchSent },
                onFailure = { err -> WatchFeedback.Error(err.message ?: "Find Watch failed.") }
            )
            overlayFlow.update { it.copy(isActionBusy = false, feedback = feedback) }
        }
    }

    fun updateHrConfig(enabled: Boolean, intervalMin: Int) {
        viewModelScope.launch {
            val outcome = deps.watchBleManager.applySensorConfig(
                SensorConfigUpdate.HrContinuous(enabled = enabled, intervalMin = intervalMin)
            )
            overlayFlow.update { it.copy(feedback = mapConfigOutcome(outcome)) }
        }
    }

    fun updateSimpleSensorConfig(configKey: String, enabled: Boolean) {
        viewModelScope.launch {
            val outcome = deps.watchBleManager.applySensorConfig(
                SensorConfigUpdate.SimpleToggle(configKey = configKey, enabled = enabled)
            )
            overlayFlow.update { it.copy(feedback = mapConfigOutcome(outcome)) }
        }
    }

    private fun mapConfigOutcome(outcome: SensorApplyOutcome): WatchFeedback? = when (outcome) {
        SensorApplyOutcome.QUEUED_FOR_HOME_SERVER -> WatchFeedback.ConfigQueuedHome
        SensorApplyOutcome.APPLIED_OVER_BLE -> WatchFeedback.ConfigAppliedBle
        SensorApplyOutcome.QUEUED_OFFLINE -> WatchFeedback.ConfigQueuedOffline
        SensorApplyOutcome.NO_WATCH_PAIRED -> null
    }

    fun startLiveMeasurement(metricType: LiveMetricType) {
        liveJob?.cancel()
        overlayFlow.update {
            it.copy(
                activeLiveMetric = metricType,
                liveMeasurementState = LiveMeasurementState.Connecting(metricType)
            )
        }
        liveJob = viewModelScope.launch {
            deps.watchBleManager.startLiveMeasurement(metricType).collect { state ->
                overlayFlow.update { it.copy(liveMeasurementState = state) }
            }
        }
    }

    fun stopLiveMeasurement() {
        liveJob?.cancel()
        liveJob = null
        overlayFlow.update { it.copy(activeLiveMetric = null, liveMeasurementState = null) }
    }

    fun dismissFeedback() {
        overlayFlow.update { it.copy(feedback = null) }
    }

    fun setLowBatteryAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            deps.preferencesRepository.setLowBatteryAlertEnabled(enabled)
        }
    }

    fun setLowBatteryThresholdPct(thresholdPct: Int) {
        viewModelScope.launch {
            deps.preferencesRepository.setLowBatteryThresholdPct(thresholdPct)
        }
    }

    override fun onCleared() {
        super.onCleared()
        scanJob?.cancel()
        liveJob?.cancel()
    }

    private data class DeviceBundle(
        val device: DeviceEntity?,
        val battery: BatteryReadingEntity?,
        val desired: List<DesiredDeviceConfigEntity>,
        val actual: List<DeviceConfigEntity>
    )

    private data class EnvironmentSnapshot(
        val lastPhoneSyncUtc: Long?,
        val handoffState: BleHandoffState,
        val currentWifiSsid: String?,
        val bleSyncStatus: BleSyncStatus,
        val lowBatteryAlertEnabled: Boolean,
        val lowBatteryThresholdPct: Int
    )
}
