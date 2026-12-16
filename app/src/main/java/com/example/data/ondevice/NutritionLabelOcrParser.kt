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
import com.example.model.computeKetoVerdict
import com.example.model.formatOneDecimal
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object NutritionLabelOcrParser {

    data class ParsedLabelResult(
        val isNutritionOrIngredientText: Boolean,
        val foodItem: FoodItem
    )

    data class ServingInfo(
        val grams: Double,
        val measureLabel: String? = null,
        val cupsEquivalent: Double? = null
    )

    private data class PhotoCandidate(
        val rawNormalized: String,
        val folded: String,
        val panelText: String,
        val hasNutritionHeader: Boolean,
        val isExplicitPer100g: Boolean,
        val serving: ServingInfo?,
        val calories: Double?,
        val fat: Double?,
        val saturatedFat: Double?,
        val transFat: Double?,
        val totalCarbs: Double?,
        val fiber: Double?,
        val totalSugars: Double?,
        val addedSugars: Double?,
        val sugarAlcohols: Double?,
        val protein: Double?,
        val score: Int
    )

    // Matches an optional bilingual alternate label after '/', '|', or '\' (up to 4 words, no digits)
    private const val BILINGUAL_ALT = """(?:\s*[/|\\]\s*[a-z.'\-]+(?:\s+[a-z.'\-]+){0,3})?"""

    private val labelKeywords = listOf(
        "nutrition facts", "valeur nutritive", "valeurs nutritives",
        "total carbohydrate", "total carbs", "carbohydrate", "glucides",
        "dietary fiber", "dietary fibre", "fibres", "fibre", "fiber",
        "total sugars", "sucres", "sugar alcohols", "polyalcools", "polyols",
        "serving size", "portion", "calories", "lipides", "proteines",
        "ingredients"
    )

    private val combiningMarksRegex = Regex("""\p{Mn}+""")
    private val commaDecimalRegex = Regex("""(\d),(\d)""")
    private val ocrZeroBeforeGRegex = Regex("""(?<=\s)[oO](?=\s*g\b)""")
    private val pureGramLineRegex = Regex("""^\s*(\d+(?:\.\d+)?)\s*g(?:\s+\d+(?:\.\d+)?\s*%)?\s*$""")
    private val pureCalorieLineRegex = Regex("""^\s*(\d+(?:\.\d+)?)\s*(?:kcal|cal)?(?:\s*%(?:\s*(?:daily|valeur|dv\b).*)?)?\s*$""")

    fun parse(rawOcrText: String, userHint: String? = null): ParsedLabelResult =
        parse(listOf(rawOcrText), userHint)

    fun parse(photoTexts: List<String>, userHint: String? = null): ParsedLabelResult {
        val cleanedPhotos = photoTexts
            .map { normalizeWhitespace(it) }
            .filter { it.isNotBlank() }

        if (cleanedPhotos.isEmpty()) {
            return ParsedLabelResult(false, buildEmptyFallbackItem(userHint))
        }

        val combinedFolded = cleanedPhotos.joinToString("\n") { foldForMatching(it) }
        val markerHits = labelKeywords.count { it in combinedFolded }
        val hasMacrosOrIngredients = markerHits >= 2 ||
            ("ingredients" in combinedFolded && combinedFolded.length > 25) ||
            ("carbohydrate" in combinedFolded || "glucides" in combinedFolded)

        if (!hasMacrosOrIngredients) {
            return ParsedLabelResult(false, buildEmptyFallbackItem(userHint))
        }

        val candidates = cleanedPhotos.map { analyzePhoto(it) }
            .sortedByDescending { it.score }

        val nutritionCandidates = candidates.filter { it.hasNutritionHeader || it.score >= 3 }
            .ifEmpty { candidates }

        // Prefer fields from the highest-scoring Nutrition Facts photo (e.g. close-up over wide back photo)
        val isPer100gLabel = nutritionCandidates.firstOrNull()?.isExplicitPer100g == true ||
            (nutritionCandidates.none { it.serving != null } && nutritionCandidates.any { it.isExplicitPer100g })

        val servingInfo = nutritionCandidates.firstNotNullOfOrNull { it.serving }
        val servingGrams = servingInfo?.grams?.takeIf { it > 0.0 }

        val caloriesRaw = nutritionCandidates.firstNotNullOfOrNull { it.calories }
        val fatRaw = nutritionCandidates.firstNotNullOfOrNull { it.fat }
        val totalCarbsRaw = nutritionCandidates.firstNotNullOfOrNull { it.totalCarbs }
        val fiberRaw = nutritionCandidates.firstNotNullOfOrNull { it.fiber }
            ?: extractReverseCalloutGrams(combinedFolded, """fib(?:er|re)s?""")
        val addedSugarsRaw = nutritionCandidates.firstNotNullOfOrNull { it.addedSugars }
        val totalSugarsRaw = nutritionCandidates.firstNotNullOfOrNull { it.totalSugars }
            ?: extractReverseCalloutGrams(combinedFolded, """sugars?|sucres?""")
        val sugarAlcoholsRaw = nutritionCandidates.firstNotNullOfOrNull { it.sugarAlcohols }
        val proteinRaw = nutritionCandidates.firstNotNullOfOrNull { it.protein }

        val isNormalizedTo100g = isPer100gLabel || servingGrams != null
        val scaleTo100 = when {
            servingGrams != null && (!isPer100gLabel || abs(servingGrams - 100.0) > 0.01) -> {
                // If an explicit per-100g header exists on the primary table without a distinct serving, stay 1.0
                val primary = nutritionCandidates.firstOrNull()
                if (primary != null && primary.isExplicitPer100g && primary.serving == null) 1.0
                else 100.0 / servingGrams
            }
            isPer100gLabel -> 1.0
            else -> 1.0
        }
        val effectiveIsPer100g = isPer100gLabel && abs(scaleTo100 - 1.0) < 0.0001 &&
            (servingGrams == null || abs(servingGrams - 100.0) < 0.01)

        // Extract dedicated Ingredients slices so nutrition-table headers and marketing copy don't cause false positives
        val ingredientSlices = cleanedPhotos.flatMap { extractIngredientSlices(it) }
        val auditInput = if (ingredientSlices.isNotEmpty()) {
            ingredientSlices.joinToString("\n")
        } else {
            combinedFolded
        }
        val audit = auditIngredients(auditInput)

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

        val coreFields = listOf(
            "Total Carbs" to (totalCarbsRaw != null),
            "Dietary Fiber" to (fiberRaw != null),
            "Serving weight (g)" to (effectiveIsPer100g || servingGrams != null),
            "Calories" to (caloriesRaw != null),
            "Fat" to (fatRaw != null),
            "Protein" to (proteinRaw != null),
            "Total Sugars" to (totalSugarsRaw != null)
        )
        val missingNotes = coreFields.filterNot { it.second }.map { it.first }
        val readCoreCount = coreFields.count { it.second }
        val readLabels = buildList {
            if (servingGrams != null) add("Serving ${servingGrams.formatOneDecimal()}g")
            else if (effectiveIsPer100g) add("Per 100g")
            if (caloriesRaw != null) add("Calories ${caloriesRaw.formatOneDecimal()}")
            if (fatRaw != null) add("Fat ${fatRaw.formatOneDecimal()}g")
            if (totalCarbsRaw != null) add("Carbs ${totalCarbsRaw.formatOneDecimal()}g")
            if (fiberRaw != null) add("Fiber ${fiberRaw.formatOneDecimal()}g")
            if (totalSugarsRaw != null) add("Sugars ${totalSugarsRaw.formatOneDecimal()}g")
            if (sugarAlcoholsRaw != null) add("Sugar Alc ${sugarAlcoholsRaw.formatOneDecimal()}g")
            if (proteinRaw != null) add("Protein ${proteinRaw.formatOneDecimal()}g")
        }

        val reviewNote = if (missingNotes.isNotEmpty()) {
            buildString {
                append("On-device OCR could not confidently read: ${missingNotes.joinToString(", ")}. ")
                if (!isNormalizedTo100g) {
                    append("Values are currently unscaled from the label. ")
                }
                if (readLabels.isNotEmpty()) {
                    append("Read: ${readLabels.joinToString(", ")}. ")
                }
                append("Tap Adjust to complete missing fields or verify against the package.")
            }
        } else {
            null
        }

        val confidenceSummary = if (missingNotes.isEmpty()) {
            val extra = if (sugarAlcoholsRaw != null) " + sugar alcohols" else ""
            "High confidence · $readCoreCount/${coreFields.size} label fields$extra"
        } else {
            "Partial read · $readCoreCount/${coreFields.size} label fields"
        }

        val presets = buildPortionPresets(
            servingGrams = if (effectiveIsPer100g) null else servingGrams,
            servingMeasureLabel = if (effectiveIsPer100g) null else servingInfo?.measureLabel,
            cupsEquivalent = if (effectiveIsPer100g) null else servingInfo?.cupsEquivalent,
            isPer100gLabel = effectiveIsPer100g,
            isUnscaled = !isNormalizedTo100g
        )

        val rawVerdict = computeKetoVerdict(netCarbs100, audit.redFlags)
        val hasMissingCoreFields = missingNotes.isNotEmpty() || !isNormalizedTo100g || totalCarbsRaw == null
        val verdict = if (hasMissingCoreFields && rawVerdict == KetoVerdict.KETO_FRIENDLY) {
            KetoVerdict.MODERATE
        } else {
            rawVerdict
        }

        val itemName = userHint?.trim()?.takeIf { it.isNotEmpty() }
            ?: guessProductNameFromPhotos(candidates)
            ?: "Scanned Packaged Item"

        val verdictReason = buildString {
            if (totalCarbsRaw == null) {
                append("Incomplete read — Total Carbs could not be read (not treated as 0g). Tap Adjust to enter missing fields before relying on a keto verdict.")
            } else {
                append("Parsed on-device from label")
                if (!isNormalizedTo100g) {
                    append(" (unscaled — serving weight missing; tap Adjust to enter it)")
                    append(": ${netCarbs100.formatOneDecimal()}g net carbs (raw label).")
                } else if (servingGrams != null && !effectiveIsPer100g) {
                    val measurePrefix = servingInfo.measureLabel?.let { "$it, " } ?: ""
                    append(" ($measurePrefix${servingGrams.formatOneDecimal()}g serving normalized to 100g)")
                    append(": ${netCarbs100.formatOneDecimal()}g net carbs per 100g.")
                } else {
                    append(" (per 100g)")
                    append(": ${netCarbs100.formatOneDecimal()}g net carbs per 100g.")
                }
                if (hasMissingCoreFields && rawVerdict == KetoVerdict.KETO_FRIENDLY) {
                    append(" Held for review until missing fields (${missingNotes.joinToString(", ")}) are confirmed.")
                }
            }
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
                ocrNeedsReviewNote = reviewNote,
                servingSizeGrams = if (effectiveIsPer100g) 100.0 else servingGrams,
                servingSizeLabel = if (effectiveIsPer100g) "100g" else servingInfo?.measureLabel,
                isNormalizedTo100g = isNormalizedTo100g,
                ocrConfidenceSummary = confidenceSummary,
                missingCoreFields = missingNotes
            )
        )

        return ParsedLabelResult(isNutritionOrIngredientText = true, foodItem = item)
    }

    fun buildPortionPresets(
        servingGrams: Double?,
        servingMeasureLabel: String? = null,
        cupsEquivalent: Double? = null,
        isPer100gLabel: Boolean = false,
        isUnscaled: Boolean = false
    ): List<PortionPreset> {
        val result = mutableListOf<PortionPreset>()

        fun addIfDistinct(label: String, grams: Double) {
            if (grams <= 0.0) return
            if (result.none { it.label.equals(label, ignoreCase = true) || abs(it.grams - grams) < 0.5 }) {
                result.add(PortionPreset(label, grams))
            }
        }

        if (servingGrams != null && servingGrams > 0.0) {
            val cleanMeasure = servingMeasureLabel?.trim()?.takeIf { it.isNotEmpty() }
            val servingTitle = if (cleanMeasure != null) "1 serving · $cleanMeasure" else "1 serving"
            result.add(PortionPreset(servingTitle, servingGrams))

            val effectiveCups = cupsEquivalent ?: cleanMeasure?.let { parseCupsEquivalent(foldForMatching(it)) }
            if (effectiveCups != null && effectiveCups > 0.0) {
                val gramsPerCup = servingGrams / effectiveCups
                addIfDistinct("1/4 cup", gramsPerCup * 0.25)
                addIfDistinct("1/2 cup", gramsPerCup * 0.5)
                addIfDistinct("1 cup", gramsPerCup)
            } else {
                if (servingGrams >= 16.0) {
                    addIfDistinct("1/2 serving", servingGrams * 0.5)
                }
                addIfDistinct("1/4 cup", 30.0)
                addIfDistinct("1/2 cup", 60.0)
                addIfDistinct("1 cup", 120.0)
            }

            addIfDistinct("30g", 30.0)
            if (result.none { abs(it.grams - 100.0) < 0.5 }) {
                result.add(PortionPreset("100g", 100.0))
            }
        } else if (isPer100gLabel || isUnscaled) {
            result.add(PortionPreset("100g", 100.0))
            addIfDistinct("1/4 cup", 30.0)
            addIfDistinct("1/2 cup", 60.0)
            addIfDistinct("1 cup", 120.0)
            addIfDistinct("1 tbsp", 15.0)
        } else {
            addIfDistinct("1/4 cup", 30.0)
            addIfDistinct("1/2 cup", 60.0)
            addIfDistinct("1 cup", 120.0)
            addIfDistinct("1 tbsp", 15.0)
            addIfDistinct("100g", 100.0)
        }

        return result
    }

    fun auditIngredients(rawOrLowerText: String): IngredientsAudit {
        val folded = foldForMatching(rawOrLowerText)
        val sweeteners = mutableListOf<SweetenerFinding>()
        val redFlags = mutableListOf<RedFlagFinding>()

        val zeroGiMap = listOf(
            "erythritol" to "Zero glycemic impact — 100% subtracted from net carbs.",
            "allulose" to "Rare sugar with zero glycemic impact — 100% subtracted.",
            "monk fruit" to "Zero-carb natural sweetener.",
            "luo han guo" to "Monk fruit extract — zero glycemic impact.",
            "fruit de moine" to "Monk fruit — zero-carb natural sweetener.",
            "stevia" to "Zero-carb plant sweetener."
        )
        zeroGiMap.forEach { (term, note) ->
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(folded)) {
                val displayName = when (term) {
                    "fruit de moine" -> "Monk fruit"
                    else -> term.replaceFirstChar { it.uppercase() }
                }
                if (sweeteners.none { it.name.equals(displayName, ignoreCase = true) }) {
                    sweeteners.add(
                        SweetenerFinding(
                            name = displayName,
                            category = SweetenerCategory.ZERO_GI,
                            note = note
                        )
                    )
                }
            }
        }

        val partialGiMap = listOf(
            "maltitol" to "High glycemic impact for a sugar alcohol (~50% counted as net carbs).",
            "sorbitol" to "Partial glycemic impact (~50% counted as net carbs).",
            "xylitol" to "Partial glycemic impact (~50% counted as net carbs).",
            "isomalt" to "Partial glycemic impact (~50% counted as net carbs)."
        )
        partialGiMap.forEach { (term, note) ->
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(folded)) {
                val displayName = term.replaceFirstChar { it.uppercase() }
                if (sweeteners.none { it.name.equals(displayName, ignoreCase = true) }) {
                    sweeteners.add(
                        SweetenerFinding(
                            name = displayName,
                            category = SweetenerCategory.PARTIAL_GI,
                            note = note
                        )
                    )
                }
            }
        }

        // Remove inulin (blue agave) / agave inulin mentions before checking agave sweetener red flags,
        // because inulin is a prebiotic dietary fiber rather than agave nectar/syrup.
        val withoutAgaveInulin = folded
            .replace(Regex("""\binuline?\*?\s*\([^)]*\bagave\b[^)]*\)"""), "inulin")
            .replace(Regex("""\b(?:blue\s+)?agave\*?\s+inuline?\b"""), "inulin")
            .replace(Regex("""\binuline?\*?\s+d['’]agave\b"""), "inulin")

        val redFlagRules = listOf(
            Triple("cane sugar", "Cane Sugar", "Refined added sugar."),
            Triple("sucre de canne", "Cane Sugar", "Refined added sugar."),
            Triple("brown sugar", "Brown Sugar", "Refined added sugar."),
            Triple("coconut sugar", "Coconut Sugar", "Added sugar that raises blood glucose."),
            Triple("high fructose corn syrup", "High Fructose Corn Syrup", "High-GI liquid sugar."),
            Triple("corn syrup", "Corn Syrup", "High-GI sugar syrup."),
            Triple("sirop de mais", "Corn Syrup", "High-GI sugar syrup."),
            Triple("tapioca syrup", "Tapioca Syrup", "High-carb liquid sugar syrup from cassava root."),
            Triple("sirop de tapioca", "Tapioca Syrup", "High-carb liquid sugar syrup from cassava root."),
            Triple("brown rice syrup", "Brown Rice Syrup", "High-GI grain sugar syrup."),
            Triple("rice syrup", "Rice Syrup", "High-GI grain sugar syrup."),
            Triple("glucose-fructose", "Glucose-Fructose", "High-GI liquid sugar sweetener."),
            Triple("glucose syrup", "Glucose Syrup", "High-GI sugar syrup."),
            Triple("maple syrup", "Maple Syrup", "Concentrated natural sugar."),
            Triple("sirop d'erable", "Maple Syrup", "Concentrated natural sugar."),
            Triple("date syrup", "Date Syrup", "Concentrated fruit sugar."),
            Triple("maltodextrin", "Maltodextrin", "Hidden high-GI starch filler that spikes blood glucose."),
            Triple("dextrose", "Dextrose", "Pure glucose filler — raises blood sugar rapidly."),
            Triple("modified corn starch", "Modified Corn Starch", "Hidden refined starch thickener."),
            Triple("modified food starch", "Modified Food Starch", "Hidden refined starch thickener."),
            Triple("corn starch", "Corn Starch", "Concentrated grain starch."),
            Triple("amidon de mais", "Corn Starch", "Concentrated grain starch."),
            Triple("wheat flour", "Wheat Flour", "Refined grain starch."),
            Triple("farine de ble", "Wheat Flour", "Refined grain starch."),
            Triple("enriched flour", "Enriched Flour", "Refined grain starch."),
            Triple("rice flour", "Rice Flour", "High-carb grain flour."),
            Triple("tapioca starch", "Tapioca Starch", "High-GI root starch."),
            Triple("potato starch", "Potato Starch", "High-GI root starch."),
            Triple("honey", "Honey", "Concentrated natural sugar."),
            Triple("miel", "Honey", "Concentrated natural sugar."),
            Triple("molasses", "Molasses", "Concentrated natural sugar."),
            Triple("agave nectar", "Agave Nectar", "Concentrated fructose sugar."),
            Triple("agave syrup", "Agave Syrup", "Concentrated fructose sugar."),
            Triple("sirop d'agave", "Agave Syrup", "Concentrated fructose sugar."),
            Triple("agave", "Agave", "Concentrated fructose sugar.")
        )
        redFlagRules.forEach { (term, displayName, note) ->
            val target = if ("agave" in term) withoutAgaveInulin else folded
            if (Regex("""\b${Regex.escape(term)}\b""").containsMatchIn(target)) {
                val alreadyHasSpecificAgave = displayName == "Agave" &&
                    redFlags.any { it.ingredient.startsWith("Agave ") }
                val alreadyHas = redFlags.any { it.ingredient.equals(displayName, ignoreCase = true) }
                if (!alreadyHas && !alreadyHasSpecificAgave) {
                    redFlags.add(RedFlagFinding(ingredient = displayName, note = note))
                }
            }
        }

        // Check standalone "sugar" / "sugars (" (Canadian grouping) only if no specific sugar/syrup was already flagged
        val hasSugarOrSyrupFlag = redFlags.any {
            val ing = it.ingredient.lowercase(Locale.US)
            "sugar" in ing || "syrup" in ing || "fructose" in ing || "glucose" in ing || "dextrose" in ing || "honey" in ing
        }
        if (!hasSugarOrSyrupFlag) {
            val cleaned = folded
                .replace(Regex("""\b(?:total|added|no|zero)\s+sugars?\b"""), "")
                .replace(Regex("""\bsugars?\s*(?:alcohols?|free)\b"""), "")
                .replace("sugar-free", "")
                .replace(Regex("""\bsugars?\s*[/|]\s*sucres?\b"""), "")
                .replace(Regex("""\bsucres?\s*[/|]\s*sugars?\b"""), "")
                .replace(Regex("""\bblood\s+sugar\b"""), "")
            val hasStandaloneSugar = Regex("""\bsugar\b""").containsMatchIn(cleaned) ||
                Regex("""\bsugars\*?\s*\(""").containsMatchIn(cleaned) ||
                Regex("""\bsucres\*?\s*\(""").containsMatchIn(cleaned)
            if (hasStandaloneSugar) {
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

    private fun analyzePhoto(rawNormalized: String): PhotoCandidate {
        val folded = foldForMatching(rawNormalized)
        val hasHeader = "nutrition facts" in folded || "valeur nutritive" in folded || "valeurs nutritives" in folded
        val panelText = extractNutritionPanelSlice(folded)
        val panelLines = panelText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val isExplicitPer100g = Regex("""\b(?:per|pour)\s*100(?:\.0+)?\s*g\b""").containsMatchIn(panelText)
        val serving = extractServingInfo(panelText, panelLines)

        val calories = extractCalories(panelLines)
        val fat = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf(
                """total\s+fat""",
                """matieres?\s+grasses?""",
                """lipides?""",
                """(?<!sat\s)(?<!sat\.\s)(?<!saturated\s)(?<!trans\s)(?<!mono\s)(?<!poly\s)(?<!low\s)(?<!no\s)(?<!non\s)(?<!zero\s)(?<!free\s)(?<!from\s)fat"""
            ),
            excludedLineTerms = listOf(
                "saturated", "satures", "sat fat", "sat. fat", "gras sat",
                "trans", "cholesterol", "calories from fat", "monounsaturated", "polyunsaturated"
            ),
            allowIfContains = "total fat"
        )
        val saturatedFat = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf("""saturated(?:\s+fat)?""", """satures?""")
        )
        val transFat = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf("""trans(?:\s+fat)?""")
        )
        val totalCarbs = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf(
                """total\s+carbohydrates?""",
                """total\s+carbs?""",
                """carbohydrates?""",
                """glucides?""",
                """carbs?"""
            ),
            excludedLineTerms = listOf("net carb", "glucides nets")
        )
        val fiber = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf(
                """dietary\s+fib(?:er|re)s?""",
                """fib(?:er|re)s?\s+alimentaires?""",
                """soluble\s+fib(?:er|re)s?""",
                """insoluble\s+fib(?:er|re)s?""",
                """fib(?:er|re)s?"""
            ),
            excludedLineTerms = listOf("source of fib", "source tres", "source elevee", "high source", "sans fib")
        )
        val addedSugars = extractAddedSugars(panelLines)
        val totalSugars = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf(
                """total\s+sugars?""",
                """sugars?(?!\s*alcohols?)(?!\s*free)""",
                """sucres?(?!\s*ajoutes?)"""
            ),
            excludedLineTerms = listOf(
                "sugar alcohol", "polyalcool", "polyol", "alcool de sucre",
                "added sugar", "sucres ajoutes", "sucre ajoute", "includes", "incl.", "sugar free", "no sugar"
            )
        )
        val sugarAlcohols = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf(
                """sugar\s+alcohols?""",
                """polyalcools?""",
                """polyols?""",
                """alcools?\s+de\s+sucre"""
            )
        )
        val protein = extractNutrientGrams(
            lines = panelLines,
            labelPatterns = listOf("""proteins?""", """proteines?""")
        )

        var score = 0
        if (hasHeader) score += 10
        val countFields = listOf(
            serving?.grams, calories, fat, totalCarbs, fiber, totalSugars, sugarAlcohols, protein
        ).count { it != null }
        score += countFields * 3

        if (totalCarbs != null && fiber != null && fiber <= totalCarbs + 0.5) score += 2
        if (totalCarbs != null && totalSugars != null && totalSugars <= totalCarbs + 0.5) score += 2
        if (totalCarbs != null && fiber != null && totalSugars != null &&
            (fiber + totalSugars + (sugarAlcohols ?: 0.0)) <= totalCarbs + 1.5
        ) {
            score += 3
        }
        if (calories != null && fat != null && totalCarbs != null && protein != null) {
            val minAtwater = fat * 9.0 + protein * 4.0 + (totalCarbs - (fiber ?: 0.0) - (sugarAlcohols ?: 0.0)).coerceAtLeast(0.0) * 4.0
            val maxAtwater = fat * 9.0 + protein * 4.0 + totalCarbs * 4.0
            if (calories in (minAtwater * 0.65 - 25.0)..(maxAtwater * 1.25 + 25.0)) {
                score += 3
            }
        }
        // Prefer close-up Nutrition Facts photos where the panel dominates the OCR text
        if (hasHeader && panelText.length.toDouble() / folded.length.coerceAtLeast(1) >= 0.35) {
            score += 2
        }

        return PhotoCandidate(
            rawNormalized = rawNormalized,
            folded = folded,
            panelText = panelText,
            hasNutritionHeader = hasHeader,
            isExplicitPer100g = isExplicitPer100g,
            serving = serving,
            calories = calories,
            fat = fat,
            saturatedFat = saturatedFat,
            transFat = transFat,
            totalCarbs = totalCarbs,
            fiber = fiber,
            totalSugars = totalSugars,
            addedSugars = addedSugars,
            sugarAlcohols = sugarAlcohols,
            protein = protein,
            score = score
        )
    }

    private fun extractNutritionPanelSlice(folded: String): String {
        val headerMatch = Regex("""\b(?:nutrition\s+facts|valeurs?\s+nutritives?)\b""").find(folded)
            ?: return folded
        val start = headerMatch.range.first
        val tail = folded.substring(start)
        val endMatch = Regex(
            """(?m)^\s*(?:ingredients?\s*:|contains\s*:|contient\s*:|may\s+contain\s*:|peut\s+contenir\s*:|\*\s*5\s*%\s*(?:or\s+less|ou\s+moins))"""
        ).find(tail, startIndex = headerMatch.value.length.coerceAtMost(tail.length))
        val end = endMatch?.range?.first ?: tail.length
        return tail.substring(0, end)
    }

    private fun extractIngredientSlices(rawNormalized: String): List<String> {
        val folded = foldForMatching(rawNormalized)
        val startRegex = Regex("""(?m)(?:\b(?:in)?gredients?(?:\s*[/|]\s*(?:in)?gredients?)?\s*(?::|(?=\())|^\s*dients?\s*:)""")
        val stopRegex = Regex(
            """(?m)^\s*(?:contains\s*:|contient\s*:|may\s+contain\s*:|peut\s+contenir\s*:|nutrition\s+facts|valeurs?\s+nutritives?|made\s+in\s+|fabrique\s+au|store\s+in\s+|conserver\s+dans|distributed\s+by|imported\s+by)"""
        )
        val slices = mutableListOf<String>()
        for (match in startRegex.findAll(folded)) {
            val contentStart = match.range.last + 1
            val stop = stopRegex.find(folded, startIndex = contentStart.coerceAtMost(folded.length))
            val contentEnd = stop?.range?.first ?: (contentStart + 900).coerceAtMost(folded.length)
            val slice = folded.substring(contentStart, contentEnd).trim()
            if (slice.length >= 6) {
                slices.add(slice)
            }
        }
        return slices
    }

    private fun extractServingInfo(panelText: String, panelLines: List<String>): ServingInfo? {
        // Prioritize lines near the top of the panel (before calories) to avoid picking up unrelated gram weights
        val caloriesIdx = panelLines.indexOfFirst { Regex("""\bcalories?\b""").containsMatchIn(it) }
        val searchLines = if (caloriesIdx > 0) {
            panelLines.take(caloriesIdx) + panelLines.drop(caloriesIdx)
        } else {
            panelLines
        }

        // Pattern 1: "Per 1 cup (55 g)", "pour 1 tasse (55 g)", "Serving size 1/4 cup (30g)", "Portion : 1 tasse (55 g)"
        val measureWithParens = Regex(
            """\b(?:serving\s*size|portion|per|pour)\b(?:\s*[/|]\s*(?:serving\s*size|portion|per|pour))?\s*[:\-]?\s*([^\n(]{0,36}?)\(\s*(\d+(?:\.\d+)?)\s*(g|ml)\s*\)?"""
        )
        // Pattern 2: "Serving size: 55 g", "Portion 55 g", "Per 55 g", "Pour 55 g" (without parens)
        val directWeight = Regex(
            """\b(?:serving\s*size|portion|per|pour)\b(?:\s*[/|]\s*(?:serving\s*size|portion|per|pour))?\s*[:\-]?\s*(\d+(?:\.\d+)?)\s*(g|ml)\b"""
        )
        // Pattern 3: Standalone parenthesized weight right after a serving header line (multi-line ML Kit split)
        val headerOnly = Regex("""\b(?:serving\s*size|portion|per|pour)\b(?:\s*[/|]\s*(?:serving\s*size|portion|per|pour))?\s*[:\-]?\s*([^\n(]{0,32})$""")
        val nextLineParens = Regex("""^\s*([^\n(]{0,28}?)\(\s*(\d+(?:\.\d+)?)\s*(g|ml)\s*\)?""")
        val nextLineDirect = Regex("""^\s*(\d+(?:\.\d+)?)\s*(g|ml)\b""")

        // Pass A: Prefer parenthesized non-100g serving lines (and prefer English "cup" over French "tasse" if both exist)
        val matches = mutableListOf<Pair<Int, ServingInfo>>()
        for ((idx, line) in searchLines.withIndex()) {
            val m = measureWithParens.find(line)
            if (m != null) {
                val grams = m.groupValues[2].toDoubleOrNull()
                if (grams != null && grams in 1.0..1000.0) {
                    val rawMeasure = cleanServingMeasure(m.groupValues[1])
                    val isEnglish = "per " in line || "serving" in line || "cup" in (rawMeasure ?: "")
                    val isBeforeCalories = caloriesIdx < 0 || idx < caloriesIdx
                    val info = ServingInfo(
                        grams = grams,
                        measureLabel = normalizeMeasureLabel(rawMeasure),
                        cupsEquivalent = parseCupsEquivalent(rawMeasure)
                    )
                    val priority = (if (isBeforeCalories) 20 else 0) +
                        (if (isEnglish) 10 else 0) +
                        (if (rawMeasure != null) 5 else 0) +
                        (if (abs(grams - 100.0) > 0.01) 4 else 0)
                    matches.add(priority to info)
                }
            }
        }
        if (matches.isNotEmpty()) {
            return matches.maxByOrNull { it.first }?.second
        }

        // Pass B: Multi-line serving ("Serving size\n1 cup (55 g)" or "Per 1 cup\n(55 g)")
        for (i in 0 until searchLines.size - 1) {
            val line = searchLines[i]
            val headerMatch = headerOnly.find(line) ?: continue
            val next = searchLines[i + 1]
            // Avoid matching "per serving / par portion" followed by unrelated "600 g" package weight
            val isFrontCallout = "per serving" in line || "par portion" in line
            val np = nextLineParens.find(next)
            if (np != null && !isFrontCallout) {
                val grams = np.groupValues[2].toDoubleOrNull()
                if (grams != null && grams in 1.0..1000.0) {
                    val combinedMeasure = cleanServingMeasure("${headerMatch.groupValues[1]} ${np.groupValues[1]}")
                    return ServingInfo(
                        grams = grams,
                        measureLabel = normalizeMeasureLabel(combinedMeasure),
                        cupsEquivalent = parseCupsEquivalent(combinedMeasure)
                    )
                }
            }
            val nd = nextLineDirect.find(next)
            if (nd != null && !isFrontCallout) {
                val grams = nd.groupValues[1].toDoubleOrNull()
                if (grams != null && grams in 1.0..400.0 && abs(grams - 100.0) > 0.01) {
                    val rawMeasure = cleanServingMeasure(headerMatch.groupValues[1])
                    return ServingInfo(
                        grams = grams,
                        measureLabel = normalizeMeasureLabel(rawMeasure),
                        cupsEquivalent = parseCupsEquivalent(rawMeasure)
                    )
                }
            }
        }

        // Pass C: Direct weight on same line ("Per 55 g", "Portion 30 g")
        for (line in searchLines) {
            if ("per serving" in line || "par portion" in line) continue
            val dm = directWeight.find(line) ?: continue
            val grams = dm.groupValues[1].toDoubleOrNull() ?: continue
            if (grams in 1.0..1000.0 && abs(grams - 100.0) > 0.01) {
                return ServingInfo(grams = grams)
            }
        }

        // Pass D: Loose parenthesized measure right after "nutrition facts" / "valeur nutritive" if "per"/"pour" was clipped
        val looseHeaderLines = if (caloriesIdx > 0) panelLines.take(caloriesIdx) else panelLines.take(3)
        val looseParens = Regex("""^(\d+(?:\s+\d+/\d+|/\d+|\.\d+)?\s*(?:cups?|tasses?|tbsp\.?|tablespoons?|tsp\.?|teaspoons?|scoops?|bars?|slices?|tranches?|pieces?|biscuits?|crackers?))\s*\(\s*(\d+(?:\.\d+)?)\s*(g|ml)\s*\)?""")
        for (line in looseHeaderLines) {
            val lm = looseParens.find(line) ?: continue
            val grams = lm.groupValues[2].toDoubleOrNull() ?: continue
            if (grams in 1.0..1000.0) {
                val rawMeasure = cleanServingMeasure(lm.groupValues[1])
                return ServingInfo(
                    grams = grams,
                    measureLabel = normalizeMeasureLabel(rawMeasure),
                    cupsEquivalent = parseCupsEquivalent(rawMeasure)
                )
            }
        }

        return null
    }

    private fun cleanServingMeasure(raw: String): String? {
        // Keep the first half if bilingual slash-separated (e.g. "1/2 cup / 1/2 tasse"),
        // without splitting numeric fractions like "1/2" or "1/4".
        val firstHalf = raw.split(Regex("""\s+/\s+|\s*\|\s*|(?<!\d)/(?!\d)"""), limit = 2).first()
            .replace(Regex("""^\s*[:\-]\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (firstHalf.isEmpty() || firstHalf.length > 26) return null
        if (!firstHalf.any { it.isDigit() } && !firstHalf.any { it.isLetter() }) return null
        if (firstHalf.equals("serving", ignoreCase = true) || firstHalf.equals("portion", ignoreCase = true)) return null
        return firstHalf
    }

    private fun normalizeMeasureLabel(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw
            .replace(Regex("""\btasses\b"""), "cups")
            .replace(Regex("""\btasse\b"""), "cup")
            .replace(Regex("""\bc\.\s*a\s*soupe\b"""), "tbsp")
            .replace(Regex("""\bc\.\s*a\s*the\b"""), "tsp")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun parseCupsEquivalent(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""^(\d+(?:\.\d+)?|\d+\s*/\s*\d+|\d+\s+\d+\s*/\s*\d+)\s*(?:cups?|tasses?)\b""").find(raw)
            ?: return null
        val qty = match.groupValues[1].trim()
        return parseFractionOrDecimal(qty)
    }

    private fun parseFractionOrDecimal(qty: String): Double? {
        val mixed = Regex("""^(\d+)\s+(\d+)\s*/\s*(\d+)$""").find(qty)
        if (mixed != null) {
            val whole = mixed.groupValues[1].toDoubleOrNull() ?: return null
            val num = mixed.groupValues[2].toDoubleOrNull() ?: return null
            val den = mixed.groupValues[3].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
            return whole + (num / den)
        }
        val frac = Regex("""^(\d+)\s*/\s*(\d+)$""").find(qty)
        if (frac != null) {
            val num = frac.groupValues[1].toDoubleOrNull() ?: return null
            val den = frac.groupValues[2].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
            return num / den
        }
        return qty.toDoubleOrNull()
    }

    private fun extractCalories(lines: List<String>): Double? {
        // Reject percentages like "36 %" unless followed by "daily"/"valeur"/"dv" (when "Calories 330" merges with "% Daily Value *")
        val sameLine = Regex("""\bcalories?\b$BILINGUAL_ALT[^\n\d%]{0,12}(\d+(?:\.\d+)?)\b(?:\s*(?:kcal|cal)\b)?(?!\s*%(?!\s*(?:daily|valeur|dv\b)))""")
        val labelOnly = Regex("""\bcalories?\b$BILINGUAL_ALT\s*[:\-]?\s*(?:%(?:\s*(?:daily|valeur|dv\b).*)?)?$""")

        for (line in lines) {
            if ("from fat" in line || "des lipides" in line) continue
            val m = sameLine.find(line) ?: continue
            val num = m.groupValues[1].toDoubleOrNull()
            if (num != null && num in 0.0..2000.0) return num
        }
        for (i in 0 until lines.size - 1) {
            val line = lines[i]
            if ("from fat" in line || "des lipides" in line) continue
            if (!labelOnly.containsMatchIn(line)) continue
            for (offset in 1..2) {
                val next = lines.getOrNull(i + offset) ?: break
                val nm = pureCalorieLineRegex.find(next)
                if (nm != null) {
                    val num = nm.groupValues[1].toDoubleOrNull()
                    if (num != null && num in 0.0..2000.0) return num
                }
                if (!next.startsWith("%") && "daily value" !in next && "valeur quotidienne" !in next) break
            }
        }
        return null
    }

    private fun extractAddedSugars(lines: List<String>): Double? {
        val inline = Regex("""\b(?:includes?|incl\.?)\s*(\d+(?:\.\d+)?)\s*g?\s+added\s+sugars?\b""")
        for (line in lines) {
            val m = inline.find(line) ?: continue
            val num = m.groupValues[1].toDoubleOrNull()
            if (num != null && num in 0.0..200.0) return num
        }
        return extractNutrientGrams(
            lines = lines,
            labelPatterns = listOf("""added\s+sugars?""", """sucres?\s+ajoutes?""")
        )
    }

    private fun extractNutrientGrams(
        lines: List<String>,
        labelPatterns: List<String>,
        excludedLineTerms: List<String> = emptyList(),
        allowIfContains: String? = null
    ): Double? {
        fun isLineAllowed(line: String): Boolean {
            if (allowIfContains != null && allowIfContains in line) return true
            return excludedLineTerms.none { it in line }
        }

        // Pass 1: Same-line match (supports bilingual "Label / Étiquette 10 g" and compact "1g")
        for (pattern in labelPatterns) {
            val regex = Regex("""\b(?:$pattern)\b$BILINGUAL_ALT\s*[:\-]?\s*(\d+(?:\.\d+)?)\s*g\b""")
            for (line in lines) {
                if (!isLineAllowed(line)) continue
                val m = regex.find(line) ?: continue
                val num = m.groupValues[1].toDoubleOrNull()
                if (num != null && num in 0.0..500.0) return num
            }
        }

        // Pass 2: Multi-line split ("Fibre / Fibres\n10 g" or "Fibre / Fibres\n10 g 36 %")
        for (pattern in labelPatterns) {
            val labelOnly = Regex("""\b(?:$pattern)\b$BILINGUAL_ALT\s*[:\-]?\s*(?:\d+(?:\.\d+)?\s*%\s*)?$""")
            for (i in 0 until lines.size - 1) {
                val line = lines[i]
                if (!isLineAllowed(line)) continue
                if (!labelOnly.containsMatchIn(line)) continue
                val next = lines[i + 1]
                val nm = pureGramLineRegex.find(next) ?: continue
                val num = nm.groupValues[1].toDoubleOrNull()
                if (num != null && num in 0.0..500.0) return num
            }
        }

        return null
    }

    private fun extractReverseCalloutGrams(folded: String, labelPattern: String): Double? {
        // Fallback for front-of-pack callouts such as "10g\nFIBRE / FIBRES" when the panel missed that field
        val match = Regex("""\b(\d+(?:\.\d+)?)\s*g\s+(?:$labelPattern)\b""").find(folded)
        val num = match?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        return num?.takeIf { it in 0.0..100.0 }
    }

    private fun guessProductNameFromPhotos(candidates: List<PhotoCandidate>): String? {
        // Prefer front-of-pack photos (neither Nutrition Facts nor Ingredients-only) first, then panel header text
        val nonPanelPhotos = candidates.filterNot { it.hasNutritionHeader }
        val frontPhotos = nonPanelPhotos.filterNot { Regex("""(?m)^\s*ingredients?\s*:""").containsMatchIn(it.folded) }
        val ingredientPhotos = nonPanelPhotos.filter { Regex("""(?m)^\s*ingredients?\s*:""").containsMatchIn(it.folded) }
        val ordered = frontPhotos + ingredientPhotos + candidates.filter { it.hasNutritionHeader }

        for (candidate in ordered) {
            val headerSlice = if (candidate.hasNutritionHeader) {
                val idx = Regex("""\b(?:nutrition\s+facts|valeurs?\s+nutritives?)\b""")
                    .find(candidate.folded)?.range?.first
                if (idx != null && idx > 0) candidate.rawNormalized.take(idx.coerceAtMost(candidate.rawNormalized.length))
                else continue
            } else {
                candidate.rawNormalized
            }

            val picked = mutableListOf<String>()
            for (rawLine in headerSlice.lines()) {
                val trimmed = rawLine.trim()
                if (trimmed.length !in 3..42) continue
                val foldedLine = foldForMatching(trimmed)
                if (isBoilerplateLine(foldedLine)) {
                    if (picked.size >= 2) break
                    continue
                }
                val cleaned = normalizeProductLineCasing(trimmed)
                if (picked.none { it.equals(cleaned, ignoreCase = true) || cleaned.lowercase(Locale.US) in it.lowercase(Locale.US) }) {
                    picked.add(cleaned)
                }
                if (picked.size >= 4 || picked.joinToString(" ").length >= 24) break
            }
            if (picked.isNotEmpty()) {
                val joined = picked.joinToString(" ")
                return if (joined.length <= 48) joined else picked.first()
            }
        }
        return null
    }

    private fun isBoilerplateLine(foldedLine: String): Boolean {
        if (!foldedLine.any { it.isLetter() }) return true
        val letterCount = foldedLine.count { it.isLetter() }
        val digitCount = foldedLine.count { it.isDigit() }
        if (digitCount > letterCount) return true
        if (Regex("""^\d+(?:\.\d+)?\s*(?:g|mg|kg|ml|l|oz|%)\b""").containsMatchIn(foldedLine)) return true
        if ("@" in foldedLine || ".com" in foldedLine || ".shop" in foldedLine || "www." in foldedLine) return true
        if (foldedLine.startsWith("*") || foldedLine.startsWith("%")) return true
        if (foldedLine.endsWith("ologique") || foldedLine.endsWith("oganic")) return true

        val ignoredPhrases = listOf(
            "nutrition facts", "valeur nutritive", "valeurs nutritives", "ingredients",
            "serving size", "amount per serving", "calories", "daily value", "valeur quotidienne",
            "organic", "biologique", "per serving", "par portion", "high in", "eleve en",
            "sat fat", "gras sat", "health canada", "sante canada", "very high source",
            "source tres", "source elevee", "high source", "get to know more", "pour en savoir",
            "made in canada", "fabrique au canada", "from domestic", "d'ingredients canadiens",
            "non gmo", "projet sans ogm", "sans ogm", "verified", "verifie", "celiac", "coeliaque",
            "gluten-free", "gluten free", "sans gluten", "kosher", "certified", "certifie",
            "best before", "meilleur avant", "lot:", "itm.", "art.", "store in a cool",
            "conserver dans", "images enlarged", "to show detail", "contains:", "contient:",
            "may contain", "peut contenir", "no artificial", "sans aromes", "keto friendly",
            "compatible ceto", "canada organic", "fibre", "fiber", "fibres", "sugars", "sucres",
            "net wt", "poids net", "sans cereales", "keep refrigerated", "we want to hear",
            "nous voulons", "toll free", "sans frais", "trademark", "pro-cert", "almonds",
            "amandes", "pecans", "pacanes", "coconut", "noix de coco", "pumpkin seeds",
            "graines de citrouille", "sunflower seeds", "graines de tournesol", "hulled hemp",
            "graines de chanvre", "decortiquees", "garder refrigere", "prepared in canada",
            "prepare au canada", "st-eugene", "ontario", "excellent source", "source de fibres",
            "source of fibre", "teneur eleve", "cut strip", "couper pour ouvrir", "resealable",
            "recyclable", "ready to eat", "pret a manger", "keep frozen", "garder congele",
            "net weight", "grade/categorie", "m.f.", "proteine", "protein per serving",
            "imported for", "vitamin c", "vitamine c", "skim milk", "lait ecreme",
            "bacterial cultures", "cultures bacteriennes"
        )
        return ignoredPhrases.any { it in foldedLine }
    }

    private fun normalizeProductLineCasing(line: String): String {
        val letters = line.filter { it.isLetter() }
        val isAllCaps = letters.isNotEmpty() && letters.all { it.isUpperCase() }
        if (isAllCaps) {
            return line.split(Regex("""\s+""")).joinToString(" ") { word ->
                word.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
            }
        }
        // Fix stray internal OCR capital letters like "innofoOds" -> "Innofoods"
        return line.split(Regex("""\s+""")).joinToString(" ") { word ->
            val wordLetters = word.filter { it.isLetter() }
            if (wordLetters.length >= 4 && wordLetters.first().isLowerCase() && wordLetters.any { it.isUpperCase() }) {
                word.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
            } else if (wordLetters.isNotEmpty() && wordLetters.all { it.isLowerCase() }) {
                word.replaceFirstChar { it.uppercase(Locale.US) }
            } else {
                word
            }
        }
    }

    private fun normalizeWhitespace(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace('\u00A0', ' ')
            .replace('\u2007', ' ')
            .replace('\u202F', ' ')
            .replace('–', '-')
            .replace('—', '-')
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('⁄', '/')
            .replace('∕', '/')
            .lines()
            .joinToString("\n") { it.replace(Regex("""[ \t]+"""), " ").trim() }
            .trim()
    }

    internal fun foldForMatching(text: String): String {
        val normalized = normalizeWhitespace(text)
            .replace("½", "1/2")
            .replace("¼", "1/4")
            .replace("¾", "3/4")
            .replace("⅓", "1/3")
            .replace("⅔", "2/3")
            .lowercase(Locale.US)
        val noAccents = combiningMarksRegex.replace(Normalizer.normalize(normalized, Normalizer.Form.NFD), "")
        return noAccents
            .let { commaDecimalRegex.replace(it, "$1.$2") }
            .let { ocrZeroBeforeGRegex.replace(it, "0") }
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
