package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ketoPrefsDataStore by preferencesDataStore(name = "isitketo_prefs")

sealed interface ApiKeyStatus {
    data class UserKey(val key: String) : ApiKeyStatus
    data class BuildConfigFallback(val key: String) : ApiKeyStatus
    data object Missing : ApiKeyStatus
}

enum class ScanEngineMode {
    AUTO,
    ON_DEVICE,
    GEMINI_BYOK
}

object GeminiModelOptions {
    const val MODEL_3_8_FLASH = "gemini-3.8-flash"
    const val MODEL_3_6_FLASH = "gemini-3.6-flash"
    const val MODEL_3_5_FLASH_LITE = "gemini-3.5-flash-lite"

    val supportedModels = listOf(
        MODEL_3_8_FLASH to "Gemini 3.8 Flash (Default • Best accuracy)",
        MODEL_3_6_FLASH to "Gemini 3.6 Flash (Free-tier alternative)",
        MODEL_3_5_FLASH_LITE to "Gemini 3.5 Flash-Lite (Fastest • Highest free quota)"
    )
}

class PreferencesRepository(private val context: Context) {
    private val dailyTargetKey = intPreferencesKey("daily_net_carb_target_g")
    private val encryptedUserApiKey = stringPreferencesKey("encrypted_user_gemini_api_key")
    private val selectedModelKey = stringPreferencesKey("selected_gemini_model")
    private val autoFallbackKey = booleanPreferencesKey("auto_fallback_free_tier")
    private val aiDisclosureKey = booleanPreferencesKey("ai_disclosure_acknowledged")
    private val scanEngineModeKey = stringPreferencesKey("scan_engine_mode")

    val dailyNetCarbTargetG: Flow<Int> = context.ketoPrefsDataStore.data.map { prefs ->
        (prefs[dailyTargetKey] ?: 20).coerceIn(0, 100)
    }

    val userGeminiApiKey: Flow<String?> = context.ketoPrefsDataStore.data.map { prefs ->
        val encrypted = prefs[encryptedUserApiKey] ?: return@map null
        KeyStoreCryptoHelper.decrypt(encrypted)
            ?.filterNot { it.isWhitespace() }
            ?.takeIf { it.isNotEmpty() }
    }

    val selectedGeminiModel: Flow<String> = context.ketoPrefsDataStore.data.map { prefs ->
        prefs[selectedModelKey]?.takeIf { model ->
            GeminiModelOptions.supportedModels.any { it.first == model }
        } ?: GeminiModelOptions.MODEL_3_8_FLASH
    }

    val autoFallbackEnabled: Flow<Boolean> = context.ketoPrefsDataStore.data.map { prefs ->
        prefs[autoFallbackKey] ?: true
    }

    val aiDisclosureAcknowledged: Flow<Boolean> = context.ketoPrefsDataStore.data.map { prefs ->
        prefs[aiDisclosureKey] ?: false
    }

    val scanEngineMode: Flow<ScanEngineMode> = context.ketoPrefsDataStore.data.map { prefs ->
        runCatching {
            prefs[scanEngineModeKey]?.let { ScanEngineMode.valueOf(it) }
        }.getOrNull() ?: ScanEngineMode.AUTO
    }

    val apiKeyStatus: Flow<ApiKeyStatus> = userGeminiApiKey.map { userKey ->
        resolveApiKeyStatus(userKey)
    }

    fun resolveApiKeyStatus(userKey: String?): ApiKeyStatus {
        val cleanedUser = userKey?.filterNot { it.isWhitespace() }.orEmpty()
        if (cleanedUser.isNotEmpty()) {
            return ApiKeyStatus.UserKey(cleanedUser)
        }
        val buildKey = BuildConfig.GEMINI_API_KEY.filterNot { it.isWhitespace() }
        if (buildKey.isNotEmpty() && buildKey != "MY_GEMINI_API_KEY") {
            return ApiKeyStatus.BuildConfigFallback(buildKey)
        }
        return ApiKeyStatus.Missing
    }

    suspend fun setDailyNetCarbTargetG(targetG: Int) {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs[dailyTargetKey] = targetG.coerceIn(0, 100)
        }
    }

    suspend fun saveUserGeminiApiKey(rawKey: String) {
        val trimmed = rawKey.filterNot { it.isWhitespace() }
        context.ketoPrefsDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(encryptedUserApiKey)
            } else {
                val encrypted = KeyStoreCryptoHelper.encrypt(trimmed)
                if (encrypted != null) {
                    prefs[encryptedUserApiKey] = encrypted
                }
            }
        }
    }

    suspend fun clearUserGeminiApiKey() {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs.remove(encryptedUserApiKey)
        }
    }

    suspend fun setSelectedGeminiModel(modelId: String) {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs[selectedModelKey] = modelId
        }
    }

    suspend fun setAutoFallbackEnabled(enabled: Boolean) {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs[autoFallbackKey] = enabled
        }
    }

    suspend fun setAiDisclosureAcknowledged(acknowledged: Boolean) {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs[aiDisclosureKey] = acknowledged
        }
    }

    suspend fun setScanEngineMode(mode: ScanEngineMode) {
        context.ketoPrefsDataStore.edit { prefs ->
            prefs[scanEngineModeKey] = mode.name
        }
    }
}
