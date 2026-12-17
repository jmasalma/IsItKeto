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
import com.example.model.computeKetoVerdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MissingApiKeyException : Exception(
    "No Gemini API key configured. Open Settings to paste your free Google AI Studio key."
)

class FreeTierQuotaExceededException(message: String) : Exception(message)

class InvalidApiKeyException(message: String) : Exception(message)

interface KetoAnalysisRepository {
    suspend fun analyzeFoodPhotos(
        compressedJpegs: List<ByteArray>,
        userNote: String? = null,
        onStatusUpdate: ((String) -> Unit)? = null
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
        userNote: String?,
        onStatusUpdate: ((String) -> Unit)?
    ): AnalysisOutcome {
        return if (willUseCloudGemini()) {
            geminiVisionRepository.analyzeFoodPhotos(compressedJpegs, userNote, onStatusUpdate)
        } else {
            onDeviceVisionService.analyzeOnDevice(compressedJpegs, userNote)
        }
    }
}

class LiveGeminiVisionRepository(
    private val preferencesRepository: PreferencesRepository
) : KetoAnalysisRepository {

    override suspend fun willUseCloudGemini(): Boolean = true

    /**
     * Hardened for OkHttp 4.10.0 on Android:
     * - HTTP/1.1 avoids stale HTTP/2 multiplexed socket hangs after backgrounding or Wi-Fi <-> cellular transitions.
     * - Short idle pool (30s) avoids reusing silently dropped carrier/NAT sockets.
     * - IPv4-first DNS (with IPv6 preserved) avoids multi-second stalls on broken dual-stack IPv6 networks.
     * - PhaseTrackingEventListenerFactory records exact DNS/CONNECT/TLS/UPLOAD/WAIT timing for diagnostics.
     */
    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .retryOnConnectionFailure(true)
            .dns(Ipv4PreferredDns)
            .eventListenerFactory(PhaseTrackingEventListenerFactory)
            .build()
    }

    private fun clientWithTimeouts(
        connectSec: Long,
        writeSec: Long,
        readSec: Long,
        callSec: Long
    ): OkHttpClient = baseClient.newBuilder()
        .connectTimeout(connectSec, TimeUnit.SECONDS)
        .writeTimeout(writeSec, TimeUnit.SECONDS)
        .readTimeout(readSec, TimeUnit.SECONDS)
        .callTimeout(callSec, TimeUnit.SECONDS)
        .build()

    /**
     * Free (0-token) metadata lookup against `GET /v1beta/models/{model}` that checks DNS, TLS,
     * API key validity, and model availability without consuming generateContent tokens.
     */
    suspend fun testApiKeyConnection(
        candidateKey: String,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanedKey = sanitizeApiKey(candidateKey)
        if (cleanedKey.isEmpty()) {
            return@withContext Result.failure(MissingApiKeyException())
        }
        if (!isAsciiHeaderSafe(cleanedKey)) {
            return@withContext Result.failure(
                InvalidApiKeyException("Your API key contains unexpected characters. Re-copy it directly from Google AI Studio.")
            )
        }
        val safeModel = modelId.trim().ifEmpty { GeminiModelOptions.MODEL_3_8_FLASH }
        val tracker = RequestPhaseTracker()
        val request = Request.Builder()
            .url("https://$GEMINI_API_HOST/v1beta/models/$safeModel")
            .header("x-goog-api-key", cleanedKey)
            .get()
            .tag(RequestPhaseTracker::class.java, tracker)
            .build()

        val testClient = clientWithTimeouts(
            connectSec = TEST_CONNECT_TIMEOUT_SEC,
            writeSec = TEST_WRITE_TIMEOUT_SEC,
            readSec = TEST_READ_TIMEOUT_SEC,
            callSec = TEST_CALL_TIMEOUT_SEC
        )

        try {
            val httpResult = awaitHttpCall(
                httpClient = testClient,
                request = request,
                tracker = tracker,
                modelId = safeModel,
                operationLabel = "connection test",
                connectTimeoutSec = TEST_CONNECT_TIMEOUT_SEC,
                writeTimeoutSec = TEST_WRITE_TIMEOUT_SEC,
                readTimeoutSec = TEST_READ_TIMEOUT_SEC
            )
            val code = httpResult.code
            if (code in 200..299) {
                Result.success("Connected (${tracker.elapsedLabel()}) • $safeModel is reachable and your key is valid.")
            } else {
                val apiError = extractApiErrorMessage(httpResult.body)
                val message = when (code) {
                    401, 403 -> "Connected, but your API key was rejected (HTTP $code). $apiError"
                    404 -> "Connected, but model '$safeModel' was not found (HTTP 404). Choose another model below."
                    429 -> "Connected, but quota/rate limit reached (HTTP 429). $apiError"
                    400 -> if (apiError.lowercase().let { "api key" in it || "api_key" in it }) {
                        "Connected, but Google rejected this API key format (HTTP 400). Re-copy it from Google AI Studio."
                    } else {
                        "Connected, but Gemini returned HTTP 400: $apiError"
                    }
                    else -> "Connected, but Gemini returned HTTP $code: $apiError"
                }
                Result.failure(Exception(message))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetworkFailureException) {
            Result.failure(Exception(e.info.userMessage))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun analyzeFoodPhotos(
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        onStatusUpdate: ((String) -> Unit)?
    ): AnalysisOutcome = withContext(Dispatchers.IO) {
        val keyStatus = preferencesRepository.apiKeyStatus.first()
        val rawKey = when (keyStatus) {
            is ApiKeyStatus.UserKey -> keyStatus.key
            is ApiKeyStatus.BuildConfigFallback -> keyStatus.key
            ApiKeyStatus.Missing -> throw MissingApiKeyException()
        }
        val apiKey = sanitizeApiKey(rawKey)
        if (apiKey.isEmpty()) throw MissingApiKeyException()
        if (!isAsciiHeaderSafe(apiKey)) {
            throw InvalidApiKeyException("Your saved API key contains unexpected characters. Open Settings and re-paste it.")
        }

        val primaryModel = preferencesRepository.selectedGeminiModel.first().trim()
        val allowFallback = preferencesRepository.autoFallbackEnabled.first()
        val primaryReadTimeout = if (allowFallback) {
            PRIMARY_READ_TIMEOUT_WITH_FALLBACK_SEC
        } else {
            SINGLE_ATTEMPT_READ_TIMEOUT_SEC
        }

        onStatusUpdate?.invoke("Analyzing with $primaryModel…")
        try {
            val item = executeAndParse(
                apiKey = apiKey,
                modelId = primaryModel,
                compressedJpegs = compressedJpegs,
                userNote = userNote,
                readTimeoutSec = primaryReadTimeout
            )
            AnalysisOutcome(primaryItem = item)
        } catch (e: RetryableModelException) {
            if (!allowFallback) {
                if (e.httpCode == 429) {
                    throw FreeTierQuotaExceededException(
                        "Free-tier rate limit reached (HTTP 429) on $primaryModel. Please wait ~60 seconds or try again after your daily free-tier reset."
                    )
                }
                throw Exception(e.userMessage)
            }

            val fallbackModel = fallbackModelFor(primaryModel)
            Log.w(TAG, "Primary model $primaryModel ${e.shortReason}; falling back to $fallbackModel")
            onStatusUpdate?.invoke("$primaryModel ${e.shortReason} — retrying $fallbackModel…")

            try {
                val fallbackItem = executeAndParse(
                    apiKey = apiKey,
                    modelId = fallbackModel,
                    compressedJpegs = compressedJpegs,
                    userNote = userNote,
                    readTimeoutSec = FALLBACK_READ_TIMEOUT_SEC
                )
                AnalysisOutcome(primaryItem = fallbackItem)
            } catch (fallbackErr: RetryableModelException) {
                if (e.httpCode == 429 && fallbackErr.httpCode == 429) {
                    throw FreeTierQuotaExceededException(
                        "Free-tier rate limit reached (HTTP 429) on both $primaryModel and $fallbackModel. Please wait ~60 seconds or try again after your daily free quota resets."
                    )
                }
                throw Exception(
                    "Both $primaryModel (${e.shortReason}) and $fallbackModel (${fallbackErr.shortReason}) failed. ${fallbackErr.userMessage}"
                )
            }
        } catch (e: NetworkFailureException) {
            throw IOException(e.info.userMessage, e)
        }
    }

    private suspend fun executeAndParse(
        apiKey: String,
        modelId: String,
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        readTimeoutSec: Long
    ): FoodItem {
        val rawResponse = executeRequestWithThinkingFallback(
            apiKey = apiKey,
            modelId = modelId,
            compressedJpegs = compressedJpegs,
            userNote = userNote,
            readTimeoutSec = readTimeoutSec
        )
        return parseFoodItemFromGeminiResponse(rawResponse)
    }

    private suspend fun executeRequestWithThinkingFallback(
        apiKey: String,
        modelId: String,
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        readTimeoutSec: Long
    ): String {
        val initialBody = buildRequestJson(
            compressedJpegs = compressedJpegs,
            userNote = userNote,
            modelId = modelId,
            includeThinkingConfig = true
        )
        return try {
            executeSingleCall(apiKey, modelId, initialBody, readTimeoutSec)
        } catch (e: ThinkingConfigRejectedException) {
            Log.w(TAG, "Retrying $modelId without thinkingConfig: ${e.message}")
            val plainBody = buildRequestJson(
                compressedJpegs = compressedJpegs,
                userNote = userNote,
                modelId = modelId,
                includeThinkingConfig = false
            )
            executeSingleCall(apiKey, modelId, plainBody, readTimeoutSec)
        }
    }

    private suspend fun executeSingleCall(
        apiKey: String,
        modelId: String,
        bodyJson: JSONObject,
        readTimeoutSec: Long
    ): String {
        val payloadBytes = bodyJson.toString().toByteArray(Charsets.UTF_8)
        val payloadKb = (payloadBytes.size + 1023) / 1024
        val requestBody = payloadBytes.toRequestBody(JSON_MEDIA_TYPE)
        val tracker = RequestPhaseTracker()
        val request = Request.Builder()
            .url("https://$GEMINI_API_HOST/v1beta/models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(requestBody)
            .tag(RequestPhaseTracker::class.java, tracker)
            .build()

        val callTimeoutSec = CONNECT_TIMEOUT_SEC + WRITE_TIMEOUT_SEC + readTimeoutSec
        val requestClient = clientWithTimeouts(
            connectSec = CONNECT_TIMEOUT_SEC,
            writeSec = WRITE_TIMEOUT_SEC,
            readSec = readTimeoutSec,
            callSec = callTimeoutSec
        )

        val httpResult = try {
            awaitHttpCall(
                httpClient = requestClient,
                request = request,
                tracker = tracker,
                modelId = modelId,
                operationLabel = "label analysis (${payloadKb} KB)",
                connectTimeoutSec = CONNECT_TIMEOUT_SEC,
                writeTimeoutSec = WRITE_TIMEOUT_SEC,
                readTimeoutSec = readTimeoutSec
            )
        } catch (e: NetworkFailureException) {
            Log.w(TAG, "Gemini network error on $modelId (${tracker.currentPhase}, ${tracker.elapsedLabel()}, ${payloadKb}KB): ${e.info.shortReason}")
            if (e.info.isRetryableWithFallbackModel) {
                throw RetryableModelException(
                    httpCode = null,
                    shortReason = e.info.shortReason,
                    userMessage = e.info.userMessage
                )
            }
            throw e
        }

        val code = httpResult.code
        val raw = httpResult.body
        if (code in 200..299) {
            Log.d(TAG, "Gemini $modelId succeeded in ${tracker.elapsedLabel()} (${payloadKb}KB)")
            return raw
        }

        val apiErrorMessage = extractApiErrorMessage(raw)
        Log.e(TAG, "Gemini HTTP $code on $modelId (${tracker.elapsedLabel()}): $apiErrorMessage")

        when (code) {
            429 -> throw RetryableModelException(
                httpCode = 429,
                shortReason = "hit rate limit (HTTP 429)",
                userMessage = "Free-tier quota exceeded (HTTP 429). $apiErrorMessage"
            )
            500, 502, 503, 504 -> throw RetryableModelException(
                httpCode = code,
                shortReason = "returned HTTP $code",
                userMessage = "Gemini service temporarily busy (HTTP $code). Please retry shortly."
            )
            404 -> throw RetryableModelException(
                httpCode = 404,
                shortReason = "unavailable (HTTP 404)",
                userMessage = "Model '$modelId' was not found (HTTP 404). Pick another model in Settings."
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

    private suspend fun awaitHttpCall(
        httpClient: OkHttpClient,
        request: Request,
        tracker: RequestPhaseTracker,
        modelId: String,
        operationLabel: String,
        connectTimeoutSec: Long,
        writeTimeoutSec: Long,
        readTimeoutSec: Long
    ): HttpCallResult = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        val cancelledByCoroutine = AtomicBoolean(false)
        cont.invokeOnCancellation {
            cancelledByCoroutine.set(true)
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // Do not check call.isCanceled() here: OkHttp cancels the call internally when callTimeout fires.
                if (!cont.isActive || cancelledByCoroutine.get()) return
                val info = classifyNetworkFailure(
                    error = e,
                    tracker = tracker,
                    modelId = modelId,
                    operationLabel = operationLabel,
                    connectTimeoutSec = connectTimeoutSec,
                    writeTimeoutSec = writeTimeoutSec,
                    readTimeoutSec = readTimeoutSec
                )
                cont.resumeWithException(NetworkFailureException(info, e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { res ->
                        val body = res.body?.string().orEmpty()
                        if (cont.isActive && !cancelledByCoroutine.get()) {
                            cont.resume(HttpCallResult(res.code, body))
                        }
                    }
                } catch (e: IOException) {
                    if (!cont.isActive || cancelledByCoroutine.get()) return
                    val info = classifyNetworkFailure(
                        error = e,
                        tracker = tracker,
                        modelId = modelId,
                        operationLabel = operationLabel,
                        connectTimeoutSec = connectTimeoutSec,
                        writeTimeoutSec = writeTimeoutSec,
                        readTimeoutSec = readTimeoutSec
                    )
                    cont.resumeWithException(NetworkFailureException(info, e))
                }
            }
        })
    }

    private fun extractApiErrorMessage(raw: String): String {
        return runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { "Unexpected server error." }
    }

    /**
     * Intentionally uses `responseMimeType: "application/json"` with a concise inline JSON schema
     * example instead of `responseSchema` constrained decoding, avoiding the severe latency
     * regression / stalls observed on `gemini-3.8-flash` with deeply nested `responseSchema` payloads.
     */
    private fun buildRequestJson(
        compressedJpegs: List<ByteArray>,
        userNote: String?,
        modelId: String,
        includeThinkingConfig: Boolean
    ): JSONObject {
        val parts = JSONArray()

        val instructionText = buildString {
            append("Analyze the provided food/product photo(s) (and optional user note) for a ketogenic diet evaluation. ")
            append("If packaged label photos are shown, read the Nutrition Facts and Ingredients list accurately (including bilingual EN/FR Canadian labels such as 'Per 1 cup (55 g) / pour 1 tasse (55 g)', 'Fibre / Fibres', 'Sugar Alcohols / Polyalcools') and ALWAYS scale per-serving numbers by (100 / serving_grams) into `per_100g`. ")
            append("If whole unlabeled food is shown, provide an accurate USDA-style per-100g estimate (`whole_food_estimate`). ")
            append("Compute net_carbs_g = max(0, total_carbs_g - dietary_fiber_g - zero_impact_sugar_alcohols_g - 0.5 * partial_impact_sugar_alcohols_g). ")
            append("Put Erythritol, Allulose, Stevia, and Monk Fruit under zero_impact_sugar_alcohols_g / zero_gi; put Maltitol, Sorbitol, Xylitol, and Isomalt under partial_impact_sugar_alcohols_g / partial_gi. ")
            append("Put the label's actual serving size FIRST in portion_presets (e.g. '1 serving · 1 cup' with the exact serving grams), followed by 3 to 5 realistic household/metric options including 100g. ")
            append("Flag hidden starches or sugars (maltodextrin, dextrose, tapioca syrup, modified starch, wheat/rice flour, cane sugar, corn syrup, agave syrup) in ingredients_audit.red_flags; do NOT flag 'inulin (blue agave)' as agave syrup since inulin is a prebiotic fiber.")
            append("\nReturn ONLY one valid JSON object matching this exact structure (all numbers plain floats/ints, no units, no extra text):\n")
            append(EXPECTED_JSON_TEMPLATE)
            if (!userNote.isNullOrBlank()) {
                append("\nUser note: ").append(userNote)
            }
        }
        parts.put(JSONObject().put("text", instructionText))

        compressedJpegs.forEach { bytes ->
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", b64)
                )
            )
        }

        val generationConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("maxOutputTokens", 4096)
            .put("temperature", 0.2)

        if (includeThinkingConfig) {
            // gemini-3.8-flash rejects "MINIMAL" with HTTP 400; "LOW" is its fastest supported level.
            val level = if (modelId == GeminiModelOptions.MODEL_3_5_FLASH_LITE) "MINIMAL" else "LOW"
            generationConfig.put(
                "thinkingConfig",
                JSONObject().put("thinkingLevel", level)
            )
        }

        return JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are a precise ketogenic nutrition analyst. Output strictly one raw JSON object with the requested keys and no markdown or commentary."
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

    private fun parseFoodItemFromGeminiResponse(rawResponse: String): FoodItem {
        val root = try {
            JSONObject(rawResponse)
        } catch (e: JSONException) {
            throw RetryableModelException(
                httpCode = null,
                shortReason = "returned invalid JSON",
                userMessage = "Gemini returned an unreadable response. Please tap Analyze again."
            )
        }

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            val detail = if (blockReason.isNotBlank()) " ($blockReason)" else ""
            throw Exception("Gemini returned no analysis candidates$detail. Try a clearer photo.")
        }

        val firstCandidate = candidates.optJSONObject(0)
            ?: throw Exception("Could not read the food or nutrition label from those photo(s).")
        val finishReason = firstCandidate.optString("finishReason", "")
        if (finishReason in setOf("SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT")) {
            throw Exception("Gemini blocked this response ($finishReason). Try a tighter crop of the nutrition label or use On-Device Mode.")
        }

        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
            ?: throw RetryableModelException(
                httpCode = null,
                shortReason = "returned empty body",
                userMessage = "Gemini returned an empty response body. Please try again."
            )

        val combinedText = buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val text = part.optString("text", "")
                if (text.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(text)
                }
            }
        }
        if (combinedText.isBlank()) {
            val reason = if (finishReason == "MAX_TOKENS") "Response ran out of output tokens. " else ""
            throw RetryableModelException(
                httpCode = null,
                shortReason = "returned no text",
                userMessage = "${reason}Could not extract structured nutrition JSON from Gemini. Please try again."
            )
        }

        val payload = extractJsonObject(combinedText)
        val obj = try {
            JSONObject(payload)
        } catch (e: JSONException) {
            val hint = if (finishReason == "MAX_TOKENS") " (truncated response)" else ""
            throw RetryableModelException(
                httpCode = null,
                shortReason = "returned incomplete JSON",
                userMessage = "Gemini returned an incomplete response$hint. Please tap Analyze again."
            )
        }

        val itemName = obj.optString("item_name", "Analyzed Food").trim().ifBlank { "Analyzed Food" }
        val sourceType = when (obj.optString("source_type").trim().lowercase()) {
            "whole_food_estimate" -> SourceType.WHOLE_FOOD_ESTIMATE
            else -> SourceType.PACKAGED_LABEL
        }
        val verdictReason = obj.optString("verdict_reason", "").trim()
            .ifBlank { "Evaluated from nutrition facts and ingredients." }

        val p100 = obj.optJSONObject("per_100g")
            ?: throw RetryableModelException(
                httpCode = null,
                shortReason = "omitted per_100g macros",
                userMessage = "Gemini response was missing nutrition values. Please try again."
            )

        val totalCarbs = p100.optNonNegativeDouble("total_carbs_g")
        val fiber = p100.optNonNegativeDouble("dietary_fiber_g")
        val totalSugars = p100.optNonNegativeDouble("total_sugars_g")
        val addedSugars = p100.optNonNegativeDouble("added_sugars_g")
        val zeroAlc = p100.optNonNegativeDouble("zero_impact_sugar_alcohols_g")
        val partialAlc = p100.optNonNegativeDouble("partial_impact_sugar_alcohols_g")
        val computedNetCarbs = Per100gMacros.computeNetCarbsPer100g(
            totalCarbsG = totalCarbs,
            dietaryFiberG = fiber,
            zeroImpactSugarAlcoholsG = zeroAlc,
            partialImpactSugarAlcoholsG = partialAlc
        )

        val per100g = Per100gMacros(
            calories = p100.optNonNegativeDouble("calories"),
            totalCarbsG = totalCarbs,
            dietaryFiberG = fiber,
            totalSugarsG = totalSugars,
            addedSugarsG = addedSugars,
            zeroImpactSugarAlcoholsG = zeroAlc,
            partialImpactSugarAlcoholsG = partialAlc,
            netCarbsG = computedNetCarbs,
            proteinG = p100.optNonNegativeDouble("protein_g"),
            fatG = p100.optNonNegativeDouble("fat_g")
        )

        val presetsArr = obj.optJSONArray("portion_presets") ?: JSONArray()
        val presets = mutableListOf<PortionPreset>()
        for (i in 0 until presetsArr.length()) {
            val pObj = presetsArr.optJSONObject(i) ?: continue
            val label = pObj.optString("label", "").trim()
            val grams = pObj.optNonNegativeDouble("grams")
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
            val sObj = swArr.optJSONObject(i) ?: continue
            val name = sObj.optString("name", "").trim()
            val note = sObj.optString("note", "").trim()
            val cat = when (sObj.optString("category").trim().lowercase()) {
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
            val rObj = rfArr.optJSONObject(i) ?: continue
            val ingredient = rObj.optString("ingredient", "").trim()
            val note = rObj.optString("note", "").trim()
            if (ingredient.isNotBlank()) {
                redFlags.add(RedFlagFinding(ingredient = ingredient, note = note))
            }
        }

        val verdict = when (obj.optString("verdict").trim().lowercase()) {
            "keto_friendly" -> KetoVerdict.KETO_FRIENDLY
            "moderate" -> KetoVerdict.MODERATE
            "not_keto" -> KetoVerdict.NOT_KETO
            else -> computeKetoVerdict(computedNetCarbs, redFlags)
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

    private fun JSONObject.optNonNegativeDouble(key: String): Double {
        if (isNull(key)) return 0.0
        val value = optDouble(key, 0.0)
        return if (value.isFinite()) value.coerceAtLeast(0.0) else 0.0
    }

    private data class HttpCallResult(val code: Int, val body: String)

    private class NetworkFailureException(
        val info: NetworkFailureInfo,
        cause: IOException
    ) : IOException(info.userMessage, cause)

    private class RetryableModelException(
        val httpCode: Int?,
        val shortReason: String,
        val userMessage: String
    ) : IOException(userMessage)

    private class ThinkingConfigRejectedException(message: String) : IOException(message)

    companion object {
        private const val TAG = "LiveGeminiVisionRepo"
        private const val CONNECT_TIMEOUT_SEC = 15L
        private const val WRITE_TIMEOUT_SEC = 30L
        private const val PRIMARY_READ_TIMEOUT_WITH_FALLBACK_SEC = 40L
        private const val FALLBACK_READ_TIMEOUT_SEC = 45L
        private const val SINGLE_ATTEMPT_READ_TIMEOUT_SEC = 65L

        private const val TEST_CONNECT_TIMEOUT_SEC = 10L
        private const val TEST_WRITE_TIMEOUT_SEC = 10L
        private const val TEST_READ_TIMEOUT_SEC = 12L
        private const val TEST_CALL_TIMEOUT_SEC = 15L

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val EXPECTED_JSON_TEMPLATE =
            """{"item_name":"string","source_type":"packaged_label|whole_food_estimate","verdict":"keto_friendly|moderate|not_keto","verdict_reason":"string","per_100g":{"calories":0,"total_carbs_g":0,"dietary_fiber_g":0,"total_sugars_g":0,"added_sugars_g":0,"zero_impact_sugar_alcohols_g":0,"partial_impact_sugar_alcohols_g":0,"net_carbs_g":0,"protein_g":0,"fat_g":0},"portion_presets":[{"label":"1 serving · 1 cup","grams":55},{"label":"100g","grams":100}],"ingredients_audit":{"sweeteners_detected":[{"name":"string","category":"zero_gi|partial_gi|high_gi_sugar","note":"string"}],"red_flags":[{"ingredient":"string","note":"string"}]}}"""
    }
}
