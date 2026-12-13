package com.example

import com.example.data.ondevice.NutritionLabelOcrParser
import com.example.model.AnalysisSource
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.SweetenerCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
