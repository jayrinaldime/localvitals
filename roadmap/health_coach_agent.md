# Feature: Health Coach Agent (`watch-health` → `health-coach`)

> **Status:** Planned  
> **Target Component:** `skills/health-coach/` (evolved/renamed from `skills/watch-health/`) · `core/src/core/analytics/` · `web_dashboard/` API  
> **Related Specs:** [`future_health_analysis.md`](./future_health_analysis.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md)

---

## Overview

As LocalVitals expands beyond smartwatch telemetry into diet tracking, gym training, body measurements, future CGM blood glucose, and supplement/drink trials, the `watch-health` skill name no longer reflects its full scope.

This roadmap evolves and renames `watch-health` into **`health-coach`** — a **Personal Health Coach Agent** that turns longitudinal data from `watch_health.db` into grounded cause-and-effect insights, structured biweekly coaching, and closed-loop updates to your diet and gym plans.

---

## Architecture: Deterministic Analytics + Agentic Coach

Keep math deterministic and coaching conversational:

1. **Deterministic Analytics Engine (`core/src/core/analytics/` + backend API):**
   - Computes all statistics, time-window alignments (e.g., $t_0$ post-meal HR/Energy/CGM windows, ON vs. OFF supplement effect sizes, 30-day rolling baselines, fatigue/deload indices, sleep error audits).
   - Returns an explicit **Data Readiness status** per analysis module (`ready`, `calibrating (X/Y days)`, `insufficient_data`) so the coach never over-interprets sparse data.
2. **Health Coach Agent (`skills/health-coach/`):**
   - Consumes structured analytics + recent logs via backend scripts.
   - Translates numbers into personalized **cause-and-effect coaching**, asks for subjective context (how workouts/meals/sleep felt), and proposes concrete adjustments.
   - **Closed-Loop Action:** Once the user approves, applies updates directly via the backend API (updating active nutrition goals, saving/adjusting gym workout plans & weekly schedules, or logging notes/experiments).
   - *(Device control commands like sync, vibrate/find, and sensor config remain available in the backend CLI so hardware management still works cleanly without cluttering coaching workflows.)*

---

## Core Coaching Modes

### 1. Daily Readiness & Early-Warning Check-In
- Evaluates overnight recovery (sleep, RHR, HRV, Energy Score) against personal 30-day baselines.
- Flags early illness or overstress spikes (2+ consecutive nights of elevated sleeping HR + suppressed HRV) and recommends adjusting today's training load or bedtime.

### 2. Cause-and-Effect Coach
- Connects daily actions to measurable physiological outcomes using personal data (see [`future_health_analysis.md`](./future_health_analysis.md)):
  - **Food → HR, Energy & Future CGM:** Explains which specific meals, macros, or late eating times drive post-meal HR elevation, Energy Score crashes, glucose spikes, or poorer overnight recovery—and estimates expected impact for recurring foods.
  - **Training ↔ Recovery:** Explains what precedes your best gym sessions, when fatigue is accumulating toward a deload, and whether calorie deficits are quietly suppressing daily steps (NEAT).
  - **Habits & Timing:** Highlights weekday vs. weekend drift ("social jetlag") and its carryover into early-week recovery.

### 3. Biweekly Diet & Gym Coaching Loop (Every 14 Days)
- Runs on-demand or via a recurring schedule:
  1. **Goal & Body Check:** Rolling weight/body measurement trend vs. active goal and Weekly Adaptive TDEE.
  2. **Diet Audit:** Specific foods/drinks/meal slots to remove, reduce, or swap (favoring items already in your Food Library).
  3. **Gym Plan Audit:** Exercise progression, plateaus, per-muscle volume, body-measurement alignment, and subjective workout feel → concrete exercise/volume/split/deload updates.
  4. **Apply Approved Changes:** Updates active nutrition targets or gym workout plans directly once confirmed.

### 4. N-of-1 Experiment Coach (Vitamins, Supplements & Functional Drinks)
- Helps design clean **ON vs. OFF** trials (changing one supplement/drink at a time—e.g., glycine, magnesium, glutathione, jasmine/herbal tea).
- Tracks adherence and evaluates target metrics (such as nighttime awakenings / WASO, sleep efficiency, HRV, Energy Score, or gym output).
- Delivers an honest verdict: **Measurable Positive Effect**, **No Measurable Wearable Effect** *(distinguishing "no effect" from micronutrients that need blood labs)*, or **Negative / Timing Tradeoff**.

---

## Privacy & Repository Split (Karpathy-Style LLM Wiki Memory)

To keep the public LocalVitals repository 100% free of personal health data while giving the coach rich, version-controlled long-term memory, split the system across **two repositories**:

1. **Public Repo (`LocalVitals` — this repo):**
   - Owns the data platform, `watch_health.db` schema, deterministic analytics engine (`core/src/core/analytics/`), backend APIs, and the generic `health-coach` skill/CLI client.
2. **Private Repo (Personal `health-coach` Workspace — future separate repo):**
   - Holds your personal **LLM-maintained Markdown Wiki / Memory** (inspired by Andrej Karpathy's LLM Wiki pattern), version-controlled in Git so every coaching decision and health shift has a clean diff history:
     - `index.md` — master catalog of active goals, experiments, and learned personal insights.
     - `log.md` — chronological append-only log of biweekly reviews, plan changes, and outcome checks.
     - `goals.md` & `profile.md` — current targets, baselines, constraints/injuries, and food/training preferences.
     - `triggers/` — learned food → HR / Energy / CGM responses and caffeine/fluid cutoffs.
     - `training/` — split rationale, deload cadence, and exercise progression notes.
     - `experiments/` — one page per N-of-1 vitamin/supplement/drink trial (ON/OFF windows, metrics, keep/drop verdict).
     - `labs/` — structured summaries of periodic blood work (with optional raw PDFs kept locally).
   - **Workflow:** On each biweekly review or check-in, the coach queries the LocalVitals API as the raw telemetry source of truth, updates the relevant Markdown memory pages in the private repo, evaluates past interventions, and commits the updated memory.
3. **Public Starter Template (`skills/health-coach/assets/workspace-template/` or GitHub Template Repo):**
   - Provide a clean, zero-personal-data starter template containing the folder skeleton (`index.md`, `log.md`, `goals.md`, `profile.md`, `triggers/`, `training/`, `experiments/`, `labs/`), `AGENTS.md` coaching/wiki maintenance rules, `.gitignore`, and `.env.template` (for LocalVitals API URL/token).
   - Anyone can clone it or click **"Use this template"** to spin up their own **private** Health Coach repo in minutes.
4. **Model-Agnostic & Local-LLM Ready:**
   - Because `health-coach` is built on standard Markdown instructions (`SKILL.md`), plain CLI scripts, and plain Markdown memory files—with all heavy math handled deterministically by the backend—users can run it with **any LLM** (Gemini, Claude, OpenAI) or **100% local/offline models** (e.g., Ollama, LM Studio, `llama.cpp`) so personal health data never leaves their own machine.

---

## Guardrails & Coaching Principles

- **Data-Readiness Gating:** Never claim personal correlations before minimum data windows are met; explicitly report calibration progress.
- **Approval Before Mutation:** Always propose diet-goal or workout-plan edits clearly and wait for user confirmation before writing changes.
- **Hardware & Medical Honesty:** Only reason over real tracked sensors/logs; provide lifestyle and training coaching, not medical diagnoses, and advise consulting a clinician for persistent anomalies.
- **Privacy:** All coaching memory, reports, and personal data stay strictly local (never committed to the public repository).

---

## Supporting Capabilities

1. **Coach Memory / Intervention Log (`coach_interventions` table):**
   - Records every user-approved coaching change (date, change made, hypothesis, target metric, evaluation window) so the coach automatically evaluates 2–4 weeks later whether its previous recommendation actually worked.
2. **Periodic Blood Lab Results (`lab_results` table):**
   - Stores dated blood test markers (Vitamin D, B12, iron/ferritin, HbA1c, fasting glucose, lipids, etc.) to close the wearable blind spot for micronutrient/vitamin efficacy and long-term metabolic health.
3. **Standardized Confounder Tags (`daily_notes`):**
   - A small set of consistent 1-tap tags (`alcohol`, `late_caffeine`, `sick`, `travel`, `high_work_stress`, `sore`) so longitudinal analyses and N-of-1 trials can automatically control for or exclude noisy days.
4. **Event-Driven Check-Ins (Beyond the Biweekly Cadence):**
   - Trigger lightweight proactive check-ins only when a concrete threshold fires: 2+ nights of illness/overstress baseline drift, an N-of-1 supplement trial reaching its evaluation milestone, or a 2-week weight/calorie trend drifting off-goal.

---

## Phased Rollout

1. **Phase 1 — Rename, Template & Biweekly Coaching Workflow:** Rename `skills/watch-health/` → `skills/health-coach/` (keeping CLI compatibility), publish the public starter workspace template for private cloning, formalize the structured 14-day diet + gym coaching loop, standardize confounder tags in `daily_notes`, and add a `readiness` check to `health_report.py`.
2. **Phase 2 — Cause-and-Effect Analytics & Coach Memory:** Wire backend analytics endpoints from [`future_health_analysis.md`](./future_health_analysis.md) (post-meal HR/Energy response, late-meal sleep impact, caffeine/fluid cutoff, NEAT drift, fatigue/deload, multi-sensor sleep calibration) plus `coach_interventions` tracking and event-driven check-in triggers.
3. **Phase 3 — N-of-1 Experiments, Lab Markers & CGM Coaching:** Add structured supplement/drink trial tracking (`supplement_schedules` / `supplement_logs`), `lab_results` storage, and CGM glycemic response coaching (`glucose_readings`).
