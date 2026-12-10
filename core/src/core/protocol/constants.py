"""BLE protocol constants, GATT UUIDs, command IDs, and enumerations."""

from __future__ import annotations

# Primary 16-byte command service
UART_SERVICE_UUID = "6e40fff0-b5a3-f393-e0a9-e50e24dcca9e"
UART_WRITE_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
UART_NOTIFY_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

# BigData 0xBC service
BIGDATA_SERVICE_UUID = "de5bf728-d711-4e47-af26-65e3012a5dc7"
BIGDATA_NOTIFY_UUID = "de5bf729-d711-4e47-af26-65e3012a5dc7"
BIGDATA_WRITE_UUID = "de5bf72a-d711-4e47-af26-65e3012a5dc7"

# Standard Device Information Service (DIS 0x180A)
DIS_SERVICE_UUID = "0000180a-0000-1000-8000-00805f9b34fb"
DIS_FW_REV_UUID = "00002a26-0000-1000-8000-00805f9b34fb"
DIS_HW_REV_UUID = "00002a27-0000-1000-8000-00805f9b34fb"

# Primary 16-byte command IDs
CMD_SET_TIME = 0x01
CMD_BATTERY = 0x03
CMD_HR_HISTORY = 0x15
CMD_HR_CONFIG = 0x16
CMD_SPO2_CONFIG = 0x2C
CMD_STRESS_CONFIG = 0x36
CMD_STRESS_HISTORY = 0x37
CMD_HRV_CONFIG = 0x38
CMD_HRV_HISTORY = 0x39
CMD_CAPS_EXT = 0x3C
CMD_STEP_DETAILS = 0x43
CMD_LEGACY_SLEEP = 0x44
CMD_TODAY_TOTALS = 0x48
CMD_FIND_DEVICE = 0x50
CMD_LIVE_START = 0x69
CMD_LIVE_STOP = 0x6A
CMD_PUSH_73 = 0x73
CMD_WORKOUT_CONTROL = 0x77
CMD_PUSH_78 = 0x78
CMD_WORKOUT_TELEMETRY = 0x78
CMD_FACTORY_RESET = 0xFF

# Find Device payload (x8/m.java, V6/g.java)
FIND_DEVICE_PAYLOAD = bytes([0x55, 0xAA])

# BigData 0xBC command IDs
BD_SLEEP = 0x27
BD_MANUAL_HR = 0x28
BD_HOURLY_SPO2 = 0x2A
BD_NAP = 0x3E
BD_MANUAL_SPO2 = 0x49
BD_INTERVAL_HR = 0x75

# Push event subtypes under 0x73
PUSH_SUBTYPE_BATTERY = 0x0C
PUSH_SUBTYPE_HIGH_HR = 0x31
PUSH_SUBTYPE_DRINK_WATER = 0x32
PUSH_SUBTYPE_SEDENTARY = 0x33

# Live measurement types (0x69 / 0x6A)
LIVE_METRICS: dict[str, tuple[int, int, str, str]] = {
    "hr": (1, 0x00, "Heart Rate", "bpm"),
    "spo2": (3, 0x25, "Blood Oxygen (SpO2)", "%"),
    "stress": (8, 0x25, "Stress", "pts"),
    "hrv": (10, 0x25, "HRV", "ms"),
}

# Sleep stage codes (BigData 0x27 / 0x3E, verified against QWatch Pro e8/H1.java:m9651f)
# Raw watch wire codes: 0/1 = non-sleep gap, 2 = light, 3 = deep, 4 = rem, 5 = awake
SLEEP_STAGE_NAMES: dict[int, str] = {
    0: "awake",
    1: "awake",
    2: "light",
    3: "deep",
    4: "rem",
    5: "awake",
}
