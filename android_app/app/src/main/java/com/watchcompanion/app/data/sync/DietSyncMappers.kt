package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import com.watchcompanion.app.data.remote.dto.MobileFoodItemDto
import com.watchcompanion.app.data.remote.dto.MobileMealComboDto
import com.watchcompanion.app.data.remote.dto.MobileMealComboItemDto
import com.watchcompanion.app.data.remote.dto.MobileMealEntryDto
import com.watchcompanion.app.data.remote.dto.MobileNutritionGoalDto
import com.watchcompanion.app.data.remote.dto.MobilePendingMealPhotoDto
import com.watchcompanion.app.data.remote.dto.MobileWaterLogDto

private val VALID_DIET_SOURCES = setOf("manual", "open_food_facts", "ocr", "vision_ai")

internal fun normalizeDietSource(raw: String?): String = if (raw in VALID_DIET_SOURCES) {
    raw!!
} else {
    "manual"
}

internal fun MobileFoodItemDto.toSyncedEntity(userId: Long): FoodItemEntity = FoodItemEntity(
    userId = userId,
    clientUuid = clientUuid,
    name = name,
    brand = brand,
    barcode = barcode,
    servingSizeLabel = servingSizeLabel,
    servingGrams = servingGrams,
    kcal = kcal,
    proteinG = proteinG,
    carbsG = carbsG,
    fatG = fatG,
    fiberG = fiberG,
    sugarG = sugarG,
    sodiumMg = sodiumMg,
    alcoholKcal = alcoholKcal,
    isFavorite = isFavorite,
    source = normalizeDietSource(source),
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun FoodItemEntity.toPushDto(): MobileFoodItemDto = MobileFoodItemDto(
    clientUuid = clientUuid,
    name = name,
    brand = brand,
    barcode = barcode,
    servingSizeLabel = servingSizeLabel,
    servingGrams = servingGrams,
    kcal = kcal,
    proteinG = proteinG,
    carbsG = carbsG,
    fatG = fatG,
    fiberG = fiberG,
    sugarG = sugarG,
    sodiumMg = sodiumMg,
    alcoholKcal = alcoholKcal,
    isFavorite = isFavorite,
    source = normalizeDietSource(source),
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileMealComboDto.toSyncedEntity(userId: Long): MealComboEntity = MealComboEntity(
    userId = userId,
    clientUuid = clientUuid,
    name = name,
    defaultMealType = defaultMealType,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun MealComboEntity.toPushDto(): MobileMealComboDto = MobileMealComboDto(
    clientUuid = clientUuid,
    name = name,
    defaultMealType = defaultMealType,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileMealComboItemDto.toSyncedEntity(userId: Long): MealComboItemEntity = MealComboItemEntity(
    userId = userId,
    clientUuid = clientUuid,
    comboClientUuid = comboClientUuid,
    foodClientUuid = foodClientUuid,
    quantityMult = quantityMult,
    sortOrder = sortOrder,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun MealComboItemEntity.toPushDto(): MobileMealComboItemDto = MobileMealComboItemDto(
    clientUuid = clientUuid,
    comboClientUuid = comboClientUuid,
    foodClientUuid = foodClientUuid,
    quantityMult = quantityMult,
    sortOrder = sortOrder,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileNutritionGoalDto.toSyncedEntity(userId: Long): NutritionGoalEntity = NutritionGoalEntity(
    userId = userId,
    clientUuid = clientUuid,
    goalType = goalType,
    targetRateKgPerWeek = targetRateKgPerWeek,
    targetBodyFatPct = targetBodyFatPct,
    targetKcal = targetKcal,
    targetProteinG = targetProteinG,
    targetCarbsG = targetCarbsG,
    targetFatG = targetFatG,
    workoutEatbackPct = workoutEatbackPct,
    waterGoalMl = waterGoalMl,
    isActive = isActive,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun NutritionGoalEntity.toPushDto(): MobileNutritionGoalDto = MobileNutritionGoalDto(
    clientUuid = clientUuid,
    goalType = goalType,
    targetRateKgPerWeek = targetRateKgPerWeek,
    targetBodyFatPct = targetBodyFatPct,
    targetKcal = targetKcal,
    targetProteinG = targetProteinG,
    targetCarbsG = targetCarbsG,
    targetFatG = targetFatG,
    workoutEatbackPct = workoutEatbackPct,
    waterGoalMl = waterGoalMl,
    isActive = isActive,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileMealEntryDto.toSyncedEntity(userId: Long): MealEntryEntity = MealEntryEntity(
    userId = userId,
    clientUuid = clientUuid,
    localDate = localDate,
    loggedTsUtc = loggedTsUtc,
    mealType = mealType,
    foodClientUuid = foodClientUuid,
    name = name,
    quantityMult = quantityMult,
    servingLabel = servingLabel,
    kcal = kcal,
    proteinG = proteinG,
    carbsG = carbsG,
    fatG = fatG,
    fiberG = fiberG,
    sugarG = sugarG,
    sodiumMg = sodiumMg,
    alcoholKcal = alcoholKcal,
    source = source,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun MealEntryEntity.toPushDto(): MobileMealEntryDto = MobileMealEntryDto(
    clientUuid = clientUuid,
    localDate = localDate,
    loggedTsUtc = loggedTsUtc,
    mealType = mealType,
    foodClientUuid = foodClientUuid,
    name = name,
    quantityMult = quantityMult,
    servingLabel = servingLabel,
    kcal = kcal,
    proteinG = proteinG,
    carbsG = carbsG,
    fatG = fatG,
    fiberG = fiberG,
    sugarG = sugarG,
    sodiumMg = sodiumMg,
    alcoholKcal = alcoholKcal,
    source = normalizeDietSource(source),
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileWaterLogDto.toSyncedEntity(userId: Long): WaterLogEntity = WaterLogEntity(
    userId = userId,
    clientUuid = clientUuid,
    localDate = localDate,
    loggedTsUtc = loggedTsUtc,
    amountMl = amountMl,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun WaterLogEntity.toPushDto(): MobileWaterLogDto = MobileWaterLogDto(
    clientUuid = clientUuid,
    localDate = localDate,
    loggedTsUtc = loggedTsUtc,
    amountMl = amountMl,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobilePendingMealPhotoDto.toSyncedEntity(
    userId: Long,
    localImageSynced: Boolean = hasImage
): PendingMealPhotoEntity = PendingMealPhotoEntity(
    userId = userId,
    clientUuid = clientUuid,
    mealGroupUuid = mealGroupUuid,
    localDate = localDate,
    capturedTsUtc = capturedTsUtc,
    mealType = mealType,
    notes = notes,
    locationLabel = locationLabel,
    latitude = latitude,
    longitude = longitude,
    status = status,
    mealEntryClientUuid = mealEntryClientUuid,
    hasImage = if (deletedUtc != null) false else hasImage,
    imageSynced = if (deletedUtc != null) false else localImageSynced,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun PendingMealPhotoEntity.toPushDto(): MobilePendingMealPhotoDto = MobilePendingMealPhotoDto(
    clientUuid = clientUuid,
    mealGroupUuid = mealGroupUuid,
    localDate = localDate,
    capturedTsUtc = capturedTsUtc,
    mealType = mealType,
    notes = notes,
    locationLabel = locationLabel,
    latitude = latitude,
    longitude = longitude,
    status = status,
    mealEntryClientUuid = mealEntryClientUuid,
    hasImage = hasImage,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)
