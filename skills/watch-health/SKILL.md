---
name: watch-health
description: >-
  Retrieves and analyzes personal health data from an HK13_XXXX smartwatch
  (via the remote Watch Health HTTP API or local SQLite fallback) to provide
  grounded health insights, trend analysis, and actionable wellness advice, and
  controls the watch either remotely through the home-server API or directly over
  BLE (find device / vibrate, sync data, check battery, check if worn, run live
  HR/SpO2/Stress/HRV measurements, configure sensors, manage daily notes, sync time,
  or launch the local watch-viz dashboard). Use whenever the user asks about their
  health, sleep, heart rate, HRV, stress, SpO2, steps, energy score, recovery, or
  wants to interact with or locate their smartwatch.
---

# Watch Health Advisor & Device Controller (`HK13_XXXX`)

This skill operates in two modes:
- **Remote API mode (preferred when configured):** Talks to the always-on `web_dashboard` REST API (`WATCH_API_URL`, optional `WATCH_API_TOKEN`) using Python stdlib only — storage-agnostic and works from any machine on your LAN/VPN.
- **Local fallback mode:** Uses the local workspace (`uv run --project <repo-root> ...`) for direct read-only DB queries or local BLE control via `watchctl`.

### Installation & Configuration
To install globally in Antigravity, symlink or copy this directory to `~/.gemini/config/skills/watch-health`:
```bash
ln -s "$(pwd)/skills/watch-health" ~/.gemini/config/skills/watch-health
```

`health_report.py` and `watch_api.py` resolve `WATCH_API_URL` and optional `WATCH_API_TOKEN` in this order:
1. CLI flags (`--api-url`, `--api-token`)
2. Environment variables (`WATCH_API_URL`, `WATCH_API_TOKEN`)
3. Optional local file `<skill-dir>/.env` (see [`.env.template`](./.env.template))

> For detailed hardware limits, metric thresholds, API endpoints, and full CLI flags, see [watch_reference.md](./references/watch_reference.md).

---

## 1. Health Insights & Actionable Advice Workflow

When the user asks how they are doing, wants health advice, or asks about specific metrics (sleep, HRV, RHR, stress, SpO2, steps, energy):

### Step 1 — Gather the Health Snapshot
Run the bundled report script. It automatically uses the remote HTTP API when `WATCH_API_URL` is configured (falling back to local DB when unset or when `--local` is passed):

```bash
python3 scripts/health_report.py --range 30d
```

If running in **local DB mode** (no `WATCH_API_URL` configured, or passing `--local`), run inside the workspace `uv` environment so `core` is available:
```bash
uv run --project <repo-root> python scripts/health_report.py --range 30d --local
```

Optional flags:
- `--range 7d|30d|90d|1y` (default `30d`)
- `--date YYYY-MM-DD` (default: latest date in DB)
- `--step-goal 8000`
- `--include-incomplete` (include `<50%` wear-coverage days in trends)
- `--api-url http://<host>:8765` / `--api-token <token>`
- `--local` (force local DB) / `--fallback-local` (fall back to local DB if remote API is unreachable)

### Step 2 — Check Data Freshness & Sync if Needed
Inspect `source.mode`, `meta.hours_since_last_sync`, and `meta.latest_date` in the JSON output:
- If the user asks for **current / latest** data and the data is stale (e.g., `> 6` hours old or missing today):
  - **Remote API mode:** Trigger a sync on the home server and wait for completion:
    ```bash
    python3 scripts/watch_api.py sync --wait
    ```
  - **Local BLE mode:** Run `watchctl sync` directly over local Bluetooth:
    ```bash
    uv run --project <repo-root> watchctl sync
    ```
  - Then re-run `health_report.py`.
- If sync fails because the watch is out of range or connected to a phone, **still analyze the existing data** and note when the last sync occurred.

### Step 3 — Synthesize Insights & Actionable Advice
Ground every insight in the actual JSON numbers, prioritizing **signal over noise**:

1. **Check Wear Coverage & Daily Notes First:**
   - If a day has `wear_coverage_pct < 50%` (`is_complete: false`), explicitly mention partial wear and do **not** treat missing slots as zero activity or poor health.
   - Check `today.daily_note` and `trends.recent_notes` for user-logged sleep windows, tags, or context (e.g., illness, travel, workouts).
2. **Anchor to Personal Context:**
   - Compare today/recent metrics against the user's **30-day personal baseline** ($\mu_{30} \pm \sigma_{30}$) and **period-over-period trends** (`scorecards`).
   - If `complete_days < 5`, state clearly that personal baselines are still calibrating rather than over-interpreting a single day.
3. **Evaluate Across All 3 Tiers:**
   - **Tier 1 (Recovery & Readiness):** Energy Score (current, wake peak, overnight recharge, top drain drivers), Sleep (total duration, efficiency %, Deep/REM/Light/Awake mix, bedtime/wake regularity, naps), Resting HR, Overnight HRV.
   - **Tier 2 (Activity & Autonomic Load):** Steps vs. goal, running steps, active minutes, Stress average & % of day in Medium (`60–79`) / High (`≥80`) zones.
   - **Tier 3 (Oxygenation & Device Health):** SpO2 min–max & any dips `<95%` or `<90%`, elevated-HR or low-battery alerts (`<=10%`), and sensor config status (`device_health.config_status`).
4. **Look for Compound Patterns & Correlations:**
   - **Recovery Strain:** Elevated RHR + suppressed HRV on the same day → recommend lighter training/load, hydration, stress reduction, and an earlier bedtime.
   - **Sleep Debt / Social Jetlag:** Check `weekday_vs_weekend` bedtime shift and consecutive short nights → recommend concrete bedtime anchor and wind-down habits.
   - **Stress & Recovery Link:** High evening stress paired with lower overnight HRV or shallow sleep → suggest decompression window before bed.
   - **SpO2 Dips (`<95%`):** First note potential loose-fit optical sensor artifact and offer to run a live check (`watchctl live spo2`); if `<90%` or persistent across nights, recommend discussing with a clinician.
5. **Structure Your Response Clearly:**
   - **At-a-Glance Summary** (date, wear coverage, freshness, headline readiness).
   - **Key Insights** (what's going well + what needs attention, backed by exact numbers & baseline deltas).
   - **What to Do Next** (2–4 concrete, prioritized actions for today and this week).

### Honesty & Safety Guardrails
- **Hardware honesty:** `HK13_XXXX` only measures real HR, Sleep/Naps, Steps/Calories/Distance, SpO2, Stress, HRV, and Battery (plus host-computed Energy Score). **Never** claim or invent Blood Pressure, Blood Sugar, ECG, Body Temperature, GPS routes, or auto-detected workouts.
- **Not medical diagnosis:** Offer practical, evidence-informed lifestyle and recovery guidance. For concerning or persistent physiological anomalies (e.g., repeated SpO2 `<90%`, sustained unexplained high/low resting HR), advise consulting a healthcare professional.

---

## 2. Remote Actions via Backend API (`watch_api.py`)

When `WATCH_API_URL` is configured, prefer these storage-agnostic HTTP commands (no local BLE or DB required):

| User Intent | Command | Notes |
| --- | --- | --- |
| **Trigger server sync** | `python3 scripts/watch_api.py sync --wait` | Calls `POST /api/v1/sync/trigger` and polls `/api/v1/sync/status`. Optional `--days N`. |
| **Find / vibrate watch** | `python3 scripts/watch_api.py find` | Calls `POST /api/v1/device/find` over the server's BLE adapter. |
| **Read sensor settings** | `python3 scripts/watch_api.py config get` | Returns desired vs. actual configs and `synced`/`pending`/`drift` status. |
| **Update sensor settings** | `python3 scripts/watch_api.py config set [flags]` | Saves desired settings (`PUT /api/v1/device/config`) for `sync_server` reconciliation. Flags: `--hr on\|off`, `--hr-interval 5\|10\|15\|20\|30\|60`, `--hr-low N`, `--hr-high N`, `--hr-warn 0\|1\|2`, `--spo2 on\|off`, `--stress on\|off`, `--hrv on\|off`. |
| **Read daily notes** | `python3 scripts/watch_api.py notes list --limit 14` | Or `notes get YYYY-MM-DD` for a single day. |
| **Log daily note / sleep** | `python3 scripts/watch_api.py notes set YYYY-MM-DD --sleep-start HH:MM --sleep-end HH:MM --sleep-quality 1..5 --tags a,b --notes "..."` | Upserts daily context and ground-truth sleep log. |

---

## 3. Direct Local BLE Control (`watchctl`)

Use these when operating locally with the watch in Bluetooth range of this machine (especially for live PPG streaming or worn checks):

| User Intent | Command | Notes |
| --- | --- | --- |
| **Find / vibrate watch** | `uv run --project <repo-root> watchctl find` | Sends `0x50 [0x55, 0xAA]`; watch vibrates and auto-stops. |
| **Sync watch data to DB** | `uv run --project <repo-root> watchctl sync` | Auto incremental sync, zero duplicates. Supports `--days N` and `--only hr,sleep,steps,spo2,stress,hrv`. |
| **Check battery & charging** | `uv run --project <repo-root> watchctl battery` | Persists reading and checks low-battery alert (`<=10%`). |
| **Check if watch is worn** | `uv run --project <repo-root> watchctl worn` | Fast charging check + early-exit PPG wrist probe. |
| **Live measurement** | `uv run --project <repo-root> watchctl live <hr\|spo2\|stress\|hrv> --duration 30` | Streams live readings, cleanly stops LED (`0x6A`), saves final reading to DB. |
| **Sync watch clock** | `uv run --project <repo-root> watchctl sync-time` | Sets watch clock & timezone to host local time. |
| **Read sensor settings** | `uv run --project <repo-root> watchctl config get` | Reads HR, SpO2, Stress, HRV continuous settings directly over BLE. |
| **Change sensor settings** | `uv run --project <repo-root> watchctl config set [flags]` | Writes directly over BLE. Flags: `--hr on\|off`, `--hr-interval 5\|10\|15\|20\|30\|60`, `--hr-low N`, `--hr-high N`, `--hr-warn on\|off`, `--spo2 on\|off`, `--stress on\|off`, `--hrv on\|off`. |
| **Read device info & caps** | `uv run --project <repo-root> watchctl info` | Reads FW/HW versions and `0x01`/`0x3C` capability bitmasks. |
| **Verify DB integrity** | `uv run --project <repo-root> watchctl verify` | Offline SQLite integrity, FK, duplicate, and coverage check. |
| **Export health data** | `uv run --project <repo-root> watchctl export <table\|all> --format csv\|json --out <path>` | Supports `--from YYYY-MM-DD` and `--to YYYY-MM-DD`. |
| **Launch visual dashboard** | `uv run --project <repo-root> watch-viz` | Starts local web UI on `http://127.0.0.1:8765` (run as daemon if user wants to browse it). |

### BLE Connection & Safety Notes
- **Connection fast-path:** `watchctl` automatically tries the cached CoreBluetooth UUID first (10s timeout) and falls back to a 60s BLE scan. Add `--no-cache` if macOS rotated the peripheral UUID.
- **If scan times out:** Remind the user that `HK13_XXXX` **stops BLE advertising while connected to a phone** — they should disconnect/unpair it from QWatch Pro or move it closer to the host.
- **Safety:** Never attempt factory reset (`0xFF`) or OTA/DFU flashing. Confirm with the user before disabling continuous health sensors unless they explicitly asked to turn them off.
