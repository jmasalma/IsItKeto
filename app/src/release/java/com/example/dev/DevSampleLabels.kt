package com.example.dev

import android.content.Context

/**
 * Release no-op stub. Sample label fixtures and UI are excluded from production builds.
 */
object DevSampleLabels {
    fun getPresets(context: Context): List<DevSamplePreset> = emptyList()
    fun loadPhotoTexts(context: Context, preset: DevSamplePreset): List<String> = emptyList()
}
