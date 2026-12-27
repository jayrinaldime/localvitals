# Story 23.2 — Control Write Formats, GDSP Pagination & BLE Advertising Cadence

**Date:** 2026-12-27  
**Target Device:** Amazfit Helio Strap (`stuttgartw`, Firmware `3.27.0.1`)  
**Sources:** Clean-room analysis of Zepp APK (`yu0.java`, `ru0.java`, `pu0.java`, `C3475w1.java`, `vje0.java`, `tke0.java`, `b360.java`, `u8g.java`, `m360.smali`, `i14` subclasses) + live strap captures.

> **Privacy Note (`AGENTS.md` Rule 7):** All real MAC addresses, serial numbers, Zepp User IDs, and `authKey`s are scrubbed.

---

## 1. Clock Sync Write (`0x2A2B` Current Time Characteristic)
- **GATT UUID:** `00002a2b-0000-1000-8000-00805f9b34fb` (Read / Write).
- **Exact 11-Byte Little-Endian Payload (`<HBBBBBBBBBb>`):**
  - `0..1`: `year` (`u16_le`, e.g., `2026` = `ea 07`)
  - `2`: `month` (`u8`, `1..12`)
  - `3`: `day` (`u8`, `1..31`)
  - `4`: `hour` (`u8`, `0..23`)
  - `5`: `minute` (`u8`, `0..59`)
  - `6`: `second` (`u8`, `0..59`)
  - `7`: `day_of_week` (`u8`, `1=Mon..7=Sun`, or `0=unknown` as observed on strap read)
  - `8`: `fractions256` (`u8`, `0`)
  - `9`: `adjust_reason` (`u8`, `0x00` manual / `0x01` external ref)
  - `10`: `tz_quarter_hours` (`i8`, signed 15-min UTC offset, e.g., `+36` = `0x24` for `UTC+09:00`, `-20` for `UTC-05:00`)
- **Live Read Verified:** `ea070c1b15291d00000024` → `2026-12-27T21:41:29+09:00`.

---

## 2. `SettingsModule` (Mod `10` / `0x000A`, Encrypted)
- **APK Source:** `b360.java`, `u8g.java`, `e8m.java`, `m360.smali`.
- **Category IDs (`m360`):**
  - `0x00` `DEVICE_INFORMATION` · `0x01` `DISPLAY` · `0x02` `NFC` · `0x03` `SOUND_AND_VIBRATION` · `0x04` `SCREEN_UNLOCK_AND_PASSWORD` · `0x05` `WEARING` · `0x06` `OFFLINE_VOICE` · `0x07` `LANGUAGE` · **`0x08` `HEALTH`** · **`0x09` `SPORT`** · **`0x0A` `GENERAL`** · `0x0B` `CONNECTION` · `0x0C` `FLOW` · `0x0D` `PERMISSION` · `0x0E` `BATTERY`.
- **Query Values:** `[0x03, 0x00, category, count, fid_1, ...]` (`count = 0` queries all supported fields in `category`).
- **Query Schema:** `[0x03, 0x01, category, 0x00]`.
- **Write Values:** `[0x05, category, version, 0x00, count, (fid, ftype, val_bytes)*]` → expect `[0x06, 0x01]` (OK).
  - **Boolean (`ftype = 0x0B`):** `[fid, 0x0B, 0x00|0x01]` (live verified on `HEALTH:49` & `HEALTH:18`).
  - **Enum (`ftype = 0x10`, `u8g.mo28612c`):** `[fid, 0x10, enum_byte]` (1-byte value from schema, e.g., `HEALTH:1` HR freq `0xFE` = 1s continuous, `1/5/10/30` min, `0` = OFF; `HEALTH:2` high HR `100..150/0`; `HEALTH:3` low HR `40/45/50/0`; `HEALTH:50` low SpO2 `80/85/90/0`).
  - **Int (`ftype = 0x01`):** `[fid, 0x01, u32_le_or_var]` (used for daily calorie/sleep/stand targets `HEALTH:82..87`).
  - **Time (`ftype = 0x30`):** `[fid, 0x30, hour, minute]` (used for stand-up / midday DND windows `HEALTH:66,67,69,70`).

---

## 3. `AlarmModule` (Mod `15` / `0x000F`, Unencrypted)
- **APK Source:** `yu0.java`, `ru0.java`, `pu0.java`, `C3475w1.java`.
- **Complete CRUD Command Table:**

| Operation | Request Payload | Response Payload |
|---|---|---|
| **Query Version** | `[0x01]` | `[0x02, ver, max_alarms, flags_b3, ..., support_title]` |
| **List Alarms** | `[0x09]` | `[0x0A, count, <alarm_record>*]` |
| **Add Alarm(s)** | `[0x03, count, <alarm_record>*]` | `[0x04, 0x01]` (OK) |
| **Modify / Toggle Alarm(s)** | `[0x07, count, <alarm_record>*]` | `[0x08, 0x01]` (OK) |
| **Delete Alarm(s)** | `[0x05, count, alarm_id_1, ...]` | `[0x06, 0x01]` (OK) |
| **Clear All Alarms** | `[0x0B]` | `[0x0C, 0x01]` (OK) |

- **`<alarm_record>` Encoding (`yu0.m79645J` / `m79646P`):**
  - *(Optional if `support_title == True`)*: `title_utf8 + 0x00` (NUL-terminated string)
  - `flags` (`u8`): bit 0 (`0x01`) = enabled, bit 1 (`0x02`) = smart wake/alarm, bit 2 (`0x04`) = snooze enabled
  - `alarm_id` (`u8`): slot ID (`0..max_alarms-1`)
  - `hour` (`u8`, `0..23`), `minute` (`u8`, `0..59`)
  - `repeat_mask` (`u32_le`): `0x00` = one-shot, bits `0..6` = Mon..Sun (`0x7F` = daily)
  - `snooze_or_tag` (`u8`), `reserved` (`0x00`)

---

## 4. `UserInfoModule` (Mod `23` / `0x0017`, Encrypted)
- **APK Source:** `vje0.java`, `tke0.java`.
- **Read Request:** `[0x03] + u32_le(field_bitmask)` (e.g., `0x000007FF` for all 11 standard fields) → Response: `[0x04, status(0x01=OK), present_bitmask(u32_le), <fields in bit order>...]`.
- **Write Request:** `[0x01] + u32_le(field_bitmask) + <fields in bit order>` → Response: `[0x02, 0x01]` (OK).
- **Field Bitmask (`vje0.java`):**

| Bit | Mask | Field | Wire Encoding |
|---:|---|---|---|
| 0 | `0x0001` | Birthday | `year(i16_le), month(u8), day(u8)` (4 B) |
| 1 | `0x0002` | Gender | `u8` (`0=Male, 1=Female, 2=Other`) |
| 2 | `0x0004` | Height (cm) | `u16_le` (2 B) |
| 3 | `0x0008` | Weight | `u16_le` (`raw = round(weight_kg * 200)`, 2 B) |
| 4 | `0x0010` | User ID | `u32_le` (4 B) |
| 5 | `0x0020` | Wear Location & Wrist | `u8` (bit 7 = wrist side, bits `0..6` = wear location) |
| 6 | `0x0040` | Extended UID | `u64_le` (8 B) |
| 7 | `0x0080` | Goal / Stride | `u8` + `u8` (2 B) |
| 8 | `0x0100` | Alias / Nickname | NUL-terminated UTF-8 string |
| 9 | `0x0200` | Metric / Unit Flag | `u8` |
| 10 | `0x0400` | Extended String | NUL-terminated UTF-8 string |
| 11 | `0x0800` | Fitness Target | `u8` + `u32_le` (5 B) |

---

## 5. GDSP Multi-Segment Pagination & Cursor Advancement Rules

Verified directly from every `i14.mo4277e(lfb header, Object parsed)` implementation in the Zepp APK:

1. **Universal Termination Condition:** Stop paginating when `header.status != 0x01`, `header.total_count <= 0`, `parsed` is empty, or `next_cursor <= prev_cursor` (guard against infinite loop).
2. **Always Close Each Segment Non-Destructively:** Send `[0x03, 0x00]` on Mod `75` (`→ [0x10, 0x03, 0x01]`) after **every** segment before issuing the next `0x01` query (otherwise the strap returns `0x05 INVALID_STATE`).
3. **Per-Stream Cursor Advancement Table:**

| Stream(s) | APK Class | Multi-Segment? | Next `0x01` Query Timestamp |
|---|---|:-:|---|
| `0x01` (`activity`) | `hxj.java` / `tml.java` | **Yes** | `header.start_time + sample_count minutes` (abort if `total_count > 129600`) |
| `0x13` (`allday_stress`) | `gxj.java` | **Yes** | `header.start_time + len(samples) minutes + 1 second` |
| `0x58` (`today_activity_extended`) | `z60.java` | **Yes** | `header.start_time + len(records) minutes + 1 second` |
| `0x25`/`0x26`/`0x27` (`spo2`/`osa`) | `pxj.java` | **Yes** | `last_record.ts + 30 seconds` |
| `0x48` (`sleep_result`) | `rg70.java` | **Yes** | `last_record.timestamp + 60 seconds` |
| `0x49` (`hrv`), `0x4E` (`hrv_sdnn`) | `hwl.java`, `lwl.java` | **Yes** | `last_record.timestamp + 60 seconds` |
| `0x4A` (`osaresult`) | `h9x.java` | **Yes** | `last_record.belong_time + 60 seconds` |
| `0x57` (`sechrv2`) | `q750.java` | **Yes** | `last_sample.ts + 1 second` |
| `0x38`/`0x39` (resp), `0x3A` (RHR), `0x42` (plan), `0x46` (recovery HR) | `y66`/`b76`/`wm30`/`oxj`/`cq20` | **Yes** | `last_record.timestamp + 1 second` |
| `0x11` (`af_result`) | `pwj.java` | **Yes** | `last_record.timestamp + 60 seconds` |
| `0x2E` (`all_day_wrist_temperature`) | `pwj.java` | **Yes** | `header.start_time + len(records) minutes` (or `header.start_time + 1 min` if partial) |
| `0x3B` (`sports_effect`), `0x0D` (`pai`) | `pwj.java` / `cxj.java` | **No** | Single segment (`mo4278f() == false`) |

---

## 6. Idle BLE Advertising Cadence (Pending Live Measurement)
- **Known from Zepp APK (`i7l.java` / `HMBindMiliLogic`) & Live Scans (`scan.py`):**
  - Advertised local name: `"Amazfit Helio Strap"` (or `"Stuttgart"`), static BLE MAC address, Huami service UUID `0000fee0-0000-1000-8000-00805f9b34fb`.
  - When connected to the phone (Zepp app), the strap stops advertising connectable packets (standard single-central BLE peripheral behavior).
  - Once phone Bluetooth is disconnected, `scan.py` discovered the strap reliably within `< 3 s` (`find_strap(8.0)`).
  - **Live measurement follow-up:** When ready to tune `sync_server` `SCAN_TIMEOUT_SEC`, run `uv run python scripts/measure_adv_interval.py` against the Helio Strap while disconnected from the phone to log exact idle advertising interval (ms).
