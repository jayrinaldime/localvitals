package com.watchcompanion.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DashboardDao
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
    val zoneId: ZoneId = ZoneId.systemDefault()
) {
    constructor(container: AppContainer) : this(
        dashboardDao = container.database.dashboardDao(),
        bodyLogDao = container.database.bodyLogDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        clock = container.clock
    )
}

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
    private val _uiState = MutableStateFlow(MetricDetailUiState(metric, range.value, endDate.value))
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
            Triple(prof?.userId, prof, p.dailyStepsGoal)
        }.distinctUntilChanged()
        viewModelScope.launch {
            profile.flatMapLatest { (userId, prof, goal) ->
                if (userId == null) {
                    combine(range, endDate) { r, e -> MetricDetailUiState(metric, r, e, e == today(), loaded = true) }
                } else {
                    combine(range, endDate) { r, e -> DetailQuery(userId, r, e) }.flatMapLatest { q ->
                        inputsFlow(q, goal).combine(flowOf(prof)) { inputs, p ->
                            val full = inputs.copy(
                                heightCm = p?.heightCm,
                                unitSystem = UnitSystem.fromDbValue(p?.unitSystem)
                            )
                            MetricDetailUiState(
                                metric = metric,
                                range = q.range,
                                endDate = q.endDate,
                                isToday = q.endDate == today(),
                                content = MetricChartBuilder.build(metric, q.range, q.endDate, full),
                                loaded = true
                            )
                        }
                    }
                }
            }.collect { _uiState.value = it }
        }
    }

    private fun inputsFlow(q: DetailQuery, goal: Int): Flow<DetailInputs> {
        val start = q.endDate.minusDays((q.range.days - 1).toLong()).toString()
        val end = q.endDate.toString()
        val dao = deps.dashboardDao
        val rollups = dao.observeDailyRollupsRange(q.userId, start, end)
        return when (metric) {
            MetricType.ENERGY -> combine(rollups, dao.observeEnergyScoresRange(q.userId, start, end)) { r, e ->
                DetailInputs(rollups = r, energy = e)
            }
            MetricType.HEART_RATE -> combine(rollups, dao.observeHeartRateRange(q.userId, start, end)) { r, h ->
                DetailInputs(rollups = r, heartRate = h)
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
            MetricType.SLEEP -> combine(rollups, dao.observeSleepSessionsRange(q.userId, start, end)) { r, s ->
                DetailInputs(rollups = r, sleep = s)
            }
            MetricType.BODY_WEIGHT -> deps.bodyLogDao.observeWeightLogs(q.userId).let { w ->
                combine(w, flowOf(Unit)) { weights, _ -> DetailInputs(weightsDesc = weights) }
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
}
