package com.watchcompanion.app.ui.diet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.diet.MealPhotoStorage
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.AdaptiveTdeeSummary
import com.watchcompanion.app.domain.AlertPolarity
import com.watchcompanion.app.domain.DietAnalyticsCalculator
import com.watchcompanion.app.domain.DietDayTotals
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.NutritionGoalCalculator
import com.watchcompanion.app.domain.UnitSystem
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.max
import kotlin.math.round
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class DietTodayDependencies(
    val dietDao: DietDao,
    val bodyLogDao: BodyLogDao,
    val dashboardDao: DashboardDao,
    val dailyNoteDao: DailyNoteDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val mealPhotoStorage: MealPhotoStorage? = null,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
    val selectedDateFlow: MutableStateFlow<LocalDate>? = null
) {
    constructor(container: AppContainer) : this(
        dietDao = container.database.dietDao(),
        bodyLogDao = container.database.bodyLogDao(),
        dashboardDao = container.database.dashboardDao(),
        dailyNoteDao = container.database.dailyNoteDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        mealPhotoStorage = container.mealPhotoStorage,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock,
        selectedDateFlow = container.sharedSelectedDate
    )
}

data class PendingMealGroup(
    val mealGroupUuid: String,
    val mealSlot: MealSlot,
    val capturedTsUtc: Long,
    val photos: List<PendingMealPhotoEntity>,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class DietTodayUiState(
    val activeUserId: Long? = null,
    val selectedDate: LocalDate = LocalDate.now(),
    val todayDate: LocalDate = LocalDate.now(),
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val goal: NutritionGoalEntity = NutritionGoalEntity(
        userId = 0L,
        clientUuid = "",
        goalType = GoalType.MAINTENANCE.wireValue,
        targetKcal = 2000.0,
        targetProteinG = 140.0,
        targetCarbsG = 200.0,
        targetFatG = 65.0,
        createdUtc = 0L,
        updatedUtc = 0L
    ),
    val goalType: GoalType = GoalType.MAINTENANCE,
    val alertPolarity: AlertPolarity = AlertPolarity.ON_TRACK,
    val totals: DietDayTotals = DietDayTotals(),
    val effectiveTargetKcal: Double = 2000.0,
    val remainingKcal: Double = 2000.0,
    val watchBurnKcal: Double = 0.0,
    val steps: Int? = null,
    val entriesBySlot: Map<MealSlot, List<MealEntryEntity>> = emptyMap(),
    val pendingGroupsBySlot: Map<MealSlot, List<PendingMealGroup>> = emptyMap(),
    val photosByEntryUuid: Map<String, List<PendingMealPhotoEntity>> = emptyMap(),
    val yesterdayHasMealsBySlot: Map<MealSlot, Boolean> = emptyMap(),
    val adaptiveTdee: AdaptiveTdeeSummary = AdaptiveTdeeSummary(),
    val hasAlcoholTag: Boolean = false,
    val autoTagAlcoholEnabled: Boolean = true,
    val profileWeightKg: Double? = null,
    val profileHeightCm: Double? = null,
    val profileBirthYear: Int? = null,
    val profileSex: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class DietTodayViewModel(private val deps: DietTodayDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(DietTodayDependencies(container))

    private val selectedDateFlow = deps.selectedDateFlow ?: MutableStateFlow(currentTodayDate())
    private val _uiState =
        MutableStateFlow(DietTodayUiState(selectedDate = selectedDateFlow.value, todayDate = selectedDateFlow.value))
    val uiState: StateFlow<DietTodayUiState> = _uiState.asStateFlow()

    init {
        observeDietToday()
    }

    private fun currentTodayDate(): LocalDate =
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()).atZone(deps.zoneId).toLocalDate()

    private fun observeDietToday() {
        val activeUserFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs: AppPreferences, profiles: List<UserProfileEntity> ->
            val profile = profiles.firstOrNull { it.userId == prefs.activeUserId }
                ?: profiles.firstOrNull { it.isDefault }
                ?: profiles.firstOrNull()
            Triple(profile, prefs, UnitSystem.fromDbValue(profile?.unitSystem))
        }.distinctUntilChanged()

        viewModelScope.launch {
            combine(activeUserFlow, selectedDateFlow) { userTuple, date ->
                Triple(userTuple.first, userTuple.second, date)
            }.flatMapLatest { (profile, prefs, date) ->
                val userId = profile?.userId ?: return@flatMapLatest flowOf(
                    DietTodayUiState(
                        selectedDate = date,
                        todayDate = currentTodayDate(),
                        autoTagAlcoholEnabled = prefs.dietAutoTagAlcohol
                    )
                )
                observeForUserAndDate(profile, prefs, userId, date)
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    private fun observeForUserAndDate(
        profile: UserProfileEntity,
        prefs: AppPreferences,
        userId: Long,
        date: LocalDate
    ) = combine(
        observeDayRecords(userId, date),
        observeProfileContext(userId, date)
    ) { dayRecords, ctx ->
        buildUiState(profile, prefs, userId, date, dayRecords, ctx)
    }

    private fun observeDayRecords(userId: Long, date: LocalDate) = combine(
        combine(
            deps.dietDao.observeActiveGoal(userId),
            deps.dietDao.observeMealEntriesForDate(userId, date.toString()),
            deps.dietDao.observeMealEntriesForDate(userId, date.minusDays(1).toString()),
            deps.dietDao.observeWaterTotalForDate(userId, date.toString()),
            deps.dailyNoteDao.observeNote(userId, date.toString())
        ) { goal, todayEntries, yesterdayEntries, waterMl, note ->
            DayRecordBundle(goal, todayEntries, yesterdayEntries, waterMl, note)
        },
        deps.dietDao.observePendingMealPhotosForDate(userId, date.toString()),
        deps.dietDao.observeLoggedMealPhotosForDate(userId, date.toString())
    ) { bundle, pendingPhotos, loggedPhotos ->
        bundle.copy(pendingPhotos = pendingPhotos, loggedPhotos = loggedPhotos)
    }

    private fun observeProfileContext(userId: Long, date: LocalDate) = combine(
        deps.dashboardDao.observeDailyRollup(userId, date.toString()),
        deps.bodyLogDao.observeWeightLogs(userId),
        deps.bodyLogDao.observeLatestHeight(userId),
        deps.dietDao.observeMealEntriesInRange(userId, date.minusDays(27).toString(), date.toString())
    ) { rollup, weights, latestHeight, entries28d ->
        ProfileContextBundle(rollup, weights, latestHeight, entries28d)
    }

    private fun buildUiState(
        profile: UserProfileEntity,
        prefs: AppPreferences,
        userId: Long,
        date: LocalDate,
        day: DayRecordBundle,
        ctx: ProfileContextBundle
    ): DietTodayUiState {
        val today = currentTodayDate()
        val latestWeightKg = ctx.weights.firstOrNull()?.weightKg
        val effectiveHeightCm = ctx.latestHeight?.heightCm ?: profile.heightCm
        val goal = DietAnalyticsCalculator.effectiveGoalOrDefault(
            savedGoal = day.goal,
            latestWeightKg = latestWeightKg,
            heightCm = effectiveHeightCm,
            birthYear = profile.birthYear,
            sex = profile.sex,
            currentYear = today.year
        )
        val totals = DietAnalyticsCalculator.computeDayTotals(day.todayEntries, day.waterMl)
        val watchBurnKcal = max(0.0, ctx.rollup?.calories?.toDouble() ?: 0.0)
        val effectiveTarget = NutritionGoalCalculator.computeEffectiveTargetKcal(
            targetKcal = goal.targetKcal,
            workoutBurnKcal = watchBurnKcal,
            workoutEatbackPct = goal.workoutEatbackPct
        )
        val goalType = GoalType.fromWire(goal.goalType)
        val polarity = NutritionGoalCalculator.evaluateGoalAlert(
            goalType = goalType,
            consumedKcal = totals.kcal,
            effectiveTargetKcal = effectiveTarget
        )
        val entriesBySlot = MealSlot.entries.associateWith { slot ->
            day.todayEntries.filter { MealSlot.fromWire(it.mealType) == slot }
        }
        val pendingGroupsBySlot = groupPendingPhotosBySlot(day.pendingPhotos)
        val photosByEntryUuid = day.loggedPhotos
            .filter { !it.mealEntryClientUuid.isNullOrBlank() }
            .groupBy { it.mealEntryClientUuid.orEmpty() }
        val yesterdayHasMeals = MealSlot.entries.associateWith { slot ->
            day.yesterdayEntries.any { MealSlot.fromWire(it.mealType) == slot }
        }
        val adaptiveTdee = DietAnalyticsCalculator.computeAdaptiveTdeeAndTrend(
            entries28d = ctx.entries28d,
            weights = ctx.weights,
            targetRateKgPerWeek = goal.targetRateKgPerWeek,
            endDate = date
        )
        val noteHasAlcohol = day.note?.tagsJson?.let { raw ->
            runCatching { Json.decodeFromString<List<String>>(raw) }.getOrNull()
                ?.any { it.equals("alcohol", ignoreCase = true) }
        } == true

        return DietTodayUiState(
            activeUserId = userId,
            selectedDate = date,
            todayDate = today,
            unitSystem = UnitSystem.fromDbValue(profile.unitSystem),
            goal = goal,
            goalType = goalType,
            alertPolarity = polarity,
            totals = totals,
            effectiveTargetKcal = effectiveTarget,
            remainingKcal = round((effectiveTarget - totals.kcal) * 10.0) / 10.0,
            watchBurnKcal = watchBurnKcal,
            steps = ctx.rollup?.steps,
            entriesBySlot = entriesBySlot,
            pendingGroupsBySlot = pendingGroupsBySlot,
            photosByEntryUuid = photosByEntryUuid,
            yesterdayHasMealsBySlot = yesterdayHasMeals,
            adaptiveTdee = adaptiveTdee,
            hasAlcoholTag = totals.alcoholKcal > 0.0 || noteHasAlcohol,
            autoTagAlcoholEnabled = prefs.dietAutoTagAlcohol,
            profileWeightKg = latestWeightKg,
            profileHeightCm = effectiveHeightCm,
            profileBirthYear = profile.birthYear,
            profileSex = profile.sex
        )
    }

    fun stepDate(deltaDays: Long) {
        selectedDateFlow.value = selectedDateFlow.value.plusDays(deltaDays)
    }

    fun selectDate(date: LocalDate) {
        selectedDateFlow.value = date
    }

    fun toggleWorkoutEatback() {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val newPct = if (state.goal.workoutEatbackPct == 0) 50 else 0
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val updated = if (state.goal.clientUuid.isNotBlank()) {
                state.goal.copy(
                    workoutEatbackPct = newPct,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            } else {
                state.goal.copy(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    workoutEatbackPct = newPct,
                    isActive = true,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.dietDao.setActiveGoal(updated)
            deps.onTriggerForegroundSync()
        }
    }

    fun addWater(amountMl: Int = DEFAULT_WATER_INCREMENT_ML) {
        val userId = _uiState.value.activeUserId ?: return
        val dateStr = _uiState.value.selectedDate.toString()
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            deps.dietDao.upsertWaterLog(
                WaterLogEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    localDate = dateStr,
                    loggedTsUtc = now,
                    amountMl = amountMl,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun copyYesterdayMeal(slot: MealSlot) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val yesterdayStr = state.selectedDate.minusDays(1).toString()
        val targetDateStr = state.selectedDate.toString()
        viewModelScope.launch {
            val yesterdayEntries = deps.dietDao.getMealEntriesForDate(userId, yesterdayStr)
                .filter { MealSlot.fromWire(it.mealType) == slot }
            if (yesterdayEntries.isEmpty()) return@launch
            val now = deps.clock.nowEpochSeconds()
            val cloned = yesterdayEntries.map { src ->
                src.copy(
                    clientUuid = deps.uuidGenerator(),
                    localDate = targetDateStr,
                    loggedTsUtc = now,
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.dietDao.upsertMealEntries(cloned)
            if (state.autoTagAlcoholEnabled && cloned.any { (it.alcoholKcal ?: 0.0) > 0.0 }) {
                ensureAlcoholTag(userId, targetDateStr, now)
            }
            deps.onTriggerForegroundSync()
        }
    }

    fun deleteMealEntry(clientUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            val existing = deps.dietDao.getMealEntryIncludingDeleted(userId, clientUuid) ?: return@launch
            val now = deps.clock.nowEpochSeconds()
            deps.dietDao.upsertMealEntry(
                existing.copy(
                    deletedUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun updateMealEntry(clientUuid: String, newMultiplier: Double, newSlot: MealSlot) {
        val userId = _uiState.value.activeUserId ?: return
        if (newMultiplier <= 0.0) return
        viewModelScope.launch {
            val existing = deps.dietDao.getMealEntryIncludingDeleted(userId, clientUuid) ?: return@launch
            val ratio = newMultiplier / max(0.01, existing.quantityMult)
            val now = deps.clock.nowEpochSeconds()
            deps.dietDao.upsertMealEntry(
                existing.copy(
                    mealType = newSlot.wireValue,
                    quantityMult = newMultiplier,
                    kcal = round1(existing.kcal * ratio),
                    proteinG = existing.proteinG?.let { round1(it * ratio) },
                    carbsG = existing.carbsG?.let { round1(it * ratio) },
                    fatG = existing.fatG?.let { round1(it * ratio) },
                    fiberG = existing.fiberG?.let { round1(it * ratio) },
                    sugarG = existing.sugarG?.let { round1(it * ratio) },
                    sodiumMg = existing.sodiumMg?.let { round1(it * ratio) },
                    alcoholKcal = existing.alcoholKcal?.let { round1(it * ratio) },
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun saveMealAsCombo(slot: MealSlot, comboName: String) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val entries = state.entriesBySlot[slot].orEmpty()
        val trimmed = comboName.trim()
        if (entries.isEmpty() || trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val comboUuid = deps.uuidGenerator()
            val combo = MealComboEntity(
                userId = userId,
                clientUuid = comboUuid,
                name = trimmed,
                defaultMealType = slot.wireValue,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            val newFoods = mutableListOf<FoodItemEntity>()
            val comboItems = entries.mapIndexed { index, entry ->
                val foodUuid = entry.foodClientUuid ?: deps.uuidGenerator().also { newFoodUuid ->
                    val mult = max(0.01, entry.quantityMult)
                    newFoods += FoodItemEntity(
                        userId = userId,
                        clientUuid = newFoodUuid,
                        name = entry.name,
                        servingSizeLabel = entry.servingLabel,
                        kcal = round1(entry.kcal / mult),
                        proteinG = entry.proteinG?.let { round1(it / mult) },
                        carbsG = entry.carbsG?.let { round1(it / mult) },
                        fatG = entry.fatG?.let { round1(it / mult) },
                        fiberG = entry.fiberG?.let { round1(it / mult) },
                        sugarG = entry.sugarG?.let { round1(it / mult) },
                        sodiumMg = entry.sodiumMg?.let { round1(it / mult) },
                        alcoholKcal = entry.alcoholKcal?.let { round1(it / mult) },
                        source = "manual",
                        createdUtc = now,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                }
                MealComboItemEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    comboClientUuid = comboUuid,
                    foodClientUuid = foodUuid,
                    quantityMult = entry.quantityMult,
                    sortOrder = index,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            if (newFoods.isNotEmpty()) deps.dietDao.upsertFoodItems(newFoods)
            deps.dietDao.upsertMealCombo(combo)
            deps.dietDao.upsertComboItems(comboItems)
            deps.onTriggerForegroundSync()
        }
    }

    @Suppress("LongParameterList")
    fun saveNutritionGoal(
        goalType: GoalType,
        targetRateKgPerWeek: Double,
        targetBodyFatPct: Double?,
        targetKcal: Double,
        targetProteinG: Double,
        targetCarbsG: Double?,
        targetFatG: Double?,
        workoutEatbackPct: Int,
        waterGoalMl: Int,
        autoTagAlcohol: Boolean
    ) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            deps.preferencesRepository.setDietAutoTagAlcohol(autoTagAlcohol)
            val now = deps.clock.nowEpochSeconds()
            val newGoal = NutritionGoalEntity(
                userId = userId,
                clientUuid = deps.uuidGenerator(),
                goalType = goalType.wireValue,
                targetRateKgPerWeek = targetRateKgPerWeek,
                targetBodyFatPct = targetBodyFatPct,
                targetKcal = max(800.0, targetKcal),
                targetProteinG = max(0.0, targetProteinG),
                targetCarbsG = targetCarbsG?.let { max(0.0, it) },
                targetFatG = targetFatG?.let { max(0.0, it) },
                workoutEatbackPct = workoutEatbackPct.coerceIn(0, 100),
                waterGoalMl = waterGoalMl.coerceIn(500, 10_000),
                isActive = true,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
            deps.dietDao.setActiveGoal(newGoal)
            deps.onTriggerForegroundSync()
        }
    }

    fun updatePendingGroupSlot(groupUuid: String, newSlot: MealSlot) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            deps.dietDao.updatePendingGroupSlot(
                userId = userId,
                mealGroupUuid = groupUuid,
                mealType = newSlot.wireValue,
                updatedUtc = deps.clock.nowEpochSeconds()
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun updatePendingGroupTime(groupUuid: String, hour: Int, minute: Int) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        viewModelScope.launch {
            val newEpoch = LocalDateTime.of(state.selectedDate, LocalTime.of(hour, minute))
                .atZone(deps.zoneId)
                .toEpochSecond()
            deps.dietDao.updatePendingGroupTime(
                userId = userId,
                mealGroupUuid = groupUuid,
                capturedTsUtc = newEpoch,
                localDate = state.selectedDate.toString(),
                updatedUtc = deps.clock.nowEpochSeconds()
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun discardMealPhoto(clientUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            deps.mealPhotoStorage?.delete(clientUuid)
            deps.dietDao.softDeletePendingMealPhoto(
                userId = userId,
                clientUuid = clientUuid,
                deletedUtc = deps.clock.nowEpochSeconds()
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun photoFileFor(clientUuid: String): File? = deps.mealPhotoStorage?.getExistingFile(clientUuid)

    private suspend fun ensureAlcoholTag(userId: Long, localDate: String, nowUtc: Long) {
        val existing = deps.dailyNoteDao.getNoteIncludingDeleted(userId, localDate)
        if (existing != null && existing.deletedUtc != null) return
        val currentTags: List<String> = existing?.tagsJson?.let { raw ->
            runCatching { Json.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: emptyList()
        if (currentTags.any { it.equals("alcohol", ignoreCase = true) }) return
        val updatedJson = Json.encodeToString(currentTags + "alcohol")
        val updated = existing?.copy(
            tagsJson = updatedJson,
            updatedUtc = maxOf(existing.updatedUtc, nowUtc),
            syncState = SyncState.PENDING_PUSH
        ) ?: DailyNoteEntity(
            userId = userId,
            localDate = localDate,
            tagsJson = updatedJson,
            createdUtc = nowUtc,
            updatedUtc = nowUtc,
            syncState = SyncState.PENDING_PUSH
        )
        deps.dailyNoteDao.upsert(updated)
    }

    private fun groupPendingPhotosBySlot(
        pendingPhotos: List<PendingMealPhotoEntity>
    ): Map<MealSlot, List<PendingMealGroup>> = MealSlot.entries.associateWith { slot ->
        pendingPhotos
            .filter { MealSlot.fromWire(it.mealType) == slot }
            .groupBy { it.mealGroupUuid }
            .map { (groupUuid, photos) ->
                val sorted = photos.sortedBy { it.capturedTsUtc }
                val gps = sorted.firstOrNull { it.latitude != null && it.longitude != null }
                PendingMealGroup(
                    mealGroupUuid = groupUuid,
                    mealSlot = slot,
                    capturedTsUtc = sorted.first().capturedTsUtc,
                    photos = sorted,
                    latitude = gps?.latitude,
                    longitude = gps?.longitude
                )
            }
            .sortedBy { it.capturedTsUtc }
    }

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0

    private data class DayRecordBundle(
        val goal: NutritionGoalEntity?,
        val todayEntries: List<MealEntryEntity>,
        val yesterdayEntries: List<MealEntryEntity>,
        val waterMl: Int,
        val note: DailyNoteEntity?,
        val pendingPhotos: List<PendingMealPhotoEntity> = emptyList(),
        val loggedPhotos: List<PendingMealPhotoEntity> = emptyList()
    )

    private data class ProfileContextBundle(
        val rollup: com.watchcompanion.app.data.local.entity.DailyRollupEntity?,
        val weights: List<com.watchcompanion.app.data.local.entity.BodyWeightEntity>,
        val latestHeight: com.watchcompanion.app.data.local.entity.BodyHeightEntity?,
        val entries28d: List<MealEntryEntity>
    )

    companion object {
        const val DEFAULT_WATER_INCREMENT_ML = 250
    }
}
