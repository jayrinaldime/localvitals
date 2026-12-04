package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.Activity15mPushDto
import com.watchcompanion.app.data.remote.dto.BatteryReadingPushDto
import com.watchcompanion.app.data.remote.dto.DailyActivitySummaryPushDto
import com.watchcompanion.app.data.remote.dto.HeartRate5mPushDto
import com.watchcompanion.app.data.remote.dto.Hrv30mPushDto
import com.watchcompanion.app.data.remote.dto.MobileActivityDto
import com.watchcompanion.app.data.remote.dto.MobileBatteryDto
import com.watchcompanion.app.data.remote.dto.MobileHeartRateDto
import com.watchcompanion.app.data.remote.dto.MobileHrvDto
import com.watchcompanion.app.data.remote.dto.MobileSleepSessionDto
import com.watchcompanion.app.data.remote.dto.MobileSpo2Dto
import com.watchcompanion.app.data.remote.dto.MobileStressDto
import com.watchcompanion.app.data.remote.dto.PointMeasurementPushDto
import com.watchcompanion.app.data.remote.dto.SleepSegmentPushDto
import com.watchcompanion.app.data.remote.dto.SleepSessionPushDto
import com.watchcompanion.app.data.remote.dto.Spo2HourlyPushDto
import com.watchcompanion.app.data.remote.dto.Stress30mPushDto

internal fun MobileHeartRateDto.toEntity(userId: Long): HeartRate5mEntity = HeartRate5mEntity(
    userId = userId,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    bpm = bpm,
    syncState = SyncState.SYNCED
)

internal fun MobileActivityDto.toEntity(userId: Long): Activity15mEntity = Activity15mEntity(
    userId = userId,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    steps = steps,
    calories = calories,
    distanceM = distanceM,
    syncState = SyncState.SYNCED
)

internal fun MobileSpo2Dto.toEntity(userId: Long): Spo2HourlyEntity = Spo2HourlyEntity(
    userId = userId,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    hourIndex = hourIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    minSpo2 = minSpo2,
    maxSpo2 = maxSpo2,
    syncState = SyncState.SYNCED
)

internal fun MobileStressDto.toEntity(userId: Long): Stress30mEntity = Stress30mEntity(
    userId = userId,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    stressValue = stressValue,
    syncState = SyncState.SYNCED
)

internal fun MobileHrvDto.toEntity(userId: Long): Hrv30mEntity = Hrv30mEntity(
    userId = userId,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    hrvMs = hrvMs,
    syncState = SyncState.SYNCED
)

internal fun MobileSleepSessionDto.toEntities(userId: Long): Pair<SleepSessionEntity, List<SleepSegmentEntity>> {
    val key = SleepSessionEntity.buildSessionKey(userId, sourceDeviceMac, isNap, startTsUtc)
    val session = SleepSessionEntity(
        sessionKey = key,
        userId = userId,
        sourceDeviceMac = sourceDeviceMac,
        localDate = localDate,
        isNap = isNap,
        startTsUtc = startTsUtc,
        endTsUtc = endTsUtc,
        tzOffsetMin = tzOffsetMin,
        totalMin = totalMin,
        deepMin = deepMin,
        lightMin = lightMin,
        remMin = remMin,
        awakeMin = awakeMin,
        syncState = SyncState.SYNCED
    )
    val segmentEntities = segments.map { seg ->
        SleepSegmentEntity(
            sessionKey = key,
            seqIndex = seg.seqIndex,
            stage = seg.stage,
            rawStageCode = seg.rawStageCode,
            startTsUtc = seg.startTsUtc,
            durationMin = seg.durationMin
        )
    }
    return session to segmentEntities
}

internal fun MobileBatteryDto.toEntity(): BatteryReadingEntity = BatteryReadingEntity(
    deviceMac = deviceMac,
    recordedTsUtc = recordedTsUtc,
    levelPct = levelPct,
    isCharging = isCharging,
    source = source,
    syncState = SyncState.SYNCED
)

internal fun HeartRate5mEntity.toPushDto(): HeartRate5mPushDto = HeartRate5mPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    bpm = bpm
)

internal fun Activity15mEntity.toPushDto(): Activity15mPushDto = Activity15mPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    steps = steps,
    calories = calories,
    distanceM = distanceM
)

internal fun DailyActivitySummaryEntity.toPushDto(): DailyActivitySummaryPushDto = DailyActivitySummaryPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    totalSteps = totalSteps,
    runningSteps = runningSteps,
    calories = calories,
    distanceM = distanceM,
    activeSeconds = activeSeconds,
    updatedUtc = updatedUtc
)

internal fun Spo2HourlyEntity.toPushDto(): Spo2HourlyPushDto = Spo2HourlyPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    hourIndex = hourIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    minSpo2 = minSpo2,
    maxSpo2 = maxSpo2
)

internal fun Stress30mEntity.toPushDto(): Stress30mPushDto = Stress30mPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    stressValue = stressValue
)

internal fun Hrv30mEntity.toPushDto(): Hrv30mPushDto = Hrv30mPushDto(
    deviceMac = sourceDeviceMac,
    localDate = localDate,
    slotIndex = slotIndex,
    bucketTsUtc = bucketTsUtc,
    tzOffsetMin = tzOffsetMin,
    hrvMs = hrvMs
)

internal fun SleepSessionEntity.toPushDto(segments: List<SleepSegmentEntity>): SleepSessionPushDto =
    SleepSessionPushDto(
        deviceMac = sourceDeviceMac,
        localDate = localDate,
        isNap = isNap,
        startTsUtc = startTsUtc,
        endTsUtc = endTsUtc,
        tzOffsetMin = tzOffsetMin,
        totalMin = totalMin,
        deepMin = deepMin,
        lightMin = lightMin,
        remMin = remMin,
        awakeMin = awakeMin,
        protocolVersion = protocolVersion ?: "bigdata_0x27",
        segmentsSha256 = segmentsSha256 ?: "0".repeat(64),
        segments = segments.map { seg ->
            SleepSegmentPushDto(
                seqIndex = seg.seqIndex,
                stage = seg.stage,
                rawStageCode = seg.rawStageCode,
                startTsUtc = seg.startTsUtc,
                durationMin = seg.durationMin
            )
        }
    )

internal fun PointMeasurementEntity.toPushDto(): PointMeasurementPushDto = PointMeasurementPushDto(
    deviceMac = sourceDeviceMac,
    metricType = metricType,
    measuredTsUtc = measuredTsUtc,
    tzOffsetMin = tzOffsetMin,
    value = value,
    source = source
)

internal fun BatteryReadingEntity.toPushDto(): BatteryReadingPushDto = BatteryReadingPushDto(
    deviceMac = deviceMac,
    recordedTsUtc = recordedTsUtc,
    levelPct = levelPct,
    isCharging = isCharging,
    source = source
)
