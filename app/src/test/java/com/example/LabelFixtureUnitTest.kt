package com.example

import com.example.data.ondevice.NutritionLabelOcrParser
import com.example.model.AnalysisSource
import com.example.model.KetoVerdict
import com.example.model.SweetenerCategory
import com.example.model.formatOneDecimal
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixture-driven JVM tests backed by raw OCR text and expected JSON in the repository `test-data/` folder.
 */
class LabelFixtureUnitTest {

    private data class ExpectedServing(
        val grams: Double,
        val label: String,
        val isNormalizedTo100g: Boolean
    )

    private data class ExpectedMacros(
        val calories: Double,
        val fatG: Double,
        val totalCarbsG: Double,
        val dietaryFiberG: Double,
        val totalSugarsG: Double,
        val sugarAlcoholsG: Double,
        val proteinG: Double,
        val netCarbsG: Double,
        val netCarbsWithoutSugarAlcoholSubG: Double,
        val saturatedFatG: Double? = null,
        val transFatG: Double? = null
    )

    private data class ExpectedFixture(
        val id: String,
        val displayName: String,
        val shortLabel: String,
        val subtitle: String,
        val photoFiles: List<String>,
        val serving: ExpectedServing,
        val rawPerServing: ExpectedMacros,
        val per100g: ExpectedMacros,
        val portion30g: ExpectedMacros,
        val expectedVerdict: String,
        val expectedFirstPresetDisplay: String,
        val expectedPresetGrams: List<Double>,
        val expectedSweeteners: List<String>,
        val expectedRedFlags: List<String>,
        val forbiddenRedFlags: List<String>,
        val expectedCoreFieldsRead: Int,
        val expectedNameContains: String
    )

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val fixtureAdapter = moshi.adapter(ExpectedFixture::class.java)

    private fun testDataRoot(): File {
        val candidates = listOf(File("test-data"), File("../test-data"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate repository test-data/ directory from cwd=${File(".").absolutePath}")
    }

    private fun loadFixture(id: String): Pair<ExpectedFixture, List<String>> {
        val dir = File(testDataRoot(), id)
        assertTrue("Missing fixture directory: ${dir.path}", dir.isDirectory)
        val expectedFile = File(dir, "expected.json")
        assertTrue("Missing expected.json in ${dir.path}", expectedFile.isFile)
        val expected = fixtureAdapter.fromJson(expectedFile.readText())
            ?: error("Failed to parse ${expectedFile.path}")
        val photos = expected.photoFiles.map { fileName ->
            val file = File(dir, fileName)
            assertTrue("Missing OCR fixture file: ${file.path}", file.isFile)
            file.readText()
        }
        return expected to photos
    }

    private fun assertMatchesFixture(id: String, photoOrderTransform: (List<String>) -> List<String> = { it }) {
        val (expected, photos) = loadFixture(id)
        val parsed = NutritionLabelOcrParser.parse(photoOrderTransform(photos))
        assertTrue("[$id] should be recognized as nutrition label text", parsed.isNutritionOrIngredientText)

        val item = parsed.foodItem
        val audit = item.ingredientsAudit

        assertEquals("[$id] analysis source", AnalysisSource.ON_DEVICE_OCR, item.analysisSource)
        assertEquals("[$id] normalized flag", expected.serving.isNormalizedTo100g, audit.isNormalizedTo100g)
        assertEquals("[$id] serving grams", expected.serving.grams, audit.servingSizeGrams ?: -1.0, 0.01)
        assertEquals("[$id] serving label", expected.serving.label, audit.servingSizeLabel)
        assertNull("[$id] review note should be null, got: ${audit.ocrNeedsReviewNote}", audit.ocrNeedsReviewNote)
        assertTrue("[$id] missingCoreFields should be empty, got: ${audit.missingCoreFields}", audit.missingCoreFields.isEmpty())
        assertTrue(
            "[$id] confidence summary '${audit.ocrConfidenceSummary}' should contain '${expected.expectedCoreFieldsRead}/7'",
            audit.ocrConfidenceSummary?.contains("${expected.expectedCoreFieldsRead}/7") == true
        )
        assertTrue(
            "[$id] itemName '${item.itemName}' should contain '${expected.expectedNameContains}'",
            item.itemName.contains(expected.expectedNameContains, ignoreCase = true)
        )

        // 1. Normalized per-100g assertions
        val p100 = item.per100g
        assertEquals("[$id] per100g calories", expected.per100g.calories, p100.calories, 0.1)
        assertEquals("[$id] per100g fat", expected.per100g.fatG, p100.fatG, 0.05)
        assertEquals("[$id] per100g totalCarbs", expected.per100g.totalCarbsG, p100.totalCarbsG, 0.05)
        assertEquals("[$id] per100g fiber", expected.per100g.dietaryFiberG, p100.dietaryFiberG, 0.05)
        assertEquals("[$id] per100g sugars", expected.per100g.totalSugarsG, p100.totalSugarsG, 0.05)
        assertEquals(
            "[$id] per100g sugarAlcohols",
            expected.per100g.sugarAlcoholsG,
            p100.zeroImpactSugarAlcoholsG + p100.partialImpactSugarAlcoholsG,
            0.05
        )
        assertEquals("[$id] per100g protein", expected.per100g.proteinG, p100.proteinG, 0.05)
        assertEquals("[$id] per100g netCarbs", expected.per100g.netCarbsG, p100.netCarbsG, 0.05)
        assertEquals(
            "[$id] per100g carbs-minus-fiber",
            expected.per100g.netCarbsWithoutSugarAlcoholSubG,
            p100.totalCarbsG - p100.dietaryFiberG,
            0.05
        )

        // 2. Round-trip back to label serving weight
        val perServing = p100.scale(expected.serving.grams)
        assertEquals("[$id] serving calories", expected.rawPerServing.calories, perServing.calories, 0.1)
        assertEquals("[$id] serving fat", expected.rawPerServing.fatG, perServing.fatG, 0.05)
        assertEquals("[$id] serving totalCarbs", expected.rawPerServing.totalCarbsG, perServing.totalCarbsG, 0.05)
        assertEquals("[$id] serving fiber", expected.rawPerServing.dietaryFiberG, perServing.dietaryFiberG, 0.05)
        assertEquals("[$id] serving sugars", expected.rawPerServing.totalSugarsG, perServing.totalSugarsG, 0.05)
        assertEquals("[$id] serving sugarAlcohols", expected.rawPerServing.sugarAlcoholsG, perServing.totalSugarAlcoholsG, 0.05)
        assertEquals("[$id] serving protein", expected.rawPerServing.proteinG, perServing.proteinG, 0.05)
        assertEquals("[$id] serving netCarbs", expected.rawPerServing.netCarbsG, perServing.netCarbsG, 0.05)

        // 3. 30g portion scaling
        val p30 = p100.scale(30.0)
        assertEquals("[$id] 30g calories", expected.portion30g.calories, p30.calories, 0.1)
        assertEquals("[$id] 30g fat", expected.portion30g.fatG, p30.fatG, 0.05)
        assertEquals("[$id] 30g totalCarbs", expected.portion30g.totalCarbsG, p30.totalCarbsG, 0.05)
        assertEquals("[$id] 30g fiber", expected.portion30g.dietaryFiberG, p30.dietaryFiberG, 0.05)
        assertEquals("[$id] 30g sugars", expected.portion30g.totalSugarsG, p30.totalSugarsG, 0.05)
        assertEquals("[$id] 30g sugarAlcohols", expected.portion30g.sugarAlcoholsG, p30.totalSugarAlcoholsG, 0.05)
        assertEquals("[$id] 30g protein", expected.portion30g.proteinG, p30.proteinG, 0.05)
        assertEquals("[$id] 30g netCarbs", expected.portion30g.netCarbsG, p30.netCarbsG, 0.05)
        assertEquals(
            "[$id] 30g carbs-minus-fiber",
            expected.portion30g.netCarbsWithoutSugarAlcoholSubG,
            p30.totalCarbsG - p30.dietaryFiberG,
            0.05
        )

        // 4. Verdict, presets, sweeteners, red flags
        assertEquals("[$id] verdict", KetoVerdict.valueOf(expected.expectedVerdict), item.verdict)
        assertEquals("[$id] first preset display", expected.expectedFirstPresetDisplay, item.portionPresets.first().displayLabel())
        for (expectedGrams in expected.expectedPresetGrams) {
            assertTrue(
                "[$id] missing preset ${expectedGrams}g in ${item.portionPresets}",
                item.portionPresets.any { abs(it.grams - expectedGrams) < 0.05 }
            )
        }
        assertEquals(
            "[$id] expected sweeteners",
            expected.expectedSweeteners.map { it.lowercase() }.sorted(),
            audit.sweetenersDetected.map { it.name.lowercase() }.sorted()
        )
        for (flag in expected.expectedRedFlags) {
            assertTrue(
                "[$id] expected red flag '$flag' in ${audit.redFlags}",
                audit.redFlags.any { it.ingredient.equals(flag, ignoreCase = true) }
            )
        }
        for (forbidden in expected.forbiddenRedFlags) {
            assertFalse(
                "[$id] forbidden red flag '$forbidden' found in ${audit.redFlags}",
                audit.redFlags.any { it.ingredient.contains(forbidden, ignoreCase = true) }
            )
        }
    }

    @Test
    fun fixtures_allThreeProductsExistAndParseExpectedJson() {
        val ids = listOf(
            "innofoods-keto-granola",
            "skotidakis-greek-yogurt-5",
            "fennec-sliced-strawberries"
        )
        ids.forEach { id ->
            val (expected, photos) = loadFixture(id)
            assertEquals(id, expected.id)
            assertTrue(photos.isNotEmpty())
        }
    }

    @Test
    fun fixture_innofoodsKetoGranola_matchesExpectedJsonAndBothNetCarbFormulas() {
        assertMatchesFixture("innofoods-keto-granola")

        val (_, photos) = loadFixture("innofoods-keto-granola")
        val item = NutritionLabelOcrParser.parse(photos).foodItem
        assertTrue(item.ingredientsAudit.sweetenersDetected.all { it.category == SweetenerCategory.ZERO_GI })
        val p30 = item.per100g.scale(30.0)
        // App formula subtracts zero-GI erythritol: 3.27g -> "3.3"
        assertEquals("3.3", p30.netCarbsG.formatOneDecimal())
        // Without sugar-alcohol subtraction: (17 - 10) * 30 / 55 = 3.82g -> "3.8"
        assertEquals("3.8", (p30.totalCarbsG - p30.dietaryFiberG).formatOneDecimal())
    }

    @Test
    fun fixture_innofoodsKetoGranola_isConsistentAcrossPhotoOrders() {
        assertMatchesFixture("innofoods-keto-granola") { it.reversed() }
        assertMatchesFixture("innofoods-keto-granola") { listOf(it[2], it[0], it[1]) }
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_matchesExpectedJson() {
        assertMatchesFixture("skotidakis-greek-yogurt-5")

        val (_, photos) = loadFixture("skotidakis-greek-yogurt-5")
        val item = NutritionLabelOcrParser.parse(photos).foodItem
        assertTrue(item.itemName.contains("Skotidakis", ignoreCase = true))
        assertTrue(item.itemName.contains("Yogurt", ignoreCase = true))
        val p30 = item.per100g.scale(30.0)
        assertEquals("1.3", p30.netCarbsG.formatOneDecimal())
        assertEquals("28.7", p30.calories.formatOneDecimal())
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_ingredientsFirstOrderStillUsesFrontName() {
        val (_, photos) = loadFixture("skotidakis-greek-yogurt-5")
        // [ingredients, nutrition, front]
        val item = NutritionLabelOcrParser.parse(listOf(photos[2], photos[1], photos[0])).foodItem
        assertTrue(item.itemName.contains("Skotidakis", ignoreCase = true))
        assertTrue(item.itemName.contains("Yogurt", ignoreCase = true))
        assertEquals(115.0, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_missingCarbsNotTreatedAsZeroOrKetoFriendly() {
        val (_, photos) = loadFixture("skotidakis-greek-yogurt-5")
        val nutritionWithoutCarbs = photos[1]
            .lines()
            .filterNot { it.contains("Carbohydrate", ignoreCase = true) || it.contains("Glucides", ignoreCase = true) }
            .joinToString("\n")

        val item = NutritionLabelOcrParser.parse(listOf(photos[0], nutritionWithoutCarbs, photos[2])).foodItem
        val audit = item.ingredientsAudit
        assertTrue("Expected Total Carbs in missingCoreFields: ${audit.missingCoreFields}", "Total Carbs" in audit.missingCoreFields)
        assertNotEquals(KetoVerdict.KETO_FRIENDLY, item.verdict)
        assertNotNull(audit.ocrNeedsReviewNote)
        assertTrue(audit.ocrConfidenceSummary?.startsWith("Partial read") == true)
        assertTrue(
            "verdictReason should explain carbs were not treated as 0g: ${item.verdictReason}",
            item.verdictReason.contains("not treated as 0g", ignoreCase = true)
        )
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_missingServingWeightNotKetoFriendly() {
        val (_, photos) = loadFixture("skotidakis-greek-yogurt-5")
        val nutritionWithoutServing = photos[1]
            .lines()
            .filterNot { it.contains("115") }
            .joinToString("\n")

        val item = NutritionLabelOcrParser.parse(listOf(photos[0], nutritionWithoutServing, photos[2])).foodItem
        assertFalse(item.ingredientsAudit.isNormalizedTo100g)
        assertTrue("Serving weight (g)" in item.ingredientsAudit.missingCoreFields)
        assertNotEquals(KetoVerdict.KETO_FRIENDLY, item.verdict)
        assertEquals("100g", item.portionPresets.first().displayLabel())
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_severelyBlurredPartialReadNotKetoFriendly() {
        val blurred = """
            Nutrition Facts
            Valeur nutritive
            Calories 110
            Protein / Protéines 10 g
        """.trimIndent()

        val item = NutritionLabelOcrParser.parse(blurred).foodItem
        val missing = item.ingredientsAudit.missingCoreFields
        assertTrue(missing.containsAll(listOf("Total Carbs", "Dietary Fiber", "Serving weight (g)", "Fat", "Total Sugars")))
        assertNotEquals(KetoVerdict.KETO_FRIENDLY, item.verdict)
        assertTrue(item.ingredientsAudit.ocrNeedsReviewNote?.contains("Calories 110") == true)
        assertTrue(item.ingredientsAudit.ocrNeedsReviewNote?.contains("Protein 10g") == true)
        assertTrue(item.ingredientsAudit.ocrConfidenceSummary?.contains("2/7") == true)
    }

    @Test
    fun fixture_skotidakisGreekYogurt5_missingSingleMacroHoldsKetoFriendlyForReview() {
        val (_, photos) = loadFixture("skotidakis-greek-yogurt-5")
        val nutritionWithoutFat = photos[1]
            .lines()
            .filterNot { it.trim().startsWith("Fat / Lipides") }
            .joinToString("\n")

        val item = NutritionLabelOcrParser.parse(listOf(photos[0], nutritionWithoutFat, photos[2])).foodItem
        assertEquals(listOf("Fat"), item.ingredientsAudit.missingCoreFields)
        assertNotEquals(KetoVerdict.KETO_FRIENDLY, item.verdict)
        assertTrue(item.ingredientsAudit.ocrConfidenceSummary?.contains("6/7") == true)
    }

    @Test
    fun fixture_fennecSlicedStrawberries_matchesExpectedJson() {
        assertMatchesFixture("fennec-sliced-strawberries")

        val (_, photos) = loadFixture("fennec-sliced-strawberries")
        val item = NutritionLabelOcrParser.parse(photos).foodItem
        assertEquals("Fennec Sliced Strawberries", item.itemName)
        val p30 = item.per100g.scale(30.0)
        assertEquals("2.1", p30.netCarbsG.formatOneDecimal())
        assertEquals("10.7", p30.calories.formatOneDecimal())
        assertEquals("0", p30.proteinG.formatOneDecimal())
    }

    @Test
    fun fixture_fennecSlicedStrawberries_clippedIngredientsHeaderStillParsesCleanly() {
        val (_, photos) = loadFixture("fennec-sliced-strawberries")
        // Matches folded bag edge in PXL_20261213_200003090 where "In" / "Ingré" are cropped
        val clippedBack = photos[1]
            .replace("Ingredients:", "gredients:")
            .replace("Ingrédients:", "dients:")

        val item = NutritionLabelOcrParser.parse(listOf(photos[0], clippedBack)).foodItem
        assertEquals(140.0, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
        assertNull(item.ingredientsAudit.ocrNeedsReviewNote)
        assertTrue(item.ingredientsAudit.redFlags.isEmpty())
        assertEquals(KetoVerdict.MODERATE, item.verdict)
    }

    @Test
    fun bilingualSlashRows_andFrenchServingLines_parseAccurately() {
        val frenchOnlyServings = listOf(
            "pour 1 tasse (55 g)" to Pair(55.0, "1 cup"),
            "pour 1/2 tasse (115 g)" to Pair(115.0, "1/2 cup"),
            "pour 1 tasse (140g)" to Pair(140.0, "1 cup"),
            "Per 1/2 cup (115 g) / pour 1/2 tasse (115 g)" to Pair(115.0, "1/2 cup"),
            "Per 1 cup (140g) / pour 1 tasse (140g)" to Pair(140.0, "1 cup")
        )

        for ((servingLine, expectedPair) in frenchOnlyServings) {
            val text = """
                Nutrition Facts / Valeur nutritive
                $servingLine
                Calories 120
                Fat / Lipides 4.5 g 6%
                Carbohydrate / Glucides 10 g
                Fibre / Fibres 3 g 11%
                Sugars / Sucres 2 g 2%
                Sugar Alcohols / Polyalcools 1g
                Protein / Protéines 5 g
                Ingredients: Almonds, erythritol.
            """.trimIndent()
            val item = NutritionLabelOcrParser.parse(text).foodItem
            assertEquals("Serving grams for '$servingLine'", expectedPair.first, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
            assertEquals("Serving label for '$servingLine'", expectedPair.second, item.ingredientsAudit.servingSizeLabel)
            val s = item.per100g.scale(expectedPair.first)
            assertEquals(120.0, s.calories, 0.1)
            assertEquals(4.5, s.fatG, 0.05)
            assertEquals(10.0, s.totalCarbsG, 0.05)
            assertEquals(3.0, s.dietaryFiberG, 0.05)
            assertEquals(2.0, s.totalSugarsG, 0.05)
            assertEquals(1.0, s.zeroImpactSugarAlcoholsG, 0.05)
            assertEquals(5.0, s.proteinG, 0.05)
            assertEquals(6.0, s.netCarbsG, 0.05)
            assertNull("Unexpected review note for '$servingLine'", item.ingredientsAudit.ocrNeedsReviewNote)
        }
    }

    @Test
    fun bilingualSlashRows_multiLineValueSplitsParseAccurately() {
        val split = """
            Nutrition Facts
            Valeur nutritive
            Per 1 cup
            (140g)
            Calories
            50
            Fat / Lipides
            0.2 g 1%
            Carbohydrate / Glucides
            13 g
            Fibre / Fibres
            3 g 11%
            Sugars / Sucres
            6 g 6%
            Sugar Alcohols / Polyalcools
            0 g
            Protein / Protéines
            0 g
        """.trimIndent()

        val item = NutritionLabelOcrParser.parse(split).foodItem
        assertNull(item.ingredientsAudit.ocrNeedsReviewNote)
        assertEquals(140.0, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
        val s = item.per100g.scale(140.0)
        assertEquals(50.0, s.calories, 0.1)
        assertEquals(0.2, s.fatG, 0.01)
        assertEquals(13.0, s.totalCarbsG, 0.05)
        assertEquals(3.0, s.dietaryFiberG, 0.05)
        assertEquals(6.0, s.totalSugarsG, 0.05)
        assertEquals(0.0, s.proteinG, 0.01)
        assertEquals(10.0, s.netCarbsG, 0.05)
    }
}
