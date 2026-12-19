# LocalVitals Domain Ontology

A shared vocabulary and relationship map for **all LocalVitals domains**. Use this reference whenever a user uses plain-English phrases, asks *"what does X mean?"*, or mixes terms across domains (watch biometrics, trends, weight, smart scale BIA, body tape, diet, workouts, and notes).

> Companion doc: [health_reference.md](./health_reference.md) (hardware limits, numeric thresholds, and data-readiness windows).

---

## 1. Domain Overview & Cross-Domain Relationships

```mermaid
flowchart LR
  Profile["User Profile (Age, Sex, Height, Units)"]
  Watch["Watch Telemetry (HK13_XXXX)"]
  Trends["Trends & Recovery Engine"]
  Body["Weight & Height Logs"]
  Scale["Smart Scale BIA (Omron KRD-703T)"]
  Tape["Body Tape (Renpho R-Y002)"]
  Diet["Diet, Water & Nutrition Goals"]
  Workouts["Workouts, Volume & Live HR"]
  Notes["Daily Notes & Ground-Truth Sleep"]
  Coach["Health Coach & Interventions"]

  Profile --> Trends
  Profile --> Scale
  Profile --> Tape
  Profile --> Diet
  Profile --> Workouts

  Watch --> Trends
  Watch --> Workouts
  Notes -->|overrides sleep & tags confounders| Trends

  Scale -->|weight_kg + BIA| Body
  Body --> Diet
  Diet -->|intake + weight delta| Trends
  Workouts -->|tonnage, PRs, burn| Diet
  Workouts --> Trends

  Trends --> Coach
  Body --> Coach
  Tape --> Coach
  Diet --> Coach
  Workouts --> Coach
  Notes --> Coach
```

---

## 2. Trends, Biometrics & Recovery

**Primary lookup:** `health_report.py --range 7d|30d|90d|1y`, `watch_api.py analytics coach`, `watch_api.py analytics readiness`

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **Energy Score (`BodyBattery`)** | battery, stamina, body battery, readiness score, energy level | `1–100` host-computed 5-min score (288 slots/day) combining Sleep, HR, HRV, Stress, Steps, Calories, and SpO2. | Recharged by `Sleep`; drained by `Activity` & `Stress`. Drivers live in `energy_top_drivers`. |
| **Wear Coverage** | wear time, data completeness, coverage % | `100 × active_slots / expected_slots` (`288` for past full days). | `< 50%` marks `is_complete = false`; incomplete days are excluded from trends/slopes by default. |
| **Resting HR (RHR)** | resting pulse, lowest HR, sleeping HR | Lowest rolling 30-min mean HR during main sleep (fallback: 5th percentile of day if ≥24 samples). | Lower vs. baseline = better recovery; `z ≥ +1.2` signals strain, alcohol, poor sleep, or illness. |
| **Overnight HRV** | HRV, heart rate variability, RMSSD, recovery score | Mean RMSSD (ms) overlapping main sleep (fallback `00:00–07:00`). | Higher vs. 30D baseline = stronger parasympathetic recovery; `z ≤ -1.2` = autonomic fatigue. |
| **Stress (`Pressure`)** | stress score, tension, watch stress | Watch-native `1–100` (30-min buckets): `Relaxed` (`1–29`), `Normal` (`30–59`), `Medium` (`60–79`), `High` (`80–100`). | Distinct from psychological mood; reflects autonomic load. |
| **SpO2** | blood oxygen, oxygen saturation, O2 level | Hourly watch `(min, max)` percentage. Normal `95–100%`. | `< 95%` = check band fit; repeated `< 90%` = advise clinical follow-up. One-Key SpO2 is excluded (fabricated). |
| **Sleep Efficiency** | sleep quality %, fragmented sleep | `100 × (total_min - awake_min) / total_min`. `≥ 85%` solid; `< 80%` fragmented. | Uses `daily_notes` sleep window when logged, overriding watch-detected boundaries. |
| **Baseline Band (`μ ± σ`)** | normal range, my average, personal baseline | Rolling mean (`μ`) and standard deviation (`σ`) over the comparison window (requires ≥5 valid samples). | Used to compute `Z-score` and detect anomalies. |
| **Z-Score (`σ` / sigma)** | how far from normal, spike, dip, anomaly | `(value - μ) / σ`. Measures how unusual a reading is vs. personal baseline. | `≥ +1.2σ` RHR or `≤ -1.2σ` HRV triggers anomaly flags. |
| **SMA (Simple Moving Average)** | smoothed line, 7-day average, rolling trend | Unweighted average over the last `N` days (default `7`). | Reduces single-day noise (water weight, one bad night). |
| **OLS Slope (`slope_per_week`)** | rate of change, trend line, weekly pace | Linear regression slope scaled to change per 7 days. | Drives trend direction (`improving` / `stable` / `declining`) via metric polarity. |
| **Polarity** | good vs bad direction | Whether an increase is positive (e.g., `HRV`, `steps`, `sleep`) or negative (e.g., `RHR`, `stress`). | Determines whether a delta is labeled `improving` or `declining`. |
| **Recovery Strain** | overtraining warning, getting sick, strained | Compound anomaly: `z_RHR ≥ +1.2` **and** `z_HRV ≤ -1.2` on the same day. | 2+ consecutive nights raises illness/strain warning (`analytics coach --modules illness`). |
| **Social Jetlag / Weekend Drift** | sleeping in on weekends, schedule shift | Difference between weekday and weekend sleep midpoint/duration, activity, and eating timing. | Evaluated in `weekday_vs_weekend` and `weekend_drift`. |
| **NEAT Compensation** | moving less on a cut, unconscious drop | Change in non-exercise daily steps (`activity_15m`) relative to calorie intake or gym days. | Evaluated in `neat_compensation`. |
| **Data-Readiness Gating** | calibrating, enough data, why can't you tell | Per-module status: `ready`, `calibrating`, or `insufficient_data` based on minimum tracked days/events. | Prevents over-interpreting sparse data (see `analytics readiness`). |

---

## 3. Weight & Body Basics

**Primary lookup:** `watch_api.py body summary --range 30d`

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **`weight_kg`** | body weight, weigh-in, scale weight | Dated weight entry per profile (`manual` or `ble_scale` source). Displayed in user's preferred unit (`kg` / `lb`). | Drives `BMI`, `FFMI`, `FMI`, `fat_mass_kg`, `protein_per_kg`, `Adaptive TDEE`. |
| **Rolling Weight Trend** | true weight, smoothed weight, trend weight | Moving average smoothing daily water/sodium/glycogen swings. | Prefer over single-day weigh-ins for `fat_loss` / `lean_bulk` pacing. |
| **`height_cm`** | height, stature | Dated height entry per profile (independent unit display). | Required for `BMI`, `FFMI`, `FMI`, `WHtR`, and `Navy BF%`. |
| **BMI (Body Mass Index)** | body mass index, healthy weight index | `weight_kg / (height_m²)`. WHO categories: Underweight (`<18.5`), Normal (`18.5–24.9`), Overweight (`25.0–29.9`), Obese (`≥30.0`). | Does **not** distinguish muscle from fat—pair with `BF%`, `FFMI`, `FMI`, and `WHtR`. |

---

## 4. Smart Scale & Body Composition (BIA)

**Primary lookup:** `watch_api.py body summary --range 30d`, `watch_api.py scale list|settings|inspect`

Hardware metrics come from the Omron `KRD-703T` / `HBF-702T` (14 hardware values + 9 derived indices + 4-bit rating badges).

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **BIA (Bioelectrical Impedance)** | smart scale scan, body scan, impedance | Weak electrical current estimates tissue composition based on water/resistance. | Sensitive to hydration, food, workouts, and time of day—compare same-condition readings. |
| **Body Fat % (`body_fat_pct`)** | fat %, BF%, total body fat | Percentage of total body mass that is fat (subcutaneous + internal/visceral). | `fat_mass_kg = weight_kg × body_fat_pct / 100`. |
| **Fat-Free Mass (`ffm_kg`)** | lean mass, lean body mass, LBM | Total weight minus fat mass (`weight_kg - fat_mass_kg`), including muscle, bone, water, organs. | Basis for `FFMI`. |
| **FFMI (Fat-Free Mass Index)** | muscularity index, lean index | `fat_free_mass_kg / height_m²`. Measures how much lean/muscle mass you carry for your height. | Companion to `FMI`; separates muscle gain from fat gain better than `BMI`. |
| **FMI (Fat Mass Index)** | fat index, height-adjusted fat | `fat_mass_kg / height_m²`. Measures body fat adjusted for height, independent of muscle mass. | `BMI = FFMI + FMI`. |
| **Subcutaneous Fat %** | under-the-skin fat, pinchable fat | Fat stored directly beneath the skin. Reported whole-body and segmentally (`Arms`, `Trunk`, `Legs`). | Subset of total `Body Fat %`. |
| **Visceral Fat Level** | organ fat, belly fat inside, deep fat | Internal fat stored around abdominal organs (Omron scale level `1–30`; `1–9.5` typical normal range). | Higher health risk than subcutaneous fat; distinct from `Subcutaneous Fat %`. |
| **Non-Subcutaneous Fat (`other_fat`)** | internal fat, visceral + essential fat | Derived difference: `Body Fat % - Subcutaneous Fat %` (and `kg` equivalent). | Captures visceral/organ + essential/intramuscular fat not counted as subcutaneous. |
| **Skeletal Muscle %** | muscle %, lean muscle | Voluntary muscle attached to bones, moving the body. Reported whole-body and segmentally (`Arms`, `Trunk`, `Legs`). | `skeletal_muscle_mass_kg = weight_kg × skeletal_muscle_pct / 100`. |
| **Segmental Breakdown** | arms/trunk/legs muscle or fat, regional scan | Separate `%` and rating badges for `Arms`, `Trunk`, and `Legs` (both Skeletal Muscle and Subcutaneous Fat). | Helps spot upper vs. lower body balance over time. |
| **Muscle-to-Fat Ratio** | MFR, muscle/fat ratio, recomp ratio | `skeletal_muscle_mass_kg / fat_mass_kg`. | Higher = leaner/more muscular relative to fat mass. |
| **BMR (Scale `bmr_kcal`)** | resting burn, basal metabolic rate, coma calories | Calories burned at complete rest, estimated by the Omron scale from body composition. | Distinct from `Mifflin-St Jeor BMR` (formula-based) and `Adaptive TDEE` (real-world total burn). |
| **Body Age (`body_age_years`)** | metabolic age, fitness age | Scale's proprietary index comparing your composition/BMR against age norms. | Directional indicator only; not a clinical measure. |
| **Omron Rating Badge** | scale rating, low/normal/high badge | Device-reported 4-bit rating level (e.g., low, normal, high, very high) per metric/segment. | Stored alongside numeric values for consistent UI badges. |
| **Scale User Slot (1–4)** | slot mapping, scale profile | Hardware slot on the Omron scale mapped to a LocalVitals profile (`scale map-slot`). | Ensures weigh-ins route to the right person in multi-user households. |

---

## 5. Body Measurements (Smart Tape)

**Primary lookup:** `watch_api.py body measurements summary|list`

Captured manually or via zero-pairing Renpho `R-Y002` BLE tape (`12` standard + `6` extra/custom parts, stored in `cm`).

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **Circumference Parts** | tape measurements, body size, inches/cm | Girth readings across torso (`neck`, `shoulders`, `chest`, `waist`, `hips`) and limbs (`bicep`, `forearm`, `thigh`, `calf`, L/R). | Complements smart scale BIA when water fluctuates. |
| **WHtR (Waist-to-Height Ratio)** | waist ratio, belly-to-height ratio | `waist_cm / height_cm`. `< 0.50` is the general healthy benchmark. | Strong cardiometabolic risk indicator independent of muscularity. |
| **WHR (Waist-to-Hip Ratio)** | waist-hip ratio, hourglass/apple ratio | `waist_cm / hip_cm`. Reflects central vs. hip fat distribution. | Pair with `WHtR` and `waist` delta. |
| **U.S. Navy BF%** | tape body fat, Navy formula | Body fat % estimated purely from tape circumferences (`waist`, `neck`, `hips` for female) + `height_cm`. | Good cross-check against BIA `body_fat_pct`. |
| **R−L Limb Symmetry** | left/right balance, muscle imbalance, asymmetry | `Right_cm - Left_cm` for paired limbs (`bicep`, `forearm`, `thigh`, `calf`). | Tracks imbalances from unilateral/strength training. |
| **Biggest Impact Delta** | biggest change, top movers | Largest circumference changes across the selected date range. | Highlights where fat loss or hypertrophy is visually occurring. |
| **Measurement Preset** | tape routine, quick preset | Ordered subset of parts (e.g., Waist/Chest/Arms) for fast guided capture sessions. | Used by Android `TapeCaptureScreen` and `watchctl body tape`. |

---

## 6. Diet, Nutrition & Energy Balance

**Primary lookup:** `watch_api.py diet summary --days 7`, `diet goals`, `diet pending list`

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **Goal Mode (`goal_type`)** | cut, bulk, recomp, maintain, phase | Active nutrition target mode: `fat_loss`, `lean_bulk`, `recomp`, `maintenance`, `performance`. | Controls daily calorie delta and default `protein_per_kg` (`2.0` cut/recomp, `1.8` others). |
| **Mifflin-St Jeor BMR** | formula BMR, baseline metabolism | Resting calorie estimate from profile `weight_kg`, `height_cm`, `age`, and `sex`. | Used to compute initial `nutrition_goals` before Adaptive TDEE has enough data. |
| **Weekly Adaptive TDEE** | true maintenance, real TDEE, real burn | `avg_daily_kcal - ((weight_delta_kg × 7700) / days)`. Real-world daily maintenance calories inferred from intake + weight trend. | Needs 14–28 days of consistent `food_logs` + `body_weight_logs`. Preferred over formula TDEE once ready. |
| **`7,700 kcal/kg`** | calorie per kg, tissue constant | Energy-density constant used by Adaptive TDEE (~3,500 kcal/lb). | Explains why a `-500 kcal/day` deficit ≈ `-0.45 kg/week`. |
| **Workout Eat-Back** | exercise calories, eating back burned calories | Setting (`0%` fixed or `50%`) controlling how much workout burn is added to the daily calorie budget. | Avoids double-counting when TDEE already reflects training. |
| **Macros (P / C / F)** | protein, carbs, fat, macronutrients | Protein (`4 kcal/g`), Carbs (`4 kcal/g`), Fat (`9 kcal/g`). Tracked against daily gram targets. | `protein_on_track` checks daily protein adherence. |
| **Water Goal (`water_goal_ml`)** | hydration target, fluid goal | Default `35 ml/kg` (clamped `1500–4500 ml`). Logged via `water_logs`. | Also feeds `caffeine_fluid_cutoff` analytics. |
| **Food Library / Combos** | saved foods, frequent meals, usual meal | Reusable `food_items` and multi-item `meal_combos` for 1-tap logging. | Preferred when suggesting meal swaps in coaching reviews. |
| **Pending Meal Photos** | meal inbox, unprocessed photos, snap/scan | Multi-angle meal photos (`meal_group_uuid`, optional GPS) waiting to be resolved into `meal_entries`. | Resolved via `diet pending resolve` (or Barcode/OCR cascade on Android). |
| **`#alcohol` Auto-Tag** | drinks tag, alcohol confounder | Logging an alcoholic drink automatically adds `alcohol` to `daily_notes` tags. | Helps analytics separate alcohol-driven HR/HRV/sleep spikes from fatigue or illness. |

---

## 7. Workouts, Strength & Cardio

**Primary lookup:** `watch_api.py workouts summary --limit 14`, `workouts volume --weeks 8`, `workouts plans`, `workouts schedule`

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **Workout Plan / Split** | routine, program, PPL, upper/lower, schedule | Reusable template of days/exercises mapped to weekly schedule slots. | Requires user approval before modifying via `workouts save-plan` / `schedule`. |
| **Working Set** | real sets, hard sets, effective sets | Completed non-warmup set counted toward weekly muscle volume (`muscle_group` / `target_muscle`). | Primary hypertrophy dose metric in `workouts volume`. |
| **Volume / Tonnage (`volume_kg`)** | total weight lifted, load, session volume | `weight_kg × reps` per completed working set (`bodyweight` = `0 kg` external load). | See **`per_hand` ×2** below. |
| **`per_hand` Weight Basis** | dumbbell weight, each hand, per side | When `weight_basis == "per_hand"`, logged weight is doubled (`×2`) for effective tonnage. | Prevents under-counting dumbbell/single-side loads. |
| **Epley 1RM (`best_epley_1rm_kg`)** | estimated max, e1RM, 1-rep max, PR | `weight_kg × (1 + reps / 30)`. Estimates max single-rep strength from a multi-rep set. | Used to track strength PRs across varying rep ranges. |
| **Double Progression (`ready_to_progress`)** | time to add weight, ready to level up | Flag signaling the user hit the top of the target rep range cleanly across recent sets. | Indicates readiness to increase load next session. |
| **Plateau / Deload** | stuck lift, recovery week, fatigue | Stalled e1RM/reps or elevated fatigue across weeks (`analytics coach --modules fatigue`). | Leads to volume reduction, swap, or deload week. |
| **Cardio Live HR (`0x77`/`0x78`)** | workout HR, live heart rate, cardio session | Phone-started cardio streaming ~5s watch HR packets via `0x77` (control) / `0x78` (stream). | Distinct from passive 5-min HR (`0x15`). |
| **Tanaka Max HR** | workout max HR, cardio max HR | `208 - 0.7 × age`. Used in workout HR zone calculations. | Slightly more accurate than `220 - age` (used in general daily watch HR zones). |
| **HR Zones (1–5)** | Zone 2, cardio zone, vigorous/peak | `%` of max HR: Rest (`<50%`), Light (`50–60%`), Moderate (`60–70%`), Vigorous (`70–85%`), Peak (`≥85%`). | Used for cardio intensity breakdown. |

---

## 8. Daily Notes & Coach Memory

**Primary lookup:** `watch_api.py notes list --limit 14`, `watch_api.py interventions list`

| Canonical Term | User Aliases / Plain English | Meaning & Formula | Relationships & Notes |
| --- | --- | --- | --- |
| **Ground-Truth Sleep** | actual sleep, real bedtime/wake time, sleep override | `actual_sleep_start` / `actual_sleep_end` / `actual_sleep_quality` (1–5) logged in `daily_notes`. | **Overrides** watch-detected sleep boundaries across analytics and calibrates future sleep inference. |
| **Confounder Tags** | tags, why was today weird | Standardized tags: `alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`. | Lets longitudinal analytics control for noisy days. |
| **Coach Intervention** | experiment, plan change, 2-week test | Logged diet/workout/sleep/lifestyle change with a hypothesis, target metric, baseline, and eval window (default 14 days). | Closed-loop memory: evaluated as `evaluated_worked`, `evaluated_neutral`, or `evaluated_reverted`. |

---

## 9. Common Confusions (Quick Disambiguation)

- **`Body Fat %` vs. `Subcutaneous Fat %` vs. `Visceral Fat` vs. `Navy BF%`:**
  - `Body Fat %` = total fat (under-the-skin + internal).
  - `Subcutaneous Fat %` = only fat right under the skin (also by Arms/Trunk/Legs).
  - `Visceral Fat Level` = deep fat around organs (`1–30` scale, **not** a `%`).
  - `U.S. Navy BF%` = tape-circumference estimate (cross-check against BIA, not from the scale).
- **`BMI` vs. `FFMI` vs. `FMI`:**
  - `BMI = FFMI + FMI` (total weight per `m²`). `FFMI` isolates muscle/lean mass; `FMI` isolates fat mass.
- **`Omron BMR` vs. `Mifflin-St Jeor BMR` vs. `Weekly Adaptive TDEE`:**
  - `Omron BMR` = resting burn from BIA composition.
  - `Mifflin-St Jeor BMR` = resting burn from age/sex/height/weight formula.
  - `Weekly Adaptive TDEE` = **total daily maintenance burn** (resting + movement + exercise) inferred from real logged intake + weight trend.
- **`Daily Watch HR Zones` vs. `Workout HR Zones`:**
  - Daily watch uses `220 - age` (default `190`); workouts use Tanaka `208 - 0.7 × age`.
- **`Watch Sleep` vs. `Ground-Truth Sleep`:**
  - If `daily_notes` has `actual_sleep_start`/`end`, LocalVitals treats it as truth over watch sleep detection.
- **`Tonnage` (`per_hand ×2`) vs. `Working Sets`:**
  - `Working Sets` counts effort/sets per muscle group; `Tonnage` (`volume_kg`) sums `weight × reps` (doubled for `per_hand` exercises like dumbbells).
