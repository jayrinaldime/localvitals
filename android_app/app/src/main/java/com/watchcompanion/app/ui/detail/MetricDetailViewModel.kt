package com.watchcompanion.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.HelioTelemetryDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.prefs.PreferencesRepository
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
import kotlinx.coroutines.launch

data class MetricDetailUiState(
    val metric: MetricType,
    val range: DetailRange,
    val endDate: LocalDate,
    val todayDate: LocalDate = LocalDate.now(),
    val isToday: Boolean = true,
    val content: MetricDetailContent = MetricDetailContent(),
    val loaded: Boolean = false
)

data class MetricDetailDependencies(
    val dashboardDao: DashboardDao,
    val bodyLogDao: BodyLogDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val dailyNoteDao: DailyNoteDao? = null,
    val helioTelemetryDao: HelioTelemetryDao? = null
) {
    constructor(container: AppContainer) : this(
        dashboardDao = container.database.dashboardDao(),
        bodyLogDao = container.database.bodyLogDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        clock = container.clock,
        dailyNoteDao = container.database.dailyNoteDao(),
        helioTelemetryDao = container.database.helioTelemetryDao()
    )
}

private data class ProfileMeta(
    val userId: Long?,
    val profile: com.watchcompanion.app.data.local.entity.UserProfileEntity?,
    val stepsGoal: Int,
    val lowBatteryThresholdPct: Int?
)

private data class DetailQuery(val userId: Long, val range: DetailRange, val endDate: LocalDate)

@OptIn(ExperimentalCoroutinesApi::class)
class MetricDetailViewModel(
    private val deps: MetricDetailDependencies,
    private val metric: MetricType,
    initialDate: LocalDate? = null
) : ViewModel() {
    constructor(container: AppContainer, metric: MetricType, initialDate: LocalDate? = null) :
        this(MetricDetailDependencies(container), metric, initialDate)

    private val range = MutableStateFlow(metric.ranges.first())
    private val endDate = MutableStateFlow(initialDate ?: today())
    private val _uiState = MutableStateFlow(
        MetricDetailUiState(metric, range.value, endDate.value, todayDate = today())
    )
    val uiState: StateFlow<MetricDetailUiState> = _uiState.asStateFlow()

    init {
        observe()
    }

    private fun today(): LocalDate =
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()).atZone(deps.zoneId).toLocalDate()

    private fun observe() {
        val profile = combine(deps.preferencesRepository.preferencesFlow, deps.profileDao.observeProfiles()) {
                p,
                list
            ->
            val prof =
                list.firstOrNull { it.userId == p.activeUserId } ?: list.firstOrNull { it.isDefault }
                    ?: list.firstOrNull()
            ProfileMeta(
                userId = prof?.userId,
                profile = prof,
                stepsGoal = p.dailyStepsGoal,
                lowBatteryThresholdPct = if (p.lowBatteryAlertEnabled) p.lowBatteryThresholdPct else null
            )
        }.distinctUntilChanged()
        viewModelScope.launch {
            profile.flatMapLatest { meta ->
                val userId = meta.userId
                if (userId == null) {
                    combine(range, endDate) { r, e ->
                        val currentToday = today()
                        MetricDetailUiState(
                            metric = metric,
                            range = r,
                            endDate = e,
                            todayDate = currentToday,
                            isToday = e == currentToday,
                            loaded = true
                        )
                    }
                } else {
                    combine(range, endDate) { r, e -> DetailQuery(userId, r, e) }.flatMapLatest { q ->
                        inputsFlow(q, meta.stepsGoal, meta.lowBatteryThresholdPct)
                            .combine(flowOf(meta.profile)) { inputs, p ->
                                val currentToday = today()
                                val full = inputs.copy(
                                    heightCm = p?.heightCm,
                                    unitSystem = UnitSystem.fromDbValue(p?.unitSystem)
                                )
                                MetricDetailUiState(
                                    metric = metric,
                                    range = q.range,
                                    endDate = q.endDate,
                                    todayDate = currentToday,
                                    isToday = q.endDate == currentToday,
                                    content = MetricChartBuilder.build(metric, q.range, q.endDate, full),
                                    loaded = true
                                )
                            }
                    }
                }
            }.collect { _uiState.value = it }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun inputsFlow(q: DetailQuery, goal: Int, batteryThreshold: Int?): Flow<DetailInputs> {
        val start = q.endDate.minusDays((q.range.days - 1).toLong()).toString()
        val end = q.endDate.toString()
        val dao = deps.dashboardDao
        val rollups = dao.observeDailyRollupsRange(q.userId, start, end)
        return when (metric) {
            MetricType.ENERGY -> combine(rollups, dao.observeEnergyScoresRange(q.userId, start, end)) { r, e ->
                DetailInputs(rollups = r, energy = e)
            }
            MetricType.HEART_RATE -> combine(
                rollups,
                dao.observeHeartRateRange(q.userId, start, end),
                deps.helioTelemetryDao?.observeHeartRate1mRange(q.userId, start, end) ?: flowOf(emptyList())
            ) { r, h, h1m ->
                DetailInputs(rollups = r, heartRate = h, heartRate1m = h1m)
            }
            MetricType.STEPS -> combine(
                rollups,
                dao.observeActivity15mRange(q.userId, start, end),
                dao.observeActivitySummaryRange(q.userId, start, end)
            ) { r, a, s -> DetailInputs(rollups = r, activity15m = a, activitySummaries = s, stepsGoal = goal) }
            MetricType.STRESS_HRV -> combine(
                rollups,
                dao.observeStress30mRange(q.userId, start, end),
                dao.observeHrv30mRange(q.userId, start, end)
            ) { r, s, h -> DetailInputs(rollups = r, stress = s, hrv = h) }
            MetricType.SPO2 -> combine(rollups, dao.observeSpo2HourlyRange(q.userId, start, end)) { r, s ->
                DetailInputs(rollups = r, spo2 = s)
            }
            MetricType.SLEEP -> combine(
                rollups,
                dao.observeSleepSessionsRange(q.userId, start, end),
                deps.dailyNoteDao?.observeNotesRange(q.userId, start, end) ?: flowOf(emptyList())
            ) { r, s, n ->
                DetailInputs(rollups = r, sleep = s, notes = n)
            }
            MetricType.BODY_WEIGHT -> deps.bodyLogDao.observeWeightLogs(q.userId).let { w ->
                combine(w, flowOf(Unit)) { weights, _ -> DetailInputs(weightsDesc = weights) }
            }
            MetricType.BATTERY -> batteryInputsFlow(q, batteryThreshold)
            MetricType.SKIN_TEMP -> combine(
                rollups,
                deps.helioTelemetryDao?.observeSkinTemp1mRange(q.userId, start, end) ?: flowOf(emptyList())
            ) { r, t ->
                DetailInputs(rollups = r, skinTemp1m = t, zoneId = deps.zoneId)
            }
            MetricType.RESPIRATORY_RATE -> combine(
                rollups,
                deps.helioTelemetryDao?.observeRespRateRange(q.userId, start, end) ?: flowOf(emptyList())
            ) { r, rr ->
                DetailInputs(rollups = r, respRate = rr, zoneId = deps.zoneId)
            }
        }
    }

    private fun batteryInputsFlow(q: DetailQuery, batteryThreshold: Int?): Flow<DetailInputs> {
        val startTsUtc = q.endDate.minusDays((q.range.days - 1).toLong())
            .atStartOfDay(deps.zoneId)
            .toEpochSecond()
        val endTsUtc = q.endDate.plusDays(1)
            .atStartOfDay(deps.zoneId)
            .toEpochSecond() - 1L
        val primaryMacFlow = combine(
            deps.profileDao.observeActiveAssignments(q.userId),
            deps.profileDao.observeActiveDevices()
        ) { assignments, devices ->
            val activeMacs = devices.asSequence().filter { !it.isArchived }.map { it.deviceMac }.toSet()
            assignments.firstOrNull { it.deviceMac in activeMacs }?.deviceMac
                ?: assignments.firstOrNull()?.deviceMac
        }.distinctUntilChanged()

        return primaryMacFlow.flatMapLatest { mac ->
            if (mac == null) {
                flowOf(DetailInputs(lowBatteryThresholdPct = batteryThreshold, zoneId = deps.zoneId))
            } else {
                deps.dashboardDao.observeBatteryReadings(mac, startTsUtc, endTsUtc).combine(flowOf(Unit)) { rows, _ ->
                    DetailInputs(
                        batteryReadings = rows,
                        lowBatteryThresholdPct = batteryThreshold,
                        zoneId = deps.zoneId
                    )
                }
            }
        }
    }

    fun selectRange(next: DetailRange) {
        if (next in metric.ranges) range.value = next
    }

    fun stepDate(deltaDays: Long) {
        val next = endDate.value.plusDays(deltaDays)
        if (next <= today()) endDate.value = next
    }

    fun selectDate(date: LocalDate) {
        if (date <= today()) endDate.value = date
    }
}
