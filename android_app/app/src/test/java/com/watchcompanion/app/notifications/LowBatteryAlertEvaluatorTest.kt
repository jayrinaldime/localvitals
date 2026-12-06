package com.watchcompanion.app.notifications

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LowBatteryAlertEvaluatorTest {
    @Test
    fun `triggers notify at or below threshold when not charging and not yet notified`() {
        assertEquals(
            LowBatteryAlertDecision.Notify(levelPct = 15, thresholdPct = 15),
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = false,
                levelPct = 15,
                isCharging = false
            )
        )
        assertEquals(
            LowBatteryAlertDecision.Notify(levelPct = 8, thresholdPct = 15),
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = false,
                levelPct = 8,
                isCharging = false
            )
        )
    }

    @Test
    fun `deduplicates repeated syncs within same discharge cycle`() {
        assertEquals(
            LowBatteryAlertDecision.NoOp,
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = true,
                levelPct = 10,
                isCharging = false
            )
        )
    }

    @Test
    fun `suppresses when charging and resets cycle if previously notified`() {
        assertEquals(
            LowBatteryAlertDecision.NoOp,
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = false,
                levelPct = 10,
                isCharging = true
            )
        )
        assertEquals(
            LowBatteryAlertDecision.DismissAndResetCycle,
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = true,
                levelPct = 10,
                isCharging = true
            )
        )
    }

    @Test
    fun `applies plus 5 percent hysteresis before resetting cycle`() {
        // At threshold + 5 (20%), still within hysteresis band -> NoOp
        assertEquals(
            LowBatteryAlertDecision.NoOp,
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = true,
                levelPct = 20,
                isCharging = false
            )
        )
        // Above threshold + 5 (21%) -> DismissAndResetCycle
        assertEquals(
            LowBatteryAlertDecision.DismissAndResetCycle,
            LowBatteryAlertEvaluator.evaluate(
                enabled = true,
                thresholdPct = 15,
                notifiedCycle = true,
                levelPct = 21,
                isCharging = false
            )
        )
    }

    @Test
    fun `disabled alerts never notify and reset active cycle`() {
        assertEquals(
            LowBatteryAlertDecision.NoOp,
            LowBatteryAlertEvaluator.evaluate(
                enabled = false,
                thresholdPct = 15,
                notifiedCycle = false,
                levelPct = 5,
                isCharging = false
            )
        )
        assertEquals(
            LowBatteryAlertDecision.DismissAndResetCycle,
            LowBatteryAlertEvaluator.evaluate(
                enabled = false,
                thresholdPct = 15,
                notifiedCycle = true,
                levelPct = 5,
                isCharging = false
            )
        )
    }
}
