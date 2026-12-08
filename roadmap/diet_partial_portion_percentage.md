# Diet: Partial Portion / Percentage Logging (Shared & Leftover Meals)

> **Status:** Planned  
> **Target Surface:** `android_app` (`FoodPickerTabs.kt`, `FoodPickerViewModel.kt`, `DietTodayContent.kt`, `MealPhotoDialogs.kt`), `web_dashboard` (`DietPage.tsx`), `cli` (`watchctl diet`), and `watch-health` skill (`watch_api.py`)

---

## Problem

When sharing food with a friend or eating leftovers from a restaurant menu item (for example, eating only **10%**, **20%**, or **30%** of a friend's TGI Fridays dish), logging the meal accurately is currently awkward:

- The Android Food Picker and Meal Photo dialogs only offer fixed multiplier presets (`0.5×`, `1.0×`, `1.5×`, `2.0×`) and gram overrides.
- Manual / quick-add logging requires doing mental math on the menu's full calorie and macro numbers (e.g., calculating 30% of a 1,100 kcal dish by hand).
- Saved combos (`MealCombo`) always log at `1.0×` with no way to log a partial percentage of the whole meal.
- Fractional multipliers like `0.3` display less intuitively than `30%` when reviewing the day's meal log.

---

## Planned Solution

Reuse the existing `meal_entries.quantity_mult` column (`Float > 0` in `core/src/core/db/models.py` and Room `MealEntryEntity` — **zero breaking DB or sync schema changes required**) to support first-class **percentage-based portion logging** across all diet entry flows:

1. **Quick Percentage Presets & Custom `%` Control (Food Picker & Combos):**
   - Add a **Percent (`%`)** portion mode alongside serving multipliers (`×`) and grams in the Android Food Picker (`FoodPickerTabs.kt`) and Web `/diet` Food Library picker (`DietPage.tsx`).
   - Provide 1-tap quick chips for common shared/partial portions — **`10%`**, **`20%`**, **`30%`**, **`50%`**, **`75%`**, **`100%`** — plus a fine-grained slider or numeric `%` input (e.g., `5%–100%` in `5%` increments, or any custom `% > 0`).
   - Show a live preview of the scaled calories and macros (e.g., `30% · 330 kcal · P 18g · C 24g · F 17g`) before tapping **Log**.
   - Support applying an eaten percentage directly to **Saved Combos** (`logCombo(comboWithItems, multiplier = pct / 100.0)`) so a multi-item restaurant meal can be logged at `30%` in one tap.

2. **Full-Menu Entry with "Portion Eaten %" (Manual & Edit Flows):**
   - In manual / quick-add meal logging (Android & Web), allow entering the dish's **full menu nutrition** (e.g., *"Fridays Menu — 1,100 kcal"*) and setting **Portion Eaten = `30%`**, automatically storing `quantity_mult = 0.30` and scaled `kcal` / macros (`330 kcal`) without manual calculation.
   - When editing an already-logged meal entry (Android & Web), allow adjusting its `%` (scaling `kcal` and macros proportionally from the base 100% serving or current `quantity_mult`) in case you ate more or less than originally logged.

3. **Pending Meal Photo Portion Tagging (`PendingMealPhoto`):**
   - Allow optionally attaching an eaten percentage (e.g., `10%`, `20%`, `30%`, `50%`, `100%`) in the note/metadata when snapping a photo of a shared plate or restaurant dish, so when it is resolved later (manually or via `watch-health` AI), the partial percentage is preserved and applied automatically.

4. **Clear Percentage Formatting in Diet Lists:**
   - Display `quantity_mult < 1.0` cleanly as a percentage badge (e.g., **`30%`** instead of `0.3×`) on meal cards in both `android_app` and `web_dashboard`, while keeping `1.5×`, `2×`, etc. for multi-serving portions.

5. **CLI & `watch-health` Convenience Flag:**
   - Add an optional `--pct` / `--percent` flag (e.g., `--pct 30` → `quantity_mult = 0.30`) to `watchctl diet log` and `watch_api.py diet log` / `diet pending resolve` so conversational logging (*"I ate 30% of my friend's Fridays meal"*) maps cleanly to the same stored representation.
