# Health Coach Hardware, Metrics & Readiness Reference

## 1. Hardware Capabilities & Limits
- **Supported Screenless Bands:**
  - **`HK13_V1.0` (QWatch Pro):** Continuous HR (`5m` slots), Timed Hourly SpO2 (`min/max`), Stress (`30m`), HRV (`30m`), 15-min Steps/Calories/Distance, Sleep & Nap stages (`Deep`, `Light`, `REM`, `Awake`, `Nap`), Battery %, Find Device vibration. *(No Skin Temp, Respiratory Rate, OSA, PAI, BioCharge, AFib, Auto-Workouts, or Alarms; One-Key Measurement excluded because SpO2/Fatigue are fabricated.)*
  - **Amazfit Helio Strap (`stuttgartw`):** High-res `1s`/`1m` Continuous HR & Live BLE HRS (`0x2A37`), `1m` Activity/Wear State, `5m` All-Day SpO2 + Overnight OSA/ODI, `1m` Stress, Overnight HRV (`RMSSD` + `SDNN`), `1m` Wrist Skin Temperature (`°C` + 14-day baseline delta), Overnight Respiratory Rate, Daily RHR / Max Exercise HR / PAI / BioCharge Readiness / PPG AFib indicators, Auto-Detected Workouts, Vibration Alarms, and Find Device vibration.
  - **Computed (All Wearables):** Energy Score (`BodyBattery`, 288 × `5m` buckets/day from Sleep, HR, HRV, Stress, Steps, Calories, SpO2).

---

## 2. Metric Definitions & Interpretation Thresholds

| Metric | Definition & Interpretation Guide |
| --- | --- |
| **Wear Coverage** | `100 × active_slots / expected_slots` (`288` for full past days). Days `< 50%` are tagged `is_complete = false` and excluded from multi-day averages/slopes by default. |
| **Energy Score** | `1–100` scale. Overnight sleep recharges toward morning wake peak; daytime activity/stress drains. Inspect `energy_top_drivers` for what drove changes. |
| **Resting HR (RHR)** | Lowest rolling 30-min mean during main sleep (fallback: 5th percentile of day if ≥24 samples). Lower trend vs. personal baseline = positive cardiovascular recovery; spike (`z ≥ +1.2`) signals strain, poor sleep, alcohol, or illness onset. |
| **Overnight HRV** | Mean RMSSD (ms) overlapping main sleep (fallback `00:00–07:00`). Higher vs. personal 30D baseline = stronger parasympathetic recovery; suppression (`z ≤ -1.2`) indicates autonomic load/fatigue. |
| **Sleep Efficiency** | `100 × (total_min - awake_min) / total_min`. `≥ 85%` is generally solid; `< 80%` suggests fragmented sleep. Optimal adult duration target defaults to `7–9h` (`7.5h` default). |
| **Stress (`Pressure`)** | Watch-native `1–100` buckets: **Relaxed** (`1–29`), **Normal** (`30–59`), **Medium** (`60–79`), **High** (`80–100`). |
| **SpO2** | Hourly `(min, max)`. Normal is `95–100%`. Dips `< 95%` warrant checking band fit; repeated `< 90%` warrants clinical follow-up. |
| **HR Zones** | Age-adjusted when `profile.age_years` is set (`max_hr ≈ 220 - age_years`; default `190`): Rest (`<50%`), Light (`50–60%`), Moderate (`60–70%`), Vigorous (`70–85%`), Peak (`≥85%`). |
| **Body Metrics & BMI** | Dated manual/BLE scale & tape logs per profile: canonical `weight_kg` (optional `body_fat_pct`), `height_cm`, and 12+6 circumference parts (`cm`). Adult WHO BMI categories: Underweight (`<18.5`), Normal (`18.5–24.9`), Overweight (`25.0–29.9`), Obese (`≥30.0`). Waist-to-Height Ratio (`WHtR < 0.50` healthy), Waist-to-Hip Ratio (`WHR`), U.S. Navy BF %, R−L limb symmetry, and Biggest Impact deltas contextualize recomposition alongside BIA. |
| **Diet & Adaptive TDEE** | Goal-aware calorie/macro targets (`fat_loss`, `lean_bulk`, `recomp`, `maintenance`, `performance`), fixed `0%` (or `50%`) workout eat-back, and Weekly Adaptive TDEE estimated from logged intake and weight change over 14–28 days (`7,700 kcal/kg`). Alcoholic drinks auto-tag `#alcohol` in daily notes. |
| **Workouts & Strength PRs** | App-started cardio streams 5s HR via `0x77`/`0x78` (Tanaka max HR `208 - 0.7 × age`). Strength tracks Epley 1RM (`w × (1 + r/30)`), `per_hand` `×2` tonnage, double-progression readiness (`ready_to_progress`), and weekly working sets by `muscle_group`/`target_muscle`. |
| **Recovery Strain** | Compound anomaly flag when `z_RHR ≥ +1.2` AND `z_HRV ≤ -1.2` vs. 30-day baseline. |
| **Skin Temp Baseline Delta** | Helio Strap wrist thermistor vs. rolling 14-day nocturnal baseline (`°C`). Absolute wrist temp (`~31–35 °C`) varies with ambient air — interpret **delta**, not absolute value. Sustained `+0.5 °C` or higher alongside elevated RHR or suppressed HRV is an early illness/strain warning (not a fever thermometer). |
| **Overnight Respiratory Rate** | Normal adult sleeping baseline is ~`12–20 breaths/min` and is very stable night-to-night. A `+2 breaths/min` jump above personal baseline alongside skin temp / RHR elevation supports illness/recovery caution. |
| **PAI & BioCharge** | **PAI** (Personal Activity Intelligence, rolling 7-day score; target `≥ 100` for cardiovascular benefit). **BioCharge** (`0–100`) is the strap's on-device readiness score; cross-check against LocalVitals Energy Score, HRV, and sleep quality. |
| **OSA / ODI & PPG AFib** | **OSA ODI** (Oxygen Desaturation Index, events/hour) and **PPG AFib** indicators are wellness screening signals only — never diagnose sleep apnea or arrhythmia; recommend clinical evaluation if repeatedly elevated (`ODI ≥ 5` or recurring AFib alerts). |

---

## 3. Data-Readiness Minimum Windows

| Analysis Module | Min. Duration | Required Data Streams |
| --- | --- | --- |
| `biweekly_review` | **14 days** | `food_logs` + `body_weight_logs` + workouts + sleep/HR |
| `early_illness_detection` | **21 days** | Overnight `heart_rate_5m`, `hrv_30m`, `stress_30m`, `spo2_hourly` |
| `post_meal_hr_energy` | **21 days** (~60 meals) | Timestamped `meal_entries` ($t_0$) + `heart_rate_5m`, `energy_scores_5m`, `activity_15m` |
| `late_meal_sleep_impact` | **28 days** (~25 nights) | Timestamped `meal_entries` + overnight HR/HRV + `sleep_sessions` / `daily_notes` |
| `caffeine_fluid_cutoff` | **28 days** (~25 nights) | Timestamped drink/caffeine logs + `water_logs` + `sleep_sessions` + `daily_notes` |
| `neat_compensation` | **28 days** | `activity_15m` steps + `meal_entries` + `workout_sessions` |
| `weekend_drift` | **28 days** (4+ weekends) | `sleep_sessions` / `daily_notes` + `meal_entries` + `activity_15m` |
| `gym_session_predictors` | **42 days** (~18 workouts) | `workout_sessions` + prior 24h `meal_entries`, `sleep_sessions`, morning HRV |
| `fatigue_deload_timing` | **42 days** | Weekly gym volume + overnight HR, HRV, stress, Energy Score |
| `multi_sensor_sleep_calibration` | **84 days** (~90 labeled nights) | `daily_notes` ground-truth sleep times + `sleep_sessions`, HR, steps, HRV/stress |

**Standardized `daily_notes` Confounder Tags:** `alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`.
