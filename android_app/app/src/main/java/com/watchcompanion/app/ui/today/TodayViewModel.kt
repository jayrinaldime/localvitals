package com.watchcompanion.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.BleSyncResult
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.HelioTelemetryDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.BodyMetricsCalculator
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.domain.DayInputs
import com.watchcompanion.app.domain.DaySummary
import com.watchcompanion.app.domain.DaySummaryBuilder
import com.watchcompanion.app.domain.HelioConfigHelpers
import com.watchcompanion.app.domain.HelioReadinessSummary
import com.watchcompanion.app.domain.UnitSystem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

data class BodySnapshot(
    val weight: BodyWeightEntity,
    val unitSystem: UnitSystem,
    val bmi: Double?,
    val bmiCategory: BmiCategory?,
    val delta30dKg: Double?
)

data class NotePreview(val tags: List<String>, val snippet: String)

data class TodayUiState(
    val loaded: Boolean = false,
    val profileName: String? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val selectedDate: LocalDate = LocalDate.now(),
    val todayDate: LocalDate = LocalDate.now(),
    val isToday: Boolean = true,
    val summary: DaySummary = DaySummary(),
    val isEmpty: Boolean = true,
    val body: BodySnapshot? = null,
    val notePreview: NotePreview? = null,
    val serverConfigured: Boolean = false,
    val watchPaired: Boolean = false,
    val pendingChanges: Int = 0,
    val showOfflineStrip: Boolean = false,
    val isRefreshing: Boolean = false,
    val stepsGoal: Int = AppPreferences.DEFAULT_DAILY_STEPS_GOAL,
    val helioReadiness: HelioReadinessSummary? = null,
    val osaScore: Int? = null,
    val hasHighResHr1m: Boolean = false
)

data class TodayDependencies(
    val dashboardDao: DashboardDao,
    val bodyLogDao: BodyLogDao,
    val dailyNoteDao: DailyNoteDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val pendingCountFlow: Flow<Int>,
    val handoffState: () -> BleHandoffState,
    val syncServer: suspend () -> Unit,
    val syncWatch: suspend () -> BleSyncResult,
    val hasPairedWatch: Flow<Boolean>,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val selectedDateFlow: MutableStateFlow<LocalDate>? = null,
    val helioTelemetryDao: HelioTelemetryDao? = null
) {
    constructor(container: AppContainer) : this(
        dashboardDao = container.database.dashboardDao(),
        bodyLogDao = container.database.bodyLogDao(),
        dailyNoteDao = container.database.dailyNoteDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        pendingCountFlow = container.database.dashboardDao().getPendingCount(),
        handoffState = { container.bleHandoffController.handoffState.value },
        syncServer = { container.syncCoordinator.syncNow() },
        syncWatch = { container.watchBleManager.syncWatch(forceOverride = true) },
        hasPairedWatch = container.preferencesRepository.preferencesFlow.flatMapLatest { p ->
            val uid = p.activeUserId
            if (uid == null) {
                flowOf(false)
            } else {
                container.database.profileDao().observeActiveAssignments(uid).map { it.isNotEmpty() }
            }
        },
        clock = container.clock,
        selectedDateFlow = container.sharedSelectedDate,
        helioTelemetryDao = container.database.helioTelemetryDao()
    )
}

private data class GroupA(
    val rollup: DailyRollupEntity?,
    val energy: List<EnergyScore5mEntity>,
    val hr: List<HeartRate5mEntity>,
    val activity: List<Activity15mEntity>,
    val summaries: List<DailyActivitySummaryEntity>
)

private data class HelioDayBundle(
    val hr1m: List<HeartRate1mEntity> = emptyList(),
    val skinTemp1m: List<SkinTemperature1mEntity> = emptyList(),
    val respRate: List<SleepRespiratoryRateEntity> = emptyList(),
    val readiness: List<DailyReadinessMetricEntity> = emptyList()
)

private data class GroupB(
    val spo2: List<Spo2HourlyEntity>,
    val stress: List<Stress30mEntity>,
    val hrv: List<Hrv30mEntity>,
    val sleep: List<SleepSessionWithSegments>,
    val note: DailyNoteEntity?
)

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val deps: TodayDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(TodayDependencies(container))

    private val selectedDate = deps.selectedDateFlow ?: MutableStateFlow(today())
    private val refreshing = MutableStateFlow(false)
    private val _uiState = MutableStateFlow(TodayUiState(selectedDate = selectedDate.value))
    val uiState: StateFlow<TodayUiState> = _uiState.asStateFlow()

    init {
        observe()
    }

    private fun today(): LocalDate =
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()).atZone(deps.zoneId).toLocalDate()

    private fun observe() {
        val profileFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            Triple(
                prefs,
                profiles.firstOrNull { it.userId == prefs.activeUserId }
                    ?: profiles.firstOrNull { it.isDefault } ?: profiles.firstOrNull(),
                Unit
            )
        }.distinctUntilChanged()

        val contentFlow = profileFlow.flatMapLatest { (prefs, profile, _) ->
            val currentToday = today()
            if (profile == null) {
                flowOf(
                    TodayUiState(
                        loaded = true,
                        selectedDate = selectedDate.value,
                        todayDate = currentToday,
                        isToday = selectedDate.value == currentToday
                    )
                )
            } else {
                selectedDate.flatMapLatest { date ->
                    dayStateFlow(
                        prefs.dailyStepsGoal,
                        profile.userId,
                        profile.displayName,
                        profile.unitSystem,
                        profile.heightCm,
                        date
                    )
                        .combine(
                            flowOf(prefs.localServerUrl.isNotBlank() || prefs.remoteServerUrl.isNotBlank())
                        ) { s, server -> s.copy(serverConfigured = server) }
                }
            }
        }
        viewModelScope.launch {
            combine(
                contentFlow,
                refreshing,
                deps.pendingCountFlow,
                deps.hasPairedWatch
            ) { state, isRefreshing, pending, paired ->
                val offline = deps.handoffState().let {
                    it is BleHandoffState.AwayOffline ||
                        it is BleHandoffState.LocalOnly
                }
                state.copy(
                    isRefreshing = isRefreshing,
                    pendingChanges = pending,
                    watchPaired = paired,
                    showOfflineStrip = pending > 0 && offline
                )
            }.collect { _uiState.value = it }
        }
    }

    @Suppress("LongMethod")
    private fun dayStateFlow(
        stepsGoal: Int,
        userId: Long,
        name: String,
        unitDb: String,
        heightCm: Double?,
        date: LocalDate
    ): Flow<TodayUiState> {
        val d = date.toString()
        val dao = deps.dashboardDao
        val groupA = combine(
            dao.observeDailyRollup(userId, d),
            dao.observeEnergyScores(userId, d),
            dao.observeHeartRate(userId, d),
            dao.observeActivity15m(userId, d),
            dao.observeActivitySummaryRange(userId, d, d)
        ) { rollup, energy, hr, act, summ -> GroupA(rollup, energy, hr, act, summ) }
        val groupB = combine(
            dao.observeSpo2Hourly(userId, d),
            dao.observeStress30m(userId, d),
            dao.observeHrv30m(userId, d),
            dao.observeSleepSessionsRange(userId, d, d),
            deps.dailyNoteDao.observeNote(userId, d)
        ) { spo2, stress, hrv, sleep, note -> GroupB(spo2, stress, hrv, sleep, note) }
        val helioFlow = deps.helioTelemetryDao?.let { hDao ->
            combine(
                hDao.observeHeartRate1m(userId, d),
                hDao.observeSkinTemp1m(userId, d),
                hDao.observeRespRate(userId, d),
                hDao.observeDailyReadiness(userId, d)
            ) { hr1m, temp1m, resp, readiness ->
                HelioDayBundle(hr1m, temp1m, resp, readiness)
            }
        } ?: flowOf(HelioDayBundle())
        return combine(groupA, groupB, deps.bodyLogDao.observeWeightLogs(userId), helioFlow) { a, b, weights, helio ->
            val inputs = DayInputs(
                localDate = d,
                rollup = a.rollup,
                energy = a.energy,
                heartRate = a.hr,
                activity15m = a.activity,
                activitySummaries = a.summaries,
                spo2 = b.spo2,
                stress = b.stress,
                hrv = b.hrv,
                sleep = b.sleep,
                note = b.note,
                stepsGoal = stepsGoal
            )
            val summary = DaySummaryBuilder.build(inputs)
            val readinessRow = helio.readiness.firstOrNull()
            val helioSummary = HelioConfigHelpers.buildReadinessSummary(readinessRow, helio.skinTemp1m, helio.respRate)
                .takeIf { it.hasAnyMetric }
            val note = inputs.note
            val preview = note?.takeIf { it.notes.isNotBlank() || DailyNoteCodec.parseTags(it.tagsJson).isNotEmpty() }
                ?.let { NotePreview(DailyNoteCodec.parseTags(it.tagsJson), it.notes.trim()) }
            val latest = weights.firstOrNull()
            val bodyHeight = heightCm
            val body = latest?.let {
                val bmi = BodyMetricsCalculator.computeBmi(it.weightKg, bodyHeight)
                BodySnapshot(
                    weight = it,
                    unitSystem = UnitSystem.fromDbValue(unitDb),
                    bmi = bmi,
                    bmiCategory = BodyMetricsCalculator.classifyBmi(bmi),
                    delta30dKg = BodyMetricsCalculator.computeWeightDelta30dKg(weights)
                )
            }
            val currentToday = today()
            TodayUiState(
                loaded = true,
                profileName = name,
                unitSystem = UnitSystem.fromDbValue(unitDb),
                selectedDate = date,
                todayDate = currentToday,
                isToday = date == currentToday,
                summary = summary,
                isEmpty = !summary.hasTelemetry && preview == null && latest == null && helioSummary == null,
                body = body,
                notePreview = preview,
                stepsGoal = stepsGoal,
                helioReadiness = helioSummary,
                osaScore = readinessRow?.osaScore,
                hasHighResHr1m = helio.hr1m.isNotEmpty()
            )
        }
    }

    fun stepDate(deltaDays: Long) {
        val next = selectedDate.value.plusDays(deltaDays)
        if (next <= today()) selectedDate.value = next
    }

    fun jumpToToday() {
        selectedDate.value = today()
    }

    fun selectDate(date: LocalDate) {
        if (date <= today()) selectedDate.value = date
    }

    /**
     * Unified pull-to-refresh (Story 7.2): always runs phone Watch BLE sync first (regardless of
     * Home vs. Away), falling back to a server sync when no watch is paired or BLE fails/skips.
     * On a successful BLE sync, `WatchBleManager` triggers `SyncCoordinator` when reachable.
     */
    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                val result = deps.syncWatch()
                if (result !is BleSyncResult.Completed) {
                    deps.syncServer()
                }
            } finally {
                refreshing.value = false
            }
        }
    }
}
