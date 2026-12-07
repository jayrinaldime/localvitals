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
import com.watchcompanion.app.domain.WorkoutGoal
import com.watchcompanion.app.domain.WorkoutType
import com.watchcompanion.app.domain.WorkoutUnitConverter
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlanItemDraft(
    val clientUuid: String,
    val exerciseClientUuid: String,
    val exerciseName: String,
    val muscleGroup: String,
    val equipmentType: String,
    val isCardio: Boolean,
    val purpose: String = "",
    val targetSets: Int = 3,
    val targetRepsMin: Int = 8,
    val targetRepsMax: Int = 12,
    val targetWeightDisplay: String = "",
    val restSec: Int = 90,
    val targetDurationMin: Int = 20,
    val targetDistanceM: String = "",
    val targetHrZone: Int? = 2
)

data class WorkoutPlanUiState(
    val loaded: Boolean = false,
    val activeUserId: Long? = null,
    val unitSystem: String = "metric",
    val isEditing: Boolean = false,
    val planClientUuid: String? = null,
    val source: String = "manual",
    val name: String = "",
    val workoutType: WorkoutType = WorkoutType.STRENGTH,
    val goal: WorkoutGoal = WorkoutGoal.HYPERTROPHY,
    val goalDescription: String = "",
    val items: List<PlanItemDraft> = emptyList(),
    val availableExercises: List<WorkoutExerciseEntity> = emptyList(),
    val showExercisePicker: Boolean = false,
    val isSaving: Boolean = false
)

data class WorkoutPlanDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {}
) {
    constructor(container: AppContainer) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() }
    )
}

class WorkoutPlanViewModel(private val deps: WorkoutPlanDependencies, private val planClientUuid: String?) :
    ViewModel() {
    constructor(container: AppContainer, planClientUuid: String?) : this(
        deps = WorkoutPlanDependencies(container),
        planClientUuid = planClientUuid
    )

    private val _uiState = MutableStateFlow(WorkoutPlanUiState(planClientUuid = planClientUuid))
    val uiState: StateFlow<WorkoutPlanUiState> = _uiState.asStateFlow()

    private var originalItemUuids: Set<String> = emptySet()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch(deps.dispatchers.io) {
            val profiles = deps.profileDao.observeProfiles().first()
            val profile = profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull() ?: return@launch
            val exercises = deps.workoutDao.getExercises(profile.userId).filter { !it.isArchived }
            val exByUuid = exercises.associateBy { it.clientUuid }

            val existingPlan = planClientUuid?.let { deps.workoutDao.getPlanByUuid(profile.userId, it) }
            val existingItems = if (existingPlan != null) {
                deps.workoutDao.getPlanItems(profile.userId, existingPlan.clientUuid)
            } else {
                emptyList()
            }
            originalItemUuids = existingItems.map { it.clientUuid }.toSet()

            val unitSystem = profile.unitSystem
            val drafts = existingItems.map { toPlanItemDraft(it, exByUuid[it.exerciseClientUuid], unitSystem) }

            _uiState.value = WorkoutPlanUiState(
                loaded = true,
                activeUserId = profile.userId,
                unitSystem = unitSystem,
                isEditing = existingPlan != null,
                planClientUuid = existingPlan?.clientUuid,
                source = existingPlan?.source ?: "manual",
                name = existingPlan?.name.orEmpty(),
                workoutType = WorkoutType.fromWire(existingPlan?.workoutType),
                goal = WorkoutGoal.fromWire(existingPlan?.goal),
                goalDescription = existingPlan?.goalDescription.orEmpty(),
                items = drafts,
                availableExercises = exercises
            )
        }
    }

    private fun toPlanItemDraft(
        item: WorkoutPlanItemEntity,
        ex: WorkoutExerciseEntity?,
        unitSystem: String
    ): PlanItemDraft {
        val isCardio = ex?.muscleGroup == "cardio" || ex?.equipmentType == "cardio"
        return PlanItemDraft(
            clientUuid = item.clientUuid,
            exerciseClientUuid = item.exerciseClientUuid,
            exerciseName = ex?.name ?: "Exercise",
            muscleGroup = ex?.muscleGroup ?: "general",
            equipmentType = ex?.equipmentType ?: "machine",
            isCardio = isCardio,
            purpose = item.purpose,
            targetSets = item.targetSets ?: 3,
            targetRepsMin = item.targetRepsMin ?: 8,
            targetRepsMax = item.targetRepsMax ?: 12,
            targetWeightDisplay = item.targetWeightKg?.let {
                WorkoutUnitConverter.kgToDisplay(it, unitSystem).toString()
            }.orEmpty(),
            restSec = item.restSec ?: 90,
            targetDurationMin = ((item.targetDurationSec ?: 1200) / 60).coerceAtLeast(1),
            targetDistanceM = item.targetDistanceM?.toString().orEmpty(),
            targetHrZone = item.targetHrZone
        )
    }

    fun updateName(value: String) = _uiState.update { it.copy(name = value) }

    fun updateWorkoutType(type: WorkoutType) = _uiState.update { it.copy(workoutType = type) }

    fun updateGoal(goal: WorkoutGoal) = _uiState.update { it.copy(goal = goal) }

    fun updateGoalDescription(desc: String) = _uiState.update { it.copy(goalDescription = desc) }

    fun setShowExercisePicker(show: Boolean) = _uiState.update { it.copy(showExercisePicker = show) }

    fun addExercise(exercise: WorkoutExerciseEntity) {
        val isCardio = exercise.muscleGroup == "cardio" || exercise.equipmentType == "cardio"
        val draft = PlanItemDraft(
            clientUuid = UUID.randomUUID().toString(),
            exerciseClientUuid = exercise.clientUuid,
            exerciseName = exercise.name,
            muscleGroup = exercise.muscleGroup,
            equipmentType = exercise.equipmentType,
            isCardio = isCardio
        )
        _uiState.update { it.copy(items = it.items + draft, showExercisePicker = false) }
    }

    fun updateItem(index: Int, transform: (PlanItemDraft) -> PlanItemDraft) {
        _uiState.update { state ->
            val mutable = state.items.toMutableList()
            if (index in mutable.indices) {
                mutable[index] = transform(mutable[index])
            }
            state.copy(items = mutable)
        }
    }

    fun moveItemUp(index: Int) {
        if (index <= 0) return
        _uiState.update { state ->
            val mutable = state.items.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index - 1, item)
            state.copy(items = mutable)
        }
    }

    fun moveItemDown(index: Int) {
        _uiState.update { state ->
            if (index < 0 || index >= state.items.lastIndex) return@update state
            val mutable = state.items.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index + 1, item)
            state.copy(items = mutable)
        }
    }

    fun removeItem(index: Int) {
        _uiState.update { state ->
            val mutable = state.items.toMutableList()
            if (index in mutable.indices) {
                mutable.removeAt(index)
            }
            state.copy(items = mutable)
        }
    }

    fun savePlan(onSaved: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val trimmedName = state.name.trim()
        if (trimmedName.isEmpty() || state.isSaving) return

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val planUuid = state.planClientUuid ?: UUID.randomUUID().toString()
            val existing = state.planClientUuid?.let { deps.workoutDao.getPlanByUuid(userId, it) }

            val planEntity = buildPlanEntity(userId, planUuid, state, existing, now)
            val currentItemUuids = state.items.map { it.clientUuid }.toSet()
            val itemsToUpsert = state.items.mapIndexed { idx, draft ->
                val existingItem = deps.workoutDao.getPlanItemByUuid(userId, draft.clientUuid)
                buildPlanItemEntity(userId, planUuid, idx, draft, state.unitSystem, existingItem, now)
            }.toMutableList()

            val deletedItemUuids = originalItemUuids - currentItemUuids
            deletedItemUuids.forEach { removedUuid ->
                deps.workoutDao.getPlanItemByUuid(userId, removedUuid)?.let { existingItem ->
                    itemsToUpsert += existingItem.copy(
                        deletedUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
            }

            deps.workoutDao.upsertPlan(planEntity)
            if (itemsToUpsert.isNotEmpty()) {
                deps.workoutDao.upsertPlanItems(itemsToUpsert)
            }
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                _uiState.update { it.copy(isSaving = false) }
                onSaved()
            }
        }
    }

    private fun buildPlanEntity(
        userId: Long,
        planUuid: String,
        state: WorkoutPlanUiState,
        existing: WorkoutPlanEntity?,
        now: Long
    ): WorkoutPlanEntity = existing?.copy(
        name = state.name.trim(),
        workoutType = state.workoutType.wireValue,
        goal = state.goal.wireValue,
        goalDescription = state.goalDescription.trim(),
        updatedUtc = now,
        syncState = SyncState.PENDING_PUSH
    ) ?: WorkoutPlanEntity(
        userId = userId,
        clientUuid = planUuid,
        name = state.name.trim(),
        workoutType = state.workoutType.wireValue,
        goal = state.goal.wireValue,
        goalDescription = state.goalDescription.trim(),
        source = state.source,
        isActive = true,
        notes = "",
        createdUtc = now,
        updatedUtc = now,
        deletedUtc = null,
        syncState = SyncState.PENDING_PUSH
    )

    @Suppress("LongParameterList")
    private fun buildPlanItemEntity(
        userId: Long,
        planUuid: String,
        index: Int,
        draft: PlanItemDraft,
        unitSystem: String,
        existingItem: WorkoutPlanItemEntity?,
        now: Long
    ): WorkoutPlanItemEntity {
        val weightKg = draft.targetWeightDisplay.toDoubleOrNull()?.let {
            if (it > 0.0) WorkoutUnitConverter.displayToKg(it, unitSystem) else null
        }
        return WorkoutPlanItemEntity(
            userId = userId,
            clientUuid = draft.clientUuid,
            planClientUuid = planUuid,
            exerciseClientUuid = draft.exerciseClientUuid,
            exerciseOrder = index,
            purpose = draft.purpose.trim(),
            targetSets = if (draft.isCardio) null else draft.targetSets,
            targetRepsMin = if (draft.isCardio) null else draft.targetRepsMin,
            targetRepsMax = if (draft.isCardio) null else draft.targetRepsMax,
            targetWeightKg = if (draft.isCardio) null else weightKg,
            restSec = if (draft.isCardio) null else draft.restSec,
            targetDurationSec = if (draft.isCardio) draft.targetDurationMin * 60 else null,
            targetDistanceM = if (draft.isCardio) draft.targetDistanceM.toIntOrNull() else null,
            targetHrZone = if (draft.isCardio) draft.targetHrZone else null,
            notes = existingItem?.notes.orEmpty(),
            createdUtc = existingItem?.createdUtc ?: now,
            updatedUtc = now,
            deletedUtc = null,
            syncState = SyncState.PENDING_PUSH
        )
    }

    fun deletePlan(onDeleted: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val planUuid = state.planClientUuid ?: return

        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val existing = deps.workoutDao.getPlanByUuid(userId, planUuid) ?: return@launch
            val items = deps.workoutDao.getPlanItems(userId, planUuid)
            deps.workoutDao.upsertPlan(
                existing.copy(
                    deletedUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            if (items.isNotEmpty()) {
                deps.workoutDao.upsertPlanItems(
                    items.map {
                        it.copy(
                            deletedUtc = now,
                            updatedUtc = now,
                            syncState = SyncState.PENDING_PUSH
                        )
                    }
                )
            }
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                onDeleted()
            }
        }
    }
}
