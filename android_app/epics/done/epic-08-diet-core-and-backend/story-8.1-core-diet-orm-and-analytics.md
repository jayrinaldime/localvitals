# Story 8.1: Core Diet ORM Schema, Goal Budgets & Adaptive TDEE (`core/`)

**Epic:** [Epic 8 — Diet Core Schema, Sync API & Android Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Add additive, user-owned SQLAlchemy 2.x ORM tables (`food_items`, `meal_combos`, `meal_combo_items`, `nutrition_goals`, `meal_entries`, `water_logs`) in `core/src/core/db/models.py` and implement goal-aware nutrition analytics in `core/src/core/queries/diet.py`.

## Tasks
- [x] Add ORM models in `core/src/core/db/models.py` (scoped by `user_id` with `ON DELETE CASCADE`, `client_uuid`, `created_utc`, `updated_utc`, `deleted_utc`):
  - `FoodItem` (`food_items`): `name`, `brand`, `barcode` (indexed, nullable), `serving_size_label`, `serving_grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`, `fiber_g`, `sugar_g`, `sodium_mg`, `alcohol_kcal`, `is_favorite`, `source` (`manual` | `open_food_facts` | `ocr` | `vision_ai`).
  - `MealCombo` (`meal_combos`) & `MealComboItem` (`meal_combo_items`): reusable multi-item meals referencing `food_items` with default `quantity_mult`.
  - `NutritionGoal` (`nutrition_goals`): `goal_type` (`fat_loss` | `lean_bulk` | `recomp` | `maintenance` | `performance`), `target_rate_kg_per_week`, `target_body_fat_pct`, `target_kcal`, `target_protein_g`, `target_carbs_g`, `target_fat_g`, `workout_eatback_pct` (`0` default or `50`), `water_goal_ml`.
  - `MealEntry` (`meal_entries`): `local_date`, `logged_ts_utc`, `meal_type` (`breakfast` | `lunch` | `dinner` | `snack` | `pre_workout` | `post_workout`), nullable `food_item_id`, snapshot `name`, `quantity_mult`, `serving_label`, `kcal`, `protein_g`, `carbs_g`, `fat_g`, `fiber_g`, `sugar_g`, `sodium_mg`, `alcohol_kcal`, `source`, `notes`.
  - `WaterLog` (`water_logs`): `local_date`, `logged_ts_utc`, `amount_ml`.
- [x] Auto-create tables in `ensure_schema_v2`, register in `EXPORTABLE_TABLES`, and extend `get_sync_version_token`.
- [x] Implement `core/src/core/queries/diet.py`:
  - Mifflin-St Jeor goal initializer (`goal_type`, `target_rate_kg_per_week`, `target_body_fat_pct`).
  - Weekly Adaptive TDEE from `>= 14` days of meal logs + `body_weight_logs` (returns `insufficient_data` when sparse).
  - Daily/range rollups (`1D`/`7D`/`30D`/`90D`), goal-aware alert polarity, **Daily Goal Summary**, smart item ranking (recency + frequency + ~7d meal-window), and 24h meal markers.
- [x] Write `pytest` unit tests for schema creation, cascade deletes, all 5 goal polarities, Adaptive TDEE, and smart ranking.

## Acceptance Criteria
- Existing `v2` databases upgrade cleanly on startup with zero data loss.
- All 5 goal modes produce deterministic budgets and alert polarities (`over_cut` in `fat_loss`, `under_bulk` in `lean_bulk`, band tolerance in `recomp`/`maintenance`).

## Evidence & Artifacts
- [`artifacts/story-8.1-core-diet-tests.log`](./artifacts/story-8.1-core-diet-tests.log) — `uv run pytest core/tests/ -v` (45 passed, including `core/tests/test_diet.py`).
