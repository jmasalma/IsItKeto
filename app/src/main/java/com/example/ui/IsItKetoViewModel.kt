package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.ai.ImageDownscaler
import com.example.data.ai.KetoAnalysisRepository
import com.example.data.ai.LiveGeminiVisionRepository
import com.example.data.ai.MissingApiKeyException
import com.example.data.ai.SmartKetoAnalysisRepository
import com.example.data.local.AppDatabase
import com.example.data.ondevice.BundledFoodCatalog
import com.example.data.ondevice.MlKitOnDeviceVisionService
import com.example.data.ondevice.NutritionLabelOcrParser
import com.example.data.preferences.ApiKeyStatus
import com.example.data.preferences.GeminiModelOptions
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.ScanEngineMode
import com.example.data.repository.PantryRepository
import com.example.dev.DevSampleLabels
import com.example.dev.DevSamplePreset
import com.example.model.AnalysisSource
import com.example.model.BowlIngredient
import com.example.model.FoodItem
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SavedBowl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab {
    SCAN,
    PANTRY,
    BUILDER
}

enum class PantryFilter {
    ALL,
    STARRED,
    KETO_FRIENDLY
}

sealed interface KeyTestState {
    data object Idle : KeyTestState
    data object Testing : KeyTestState
    data class Success(val message: String) : KeyTestState
    data class Failure(val message: String) : KeyTestState
}

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data class Analyzing(val statusMessage: String? = null) : ScanUiState
    data object MissingKey : ScanUiState
    data class Result(
        val item: FoodItem,
        val suggestedAlternatives: List<FoodItem> = emptyList()
    ) : ScanUiState
    data class Error(val message: String) : ScanUiState
}

class IsItKetoViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val pantryRepo = PantryRepository(db.ketoDao())
    private val prefsRepo = PreferencesRepository(application)
    private val bundledCatalog = BundledFoodCatalog(application)
    private val onDeviceService = MlKitOnDeviceVisionService(application, bundledCatalog)
    private val geminiRepo = LiveGeminiVisionRepository(prefsRepo)
    private val aiRepository: KetoAnalysisRepository = SmartKetoAnalysisRepository(
        preferencesRepository = prefsRepo,
        onDeviceVisionService = onDeviceService,
        geminiVisionRepository = geminiRepo
    )

    val devSamplePresets: List<DevSamplePreset> = if (BuildConfig.DEBUG) {
        DevSampleLabels.getPresets(application)
    } else {
        emptyList()
    }

    private val _activeTab = MutableStateFlow(AppTab.SCAN)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    val dailyNetCarbTargetG: StateFlow<Int> = prefsRepo.dailyNetCarbTargetG
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 20)

    val apiKeyStatus: StateFlow<ApiKeyStatus> = prefsRepo.apiKeyStatus
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            prefsRepo.resolveApiKeyStatus(null)
        )

    val scanEngineMode: StateFlow<ScanEngineMode> = prefsRepo.scanEngineMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScanEngineMode.AUTO)

    val userGeminiApiKey: StateFlow<String?> = prefsRepo.userGeminiApiKey
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedGeminiModel: StateFlow<String> = prefsRepo.selectedGeminiModel
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GeminiModelOptions.MODEL_3_8_FLASH)

    val autoFallbackEnabled: StateFlow<Boolean> = prefsRepo.autoFallbackEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val aiDisclosureAcknowledged: StateFlow<Boolean> = prefsRepo.aiDisclosureAcknowledged
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _showAiDisclosureDialog = MutableStateFlow(false)
    val showAiDisclosureDialog: StateFlow<Boolean> = _showAiDisclosureDialog.asStateFlow()

    private val _isSettingsOpen = MutableStateFlow(false)
    val isSettingsOpen: StateFlow<Boolean> = _isSettingsOpen.asStateFlow()

    private val _keyTestState = MutableStateFlow<KeyTestState>(KeyTestState.Idle)
    val keyTestState: StateFlow<KeyTestState> = _keyTestState.asStateFlow()
    private var keyTestJob: Job? = null

    val allItems: StateFlow<List<FoodItem>> = pantryRepo.allItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedBowls: StateFlow<List<SavedBowl>> = pantryRepo.savedBowls
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Scan state (URIs stay strictly in memory and are cleared immediately after analysis)
    private val _selectedPhotos = MutableStateFlow<List<Uri>>(emptyList())
    val selectedPhotos: StateFlow<List<Uri>> = _selectedPhotos.asStateFlow()

    private val _scanNote = MutableStateFlow("")
    val scanNote: StateFlow<String> = _scanNote.asStateFlow()

    private val _scanState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val scanState: StateFlow<ScanUiState> = _scanState.asStateFlow()

    private val _resultPortionLabel = MutableStateFlow("100g")
    val resultPortionLabel: StateFlow<String> = _resultPortionLabel.asStateFlow()

    private val _resultGrams = MutableStateFlow(100.0)
    val resultGrams: StateFlow<Double> = _resultGrams.asStateFlow()

    // Pantry filter & inspection
    private val _pantryFilter = MutableStateFlow(PantryFilter.ALL)
    val pantryFilter: StateFlow<PantryFilter> = _pantryFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredPantryItems: StateFlow<List<FoodItem>> = combine(
        allItems,
        _pantryFilter,
        _searchQuery
    ) { items, filter, query ->
        val trimmed = query.trim().lowercase()
        items.filter { item ->
            val matchesFilter = when (filter) {
                PantryFilter.ALL -> true
                PantryFilter.STARRED -> item.isStarred
                PantryFilter.KETO_FRIENDLY -> item.verdict == KetoVerdict.KETO_FRIENDLY
            }
            val matchesQuery = trimmed.isEmpty() ||
                item.itemName.lowercase().contains(trimmed) ||
                item.verdictReason.lowercase().contains(trimmed)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _inspectedItemId = MutableStateFlow<String?>(null)
    val inspectedItem: StateFlow<FoodItem?> = combine(allItems, _inspectedItemId) { items, id ->
        if (id == null) null else items.find { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Meal / Bowl builder state
    private val _bowlIngredients = MutableStateFlow<List<BowlIngredient>>(emptyList())
    val bowlIngredients: StateFlow<List<BowlIngredient>> = _bowlIngredients.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    fun selectTab(tab: AppTab) {
        _activeTab.value = tab
    }

    fun openSettings() {
        _isSettingsOpen.value = true
    }

    fun closeSettings() {
        clearKeyTestState()
        _isSettingsOpen.value = false
    }

    fun clearKeyTestState() {
        keyTestJob?.cancel()
        keyTestJob = null
        _keyTestState.value = KeyTestState.Idle
    }

    fun testGeminiConnection(candidateKey: String) {
        val cleaned = candidateKey.filterNot { it.isWhitespace() }
        val effectiveKey = cleaned.ifEmpty {
            when (val status = apiKeyStatus.value) {
                is ApiKeyStatus.UserKey -> status.key
                is ApiKeyStatus.BuildConfigFallback -> status.key
                ApiKeyStatus.Missing -> ""
            }
        }
        if (effectiveKey.isEmpty()) {
            _keyTestState.value = KeyTestState.Failure("Enter or save a Gemini API key first.")
            return
        }
        val modelId = selectedGeminiModel.value
        keyTestJob?.cancel()
        _keyTestState.value = KeyTestState.Testing
        keyTestJob = viewModelScope.launch {
            val result = geminiRepo.testApiKeyConnection(effectiveKey, modelId)
            _keyTestState.value = result.fold(
                onSuccess = { KeyTestState.Success(it) },
                onFailure = { KeyTestState.Failure(it.localizedMessage ?: "Connection test failed.") }
            )
        }
    }

    fun setScanEngineMode(mode: ScanEngineMode) {
        viewModelScope.launch {
            prefsRepo.setScanEngineMode(mode)
            if (_scanState.value is ScanUiState.MissingKey && mode != ScanEngineMode.GEMINI_BYOK) {
                _scanState.value = ScanUiState.Idle
            }
        }
    }

    fun switchToOnDeviceMode() {
        setScanEngineMode(ScanEngineMode.ON_DEVICE)
        _scanState.value = ScanUiState.Idle
        _statusBanner.value = "Switched to $0 Offline On-Device Mode."
    }

    fun saveApiKey(rawKey: String) {
        clearKeyTestState()
        viewModelScope.launch {
            prefsRepo.saveUserGeminiApiKey(rawKey)
            if (_scanState.value is ScanUiState.MissingKey) {
                _scanState.value = ScanUiState.Idle
            }
            _statusBanner.value = "Gemini API key saved securely on-device."
        }
    }

    fun clearApiKey() {
        clearKeyTestState()
        viewModelScope.launch {
            prefsRepo.clearUserGeminiApiKey()
            _statusBanner.value = "Removed saved Gemini API key."
        }
    }

    fun selectGeminiModel(modelId: String) {
        clearKeyTestState()
        viewModelScope.launch {
            prefsRepo.setSelectedGeminiModel(modelId)
        }
    }

    fun setAutoFallback(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoFallbackEnabled(enabled)
        }
    }

    fun updateDailyTarget(targetG: Int) {
        viewModelScope.launch {
            prefsRepo.setDailyNetCarbTargetG(targetG.coerceIn(0, 100))
        }
    }

    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val combined = (_selectedPhotos.value + uris).distinct().take(4)
        _selectedPhotos.value = combined
        if (_scanState.value is ScanUiState.Error || _scanState.value is ScanUiState.MissingKey) {
            _scanState.value = ScanUiState.Idle
        }
    }

    fun removePhoto(uri: Uri) {
        _selectedPhotos.value = _selectedPhotos.value.filterNot { it == uri }
    }

    fun updateScanNote(note: String) {
        _scanNote.value = note
    }

    fun dismissAiDisclosure() {
        _showAiDisclosureDialog.value = false
    }

    fun confirmAiDisclosureAndAnalyze(context: Context) {
        _showAiDisclosureDialog.value = false
        viewModelScope.launch {
            prefsRepo.setAiDisclosureAcknowledged(true)
            runAnalysisInternal(context)
        }
    }

    fun analyzeSelectedPhotos(context: Context) {
        val uris = _selectedPhotos.value
        val note = _scanNote.value.trim().ifEmpty { null }
        if (uris.isEmpty() && note == null) {
            _scanState.value = ScanUiState.Error("Attach at least one food/label photo or type a food name to check.")
            return
        }

        viewModelScope.launch {
            val usesCloud = aiRepository.willUseCloudGemini()
            if (usesCloud && apiKeyStatus.value is ApiKeyStatus.Missing) {
                _scanState.value = ScanUiState.MissingKey
                return@launch
            }
            if (usesCloud && !aiDisclosureAcknowledged.value) {
                _showAiDisclosureDialog.value = true
                return@launch
            }
            runAnalysisInternal(context)
        }
    }

    fun quickLookupBundledFood(query: String) {
        viewModelScope.launch {
            _scanState.value = ScanUiState.Analyzing()
            val matches = bundledCatalog.findMatches(detectedLabels = emptyList(), userHint = query, limit = 6)
            val primary = matches.firstOrNull()?.toFoodItem(
                source = AnalysisSource.ON_DEVICE_VISION,
                matchedReasonPrefix = "On-device whole food lookup:"
            )
            if (primary != null) {
                pantryRepo.saveItem(primary)
                applyDefaultPortionForResult(primary)
                val alts = matches.drop(1).map {
                    it.toFoodItem(
                        source = AnalysisSource.ON_DEVICE_VISION,
                        matchedReasonPrefix = "Selected from on-device catalog:"
                    )
                }
                _scanState.value = ScanUiState.Result(primary, alts)
            } else {
                _scanState.value = ScanUiState.Error("No matching staple found.")
            }
        }
    }

    fun loadDevSampleLabel(preset: DevSamplePreset) {
        if (!BuildConfig.DEBUG) return
        viewModelScope.launch {
            _scanState.value = ScanUiState.Analyzing()
            val photoTexts = withContext(Dispatchers.IO) {
                DevSampleLabels.loadPhotoTexts(getApplication(), preset)
            }
            if (photoTexts.isEmpty()) {
                _scanState.value = ScanUiState.Error("Could not load dev sample fixture: ${preset.id}.")
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                NutritionLabelOcrParser.parse(photoTexts, userHint = null)
            }
            val item = parsed.foodItem.copy(isSampleResponse = true)
            pantryRepo.saveItem(item)
            applyDefaultPortionForResult(item)
            _scanState.value = ScanUiState.Result(item = item)
            _statusBanner.value = "Loaded sample: ${preset.shortLabel} (${photoTexts.size} OCR fixtures)"
        }
    }

    fun switchResultAlternative(alternative: FoodItem) {
        val current = _scanState.value as? ScanUiState.Result ?: return
        val previous = current.item
        viewModelScope.launch {
            if (!previous.isStarred) {
                pantryRepo.deleteItem(previous.id)
            }
            pantryRepo.saveItem(alternative)
            applyDefaultPortionForResult(alternative)
            val updatedAlts = (listOf(previous) + current.suggestedAlternatives.filterNot { it.id == alternative.id })
                .distinctBy { it.itemName }
                .take(5)
            _scanState.value = ScanUiState.Result(alternative, updatedAlts)
        }
    }

    private suspend fun runAnalysisInternal(context: Context) {
        val uris = _selectedPhotos.value
        val note = _scanNote.value.trim().ifEmpty { null }
        _scanState.value = ScanUiState.Analyzing()
        var compressed: List<ByteArray> = emptyList()
        try {
            val usesCloud = aiRepository.willUseCloudGemini()
            val maxDim = if (usesCloud) ImageDownscaler.CLOUD_MAX_DIMENSION else ImageDownscaler.ON_DEVICE_OCR_MAX_DIMENSION
            val quality = if (usesCloud) ImageDownscaler.CLOUD_JPEG_QUALITY else ImageDownscaler.ON_DEVICE_OCR_JPEG_QUALITY
            compressed = uris.mapNotNull { uri ->
                ImageDownscaler.compressToJpegBytes(context, uri, maxDim, quality)
            }
            if (uris.isNotEmpty() && compressed.isEmpty()) {
                _scanState.value = ScanUiState.Error("Could not read the selected image(s). Please try another photo.")
                return
            }

            val outcome = aiRepository.analyzeFoodPhotos(
                compressedJpegs = compressed,
                userNote = note,
                onStatusUpdate = { status ->
                    _scanState.value = ScanUiState.Analyzing(status)
                }
            )

            // Immediately discard temporary images from memory & cache
            _selectedPhotos.value = emptyList()
            _scanNote.value = ""
            ImageDownscaler.cleanupTempCache(context)

            // Save text-only JSON item into Room History
            pantryRepo.saveItem(outcome.primaryItem)
            applyDefaultPortionForResult(outcome.primaryItem)
            _scanState.value = ScanUiState.Result(
                item = outcome.primaryItem,
                suggestedAlternatives = outcome.suggestedAlternatives
            )
        } catch (_: MissingApiKeyException) {
            _scanState.value = ScanUiState.MissingKey
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _scanState.value = ScanUiState.Error(e.localizedMessage ?: "Analysis failed. Please try again.")
        } finally {
            // Zero out byte arrays from memory regardless of outcome
            compressed.forEach { it.fill(0) }
        }
    }

    private fun applyDefaultPortionForResult(item: FoodItem) {
        val preferred = item.portionPresets.firstOrNull()
            ?: PortionPreset("100g", 100.0)
        _resultPortionLabel.value = preferred.label
        _resultGrams.value = preferred.grams
    }

    fun selectResultPortion(label: String, grams: Double) {
        _resultPortionLabel.value = label
        _resultGrams.value = grams.coerceAtLeast(0.0)
    }

    fun clearScanResult() {
        _scanState.value = ScanUiState.Idle
    }

    fun toggleStar(item: FoodItem) {
        viewModelScope.launch {
            val newStarred = !item.isStarred
            pantryRepo.setStarred(item.id, newStarred)
            val currentResult = _scanState.value as? ScanUiState.Result
            if (currentResult?.item?.id == item.id) {
                _scanState.value = currentResult.copy(item = currentResult.item.copy(isStarred = newStarred))
            }
        }
    }

    fun updateItem(item: FoodItem) {
        viewModelScope.launch {
            pantryRepo.saveItem(item)
            val currentResult = _scanState.value as? ScanUiState.Result
            if (currentResult?.item?.id == item.id) {
                val prevAudit = currentResult.item.ingredientsAudit
                val newAudit = item.ingredientsAudit
                val servingChanged = (!prevAudit.isNormalizedTo100g && newAudit.isNormalizedTo100g) ||
                    (newAudit.servingSizeGrams != null && newAudit.servingSizeGrams != prevAudit.servingSizeGrams)
                if (servingChanged) {
                    applyDefaultPortionForResult(item)
                }
                _scanState.value = currentResult.copy(item = item)
            }
        }
    }

    fun deleteItem(itemId: String) {
        viewModelScope.launch {
            pantryRepo.deleteItem(itemId)
            if (_inspectedItemId.value == itemId) {
                _inspectedItemId.value = null
            }
            val currentResult = _scanState.value as? ScanUiState.Result
            if (currentResult?.item?.id == itemId) {
                _scanState.value = ScanUiState.Idle
            }
        }
    }

    fun setPantryFilter(filter: PantryFilter) {
        _pantryFilter.value = filter
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun inspectItem(itemId: String?) {
        _inspectedItemId.value = itemId
    }

    fun loadStarterStaples() {
        viewModelScope.launch {
            pantryRepo.loadStarterPantryStaples()
            _statusBanner.value = "Loaded starter keto pantry staples."
        }
    }

    fun addToBowl(
        item: FoodItem,
        navigateToBuilder: Boolean = false,
        preferredLabel: String? = null,
        preferredGrams: Double? = null
    ) {
        val chosenLabel: String
        val chosenGrams: Double
        if (!preferredLabel.isNullOrBlank() && preferredGrams != null && preferredGrams > 0.0) {
            chosenLabel = preferredLabel
            chosenGrams = preferredGrams
        } else {
            val defaultPreset = item.portionPresets.firstOrNull { "serving" in it.label.lowercase() }
                ?: item.portionPresets.firstOrNull()
                ?: PortionPreset("100g", 100.0)
            chosenLabel = defaultPreset.label
            chosenGrams = defaultPreset.grams
        }
        val ingredient = BowlIngredient(
            foodItemId = item.id,
            foodNameSnapshot = item.itemName,
            per100gSnapshot = item.per100g,
            portionPresetsSnapshot = item.portionPresets.ifEmpty {
                listOf(PortionPreset("100g", 100.0))
            },
            selectedLabel = chosenLabel,
            grams = chosenGrams
        )
        _bowlIngredients.value = _bowlIngredients.value + ingredient
        _statusBanner.value = "Added ${item.itemName} to Meal Builder."
        if (navigateToBuilder) {
            _activeTab.value = AppTab.BUILDER
        }
    }

    fun addQuickManualToBowl(
        name: String,
        grams: Double,
        netCarbsG: Double,
        proteinG: Double,
        fatG: Double,
        calories: Double
    ) {
        val safeGrams = grams.coerceAtLeast(1.0)
        val factor = 100.0 / safeGrams
        val per100 = Per100gMacros(
            calories = calories * factor,
            totalCarbsG = netCarbsG * factor,
            dietaryFiberG = 0.0,
            totalSugarsG = 0.0,
            addedSugarsG = 0.0,
            zeroImpactSugarAlcoholsG = 0.0,
            partialImpactSugarAlcoholsG = 0.0,
            netCarbsG = netCarbsG * factor,
            proteinG = proteinG * factor,
            fatG = fatG * factor
        )
        val presets = listOf(
            PortionPreset("${safeGrams.toInt()}g serving", safeGrams),
            PortionPreset("100g", 100.0)
        )
        val ingredient = BowlIngredient(
            foodItemId = "manual-${System.currentTimeMillis()}",
            foodNameSnapshot = name.trim(),
            per100gSnapshot = per100,
            portionPresetsSnapshot = presets,
            selectedLabel = presets.first().label,
            grams = safeGrams
        )
        _bowlIngredients.value = _bowlIngredients.value + ingredient
        _statusBanner.value = "Added $name to Meal Builder."
    }

    fun updateBowlIngredientPortion(ingredientId: String, label: String, grams: Double) {
        _bowlIngredients.value = _bowlIngredients.value.map { ing ->
            if (ing.id == ingredientId) {
                ing.copy(selectedLabel = label, grams = grams.coerceAtLeast(0.0))
            } else {
                ing
            }
        }
    }

    fun removeBowlIngredient(ingredientId: String) {
        _bowlIngredients.value = _bowlIngredients.value.filterNot { it.id == ingredientId }
    }

    fun clearBowl() {
        _bowlIngredients.value = emptyList()
    }

    fun saveCurrentBowl(name: String) {
        val trimmed = name.trim()
        val items = _bowlIngredients.value
        if (trimmed.isEmpty() || items.isEmpty()) return
        viewModelScope.launch {
            pantryRepo.saveBowl(
                SavedBowl(
                    name = trimmed,
                    ingredients = items
                )
            )
            _statusBanner.value = "Saved bowl \"$trimmed\"."
        }
    }

    fun loadSavedBowl(bowl: SavedBowl) {
        _bowlIngredients.value = bowl.ingredients
        _activeTab.value = AppTab.BUILDER
        _statusBanner.value = "Loaded \"${bowl.name}\"."
    }

    fun deleteSavedBowl(bowlId: String) {
        viewModelScope.launch {
            pantryRepo.deleteBowl(bowlId)
        }
    }

    suspend fun exportBackupJson(): String {
        return pantryRepo.exportBackupJson(dailyNetCarbTargetG.value)
    }

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            val result = pantryRepo.importBackupJson(json)
            result.onSuccess { backup ->
                prefsRepo.setDailyNetCarbTargetG(backup.dailyNetCarbTargetG)
                _statusBanner.value = "Imported ${backup.items.size} items and ${backup.savedBowls.size} bowls."
            }.onFailure { err ->
                _statusBanner.value = "Import failed: ${err.localizedMessage ?: "Invalid JSON"}"
            }
        }
    }

    fun dismissStatusBanner() {
        _statusBanner.value = null
    }
}
