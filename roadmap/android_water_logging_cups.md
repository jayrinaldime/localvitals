# Android: Cup-Based Water Logging

> **Status:** Planned  
> **Target Surface:** `android_app` (`DietTodayContent.kt`, `DietTodayViewModel.kt`, `strings.xml`)

---

## Problem

In the Android Diet tab, `HydrationBarCard` currently displays water progress in liters (`0.00 / 3.85 L`) with a single `+250ml` button (`diet_water_add_250ml`). Thinking in milliliters is unintuitive during daily use compared to counting cups/glasses ("1 cup, 2 cups, 3 cups").

---

## Planned Solution

Keep `water_logs.amount_ml` and `nutrition_goals.water_goal_ml` as the canonical storage/sync units (zero backend or Room schema changes), and make the Android UI cup-first:

1. **Cup-First Display:**
   - Show daily hydration progress in cups alongside or instead of liters (e.g., `4 / 15 cups · 1.00 / 3.85 L`), using `1 cup = 250 ml` by default.
2. **Quick-Log Cup Actions:**
   - Replace `+250ml` with **`+1 cup`** (and optionally `+2 cups` / `+3 cups` or a quick cup-count picker) so users can log multiple cups in one tap.
   - Each tap records `cups * cup_size_ml` into `water_logs`.
3. **Optional Cup Size Setting:**
   - Default to `250 ml` (standard metric cup / average drinking glass), with an optional preference in Diet Goal / Settings for `240 ml` (US cup), `250 ml` (default), `300 ml` (tall glass), or `500 ml` (bottle).
4. **NFC Tag Quick-Log (Tap-to-Log Cup/Bottle):**
   - Stick an NFC tag on the bottom of a cup or water bottle (e.g. NTAG213/NTAG215) and pair it in the app with a custom volume (e.g., `250 ml` for a cup or `500 ml` for a bottle).
   - Tapping the phone to the tag when finishing a drink launches a lightweight deep-link / NFC intent (`NDEF_DISCOVERED`) that immediately logs the configured volume into `water_logs` and shows a quick confirmation toast/haptic without needing to navigate to the Diet tab.
5. **Usual Drinks & Beverage Presets (Water, Unsweetened Tea, Coffee, Soda):**
   - Extend quick-log presets (and optional NFC tag bindings) beyond plain water to saved **"Usual Drinks"** from the Food Library—such as **unsweetened Japanese teas** (e.g., Jasmine tea, 0 kcal, optionally counting toward daily hydration), **Starbucks** go-to orders, and **sodas**.
   - Unsweetened 0-kcal beverages (water, jasmine tea, green tea, black coffee) can optionally increment `water_logs` as well as appear in diet markers, while caloric drinks (Starbucks lattes/frappuccinos, regular soda) log their `kcal`/macros into `meal_entries` in one tap.
