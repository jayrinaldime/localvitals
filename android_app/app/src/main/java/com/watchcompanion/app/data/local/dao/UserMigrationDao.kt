package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * Atomically remaps an offline-created sentinel profile (`userId = -1L`) to a server-assigned
 * positive user ID across every user-owned Room table when the user links to a server.
 */
@Suppress("TooManyFunctions")
@Dao
interface UserMigrationDao {
    @Query("UPDATE users SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapUsers(fromUserId: Long, toUserId: Long)

    @Query("DELETE FROM users WHERE user_id = :userId")
    suspend fun deleteUser(userId: Long)

    @Query("UPDATE device_assignments SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapDeviceAssignments(fromUserId: Long, toUserId: Long)

    @Query("UPDATE sync_cursors SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapSyncCursors(fromUserId: Long, toUserId: Long)

    @Query("UPDATE daily_notes SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapDailyNotes(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_weight_logs SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyWeights(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_height_logs SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyHeights(fromUserId: Long, toUserId: Long)

    @Query("UPDATE heart_rate_5m SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapHeartRate5m(fromUserId: Long, toUserId: Long)

    @Query("UPDATE activity_15m SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapActivity15m(fromUserId: Long, toUserId: Long)

    @Query("UPDATE daily_activity_summary SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapDailyActivitySummary(fromUserId: Long, toUserId: Long)

    @Query("UPDATE spo2_hourly SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapSpo2Hourly(fromUserId: Long, toUserId: Long)

    @Query("UPDATE stress_30m SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapStress30m(fromUserId: Long, toUserId: Long)

    @Query("UPDATE hrv_30m SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapHrv30m(fromUserId: Long, toUserId: Long)

    @Query(
        "UPDATE sleep_sessions SET user_id = :toUserId, " +
            "session_key = :toUserId || '|' || source_device_mac || '|' || is_nap || '|' || start_ts_utc " +
            "WHERE user_id = :fromUserId"
    )
    suspend fun remapSleepSessions(fromUserId: Long, toUserId: Long)

    @Query("UPDATE point_measurements SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapPointMeasurements(fromUserId: Long, toUserId: Long)

    @Query("UPDATE energy_scores_5m SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapEnergyScores(fromUserId: Long, toUserId: Long)

    @Query("UPDATE daily_rollups SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapDailyRollups(fromUserId: Long, toUserId: Long)

    @Query("UPDATE food_items SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapFoodItems(fromUserId: Long, toUserId: Long)

    @Query("UPDATE meal_combos SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapMealCombos(fromUserId: Long, toUserId: Long)

    @Query("UPDATE meal_combo_items SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapMealComboItems(fromUserId: Long, toUserId: Long)

    @Query("UPDATE nutrition_goals SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapNutritionGoals(fromUserId: Long, toUserId: Long)

    @Query("UPDATE meal_entries SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapMealEntries(fromUserId: Long, toUserId: Long)

    @Query("UPDATE water_logs SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWaterLogs(fromUserId: Long, toUserId: Long)

    @Query("UPDATE pending_meal_photos SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapPendingMealPhotos(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_exercises SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutExercises(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_plans SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutPlans(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_plan_items SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutPlanItems(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_schedule SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutSchedule(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_sessions SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutSessions(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_session_items SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutSessionItems(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_sets SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutSets(fromUserId: Long, toUserId: Long)

    @Query("UPDATE workout_hr_samples SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapWorkoutHrSamples(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_measurement_sessions SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyMeasurementSessions(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_measurements SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyMeasurements(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_tape_custom_parts SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyTapeCustomParts(fromUserId: Long, toUserId: Long)

    @Query("UPDATE body_tape_presets SET user_id = :toUserId WHERE user_id = :fromUserId")
    suspend fun remapBodyTapePresets(fromUserId: Long, toUserId: Long)

    @Transaction
    suspend fun remapLocalUserId(fromUserId: Long, toUserId: Long) {
        if (fromUserId == toUserId) return
        remapUsers(fromUserId, toUserId)
        remapDeviceAssignments(fromUserId, toUserId)
        remapSyncCursors(fromUserId, toUserId)
        remapDailyNotes(fromUserId, toUserId)
        remapBodyWeights(fromUserId, toUserId)
        remapBodyHeights(fromUserId, toUserId)
        remapHeartRate5m(fromUserId, toUserId)
        remapActivity15m(fromUserId, toUserId)
        remapDailyActivitySummary(fromUserId, toUserId)
        remapSpo2Hourly(fromUserId, toUserId)
        remapStress30m(fromUserId, toUserId)
        remapHrv30m(fromUserId, toUserId)
        remapSleepSessions(fromUserId, toUserId)
        remapPointMeasurements(fromUserId, toUserId)
        remapEnergyScores(fromUserId, toUserId)
        remapDailyRollups(fromUserId, toUserId)
        remapFoodItems(fromUserId, toUserId)
        remapMealCombos(fromUserId, toUserId)
        remapMealComboItems(fromUserId, toUserId)
        remapNutritionGoals(fromUserId, toUserId)
        remapMealEntries(fromUserId, toUserId)
        remapWaterLogs(fromUserId, toUserId)
        remapPendingMealPhotos(fromUserId, toUserId)
        remapWorkoutExercises(fromUserId, toUserId)
        remapWorkoutPlans(fromUserId, toUserId)
        remapWorkoutPlanItems(fromUserId, toUserId)
        remapWorkoutSchedule(fromUserId, toUserId)
        remapWorkoutSessions(fromUserId, toUserId)
        remapWorkoutSessionItems(fromUserId, toUserId)
        remapWorkoutSets(fromUserId, toUserId)
        remapWorkoutHrSamples(fromUserId, toUserId)
        remapBodyMeasurementSessions(fromUserId, toUserId)
        remapBodyMeasurements(fromUserId, toUserId)
        remapBodyTapeCustomParts(fromUserId, toUserId)
        remapBodyTapePresets(fromUserId, toUserId)
    }
}
