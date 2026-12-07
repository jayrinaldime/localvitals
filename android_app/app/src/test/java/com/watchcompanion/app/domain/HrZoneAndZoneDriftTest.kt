package com.watchcompanion.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HrZoneAndZoneDriftTest {
    @Test
    fun `tanaka max HR uses birth year and falls back to 190`() {
        // 2026 - 1996 = 30 -> 208 - 21 = 187
        assertEquals(187, HrZoneCalculator.computeMaxHr(birthYear = 1996, referenceYear = 2026))
        assertEquals(190, HrZoneCalculator.computeMaxHr(birthYear = null, referenceYear = 2026))
        assertEquals(190, HrZoneCalculator.computeMaxHr(birthYear = 2022, referenceYear = 2026))
    }

    @Test
    fun `computeZone maps bpm into zones 1 to 5`() {
        val maxHr = 200
        assertEquals(1, HrZoneCalculator.computeZone(110, maxHr)) // 55%
        assertEquals(2, HrZoneCalculator.computeZone(130, maxHr)) // 65%
        assertEquals(3, HrZoneCalculator.computeZone(150, maxHr)) // 75%
        assertEquals(4, HrZoneCalculator.computeZone(170, maxHr)) // 85%
        assertEquals(5, HrZoneCalculator.computeZone(185, maxHr)) // 92.5%
    }

    @Test
    fun `zone drift monitor debounces 30s, respects cooldown, and resets on return`() {
        val monitor = ZoneDriftMonitor(debounceSec = 30L, cooldownSec = 60L)
        val maxHr = 200 // Zone 2 = 120..139 bpm

        // In zone -> no alert
        val inZone = monitor.evaluate(
            bpm = 130,
            targetZone = 2,
            maxHr = maxHr,
            nowEpochSec = 100L,
            alertsEnabled = true
        )
        assertEquals(ZoneDriftDirection.IN_ZONE, inZone.direction)
        assertFalse(inZone.shouldTriggerAlert)

        // Drops to Zone 1 at t=110 -> <30s, no alert
        val low1 = monitor.evaluate(bpm = 110, targetZone = 2, maxHr = maxHr, nowEpochSec = 110L, alertsEnabled = true)
        assertEquals(ZoneDriftDirection.TOO_LOW, low1.direction)
        assertFalse(low1.shouldTriggerAlert)

        // Still low at t=139 (29s elapsed) -> no alert
        val low2 = monitor.evaluate(bpm = 112, targetZone = 2, maxHr = maxHr, nowEpochSec = 139L, alertsEnabled = true)
        assertFalse(low2.shouldTriggerAlert)

        // Still low at t=140 (30s elapsed) -> triggers alert!
        val low3 = monitor.evaluate(bpm = 112, targetZone = 2, maxHr = maxHr, nowEpochSec = 140L, alertsEnabled = true)
        assertTrue(low3.shouldTriggerAlert)

        // At t=150 (within 60s cooldown) -> suppressed
        val low4 = monitor.evaluate(bpm = 112, targetZone = 2, maxHr = maxHr, nowEpochSec = 150L, alertsEnabled = true)
        assertFalse(low4.shouldTriggerAlert)

        // Returns to Zone 2 at t=160 -> resets debounce timer
        val backInZone = monitor.evaluate(
            bpm = 130,
            targetZone = 2,
            maxHr = maxHr,
            nowEpochSec = 160L,
            alertsEnabled = true
        )
        assertEquals(ZoneDriftDirection.IN_ZONE, backInZone.direction)
        assertFalse(backInZone.shouldTriggerAlert)

        // Jumps to Zone 4 at t=210 -> needs fresh 30s even though cooldown expired
        val high1 = monitor.evaluate(bpm = 170, targetZone = 2, maxHr = maxHr, nowEpochSec = 210L, alertsEnabled = true)
        assertEquals(ZoneDriftDirection.TOO_HIGH, high1.direction)
        assertFalse(high1.shouldTriggerAlert)

        val high2 = monitor.evaluate(bpm = 170, targetZone = 2, maxHr = maxHr, nowEpochSec = 240L, alertsEnabled = true)
        assertTrue(high2.shouldTriggerAlert)
    }
}
