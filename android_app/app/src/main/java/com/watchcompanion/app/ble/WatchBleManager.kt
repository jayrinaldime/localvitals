package com.watchcompanion.app.ble

import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.HrSensorConfig
import com.watchcompanion.app.ble.protocol.LiveErrorStatus
import com.watchcompanion.app.ble.protocol.LiveMeasurementCodec
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.protocol.Packet16
import com.watchcompanion.app.ble.protocol.PrimaryCapabilities
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.protocol.SimpleSensorConfig
import com.watchcompanion.app.ble.protocol.SystemCodecs
import com.watchcompanion.app.ble.protocol.WatchTimestamps
import com.watchcompanion.app.ble.protocol.hexToByteArray
import com.watchcompanion.app.ble.protocol.toHexString
import com.watchcompanion.app.ble.transport.BlePermissionException
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.ble.transport.WatchProtocolClient
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SyncState
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * High-level orchestrator for `HK13_XXXX` pairing, incremental watch sync -> Room -> server push,
 * Find Watch (`0x50`/`0x72`), Sensor Config reconciliation, Live Measurements (`0x69`/`0x6A`),
 * and Home Wi-Fi / LAN ownership handoff via [BleHandoffController].
 */
class WatchBleManager(private val deps: WatchBleManagerDependencies) {
    private val database get() = deps.database
    private val preferencesRepository get() = deps.preferencesRepository
    private val syncCoordinator get() = deps.syncCoordinator
    private val bleHandoffController get() = deps.bleHandoffController
    private val transportFactory get() = deps.transportFactory
    private val clock get() = deps.clock
    private val dispatchers get() = deps.dispatchers
    private val zoneIdProvider get() = deps.zoneIdProvider

    private val bleMutex = Mutex()
    private val _bleSyncStatus = MutableStateFlow<BleSyncStatus>(BleSyncStatus.Idle)
    val bleSyncStatus: StateFlow<BleSyncStatus> = _bleSyncStatus.asStateFlow()

    suspend fun pairWatch(scanned: ScannedWatch): DeviceEntity = withContext(dispatchers.io) {
        val mac = BleConstants.normalizeMac(scanned.deviceMac)
        val now = clock.nowEpochSeconds()
        val profileDao = database.profileDao()
        val activeUserId = resolveOwnerUserId()

        val existing = profileDao.getDevice(mac)
        val device = DeviceEntity(
            deviceMac = mac,
            name = scanned.name ?: existing?.name ?: DEFAULT_WATCH_NAME,
            osBleAddress = mac,
            firmwareRev = existing?.firmwareRev,
            hardwareRev = existing?.hardwareRev,
            capPrimaryHex = existing?.capPrimaryHex,
            capExtendedHex = existing?.capExtendedHex,
            capabilitiesJson = existing?.capabilitiesJson,
            isArchived = false,
            firstSeenUtc = existing?.firstSeenUtc ?: now,
            lastSeenUtc = now,
            lastServerWatchSyncUtc = existing?.lastServerWatchSyncUtc,
            driverId = scanned.driverId,
            configSchemaJson = existing?.configSchemaJson,
            syncIntervalMinutes = existing?.syncIntervalMinutes
        )
        profileDao.upsertDevice(device)
        profileDao.upsertDeviceAssignment(
            DeviceAssignmentEntity(
                userId = activeUserId,
                deviceMac = mac,
                label = scanned.name,
                priority = 100,
                assignedAtUtc = now,
                isActive = true,
                syncState = SyncState.PENDING_PUSH
            )
        )
        if (activeUserId > 0L) {
            syncCoordinator.triggerForegroundSync()
        }
        device
    }

    suspend fun syncWatch(forceOverride: Boolean = false, triggerServerSync: Boolean = true): BleSyncResult =
        withContext(dispatchers.io) {
            val handoff = bleHandoffController.evaluateHandoff()
            if (handoff is BleHandoffState.AtHome && !forceOverride) {
                _bleSyncStatus.value = BleSyncStatus.PausedAtHome
                return@withContext BleSyncResult.SkippedAtHome
            }

            val (userId, device) = resolveActiveWatch() ?: run {
                _bleSyncStatus.value = BleSyncStatus.Idle
                return@withContext BleSyncResult.NoWatchPaired
            }

            bleMutex.withLock {
                runBleSyncLocked(userId, device, handoff, triggerServerSync)
            }
        }

    private suspend fun runBleSyncLocked(
        userId: Long,
        device: DeviceEntity,
        handoff: BleHandoffState,
        triggerServerSync: Boolean
    ): BleSyncResult {
        val transport = transportFactory.create()
        val domainErrors = linkedMapOf<String, String>()
        var updatedRows = 0

        return try {
            runCatching {
                _bleSyncStatus.value = BleSyncStatus.Connecting(device.deviceMac)
                transport.connect(device.deviceMac, device.name)
                val client = WatchProtocolClient(transport)

                val nowUtc = clock.nowEpochSeconds()
                val zoneId = zoneIdProvider()
                val nowZoned = Instant.ofEpochSecond(nowUtc).atZone(zoneId)
                val anchorDate = nowZoned.toLocalDate()
                val tzOffsetMin = nowZoned.offset.totalSeconds / 60

                _bleSyncStatus.value = BleSyncStatus.Syncing("device_info")
                val hwInfo = client.readDeviceInfo()
                val extResp = runCatching { client.send16bSingle(BleConstants.CMD_CAPS_EXT) }.getOrNull()
                updatedRows += readAndSaveBattery(client, device.deviceMac, nowUtc, domainErrors)

                val syncer = WatchBleDomainSyncer(
                    database = database,
                    userId = userId,
                    deviceMac = device.deviceMac,
                    anchorDate = anchorDate,
                    tzOffsetMin = tzOffsetMin,
                    nowUtc = nowUtc
                )

                val cachedPrimaryCaps = device.capPrimaryHex?.let { hex ->
                    runCatching { SystemCodecs.parsePrimaryCaps(hex.hexToByteArray()) }.getOrNull()
                }

                // Pull pending watch history BEFORE sending 0x01 time sync so timezone travel shifts
                // cannot misalign stored intraday slots before they are downloaded.
                updatedRows += runDomain("daily_summary", domainErrors) { syncer.syncDailySummary(client) }
                updatedRows += runDomain("activity_15m", domainErrors) { syncer.syncActivity15m(client) }
                updatedRows += runDomain("hr_5m", domainErrors) { syncer.syncHeartRate(client) }
                updatedRows += runDomain("sleep", domainErrors) { syncer.syncSleep(client, cachedPrimaryCaps) }
                updatedRows += runDomain("spo2", domainErrors) { syncer.syncSpo2(client) }
                updatedRows += runDomain("stress_30m", domainErrors) { syncer.syncStress(client) }
                updatedRows += runDomain("hrv_30m", domainErrors) { syncer.syncHrv(client) }
                val primaryCaps = syncTimeAfterHistory(client, nowZoned, domainErrors)
                updatedRows += runDomain("configs", domainErrors) { syncer.reconcileConfigs(client) }

                database.profileDao().upsertDevice(
                    device.copy(
                        firmwareRev = hwInfo.firmwareRev ?: device.firmwareRev,
                        hardwareRev = hwInfo.hardwareRev ?: device.hardwareRev,
                        capPrimaryHex = primaryCaps.first ?: device.capPrimaryHex,
                        capExtendedHex = extResp?.payload14?.toHexString() ?: device.capExtendedHex,
                        lastSeenUtc = nowUtc
                    )
                )
                preferencesRepository.setLastWatchSyncUtc(nowUtc)
                _bleSyncStatus.value = BleSyncStatus.Synced(syncedAtUtc = nowUtc, updatedRows = updatedRows)

                if (triggerServerSync && (handoff is BleHandoffState.AtHome || handoff is BleHandoffState.AwayOnline)) {
                    syncCoordinator.triggerForegroundSync()
                }
                BleSyncResult.Completed(syncedAtUtc = nowUtc, updatedRows = updatedRows, domainErrors = domainErrors)
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                val isPerm = err is BlePermissionException
                val msg = err.message ?: if (isPerm) "Bluetooth permission required." else "Watch BLE sync failed."
                _bleSyncStatus.value = BleSyncStatus.Error(msg, isPermissionError = isPerm)
                BleSyncResult.Failed(msg, isPermissionError = isPerm)
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { transport.disconnect() }
            }
        }
    }

    private suspend fun syncTimeAfterHistory(
        client: WatchProtocolClient,
        nowZoned: ZonedDateTime,
        domainErrors: MutableMap<String, String>
    ): Pair<String?, PrimaryCapabilities?> {
        _bleSyncStatus.value = BleSyncStatus.Syncing("time_sync")
        return runCatching {
            val resp01 = client.send16bSingle(
                BleConstants.CMD_SET_TIME,
                SystemCodecs.buildSetTimePayload(nowZoned)
            )
            val hex = resp01.payload14.toHexString()
            val caps = SystemCodecs.parsePrimaryCaps(resp01.payload14)
            hex to caps
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            domainErrors["time_sync"] = err.message ?: "Time sync failed"
            null to null
        }
    }

    private suspend fun readAndSaveBattery(
        client: WatchProtocolClient,
        deviceMac: String,
        nowUtc: Long,
        domainErrors: MutableMap<String, String>
    ): Int {
        _bleSyncStatus.value = BleSyncStatus.Syncing("battery")
        return runCatching {
            val resp = client.send16bSingle(BleConstants.CMD_BATTERY)
            val parsed = SystemCodecs.parseBatteryResponse(deviceMac, resp.payload14, nowUtc)
            val latest = database.bleSyncQueryDao().getLatestBattery(deviceMac)
            val savedRows = if (latest != null &&
                latest.levelPct == parsed.levelPct &&
                latest.isCharging == parsed.isCharging
            ) {
                0
            } else {
                database.telemetryDao().upsertBatteryReadings(
                    listOf(
                        BatteryReadingEntity(
                            deviceMac = deviceMac,
                            recordedTsUtc = parsed.recordedTsUtc,
                            levelPct = parsed.levelPct,
                            isCharging = parsed.isCharging,
                            source = parsed.source,
                            syncState = SyncState.PENDING_PUSH
                        )
                    )
                )
                1
            }
            deps.batteryAlertNotifier.onBatteryReading(parsed.levelPct, parsed.isCharging)
            savedRows
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            domainErrors["battery"] = err.message ?: "Battery read failed"
            0
        }
    }

    private suspend inline fun runDomain(domain: String, errors: MutableMap<String, String>, block: () -> Int): Int {
        _bleSyncStatus.value = BleSyncStatus.Syncing(domain)
        return runCatching { block() }.getOrElse { err ->
            if (err is CancellationException) throw err
            errors[domain] = err.message ?: "$domain failed"
            0
        }
    }

    suspend fun findWatch(): Result<Unit> = withContext(dispatchers.io) {
        val (_, device) = resolveActiveWatch()
            ?: return@withContext Result.failure(IllegalStateException("No paired watch found"))
        bleMutex.withLock {
            val transport = transportFactory.create()
            try {
                runCatching {
                    transport.connect(device.deviceMac, device.name)
                    val client = WatchProtocolClient(transport)
                    val primaryResult = runCatching {
                        client.send16bFireAndForget(BleConstants.CMD_FIND_DEVICE, SystemCodecs.buildFindDevicePayload())
                    }
                    if (primaryResult.isFailure) {
                        val err = primaryResult.exceptionOrNull()
                        if (err is CancellationException) throw err
                        val notifyPayloads = SystemCodecs.buildNotificationPayloads("Find Watch")
                        for (pkt in notifyPayloads) {
                            client.send16bSingle(BleConstants.CMD_NOTIFICATION_PUSH, pkt)
                        }
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }
            } finally {
                withContext(NonCancellable) {
                    runCatching { transport.disconnect() }
                }
            }
        }
    }

    suspend fun applySensorConfig(update: SensorConfigUpdate): SensorApplyOutcome = withContext(dispatchers.io) {
        val (_, device) = resolveActiveWatch() ?: return@withContext SensorApplyOutcome.NO_WATCH_PAIRED
        val nowUtc = clock.nowEpochSeconds()
        val (configKey, configJson) = encodeDesiredConfig(update)

        database.deviceConfigDao().upsertDesiredConfig(
            DesiredDeviceConfigEntity(
                deviceMac = device.deviceMac,
                configKey = configKey,
                configJson = configJson,
                appliedUtc = null,
                updatedUtc = nowUtc,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
        )

        val handoff = bleHandoffController.evaluateHandoff()
        if (handoff is BleHandoffState.AtHome) {
            syncCoordinator.triggerForegroundSync()
            return@withContext SensorApplyOutcome.QUEUED_FOR_HOME_SERVER
        }

        val bleApplied = bleMutex.withLock {
            writeConfigOverBleLocked(device, configKey, update, nowUtc)
        }
        if (handoff is BleHandoffState.AwayOnline) {
            syncCoordinator.triggerForegroundSync()
        }
        if (bleApplied) SensorApplyOutcome.APPLIED_OVER_BLE else SensorApplyOutcome.QUEUED_OFFLINE
    }

    private suspend fun writeConfigOverBleLocked(
        device: DeviceEntity,
        configKey: String,
        update: SensorConfigUpdate,
        nowUtc: Long
    ): Boolean {
        val transport = transportFactory.create()
        return try {
            transport.connect(device.deviceMac, device.name)
            val client = WatchProtocolClient(transport)
            val (actualJson, rawHex) = sendAndConfirmSensorConfig(client, update)
            database.deviceConfigDao().upsertActualConfig(
                DeviceConfigEntity(
                    deviceMac = device.deviceMac,
                    configKey = configKey,
                    configJson = actualJson,
                    rawHex = rawHex,
                    updatedUtc = nowUtc,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            database.deviceConfigDao().markDesiredConfigApplied(device.deviceMac, configKey, nowUtc)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        } finally {
            withContext(NonCancellable) {
                runCatching { transport.disconnect() }
            }
        }
    }

    private suspend fun sendAndConfirmSensorConfig(
        client: WatchProtocolClient,
        update: SensorConfigUpdate
    ): Pair<String, String> {
        val readPayload = SensorConfigCodecs.buildReadPayload()
        return when (update) {
            is SensorConfigUpdate.HrContinuous -> {
                val cfg = HrSensorConfig(
                    enabled = update.enabled,
                    intervalMin = update.intervalMin,
                    lowHrThreshold = update.lowHrThreshold,
                    highHrThreshold = update.highHrThreshold,
                    warningSwitch = update.warningSwitch
                )
                client.send16bSingle(BleConstants.CMD_HR_CONFIG, SensorConfigCodecs.buildHrConfigWrite(cfg))
                val resp = client.send16bSingle(BleConstants.CMD_HR_CONFIG, readPayload)
                val parsed = SensorConfigCodecs.parseHrConfig(resp.payload14)
                SensorConfigCodecs.hrConfigToJson(parsed) to parsed.rawHex
            }
            is SensorConfigUpdate.SimpleToggle -> {
                val (cmdId, writeBytes) = when (update.configKey) {
                    SensorConfigCodecs.CONFIG_KEY_SPO2 ->
                        BleConstants.CMD_SPO2_CONFIG to SensorConfigCodecs.buildSpo2ConfigWrite(update.enabled)
                    SensorConfigCodecs.CONFIG_KEY_STRESS ->
                        BleConstants.CMD_STRESS_CONFIG to SensorConfigCodecs.buildStressConfigWrite(update.enabled)
                    else ->
                        BleConstants.CMD_HRV_CONFIG to SensorConfigCodecs.buildHrvConfigWrite(update.enabled)
                }
                client.send16bSingle(cmdId, writeBytes)
                val resp = client.send16bSingle(cmdId, readPayload)
                val parsed = when (update.configKey) {
                    SensorConfigCodecs.CONFIG_KEY_SPO2 -> SensorConfigCodecs.parseSpo2Config(resp.payload14)
                    SensorConfigCodecs.CONFIG_KEY_STRESS -> SensorConfigCodecs.parseStressConfig(resp.payload14)
                    else -> SensorConfigCodecs.parseHrvConfig(resp.payload14)
                }
                SensorConfigCodecs.simpleConfigToJson(parsed) to parsed.rawHex
            }
        }
    }

    fun startLiveMeasurement(metricType: LiveMetricType): Flow<LiveMeasurementState> = channelFlow {
        val (userId, device) = resolveActiveWatch() ?: run {
            send(LiveMeasurementState.Error(metricType, "No paired watch found."))
            return@channelFlow
        }

        bleMutex.withLock {
            val transport = transportFactory.create()
            val startMs = clock.nowEpochMillis()
            var latestValidValue: Int? = null
            var startSent = false

            try {
                runCatching {
                    send(LiveMeasurementState.Connecting(metricType))
                    transport.connect(device.deviceMac, device.name)
                    val client = WatchProtocolClient(transport)
                    send(LiveMeasurementState.Measuring(metricType, elapsedSec = 0))

                    val listenerJob = launch(start = CoroutineStart.UNDISPATCHED) {
                        collectLiveNotifications(transport, metricType, startMs) { state, readingValue ->
                            if (readingValue != null) latestValidValue = readingValue
                            send(state)
                        }
                    }
                    val timerJob = launch {
                        runLiveElapsedTicker(metricType, startMs, hasReading = { latestValidValue != null }) {
                            send(it)
                        }
                    }

                    startSent = true
                    client.send16bFireAndForget(
                        BleConstants.CMD_LIVE_START,
                        LiveMeasurementCodec.buildStartPayload(metricType)
                    )
                    listenerJob.join()
                    timerJob.cancel()
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    send(toLiveErrorState(metricType, err))
                }
            } finally {
                withContext(NonCancellable) {
                    if (startSent) {
                        sendSafeLiveStop(transport, metricType)
                    }
                    persistLiveReadingIfPresent(userId, device.deviceMac, metricType, latestValidValue)
                    runCatching { transport.disconnect() }
                }
            }
        }
    }

    private suspend fun collectLiveNotifications(
        transport: GattTransport,
        metricType: LiveMetricType,
        startMs: Long,
        onState: suspend (LiveMeasurementState, Int?) -> Unit
    ) {
        transport.notifications
            .filter { it.characteristicUuid == BleConstants.UART_NOTIFY_UUID }
            .collect { note ->
                val frame = LiveMeasurementCodec.parseLivePacket(note.payload) ?: return@collect
                if (frame.isStop || frame.metricTypeCode != metricType.typeCode) return@collect
                val elapsed = ((clock.nowEpochMillis() - startMs) / 1_000L).toInt().coerceAtLeast(0)
                when (frame.errorStatus) {
                    LiveErrorStatus.OK -> if (frame.value > 0) {
                        onState(LiveMeasurementState.Reading(metricType, frame.value, elapsed), frame.value)
                    }
                    LiveErrorStatus.NOT_WORN -> onState(LiveMeasurementState.NotWorn(metricType, elapsed), null)
                    LiveErrorStatus.DEVICE_ERROR -> onState(LiveMeasurementState.DeviceError(metricType, elapsed), null)
                }
            }
    }

    private suspend fun runLiveElapsedTicker(
        metricType: LiveMetricType,
        startMs: Long,
        hasReading: () -> Boolean,
        onTick: suspend (LiveMeasurementState) -> Unit
    ) {
        while (true) {
            delay(LIVE_TICK_MS)
            if (!hasReading()) {
                val elapsed = ((clock.nowEpochMillis() - startMs) / 1_000L).toInt().coerceAtLeast(0)
                onTick(LiveMeasurementState.Measuring(metricType, elapsed))
            }
        }
    }

    private fun toLiveErrorState(metricType: LiveMetricType, err: Throwable): LiveMeasurementState.Error =
        if (err is BlePermissionException) {
            LiveMeasurementState.Error(
                metricType = metricType,
                message = err.message ?: "Bluetooth permission required.",
                isPermissionError = true
            )
        } else {
            LiveMeasurementState.Error(metricType, err.message ?: "Live measurement failed.")
        }

    private suspend fun sendSafeLiveStop(transport: GattTransport, metricType: LiveMetricType) {
        val stopFrame = Packet16.buildFrame(
            BleConstants.CMD_LIVE_STOP,
            LiveMeasurementCodec.buildStopPayload(metricType)
        )
        runCatching {
            transport.writeCharacteristic(
                serviceUuid = BleConstants.UART_SERVICE_UUID,
                characteristicUuid = BleConstants.UART_WRITE_UUID,
                value = stopFrame
            )
        }
    }

    private suspend fun persistLiveReadingIfPresent(
        userId: Long,
        deviceMac: String,
        metricType: LiveMetricType,
        value: Int?
    ) {
        val reading = value ?: return
        if (reading <= 0) return
        val nowUtc = clock.nowEpochSeconds()
        val offset = Instant.ofEpochSecond(nowUtc).atZone(zoneIdProvider()).offset
        val tzOffsetMin = offset.totalSeconds / 60
        val localDate = WatchTimestamps.localDateFromEpochSeconds(nowUtc, tzOffsetMin).toString()
        database.telemetryDao().upsertPointMeasurements(
            listOf(
                PointMeasurementEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    metricType = metricType.metricKey,
                    measuredTsUtc = nowUtc,
                    source = "live_ble",
                    localDate = localDate,
                    tzOffsetMin = tzOffsetMin,
                    value = reading.toDouble(),
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
    }

    private fun encodeDesiredConfig(update: SensorConfigUpdate): Pair<String, String> = when (update) {
        is SensorConfigUpdate.HrContinuous -> SensorConfigCodecs.CONFIG_KEY_HR to SensorConfigCodecs.hrConfigToJson(
            HrSensorConfig(
                enabled = update.enabled,
                intervalMin = update.intervalMin,
                lowHrThreshold = update.lowHrThreshold,
                highHrThreshold = update.highHrThreshold,
                warningSwitch = update.warningSwitch
            ),
            includeRawHex = false
        )
        is SensorConfigUpdate.SimpleToggle -> update.configKey to SensorConfigCodecs.simpleConfigToJson(
            SimpleSensorConfig(enabled = update.enabled),
            includeRawHex = false
        )
    }

    private suspend fun resolveOwnerUserId(): Long {
        val prefs = preferencesRepository.preferencesFlow.first()
        return prefs.activeUserId
            ?: database.bleSyncQueryDao().getDefaultProfile()?.userId
            ?: OFFLINE_USER_ID
    }

    private suspend fun resolveActiveWatch(): Pair<Long, DeviceEntity>? {
        val profileDao = database.profileDao()
        val userId = resolveOwnerUserId()
        val assignments = database.bleSyncQueryDao().getActiveAssignments(userId)
        for (assignment in assignments) {
            val dev = profileDao.getDevice(assignment.deviceMac)
            if (dev != null && !dev.isArchived) {
                return userId to dev
            }
        }
        return null
    }

    companion object {
        private const val DEFAULT_WATCH_NAME = "HK13_XXXX"
        private const val LIVE_TICK_MS = 1_000L
    }
}
