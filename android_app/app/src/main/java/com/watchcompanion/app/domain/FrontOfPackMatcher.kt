package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.FoodItemEntity
import kotlin.math.abs

data class FrontOfPackMatch(val foodItem: FoodItemEntity, val score: Double, val matchedTokens: List<String>)

/**
 * Tier 1 on-device OCR matcher for front-of-pack product photos (e.g. bottled drinks,
 * packaged snacks). Extracts visible brand/product tokens and `ml`/`g` volume markers
 * and ranks matches against the user's local Room `food_items` catalog.
 */
object FrontOfPackMatcher {
    private val VOLUME_REGEX = Regex("""(?i)(\d+(?:\.\d+)?)\s*(ml|g|l)\b""")
    private val TOKEN_SPLIT_REGEX = Regex("""[\s,.;:/()\[\]\-_]+""")
    private const val MIN_MATCH_SCORE = 3.0
    private const val MAX_RESULTS = 3

    fun extractVolumesMlOrG(text: String): List<Double> {
        val normalized = NutritionLabelParser.normalizeOcrText(text)
        return VOLUME_REGEX.findAll(normalized).mapNotNull { match ->
            val value = match.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val unit = match.groupValues[2].lowercase()
            if (unit == "l") value * 1000.0 else value
        }.toList()
    }

    fun match(ocrText: String, localFoods: List<FoodItemEntity>): List<FrontOfPackMatch> {
        val normalizedText = NutritionLabelParser.normalizeOcrText(ocrText).lowercase().trim()
        if (normalizedText.isEmpty() || localFoods.isEmpty()) return emptyList()

        val ocrTokens = normalizedText
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

        if (ocrTokens.isEmpty()) return emptyList()
        val ocrVolumes = extractVolumesMlOrG(normalizedText)

        return localFoods
            .asSequence()
            .filter { it.deletedUtc == null }
            .mapNotNull { food -> scoreFood(food, normalizedText, ocrTokens, ocrVolumes) }
            .sortedByDescending { it.score }
            .take(MAX_RESULTS)
            .toList()
    }

    private fun scoreFood(
        food: FoodItemEntity,
        normalizedText: String,
        ocrTokens: Set<String>,
        ocrVolumes: List<Double>
    ): FrontOfPackMatch? {
        var score = 0.0
        val matched = mutableListOf<String>()

        val nameLower = food.name.lowercase().trim()
        if (nameLower.length >= 3 && normalizedText.contains(nameLower)) {
            score += 4.0
            matched.add(food.name)
        }

        val nameTokens = nameLower.split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
        for (token in nameTokens) {
            if (token in ocrTokens) {
                score += 2.0
                if (token !in matched) matched.add(token)
            }
        }

        val brandLower = food.brand.lowercase().trim()
        if (brandLower.length >= 2 && normalizedText.contains(brandLower)) {
            score += 3.0
            matched.add(food.brand)
        }

        if (ocrVolumes.isNotEmpty()) {
            val foodGrams = food.servingGrams
            val labelVolumes = extractVolumesMlOrG(food.servingSizeLabel)
            val volumeHit = ocrVolumes.any { vol ->
                (foodGrams != null && abs(foodGrams - vol) <= 1.0) ||
                    labelVolumes.any { abs(it - vol) <= 1.0 }
            }
            if (volumeHit) {
                score += 2.5
                matched.add("${ocrVolumes.first().toInt()}g/ml")
            }
        }

        return if (score >= MIN_MATCH_SCORE) {
            FrontOfPackMatch(foodItem = food, score = score, matchedTokens = matched)
        } else {
            null
        }
    }
}
