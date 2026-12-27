package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.MobileDailyReadinessMetricDto
import com.watchcompanion.app.data.remote.dto.MobileDeviceAlarmDto
import com.watchcompanion.app.data.remote.dto.MobileHeartRate1mDto
import com.watchcompanion.app.data.remote.dto.MobileSkinTemperature1mDto
import com.watchcompanion.app.data.remote.dto.MobileSleepRespiratoryRateDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto

/**
 * Persists pulled Amazfit Helio Strap high-resolution and readiness metrics into Room.
 */
object HelioSyncHandler {
    suspend fun mergePull(database: WatchDatabase, userId: Long, pull: MobileSyncPullResponseDto) {
        val dao = database.helioTelemetryDao()
        if (pull.heartRate1m.isNotEmpty()) {
            dao.upsertHeartRate1m(
                pull.heartRate1m.map { it.toEntity(userId) }
            )
        }
        if (pull.skinTemperature1m.isNotEmpty()) {
            dao.upsertSkinTemperature1m(
                pull.skinTemperature1m.map { it.toEntity(userId) }
            )
        }
        if (pull.sleepRespiratoryRate.isNotEmpty()) {
            dao.upsertSleepRespiratoryRate(
                pull.sleepRespiratoryRate.map { it.toEntity(userId) }
            )
        }
        if (pull.dailyReadinessMetrics.isNotEmpty()) {
            dao.upsertDailyReadiness(
                pull.dailyReadinessMetrics.map { it.toEntity(userId) }
            )
        }
        if (pull.deviceAlarms.isNotEmpty()) {
            dao.upsertDeviceAlarms(
                pull.deviceAlarms.map { it.toEntity() }
            )
        }
    }

    private fun MobileHeartRate1mDto.toEntity(userId: Long) = HeartRate1mEntity(
        userId = userId,
        sourceDeviceMac = deviceMac,
        localDate = localDate,
        minuteIndex = minuteIndex,
        bucketTsUtc = bucketTsUtc,
        tzOffsetMin = tzOffsetMin,
        avgBpm = avgBpm,
        minBpm = minBpm,
        maxBpm = maxBpm,
        sampleCount = sampleCount,
        syncState = SyncState.SYNCED
    )

    private fun MobileSkinTemperature1mDto.toEntity(userId: Long) = SkinTemperature1mEntity(
        userId = userId,
        sourceDeviceMac = deviceMac,
        localDate = localDate,
        minuteIndex = minuteIndex,
        bucketTsUtc = bucketTsUtc,
        tzOffsetMin = tzOffsetMin,
        tempC = tempC,
        flags = flags,
        syncState = SyncState.SYNCED
    )

    private fun MobileSleepRespiratoryRateDto.toEntity(userId: Long) = SleepRespiratoryRateEntity(
        userId = userId,
        sourceDeviceMac = deviceMac,
        measuredTsUtc = measuredTsUtc,
        localDate = localDate,
        tzOffsetMin = tzOffsetMin,
        breathsPerMin = breathsPerMin,
        isEvent = isEvent,
        snr = snr,
        syncState = SyncState.SYNCED
    )

    private fun MobileDailyReadinessMetricDto.toEntity(userId: Long) = DailyReadinessMetricEntity(
        userId = userId,
        sourceDeviceMac = deviceMac,
        localDate = localDate,
        restingHrBpm = restingHrBpm,
        maxExerciseHrBpm = maxExerciseHrBpm,
        paiScore = paiScore,
        biochargeScore = biochargeScore,
        overnightHrvRmssd = overnightHrvRmssd,
        overnightHrvSdnn = overnightHrvSdnn,
        osaOdi = osaOdi,
        osaScore = osaScore,
        afibEventCount = afibEventCount,
        avgSkinTempC = avgSkinTempC,
        skinTempDeltaC = skinTempDeltaC,
        updatedUtc = updatedUtc,
        syncState = SyncState.SYNCED
    )

    private fun MobileDeviceAlarmDto.toEntity() = DeviceAlarmEntity(
        deviceMac = deviceMac,
        alarmSlot = alarmSlot,
        hour = hour,
        minute = minute,
        repeatMask = repeatMask,
        enabled = enabled,
        snooze = snooze,
        title = title,
        desiredStateJson = desiredStateJson,
        appliedUtc = appliedUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc,
        syncState = SyncState.SYNCED
    )
}
