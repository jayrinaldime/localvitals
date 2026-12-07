package com.watchcompanion.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NutritionLabelParserTest {
    @Test
    fun `parses standard US Nutrition Facts label`() {
        val raw = """
            Nutrition Facts
            8 servings per container
            Serving size 2/3 cup (55g)
            Amount per serving
            Calories 230
            Total Fat 8g
            Saturated Fat 1g
            Sodium 160mg
            Total Carbohydrate 37g
            Dietary Fiber 4g
            Total Sugars 12g
            Protein 3g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(LabelLanguage.ENGLISH, parsed.language)
        assertEquals("2/3 cup (55g)", parsed.servingSizeLabel)
        assertEquals(55.0, parsed.servingGrams)
        assertEquals(230.0, parsed.kcal)
        assertEquals(8.0, parsed.fatG)
        assertEquals(160.0, parsed.sodiumMg)
        assertEquals(37.0, parsed.carbsG)
        assertEquals(4.0, parsed.fiberG)
        assertEquals(12.0, parsed.sugarG)
        assertEquals(3.0, parsed.proteinG)
        assertEquals(7, parsed.matchedFieldCount)
    }

    @Test
    fun `parses English label with decimal macros and shorthand carbs`() {
        val raw = """
            Serving Size: 1 bar (45g)
            Calories: 195 kcal
            Protein: 20.5 g
            Carbs: 15.2g
            Fat: 5.5g
            Fiber: 6.0g
            Sugars: 2.1g
            Sodium: 0.2g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals("1 bar (45g)", parsed.servingSizeLabel)
        assertEquals(45.0, parsed.servingGrams)
        assertEquals(195.0, parsed.kcal)
        assertEquals(20.5, parsed.proteinG)
        assertEquals(15.2, parsed.carbsG)
        assertEquals(5.5, parsed.fatG)
        assertEquals(6.0, parsed.fiberG)
        assertEquals(2.1, parsed.sugarG)
        assertEquals(200.0, parsed.sodiumMg)
    }

    @Test
    fun `parses English EU label converting kJ when kcal absent`() {
        val raw = """
            Nutrition Information
            Serving size: 100g
            Energy 840 kJ
            Fat 3,5g
            Carbohydrate 22,0g
            Protein 9,2g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(100.0, parsed.servingGrams)
        assertEquals(200.8, parsed.kcal)
        assertEquals(3.5, parsed.fatG)
        assertEquals(22.0, parsed.carbsG)
        assertEquals(9.2, parsed.proteinG)
    }

    @Test
    fun `parses Japanese nutrition label per pack with salt conversion`() {
        val raw = """
            栄養成分表示 (1袋(60g)当たり)
            エネルギー 312kcal
            たんぱく質 5.4g
            脂質 18.2g
            炭水化物 31.6g
            食塩相当量 0.8g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(LabelLanguage.JAPANESE, parsed.language)
        assertEquals("1袋(60g)", parsed.servingSizeLabel)
        assertEquals(60.0, parsed.servingGrams)
        assertEquals(312.0, parsed.kcal)
        assertEquals(5.4, parsed.proteinG)
        assertEquals(18.2, parsed.fatG)
        assertEquals(31.6, parsed.carbsG)
        assertEquals(314.7, parsed.sodiumMg)
    }

    @Test
    fun `parses Japanese full-width numerals and punctuation`() {
        val raw = """
            栄養成分表示　１００ｇ当たり
            エネルギー：２４５ｋｃａｌ
            たんぱく質：１２．３ｇ
            脂質：４．５ｇ
            炭水化物：３８．０ｇ
            食塩相当量：１．２ｇ
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(LabelLanguage.JAPANESE, parsed.language)
        assertEquals("100g", parsed.servingSizeLabel)
        assertEquals(100.0, parsed.servingGrams)
        assertEquals(245.0, parsed.kcal)
        assertEquals(12.3, parsed.proteinG)
        assertEquals(4.5, parsed.fatG)
        assertEquals(38.0, parsed.carbsG)
        assertEquals(472.1, parsed.sodiumMg)
    }

    @Test
    fun `parses Japanese label with available carbs plus dietary fiber`() {
        val raw = """
            栄養成分表示 1本(500ml)当たり
            熱量 0kcal
            タンパク質 0g
            脂質 0g
            糖質 2.5g
            食物繊維 5.0g
            食塩相当量 0.1g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(LabelLanguage.JAPANESE, parsed.language)
        assertEquals("1本(500ml)", parsed.servingSizeLabel)
        assertEquals(500.0, parsed.servingGrams)
        assertEquals(0.0, parsed.kcal)
        assertEquals(7.5, parsed.carbsG)
        assertEquals(5.0, parsed.fiberG)
        assertEquals(39.3, parsed.sodiumMg)
    }

    @Test
    fun `parses Japanese kanji protein and sodium mg directly`() {
        val raw = """
            栄養成分表示 1食あたり
            熱量: 480 kcal
            蛋白質: 24.0 g
            脂質: 14.5 g
            炭水化物: 62.0 g
            糖類: 4.2 g
            ナトリウム: 520 mg
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(LabelLanguage.JAPANESE, parsed.language)
        assertEquals("1食", parsed.servingSizeLabel)
        assertEquals(480.0, parsed.kcal)
        assertEquals(24.0, parsed.proteinG)
        assertEquals(14.5, parsed.fatG)
        assertEquals(62.0, parsed.carbsG)
        assertEquals(4.2, parsed.sugarG)
        assertEquals(520.0, parsed.sodiumMg)
    }

    @Test
    fun `parses thousands comma in calories without breaking decimal`() {
        val raw = """
            Nutrition Facts
            Calories 1,250
            Total Fat 42g
            Protein 65g
            Total Carbohydrate 120g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals(1250.0, parsed.kcal)
        assertEquals(42.0, parsed.fatG)
        assertEquals(65.0, parsed.proteinG)
        assertEquals(120.0, parsed.carbsG)
    }

    @Test
    fun `parses Japanese beverage 100ml per-serving header`() {
        val raw = """
            栄養成分表示(100ml当り)
            エネルギー 42kcal
            たんぱく質 0.5g
            脂質 0g
            炭水化物 10.2g
            食塩相当量 0.05g
        """.trimIndent()

        val parsed = NutritionLabelParser.parse(raw)
        assertEquals("100ml", parsed.servingSizeLabel)
        assertEquals(100.0, parsed.servingGrams)
        assertEquals(42.0, parsed.kcal)
        assertEquals(10.2, parsed.carbsG)
        assertEquals(19.7, parsed.sodiumMg)
    }

    @Test
    fun `handles empty or unparseable OCR text gracefully`() {
        val emptyParsed = NutritionLabelParser.parse("   \n  ")
        assertEquals(0, emptyParsed.matchedFieldCount)
        assertNull(emptyParsed.kcal)

        val noiseParsed = NutritionLabelParser.parse("Best Before 2027-01-01 Store in cool dry place")
        assertEquals(0, noiseParsed.matchedFieldCount)
        assertTrue(noiseParsed.kcal == null && noiseParsed.proteinG == null)
    }
}
