package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface DietDao {
    // ------------------------------------------------------------------
    // Food Items
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM food_items " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY is_favorite DESC, updated_utc DESC, name ASC"
    )
    fun observeFoodItems(userId: Long): Flow<List<FoodItemEntity>>

    @Query(
        "SELECT * FROM food_items " +
            "WHERE user_id = :userId AND barcode = :barcode AND deleted_utc IS NULL LIMIT 1"
    )
    suspend fun getFoodByBarcode(userId: Long, barcode: String): FoodItemEntity?

    @Query("SELECT * FROM food_items WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getFoodItemIncludingDeleted(userId: Long, clientUuid: String): FoodItemEntity?

    @Upsert
    suspend fun upsertFoodItem(item: FoodItemEntity)

    @Upsert
    suspend fun upsertFoodItems(items: List<FoodItemEntity>)

    @Query("SELECT * FROM food_items WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingFoodPush(userId: Long): List<FoodItemEntity>

    @Query(
        "UPDATE food_items SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markFoodItemsSynced(userId: Long, clientUuids: List<String>)

    // ------------------------------------------------------------------
    // Meal Combos & Items
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM meal_combos " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY updated_utc DESC, name ASC"
    )
    fun observeMealCombos(userId: Long): Flow<List<MealComboEntity>>

    @Query(
        "SELECT * FROM meal_combo_items " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY sort_order ASC"
    )
    fun observeAllComboItems(userId: Long): Flow<List<MealComboItemEntity>>

    @Query("SELECT * FROM meal_combos WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getMealComboIncludingDeleted(userId: Long, clientUuid: String): MealComboEntity?

    @Query("SELECT * FROM meal_combo_items WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getComboItemIncludingDeleted(userId: Long, clientUuid: String): MealComboItemEntity?

    @Upsert
    suspend fun upsertMealCombo(combo: MealComboEntity)

    @Upsert
    suspend fun upsertMealCombos(combos: List<MealComboEntity>)

    @Upsert
    suspend fun upsertComboItem(item: MealComboItemEntity)

    @Upsert
    suspend fun upsertComboItems(items: List<MealComboItemEntity>)

    @Query("SELECT * FROM meal_combos WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingComboPush(userId: Long): List<MealComboEntity>

    @Query(
        "UPDATE meal_combos SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markCombosSynced(userId: Long, clientUuids: List<String>)

    @Query("SELECT * FROM meal_combo_items WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingComboItemPush(userId: Long): List<MealComboItemEntity>

    @Query(
        "UPDATE meal_combo_items SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markComboItemsSynced(userId: Long, clientUuids: List<String>)

    // ------------------------------------------------------------------
    // Nutrition Goals
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM nutrition_goals " +
            "WHERE user_id = :userId AND is_active = 1 AND deleted_utc IS NULL " +
            "ORDER BY updated_utc DESC LIMIT 1"
    )
    fun observeActiveGoal(userId: Long): Flow<NutritionGoalEntity?>

    @Query(
        "SELECT * FROM nutrition_goals " +
            "WHERE user_id = :userId AND is_active = 1 AND deleted_utc IS NULL " +
            "ORDER BY updated_utc DESC LIMIT 1"
    )
    suspend fun getActiveGoal(userId: Long): NutritionGoalEntity?

    @Query("SELECT * FROM nutrition_goals WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getGoalIncludingDeleted(userId: Long, clientUuid: String): NutritionGoalEntity?

    @Query(
        "UPDATE nutrition_goals SET is_active = 0, updated_utc = :nowUtc, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND is_active = 1 AND deleted_utc IS NULL"
    )
    suspend fun deactivateActiveGoals(userId: Long, nowUtc: Long)

    @Upsert
    suspend fun upsertGoal(goal: NutritionGoalEntity)

    @Upsert
    suspend fun upsertGoals(goals: List<NutritionGoalEntity>)

    @Transaction
    suspend fun setActiveGoal(goal: NutritionGoalEntity) {
        deactivateActiveGoals(goal.userId, goal.updatedUtc)
        upsertGoal(goal)
    }

    @Query("SELECT * FROM nutrition_goals WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingGoalPush(userId: Long): List<NutritionGoalEntity>

    @Query(
        "UPDATE nutrition_goals SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markGoalsSynced(userId: Long, clientUuids: List<String>)

    // ------------------------------------------------------------------
    // Meal Entries
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM meal_entries " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL " +
            "ORDER BY logged_ts_utc ASC"
    )
    fun observeMealEntriesForDate(userId: Long, localDate: String): Flow<List<MealEntryEntity>>

    @Query(
        "SELECT * FROM meal_entries " +
            "WHERE user_id = :userId AND logged_ts_utc >= :sinceTsUtc AND deleted_utc IS NULL " +
            "ORDER BY logged_ts_utc DESC"
    )
    fun observeRecentMealEntries(userId: Long, sinceTsUtc: Long): Flow<List<MealEntryEntity>>

    @Query(
        "SELECT * FROM meal_entries " +
            "WHERE user_id = :userId AND local_date >= :fromDate AND local_date <= :toDate AND deleted_utc IS NULL " +
            "ORDER BY local_date ASC, logged_ts_utc ASC"
    )
    fun observeMealEntriesInRange(userId: Long, fromDate: String, toDate: String): Flow<List<MealEntryEntity>>

    @Query(
        "SELECT * FROM meal_entries " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL " +
            "ORDER BY logged_ts_utc ASC"
    )
    suspend fun getMealEntriesForDate(userId: Long, localDate: String): List<MealEntryEntity>

    @Query("SELECT * FROM meal_entries WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getMealEntryIncludingDeleted(userId: Long, clientUuid: String): MealEntryEntity?

    @Upsert
    suspend fun upsertMealEntry(entry: MealEntryEntity)

    @Upsert
    suspend fun upsertMealEntries(entries: List<MealEntryEntity>)

    @Query("SELECT * FROM meal_entries WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingMealPush(userId: Long): List<MealEntryEntity>

    @Query(
        "UPDATE meal_entries SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markMealEntriesSynced(userId: Long, clientUuids: List<String>)

    // ------------------------------------------------------------------
    // Water Logs
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM water_logs " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL " +
            "ORDER BY logged_ts_utc ASC"
    )
    fun observeWaterLogsForDate(userId: Long, localDate: String): Flow<List<WaterLogEntity>>

    @Query(
        "SELECT COALESCE(SUM(amount_ml), 0) FROM water_logs " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL"
    )
    fun observeWaterTotalForDate(userId: Long, localDate: String): Flow<Int>

    @Query("SELECT * FROM water_logs WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getWaterLogIncludingDeleted(userId: Long, clientUuid: String): WaterLogEntity?

    @Upsert
    suspend fun upsertWaterLog(log: WaterLogEntity)

    @Upsert
    suspend fun upsertWaterLogs(logs: List<WaterLogEntity>)

    @Query("SELECT * FROM water_logs WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingWaterPush(userId: Long): List<WaterLogEntity>

    @Query(
        "UPDATE water_logs SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markWaterLogsSynced(userId: Long, clientUuids: List<String>)

    // ------------------------------------------------------------------
    // Pending Meal Photos
    // ------------------------------------------------------------------

    @Query(
        "SELECT * FROM pending_meal_photos " +
            "WHERE user_id = :userId AND local_date = :localDate AND status = 'pending' AND deleted_utc IS NULL " +
            "ORDER BY captured_ts_utc ASC"
    )
    fun observePendingMealPhotosForDate(userId: Long, localDate: String): Flow<List<PendingMealPhotoEntity>>

    @Query(
        "SELECT * FROM pending_meal_photos " +
            "WHERE user_id = :userId AND local_date = :localDate AND status = 'logged' " +
            "AND meal_entry_client_uuid IS NOT NULL AND deleted_utc IS NULL " +
            "ORDER BY captured_ts_utc ASC"
    )
    fun observeLoggedMealPhotosForDate(userId: Long, localDate: String): Flow<List<PendingMealPhotoEntity>>

    @Query("SELECT * FROM pending_meal_photos WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getPendingMealPhotoIncludingDeleted(userId: Long, clientUuid: String): PendingMealPhotoEntity?

    @Upsert
    suspend fun upsertPendingMealPhoto(photo: PendingMealPhotoEntity)

    @Upsert
    suspend fun upsertPendingMealPhotos(photos: List<PendingMealPhotoEntity>)

    @Query("SELECT * FROM pending_meal_photos WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingMealPhotoPush(userId: Long): List<PendingMealPhotoEntity>

    @Query(
        "SELECT * FROM pending_meal_photos " +
            "WHERE user_id = :userId AND has_image = 1 AND image_synced = 0 AND deleted_utc IS NULL " +
            "ORDER BY captured_ts_utc ASC"
    )
    suspend fun getUnuploadedMealPhotos(userId: Long): List<PendingMealPhotoEntity>

    @Query(
        "SELECT * FROM pending_meal_photos " +
            "WHERE user_id = :userId AND has_image = 1 AND deleted_utc IS NULL " +
            "ORDER BY captured_ts_utc DESC"
    )
    suspend fun getMealPhotosWithImage(userId: Long): List<PendingMealPhotoEntity>

    @Query(
        "UPDATE pending_meal_photos SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markPendingMealPhotosSynced(userId: Long, clientUuids: List<String>)

    @Query(
        "UPDATE pending_meal_photos SET image_synced = 1 " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid"
    )
    suspend fun markPendingMealPhotoImageSynced(userId: Long, clientUuid: String)

    @Query(
        "UPDATE pending_meal_photos " +
            "SET meal_type = :mealType, updated_utc = :updatedUtc, sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND meal_group_uuid = :mealGroupUuid AND deleted_utc IS NULL"
    )
    suspend fun updatePendingGroupSlot(userId: Long, mealGroupUuid: String, mealType: String, updatedUtc: Long)

    @Query(
        "UPDATE pending_meal_photos " +
            "SET captured_ts_utc = :capturedTsUtc, local_date = :localDate, " +
            "updated_utc = :updatedUtc, sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND meal_group_uuid = :mealGroupUuid AND deleted_utc IS NULL"
    )
    suspend fun updatePendingGroupTime(
        userId: Long,
        mealGroupUuid: String,
        capturedTsUtc: Long,
        localDate: String,
        updatedUtc: Long
    )

    @Query(
        "UPDATE pending_meal_photos " +
            "SET deleted_utc = :deletedUtc, updated_utc = :deletedUtc, " +
            "has_image = 0, sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid"
    )
    suspend fun softDeletePendingMealPhoto(userId: Long, clientUuid: String, deletedUtc: Long)
}
