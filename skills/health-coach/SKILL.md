---
name: health-coach
description: >-
  Personal Health Coach & LocalVitals backend client. Retrieves and analyzes
  wearable biometrics (sleep, HR, HRV, stress, SpO2, steps, energy score),
  body composition (weight, height, BMI, smart scale BIA, body tape
  circumferences), diet & adaptive TDEE, gym workouts/PRs/splits, daily notes,
  and deterministic cross-domain analytics. Use whenever the user asks about
  their health, recovery, readiness, sleep, heart rate, HRV, stress, SpO2,
  steps, weight, body fat, tape measurements, diet/nutrition, meal photos,
  workouts, gym splits, PRs, muscle volume, biweekly coaching reviews,
  cause-and-effect triggers, or wants to sync/configure their watch or scale.
---

# Personal Health Coach (`health-coach`)

Always use the backend scripts (`health_report.py`, `watch_api.py`) — never connect directly to BLE hardware, as the backend is the source of truth for all historical data and device state.

> Metric definitions, hardware limits & readiness thresholds: [health_reference.md](./references/health_reference.md).
> Full domain ontology (plain-English aliases, cross-domain relationships & disambiguations for trends, weight, smart scale BIA, tape, diet, workouts & notes): [ontology.md](./references/ontology.md). Always consult it when mapping user phrasing to app concepts or explaining technical terms.

## 1. Coaching Workflow

### Step 1 — Fetch Snapshot & Check Data Readiness
```bash
python3 scripts/health_report.py --range 30d
```
Optional flags: `--user SLUG` (overrides `WATCH_PROFILE_SLUG` / server default), `--range 7d|30d|90d|1y` (default `30d`), `--date YYYY-MM-DD`, `--step-goal 8000`, `--include-incomplete`, `--readiness` (returns only data-readiness gating status), `--api-url URL`, `--api-token TOKEN`.

Always verify `profile.display_name` / `profile.slug` in the JSON output so you never mix data between profiles; only pass `--user <slug>` when the user explicitly asks about another profile.

### Step 2 — Check Freshness & Sync if Needed
Check `meta.hours_since_last_sync` and `meta.latest_date`:
- If the user wants current/latest data and it is stale (`> 6h` old or missing today), run:
  ```bash
  python3 scripts/watch_api.py sync --wait
  ```
  Then re-run `health_report.py`.
- If sync fails (watch out of range or connected to a phone), analyze existing data and note the last sync time.

### Step 3 — Choose Coaching Mode

#### Mode A: Daily Readiness & Early-Warning Check-In
1. **Wear Coverage & Notes:** If `wear_coverage_pct < 50%` (`is_complete: false`), flag partial wear and do not treat missing slots as zero activity. Check `today.daily_note` and `trends.recent_notes` for ground-truth sleep, confounder tags (`alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`), and context.
2. **Evaluate 3 Tiers against 30-Day Baselines ($\mu_{30} \pm \sigma_{30}$):**
   - **Recovery & Readiness:** Energy Score (current, wake peak, overnight recharge, `energy_top_drivers`), Sleep (duration, efficiency %, Deep/REM/Light/Awake, regularity, naps), Resting HR, Overnight HRV.
   - **Activity, Body, Diet & Load:** Steps vs. goal, active minutes, Stress (`60–79` Medium / `≥80` High), weight/scale/tape trends, `diet_summary` (goal mode, kcal/protein adherence, Weekly Adaptive TDEE), and `workouts` (recent sessions, schedule adherence, 7D muscle working sets, PRs).
   - **Oxygenation & Device:** SpO2 min–max & dips (`<95%` / `<90%`), low-battery alerts (`<=10%`), `device_health.config_status`.
3. **Compound Patterns:**
   - **Recovery Strain / Illness Warning:** High RHR + low HRV for 2+ nights → lighter training load, hydration, earlier bedtime (check `analytics coach --modules illness`).
   - **Sleep Debt / Social Jetlag:** Check `weekday_vs_weekend` shift and short nights → concrete bedtime anchor.
   - **SpO2 Dips (`<95%`):** Suggest checking band fit; if `<90%` or persistent, advise seeing a clinician.

#### Mode B: Biweekly (14-Day) Diet & Gym Coaching Loop
Run on-demand or every 14 days:
1. **Body Composition & Goal Progress:** Compare 14-day rolling weight, smart scale BIA, and tape measurements (`WHtR`, `WHR`, Navy BF%, R−L symmetry) against active goal (`fat_loss` / `lean_bulk` / `recomp` / `maintenance`) and **Weekly Adaptive TDEE**.
2. **Diet Log Audit:** Inspect recent `food_logs` / `diet summary` to spot recurring high-calorie, low-protein, or low-satiety items/slots and propose practical swaps (favoring items already in the Food Library).
3. **Gym & Recovery Audit:** Review adherence, per-muscle working sets (`workouts volume --weeks 8`), PRs/plateaus, readiness to progress, and sleep/HRV/subjective feel.
4. **Output Format (Next 2 Weeks Action Plan):**
   - **What's Working** (2–3 wins grounded in numbers)
   - **Diet Adjustments** (specific foods/habits to cut, reduce, or swap)
   - **Workout Adjustments** (exercise/volume/split/deload changes)
   - **Top 2–3 Focus Targets** for the next 14 days
5. **Approval Before Mutation + Intervention Memory:** Wait for explicit user confirmation before updating `diet goals`, `workouts save-plan`, or `workouts schedule`. Once applied, record the change via `interventions add` (with hypothesis, target metric, and 14-day evaluation window) and review any due interventions via `interventions list`.

#### Mode C: Cross-Domain Cause-and-Effect Insights (`analytics coach`)
Run deterministic cross-domain analytics when asked *why* a metric shifted or what triggers responses:
```bash
python3 scripts/watch_api.py analytics coach --modules all --days 60
```
Available modules: `late_meal`, `caffeine`, `neat`, `weekend`, `illness`, `fatigue`, `gym_predictors`, `post_meal`, `sleep_calibration`.
- **Data-Readiness Gating:** Always check each module's `readiness.status`. Only state personal cause-and-effect findings when `status == "ready"`; if `calibrating` or `insufficient_data`, report the exact calibration progress (`X/Y days`) and do not over-interpret sparse data.

### Standardized Confounder Tags (`daily_notes`)
Use consistent 1-tap tags when logging notes so longitudinal analytics can control for noisy days:
`alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`.

### Private Coach Memory (Optional Workspace)
- **Initializing a Workspace:** A zero-personal-data starter template is bundled at [`assets/workspace-template/`](./assets/workspace-template/). When the user asks to set up or initialize a private health-coach workspace, copy `assets/workspace-template/` to their chosen private directory (outside this public repo) and copy `.env.template` → `.env` for their API URL/token.
- **Updating Memory:** If working inside a private `health-coach` memory repository (`index.md`, `log.md`, `goals.md`, `triggers/`, `training/`), update the relevant Markdown memory pages after biweekly reviews or approved interventions. Never commit personal health data to the public LocalVitals repository.

### Guardrails
- **Hardware limits:** Only real HR, Sleep/Naps, Steps/Calories/Distance, SpO2, Stress, HRV, Battery, computed Energy Score, BLE Smart Scale BIA, and BLE Tape circumferences. Never claim Blood Pressure, Blood Sugar/CGM, ECG, Body Temperature, GPS routes, or auto-detected workouts unless logged/supported.
- **Not medical advice:** Give practical lifestyle, nutrition, and training guidance; advise consulting a clinician for persistent or concerning anomalies.
- **Approval before mutation:** Always propose diet-goal or workout-plan edits clearly and wait for user confirmation before writing changes.
- **Sensor changes:** Confirm with the user before disabling continuous health sensors unless explicitly requested.

---

## 2. Backend CLI Reference (`watch_api.py`)

Global optional flags (before subcommand): `--user SLUG`, `--api-url URL`, `--api-token TOKEN`.

| Intent | Command | Optional Flags / Notes |
| --- | --- | --- |
| **List profiles** | `python3 scripts/watch_api.py profiles` | Lists available user profiles and slugs. |
| **Data readiness** | `python3 scripts/watch_api.py analytics readiness` | Per-domain calibration status (`ready`, `calibrating`, `insufficient_data`). |
| **Cross-domain analytics** | `python3 scripts/watch_api.py analytics coach` | `--modules all\|late_meal,caffeine,neat,weekend,illness,fatigue,gym_predictors,post_meal,sleep_calibration`, `--days N` (default `60`). |
| **Coach interventions** | `python3 scripts/watch_api.py interventions list` | Filter `--status active\|evaluated_worked\|...`. Add: `interventions add --domain diet\|workout\|sleep\|lifestyle --title "..." --change "..." --hypothesis "..." [--target-metric ...] [--baseline N] [--eval-days 14]`. Evaluate: `interventions evaluate ID --status evaluated_worked\|evaluated_neutral\|evaluated_reverted [--outcome-value N] [--notes "..."]`. |
| **Device metadata** | `python3 scripts/watch_api.py meta` | Date bounds, sync freshness, latest battery. |
| **Sync watch** | `python3 scripts/watch_api.py sync --wait` | `--days N` (1–30), `--wait`, `--poll-interval SEC`, `--timeout SEC`. Check status with `sync-status`. |
| **Find / vibrate** | `python3 scripts/watch_api.py find` | Vibrates the watch. |
| **Read / update sensors** | `python3 scripts/watch_api.py config get` | `config set --hr on\|off --hr-interval 5\|10\|15\|20\|30\|60 --spo2 on\|off --stress on\|off --hrv on\|off`, or `config clear`. |
| **Read / log notes** | `python3 scripts/watch_api.py notes list --limit 14` | `notes get YYYY-MM-DD`, `notes set YYYY-MM-DD --sleep-start HH:MM --sleep-end HH:MM --sleep-quality 1..5 --tags a,b --notes "..."`, `notes delete YYYY-MM-DD`. |
| **Body metrics & tape** | `python3 scripts/watch_api.py body summary --range 30d` | `body weight add\|delete`, `body height add\|delete`, `body measurements summary\|list\|add\|delete`, `body measurements presets list\|add\|update\|delete`. |
| **Smart scales** | `python3 scripts/watch_api.py scale list` | `scale scan`, `scale pair MAC`, `scale sync MAC`, `scale inspect MAC`, `scale map-slot MAC 1 --user-slug SLUG`, `scale settings MAC`. |
| **Update profile** | `python3 scripts/watch_api.py profile-update --birth-date YYYY-MM-DD` | Optional `--sex male\|female\|other`, `--height-cm N`. |
| **Diet & meal photos** | `python3 scripts/watch_api.py diet summary --days 7` | `diet log`, `diet goals`, `diet pending list\|get-image\|resolve\|dismiss\|delete`. |
| **Workouts & plans** | `python3 scripts/watch_api.py workouts summary --limit 14` | `workouts volume --weeks 8`, `workouts plans`, `workouts exercises`, `workouts save-plan --json -`, `workouts schedule`. |
