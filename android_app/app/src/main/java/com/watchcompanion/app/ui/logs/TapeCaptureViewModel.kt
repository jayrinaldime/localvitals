package com.watchcompanion.app.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.watchcompanion.app.ble.protocol.TapeBodyPart
import com.watchcompanion.app.ble.tape.RenphoTapeClient
import com.watchcompanion.app.ble.tape.TapeBleEvent
import com.watchcompanion.app.ble.tape.TapeConnectionState
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.TapeDao
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.ProfileUnits
import com.watchcompanion.app.domain.TapeUnit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.round
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class TapeCaptureDependencies(
    val tapeDao: TapeDao,
    val profileDao: ProfileDao,
    val preferencesRepository: PreferencesRepository,
    val renphoTapeClient: RenphoTapeClient,
    val onTriggerForegroundSync: () -> Unit,
    val clock: Clock,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    constructor(container: AppContainer) : this(
        tapeDao = container.database.tapeDao(),
        profileDao = container.database.profileDao(),
        preferencesRepository = container.preferencesRepository,
        renphoTapeClient = container.renphoTapeClient,
        onTriggerForegroundSync = { container.syncCoordinator.triggerForegroundSync() },
        clock = container.clock
    )
}

data class TapeCaptureUiState(
    val activeUserId: Long? = null,
    val activeProfileName: String = "",
    val tapeUnit: TapeUnit = TapeUnit.CM,
    val localDate: String = LocalDate.now().toString(),
    val editingSessionClientUuid: String? = null,
    val notes: String = "",
    val activePartKey: String = TapeBodyPart.NECK.partKey,
    val lockedPartsCm: Map<String, Double> = emptyMap(),
    val lastLoggedByPartCm: Map<String, Double> = emptyMap(),
    val customPartLabels: Map<String, String> = emptyMap(),
    val presets: List<BodyTapePresetEntity> = emptyList(),
    val selectedPresetUuid: String? = null, // null = All
    val visiblePartKeys: List<String> = STANDARD_PART_KEYS,
    val manualDialCm: Double = 0.0,
    val liveValueCm: Double? = null,
    val connectionState: TapeConnectionState = TapeConnectionState.Idle,
    val isLiveMode: Boolean = false,
    val fellBackToManualOnSleep: Boolean = false,
    val hapticChimeEnabled: Boolean = true,
    val offlinePromptCount: Int? = null,
    val isSaving: Boolean = false
) {
    companion object {
        val STANDARD_PART_KEYS: List<String> = TapeBodyPart.entries
            .filter { it.isStandard }
            .map { it.partKey }
    }
}

sealed interface TapeCaptureEffect {
    data object PlaySaveFeedback : TapeCaptureEffect
    data object SessionSaved : TapeCaptureEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class TapeCaptureViewModel(
    private val deps: TapeCaptureDependencies,
    private val initialSessionClientUuid: String? = null
) : ViewModel() {
    constructor(container: AppContainer, sessionClientUuid: String? = null) : this(
        TapeCaptureDependencies(container),
        sessionClientUuid
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val _uiState = MutableStateFlow(
        TapeCaptureUiState(
            editingSessionClientUuid = initialSessionClientUuid,
            localDate = Instant.ofEpochSecond(deps.clock.nowEpochSeconds())
                .atZone(deps.zoneId)
                .toLocalDate()
                .toString()
        )
    )
    val uiState: StateFlow<TapeCaptureUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<TapeCaptureEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<TapeCaptureEffect> = _effects.asSharedFlow()

    private var activeMac: String? = null
    private var offlinePolicy: String = AppPreferences.TAPE_OFFLINE_POLICY_ASK
    private var initializedEditSession = false
    private var pendingJumpPart: TapeBodyPart? = null
    private var pendingJumpEpochMs: Long = 0L

    init {
        observeProfileAndTapeData()
        observeBle()
    }

    fun startBleCapture() {
        deps.renphoTapeClient.startPassiveScan(autoConnect = true)
    }

    fun stopBleCapture() {
        deps.renphoTapeClient.stop()
    }

    override fun onCleared() {
        super.onCleared()
        deps.renphoTapeClient.stop()
    }

    @Suppress("LongMethod")
    private fun observeProfileAndTapeData() {
        val activeProfileFlow = combine(
            deps.preferencesRepository.preferencesFlow,
            deps.profileDao.observeProfiles()
        ) { prefs, profiles ->
            offlinePolicy = prefs.tapeOfflinePolicy
            val active = profiles.firstOrNull { it.userId == prefs.activeUserId }
                ?: profiles.firstOrNull { it.isDefault }
                ?: profiles.firstOrNull()
            Triple(active, prefs.tapeHapticChimeEnabled, prefs)
        }.distinctUntilChanged()

        viewModelScope.launch {
            activeProfileFlow.flatMapLatest { (profile, hapticEnabled, _) ->
                if (profile == null) {
                    flowOf(null)
                } else {
                    combine(
                        deps.tapeDao.observeMeasurements(profile.userId),
                        deps.tapeDao.observeCustomParts(profile.userId),
                        deps.tapeDao.observePresets(profile.userId)
                    ) { measurements, customParts, presets ->
                        Triple(profile to hapticEnabled, measurements, customParts to presets)
                    }
                }
            }.collect { payload ->
                if (payload == null) return@collect
                val (profileAndHaptic, measurements, customAndPresets) = payload
                val (profile, hapticEnabled) = profileAndHaptic
                val (customParts, presets) = customAndPresets

                if (!initializedEditSession && initialSessionClientUuid != null) {
                    initializedEditSession = true
                    val sess = deps.tapeDao.getSession(profile.userId, initialSessionClientUuid)
                    val sessMeas = deps.tapeDao.getSessionMeasurements(
                        profile.userId,
                        initialSessionClientUuid
                    )
                    if (sess != null) {
                        _uiState.update { cur ->
                            cur.copy(
                                localDate = sess.localDate,
                                notes = sess.notes,
                                lockedPartsCm = sessMeas.associate { it.partKey to it.valueCm }
                            )
                        }
                    }
                }

                val units = ProfileUnits.resolve(
                    unitSystem = profile.unitSystem,
                    weightUnit = profile.weightUnit,
                    heightUnit = profile.heightUnit,
                    tapeUnit = profile.tapeUnit
                )
                val customLabels = customParts.associate { it.slotKey to it.label }
                val lastByPart = measurements
                    .sortedByDescending { it.updatedUtc }
                    .distinctBy { it.partKey }
                    .associate { it.partKey to it.valueCm }

                _uiState.update { cur ->
                    val visible = resolveVisibleParts(cur.selectedPresetUuid, presets, customLabels)
                    val nextActive = if (cur.activePartKey in visible) {
                        cur.activePartKey
                    } else {
                        visible.firstOrNull() ?: TapeBodyPart.NECK.partKey
                    }
                    cur.copy(
                        activeUserId = profile.userId,
                        activeProfileName = profile.displayName,
                        tapeUnit = units.tapeUnit,
                        customPartLabels = customLabels,
                        presets = presets,
                        lastLoggedByPartCm = lastByPart,
                        visiblePartKeys = visible,
                        activePartKey = nextActive,
                        hapticChimeEnabled = hapticEnabled,
                        manualDialCm = cur.lockedPartsCm[nextActive] ?: 0.0
                    )
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "ComplexCondition")
    private fun observeBle() {
        viewModelScope.launch {
            deps.renphoTapeClient.connectionState.collect { state ->
                if (state is TapeConnectionState.Connected) {
                    activeMac = state.macAddress
                }
                _uiState.update { cur ->
                    val isConnected = state is TapeConnectionState.Connected
                    val fellAsleep = state is TapeConnectionState.Sleeping
                    cur.copy(
                        connectionState = state,
                        isLiveMode = isConnected,
                        fellBackToManualOnSleep = if (isConnected) false else cur.fellBackToManualOnSleep || fellAsleep,
                        liveValueCm = if (isConnected) cur.liveValueCm else null
                    )
                }
            }
        }

        viewModelScope.launch {
            deps.renphoTapeClient.events.collect { event ->
                when (event) {
                    is TapeBleEvent.LiveReading -> {
                        val incomingKey = resolveSyncedPartKey(event.part)
                        _uiState.update { cur ->
                            val nextPart = incomingKey
                                ?.takeIf { it in cur.visiblePartKeys }
                                ?: cur.activePartKey
                            cur.copy(
                                liveValueCm = if (!event.isSleeping) event.valueCm else cur.liveValueCm,
                                isLiveMode = !event.isSleeping,
                                fellBackToManualOnSleep = event.isSleeping,
                                activePartKey = nextPart,
                                manualDialCm = if (nextPart != cur.activePartKey) {
                                    cur.lockedPartsCm[nextPart] ?: 0.0
                                } else {
                                    cur.manualDialCm
                                }
                            )
                        }
                    }
                    is TapeBleEvent.SavePart -> {
                        val key = event.part?.partKey ?: _uiState.value.activePartKey
                        if (event.valueCm > 0.0) {
                            lockPartValue(key, event.valueCm)
                        }
                    }
                    TapeBleEvent.SaveAll -> {
                        if (_uiState.value.lockedPartsCm.isNotEmpty()) {
                            saveSession()
                        }
                    }
                    is TapeBleEvent.PartSwitched -> {
                        val key = event.part.partKey
                        _uiState.update { cur ->
                            if (key in cur.visiblePartKeys) {
                                cur.copy(
                                    activePartKey = key,
                                    manualDialCm = cur.lockedPartsCm[key] ?: 0.0
                                )
                            } else {
                                cur
                            }
                        }
                    }
                    is TapeBleEvent.OfflinePrompt -> {
                        if (offlinePolicy == AppPreferences.TAPE_OFFLINE_POLICY_ASK) {
                            _uiState.update { it.copy(offlinePromptCount = event.count) }
                        }
                    }
                    is TapeBleEvent.OfflineSessionPulled -> {
                        persistOfflineSession(event.session.elapsedSecondsAgo, event.session.partsCm)
                    }
                    TapeBleEvent.Disconnected -> Unit
                }
            }
        }
    }

    fun selectPart(partKey: String) {
        val state = _uiState.value
        val dialTarget = state.lockedPartsCm[partKey] ?: 0.0
        _uiState.update { cur ->
            cur.copy(activePartKey = partKey, manualDialCm = dialTarget)
        }
        val part = TapeBodyPart.fromPartKey(partKey)
        if (part != null && part.isStandard && state.isLiveMode) {
            pendingJumpPart = part
            pendingJumpEpochMs = System.currentTimeMillis()
            viewModelScope.launch {
                deps.renphoTapeClient.jumpToPart(part)
            }
        }
    }

    fun updateManualDialCm(valueCm: Double) {
        _uiState.update { it.copy(manualDialCm = round(valueCm * 100.0) / 100.0) }
    }

    fun lockCurrentReading() {
        val state = _uiState.value
        val value = if (state.isLiveMode) {
            state.liveValueCm?.takeIf { it > 0.0 } ?: return
        } else {
            state.manualDialCm
        }
        lockPartValue(state.activePartKey, value)
    }

    @Suppress("ComplexCondition")
    private fun lockPartValue(partKey: String, valueCm: Double) {
        val rounded = round(valueCm * 100.0) / 100.0
        _uiState.update { cur ->
            val updatedLocked = cur.lockedPartsCm + (partKey to rounded)
            val nextPart = findNextUnmeasuredPart(cur.visiblePartKeys, partKey, updatedLocked)
                ?: cur.activePartKey
            val nextDial = updatedLocked[nextPart] ?: 0.0
            cur.copy(
                lockedPartsCm = updatedLocked,
                activePartKey = nextPart,
                manualDialCm = nextDial
            )
        }
        if (_uiState.value.hapticChimeEnabled) {
            _effects.tryEmit(TapeCaptureEffect.PlaySaveFeedback)
        }
        val part = TapeBodyPart.fromPartKey(partKey)
        val nextKey = _uiState.value.activePartKey
        val nextPart = TapeBodyPart.fromPartKey(nextKey)
        if (nextPart != null && nextPart.isStandard && nextPart != part && _uiState.value.isLiveMode) {
            pendingJumpPart = nextPart
            pendingJumpEpochMs = System.currentTimeMillis()
            viewModelScope.launch {
                deps.renphoTapeClient.jumpToPart(nextPart)
            }
        }
    }

    fun selectPreset(presetUuid: String?) {
        var nextActiveToJump: String? = null
        _uiState.update { cur ->
            val visible = resolveVisibleParts(presetUuid, cur.presets, cur.customPartLabels)
            val nextActive = if (presetUuid != null) {
                visible.firstOrNull() ?: TapeBodyPart.NECK.partKey
            } else if (cur.activePartKey in visible) {
                cur.activePartKey
            } else {
                visible.firstOrNull() ?: TapeBodyPart.NECK.partKey
            }
            if (presetUuid != null && nextActive != cur.activePartKey) {
                nextActiveToJump = nextActive
            }
            cur.copy(
                selectedPresetUuid = presetUuid,
                visiblePartKeys = visible,
                activePartKey = nextActive,
                manualDialCm = cur.lockedPartsCm[nextActive] ?: 0.0
            )
        }
        val jumpKey = nextActiveToJump ?: return
        val nextPart = TapeBodyPart.fromPartKey(jumpKey)
        if (nextPart != null && nextPart.isStandard && _uiState.value.isLiveMode) {
            pendingJumpPart = nextPart
            pendingJumpEpochMs = System.currentTimeMillis()
            viewModelScope.launch {
                deps.renphoTapeClient.jumpToPart(nextPart)
            }
        }
    }

    fun savePreset(existingUuid: String?, name: String, partKeys: List<String>) {
        val userId = _uiState.value.activeUserId ?: return
        val cleanName = name.trim()
        if (cleanName.isEmpty() || partKeys.isEmpty()) return
        viewModelScope.launch {
            val now = deps.clock.nowEpochSeconds()
            val uuid = existingUuid ?: deps.uuidGenerator()
            val existing = if (existingUuid != null) {
                deps.tapeDao.findPresetByUuid(userId, existingUuid)
            } else {
                null
            }
            val entity = BodyTapePresetEntity(
                userId = userId,
                clientUuid = uuid,
                name = cleanName,
                partKeysJson = json.encodeToString(partKeys),
                sortOrder = existing?.sortOrder ?: _uiState.value.presets.size,
                createdUtc = existing?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            deps.tapeDao.upsertPreset(entity)
            _uiState.update { cur ->
                val updatedPresets = cur.presets.filterNot { it.clientUuid == uuid } + entity
                cur.copy(presets = updatedPresets)
            }
            selectPreset(uuid)
            deps.onTriggerForegroundSync()
        }
    }

    fun deletePreset(presetUuid: String) {
        val userId = _uiState.value.activeUserId ?: return
        viewModelScope.launch {
            deps.tapeDao.softDeletePreset(userId, presetUuid, deps.clock.nowEpochSeconds())
            if (_uiState.value.selectedPresetUuid == presetUuid) {
                selectPreset(null)
            }
            deps.onTriggerForegroundSync()
        }
    }

    fun updateNotes(notes: String) {
        _uiState.update { it.copy(notes = notes) }
    }

    @Suppress("CyclomaticComplexMethod")
    fun saveSession() {
        val state = _uiState.value
        val userId = state.activeUserId ?: return
        if (state.lockedPartsCm.isEmpty() || state.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val now = deps.clock.nowEpochSeconds()
            val sessionUuid = state.editingSessionClientUuid ?: deps.uuidGenerator()
            val existingSession = state.editingSessionClientUuid?.let {
                deps.tapeDao.getSession(userId, it)
            }
            val existingMeas = state.editingSessionClientUuid?.let {
                deps.tapeDao.getSessionMeasurements(userId, it)
            }.orEmpty().associateBy { it.partKey }

            val source = existingSession?.source ?: if (state.isLiveMode || activeMac != null) {
                "ble_tape_measure"
            } else {
                "manual"
            }

            val sessionEntity = BodyMeasurementSessionEntity(
                userId = userId,
                clientUuid = sessionUuid,
                localDate = state.localDate,
                measuredTsUtc = existingSession?.measuredTsUtc ?: now,
                source = source,
                sourceDeviceMac = existingSession?.sourceDeviceMac ?: activeMac,
                notes = state.notes.trim(),
                createdUtc = existingSession?.createdUtc ?: now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
            val measEntities = state.lockedPartsCm.map { (partKey, valueCm) ->
                val prev = existingMeas[partKey]
                BodyMeasurementEntity(
                    userId = userId,
                    clientUuid = prev?.clientUuid ?: deps.uuidGenerator(),
                    sessionClientUuid = sessionUuid,
                    partKey = partKey,
                    valueCm = round(valueCm * 100.0) / 100.0,
                    source = source,
                    createdUtc = prev?.createdUtc ?: now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
            deps.tapeDao.upsertSessionWithMeasurements(sessionEntity, measEntities)
            deps.onTriggerForegroundSync()
            _uiState.update { it.copy(isSaving = false) }
            _effects.tryEmit(TapeCaptureEffect.SessionSaved)
        }
    }

    fun importOfflineRecords() {
        val count = _uiState.value.offlinePromptCount ?: return
        _uiState.update { it.copy(offlinePromptCount = null) }
        viewModelScope.launch {
            deps.renphoTapeClient.pullOfflineSessions(count)
            deps.renphoTapeClient.ackOffline()
        }
    }

    fun discardOfflineRecords() {
        _uiState.update { it.copy(offlinePromptCount = null) }
        viewModelScope.launch {
            deps.renphoTapeClient.ackOffline()
        }
    }

    private suspend fun persistOfflineSession(elapsedSecondsAgo: Long, partsCm: Map<String, Double>) {
        val userId = _uiState.value.activeUserId ?: return
        if (partsCm.isEmpty()) return
        val now = deps.clock.nowEpochSeconds()
        val measuredTs = (now - elapsedSecondsAgo).coerceAtLeast(0L)
        val localDate = Instant.ofEpochSecond(measuredTs).atZone(deps.zoneId).toLocalDate().toString()
        val sessionUuid = deps.uuidGenerator()
        val sessionEntity = BodyMeasurementSessionEntity(
            userId = userId,
            clientUuid = sessionUuid,
            localDate = localDate,
            measuredTsUtc = measuredTs,
            source = "ble_tape_measure",
            sourceDeviceMac = activeMac,
            notes = "",
            createdUtc = now,
            updatedUtc = now,
            deletedUtc = null,
            syncState = SyncState.PENDING_PUSH
        )
        val meas = partsCm.map { (k, v) ->
            BodyMeasurementEntity(
                userId = userId,
                clientUuid = deps.uuidGenerator(),
                sessionClientUuid = sessionUuid,
                partKey = k,
                valueCm = round(v * 100.0) / 100.0,
                source = "ble_tape_measure",
                createdUtc = now,
                updatedUtc = now,
                deletedUtc = null,
                syncState = SyncState.PENDING_PUSH
            )
        }
        deps.tapeDao.upsertSessionWithMeasurements(sessionEntity, meas)
        deps.onTriggerForegroundSync()
    }

    private fun resolveSyncedPartKey(incoming: TapeBodyPart?): String? {
        if (incoming == null) return null
        val pending = pendingJumpPart
        if (pending != null) {
            val elapsed = System.currentTimeMillis() - pendingJumpEpochMs
            if (incoming == pending || elapsed > 800L) {
                pendingJumpPart = null
            } else {
                return null
            }
        }
        return incoming.partKey
    }

    private fun resolveVisibleParts(
        presetUuid: String?,
        presets: List<BodyTapePresetEntity>,
        customLabels: Map<String, String>
    ): List<String> {
        if (presetUuid == null) {
            return TapeCaptureUiState.STANDARD_PART_KEYS + customLabels.keys.sorted()
        }
        val preset = presets.firstOrNull { it.clientUuid == presetUuid } ?: return TapeCaptureUiState.STANDARD_PART_KEYS
        return runCatching { json.decodeFromString<List<String>>(preset.partKeysJson) }
            .getOrDefault(TapeCaptureUiState.STANDARD_PART_KEYS)
            .ifEmpty { TapeCaptureUiState.STANDARD_PART_KEYS }
    }

    private fun findNextUnmeasuredPart(
        visible: List<String>,
        currentKey: String,
        locked: Map<String, Double>
    ): String? {
        if (visible.isEmpty()) return null
        val startIdx = visible.indexOf(currentKey).coerceAtLeast(0)
        for (offset in 1..visible.size) {
            val candidate = visible[(startIdx + offset) % visible.size]
            if (candidate !in locked) return candidate
        }
        return null
    }
}
