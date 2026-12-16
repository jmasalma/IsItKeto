package com.example.data.ondevice

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.example.model.AnalysisSource
import com.example.model.FoodItem
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AnalysisOutcome(
    val primaryItem: FoodItem,
    val suggestedAlternatives: List<FoodItem> = emptyList()
)

interface OnDeviceVisionService {
    suspend fun analyzeOnDevice(
        compressedJpegs: List<ByteArray>,
        userNote: String? = null
    ): AnalysisOutcome
}

class MlKitOnDeviceVisionService(
    private val context: Context,
    private val catalog: BundledFoodCatalog = BundledFoodCatalog(context)
) : OnDeviceVisionService {

    override suspend fun analyzeOnDevice(
        compressedJpegs: List<ByteArray>,
        userNote: String?
    ): AnalysisOutcome = withContext(Dispatchers.Default) {
        val recognizedTexts = mutableListOf<String>()
        val recognizedLabels = mutableListOf<String>()

        var textClient: com.google.mlkit.vision.text.TextRecognizer? = null
        var labelClient: com.google.mlkit.vision.label.ImageLabeler? = null

        try {
            textClient = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            labelClient = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)

            compressedJpegs.forEach { jpegBytes ->
                val bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                if (bitmap != null) {
                    try {
                        val image = InputImage.fromBitmap(bitmap, 0)
                        val textResult = runCatching { textClient.process(image).awaitTask() }.getOrNull()
                        val text = textResult?.let { extractOrderedText(it) }.orEmpty()
                        if (text.isNotEmpty()) {
                            recognizedTexts.add(text)
                        }

                        val labelsResult = runCatching { labelClient.process(image).awaitTask() }.getOrNull()
                        labelsResult.orEmpty()
                            .filter { it.confidence >= 0.55f }
                            .sortedByDescending { it.confidence }
                            .forEach { lbl ->
                                recognizedLabels.add(lbl.text)
                            }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "On-device ML Kit processing encountered an issue; falling back to catalog/note.", e)
        } finally {
            runCatching { textClient?.close() }
            runCatching { labelClient?.close() }
        }

        if (recognizedTexts.isNotEmpty()) {
            val parsed = NutritionLabelOcrParser.parse(recognizedTexts, userNote)
            if (parsed.isNutritionOrIngredientText) {
                return@withContext AnalysisOutcome(
                    primaryItem = parsed.foodItem,
                    suggestedAlternatives = emptyList()
                )
            }
        }

        // Whole-food / unlabeled produce matching via image labels + user hint
        val uniqueLabels = recognizedLabels.distinct()
        val matches = catalog.findMatches(
            detectedLabels = uniqueLabels,
            userHint = userNote,
            limit = 6
        )

        val reasonPrefix = when {
            !userNote.isNullOrBlank() && uniqueLabels.isNotEmpty() ->
                "On-device recognition (${uniqueLabels.take(3).joinToString(", ")}) + note:"
            uniqueLabels.isNotEmpty() ->
                "On-device image recognition (${uniqueLabels.take(3).joinToString(", ")}):"
            !userNote.isNullOrBlank() ->
                "Matched on-device from local food catalog:"
            else ->
                "On-device whole food estimate (tap a suggestion below if you want another food):"
        }

        val primary = matches.firstOrNull()?.toFoodItem(
            source = AnalysisSource.ON_DEVICE_VISION,
            matchedReasonPrefix = reasonPrefix
        ) ?: catalog.allEntries().first().toFoodItem(AnalysisSource.ON_DEVICE_VISION)

        val alternatives = matches.drop(1).map { entry ->
            entry.toFoodItem(
                source = AnalysisSource.ON_DEVICE_VISION,
                matchedReasonPrefix = "Selected from on-device whole food catalog:"
            )
        }

        AnalysisOutcome(
            primaryItem = primary,
            suggestedAlternatives = alternatives
        )
    }

    private fun extractOrderedText(visionText: Text): String {
        val lines = visionText.textBlocks
            .flatMap { it.lines }
            .filter { it.text.isNotBlank() && it.boundingBox != null }
        if (lines.isEmpty()) return visionText.text.trim()

        val sorted = lines.sortedWith(
            compareBy<Text.Line> { it.boundingBox!!.centerY() }
                .thenBy { it.boundingBox!!.left }
        )

        val rows = mutableListOf<MutableList<Text.Line>>()
        for (line in sorted) {
            val box = line.boundingBox!!
            val lineHeight = box.height().coerceAtLeast(1)
            val targetRow = rows.lastOrNull()?.takeIf { row ->
                val avgCenterY = row.map { it.boundingBox!!.centerY() }.average()
                val avgHeight = row.map { it.boundingBox!!.height().coerceAtLeast(1) }.average()
                kotlin.math.abs(box.centerY() - avgCenterY) <= minOf(lineHeight.toDouble(), avgHeight) * 0.60
            }
            if (targetRow != null) {
                targetRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        val shortNumericRegex = Regex("""^[\d.,\s/()+\-gGmMkKcCaAlL%]+$""")
        return buildString {
            for (row in rows) {
                row.sortBy { it.boundingBox!!.left }
                append(row.first().text.trim())
                for (i in 1 until row.size) {
                    val prevBox = row[i - 1].boundingBox!!
                    val currTrim = row[i].text.trim()
                    val currBox = row[i].boundingBox!!
                    val gap = currBox.left - prevBox.right
                    val refHeight = maxOf(prevBox.height(), currBox.height()).coerceAtLeast(1)
                    val isShortNumericToken = currTrim.length <= 14 &&
                        currTrim.any { it.isDigit() } &&
                        shortNumericRegex.matches(currTrim)
                    if (gap <= refHeight * 2.2 || (gap <= refHeight * 8.0 && isShortNumericToken)) {
                        append(' ')
                        append(currTrim)
                    } else {
                        append('\n')
                        append(currTrim)
                    }
                }
                append('\n')
            }
        }.trim()
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    companion object {
        private const val TAG = "MlKitOnDeviceVision"
    }
}
