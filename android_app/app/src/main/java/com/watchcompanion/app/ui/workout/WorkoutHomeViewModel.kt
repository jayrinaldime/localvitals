package com.watchcompanion.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.workout.BeginnerExerciseSeeder
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.domain.ReadinessNudge
import com.watchcompanion.app.domain.ReadinessNudgeEvaluator
import com.watchcompanion.app.domain.ResolvedDaySchedule
import com.watchcompanion.app.domain.WorkoutScheduleResolver
import com.watchcompanion.app.domain.WorkoutType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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

data class WeekDayPreview(
    val date: LocalDate,
    val dayOfWeek: Int,
    val label: String,
    val isToday: Boolean,
    val isSelected: Boolean,
    val isDateOverride: Boolean,
    val isRestDay: Boolean,
    val planName: String?,
    val workoutType: String?
)

data class PlanItemPreview(
    val item: WorkoutPlanItemEntity,
    val exerciseName: String,
    val muscleGroup: String,
    val equipmentType: String
)

data class ActiveSessionSummary(
    val sessionClientUuid: String,
    val title: String,
    val workoutType: String,
    val completedCount: Int,
    val totalCount: Int,
    val startTsUtc: Long
)

data class WorkoutHomeUiState(
    val loaded: Boolean = false,
    val activeUserId: Long? = null,
    val unitSystem: String = "metric",
    val todayDate: LocalDate = LocalDate.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val weekDays: List<WeekDayPreview> = emptyList(),
    val resolvedSchedule: ResolvedDaySchedule = ResolvedDaySchedule(
        date = LocalDate.now(),
        isDateOverride = false,
        isRestDay = true,
        slots = emptyList()
    ),
    val selectedPlanItems: List<PlanItemPreview> = emptyList(),
    val activeSession: ActiveSessionSummary? = null,
    val readinessNudge: ReadinessNudge? = null,
    val isNudgeDismissed: Boolean = false,
    val isEditSplitMode: Boolean = false,
    val plans: List<WorkoutPlanEntity> = emptyList(),
    val exercisesCount: Int = 0,
    val recentSessions: List<WorkoutSessionEntity> = emptyList()
)

data class WorkoutHomeDependencies(
    val profileDao: ProfileDao,
    val workoutDao: WorkoutDao,
    val dashboardDao: DashboardDao,
    val dailyNoteDao: DailyNoteDao,
    val beginnerExerciseSeeder: BeginnerExerciseSeeder,
    val clock: Clock,
    val dispatchers: CoroutineDispatchers,
    val onTriggerSync: () -> Unit = {},
    val selectedDateFlow: MutableStateFlow<LocalDate>? = null
) {
    constructor(container: AppContainer) : this(
        profileDao = container.database.profileDao(),
        workoutDao = container.database.workoutDao(),
        dashboardDao = container.database.dashboardDao(),
        dailyNoteDao = container.database.dailyNoteDao(),
        beginnerExerciseSeeder = container.beginnerExerciseSeeder,
        clock = container.clock,
        dispatchers = container.dispatchers,
        onTriggerSync = { container.syncCoordinator.triggerForegroundSync() },
        selectedDateFlow = container.sharedSelectedDate
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutHomeViewModel(private val deps: WorkoutHomeDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(WorkoutHomeDependencies(container))

    private val initialToday: LocalDate = LocalDate.ofInstant(
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()),
        ZoneId.systemDefault()
    )
    private val selectedDateFlow = deps.selectedDateFlow ?: MutableStateFlow(initialToday)
    private val nudgeDismissedFlow = MutableStateFlow(false)
    private val editSplitModeFlow = MutableStateFlow(false)

    private val _uiState = MutableStateFlow(
        WorkoutHomeUiState(todayDate = initialToday, selectedDate = initialToday)
    )
    val uiState: StateFlow<WorkoutHomeUiState> = _uiState.asStateFlow()

    init {
        observeState()
    }

    private fun observeState() {
        viewModelScope.launch {
            var lastSeededUserId: Long? = null
            deps.profileDao.observeProfiles()
                .map { profiles -> profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull() }
                .distinctUntilChanged()
                .flatMapLatest { profile ->
                    if (profile == null) {
                        flowOf(WorkoutHomeUiState(loaded = true, todayDate = initialToday, selectedDate = initialToday))
                    } else {
                        if (lastSeededUserId != profile.userId) {
                            lastSeededUserId = profile.userId
                            withContext(deps.dispatchers.io) {
                                deps.beginnerExerciseSeeder.seedForUser(profile.userId, onlyWhenEmpty = true)
                            }
                        }
                        buildUserStateFlow(profile.userId, profile.unitSystem)
                    }
                }
                .collect { state ->
                    _uiState.value = state
                }
        }
    }

    private fun buildUserStateFlow(userId: Long, unitSystem: String): Flow<WorkoutHomeUiState> {
        val today = LocalDate.ofInstant(
            Instant.ofEpochSecond(deps.clock.nowEpochSeconds()),
            ZoneId.systemDefault()
        )
        val rollupsStart = today.minusDays(30).toString()
        val rollupsEnd = today.toString()

        val coreDataFlow = combine(
            deps.workoutDao.observePlans(userId),
            deps.workoutDao.observeAllPlanItems(userId),
            deps.workoutDao.observeExercises(userId),
            deps.workoutDao.observeSchedule(userId),
            deps.workoutDao.observeSessions(userId)
        ) { plans, planItems, exercises, schedules, sessions ->
            WorkoutCoreBundle(plans, planItems, exercises, schedules, sessions)
        }

        val activeSessionFlow = deps.workoutDao.observeActiveSession(userId).flatMapLatest { session ->
            if (session == null) {
                flowOf(null)
            } else {
                deps.workoutDao.observeSessionItems(userId, session.clientUuid).combine(flowOf(session)) { items, s ->
                    val completed = items.count { it.status == "completed" || it.status == "skipped" }
                    ActiveSessionSummary(
                        sessionClientUuid = s.clientUuid,
                        title = s.title.ifBlank { s.workoutType.replaceFirstChar { c -> c.uppercase() } },
                        workoutType = s.workoutType,
                        completedCount = completed,
                        totalCount = items.size,
                        startTsUtc = s.startTsUtc
                    )
                }
            }
        }

        val recoveryFlow = combine(
            deps.dashboardDao.observeDailyRollupsRange(userId, rollupsStart, rollupsEnd),
            deps.dailyNoteDao.observeNote(userId, today.toString())
        ) { rollups, note ->
            RecoveryBundle(rollups, note)
        }

        return combine(
            coreDataFlow,
            activeSessionFlow,
            recoveryFlow,
            selectedDateFlow,
            nudgeDismissedFlow,
            editSplitModeFlow
        ) { arr ->
            mapToHomeUiState(
                userId = userId,
                unitSystem = unitSystem,
                today = today,
                core = arr[0] as WorkoutCoreBundle,
                activeSession = arr[1] as ActiveSessionSummary?,
                recovery = arr[2] as RecoveryBundle,
                selectedDate = arr[3] as LocalDate,
                nudgeDismissed = arr[4] as Boolean,
                editSplit = arr[5] as Boolean
            )
        }
    }

    @Suppress("LongParameterList")
    private fun mapToHomeUiState(
        userId: Long,
        unitSystem: String,
        today: LocalDate,
        core: WorkoutCoreBundle,
        activeSession: ActiveSessionSummary?,
        recovery: RecoveryBundle,
        selectedDate: LocalDate,
        nudgeDismissed: Boolean,
        editSplit: Boolean
    ): WorkoutHomeUiState {
        val plansByUuid = core.plans.associateBy { it.clientUuid }
        val exercisesByUuid = core.exercises.associateBy { it.clientUuid }
        val weekStart = selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekDays = (0..6).map { offset ->
            val date = weekStart.plusDays(offset.toLong())
            val resolved = WorkoutScheduleResolver.resolveForDate(date, core.schedules, plansByUuid)
            val primary = resolved.primaryPlan
            WeekDayPreview(
                date = date,
                dayOfWeek = offset,
                label = date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() },
                isToday = date == today,
                isSelected = date == selectedDate,
                isDateOverride = resolved.isDateOverride,
                isRestDay = resolved.isRestDay,
                planName = primary?.name,
                workoutType = primary?.workoutType
            )
        }

        val resolvedSelected = WorkoutScheduleResolver.resolveForDate(selectedDate, core.schedules, plansByUuid)
        val primaryPlanUuid = resolvedSelected.primaryPlan?.clientUuid
        val planItemsPreview = if (primaryPlanUuid != null) {
            core.planItems
                .filter { it.planClientUuid == primaryPlanUuid }
                .sortedBy { it.exerciseOrder }
                .map { item ->
                    val ex = exercisesByUuid[item.exerciseClientUuid]
                    PlanItemPreview(
                        item = item,
                        exerciseName = ex?.name ?: "Exercise",
                        muscleGroup = ex?.muscleGroup ?: "general",
                        equipmentType = ex?.equipmentType ?: "machine"
                    )
                }
        } else {
            emptyList()
        }

        val overrideSleepMin = computeNoteSleepMinutes(recovery.todayNote)
        val nudge = ReadinessNudgeEvaluator.evaluate(
            todayDate = today,
            rollups = recovery.rollups,
            overrideSleepMinutes = overrideSleepMin
        )

        return WorkoutHomeUiState(
            loaded = true,
            activeUserId = userId,
            unitSystem = unitSystem,
            todayDate = today,
            selectedDate = selectedDate,
            weekDays = weekDays,
            resolvedSchedule = resolvedSelected,
            selectedPlanItems = planItemsPreview,
            activeSession = activeSession,
            readinessNudge = nudge,
            isNudgeDismissed = nudgeDismissed,
            isEditSplitMode = editSplit,
            plans = core.plans.filter { it.isActive },
            exercisesCount = core.exercises.count { !it.isArchived },
            recentSessions = core.sessions.filter { it.endTsUtc != null }.take(5)
        )
    }

    fun selectDate(date: LocalDate) {
        selectedDateFlow.value = date
    }

    fun stepDate(deltaDays: Long) {
        selectedDateFlow.value = selectedDateFlow.value.plusDays(deltaDays)
    }

    fun dismissReadinessNudge() {
        nudgeDismissedFlow.value = true
    }

    fun toggleEditSplitMode() {
        editSplitModeFlow.value = !editSplitModeFlow.value
    }

    fun assignWeeklyPlan(dayOfWeek: Int, planClientUuid: String?) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val existing = deps.workoutDao.getSchedules(userId)
                .filter { it.scheduleType == WorkoutScheduleResolver.TYPE_WEEKLY && it.dayOfWeek == dayOfWeek }

            val updated = mutableListOf<WorkoutScheduleEntity>()
            if (existing.isNotEmpty()) {
                val primary = existing.first()
                updated += primary.copy(
                    planClientUuid = planClientUuid,
                    isActive = true,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
                existing.drop(1).forEach { extra ->
                    updated += extra.copy(
                        deletedUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
            } else {
                updated += WorkoutScheduleEntity(
                    userId = userId,
                    clientUuid = UUID.randomUUID().toString(),
                    scheduleType = WorkoutScheduleResolver.TYPE_WEEKLY,
                    dayOfWeek = dayOfWeek,
                    localDate = null,
                    planClientUuid = planClientUuid,
                    slotOrder = 0,
                    isActive = true,
                    notes = "",
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.workoutDao.upsertSchedules(updated)
            deps.onTriggerSync()
        }
    }

    fun assignDateOverride(date: LocalDate, planClientUuid: String?) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = date.toString()
            val existing = deps.workoutDao.getSchedules(userId)
                .filter { it.scheduleType == WorkoutScheduleResolver.TYPE_DATE_OVERRIDE && it.localDate == dateStr }

            val updated = mutableListOf<WorkoutScheduleEntity>()
            if (existing.isNotEmpty()) {
                val primary = existing.first()
                updated += primary.copy(
                    planClientUuid = planClientUuid,
                    isActive = true,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
                existing.drop(1).forEach { extra ->
                    updated += extra.copy(
                        deletedUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
            } else {
                updated += WorkoutScheduleEntity(
                    userId = userId,
                    clientUuid = UUID.randomUUID().toString(),
                    scheduleType = WorkoutScheduleResolver.TYPE_DATE_OVERRIDE,
                    dayOfWeek = null,
                    localDate = dateStr,
                    planClientUuid = planClientUuid,
                    slotOrder = 0,
                    isActive = true,
                    notes = "",
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.workoutDao.upsertSchedules(updated)
            deps.onTriggerSync()
        }
    }

    fun clearDateOverride(date: LocalDate) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = date.toString()
            val existing = deps.workoutDao.getSchedules(userId)
                .filter { it.scheduleType == WorkoutScheduleResolver.TYPE_DATE_OVERRIDE && it.localDate == dateStr }
            if (existing.isNotEmpty()) {
                val tombstones = existing.map {
                    it.copy(
                        deletedUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
                deps.workoutDao.upsertSchedules(tombstones)
                deps.onTriggerSync()
            }
        }
    }

    fun startScheduledWorkout(planClientUuid: String, onStarted: (String) -> Unit) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val plan = deps.workoutDao.getPlanByUuid(userId, planClientUuid) ?: return@launch
            val planItems = deps.workoutDao.getPlanItems(userId, planClientUuid)
            val exercises = deps.workoutDao.getExercises(userId).associateBy { it.clientUuid }

            val now = deps.clock.nowEpochSeconds()
            val zone = ZoneId.systemDefault()
            val localDate = LocalDate.ofInstant(Instant.ofEpochSecond(now), zone)
            val tzOffsetMin = zone.rules.getOffset(Instant.ofEpochSecond(now)).totalSeconds / 60
            val sessionUuid = UUID.randomUUID().toString()

            val session = WorkoutSessionEntity(
                userId = userId,
                clientUuid = sessionUuid,
                planClientUuid = plan.clientUuid,
                sourceDeviceMac = null,
                localDate = localDate.toString(),
                tzOffsetMin = tzOffsetMin,
                workoutType = plan.workoutType,
                workoutSubtype = if (plan.workoutType == "cardio") "treadmill" else "gym",
                title = plan.name,
                startTsUtc = now,
                endTsUtc = null,
                activeDurationSec = 0,
                caloriesBurned = null,
                caloriesSource = "estimated",
                createdUtc = now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )

            val sessionItems = planItems.mapIndexed { idx, item ->
                val ex = exercises[item.exerciseClientUuid]
                val itemType = if (ex?.muscleGroup == "cardio" || ex?.equipmentType == "cardio") {
                    "cardio"
                } else {
                    "strength"
                }
                WorkoutSessionItemEntity(
                    userId = userId,
                    clientUuid = UUID.randomUUID().toString(),
                    sessionClientUuid = sessionUuid,
                    exerciseClientUuid = item.exerciseClientUuid,
                    planItemClientUuid = item.clientUuid,
                    itemType = itemType,
                    status = "pending",
                    plannedOrder = idx + 1,
                    executionOrder = null,
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }

            deps.workoutDao.startSessionWithItems(session, sessionItems)
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                onStarted(sessionUuid)
            }
        }
    }

    fun startQuickWorkout(workoutType: WorkoutType, title: String, onStarted: (String) -> Unit) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch(deps.dispatchers.io) {
            val now = deps.clock.nowEpochSeconds()
            val zone = ZoneId.systemDefault()
            val localDate = LocalDate.ofInstant(Instant.ofEpochSecond(now), zone)
            val tzOffsetMin = zone.rules.getOffset(Instant.ofEpochSecond(now)).totalSeconds / 60
            val sessionUuid = UUID.randomUUID().toString()

            val session = WorkoutSessionEntity(
                userId = userId,
                clientUuid = sessionUuid,
                planClientUuid = null,
                sourceDeviceMac = null,
                localDate = localDate.toString(),
                tzOffsetMin = tzOffsetMin,
                workoutType = workoutType.wireValue,
                workoutSubtype = if (workoutType == WorkoutType.CARDIO) "treadmill" else "gym",
                title = title,
                startTsUtc = now,
                endTsUtc = null,
                activeDurationSec = 0,
                caloriesBurned = null,
                caloriesSource = "estimated",
                createdUtc = now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )

            deps.workoutDao.startSessionWithItems(session, emptyList())
            deps.onTriggerSync()
            withContext(deps.dispatchers.main) {
                onStarted(sessionUuid)
            }
        }
    }

    private fun computeNoteSleepMinutes(note: DailyNoteEntity?): Int? {
        if (note == null) return null
        val start = DailyNoteCodec.parseHhmm(note.actualSleepStart) ?: return null
        val end = DailyNoteCodec.parseHhmm(note.actualSleepEnd) ?: return null
        val startMin = start.first * 60 + start.second
        val endMin = end.first * 60 + end.second
        val diff = if (endMin > startMin) endMin - startMin else (endMin + 24 * 60) - startMin
        return diff.takeIf { it > 0 }
    }

    private data class WorkoutCoreBundle(
        val plans: List<WorkoutPlanEntity>,
        val planItems: List<WorkoutPlanItemEntity>,
        val exercises: List<WorkoutExerciseEntity>,
        val schedules: List<WorkoutScheduleEntity>,
        val sessions: List<WorkoutSessionEntity>
    )

    private data class RecoveryBundle(val rollups: List<DailyRollupEntity>, val todayNote: DailyNoteEntity?)
}
