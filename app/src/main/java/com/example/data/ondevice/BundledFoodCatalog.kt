package com.example.data.ondevice

import android.content.Context
import com.example.model.AnalysisSource
import com.example.model.FoodItem
import com.example.model.IngredientsAudit
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SourceType
import org.json.JSONArray
import java.util.UUID

data class CatalogEntry(
    val id: String,
    val itemName: String,
    val aliases: List<String>,
    val verdict: KetoVerdict,
    val verdictReason: String,
    val per100g: Per100gMacros,
    val portionPresets: List<PortionPreset>
) {
    fun toFoodItem(source: AnalysisSource = AnalysisSource.ON_DEVICE_VISION, matchedReasonPrefix: String? = null): FoodItem {
        val reason = if (matchedReasonPrefix != null) {
            "$matchedReasonPrefix $verdictReason"
        } else {
            verdictReason
        }
        return FoodItem(
            id = UUID.randomUUID().toString(),
            itemName = itemName,
            sourceType = SourceType.WHOLE_FOOD_ESTIMATE,
            verdict = verdict,
            verdictReason = reason,
            per100g = per100g,
            portionPresets = portionPresets,
            ingredientsAudit = IngredientsAudit(
                analysisSourceName = source.name
            )
        )
    }
}

class BundledFoodCatalog(private val context: Context) {
    private val entries: List<CatalogEntry> by lazy { loadCatalogFromAssets() }

    fun allEntries(): List<CatalogEntry> = entries

    fun findMatches(
        detectedLabels: List<String>,
        userHint: String? = null,
        limit: Int = 6
    ): List<CatalogEntry> {
        val hintTokens = userHint.orEmpty()
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }

        val labelTokens = detectedLabels
            .flatMap { it.lowercase().split(Regex("[^a-z0-9]+")) }
            .filter { it.length >= 3 }

        val fullLabels = detectedLabels.map { it.lowercase() }

        val scored = entries.map { entry ->
            var score = 0
            val nameLower = entry.itemName.lowercase()

            // Strong priority for explicit user hint matches
            hintTokens.forEach { token ->
                if (nameLower.contains(token)) score += 30
                if (entry.aliases.any { it.contains(token) }) score += 20
            }

            // ML Kit image label matches
            fullLabels.forEach { lbl ->
                if (nameLower.contains(lbl)) score += 18
                entry.aliases.forEach { alias ->
                    if (alias == lbl) score += 15
                    else if (alias.contains(lbl) || lbl.contains(alias)) score += 8
                }
            }

            labelTokens.forEach { token ->
                if (nameLower.contains(token)) score += 6
                if (entry.aliases.any { it == token }) score += 5
            }

            entry to score
        }

        val positives = scored.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }

        return if (positives.isNotEmpty()) {
            positives.take(limit)
        } else {
            entries.take(limit)
        }
    }

    private fun loadCatalogFromAssets(): List<CatalogEntry> {
        val raw = runCatching {
            context.assets.open("whole_foods_keto.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()

        val arr = JSONArray(raw)
        val list = mutableListOf<CatalogEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val aliasesArr = obj.optJSONArray("aliases") ?: JSONArray()
            val aliases = (0 until aliasesArr.length()).map { aliasesArr.getString(it).lowercase() }
            val p100 = obj.getJSONObject("per_100g")
            val totalC = p100.optDouble("total_carbs_g", 0.0)
            val fiber = p100.optDouble("dietary_fiber_g", 0.0)
            val zeroA = p100.optDouble("zero_impact_sugar_alcohols_g", 0.0)
            val partialA = p100.optDouble("partial_impact_sugar_alcohols_g", 0.0)
            val per100g = Per100gMacros(
                calories = p100.optDouble("calories", 0.0),
                totalCarbsG = totalC,
                dietaryFiberG = fiber,
                totalSugarsG = p100.optDouble("total_sugars_g", 0.0),
                addedSugarsG = p100.optDouble("added_sugars_g", 0.0),
                zeroImpactSugarAlcoholsG = zeroA,
                partialImpactSugarAlcoholsG = partialA,
                netCarbsG = Per100gMacros.computeNetCarbsPer100g(totalC, fiber, zeroA, partialA),
                proteinG = p100.optDouble("protein_g", 0.0),
                fatG = p100.optDouble("fat_g", 0.0)
            )
            val presetsArr = obj.optJSONArray("portion_presets") ?: JSONArray()
            val presets = (0 until presetsArr.length()).map { j ->
                val p = presetsArr.getJSONObject(j)
                PortionPreset(label = p.getString("label"), grams = p.getDouble("grams"))
            }
            val verdict = when (obj.optString("verdict")) {
                "keto_friendly" -> KetoVerdict.KETO_FRIENDLY
                "not_keto" -> KetoVerdict.NOT_KETO
                else -> KetoVerdict.MODERATE
            }
            list.add(
                CatalogEntry(
                    id = obj.getString("id"),
                    itemName = obj.getString("item_name"),
                    aliases = aliases,
                    verdict = verdict,
                    verdictReason = obj.getString("verdict_reason"),
                    per100g = per100g,
                    portionPresets = presets
                )
            )
        }
        return list
    }
}
