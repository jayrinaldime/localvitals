# Feature: Diet & Calorie Counting Tracking

> **Status:** Planned  
> **Target Components:** `core/` (shared DB) + `android_app/` + `web_dashboard/` + `watch-health` skill  
> **Related Roadmap:** [`android_mobile_app.md`](./done/android_mobile_app.md) · [`gym_workout_tracking.md`](./gym_workout_tracking.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md)

---

## Goal

Track **what was eaten throughout the day** (meals, calories, and optional macros) inside the unified local-first platform so diet can be visualized alongside activity burn, gym workouts, weight trends, and blood glucose responses.

---

## Planned Capabilities

1. **Daily Meal & Calorie Logging (`android_app/` & `web_dashboard/`):**
   - Log timestamped meals and snacks (`breakfast`, `lunch`, `dinner`, `snack`, `pre_workout`, `post_workout`) with food items, portion sizes, and **calories (kcal)**.
   - Support optional macronutrients (**protein**, **carbs**, **fat**, **fiber**) and hydration/water intake.
   - Maintain a local personal food library / frequent-meals list for fast repeat logging with zero cloud dependency.
2. **Diet Visualization & Cross-Metric Correlation (`web_dashboard/` & `android_app/`):**
   - **Daily & Multi-Day Diet Charts:** Total calories eaten per day, macro split (protein/carbs/fat), and calorie targets/trends over 7D/30D/90D.
   - **Calorie Balance View:** Compare daily calorie intake against watch-recorded activity calories (`0x43`/`0x48`), gym workouts, and body weight trend.
   - **24h Timeline Meal Markers:** Overlay meal timestamps and calorie/carb loads on the synchronized 24h timeline alongside **CGM / finger-prick blood glucose**, HR, and sleep to visualize post-meal responses.
3. **Home Server Sync & AI / Skill Insights:**
   - Sync meal logs captured on `android_app` to the shared SQLAlchemy database (`core/`) automatically when returning to home Wi-Fi (or remotely via backend API).
   - Expose diet & calorie summaries to the `watch-health` skill so AI can correlate nutrition with weight progression, gym performance, recovery, and blood glucose.

---

## Open Design Questions

- **Food Entry UX:** Manual entry + reusable custom meals/recipes vs. optional offline food database / barcode lookup (e.g., local Open Food Facts subset) or AI-assisted meal parsing from plain-text descriptions/photos.
- **Schema Design (`core/`):** `food_items` (personal catalog) + `meal_logs` / `meal_entries` (timestamped intake with calories, macros, meal type, and notes).
