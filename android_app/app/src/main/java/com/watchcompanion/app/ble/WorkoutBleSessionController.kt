package com.watchcompanion.app.ble

import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.LiveWorkoutTelemetryParser
import com.watchcompanion.app.ble.protocol.WorkoutAction
import com.watchcompanion.app.ble.protocol.WorkoutControlCommand
import com.watchcompanion.app.ble.protocol.WorkoutSportType
import com.watchcompanion.app.ble.protocol.zepp.GdspCodecs
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.WatchProtocolClient
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.dao.BleSyncQueryDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.domain.HrZoneCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class WorkoutBleConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class LiveHrPoint(val timestampSec: Long, val bpm: Int)

data class LiveWorkoutState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val sessionClientUuid: String? = null,
    val sportType: Int = WorkoutSportType.WORKOUT,
    val connectionState: WorkoutBleConnectionState = WorkoutBleConnectionState.DISCONNECTED,
    val bpm: Int? = null,
    val hrZone: Int? = null,
    val maxHr: Int = 190,
    val steps: Int? = null,
    val distanceM: Int? = null,
    val watchCaloriesKcal: Int? = null,
    val elapsedSec: Int = 0,
    val hrHistory: List<LiveHrPoint> = emptyList()
)

data class WorkoutBleSessionDependencies(
    val profileDao: ProfileDao,
    val bleSyncQueryDao: BleSyncQueryDao,
    val workoutDao: WorkoutDao,
    val bleHandoffController: BleHandoffController,
    val transportFactory: GattTransportFactory,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val scope: CoroutineScope,
    val onServiceStateChange: (Boolean) -> Unit = {}
)

/**
 * Manages live `0x77`/`0x78` workout BLE streaming, 5s HR sample Room persistence,
 * exponential-backoff reconnects, and `BleHandoffController` active-workout priority.
 */
@Suppress("TooManyFunctions")
class WorkoutBleSessionController(private val deps: WorkoutBleSessionDependencies) {
    private val _state = MutableStateFlow(LiveWorkoutState())
    val state: StateFlow<LiveWorkoutState> = _state.asStateFlow()

    private val transportMutex = Mutex()
    private var activeTransport: GattTransport? = null
    private var activeClient: WatchProtocolClient? = null
    private var sessionJob: Job? = null
    private var tickerJob: Job? = null

    @Volatile
    private var isStopping: Boolean = false

    @Volatile
    private var lastSampleSavedTsUtc: Long? = null

    @Volatile
    private var activeUserId: Long? = null

    @Volatile
    private var activeSessionUuid: String? = null

    @Volatile
    private var activeSportType: Int = WorkoutSportType.WORKOUT

    @Volatile
    private var activeMaxHr: Int = 190

    @Volatile
    private var sessionStartEpochSec: Long = 0L

    fun startSession(
        userId: Long,
        sessionClientUuid: String,
        sportType: Int = WorkoutSportType.WORKOUT,
        birthYear: Int? = null,
        initialElapsedSec: Int = 0
    ) {
        if (_state.value.isActive && activeSessionUuid == sessionClientUuid) return
        sessionJob?.cancel()
        tickerJob?.cancel()

        isStopping = false
        lastSampleSavedTsUtc = null
        activeUserId = userId
        activeSessionUuid = sessionClientUuid
        activeSportType = sportType
        activeMaxHr = HrZoneCalculator.computeMaxHr(birthYear)
        sessionStartEpochSec = deps.clock.nowEpochSeconds() - initialElapsedSec.coerceAtLeast(0)

        deps.bleHandoffController.setActiveWorkoutOverride(true)
        _state.value = LiveWorkoutState(
            isActive = true,
            isPaused = false,
            sessionClientUuid = sessionClientUuid,
            sportType = sportType,
            connectionState = WorkoutBleConnectionState.CONNECTING,
            maxHr = activeMaxHr,
            elapsedSec = initialElapsedSec.coerceAtLeast(0)
        )
        deps.onServiceStateChange(true)

        startElapsedTicker()
        sessionJob = deps.scope.launch(deps.dispatchers.io) {
            runStreamingLoop(userId, sessionClientUuid, sportType)
        }
    }

    suspend fun pauseSession() {
        if (!_state.value.isActive) return
        _state.update { it.copy(isPaused = true) }
        sendControlAction(WorkoutAction.PAUSE)
    }

    suspend fun resumeSession() {
        if (!_state.value.isActive) return
        _state.update { it.copy(isPaused = false) }
        sendControlAction(WorkoutAction.RESUME)
    }

    suspend fun stopSession() {
        if (!_state.value.isActive && sessionJob == null) {
            deps.bleHandoffController.setActiveWorkoutOverride(false)
            return
        }
        isStopping = true
        val sportType = activeSportType
        try {
            withContext(NonCancellable + deps.dispatchers.io) {
                transportMutex.withLock {
                    runCatching {
                        activeClient?.send16bFireAndForget(
                            BleConstants.CMD_WORKOUT_CONTROL,
                            WorkoutControlCommand.buildPayload(WorkoutAction.STOP, sportType)
                        )
                    }
                    runCatching { activeTransport?.disconnect() }
                    activeClient = null
                    activeTransport = null
                }
            }
        } finally {
            tickerJob?.cancel()
            tickerJob = null
            sessionJob?.cancel()
            sessionJob = null
            activeUserId = null
            activeSessionUuid = null
            deps.bleHandoffController.setActiveWorkoutOverride(false)
            _state.value = LiveWorkoutState()
            deps.onServiceStateChange(false)
            isStopping = false
        }
    }

    private suspend fun sendControlAction(action: WorkoutAction) {
        val sportType = activeSportType
        withContext(deps.dispatchers.io) {
            transportMutex.withLock {
                runCatching {
                    activeClient?.send16bFireAndForget(
                        BleConstants.CMD_WORKOUT_CONTROL,
                        WorkoutControlCommand.buildPayload(action, sportType)
                    )
                }
            }
        }
    }

    private fun startElapsedTicker() {
        tickerJob?.cancel()
        tickerJob = deps.scope.launch(deps.dispatchers.default) {
            while (isActive && _state.value.isActive) {
                delay(TICK_MS)
                if (!_state.value.isPaused) {
                    val elapsed = (deps.clock.nowEpochSeconds() - sessionStartEpochSec).toInt().coerceAtLeast(0)
                    _state.update { it.copy(elapsedSec = elapsed) }
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun runStreamingLoop(userId: Long, sessionUuid: String, sportType: Int) {
        var backoffMs = INITIAL_BACKOFF_MS
        while (!isStopping && _state.value.isActive) {
            val device = resolveActiveWatch(userId)
            if (device == null) {
                _state.update { it.copy(connectionState = WorkoutBleConnectionState.DISCONNECTED, bpm = null) }
                return
            }

            val transport = deps.transportFactory.create()
            try {
                transport.connect(device.deviceMac, device.name)
                val client = WatchProtocolClient(transport)
                transportMutex.withLock {
                    activeTransport = transport
                    activeClient = client
                }
                backoffMs = INITIAL_BACKOFF_MS
                _state.update { it.copy(connectionState = WorkoutBleConnectionState.CONNECTED) }

                coroutineScope {
                    val isHelioStrap = device.driverId == ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP
                    if (isHelioStrap) {
                        transport.enableNotifications(
                            ZeppConstants.STD_HRS_SERVICE_UUID,
                            ZeppConstants.CHAR_STD_HR_LIVE,
                            true
                        )
                        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
                            transport.notifications
                                .filter { it.characteristicUuid == ZeppConstants.CHAR_STD_HR_LIVE }
                                .collect { note ->
                                    handleBleHrsNotification(userId, sessionUuid, note.payload)
                                }
                        }
                        collectJob.join()
                    } else {
                        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
                            transport.notifications
                                .filter { it.characteristicUuid == BleConstants.UART_NOTIFY_UUID }
                                .collect { note ->
                                    handleNotification(userId, sessionUuid, note.payload)
                                }
                        }

                        val initialAction = if (_state.value.isPaused) WorkoutAction.PAUSE else WorkoutAction.START
                        client.send16bFireAndForget(
                            BleConstants.CMD_WORKOUT_CONTROL,
                            WorkoutControlCommand.buildPayload(initialAction, sportType)
                        )
                        collectJob.join()
                    }
                }

                // Notifications flow completed unexpectedly -> treat as disconnect unless stopping
                if (!isStopping && _state.value.isActive) {
                    _state.update { it.copy(connectionState = WorkoutBleConnectionState.RECONNECTING, bpm = null) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                if (!isStopping && _state.value.isActive) {
                    _state.update { it.copy(connectionState = WorkoutBleConnectionState.RECONNECTING, bpm = null) }
                }
            } finally {
                withContext(NonCancellable) {
                    transportMutex.withLock {
                        if (activeTransport === transport) {
                            activeClient = null
                            activeTransport = null
                        }
                        runCatching { transport.disconnect() }
                    }
                }
            }

            if (!isStopping && _state.value.isActive) {
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    private suspend fun handleBleHrsNotification(userId: Long, sessionUuid: String, payload: ByteArray) {
        val sample = GdspCodecs.decodeBleHeartRate0x2A37(payload) ?: return
        val nowUtc = deps.clock.nowEpochSeconds()
        val zone = HrZoneCalculator.computeZone(sample.bpm, activeMaxHr)
        _state.update { current ->
            val updatedHistory = (current.hrHistory + LiveHrPoint(nowUtc, sample.bpm)).takeLast(MAX_HISTORY_POINTS)
            current.copy(
                connectionState = WorkoutBleConnectionState.CONNECTED,
                bpm = sample.bpm,
                hrZone = zone,
                hrHistory = updatedHistory
            )
        }
        val lastSaved = lastSampleSavedTsUtc
        if (lastSaved == null || nowUtc - lastSaved >= HR_SAMPLE_CADENCE_SEC) {
            lastSampleSavedTsUtc = nowUtc
            deps.workoutDao.insertHrSamplesIgnore(
                listOf(
                    WorkoutHrSampleEntity(
                        userId = userId,
                        sessionClientUuid = sessionUuid,
                        measuredTsUtc = nowUtc,
                        bpm = sample.bpm,
                        hrZone = zone,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            )
        }
    }

    private suspend fun handleNotification(userId: Long, sessionUuid: String, payload: ByteArray) {
        val telemetry = LiveWorkoutTelemetryParser.parseFrame(payload) ?: return
        val nowUtc = deps.clock.nowEpochSeconds()
        val validBpm = telemetry.heartRateBpm.takeIf { it > 0 }
        val zone = validBpm?.let { HrZoneCalculator.computeZone(it, activeMaxHr) }

        _state.update { current ->
            val updatedHistory = if (validBpm != null) {
                (current.hrHistory + LiveHrPoint(nowUtc, validBpm)).takeLast(MAX_HISTORY_POINTS)
            } else {
                current.hrHistory
            }
            current.copy(
                connectionState = WorkoutBleConnectionState.CONNECTED,
                bpm = validBpm,
                hrZone = zone,
                steps = telemetry.steps,
                distanceM = telemetry.distanceM,
                watchCaloriesKcal = telemetry.caloriesKcal,
                hrHistory = updatedHistory
            )
        }

        if (validBpm != null) {
            val lastSaved = lastSampleSavedTsUtc
            if (lastSaved == null || nowUtc - lastSaved >= HR_SAMPLE_CADENCE_SEC) {
                lastSampleSavedTsUtc = nowUtc
                deps.workoutDao.insertHrSamplesIgnore(
                    listOf(
                        WorkoutHrSampleEntity(
                            userId = userId,
                            sessionClientUuid = sessionUuid,
                            measuredTsUtc = nowUtc,
                            bpm = validBpm,
                            hrZone = zone,
                            syncState = SyncState.PENDING_PUSH
                        )
                    )
                )
            }
        }
    }

    private suspend fun resolveActiveWatch(userId: Long): DeviceEntity? {
        val assignments = deps.bleSyncQueryDao.getActiveAssignments(userId)
        for (assignment in assignments) {
            val dev = deps.profileDao.getDevice(assignment.deviceMac)
            if (dev != null && !dev.isArchived) {
                return dev
            }
        }
        return null
    }

    companion object {
        const val HR_SAMPLE_CADENCE_SEC = 5L
        private const val TICK_MS = 1_000L
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val MAX_HISTORY_POINTS = 180
    }
}
