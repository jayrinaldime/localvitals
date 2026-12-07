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
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import com.watchcompanion.app.domain.LastTimeProgressionSummary
import com.watchcompanion.app.domain.RestTimerController
import com.watchcompanion.app.domain.RestTimerState
import com.watchcompanion.app.domain.StrengthProgressionHelper
import com.watchcompanion.app.domain.WorkoutUnitConverter
import com.watchcompanion.app.domain.WorkoutUrlValidator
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

data class StrengthExecutionUiState(
    val loaded: Boolean = false,
    val activeUserId: Long? = null,
    val unitSystem: String = "metric",
    val sessionItem: WorkoutSessionItemEntity? = null,
    val exercise: WorkoutExerciseEntity? = null,
    val planItem: WorkoutPlanItemEntity? = null,
    val sets: List<WorkoutSetEntity> = emptyList(),
    val lastTimeSummary: LastTimeProgressionSummary? = null,
    val liveVolumeKg: Double = 0.0,
    val restTimer: RestTimerState = RestTimerState(),
    val isMarkingFinished: Boolean = false
) {
    val validDemoUrl: String?
        get() = exercise?.demoVideoUrl
            ?.let { WorkoutUrlValidator.normalizeOptionalUrl(it) }
            ?.takeIf { WorkoutUrlValidator.isValidDemoVideoUrl(it) }
}

data class StrengthExecutionDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {},
    val onRestTimerComplete: () -> Unit = {}
) {
    constructor(container: AppContainer, onRestTimerComplete: () -> Unit = {}) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() },
        onRestTimerComplete = onRestTimerComplete
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class StrengthExecutionViewModel(
    private val deps: StrengthExecutionDependencies,
    private val sessionClientUuid: String,
    private val sessionItemClientUuid: String
) : ViewModel() {
    constructor(
        container: AppContainer,
        sessionClientUuid: String,
        sessionItemClientUuid: String,
        onRestTimerComplete: () -> Unit = {}
    ) : this(
        deps = StrengthExecutionDependencies(container, onRestTimerComplete),
        sessionClientUuid = sessionClientUuid,
        sessionItemClientUuid = sessionItemClientUuid
    )

    val restTimerController = RestTimerController(
        scope = viewModelScope,
        onComplete = deps.onRestTimerComplete
    )

    private val lastTimeFlow = MutableStateFlow<LastTimeProgressionSummary?>(null)
    private val isMarkingFinishedFlow = MutableStateFlow(false)
    private var initialSeedChecked = false
    private var lastLoadedExerciseUuid: String? = null

    private val _uiState = MutableStateFlow(StrengthExecutionUiState())
    val uiState: StateFlow<StrengthExecutionUiState> = _uiState.asStateFlow()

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
                        flowOf(StrengthExecutionUiState(loaded = true))
                    } else {
                        val userId = profile.userId
                        val unitSystem = profile.unitSystem
                        val baseFlow = combine(
                            deps.workoutDao.observeSessionItems(userId, sessionClientUuid),
                            deps.workoutDao.observeExercises(userId),
                            deps.workoutDao.observeAllPlanItems(userId),
                            deps.workoutDao.observeSetsForSessionItem(userId, sessionItemClientUuid)
                        ) { items, exercises, planItems, sets ->
                            val sessionItem = items.firstOrNull { it.clientUuid == sessionItemClientUuid }
                            val exercise = sessionItem?.let { item ->
                                exercises.firstOrNull { it.clientUuid == item.exerciseClientUuid }
                            }
                            val planItem = sessionItem?.planItemClientUuid?.let { planItemUuid ->
                                planItems.firstOrNull { it.clientUuid == planItemUuid }
                            }
                            QuadBundle(sessionItem, exercise, planItem, sets)
                        }

                        combine(
                            baseFlow,
                            lastTimeFlow,
                            restTimerController.state,
                            isMarkingFinishedFlow
                        ) { bundle, lastTime, restState, finishing ->
                            val ex = bundle.exercise
                            if (ex != null && ex.clientUuid != lastLoadedExerciseUuid) {
                                lastLoadedExerciseUuid = ex.clientUuid
                                loadLastTimeAndSeedIfNeeded(
                                    userId = userId,
                                    unitSystem = unitSystem,
                                    exercise = ex,
                                    planItem = bundle.planItem,
                                    currentSets = bundle.sets
                                )
                            } else if (ex != null && !initialSeedChecked && bundle.sets.isEmpty()) {
                                loadLastTimeAndSeedIfNeeded(
                                    userId = userId,
                                    unitSystem = unitSystem,
                                    exercise = ex,
                                    planItem = bundle.planItem,
                                    currentSets = bundle.sets
                                )
                            }

                            val volumeKg = StrengthProgressionHelper.computeTotalVolumeKg(
                                sets = bundle.sets,
                                weightBasis = ex?.weightBasis ?: "total",
                                completedOnly = true
                            )
                            StrengthExecutionUiState(
                                loaded = true,
                                activeUserId = userId,
                                unitSystem = unitSystem,
                                sessionItem = bundle.sessionItem,
                                exercise = ex,
                                planItem = bundle.planItem,
                                sets = bundle.sets.sortedBy { it.setNumber },
                                lastTimeSummary = lastTime,
                                liveVolumeKg = volumeKg,
                                restTimer = restState,
                                isMarkingFinished = finishing
                            )
                        }
                    }
                }
                .collect { _uiState.value = it }
        }
    }

    private fun loadLastTimeAndSeedIfNeeded(
        userId: Long,
        unitSystem: String,
        exercise: WorkoutExerciseEntity,
        planItem: WorkoutPlanItemEntity?,
        currentSets: List<WorkoutSetEntity>
    ) {
        viewModelScope.launch(deps.dispatchers.io) {
            val completedSessions = deps.workoutDao.getCompletedSessions(userId)
            val exerciseSets = deps.workoutDao.getSetsForExercise(userId, exercise.clientUuid)
            val summary = StrengthProgressionHelper.buildLastTimeSummary(
                completedSessions = completedSessions,
                exerciseSets = exerciseSets,
                currentSessionUuid = sessionClientUuid,
                weightBasis = exercise.weightBasis,
                unitSystem = unitSystem,
                targetSets = planItem?.targetSets,
                targetRepsMax = planItem?.targetRepsMax
            )
            lastTimeFlow.value = summary

            if (!initialSeedChecked && currentSets.isEmpty()) {
                initialSeedChecked = true
                val existingDbSets = deps.workoutDao.getSetsForSessionItem(userId, sessionItemClientUuid)
                if (existingDbSets.isEmpty()) {
                    val count = (planItem?.targetSets ?: DEFAULT_INITIAL_SETS).coerceIn(1, MAX_INITIAL_SETS)
                    val defaultWeight = planItem?.targetWeightKg
                        ?: summary?.sets?.firstOrNull()?.weightKg
                        ?: 0.0
                    val isTimed = planItem?.targetDurationSec != null && planItem.targetRepsMin == null
                    val defaultReps = if (isTimed) {
                        null
                    } else {
                        planItem?.targetRepsMin ?: summary?.sets?.firstOrNull()?.reps ?: DEFAULT_REPS
                    }
                    val defaultDuration = if (isTimed) planItem?.targetDurationSec else null
                    val now = deps.clock.nowEpochSeconds()

                    val seeded = (1..count).map { setNum ->
                        WorkoutSetEntity(
                            userId = userId,
                            clientUuid = UUID.randomUUID().toString(),
                            sessionClientUuid = sessionClientUuid,
                            sessionItemClientUuid = sessionItemClientUuid,
                            exerciseClientUuid = exercise.clientUuid,
                            setNumber = setNum,
                            setType = "working",
                            weightKg = defaultWeight,
                            reps = defaultReps,
                            durationSec = defaultDuration,
                            restSec = planItem?.restSec,
                            createdUtc = now,
                            updatedUtc = now,
                            syncState = SyncState.PENDING_PUSH
                        )
                    }
                    deps.workoutDao.upsertSets(seeded)
                }
            } else {
                initialSeedChecked = true
            }
        }
    }

    fun addSet() {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val exercise = state.exercise ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val newSet = buildNextSetEntity(userId, exercise.clientUuid, state, deps.clock.nowEpochSeconds())
            deps.workoutDao.upsertSets(listOf(newSet))
            deps.onTriggerSync()
        }
    }

    private fun buildNextSetEntity(
        userId: Long,
        exerciseClientUuid: String,
        state: StrengthExecutionUiState,
        now: Long
    ): WorkoutSetEntity {
        val lastSet = state.sets.maxByOrNull { it.setNumber }
        val planItem = state.planItem
        val isTimed = lastSet?.let { it.reps == null && it.durationSec != null }
            ?: (planItem?.targetDurationSec != null && planItem.targetRepsMin == null)
        val defaultReps = lastSet?.reps ?: planItem?.targetRepsMin ?: DEFAULT_REPS
        val defaultDuration = lastSet?.durationSec ?: planItem?.targetDurationSec ?: DEFAULT_TIMED_SEC
        return WorkoutSetEntity(
            userId = userId,
            clientUuid = UUID.randomUUID().toString(),
            sessionClientUuid = sessionClientUuid,
            sessionItemClientUuid = sessionItemClientUuid,
            exerciseClientUuid = exerciseClientUuid,
            setNumber = (lastSet?.setNumber ?: 0) + 1,
            setType = "working",
            weightKg = lastSet?.weightKg ?: planItem?.targetWeightKg ?: 0.0,
            reps = if (isTimed) null else defaultReps,
            durationSec = if (isTimed) defaultDuration else null,
            restSec = planItem?.restSec,
            createdUtc = now,
            updatedUtc = now,
            syncState = SyncState.PENDING_PUSH
        )
    }

    fun cycleSetType(setClientUuid: String) {
        updateSet(setClientUuid) { set ->
            val idx = SET_TYPES.indexOf(set.setType)
            val nextType = SET_TYPES[(idx + 1) % SET_TYPES.size]
            set.copy(setType = nextType)
        }
    }

    fun updateSetWeightDisplay(setClientUuid: String, displayWeight: Double) {
        val unitSystem = _uiState.value.unitSystem
        val kg = WorkoutUnitConverter.displayToKg(displayWeight.coerceAtLeast(0.0), unitSystem)
        updateSet(setClientUuid) { it.copy(weightKg = kg) }
    }

    fun stepSetWeight(setClientUuid: String, deltaDisplay: Double) {
        val unitSystem = _uiState.value.unitSystem
        updateSet(setClientUuid) { set ->
            val currentDisplay = WorkoutUnitConverter.kgToDisplay(set.weightKg, unitSystem)
            val nextDisplay = (currentDisplay + deltaDisplay).coerceAtLeast(0.0)
            set.copy(weightKg = WorkoutUnitConverter.displayToKg(nextDisplay, unitSystem))
        }
    }

    fun updateSetReps(setClientUuid: String, reps: Int?) {
        updateSet(setClientUuid) { it.copy(reps = reps?.coerceAtLeast(0), durationSec = null) }
    }

    fun stepSetReps(setClientUuid: String, delta: Int) {
        updateSet(setClientUuid) { set ->
            val next = ((set.reps ?: 0) + delta).coerceAtLeast(0)
            set.copy(reps = next, durationSec = null)
        }
    }

    fun updateSetDurationSec(setClientUuid: String, durationSec: Int?) {
        updateSet(setClientUuid) { it.copy(durationSec = durationSec?.coerceAtLeast(0), reps = null) }
    }

    fun stepSetDuration(setClientUuid: String, deltaSec: Int) {
        updateSet(setClientUuid) { set ->
            val next = ((set.durationSec ?: 0) + deltaSec).coerceAtLeast(0)
            set.copy(durationSec = next, reps = null)
        }
    }

    fun toggleTimedMode(setClientUuid: String) {
        updateSet(setClientUuid) { set ->
            if (set.durationSec != null && set.reps == null) {
                set.copy(reps = DEFAULT_REPS, durationSec = null)
            } else {
                set.copy(reps = null, durationSec = DEFAULT_TIMED_SEC)
            }
        }
    }

    fun updateSetRpe(setClientUuid: String, rpe: Double?) {
        updateSet(setClientUuid) { it.copy(rpe = rpe?.coerceIn(1.0, 10.0)) }
    }

    fun updateSetNotes(setClientUuid: String, notes: String) {
        updateSet(setClientUuid) { it.copy(notes = notes) }
    }

    fun toggleSetCompleted(setClientUuid: String) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val target = state.sets.firstOrNull { it.clientUuid == setClientUuid } ?: return
        val wasCompleted = target.completedTsUtc != null
        val restSec = state.planItem?.restSec ?: RestTimerController.DEFAULT_REST_SEC

        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val updated = target.copy(
                completedTsUtc = if (wasCompleted) null else now,
                restSec = if (!wasCompleted) restSec else target.restSec,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSets(listOf(updated))
            deps.onTriggerSync()
            if (!wasCompleted) {
                withContext(deps.dispatchers.main) {
                    restTimerController.start(restSec)
                }
            }
        }
    }

    fun deleteSet(setClientUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val existing = deps.workoutDao.getSetByUuid(userId, setClientUuid) ?: return@launch
            val now = deps.clock.nowEpochSeconds()
            deps.workoutDao.upsertSets(
                listOf(
                    existing.copy(
                        deletedUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            )
            deps.onTriggerSync()
        }
    }

    fun addRestSeconds(deltaSec: Int = RestTimerController.DEFAULT_ADD_SEC) {
        restTimerController.addSeconds(deltaSec)
    }

    fun skipRestTimer() {
        restTimerController.skip()
    }

    fun markExerciseFinished(onFinished: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val item = state.sessionItem ?: return
        if (state.isMarkingFinished) return

        isMarkingFinishedFlow.value = true
        restTimerController.skip()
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
            withContext(deps.dispatchers.main) {
                isMarkingFinishedFlow.value = false
                onFinished()
            }
        }
    }

    private fun updateSet(setClientUuid: String, transform: (WorkoutSetEntity) -> WorkoutSetEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val existing = deps.workoutDao.getSetByUuid(userId, setClientUuid) ?: return@launch
            val now = deps.clock.nowEpochSeconds()
            val updated = transform(existing).copy(
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.workoutDao.upsertSets(listOf(updated))
        }
    }

    private data class QuadBundle(
        val sessionItem: WorkoutSessionItemEntity?,
        val exercise: WorkoutExerciseEntity?,
        val planItem: WorkoutPlanItemEntity?,
        val sets: List<WorkoutSetEntity>
    )

    companion object {
        private const val DEFAULT_INITIAL_SETS = 3
        private const val MAX_INITIAL_SETS = 8
        private const val DEFAULT_REPS = 10
        private const val DEFAULT_TIMED_SEC = 45
        private val SET_TYPES = listOf("working", "warmup", "drop", "failure")
    }
}
