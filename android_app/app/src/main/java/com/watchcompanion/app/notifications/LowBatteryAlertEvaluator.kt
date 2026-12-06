package com.watchcompanion.app.notifications

sealed interface LowBatteryAlertDecision {
    data class Notify(val levelPct: Int, val thresholdPct: Int) : LowBatteryAlertDecision
    data object DismissAndResetCycle : LowBatteryAlertDecision
    data object NoOp : LowBatteryAlertDecision
}

/**
 * Pure-Kotlin state machine for watch low-battery alert evaluation with +5% hysteresis
 * and single-notification-per-discharge-cycle deduplication.
 */
object LowBatteryAlertEvaluator {
    const val HYSTERESIS_PCT = 5

    fun evaluate(
        enabled: Boolean,
        thresholdPct: Int,
        notifiedCycle: Boolean,
        levelPct: Int,
        isCharging: Boolean
    ): LowBatteryAlertDecision = when {
        !enabled -> if (notifiedCycle) LowBatteryAlertDecision.DismissAndResetCycle else LowBatteryAlertDecision.NoOp
        isCharging || levelPct > thresholdPct + HYSTERESIS_PCT ->
            if (notifiedCycle) LowBatteryAlertDecision.DismissAndResetCycle else LowBatteryAlertDecision.NoOp
        levelPct <= thresholdPct && !notifiedCycle ->
            LowBatteryAlertDecision.Notify(levelPct = levelPct, thresholdPct = thresholdPct)
        else -> LowBatteryAlertDecision.NoOp
    }
}
