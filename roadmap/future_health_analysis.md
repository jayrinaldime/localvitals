# Feature: Future Health Data Analysis (Multi-Sensor Sleep & Biweekly Coaching)

> **Status:** Planned (Data-Accumulation Phase)  
> **Target Component:** `core/src/core/analytics/` · `skills/watch-health/` · `sync_server/` (improved HA `sleep_detected`) · optional `web_dashboard/` views  
> **Related Specs:** [`health_coach_agent.md`](./health_coach_agent.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md)

---

## Overview

Once sufficient longitudinal data accumulates in `watch_health.db`, use LocalVitals' unified personal dataset (watch biometrics, ground-truth sleep notes, diet logs, gym workouts, and body measurements) for actionable personal health analyses:

1. **Biweekly Health, Diet & Training Review** (every 2 weeks).
2. **Cross-Domain Correlations & Early Warnings** (meal timing vs. sleep, gym performance predictors, deload timing, NEAT compensation, weekend drift, illness/stress baseline drift).
3. **3-Month Multi-Sensor Sleep Inference & Calibration** (fixing watch false-early sleep when lying awake in bed).

---

## Data Readiness Timeline (Minimum Data Required)

| Analysis | Min. Duration | Required Data Streams |
| :--- | :--- | :--- |
| **Biweekly Health, Diet & Training Review** | **2 weeks** *(stronger at 4+ wk)* | `food_logs` + `body_weight_logs` (3+ / wk) + gym workouts + sleep/HR |
| **CGM Food Glycemic Response *(future sensor)*** | **2–4 weeks** (1–2 CGM sensors) | Future `glucose_readings` (CGM) + timestamped `food_logs` ($t_0$) + `activity_15m`, `heart_rate_5m`, `energy_scores_5m` |
| **Early Illness / Stress-Spike Detection** | **3–4 weeks** | Overnight `heart_rate_5m`, `hrv_30m`, `stress_30m`, `spo2_hourly` (personal 30-day baseline) |
| **Post-Meal HR & Energy Response (Food Triggers)** | **3–4 weeks** (~60–90 meals) | Accurately timestamped `food_logs` + `heart_rate_5m`, `energy_scores_5m`, `stress_30m`, `activity_15m` (rest filter) |
| **Late-Meal & Diet Impact on Sleep** | **4 weeks** (~25–30 nights) | Timestamped `food_logs` + overnight `heart_rate_5m`, `hrv_30m`, `sleep_sessions` (+ `daily_notes` quality) |
| **Personal Caffeine & Late-Fluid Cutoff** | **4 weeks** (~25–30 nights) | Timestamped drink/caffeine logs (`food_logs` / `water_logs`) + `sleep_sessions` (onset, awakenings/WASO) + `daily_notes` |
| **NEAT & Deficit Compensation Check** | **4 weeks** | `activity_15m` (steps) + `food_logs` + gym workouts (training vs. rest days) |
| **Weekday vs. Weekend Drift ("Social Jetlag")** | **4–6 weeks** (4–6 weekends) | `sleep_sessions` / `daily_notes` + `food_logs` + `activity_15m` + morning recovery |
| **Best Gym Session Predictors** | **6–8 weeks** (~18–24 sessions) | Gym logs + session feel notes + prior 24–48h `food_logs`, `sleep_sessions`, morning `hrv_30m` |
| **Fatigue Accumulation & Deload Timing** | **6–8 weeks** | Weekly gym volume + overnight `heart_rate_5m`, `hrv_30m`, `stress_30m`, `energy_scores_5m` |
| **Personalized Food → HR & Energy Estimator** | **6–8 weeks** (~120–180 meals) | Accurately timestamped `food_logs` (with repeated items) + `heart_rate_5m`, `energy_scores_5m`, `activity_15m` |
| **Vitamin & Supplement Intake Efficacy (N-of-1)** | **4–8 weeks** *(2–4 wk acute; 6–8+ wk cumulative)* | Scheduled intake logs (`daily_notes` tags or future `supplement_logs`) + target biometrics (`sleep_sessions`, `hrv_30m`, `heart_rate_5m`, `energy_scores_5m`, workouts) |
| **Multi-Sensor Sleep Inference & Calibration** | **12 weeks** (~90 labeled nights) | `daily_notes` ground-truth sleep times + `sleep_sessions`, `heart_rate_5m`, `activity_15m`, `hrv_30m`, `stress_30m` |

---

## 1. Multi-Sensor Sleep Analysis & Inference (~3-Month Horizon)

### Problem Statement
`HK13_XXXX` watch-detected sleep (`0x27` BigData / `sleep_sessions`) relies primarily on wrist stillness. As a result, lying quietly in bed awake (reading, scrolling, resting) is frequently misclassified as sleep onset, skewing total sleep duration and triggering premature Home Assistant `sleep_detected` automations.

### Dataset (Already Being Collected)
- **Ground-Truth Labels:** `daily_notes` (`actual_sleep_start`, `actual_sleep_end`, `actual_sleep_quality`, `nap_windows_json`) logged via Android `Notes` or Web `/notes` (`D-008`).
- **Multi-Sensor Features (in `watch_health.db`):**
  - `sleep_sessions` — raw watch sleep/nap intervals and stages.
  - `heart_rate_5m` — 5-minute HR trajectory (true sleep onset typically shows a sustained drop below personal evening/awake baseline and lower short-term variance; wake-up shows a sharp HR rise).
  - `activity_15m` — 15-minute step/movement buckets (filters out awake movement, bathroom trips, and getting out of bed).
  - `hrv_30m` & `stress_30m` — autonomic recovery signals (parasympathetic rise / stress drop during true sleep vs. quiet wakefulness).

### Planned Analysis & Deliverables (After ~90 Labeled Nights)
1. **Error & Bias Audit:** Quantify `HK13_XXXX` sleep onset/wake-up error distributions against `daily_notes` ground truth (e.g., mean early-onset bias, false-sleep rate, weekend vs. weekday patterns).
2. **Personalized Multi-Sensor Refiner (`core/analytics/`):** Evaluate a lightweight, interpretable rule set or ML model combining `sleep_sessions` + `heart_rate_5m` (vs. personal rolling baseline) + `activity_15m` (+ `hrv_30m`/`stress_30m`) using time-split cross-validation.
3. **Downstream Integration:**
   - **Analytics & Energy Score:** Optionally use refined sleep boundaries on nights without a manual `daily_notes` override (always keeping raw watch telemetry untouched).
   - **Home Assistant (`sync_server/`):** Improve `sleep_detected` reliability so night-mode automations do not fire while the user is still awake in bed.

---

## 2. Biweekly (Every 2 Weeks) Health, Diet & Training Review

### Goal
Run a structured check-in every **14 days** (on-demand or via recurring scheduled automation using `watch-health`) that turns raw logs into concrete, personalized changes for the next two weeks.

### Review Pillars

#### A. Body Composition & Goal Progress
- Compare 14-day rolling weight trend, BMI, and (once tracked) body circumference measurements against the active goal (`cut` / `maintain` / `bulk`).
- Compare average daily calorie intake against **Weekly Adaptive TDEE** to verify whether the current deficit/surplus matches real weight change.

#### B. Diet Log Audit (What to Remove or Change)
- Inspect actual 14-day `food_logs` and meal patterns to identify:
  - Recurring high-calorie, low-protein, or low-satiety items (snacks, drinks, sauces, late-night meals) to cut back on or remove.
  - Specific days or meal slots consistently pushing calories over budget or protein under target.
  - Practical swaps (favoring items already in the user's Food Library) and simple meal-timing/hydration tweaks.

#### C. Gym Workout & Plan Evaluation
- **Training Logs:** Review 14-day and 4–8 week workout adherence, per-muscle-group set volume, progressing vs. plateaued lifts, PRs, and cardio HR zone intensity.
- **Body Measurements & Visual/Goal Alignment:** Identify lagging muscle groups or physique imbalances relative to body measurement trends.
- **Recovery & Subjective Feel:** Factor in sleep quality, HRV, Energy Score, and user notes on how sessions felt (fatigue, soreness, joint discomfort, exercise enjoyment).
- **Actionable Plan Updates:** Recommend concrete changes (exercise swaps, volume/rep adjustments, deload timing, or split changes). Once approved by the user, apply updates directly to the active workout plan via the backend API / `watch-health`.

### Output Format (Next 2 Weeks Action Plan)
Keep each biweekly review concise and actionable:
1. **What's Working** (2–3 wins grounded in metrics).
2. **Diet Adjustments** (specific foods/habits to remove, reduce, or swap).
3. **Workout Adjustments** (specific lift, volume, or split changes + whether to update the active plan).
4. **Top 2–3 Focus Targets** for the next 14 days.

---

## 3. Cross-Domain Analyses

### A. Late-Meal & Diet Impact on Sleep / Overnight Recovery
- **Minimum Data:** **4 weeks** (~25–30 nights) of timestamped `food_logs` + overnight `heart_rate_5m`, `hrv_30m`, and `sleep_sessions` (plus `daily_notes` sleep quality).
- **Question Answered:** Does eating within 2–3 hours of bedtime—or heavy/high-carb dinners—keep sleeping HR elevated, suppress overnight HRV, or reduce subjective sleep quality?

### B. Best Gym Session Predictors
- **Minimum Data:** **6–8 weeks** (~18–24 logged workouts) of gym sessions + workout feel notes + prior 24–48h `food_logs`, `sleep_sessions`, and morning `hrv_30m`.
- **Question Answered:** What conditions consistently precede your strongest sessions (PRs, volume, good feel)—sleep duration threshold, pre-workout carbs/calories, hydration, or time of day?

### C. Fatigue Accumulation & Deload Timing
- **Minimum Data:** **6–8 weeks** of continuous gym workout volume + overnight `heart_rate_5m`, `hrv_30m`, `stress_30m`, and `energy_scores_5m`.
- **Question Answered:** How many hard training weeks can you push before Resting HR drifts up and HRV dips—and when is the optimal time to schedule a deload week?

### D. NEAT & Deficit Compensation Check
- **Minimum Data:** **4 weeks** of `activity_15m` (steps) + `food_logs` + gym workouts across both training and rest days.
- **Question Answered:** During a calorie deficit or after heavy gym sessions, do you subconsciously move fewer steps the rest of the day (quietly shrinking your net deficit)?

### E. Weekday vs. Weekend Drift ("Social Jetlag")
- **Minimum Data:** **4–6 weeks** (4–6 weekend cycles) of `sleep_sessions`/`daily_notes`, `food_logs`, `activity_15m`, and morning recovery metrics.
- **Question Answered:** Are weekend meals or shifted bedtimes undoing weekday calorie progress or causing Monday/Tuesday recovery dips?

### F. Early Illness / Stress-Spike Detection
- **Minimum Data:** **3–4 weeks** of consistent overnight watch wear (`heart_rate_5m`, `hrv_30m`, `stress_30m`, `spo2_hourly`) to establish a stable 30-day rolling baseline.
- **Question Answered:** Do 2+ consecutive nights of elevated sleeping HR (+3–5 bpm above baseline), suppressed HRV, elevated stress, or lower SpO2 warn of oncoming illness or overstress before symptoms appear?

### G. Post-Meal Heart Rate & Energy Response (Food Triggers & Impact Estimator)
- **Minimum Data:**
  - **3–4 weeks (~60–90 meals):** Identify which specific foods, meal sizes, and macro profiles cause HR elevation or faster Energy Score drain.
  - **6–8 weeks (~120–180 meals, including repeated foods):** Calibrate a personalized estimator that predicts the expected HR and Energy Score impact of a given food or meal.
- **Data-Quality & Timestamp Convention:**
  - **Real-time app logs (photo-backed, one-tap Food Library, and barcode scans):** Treat the capture/log timestamp as **meal start ($t_0$)** (food received / right before eating) with an assumed **~30-minute eating window ($t_0 \to t_0 + 30\text{ min}$)**. All three carry high timestamp confidence.
  - **Retroactive batch logs:** Exclude from strict 0–3h post-meal windows only when multiple distinct meal slots (e.g., `lunch` and `dinner`) share nearly identical timestamps logged hours later (still counted in daily/overnight analyses).
  - **Movement filter:** Exclude or flag post-meal windows with high `activity_15m` step counts or logged workouts so physical movement does not confound digestion HR.
- **Metrics Extracted per Meal (Aligned to Meal Start $t_0$):**
  - **Pre-Meal Baseline ($t_0 - 45\text{m}$ to $t_0 - 5\text{m}$):** Resting HR before eating.
  - **Eating + Digestion Window ($t_0$ to $t_0 + 3\text{h}$, with peak focus on $t_0 + 30\text{m}$ to $t_0 + 2.5\text{h}$):** Peak & Mean ΔHR (bpm) above pre-meal baseline, plus **recovery duration** (time until HR returns to baseline).
  - **Energy Score Drain Rate:** `energy_scores_5m` points/hour lost across $t_0 + 30\text{m}$ to $t_0 + 3\text{h}$ vs. typical resting drain.
  - **Autonomic Shift:** Post-meal `stress_30m` rise and `hrv_30m` suppression.
- **Questions Answered:**
  1. *Food-Trigger Ranking:* Which recurring foods, drinks, or meal types (e.g., sugary drinks, caffeine, alcohol, large high-fat/high-carb meals vs. balanced high-protein/high-fiber meals) cause sharp HR spikes, prolonged elevations, or afternoon Energy Score crashes?
  2. *Predictive Impact Estimation:* Given a food's nutrition profile (calories, carbs/sugar, fat, protein, fiber, caffeine/alcohol), time of day, and your personal history with that item, what is the estimated post-meal HR bump (e.g., `+X bpm` for `Y` hours) and Energy Score impact?
- **Estimation Approach (Two Stages):**
  - *Stage 1 — Macro/Timing Heuristic:* Score expected impact (`Low` / `Moderate` / `High`) from meal size, refined carb/sugar load, caffeine/alcohol, and proximity to bedtime.
  - *Stage 2 — Personalized Model (6–8+ weeks):* Lightweight interpretable regression (macros, kcal, meal time, pre-meal resting HR) blended with per-item historical averages for recurring foods in the Food Library, returning an expected ΔHR range and Energy Score drain tier (with confidence bounds).

### H. Continuous Glucose Monitoring (CGM) — Food Glycemic Response *(Future Sensor)*
- **Minimum Data:** **2–4 weeks** (1–2 CGM sensors, ~40–90 timestamped meals) of continuous blood glucose readings + real-time `food_logs` ($t_0$) + `activity_15m`, `heart_rate_5m`, `energy_scores_5m`, and `sleep_sessions`. *(Glucose spikes have much higher signal-to-noise than HR, so even a single 14-day sensor yields clear per-food insights.)*
- **Data Ingestion Prerequisite:** Add a `glucose_readings` table (`ts_utc`, `glucose_mg_dl`, `trend`, `source`) fed by Android Health Connect (`BloodGlucoseRecord`), CGM vendor/Nightscout sync, or CSV export.
- **Metrics Extracted per Meal (Aligned to Meal Start $t_0$):**
  - **Pre-Meal Baseline ($t_0 - 15\text{m}$ to $t_0$):** Starting glucose (mg/dL or mmol/L).
  - **Peak & Peak ΔGlucose ($t_0 \to t_0 + 2\text{h}$):** Highest reading and rise above baseline.
  - **Time to Peak & Clearance Duration:** Minutes to peak and time to return near baseline.
  - **2h / 3h Incremental Area Under the Curve (iAUC):** Total glycemic excursion.
  - **Reactive Dip ($t_0 + 2\text{h}$ to $t_0 + 4\text{h}$):** Whether glucose drops below baseline after a sharp spike (linked to post-meal fatigue / "food coma").
- **Questions Answered:**
  1. *Personal Food Glycemic Ranking:* Which specific foods, carb sources, drinks, or meal pairings cause sharp spikes vs. flat curves—even at similar carb counts?
  2. *Post-Meal Movement Blunting:* Using `activity_15m`, how much does a 10–20 min post-meal walk reduce peak ΔGlucose and iAUC compared to sitting?
  3. *Glucose ↔ HR & Energy Calibration:* How strongly do glucose spikes and reactive dips correlate with post-meal ΔHR (`heart_rate_5m`) and afternoon Energy Score drops (`energy_scores_5m`)? Once calibrated on 2–4 weeks of CGM, HR + Energy Score can serve as a lightweight proxy when not wearing a sensor.
  4. *Sleep & Stress Sensitivity:* Does a short/poor night (`sleep_sessions` / `daily_notes`) worsen the glycemic spike of the same meal the next day, and do late dinners keep overnight glucose elevated?

### I. Vitamin, Supplement & Functional Drink Intake Analysis (N-of-1 Efficacy)
- **Minimum Data:**
  - **Acute supplements / functional drinks** (e.g., glycine, magnesium, L-theanine, herbal/jasmine tea, electrolytes, pre-workout): **2–4 weeks** (≥14 ON days vs. ≥14 OFF baseline/washout days).
  - **Cumulative vitamins/supplements** (e.g., Vitamin D, glutathione, Omega-3, B-complex, zinc, creatine): **6–8+ weeks** (at least 2–4 weeks OFF baseline + 4–6 weeks consistent ON, changing **one item at a time** to avoid confounding).
- **Data Tracking Prerequisite:** Log scheduled intake (name, dose, time-of-day slot such as morning/pre-workout/bedtime, and taken vs. skipped adherence) via structured `daily_notes` tags or `food_logs` initially, or a future `supplement_schedules` / `supplement_logs` table in `watch_health.db`.
- **Metrics Evaluated (Matched to Claimed Benefit):**
  - *Sleep Continuity & Recovery:* `sleep_sessions` (onset, **nighttime awakening count**, **wake-after-sleep-onset / WASO minutes**, efficiency %, deep/REM), mid-sleep `heart_rate_5m` / `activity_15m` spikes, `daily_notes` (`actual_sleep_quality`), and overnight `hrv_30m`.
  - *Daytime Energy & Stress:* `energy_scores_5m` (wake peak, drain rate), `stress_30m`, and subjective energy notes.
  - *Training & Body:* Gym workout tonnage/PRs, recovery feel, and `body_weight_logs` (e.g., expected water-weight shift with creatine).
  - *Glycemic (if CGM active):* Post-meal ΔGlucose and iAUC.
- **Explicit Verdict Framework (Including "No Measurable Effect"):**
  - Compare ON vs. OFF windows while controlling for major confounders via standardized `daily_notes` tags (`alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`) and training vs. rest days, requiring shifts to exceed the personal rolling noise floor ($\sigma_{30}$).
  - Output one of three verdicts per supplement:
    1. **Measurable Positive Effect:** Consistent improvement in target metrics beyond normal day-to-day variance.
    2. **No Measurable Wearable Effect:** Metric delta stays within normal noise — explicitly flags whether the supplement shows no observable impact *(cross-referencing periodic `lab_results` when available, since micronutrients like Vitamin D, B12, or iron require blood labs rather than watch sensors to verify efficacy)*.
    3. **Negative / Timing Tradeoff:** Worsens a secondary metric (e.g., late-day stimulant or B-complex delaying sleep onset or elevating sleeping HR), suggesting a timing change or discontinuation.

### J. Personal Caffeine & Late-Fluid Cutoff Analysis
- **Minimum Data:** **4 weeks** (~25–30 nights) of timestamped drink/caffeine logs (`food_logs` / `water_logs`) + `sleep_sessions` (sleep onset, deep sleep, nighttime awakening count, WASO) + `daily_notes`.
- **Question Answered:** After what cutoff hour does caffeine measurably delay your sleep onset or reduce deep sleep/HRV—and does late-evening fluid intake drive nighttime awakenings?
