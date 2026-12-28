package com.watchcompanion.app.ble

import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.core.DefaultCoroutineDispatchers
import com.watchcompanion.app.core.SystemClock
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.notifications.BatteryAlertNotifier
import com.watchcompanion.app.notifications.NoOpBatteryAlertNotifier
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope

data class WatchBleManagerDependencies(
    val database: WatchDatabase,
    val preferencesRepository: PreferencesRepository,
    val syncCoordinator: SyncCoordinator,
    val bleHandoffController: BleHandoffController,
    val transportFactory: GattTransportFactory,
    val applicationScope: CoroutineScope,
    val clock: Clock = SystemClock(),
    val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers(),
    val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() },
    val batteryAlertNotifier: BatteryAlertNotifier = NoOpBatteryAlertNotifier,
    val secureTokenStore: SecureTokenStore? = null
)

sealed interface BleSyncStatus {
    data object Idle : BleSyncStatus
    data class Connecting(val deviceMac: String) : BleSyncStatus
    data class Syncing(val domain: String) : BleSyncStatus
    data class Synced(val syncedAtUtc: Long, val updatedRows: Int) : BleSyncStatus
    data object PausedAtHome : BleSyncStatus
    data class Error(val message: String, val isPermissionError: Boolean = false) : BleSyncStatus
}

sealed interface BleSyncResult {
    data class Completed(
        val syncedAtUtc: Long,
        val updatedRows: Int,
        val domainErrors: Map<String, String> = emptyMap()
    ) : BleSyncResult

    data object SkippedAtHome : BleSyncResult
    data object NoWatchPaired : BleSyncResult
    data class Failed(val message: String, val isPermissionError: Boolean = false) : BleSyncResult
}

sealed interface LiveMeasurementState {
    val metricType: LiveMetricType

    data class Connecting(override val metricType: LiveMetricType) : LiveMeasurementState
    data class Measuring(override val metricType: LiveMetricType, val elapsedSec: Int) : LiveMeasurementState
    data class Reading(override val metricType: LiveMetricType, val value: Int, val elapsedSec: Int) :
        LiveMeasurementState

    data class NotWorn(override val metricType: LiveMetricType, val elapsedSec: Int) : LiveMeasurementState
    data class DeviceError(override val metricType: LiveMetricType, val elapsedSec: Int) : LiveMeasurementState
    data class Error(
        override val metricType: LiveMetricType,
        val message: String,
        val isPermissionError: Boolean = false
    ) : LiveMeasurementState
}

sealed interface SensorConfigUpdate {
    data class HrContinuous(
        val enabled: Boolean,
        val intervalMin: Int,
        val lowHrThreshold: Int = 0,
        val highHrThreshold: Int = 0,
        val warningSwitch: Int = 0
    ) : SensorConfigUpdate

    data class SimpleToggle(val configKey: String, val enabled: Boolean) : SensorConfigUpdate

    data class HelioDynamic(
        val configKey: String,
        val configJson: String,
        val fieldId: Int? = null,
        val ftype: Int? = null,
        val value: Any? = null
    ) : SensorConfigUpdate
}

enum class SensorApplyOutcome {
    QUEUED_FOR_HOME_SERVER,
    APPLIED_OVER_BLE,
    QUEUED_OFFLINE,
    NO_WATCH_PAIRED
}

internal data class DomainUpsertStats(val validRecords: Int, val inserted: Int, val updated: Int, val unchanged: Int) {
    val changedCount: Int get() = inserted + updated
}

internal fun shouldStopAutoWalk(
    dayOffset: Int,
    targetDateIso: String,
    latestDbDateIso: String?,
    stats: DomainUpsertStats
): Boolean {
    if (dayOffset < 1) return false
    if (stats.validRecords > 0 && stats.inserted == 0 && stats.updated == 0) return true
    if (latestDbDateIso != null && targetDateIso <= latestDbDateIso && stats.validRecords == 0) return true
    return false
}
