# Project Working Notes (`notes.md`)

## Target APK & Device
- **APK:** [`src_apk/QWatch+Pro_1.0.3.61_APKPure.apk`](./src_apk/QWatch+Pro_1.0.3.61_APKPure.apk)
- **Decompiled Source:** [`src_apk/decompiled/`](./src_apk/decompiled/)
- **BLE Protocol Specification:** [`docs/bluetooth_spec.md`](./docs/bluetooth_spec.md) · [`docs/omron_krd703t_spec.md`](./docs/omron_krd703t_spec.md) (Omron `KRD-703T` / `HBF-702T` WLP) · [`docs/amazfit_helio_strap_spec.md`](./docs/amazfit_helio_strap_spec.md) (Amazfit Helio Strap `stuttgartw` Channel V2 / GDSP)
- **Feature Analysis (from Source Code):** [`docs/feature_analysis_via_sourcecode.md`](./docs/feature_analysis_via_sourcecode.md)
- **Watch Capability Investigation:** [`docs/watch_capability_investigation.md`](./docs/watch_capability_investigation.md)
- **BLE Broadcast & Interval Investigation:** [`docs/broadcast_interval.md`](./docs/broadcast_interval.md) (raw capture: [`data/adv_log_HK13_XXXX.csv`](./data/adv_log_HK13_XXXX.csv))
- **BLE Device Discovery & Filtering Investigation:** [`docs/device_discovery.md`](./docs/device_discovery.md)
- **App Background & Sync Architecture:** [`docs/app_data_sync.md`](./docs/app_data_sync.md)
- **Security, Privacy & Telemetry Analysis:** [`docs/security_analysis.md`](./docs/security_analysis.md)
- **Shared Core Library & CLI (`core/` + `cli/`):** [`README.md`](../README.md) · [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · `core/src/core/` (BLE protocol including `0xFF` factory reset & history probe, `WearableDriverPort` + `WearableDriverRegistry` (`qcwireless_hk13`, `zepp_helio_strap` Channel V2 / NIST B-163 ECDH / `o4g` / non-destructive GDSP Mod `75`, full high-res streams, auto-workouts, Mod `15` alarms, Mod `23` biometrics, Mod `73` readiness), generalized `DeviceSecretStore`, transport, SQLAlchemy 2.x `v2`/`v3` multi-user ORM + additive high-res/new-biometric tables (`heart_rate_1m`, `heart_rate_1s_blocks`, `activity_1m`, `spo2_readings`, `stress_1m`, `skin_temperature_1m`, `sleep_respiratory_rate`, `daily_readiness_metrics`, `device_alarms`) + ORM copy/swap migration + RW/RO/app-write engines, multi-watch merge layer, `SyncEngine`, adaptive 1m/5m intraday & 1 Hz window queries, 14-day skin temp baseline & early-illness analytics, Energy Score, trends, correlations, offline state evaluator) + `cli/src/cli/` (`watchctl` CLI with `db migrate`, `profile`, `device add --driver ... --sync-interval ... --auth-key ...`, `device config`, and `--user` scoping; `D-010`, `D-018`, `D-034`, `D-035`)
- **Web Dashboard (`web_dashboard/`):** [`web_dashboard/prd.md`](./web_dashboard/prd.md) · [`web_dashboard/architectural_design.md`](./web_dashboard/architectural_design.md) · [`web_dashboard/design.md`](./web_dashboard/design.md) · [`web_dashboard/technology_stack.md`](./web_dashboard/technology_stack.md) · FastAPI + React/Vite/ECharts SPA (`uv run web-dashboard` / `uv run watch-viz`) with multi-user profile switcher, Pillow WebP avatars, 2-step onboarding wizard, multi-watch `/device` management + driver-aware Watch Sensor Settings UI (`config_schema` for `HK13_XXXX` and Amazfit Helio Strap, per-device sync interval, Mod `15` vibration alarms; `D-013`, `D-036`), unified synchronized timeline (1m/5m adaptive HR with min–max band, conditional Skin Temperature & Overnight Respiratory Rate tracks, meal markers & workout HR/band overlays, `GET /api/v1/intraday/hr-1s`, conditional PAI/BioCharge/Skin Temp Δ KPIs), per-profile dated body weight & height tracking (`/body`, `D-019`), `/diet` calorie/macro analytics + Food Library, `/workouts` 8-week volume/PRs/plan & split builder (with `Auto-detected` workout badge), `daily_notes` journaling + ground-truth sleep log (`/notes`, `D-008`, `D-010`), and active-tab change-aware auto-refresh (`GET /api/v1/version`, default 20m, `D-016`, `D-018`)
- **Docker Home Sync Server (`sync_server/`):** [`sync_server/prd.md`](./sync_server/prd.md) · [`sync_server/architectural_design.md`](./sync_server/architectural_design.md) · [`sync_server/README.md`](./sync_server/README.md) · `sync_server/src/sync_server/` + `Dockerfile` + root [`docker-compose.yml`](./docker-compose.yml) (`uv run sync-server`) for Linux BlueZ dynamic active-assignment multi-user passive BLE presence scans, 30-min `SyncEngine` syncs, per-profile Home Assistant MQTT auto-discovery, and HA → Watch `find_device`/`vibrate` MQTT commands (`D-009`, `D-010`, `D-018`)
- **Antigravity Skill (`health-coach`):** [`skills/health-coach/`](./skills/health-coach/) (`SKILL.md`, `scripts/health_report.py`, `scripts/watch_api.py`, `references/health_reference.md`, `.env.template`, [`assets/workspace-template/`](./skills/health-coach/assets/workspace-template/); also installed globally at `~/.gemini/config/skills/health-coach/`) for grounded health coaching, deterministic cross-domain analytics (`core/analytics/coach.py`), `coach_interventions` closed-loop memory, and remote device actions, talking exclusively to the `web_dashboard` REST API (`WATCH_API_URL`, optional `WATCH_API_TOKEN`, optional `WATCH_PROFILE_SLUG` / `--user`) with zero local DB or direct BLE dependencies (`D-007`, `D-010`, `D-014`, `D-015`, `D-018`, `D-031`)
- **Android Companion App (`android_app/`):** [`android_app/docs/prd.md`](./android_app/docs/prd.md) · [`android_app/docs/architectural_design.md`](./android_app/docs/architectural_design.md) · [`android_app/docs/tech_stack.md`](./android_app/docs/tech_stack.md) · [`android_app/docs/ui_design.md`](./android_app/docs/ui_design.md) · Offline-first Native Kotlin + Jetpack Compose + Room `v3` companion app (`Today · Workout · Diet · Body · Notes` + top-right Profile/Watch/Settings header) with bidirectional server sync, configurable 1M–3Y offline retention, Home Wi-Fi BLE handoff, Diet & CameraX Barcode/EN-JP OCR/VLM logging, Gym Workout split schedule + strength progression + `0x77`/`0x78` live HR cardio tracking, Dockerized Android SDK CI/CD publishing GitHub Releases for Obtainium, and GHCR Docker image publishing for `web_dashboard` & `sync_server` (`D-020`, `D-021`)
- **Roadmap & Future Scope:** [`roadmap/`](./roadmap/README.md) (per-feature roadmap specs, including [`roadmap/done/android_mobile_app.md`](./roadmap/done/android_mobile_app.md), [`roadmap/done/diet_and_calorie_tracking.md`](./roadmap/done/diet_and_calorie_tracking.md), and [`roadmap/done/gym_workout_tracking.md`](./roadmap/done/gym_workout_tracking.md))
- **Package:** `com.qcwireless.qcwatch` (version `1.0.3.61`, `versionCode 237`, `minSdk 26`, `targetSdk 36`)
- **Platform / SDK:** Oudmon / QCWireless BLE SDK (same protocol family as Colmi R02/R03/P8/P28/P71 & generic QCWireless wearables), plus Realtek/JieLi audio/OTA/local-playback SDKs.
- **User's Watch:** Bluetooth Name `HK13_XXXX`, MAC `AA:BB:CC:DD:EE:FF`.
  - **Verified Live Hardware/Firmware (via `scripts/check_battery.py --info`):** Firmware `HK13_1.00.10_260902`, Hardware `HK13_V1.0`, macOS CoreBluetooth UUID `00000000-0000-0000-0000-000000000000`.
  - No hardcoded `HK13` device-specific branching exists in the APK; the app connects generically by BLE advertisement / MAC and dynamically queries watch capabilities via command `0x3C` (`DeviceSupportFunction`).

---

## BLE Protocol Architecture

### 1. GATT Services & Characteristics (`O6/b.java`)
- **Primary Command Service (16-byte fixed packets):**
  - Service: `6e40fff0-b5a3-f393-e0a9-e50e24dcca9e`
  - Write: `6e400002-b5a3-f393-e0a9-e50e24dcca9e`
  - Notify: `6e400003-b5a3-f393-e0a9-e50e24dcca9e`
- **BigData / Bulk Transfer / OTA / Dial Service (variable-length `0xBC` packets):**
  - Service: `de5bf728-d711-4e47-af26-65e3012a5dc7`
  - Notify: `de5bf729-d711-4e47-af26-65e3012a5dc7`
  - Write: `de5bf72a-d711-4e47-af26-65e3012a5dc7`
- **Standard Device Information Service:**
  - Service: `0000180A-0000-1000-8000-00805F9B34FB`
  - Firmware Rev (`00002A26`), Hardware Rev (`00002A27`), Software Rev (`00002A28`)
- **Optional Classic Bluetooth SPP (for audio/local playback/calling watches):**
  - Standard SPP (`00001101-...`) and Realtek Vendor SPP (`6A24EEAB-4B65-4693-986B-3C26C352264F`).

### 2. Packet Framing
- **16-Byte Command Frame (`V6/b.java`, `J6/j.java`):**
  - `[0]`: Command ID (`cmd & 0x7F`; bit 7 `0x80` set on response = error flag)
  - `[1..14]`: Payload (zero-padded)
  - `[15]`: Checksum = `sum(bytes[0..14]) & 0xFF`
- **BigData Frame (`O6/n.java`, `O6/d.java`):**
  - `[0]`: `0xBC` (`-68`)
  - `[1]`: BigData Command ID
  - `[2..3]`: Payload length (`uint16` little-endian)
  - `[4..5]`: CRC-16 of payload (`uint16` little-endian; `0xFFFF` if empty)
  - `[6..]`: Payload (chunked across MTU / `mPackageLength`, min 20 bytes)

### 3. Connection & Handshake Sequence (`J6/c.java`, `J6/a.java`, `J6/f.java`)
1. `remoteDevice.connectGatt(ctx, false, gattCallback, TRANSPORT_LE)` using MAC `AA:BB:CC:DD:EE:FF`.
2. Wait 500 ms → `discoverServices()`.
3. Enable CCCD notifications (`0x2902`) on `6e400003` (and `de5bf729` when BigData is used).
4. Read `0x180A` firmware/hardware revisions, sync time (`0x01`), query battery (`0x03`), and query watch capabilities (`0x3C` → `X6/C0396m.java`, which reports bitflags for screenless mode, alarms, DND, notifications, menstruation, new sleep protocol, etc.).

### 4. Key Command Reference
- **16-byte (`6e40fff0`):**
  - `0x01` (1): Set time / sync clock
  - `0x03` (3): Read battery level & charging state
  - `0x15` (21): Read 5-min Heart Rate history (288 samples/day, multi-packet)
  - `0x16` (22): Continuous HR interval config
  - `0x36` (54): Stress (Pressure) monitoring switch
  - `0x37` (55): Read Stress history (30-min intervals, multi-packet)
  - `0x38` (56): HRV monitoring switch / interval
  - `0x39` (57): Read HRV history (30-min intervals, multi-packet)
  - `0x3C` (60): Query device supported functions bitmask
  - `0x43` (67): Read 15-min daily step / calorie / distance details (`X6/G.java`)
  - `0x44` (68): Legacy sleep details (15-min epochs, `V6/n.java`)
  - `0x69` (105): Start real-time measurement (`V6/q.java`):
    - `type=1`: Heart Rate
    - `type=2`: Blood Pressure
    - `type=3`: Blood Oxygen (SpO2)
    - `type=5`: One-Key Measurement
    - `type=8`: Stress
    - `type=9`: Blood Sugar
    - `type=10`: HRV
    - `type=11`: Temperature
  - `0x6A` (106): Stop real-time measurement (`V6/n.java`)
  - `0x73` (115) / `0x78` (120): Unsolicited device push notifications (battery, watch-initiated readings, etc.)
  - `0x77` (119): App-controlled workout (`1=start`, `2=pause`, `3=resume`, `4=stop`, plus `sportType`)
- **BigData (`de5bf728`, `0xBC` framed):**
  - `0x27` (39): New Sleep & Nap protocol (`e8/H1.java`, `O6/n.java`)
  - `0x28` (40) & `0x75` (117): Manual / high-res Heart Rate sync (`e8/S0.java`)
  - `0x2A` (42): Scheduled hourly Blood Oxygen (min/max per hour) (`e8/B.java`)
  - `0x47` (71): Continuous Blood Sugar (`e8/Y.java`)
  - `0x49` (73): Manual Blood Oxygen history (`e8/C0875w.java`)
  - `0x78` (120): ECG waveform streaming (`O6/n.java`, `EcgActivity`)

---

## Health Features & Computation Findings
1. **Heart Rate:** Computed on watch; synced as 288 × 5-min samples (`0x15`), manual readings (`0x28`/`0x75`), or live via `0x69(type=1)`.
2. **Sleep:** Two protocols:
   - *New protocol (`0x27` BigData):* Watch sends sleep/nap stage segments `(stage, duration_minutes)`.
   - *Legacy protocol (`0x44` 16-byte):* Watch sends 15-min activity buckets; app classifies deep vs light using movement threshold `<= 50` (deep) vs `> 50` (light), requires total sleep `> 30` min.
3. **Exercise Record:** Watch tracks steps/distance/calories in 15-min buckets (`0x43`) and workout sessions (`sport_plus_detail`); phone-started workouts send `0x77` start/pause/resume/stop + `sportType` and combine phone GPS with watch HR/steps.
4. **Blood Oxygen (SpO2):** Standalone SpO2 is real watch data: live via `0x69(type=3)`, hourly min/max via BigData `0x2A`, manual history via BigData `0x49`.
5. **One-Key Measurement (`OneKeyCheckActivity`, `ma/C1506a.java`):**
   - Sends `0x69(type=5)` for 30 s, then `0x6A(type=5)`.
   - Watch returns **only Heart Rate + SBP/DBP**.
   - **SpO2 is faked in the app:** randomly picked from `{96, 97, 98, 99}`.
   - **Fatigue is faked in the app:** randomly generated by time-of-day (05–10h: 80–99; 22–04h: 40–59; 12–13h: 70% 40–59 / 30% 80–99; other: 50/50) and cached for 30 min.
   - **Percentile text ("better than X% of users")** is also random `96–99`.
6. **Energy Score (`BodyBattery`, `D9/J.java`, `D9/C0116l.java`):**
   - **100% computed on the phone** on a `1–100` scale using 5-minute buckets (`288`/day) aggregating Sleep, HR, HRV, Stress, Steps, Calories, Sport, SpO2, and Temperature.
   - Main sleep recovery (`C0116l.h/i/j/l/m`) scores duration (optimal 7–9 h), deep sleep (`deepMin / 120`), awake ratio, long awakenings, plus a `0.75–1.0×` physiological quality multiplier from sleep HR (optimal 45–80 bpm), Stress (`<30`), Temp (`36.2–36.8°C`), and SpO2 (`>=95%`), with diminishing returns above battery 45 and duration-based wake floor/cap.
7. **HRV:** Computed on watch (ms); synced in 30-min intervals via `0x39` (config `0x38`), live via `0x69(type=10)`.
8. **Stress (`Pressure`):** Computed on watch (`0–100`); synced in 30-min intervals via `0x37` (config `0x36`), live via `0x69(type=8)`.

---

## Amazfit Helio Strap (`zepp_helio_strap`) Verified Fixes (2026-12-30)
- **BlueZ Adapter Resolution (`core/src/core/ble/zepp/driver.py`):** `BleakZeppTransport.connect()` now calls `await resolve_ble_adapter(self._adapter)` before creating `BleakClient`, matching `transport.py` and `discovery.py`. Resolves `BleakError: adapter '<MAC>' not found` on Linux when `BLE_ADAPTER` is configured as a MAC address.
- **Syncable `authKey` (`D-040`):** `DeviceSecretStore` (`chmod 600`, outside SQLite/backups/exports) remains the single source of truth; added `GET /api/v1/devices/{mac}/auth-key` (`Cache-Control: no-store`, protected by optional `WATCH_API_TOKEN` middleware) and Android `HelioAuthKeySyncHelper` to upload/pull keys during sync.
- **AFib `0x11` (`af_result`) Enum (verified in Zepp `AFibData.java` / `NewAFibData.java`):** `0=INSUFFICIENT_DATA`, **`1=ATRIAL_FIBRILLATION` (only positive AFib alert)**, `2=NORMAL`, `3=BAD_SIGNAL`, `8=UNABLE_JUDGE`, `100=JHM_HIGH_HR`, `101=JHM_LOW_HR`. Updated `is_afib_positive` / `isAfibPositive` to `result_code == 1`; `code 3` (`BAD_SIGNAL`) now emits at most one daily `alert_type="wear_fit"` notice when ≥30 readings exist and ≥30% are poor signal.
- **OSA `0x27` (`osa_event_information`) Sentinel (verified in Zepp `x480.java`):** `spo2_decrease` is a signed Java `byte`; `0x80` (`-128`) is `DataConstant.INVALID_BYTE`. Updated `decode_osa_event_0x27` to unpack `<Ib>` and keep only `decrease > 0`.
- **Dashboard Alert Visualization (`web_dashboard/frontend/`):** Real `afib`/`osa` alerts plot on HR charts (1-min & 5-min) with hover tooltips, `osa` alerts also plot on the Sleep swimlane chart, and Alerts list entries show local `HH:MM` timestamps (`wear_fit` renders as a `Strap fit` pill).
