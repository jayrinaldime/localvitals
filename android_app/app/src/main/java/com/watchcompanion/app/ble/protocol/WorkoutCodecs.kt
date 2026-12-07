package com.watchcompanion.app.ble.protocol

enum class WorkoutAction(val code: Int) {
    START(1),
    PAUSE(2),
    RESUME(3),
    STOP(4)
}

object WorkoutSportType {
    const val RUNNING: Int = 7
    const val WORKOUT: Int = 10
    const val INDOOR_CYCLING: Int = 24
    const val ELLIPTICAL: Int = 26
    const val ROWING: Int = 27
}

enum class WorkoutTelemetryStatus(val code: Int) {
    RUNNING(1),
    PAUSED(2),
    ENDED(3),
    STOP_REQUESTED(4),
    RESUMED(5),
    UNKNOWN(-1);

    companion object {
        fun fromCode(code: Int): WorkoutTelemetryStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class LiveWorkoutTelemetry(
    val sportType: Int,
    val status: WorkoutTelemetryStatus,
    val rawStatus: Int,
    val durationSec: Int,
    val heartRateBpm: Int,
    val steps: Int,
    val distanceM: Int,
    val caloriesCal: Int
) {
    val caloriesKcal: Int
        get() = caloriesCal / CALORIES_PER_KCAL

    companion object {
        private const val CALORIES_PER_KCAL = 1000
    }
}

/**
 * Pure-Kotlin `0x77` app-controlled workout command builder.
 * Mirrors `core/src/core/protocol/workout.py`.
 */
object WorkoutControlCommand {
    fun buildPayload(action: WorkoutAction, sportType: Int): ByteArray {
        require(sportType in 0..MAX_BYTE) { "Invalid sportType: $sportType (expected 0..255)" }
        return byteArrayOf(action.code.toByte(), (sportType and MAX_BYTE).toByte())
    }

    fun buildFrame(action: WorkoutAction, sportType: Int): ByteArray =
        Packet16.buildFrame(BleConstants.CMD_WORKOUT_CONTROL, buildPayload(action, sportType))

    private const val MAX_BYTE = 0xFF
}

/**
 * Pure-Kotlin `0x78` live workout telemetry parser (big-endian `u16`/`u24`).
 * Mirrors `core/src/core/protocol/workout.py`.
 */
object LiveWorkoutTelemetryParser {
    private const val OFFSET_SPORT_TYPE = 0
    private const val OFFSET_STATUS = 1
    private const val OFFSET_DURATION_SEC = 2
    private const val OFFSET_HEART_RATE = 4
    private const val OFFSET_STEPS = 5
    private const val OFFSET_DISTANCE_M = 8
    private const val OFFSET_CALORIES_CAL = 11

    fun parsePayload(payload14: ByteArray): LiveWorkoutTelemetry {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) {
            "Expected >= ${Packet16.MAX_PAYLOAD_SIZE}-byte 0x78 payload, got ${payload14.size}"
        }
        val rawStatus = payload14.u8(OFFSET_STATUS)
        return LiveWorkoutTelemetry(
            sportType = payload14.u8(OFFSET_SPORT_TYPE),
            status = WorkoutTelemetryStatus.fromCode(rawStatus),
            rawStatus = rawStatus,
            durationSec = payload14.u16Be(OFFSET_DURATION_SEC),
            heartRateBpm = payload14.u8(OFFSET_HEART_RATE),
            steps = payload14.u24Be(OFFSET_STEPS),
            distanceM = payload14.u24Be(OFFSET_DISTANCE_M),
            caloriesCal = payload14.u24Be(OFFSET_CALORIES_CAL)
        )
    }

    fun parseFrame(packet16b: ByteArray): LiveWorkoutTelemetry? {
        if (packet16b.size != Packet16.FRAME_SIZE) return null
        val parsed = Packet16.parseFrame(packet16b)
        if (parsed.cmdId != BleConstants.CMD_WORKOUT_TELEMETRY) return null
        return parsePayload(parsed.payload14)
    }
}
