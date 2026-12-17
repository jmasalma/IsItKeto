package com.example

import com.example.data.ai.RequestPhase
import com.example.data.ai.RequestPhaseTracker
import com.example.data.ai.classifyNetworkFailure
import com.example.data.ai.extractJsonObject
import com.example.data.ai.fallbackModelFor
import com.example.data.ai.isAsciiHeaderSafe
import com.example.data.ai.sanitizeApiKey
import com.example.data.ai.sortAddressesIpv4First
import com.example.data.ondevice.NutritionLabelOcrParser
import com.example.data.preferences.GeminiModelOptions
import com.example.model.AnalysisSource
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SweetenerCategory
import com.example.model.formatOneDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ExampleUnitTest {
    @Test
    fun netCarbs_subtractsFiberZeroAlcoholsAndHalfPartialAlcohols() {
        val netPer100 = Per100gMacros.computeNetCarbsPer100g(
            totalCarbsG = 46.0,
            dietaryFiberG = 12.0,
            zeroImpactSugarAlcoholsG = 6.0,
            partialImpactSugarAlcoholsG = 20.0
        )
        // 46 - 12 - 6 - 0.5*20 = 18.0
        assertEquals(18.0, netPer100, 0.001)
    }

    @Test
    fun netCarbs_floorsAtZero() {
        val netPer100 = Per100gMacros.computeNetCarbsPer100g(
            totalCarbsG = 10.0,
            dietaryFiberG = 8.0,
            zeroImpactSugarAlcoholsG = 5.0,
            partialImpactSugarAlcoholsG = 0.0
        )
        assertEquals(0.0, netPer100, 0.001)
    }

    @Test
    fun portionScalingAndTargetPercent_computeAccurately() {
        val granola = Per100gMacros(
            calories = 510.0,
            totalCarbsG = 28.0,
            dietaryFiberG = 11.0,
            totalSugarsG = 2.0,
            addedSugarsG = 0.0,
            zeroImpactSugarAlcoholsG = 12.0,
            partialImpactSugarAlcoholsG = 0.0,
            netCarbsG = 5.0,
            proteinG = 16.0,
            fatG = 42.0
        )
        val quarterCup = granola.scale(30.0)
        // 5.0g * 0.30 = 1.5g net carbs
        assertEquals(1.5, quarterCup.netCarbsG, 0.001)
        // 1.5 / 20g target = 7.5%
        assertEquals(7.5, quarterCup.percentOfTarget(20), 0.001)
    }

    @Test
    fun ocrParser_usLabelNormalizesServingAndAuditsZeroGiSweeteners() {
        val ocrText = """
            Keto Crunch Granola
            Nutrition Facts
            Serving size 1/4 cup (30g)
            Calories 150
            Total Fat 13g
            Total Carbohydrate 9g
            Dietary Fiber 4g
            Total Sugars 1g
            Includes 0g Added Sugars
            Sugar Alcohol 4g
            Protein 5g
            Ingredients: Almonds, erythritol, monk fruit extract, sea salt.
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(ocrText)
        assertTrue(parsed.isNutritionOrIngredientText)
        val item = parsed.foodItem
        assertEquals(AnalysisSource.ON_DEVICE_OCR, item.analysisSource)
        assertNull(item.ingredientsAudit.ocrNeedsReviewNote)
        // 30g serving -> factor 100/30: (9 - 4 - 4) * (100/30) = 3.333g net carbs per 100g
        assertEquals(3.333, item.per100g.netCarbsG, 0.05)
        assertEquals(KetoVerdict.KETO_FRIENDLY, item.verdict)
        assertTrue(item.ingredientsAudit.sweetenersDetected.any { it.category == SweetenerCategory.ZERO_GI && it.name == "Erythritol" })
        assertTrue(item.ingredientsAudit.sweetenersDetected.any { it.name == "Monk fruit" })
        assertTrue(item.ingredientsAudit.redFlags.isEmpty())
    }

    @Test
    fun ocrParser_canadianLabelDetectsPartialSugarAlcoholsAndRedFlags() {
        val ocrText = """
            Sweetened Chocolate Bites
            Valeur nutritive
            Pour 100 g
            Calories 440
            Lipides 22 g
            Glucides 52 g
            Fibres alimentaires 4 g
            Sucres 6 g
            Polyols 20 g
            Protéines 6 g
            Ingrédients: Maltitol, maltodextrin, cocoa butter, cane sugar.
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(ocrText)
        assertTrue(parsed.isNutritionOrIngredientText)
        val item = parsed.foodItem
        // 52 - 4 - (0.5 * 20) = 38.0g net carbs per 100g
        assertEquals(38.0, item.per100g.netCarbsG, 0.05)
        assertEquals(KetoVerdict.NOT_KETO, item.verdict)
        assertTrue(item.ingredientsAudit.sweetenersDetected.any { it.category == SweetenerCategory.PARTIAL_GI && it.name == "Maltitol" })
        assertTrue(item.ingredientsAudit.redFlags.any { it.ingredient == "Maltodextrin" })
        assertTrue(item.ingredientsAudit.redFlags.any { it.ingredient == "Cane Sugar" })
    }

    @Test
    fun ocrParser_partialOcrSetsReviewNote() {
        val blurryOcr = """
            Nutrition Facts
            Calories 120
            Total Carbohydrate 5g
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(blurryOcr)
        assertTrue(parsed.isNutritionOrIngredientText)
        val note = parsed.foodItem.ingredientsAudit.ocrNeedsReviewNote
        assertNotNull(note)
        assertTrue(note!!.contains("Dietary Fiber"))
        assertTrue(note.contains("Serving weight"))
    }

    @Test
    fun ocrParser_nonLabelPhotoTextReturnsFalse() {
        val parsed = NutritionLabelOcrParser.parse("Fresh green avocado slices on a ceramic plate")
        assertFalse(parsed.isNutritionOrIngredientText)
    }

    @Test
    fun ocrParser_innofoodsCanadianBilingualLabelNormalizesAndAuditsAccurately() {
        val labelText = """
            Nutrition Facts
            Valeur nutritive
            Per 1 cup (55 g)
            pour 1 tasse (55 g)
            Calories 330
            % Daily Value *
            % valeur quotidienne *
            Fat / Lipides 27 g 36 %
            Saturated / saturés 15 g 75 %
            + Trans / trans 0 g
            Carbohydrate / Glucides 17 g
            Fibre / Fibres 10 g 36 %
            Sugars / Sucres 5 g 5 %
            Sugar Alcohols / Polyalcools 1g
            Protein / Protéines 7 g
            Cholesterol / Cholestérol 0 mg
            Sodium 120 mg 5 %
            * 5% or less is a little, 15% or more is a lot
            INGREDIENTS: (Organic*) Coconut*, Almonds*, Sugars* (tapioca syrup*), Pumpkin seeds*, Sunflower seeds*, Pecans*, Erythritol*, Hulled hemp seeds*, Coconut oil*, Coconut butter*, Inulin* (blue agave*), Natural flavour*, Himalayan salt, Cinnamon*, Vanilla extract*, Stevia extract*.
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(labelText)
        assertTrue(parsed.isNutritionOrIngredientText)
        val item = parsed.foodItem
        val audit = item.ingredientsAudit

        assertNull(audit.ocrNeedsReviewNote)
        assertTrue(audit.isNormalizedTo100g)
        assertEquals(55.0, audit.servingSizeGrams ?: 0.0, 0.01)
        assertEquals("1 cup", audit.servingSizeLabel)
        assertTrue(audit.ocrConfidenceSummary?.contains("7/7") == true)

        // Normalized per 100g (raw * 100 / 55)
        assertEquals(600.0, item.per100g.calories, 0.1)
        assertEquals(49.09, item.per100g.fatG, 0.05)
        assertEquals(30.91, item.per100g.totalCarbsG, 0.05)
        assertEquals(18.18, item.per100g.dietaryFiberG, 0.05)
        assertEquals(9.09, item.per100g.totalSugarsG, 0.05)
        assertEquals(1.82, item.per100g.zeroImpactSugarAlcoholsG, 0.05)
        assertEquals(0.0, item.per100g.partialImpactSugarAlcoholsG, 0.01)
        assertEquals(12.73, item.per100g.proteinG, 0.05)
        assertEquals(10.91, item.per100g.netCarbsG, 0.05)

        // Scaling back to 55g (1 serving) matches package ground truth
        val oneServing = item.per100g.scale(55.0)
        assertEquals(330.0, oneServing.calories, 0.1)
        assertEquals(27.0, oneServing.fatG, 0.05)
        assertEquals(17.0, oneServing.totalCarbsG, 0.05)
        assertEquals(10.0, oneServing.dietaryFiberG, 0.05)
        assertEquals(5.0, oneServing.totalSugarsG, 0.05)
        assertEquals(1.0, oneServing.zeroImpactSugarAlcoholsG, 0.05)
        assertEquals(7.0, oneServing.proteinG, 0.05)
        assertEquals(6.0, oneServing.netCarbsG, 0.05)
        assertEquals(30.0, oneServing.percentOfTarget(20), 0.1)

        // Scaling to 30g yields ~3.27g ("3.3"), NOT unscaled 5.1g
        val thirtyGrams = item.per100g.scale(30.0)
        assertEquals(3.27, thirtyGrams.netCarbsG, 0.05)
        assertEquals("3.3", thirtyGrams.netCarbsG.formatOneDecimal())
        assertEquals(180.0, thirtyGrams.calories, 0.1)

        // Presets: serving first, label-density cup fractions, 30g and 100g without duplicate suffix
        val firstPreset = item.portionPresets.first()
        assertEquals(55.0, firstPreset.grams, 0.01)
        assertEquals("1 serving · 1 cup (55g)", firstPreset.displayLabel())
        assertTrue(item.portionPresets.any { it.label == "1/4 cup" && kotlin.math.abs(it.grams - 13.75) < 0.05 })
        assertTrue(item.portionPresets.any { it.label == "1/2 cup" && kotlin.math.abs(it.grams - 27.5) < 0.05 })
        assertTrue(item.portionPresets.any { it.displayLabel() == "30g" })
        assertTrue(item.portionPresets.any { it.displayLabel() == "100g" })

        // Ingredients audit: Erythritol + Stevia + Tapioca Syrup, NO false-positive Agave from inulin
        assertTrue(audit.sweetenersDetected.any { it.name == "Erythritol" && it.category == SweetenerCategory.ZERO_GI })
        assertTrue(audit.sweetenersDetected.any { it.name == "Stevia" && it.category == SweetenerCategory.ZERO_GI })
        assertTrue(audit.redFlags.any { it.ingredient == "Tapioca Syrup" })
        assertFalse(audit.redFlags.any { it.ingredient.contains("Agave", ignoreCase = true) })
        assertEquals(KetoVerdict.MODERATE, item.verdict)
    }

    @Test
    fun ocrParser_multiPhotoPrefersCrispCloseUpRegardlessOfOrder() {
        val frontPhoto = """
            ORGANIC / BIOLOGIQUE
            innofoOds
            KETO
            GRAIN FREE GRANOLA
            10g FIBRE / FIBRES
            PER SERVING / PAR PORTION
            600 g
            High in Sat fat
        """.trimIndent()

        val noisyFullBack = """
            VERY HIGH SOURCE OF FIBRE
            Nutrition Facts
            Calories 330
            Fat 27 g
            Carbohydrate / Glucides 17 g
            Protein 7 g
            Made in Canada from domestic and imported ingredients.
            Store in a cool dry place.
        """.trimIndent()

        val crispCloseUp = """
            Nutrition Facts / Valeur nutritive
            Per 1 cup (55 g) / pour 1 tasse (55 g)
            Calories 330
            Fat / Lipides 27 g 36 %
            Carbohydrate / Glucides 17 g
            Fibre / Fibres 10 g 36 %
            Sugars / Sucres 5 g 5 %
            Sugar Alcohols / Polyalcools 1g
            Protein / Protéines 7 g
            INGREDIENTS / INGRÉDIENTS: Almonds, erythritol, sugars (tapioca syrup), stevia extract.
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(listOf(frontPhoto, noisyFullBack, crispCloseUp))
        assertTrue(parsed.isNutritionOrIngredientText)
        val item = parsed.foodItem
        assertEquals(55.0, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
        assertNull(item.ingredientsAudit.ocrNeedsReviewNote)
        assertEquals(6.0, item.per100g.scale(55.0).netCarbsG, 0.05)
        assertTrue(item.itemName.contains("Innofoods"))
        assertFalse(item.itemName.contains("innofoOds"))
        assertTrue(item.ingredientsAudit.redFlags.any { it.ingredient == "Tapioca Syrup" })
    }

    @Test
    fun ocrParser_handlesMultiLineFrenchAndCommaDecimalsAndMergedCaloriesHeader() {
        val frenchSplit = """
            Valeur nutritive
            pour 1 tasse (55 g)
            Calories 330 % Daily Value *
            Lipides 27 g
            Glucides
            17 g
            Fibre / Fibres
            10 g 36 %
            Sucres
            5 g
            Sugar Alcohols / Polyalcools
            1,5 g
            Protéines 7 g
            Ingrédients: Amandes, érythritol, sirop d’érable.
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(frenchSplit)
        assertTrue(parsed.isNutritionOrIngredientText)
        val item = parsed.foodItem
        assertNull(item.ingredientsAudit.ocrNeedsReviewNote)
        assertEquals(55.0, item.ingredientsAudit.servingSizeGrams ?: 0.0, 0.01)
        assertEquals("1 cup", item.ingredientsAudit.servingSizeLabel)
        val serving = item.per100g.scale(55.0)
        assertEquals(330.0, serving.calories, 0.1)
        assertEquals(10.0, serving.dietaryFiberG, 0.05)
        assertEquals(1.5, serving.zeroImpactSugarAlcoholsG, 0.05)
        assertEquals(5.5, serving.netCarbsG, 0.05)
        assertTrue(item.ingredientsAudit.redFlags.any { it.ingredient == "Maple Syrup" })
    }

    @Test
    fun ocrParser_caloriesRejectsPercentageWithoutBacktracking() {
        val bogusPercent = """
            Nutrition Facts
            Per 50 g
            Calories 36 %
            Total Carbohydrate 10 g
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(bogusPercent)
        assertEquals(0.0, parsed.foodItem.per100g.calories, 0.01)
        assertTrue(parsed.foodItem.ingredientsAudit.ocrNeedsReviewNote?.contains("Calories") == true)
    }

    @Test
    fun ocrParser_missingServingWeightMarksUnscaledAndDefaultsTo100gPreset() {
        val missingServing = """
            Nutrition Facts
            Calories 200
            Fat 12 g
            Carbohydrate 15 g
            Fibre 5 g
            Sugars 2 g
            Protein 6 g
        """.trimIndent()

        val parsed = NutritionLabelOcrParser.parse(missingServing)
        val item = parsed.foodItem
        assertFalse(item.ingredientsAudit.isNormalizedTo100g)
        val note = item.ingredientsAudit.ocrNeedsReviewNote
        assertNotNull(note)
        assertTrue(note!!.contains("Serving weight"))
        assertTrue(note.contains("unscaled", ignoreCase = true))
        assertTrue(item.verdictReason.contains("unscaled", ignoreCase = true))
        assertEquals("100g", item.portionPresets.first().displayLabel())
        assertEquals(10.0, item.per100g.netCarbsG, 0.05)
    }

    @Test
    fun ocrParser_realAgaveSyrupIsStillFlagged() {
        val audit = NutritionLabelOcrParser.auditIngredients("Ingredients: Almonds, organic agave syrup, sea salt.")
        assertTrue(audit.redFlags.any { it.ingredient == "Agave Syrup" })
        assertEquals(1, audit.redFlags.count { it.ingredient.contains("Agave") })
    }

    @Test
    fun portionPreset_displayLabelAvoidsDuplicateGramSuffix() {
        assertEquals("100g", PortionPreset("100g", 100.0).displayLabel())
        assertEquals("1 serving (55g)", PortionPreset("1 serving (55g)", 55.0).displayLabel())
        assertEquals("1 serving · 1 cup (55g)", PortionPreset("1 serving · 1 cup", 55.0).displayLabel())
    }

    @Test
    fun extractJsonObject_handlesPlainFencedAndProseWithBracesInStrings() {
        assertEquals("""{"item_name":"Avocado"}""", extractJsonObject("""  {"item_name":"Avocado"}  """))

        val fenced = "```json\n{\"item_name\":\"Granola\",\"note\":\"Contains {trace} \\\"nuts\\\"\"}\n```"
        assertEquals(
            "{\"item_name\":\"Granola\",\"note\":\"Contains {trace} \\\"nuts\\\"\"}",
            extractJsonObject(fenced)
        )

        val withProse = "Here is the result:\n{\"a\":1,\"b\":{\"c\":2}}\nHope that helps!"
        assertEquals("{\"a\":1,\"b\":{\"c\":2}}", extractJsonObject(withProse))
    }

    @Test
    fun sortAddressesIpv4First_prioritizesIpv4WhileRetainingIpv6Fallback() {
        val v6a = InetAddress.getByName("2607:f8b0:4005:80b::200a")
        val v4 = InetAddress.getByName("142.250.190.74")
        val v6b = InetAddress.getByName("2001:4860:4860::8888")

        val sorted = sortAddressesIpv4First(listOf(v6a, v4, v6b))
        assertEquals(3, sorted.size)
        assertTrue(sorted[0] is Inet4Address)
        assertEquals(v4, sorted[0])
        assertEquals(v6a, sorted[1])
        assertEquals(v6b, sorted[2])

        val ipv6Only = sortAddressesIpv4First(listOf(v6a, v6b))
        assertEquals(listOf(v6a, v6b), ipv6Only)
    }

    @Test
    fun sanitizeApiKey_andHeaderSafety_andFallbackModel() {
        assertEquals("AIzaSyTest123", sanitizeApiKey("  AIzaSy\nTest\t123 "))
        assertTrue(isAsciiHeaderSafe("AIzaSyTest_123-abc"))
        assertFalse(isAsciiHeaderSafe("AIzaSy\u200BTest"))
        assertFalse(isAsciiHeaderSafe(""))

        assertEquals(GeminiModelOptions.MODEL_3_5_FLASH_LITE, fallbackModelFor(GeminiModelOptions.MODEL_3_8_FLASH))
        assertEquals(GeminiModelOptions.MODEL_3_5_FLASH_LITE, fallbackModelFor(GeminiModelOptions.MODEL_3_6_FLASH))
        assertEquals(GeminiModelOptions.MODEL_3_6_FLASH, fallbackModelFor(GeminiModelOptions.MODEL_3_5_FLASH_LITE))
    }

    @Test
    fun classifyNetworkFailure_distinguishesConnectTimeoutFromReadTimeout() {
        val connectTracker = RequestPhaseTracker(RequestPhase.CONNECT).apply {
            recordAddress(InetAddress.getByName("142.250.190.74"))
        }
        val connectFailure = classifyNetworkFailure(
            error = SocketTimeoutException("connect timed out"),
            tracker = connectTracker,
            modelId = GeminiModelOptions.MODEL_3_8_FLASH,
            operationLabel = "label analysis",
            connectTimeoutSec = 15,
            writeTimeoutSec = 30,
            readTimeoutSec = 40
        )
        assertFalse(connectFailure.isRetryableWithFallbackModel)
        assertTrue(connectFailure.userMessage.contains("connecting", ignoreCase = true))
        assertTrue(connectFailure.userMessage.contains("IPv4"))

        val readTracker = RequestPhaseTracker(RequestPhase.WAITING_RESPONSE).apply { markConnected() }
        val readFailure = classifyNetworkFailure(
            error = InterruptedIOException("timeout"),
            tracker = readTracker,
            modelId = GeminiModelOptions.MODEL_3_8_FLASH,
            operationLabel = "label analysis",
            connectTimeoutSec = 15,
            writeTimeoutSec = 30,
            readTimeoutSec = 40
        )
        assertTrue(readFailure.isRetryableWithFallbackModel)
        assertTrue(readFailure.userMessage.contains("waiting for a response", ignoreCase = true))

        val dnsTracker = RequestPhaseTracker(RequestPhase.DNS)
        val dnsFailure = classifyNetworkFailure(
            error = UnknownHostException("generativelanguage.googleapis.com"),
            tracker = dnsTracker,
            modelId = GeminiModelOptions.MODEL_3_8_FLASH,
            operationLabel = "connection test",
            connectTimeoutSec = 10,
            writeTimeoutSec = 10,
            readTimeoutSec = 12
        )
        assertFalse(dnsFailure.isRetryableWithFallbackModel)
        assertTrue(dnsFailure.userMessage.contains("generativelanguage.googleapis.com"))
    }
}
