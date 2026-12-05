package com.watchcompanion.app.ble.protocol

data class PrimaryCapabilities(
    val temperatureCard: Boolean,
    val watchfacePlate: Boolean,
    val heartRate: Boolean,
    val sleep: Boolean,
    val femaleHealth: Boolean,
    val spo2: Boolean,
    val bloodPressure: Boolean,
    val oneKeyMeasure: Boolean,
    val screenWidth: Int,
    val screenHeight: Int,
    val newSleep0x27: Boolean,
    val builtInGps: Boolean,
    val appMeasure0x69: Boolean,
    val bloodSugar: Boolean,
    val stress: Boolean,
    val hrv: Boolean
)

data class ExtendedCapabilities(
    val screenless: Boolean,
    val sedentaryReminder: Boolean,
    val drinkReminder: Boolean,
    val notifications: Boolean,
    val alarm: Boolean,
    val dnd: Boolean,
    val callReminder: Boolean,
    val ecg: Boolean,
    val audio: Boolean,
    val meetingRecord: Boolean,
    val watchBodyBattery: Boolean,
    val appStartSport: Boolean
)

data class ParsedBatteryReading(
    val deviceMac: String,
    val recordedTsUtc: Long,
    val levelPct: Int,
    val isCharging: Boolean,
    val source: String = "poll"
)

data class HrSensorConfig(
    val enabled: Boolean,
    val intervalMin: Int,
    val minSupportedInterval: Int = 5,
    val lowHrThreshold: Int = 0,
    val highHrThreshold: Int = 0,
    val warningSwitch: Int = 0,
    val rawHex: String = ""
)

data class SimpleSensorConfig(
    val enabled: Boolean,
    val intervalMin: Int? = null,
    val flag: Int = 0,
    val rawHex: String = ""
)

enum class ConfigSyncStatus {
    UNCONFIGURED,
    SYNCED,
    PENDING,
    DRIFT
}

data class ParsedHeartRate5m(
    val deviceMac: String,
    val localDate: String,
    val slotIndex: Int,
    val bucketTsUtc: Long,
    val tzOffsetMin: Int,
    val bpm: Int
)

data class ParsedActivity15m(
    val deviceMac: String,
    val localDate: String,
    val slotIndex: Int,
    val bucketTsUtc: Long,
    val tzOffsetMin: Int,
    val steps: Int,
    val calories: Int,
    val distanceM: Int
)

data class ParsedDailySummary(
    val deviceMac: String,
    val localDate: String,
    val totalSteps: Int,
    val runningSteps: Int,
    val calories: Int,
    val distanceM: Int,
    val activeSeconds: Int,
    val updatedUtc: Long
)

data class ParsedSpo2Hourly(
    val deviceMac: String,
    val localDate: String,
    val hourIndex: Int,
    val bucketTsUtc: Long,
    val tzOffsetMin: Int,
    val minSpo2: Int,
    val maxSpo2: Int
)

data class ParsedStress30m(
    val deviceMac: String,
    val localDate: String,
    val slotIndex: Int,
    val bucketTsUtc: Long,
    val tzOffsetMin: Int,
    val stressValue: Int
)

data class ParsedHrv30m(
    val deviceMac: String,
    val localDate: String,
    val slotIndex: Int,
    val bucketTsUtc: Long,
    val tzOffsetMin: Int,
    val hrvMs: Int
)

data class ParsedSleepSegment(
    val seqIndex: Int,
    val stage: String,
    val rawStageCode: Int,
    val startTsUtc: Long,
    val durationMin: Int
)

data class ParsedSleepSession(
    val deviceMac: String,
    val localDate: String,
    val isNap: Boolean,
    val startTsUtc: Long,
    val endTsUtc: Long,
    val tzOffsetMin: Int,
    val totalMin: Int,
    val deepMin: Int,
    val lightMin: Int,
    val remMin: Int,
    val awakeMin: Int,
    val protocolVersion: String,
    val segmentsSha256: String,
    val segments: List<ParsedSleepSegment>
)

data class ParsedPointMeasurement(
    val deviceMac: String,
    val metricType: String,
    val measuredTsUtc: Long,
    val tzOffsetMin: Int,
    val value: Double,
    val source: String
)

data class CollectorResult<T>(val records: List<T>, val fetchedRaw: Int, val skippedInvalid: Int)

enum class LiveMetricType(val typeCode: Int, val startParam: Int, val metricKey: String) {
    HR(typeCode = 1, startParam = 0x00, metricKey = "hr"),
    SPO2(typeCode = 3, startParam = 0x25, metricKey = "spo2"),
    STRESS(typeCode = 8, startParam = 0x25, metricKey = "stress"),
    HRV(typeCode = 10, startParam = 0x25, metricKey = "hrv")
}

enum class LiveErrorStatus {
    OK,
    DEVICE_ERROR,
    NOT_WORN
}

data class LiveReadingFrame(
    val isStop: Boolean,
    val metricTypeCode: Int,
    val errorCode: Int,
    val value: Int,
    val sbp: Int,
    val dbp: Int
) {
    val errorStatus: LiveErrorStatus
        get() = when (errorCode) {
            0 -> LiveErrorStatus.OK
            1 -> LiveErrorStatus.DEVICE_ERROR
            else -> LiveErrorStatus.NOT_WORN
        }
}

data class PushEvent(
    val cmdId: Int,
    val subtype: Int,
    val rawHex: String,
    val batteryPct: Int? = null,
    val isCharging: Boolean? = null,
    val highHrBpm: Int? = null,
    val eventName: String
)
