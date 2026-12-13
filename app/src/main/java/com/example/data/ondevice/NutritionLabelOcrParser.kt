package com.example.data.ondevice

import com.example.model.AnalysisSource
import com.example.model.FoodItem
import com.example.model.IngredientsAudit
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.RedFlagFinding
import com.example.model.SourceType
import com.example.model.SweetenerCategory
import com.example.model.SweetenerFinding

object NutritionLabelOcrParser {

    data class ParsedLabelResult(
        val isNutritionOrIngredientText: Boolean,
        val foodItem: FoodItem
    )

    private val labelKeywords = listOf(
        "nutrition facts", "valeur nutritive", "total carbohydrate", "total carbs",
        "carbohydrate", "glucides", "dietary fiber", "dietary fibre", "fibres",
        "total sugars", "sucres", "serving size", "portion", "calories", "ingredients",
        "ingrédients"
    )

    fun parse(rawOcrText: String, userHint: String? = null): ParsedLabelResult {
        val normalized = rawOcrText.replace("\r", "\n").trim()
        val lower = normalized.lowercase()

        val markerHits = labelKeywords.count { it in lower }
        val hasMacrosOrIngredients = markerHits >= 2 ||
            ("ingredients" in lower && normalized.length > 25) ||
            ("carbohydrate" in lower || "glucides" in lower)

        if (!hasMacrosOrIngredients) {
            return ParsedLabelResult(
                isNutritionOrIngredientText = false,
                foodItem = buildEmptyFallbackItem(userHint)
            )
        }

        val isPer100gLabel = Regex("""\b(?:per|pour)\s*100\s*g\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(lower)

        val servingGrams = extractServingGrams(lower)
        val scaleTo100 = when {
            isPer100gLabel -> 1.0
            servingGrams != null && servingGrams > 0.0 -> 100.0 / servingGrams
            else -> 1.0
        }

        val caloriesRaw = extractNumberAfterLabels(
            lower,
            listOf("""calories?\s*[:\-]?\s*(\d+(?:\.\d+)?)""")
        )
        val totalCarbsRaw = extractGramsAfterLabels(
            lower,
            listOf(
                """total\s+carbohydrates?""",
                """carbohydrates?""",
                """total\s+carbs?""",
                """glucides"""
            )
        )
        val fiberRaw = extractGramsAfterLabels(
            lower,
            listOf(
                """dietary\s+fib(?:er|re)""",
                """fib(?:er|re)s?\s+alimentaires?""",
                """fib(?:er|re)"""
            )
        )
        val addedSugarsRaw = extractGramsAfterLabels(
            lower,
            listOf(
                """(?:includes?|incl\.?)\s*(\d+(?:\.\d+)?)\s*g?\s*added\s+sugars?""",
                """added\s+sugars?""",
                """sucres\s+ajout[eé]s?"""
            ),
            hasInlineCapture = true
        )
        val totalSugarsRaw = extractGramsAfterLabels(
            lower,
            listOf(
                """total\s+sugars?""",
                """sugars?""",
                """sucres?"""
            )
        )
        val sugarAlcoholsRaw = extractGramsAfterLabels(
            lower,
            listOf(
                """sugar\s+alcohols?""",
                """polyols?"""
            )
        )
        val proteinRaw = extractGramsAfterLabels(
            lower,
            listOf("""protein(?:e|s)?""", """prot[eé]ines?""")
        )
        val fatRaw = extractGramsAfterLabels(
            lower,
            listOf("""total\s+fat""", """lipides?""", """fat""")
        )

        val audit = auditIngredients(lower)

        val hasPartialAlcohol = audit.sweetenersDetected.any { it.category == SweetenerCategory.PARTIAL_GI }
        val hasZeroAlcohol = audit.sweetenersDetected.any { it.category == SweetenerCategory.ZERO_GI }

        val rawAlcohols = sugarAlcoholsRaw ?: 0.0
        val zeroAlcPer100 = if (!hasPartialAlcohol && rawAlcohols > 0.0) rawAlcohols * scaleTo100
        else if (hasZeroAlcohol && hasPartialAlcohol && rawAlcohols > 0.0) (rawAlcohols * 0.5) * scaleTo100
        else 0.0

        val partialAlcPer100 = if (hasPartialAlcohol && rawAlcohols > 0.0) {
            (if (hasZeroAlcohol) rawAlcohols * 0.5 else rawAlcohols) * scaleTo100
        } else {
            0.0
        }

        val totalCarbs100 = (totalCarbsRaw ?: 0.0) * scaleTo100
        val fiber100 = (fiberRaw ?: 0.0) * scaleTo100
        val totalSugars100 = (totalSugarsRaw ?: 0.0) * scaleTo100
        val addedSugars100 = (addedSugarsRaw ?: 0.0) * scaleTo100
        val netCarbs100 = Per100gMacros.computeNetCarbsPer100g(
            totalCarbsG = totalCarbs100,
            dietaryFiberG = fiber100,
            zeroImpactSugarAlcoholsG = zeroAlcPer100,
            partialImpactSugarAlcoholsG = partialAlcPer100
        )

        val missingNotes = mutableListOf<String>()
        if (totalCarbsRaw == null) missingNotes.add("Total Carbs")
        if (fiberRaw == null) missingNotes.add("Dietary Fiber")
        if (!isPer100gLabel && servingGrams == null) missingNotes.add("Serving weight (g)")

        val reviewNote = if (missingNotes.isNotEmpty()) {
            "On-device OCR could not confidently read: ${missingNotes.joinToString(", ")}. Tap Inspect / Edit in Pantry or verify against the package."
        } else {
            null
        }

        val presets = buildList {
            if (servingGrams != null && servingGrams > 0.0) {
                add(PortionPreset("1 serving (${servingGrams.toInt()}g)", servingGrams))
            }
            add(PortionPreset("1/4 cup", 30.0))
            add(PortionPreset("1/2 cup", 60.0))
            add(PortionPreset("1 cup", 120.0))
            add(PortionPreset("1 tbsp", 15.0))
            add(PortionPreset("100g", 100.0))
        }

        val verdict = when {
            audit.redFlags.isNotEmpty() && netCarbs100 > 15.0 -> KetoVerdict.NOT_KETO
            netCarbs100 <= 6.0 && audit.redFlags.isEmpty() -> KetoVerdict.KETO_FRIENDLY
            netCarbs100 <= 18.0 -> KetoVerdict.MODERATE
            else -> KetoVerdict.NOT_KETO
        }

        val itemName = userHint?.trim()?.takeIf { it.isNotEmpty() }
            ?: guessProductNameFromOcr(normalized)
            ?: "Scanned Packaged Item"

        val verdictReason = buildString {
            append("Parsed on-device from label")
            if (servingGrams != null && !isPer100gLabel) {
                append(" (${servingGrams.toInt()}g serving normalized to 100g)")
            } else if (isPer100gLabel) {
                append(" (per 100g)")
            }
            append(": ${String.format(java.util.Locale.US, "%.1f", netCarbs100)}g net carbs per 100g.")
            if (audit.redFlags.isNotEmpty()) {
                append(" Watch for ${audit.redFlags.joinToString { it.ingredient }}.")
            }
        }

        val item = FoodItem(
            itemName = itemName,
            sourceType = SourceType.PACKAGED_LABEL,
            verdict = verdict,
            verdictReason = verdictReason,
            per100g = Per100gMacros(
                calories = (caloriesRaw ?: 0.0) * scaleTo100,
                totalCarbsG = totalCarbs100,
                dietaryFiberG = fiber100,
                totalSugarsG = totalSugars100,
                addedSugarsG = addedSugars100,
                zeroImpactSugarAlcoholsG = zeroAlcPer100,
                partialImpactSugarAlcoholsG = partialAlcPer100,
                netCarbsG = netCarbs100,
                proteinG = (proteinRaw ?: 0.0) * scaleTo100,
                fatG = (fatRaw ?: 0.0) * scaleTo100
            ),
            portionPresets = presets,
            ingredientsAudit = IngredientsAudit(
                sweetenersDetected = audit.sweetenersDetected,
                redFlags = audit.redFlags,
                analysisSourceName = AnalysisSource.ON_DEVICE_OCR.name,
                ocrNeedsReviewNote = reviewNote
            )
        )

        return ParsedLabelResult(isNutritionOrIngredientText = true, foodItem = item)
    }

    fun auditIngredients(lowerText: String): IngredientsAudit {
        val sweeteners = mutableListOf<SweetenerFinding>()
        val redFlags = mutableListOf<RedFlagFinding>()

        val zeroGiMap = listOf(
            "erythritol" to "Zero glycemic impact — 100% subtracted from net carbs.",
            "allulose" to "Rare sugar with zero glycemic impact — 100% subtracted.",
            "monk fruit" to "Zero-carb natural sweetener.",
            "luo han guo" to "Monk fruit extract — zero glycemic impact.",
            "stevia" to "Zero-carb plant sweetener."
        )
        zeroGiMap.forEach { (term, note) ->
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(lowerText)) {
                sweeteners.add(
                    SweetenerFinding(
                        name = term.replaceFirstChar { it.uppercase() },
                        category = SweetenerCategory.ZERO_GI,
                        note = note
                    )
                )
            }
        }

        val partialGiMap = listOf(
            "maltitol" to "High glycemic impact for a sugar alcohol (~50% counted as net carbs).",
            "sorbitol" to "Partial glycemic impact (~50% counted as net carbs).",
            "xylitol" to "Partial glycemic impact (~50% counted as net carbs).",
            "isomalt" to "Partial glycemic impact (~50% counted as net carbs)."
        )
        partialGiMap.forEach { (term, note) ->
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(lowerText)) {
                sweeteners.add(
                    SweetenerFinding(
                        name = term.replaceFirstChar { it.uppercase() },
                        category = SweetenerCategory.PARTIAL_GI,
                        note = note
                    )
                )
            }
        }

        val redFlagMap = listOf(
            "cane sugar" to "Refined added sugar.",
            "brown sugar" to "Refined added sugar.",
            "high fructose corn syrup" to "High-GI liquid sugar.",
            "corn syrup" to "High-GI sugar syrup.",
            "maltodextrin" to "Hidden high-GI starch filler that spikes blood glucose.",
            "dextrose" to "Pure glucose filler — raises blood sugar rapidly.",
            "modified corn starch" to "Hidden refined starch thickener.",
            "modified food starch" to "Hidden refined starch thickener.",
            "corn starch" to "Concentrated grain starch.",
            "wheat flour" to "Refined grain starch.",
            "enriched flour" to "Refined grain starch.",
            "rice flour" to "High-carb grain flour.",
            "tapioca starch" to "High-GI root starch.",
            "potato starch" to "High-GI root starch.",
            "honey" to "Concentrated natural sugar.",
            "agave" to "Concentrated fructose sugar."
        )
        redFlagMap.forEach { (term, note) ->
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(lowerText)) {
                redFlags.add(
                    RedFlagFinding(
                        ingredient = term.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } },
                        note = note
                    )
                )
            }
        }

        // Check standalone "sugar" only if not "sugar free", "no sugar", "total sugars", "sugar alcohol"
        if (redFlags.none { "sugar" in it.ingredient.lowercase() }) {
            val cleaned = lowerText
                .replace("total sugars", "")
                .replace("total sugar", "")
                .replace("added sugars", "")
                .replace("added sugar", "")
                .replace("sugar alcohol", "")
                .replace("sugar alcohols", "")
                .replace("sugar free", "")
                .replace("sugar-free", "")
                .replace("no sugar", "")
            if (Regex("""\bsugar\b""").containsMatchIn(cleaned)) {
                redFlags.add(
                    RedFlagFinding(
                        ingredient = "Sugar",
                        note = "Added sugar detected in ingredient text."
                    )
                )
            }
        }

        return IngredientsAudit(sweetenersDetected = sweeteners, redFlags = redFlags)
    }

    private fun extractServingGrams(lower: String): Double? {
        val patterns = listOf(
            Regex("""(?:serving\s*size|portion)[^\n]{0,40}?\((\d+(?:\.\d+)?)\s*g\)"""),
            Regex("""(?:serving\s*size|portion)[^\n]{0,40}?(\d+(?:\.\d+)?)\s*g\b"""),
            Regex("""(?:per|pour)\s+(\d+(?:\.\d+)?)\s*g\b""")
        )
        for (p in patterns) {
            val match = p.find(lower) ?: continue
            val value = match.groupValues.getOrNull(1)?.toDoubleOrNull()
            if (value != null && value > 0.0) return value
        }
        return null
    }

    private fun extractNumberAfterLabels(lower: String, regexes: List<String>): Double? {
        for (pattern in regexes) {
            val match = Regex(pattern, RegexOption.IGNORE_CASE).find(lower) ?: continue
            val num = match.groupValues.getOrNull(1)?.toDoubleOrNull()
            if (num != null) return num
        }
        return null
    }

    private fun extractGramsAfterLabels(
        lower: String,
        labelPatterns: List<String>,
        hasInlineCapture: Boolean = false
    ): Double? {
        for (pattern in labelPatterns) {
            val regex = if (hasInlineCapture && "(" in pattern) {
                Regex(pattern, RegexOption.IGNORE_CASE)
            } else {
                Regex("""(?:$pattern)\s*[:\-]?\s*(\d+(?:\.\d+)?)\s*g\b""", RegexOption.IGNORE_CASE)
            }
            val match = regex.find(lower) ?: continue
            val num = match.groupValues.getOrNull(1)?.toDoubleOrNull()
            if (num != null) return num
        }
        return null
    }

    private fun guessProductNameFromOcr(rawText: String): String? {
        val ignored = setOf("nutrition facts", "valeur nutritive", "ingredients", "serving size", "amount per serving", "calories")
        return rawText.lines()
            .map { it.trim() }
            .firstOrNull { line ->
                line.length in 3..42 &&
                    line.any { it.isLetter() } &&
                    ignored.none { it in line.lowercase() } &&
                    !line.lowercase().startsWith("% daily")
            }
    }

    private fun buildEmptyFallbackItem(userHint: String?): FoodItem {
        return FoodItem(
            itemName = userHint?.trim()?.takeIf { it.isNotEmpty() } ?: "Unrecognized Label",
            sourceType = SourceType.PACKAGED_LABEL,
            verdict = KetoVerdict.MODERATE,
            verdictReason = "Could not detect nutrition facts text cleanly.",
            per100g = Per100gMacros(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            portionPresets = listOf(PortionPreset("100g", 100.0)),
            ingredientsAudit = IngredientsAudit(analysisSourceName = AnalysisSource.ON_DEVICE_OCR.name)
        )
    }
}
