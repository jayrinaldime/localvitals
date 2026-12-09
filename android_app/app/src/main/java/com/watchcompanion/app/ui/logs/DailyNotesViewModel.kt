package com.watchcompanion.app.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.domain.NapWindow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DailyNotesDependencies(
    val dailyNoteDao: DailyNoteDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val selectedDateFlow: MutableStateFlow<LocalDate>? = null
) {
    constructor(container: AppContainer) : this(
        dailyNoteDao = container.database.dailyNoteDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock,
        selectedDateFlow = container.sharedSelectedDate
    )
}

enum class NoteSyncIndicator {
    EMPTY,
    SYNCED,
    PENDING_PUSH,
    UNSAVED
}

enum class NoteValidationError {
    INVALID_NAP_TIME,
    MAX_NAPS_EXCEEDED
}

data class DailyNotesUiState(
    val activeUserId: Long? = null,
    val selectedDate: LocalDate = LocalDate.now(),
    val todayDate: LocalDate = LocalDate.now(),
    val actualSleepStart: String? = null,
    val actualSleepEnd: String? = null,
    val sleepQuality: Int? = null,
    val hadNap: Boolean = false,
    val napWindows: List<NapWindow> = emptyList(),
    val selectedTags: List<String> = emptyList(),
    val notesText: String = "",
    val hasPersistedNote: Boolean = false,
    val persistedSyncState: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val hasPendingRemoteUpdate: Boolean = false,
    val validationError: NoteValidationError? = null
) {
    val syncIndicator: NoteSyncIndicator
        get() = when {
            hasUnsavedChanges -> NoteSyncIndicator.UNSAVED
            !hasPersistedNote -> NoteSyncIndicator.EMPTY
            persistedSyncState == SyncState.SYNCED -> NoteSyncIndicator.SYNCED
            else -> NoteSyncIndicator.PENDING_PUSH
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DailyNotesViewModel(private val deps: DailyNotesDependencies) : ViewModel() {
    constructor(container: AppContainer) : this(DailyNotesDependencies(container))

    private val initialToday = currentTodayDate()
    private val selectedDateFlow = deps.selectedDateFlow ?: MutableStateFlow(initialToday)
    private val _uiState = MutableStateFlow(
        DailyNotesUiState(
            selectedDate = initialToday,
            todayDate = initialToday
        )
    )
    val uiState: StateFlow<DailyNotesUiState> = _uiState.asStateFlow()

    private var loadedKey: Pair<Long, String>? = null
    private var baselineEntity: DailyNoteEntity? = null
    private var latestPersistedNote: DailyNoteEntity? = null

    init {
        observeSelectedNote()
    }

    private fun currentTodayDate(): LocalDate =
        Instant.ofEpochSecond(deps.clock.nowEpochSeconds()).atZone(deps.zoneId).toLocalDate()

    private fun observeSelectedNote() {
        val activeUserIdFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            val active = profiles.firstOrNull { it.userId == prefs.activeUserId }
                ?: profiles.firstOrNull { it.isDefault }
                ?: profiles.firstOrNull()
            active?.userId ?: prefs.activeUserId.takeIf { it != 0L }
        }.distinctUntilChanged()

        viewModelScope.launch {
            combine(activeUserIdFlow, selectedDateFlow) { uid, date -> uid to date }
                .flatMapLatest { (uid, date) ->
                    if (uid == null) {
                        flowOf(Triple(null, date, null))
                    } else {
                        deps.dailyNoteDao.observeNote(uid, date.toString()).map { note ->
                            Triple(uid, date, note)
                        }
                    }
                }
                .collect { (uid, date, entity) ->
                    handleNoteEmission(uid, date, entity)
                }
        }
    }

    private fun handleNoteEmission(uid: Long?, date: LocalDate, entity: DailyNoteEntity?) {
        val key = uid?.let { it to date.toString() }
        val keyChanged = key != loadedKey
        latestPersistedNote = entity
        val today = currentTodayDate()

        if (keyChanged || !_uiState.value.hasUnsavedChanges) {
            loadedKey = key
            baselineEntity = entity
            _uiState.value = hydrateStateFromEntity(
                uid = uid,
                date = date,
                today = today,
                entity = entity
            )
        } else {
            val remoteChanged = entity != baselineEntity
            _uiState.update { current ->
                current.copy(
                    activeUserId = uid,
                    selectedDate = date,
                    todayDate = today,
                    hasPersistedNote = entity != null,
                    persistedSyncState = entity?.syncState,
                    hasPendingRemoteUpdate = current.hasPendingRemoteUpdate || remoteChanged
                )
            }
        }
    }

    private fun hydrateStateFromEntity(
        uid: Long?,
        date: LocalDate,
        today: LocalDate,
        entity: DailyNoteEntity?
    ): DailyNotesUiState {
        val naps = DailyNoteCodec.parseNapWindows(entity?.napWindowsJson)
        return DailyNotesUiState(
            activeUserId = uid,
            selectedDate = date,
            todayDate = today,
            actualSleepStart = entity?.actualSleepStart,
            actualSleepEnd = entity?.actualSleepEnd,
            sleepQuality = entity?.actualSleepQuality,
            hadNap = naps.isNotEmpty(),
            napWindows = naps,
            selectedTags = DailyNoteCodec.parseTags(entity?.tagsJson),
            notesText = entity?.notes.orEmpty(),
            hasPersistedNote = entity != null,
            persistedSyncState = entity?.syncState,
            hasUnsavedChanges = false,
            hasPendingRemoteUpdate = false,
            validationError = null
        )
    }

    fun stepDate(days: Long) {
        selectedDateFlow.update { it.plusDays(days) }
    }

    fun selectDate(date: LocalDate) {
        selectedDateFlow.value = date
    }

    fun setBedtime(hhmm: String?) {
        _uiState.update {
            it.copy(
                actualSleepStart = hhmm,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun setWakeTime(hhmm: String?) {
        _uiState.update {
            it.copy(
                actualSleepEnd = hhmm,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun clearSleepTimes() {
        _uiState.update {
            it.copy(
                actualSleepStart = null,
                actualSleepEnd = null,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun toggleSleepQuality(quality: Int) {
        if (quality !in 1..5) return
        _uiState.update { current ->
            val next = if (current.sleepQuality == quality) null else quality
            current.copy(
                sleepQuality = next,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun setHadNap(enabled: Boolean) {
        _uiState.update { current ->
            val nextNaps = when {
                !enabled -> current.napWindows
                current.napWindows.isEmpty() -> listOf(NapWindow(start = "14:00", end = "14:30"))
                else -> current.napWindows
            }
            current.copy(
                hadNap = enabled,
                napWindows = nextNaps,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun addNapWindow(start: String = "14:00", end: String = "14:30") {
        _uiState.update { current ->
            if (current.napWindows.size >= DailyNoteCodec.MAX_NAP_WINDOWS) {
                current.copy(validationError = NoteValidationError.MAX_NAPS_EXCEEDED)
            } else {
                current.copy(
                    hadNap = true,
                    napWindows = current.napWindows + NapWindow(start = start, end = end),
                    hasUnsavedChanges = true,
                    validationError = null
                )
            }
        }
    }

    fun updateNapWindow(index: Int, start: String, end: String, note: String? = null) {
        _uiState.update { current ->
            if (index !in current.napWindows.indices) return@update current
            val updated = current.napWindows.toMutableList()
            updated[index] = NapWindow(start = start, end = end, note = note ?: updated[index].note)
            current.copy(
                napWindows = updated,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun removeNapWindow(index: Int) {
        _uiState.update { current ->
            if (index !in current.napWindows.indices) return@update current
            val updated = current.napWindows.toMutableList().apply { removeAt(index) }
            current.copy(
                hadNap = updated.isNotEmpty(),
                napWindows = updated,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun toggleTag(tag: String) {
        val normalized = DailyNoteCodec.normalizeTag(tag)
        if (normalized.isEmpty()) return
        _uiState.update { current ->
            val updated = if (normalized in current.selectedTags) {
                current.selectedTags - normalized
            } else {
                current.selectedTags + normalized
            }
            current.copy(
                selectedTags = updated,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun addCustomTag(rawTag: String) {
        val normalized = DailyNoteCodec.normalizeTag(rawTag)
        if (normalized.isEmpty()) return
        _uiState.update { current ->
            if (normalized in current.selectedTags) {
                current
            } else {
                current.copy(
                    selectedTags = current.selectedTags + normalized,
                    hasUnsavedChanges = true,
                    validationError = null
                )
            }
        }
    }

    fun updateNotesText(text: String) {
        _uiState.update {
            it.copy(
                notesText = text,
                hasUnsavedChanges = true,
                validationError = null
            )
        }
    }

    fun reloadFromPersisted() {
        val entity = latestPersistedNote
        baselineEntity = entity
        _uiState.update { current ->
            hydrateStateFromEntity(
                uid = current.activeUserId,
                date = current.selectedDate,
                today = currentTodayDate(),
                entity = entity
            )
        }
    }

    fun saveNote() {
        val state = _uiState.value
        val uid = state.activeUserId ?: return
        val localDate = state.selectedDate.toString()

        if (state.hadNap &&
            state.napWindows.any { !DailyNoteCodec.isValidHhmm(it.start) || !DailyNoteCodec.isValidHhmm(it.end) }
        ) {
            _uiState.update { it.copy(validationError = NoteValidationError.INVALID_NAP_TIME) }
            return
        }

        val now = deps.clock.nowEpochSeconds()
        viewModelScope.launch {
            val existing = deps.dailyNoteDao.getNoteIncludingDeleted(uid, localDate)
            val entity = DailyNoteEntity(
                userId = uid,
                localDate = localDate,
                actualSleepStart = state.actualSleepStart?.takeIf { DailyNoteCodec.isValidHhmm(it) },
                actualSleepEnd = state.actualSleepEnd?.takeIf { DailyNoteCodec.isValidHhmm(it) },
                actualSleepQuality = state.sleepQuality,
                napWindowsJson = if (state.hadNap) DailyNoteCodec.encodeNapWindows(state.napWindows) else null,
                tagsJson = DailyNoteCodec.encodeTags(state.selectedTags),
                notes = state.notesText.trim(),
                createdUtc = existing?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            baselineEntity = entity
            _uiState.update {
                it.copy(
                    hasUnsavedChanges = false,
                    hasPendingRemoteUpdate = false,
                    validationError = null,
                    hasPersistedNote = true,
                    persistedSyncState = SyncState.PENDING_PUSH
                )
            }
            deps.dailyNoteDao.upsert(entity)
            deps.onTriggerForegroundSync()
        }
    }

    fun deleteNote() {
        val state = _uiState.value
        val uid = state.activeUserId ?: return
        val localDate = state.selectedDate.toString()
        val now = deps.clock.nowEpochSeconds()

        viewModelScope.launch {
            baselineEntity = null
            latestPersistedNote = null
            _uiState.update {
                hydrateStateFromEntity(
                    uid = uid,
                    date = state.selectedDate,
                    today = currentTodayDate(),
                    entity = null
                )
            }
            deps.dailyNoteDao.softDelete(
                userId = uid,
                localDate = localDate,
                deletedUtc = now,
                updatedUtc = now
            )
            deps.onTriggerForegroundSync()
        }
    }
}
