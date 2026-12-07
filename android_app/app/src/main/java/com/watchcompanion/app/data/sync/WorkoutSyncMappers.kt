package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import com.watchcompanion.app.data.remote.dto.MobileWorkoutExerciseDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutHrSampleDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutPlanDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutPlanItemDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutScheduleDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutSessionDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutSessionItemDto
import com.watchcompanion.app.data.remote.dto.MobileWorkoutSetDto

fun WorkoutExerciseEntity.toPushDto(): MobileWorkoutExerciseDto = MobileWorkoutExerciseDto(
    clientUuid = clientUuid,
    name = name,
    muscleGroup = muscleGroup,
    targetMuscle = targetMuscle,
    equipmentType = equipmentType,
    weightBasis = weightBasis,
    machineNotes = machineNotes,
    formCues = formCues,
    demoVideoUrl = demoVideoUrl,
    isArchived = isArchived,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutExerciseDto.toSyncedEntity(userId: Long): WorkoutExerciseEntity = WorkoutExerciseEntity(
    userId = userId,
    clientUuid = clientUuid,
    name = name,
    muscleGroup = muscleGroup,
    targetMuscle = targetMuscle,
    equipmentType = equipmentType,
    weightBasis = weightBasis,
    machineNotes = machineNotes,
    formCues = formCues,
    demoVideoUrl = demoVideoUrl,
    isArchived = isArchived,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutPlanEntity.toPushDto(): MobileWorkoutPlanDto = MobileWorkoutPlanDto(
    clientUuid = clientUuid,
    name = name,
    workoutType = workoutType,
    goal = goal,
    goalDescription = goalDescription,
    source = source,
    isActive = isActive,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutPlanDto.toSyncedEntity(userId: Long): WorkoutPlanEntity = WorkoutPlanEntity(
    userId = userId,
    clientUuid = clientUuid,
    name = name,
    workoutType = workoutType,
    goal = goal,
    goalDescription = goalDescription,
    source = source,
    isActive = isActive,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutPlanItemEntity.toPushDto(): MobileWorkoutPlanItemDto = MobileWorkoutPlanItemDto(
    clientUuid = clientUuid,
    planClientUuid = planClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    exerciseOrder = exerciseOrder,
    purpose = purpose,
    targetSets = targetSets,
    targetRepsMin = targetRepsMin,
    targetRepsMax = targetRepsMax,
    targetWeightKg = targetWeightKg,
    restSec = restSec,
    targetDurationSec = targetDurationSec,
    targetDistanceM = targetDistanceM,
    targetHrZone = targetHrZone,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutPlanItemDto.toSyncedEntity(userId: Long): WorkoutPlanItemEntity = WorkoutPlanItemEntity(
    userId = userId,
    clientUuid = clientUuid,
    planClientUuid = planClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    exerciseOrder = exerciseOrder,
    purpose = purpose,
    targetSets = targetSets,
    targetRepsMin = targetRepsMin,
    targetRepsMax = targetRepsMax,
    targetWeightKg = targetWeightKg,
    restSec = restSec,
    targetDurationSec = targetDurationSec,
    targetDistanceM = targetDistanceM,
    targetHrZone = targetHrZone,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutScheduleEntity.toPushDto(): MobileWorkoutScheduleDto = MobileWorkoutScheduleDto(
    clientUuid = clientUuid,
    scheduleType = scheduleType,
    dayOfWeek = dayOfWeek,
    localDate = localDate,
    planClientUuid = planClientUuid,
    slotOrder = slotOrder,
    isActive = isActive,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutScheduleDto.toSyncedEntity(userId: Long): WorkoutScheduleEntity = WorkoutScheduleEntity(
    userId = userId,
    clientUuid = clientUuid,
    scheduleType = scheduleType,
    dayOfWeek = dayOfWeek,
    localDate = localDate,
    planClientUuid = planClientUuid,
    slotOrder = slotOrder,
    isActive = isActive,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutSessionEntity.toPushDto(): MobileWorkoutSessionDto = MobileWorkoutSessionDto(
    clientUuid = clientUuid,
    planClientUuid = planClientUuid,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    tzOffsetMin = tzOffsetMin,
    workoutType = workoutType,
    workoutSubtype = workoutSubtype,
    title = title,
    startTsUtc = startTsUtc,
    endTsUtc = endTsUtc,
    activeDurationSec = activeDurationSec,
    caloriesBurned = caloriesBurned,
    caloriesSource = caloriesSource,
    distanceM = distanceM,
    avgSpeedKmh = avgSpeedKmh,
    avgInclinePct = avgInclinePct,
    avgHrBpm = avgHrBpm,
    maxHrBpm = maxHrBpm,
    minHrBpm = minHrBpm,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutSessionDto.toSyncedEntity(userId: Long): WorkoutSessionEntity = WorkoutSessionEntity(
    userId = userId,
    clientUuid = clientUuid,
    planClientUuid = planClientUuid,
    sourceDeviceMac = sourceDeviceMac,
    localDate = localDate,
    tzOffsetMin = tzOffsetMin,
    workoutType = workoutType,
    workoutSubtype = workoutSubtype,
    title = title,
    startTsUtc = startTsUtc,
    endTsUtc = endTsUtc,
    activeDurationSec = activeDurationSec,
    caloriesBurned = caloriesBurned,
    caloriesSource = caloriesSource,
    distanceM = distanceM,
    avgSpeedKmh = avgSpeedKmh,
    avgInclinePct = avgInclinePct,
    avgHrBpm = avgHrBpm,
    maxHrBpm = maxHrBpm,
    minHrBpm = minHrBpm,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutSessionItemEntity.toPushDto(): MobileWorkoutSessionItemDto = MobileWorkoutSessionItemDto(
    clientUuid = clientUuid,
    sessionClientUuid = sessionClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    planItemClientUuid = planItemClientUuid,
    itemType = itemType,
    status = status,
    plannedOrder = plannedOrder,
    executionOrder = executionOrder,
    startedTsUtc = startedTsUtc,
    completedTsUtc = completedTsUtc,
    durationSec = durationSec,
    distanceM = distanceM,
    caloriesBurned = caloriesBurned,
    avgSpeedKmh = avgSpeedKmh,
    avgInclinePct = avgInclinePct,
    avgHrBpm = avgHrBpm,
    maxHrBpm = maxHrBpm,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutSessionItemDto.toSyncedEntity(userId: Long): WorkoutSessionItemEntity = WorkoutSessionItemEntity(
    userId = userId,
    clientUuid = clientUuid,
    sessionClientUuid = sessionClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    planItemClientUuid = planItemClientUuid,
    itemType = itemType,
    status = status,
    plannedOrder = plannedOrder,
    executionOrder = executionOrder,
    startedTsUtc = startedTsUtc,
    completedTsUtc = completedTsUtc,
    durationSec = durationSec,
    distanceM = distanceM,
    caloriesBurned = caloriesBurned,
    avgSpeedKmh = avgSpeedKmh,
    avgInclinePct = avgInclinePct,
    avgHrBpm = avgHrBpm,
    maxHrBpm = maxHrBpm,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutSetEntity.toPushDto(): MobileWorkoutSetDto = MobileWorkoutSetDto(
    clientUuid = clientUuid,
    sessionClientUuid = sessionClientUuid,
    sessionItemClientUuid = sessionItemClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    setNumber = setNumber,
    setType = setType,
    weightKg = weightKg,
    reps = reps,
    durationSec = durationSec,
    rpe = rpe,
    restSec = restSec,
    completedTsUtc = completedTsUtc,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc
)

fun MobileWorkoutSetDto.toSyncedEntity(userId: Long): WorkoutSetEntity = WorkoutSetEntity(
    userId = userId,
    clientUuid = clientUuid,
    sessionClientUuid = sessionClientUuid,
    sessionItemClientUuid = sessionItemClientUuid,
    exerciseClientUuid = exerciseClientUuid,
    setNumber = setNumber,
    setType = setType,
    weightKg = weightKg,
    reps = reps,
    durationSec = durationSec,
    rpe = rpe,
    restSec = restSec,
    completedTsUtc = completedTsUtc,
    notes = notes,
    createdUtc = createdUtc,
    updatedUtc = updatedUtc,
    deletedUtc = deletedUtc,
    syncState = SyncState.SYNCED
)

fun WorkoutHrSampleEntity.toPushDto(): MobileWorkoutHrSampleDto = MobileWorkoutHrSampleDto(
    sessionClientUuid = sessionClientUuid,
    measuredTsUtc = measuredTsUtc,
    bpm = bpm,
    hrZone = hrZone
)

fun MobileWorkoutHrSampleDto.toSyncedEntity(userId: Long): WorkoutHrSampleEntity = WorkoutHrSampleEntity(
    userId = userId,
    sessionClientUuid = sessionClientUuid,
    measuredTsUtc = measuredTsUtc,
    bpm = bpm,
    hrZone = hrZone,
    syncState = SyncState.SYNCED
)
