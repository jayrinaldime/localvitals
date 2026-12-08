package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "food_items",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "name"]),
        Index(value = ["user_id", "barcode"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class FoodItemEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "brand")
    val brand: String = "",
    @ColumnInfo(name = "barcode")
    val barcode: String? = null,
    @ColumnInfo(name = "serving_size_label")
    val servingSizeLabel: String = "1 serving",
    @ColumnInfo(name = "serving_grams")
    val servingGrams: Double? = null,
    @ColumnInfo(name = "kcal")
    val kcal: Double,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double? = null,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double? = null,
    @ColumnInfo(name = "fat_g")
    val fatG: Double? = null,
    @ColumnInfo(name = "fiber_g")
    val fiberG: Double? = null,
    @ColumnInfo(name = "sugar_g")
    val sugarG: Double? = null,
    @ColumnInfo(name = "sodium_mg")
    val sodiumMg: Double? = null,
    @ColumnInfo(name = "alcohol_kcal")
    val alcoholKcal: Double? = null,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,
    @ColumnInfo(name = "source")
    val source: String = "manual",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "meal_combos",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class MealComboEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "default_meal_type")
    val defaultMealType: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "meal_combo_items",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "combo_client_uuid"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class MealComboItemEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "combo_client_uuid")
    val comboClientUuid: String,
    @ColumnInfo(name = "food_client_uuid")
    val foodClientUuid: String,
    @ColumnInfo(name = "quantity_mult")
    val quantityMult: Double = 1.0,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "nutrition_goals",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "is_active", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class NutritionGoalEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "goal_type")
    val goalType: String = "maintenance",
    @ColumnInfo(name = "target_rate_kg_per_week")
    val targetRateKgPerWeek: Double = 0.0,
    @ColumnInfo(name = "target_body_fat_pct")
    val targetBodyFatPct: Double? = null,
    @ColumnInfo(name = "target_kcal")
    val targetKcal: Double,
    @ColumnInfo(name = "target_protein_g")
    val targetProteinG: Double,
    @ColumnInfo(name = "target_carbs_g")
    val targetCarbsG: Double? = null,
    @ColumnInfo(name = "target_fat_g")
    val targetFatG: Double? = null,
    @ColumnInfo(name = "workout_eatback_pct")
    val workoutEatbackPct: Int = 0,
    @ColumnInfo(name = "water_goal_ml")
    val waterGoalMl: Int = 2000,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "meal_entries",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "logged_ts_utc"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class MealEntryEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "logged_ts_utc")
    val loggedTsUtc: Long,
    @ColumnInfo(name = "meal_type")
    val mealType: String = "snack",
    @ColumnInfo(name = "food_client_uuid")
    val foodClientUuid: String? = null,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "quantity_mult")
    val quantityMult: Double = 1.0,
    @ColumnInfo(name = "serving_label")
    val servingLabel: String = "1 serving",
    @ColumnInfo(name = "kcal")
    val kcal: Double,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double? = null,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double? = null,
    @ColumnInfo(name = "fat_g")
    val fatG: Double? = null,
    @ColumnInfo(name = "fiber_g")
    val fiberG: Double? = null,
    @ColumnInfo(name = "sugar_g")
    val sugarG: Double? = null,
    @ColumnInfo(name = "sodium_mg")
    val sodiumMg: Double? = null,
    @ColumnInfo(name = "alcohol_kcal")
    val alcoholKcal: Double? = null,
    @ColumnInfo(name = "source")
    val source: String = "manual",
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "water_logs",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "logged_ts_utc"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WaterLogEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "logged_ts_utc")
    val loggedTsUtc: Long,
    @ColumnInfo(name = "amount_ml")
    val amountMl: Int,
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "pending_meal_photos",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "status", "captured_ts_utc"]),
        Index(value = ["user_id", "local_date", "captured_ts_utc"]),
        Index(value = ["user_id", "meal_group_uuid"]),
        Index(value = ["user_id", "meal_entry_client_uuid"]),
        Index(value = ["sync_state"])
    ]
)
data class PendingMealPhotoEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "meal_group_uuid")
    val mealGroupUuid: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "captured_ts_utc")
    val capturedTsUtc: Long,
    @ColumnInfo(name = "meal_type")
    val mealType: String = "snack",
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "location_label")
    val locationLabel: String? = null,
    @ColumnInfo(name = "latitude")
    val latitude: Double? = null,
    @ColumnInfo(name = "longitude")
    val longitude: Double? = null,
    @ColumnInfo(name = "status")
    val status: String = "pending",
    @ColumnInfo(name = "meal_entry_client_uuid")
    val mealEntryClientUuid: String? = null,
    @ColumnInfo(name = "has_image")
    val hasImage: Boolean = false,
    @ColumnInfo(name = "image_synced")
    val imageSynced: Boolean = false,
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)
