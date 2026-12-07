package com.watchcompanion.app.domain

import com.watchcompanion.app.data.diet.ImageCompressor
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FrontOfPackMatcherAndImageCompressorTest {
    private val sampleFoods = listOf(
        FoodItemEntity(
            userId = 1L,
            clientUuid = "f-1",
            name = "Green Tea",
            brand = "Ito En",
            servingSizeLabel = "500ml bottle",
            servingGrams = 500.0,
            kcal = 0.0,
            createdUtc = 100L,
            updatedUtc = 100L
        ),
        FoodItemEntity(
            userId = 1L,
            clientUuid = "f-2",
            name = "Greek Yogurt",
            brand = "Oikos",
            servingSizeLabel = "110g cup",
            servingGrams = 110.0,
            kcal = 92.0,
            proteinG = 10.1,
            createdUtc = 100L,
            updatedUtc = 100L
        ),
        FoodItemEntity(
            userId = 1L,
            clientUuid = "f-3",
            name = "Protein Shake",
            brand = "Savas",
            servingSizeLabel = "200ml",
            servingGrams = 200.0,
            kcal = 100.0,
            proteinG = 15.0,
            createdUtc = 100L,
            updatedUtc = 100L
        )
    )

    @Test
    fun `matches front-of-pack OCR text with brand product and volume`() {
        val ocr = "ITO EN Oi Ocha\nGreen Tea\n500ml"
        val matches = FrontOfPackMatcher.match(ocr, sampleFoods)
        assertTrue(matches.isNotEmpty())
        assertEquals("f-1", matches.first().foodItem.clientUuid)
        assertTrue(matches.first().score >= 7.0)
    }

    @Test
    fun `extracts ml g and liter volumes accurately`() {
        val volumes = FrontOfPackMatcher.extractVolumesMlOrG("Bottle 1.5L / 350 ml / 180g")
        assertEquals(listOf(1500.0, 350.0, 180.0), volumes)
    }

    @Test
    fun `returns empty list when no local food matches`() {
        val matches = FrontOfPackMatcher.match("Fresh Caesar Salad Bowl", sampleFoods)
        assertTrue(matches.isEmpty())
    }

    @Test
    fun `computeScaledDimensions caps longest edge at 1024px`() {
        assertEquals(800 to 600, ImageCompressor.computeScaledDimensions(800, 600, 1024))
        assertEquals(1024 to 768, ImageCompressor.computeScaledDimensions(4000, 3000, 1024))
        assertEquals(512 to 1024, ImageCompressor.computeScaledDimensions(1500, 3000, 1024))
    }
}
