package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.DailyMetricRowDto
import com.watchcompanion.app.data.remote.dto.MobileBodyCompositionDto
import com.watchcompanion.app.data.remote.dto.MobileBodyHeightDto
import com.watchcompanion.app.data.remote.dto.MobileBodyWeightDto
import com.watchcompanion.app.data.remote.dto.MobileDailyNoteDto
import com.watchcompanion.app.data.remote.dto.MobileDesiredConfigDto
import com.watchcompanion.app.data.remote.dto.MobileDeviceConfigDto
import com.watchcompanion.app.data.remote.dto.MobileEnergyScoreDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun MobileDailyNoteDto.toSyncedEntity(userId: Long): DailyNoteEntity = DailyNoteEntity(
    userId = userId,
    localDate = localDate,
    actualSleepStart = actualSleepStart,
    actualSleepEnd = actualSleepEnd,
    actualSleepQuality = actualSleepQuality,
    napWindowsJson = napWindowsJson,
    tagsJson = tagsJson,
    notes = notes.trim(),
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun DailyNoteEntity.toPushDto(): MobileDailyNoteDto = MobileDailyNoteDto(
    localDate = localDate,
    actualSleepStart = actualSleepStart,
    actualSleepEnd = actualSleepEnd,
    actualSleepQuality = actualSleepQuality,
    napWindowsJson = napWindowsJson,
    tagsJson = tagsJson,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileBodyWeightDto.toSyncedEntity(userId: Long): BodyWeightEntity = BodyWeightEntity(
    clientUuid = clientUuid,
    userId = userId,
    localDate = localDate,
    measuredTsUtc = measuredTsUtc,
    weightKg = weightKg,
    bmi = bmi,
    bodyFatPct = bodyFatPct,
    source = source,
    sourceDeviceMac = sourceDeviceMac,
    scaleSlotIndex = scaleSlotIndex,
    skeletalMusclePct = composition?.skeletalMusclePct,
    visceralFatLevel = composition?.visceralFatLevel,
    bmrKcal = composition?.bmrKcal,
    bodyAgeYears = composition?.bodyAgeYears,
    subcutaneousFatPct = composition?.subcutaneousFatPct,
    skeletalMuscleArmsPct = composition?.skeletalMuscleArmsPct,
    skeletalMuscleTrunkPct = composition?.skeletalMuscleTrunkPct,
    skeletalMuscleLegsPct = composition?.skeletalMuscleLegsPct,
    subcutaneousFatArmsPct = composition?.subcutaneousFatArmsPct,
    subcutaneousFatTrunkPct = composition?.subcutaneousFatTrunkPct,
    subcutaneousFatLegsPct = composition?.subcutaneousFatLegsPct,
    ratingsJson = composition?.toRatingsJson(),
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun BodyWeightEntity.toPushDto(): MobileBodyWeightDto = MobileBodyWeightDto(
    clientUuid = clientUuid,
    localDate = localDate,
    measuredTsUtc = measuredTsUtc,
    weightKg = weightKg,
    bmi = bmi,
    bodyFatPct = bodyFatPct,
    source = source,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileBodyHeightDto.toSyncedEntity(userId: Long): BodyHeightEntity = BodyHeightEntity(
    clientUuid = clientUuid,
    userId = userId,
    localDate = localDate,
    measuredTsUtc = measuredTsUtc,
    heightCm = heightCm,
    source = source,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun BodyHeightEntity.toPushDto(): MobileBodyHeightDto = MobileBodyHeightDto(
    clientUuid = clientUuid,
    localDate = localDate,
    measuredTsUtc = measuredTsUtc,
    heightCm = heightCm,
    source = source,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileDesiredConfigDto.toSyncedEntity(): DesiredDeviceConfigEntity = DesiredDeviceConfigEntity(
    deviceMac = deviceMac,
    configKey = configKey,
    configJson = configJson,
    appliedUtc = appliedUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

internal fun DesiredDeviceConfigEntity.toPushDto(): MobileDesiredConfigDto = MobileDesiredConfigDto(
    deviceMac = deviceMac,
    configKey = configKey,
    configJson = configJson,
    updatedUtc = updatedUtc,
    appliedUtc = appliedUtc,
    deletedUtc = deletedUtc
)

internal fun MobileDeviceConfigDto.toSyncedEntity(): DeviceConfigEntity = DeviceConfigEntity(
    deviceMac = deviceMac,
    configKey = configKey,
    configJson = configJson,
    rawHex = rawHex,
    updatedUtc = updatedUtc,
    syncState = SyncState.SYNCED
)

internal fun DeviceConfigEntity.toPushDto(): MobileDeviceConfigDto = MobileDeviceConfigDto(
    deviceMac = deviceMac,
    configKey = configKey,
    configJson = configJson,
    rawHex = rawHex,
    updatedUtc = updatedUtc
)

internal fun DailyMetricRowDto.toEntity(userId: Long): DailyRollupEntity = DailyRollupEntity(
    userId = userId,
    localDate = date,
    wearCoveragePct = wearCoveragePct,
    isComplete = isComplete,
    steps = steps,
    runningSteps = runningSteps,
    calories = calories,
    distanceM = distanceM,
    activeSeconds = activeSeconds,
    hrMin = hrMin,
    hrAvg = hrAvg,
    hrMax = hrMax,
    restingHr = restingHr,
    hrvAvg = hrvAvg,
    overnightHrv = overnightHrv,
    stressAvg = stressAvg,
    stressRelaxedPct = stressRelaxedPct,
    stressNormalPct = stressNormalPct,
    stressMediumPct = stressMediumPct,
    stressHighPct = stressHighPct,
    spo2Min = spo2Min,
    spo2Max = spo2Max,
    sleepTotalMin = sleepTotalMin,
    sleepDeepMin = sleepDeepMin,
    sleepLightMin = sleepLightMin,
    sleepRemMin = sleepRemMin,
    sleepAwakeMin = sleepAwakeMin,
    sleepEfficiencyPct = sleepEfficiencyPct,
    sleepSource = sleepSource,
    watchSleepTotalMin = watchSleepTotalMin,
    bedtimeHour = bedtimeHour,
    waketimeHour = waketimeHour,
    energyPeak = energyPeak,
    energyMin = energyMin,
    energyEnd = energyEnd
)

internal fun MobileEnergyScoreDto.toEntity(userId: Long): EnergyScore5mEntity = EnergyScore5mEntity(
    userId = userId,
    localDate = localDate,
    slotIndex = slotIndex,
    score = score,
    delta = delta,
    driver = driver,
    computedUtc = computedUtc
)

internal fun MobileBodyCompositionDto.toRatingsJson(): String? {
    val entries = listOfNotNull(
        bmiRating?.let { "bmi_rating" to it },
        bodyFatRating?.let { "body_fat_rating" to it },
        visceralFatRating?.let { "visceral_fat_rating" to it },
        skeletalMuscleRating?.let { "skeletal_muscle_rating" to it },
        skeletalMuscleArmsRating?.let { "skeletal_muscle_arms_rating" to it },
        skeletalMuscleTrunkRating?.let { "skeletal_muscle_trunk_rating" to it },
        skeletalMuscleLegsRating?.let { "skeletal_muscle_legs_rating" to it },
        subcutaneousFatRating?.let { "subcutaneous_fat_rating" to it },
        subcutaneousFatArmsRating?.let { "subcutaneous_fat_arms_rating" to it },
        subcutaneousFatTrunkRating?.let { "subcutaneous_fat_trunk_rating" to it },
        subcutaneousFatLegsRating?.let { "subcutaneous_fat_legs_rating" to it }
    )
    if (entries.isEmpty()) return null
    return buildJsonObject {
        entries.forEach { (k, v) -> put(k, v) }
    }.toString()
}
