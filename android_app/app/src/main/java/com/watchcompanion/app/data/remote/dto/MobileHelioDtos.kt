package com.watchcompanion.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MobileHeartRate1mDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("minute_index")
    val minuteIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int = 0,
    @SerialName("avg_bpm")
    val avgBpm: Int,
    @SerialName("min_bpm")
    val minBpm: Int,
    @SerialName("max_bpm")
    val maxBpm: Int,
    @SerialName("sample_count")
    val sampleCount: Int = 1
)

@Serializable
data class MobileSkinTemperature1mDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("minute_index")
    val minuteIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int = 0,
    @SerialName("temp_c")
    val tempC: Double,
    @SerialName("flags")
    val flags: Int = 0
)

@Serializable
data class MobileSleepRespiratoryRateDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int = 0,
    @SerialName("breaths_per_min")
    val breathsPerMin: Double,
    @SerialName("is_event")
    val isEvent: Boolean = false,
    @SerialName("snr")
    val snr: Int? = null
)

@Serializable
data class MobileDailyReadinessMetricDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("resting_hr_bpm")
    val restingHrBpm: Int? = null,
    @SerialName("max_exercise_hr_bpm")
    val maxExerciseHrBpm: Int? = null,
    @SerialName("pai_score")
    val paiScore: Double? = null,
    @SerialName("biocharge_score")
    val biochargeScore: Int? = null,
    @SerialName("overnight_hrv_rmssd")
    val overnightHrvRmssd: Double? = null,
    @SerialName("overnight_hrv_sdnn")
    val overnightHrvSdnn: Double? = null,
    @SerialName("osa_odi")
    val osaOdi: Double? = null,
    @SerialName("osa_score")
    val osaScore: Int? = null,
    @SerialName("afib_event_count")
    val afibEventCount: Int = 0,
    @SerialName("avg_skin_temp_c")
    val avgSkinTempC: Double? = null,
    @SerialName("skin_temp_delta_c")
    val skinTempDeltaC: Double? = null,
    @SerialName("updated_utc")
    val updatedUtc: Long
)

@Serializable
data class MobileDeviceAlarmDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("alarm_slot")
    val alarmSlot: Int,
    @SerialName("hour")
    val hour: Int,
    @SerialName("minute")
    val minute: Int,
    @SerialName("repeat_mask")
    val repeatMask: Int = 0,
    @SerialName("enabled")
    val enabled: Boolean = true,
    @SerialName("snooze")
    val snooze: Boolean = false,
    @SerialName("title")
    val title: String = "",
    @SerialName("desired_state_json")
    val desiredStateJson: String? = null,
    @SerialName("applied_utc")
    val appliedUtc: Long? = null,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)
