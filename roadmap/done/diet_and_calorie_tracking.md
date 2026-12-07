# Feature: Diet & Calorie Counting Tracking

> **Status:** Completed (Epics 8–11, `AD-017`–`AD-019`)  
> **UI Design Doc:** [`docs/diet_and_calorie_tracking/ui_design.md`](../../docs/diet_and_calorie_tracking/ui_design.md)  
> **Implementation Epics:** [`android_app/epics/done/README.md`](../../android_app/epics/done/README.md) (Epics 8–11)  
> **Target Components:** `core/` (shared DB) + `android_app/` + `web_dashboard/` + `watch-health` skill  
> **Related Roadmap:** [`android_mobile_app.md`](./android_mobile_app.md) · [`gym_workout_tracking.md`](./gym_workout_tracking.md) · [`body_metrics_and_blood_pressure.md`](../body_metrics_and_blood_pressure.md) · [`blood_glucose_and_cgm.md`](../blood_glucose_and_cgm.md)

---

## Goal

Track **what was eaten throughout the day** (meals, calories, and optional macros) with **zero-friction logging** inside the unified local-first platform—supporting instant item scanning (barcodes, front-of-package / food photo recognition, and Nutrition Facts OCR) without pre-registering product IDs—so diet can be visualized alongside activity burn, gym workouts, weight trends, and blood glucose responses.

---

## Planned Capabilities

1. **Fast Repeat Selection, Combos & Manual Input (`android_app/` & `web_dashboard/`):**
   - **Pre-Existing Item Picker (1-Tap Re-Log):** Because most meals repeat over time, surface previously logged items from the personal `food_items` library immediately on the add-meal screen:
     - **Smart Suggestions:** Rank items by **recency**, **overall frequency**, and **weekly/time-of-day patterns** (e.g., items eaten ~7 days ago or around the current meal window like lunch/dinner) so weekly staples appear right at the top for 1-tap logging.
     - **Saved Meal Combos & Copy Yesterday:** Support 1-tap **"Copy Yesterday's Meal"** (e.g., repeat yesterday's breakfast/lunch) and reusable **saved meal combos/recipes** (grouping multiple `food_items` into a single 1-tap entry).
     - **Instant Search & Favorites:** Filter saved foods, custom meals/recipes, and previously scanned products offline by name/brand, with adjustable portion/serving multipliers (`0.5×`, `1×`, `2×`, grams/ml).
   - **Manual Input & Text Quick-Log:** Always allow direct manual entry—either creating a reusable item in `food_items` (name, serving size, calories, optional macros), logging a quick one-off calorie/meal entry, or typing a **plain-text meal description** (e.g., *"grilled salmon, 200g rice, miso soup"*) estimated via the configured AI fallback when dining out without taking a photo.
2. **Zero-Friction Item Scanning & Identification (`android_app/` & `web_dashboard/`):**
   - **Barcode Scanning (No Pre-Registration Needed):** Scan any commercial product's printed barcode (UPC / EAN / JAN) on-device using Android CameraX + ML Kit Barcode Scanning. Resolve unknown barcodes via a tiered local-first pipeline:
     1. **Local Personal Catalog (`food_items`):** Instant offline match for previously scanned or custom items.
     2. **Open Food Facts Lookup:** Query a self-hosted / local Open Food Facts subset (or opt-in live Open Food Facts API) by barcode to automatically retrieve product name, brand, serving size, calories, and macros—then cache locally in `food_items` for future offline 1-tap reuse.
   - **Visual / Photo Identification (Front-of-Bottle & Unlabelled Meals):** Snap a photo of the front of an item (e.g., a Coca-Cola bottle from a vending machine without scanning the barcode) or a plated meal:
     - **On-Device OCR + Product Matching:** Extract brand/product text and volume (e.g., `"Coca-Cola"`, `"500ml"`) with on-device ML Kit Text Recognition and match against the local/Open Food Facts catalog.
     - **Vision AI Fallback (Self-Hosted or Opt-In Cloud VLM):** Send the photo to a self-hosted Vision-Language Model (e.g., Ollama / llama.cpp on the home server) or opt-in cloud Vision API to identify the product or estimate meal calories/macros, presenting an editable confirmation card before saving.
   - **Nutrition Facts Label OCR (Multi-Language):** If a brand-new or regional product is missing from Open Food Facts, scan the back-of-pack Nutrition Facts table with on-device OCR—supporting both **English** and **Japanese (`栄養成分表示`: エネルギー / たんぱく質 / 脂質 / 炭水化物)** label layouts as well as **UPC / EAN / JAN-13** barcodes—to auto-fill kcal, protein, carbs, fat, and serving size into `food_items`.
3. **Daily Meal & Calorie Logging (`android_app/` & `web_dashboard/`):**
   - Log timestamped meals and snacks (`breakfast`, `lunch`, `dinner`, `snack`, `pre_workout`, `post_workout`) with food items, portion sizes/multipliers, and **calories (kcal)**.
   - Support optional macronutrients (**protein**, **carbs**, **fat**, **fiber**, **sugar**, **sodium**), **alcohol kcal** (optionally auto-tagging `alcohol` on that day's `daily_notes` to correlate intake with next-day sleep/RHR), and hydration/water intake.
   - Automatically save every newly scanned or manually created item into the local `food_items` library so it is immediately available for 1-tap repeat selection.
4. **Nutrition Goals, Adaptive TDEE & Cross-Metric Correlation (`web_dashboard/` & `android_app/`):**
   - **Goal-Aware Daily Calorie & Macro Budget (`nutrition_goals`):** Support any body/fitness goal via `goal_type` (`fat_loss` | `lean_bulk` | `recomp` | `maintenance` | `performance`), `target_rate_kg_per_week` (negative for cutting, zero for maintenance/recomp, positive for lean bulking), optional `target_body_fat_pct`, and daily `target_kcal` + `target_protein_g` (initialized from profile age/sex/height/weight via Mifflin-St Jeor). Default to a **fixed daily calorie budget** (with an optional `0%` / `50%` workout eat-back toggle) so noisy watch/treadmill burn does not skew the target.
   - **Weekly Adaptive TDEE:** Once 2+ weeks of meal logs and regular weigh-ins exist, compute true maintenance calories from actual weight trend vs. average intake so `watch-health` can adjust targets accurately for cuts (including low body-fat cuts), lean bulks (preventing excessive fat gain), or maintenance.
   - **Daily & Multi-Day Diet Charts + Unified "Daily Goal Summary" Card:** Total calories eaten per day, macro split (protein/carbs/fat), 7D/30D/90D trends, plus a compact cross-feature Today summary combining **Calories vs. Target**, **Protein vs. Target**, **Workout / Steps status**, and **7-day rolling weight trend**—with goal-aware alert polarity (e.g., over-eating flagged during `fat_loss`, under-eating flagged during `lean_bulk`).
   - **Calorie Balance View:** Compare daily calorie intake against watch-recorded activity calories (`0x43`/`0x48`), gym workouts, and body weight trend.
   - **24h Timeline Meal Markers:** Overlay meal timestamps and calorie/carb loads on the synchronized 24h timeline alongside **CGM / finger-prick blood glucose**, HR, and sleep to visualize post-meal responses.
5. **Home Server Sync & AI / Skill Insights:**
   - Sync meal logs and cached `food_items` captured on `android_app` to the shared SQLAlchemy database (`core/`) automatically via bidirectional sync when returning to home Wi-Fi (or remotely via backend API).
   - Expose diet & calorie summaries to the `watch-health` skill so AI can correlate nutrition with weight progression, gym performance, recovery, and blood glucose.

---

## Open Design Questions

- **Open Food Facts Hosting Mode:** Support both on-demand Open Food Facts REST API lookup (with local DB caching) and an optional self-hosted/offline regional Open Food Facts SQLite/Parquet index on the home server for zero-external-network lookups.
- **Vision AI Provider:** Allow configuring a local home-server VLM endpoint (e.g., Ollama) or an opt-in external Vision API for front-of-bottle / unlabelled meal photo recognition.
- **Schema Design (`core/`):** `food_items` (personal + cached scanned catalog keyed by optional `barcode`, `brand`, `serving_size`, `kcal`, macros, `source` = `manual` | `open_food_facts` | `ocr` | `vision_ai`), `meal_combos` / `meal_combo_items` (reusable multi-item meals), `nutrition_goals` (`goal_type`, `target_rate_kg_per_week`, optional `target_body_fat_pct`, daily `target_kcal`, `target_protein_g`, `workout_eatback_pct`, and adaptive TDEE state), and `meal_logs` / `meal_entries` (timestamped intake with `client_uuid` / `deleted_utc` for mobile bidirectional sync, quantity/serving multiplier, calories, macros, meal type, and notes).
