package com.watchcompanion.app.ble

import com.watchcompanion.app.ble.protocol.ActivityCodec
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.HeartRate5mCollector
import com.watchcompanion.app.ble.protocol.HeartRateCodec
import com.watchcompanion.app.ble.protocol.HrSensorConfig
import com.watchcompanion.app.ble.protocol.LegacySleepCollector
import com.watchcompanion.app.ble.protocol.ParsedActivity15m
import com.watchcompanion.app.ble.protocol.ParsedDailySummary
import com.watchcompanion.app.ble.protocol.ParsedHeartRate5m
import com.watchcompanion.app.ble.protocol.ParsedHrv30m
import com.watchcompanion.app.ble.protocol.ParsedPointMeasurement
import com.watchcompanion.app.ble.protocol.ParsedSleepSession
import com.watchcompanion.app.ble.protocol.ParsedSpo2Hourly
import com.watchcompanion.app.ble.protocol.ParsedStress30m
import com.watchcompanion.app.ble.protocol.PrimaryCapabilities
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.protocol.Series30mCollector
import com.watchcompanion.app.ble.protocol.SleepCodec
import com.watchcompanion.app.ble.protocol.Spo2Codec
import com.watchcompanion.app.ble.protocol.WatchTimestamps
import com.watchcompanion.app.ble.transport.WatchProtocolClient
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import java.time.LocalDate

/**
 * Diff-aware BLE domain sync & Room persistence helpers so unchanged `SYNCED` rows are never
 * re-marked `PENDING_PUSH` on repeated syncs.
 */
internal class WatchBleDomainSyncer(
    private val database: WatchDatabase,
    private val userId: Long,
    private val deviceMac: String,
    private val anchorDate: LocalDate,
    private val tzOffsetMin: Int,
    private val nowUtc: Long
) {
    private val queryDao = database.bleSyncQueryDao()
    private val telemetryDao = database.telemetryDao()
    private val configDao = database.deviceConfigDao()

    suspend fun syncDailySummary(client: WatchProtocolClient): Int {
        val resp = client.send16bSingle(BleConstants.CMD_TODAY_TOTALS)
        val parsed = ActivityCodec.parseTodayTotals(deviceMac, resp.payload14, anchorDate, nowUtc)
        return upsertDailySummaryDiffAware(parsed).changedCount
    }

    suspend fun syncActivity15m(client: WatchProtocolClient): Int {
        val latestDbDate = queryDao.getLatestActivityDate(userId, deviceMac)
        var changed = 0
        for (dayOffset in 0 until BleConstants.MAX_ACTIVITY_LOOKBACK_DAYS) {
            val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
            val collector = StepDetailsCollectorAdapter(deviceMac, tzOffsetMin)
            client.send16bMulti(
                BleConstants.CMD_STEP_DETAILS,
                ActivityCodec.buildStepDetailsPayload(dayOffset),
                onPayload = collector::feed
            )
            val stats = upsertActivityDiffAware(collector.records())
            changed += stats.changedCount
            if (shouldStopAutoWalk(dayOffset, targetDate.toString(), latestDbDate, stats)) break
        }
        return changed
    }

    suspend fun syncHeartRate(client: WatchProtocolClient): Int {
        val latestDbDate = queryDao.getLatestHeartRateDate(userId, deviceMac)
        var changed = 0
        for (dayOffset in 0 until BleConstants.MAX_BIOMETRIC_LOOKBACK_DAYS) {
            val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
            val collector = HeartRate5mCollector(deviceMac, targetDate, dayOffset, tzOffsetMin)
            client.send16bMulti(
                BleConstants.CMD_HR_HISTORY,
                HeartRateCodec.buildHrHistoryPayload(targetDate, tzOffsetMin),
                onPayload = collector::feed
            )
            val records = collector.finalizeResult().records
            val stats = upsertHeartRateDiffAware(targetDate.toString(), records)
            changed += stats.changedCount
            if (shouldStopAutoWalk(dayOffset, targetDate.toString(), latestDbDate, stats)) break
        }

        // Best-effort manual HR BigData (0x28)
        runCatching {
            val frame = client.sendBigData(BleConstants.BD_MANUAL_HR, HeartRateCodec.buildManualHrBigDataPayload())
            val pts = HeartRateCodec.parseManualHrBigData(deviceMac, frame.payload, anchorDate, tzOffsetMin).records
            changed += upsertPointMeasurementsDiffAware("hr", "manual_history", pts)
        }
        return changed
    }

    suspend fun syncSleep(client: WatchProtocolClient, primaryCaps: PrimaryCapabilities?): Int {
        var changed = 0
        val useBigData = primaryCaps?.newSleep0x27 != false
        if (useBigData) {
            val sessionsResult = runCatching {
                val frame = client.sendBigData(BleConstants.BD_SLEEP, SleepCodec.buildSleepBigDataPayload())
                SleepCodec.parseSleepBigData(deviceMac, frame.payload, anchorDate, tzOffsetMin).records
            }
            val sessions = sessionsResult.getOrNull()
            if (sessions != null && sessions.isNotEmpty()) {
                changed += upsertSleepSessionsDiffAware(sessions)
                runCatching {
                    val napFrame = client.sendBigData(BleConstants.BD_NAP, SleepCodec.buildSleepBigDataPayload())
                    val naps = SleepCodec.parseSleepBigData(
                        deviceMac,
                        napFrame.payload,
                        anchorDate,
                        tzOffsetMin,
                        isNap = true
                    ).records
                    changed += upsertSleepSessionsDiffAware(naps)
                }
                return changed
            }
        }

        for (dayOffset in 0 until BleConstants.MAX_BIOMETRIC_LOOKBACK_DAYS) {
            val legacy = LegacySleepCollector(deviceMac, tzOffsetMin)
            client.send16bMulti(
                BleConstants.CMD_LEGACY_SLEEP,
                SleepCodec.buildLegacySleepPayload(dayOffset),
                onPayload = legacy::feed
            )
            val sessions = legacy.finalizeResult().records
            if (sessions.isEmpty() && dayOffset >= 1) break
            changed += upsertSleepSessionsDiffAware(sessions)
        }
        return changed
    }

    suspend fun syncSpo2(client: WatchProtocolClient): Int {
        var changed = 0
        val frame = client.sendBigData(BleConstants.BD_HOURLY_SPO2, Spo2Codec.buildBigDataQueryPayload())
        val hourly = Spo2Codec.parseHourlySpo2(deviceMac, frame.payload, anchorDate, tzOffsetMin).records
        changed += upsertSpo2DiffAware(hourly)

        runCatching {
            val manual = client.sendBigData(BleConstants.BD_MANUAL_SPO2, Spo2Codec.buildBigDataQueryPayload())
            val pts = Spo2Codec.parseManualSpo2(deviceMac, manual.payload, anchorDate, tzOffsetMin).records
            changed += upsertPointMeasurementsDiffAware("spo2", "manual_history", pts)
        }
        return changed
    }

    suspend fun syncStress(client: WatchProtocolClient): Int {
        val latestDbDate = queryDao.getLatestStressDate(userId, deviceMac)
        var changed = 0
        for (dayOffset in 0 until BleConstants.MAX_BIOMETRIC_LOOKBACK_DAYS) {
            val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
            val collector = Series30mCollector(dayOffset)
            client.send16bMulti(
                BleConstants.CMD_STRESS_HISTORY,
                Series30mCollector.buildHistoryPayload(dayOffset),
                onPayload = collector::feed
            )
            val records = collector.toStressRecords(deviceMac, anchorDate, tzOffsetMin).records
            val dateIso = WatchTimestamps.dateForDayOffset(anchorDate, collector.respDayOffset).toString()
            val stats = upsertStressDiffAware(dateIso, records)
            changed += stats.changedCount
            if (shouldStopAutoWalk(dayOffset, targetDate.toString(), latestDbDate, stats)) break
        }
        return changed
    }

    suspend fun syncHrv(client: WatchProtocolClient): Int {
        val latestDbDate = queryDao.getLatestHrvDate(userId, deviceMac)
        var changed = 0
        for (dayOffset in 0 until BleConstants.MAX_BIOMETRIC_LOOKBACK_DAYS) {
            val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
            val collector = Series30mCollector(dayOffset)
            client.send16bMulti(
                BleConstants.CMD_HRV_HISTORY,
                Series30mCollector.buildHistoryPayload(dayOffset),
                onPayload = collector::feed
            )
            val records = collector.toHrvRecords(deviceMac, anchorDate, tzOffsetMin).records
            val dateIso = WatchTimestamps.dateForDayOffset(anchorDate, collector.respDayOffset).toString()
            val stats = upsertHrvDiffAware(dateIso, records)
            changed += stats.changedCount
            if (shouldStopAutoWalk(dayOffset, targetDate.toString(), latestDbDate, stats)) break
        }
        return changed
    }

    suspend fun reconcileConfigs(client: WatchProtocolClient): Int {
        val desiredByKey = configDao.getActiveDesiredConfigs(deviceMac).associateBy { it.configKey }
        val existingActualByKey = configDao.getActualConfigs(deviceMac).associateBy { it.configKey }
        var changed = 0

        val readPayload = SensorConfigCodecs.buildReadPayload()
        val hrActual0 = SensorConfigCodecs.parseHrConfig(
            client.send16bSingle(BleConstants.CMD_HR_CONFIG, readPayload).payload14
        )
        val spo2Actual0 = SensorConfigCodecs.parseSpo2Config(
            client.send16bSingle(BleConstants.CMD_SPO2_CONFIG, readPayload).payload14
        )
        val stressActual0 = SensorConfigCodecs.parseStressConfig(
            client.send16bSingle(BleConstants.CMD_STRESS_CONFIG, readPayload).payload14
        )
        val hrvActual0 = SensorConfigCodecs.parseHrvConfig(
            client.send16bSingle(BleConstants.CMD_HRV_CONFIG, readPayload).payload14
        )

        val entries = listOf(
            reconcileHrConfig(client, hrActual0, desiredByKey[SensorConfigCodecs.CONFIG_KEY_HR]?.configJson),
            reconcileSimpleConfig(
                client,
                BleConstants.CMD_SPO2_CONFIG,
                SensorConfigCodecs.CONFIG_KEY_SPO2,
                spo2Actual0,
                desiredByKey[SensorConfigCodecs.CONFIG_KEY_SPO2]?.configJson
            ),
            reconcileSimpleConfig(
                client,
                BleConstants.CMD_STRESS_CONFIG,
                SensorConfigCodecs.CONFIG_KEY_STRESS,
                stressActual0,
                desiredByKey[SensorConfigCodecs.CONFIG_KEY_STRESS]?.configJson
            ),
            reconcileSimpleConfig(
                client,
                BleConstants.CMD_HRV_CONFIG,
                SensorConfigCodecs.CONFIG_KEY_HRV,
                hrvActual0,
                desiredByKey[SensorConfigCodecs.CONFIG_KEY_HRV]?.configJson
            )
        )

        val toUpsert = ArrayList<DeviceConfigEntity>()
        for ((key, actualJson, rawHex) in entries) {
            val desired = desiredByKey[key]
            if (desired != null && SensorConfigCodecs.configsMatch(key, desired.configJson, actualJson)) {
                configDao.markDesiredConfigApplied(deviceMac, key, nowUtc)
            }
            val prev = existingActualByKey[key]
            if (prev == null || prev.configJson != actualJson || prev.rawHex != rawHex) {
                toUpsert += DeviceConfigEntity(
                    deviceMac = deviceMac,
                    configKey = key,
                    configJson = actualJson,
                    rawHex = rawHex,
                    updatedUtc = nowUtc,
                    syncState = SyncState.PENDING_PUSH
                )
                changed++
            }
        }
        if (toUpsert.isNotEmpty()) {
            configDao.upsertActualConfigs(toUpsert)
        }
        return changed
    }

    private suspend fun reconcileHrConfig(
        client: WatchProtocolClient,
        current: HrSensorConfig,
        desiredJson: String?
    ): Triple<String, String, String> {
        var actual = current
        var actualJson = SensorConfigCodecs.hrConfigToJson(actual)
        if (!desiredJson.isNullOrBlank() &&
            !SensorConfigCodecs.configsMatch(SensorConfigCodecs.CONFIG_KEY_HR, desiredJson, actualJson)
        ) {
            val desired = SensorConfigCodecs.parseHrConfigJson(desiredJson)
            if (desired != null) {
                val writeCfg = desired.copy(minSupportedInterval = actual.minSupportedInterval)
                client.send16bSingle(BleConstants.CMD_HR_CONFIG, SensorConfigCodecs.buildHrConfigWrite(writeCfg))
                val reRead = client.send16bSingle(BleConstants.CMD_HR_CONFIG, SensorConfigCodecs.buildReadPayload())
                actual = SensorConfigCodecs.parseHrConfig(reRead.payload14)
                actualJson = SensorConfigCodecs.hrConfigToJson(actual)
            }
        }
        return Triple(SensorConfigCodecs.CONFIG_KEY_HR, actualJson, actual.rawHex)
    }

    private suspend fun reconcileSimpleConfig(
        client: WatchProtocolClient,
        cmdId: Int,
        configKey: String,
        current: com.watchcompanion.app.ble.protocol.SimpleSensorConfig,
        desiredJson: String?
    ): Triple<String, String, String> {
        var actual = current
        var actualJson = SensorConfigCodecs.simpleConfigToJson(actual)
        if (!desiredJson.isNullOrBlank() && !SensorConfigCodecs.configsMatch(configKey, desiredJson, actualJson)) {
            val desired = SensorConfigCodecs.parseSimpleConfigJson(desiredJson)
            if (desired != null) {
                val writePayload = when (cmdId) {
                    BleConstants.CMD_SPO2_CONFIG -> SensorConfigCodecs.buildSpo2ConfigWrite(desired.enabled)
                    BleConstants.CMD_STRESS_CONFIG -> SensorConfigCodecs.buildStressConfigWrite(desired.enabled)
                    else -> SensorConfigCodecs.buildHrvConfigWrite(desired.enabled)
                }
                client.send16bSingle(cmdId, writePayload)
                val reRead = client.send16bSingle(cmdId, SensorConfigCodecs.buildReadPayload())
                actual = when (cmdId) {
                    BleConstants.CMD_SPO2_CONFIG -> SensorConfigCodecs.parseSpo2Config(reRead.payload14)
                    BleConstants.CMD_STRESS_CONFIG -> SensorConfigCodecs.parseStressConfig(reRead.payload14)
                    else -> SensorConfigCodecs.parseHrvConfig(reRead.payload14)
                }
                actualJson = SensorConfigCodecs.simpleConfigToJson(actual)
            }
        }
        return Triple(configKey, actualJson, actual.rawHex)
    }

    private suspend fun upsertDailySummaryDiffAware(parsed: ParsedDailySummary): DomainUpsertStats {
        val existing = queryDao.getDailyActivitySummary(userId, deviceMac, parsed.localDate)
        val same = existing != null &&
            existing.totalSteps == parsed.totalSteps &&
            existing.runningSteps == parsed.runningSteps &&
            existing.calories == parsed.calories &&
            existing.distanceM == parsed.distanceM &&
            existing.activeSeconds == parsed.activeSeconds
        if (same) return DomainUpsertStats(validRecords = 1, inserted = 0, updated = 0, unchanged = 1)
        telemetryDao.upsertDailyActivitySummaries(
            listOf(
                DailyActivitySummaryEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = parsed.localDate,
                    totalSteps = parsed.totalSteps,
                    runningSteps = parsed.runningSteps,
                    calories = parsed.calories,
                    distanceM = parsed.distanceM,
                    activeSeconds = parsed.activeSeconds,
                    updatedUtc = parsed.updatedUtc,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        return DomainUpsertStats(
            validRecords = 1,
            inserted = if (existing == null) 1 else 0,
            updated = if (existing != null) 1 else 0,
            unchanged = 0
        )
    }

    private suspend fun upsertHeartRateDiffAware(dateIso: String, records: List<ParsedHeartRate5m>): DomainUpsertStats {
        if (records.isEmpty()) return DomainUpsertStats(0, 0, 0, 0)
        val existingMap = queryDao.getHeartRateForDate(userId, deviceMac, dateIso).associateBy { it.slotIndex }
        val toWrite = ArrayList<HeartRate5mEntity>()
        var inserted = 0
        var updated = 0
        var unchanged = 0
        for (r in records) {
            val prev = existingMap[r.slotIndex]
            if (prev != null && prev.bpm == r.bpm && prev.bucketTsUtc == r.bucketTsUtc) {
                unchanged++
            } else {
                toWrite += HeartRate5mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = r.localDate,
                    slotIndex = r.slotIndex,
                    bucketTsUtc = r.bucketTsUtc,
                    tzOffsetMin = r.tzOffsetMin,
                    bpm = r.bpm,
                    syncState = SyncState.PENDING_PUSH
                )
                if (prev == null) inserted++ else updated++
            }
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertHeartRate(toWrite)
        return DomainUpsertStats(records.size, inserted, updated, unchanged)
    }

    private suspend fun upsertActivityDiffAware(records: List<ParsedActivity15m>): DomainUpsertStats {
        if (records.isEmpty()) return DomainUpsertStats(0, 0, 0, 0)
        val byDate = records.groupBy { it.localDate }
        val toWrite = ArrayList<Activity15mEntity>()
        var inserted = 0
        var updated = 0
        var unchanged = 0
        for ((dateIso, dayRecords) in byDate) {
            val dayStats = collectActivityDayChanges(dateIso, dayRecords, toWrite)
            inserted += dayStats.inserted
            updated += dayStats.updated
            unchanged += dayStats.unchanged
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertActivity15m(toWrite)
        return DomainUpsertStats(records.size, inserted, updated, unchanged)
    }

    private suspend fun collectActivityDayChanges(
        dateIso: String,
        dayRecords: List<ParsedActivity15m>,
        toWrite: MutableList<Activity15mEntity>
    ): DomainUpsertStats {
        val existingMap = queryDao.getActivity15mForDate(userId, deviceMac, dateIso).associateBy { it.slotIndex }
        var inserted = 0
        var updated = 0
        var unchanged = 0
        for (r in dayRecords) {
            val prev = existingMap[r.slotIndex]
            val same = prev != null &&
                prev.steps == r.steps &&
                prev.calories == r.calories &&
                prev.distanceM == r.distanceM
            if (same) {
                unchanged++
            } else {
                toWrite += Activity15mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = r.localDate,
                    slotIndex = r.slotIndex,
                    bucketTsUtc = r.bucketTsUtc,
                    tzOffsetMin = r.tzOffsetMin,
                    steps = r.steps,
                    calories = r.calories,
                    distanceM = r.distanceM,
                    syncState = SyncState.PENDING_PUSH
                )
                if (prev == null) inserted++ else updated++
            }
        }
        return DomainUpsertStats(dayRecords.size, inserted, updated, unchanged)
    }

    private suspend fun upsertSpo2DiffAware(records: List<ParsedSpo2Hourly>): Int {
        if (records.isEmpty()) return 0
        val toWrite = ArrayList<Spo2HourlyEntity>()
        for ((dateIso, dayRows) in records.groupBy { it.localDate }) {
            val existingMap = queryDao.getSpo2HourlyForDate(userId, deviceMac, dateIso).associateBy { it.hourIndex }
            for (r in dayRows) {
                val prev = existingMap[r.hourIndex]
                if (prev == null || prev.minSpo2 != r.minSpo2 || prev.maxSpo2 != r.maxSpo2) {
                    toWrite += Spo2HourlyEntity(
                        userId = userId,
                        sourceDeviceMac = deviceMac,
                        localDate = r.localDate,
                        hourIndex = r.hourIndex,
                        bucketTsUtc = r.bucketTsUtc,
                        tzOffsetMin = r.tzOffsetMin,
                        minSpo2 = r.minSpo2,
                        maxSpo2 = r.maxSpo2,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
            }
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertSpo2Hourly(toWrite)
        return toWrite.size
    }

    private suspend fun upsertStressDiffAware(dateIso: String, records: List<ParsedStress30m>): DomainUpsertStats {
        if (records.isEmpty()) return DomainUpsertStats(0, 0, 0, 0)
        val existingMap = queryDao.getStress30mForDate(userId, deviceMac, dateIso).associateBy { it.slotIndex }
        val toWrite = ArrayList<Stress30mEntity>()
        var inserted = 0
        var updated = 0
        var unchanged = 0
        for (r in records) {
            val prev = existingMap[r.slotIndex]
            if (prev != null && prev.stressValue == r.stressValue) {
                unchanged++
            } else {
                toWrite += Stress30mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = r.localDate,
                    slotIndex = r.slotIndex,
                    bucketTsUtc = r.bucketTsUtc,
                    tzOffsetMin = r.tzOffsetMin,
                    stressValue = r.stressValue,
                    syncState = SyncState.PENDING_PUSH
                )
                if (prev == null) inserted++ else updated++
            }
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertStress30m(toWrite)
        return DomainUpsertStats(records.size, inserted, updated, unchanged)
    }

    private suspend fun upsertHrvDiffAware(dateIso: String, records: List<ParsedHrv30m>): DomainUpsertStats {
        if (records.isEmpty()) return DomainUpsertStats(0, 0, 0, 0)
        val existingMap = queryDao.getHrv30mForDate(userId, deviceMac, dateIso).associateBy { it.slotIndex }
        val toWrite = ArrayList<Hrv30mEntity>()
        var inserted = 0
        var updated = 0
        var unchanged = 0
        for (r in records) {
            val prev = existingMap[r.slotIndex]
            if (prev != null && prev.hrvMs == r.hrvMs) {
                unchanged++
            } else {
                toWrite += Hrv30mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = r.localDate,
                    slotIndex = r.slotIndex,
                    bucketTsUtc = r.bucketTsUtc,
                    tzOffsetMin = r.tzOffsetMin,
                    hrvMs = r.hrvMs,
                    syncState = SyncState.PENDING_PUSH
                )
                if (prev == null) inserted++ else updated++
            }
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertHrv30m(toWrite)
        return DomainUpsertStats(records.size, inserted, updated, unchanged)
    }

    private suspend fun upsertSleepSessionsDiffAware(sessions: List<ParsedSleepSession>): Int {
        var changed = 0
        for (s in sessions) {
            val key = SleepSessionEntity.buildSessionKey(userId, deviceMac, s.isNap, s.startTsUtc)
            val prev = queryDao.getSleepSessionByKey(key)
            val same = prev != null &&
                prev.endTsUtc == s.endTsUtc &&
                prev.totalMin == s.totalMin &&
                prev.segmentsSha256 == s.segmentsSha256
            if (same) continue

            val entity = SleepSessionEntity(
                sessionKey = key,
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = s.localDate,
                isNap = s.isNap,
                startTsUtc = s.startTsUtc,
                endTsUtc = s.endTsUtc,
                tzOffsetMin = s.tzOffsetMin,
                totalMin = s.totalMin,
                deepMin = s.deepMin,
                lightMin = s.lightMin,
                remMin = s.remMin,
                awakeMin = s.awakeMin,
                protocolVersion = s.protocolVersion,
                segmentsSha256 = s.segmentsSha256,
                syncState = SyncState.PENDING_PUSH
            )
            val segmentEntities = s.segments.map { seg ->
                SleepSegmentEntity(
                    sessionKey = key,
                    seqIndex = seg.seqIndex,
                    stage = seg.stage,
                    rawStageCode = seg.rawStageCode,
                    startTsUtc = seg.startTsUtc,
                    durationMin = seg.durationMin
                )
            }
            telemetryDao.upsertSleepSessionWithSegments(entity, segmentEntities)
            changed++
        }
        return changed
    }

    private suspend fun upsertPointMeasurementsDiffAware(
        metricType: String,
        source: String,
        records: List<ParsedPointMeasurement>
    ): Int {
        if (records.isEmpty()) return 0
        val existingByTs = queryDao.getPointMeasurementsBySource(userId, deviceMac, metricType, source)
            .associateBy { it.measuredTsUtc }
        val toWrite = ArrayList<PointMeasurementEntity>()
        for (r in records) {
            val prev = existingByTs[r.measuredTsUtc]
            if (prev == null || prev.value != r.value) {
                val localDate = WatchTimestamps.localDateFromEpochSeconds(r.measuredTsUtc, r.tzOffsetMin).toString()
                toWrite += PointMeasurementEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    metricType = r.metricType,
                    measuredTsUtc = r.measuredTsUtc,
                    source = r.source,
                    localDate = localDate,
                    tzOffsetMin = r.tzOffsetMin,
                    value = r.value,
                    syncState = SyncState.PENDING_PUSH
                )
            }
        }
        if (toWrite.isNotEmpty()) telemetryDao.upsertPointMeasurements(toWrite)
        return toWrite.size
    }

    private class StepDetailsCollectorAdapter(deviceMac: String, tzOffsetMin: Int) {
        private val delegate = com.watchcompanion.app.ble.protocol.StepDetailsCollector(deviceMac, tzOffsetMin)
        fun feed(payload14: ByteArray): Boolean = delegate.feed(payload14)
        fun records(): List<ParsedActivity15m> = delegate.result().records
    }
}
