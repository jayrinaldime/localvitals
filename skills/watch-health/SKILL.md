---
name: watch-health
description: >-
  Retrieves and analyzes personal health data from the user's smartwatch
  backend (the source of truth) to provide grounded health insights, trend
  analysis, and wellness advice, and manages the watch through the backend
  (sync, find/vibrate, sensor settings, daily notes, body weight & height,
  diet, and gym workouts/plans). Use whenever the user asks about their health,
  sleep, heart rate, HRV, stress, SpO2, steps, energy score, recovery, weight,
  height, BMI, diet/nutrition, workouts, gym splits, PRs, muscle volume, or
  wants to sync, locate, or configure their smartwatch.
---

# Watch Health Advisor & Device Controller

Always use the backend scripts (`health_report.py`, `watch_api.py`) — never connect directly to the watch over BLE, as the backend is the source of truth for all historical data and device state.

> Metric thresholds and hardware limits: [watch_reference.md](./references/watch_reference.md).

## 1. Health Insights & Advice

### Step 1 — Fetch Snapshot
```bash
python3 scripts/health_report.py --range 30d
```
Optional flags: `--user SLUG` (overrides `WATCH_PROFILE_SLUG` / server default), `--range 7d|30d|90d|1y` (default `30d`), `--date YYYY-MM-DD`, `--step-goal 8000`, `--include-incomplete`, `--api-url URL`, `--api-token TOKEN`.

Always verify `profile.display_name` / `profile.slug` in the JSON output so you never mix data between profiles; only pass `--user <slug>` when the user explicitly asks about another profile.

### Step 2 — Check Freshness & Sync if Needed
Check `meta.hours_since_last_sync` and `meta.latest_date`:
- If the user wants current/latest data and it is stale (`> 6h` old or missing today), run:
  ```bash
  python3 scripts/watch_api.py sync --wait
  ```
  Then re-run `health_report.py`.
- If sync fails (watch out of range or connected to a phone), analyze existing data and note the last sync time.

### Step 3 — Synthesize Insights
Ground every point in the JSON numbers, prioritizing signal over noise:

1. **Wear Coverage & Notes:** If `wear_coverage_pct < 50%` (`is_complete: false`), flag partial wear and do not treat missing slots as zero activity. Check `today.daily_note` and `trends.recent_notes` for sleep logs, tags, or context (illness, travel, workouts).
2. **Personal & Body Context:** Factor in `profile` (`age_years` / `birth_year`, `sex`, `unit_system`) and `body_metrics` (`latest_weight_kg`, `latest_height_cm`, `bmi`, `bmi_category`, `latest_body_fat_pct`, `weight_delta_30d_kg`, `height_delta_total_cm`, `tape_measurements` with latest circumferences, 30D/90D deltas, `WHtR`, `WHR`, `navy_body_fat_pct`, `limb_symmetry`, and `biggest_impact_30d`) when interpreting HR zones (`max_hr ≈ 220 - age_years`), HRV norms, sleep targets, calorie/activity load, and body-composition trends. Compare biometrics against 30-day baselines ($\mu_{30} \pm \sigma_{30}$) and `scorecards`. If `complete_days < 5`, note baselines are still calibrating.
3. **Evaluate 3 Tiers:**
   - **Recovery & Readiness:** Energy Score (current, wake peak, overnight recharge, `energy_top_drivers`), Sleep (duration, efficiency %, Deep/REM/Light/Awake, regularity, naps), Resting HR, Overnight HRV.
   - **Activity, Body, Diet & Load:** Steps vs. goal, running steps, active minutes, Stress average & % in Medium (`60–79`) / High (`≥80`), body weight/height/BMI trends, `diet_summary` (goal mode, calorie/protein adherence, Weekly Adaptive TDEE, alcohol days), and `workouts` (recent sessions, weekly schedule adherence, 7D muscle working sets, PRs & progression readiness).
   - **Oxygenation & Device:** SpO2 min–max & dips (`<95%` / `<90%`), HR/low-battery alerts (`<=10%`), `device_health.config_status`.
4. **Compound Patterns:**
   - **Recovery Strain:** High RHR + low HRV → lighter load, hydration, stress reduction, earlier bedtime.
   - **Sleep Debt / Social Jetlag:** Check `weekday_vs_weekend` shift and short nights → concrete bedtime anchor and wind-down.
   - **Stress & Recovery:** High evening stress + low HRV/shallow sleep → decompression window before bed.
   - **SpO2 Dips (`<95%`):** Note possible loose-fit optical sensor artifact and suggest checking band fit; if `<90%` or persistent, suggest seeing a clinician.
5. **Response Structure:**
   - **At-a-Glance Summary** (date, wear coverage, freshness, headline readiness)
   - **Key Insights** (positives + concerns with exact numbers & baseline deltas)
   - **What to Do Next** (2–4 concrete, prioritized actions)

### Guardrails
- **Hardware limits:** Only real HR, Sleep/Naps, Steps/Calories/Distance, SpO2, Stress, HRV, Battery, and computed Energy Score. Never claim Blood Pressure, Blood Sugar, ECG, Body Temperature, GPS routes, or auto-detected workouts.
- **Not medical advice:** Give practical lifestyle/recovery guidance; advise consulting a clinician for persistent or concerning anomalies (e.g., repeated SpO2 `<90%`, sustained unexplained RHR shifts).
- **Sensor changes:** Confirm with the user before disabling continuous health sensors unless explicitly requested.

---

## 2. Watch Actions (`watch_api.py`)

Global optional flags (before subcommand): `--user SLUG`, `--api-url URL`, `--api-token TOKEN`.

| Intent | Command | Optional Flags / Notes |
| --- | --- | --- |
| **List profiles** | `python3 scripts/watch_api.py profiles` | Lists available user profiles and slugs. |
| **Device metadata** | `python3 scripts/watch_api.py meta` | Date bounds, sync freshness, latest battery. |
| **Sync watch** | `python3 scripts/watch_api.py sync --wait` | `--days N` (1–30), `--wait`, `--poll-interval SEC`, `--timeout SEC`. Check status with `sync-status`. |
| **Find / vibrate** | `python3 scripts/watch_api.py find` | Vibrates the watch. |
| **Read sensors** | `python3 scripts/watch_api.py config get` | Shows desired vs. actual settings (`synced`/`pending`/`drift`). |
| **Update sensors** | `python3 scripts/watch_api.py config set [flags]` | `--hr on\|off`, `--hr-interval 5\|10\|15\|20\|30\|60`, `--hr-low N`, `--hr-high N`, `--hr-warn 0\|1\|2`, `--spo2 on\|off`, `--stress on\|off`, `--hrv on\|off`. Clear overrides with `config clear`. |
| **Read notes** | `python3 scripts/watch_api.py notes list --limit 14` | `--from YYYY-MM-DD`, `--to YYYY-MM-DD`, `--q TEXT`, `--limit N` (default `30`). Single day: `notes get YYYY-MM-DD`. |
| **Log note / sleep** | `python3 scripts/watch_api.py notes set YYYY-MM-DD [flags]` | `--sleep-start HH:MM`, `--sleep-end HH:MM`, `--sleep-quality 1..5`, `--tags a,b`, `--notes "..."`. Remove with `notes delete YYYY-MM-DD`. |
| **Body metrics** | `python3 scripts/watch_api.py body summary --range 30d` | `--range 1d\|30d\|90d\|1y\|all`, `--from YYYY-MM-DD`, `--to YYYY-MM-DD`, `--limit N`. |
| **Tape measurements** | `python3 scripts/watch_api.py body measurements summary --range 30d` | Also `body measurements list`, `body measurements add --part waist=82.5 [--unit cm\|in]`, `body measurements delete ID`. |
| **Log weight / height** | `python3 scripts/watch_api.py body weight add 70.5` | Optional `--date YYYY-MM-DD`, `--bmi N`, `--notes "..."`. Height: `body height add 175.0 [--date ...] [--notes ...]`. Delete by ID: `body weight\|height delete ID`. |
| **Smart scales** | `python3 scripts/watch_api.py scale list` | `scale scan`, `scale pair MAC`, `scale sync MAC`, `scale inspect MAC`, `scale map-slot MAC 1 --user-slug SLUG`, `scale settings MAC --interval 30 --cooldown 240`. |
| **Update profile** | `python3 scripts/watch_api.py profile-update --birth-date YYYY-MM-DD` | Optional `--sex male\|female\|other`, `--height-cm N`. |
| **Diet summary** | `python3 scripts/watch_api.py diet summary --days 7` | Optional `--days N` (default `7`), `--date YYYY-MM-DD`. |
| **Pending meal photos** | `python3 scripts/watch_api.py diet pending list` | Lists grouped pending meal photos (`meal_group_uuid`, time, slot, `maps_url`). Download JPEG: `diet pending get-image UUID`; combine angles: `diet pending resolve UUID1 [UUID2 ...] --name "..." --kcal N --protein N --carbs N --fat N [--meal ...]`; or `diet pending dismiss\|delete UUID`. |
| **Log meal** | `python3 scripts/watch_api.py diet log --meal lunch --name "..." --kcal 520` | Optional `--protein N`, `--carbs N`, `--fat N`, `--alcohol-kcal N`, `--serving "..."`, `--date YYYY-MM-DD`, `--notes "..."`. |
| **Nutrition goals** | `python3 scripts/watch_api.py diet goals` | View active goal, or update with `--goal-type`, `--kcal N`, `--protein N`, `--carbs N`, `--fat N`, `--rate N`, `--body-fat N`, `--eatback 0\|50`, `--water-goal N`. |
| **Workout summary** | `python3 scripts/watch_api.py workouts summary --limit 14` | Recent sessions (`--start`, `--end`, `--limit`). Also `workouts volume --weeks 8` for muscle sets/tonnage. |
| **Workout exercises & plans** | `python3 scripts/watch_api.py workouts plans` | `workouts exercises [--seed \| --add \| --update ID]` manages `form_cues` & `https://` YouTube `demo_video_url`. |
| **Save AI workout plan** | `python3 scripts/watch_api.py workouts save-plan --json -` | Creates/updates exercises, saves `ai_generated` plan (`goal_description`, `purpose`, targets), and optional weekly `schedule`. |
| **Workout schedule** | `python3 scripts/watch_api.py workouts schedule` | View split, or update via `--day 0..6 --plan-id ID` or `--date YYYY-MM-DD --plan-id ID` (omit `--plan-id` for Rest). |
