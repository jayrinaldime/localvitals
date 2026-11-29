# `HK13_XXXX` Watch Capability & Sensor Investigation

> **Date:** 2026-11-28
> **Target Device:** `HK13_XXXX` (`AA:BB:CC:DD:EE:FF`, macOS CoreBluetooth UUID `00000000-0000-0000-0000-000000000000`)
> **Verified Firmware / Hardware:** `HK13_1.00.10_260902` / `HK13_V1.0` (via DIS `0x180A` `0x2A26` / `0x2A27`; `0x2A28` Software Rev not present)
> **APK Reference:** `com.qcwireless.qcwatch` v1.0.3.61 ([`src_apk/decompiled/sources/`](../src_apk/decompiled/sources/))
> **Protocol Reference:** [`bluetooth_spec.md`](./bluetooth_spec.md)

---

## 1. Raw Live BLE Probe Results

All commands were sent non-destructively over the Primary Command Service (`6e40fff0-b5a3-f393-e0a9-e50e24dcca9e`, write `6e400002`, notify `6e400003`):

| Command | Request Purpose | Raw 16-Byte Response (Hex) | Decoded Result |
| --- | --- | --- | --- |
| **`0x01`** | Set Time & Primary Capability Bitmask | `01 00 00 01 12 00 00 00 00 01 00 20 00 00 30 65` | See Section 2.1 |
| **`0x3C`** | Extended Device Support Bitmask | `3c 00 40 00 20 00 00 00 00 00 00 00 00 00 00 9c` | See Section 2.2 |
| **`0x03`** | Battery & Charging State | `03 63 01 00 00 00 00 00 00 00 00 00 00 00 00 67` | **99%**, Charging (`0x01`) |
| **`0x16 [1]`** | Continuous Heart Rate Config | `16 01 01 0a 05 00 00 00 00 00 00 00 00 00 00 27` | **Enabled** (`0x01`), interval **10 min** (`0x0A`) |
| **`0x2C [1]`** | Timed SpO2 Config | `2c 01 01 00 00 00 00 00 00 00 00 00 00 00 00 2e` | **Enabled** (`0x01`) |
| **`0x36 [1]`** | Continuous Stress Config | `36 01 01 00 00 00 00 00 00 00 00 00 00 00 00 38` | **Enabled** (`0x01`) |
| **`0x38 [1]`** | Continuous HRV Config | `38 01 01 00 00 00 00 00 00 00 00 00 00 00 00 3a` | **Enabled** (`0x01`) |
| **`0x3E [1]`** | Temperature Config | `3e 01 01 00 00 00 00 00 00 00 00 00 00 00 00 40` | Acked `0x01`, though `0x01` `b[0]=0` disables the Temperature UI card |
| **`0x3B [1, 3]`** | Automatic Workout Recognition | `3b 01 03 00 00 00 00 00 00 00 00 00 00 00 00 3f` | **`state = 0` (Unsupported)**, `start_min = 0`, `stop_min = 0` |
| **`0x48`** | Today's Total Steps / Cal / Dist | `48 00 00 00 00 00 00 00 00 00 00 00 00 00 00 48` | Supported (`0` steps / `0` running steps / `0` cal / `0` m at time of read) |
| **`0x05 [1]`** | Wrist-Raise Wake Config | `85 ee 00 00 00 00 00 00 00 00 00 00 00 00 00 73` | **Unsupported** (error flag `0x80` set on `0x05` → `0x85`) |

---

## 2. Capability Bitmask Decoding

### 2.1 Primary Feature Bitmask (`0x01` — [`X6/M.java`](../src_apk/decompiled/sources/X6/M.java#L106-L152), [`w8/f.java`](../src_apk/decompiled/sources/w8/f.java#L70-L170), [`q9/C1698h.java`](../src_apk/decompiled/sources/q9/C1698h.java#L135-L212))

Payload `b[0..13]` = `00 00 01 12 00 00 00 00 01 00 20 00 00 30`:

| Payload Byte | Value | Bit / Condition | Field (`X6/M`) | Feature Name | `HK13_XXXX` |
| --- | --- | --- | --- | --- | --- |
| `b[0]` | `0x00` | `== 1` | `f8278b` | Body Temperature Card | `false` |
| `b[1]` | `0x00` | `& 0x01` | `f8279c` (`mSupportPlate`) | Watchface / Display Plate | `false` |
| `b[1]` | `0x00` | `& 0x40 == 0` | `!f8272C` | Heart Rate | **`true`** |
| `b[1]` | `0x00` | `& 0x80 == 0` | `!f8273D` | Sleep | **`true`** |
| `b[2]` | `0x01` | `& 0x01` | `f8280d` | Female Health (`mSupportMenstruation`) | **`true`** |
| `b[3]` | `0x12` | `& 0x02` | `f8281e` | Blood Oxygen (SpO2) | **`true`** |
| `b[3]` | `0x12` | `& 0x04` | `f8282f` | Blood Pressure | `false` |
| `b[3]` | `0x12` | `& 0x08` | `f8283g` | Reserved / Extra Biometric | `false` |
| `b[3]` | `0x12` | `& 0x10` | `h` | One-Key Measurement *(app fakes SpO2 & Fatigue)* | **`true`** |
| `b[3]` | `0x12` | `& 0x40 == 0` | `f8294s` | WeChat Sport Sync (`Action_Support_WeChat`) | **`true`** |
| `b[3]` | `0x12` | `& 0x80` | `f8295t` | Device Avatar (`Action_deviceAvatarSupport`) | `false` |
| `b[4..7]` | `00 00 00 00` | `u16 LE` × 2 | `f8297v`, `w` | Screen Resolution (`width × height`) | `0 × 0` (Screenless) |
| `b[8]` | `0x01` | `== 1` | `f8284i` | New Sleep Protocol (`0x27` BigData) | **`true`** |
| `b[9]` | `0x00` | raw | `f8285j` | Watchface Count (defaults to `6` when `0`) | `0` |
| `b[10]` | `0x20` | `& 0x01` | `f8286k` | Contacts (`Action_SupportContact`) | `false` |
| `b[10]` | `0x20` | `& 0x02` | `f8298x` | Lyrics (`Action_lyricsSupport`) | `false` |
| `b[10]` | `0x20` | `& 0x04` | `f8299y` | Album (`Action_AlbumSupport`) | `false` |
| `b[10]` | `0x20` | `& 0x08` | `f8300z` | Built-in GPS (`Action_GPSSupport`) | `false` |
| `b[10]` | `0x20` | `& 0x10` | `f8270A` | JieLi Local Music (`Action_JieLiMusic`) | `false` |
| `b[10]` | `0x20` | `& 0x20` | `f8277H` | App-Initiated Real-Time Measurement (`mSupportAppMeasure`) | **`true`** |
| `b[11]` | `0x00` | `& 0x10` | `f8291p` | Music Control (`Action_musicSupport`) | `false` |
| `b[11]` | `0x00` | `& 0x40` | `f8293r` | E-book (`Action_Ebook`) | `false` |
| `b[11]` | `0x00` | `& 0x80` | `f8296u` | Blood Sugar (`Action_bloodSugarSupport`) | `false` |
| `b[13]` | `0x30` | `& 0x04` | `f8271B` | 4G / LTE (`Action_support4G`) | `false` |
| `b[13]` | `0x30` | `& 0x10` | `f8274E` | Stress (`Action_pressureSupport`) | **`true`** |
| `b[13]` | `0x30` | `& 0x20` | `f8275F` | HRV (`Action_hrvSupport`) | **`true`** |

### 2.2 Extended Capability Bitmask (`0x3C` — [`X6/C0396m.java`](../src_apk/decompiled/sources/X6/C0396m.java#L131-L206), [`db/C0783g.java`](../src_apk/decompiled/sources/db/C0783g.java#L283-L461))

Payload `b[0..13]` = `00 40 00 20 00 00 00 00 00 00 00 00 00 00`:

| Payload Byte | Value | Bit Mask | Capability Flag | `HK13_XXXX` |
| --- | --- | --- | --- | --- |
| `b[1]` | `0x40` | `& 0x40` | `deviceNoScreen` (`Action_DeviceNotScreen`) | **`true`** |
| `b[3]` | `0x20` | `& 0x04` | `supportLongSit` (Sedentary Reminder) | `false` |
| `b[3]` | `0x20` | `& 0x08` | `supportDrink` (Drink Water Reminder) | `false` |
| `b[3]` | `0x20` | `& 0x20` | `supportNotification` (Vibration/LED Alerts) | **`true`** |
| `b[6]` | `0x00` | `& 0x40` | `supportAlarm` | `false` |
| `b[6]` | `0x00` | `& 0x80` | `supportDoNotDisturb` | `false` |
| `b[7]` | `0x00` | `& 0x02` | `supportCallReminder` | `false` |
| `b[8]` | `0x00` | `& 0x10` | `hideMessageNotification` | `false` |
| `b[9]` | `0x00` | `& 0x02` | `action_support_ecg` (ECG) | `false` |
| `b[9]` | `0x00` | `& 0x10` | `action_support_audio` | `false` |
| `b[9]` | `0x00` | `& 0x20` | `action_support_meeting_record` | `false` |
| `b[9]` | `0x00` | `& 0x40` | `action_support_body_battery` *(phone computes Energy Score instead)* | `false` |
| `b[9]` | `0x00` | `& 0x80` | `action_support_wifi_import` | `false` |
| `b[10]` | `0x00` | `& 0x10` | `earStud` | `false` |
| `b[10]` | `0x00` | `& 0x20` | `smartCard` | `false` |
| `b[10]` | `0x00` | `& 0x40` | `screenBand` | `false` |
| `b[11]` | `0x00` | `& 0x01` | `appSupportStartSport` (`ACTION_appSupportStartSport`) | `false` |

---

## 3. Sensors & Workout Detection Findings

1. **Sensors Present:**
   - **3-Axis Accelerometer (G-sensor / Step Counter):** Present and active. Drives daily steps & running steps (`0x48`), 15-minute step/calorie/distance buckets (`0x43`), and sleep movement detection.
   - **Optical PPG Sensor:** Present and active. Drives continuous/live Heart Rate (`0x15` / `0x16` / `0x69(1)`), Blood Oxygen (`0x2A` / `0x2C` / `0x69(3)`), Stress (`0x36` / `0x37` / `0x69(8)`), and HRV (`0x38` / `0x39` / `0x69(10)`).
   - **Gyroscope (6-Axis IMU):** Not present / not exposed anywhere in the BLE protocol or APK.
   - **Built-in GPS:** Not present (`0x01` `b[10] & 0x08 == 0`).

2. **Workout Detection (`0x3B` & `0x77`):**
   - **Automatic Workout Recognition (`0x3B [1, 3]`):** Explicitly **unsupported** on `HK13_1.00.10_260902` (`state = 0`, `start_min = 0`, `stop_min = 0`). QWatch Pro hides the Workout Recognition UI whenever `state` is not `1` or `2` ([`V8/C.java`](../src_apk/decompiled/sources/V8/C.java#L272-L273)).
   - **How workouts are tracked:** The band does not auto-detect workouts or recognize specific exercises. Workouts must be manually started in the QWatch Pro app (cmd `0x77` + `sportType`), which records duration, HR, steps, and phone GPS (for outdoor modes) and saves them to `sport_plus_detail`. Outside of manual workouts, the band only logs background 15-minute step/calorie/distance buckets (`0x43`) and scheduled biometric readings.

3. **Haptics / Vibration Modes (Live-Verified on `HK13_XXXX`):**
   - **No raw motor control:** The BLE protocol does not expose custom vibration duration, intensity, or waveform parameters.
   - **Find Device (`0x50 [0x55, 0xAA]`):** Triggers a **long continuous vibration** that auto-stops.
   - **Notification Push (`0x72 [0x05, 0x01, 0x01, ...]`):** Supported (`0x3C` `supportNotification = true`), replies with clean ACK `72 00 ... 72`, and triggers a **single brief/minor vibration** — ideal for gentle alerts/reminders from the host.
   - **On-device timed reminders (`0x23` alarms, `0x26` sedentary/drink):** Unsupported on `HK13_XXXX` (`supportAlarm = false`, `supportLongSit = false`, `supportDrink = false`); timed reminders must be scheduled host-side and delivered via `0x72`.
