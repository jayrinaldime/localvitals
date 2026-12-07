package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionGoalCalculatorTest {

    @Test
    fun `mifflin st jeor and default goals match core math`() {
        val cut = NutritionGoalCalculator.computeDefaultNutritionGoal(
            weightKg = 80.0,
            heightCm = 180.0,
            ageYears = 30,
            sex = "male",
            goalType = GoalType.FAT_LOSS
        )
        val bulk = NutritionGoalCalculator.computeDefaultNutritionGoal(
            weightKg = 80.0,
            heightCm = 180.0,
            ageYears = 30,
            sex = "male",
            goalType = GoalType.LEAN_BULK
        )
        assertTrue(cut.targetKcal < bulk.targetKcal)
        assertEquals(160.0, cut.targetProteinG, 0.01)
        assertEquals(144.0, bulk.targetProteinG, 0.01)
    }

    @Test
    fun `workout eatback toggle scales effective target`() {
        assertEquals(2000.0, NutritionGoalCalculator.computeEffectiveTargetKcal(2000.0, 400.0, 0), 0.01)
        assertEquals(2200.0, NutritionGoalCalculator.computeEffectiveTargetKcal(2000.0, 400.0, 50), 0.01)
    }

    @Test
    fun `all five goal polarities evaluate deterministically`() {
        assertEquals(
            AlertPolarity.ON_TRACK,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.FAT_LOSS, 2000.0, 2000.0)
        )
        assertEquals(
            AlertPolarity.OVER_CUT,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.FAT_LOSS, 2300.0, 2000.0)
        )
        assertEquals(
            AlertPolarity.UNDER_CUT,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.FAT_LOSS, 1200.0, 2000.0)
        )

        assertEquals(
            AlertPolarity.ON_TRACK,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.LEAN_BULK, 2800.0, 2800.0)
        )
        assertEquals(
            AlertPolarity.UNDER_BULK,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.LEAN_BULK, 2300.0, 2800.0)
        )
        assertEquals(
            AlertPolarity.OVER_BULK,
            NutritionGoalCalculator.evaluateGoalAlert(GoalType.LEAN_BULK, 3600.0, 2800.0)
        )

        listOf(GoalType.RECOMP, GoalType.MAINTENANCE, GoalType.PERFORMANCE).forEach { mode ->
            assertEquals(
                AlertPolarity.ON_TRACK,
                NutritionGoalCalculator.evaluateGoalAlert(mode, 2200.0, 2200.0)
            )
            assertEquals(
                AlertPolarity.ABOVE_BAND,
                NutritionGoalCalculator.evaluateGoalAlert(mode, 2500.0, 2200.0)
            )
            assertEquals(
                AlertPolarity.BELOW_BAND,
                NutritionGoalCalculator.evaluateGoalAlert(mode, 1800.0, 2200.0)
            )
        }
    }

    @Test
    fun `smart rank prioritizes favorites, frequency, and weekly meal window`() {
        val now = 1_765_000_000L
        val fav = FoodItemEntity(
            userId = 1L,
            clientUuid = "f-fav",
            name = "Oats",
            kcal = 300.0,
            isFavorite = true,
            createdUtc = now,
            updatedUtc = now
        )
        val weekly = FoodItemEntity(
            userId = 1L,
            clientUuid = "f-weekly",
            name = "Salmon Bowl",
            kcal = 600.0,
            isFavorite = false,
            createdUtc = now,
            updatedUtc = now
        )
        val unused = FoodItemEntity(
            userId = 1L,
            clientUuid = "f-unused",
            name = "Cookie",
            kcal = 200.0,
            isFavorite = false,
            createdUtc = now,
            updatedUtc = now
        )

        val ts7d = now - 7 * 86400L
        val entries = (1..3).map { idx ->
            MealEntryEntity(
                userId = 1L,
                clientUuid = "m-$idx",
                localDate = "2026-11-29",
                loggedTsUtc = ts7d,
                mealType = "lunch",
                foodClientUuid = "f-weekly",
                name = "Salmon Bowl",
                kcal = 600.0,
                createdUtc = ts7d,
                updatedUtc = ts7d
            )
        }

        val ranked = NutritionGoalCalculator.smartRankFoodItems(
            items = listOf(unused, weekly, fav),
            recentEntries = entries,
            mealType = "lunch",
            nowUtc = now
        )
        assertEquals("f-unused", ranked.last().item.clientUuid)
        assertTrue(ranked.first().smartScore >= ranked[1].smartScore)
    }
}
