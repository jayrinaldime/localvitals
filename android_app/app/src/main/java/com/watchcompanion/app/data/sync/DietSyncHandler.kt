package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.diet.MealPhotoStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import com.watchcompanion.app.data.remote.WatchApiService
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPushRequestDto
import com.watchcompanion.app.data.remote.dto.MobileTelemetryPushDto
import com.watchcompanion.app.data.sync.BodyMeasurementSyncHandler.toPushDto
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody

internal data class PendingDietBatch(
    val foods: List<FoodItemEntity>,
    val combos: List<MealComboEntity>,
    val comboItems: List<MealComboItemEntity>,
    val goals: List<NutritionGoalEntity>,
    val meals: List<MealEntryEntity>,
    val water: List<WaterLogEntity>,
    val pendingPhotos: List<PendingMealPhotoEntity> = emptyList()
) {
    val isNotEmpty: Boolean
        get() = foods.isNotEmpty() ||
            combos.isNotEmpty() ||
            comboItems.isNotEmpty() ||
            goals.isNotEmpty() ||
            meals.isNotEmpty() ||
            water.isNotEmpty() ||
            pendingPhotos.isNotEmpty()
}

internal object DietSyncHandler {
    @Suppress("LongParameterList")
    fun buildMobilePushRequest(
        clientId: String,
        deviceLabel: String,
        appVersion: String,
        includeEditable: Boolean,
        notes: List<DailyNoteEntity>,
        weights: List<BodyWeightEntity>,
        heights: List<BodyHeightEntity>,
        desired: List<DesiredDeviceConfigEntity>,
        dietBatch: PendingDietBatch,
        workoutBatch: PendingWorkoutBatch = PendingWorkoutBatch(),
        tapeBatch: PendingTapeBatch = PendingTapeBatch(),
        telemetryBatch: MobileTelemetryPushDto?
    ): MobileSyncPushRequestDto = if (!includeEditable) {
        MobileSyncPushRequestDto(
            clientId = clientId,
            deviceLabel = deviceLabel,
            appVersion = appVersion,
            telemetry = telemetryBatch
        )
    } else {
        MobileSyncPushRequestDto(
            clientId = clientId,
            deviceLabel = deviceLabel,
            appVersion = appVersion,
            dailyNotes = notes.map { it.toPushDto() },
            bodyWeightLogs = weights.map { it.toPushDto() },
            bodyHeightLogs = heights.map { it.toPushDto() },
            bodyMeasurementSessions = tapeBatch.sessions.map { it.toPushDto() },
            bodyMeasurements = tapeBatch.measurements.map { it.toPushDto() },
            bodyTapeCustomParts = tapeBatch.customParts.map { it.toPushDto() },
            bodyTapePresets = tapeBatch.presets.map { it.toPushDto() },
            desiredDeviceConfigs = desired.map { it.toPushDto() },
            foodItems = dietBatch.foods.map { it.toPushDto() },
            mealCombos = dietBatch.combos.map { it.toPushDto() },
            mealComboItems = dietBatch.comboItems.map { it.toPushDto() },
            nutritionGoals = dietBatch.goals.map { it.toPushDto() },
            mealEntries = dietBatch.meals.map { it.toPushDto() },
            waterLogs = dietBatch.water.map { it.toPushDto() },
            pendingMealPhotos = dietBatch.pendingPhotos.map { it.toPushDto() },
            workoutExercises = workoutBatch.exercises.map { it.toPushDto() },
            workoutPlans = workoutBatch.plans.map { it.toPushDto() },
            workoutPlanItems = workoutBatch.planItems.map { it.toPushDto() },
            workoutSchedule = workoutBatch.schedule.map { it.toPushDto() },
            workoutSessions = workoutBatch.sessions.map { it.toPushDto() },
            workoutSessionItems = workoutBatch.sessionItems.map { it.toPushDto() },
            workoutSets = workoutBatch.sets.map { it.toPushDto() },
            workoutHrSamples = workoutBatch.hrSamples.map { it.toPushDto() },
            telemetry = telemetryBatch
        )
    }

    suspend fun collectPending(database: WatchDatabase, userId: Long): PendingDietBatch {
        val dao = database.dietDao()
        return PendingDietBatch(
            foods = dao.getPendingFoodPush(userId),
            combos = dao.getPendingComboPush(userId),
            comboItems = dao.getPendingComboItemPush(userId),
            goals = dao.getPendingGoalPush(userId),
            meals = dao.getPendingMealPush(userId),
            water = dao.getPendingWaterPush(userId),
            pendingPhotos = dao.getPendingMealPhotoPush(userId)
        )
    }

    suspend fun markSynced(database: WatchDatabase, userId: Long, batch: PendingDietBatch) {
        val dao = database.dietDao()
        if (batch.foods.isNotEmpty()) dao.markFoodItemsSynced(userId, batch.foods.map { it.clientUuid })
        if (batch.combos.isNotEmpty()) dao.markCombosSynced(userId, batch.combos.map { it.clientUuid })
        if (batch.comboItems.isNotEmpty()) dao.markComboItemsSynced(userId, batch.comboItems.map { it.clientUuid })
        if (batch.goals.isNotEmpty()) dao.markGoalsSynced(userId, batch.goals.map { it.clientUuid })
        if (batch.meals.isNotEmpty()) dao.markMealEntriesSynced(userId, batch.meals.map { it.clientUuid })
        if (batch.water.isNotEmpty()) dao.markWaterLogsSynced(userId, batch.water.map { it.clientUuid })
        if (batch.pendingPhotos.isNotEmpty()) {
            dao.markPendingMealPhotosSynced(userId, batch.pendingPhotos.map { it.clientUuid })
        }
    }

    suspend fun uploadPendingMealPhotoImages(
        service: WatchApiService,
        database: WatchDatabase,
        mealPhotoStorage: MealPhotoStorage?,
        userId: Long,
        userSlug: String?
    ) {
        if (mealPhotoStorage == null) return
        val dao = database.dietDao()
        val unuploaded = dao.getUnuploadedMealPhotos(userId)
        for (photo in unuploaded) {
            val file = mealPhotoStorage.getExistingFile(photo.clientUuid) ?: continue
            try {
                service.uploadPendingMealPhotoImage(
                    clientUuid = photo.clientUuid,
                    body = file.asRequestBody(JPEG_MEDIA_TYPE),
                    userId = userSlug
                )
                dao.markPendingMealPhotoImageSynced(userId, photo.clientUuid)
            } catch (exc: CancellationException) {
                throw exc
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                // Keep imageSynced = false so next foreground sync retries automatically.
            }
        }
    }

    suspend fun downloadMissingMealPhotoImages(
        service: WatchApiService,
        database: WatchDatabase,
        mealPhotoStorage: MealPhotoStorage?,
        userId: Long,
        userSlug: String?
    ) {
        if (mealPhotoStorage == null) return
        val dao = database.dietDao()
        val candidates = dao.getMealPhotosWithImage(userId)
        for (photo in candidates) {
            if (mealPhotoStorage.getExistingFile(photo.clientUuid) != null) continue
            try {
                val response = service.downloadPendingMealPhotoImage(
                    clientUuid = photo.clientUuid,
                    userId = userSlug
                )
                val bytes = response.body()?.bytes()
                if (response.isSuccessful && bytes != null && bytes.isNotEmpty()) {
                    mealPhotoStorage.saveBytes(photo.clientUuid, bytes)
                }
            } catch (exc: CancellationException) {
                throw exc
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                // Best-effort download; next foreground sync retries any still-missing JPEGs.
            }
        }
    }

    suspend fun mergePulledPage(
        database: WatchDatabase,
        userId: Long,
        page: MobileSyncPullResponseDto,
        mealPhotoStorage: MealPhotoStorage? = null
    ) {
        val dao = database.dietDao()
        if (page.foodItems.isNotEmpty()) {
            dao.upsertFoodItems(
                page.foodItems.map { incoming ->
                    ConflictMerger.mergeFoodItem(
                        dao.getFoodItemIncludingDeleted(userId, incoming.clientUuid),
                        incoming,
                        userId
                    )
                }
            )
        }
        if (page.mealCombos.isNotEmpty()) {
            dao.upsertMealCombos(
                page.mealCombos.map { incoming ->
                    ConflictMerger.mergeMealCombo(
                        dao.getMealComboIncludingDeleted(userId, incoming.clientUuid),
                        incoming,
                        userId
                    )
                }
            )
        }
        if (page.mealComboItems.isNotEmpty()) {
            dao.upsertComboItems(
                page.mealComboItems.map { incoming ->
                    ConflictMerger.mergeMealComboItem(
                        dao.getComboItemIncludingDeleted(userId, incoming.clientUuid),
                        incoming,
                        userId
                    )
                }
            )
        }
        if (page.nutritionGoals.isNotEmpty()) {
            dao.upsertGoals(
                page.nutritionGoals.map { incoming ->
                    ConflictMerger.mergeNutritionGoal(
                        dao.getGoalIncludingDeleted(userId, incoming.clientUuid),
                        incoming,
                        userId
                    )
                }
            )
        }
        mergeMealsAndAlcoholTag(database, userId, page)
        if (page.waterLogs.isNotEmpty()) {
            dao.upsertWaterLogs(
                page.waterLogs.map { incoming ->
                    ConflictMerger.mergeWaterLog(
                        dao.getWaterLogIncludingDeleted(userId, incoming.clientUuid),
                        incoming,
                        userId
                    )
                }
            )
        }
        if (page.pendingMealPhotos.isNotEmpty()) {
            val mergedPhotos = page.pendingMealPhotos.map { incoming ->
                ConflictMerger.mergePendingMealPhoto(
                    dao.getPendingMealPhotoIncludingDeleted(userId, incoming.clientUuid),
                    incoming,
                    userId
                )
            }
            dao.upsertPendingMealPhotos(mergedPhotos)
            if (mealPhotoStorage != null) {
                mergedPhotos
                    .filter { it.deletedUtc != null }
                    .forEach { mealPhotoStorage.delete(it.clientUuid) }
            }
        }
    }

    private suspend fun mergeMealsAndAlcoholTag(
        database: WatchDatabase,
        userId: Long,
        page: MobileSyncPullResponseDto
    ) {
        if (page.mealEntries.isEmpty()) return
        val dao = database.dietDao()
        val mergedMeals = page.mealEntries.map { incoming ->
            ConflictMerger.mergeMealEntry(
                dao.getMealEntryIncludingDeleted(userId, incoming.clientUuid),
                incoming,
                userId
            )
        }
        dao.upsertMealEntries(mergedMeals)
        mergedMeals
            .filter { it.deletedUtc == null && (it.alcoholKcal ?: 0.0) > 0.0 }
            .map { it.localDate }
            .distinct()
            .forEach { alcDate -> ensureAlcoholTagOnLocalNote(database, userId, alcDate, page.serverUtc) }
    }

    internal suspend fun ensureAlcoholTagOnLocalNote(
        database: WatchDatabase,
        userId: Long,
        localDate: String,
        nowUtc: Long
    ) {
        val noteDao = database.dailyNoteDao()
        val existing = noteDao.getNoteIncludingDeleted(userId, localDate)
        if (existing != null && existing.deletedUtc != null) return
        val currentTags: List<String> = existing?.tagsJson?.let { raw ->
            runCatching { Json.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: emptyList()
        if (currentTags.any { it.equals("alcohol", ignoreCase = true) }) return
        val updatedJson = Json.encodeToString(currentTags + "alcohol")
        val updated = existing?.copy(
            tagsJson = updatedJson,
            updatedUtc = maxOf(existing.updatedUtc, nowUtc),
            syncState = SyncState.PENDING_PUSH
        ) ?: DailyNoteEntity(
            userId = userId,
            localDate = localDate,
            tagsJson = updatedJson,
            createdUtc = nowUtc,
            updatedUtc = nowUtc,
            syncState = SyncState.PENDING_PUSH
        )
        noteDao.upsert(updated)
    }

    private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
}
