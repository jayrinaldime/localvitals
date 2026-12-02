# `HK13_XXXX` Watch & Health Metrics Reference

## 1. Hardware Profile & Verified Capabilities
- **Device Name / MAC:** `HK13_XXXX` / `AA:BB:CC:DD:EE:FF` (configure real values in `.env`)
- **Firmware / Hardware:** `HK13_1.00.10_260902` / `HK13_V1.0` (screenless band, `0×0` display)
- **Local Database (fallback mode):** `<repo-root>/data/watch_health.db` (SQLite WAL mode, or any SQLAlchemy URL via `WATCH_DB_URL`)
- **Supported Genuine Sensors:**
  - **Optical PPG:** Continuous Heart Rate (`5m` slots, configurable `5/10/15/20/30/60m` interval), Timed Hourly SpO2 (`min/max`), Continuous Stress (`30m`), Continuous HRV (`30m`), Live on-demand (`hr`, `spo2`, `stress`, `hrv`), PPG wrist-wear detection.
  - **3-Axis Accelerometer:** 15-min Steps/Calories/Distance buckets, Daily Activity Summary (including `running_steps` & `active_seconds`), New Sleep & Nap stage protocol (`Deep`, `Light`, `REM`, `Awake`, `Nap`).
  - **System:** Battery % & charging state, Find Device vibration (`0x50 [0x55, 0xAA]`), Clock/Timezone sync (`0x01`), Elevated-HR push alerts (`0x73/0x31`).
  - **Host-Computed:** Energy Score (`BodyBattery`, 288 × `5m` buckets/day from Sleep, HR, HRV, Stress, Steps, Calories, SpO2).
- **Explicitly Unsupported / Excluded:**
  - Blood Pressure, Blood Sugar, ECG, Body Temperature card, Built-in GPS, Gyroscope, Automatic Workout Recognition (`0x3B state=0`), Watchfaces/Screen settings, Alarms, DND, Sedentary/Drink reminders, Local Audio/Calling.
  - **One-Key Measurement (`0x69(5)`):** Excluded because the vendor app fabricates SpO2 and Fatigue.

---

## 2. Metric Definitions & Interpretation Thresholds

| Metric | Source Table | Definition & Interpretation Guide |
| --- | --- | --- |
| **Wear Coverage** | `heart_rate_5m` | `100 × active_slots / expected_slots` (`288` for full past days). Days `< 50%` are tagged `is_complete = false` and excluded from multi-day averages/slopes by default. |
| **Energy Score** | `energy_scores_5m` | `1–100` scale. Overnight sleep recharges toward morning wake peak; daytime activity/stress drains. Inspect `energy_top_drivers` for what drove changes. |
| **Resting HR (RHR)** | `heart_rate_5m` | Lowest rolling 30-min mean during main sleep (fallback: 5th percentile of day if ≥24 samples). Lower trend vs. personal baseline = positive cardiovascular recovery; spike (`z ≥ +1.2`) signals strain, poor sleep, alcohol, or illness onset. |
| **Overnight HRV** | `hrv_30m` | Mean RMSSD (ms) overlapping main sleep (fallback `00:00–07:00`). Higher vs. personal 30D baseline = stronger parasympathetic recovery; suppression (`z ≤ -1.2`) indicates autonomic load/fatigue. |
| **Sleep Efficiency** | `sleep_sessions` | `100 × (total_min - awake_min) / total_min`. `≥ 85%` is generally solid; `< 80%` suggests fragmented sleep. Optimal adult duration target defaults to `7–9h` (`7.5h` default). |
| **Stress (`Pressure`)** | `stress_30m` | Watch-native `1–100` buckets: **Relaxed** (`1–29`), **Normal** (`30–59`), **Medium** (`60–79`), **High** (`80–100`). |
| **SpO2** | `spo2_hourly`, `point_measurements` | Hourly `(min, max)`. Normal is `95–100%`. Dips `< 95%` warrant checking band fit/re-testing; repeated `< 90%` warrants clinical follow-up. |
| **HR Zones** | `heart_rate_5m` | Default `max_hr = 190`: Rest (`<50%`), Light (`50–60%`), Moderate (`60–70%`), Vigorous (`70–85%`), Peak (`≥85%`). |
| **Recovery Strain** | Derived anomaly | Compound flag when `z_RHR ≥ +1.2` AND `z_HRV ≤ -1.2` vs. 30-day baseline. |

---

## 3. Remote API Endpoints (`web_dashboard`)

When `WATCH_API_URL` is configured (via env var or `<skill-dir>/.env`), `health_report.py` and `watch_api.py` talk to these REST endpoints (with optional `Authorization: Bearer <WATCH_API_TOKEN>`):

| Endpoint | Purpose |
| --- | --- |
| `GET /api/v1/health-report` | Compact LLM-friendly snapshot: meta, today KPIs/zones/sleep/notes, 30d baselines, scorecards, anomalies, correlations, recent notes, and device config status. |
| `GET /api/v1/meta` | Device metadata, date bounds, sync freshness, and latest battery. |
| `POST /api/v1/sync/trigger` & `GET /api/v1/sync/status` | Trigger and poll a server-side BLE sync. |
| `POST /api/v1/device/find` | Trigger Find Device vibration (`0x50`) over the server's BLE adapter. |
| `GET/PUT/DELETE /api/v1/device/config` | Inspect or queue desired sensor settings (`hr_continuous`, `spo2_timed`, `stress_continuous`, `hrv_continuous`) for `sync_server` reconciliation. |
| `GET/PUT/DELETE /api/v1/notes` & `/api/v1/notes/{date}` | Read/write daily context notes and ground-truth sleep windows. |

---

## 4. Additional Offline CLI Commands

```bash
# Quick offline single-day JSON summary
uv run --project <repo-root> watchctl summary --date 2026-11-29

# Recompute Energy Score for a specific date
uv run --project <repo-root> watchctl energy --date 2026-11-29

# Query raw history tables offline (hr|steps|sleep|spo2|stress|hrv|energy|battery)
uv run --project <repo-root> watchctl history sleep --from 2026-11-22 --to 2026-11-29 --limit 50

# Verify DB integrity, foreign keys, zero duplicates, and sync coverage
uv run --project <repo-root> watchctl verify

# Export data to CSV or JSON
uv run --project <repo-root> watchctl export all --format csv --out /tmp/watch_export
```

## 5. BLE Troubleshooting
- `HK13_XXXX` advertises at `1000 ms` intervals when disconnected and **stops advertising completely while connected to a phone**.
- `watchctl` first attempts direct connection to the cached CoreBluetooth UUID (`10s` timeout), then falls back to a `60s` scan matching name + Manufacturer Data MAC (`aabbccddeeff`).
- Pass `--no-cache` to bypass a stale UUID, `--scan-timeout 90` for a longer scan, or `--raw` to inspect raw TX/RX hex packets.
