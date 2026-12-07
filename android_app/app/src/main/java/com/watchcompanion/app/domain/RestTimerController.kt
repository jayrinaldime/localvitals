package com.watchcompanion.app.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RestTimerState(
    val isRunning: Boolean = false,
    val totalSec: Int = 0,
    val remainingSec: Int = 0,
    val completedCount: Int = 0
)

/**
 * Per-exercise rest countdown timer. Auto-starts when a strength set is checked off,
 * supports `+30s` and `Skip`, and invokes [onComplete] when reaching `00:00`.
 */
class RestTimerController(private val scope: CoroutineScope, private val onComplete: () -> Unit = {}) {
    private val _state = MutableStateFlow(RestTimerState())
    val state: StateFlow<RestTimerState> = _state.asStateFlow()

    private var timerJob: Job? = null

    fun start(durationSec: Int = DEFAULT_REST_SEC) {
        val safeSec = durationSec.coerceAtLeast(1)
        timerJob?.cancel()
        _state.update {
            it.copy(
                isRunning = true,
                totalSec = safeSec,
                remainingSec = safeSec
            )
        }
        launchCountdown()
    }

    fun addSeconds(deltaSec: Int = DEFAULT_ADD_SEC) {
        if (deltaSec <= 0) return
        val current = _state.value
        if (!current.isRunning) {
            start(deltaSec)
            return
        }
        _state.update {
            it.copy(
                totalSec = (it.totalSec + deltaSec).coerceAtLeast(1),
                remainingSec = (it.remainingSec + deltaSec).coerceAtLeast(1)
            )
        }
    }

    fun skip() {
        timerJob?.cancel()
        timerJob = null
        _state.update {
            it.copy(isRunning = false, remainingSec = 0)
        }
    }

    private fun launchCountdown() {
        timerJob = scope.launch {
            while (_state.value.isRunning && _state.value.remainingSec > 0) {
                delay(TICK_MS)
                var reachedZero = false
                _state.update { current ->
                    if (!current.isRunning) {
                        current
                    } else {
                        val next = (current.remainingSec - 1).coerceAtLeast(0)
                        if (next == 0) {
                            reachedZero = true
                            current.copy(
                                isRunning = false,
                                remainingSec = 0,
                                completedCount = current.completedCount + 1
                            )
                        } else {
                            current.copy(remainingSec = next)
                        }
                    }
                }
                if (reachedZero) {
                    onComplete()
                    break
                }
            }
        }
    }

    companion object {
        const val DEFAULT_REST_SEC = 90
        const val DEFAULT_ADD_SEC = 30
        private const val TICK_MS = 1_000L
    }
}
