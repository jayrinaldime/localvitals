"""Constants, GATT UUIDs, Module IDs, and GDSP stream IDs for Amazfit Helio Strap (stuttgartw)."""

from __future__ import annotations

from typing import Any

DRIVER_ID_ZEPP_HELIO_STRAP = "zepp_helio_strap"
ZEPP_SECRET_PREFIX = "zepp"  # noqa: S105

# BLE Advertising / Service UUIDs
HUAMI_SERVICE_UUID = "0000fee0-0000-1000-8000-00805f9b34fb"
DEFAULT_ZEPP_ADVERTISED_NAMES = ("Amazfit Helio Strap", "Stuttgart")

# GATT Characteristic UUIDs
CHAR_CHV2_WRITE = "00000016-0000-3512-2118-0009af100700"
CHAR_CHV2_NOTIFY = "00000017-0000-3512-2118-0009af100700"
CHAR_GDSP_DATA = "00000005-0000-3512-2118-0009af100700"
CHAR_HUAMI_BATTERY = "00000006-0000-3512-2118-0009af100700"
CHAR_STD_BATTERY = "00002a19-0000-1000-8000-00805f9b34fb"
CHAR_STD_HR_LIVE = "00002a37-0000-1000-8000-00805f9b34fb"
CHAR_STD_CURRENT_TIME = "00002a2b-0000-1000-8000-00805f9b34fb"
CHAR_DIS_FIRMWARE = "00002a26-0000-1000-8000-00805f9b34fb"
CHAR_DIS_HARDWARE = "00002a27-0000-1000-8000-00805f9b34fb"

# Channel V2 Framing Constants
CHV2_FRAME_DATA = 0x03
CHV2_FRAME_ACK = 0x04

CHV2_FLAG_FIRST = 0x01
CHV2_FLAG_LAST = 0x02
CHV2_FLAG_REQ_ACK = 0x04
CHV2_FLAG_ENCRYPTED = 0x08

CHV2_ACK_STATUS_OK = 0x01
CHV2_ACK_STATUS_UNSUPPORTED = 0x05

# ZeppOS Module IDs
MOD_ECHO = 0
MOD_SETTINGS = 10
MOD_ALARM = 15
MOD_REALTIME_ACTIVITY = 22
MOD_USER_INFO = 23
MOD_MOTOR_VIBRATE = 24
MOD_READINESS = 73
MOD_GDSP = 75
MOD_AUTH2 = 130

# Default set of modules requiring o4g encryption (also dynamically queried via Mod 0 cmd 0x03)
DEFAULT_ENCRYPTED_MODULES: frozenset[int] = frozenset({10, 12, 23, 24, 25, 26, 48, 54, 77, 129})

# GDSP Commands & Status Codes (Mod 75 / 0x004B)
GDSP_CMD_VERSION = 0x00
GDSP_CMD_HEADER = 0x01
GDSP_CMD_START_STREAM = 0x02
GDSP_CMD_CLOSE = 0x03
GDSP_PUSH_NEW_DATA = 0x11

GDSP_STATUS_SUCCESS = 0x01
GDSP_STATUS_UNKNOWN_CMD = 0x02
GDSP_STATUS_INVALID_PARAM = 0x03
GDSP_STATUS_OPERATION_FAILED = 0x04
GDSP_STATUS_INVALID_STATE = 0x05
GDSP_STATUS_BUSY = 0x07
GDSP_STATUS_CRC_MISMATCH = 0x08
GDSP_STATUS_UNAUTHORIZED = 0x0B

# GDSP Stream IDs (Milestone 1 canonical + Milestone 2 high-res & workouts)
GDSP_STREAM_ACTIVITY = 0x01
GDSP_STREAM_GPS_SUMMARY = 0x05
GDSP_STREAM_GPS_DETAIL = 0x06
GDSP_STREAM_PAI = 0x0D
GDSP_STREAM_AF_RESULT = 0x11
GDSP_STREAM_ALLDAY_STRESS = 0x13
GDSP_STREAM_SPO2 = 0x25
GDSP_STREAM_OSA_SPO2 = 0x26
GDSP_STREAM_OSA_EVENT = 0x27
GDSP_STREAM_WRIST_TEMP = 0x2E
GDSP_STREAM_RESP_RATE = 0x38
GDSP_STREAM_RESP_EVENT = 0x39
GDSP_STREAM_RHR = 0x3A
GDSP_STREAM_SPORTS_EFFECT = 0x3B
GDSP_STREAM_DAILY_MAX_HR = 0x3D
GDSP_STREAM_RECOVERY_HR = 0x46
GDSP_STREAM_SLEEP_RESULT = 0x48
GDSP_STREAM_HRV = 0x49
GDSP_STREAM_OSA_RESULT = 0x4A
GDSP_STREAM_HRV_SDNN = 0x4E
GDSP_STREAM_IWDC_SPORT_HR = 0x55
GDSP_STREAM_SECHRV2 = 0x57
GDSP_STREAM_TODAY_EXT = 0x58

# UserInfoModule (Mod 23) Bitmask Flags
USER_INFO_BIT_BIRTHDAY = 0x0001
USER_INFO_BIT_GENDER = 0x0002
USER_INFO_BIT_HEIGHT = 0x0004
USER_INFO_BIT_WEIGHT = 0x0008

# GDSP 0x48 Sleep Stage Codes -> canonical LocalVitals stage names
ZEPP_SLEEP_STAGE_MAP: dict[int, str] = {
    4: "light",
    5: "deep",
    7: "awake",
    8: "rem",
}

# SettingsModule (Mod 10) Categories & Field Types
SETTINGS_CAT_SOUND_VIBRATE = 0x03
SETTINGS_CAT_WEARING = 0x05
SETTINGS_CAT_HEALTH = 0x08
SETTINGS_CAT_SPORT = 0x09
SETTINGS_CAT_GENERAL = 0x0A

SETTINGS_FTYPE_INT = 0x01
SETTINGS_FTYPE_BOOL = 0x0B
SETTINGS_FTYPE_ENUM = 0x10
SETTINGS_FTYPE_TIME = 0x30

# Mod 10 HEALTH (cat=0x08, ver=3) Field IDs
HEALTH_FID_HR_FREQ = 1
HEALTH_FID_HIGH_HR_ALERT = 2
HEALTH_FID_LOW_HR_ALERT = 3
HEALTH_FID_ACTIVITY_HR = 4
HEALTH_FID_SCIENTIFIC_SLEEP = 17
HEALTH_FID_SLEEP_SPO2_OSA = 18
HEALTH_FID_ALLDAY_STRESS = 19
HEALTH_FID_HIGH_STRESS_ALERT = 20
HEALTH_FID_PPG_AFIB = 33
HEALTH_FID_AFIB_SLEEP_DND = 34
HEALTH_FID_ALLDAY_SPO2 = 49
HEALTH_FID_LOW_SPO2_ALERT = 50
HEALTH_FID_EXTERNAL_HR_BROADCAST = 131

HELIO_STRAP_CONFIG_SCHEMA: dict[str, Any] = {
    "driver_id": DRIVER_ID_ZEPP_HELIO_STRAP,
    "category": SETTINGS_CAT_HEALTH,
    "version": 3,
    "fields": [
        {
            "key": "hr_continuous",
            "field_id": HEALTH_FID_HR_FREQ,
            "ftype": SETTINGS_FTYPE_ENUM,
            "label": "Continuous Heart Rate",
            "type": "enum",
            "options": [0, 1, 5, 10, 30, 0xFE],
            "option_labels": {
                "0": "Off",
                "1": "1 min",
                "5": "5 min",
                "10": "10 min",
                "30": "30 min",
                "254": "1 sec (Continuous)",
            },
        },
        {
            "key": "spo2_auto",
            "field_id": HEALTH_FID_ALLDAY_SPO2,
            "ftype": SETTINGS_FTYPE_BOOL,
            "label": "All-Day Blood Oxygen (SpO2)",
            "type": "bool",
        },
        {
            "key": "stress_auto",
            "field_id": HEALTH_FID_ALLDAY_STRESS,
            "ftype": SETTINGS_FTYPE_BOOL,
            "label": "All-Day Stress Monitoring",
            "type": "bool",
        },
        {
            "key": "scientific_sleep",
            "field_id": HEALTH_FID_SCIENTIFIC_SLEEP,
            "ftype": SETTINGS_FTYPE_BOOL,
            "label": "Assisted / Scientific Sleep Monitoring",
            "type": "bool",
        },
        {
            "key": "sleep_spo2_osa",
            "field_id": HEALTH_FID_SLEEP_SPO2_OSA,
            "ftype": SETTINGS_FTYPE_BOOL,
            "label": "Sleep Breathing Quality (SpO2/OSA)",
            "type": "bool",
        },
        {
            "key": "external_hr_broadcast",
            "field_id": HEALTH_FID_EXTERNAL_HR_BROADCAST,
            "ftype": SETTINGS_FTYPE_BOOL,
            "label": "BLE Heart Rate Broadcast (0x2A37)",
            "type": "bool",
        },
    ],
}
