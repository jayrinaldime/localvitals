# QWatch Pro Feature Analysis via Decompiled Source Code

> **APK:** [`src_apk/QWatch+Pro_1.0.3.61_APKPure.apk`](../src_apk/QWatch+Pro_1.0.3.61_APKPure.apk) (`com.qcwireless.qcwatch`, v1.0.3.61)
> **Decompiled Source:** [`src_apk/decompiled/sources/`](../src_apk/decompiled/sources/)
> **BLE Protocol Reference:** [`bluetooth_spec.md`](./bluetooth_spec.md)
> **Target Watch:** `HK13_XXXX` (`AA:BB:CC:DD:EE:FF`, FW `HK13_1.00.10_260902`, HW `HK13_V1.0`)

---

## Part 1: Alerts, Monitoring Intervals & Smart Reminders

### 1.1 Low Battery Detection & Low Battery Notification
- **Watch → App Battery Reporting:**
  1. **Active Read (`0x03`):** App sends `03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 03` on `6e400002`. Watch responds with `data[1] = level (0–100%)` and `data[2] = charging (1 = charging, 0 = not)` ([`X6/C0387d.java`](../src_apk/decompiled/sources/X6/C0387d.java#L16-L34)).
  2. **Unsolicited Push (`0x73`, subtype `12` / `0x0C`):** While connected, when the watch's battery percentage or charging state changes, the watch pushes `73 0C <level> <charging> ...` on `6e400003`. The app updates its cached battery level (`C1960a.f95768i`) and also issues `0x03` to confirm ([`da/l.java`](../src_apk/decompiled/sources/da/l.java#L90-L100), [`da/l.java`](../src_apk/decompiled/sources/da/l.java#L282-L295)).
- **Low Battery Reminder Logic (100% Phone-Side):**
  - The toggle ("Low battery reminder", `qc_text_8026`) is stored purely in local app state (`DeviceSetting.f15533a0` / SharedPreferences `Action_batteryWarmingOpen`) — **no BLE command is sent to the watch** ([`x8/r.java`](../src_apk/decompiled/sources/x8/r.java#L880-L915)).
  - Trigger condition in [`sb/d.java`](../src_apk/decompiled/sources/sb/d.java#L273-L281):
    - Watch battery parsed as integer satisfies **`0 <= battery < 11`** (i.e., **≤ 10%**, matching string `qc_text_8027`: *"When the battery is lower than 10%, it will remind you to charge"*).
    - Low battery reminder toggle is enabled (`deviceSetting.f15533a0 == true`).
    - Not already dismissed for this low-battery cycle (`!c1960a.f95767h1` / `Action_batteryLow`).
  - When triggered, the app displays the low-battery reminder dialog (`layout_dialog_battery_low`) / notification.

---

### 1.2 Full-Day Heart Rate Interval (`5, 10, 15, 20, 30, 60`, or `close`) & Heart Rate Warning Thresholds
Both full-day HR interval and HR high/low warning thresholds are read and written via a **single 16-byte BLE command: `0x16` (`22`, `Mmi.AU_MMI_DEV_MIC_VOL_DOWN`)**.

- **Response Parser:** [`X6/C0403u.java`](../src_apk/decompiled/sources/X6/C0403u.java#L28-L64)
- **Request Builder:** [`ye/AbstractC2180b.java`](../src_apk/decompiled/sources/ye/AbstractC2180b.java#L260-L269)
- **UI Controller:** [`HealthyCheckActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/more/HealthyCheckActivity.java#L215-L255), [`HealthyCheckActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/more/HealthyCheckActivity.java#L668-L708), [`HealthyCheckActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/more/HealthyCheckActivity.java#L5276-L5285)

#### Read Current Configuration
```text
16 01 00 00 00 00 00 00 00 00 00 00 00 00 00 17
```

#### Write Configuration (`byte[1] = 0x02`)
```text
byte[0]  = 0x16  (cmd 22)
byte[1]  = 0x02  (write)
byte[2]  = enable: 0x01 = ON, 0x02 = OFF ("close")   <-- NOTE: 0x02, NOT 0x00!
byte[3]  = intervalMin: 5, 10, 15, 20, 30, or 60
byte[4]  = minSupportedInterval (typically 0x05)
byte[5]  = lowHrThreshold (tooLowReminder BPM; 0 = disabled)
byte[6]  = highHrThreshold (tooHighReminder / max HR BPM; 0 = disabled)
byte[7]  = warningMainSwitch (1 = ON, 2 = OFF, 0 = unsupported)
byte[15] = sum(byte[0..14]) & 0xFF
```

**Verified Hex Examples:**
- **Set 10-min full-day HR, max HR warning 160 BPM (`0xA0`), warning ON:**
  `16 02 01 0A 05 00 A0 01 00 00 00 00 00 00 00 C9`
- **Set 15-min full-day HR, max HR warning 160 BPM (`0xA0`), warning ON:**
  `16 02 01 0F 05 00 A0 01 00 00 00 00 00 00 00 CE`
- **Close (disable) full-day HR monitoring:**
  `16 02 02 0A 05 00 00 02 00 00 00 00 00 00 00 2B`

---

### 1.3 Heart Rate Elevated / Max Threshold Warning Alert
- **Detection:** Performed **on the watch** by comparing measured HR against `highHrThreshold` (`byte[6]` of `0x16`).
- **BLE Push Event:** When HR exceeds the configured max threshold, the watch sends an unsolicited **`0x73` (115)** notification with **subtype `49` (`0x31`)** on `6e400003`:
  ```text
  73 31 <current_bpm> ...
  ```
- **App Action ([`da/l.java`](../src_apk/decompiled/sources/da/l.java#L324-L334)):** Reads `current_bpm = data[2] & 0xFF` and posts an immediate Android notification (`qc_muslim_55`: *"Exercise heart rate warning"* / `qc_muslim_54`: *"Your heart rate is detected to be too high (currently: %s beats/minute). Please stop your activity immediately and sit down to rest."*).

---

### 1.4 Full-Day Stress Monitoring (`0x36` / `54`)
- **UI & BLE Send:** [`HealthyCheckActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/more/HealthyCheckActivity.java#L661-L666) (`Mmi.AU_MMI_AV_FASTFORWARD = 54`)
- **Response Parser:** [`X6/D.java`](../src_apk/decompiled/sources/X6/D.java#L10-L12) (`bArr[1] == 1`)

| Action | 16-Byte Hex Packet |
| --- | --- |
| **Read state** | `36 01 00 00 00 00 00 00 00 00 00 00 00 00 00 37` |
| **Enable (ON)** | `36 02 01 00 00 00 00 00 00 00 00 00 00 00 00 39` |
| **Disable (OFF)** | `36 02 00 00 00 00 00 00 00 00 00 00 00 00 00 38` |

When enabled, the watch automatically logs stress (`0–100`) every 30 minutes; history is synced via `0x37` (`55`) ([`X6/C.java`](../src_apk/decompiled/sources/X6/C.java)).

---

### 1.5 Smart Reminder (`AiReminderActivity`)
- **UI & Sync Logic:** [`AiReminderActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/remind/AiReminderActivity.java), [`m9/C1504e.java`](../src_apk/decompiled/sources/m9/C1504e.java#L112-L135), [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L377-L393)
- **How It Works:**
  - Manages up to **8 alarm/reminder slots (`0–7`)** via `0x28` (40) read / `0x23` (35) write, plus **BigData `0x2C` (44)** (`de5bf728`) to push custom UTF-8 reminder text and schedule structs to the watch.
  - Reads sedentary / drink-water reminder configs via `0x26` (38).
  - **Watch → Phone Unsolicited Push Alerts ([`da/l.java`](../src_apk/decompiled/sources/da/l.java#L335-L350)):**
    - `0x73` subtype `50` (`0x32`) → **Drink water reminder** (*"Ding~ Time to drink water!"*)
    - `0x73` subtype `51` (`0x33`) → **Sedentary reminder** (*"Get up and move around, stretch, and relax~"*)

---

## Part 2: Core Health Metrics & Computation Logic

| Feature | Computed On | BLE Command(s) | Computation / Implementation Details | Source Reference |
| --- | --- | --- | --- | --- |
| **Heart Rate** | Watch | Live: `0x69(1)` / `0x6A(1)`<br>History: `0x15`, BigData `0x28`/`0x75` | Watch computes BPM from PPG. Scheduled history returns 288 × 5-min samples/day; merged in SQLite with manual readings. | [`X6/H.java`](../src_apk/decompiled/sources/X6/H.java), [`e8/S0.java`](../src_apk/decompiled/sources/e8/S0.java) |
| **Sleep (+ Naps)** | Watch (New) or App (Legacy) | New: BigData `0x27` / `0x3E`<br>Legacy: `0x44` | **New (`0x27`):** Watch sends `(stage, duration_min)` blocks.<br>**Legacy (`0x44`):** Watch sends 15-min motion epochs; app classifies `<= 50` as Deep, `> 50` as Light, and drops sessions `<= 30` min. | [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L128-L250), [`e8/H1.java`](../src_apk/decompiled/sources/e8/H1.java#L245-L355) |
| **Exercise Record** | Watch + Phone | Daily: `0x43` / `0x48`<br>Live sport: `0x77` | Watch records 15-min step/calorie/distance buckets (`0x43`) and workout summaries (`sport_plus_detail`). App-started workouts send `0x77 [action, sportType]` and combine watch HR/steps with phone GPS. | [`X6/G.java`](../src_apk/decompiled/sources/X6/G.java), [`SportRunningActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/sport/SportRunningActivity.java#L319-L467) |
| **Blood Oxygen (SpO2)** | Watch *(standalone)* | Live: `0x69(3)` / `0x6A(3)`<br>Hourly: BigData `0x2A`<br>Manual: BigData `0x49` | Standalone SpO2 is real watch data: `0x2A` returns 49-byte day blocks (`dayOffset` + 24 hourly `(max, min)` pairs). | [`e8/B.java`](../src_apk/decompiled/sources/e8/B.java#L202-L315), [`e8/C0875w.java`](../src_apk/decompiled/sources/e8/C0875w.java) |
| **One-Key Measurement** | Watch (HR/BP) + **App (Faked SpO2 & Fatigue)** | `0x69(5)` (30 s) → `0x6A(5)` | Watch returns **only HR + SBP/DBP**. App **randomly generates**:<br>• **SpO2:** random pick from `{96, 97, 98, 99}`.<br>• **Fatigue:** time-of-day random (`5–10h`: 80–99; `22–4h`: 40–59; `12–13h`: 70% 40–59 / 30% 80–99; other: 50/50), cached 30 min.<br>• **Percentile text:** random `96–99%`. | [`OneKeyCheckActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/onekey/OneKeyCheckActivity.java#L67), [`ma/C1506a.java`](../src_apk/decompiled/sources/ma/C1506a.java#L260-L315) |
| **Energy Score (`BodyBattery`)** | **100% Phone App** | None (reads local DB) | `1–100` score across 288 × 5-min buckets/day combining Sleep, HR, HRV, Stress, Steps, Calories, Sport, SpO2, Temp. Sleep recovery scores duration (optimal 7–9h), deep sleep (`deepMin/120`), awake ratio, long awakenings × `0.75–1.0×` physiological multiplier (sleep HR `45–80`, stress `<30`, temp `36.2–36.8°C`, SpO2 `>=95%`), with diminishing returns above 45. | [`D9/J.java`](../src_apk/decompiled/sources/D9/J.java), [`D9/C0116l.java`](../src_apk/decompiled/sources/D9/C0116l.java#L408-L605) |
| **HRV** | Watch | Live: `0x69(10)`<br>History: `0x39`, Config: `0x38` | Watch computes RMSSD (ms) at 30-min intervals; app syncs last 7 days via `0x39`. | [`X6/C0401s.java`](../src_apk/decompiled/sources/X6/C0401s.java), [`e8/C0832h0.java`](../src_apk/decompiled/sources/e8/C0832h0.java) |
| **Stress (`Pressure`)** | Watch | Live: `0x69(8)`<br>History: `0x37`, Config: `0x36` | Watch computes stress (`0–100`) at 30-min intervals; buckets: `<30` relaxed, `30–59` normal, `60–79` medium, `>=80` high. | [`X6/C.java`](../src_apk/decompiled/sources/X6/C.java), [`e8/C0851n1.java`](../src_apk/decompiled/sources/e8/C0851n1.java) |
