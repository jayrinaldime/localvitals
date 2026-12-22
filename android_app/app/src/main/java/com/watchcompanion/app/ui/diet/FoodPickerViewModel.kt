package com.watchcompanion.app.ui.diet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.dto.EstimateTextRequestDto
import com.watchcompanion.app.data.remote.dto.EstimatedNutritionResponseDto
import com.watchcompanion.app.data.sync.normalizeDietSource
import com.watchcompanion.app.domain.DietAnalyticsCalculator
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.NutritionGoalCalculator
import com.watchcompanion.app.domain.RankedFoodItem
import java.io.IOException
import java.time.LocalDate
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import retrofit2.HttpException

enum class FoodPickerTab {
    SMART,
    COMBOS,
    MANUAL
}

enum class AiEstimateError {
    NO_SERVER_CONFIGURED,
    OFFLINE_OR_UNREACHABLE,
    PROVIDER_UNAVAILABLE,
    EMPTY_INPUT
}

data class ComboItemResolved(val comboItem: MealComboItemEntity, val food: FoodItemEntity)

data class ComboWithItems(
    val combo: MealComboEntity,
    val items: List<ComboItemResolved>,
    val totalKcal: Double,
    val totalProteinG: Double,
    val totalCarbsG: Double,
    val totalFatG: Double
)

data class FoodPickerDependencies(
    val dietDao: DietDao,
    val dailyNoteDao: DailyNoteDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val endpointResolver: ServerEndpointResolver?,
    val apiClientFactory: WatchApiClientFactory?,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    constructor(container: AppContainer) : this(
        dietDao = container.database.dietDao(),
        dailyNoteDao = container.database.dailyNoteDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        endpointResolver = container.endpointResolver,
        apiClientFactory = container.apiClientFactory,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock
    )
}

data class FoodPickerUiState(
    val activeUserId: Long? = null,
    val activeUserSlug: String? = null,
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedSlot: MealSlot = MealSlot.LUNCH,
    val activeTab: FoodPickerTab = FoodPickerTab.SMART,
    val searchQuery: String = "",
    val favoritesOnly: Boolean = false,
    val rankedFoods: List<RankedFoodItem> = emptyList(),
    val allFoods: List<FoodItemEntity> = emptyList(),
    val combos: List<ComboWithItems> = emptyList(),
    val selectedMultipliers: Map<String, Double> = emptyMap(),
    val autoTagAlcoholEnabled: Boolean = true,
    val aiInputText: String = "",
    val isEstimatingAi: Boolean = false,
    val aiEstimate: EstimatedNutritionResponseDto? = null,
    val aiError: AiEstimateError? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class FoodPickerViewModel(
    private val deps: FoodPickerDependencies,
    initialDate: LocalDate,
    initialSlot: MealSlot,
    initialTab: FoodPickerTab
) : ViewModel() {
    constructor(
        container: AppContainer,
        initialDate: LocalDate,
        initialSlot: MealSlot,
        initialTab: FoodPickerTab
    ) : this(FoodPickerDependencies(container), initialDate, initialSlot, initialTab)

    private val filterFlow = MutableStateFlow(
        FilterParams(
            slot = initialSlot,
            tab = initialTab,
            query = "",
            favoritesOnly = false
        )
    )
    private val multipliersFlow = MutableStateFlow<Map<String, Double>>(emptyMap())
    private val aiStateFlow = MutableStateFlow(AiFlowState())
    private val _uiState = MutableStateFlow(
        FoodPickerUiState(
            selectedDate = initialDate,
            selectedSlot = initialSlot,
            activeTab = initialTab
        )
    )
    val uiState: StateFlow<FoodPickerUiState> = _uiState.asStateFlow()

    init {
        observeCatalog(initialDate)
    }

    private fun observeCatalog(initialDate: LocalDate) {
        val activeUserFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            val profile = profiles.firstOrNull { it.userId == prefs.activeUserId }
                ?: profiles.firstOrNull { it.isDefault }
                ?: profiles.firstOrNull()
            Triple(profile?.userId, profile?.slug, prefs.dietAutoTagAlcohol)
        }.distinctUntilChanged()

        viewModelScope.launch {
            activeUserFlow.flatMapLatest { (userId, slug, autoTag) ->
                if (userId == null) {
                    flowOf(
                        FoodPickerUiState(
                            selectedDate = initialDate,
                            selectedSlot = filterFlow.value.slot,
                            activeTab = filterFlow.value.tab,
                            autoTagAlcoholEnabled = autoTag
                        )
                    )
                } else {
                    val sinceUtc = deps.clock.nowEpochSeconds() - RECENT_HISTORY_SECONDS
                    val dataFlow = combine(
                        deps.dietDao.observeFoodItems(userId),
                        deps.dietDao.observeRecentMealEntries(userId, sinceUtc),
                        deps.dietDao.observeMealCombos(userId),
                        deps.dietDao.observeAllComboItems(userId)
                    ) { foods, recent, combos, comboItems ->
                        CatalogBundle(foods, recent, combos, comboItems)
                    }
                    combine(
                        dataFlow,
                        filterFlow,
                        multipliersFlow,
                        aiStateFlow
                    ) { catalog, filter, mults, ai ->
                        buildState(userId, slug, initialDate, autoTag, catalog, filter, mults, ai)
                    }
                }
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    @Suppress("LongParameterList")
    private fun buildState(
        userId: Long,
        slug: String?,
        date: LocalDate,
        autoTag: Boolean,
        catalog: CatalogBundle,
        filter: FilterParams,
        mults: Map<String, Double>,
        ai: AiFlowState
    ): FoodPickerUiState {
        val now = deps.clock.nowEpochSeconds()
        val rankedAll = NutritionGoalCalculator.smartRankFoodItems(
            items = catalog.foods,
            recentEntries = catalog.recentEntries,
            mealType = filter.slot.wireValue,
            nowUtc = now
        )
        val q = filter.query.trim().lowercase()
        val filteredRanked = rankedAll.filter { ranked ->
            val matchesFav = !filter.favoritesOnly || ranked.item.isFavorite
            val matchesQuery = q.isEmpty() ||
                ranked.item.name.lowercase().contains(q) ||
                ranked.item.brand.lowercase().contains(q)
            matchesFav && matchesQuery
        }

        val foodByUuid = catalog.foods.associateBy { it.clientUuid }
        val itemsByCombo = catalog.comboItems.groupBy { it.comboClientUuid }
        val resolvedCombos = catalog.combos.mapNotNull { combo ->
            val resolved = itemsByCombo[combo.clientUuid].orEmpty().mapNotNull { ci ->
                foodByUuid[ci.foodClientUuid]?.let { f -> ComboItemResolved(ci, f) }
            }
            val matchesQuery = q.isEmpty() ||
                combo.name.lowercase().contains(q) ||
                resolved.any { it.food.name.lowercase().contains(q) }
            if (!matchesQuery) return@mapNotNull null
            var totalKcal = 0.0
            var totalP = 0.0
            var totalC = 0.0
            var totalF = 0.0
            resolved.forEach { r ->
                val scaled = DietAnalyticsCalculator.scaleFoodNutrition(r.food, r.comboItem.quantityMult)
                totalKcal += scaled.kcal
                totalP += scaled.proteinG ?: 0.0
                totalC += scaled.carbsG ?: 0.0
                totalF += scaled.fatG ?: 0.0
            }
            ComboWithItems(
                combo = combo,
                items = resolved,
                totalKcal = round1(totalKcal),
                totalProteinG = round1(totalP),
                totalCarbsG = round1(totalC),
                totalFatG = round1(totalF)
            )
        }

        return FoodPickerUiState(
            activeUserId = userId,
            activeUserSlug = slug,
            selectedDate = date,
            selectedSlot = filter.slot,
            activeTab = filter.tab,
            searchQuery = filter.query,
            favoritesOnly = filter.favoritesOnly,
            rankedFoods = filteredRanked,
            allFoods = catalog.foods,
            combos = resolvedCombos,
            selectedMultipliers = mults,
            autoTagAlcoholEnabled = autoTag,
            aiInputText = ai.inputText,
            isEstimatingAi = ai.isEstimating,
            aiEstimate = ai.estimate,
            aiError = ai.error
        )
    }

    fun setTab(tab: FoodPickerTab) {
        filterFlow.update { it.copy(tab = tab) }
    }

    fun setMealSlot(slot: MealSlot) {
        filterFlow.update { it.copy(slot = slot) }
    }

    fun setSearchQuery(query: String) {
        filterFlow.update { it.copy(query = query) }
    }

    fun toggleFavoritesOnly() {
        filterFlow.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    }

    fun setFoodMultiplier(foodClientUuid: String, multiplier: Double) {
        if (multiplier <= 0.0) return
        multipliersFlow.update { it + (foodClientUuid to multiplier) }
    }

    fun setFoodCustomGrams(item: FoodItemEntity, grams: Double) {
        val mult = DietAnalyticsCalculator.multiplierFromGrams(item, grams) ?: return
        setFoodMultiplier(item.clientUuid, mult)
    }

    fun toggleFavorite(foodClientUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            val existing = deps.dietDao.getFoodItemIncludingDeleted(userId, foodClientUuid) ?: return@launch
            deps.dietDao.upsertFoodItem(
                existing.copy(
                    isFavorite = !existing.isFavorite,
                    updatedUtc = deps.clock.nowEpochSeconds(),
                    syncState = SyncState.PENDING_PUSH
                )
            )
            deps.onTriggerForegroundSync()
        }
    }

    fun logFoodItem(item: FoodItemEntity, multiplierOverride: Double? = null, onLogged: () -> Unit = {}) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val mult = multiplierOverride ?: multipliersFlow.value[item.clientUuid] ?: 1.0
        val scaled = DietAnalyticsCalculator.scaleFoodNutrition(item, mult)
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = state.selectedDate.toString()
            deps.dietDao.upsertMealEntry(
                MealEntryEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    localDate = dateStr,
                    loggedTsUtc = now,
                    mealType = state.selectedSlot.wireValue,
                    foodClientUuid = item.clientUuid,
                    name = item.name,
                    quantityMult = mult,
                    servingLabel = item.servingSizeLabel,
                    kcal = scaled.kcal,
                    proteinG = scaled.proteinG,
                    carbsG = scaled.carbsG,
                    fatG = scaled.fatG,
                    fiberG = scaled.fiberG,
                    sugarG = scaled.sugarG,
                    sodiumMg = scaled.sodiumMg,
                    alcoholKcal = scaled.alcoholKcal,
                    source = normalizeDietSource(item.source),
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            if (state.autoTagAlcoholEnabled && (scaled.alcoholKcal ?: 0.0) > 0.0) {
                ensureAlcoholTag(userId, dateStr, now)
            }
            deps.onTriggerForegroundSync()
            onLogged()
        }
    }

    fun logCombo(comboWithItems: ComboWithItems, onLogged: () -> Unit = {}) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        if (comboWithItems.items.isEmpty()) return
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = state.selectedDate.toString()
            val entries = comboWithItems.items.map { resolved ->
                val mult = resolved.comboItem.quantityMult
                val scaled = DietAnalyticsCalculator.scaleFoodNutrition(resolved.food, mult)
                MealEntryEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    localDate = dateStr,
                    loggedTsUtc = now,
                    mealType = state.selectedSlot.wireValue,
                    foodClientUuid = resolved.food.clientUuid,
                    name = resolved.food.name,
                    quantityMult = mult,
                    servingLabel = resolved.food.servingSizeLabel,
                    kcal = scaled.kcal,
                    proteinG = scaled.proteinG,
                    carbsG = scaled.carbsG,
                    fatG = scaled.fatG,
                    fiberG = scaled.fiberG,
                    sugarG = scaled.sugarG,
                    sodiumMg = scaled.sodiumMg,
                    alcoholKcal = scaled.alcoholKcal,
                    source = normalizeDietSource(resolved.food.source),
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.dietDao.upsertMealEntries(entries)
            if (state.autoTagAlcoholEnabled && entries.any { (it.alcoholKcal ?: 0.0) > 0.0 }) {
                ensureAlcoholTag(userId, dateStr, now)
            }
            deps.onTriggerForegroundSync()
            onLogged()
        }
    }

    fun saveCombo(
        existingComboUuid: String?,
        name: String,
        defaultSlot: MealSlot?,
        selectedFoods: List<Pair<String, Double>>
    ) {
        val userId = _uiState.value.activeUserId ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty() || selectedFoods.isEmpty()) return
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val comboUuid = existingComboUuid ?: deps.uuidGenerator()
            val existing = existingComboUuid?.let { deps.dietDao.getMealComboIncludingDeleted(userId, it) }
            val combo = MealComboEntity(
                userId = userId,
                clientUuid = comboUuid,
                name = trimmed,
                defaultMealType = defaultSlot?.wireValue,
                createdUtc = existing?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            deps.dietDao.upsertMealCombo(combo)
            // Soft-delete previous items if editing
            val prevItems = _uiState.value.combos.firstOrNull { it.combo.clientUuid == comboUuid }?.items.orEmpty()
            val deletedPrev = prevItems.map {
                it.comboItem.copy(deletedUtc = now, updatedUtc = now, syncState = SyncState.PENDING_PUSH)
            }
            val newItems = selectedFoods.mapIndexed { idx, (foodUuid, mult) ->
                MealComboItemEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    comboClientUuid = comboUuid,
                    foodClientUuid = foodUuid,
                    quantityMult = max(0.05, mult),
                    sortOrder = idx,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            if (deletedPrev.isNotEmpty()) deps.dietDao.upsertComboItems(deletedPrev)
            deps.dietDao.upsertComboItems(newItems)
            deps.onTriggerForegroundSync()
        }
    }

    fun deleteCombo(comboClientUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            val existing = deps.dietDao.getMealComboIncludingDeleted(userId, comboClientUuid) ?: return@launch
            val now = deps.clock.nowEpochSeconds()
            deps.dietDao.upsertMealCombo(
                existing.copy(deletedUtc = now, updatedUtc = now, syncState = SyncState.PENDING_PUSH)
            )
            deps.onTriggerForegroundSync()
        }
    }

    @Suppress("LongParameterList")
    fun logManualEntry(
        name: String,
        servingLabel: String,
        servingGrams: Double?,
        kcal: Double,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
        fiberG: Double?,
        sugarG: Double?,
        sodiumMg: Double?,
        alcoholKcal: Double?,
        saveToPersonalFoods: Boolean,
        source: String = "manual",
        onLogged: () -> Unit = {}
    ) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || kcal < 0.0) return
        val label = servingLabel.trim().ifEmpty { "1 serving" }
        val rounded = ScaledNutritionInput(
            kcal = round1(kcal),
            proteinG = proteinG?.let(::round1),
            carbsG = carbsG?.let(::round1),
            fatG = fatG?.let(::round1),
            fiberG = fiberG?.let(::round1),
            sugarG = sugarG?.let(::round1),
            sodiumMg = sodiumMg?.let(::round1),
            alcoholKcal = alcoholKcal?.let(::round1)
        )
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = state.selectedDate.toString()
            val foodUuid = if (saveToPersonalFoods) {
                deps.uuidGenerator().also { id ->
                    deps.dietDao.upsertFoodItem(
                        buildManualFoodItem(userId, id, trimmedName, label, servingGrams, rounded, source, now)
                    )
                }
            } else {
                null
            }
            deps.dietDao.upsertMealEntry(
                buildManualMealEntry(
                    userId = userId,
                    dateStr = dateStr,
                    slot = state.selectedSlot,
                    foodUuid = foodUuid,
                    name = trimmedName,
                    label = label,
                    nutrients = rounded,
                    source = source,
                    now = now
                )
            )
            if (state.autoTagAlcoholEnabled && (rounded.alcoholKcal ?: 0.0) > 0.0) {
                ensureAlcoholTag(userId, dateStr, now)
            }
            deps.onTriggerForegroundSync()
            onLogged()
        }
    }

    @Suppress("LongParameterList")
    private fun buildManualFoodItem(
        userId: Long,
        foodUuid: String,
        name: String,
        label: String,
        servingGrams: Double?,
        nutrients: ScaledNutritionInput,
        source: String,
        now: Long
    ) = FoodItemEntity(
        userId = userId,
        clientUuid = foodUuid,
        name = name,
        servingSizeLabel = label,
        servingGrams = servingGrams?.takeIf { it > 0.0 },
        kcal = nutrients.kcal,
        proteinG = nutrients.proteinG,
        carbsG = nutrients.carbsG,
        fatG = nutrients.fatG,
        fiberG = nutrients.fiberG,
        sugarG = nutrients.sugarG,
        sodiumMg = nutrients.sodiumMg,
        alcoholKcal = nutrients.alcoholKcal,
        source = source,
        createdUtc = now,
        updatedUtc = now,
        syncState = SyncState.PENDING_PUSH
    )

    @Suppress("LongParameterList")
    private fun buildManualMealEntry(
        userId: Long,
        dateStr: String,
        slot: MealSlot,
        foodUuid: String?,
        name: String,
        label: String,
        nutrients: ScaledNutritionInput,
        source: String,
        now: Long
    ) = MealEntryEntity(
        userId = userId,
        clientUuid = deps.uuidGenerator(),
        localDate = dateStr,
        loggedTsUtc = now,
        mealType = slot.wireValue,
        foodClientUuid = foodUuid,
        name = name,
        quantityMult = 1.0,
        servingLabel = label,
        kcal = nutrients.kcal,
        proteinG = nutrients.proteinG,
        carbsG = nutrients.carbsG,
        fatG = nutrients.fatG,
        fiberG = nutrients.fiberG,
        sugarG = nutrients.sugarG,
        sodiumMg = nutrients.sodiumMg,
        alcoholKcal = nutrients.alcoholKcal,
        source = source,
        createdUtc = now,
        updatedUtc = now,
        syncState = SyncState.PENDING_PUSH
    )

    private data class ScaledNutritionInput(
        val kcal: Double,
        val proteinG: Double?,
        val carbsG: Double?,
        val fatG: Double?,
        val fiberG: Double?,
        val sugarG: Double?,
        val sodiumMg: Double?,
        val alcoholKcal: Double?
    )

    fun setAiInputText(text: String) {
        aiStateFlow.update { it.copy(inputText = text, error = null) }
    }

    fun estimateWithAi() {
        val text = aiStateFlow.value.inputText.trim()
        if (text.length < 2) {
            aiStateFlow.update { it.copy(error = AiEstimateError.EMPTY_INPUT) }
            return
        }
        val resolver = deps.endpointResolver
        val factory = deps.apiClientFactory
        if (resolver == null || factory == null) {
            aiStateFlow.update { it.copy(error = AiEstimateError.NO_SERVER_CONFIGURED) }
            return
        }
        viewModelScope.launch {
            aiStateFlow.update { it.copy(isEstimating = true, error = null, estimate = null) }
            val baseUrl = when (val reachability = resolver.resolveEndpoint()) {
                is ReachabilityResult.LocalLan -> reachability.baseUrl
                is ReachabilityResult.RemoteVpn -> reachability.baseUrl
                is ReachabilityResult.NotConfigured -> {
                    aiStateFlow.update {
                        it.copy(isEstimating = false, error = AiEstimateError.NO_SERVER_CONFIGURED)
                    }
                    return@launch
                }
                else -> {
                    aiStateFlow.update {
                        it.copy(isEstimating = false, error = AiEstimateError.OFFLINE_OR_UNREACHABLE)
                    }
                    return@launch
                }
            }
            val result = runCatching {
                factory.createService(baseUrl).estimateMealText(
                    request = EstimateTextRequestDto(text = text),
                    userId = _uiState.value.activeUserSlug
                )
            }
            result.onSuccess { dto ->
                aiStateFlow.update { it.copy(isEstimating = false, estimate = dto, error = null) }
            }.onFailure { err ->
                val mapped = when (err) {
                    is HttpException -> AiEstimateError.PROVIDER_UNAVAILABLE
                    is IOException -> AiEstimateError.OFFLINE_OR_UNREACHABLE
                    else -> AiEstimateError.PROVIDER_UNAVAILABLE
                }
                aiStateFlow.update { it.copy(isEstimating = false, error = mapped) }
            }
        }
    }

    fun clearAiEstimate() {
        aiStateFlow.update { it.copy(estimate = null, error = null) }
    }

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

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0

    private data class FilterParams(
        val slot: MealSlot,
        val tab: FoodPickerTab,
        val query: String,
        val favoritesOnly: Boolean
    )

    private data class AiFlowState(
        val inputText: String = "",
        val isEstimating: Boolean = false,
        val estimate: EstimatedNutritionResponseDto? = null,
        val error: AiEstimateError? = null
    )

    private data class CatalogBundle(
        val foods: List<FoodItemEntity>,
        val recentEntries: List<MealEntryEntity>,
        val combos: List<MealComboEntity>,
        val comboItems: List<MealComboItemEntity>
    )

    companion object {
        private const val RECENT_HISTORY_SECONDS = 30L * 86400L
    }
}
