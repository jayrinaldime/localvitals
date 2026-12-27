package com.watchcompanion.app.ble.protocol.zepp

import java.util.UUID

/**
 * Constants, GATT UUIDs, Module IDs, and GDSP stream IDs for Amazfit Helio Strap (`stuttgartw`).
 * Pure Kotlin (zero `android.*` imports) matching `core/src/core/ble/zepp/constants.py`.
 */
object ZeppConstants {
    const val DRIVER_ID_HK13 = "qcwireless_hk13"
    const val DRIVER_ID_ZEPP_HELIO_STRAP = "zepp_helio_strap"

    val ADVERTISED_NAME_PREFIXES = listOf("Amazfit Helio Strap", "Stuttgart")

    // Advertising / Service UUIDs
    val HUAMI_SERVICE_UUID: UUID = UUID.fromString("0000fee0-0000-1000-8000-00805f9b34fb")
    val STD_HRS_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    val STD_BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val STD_CTS_SERVICE_UUID: UUID = UUID.fromString("00001805-0000-1000-8000-00805f9b34fb")
    val DIS_SERVICE_UUID: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")

    // GATT Characteristic UUIDs
    val CHAR_CHV2_WRITE: UUID = UUID.fromString("00000016-0000-3512-2118-0009af100700")
    val CHAR_CHV2_NOTIFY: UUID = UUID.fromString("00000017-0000-3512-2118-0009af100700")
    val CHAR_GDSP_DATA: UUID = UUID.fromString("00000005-0000-3512-2118-0009af100700")
    val CHAR_HUAMI_BATTERY: UUID = UUID.fromString("00000006-0000-3512-2118-0009af100700")
    val CHAR_STD_BATTERY: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    val CHAR_STD_HR_LIVE: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    val CHAR_STD_CURRENT_TIME: UUID = UUID.fromString("00002a2b-0000-1000-8000-00805f9b34fb")
    val CHAR_DIS_FIRMWARE: UUID = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")
    val CHAR_DIS_HARDWARE: UUID = UUID.fromString("00002a27-0000-1000-8000-00805f9b34fb")

    // Channel V2 Framing Constants
    const val CHV2_FRAME_DATA = 0x03
    const val CHV2_FRAME_ACK = 0x04

    const val CHV2_FLAG_FIRST = 0x01
    const val CHV2_FLAG_LAST = 0x02
    const val CHV2_FLAG_REQ_ACK = 0x04
    const val CHV2_FLAG_ENCRYPTED = 0x08

    const val CHV2_ACK_STATUS_OK = 0x01
    const val CHV2_ACK_STATUS_UNSUPPORTED = 0x05

    // ZeppOS Module IDs
    const val MOD_ECHO = 0
    const val MOD_SETTINGS = 10
    const val MOD_ALARM = 15
    const val MOD_REALTIME_ACTIVITY = 22
    const val MOD_USER_INFO = 23
    const val MOD_MOTOR_VIBRATE = 24
    const val MOD_READINESS = 73
    const val MOD_GDSP = 75
    const val MOD_AUTH2 = 130

    val DEFAULT_ENCRYPTED_MODULES: Set<Int> = setOf(10, 12, 23, 24, 25, 26, 48, 54, 77, 129)

    // GDSP Commands & Status Codes (Mod 75 / 0x004B)
    const val GDSP_CMD_VERSION = 0x00
    const val GDSP_CMD_HEADER = 0x01
    const val GDSP_CMD_START_STREAM = 0x02
    const val GDSP_CMD_CLOSE = 0x03
    const val GDSP_PUSH_NEW_DATA = 0x11

    const val GDSP_STATUS_SUCCESS = 0x01
    const val GDSP_STATUS_UNKNOWN_CMD = 0x02
    const val GDSP_STATUS_INVALID_PARAM = 0x03
    const val GDSP_STATUS_OPERATION_FAILED = 0x04
    const val GDSP_STATUS_INVALID_STATE = 0x05
    const val GDSP_STATUS_BUSY = 0x07
    const val GDSP_STATUS_CRC_MISMATCH = 0x08
    const val GDSP_STATUS_UNAUTHORIZED = 0x0B

    // GDSP Stream IDs
    const val GDSP_STREAM_ACTIVITY = 0x01
    const val GDSP_STREAM_GPS_SUMMARY = 0x05
    const val GDSP_STREAM_GPS_DETAIL = 0x06
    const val GDSP_STREAM_PAI = 0x0D
    const val GDSP_STREAM_AF_RESULT = 0x11
    const val GDSP_STREAM_ALLDAY_STRESS = 0x13
    const val GDSP_STREAM_SPO2 = 0x25
    const val GDSP_STREAM_OSA_SPO2 = 0x26
    const val GDSP_STREAM_OSA_EVENT = 0x27
    const val GDSP_STREAM_WRIST_TEMP = 0x2E
    const val GDSP_STREAM_RESP_RATE = 0x38
    const val GDSP_STREAM_RESP_EVENT = 0x39
    const val GDSP_STREAM_RHR = 0x3A
    const val GDSP_STREAM_SPORTS_EFFECT = 0x3B
    const val GDSP_STREAM_DAILY_MAX_HR = 0x3D
    const val GDSP_STREAM_RECOVERY_HR = 0x46
    const val GDSP_STREAM_SLEEP_RESULT = 0x48
    const val GDSP_STREAM_HRV = 0x49
    const val GDSP_STREAM_OSA_RESULT = 0x4A
    const val GDSP_STREAM_HRV_SDNN = 0x4E
    const val GDSP_STREAM_IWDC_SPORT_HR = 0x55
    const val GDSP_STREAM_SECHRV2 = 0x57
    const val GDSP_STREAM_TODAY_EXT = 0x58

    // UserInfoModule (Mod 23) Bitmask Flags
    const val USER_INFO_BIT_BIRTHDAY = 0x0001
    const val USER_INFO_BIT_GENDER = 0x0002
    const val USER_INFO_BIT_HEIGHT = 0x0004
    const val USER_INFO_BIT_WEIGHT = 0x0008

    // GDSP 0x48 Sleep Stage Codes -> canonical LocalVitals stage names
    val SLEEP_STAGE_MAP: Map<Int, String> = mapOf(
        4 to "light",
        5 to "deep",
        7 to "awake",
        8 to "rem"
    )

    // SettingsModule (Mod 10) Categories & Field Types
    const val SETTINGS_CAT_HEALTH = 0x08
    const val SETTINGS_FTYPE_INT = 0x01
    const val SETTINGS_FTYPE_BOOL = 0x0B
    const val SETTINGS_FTYPE_ENUM = 0x10
    const val SETTINGS_FTYPE_TIME = 0x30

    // Mod 10 HEALTH (cat=0x08, ver=3) Field IDs
    const val HEALTH_FID_HR_FREQ = 1
    const val HEALTH_FID_HIGH_HR_ALERT = 2
    const val HEALTH_FID_LOW_HR_ALERT = 3
    const val HEALTH_FID_ACTIVITY_HR = 4
    const val HEALTH_FID_SCIENTIFIC_SLEEP = 17
    const val HEALTH_FID_SLEEP_SPO2_OSA = 18
    const val HEALTH_FID_ALLDAY_STRESS = 19
    const val HEALTH_FID_HIGH_STRESS_ALERT = 20
    const val HEALTH_FID_PPG_AFIB = 33
    const val HEALTH_FID_AFIB_SLEEP_DND = 34
    const val HEALTH_FID_ALLDAY_SPO2 = 49
    const val HEALTH_FID_LOW_SPO2_ALERT = 50
    const val HEALTH_FID_EXTERNAL_HR_BROADCAST = 131
}
