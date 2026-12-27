# Story 23.1 — Overnight & Remaining GDSP Binary Stream Decoders

**Date:** 2026-12-27  
**Target Device:** Amazfit Helio Strap (`stuttgartw`, Firmware `3.27.0.1`)  
**Sources:** Clean-room analysis of Zepp APK (`defpackage/*`, `com.huami.proto.SportEfect`) cross-checked against live non-destructive GDSP captures (`helio_health_35types.json`, anonymized).

> **Privacy Note (`AGENTS.md` Rule 7):** All real MAC addresses, serial numbers, Zepp User IDs, personal biometric values, and `authKey`s are scrubbed from this document.

---

## 1. Milestone 1 Critical Streams

### 1.1 `0x48` (`sleep_result`) — Fixed 594-Byte Struct per Day
- **APK Parser:** `rg70.java` → `qg70.java` → `lg70.java` (`SleepResult`), `ud60.java` (`ShortSleep`), `wi70.java` (`SleepStage`), `com/huami/health/matrix/record/sleep/SleepMode.java`.
- **Endianness:** Little-endian (`<`).
- **Exact Wire Layout (`594` bytes per record):**

| Offset | Size | Type | Field | Notes |
|---:|---:|---|---|---|
| `0` | 4 | `u32` | `timestamp` | Epoch seconds of record |
| `4` | 4 | `u32` | `belong_time` | Sleep day anchor (local midnight epoch seconds) |
| `8` | 1 | `u8` | `version` | Observed `1` on Helio Strap FW `3.27.0.1` |
| `9` | 1 | `u8` (bool) | `has_main_sleep` | `1` = main sleep present, `0` = none |
| `10` | 2 | `i16` | `main_sleep_start` | Minutes offset relative to `belong_time` (may be negative if before midnight) |
| `12` | 2 | `i16` | `main_sleep_end` | Minutes offset relative to `belong_time` (`-1` / `0xFFFF` when absent) |
| `14` | 2 | `i16` | `on_bed_time` | Minutes offset relative to `belong_time` |
| `16` | 2 | `i16` | `off_bed_time` | Minutes offset relative to `belong_time` |
| `18` | 1 | `u8` (bool) | `is_rem_supported` | `1` = REM supported |
| `19` | 1 | `u8` (bool) | `is_short_sleep_supported` | `1` = naps supported |
| `20` | 1 | `u8` (bool) | `has_short_sleep` | `1` = nap(s) present |
| `21` | 1 | `u8` | `ave_hr` | Average sleep heart rate (bpm) |
| `22` | 1 | `u8` | `sleep_score` | On-device sleep score (`0–100`) |
| `23` | 1 | `u8` | `short_sleep_count` | Valid entry count in `short_sleeps[10]` |
| `24` | 60 | `10 × <hhh>` | `short_sleeps[10]` | Each `6 B`: `(start_min: i16, stop_min: i16, length_min: i16)` |
| `84` | 1 | `u8` | `main_stage_count` | Valid entry count in `main_stages[50]` |
| `85` | 1 | `u8` | `short_stage_count` | Valid entry count in `short_stages[50]` |
| `86` | 250 | `50 × <hhB>` | `main_stages[50]` | Each `5 B`: `(start_min: i16, stop_min: i16, stage_mode: u8)` |
| `336` | 250 | `50 × <hhB>` | `short_stages[50]` | Each `5 B`: `(start_min: i16, stop_min: i16, stage_mode: u8)` |
| `586` | 2 | `i16` | `rem_sleep_length` | Total REM minutes |
| `588` | 2 | `i16` | `light_sleep_length` | Total Light minutes |
| `590` | 2 | `i16` | `deep_sleep_length` | Total Deep minutes |
| `592` | 2 | `i16` | `wake_length` | Total Awake minutes |

- **Sleep Stage Wire Codes (`SleepMode.java`):**
  - `4` → `light`
  - `5` → `deep`
  - `7` → `awake`
  - `8` → `rem`
- **Live Verification:** Parsed captured `594/594` byte payload cleanly (`ver=1`, `has_main_sleep=False`, `main_sleep_end=-1` on pre-sleep daytime capture). Full overnight sleep validation pending first overnight wear cycle.

---

### 1.2 `0x13` (`allday_stress`) & `0x12` (`stress`)
- **APK Parser:** `gxj.java` → `fxj.java`.
- **`0x13` (`allday_stress`, 1 B/min):**
  - Payload is a contiguous array of `u8` bytes where `byte[i]` corresponds to `header.start_time + i * 60s`.
  - Valid stress range: `1..100` (`0` or `0xFF` = no reading / sentinel).
  - **Live Verification:** Captured `68` bytes (`total_reported=68`) for 68 minutes starting at strap boot; all `0xFF` (no stress reading computed during initial off-wrist/calibration window).
- **`0x12` (`stress`, spot measurement, 5 B/rec):**
  - `<IB>`: `timestamp(u32_le)` + `stress_val(u8)`.

---

### 1.3 `0x49` (`hrv`) & `0x4E` (`hrv_sdnn`)
- **APK Parser:** `hwl.java` → `a61.java` (case `6`) → `fwl.java`; `lwl.java` → `a61.java` (case `7`) → `bqn.java`.
- **`0x49` (`hrv`, RMSSD — 6 B/rec, `<IbB>`):**
  - `timestamp` (`u32_le`, epoch seconds)
  - `timezone_q` (`i8`, quarter-hours from UTC, e.g., `36` = `+09:00`)
  - `rmssd_ms` (`u8`, milliseconds)
- **`0x4E` (`hrv_sdnn`, SDNN — 9 B/rec, `<bII>`):**
  - `timezone_q` (`i8`, quarter-hours from UTC)
  - `timestamp` (`u32_le`, epoch seconds)
  - `sdnn_ms` (`u32_le`, milliseconds)
  *(Note the unusual field order in `a61.java` case 7: `byteBuffer.get()` = timezone comes **before** `timestamp` and `sdnn`!)*

---

## 2. Milestone 2 Overnight, Readiness & Workout Streams

### 2.1 Sleep Respiratory Rate (`0x38` & `0x39`)
- **APK Parser:** `y66.java` / `b76.java` → `y60.java` (cases `1` and `2`) → `w66.java` (`BreathRateData`).
- **`0x38` (`sleep_respiratory_rate_data` — 8 B/rec, `<IbBBB>`):**
  - `timestamp` (`u32_le`, epoch seconds)
  - `timezone_q` (`i8`, quarter-hours)
  - `breath_rate` (`u8`, breaths/min)
  - `snr` (`u8`, signal-to-noise ratio)
  - `channel` (`u8`, PPG/ACC channel ID)
- **`0x39` (`sleep_respiratory_rate_event` — 569 B/rec):**
  - `timestamp` (`u32_le`, epoch seconds) + `timezone_q` (`i8`) + `564 B` raw event payload.

### 2.2 Overnight SpO2 & Sleep Apnea / OSA (`0x25`, `0x26`, `0x27`, `0x4A`)
- **APK Parser:** `pxj.java` → `x480.java` (`n580`, `j580`, `k580`); `h9x.java` → `a61.java` (case `10`, `m633E`) → `f9x.java` (`OSAResult`) + `wex.java` (`OdEvent`).
- **Common Prefix for `0x25`/`0x26`/`0x27` (when v2 flag enabled):** `1 B` version prefix (`0x02` verified live on Helio Strap).
- **`0x25` (`spo2`, v2 — 65 B/rec):**
  - `timestamp` (`u32_le`) + `packed` (`u8`: bit 7 `0x80` = auto/manual flag, bits `0..6` `0x7F` = `spo2_pct`) + `60 B` extended PPG/quality buffer.
- **`0x26` (`osa_process_spo2`, v2 — 30 B/rec):**
  - `timestamp` (`u32_le`) + `spo2` (`u8`) + `time_flag` (`u8`) + `spo2_high[6]` + `spo2_low[6]` + `signal_quality[8]` + `extend[4]`.
- **`0x27` (`osa_event_information`, v2 — 485 B/rec):**
  - `timestamp` (`u32_le`) + `spo2_decrease` (`u8`) + `spo2_curve[240]` + `hr_curve[240]`.
- **`0x4A` (`osaresult` — 2,896 B/rec):**
  - Header (`16 B`): `<IIIBBBB>` = `belong_time(u32)`, `odi_valid_time(u32)`, `odi_refined(u32)`, `odi_score(u8)`, `odi_disp_code(u8)`, `version(u8)`, `od_num_refined(u8)`.
  - Body (`2,880 B`): `240 × <Iii>` (`OdEvent`: `od_time: u32`, `od_value: i32`, `od_duration: i32`).

### 2.3 Daily RHR (`0x3A`), PAI (`0x0D`), Sleep Plan (`0x42`), Extended Activity (`0x58`), AFib (`0x11`)
- **`0x3A` (`resting_heart_rate` — 6 B/rec, `<IbB>`):**
  - **APK Parser:** `wm30.java` → `vm30.java` (case `0`).
  - `timestamp(u32_le)`, `timezone_q(i8)`, `rhr_bpm(u8)`.
- **`0x0D` (`pai` — 102 B for v5):**
  - **APK Parser:** `cxj.java` → `a61.java` (case `3`) → `gsl.m36947j`.
  - Layout: `ver(u8)` + `ts(u32)` + `tz_q(i32)` + `activity_scores[7](7×f32)` + `low/med/high_zone_pai(3×f32)` + `low/med/high_zone_min(3×u16)` + `daily_pai(f32)` + `total_pai(f32)` + `rest_hr(u16)` + `max_hr(u16)` + `index(u8)` + `type(u8)` + *(if ver >= 2)* `next_activity_scores[7](7×f32)` + *(if ver >= 4)* `gender(u8), age(u8)` + *(if ver >= 5)* `low/med/high_zone_limit(3×u8)`.
  - **Live Verification:** Parsed captured `102/102` byte v5 payload cleanly (`daily_pai == total_pai`, valid HR zones & resting/max HR).
- **`0x42` (`sleep_plan` — 64 B aligned blocks):**
  - **APK Parser:** `oxj.java` → `vm30.java` (default) → `ma70.java`.
  - Layout: `timestamp(u32)` + `timezone_or_flags(i32)` + `count(u8)` + `7 × 7 B` schedule items + `flag(u8)` + zero padding to 64-byte boundary.
- **`0x58` (`today_activity_extended` — 12 B/min, `<10BH>`):**
  - **APK Parser:** `z60.java` → `y60.java` (case `0`) → `v60.java`.
  - Fields per minute (starting from `header.start_time`): `version(u8)`, `distance_type(u8)`, `floor_count(u8)`, `run_duration(u8)`, `fat_burn_duration(u8)`, `stand_duration(u8)`, `walk_duration(u8)`, `sit_duration(u8)`, `step(u8)`, `calu(u8)`, `distance_cm(u16_le)`.
  - **Live Verification:** Parsed captured `816 B` (`68` 1-min records) cleanly.
- **`0x11` (`af_result` — 5 B/rec, `<IB>`):**
  - **APK Parser:** `f8n.java` → `g8n.java`.
  - `timestamp(u32_le, epoch seconds)` + `result_code(u8)`.

### 2.4 Readiness / BioCharge (Channel Module `73` / `0x0049`, Unencrypted)
- **APK Parser:** `ca20.java`, `c820.java`, `h820.java`, `ta20.java`, `j920.java`, `mll.java` (cases `1`, `2`, `3`), `sa20.java`, `w6f.java`.
- **Commands:**
  - `[0x00]` → Query version (`01 00 03 3c 3c 01 fe` verified live on Helio Strap; `ver = 3`).
  - `[0x06] + u32_le(since_ts_s)` → `ReadinessData` (`mll` case `1`: `[cmd, status, count, records...]`).
  - `[0x08] + u32_le(since_ts_s)` → `ReadinessScore` (`mll` case `3`, `sa20.java`, `41 B/rec`): `timestamp(u32)`, `timestamp_update(u32)`, `tz(i8)`, `status(u8)`, `sleep_hrv(u8)`, `sleep_rhr(u8)`, `insight_id(u8)`, `alg_ver(u8)`, `alg_sub_ver(u8)`, `rdns_score(u8)`, `phy_score(u8)`, `ment_score(u8)`, `hrv_score(u8)`, `skin_temp_score(u8)`, `rhr_score(u8)`, `ahi_score(u8)`, `afib_score(u8)`, `phy_baseline(u8)`, `ment_baseline(u8)`, `hrv_baseline(u8)`, `skin_temp_baseline(i16)`, `rhr_baseline(u8)`, `ahi_baseline(f32)`, `afib_baseline(u8)`, `skin_temp_calibrated(i16)`, plus 8 insight bytes (`rdns`, `phy`, `ment`, `hrv`, `rhr`, `ahi`, `afib`, `skin_temp`).
  - `[0x12] + u32_le(since_ts_s)` → `ReadinessDynamicScore` (`mll` case `2`, `w6f.java`, requires `ver >= 4`).

### 2.5 Auto-Detected Workouts (`0x06` `gps_detail`, `0x3B` `sports_effect`, `0x46` `recovery_heart_rate`)
- **`0x06` (`gps_detail` — TLV stream):**
  - **Live Verification:** Parsed `9,314 / 9,314` bytes with zero trailing bytes:
    - `tag=0x01, len=12`: Block anchor `"psmh"` (4 B ASCII) + `epoch_ms` (`u64_le`).
    - `tag=0x08, len=3`: 1 Hz workout HR sample (`offset_ms: u16_le`, `hr_bpm: u8`) — `1,068` samples verified.
    - `tag=0x05, len=8`: 1 Hz workout step/cadence sample (`offset_ms: u32_le`, `data: 4 B`) — `350` samples verified.
    - `tag=0x04, len=4`: Workout milestone / pause marker (`offset_ms: u32_le`).
- **`0x3B` (`sports_effect` — Protobuf `com.huami.proto.SportEfect.SportEffectMessage`):**
  - **APK Parser:** `md90.java` → `kd90.java` → `pl80.java` → `SportEfect.java`.
  - Key Protobuf fields (verified live on `1,371 B` payload): `f1=result_ver`, `f3=activity_class`, `f4=maximal_hr`, `f6=epoc (float)`, `f7=vo2_max (float)`, `f8=aerobic_training_effect (float)`, `f9=anaerobic_training_effect (float)`, `f11=recovery_time (min)`, `f12/13/14=weekly_load_optimal_min/max/overreaching`, `f15=training_load_weekly (float)`, `f16=training_load_monthly (float)`, `f26=sport_end_utc_time (u32)`, `f27=SportEffectHistoryMessage`, `f33=lastvalid_vo2max_float`.
- **`0x46` (`recovery_heart_rate` — variable length records):**
  - **APK Parser:** `cq20.java` → `y60.java` (case `5`).
  - Record layout: `timestamp(u32_le)` + `count(u32_le)` + `hr_samples[count]` (`u8` bpm values).
