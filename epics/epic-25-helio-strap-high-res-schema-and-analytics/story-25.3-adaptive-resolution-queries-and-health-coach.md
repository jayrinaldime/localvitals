# Story 25.3: Adaptive 1-Min / 5-Min Queries &amp; `health-coach` Enrichment

**Status:** `[x]` Completed  
**Scope:** `core/`, `skills/health-coach/`

## Goal
Upgrade LocalVitals' query, merge, and coaching analytics layers to automatically serve high-resolution Helio Strap metrics (with seamless fallback to `HK13_XXXX` 5-min/15-min/30-min data) and expose skin temperature deviation, respiratory rate, PAI, BioCharge, and OSA readiness signals to `health-coach`.

## Implementation Tasks
1. **Adaptive Intraday &amp; Merge Queries (`core/src/core/queries/intraday.py`, `merge.py`):**
   - Add resolution-aware intraday series helpers returning 1-min HR (`avg`/`min`/`max`), 1-min stress, 1-min activity, 5-min SpO2, 1-min skin temperature, and overnight respiratory rate when present, falling back transparently to `heart_rate_5m`/`stress_30m`/`activity_15m`/`spo2_hourly` for `HK13_XXXX`-only dates.
   - Add an on-demand 1 Hz slice query (`query_hr_1s_window(user_id, start_ts, end_ts)`) unpacking `heart_rate_1s_blocks` for zoomed workout/intraday inspection.
2. **Skin Temp Baseline &amp; Readiness Analytics (`core/src/core/analytics/`):**
   - Compute rolling 14-day nocturnal/on-wrist skin temperature baseline and daily delta (`°C`)—feeding illness/recovery early-warning signals into `core/analytics/coach.py`.
3. **Health Report &amp; Skill (`core/src/core/queries/report.py`, `skills/health-coach/`):**
   - Include `skin_temp_delta_c`, `respiratory_rate`, `pai`, `biocharge`, `overnight_hrv_rmssd`/`sdnn`, and `osa_summary` in `build_health_report()`.
   - Update `skills/health-coach/references/health_reference.md` with interpretation guardrails for the new Helio Strap signals.

## Automated Unit Test &amp; Lint Criteria
- Unit tests verifying mixed-watch days (`HK13_XXXX` + Helio Strap), `HK13`-only fallback, 1 Hz block unpacking, and skin temp baseline delta math.
- `uv run pytest core/ web_dashboard/ && uv run ruff check core/ skills/ && uv run black --check core/ skills/ && uv run mypy core/`.

## Evidence &amp; Artifacts
- [`artifacts/story-25.1-25.3-verification.txt`](./artifacts/story-25.1-25.3-verification.txt) — Adaptive 1m/5m intraday query fallback, 1 Hz block unpacking, 14-day skin temp baseline/illness detection, and `build_health_report()` verification log.
