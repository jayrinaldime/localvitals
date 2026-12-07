package com.watchcompanion.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChecklistItemUi(
    val sessionItem: WorkoutSessionItemEntity,
    val exercise: WorkoutExerciseEntity?,
    val planItem: WorkoutPlanItemEntity?,
    val loggedSetsCount: Int
) {
    val displayName: String
        get() = exercise?.name ?: "Exercise"

    val isDone: Boolean
        get() = sessionItem.status == "completed" || sessionItem.status == "skipped"
}

data class ActiveWorkoutUiState(
    val loaded: Boolean = false,
    val activeUserId: Long? = null,
    val session: WorkoutSessionEntity? = null,
    val plan: WorkoutPlanEntity? = null,
    val remainingItems: List<ChecklistItemUi> = emptyList(),
    val finishedItems: List<ChecklistItemUi> = emptyList(),
    val availableExercises: List<WorkoutExerciseEntity> = emptyList(),
    val showAddExerciseSheet: Boolean = false,
    val caloriesInput: String = "",
    val isFinishing: Boolean = false
) {
    val totalCount: Int get() = remainingItems.size + finishedItems.size
    val completedCount: Int get() = finishedItems.size
    val remainingCount: Int get() = remainingItems.size
}

data class ActiveWorkoutDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {},
    val onStopWorkoutBle: suspend () -> Unit = {}
) {
    constructor(container: AppContainer) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() },
        onStopWorkoutBle = { container.workoutBleSessionController.stopSession() }
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveWorkoutViewModel(private val deps: ActiveWorkoutDependencies, private val sessionClientUuid: String) :
    ViewModel() {
    constructor(container: AppContainer, sessionClientUuid: String) : this(
        deps = ActiveWorkoutDependencies(container),
        sessionClientUuid = sessionClientUuid
    )

    private val showAddExerciseFlow = MutableStateFlow(false)
    private val caloriesInputFlow = MutableStateFlow("")
    private val isFinishingFlow = MutableStateFlow(false)
    private var caloriesSeeded = false

    private val _uiState = MutableStateFlow(ActiveWorkoutUiState())
    val uiState: StateFlow<ActiveWorkoutUiState> = _uiState.asStateFlow()

    init {
        observe()
    }

    private fun observe() {
        viewModelScope.launch {
            deps.profileDao.observeProfiles()
                .map { profiles -> profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull() }
                .distinctUntilChanged()
                .flatMapLatest { profile ->
                    if (profile == null) {
                        flowOf(ActiveWorkoutUiState(loaded = true))
                    } else {
                        val userId = profile.userId
                        val dataFlow = combine(
                            deps.workoutDao.observeSessions(userId),
                            deps.workoutDao.observeSessionItems(userId, sessionClientUuid),
                            deps.workoutDao.observeSetsForSession(userId, sessionClientUuid),
                            deps.workoutDao.observeExercises(userId),
                            deps.workoutDao.observePlans(userId)
                        ) { sessions, items, sets, exercises, plans ->
                            SessionDataBundle(sessions, items, sets, exercises, plans)
                        }

                        combine(
                            dataFlow,
                            deps.workoutDao.observeAllPlanItems(userId),
                            showAddExerciseFlow,
                            caloriesInputFlow,
                            isFinishingFlow
                        ) { bundle, allPlanItems, showAdd, caloriesInput, finishing ->
                            val session = bundle.sessions.firstOrNull { it.clientUuid == sessionClientUuid }
                            val plan = session?.planClientUuid?.let { uuid ->
                                bundle.plans.firstOrNull { it.clientUuid == uuid }
                            }
                            if (session != null && !caloriesSeeded && session.caloriesBurned != null) {
                                caloriesSeeded = true
                                caloriesInputFlow.value = session.caloriesBurned.toInt().toString()
                            }

                            val exByUuid = bundle.exercises.associateBy { it.clientUuid }
                            val planItemsByUuid = allPlanItems.associateBy { it.clientUuid }
                            val setsByItemUuid = bundle.sets.groupBy { it.sessionItemClientUuid }

                            val uiItems = bundle.items.map { item ->
                                ChecklistItemUi(
                                    sessionItem = item,
                                    exercise = exByUuid[item.exerciseClientUuid],
                                    planItem = item.planItemClientUuid?.let { planItemsByUuid[it] },
                                    loggedSetsCount = setsByItemUuid[item.clientUuid]?.size ?: 0
                                )
                            }

                            ActiveWorkoutUiState(
                                loaded = true,
                                activeUserId = userId,
                                session = session,
                                plan = plan,
                                remainingItems = uiItems.filter { !it.isDone }
                                    .sortedBy { it.sessionItem.plannedOrder },
                                finishedItems = uiItems.filter { it.isDone }
                                    .sortedBy { it.sessionItem.executionOrder ?: it.sessionItem.plannedOrder },
                                availableExercises = bundle.exercises.filter { !it.isArchived },
                                showAddExerciseSheet = showAdd,
                                caloriesInput = caloriesInput,
                                isFinishing = finishing
                            )
                        }
                    }
                }
                .collect { _uiState.value = it }
        }
    }

    fun setShowAddExerciseSheet(show: Boolean) {
        showAddExerciseFlow.value = show
    }

    fun updateCaloriesInput(value: String) {
        caloriesInputFlow.value = value.filter { it.isDigit() }
    }

    /**
     * Transitions [item] to `in_progress`, stamping `startedTsUtc` and the next sequential
     * `executionOrder` if not yet assigned.
     */
    fun selectItem(item: WorkoutSessionItemEntity, onReady: (WorkoutSessionItemEntity) -> Unit = {}) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val allItems = deps.workoutDao.getSessionItems(userId, sessionClientUuid)
            val nextExecOrder = (allItems.mapNotNull { it.executionOrder }.maxOrNull() ?: 0) + 1
            val updated = item.copy(
                status = "in_progress",
                startedTsUtc = item.startedTsUtc ?: now,
                executionOrder = item.executionOrder ?: nextExecOrder,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSessionItems(listOf(updated))
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                onReady(updated)
            }
        }
    }

    fun markItemCompleted(item: WorkoutSessionItemEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val allItems = deps.workoutDao.getSessionItems(userId, sessionClientUuid)
            val nextExecOrder = (allItems.mapNotNull { it.executionOrder }.maxOrNull() ?: 0) + 1
            val updated = item.copy(
                status = "completed",
                startedTsUtc = item.startedTsUtc ?: now,
                completedTsUtc = now,
                executionOrder = item.executionOrder ?: nextExecOrder,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSessionItems(listOf(updated))
            deps.onTriggerSync()
        }
    }

    fun skipItem(item: WorkoutSessionItemEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val updated = item.copy(
                status = "skipped",
                completedTsUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSessionItems(listOf(updated))
            deps.onTriggerSync()
        }
    }

    fun reopenItem(item: WorkoutSessionItemEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val updated = item.copy(
                status = "pending",
                completedTsUtc = null,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSessionItems(listOf(updated))
            deps.onTriggerSync()
        }
    }

    fun addAdHocExercise(exercise: WorkoutExerciseEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val allItems = deps.workoutDao.getSessionItems(userId, sessionClientUuid)
            val nextPlannedOrder = (allItems.maxOfOrNull { it.plannedOrder } ?: 0) + 1
            val itemType = if (exercise.muscleGroup == "cardio" || exercise.equipmentType == "cardio") {
                "cardio"
            } else {
                "strength"
            }
            val newItem = WorkoutSessionItemEntity(
                userId = userId,
                clientUuid = UUID.randomUUID().toString(),
                sessionClientUuid = sessionClientUuid,
                exerciseClientUuid = exercise.clientUuid,
                planItemClientUuid = null,
                itemType = itemType,
                status = "pending",
                plannedOrder = nextPlannedOrder,
                executionOrder = null,
                createdUtc = now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSessionItems(listOf(newItem))
            deps.onTriggerSync()
            showAddExerciseFlow.value = false
        }
    }

    fun finishSession(onFinished: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val session = state.session ?: return
        if (state.isFinishing) return

        isFinishingFlow.value = true
        viewModelScope.launch(deps.dispatchers.io) {
            deps.onStopWorkoutBle()
            val now = deps.clock.nowEpochSeconds()
            val hrSamples = deps.workoutDao.getHrSamplesForSession(userId, sessionClientUuid)
            val bpms = hrSamples.map { it.bpm }.filter { it > 0 }

            val manualCalories = caloriesInputFlow.value.toDoubleOrNull()?.takeIf { it > 0.0 }
            val durationSec = (now - session.startTsUtc).toInt().coerceAtLeast(0)

            val updatedSession = session.copy(
                endTsUtc = now,
                activeDurationSec = durationSec,
                caloriesBurned = manualCalories ?: session.caloriesBurned,
                caloriesSource = if (manualCalories != null) "manual" else session.caloriesSource,
                avgHrBpm = if (bpms.isNotEmpty()) bpms.average().toInt() else session.avgHrBpm,
                maxHrBpm = bpms.maxOrNull() ?: session.maxHrBpm,
                minHrBpm = bpms.minOrNull() ?: session.minHrBpm,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )

            deps.workoutDao.upsertSession(updatedSession)
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                isFinishingFlow.value = false
                onFinished()
            }
        }
    }

    private data class SessionDataBundle(
        val sessions: List<WorkoutSessionEntity>,
        val items: List<WorkoutSessionItemEntity>,
        val sets: List<WorkoutSetEntity>,
        val exercises: List<WorkoutExerciseEntity>,
        val plans: List<WorkoutPlanEntity>
    )
}
