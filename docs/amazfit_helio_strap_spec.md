# Amazfit Helio Strap (`stuttgartw`) — Clean-Room BLE Wire Protocol Specification

> **Device:** Amazfit Helio Strap (`stuttgart` / `stuttgartw`, Firmware `3.27.0.1`, BioTracker 6.0 PPG + Skin Temp Thermistor + 3-Axis Accel/Gyro)  
> **Scope:** 100% local BLE transport, authentication, encryption, GDSP historical sync, binary decoders, and on-strap control commands for LocalVitals (`D-033`, Epics 23–27).  
> **Privacy:** All example MAC addresses (`AA:BB:CC:DD:EE:FF`), serial numbers (`00000000000000`), and 16-byte `authKey`s (`00112233445566778899aabbccddeeff`) are synthetic placeholders.

---

## 1. BLE Discovery & GATT Services

- **Advertised Local Name:** `"Amazfit Helio Strap"` or `"Stuttgart"`
- **Primary Service UUID:** `0000fee0-0000-1000-8000-00805f9b34fb` (Huami)
- **MTU:** Negotiates up to `247` bytes (`244` bytes usable ATT payload).
- **Single-Central Exclusivity:** The strap accepts only one active BLE central connection at a time. When connected to a phone, connectable advertising pauses until disconnected.

| Purpose | Characteristic UUID | Properties | Notes |
|---|---|---|---|
| **Channel V2 Write + ACK Notify** | `00000016-0000-3512-2118-0009af100700` | Write (NoRsp) / Notify | Host writes framed commands; strap sends `0x04` ACKs |
| **Channel V2 Data Notify + ACK Write** | `00000017-0000-3512-2118-0009af100700` | Notify / Write (NoRsp) | Strap sends framed responses & pushes; host writes `0x04` ACKs |
| **GDSP Data Stream** | `00000005-0000-3512-2118-0009af100700` | Notify | Raw historical stream packets (`pkt[0]` = seq byte, `pkt[1:]` = payload) |
| **Huami Battery** | `00000006-0000-3512-2118-0009af100700` | Notify / Read (post-auth) | 20-byte battery, charging state, last-charge timestamp |
| **Standard Battery Level** | `00002a19-0000-1000-8000-00805f9b34fb` | Read / Notify | Standard BLE BAS (`1 B` uint8 `0..100%`, readable immediately) |
| **Standard Live Heart Rate** | `00002a37-0000-1000-8000-00805f9b34fb` | Notify | Standard BLE HRS 1 Hz live heart rate (requires `HEALTH:131` ON) |
| **Standard Current Time** | `00002a2b-0000-1000-8000-00805f9b34fb` | Read / Write | 11-byte strap RTC date/time + timezone quarter-hours |
| **File Transfer Bulk Stream** | `00000024-0000-3512-2118-0009af100700` | Write / Notify | Used by `FileTransferModule` (Mod `13`) |

---

## 2. ZeppOS Channel V2 Framing (`00000016` / `00000017`)

All modern module queries and controls use **Channel V2**:

### 2.1 Data Frame (`0x03`)
- **First packet (`11 B` header + payload chunk):**
  ```
  <B B B B B I H> + chunk
   | | | | | | +-- module_id (u16 LE, e.g. 0x0082 Auth2, 0x004B GDSP, 0x000A Settings)
   | | | | | +---- orig_len  (u32 LE, plaintext length before padding/encryption)
   | | | | +------ pkt_idx   (u8, 0 for first packet)
   | | | +-------- sess_id   (u8, incrementing 1..255)
   | | +---------- reserved  (0x00)
   | +------------ flags     (0x01=FIRST, 0x02=LAST, 0x04=REQ_ACK, 0x08=ENCRYPTED)
   +-------------- frame_type (0x03)
  ```
- **Continuation packet (`5 B` header + payload chunk):**
  ```
  <B B B B B> + chunk   (0x03, flags, 0x00, sess_id, pkt_idx)
  ```

### 2.2 ACK Frame (`0x04`)
Whenever an incoming `0x03` packet has `flags & 0x04` (`REQ_ACK`), immediately write a 5-byte ACK to `00000017`:
```
[0x04, 0x00, rx_sess_id, 0x01, rx_pkt_idx]
```
*(Status `0x01` = OK; `0x05` = unsupported module.)*

### 2.3 Unsolicited Notification Filtering
The strap sends asynchronous pushes on `00000017` (e.g., GDSP `0x11 <dtype>` "new data ready"). Clients must always ACK any frame with `flags & 0x04` and match responses by `rx_mod == expected_module_id` (and for Mod `75`, `payload.startswith(b"\x10" + cmd_byte)`).

---

## 3. Local Authentication (`AuthModule2` Mod `130` / `0x0082`) & Encryption (`o4g`)

### 3.1 Phase 2 Session Auth (NIST B-163 ECDH + AES-128-ECB)
Uses the 16-byte persistent `authKey` (stored strictly in `DeviceSecretStore`, never in DB/git) and **NIST B-163** (`GF(2^163)`, polynomial `x^163 + x^7 + x^6 + x^3 + 1`, 24-byte LE private key, 48-byte LE `X || Y` public key, 24-byte LE shared secret):

1. **Query Auth Info:** Send `[0x00]` to Mod `130` (unencrypted).
2. **Ephemeral ECDH:** Generate `(priv_24, pub_48)`. Send `[0x04, 0x02, 0x00, 0x02] + pub_48` to Mod `130`.
   - Response: `[0x10, 0x04, 0x01] + random_16 (16 B) + strap_pub_48 (48 B)`.
   - Compute `shared_24 = ECDH_B163(priv_24, strap_pub_48)`.
   - Derive:
     - `r0 = u32_le(shared_24[0:4])`
     - `r1 = u32_le(shared_24[4:8])`
     - `session_key = bytes(shared_24[8 + i] ^ authKey[i] for i in range(16))`
3. **Challenge Verification:** Send `[0x05] + AES_128_ECB(authKey, random_16) + AES_128_ECB(session_key, random_16)`.
   - Expect `[0x10, 0x05, 0x01]`.

### 3.2 Per-Module Encryption (`o4g`, Flag `0x08`)
Used for encrypted modules (`10, 12, 23, 24, 25, 26, 48, 54, 77, 129`, discovered via `EchoModule` Mod `0` cmd `0x03`):
- **Session packet key:** `key = bytes(session_key[i] ^ sess_id for i in range(16))`
- **Encrypt:**
  ```
  nonce = struct.pack("<I", r0)
  crc   = struct.pack("<I", zlib.crc32(plaintext + nonce) & 0xFFFFFFFF)
  blob  = zero_pad_to_16(plaintext + nonce + crc)
  wire  = AES_128_ECB_ENCRYPT(key, blob)
  ```
- **Decrypt:** `pt = AES_128_ECB_DECRYPT(key, wire)` → `data = pt[:orig_len]`, verify `CRC32(data + pt[orig_len:orig_len+4]) == u32_le(pt[orig_len+4:orig_len+8])`.

---

## 4. GDSP Historical Sync State Machine (Mod `75` / `0x004B`)

| Cmd | Direction | Payload | Response | Meaning |
|---:|---|---|---|---|
| `0x00` | Host → Strap | `[0x00]` | `[0x10, 0x00, 0x01, ver(u16), count(u16), (dtype, ver)*]` | Query GDSP version & 35 supported stream IDs |
| `0x01` | Host → Strap | `<BBHBBBBBbB>` (`0x01, dtype, yr, mo, dy, hr, mn, sc, tz_q, 0x00`) | `[0x10, 0x01, status, total_count(u32), yr(u16), mo, dy, hr, mn, sc, tz_q(i8), extra...]` | Query segment header for `dtype` starting at timestamp |
| `0x02` | Host → Strap | `[0x02]` | Data notifications on `00000005`, then `[0x10, 0x02, 0x01, crc32(u32)]` on Mod `75` | Stream segment payload |
| `0x03` | Host → Strap | **`[0x03, 0x00]`** | `[0x10, 0x03, 0x01]` | **Non-destructive session close** (resets GDSP to `IDLE` without erasing flash ring buffer) |
| `0x11` | Strap → Host | `[0x11, dtype]` | *(async push)* | New data ready notification |

- **Status Codes:** `0x01` `SUCCESS`, `0x02` `UNKNOWN_COMMAND`, `0x03` `INVALID_PARAMETER`, `0x04` `OPERATION_FAILED`, `0x05` `INVALID_STATE` (prior session not closed with `0x03 0x00`), `0x07` `BUSY`, `0x08` `CRC_MISMATCH`, `0x0B` `UNAUTHORIZED`.

### 4.1 Multi-Segment Pagination Rules
After each `0x01 → 0x02 → 0x03 0x00` segment, advance the query timestamp and repeat until `status != 0x01`, `total_count <= 0`, parsed output is empty, or `next_cursor <= prev_cursor`:

| Stream(s) | Cursor Advancement |
|---|---|
| `0x01` (`activity`) | `header.start_time + sample_count minutes` (abort if `total_count > 129600`) |
| `0x13` (`allday_stress`), `0x58` (`today_activity_extended`) | `header.start_time + len(records) minutes + 1 s` |
| `0x2E` (`all_day_wrist_temperature`) | `header.start_time + len(records) minutes` |
| `0x25` / `0x26` / `0x27` (`spo2` / `osa`) | `last_record.ts + 30 s` |
| `0x48` (`sleep_result`), `0x49` (`hrv`), `0x4E` (`hrv_sdnn`), `0x4A` (`osaresult`), `0x11` (`af_result`) | `last_record.ts + 60 s` |
| `0x57` (`sechrv2`), `0x38`/`0x39` (resp), `0x3A` (RHR), `0x42` (plan), `0x46` (recovery HR) | `last_record.ts + 1 s` |
| `0x3B` (`sports_effect`), `0x0D` (`pai`) | Single segment (no pagination loop) |

---

## 5. Binary Stream Decoders (All Little-Endian)

Strip the 1-byte sequence number (`pkt[0]`) from every `00000005` notification before concatenating.

### 5.1 Core Biometric Streams (Milestone 1)
- **`0x01` (`activity`, `8 B/min`):** `[category(u8), intensity(u8), steps(u8), hr(u8), extra(4 B)]` starting at `header.start_time`.
  - `hr == 0` or `0xFF` → invalid/no reading.
  - `category & 0x0F` base modes: `0` awake/silent, `1` walking, `2` running, `3` off-wrist (`NONWEAR`), `4` REM, `5` NREM, `6` charging (`CHARGING`), `7` on-bed, `8` dream.
- **`0x48` (`sleep_result`, `594 B/day`):**
  - `ts(u32)`, `belong_time(u32)`, `ver(u8)`, `has_main_sleep(u8)`, `main_start(i16)`, `main_end(i16)`, `on_bed(i16)`, `off_bed(i16)`, `is_rem_sup(u8)`, `is_short_sup(u8)`, `has_short(u8)`, `ave_hr(u8)`, `sleep_score(u8)`, `short_count(u8)`, `short_sleeps[10]` (`10 × <hhh>`: start, stop, len_min), `main_stage_cnt(u8)`, `short_stage_cnt(u8)`, `main_stages[50]` (`50 × <hhB>`: start, stop, mode), `short_stages[50]` (`50 × <hhB>`), `rem_len(i16)`, `light_len(i16)`, `deep_len(i16)`, `wake_len(i16)`.
  - Stage `mode` codes: **`4 = light`, `5 = deep`, `7 = awake`, `8 = rem`**.
  - Start/stop fields are signed `i16` minute offsets relative to `belong_time` (`-1` when absent).
- **`0x25` (`spo2`, v2: `1 B` ver `0x02` + `65 B/rec`):** `ts(u32)`, `packed(u8: bit7=auto, bits0..6=spo2_pct)`, `extra(60 B)`.
- **`0x13` (`allday_stress`, `1 B/min`):** `u8[i]` at `header.start_time + i * 60 s`; valid `1..100` (`0`/`0xFF` = null). (`0x12` spot stress: `5 B/rec` `<IB>`).
- **`0x49` (`hrv`, `6 B/rec`, `<IbB>`):** `ts(u32)`, `tz_q(i8)`, `rmssd_ms(u8)`.
- **`0x4E` (`hrv_sdnn`, `9 B/rec`, `<IbI>`):** `ts(u32)`, `tz_q(i8)`, `sdnn_ms(u32)`. *(Timestamp precedes timezone byte, matching `0x49`; previously mis-documented as `<bII>`, which shifted UTC+9 `tz_q=0x24` into the timestamp MSB and produced 1989 dates.)*

### 5.2 High-Resolution, New-Biometric & Workout Streams (Milestone 2)
- **`0x57` (`sechrv2`, packed 1 Hz HR blocks):** `[start_ts(u32), count(u16)] + hr_bpm[count]` (`count = 300` = 5-min block; `0`/`0xFF` = invalid).
- **`0x55` (`iwdc_sport_record`, `5 B/sec`, `<IB>`):** `ts(u32)`, `hr_bpm(u8)`.
- **`0x2E` (`all_day_wrist_temperature`, `8 B/min`):** `flags(u16)`, `temp_c_x100(u16)` → `°C = temp_c_x100 / 100.0`, `extra(4 B)`.
- **`0x38` (`sleep_respiratory_rate_data`, `8 B/rec`, `<IbBBB>`):** `ts(u32)`, `tz_q(i8)`, `breath_rate(u8)`, `snr(u8)`, `channel(u8)`. (`0x39` event: `569 B/rec`).
- **`0x26` (`osa_process_spo2`, v2: `1 B` ver + `30 B/rec`):** `ts(u32)`, `spo2(u8)`, `time_flag(u8)`, `spo2_high[6]`, `spo2_low[6]`, `sig_qual[8]`, `extend[4]`.
- **`0x27` (`osa_event_information`, v2: `1 B` ver + `485 B/rec`):** `ts(u32)`, `spo2_decrease(i8)` (signed byte; `0x80`/`-128` = `DataConstant.INVALID_BYTE`, ignore `<= 0` per `x480.java`), `spo2_curve[240]`, `hr_curve[240]`.
- **`0x4A` (`osaresult`, `2,896 B/rec`):** `belong_time(u32)`, `odi_valid_time(u32)`, `odi_refined(u32)`, `odi_score(u8)`, `odi_disp_code(u8)`, `version(u8)`, `od_num_refined(u8)`, `240 × <Iii>` (`od_time`, `od_value`, `od_duration`).
- **`0x3A` (`resting_heart_rate`, `6 B/rec`, `<IbB>`):** `ts(u32)`, `tz_q(i8)`, `rhr_bpm(u8)`.
- **`0x3D` (`daily_maximum_exercise_heart_rate`, `6 B/rec`, `<IbB>`):** `ts(u32)`, `tz_q(i8)`, `max_hr_bpm(u8)`.
- **`0x0D` (`pai`, `102 B` for v5):** `ver(u8)`, `ts(u32)`, `tz_q(i32)`, `scores[7](7×f32)`, `low/med/hi_pai(3×f32)`, `low/med/hi_min(3×u16)`, `daily_pai(f32)`, `total_pai(f32)`, `rest_hr(u16)`, `max_hr(u16)`, `idx(u8)`, `type(u8)`, `next_scores[7](7×f32)`, `gender(u8)`, `age(u8)`, `low/med/hi_lim(3×u8)`.
- **`0x58` (`today_activity_extended`, `12 B/min`, `<10BH>`):** `ver`, `dist_type`, `floors`, `run_dur`, `fat_burn_dur`, `stand_dur`, `walk_dur`, `sit_dur`, `steps`, `calu`, `distance_cm(u16)`.
- **`0x11` (`af_result`, `5 B/rec`, `<IB>`):** `ts(u32)`, `result_code(u8)` — `AFibData`/`NewAFibData`: `0`=`INSUFFICIENT_DATA`, `1`=`ATRIAL_FIBRILLATION` (only positive alert), `2`=`NORMAL`, `3`=`BAD_SIGNAL`, `8`=`UNABLE_JUDGE`, `100`=`JHM_HIGH_HR`, `101`=`JHM_LOW_HR`.
- **`0x42` (`sleep_plan`, `64 B` aligned):** `ts(u32)`, `flags(i32)`, `count(u8)`, `7 × 7 B` schedule slots, `flag(u8)`, pad to 64 B.
- **`0x05` (`gps_summary`):** `2 B` prefix (`0x00 0x80`) + Protobuf v2.1 (`f1=ver`, `f2.1=start_ts`, `f7.1=duration_s`, `f11.1/2=avg/max_speed`, `f16.1=kcal`, `f19.1/2/3=avg/max/min_hr`, `f21.4/5/6=aerobic_TE/anaerobic_TE/load`).
- **`0x06` (`gps_detail`):** TLV stream `[tag(u8), len(u8), val(len B)]`: `0x01` (`12 B`: `"psmh"` + `epoch_ms(u64)`), `0x08` (`3 B`: `offset_ms(u16)` + `hr_bpm(u8)`), `0x05` (`8 B`: `offset_ms(u32)` + `4 B` step/cadence), `0x04` (`4 B`: `offset_ms(u32)` marker).
- **`0x3B` (`sports_effect`):** Protobuf `SportEffectMessage` (`f1=ver`, `f3=activity_class`, `f4=max_hr`, `f6=epoc`, `f7=vo2max`, `f8=aerobic_TE`, `f9=anaerobic_TE`, `f11=recovery_min`, `f12/13/14=weekly_load_min/max/overreaching`, `f15=weekly_load`, `f16=monthly_load`, `f26=end_utc`, `f27=history`).
- **`0x46` (`recovery_heart_rate`):** Variable records: `ts(u32)`, `count(u32)`, `hr_samples[count]` (`u8`).

---

## 6. Control & Query Modules

### 6.1 Current Time (`0x2A2B`, Read / Write)
- `11 B` `<HBBBBBBBBBb>`: `year(u16)`, `month`, `day`, `hour`, `minute`, `second`, `dow(0..7)`, `fractions256(0)`, `adjust_reason(0)`, `tz_q(i8)`.

### 6.2 `SettingsModule` (Mod `10` / `0x000A`, Encrypted)
- **Categories:** `0x03` `SOUND_AND_VIBRATION`, `0x05` `WEARING`, `0x08` `HEALTH`, `0x09` `SPORT`, `0x0A` `GENERAL`.
- **Query Values:** `[0x03, 0x00, cat, count, fid...]` (`count=0` = all).
- **Query Schema:** `[0x03, 0x01, cat, 0x00]`.
- **Write:** `[0x05, cat, ver, 0x00, count, (fid, ftype, val)*]` → `[0x06, 0x01]`:
  - `ftype = 0x0B`: Bool (`1 B`: `0|1`)
  - `ftype = 0x10`: Enum (`1 B` option from schema)
  - `ftype = 0x01`: Int (`u32_le`)
  - `ftype = 0x30`: Time (`2 B`: `hour, minute`)
- **Key `HEALTH` (`cat=0x08`, `ver=3`) Fields:** `1` HR freq (`0xFE`=1s, `1/5/10/30`, `0`=OFF), `2` high HR alert, `3` low HR alert, `4` activity HR, `17` scientific sleep, `18` sleep SpO2/OSA, `19` all-day stress, `20` high-stress alert, `33` PPG AFib, `34` AFib sleep DND, `49` all-day SpO2, `50` low SpO2 alert, `131` external BLE HR broadcast (`0x2A37`).

### 6.3 `AlarmModule` (Mod `15` / `0x000F`, Unencrypted)
- `0x01` → `0x02`: Query version & `max_alarms` / `support_title`.
- `0x09` → `0x0A`: List alarms (`[0x0A, count, <record>*]`).
- `0x03` → `0x04`: Add (`[0x03, count, <record>*]`).
- `0x07` → `0x08`: Modify/toggle (`[0x07, count, <record>*]`).
- `0x05` → `0x06`: Delete (`[0x05, count, alarm_id...]`).
- `0x0B` → `0x0C`: Clear all (`[0x0B]`).
- `<record>`: `[title_utf8 + 0x00]?`, `flags(u8: bit0=en, bit1=smart, bit2=snooze)`, `alarm_id(u8)`, `hour(u8)`, `minute(u8)`, `repeat_mask(u32_le: 0=once, 0x7F=daily)`, `tag(u8)`, `0x00`.

### 6.4 `RealtimeActivityModule` (Mod `22` / `0x0016`, Unencrypted)
- `[0x03]` → `[0x04, 0x01, len, steps(u32_le), distance_m(u32_le), calories_kcal(u32_le)]`.

### 6.5 `UserInfoModule` (Mod `23` / `0x0017`, Encrypted)
- **Read:** `[0x03] + u32_le(mask)` → `[0x04, 0x01, mask(u32_le), fields...]`.
- **Write:** `[0x01] + u32_le(mask) + fields...` → `[0x02, 0x01]`.
- **Bits:** `0x01` birthday (`i16 yr, u8 mo, u8 dy`), `0x02` gender (`u8`), `0x04` height cm (`u16`), `0x08` weight (`u16 = kg*200`), `0x10` UID (`u32`), `0x20` wear/wrist (`u8`), `0x40` ext UID (`u64`), `0x80` goal (`2 B`), `0x100` alias (NUL UTF-8), `0x200` unit (`u8`), `0x400` ext string (NUL UTF-8), `0x800` target (`u8 + u32`).

### 6.6 `MotorVibrateModule` (Mod `24` / `0x0018`, Encrypted)
- Trigger immediate vibration: `[0x03, 0x00, 0x01, 0x01, num_pairs, (on_ms_u16_le, off_ms_u16_le)*]` → `[0x04, 0x01]`.

### 6.7 `ReadinessModule` (Mod `73` / `0x0049`, Unencrypted)
- `[0x00]` → Version (`01 00 03 ...`).
- `[0x06] + u32_le(since_ts)` → `ReadinessData`.
- `[0x08] + u32_le(since_ts)` → `ReadinessScore` (`41 B/rec`: `ts`, `ts_update`, `tz`, `status`, `sleep_hrv`, `sleep_rhr`, `insight_id`, `alg_ver`, `alg_sub`, `rdns_score`, `phy_score`, `ment_score`, `hrv_score`, `skin_temp_score`, `rhr_score`, `ahi_score`, `afib_score`, baselines, insights).
- `[0x12] + u32_le(since_ts)` → `ReadinessDynamicScore` (requires `ver >= 4`).
