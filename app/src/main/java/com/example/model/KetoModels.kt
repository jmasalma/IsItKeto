package com.example.model

import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class SourceType {
    PACKAGED_LABEL,
    WHOLE_FOOD_ESTIMATE
}

enum class KetoVerdict {
    KETO_FRIENDLY,
    MODERATE,
    NOT_KETO
}

enum class SweetenerCategory {
    ZERO_GI,
    PARTIAL_GI,
    HIGH_GI_SUGAR
}

enum class AnalysisSource {
    ON_DEVICE_OCR,
    ON_DEVICE_VISION,
    GEMINI_AI,
    STARTER_CATALOG
}

data class Per100gMacros(
    val calories: Double,
    val totalCarbsG: Double,
    val dietaryFiberG: Double,
    val totalSugarsG: Double,
    val addedSugarsG: Double,
    val zeroImpactSugarAlcoholsG: Double,
    val partialImpactSugarAlcoholsG: Double,
    val netCarbsG: Double,
    val proteinG: Double,
    val fatG: Double
) {
    fun scale(grams: Double): ScaledMacros {
        val factor = max(0.0, grams) / 100.0
        val totalCarbs = totalCarbsG * factor
        val fiber = dietaryFiberG * factor
        val totalSugars = totalSugarsG * factor
        val addedSugars = addedSugarsG * factor
        val zeroAlcohols = zeroImpactSugarAlcoholsG * factor
        val partialAlcohols = partialImpactSugarAlcoholsG * factor
        val netCarbs = max(
            0.0,
            totalCarbs - fiber - zeroAlcohols - (0.5 * partialAlcohols)
        )
        return ScaledMacros(
            grams = max(0.0, grams),
            calories = calories * factor,
            totalCarbsG = totalCarbs,
            dietaryFiberG = fiber,
            totalSugarsG = totalSugars,
            addedSugarsG = addedSugars,
            zeroImpactSugarAlcoholsG = zeroAlcohols,
            partialImpactSugarAlcoholsG = partialAlcohols,
            netCarbsG = netCarbs,
            proteinG = proteinG * factor,
            fatG = fatG * factor
        )
    }

    companion object {
        fun computeNetCarbsPer100g(
            totalCarbsG: Double,
            dietaryFiberG: Double,
            zeroImpactSugarAlcoholsG: Double,
            partialImpactSugarAlcoholsG: Double
        ): Double = max(
            0.0,
            totalCarbsG - dietaryFiberG - zeroImpactSugarAlcoholsG - (0.5 * partialImpactSugarAlcoholsG)
        )
    }
}

data class ScaledMacros(
    val grams: Double,
    val calories: Double,
    val totalCarbsG: Double,
    val dietaryFiberG: Double,
    val totalSugarsG: Double,
    val addedSugarsG: Double,
    val zeroImpactSugarAlcoholsG: Double,
    val partialImpactSugarAlcoholsG: Double,
    val netCarbsG: Double,
    val proteinG: Double,
    val fatG: Double
) {
    val totalSugarAlcoholsG: Double
        get() = zeroImpactSugarAlcoholsG + partialImpactSugarAlcoholsG

    fun percentOfTarget(dailyTargetG: Int): Double {
        if (dailyTargetG <= 0) return if (netCarbsG > 0.0) 100.0 else 0.0
        return (netCarbsG / dailyTargetG.toDouble()) * 100.0
    }
}

data class PortionPreset(
    val label: String,
    val grams: Double
) {
    fun displayLabel(): String {
        val gramsText = "${grams.formatOneDecimal()}g"
        val normalized = label.trim()
        if (normalized.equals(gramsText, ignoreCase = true) ||
            normalized.equals("${grams.toInt()}g", ignoreCase = true) ||
            Regex("""\(\s*\d+(?:\.\d+)?\s*g\s*\)$""", RegexOption.IGNORE_CASE).containsMatchIn(normalized)
        ) {
            return normalized
        }
        return "$normalized ($gramsText)"
    }
}

data class SweetenerFinding(
    val name: String,
    val category: SweetenerCategory,
    val note: String
)

data class RedFlagFinding(
    val ingredient: String,
    val note: String
)

data class IngredientsAudit(
    val sweetenersDetected: List<SweetenerFinding> = emptyList(),
    val redFlags: List<RedFlagFinding> = emptyList(),
    val analysisSourceName: String? = null,
    val ocrNeedsReviewNote: String? = null,
    val servingSizeGrams: Double? = null,
    val servingSizeLabel: String? = null,
    val isNormalizedTo100g: Boolean = true,
    val ocrConfidenceSummary: String? = null,
    val missingCoreFields: List<String> = emptyList()
)

fun computeKetoVerdict(
    netCarbsPer100g: Double,
    redFlags: List<RedFlagFinding>
): KetoVerdict = when {
    redFlags.isNotEmpty() && netCarbsPer100g > 15.0 -> KetoVerdict.NOT_KETO
    netCarbsPer100g <= 6.0 && redFlags.isEmpty() -> KetoVerdict.KETO_FRIENDLY
    netCarbsPer100g <= 18.0 -> KetoVerdict.MODERATE
    else -> KetoVerdict.NOT_KETO
}

data class FoodItem(
    val id: String = UUID.randomUUID().toString(),
    val itemName: String,
    val sourceType: SourceType,
    val verdict: KetoVerdict,
    val verdictReason: String,
    val per100g: Per100gMacros,
    val portionPresets: List<PortionPreset>,
    val ingredientsAudit: IngredientsAudit = IngredientsAudit(),
    val isStarred: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isSampleResponse: Boolean = false
) {
    val analysisSource: AnalysisSource
        get() = runCatching {
            ingredientsAudit.analysisSourceName?.let { AnalysisSource.valueOf(it) }
        }.getOrNull() ?: if (isSampleResponse) AnalysisSource.STARTER_CATALOG else AnalysisSource.GEMINI_AI
}

data class BowlIngredient(
    val id: String = UUID.randomUUID().toString(),
    val foodItemId: String,
    val foodNameSnapshot: String,
    val per100gSnapshot: Per100gMacros,
    val portionPresetsSnapshot: List<PortionPreset>,
    val selectedLabel: String,
    val grams: Double
) {
    val scaledMacros: ScaledMacros
        get() = per100gSnapshot.scale(grams)
}

data class SavedBowl(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val ingredients: List<BowlIngredient>,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class IsItKetoBackup(
    val version: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val dailyNetCarbTargetG: Int = 20,
    val items: List<FoodItem> = emptyList(),
    val savedBowls: List<SavedBowl> = emptyList()
)

fun Double.formatOneDecimal(): String {
    if (!isFinite()) return "0"
    val rounded = (this * 10.0).roundToInt() / 10.0
    return if (rounded % 1.0 == 0.0) {
        rounded.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", rounded)
    }
}
