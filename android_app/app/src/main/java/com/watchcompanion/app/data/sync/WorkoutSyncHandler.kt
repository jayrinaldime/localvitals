package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto

internal data class PendingWorkoutBatch(
    val exercises: List<WorkoutExerciseEntity> = emptyList(),
    val plans: List<WorkoutPlanEntity> = emptyList(),
    val planItems: List<WorkoutPlanItemEntity> = emptyList(),
    val schedule: List<WorkoutScheduleEntity> = emptyList(),
    val sessions: List<WorkoutSessionEntity> = emptyList(),
    val sessionItems: List<WorkoutSessionItemEntity> = emptyList(),
    val sets: List<WorkoutSetEntity> = emptyList(),
    val hrSamples: List<WorkoutHrSampleEntity> = emptyList()
) {
    val isNotEmpty: Boolean
        get() = exercises.isNotEmpty() ||
            plans.isNotEmpty() ||
            planItems.isNotEmpty() ||
            schedule.isNotEmpty() ||
            sessions.isNotEmpty() ||
            sessionItems.isNotEmpty() ||
            sets.isNotEmpty() ||
            hrSamples.isNotEmpty()
}

internal object WorkoutSyncHandler {
    suspend fun collectPending(database: WatchDatabase, userId: Long): PendingWorkoutBatch {
        val dao = database.workoutDao()
        return PendingWorkoutBatch(
            exercises = dao.getPendingExercises(userId),
            plans = dao.getPendingPlans(userId),
            planItems = dao.getPendingPlanItems(userId),
            schedule = dao.getPendingSchedules(userId),
            sessions = dao.getPendingSessions(userId),
            sessionItems = dao.getPendingSessionItems(userId),
            sets = dao.getPendingSets(userId),
            hrSamples = dao.getPendingHrSamples(userId)
        )
    }

    suspend fun markSynced(database: WatchDatabase, userId: Long, batch: PendingWorkoutBatch) {
        val dao = database.workoutDao()
        if (batch.exercises.isNotEmpty()) dao.markExercisesSynced(userId, batch.exercises.map { it.clientUuid })
        if (batch.plans.isNotEmpty()) dao.markPlansSynced(userId, batch.plans.map { it.clientUuid })
        if (batch.planItems.isNotEmpty()) dao.markPlanItemsSynced(userId, batch.planItems.map { it.clientUuid })
        if (batch.schedule.isNotEmpty()) dao.markSchedulesSynced(userId, batch.schedule.map { it.clientUuid })
        if (batch.sessions.isNotEmpty()) dao.markSessionsSynced(userId, batch.sessions.map { it.clientUuid })
        if (batch.sessionItems.isNotEmpty()) {
            dao.markSessionItemsSynced(
                userId,
                batch.sessionItems.map {
                    it.clientUuid
                }
            )
        }
        if (batch.sets.isNotEmpty()) dao.markSetsSynced(userId, batch.sets.map { it.clientUuid })
        if (batch.hrSamples.isNotEmpty()) {
            dao.markHrSamplesSyncedForSessions(
                userId,
                batch.hrSamples.map { it.sessionClientUuid }.distinct()
            )
        }
    }

    suspend fun mergePulledPage(database: WatchDatabase, userId: Long, page: MobileSyncPullResponseDto) {
        val dao = database.workoutDao()
        mergePlanAndSchedule(dao, userId, page)
        mergeSessionsAndSets(dao, userId, page)
    }

    private suspend fun mergePlanAndSchedule(
        dao: com.watchcompanion.app.data.local.dao.WorkoutDao,
        userId: Long,
        page: MobileSyncPullResponseDto
    ) {
        if (page.workoutExercises.isNotEmpty()) {
            dao.upsertExercises(
                page.workoutExercises.map { incoming ->
                    lwwMerge(
                        local = dao.getExerciseByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutPlans.isNotEmpty()) {
            dao.upsertPlans(
                page.workoutPlans.map { incoming ->
                    lwwMerge(
                        local = dao.getPlanByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutPlanItems.isNotEmpty()) {
            dao.upsertPlanItems(
                page.workoutPlanItems.map { incoming ->
                    lwwMerge(
                        local = dao.getPlanItemByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutSchedule.isNotEmpty()) {
            dao.upsertSchedules(
                page.workoutSchedule.map { incoming ->
                    lwwMerge(
                        local = dao.getScheduleByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
    }

    private suspend fun mergeSessionsAndSets(
        dao: com.watchcompanion.app.data.local.dao.WorkoutDao,
        userId: Long,
        page: MobileSyncPullResponseDto
    ) {
        if (page.workoutSessions.isNotEmpty()) {
            dao.upsertSessions(
                page.workoutSessions.map { incoming ->
                    lwwMerge(
                        local = dao.getSessionByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutSessionItems.isNotEmpty()) {
            dao.upsertSessionItems(
                page.workoutSessionItems.map { incoming ->
                    lwwMerge(
                        local = dao.getSessionItemByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutSets.isNotEmpty()) {
            dao.upsertSets(
                page.workoutSets.map { incoming ->
                    lwwMerge(
                        local = dao.getSetByUuid(userId, incoming.clientUuid),
                        localUpdated = { it.updatedUtc },
                        localSyncState = { it.syncState },
                        incomingUpdated = incoming.updatedUtc,
                        toEntity = { incoming.toSyncedEntity(userId) }
                    )
                }
            )
        }
        if (page.workoutHrSamples.isNotEmpty()) {
            dao.insertHrSamplesIgnore(page.workoutHrSamples.map { it.toSyncedEntity(userId) })
        }
    }

    private inline fun <T> lwwMerge(
        local: T?,
        localUpdated: (T) -> Long,
        localSyncState: (T) -> String,
        incomingUpdated: Long,
        toEntity: () -> T
    ): T {
        if (local == null) return toEntity()
        if (localSyncState(local) == SyncState.PENDING_PUSH && localUpdated(local) > incomingUpdated) {
            return local
        }
        return if (incomingUpdated >= localUpdated(local)) toEntity() else local
    }
}
