package com.watchcompanion.app.ui.diet

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.diet.BarcodeLookupRepository
import com.watchcompanion.app.data.diet.BarcodeLookupResult
import com.watchcompanion.app.data.diet.MealPhotoImporter
import com.watchcompanion.app.data.diet.PhotoEstimateRepository
import com.watchcompanion.app.data.diet.PhotoEstimateResult
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.FrontOfPackMatch
import com.watchcompanion.app.domain.FrontOfPackMatcher
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.NutritionLabelParser
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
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

enum class ScannerMode {
    BARCODE,
    PHOTO_VLM,
    LABEL_OCR
}

enum class BarcodeMissReason {
    NOT_FOUND,
    OFFLINE,
    OFF_DISABLED,
    NETWORK_ERROR
}

enum class VlmFailureReason {
    NOT_CONFIGURED,
    OFFLINE,
    PROVIDER_UNAVAILABLE
}

sealed interface ScannerStatus {
    data object Idle : ScannerStatus
    data class SearchingBarcode(val barcode: String) : ScannerStatus
    data class BarcodeMiss(val barcode: String, val reason: BarcodeMissReason, val detail: String = "") : ScannerStatus
    data object RunningOcr : ScannerStatus
    data object RunningVlm : ScannerStatus
    data class PhotoLocalMatches(val matches: List<FrontOfPackMatch>, val imageBase64: String, val ocrHint: String) :
        ScannerStatus
    data class VlmUnavailable(val reason: VlmFailureReason, val detail: String = "", val ocrHint: String = "") :
        ScannerStatus
    data object ReadyToConfirm : ScannerStatus
}

data class ScannerConfirmationDraft(
    val name: String = "",
    val brand: String = "",
    val barcode: String? = null,
    val servingLabel: String = "1 serving",
    val servingGrams: String = "",
    val kcal: String = "",
    val proteinG: String = "",
    val carbsG: String = "",
    val fatG: String = "",
    val fiberG: String = "",
    val sugarG: String = "",
    val sodiumMg: String = "",
    val alcoholKcal: String = "",
    val source: String = "manual",
    val confidenceNote: String = "",
    val ocrMatchedFields: Int? = null,
    val saveToCatalog: Boolean = true,
    val existingFoodClientUuid: String? = null
)

data class DietScannerDependencies(
    val dietDao: DietDao,
    val dailyNoteDao: DailyNoteDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val barcodeLookupRepository: BarcodeLookupRepository,
    val photoEstimateRepository: PhotoEstimateRepository,
    val mealPhotoImporter: MealPhotoImporter? = null,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    constructor(container: AppContainer) : this(
        dietDao = container.database.dietDao(),
        dailyNoteDao = container.database.dailyNoteDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        barcodeLookupRepository = container.barcodeLookupRepository,
        photoEstimateRepository = container.photoEstimateRepository,
        mealPhotoImporter = container.mealPhotoImporter,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock
    )
}

data class DietScannerUiState(
    val activeUserId: Long? = null,
    val activeUserSlug: String? = null,
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedSlot: MealSlot = MealSlot.LUNCH,
    val activeMode: ScannerMode = ScannerMode.BARCODE,
    val torchEnabled: Boolean = false,
    val pendingBarcode: String? = null,
    val autoTagAlcoholEnabled: Boolean = true,
    val localFoods: List<FoodItemEntity> = emptyList(),
    val status: ScannerStatus = ScannerStatus.Idle,
    val confirmationDraft: ScannerConfirmationDraft? = null,
    val mealGroupUuid: String = UUID.randomUUID().toString(),
    val savedAngleCount: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class DietScannerViewModel(
    private val deps: DietScannerDependencies,
    initialDate: LocalDate,
    initialSlot: MealSlot,
    initialMode: ScannerMode
) : ViewModel() {
    constructor(
        container: AppContainer,
        initialDate: LocalDate,
        initialSlot: MealSlot,
        initialMode: ScannerMode
    ) : this(DietScannerDependencies(container), initialDate, initialSlot, initialMode)

    private val _uiState = MutableStateFlow(
        DietScannerUiState(
            selectedDate = initialDate,
            selectedSlot = initialSlot,
            activeMode = initialMode,
            mealGroupUuid = deps.uuidGenerator()
        )
    )
    val uiState: StateFlow<DietScannerUiState> = _uiState.asStateFlow()

    private var lastHandledBarcode: String? = null
    private var pendingOcrBitmap: Bitmap? = null
    private var pendingOcrCapturedTs: Long? = null
    private var pendingOcrCoords: Pair<Double, Double>? = null

    init {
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
                    flowOf(ActiveCatalogSnapshot(null, slug, autoTag, emptyList()))
                } else {
                    deps.dietDao.observeFoodItems(userId).flatMapLatest { foods ->
                        flowOf(ActiveCatalogSnapshot(userId, slug, autoTag, foods))
                    }
                }
            }.collect { snapshot ->
                _uiState.update { current ->
                    current.copy(
                        activeUserId = snapshot.userId,
                        activeUserSlug = snapshot.slug?.takeIf { it.isNotEmpty() },
                        autoTagAlcoholEnabled = snapshot.autoTag,
                        localFoods = snapshot.foods
                    )
                }
            }
        }
    }

    fun selectMode(mode: ScannerMode) {
        lastHandledBarcode = null
        _uiState.update {
            it.copy(
                activeMode = mode,
                status = ScannerStatus.Idle,
                confirmationDraft = null
            )
        }
    }

    fun selectSlot(slot: MealSlot) {
        _uiState.update { it.copy(selectedSlot = slot) }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun resetScanner() {
        lastHandledBarcode = null
        _uiState.update {
            it.copy(
                status = ScannerStatus.Idle,
                confirmationDraft = null
            )
        }
    }

    @Suppress("ReturnCount")
    fun onBarcodeDetected(rawCode: String) {
        val code = rawCode.trim()
        if (code.isEmpty()) return
        val state = _uiState.value
        if (state.activeMode != ScannerMode.BARCODE) return
        if (state.status is ScannerStatus.SearchingBarcode || state.status == ScannerStatus.ReadyToConfirm) return
        if (code == lastHandledBarcode && state.status !is ScannerStatus.Idle) return
        val userId = state.activeUserId ?: return
        lastHandledBarcode = code

        viewModelScope.launch {
            _uiState.update { it.copy(status = ScannerStatus.SearchingBarcode(code)) }
            when (val result = deps.barcodeLookupRepository.lookup(userId, state.activeUserSlug, code)) {
                is BarcodeLookupResult.LocalHit -> populateFromFoodItem(result.foodItem)
                is BarcodeLookupResult.RemoteHit -> populateFromFoodItem(result.foodItem)
                is BarcodeLookupResult.NotFound -> _uiState.update {
                    it.copy(status = ScannerStatus.BarcodeMiss(result.barcode, BarcodeMissReason.NOT_FOUND))
                }
                is BarcodeLookupResult.OffDisabled -> _uiState.update {
                    it.copy(status = ScannerStatus.BarcodeMiss(result.barcode, BarcodeMissReason.OFF_DISABLED))
                }
                is BarcodeLookupResult.OfflineMiss -> _uiState.update {
                    it.copy(status = ScannerStatus.BarcodeMiss(result.barcode, BarcodeMissReason.OFFLINE))
                }
                is BarcodeLookupResult.NetworkError -> _uiState.update {
                    it.copy(
                        status = ScannerStatus.BarcodeMiss(
                            result.barcode,
                            BarcodeMissReason.NETWORK_ERROR,
                            result.message
                        )
                    )
                }
            }
        }
    }

    fun switchToLabelOcrWithBarcode(barcode: String) {
        lastHandledBarcode = null
        _uiState.update {
            it.copy(
                activeMode = ScannerMode.LABEL_OCR,
                pendingBarcode = barcode.trim().takeIf { code -> code.isNotEmpty() },
                status = ScannerStatus.Idle,
                confirmationDraft = null
            )
        }
    }

    fun setRunningOcr() {
        _uiState.update { it.copy(status = ScannerStatus.RunningOcr) }
    }

    /**
     * Unified smart cascade for any snapped camera bitmap or single gallery image:
     * 1. Barcode -> lookup local / Open Food Facts
     * 2. Nutrition label OCR (`kcal != null && matchedFieldCount >= 2`) -> pre-filled confirm card
     *    with option to Save to Pending Instead
     * 3. Meal Photo -> save under session `mealGroupUuid` with GPS & increment angle counter.
     */
    fun onUnifiedPhotoCaptured(
        bitmap: Bitmap,
        barcode: String?,
        ocrText: String,
        capturedEpochSeconds: Long? = null,
        latitude: Double? = null,
        longitude: Double? = null
    ) {
        val trimmedBarcode = barcode?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedBarcode != null) {
            bitmap.recycle()
            onBarcodeDetected(trimmedBarcode)
            return
        }

        val parsed = NutritionLabelParser.parse(ocrText)
        if (parsed.kcal != null && parsed.matchedFieldCount >= 2) {
            pendingOcrBitmap?.recycle()
            pendingOcrBitmap = bitmap
            pendingOcrCapturedTs = capturedEpochSeconds
            pendingOcrCoords = if (latitude != null && longitude != null) latitude to longitude else null
            onLabelOcrTextExtracted(ocrText)
            return
        }

        saveBitmapToPending(
            bitmap = bitmap,
            capturedEpochSeconds = capturedEpochSeconds,
            latitude = latitude,
            longitude = longitude
        )
    }

    fun saveCurrentPhotoToPending() {
        val bitmap = pendingOcrBitmap ?: return
        val ts = pendingOcrCapturedTs
        val coords = pendingOcrCoords
        pendingOcrBitmap = null
        pendingOcrCapturedTs = null
        pendingOcrCoords = null
        saveBitmapToPending(
            bitmap = bitmap,
            capturedEpochSeconds = ts,
            latitude = coords?.first,
            longitude = coords?.second
        )
    }

    private fun saveBitmapToPending(
        bitmap: Bitmap,
        capturedEpochSeconds: Long?,
        latitude: Double?,
        longitude: Double?
    ) {
        val importer = deps.mealPhotoImporter
        val userId = _uiState.value.activeUserId
        if (importer == null || userId == null) {
            bitmap.recycle()
            _uiState.update { it.copy(status = ScannerStatus.Idle) }
            return
        }
        val state = _uiState.value
        viewModelScope.launch {
            try {
                importer.importBitmap(
                    userId = userId,
                    bitmap = bitmap,
                    mealGroupUuid = state.mealGroupUuid,
                    mealTypeOverride = state.selectedSlot.wireValue,
                    capturedTsUtc = capturedEpochSeconds ?: deps.clock.nowEpochSeconds(),
                    latitude = latitude,
                    longitude = longitude
                )
                deps.onTriggerForegroundSync()
                _uiState.update {
                    it.copy(
                        status = ScannerStatus.Idle,
                        confirmationDraft = null,
                        savedAngleCount = it.savedAngleCount + 1
                    )
                }
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    fun onGalleryImagesPicked(
        uris: List<Uri>,
        analyzeBitmap: (Bitmap, (barcode: String?, ocrText: String) -> Unit) -> Unit
    ) {
        if (uris.isEmpty()) return
        val importer = deps.mealPhotoImporter ?: return
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScannerStatus.RunningOcr) }
            val staged = importer.stageUris(uris)
            if (staged.isEmpty()) {
                _uiState.update { it.copy(status = ScannerStatus.Idle) }
                return@launch
            }
            if (staged.size == 1) {
                val single = staged.first()
                val bitmap = importer.decodeBitmapFromUri(uris.first())
                single.tempFile.delete()
                if (bitmap == null) {
                    _uiState.update { it.copy(status = ScannerStatus.Idle) }
                    return@launch
                }
                analyzeBitmap(bitmap) { barcode, ocrText ->
                    onUnifiedPhotoCaptured(
                        bitmap = bitmap,
                        barcode = barcode,
                        ocrText = ocrText,
                        capturedEpochSeconds = single.capturedEpochSeconds,
                        latitude = single.latitude,
                        longitude = single.longitude
                    )
                }
            } else {
                val state = _uiState.value
                val first = staged.first()
                val created = importer.commitStagedPhotos(
                    userId = userId,
                    staged = staged,
                    capturedTsUtc = first.capturedEpochSeconds,
                    mealType = state.selectedSlot.wireValue
                )
                if (created.isNotEmpty()) {
                    deps.onTriggerForegroundSync()
                }
                _uiState.update {
                    it.copy(
                        status = ScannerStatus.Idle,
                        confirmationDraft = null,
                        savedAngleCount = it.savedAngleCount + created.size
                    )
                }
            }
        }
    }

    fun onLabelOcrTextExtracted(rawText: String) {
        val parsed = NutritionLabelParser.parse(rawText)
        val pendingBarcode = _uiState.value.pendingBarcode
        _uiState.update {
            it.copy(
                status = ScannerStatus.ReadyToConfirm,
                confirmationDraft = ScannerConfirmationDraft(
                    name = "",
                    brand = "",
                    barcode = pendingBarcode,
                    servingLabel = parsed.servingSizeLabel ?: "1 serving",
                    servingGrams = parsed.servingGrams?.let(::formatNum).orEmpty(),
                    kcal = parsed.kcal?.let(::formatNum).orEmpty(),
                    proteinG = parsed.proteinG?.let(::formatNum).orEmpty(),
                    carbsG = parsed.carbsG?.let(::formatNum).orEmpty(),
                    fatG = parsed.fatG?.let(::formatNum).orEmpty(),
                    fiberG = parsed.fiberG?.let(::formatNum).orEmpty(),
                    sugarG = parsed.sugarG?.let(::formatNum).orEmpty(),
                    sodiumMg = parsed.sodiumMg?.let(::formatNum).orEmpty(),
                    source = "ocr",
                    ocrMatchedFields = parsed.matchedFieldCount,
                    saveToCatalog = true
                )
            )
        }
    }

    fun setRunningVlm() {
        _uiState.update { it.copy(status = ScannerStatus.RunningVlm) }
    }

    fun onPhotoCaptured(ocrText: String, imageBase64: String) {
        val state = _uiState.value
        val matches = FrontOfPackMatcher.match(ocrText, state.localFoods)
        if (matches.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    status = ScannerStatus.PhotoLocalMatches(
                        matches = matches,
                        imageBase64 = imageBase64,
                        ocrHint = ocrText.trim().take(200)
                    )
                )
            }
            return
        }
        requestVlmEstimate(imageBase64, ocrText.trim().take(200))
    }

    fun selectLocalPhotoMatch(food: FoodItemEntity) {
        populateFromFoodItem(food)
    }

    fun requestVlmEstimate(imageBase64: String, hint: String) {
        val userSlug = _uiState.value.activeUserSlug
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScannerStatus.RunningVlm) }
            when (val result = deps.photoEstimateRepository.estimatePhoto(imageBase64, hint, userSlug)) {
                is PhotoEstimateResult.Success -> {
                    val est = result.estimate
                    _uiState.update {
                        it.copy(
                            status = ScannerStatus.ReadyToConfirm,
                            confirmationDraft = ScannerConfirmationDraft(
                                name = est.name.trim(),
                                servingLabel = est.servingSizeLabel.trim().ifEmpty { "1 serving" },
                                kcal = formatNum(est.kcal),
                                proteinG = est.proteinG?.let(::formatNum).orEmpty(),
                                carbsG = est.carbsG?.let(::formatNum).orEmpty(),
                                fatG = est.fatG?.let(::formatNum).orEmpty(),
                                source = est.source.ifBlank { "vision_ai" },
                                confidenceNote = est.confidenceNote.trim(),
                                saveToCatalog = true
                            )
                        )
                    }
                }
                is PhotoEstimateResult.NotConfigured -> _uiState.update {
                    it.copy(status = ScannerStatus.VlmUnavailable(VlmFailureReason.NOT_CONFIGURED, ocrHint = hint))
                }
                is PhotoEstimateResult.Offline -> _uiState.update {
                    it.copy(status = ScannerStatus.VlmUnavailable(VlmFailureReason.OFFLINE, ocrHint = hint))
                }
                is PhotoEstimateResult.ProviderUnavailable -> _uiState.update {
                    it.copy(
                        status = ScannerStatus.VlmUnavailable(
                            VlmFailureReason.PROVIDER_UNAVAILABLE,
                            detail = result.message,
                            ocrHint = hint
                        )
                    )
                }
            }
        }
    }

    fun updateConfirmationDraft(transform: (ScannerConfirmationDraft) -> ScannerConfirmationDraft) {
        _uiState.update { state ->
            val current = state.confirmationDraft ?: return@update state
            state.copy(confirmationDraft = transform(current))
        }
    }

    fun confirmAndLog(onLogged: () -> Unit) {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        val draft = state.confirmationDraft ?: return
        val trimmedName = draft.name.trim()
        val kcalVal = draft.kcal.trim().toDoubleOrNull()?.takeIf { it >= 0.0 } ?: return
        if (trimmedName.isEmpty()) return

        val label = draft.servingLabel.trim().ifEmpty { "1 serving" }
        val grams = draft.servingGrams.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val p = draft.proteinG.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val c = draft.carbsG.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val f = draft.fatG.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val fib = draft.fiberG.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val sug = draft.sugarG.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val sod = draft.sodiumMg.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val alc = draft.alcoholKcal.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }?.let(::round1)
        val roundedKcal = round1(kcalVal)

        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val dateStr = state.selectedDate.toString()

            val foodUuid = resolveOrSaveFoodItem(
                userId = userId,
                draft = draft,
                trimmedName = trimmedName,
                label = label,
                grams = grams,
                kcal = roundedKcal,
                p = p,
                c = c,
                f = f,
                fib = fib,
                sug = sug,
                sod = sod,
                alc = alc,
                now = now
            )

            deps.dietDao.upsertMealEntry(
                MealEntryEntity(
                    userId = userId,
                    clientUuid = deps.uuidGenerator(),
                    localDate = dateStr,
                    loggedTsUtc = now,
                    mealType = state.selectedSlot.wireValue,
                    foodClientUuid = foodUuid,
                    name = trimmedName,
                    quantityMult = 1.0,
                    servingLabel = label,
                    kcal = roundedKcal,
                    proteinG = p,
                    carbsG = c,
                    fatG = f,
                    fiberG = fib,
                    sugarG = sug,
                    sodiumMg = sod,
                    alcoholKcal = alc,
                    source = draft.source,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
            if (state.autoTagAlcoholEnabled && (alc ?: 0.0) > 0.0) {
                ensureAlcoholTag(userId, dateStr, now)
            }
            deps.onTriggerForegroundSync()
            onLogged()
        }
    }

    @Suppress("LongParameterList")
    private suspend fun resolveOrSaveFoodItem(
        userId: Long,
        draft: ScannerConfirmationDraft,
        trimmedName: String,
        label: String,
        grams: Double?,
        kcal: Double,
        p: Double?,
        c: Double?,
        f: Double?,
        fib: Double?,
        sug: Double?,
        sod: Double?,
        alc: Double?,
        now: Long
    ): String? {
        val existingUuid = draft.existingFoodClientUuid
        if (existingUuid != null) {
            val existing = deps.dietDao.getFoodItemIncludingDeleted(userId, existingUuid)
            if (existing != null && isFoodUnchanged(existing, trimmedName, kcal, p, c, f, label)) {
                return existingUuid
            }
            if (existing != null && draft.saveToCatalog) {
                deps.dietDao.upsertFoodItem(
                    existing.copy(
                        name = trimmedName,
                        brand = draft.brand.trim(),
                        barcode = draft.barcode ?: existing.barcode,
                        servingSizeLabel = label,
                        servingGrams = grams,
                        kcal = kcal,
                        proteinG = p,
                        carbsG = c,
                        fatG = f,
                        fiberG = fib,
                        sugarG = sug,
                        sodiumMg = sod,
                        alcoholKcal = alc,
                        updatedUtc = now,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
                return existingUuid
            }
        }
        if (!draft.saveToCatalog) return null
        val newUuid = deps.uuidGenerator()
        deps.dietDao.upsertFoodItem(
            FoodItemEntity(
                userId = userId,
                clientUuid = newUuid,
                name = trimmedName,
                brand = draft.brand.trim(),
                barcode = draft.barcode,
                servingSizeLabel = label,
                servingGrams = grams,
                kcal = kcal,
                proteinG = p,
                carbsG = c,
                fatG = f,
                fiberG = fib,
                sugarG = sug,
                sodiumMg = sod,
                alcoholKcal = alc,
                source = draft.source,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        return newUuid
    }

    private fun isFoodUnchanged(
        existing: FoodItemEntity,
        name: String,
        kcal: Double,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
        servingLabel: String
    ): Boolean = existing.name == name &&
        existing.kcal == kcal &&
        existing.proteinG == proteinG &&
        existing.carbsG == carbsG &&
        existing.fatG == fatG &&
        existing.servingSizeLabel == servingLabel

    private fun populateFromFoodItem(food: FoodItemEntity) {
        _uiState.update {
            it.copy(
                status = ScannerStatus.ReadyToConfirm,
                confirmationDraft = ScannerConfirmationDraft(
                    name = food.name,
                    brand = food.brand,
                    barcode = food.barcode,
                    servingLabel = food.servingSizeLabel,
                    servingGrams = food.servingGrams?.let(::formatNum).orEmpty(),
                    kcal = formatNum(food.kcal),
                    proteinG = food.proteinG?.let(::formatNum).orEmpty(),
                    carbsG = food.carbsG?.let(::formatNum).orEmpty(),
                    fatG = food.fatG?.let(::formatNum).orEmpty(),
                    fiberG = food.fiberG?.let(::formatNum).orEmpty(),
                    sugarG = food.sugarG?.let(::formatNum).orEmpty(),
                    sodiumMg = food.sodiumMg?.let(::formatNum).orEmpty(),
                    alcoholKcal = food.alcoholKcal?.let(::formatNum).orEmpty(),
                    source = food.source,
                    saveToCatalog = true,
                    existingFoodClientUuid = food.clientUuid
                )
            )
        }
    }

    private suspend fun ensureAlcoholTag(userId: Long, localDate: String, now: Long) {
        val existing = deps.dailyNoteDao.getNoteIncludingDeleted(userId, localDate)
        if (existing != null && existing.deletedUtc != null) return
        val currentTags: List<String> = existing?.tagsJson?.let { raw ->
            runCatching { Json.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: emptyList()
        if (currentTags.any { it.equals("alcohol", ignoreCase = true) }) return
        val updatedTagsJson = Json.encodeToString(currentTags + "alcohol")
        val updated = existing?.copy(
            tagsJson = updatedTagsJson,
            updatedUtc = maxOf(existing.updatedUtc, now),
            syncState = SyncState.PENDING_PUSH
        ) ?: DailyNoteEntity(
            userId = userId,
            localDate = localDate,
            tagsJson = updatedTagsJson,
            createdUtc = now,
            updatedUtc = now,
            syncState = SyncState.PENDING_PUSH
        )
        deps.dailyNoteDao.upsert(updated)
    }

    private fun formatNum(value: Double): String = if (value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0

    private data class ActiveCatalogSnapshot(
        val userId: Long?,
        val slug: String?,
        val autoTag: Boolean,
        val foods: List<FoodItemEntity>
    )
}
