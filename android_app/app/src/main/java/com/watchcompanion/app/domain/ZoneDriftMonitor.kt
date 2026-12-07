package com.watchcompanion.app.domain

enum class ZoneDriftDirection {
    IN_ZONE,
    TOO_LOW,
    TOO_HIGH
}

data class ZoneDriftEvaluation(
    val currentZone: Int?,
    val targetZone: Int?,
    val direction: ZoneDriftDirection,
    val shouldTriggerAlert: Boolean,
    val targetRangeBpm: IntRange?
)

/**
 * Pure-Kotlin target HR zone drift monitor with 30s debounce and cooldown to avoid alert spam.
 */
class ZoneDriftMonitor(
    private val debounceSec: Long = DEFAULT_DEBOUNCE_SEC,
    private val cooldownSec: Long = DEFAULT_COOLDOWN_SEC
) {
    private var firstOutOfZoneTs: Long? = null
    private var lastAlertTs: Long? = null

    fun reset() {
        firstOutOfZoneTs = null
        lastAlertTs = null
    }

    fun evaluate(
        bpm: Int?,
        targetZone: Int?,
        maxHr: Int,
        nowEpochSec: Long,
        alertsEnabled: Boolean
    ): ZoneDriftEvaluation {
        val normalizedTarget = targetZone?.coerceIn(1, 5)
        val range = normalizedTarget?.let { HrZoneCalculator.zoneRangeBpm(it, maxHr) }

        if (bpm == null || bpm <= 0 || normalizedTarget == null) {
            firstOutOfZoneTs = null
            return ZoneDriftEvaluation(null, normalizedTarget, ZoneDriftDirection.IN_ZONE, false, range)
        }

        val currentZone = HrZoneCalculator.computeZone(bpm, maxHr)
        val direction = computeDirection(currentZone, normalizedTarget)
        val shouldAlert = if (direction == ZoneDriftDirection.IN_ZONE) {
            firstOutOfZoneTs = null
            false
        } else {
            checkOutOfZoneAlert(nowEpochSec, alertsEnabled)
        }

        return ZoneDriftEvaluation(currentZone, normalizedTarget, direction, shouldAlert, range)
    }

    private fun computeDirection(currentZone: Int, targetZone: Int): ZoneDriftDirection = when {
        currentZone < targetZone -> ZoneDriftDirection.TOO_LOW
        currentZone > targetZone -> ZoneDriftDirection.TOO_HIGH
        else -> ZoneDriftDirection.IN_ZONE
    }

    private fun checkOutOfZoneAlert(nowEpochSec: Long, alertsEnabled: Boolean): Boolean {
        val outSince = firstOutOfZoneTs ?: nowEpochSec.also { firstOutOfZoneTs = it }
        val elapsedOutSec = nowEpochSec - outSince
        val cooldownElapsed = lastAlertTs?.let { nowEpochSec - it >= cooldownSec } ?: true
        val shouldAlert = alertsEnabled && elapsedOutSec >= debounceSec && cooldownElapsed
        if (shouldAlert) {
            lastAlertTs = nowEpochSec
        }
        return shouldAlert
    }

    companion object {
        const val DEFAULT_DEBOUNCE_SEC = 30L
        const val DEFAULT_COOLDOWN_SEC = 60L
    }
}
