package com.watchcompanion.app.domain

import kotlin.math.round

enum class LabelLanguage {
    ENGLISH,
    JAPANESE,
    UNKNOWN
}

data class ParsedNutritionLabel(
    val servingSizeLabel: String? = null,
    val servingGrams: Double? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fiberG: Double? = null,
    val sugarG: Double? = null,
    val sodiumMg: Double? = null,
    val language: LabelLanguage = LabelLanguage.UNKNOWN,
    val matchedFieldCount: Int = 0
)

/**
 * Pure Kotlin deterministic parser for English and Japanese (`栄養成分表示`)
 * nutrition facts OCR text.
 */
object NutritionLabelParser {
    private const val SALT_TO_SODIUM_MG = 393.4
    private const val KJ_TO_KCAL = 0.239006

    private val JP_SERVING_HEADER_REGEX = Regex(
        """((?:\d+(?:\.\d+)?)\s*(?:g|ml|mL|個|本|袋|食|杯|缶|枚|包装)(?:\s*\([^)]*\))?)\s*(?:当たり|あたり|当り)"""
    )
    private val EN_SERVING_REGEX = Regex(
        """(?i)serving\s*size\s*[:\-]?\s*([^\n\r]+)"""
    )
    private val GRAMS_IN_PARENS_OR_LABEL = Regex("""(?i)(\d+(?:\.\d+)?)\s*(g|ml)\b""")

    private val JP_KCAL_REGEX = Regex(
        """(?:エネルギー|熱量)\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(?:kcal|㎉)?"""
    )
    private val EN_KCAL_REGEX = Regex(
        """(?i)\bcalories\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(?:kcal|cal)?"""
    )
    private val EN_ENERGY_KCAL_REGEX = Regex(
        """(?i)\benergy\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(?:kcal|cal)\b"""
    )
    private val EN_KJ_REGEX = Regex(
        """(?i)\benergy\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*kJ\b"""
    )

    private val JP_PROTEIN_REGEX = Regex(
        """(?:たんぱく質|タンパク質|蛋白質)\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val EN_PROTEIN_REGEX = Regex(
        """(?i)\bprotein\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )

    private val JP_FAT_REGEX = Regex(
        """脂質\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val EN_FAT_REGEX = Regex(
        """(?i)(?:total\s+fat|(?<!saturated\s)(?<!trans\s)\bfat)\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )

    private val JP_CARBS_REGEX = Regex(
        """炭水化物\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val JP_AVAILABLE_CARBS_REGEX = Regex(
        """糖質\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val EN_CARBS_REGEX = Regex(
        """(?i)(?:total\s+carbohydrate[s]?|carbohydrate[s]?|carbs)\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )

    private val JP_FIBER_REGEX = Regex(
        """食物繊維\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val EN_FIBER_REGEX = Regex(
        """(?i)(?:dietary\s+fiber|fiber|fibre)\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )

    private val JP_SUGAR_REGEX = Regex(
        """糖類\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )
    private val EN_SUGAR_REGEX = Regex(
        """(?i)(?:total\s+sugars|sugars|sugar)\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*g?"""
    )

    private val JP_SALT_REGEX = Regex(
        """食塩相当量\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(mg|g)?"""
    )
    private val JP_SODIUM_REGEX = Regex(
        """ナトリウム\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(mg|g)?"""
    )
    private val EN_SODIUM_REGEX = Regex(
        """(?i)\bsodium\s*[:\-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(mg|g)?"""
    )

    fun parse(rawText: String): ParsedNutritionLabel {
        val normalized = normalizeOcrText(rawText)
        if (normalized.isBlank()) {
            return ParsedNutritionLabel()
        }

        val isJapanese = containsJapaneseNutritionMarkers(normalized)
        val language = when {
            isJapanese -> LabelLanguage.JAPANESE
            containsEnglishNutritionMarkers(normalized) -> LabelLanguage.ENGLISH
            else -> LabelLanguage.UNKNOWN
        }

        val (servingLabel, servingGrams) = extractServingSize(normalized)
        val kcal = extractKcal(normalized)
        val proteinG = extractNumber(normalized, JP_PROTEIN_REGEX, EN_PROTEIN_REGEX)
        val fatG = extractNumber(normalized, JP_FAT_REGEX, EN_FAT_REGEX)
        val fiberG = extractNumber(normalized, JP_FIBER_REGEX, EN_FIBER_REGEX)
        val sugarG = extractNumber(normalized, JP_SUGAR_REGEX, EN_SUGAR_REGEX)
        val carbsG = extractCarbs(normalized, fiberG)
        val sodiumMg = extractSodiumMg(normalized)

        val matchedCount = listOfNotNull(kcal, proteinG, carbsG, fatG, fiberG, sugarG, sodiumMg).size

        return ParsedNutritionLabel(
            servingSizeLabel = servingLabel,
            servingGrams = servingGrams,
            kcal = kcal?.let(::round1),
            proteinG = proteinG?.let(::round1),
            carbsG = carbsG?.let(::round1),
            fatG = fatG?.let(::round1),
            fiberG = fiberG?.let(::round1),
            sugarG = sugarG?.let(::round1),
            sodiumMg = sodiumMg?.let(::round1),
            language = language,
            matchedFieldCount = matchedCount
        )
    }

    private val FULL_WIDTH_CHAR_MAP = mapOf(
        '．' to '.',
        '，' to ',',
        '：' to ':',
        '（' to '(',
        '）' to ')',
        'ｇ' to 'g',
        'ｍ' to 'm',
        'ｋ' to 'k',
        'ｃ' to 'c',
        'ａ' to 'a',
        'ｌ' to 'l',
        '　' to ' '
    )

    internal fun normalizeOcrText(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val mapped = if (ch in '０'..'９') {
                '0' + (ch - '０')
            } else {
                FULL_WIDTH_CHAR_MAP[ch] ?: ch
            }
            sb.append(mapped)
        }
        return sb.toString()
            .replace("\r\n", "\n")
            .replace('\r', '\n')
    }

    private fun containsJapaneseNutritionMarkers(text: String): Boolean = text.contains("栄養成分") ||
        text.contains("エネルギー") ||
        text.contains("たんぱく質") ||
        text.contains("タンパク質") ||
        text.contains("蛋白質") ||
        text.contains("炭水化物") ||
        text.contains("食塩相当量")

    private fun containsEnglishNutritionMarkers(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("nutrition facts") ||
            lower.contains("calories") ||
            lower.contains("protein") ||
            lower.contains("carbohydrate") ||
            lower.contains("sodium")
    }

    private fun extractServingSize(text: String): Pair<String?, Double?> {
        val jpMatch = JP_SERVING_HEADER_REGEX.find(text)
        if (jpMatch != null) {
            val label = jpMatch.groupValues[1].trim()
            val grams = GRAMS_IN_PARENS_OR_LABEL.find(label)?.groupValues?.get(1)?.toDoubleOrNull()
            return label to grams
        }
        val enMatch = EN_SERVING_REGEX.find(text)
        if (enMatch != null) {
            val label = enMatch.groupValues[1].trim().take(60)
            val grams = GRAMS_IN_PARENS_OR_LABEL.find(label)?.groupValues?.get(1)?.toDoubleOrNull()
            return label to grams
        }
        return null to null
    }

    private fun extractKcal(text: String): Double? {
        val direct = extractNumber(text, JP_KCAL_REGEX, EN_KCAL_REGEX)
            ?: EN_ENERGY_KCAL_REGEX.find(text)?.groupValues?.get(1)?.let(::parseOcrNumber)
        if (direct != null) return direct
        val kj = EN_KJ_REGEX.find(text)?.groupValues?.get(1)?.let(::parseOcrNumber)
        return kj?.let { it * KJ_TO_KCAL }
    }

    private fun extractCarbs(text: String, fiberG: Double?): Double? {
        val direct = extractNumber(text, JP_CARBS_REGEX, EN_CARBS_REGEX)
        if (direct != null) return direct
        val available = JP_AVAILABLE_CARBS_REGEX.find(text)?.groupValues?.get(1)?.let(::parseOcrNumber)
        return if (available != null) available + (fiberG ?: 0.0) else null
    }

    private fun extractSodiumMg(text: String): Double? {
        val saltMatch = JP_SALT_REGEX.find(text)
        val saltMg = saltMatch?.let { match ->
            parseOcrNumber(match.groupValues[1])?.let { rawVal ->
                val saltGrams = if (match.groupValues[2].equals("mg", ignoreCase = true)) rawVal / 1000.0 else rawVal
                saltGrams * SALT_TO_SODIUM_MG
            }
        }
        val directMatch = JP_SODIUM_REGEX.find(text) ?: EN_SODIUM_REGEX.find(text)
        val directMg = directMatch?.let { match ->
            parseOcrNumber(match.groupValues[1])?.let { rawVal ->
                if (match.groupValues[2].equals("g", ignoreCase = true)) rawVal * 1000.0 else rawVal
            }
        }
        return saltMg ?: directMg
    }

    private fun extractNumber(text: String, jpRegex: Regex, enRegex: Regex): Double? {
        val jp = jpRegex.find(text)?.groupValues?.get(1)?.let(::parseOcrNumber)
        if (jp != null) return jp
        return enRegex.find(text)?.groupValues?.get(1)?.let(::parseOcrNumber)
    }

    internal fun parseOcrNumber(token: String): Double? {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return null
        // Treat comma as decimal separator when followed by 1-2 digits (e.g. "3,5"),
        // otherwise strip thousands separator (e.g. "1,200").
        val normalized = if (trimmed.contains(',')) {
            val afterComma = trimmed.substringAfterLast(',')
            if (afterComma.length in 1..2 && afterComma.all { it.isDigit() }) {
                trimmed.replace(',', '.')
            } else {
                trimmed.replace(",", "")
            }
        } else {
            trimmed
        }
        return normalized.toDoubleOrNull()?.coerceAtLeast(0.0)
    }

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0
}
