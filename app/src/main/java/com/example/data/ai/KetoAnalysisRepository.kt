package com.example.data.ai

import android.util.Base64
import android.util.Log
import com.example.data.ondevice.AnalysisOutcome
import com.example.data.ondevice.OnDeviceVisionService
import com.example.data.preferences.ApiKeyStatus
import com.example.data.preferences.GeminiModelOptions
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.ScanEngineMode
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class MissingApiKeyException : Exception(
    "No Gemini API key configured. Open Settings to paste your free Google AI Studio key."
)

class FreeTierQuotaExceededException(message: String) : Exception(message)

class InvalidApiKeyException(message: String) : Exception(message)

interface KetoAnalysisRepository {
    suspend fun analyzeFoodPhotos(
        compressedJpegs: List<ByteArray>,
        userNote: String? = null
    ): AnalysisOutcome

    suspend fun willUseCloudGemini(): Boolean
}

class SmartKetoAnalysisRepository(
    private val preferencesRepository: PreferencesRepository,
    private val onDeviceVisionService: OnDeviceVisionService,
    private val geminiVisionRepository: LiveGeminiVisionRepository
) : KetoAnalysisRepository {

    override suspend fun willUseCloudGemini(): Boolean {
        val mode = preferencesRepository.scanEngineMode.first()
        val keyStatus = preferencesRepository.apiKeyStatus.first()
        return when (mode) {
            ScanEngineMode.ON_DEVICE -> false
            ScanEngineMode.GEMINI_BYOK -> true
            ScanEngineMode.AUTO -> keyStatus !is ApiKeyStatus.Missing
        }
    }

    override suspend fun analyzeFoodPhotos(
        compressedJpegs: List<ByteArray>,
        userNote: String?
    ): AnalysisOutcome {
        return if (willUseCloudGemini()) {
            geminiVisionRepository.analyzeFoodPhotos(compressedJpegs, userNote)
        } else {
            onDeviceVisionService.analyzeOnDevice(compressedJpegs, userNote)
        }
    }
}

class LiveGeminiVisionRepository(
    private val preferencesRepository: PreferencesRepository
) : KetoAnalysisRepository {

    override suspend fun willUseCloudGemini(): Boolean = true

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun analyzeFoodPhotos(
        compressedJpegs: List<ByteArray>,
        userNote: String?
    ): AnalysisOutcome = withContext(Dispatchers.IO) {
        val keyStatus = preferencesRepository.apiKeyStatus.first()
        val apiKey = when (keyStatus) {
            is ApiKeyStatus.UserKey -> keyStatus.key
            is ApiKeyStatus.BuildConfigFallback -> keyStatus.key
            ApiKeyStatus.Missing -> throw MissingApiKeyException()
        }

        val primaryModel = preferencesRepository.selectedGeminiModel.first()
        val allowFallback = preferencesRepository.autoFallbackEnabled.first()

        val requestPayload = buildRequestJson(
            compressedJpegs = compressedJpegs,
            userNote = userNote,
            modelId = primaryModel,
            includeThinkingConfig = true
        )

        try {
            val rawResponse = executeRequestWithThinkingFallback(
                apiKey = apiKey,
                modelId = primaryModel,
                compressedJpegs = compressedJpegs,
                userNote = userNote,
                initialBody = requestPayload
            )
            val item = parseFoodItemFromGeminiResponse(rawResponse)
            AnalysisOutcome(primaryItem = item)
        } catch (e: TransientFreeTierException) {
            if (allowFallback && primaryModel != GeminiModelOptions.MODEL_3_5_FLASH_LITE) {
                Log.w(TAG, "Primary model $primaryModel hit ${e.httpCode}; retrying with ${GeminiModelOptions.MODEL_3_5_FLASH_LITE}")
                val fallbackModel = GeminiModelOptions.MODEL_3_5_FLASH_LITE
                val fallbackBody = buildRequestJson(
                    compressedJpegs = compressedJpegs,
                    userNote = userNote,
                    modelId = fallbackModel,
                    includeThinkingConfig = true
                )
                try {
                    val fallbackResponse = executeRequestWithThinkingFallback(
                        apiKey = apiKey,
                        modelId = fallbackModel,
                        compressedJpegs = compressedJpegs,
                        userNote = userNote,
                        initialBody = fallbackBody
                    )
                    AnalysisOutcome(primaryItem = parseFoodItemFromGeminiResponse(fallbackResponse))
                } catch (fallbackErr: TransientFreeTierException) {
                    if (fallbackErr.httpCode == 429) {
                        throw FreeTierQuotaExceededException(
                            "Free-tier rate limit reached (HTTP 429) on both $primaryModel and $fallbackModel. Please wait ~60 seconds or try again after your daily free quota resets."
                        )
                    }
                    throw Exception(fallbackErr.userMessage)
                }
            } else {
                if (e.httpCode == 429) {
                    throw FreeTierQuotaExceededException(
                        "Free-tier rate limit reached (HTTP 429). Please wait ~60 seconds for the per-minute cap to reset, or try again after the daily free-tier reset."
                    )
                }
                throw Exception(e.userMessage)
            }
        }
    }

    private fun executeRequestWithThinkingFallback(
        apiKey: String,
        modelId: String,
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        initialBody: JSONObject
    ): String {
        return try {
            executeSingleCall(apiKey, modelId, initialBody)
        } catch (e: ThinkingConfigRejectedException) {
            Log.w(TAG, "Retrying $modelId without thinkingConfig: ${e.message}")
            val plainBody = buildRequestJson(
                compressedJpegs = compressedJpegs,
                userNote = userNote,
                modelId = modelId,
                includeThinkingConfig = false
            )
            executeSingleCall(apiKey, modelId, plainBody)
        }
    }

    private fun executeSingleCall(
        apiKey: String,
        modelId: String,
        bodyJson: JSONObject
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
        val requestBody = bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(requestBody)
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val code = response.code

            if (response.isSuccessful) {
                return raw
            }

            val apiErrorMessage = extractApiErrorMessage(raw)
            Log.e(TAG, "Gemini HTTP $code on $modelId: $apiErrorMessage")

            when (code) {
                429 -> throw TransientFreeTierException(
                    httpCode = 429,
                    userMessage = "Free-tier quota exceeded (HTTP 429). $apiErrorMessage"
                )
                500, 502, 503, 504 -> throw TransientFreeTierException(
                    httpCode = code,
                    userMessage = "Gemini service temporarily busy (HTTP $code). Please retry shortly."
                )
                401, 403 -> throw InvalidApiKeyException(
                    "Invalid or unauthorized Gemini API key (HTTP $code). Check your key in Settings."
                )
                400 -> {
                    val lower = apiErrorMessage.lowercase()
                    if ("thinking" in lower) {
                        throw ThinkingConfigRejectedException(apiErrorMessage)
                    }
                    if ("api key" in lower || "api_key" in lower) {
                        throw InvalidApiKeyException("Invalid Gemini API key. Check your key in Settings.")
                    }
                    throw Exception("Could not analyze request (HTTP 400): $apiErrorMessage")
                }
                else -> throw Exception("Gemini request failed (HTTP $code): $apiErrorMessage")
            }
        }
    }

    private fun extractApiErrorMessage(raw: String): String {
        return runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { "Unexpected server error." }
    }

    private fun buildRequestJson(
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        modelId: String,
        includeThinkingConfig: Boolean
    ): JSONObject {
        val parts = JSONArray()

        val instructionText = buildString {
            append("Analyze the provided food/product photo(s) (and optional user note) for a ketogenic diet evaluation. ")
            append("If packaged label photos are shown, read the Nutrition Facts and Ingredients list accurately (including bilingual EN/FR Canadian labels such as 'Per 1 cup (55 g) / pour 1 tasse (55 g)', 'Fibre / Fibres', 'Sugar Alcohols / Polyalcools') and ALWAYS scale per-serving numbers by (100 / serving_grams) into the per-100g baseline (`per_100g`). ")
            append("If whole unlabeled food (produce, nuts, meat, cheese, berries, eggs) is shown, provide an accurate USDA-style per-100g estimate (`whole_food_estimate`). ")
            append("Compute net_carbs_g = max(0, total_carbs_g - dietary_fiber_g - zero_impact_sugar_alcohols_g - 0.5 * partial_impact_sugar_alcohols_g). ")
            append("Categorize Erythritol, Allulose, Stevia, and Monk Fruit under zero_impact_sugar_alcohols_g / zero_gi; categorize Maltitol, Sorbitol, Xylitol, and Isomalt under partial_impact_sugar_alcohols_g / partial_gi. ")
            append("Put the label's actual serving size FIRST in portion_presets (e.g. '1 serving · 1 cup' with the exact serving grams, derived from the label's cup density rather than generic 120g), followed by 3 to 5 realistic household and metric options including 100g. ")
            append("Flag hidden starches or sugars (maltodextrin, dextrose, tapioca syrup, modified starch, wheat/rice flour, cane sugar, corn syrup, agave syrup) in ingredients_audit.red_flags; do NOT flag 'inulin (blue agave)' as agave syrup since inulin is a prebiotic fiber.")
            if (!userNote.isNullOrBlank()) {
                append("\nUser note: ").append(userNote)
            }
        }
        parts.put(JSONObject().put("text", instructionText))

        compressedJpegs.forEach { bytes ->
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
        }

        val generationConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("responseSchema", buildResponseSchema())
            .put("maxOutputTokens", 4096)
            .put("temperature", 0.2)

        if (includeThinkingConfig) {
            val level = if (modelId == GeminiModelOptions.MODEL_3_5_FLASH_LITE) "MINIMAL" else "LOW"
            generationConfig.put(
                "thinkingConfig",
                JSONObject().put("thinkingLevel", level)
            )
        }

        return JSONObject()
            .put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are a precise ketogenic nutrition analyst. Return strictly valid JSON matching the schema."
                        )
                    )
                )
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts)
                )
            )
            .put("generationConfig", generationConfig)
    }

    private fun buildResponseSchema(): JSONObject {
        val per100Props = JSONObject()
            .put("calories", JSONObject().put("type", "NUMBER"))
            .put("total_carbs_g", JSONObject().put("type", "NUMBER"))
            .put("dietary_fiber_g", JSONObject().put("type", "NUMBER"))
            .put("total_sugars_g", JSONObject().put("type", "NUMBER"))
            .put("added_sugars_g", JSONObject().put("type", "NUMBER"))
            .put("zero_impact_sugar_alcohols_g", JSONObject().put("type", "NUMBER"))
            .put("partial_impact_sugar_alcohols_g", JSONObject().put("type", "NUMBER"))
            .put("net_carbs_g", JSONObject().put("type", "NUMBER"))
            .put("protein_g", JSONObject().put("type", "NUMBER"))
            .put("fat_g", JSONObject().put("type", "NUMBER"))

        val per100Required = JSONArray(
            listOf(
                "calories", "total_carbs_g", "dietary_fiber_g", "total_sugars_g",
                "added_sugars_g", "zero_impact_sugar_alcohols_g",
                "partial_impact_sugar_alcohols_g", "net_carbs_g", "protein_g", "fat_g"
            )
        )

        val presetItem = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("label", JSONObject().put("type", "STRING"))
                    .put("grams", JSONObject().put("type", "NUMBER"))
            )
            .put("required", JSONArray(listOf("label", "grams")))

        val sweetenerItem = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("name", JSONObject().put("type", "STRING"))
                    .put(
                        "category",
                        JSONObject()
                            .put("type", "STRING")
                            .put("enum", JSONArray(listOf("zero_gi", "partial_gi", "high_gi_sugar")))
                    )
                    .put("note", JSONObject().put("type", "STRING"))
            )
            .put("required", JSONArray(listOf("name", "category", "note")))

        val redFlagItem = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("ingredient", JSONObject().put("type", "STRING"))
                    .put("note", JSONObject().put("type", "STRING"))
            )
            .put("required", JSONArray(listOf("ingredient", "note")))

        val auditSchema = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("sweeteners_detected", JSONObject().put("type", "ARRAY").put("items", sweetenerItem))
                    .put("red_flags", JSONObject().put("type", "ARRAY").put("items", redFlagItem))
            )
            .put("required", JSONArray(listOf("sweeteners_detected", "red_flags")))

        return JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("item_name", JSONObject().put("type", "STRING"))
                    .put(
                        "source_type",
                        JSONObject()
                            .put("type", "STRING")
                            .put("enum", JSONArray(listOf("packaged_label", "whole_food_estimate")))
                    )
                    .put(
                        "verdict",
                        JSONObject()
                            .put("type", "STRING")
                            .put("enum", JSONArray(listOf("keto_friendly", "moderate", "not_keto")))
                    )
                    .put("verdict_reason", JSONObject().put("type", "STRING"))
                    .put(
                        "per_100g",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", per100Props)
                            .put("required", per100Required)
                    )
                    .put(
                        "portion_presets",
                        JSONObject().put("type", "ARRAY").put("items", presetItem)
                    )
                    .put("ingredients_audit", auditSchema)
            )
            .put(
                "required",
                JSONArray(
                    listOf(
                        "item_name", "source_type", "verdict", "verdict_reason",
                        "per_100g", "portion_presets", "ingredients_audit"
                    )
                )
            )
    }

    private fun parseFoodItemFromGeminiResponse(rawResponse: String): FoodItem {
        val root = JSONObject(rawResponse)
        val candidates = root.optJSONArray("candidates")
            ?: throw Exception("Gemini returned no analysis candidates. Try a clearer photo.")
        if (candidates.length() == 0) {
            throw Exception("Could not read the food or nutrition label from those photo(s).")
        }

        val firstCandidate = candidates.getJSONObject(0)
        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
            ?: throw Exception("Gemini returned an empty response body.")

        var jsonPayloadText: String? = null
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val isThought = part.optBoolean("thought", false)
            val text = part.optString("text", "")
            if (!isThought && text.isNotBlank()) {
                jsonPayloadText = text
                break
            }
        }
        val payload = jsonPayloadText?.trim()
            ?: throw Exception("Could not extract structured nutrition JSON from Gemini.")

        val obj = JSONObject(payload)
        val itemName = obj.optString("item_name", "Analyzed Food").ifBlank { "Analyzed Food" }
        val sourceType = when (obj.optString("source_type")) {
            "whole_food_estimate" -> SourceType.WHOLE_FOOD_ESTIMATE
            else -> SourceType.PACKAGED_LABEL
        }
        val verdict = when (obj.optString("verdict")) {
            "keto_friendly" -> KetoVerdict.KETO_FRIENDLY
            "not_keto" -> KetoVerdict.NOT_KETO
            else -> KetoVerdict.MODERATE
        }
        val verdictReason = obj.optString("verdict_reason", "")
            .ifBlank { "Evaluated from nutrition facts and ingredients." }

        val p100 = obj.getJSONObject("per_100g")
        val totalCarbs = p100.optDouble("total_carbs_g", 0.0).coerceAtLeast(0.0)
        val fiber = p100.optDouble("dietary_fiber_g", 0.0).coerceAtLeast(0.0)
        val totalSugars = p100.optDouble("total_sugars_g", 0.0).coerceAtLeast(0.0)
        val addedSugars = p100.optDouble("added_sugars_g", 0.0).coerceAtLeast(0.0)
        val zeroAlc = p100.optDouble("zero_impact_sugar_alcohols_g", 0.0).coerceAtLeast(0.0)
        val partialAlc = p100.optDouble("partial_impact_sugar_alcohols_g", 0.0).coerceAtLeast(0.0)
        val computedNetCarbs = Per100gMacros.computeNetCarbsPer100g(
            totalCarbsG = totalCarbs,
            dietaryFiberG = fiber,
            zeroImpactSugarAlcoholsG = zeroAlc,
            partialImpactSugarAlcoholsG = partialAlc
        )

        val per100g = Per100gMacros(
            calories = p100.optDouble("calories", 0.0).coerceAtLeast(0.0),
            totalCarbsG = totalCarbs,
            dietaryFiberG = fiber,
            totalSugarsG = totalSugars,
            addedSugarsG = addedSugars,
            zeroImpactSugarAlcoholsG = zeroAlc,
            partialImpactSugarAlcoholsG = partialAlc,
            netCarbsG = computedNetCarbs,
            proteinG = p100.optDouble("protein_g", 0.0).coerceAtLeast(0.0),
            fatG = p100.optDouble("fat_g", 0.0).coerceAtLeast(0.0)
        )

        val presetsArr = obj.optJSONArray("portion_presets") ?: JSONArray()
        val presets = mutableListOf<PortionPreset>()
        for (i in 0 until presetsArr.length()) {
            val pObj = presetsArr.getJSONObject(i)
            val label = pObj.optString("label", "").trim()
            val grams = pObj.optDouble("grams", 0.0)
            if (label.isNotBlank() && grams > 0.0) {
                presets.add(PortionPreset(label = label, grams = grams))
            }
        }
        if (presets.none { it.label.equals("100g", ignoreCase = true) }) {
            presets.add(PortionPreset("100g", 100.0))
        }

        val auditObj = obj.optJSONObject("ingredients_audit")
        val sweeteners = mutableListOf<SweetenerFinding>()
        val swArr = auditObj?.optJSONArray("sweeteners_detected") ?: JSONArray()
        for (i in 0 until swArr.length()) {
            val sObj = swArr.getJSONObject(i)
            val name = sObj.optString("name", "").trim()
            val note = sObj.optString("note", "").trim()
            val cat = when (sObj.optString("category")) {
                "zero_gi" -> SweetenerCategory.ZERO_GI
                "partial_gi" -> SweetenerCategory.PARTIAL_GI
                else -> SweetenerCategory.HIGH_GI_SUGAR
            }
            if (name.isNotBlank()) {
                sweeteners.add(SweetenerFinding(name = name, category = cat, note = note))
            }
        }

        val redFlags = mutableListOf<RedFlagFinding>()
        val rfArr = auditObj?.optJSONArray("red_flags") ?: JSONArray()
        for (i in 0 until rfArr.length()) {
            val rObj = rfArr.getJSONObject(i)
            val ingredient = rObj.optString("ingredient", "").trim()
            val note = rObj.optString("note", "").trim()
            if (ingredient.isNotBlank()) {
                redFlags.add(RedFlagFinding(ingredient = ingredient, note = note))
            }
        }

        val servingPreset = presets.firstOrNull { "serving" in it.label.lowercase() }
        return FoodItem(
            itemName = itemName,
            sourceType = sourceType,
            verdict = verdict,
            verdictReason = verdictReason,
            per100g = per100g,
            portionPresets = presets,
            ingredientsAudit = IngredientsAudit(
                sweetenersDetected = sweeteners,
                redFlags = redFlags,
                analysisSourceName = AnalysisSource.GEMINI_AI.name,
                servingSizeGrams = servingPreset?.grams,
                servingSizeLabel = servingPreset?.label,
                isNormalizedTo100g = true
            ),
            isSampleResponse = false
        )
    }

    private class TransientFreeTierException(
        val httpCode: Int,
        val userMessage: String
    ) : IOException(userMessage)

    private class ThinkingConfigRejectedException(message: String) : IOException(message)

    companion object {
        private const val TAG = "LiveGeminiVisionRepo"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
