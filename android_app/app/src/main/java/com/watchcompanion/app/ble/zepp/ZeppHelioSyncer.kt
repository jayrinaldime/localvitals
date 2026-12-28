package com.watchcompanion.app.ble.zepp

import com.watchcompanion.app.ble.protocol.WatchTimestamps
import com.watchcompanion.app.ble.protocol.zepp.GdspCodecs
import com.watchcompanion.app.ble.protocol.zepp.ZeppAlarmRecord
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.protocol.zepp.ZeppSettingValue
import com.watchcompanion.app.ble.protocol.zepp.ZeppSettingWriteItem
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.domain.HelioConfigField
import com.watchcompanion.app.domain.HelioConfigHelpers
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Orchestrates full local BLE synchronization for Amazfit Helio Strap (`zepp_helio_strap`)
 * over [ZeppHelioClient], persisting both canonical Room tables (for cross-device analytics)
 * and Room v8 high-res Helio tables (`heart_rate_1m`, `skin_temperature_1m`,
 * `sleep_respiratory_rate`, `daily_readiness_metrics`).
 */
@Suppress(
    "LongParameterList",
    "TooManyFunctions",
    "LongMethod",
    "CyclomaticComplexMethod",
    "LoopWithTooManyJumpStatements"
)
class ZeppHelioSyncer(
    private val database: WatchDatabase,
    private val userId: Long,
    private val deviceMac: String,
    private val zoneId: ZoneId,
    private val nowUtc: Long
) {
    private val nowZoned = Instant.ofEpochSecond(nowUtc).atZone(zoneId)
    private val tzOffsetMin = nowZoned.offset.totalSeconds / 60
    private val tzQuarterHours = tzOffsetMin / 15
    private val lookbackStartUtc = nowUtc - DEFAULT_LOOKBACK_DAYS * SECONDS_PER_DAY

    suspend fun readAndSaveBattery(
        transport: GattTransport,
        onReading: suspend (levelPct: Int, isCharging: Boolean) -> Unit
    ): Int {
        val rawHuami = runCatching {
            transport.readCharacteristic(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_HUAMI_BATTERY)
        }.getOrNull()
        val parsed = rawHuami?.let { GdspCodecs.decodeHuamiBattery00000006(it) }
            ?: runCatching {
                transport.readCharacteristic(ZeppConstants.STD_BATTERY_SERVICE_UUID, ZeppConstants.CHAR_STD_BATTERY)
            }.getOrNull()?.let { GdspCodecs.decodeStdBattery0x2A19(it) }
            ?: return 0

        val latest = database.bleSyncQueryDao().getLatestBattery(deviceMac)
        val saved = if (latest != null &&
            latest.levelPct == parsed.levelPct &&
            latest.isCharging == parsed.isCharging
        ) {
            0
        } else {
            database.telemetryDao().upsertBatteryReadings(
                listOf(
                    BatteryReadingEntity(
                        deviceMac = deviceMac,
                        recordedTsUtc = nowUtc,
                        levelPct = parsed.levelPct,
                        isCharging = parsed.isCharging,
                        source = "poll",
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            )
            1
        }
        onReading(parsed.levelPct, parsed.isCharging)
        return saved
    }

    suspend fun syncActivityAndHr(client: ZeppHelioClient): Int {
        val segs = fetchPaginated(client, ZeppConstants.GDSP_STREAM_ACTIVITY, lookbackStartUtc) { seg ->
            val count = seg.rawBytes.size / 8
            if (count <= 0) return@fetchPaginated null
            seg.header.startTsUtc + count * 60L
        }
        if (segs.isEmpty()) return 0

        val hr1mMap = linkedMapOf<Pair<String, Int>, HeartRate1mEntity>()
        val hr5mBuckets = linkedMapOf<Triple<String, Int, Long>, MutableList<Int>>()
        val act15mBuckets = linkedMapOf<Triple<String, Int, Long>, MutableList<Int>>()
        val dailySteps = linkedMapOf<String, Int>()

        for (seg in segs) {
            val mins = GdspCodecs.decodeActivity0x01(seg.rawBytes, seg.header.startTsUtc)
            for (m in mins) {
                val localDt = Instant.ofEpochSecond(m.tsUtc).atZone(zoneId)
                val localDate = localDt.toLocalDate().toString()
                val minIdx = localDt.hour * 60 + localDt.minute
                if (m.steps > 0) {
                    val slot15 = minIdx / 15
                    val b15 = m.tsUtc - (minIdx % 15) * 60L
                    act15mBuckets.getOrPut(Triple(localDate, slot15, b15)) { mutableListOf() }.add(m.steps)
                    dailySteps[localDate] = (dailySteps[localDate] ?: 0) + m.steps
                }
                val bpm = m.hrBpm ?: continue
                hr1mMap[localDate to minIdx] = HeartRate1mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = localDate,
                    minuteIndex = minIdx,
                    bucketTsUtc = m.tsUtc,
                    tzOffsetMin = tzOffsetMin,
                    avgBpm = bpm,
                    minBpm = bpm,
                    maxBpm = bpm,
                    sampleCount = 1,
                    syncState = SyncState.PENDING_PUSH
                )
                val slot5 = minIdx / 5
                val b5 = m.tsUtc - (minIdx % 5) * 60L
                hr5mBuckets.getOrPut(Triple(localDate, slot5, b5)) { mutableListOf() }.add(bpm)
            }
        }

        val hr1mRows = hr1mMap.values.toList()
        val hr5mRows = hr5mBuckets.map { (key, bpms) ->
            HeartRate5mEntity(
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = key.first,
                slotIndex = key.second,
                bucketTsUtc = key.third,
                tzOffsetMin = tzOffsetMin,
                bpm = bpms.average().roundToInt(),
                syncState = SyncState.PENDING_PUSH
            )
        }
        val act15mRows = act15mBuckets.map { (key, stepList) ->
            Activity15mEntity(
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = key.first,
                slotIndex = key.second,
                bucketTsUtc = key.third,
                tzOffsetMin = tzOffsetMin,
                steps = stepList.sum(),
                calories = 0,
                distanceM = 0,
                syncState = SyncState.PENDING_PUSH
            )
        }
        val dailyRows = dailySteps.map { (date, steps) ->
            DailyActivitySummaryEntity(
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = date,
                totalSteps = steps,
                runningSteps = 0,
                calories = 0,
                distanceM = 0,
                activeSeconds = 0,
                updatedUtc = nowUtc,
                syncState = SyncState.PENDING_PUSH
            )
        }

        if (hr1mRows.isNotEmpty()) database.helioTelemetryDao().upsertHeartRate1m(hr1mRows)
        if (hr5mRows.isNotEmpty()) database.telemetryDao().upsertHeartRate(hr5mRows)
        if (act15mRows.isNotEmpty()) database.telemetryDao().upsertActivity15m(act15mRows)
        if (dailyRows.isNotEmpty()) database.telemetryDao().upsertDailyActivitySummaries(dailyRows)
        return hr1mRows.size + hr5mRows.size + act15mRows.size + dailyRows.size
    }

    suspend fun syncStress(client: ZeppHelioClient): Int {
        val segs = fetchPaginated(client, ZeppConstants.GDSP_STREAM_ALLDAY_STRESS, lookbackStartUtc) { seg ->
            if (seg.rawBytes.isEmpty()) return@fetchPaginated null
            seg.header.startTsUtc + seg.rawBytes.size * 60L + 1L
        }
        val buckets = linkedMapOf<Triple<String, Int, Long>, MutableList<Int>>()
        for (seg in segs) {
            for (r in GdspCodecs.decodeStress0x13(seg.rawBytes, seg.header.startTsUtc)) {
                val localDt = Instant.ofEpochSecond(r.tsUtc).atZone(zoneId)
                val minIdx = localDt.hour * 60 + localDt.minute
                val slot30 = minIdx / 30
                val b30 = r.tsUtc - (minIdx % 30) * 60L
                buckets.getOrPut(Triple(localDt.toLocalDate().toString(), slot30, b30)) { mutableListOf() }
                    .add(r.stressValue)
            }
        }
        if (buckets.isEmpty()) return 0
        val rows = buckets.map { (key, vals) ->
            Stress30mEntity(
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = key.first,
                slotIndex = key.second,
                bucketTsUtc = key.third,
                tzOffsetMin = tzOffsetMin,
                stressValue = vals.average().roundToInt(),
                syncState = SyncState.PENDING_PUSH
            )
        }
        database.telemetryDao().upsertStress30m(rows)
        return rows.size
    }

    suspend fun syncSpo2(client: ZeppHelioClient): Int {
        val segs = fetchPaginated(client, ZeppConstants.GDSP_STREAM_SPO2, lookbackStartUtc) { seg ->
            val recs = GdspCodecs.decodeSpo20x25(seg.rawBytes)
            recs.maxOfOrNull { it.tsUtc }?.plus(30L)
        }
        val hourly = linkedMapOf<Triple<String, Int, Long>, MutableList<Int>>()
        for (seg in segs) {
            for (r in GdspCodecs.decodeSpo20x25(seg.rawBytes)) {
                val localDt = Instant.ofEpochSecond(r.tsUtc).atZone(zoneId)
                val bHour = r.tsUtc - localDt.minute * 60L - localDt.second
                hourly.getOrPut(Triple(localDt.toLocalDate().toString(), localDt.hour, bHour)) { mutableListOf() }
                    .add(r.spo2Pct)
            }
        }
        if (hourly.isEmpty()) return 0
        val rows = hourly.map { (key, vals) ->
            Spo2HourlyEntity(
                userId = userId,
                sourceDeviceMac = deviceMac,
                localDate = key.first,
                hourIndex = key.second,
                bucketTsUtc = key.third,
                tzOffsetMin = tzOffsetMin,
                minSpo2 = vals.min(),
                maxSpo2 = vals.max(),
                syncState = SyncState.PENDING_PUSH
            )
        }
        database.telemetryDao().upsertSpo2Hourly(rows)
        return rows.size
    }

    suspend fun syncHrvAndReadiness(client: ZeppHelioClient): Int {
        var count = 0
        val hrvBuckets = linkedMapOf<Triple<String, Int, Long>, MutableList<Int>>()
        val rmssdByDate = linkedMapOf<String, MutableList<Int>>()
        val sdnnByDate = linkedMapOf<String, MutableList<Long>>()
        val rhrByDate = linkedMapOf<String, Int>()
        val maxHrByDate = linkedMapOf<String, Int>()
        val paiByDate = linkedMapOf<String, Double>()
        val biochargeByDate = linkedMapOf<String, Int>()
        val osaByDate = linkedMapOf<String, Pair<Double, Int>>()
        val afibByDate = linkedMapOf<String, Int>()

        val hrvSegs = fetchPaginated(client, ZeppConstants.GDSP_STREAM_HRV, lookbackStartUtc) { seg ->
            GdspCodecs.decodeHrv0x49(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(60L)
        }
        for (seg in hrvSegs) {
            for (r in GdspCodecs.decodeHrv0x49(seg.rawBytes)) {
                val localDt = Instant.ofEpochSecond(r.tsUtc).atZone(zoneId)
                val date = localDt.toLocalDate().toString()
                rmssdByDate.getOrPut(date) { mutableListOf() }.add(r.rmssdMs)
                val minIdx = localDt.hour * 60 + localDt.minute
                val slot30 = minIdx / 30
                val b30 = r.tsUtc - (minIdx % 30) * 60L
                hrvBuckets.getOrPut(Triple(date, slot30, b30)) { mutableListOf() }.add(r.rmssdMs)
            }
        }
        if (hrvBuckets.isNotEmpty()) {
            val hrvRows = hrvBuckets.map { (key, vals) ->
                Hrv30mEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = key.first,
                    slotIndex = key.second,
                    bucketTsUtc = key.third,
                    tzOffsetMin = tzOffsetMin,
                    hrvMs = vals.average().roundToInt(),
                    syncState = SyncState.PENDING_PUSH
                )
            }
            database.telemetryDao().upsertHrv30m(hrvRows)
            count += hrvRows.size
        }

        val sdnnSegs = runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_HRV_SDNN, lookbackStartUtc) { seg ->
                GdspCodecs.decodeHrvSdnn0x4E(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(60L)
            }
        }.getOrDefault(emptyList())
        for (seg in sdnnSegs) {
            for (r in GdspCodecs.decodeHrvSdnn0x4E(seg.rawBytes)) {
                val date = dateOf(r.tsUtc)
                sdnnByDate.getOrPut(date) { mutableListOf() }.add(r.sdnnMs)
            }
        }

        runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_RHR, lookbackStartUtc) { seg ->
                GdspCodecs.decodeRhr0x3A(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(1L)
            }
        }.getOrDefault(emptyList()).forEach { seg ->
            GdspCodecs.decodeRhr0x3A(seg.rawBytes).forEach { r -> rhrByDate[dateOf(r.tsUtc)] = r.rhrBpm }
        }

        runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_DAILY_MAX_HR, lookbackStartUtc) { seg ->
                GdspCodecs.decodeDailyMaxHr0x3D(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(1L)
            }
        }.getOrDefault(emptyList()).forEach { seg ->
            GdspCodecs.decodeDailyMaxHr0x3D(seg.rawBytes).forEach { r -> maxHrByDate[dateOf(r.tsUtc)] = r.maxHrBpm }
        }

        runCatching {
            client.fetchGdspSegment(ZeppConstants.GDSP_STREAM_PAI, lookbackStartUtc, tzQuarterHours)
        }.getOrNull()?.let { seg ->
            GdspCodecs.decodePai0x0D(seg.rawBytes).forEach { r -> paiByDate[dateOf(r.tsUtc)] = r.totalPai }
        }

        runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_OSA_RESULT, lookbackStartUtc) { seg ->
                GdspCodecs.decodeOsaResult0x4A(seg.rawBytes).maxOfOrNull { it.belongTimeUtc }?.plus(60L)
            }
        }.getOrDefault(emptyList()).forEach { seg ->
            GdspCodecs.decodeOsaResult0x4A(seg.rawBytes).forEach { r ->
                osaByDate[dateOf(r.belongTimeUtc)] = r.odiRefined to r.odiScore
            }
        }

        runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_AF_RESULT, lookbackStartUtc) { seg ->
                GdspCodecs.decodeAfResult0x11(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(60L)
            }
        }.getOrDefault(emptyList()).forEach { seg ->
            GdspCodecs.decodeAfResult0x11(seg.rawBytes).forEach { r ->
                if (r.isAfibPositive) {
                    val d = dateOf(r.tsUtc)
                    afibByDate[d] = (afibByDate[d] ?: 0) + 1
                }
            }
        }

        runCatching {
            client.readReadinessScores(lookbackStartUtc)
        }.getOrDefault(emptyList()).forEach { r ->
            biochargeByDate[dateOf(r.tsUtc)] = r.readinessScore
        }

        val allDates = (
            rmssdByDate.keys + sdnnByDate.keys + rhrByDate.keys + maxHrByDate.keys +
                paiByDate.keys + biochargeByDate.keys + osaByDate.keys + afibByDate.keys
            )
        if (allDates.isNotEmpty()) {
            val readinessRows = allDates.map { date ->
                val rmssdVals = rmssdByDate[date]
                val sdnnVals = sdnnByDate[date]
                val osa = osaByDate[date]
                DailyReadinessMetricEntity(
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = date,
                    restingHrBpm = rhrByDate[date],
                    maxExerciseHrBpm = maxHrByDate[date],
                    paiScore = paiByDate[date],
                    biochargeScore = biochargeByDate[date],
                    overnightHrvRmssd = rmssdVals?.average(),
                    overnightHrvSdnn = sdnnVals?.average(),
                    osaOdi = osa?.first,
                    osaScore = osa?.second,
                    afibEventCount = afibByDate[date] ?: 0,
                    avgSkinTempC = null,
                    skinTempDeltaC = null,
                    updatedUtc = nowUtc,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            database.helioTelemetryDao().upsertDailyReadiness(readinessRows)
            count += readinessRows.size
        }
        return count
    }

    suspend fun syncSleep(client: ZeppHelioClient): Int {
        val segs = fetchPaginated(client, ZeppConstants.GDSP_STREAM_SLEEP_RESULT, lookbackStartUtc) { seg ->
            GdspCodecs.decodeSleep0x48(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(60L)
        }
        var saved = 0
        for (seg in segs) {
            for (r in GdspCodecs.decodeSleep0x48(seg.rawBytes)) {
                if (!r.hasMainSleep || r.mainEndMin <= r.mainStartMin) continue
                val usesPrevDayBase = r.mainEndMin >= 1440 ||
                    (r.tsUtc > 0L && r.belongTimeUtc + r.mainEndMin * 60L > r.tsUtc + 43200L)
                val baseUtc = if (usesPrevDayBase) r.belongTimeUtc - 86400L else r.belongTimeUtc
                val startUtc = baseUtc + r.mainStartMin * 60L
                val endUtc = baseUtc + r.mainEndMin * 60L
                val localDate = dateOf(r.belongTimeUtc)
                val sessionKey = SleepSessionEntity.buildSessionKey(userId, deviceMac, isNap = false, startUtc)
                val totalMin = (r.deepMin + r.lightMin + r.remMin + r.wakeMin).coerceAtLeast(0)
                val session = SleepSessionEntity(
                    sessionKey = sessionKey,
                    userId = userId,
                    sourceDeviceMac = deviceMac,
                    localDate = localDate,
                    isNap = false,
                    startTsUtc = startUtc,
                    endTsUtc = endUtc,
                    tzOffsetMin = tzOffsetMin,
                    totalMin = totalMin,
                    deepMin = r.deepMin,
                    lightMin = r.lightMin,
                    remMin = r.remMin,
                    awakeMin = r.wakeMin,
                    protocolVersion = "zepp_gdsp_0x48",
                    segmentsSha256 = null,
                    syncState = SyncState.PENDING_PUSH
                )
                val segments = r.mainStages.mapIndexed { idx, s ->
                    SleepSegmentEntity(
                        sessionKey = sessionKey,
                        seqIndex = idx,
                        stage = s.stage,
                        rawStageCode = s.rawMode,
                        startTsUtc = baseUtc + s.startOffsetMin * 60L,
                        durationMin = if (usesPrevDayBase || s.stopOffsetMin == s.startOffsetMin) {
                            (s.stopOffsetMin - s.startOffsetMin + 1).coerceAtLeast(1)
                        } else {
                            (s.stopOffsetMin - s.startOffsetMin).coerceAtLeast(1)
                        }
                    )
                }
                database.telemetryDao().upsertSleepSessionWithSegments(session, segments)
                saved += 1
            }
        }
        return saved
    }

    suspend fun syncSkinTempAndResp(client: ZeppHelioClient): Int {
        var count = 0
        val tempSegs = runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_WRIST_TEMP, lookbackStartUtc) { seg ->
                val n = seg.rawBytes.size / 8
                if (n <= 0) null else seg.header.startTsUtc + n * 60L
            }
        }.getOrDefault(emptyList())

        val tempRows = mutableListOf<SkinTemperature1mEntity>()
        for (seg in tempSegs) {
            for (r in GdspCodecs.decodeWristTemp0x2E(seg.rawBytes, seg.header.startTsUtc)) {
                val localDt = Instant.ofEpochSecond(r.tsUtc).atZone(zoneId)
                tempRows.add(
                    SkinTemperature1mEntity(
                        userId = userId,
                        sourceDeviceMac = deviceMac,
                        localDate = localDt.toLocalDate().toString(),
                        minuteIndex = localDt.hour * 60 + localDt.minute,
                        bucketTsUtc = r.tsUtc,
                        tzOffsetMin = tzOffsetMin,
                        tempC = r.tempC,
                        flags = r.flags,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            }
        }
        if (tempRows.isNotEmpty()) {
            database.helioTelemetryDao().upsertSkinTemperature1m(tempRows)
            count += tempRows.size
        }

        val respSegs = runCatching {
            fetchPaginated(client, ZeppConstants.GDSP_STREAM_RESP_RATE, lookbackStartUtc) { seg ->
                GdspCodecs.decodeRespRate0x38(seg.rawBytes).maxOfOrNull { it.tsUtc }?.plus(1L)
            }
        }.getOrDefault(emptyList())

        val respRows = mutableListOf<SleepRespiratoryRateEntity>()
        for (seg in respSegs) {
            for (r in GdspCodecs.decodeRespRate0x38(seg.rawBytes)) {
                respRows.add(
                    SleepRespiratoryRateEntity(
                        userId = userId,
                        sourceDeviceMac = deviceMac,
                        measuredTsUtc = r.tsUtc,
                        localDate = dateOf(r.tsUtc),
                        tzOffsetMin = r.tzQuarterHours * 15,
                        breathsPerMin = r.breathsPerMin,
                        isEvent = r.isEvent,
                        snr = r.snr,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            }
        }
        if (respRows.isNotEmpty()) {
            database.helioTelemetryDao().upsertSleepRespiratoryRate(respRows)
            count += respRows.size
        }
        return count
    }

    suspend fun reconcileConfigs(client: ZeppHelioClient): Int {
        val schema = HelioConfigHelpers.defaultSchema()
        val actualValues = runCatching { client.readHealthSettings() }.getOrDefault(emptyMap())
        val desiredByKey = database.deviceConfigDao().getActiveDesiredConfigs(deviceMac).associateBy { it.configKey }
        val toWrite = mutableListOf<ZeppSettingWriteItem>()
        val writtenKeys = mutableListOf<String>()
        var updated = 0

        for (field in schema.fields) {
            val fid = field.fieldId ?: continue
            val ftype = field.ftype ?: continue
            val desired = desiredByKey[field.key]
            val actual = actualValues[fid]
            if (actual != null) {
                database.deviceConfigDao().upsertActualConfig(
                    DeviceConfigEntity(
                        deviceMac = deviceMac,
                        configKey = field.key,
                        configJson = encodeSettingValueJson(actual),
                        rawHex = "",
                        updatedUtc = nowUtc,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
                updated += 1
            }
            if (desired != null) {
                val desiredVal = parseDesiredValue(field, desired.configJson)
                if (desiredVal != null) {
                    toWrite.add(ZeppSettingWriteItem(fid, ftype, desiredVal))
                    writtenKeys.add(field.key)
                }
            }
        }

        if (toWrite.isNotEmpty()) {
            client.writeHealthSettings(toWrite)
            val confirmed = client.readHealthSettings()
            for (field in schema.fields) {
                if (field.key !in writtenKeys) continue
                val fid = field.fieldId ?: continue
                confirmed[fid]?.let { actual ->
                    database.deviceConfigDao().upsertActualConfig(
                        DeviceConfigEntity(
                            deviceMac = deviceMac,
                            configKey = field.key,
                            configJson = encodeSettingValueJson(actual),
                            rawHex = "",
                            updatedUtc = nowUtc,
                            syncState = SyncState.PENDING_PUSH
                        )
                    )
                    database.deviceConfigDao().markDesiredConfigApplied(deviceMac, field.key, nowUtc)
                    updated += 1
                }
            }
        }
        return updated
    }

    suspend fun reconcileAlarms(client: ZeppHelioClient): Int {
        val pending = database.helioTelemetryDao().getPendingDeviceAlarms(deviceMac)
        if (pending.isEmpty()) return 0
        val toAdd = pending.filter { it.deletedUtc == null }.map {
            ZeppAlarmRecord(
                alarmId = it.alarmSlot,
                hour = it.hour,
                minute = it.minute,
                repeatMask = it.repeatMask,
                enabled = it.enabled,
                snooze = it.snooze,
                title = it.title
            )
        }
        val toDelete = pending.filter { it.deletedUtc != null }.map { it.alarmSlot }
        if (toDelete.isNotEmpty()) {
            client.deleteAlarms(toDelete)
        }
        if (toAdd.isNotEmpty()) {
            client.addAlarms(toAdd)
        }
        val applied = pending.map { it.copy(appliedUtc = nowUtc, syncState = SyncState.SYNCED) }
        database.helioTelemetryDao().upsertDeviceAlarms(applied)
        return applied.size
    }

    private suspend fun fetchPaginated(
        client: ZeppHelioClient,
        dtype: Int,
        initialCursor: Long,
        nextCursorFn: (GdspSegment) -> Long?
    ): List<GdspSegment> {
        val results = mutableListOf<GdspSegment>()
        var cursor = initialCursor
        var page = 0
        while (page < MAX_PAGES_PER_STREAM) {
            val seg = try {
                client.fetchGdspSegment(dtype, cursor, tzQuarterHours)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                break
            } ?: break
            results.add(seg)
            val next = nextCursorFn(seg) ?: break
            if (next <= cursor) break
            cursor = next
            page++
        }
        return results
    }

    private fun dateOf(tsUtc: Long): String = WatchTimestamps.localDateFromEpochSeconds(tsUtc, tzOffsetMin).toString()

    private fun encodeSettingValueJson(value: ZeppSettingValue): String = when (value) {
        is ZeppSettingValue.BoolVal -> """{"enabled":${value.value}}"""
        is ZeppSettingValue.EnumVal -> """{"value":${value.value},"enabled":${value.value != 0}}"""
        is ZeppSettingValue.IntVal -> """{"value":${value.value}}"""
        is ZeppSettingValue.TimeVal -> """{"hour":${value.hour},"minute":${value.minute}}"""
    }

    private fun parseDesiredValue(field: HelioConfigField, jsonStr: String): Any? = runCatching {
        val obj = Json.parseToJsonElement(jsonStr).jsonObject
        when (field.type) {
            "bool" -> obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: obj["value"]?.jsonPrimitive?.booleanOrNull
            "enum" -> obj["value"]?.jsonPrimitive?.intOrNull ?: obj["interval_min"]?.jsonPrimitive?.intOrNull
            else -> null
        }
    }.getOrNull()

    companion object {
        private const val DEFAULT_LOOKBACK_DAYS = 7L
        private const val SECONDS_PER_DAY = 86_400L
        private const val MAX_PAGES_PER_STREAM = 16
    }
}
