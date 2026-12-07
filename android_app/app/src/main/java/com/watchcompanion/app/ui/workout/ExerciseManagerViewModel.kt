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
import com.watchcompanion.app.data.workout.BeginnerExerciseSeeder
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

data class ExerciseSaveInput(
    val existingClientUuid: String? = null,
    val name: String,
    val muscleGroup: String,
    val targetMuscle: String? = null,
    val equipmentType: String,
    val weightBasis: String,
    val machineNotes: String = "",
    val formCues: String = "",
    val demoVideoUrl: String? = null
)

data class ExerciseManagerUiState(
    val activeUserId: Long? = null,
    val exercises: List<WorkoutExerciseEntity> = emptyList(),
    val searchQuery: String = "",
    val selectedMuscleFilter: String? = null,
    val showArchived: Boolean = false,
    val lastSeedAddedCount: Int? = null
)

data class ExerciseManagerDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val beginnerExerciseSeeder: BeginnerExerciseSeeder,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {}
) {
    constructor(container: AppContainer) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        beginnerExerciseSeeder = container.beginnerExerciseSeeder,
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() }
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseManagerViewModel(private val deps: ExerciseManagerDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(ExerciseManagerDependencies(container))

    private val searchFlow = MutableStateFlow("")
    private val muscleFilterFlow = MutableStateFlow<String?>(null)
    private val showArchivedFlow = MutableStateFlow(false)
    private val seedCountFlow = MutableStateFlow<Int?>(null)

    private val _uiState = MutableStateFlow(ExerciseManagerUiState())
    val uiState: StateFlow<ExerciseManagerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            deps.profileDao.observeProfiles()
                .map { profiles -> profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull() }
                .distinctUntilChanged()
                .flatMapLatest { profile ->
                    if (profile == null) {
                        flowOf(ExerciseManagerUiState())
                    } else {
                        combine(
                            deps.workoutDao.observeExercises(profile.userId),
                            searchFlow,
                            muscleFilterFlow,
                            showArchivedFlow,
                            seedCountFlow
                        ) { all, query, muscle, showArchived, seedCount ->
                            val q = query.trim().lowercase()
                            val filtered = all.filter { ex ->
                                (showArchived || !ex.isArchived) &&
                                    (muscle == null || ex.muscleGroup.equals(muscle, ignoreCase = true)) &&
                                    (
                                        q.isEmpty() ||
                                            ex.name.lowercase().contains(q) ||
                                            ex.muscleGroup.lowercase().contains(q) ||
                                            (ex.targetMuscle?.lowercase()?.contains(q) == true) ||
                                            ex.equipmentType.lowercase().contains(q)
                                        )
                            }
                            ExerciseManagerUiState(
                                activeUserId = profile.userId,
                                exercises = filtered,
                                searchQuery = query,
                                selectedMuscleFilter = muscle,
                                showArchived = showArchived,
                                lastSeedAddedCount = seedCount
                            )
                        }
                    }
                }
                .collect { _uiState.value = it }
        }
    }

    fun updateSearch(query: String) {
        searchFlow.value = query
    }

    fun selectMuscleFilter(muscle: String?) {
        muscleFilterFlow.value = muscle
    }

    fun toggleShowArchived() {
        showArchivedFlow.value = !showArchivedFlow.value
    }

    fun clearSeedFeedback() {
        seedCountFlow.value = null
    }

    fun importBeginnerCatalog() {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val added = deps.beginnerExerciseSeeder.seedForUser(userId, onlyWhenEmpty = false)
            seedCountFlow.value = added
            if (added > 0) {
                deps.onTriggerSync()
            }
        }
    }

    fun saveExercise(input: ExerciseSaveInput, onSaved: () -> Unit = {}): Boolean {
        val trimmedName = input.name.trim()
        if (trimmedName.isEmpty()) return false
        if (!WorkoutUrlValidator.isValidDemoVideoUrl(input.demoVideoUrl)) return false

        val userId = _uiState.value.activeUserId ?: return false
        val normalizedUrl = WorkoutUrlValidator.normalizeOptionalUrl(input.demoVideoUrl)

        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val existing = input.existingClientUuid?.let { deps.workoutDao.getExerciseByUuid(userId, it) }
            val entity = if (existing != null) {
                existing.copy(
                    name = trimmedName,
                    muscleGroup = input.muscleGroup,
                    targetMuscle = input.targetMuscle?.trim()?.takeIf { it.isNotEmpty() },
                    equipmentType = input.equipmentType,
                    weightBasis = input.weightBasis,
                    machineNotes = input.machineNotes.trim(),
                    formCues = input.formCues.trim(),
                    demoVideoUrl = normalizedUrl,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            } else {
                WorkoutExerciseEntity(
                    userId = userId,
                    clientUuid = UUID.randomUUID().toString(),
                    name = trimmedName,
                    muscleGroup = input.muscleGroup,
                    targetMuscle = input.targetMuscle?.trim()?.takeIf { it.isNotEmpty() },
                    equipmentType = input.equipmentType,
                    weightBasis = input.weightBasis,
                    machineNotes = input.machineNotes.trim(),
                    formCues = input.formCues.trim(),
                    demoVideoUrl = normalizedUrl,
                    isArchived = false,
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.workoutDao.upsertExercise(entity)
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                onSaved()
            }
        }
        return true
    }

    fun toggleArchive(exercise: WorkoutExerciseEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            deps.workoutDao.upsertExercise(
                exercise.copy(
                    userId = userId,
                    isArchived = !exercise.isArchived,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerSync()
        }
    }

    fun deleteExercise(exercise: WorkoutExerciseEntity) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            deps.workoutDao.upsertExercise(
                exercise.copy(
                    userId = userId,
                    deletedUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerSync()
        }
    }
}
