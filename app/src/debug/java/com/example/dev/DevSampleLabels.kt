package com.example.dev

import android.content.Context
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Debug-only helper that reads the exact raw OCR fixture files mounted from repository `test-data/`.
 * Never packaged into `release` builds (see `src/release/java/com/example/dev/DevSampleLabels.kt`).
 */
object DevSampleLabels {

    private val fixtureIds = listOf(
        "innofoods-keto-granola",
        "skotidakis-greek-yogurt-5",
        "fennec-sliced-strawberries"
    )

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private data class FixtureMeta(
        val id: String,
        val displayName: String,
        val shortLabel: String,
        val subtitle: String,
        val photoFiles: List<String>
    )

    fun getPresets(context: Context): List<DevSamplePreset> {
        val adapter = moshi.adapter(FixtureMeta::class.java)
        return fixtureIds.mapNotNull { id ->
            runCatching {
                val json = context.assets.open("$id/expected.json").bufferedReader().use { it.readText() }
                val meta = adapter.fromJson(json) ?: return@mapNotNull null
                DevSamplePreset(
                    id = meta.id,
                    displayName = meta.displayName,
                    shortLabel = meta.shortLabel,
                    subtitle = meta.subtitle,
                    photoFiles = meta.photoFiles
                )
            }.getOrNull()
        }
    }

    fun loadPhotoTexts(context: Context, preset: DevSamplePreset): List<String> {
        return preset.photoFiles.mapNotNull { fileName ->
            runCatching {
                context.assets.open("${preset.id}/$fileName").bufferedReader().use { it.readText() }
            }.getOrNull()
        }
    }
}
