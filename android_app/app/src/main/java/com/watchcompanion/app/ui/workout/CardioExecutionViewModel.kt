package com.watchcompanion.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.LiveWorkoutState
import com.watchcompanion.app.ble.WorkoutBleSessionController
import com.watchcompanion.app.ble.protocol.WorkoutSportType
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.domain.HrZoneCalculator
import com.watchcompanion.app.domain.ZoneDriftDirection
import com.watchcompanion.app.domain.ZoneDriftEvaluation
import com.watchcompanion.app.domain.ZoneDriftMonitor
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

data class CardioExecutionUiState(
    val loaded: Boolean = false,
    val activeUserId: Long? = null,
    val birthYear: Int? = null,
    val maxHr: Int = 190,
    val session: WorkoutSessionEntity? = null,
    val sessionItem: WorkoutSessionItemEntity? = null,
    val exercise: WorkoutExerciseEntity? = null,
    val planItem: WorkoutPlanItemEntity? = null,
    val sportType: Int = WorkoutSportType.RUNNING,
    val liveState: LiveWorkoutState = LiveWorkoutState(),
    val avgHrBpm: Int? = null,
    val maxObservedHrBpm: Int? = null,
    val targetHrZone: Int = 2,
    val driftAlertsEnabled: Boolean = true,
    val driftEvaluation: ZoneDriftEvaluation = ZoneDriftEvaluation(
        currentZone = null,
        targetZone = 2,
        direction = ZoneDriftDirection.IN_ZONE,
        shouldTriggerAlert = false,
        targetRangeBpm = null
    ),
    val caloriesSource: String = "watch",
    val caloriesInput: String = "",
    val distanceInput: String = "",
    val avgSpeedInput: String = "",
    val avgInclineInput: String = "",
    val isSaving: Boolean = false
)

data class CardioExecutionDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val bleController: WorkoutBleSessionController,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {},
    val onDriftAlert: () -> Unit = {}
) {
    constructor(container: AppContainer, onDriftAlert: () -> Unit = {}) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        bleController = container.workoutBleSessionController,
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() },
        onDriftAlert = onDriftAlert
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class CardioExecutionViewModel(
    private val deps: CardioExecutionDependencies,
    private val sessionClientUuid: String,
    private val sessionItemClientUuid: String
) : ViewModel() {
    constructor(
        container: AppContainer,
        sessionClientUuid: String,
        sessionItemClientUuid: String,
        onDriftAlert: () -> Unit = {}
    ) : this(
        deps = CardioExecutionDependencies(container, onDriftAlert),
        sessionClientUuid = sessionClientUuid,
        sessionItemClientUuid = sessionItemClientUuid
    )

    private val driftMonitor = ZoneDriftMonitor()
    private val targetZoneFlow = MutableStateFlow(DEFAULT_TARGET_ZONE)
    private val driftAlertsEnabledFlow = MutableStateFlow(true)
    private val caloriesSourceFlow = MutableStateFlow(SOURCE_WATCH)
    private val caloriesInputFlow = MutableStateFlow("")
    private val distanceInputFlow = MutableStateFlow("")
    private val avgSpeedInputFlow = MutableStateFlow("")
    private val avgInclineInputFlow = MutableStateFlow("")
    private val isSavingFlow = MutableStateFlow(false)

    private var targetZoneSeeded = false
    private var distanceUserEdited = false

    private val _uiState = MutableStateFlow(CardioExecutionUiState())
    val uiState: StateFlow<CardioExecutionUiState> = _uiState.asStateFlow()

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
                        flowOf(CardioExecutionUiState(loaded = true))
                    } else {
                        observeProfileCardioFlow(profile.userId, profile.birthYear)
                    }
                }
                .collect { _uiState.value = it }
        }
    }

    private fun observeProfileCardioFlow(userId: Long, birthYear: Int?) = combine(
        combine(
            deps.workoutDao.observeSessions(userId),
            deps.workoutDao.observeSessionItems(userId, sessionClientUuid),
            deps.workoutDao.observeExercises(userId),
            deps.workoutDao.observeAllPlanItems(userId),
            deps.bleController.state
        ) { sessions, items, exercises, planItems, liveState ->
            val session = sessions.firstOrNull { it.clientUuid == sessionClientUuid }
            val sessionItem = items.firstOrNull { it.clientUuid == sessionItemClientUuid }
            val exercise = sessionItem?.let { item ->
                exercises.firstOrNull { it.clientUuid == item.exerciseClientUuid }
            }
            val planItem = sessionItem?.planItemClientUuid?.let { uuid ->
                planItems.firstOrNull { it.clientUuid == uuid }
            }
            DataBundle(session, sessionItem, exercise, planItem, liveState)
        },
        combine(
            targetZoneFlow,
            driftAlertsEnabledFlow,
            caloriesSourceFlow,
            caloriesInputFlow,
            distanceInputFlow
        ) { targetZone, alertsEnabled, calSource, calInput, distInput ->
            InputBundle(targetZone, alertsEnabled, calSource, calInput, distInput)
        },
        avgSpeedInputFlow,
        avgInclineInputFlow,
        isSavingFlow
    ) { data, inputs, speedInput, inclineInput, saving ->
        buildCardioUiState(userId, birthYear, data, inputs, speedInput, inclineInput, saving)
    }

    private fun buildCardioUiState(
        userId: Long,
        birthYear: Int?,
        data: DataBundle,
        inputs: InputBundle,
        speedInput: String,
        inclineInput: String,
        saving: Boolean
    ): CardioExecutionUiState {
        val maxHr = HrZoneCalculator.computeMaxHr(birthYear)
        syncAutoInputs(data, inputs.caloriesSource)

        val driftEval = driftMonitor.evaluate(
            bpm = data.liveState.bpm,
            targetZone = inputs.targetZone,
            maxHr = maxHr,
            nowEpochSec = deps.clock.nowEpochSeconds(),
            alertsEnabled = inputs.alertsEnabled && data.liveState.isActive && !data.liveState.isPaused
        )
        if (driftEval.shouldTriggerAlert) {
            deps.onDriftAlert()
        }

        val bpms = data.liveState.hrHistory.map { it.bpm }.filter { it > 0 }
        return CardioExecutionUiState(
            loaded = true,
            activeUserId = userId,
            birthYear = birthYear,
            maxHr = maxHr,
            session = data.session,
            sessionItem = data.sessionItem,
            exercise = data.exercise,
            planItem = data.planItem,
            sportType = inferSportType(data.exercise?.name),
            liveState = data.liveState,
            avgHrBpm = if (bpms.isNotEmpty()) bpms.average().toInt() else data.sessionItem?.avgHrBpm,
            maxObservedHrBpm = bpms.maxOrNull() ?: data.sessionItem?.maxHrBpm,
            targetHrZone = inputs.targetZone,
            driftAlertsEnabled = inputs.alertsEnabled,
            driftEvaluation = driftEval,
            caloriesSource = inputs.caloriesSource,
            caloriesInput = caloriesInputFlow.value,
            distanceInput = distanceInputFlow.value,
            avgSpeedInput = speedInput,
            avgInclineInput = inclineInput,
            isSaving = saving
        )
    }

    private fun syncAutoInputs(data: DataBundle, caloriesSource: String) {
        if (!targetZoneSeeded && data.planItem?.targetHrZone != null) {
            targetZoneSeeded = true
            targetZoneFlow.value = data.planItem.targetHrZone.coerceIn(1, 5)
        }
        val watchKcal = data.liveState.watchCaloriesKcal
        val shouldSyncWatchCal = caloriesSource == SOURCE_WATCH &&
            watchKcal != null &&
            (caloriesInputFlow.value.isEmpty() || data.liveState.isActive)
        if (shouldSyncWatchCal) {
            caloriesInputFlow.value = watchKcal.toString()
        }
        val liveDist = data.liveState.distanceM
        val shouldSyncDist = !distanceUserEdited && data.liveState.isActive && liveDist != null
        if (shouldSyncDist && liveDist > 0) {
            distanceInputFlow.value = liveDist.toString()
        }
    }

    fun startLiveHr() {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        deps.bleController.startSession(
            userId = userId,
            sessionClientUuid = sessionClientUuid,
            sportType = state.sportType,
            birthYear = state.birthYear
        )
    }

    fun togglePauseResume() {
        val live = _uiState.value.liveState
        if (!live.isActive) {
            startLiveHr()
            return
        }
        viewModelScope.launch {
            if (live.isPaused) {
                deps.bleController.resumeSession()
            } else {
                deps.bleController.pauseSession()
            }
        }
    }

    fun setTargetHrZone(zone: Int) {
        targetZoneSeeded = true
        targetZoneFlow.value = zone.coerceIn(1, 5)
        driftMonitor.reset()
    }

    fun setDriftAlertsEnabled(enabled: Boolean) {
        driftAlertsEnabledFlow.value = enabled
        if (!enabled) driftMonitor.reset()
    }

    fun selectCaloriesSource(source: String) {
        caloriesSourceFlow.value = source
        if (source == SOURCE_WATCH) {
            _uiState.value.liveState.watchCaloriesKcal?.let { kcal ->
                caloriesInputFlow.value = kcal.toString()
            }
        }
    }

    fun updateCaloriesInput(raw: String) {
        val filtered = raw.filter { it.isDigit() }
        caloriesInputFlow.value = filtered
        if (caloriesSourceFlow.value == SOURCE_WATCH) {
            caloriesSourceFlow.value = SOURCE_TREADMILL
        }
    }

    fun stepCalories(delta: Int) {
        val current = caloriesInputFlow.value.toIntOrNull() ?: 0
        val next = (current + delta).coerceAtLeast(0)
        caloriesInputFlow.value = next.toString()
        if (caloriesSourceFlow.value == SOURCE_WATCH) {
            caloriesSourceFlow.value = SOURCE_TREADMILL
        }
    }

    fun updateDistanceInput(raw: String) {
        distanceUserEdited = true
        distanceInputFlow.value = raw.filter { it.isDigit() }
    }

    fun updateAvgSpeedInput(raw: String) {
        avgSpeedInputFlow.value = raw
    }

    fun updateAvgInclineInput(raw: String) {
        avgInclineInputFlow.value = raw
    }

    fun finishAndSave(onFinished: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val item = state.sessionItem ?: return
        if (state.isSaving) return

        isSavingFlow.value = true
        viewModelScope.launch(deps.dispatchers.io) {
            deps.bleController.stopSession()
            persistCompletedCardio(userId, state, item)
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                isSavingFlow.value = false
                onFinished()
            }
        }
    }

    private suspend fun persistCompletedCardio(
        userId: Long,
        state: CardioExecutionUiState,
        item: WorkoutSessionItemEntity
    ) {
        val now = deps.clock.nowEpochSeconds()
        val hrSamples = deps.workoutDao.getHrSamplesForSession(userId, sessionClientUuid)
        val bpms = hrSamples.map { it.bpm }.filter { it > 0 }
            .ifEmpty { state.liveState.hrHistory.map { it.bpm }.filter { it > 0 } }
        val avgHr = bpms.takeIf { it.isNotEmpty() }?.average()?.toInt() ?: state.avgHrBpm
        val maxHr = bpms.maxOrNull() ?: state.maxObservedHrBpm
        val minHr = bpms.minOrNull()

        val allItems = deps.workoutDao.getSessionItems(userId, sessionClientUuid)
        val nextExecOrder = (allItems.mapNotNull { it.executionOrder }.maxOrNull() ?: 0) + 1
        val completedItem = buildCompletedItem(item, state, now, nextExecOrder, avgHr, maxHr)
        deps.workoutDao.upsertSessionItems(listOf(completedItem))

        state.session?.let { session ->
            deps.workoutDao.upsertSession(
                buildCompletedSession(session, state, completedItem, now, avgHr, maxHr, minHr)
            )
        }
    }

    private fun buildCompletedItem(
        item: WorkoutSessionItemEntity,
        state: CardioExecutionUiState,
        now: Long,
        nextExecOrder: Int,
        avgHr: Int?,
        maxHr: Int?
    ): WorkoutSessionItemEntity {
        val startTs = item.startedTsUtc ?: state.session?.startTsUtc ?: now
        val durationSec = state.liveState.elapsedSec.takeIf { it > 0 } ?: (now - startTs).toInt().coerceAtLeast(0)
        val calories = state.caloriesInput.toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: state.liveState.watchCaloriesKcal?.toDouble()
        val distanceM = state.distanceInput.toIntOrNull()?.takeIf { it > 0 }
            ?: state.liveState.distanceM?.takeIf { it > 0 }
        return item.copy(
            status = "completed",
            startedTsUtc = item.startedTsUtc ?: now,
            completedTsUtc = now,
            executionOrder = item.executionOrder ?: nextExecOrder,
            durationSec = durationSec,
            distanceM = distanceM,
            caloriesBurned = calories,
            avgSpeedKmh = state.avgSpeedInput.toDoubleOrNull()?.takeIf { it > 0.0 },
            avgInclinePct = state.avgInclineInput.toDoubleOrNull(),
            avgHrBpm = avgHr,
            maxHrBpm = maxHr,
            updatedUtc = now,
            syncState = SyncState.PENDING_PUSH
        )
    }

    private fun buildCompletedSession(
        session: WorkoutSessionEntity,
        state: CardioExecutionUiState,
        completedItem: WorkoutSessionItemEntity,
        now: Long,
        avgHr: Int?,
        maxHr: Int?,
        minHr: Int?
    ): WorkoutSessionEntity {
        val calories = completedItem.caloriesBurned
        return session.copy(
            caloriesBurned = calories ?: session.caloriesBurned,
            caloriesSource = if (calories != null) state.caloriesSource else session.caloriesSource,
            distanceM = completedItem.distanceM ?: session.distanceM,
            avgSpeedKmh = completedItem.avgSpeedKmh ?: session.avgSpeedKmh,
            avgInclinePct = completedItem.avgInclinePct ?: session.avgInclinePct,
            avgHrBpm = avgHr ?: session.avgHrBpm,
            maxHrBpm = maxHr ?: session.maxHrBpm,
            minHrBpm = minHr ?: session.minHrBpm,
            updatedUtc = now,
            syncState = SyncState.PENDING_PUSH
        )
    }

    private data class DataBundle(
        val session: WorkoutSessionEntity?,
        val sessionItem: WorkoutSessionItemEntity?,
        val exercise: WorkoutExerciseEntity?,
        val planItem: WorkoutPlanItemEntity?,
        val liveState: LiveWorkoutState
    )

    private data class InputBundle(
        val targetZone: Int,
        val alertsEnabled: Boolean,
        val caloriesSource: String,
        val caloriesInput: String,
        val distanceInput: String
    )

    companion object {
        const val SOURCE_WATCH = "watch"
        const val SOURCE_TREADMILL = "treadmill"
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_ESTIMATED = "estimated"
        private const val DEFAULT_TARGET_ZONE = 2

        fun inferSportType(exerciseName: String?): Int {
            val lower = exerciseName?.lowercase().orEmpty()
            return when {
                "treadmill" in lower || "run" in lower -> WorkoutSportType.RUNNING
                "cycle" in lower || "bike" in lower -> WorkoutSportType.INDOOR_CYCLING
                "elliptical" in lower -> WorkoutSportType.ELLIPTICAL
                "row" in lower -> WorkoutSportType.ROWING
                else -> WorkoutSportType.WORKOUT
            }
        }
    }
}
