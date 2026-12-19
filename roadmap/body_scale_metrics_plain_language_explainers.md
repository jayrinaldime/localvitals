# All-Domain Plain-Language Explainers & Simplification

**Status:** Planned  
**Scope:** `android_app` (`BodyScaleSheets.kt`, Today/Metric detail, Diet, Workout, Tape & Trends views), `web_dashboard` (`BodyScaleModals.tsx`, `/body`, `/diet`, `/workouts`, `/notes`, Trends tooltips), `skills/health-coach` (`references/ontology.md`)

---

## Problem Statement

Across LocalVitals—not just the **All Metrics** / **Scale Weigh-In** views, but also **Trends**, **Weight**, **Body Measurements (Tape)**, **Diet & Nutrition**, **Workouts**, and **Daily Notes**—the UI and analytics expose many technical terms, acronyms, and derived indices without inline plain-language context:

1. **Smart Scale & Body Composition (`FFMI`, `FMI`, fat overlap):** Users see `FFMI`, `FMI`, `Body Fat %`, `Subcutaneous Fat %`, `Visceral Fat Level`, `BMR`, `Body Age`, and segmental ratings without a quick explanation of how they differ (`Body Fat` = total; `Subcutaneous` = under the skin; `Visceral` = deep organ fat on a `1–30` level, not a `%`; `BMI = FFMI + FMI`).
2. **Trends & Recovery:** Terms like `Wear Coverage`, `Overnight HRV (RMSSD)`, `Z-score (σ)`, `Baseline Band (μ ± σ)`, `SMA`, `OLS Slope`, `Recovery Strain`, `Social Jetlag`, `NEAT Compensation`, and `Data-Readiness Gating` can read like stats jargon.
3. **Body Tape Measurements:** Ratios and estimates such as `WHtR`, `WHR`, `U.S. Navy BF%`, `R−L Limb Symmetry`, and `Biggest Impact Delta` benefit from one-line "why it matters" context.
4. **Diet & Nutrition:** `Weekly Adaptive TDEE` vs. `Mifflin-St Jeor BMR` vs. `Omron BMR`, `Workout Eat-Back`, `7,700 kcal/kg`, and macro targets need clear differentiation.
5. **Workouts & Strength:** `Epley 1RM`, `Working Set`, `Tonnage / Volume`, `per_hand ×2`, `Double Progression (ready_to_progress)`, `Tanaka Max HR` vs. `220 - age`, and `HR Zones (1–5)` are non-obvious to newer lifters.
6. **Notes & Coaching:** `Ground-Truth Sleep` override precedence, standardized confounder tags, and `Coach Interventions` should be clearly explained where users log them.

---

## Shared Terminology Source (Completed)

- The canonical **LocalVitals Domain Ontology** now lives in [`skills/health-coach/references/ontology.md`](../skills/health-coach/references/ontology.md), mapping plain-English aliases, formulas, cross-domain relationships, common confusions, and lookup commands across all domains for the `health-coach` AI skill.
- Future in-app UI explainers in `android_app` and `web_dashboard` should reuse this same vocabulary and copy so the apps and AI coach speak one consistent language.

---

## Proposed Future Enhancements

- **Inline Plain-Language Subtitles / Info Popovers (`?`) Across All Domains:**
  - Tap-to-open info modal or expandable helper text on technical metrics across `/body` (weight, smart scale BIA, tape), `/diet`, `/workouts`, `/notes`, and **Trends / Recovery** screens.
  - Reuse canonical definitions and "what's normal" context from [`skills/health-coach/references/ontology.md`](../skills/health-coach/references/ontology.md).
  - Example smart scale copy:
    - **FFMI (Fat-Free Mass Index):** Lean mass adjusted for height (`lean kg / m²`) — shows how much muscle/lean tissue you carry for your height.
    - **FMI (Fat Mass Index):** Fat mass adjusted for height (`fat kg / m²`) — isolates body fat independently of muscle mass (`BMI = FFMI + FMI`).
    - **Body Fat:** Total body fat percentage (under-the-skin + internal fat).
    - **Subcutaneous Fat:** Fat stored just under the skin (measured whole-body and by Arms / Trunk / Legs).
    - **Visceral Fat:** Deep fat stored around internal organs (scale level `1–30`, `1–9.5` normal).
- **Optional "Simple vs Detailed" or Progressive Disclosure:**
  - Keep top summaries clean and approachable while letting users tap any metric card across the app for its plain-English meaning, formula, healthy reference range, and how it differs from similar metrics.
- **Single-Source Glossary Sync (Optional):**
  - Consider generating or syncing lightweight in-app explainer strings from a shared JSON/Markdown glossary so Android, Web, and `health-coach` never drift apart.
