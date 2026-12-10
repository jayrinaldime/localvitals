package com.watchcompanion.app.ble.protocol

import java.util.UUID

/**
 * Pure Kotlin GATT UUIDs, command IDs, and device matching constants for `HK13_XXXX` watches.
 * Mirrors `core/src/core/protocol/constants.py` and `docs/bluetooth_spec.md` with zero `android.*` imports.
 */
object BleConstants {
    // Primary 16-byte command service
    val UART_SERVICE_UUID: UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    val UART_WRITE_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val UART_NOTIFY_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")

    // BigData 0xBC service
    val BIGDATA_SERVICE_UUID: UUID = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
    val BIGDATA_NOTIFY_UUID: UUID = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
    val BIGDATA_WRITE_UUID: UUID = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")

    // Standard Device Information Service (DIS 0x180A)
    val DIS_SERVICE_UUID: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    val DIS_FW_REV_UUID: UUID = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")
    val DIS_HW_REV_UUID: UUID = UUID.fromString("00002a27-0000-1000-8000-00805f9b34fb")
    val DIS_SW_REV_UUID: UUID = UUID.fromString("00002a28-0000-1000-8000-00805f9b34fb")

    // Client Characteristic Configuration Descriptor (CCCD 0x2902)
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    val ENABLE_NOTIFICATION_VALUE: ByteArray = byteArrayOf(0x01, 0x00)
    val DISABLE_NOTIFICATION_VALUE: ByteArray = byteArrayOf(0x00, 0x00)

    // Primary 16-byte command IDs
    const val CMD_SET_TIME: Int = 0x01
    const val CMD_BATTERY: Int = 0x03
    const val CMD_HR_HISTORY: Int = 0x15
    const val CMD_HR_CONFIG: Int = 0x16
    const val CMD_SPO2_CONFIG: Int = 0x2C
    const val CMD_STRESS_CONFIG: Int = 0x36
    const val CMD_STRESS_HISTORY: Int = 0x37
    const val CMD_HRV_CONFIG: Int = 0x38
    const val CMD_HRV_HISTORY: Int = 0x39
    const val CMD_CAPS_EXT: Int = 0x3C
    const val CMD_STEP_DETAILS: Int = 0x43
    const val CMD_LEGACY_SLEEP: Int = 0x44
    const val CMD_TODAY_TOTALS: Int = 0x48
    const val CMD_FIND_DEVICE: Int = 0x50
    const val CMD_LIVE_START: Int = 0x69
    const val CMD_LIVE_STOP: Int = 0x6A
    const val CMD_NOTIFICATION_PUSH: Int = 0x72
    const val CMD_PUSH_73: Int = 0x73
    const val CMD_WORKOUT_CONTROL: Int = 0x77
    const val CMD_PUSH_78: Int = 0x78
    const val CMD_WORKOUT_TELEMETRY: Int = 0x78
    const val CMD_FACTORY_RESET: Int = 0xFF

    // BigData 0xBC command IDs
    const val BIGDATA_HEADER: Int = 0xBC
    const val BD_SLEEP: Int = 0x27
    const val BD_MANUAL_HR: Int = 0x28
    const val BD_HOURLY_SPO2: Int = 0x2A
    const val BD_NAP: Int = 0x3E
    const val BD_MANUAL_SPO2: Int = 0x49
    const val BD_INTERVAL_HR: Int = 0x75

    // Find Device payload (x8/m.java, V6/g.java)
    val FIND_DEVICE_PAYLOAD: ByteArray = byteArrayOf(0x55, 0xAA.toByte())

    // Notification push constants
    const val DEFAULT_NOTIFY_TYPE: Int = 0x05

    // Push event subtypes under 0x73 / 0x78
    const val PUSH_SUBTYPE_BATTERY: Int = 0x0C
    const val PUSH_SUBTYPE_HIGH_HR: Int = 0x31
    const val PUSH_SUBTYPE_DRINK_WATER: Int = 0x32
    const val PUSH_SUBTYPE_SEDENTARY: Int = 0x33

    // Sync lookback caps matching core/config.py
    const val MAX_ACTIVITY_LOOKBACK_DAYS: Int = 30
    const val MAX_BIOMETRIC_LOOKBACK_DAYS: Int = 7

    // Discovery hints matching core/ble/discovery.py
    val WATCH_SERVICE_HINTS: Set<UUID> = setOf(
        UART_SERVICE_UUID,
        BIGDATA_SERVICE_UUID,
        UUID.fromString("0000fee7-0000-1000-8000-00805f9b34fb")
    )

    val WATCH_NAME_PREFIXES: List<String> = listOf(
        "hk",
        "r0",
        "p8",
        "p2",
        "p7",
        "qc",
        "colmi",
        "watch",
        "ring"
    )

    // Verified against QWatch Pro e8/H1.java:m9651f: 0/1=gap, 2=light, 3=deep, 4=rem, 5=awake
    val SLEEP_STAGE_NAMES: Map<Int, String> = mapOf(
        0 to "awake",
        1 to "awake",
        2 to "light",
        3 to "deep",
        4 to "rem",
        5 to "awake"
    )

    private val MAC_REGEX = Regex("^[0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}$")

    fun isMacAddress(value: String): Boolean = MAC_REGEX.matches(value.trim())

    fun normalizeMac(value: String): String = value.trim().replace('-', ':').uppercase()

    fun isLikelyWatchName(name: String?): Boolean {
        val cleaned = name?.trim()?.lowercase() ?: return false
        return WATCH_NAME_PREFIXES.any { cleaned.startsWith(it) }
    }
}
