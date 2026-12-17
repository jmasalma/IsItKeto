package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.preferences.ApiKeyStatus
import com.example.data.preferences.ScanEngineMode
import com.example.ui.AppTab
import com.example.ui.IsItKetoViewModel
import com.example.ui.components.DailyTargetHeader
import com.example.ui.components.KetoIcons
import com.example.ui.components.SettingsDialog
import com.example.ui.screens.MealBuilderScreen
import com.example.ui.screens.PantryScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.theme.IsItKetoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IsItKetoTheme {
                IsItKetoApp()
            }
        }
    }
}

@Composable
fun IsItKetoApp(
    viewModel: IsItKetoViewModel = viewModel()
) {
    val context = LocalContext.current
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val dailyTargetG by viewModel.dailyNetCarbTargetG.collectAsStateWithLifecycle()
    val scanEngineMode by viewModel.scanEngineMode.collectAsStateWithLifecycle()
    val apiKeyStatus by viewModel.apiKeyStatus.collectAsStateWithLifecycle()
    val userGeminiApiKey by viewModel.userGeminiApiKey.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedGeminiModel.collectAsStateWithLifecycle()
    val autoFallbackEnabled by viewModel.autoFallbackEnabled.collectAsStateWithLifecycle()
    val showAiDisclosureDialog by viewModel.showAiDisclosureDialog.collectAsStateWithLifecycle()
    val isSettingsOpen by viewModel.isSettingsOpen.collectAsStateWithLifecycle()
    val keyTestState by viewModel.keyTestState.collectAsStateWithLifecycle()

    val allItems by viewModel.allItems.collectAsStateWithLifecycle()
    val filteredPantryItems by viewModel.filteredPantryItems.collectAsStateWithLifecycle()
    val pantryFilter by viewModel.pantryFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val inspectedItem by viewModel.inspectedItem.collectAsStateWithLifecycle()
    val selectedPhotos by viewModel.selectedPhotos.collectAsStateWithLifecycle()
    val scanNote by viewModel.scanNote.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val resultPortionLabel by viewModel.resultPortionLabel.collectAsStateWithLifecycle()
    val resultGrams by viewModel.resultGrams.collectAsStateWithLifecycle()
    val bowlIngredients by viewModel.bowlIngredients.collectAsStateWithLifecycle()
    val savedBowls by viewModel.savedBowls.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val message = statusBanner
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissStatusBanner()
        }
    }

    if (activeTab != AppTab.SCAN) {
        BackHandler {
            viewModel.selectTab(AppTab.SCAN)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            DailyTargetHeader(
                dailyTargetG = dailyTargetG,
                showSettingsAlertBadge = scanEngineMode == ScanEngineMode.GEMINI_BYOK && apiKeyStatus is ApiKeyStatus.Missing,
                onTargetChange = viewModel::updateDailyTarget,
                onOpenSettings = viewModel::openSettings
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = activeTab == AppTab.SCAN,
                    onClick = { viewModel.selectTab(AppTab.SCAN) },
                    icon = {
                        Icon(
                            imageVector = if (activeTab == AppTab.SCAN) KetoIcons.CameraFilled() else KetoIcons.CameraOutlined(),
                            contentDescription = stringResource(R.string.nav_scan)
                        )
                    },
                    label = { Text(stringResource(R.string.nav_scan)) },
                    modifier = Modifier.testTag("nav_tab_scan")
                )
                NavigationBarItem(
                    selected = activeTab == AppTab.PANTRY,
                    onClick = { viewModel.selectTab(AppTab.PANTRY) },
                    icon = {
                        Icon(
                            imageVector = if (activeTab == AppTab.PANTRY) KetoIcons.KitchenFilled() else KetoIcons.KitchenOutlined(),
                            contentDescription = stringResource(R.string.nav_pantry)
                        )
                    },
                    label = { Text(stringResource(R.string.nav_pantry)) },
                    modifier = Modifier.testTag("nav_tab_pantry")
                )
                NavigationBarItem(
                    selected = activeTab == AppTab.BUILDER,
                    onClick = { viewModel.selectTab(AppTab.BUILDER) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (bowlIngredients.isNotEmpty()) {
                                    Badge {
                                        Text("${bowlIngredients.size}")
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = KetoIcons.Restaurant(),
                                contentDescription = stringResource(R.string.nav_builder)
                            )
                        }
                    },
                    label = { Text(stringResource(R.string.nav_builder)) },
                    modifier = Modifier.testTag("nav_tab_builder")
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeTab) {
                AppTab.SCAN -> ScanScreen(
                    scanEngineMode = scanEngineMode,
                    apiKeyStatus = apiKeyStatus,
                    selectedModel = selectedModel,
                    selectedPhotos = selectedPhotos,
                    scanNote = scanNote,
                    scanState = scanState,
                    dailyTargetG = dailyTargetG,
                    resultPortionLabel = resultPortionLabel,
                    resultGrams = resultGrams,
                    onOpenSettings = viewModel::openSettings,
                    onSwitchToOnDevice = viewModel::switchToOnDeviceMode,
                    onAddPhotos = viewModel::addPhotos,
                    onRemovePhoto = viewModel::removePhoto,
                    onUpdateScanNote = viewModel::updateScanNote,
                    onAnalyzeClick = { viewModel.analyzeSelectedPhotos(context) },
                    onQuickLookupFood = viewModel::quickLookupBundledFood,
                    onSwitchAlternative = viewModel::switchResultAlternative,
                    onSelectPortion = viewModel::selectResultPortion,
                    onToggleStar = viewModel::toggleStar,
                    onAddToBowl = {
                        viewModel.addToBowl(
                            item = it,
                            navigateToBuilder = false,
                            preferredLabel = resultPortionLabel,
                            preferredGrams = resultGrams
                        )
                    },
                    onUpdateItem = viewModel::updateItem,
                    onClearResult = viewModel::clearScanResult,
                    devSamplePresets = viewModel.devSamplePresets,
                    onLoadDevSample = if (BuildConfig.DEBUG) viewModel::loadDevSampleLabel else null
                )

                AppTab.PANTRY -> PantryScreen(
                    items = filteredPantryItems,
                    totalCount = allItems.size,
                    dailyTargetG = dailyTargetG,
                    filter = pantryFilter,
                    searchQuery = searchQuery,
                    inspectedItem = inspectedItem,
                    onSelectFilter = viewModel::setPantryFilter,
                    onSearchChange = viewModel::updateSearchQuery,
                    onToggleStar = viewModel::toggleStar,
                    onDeleteItem = viewModel::deleteItem,
                    onInspectItem = viewModel::inspectItem,
                    onUpdateItem = viewModel::updateItem,
                    onAddToBowl = { viewModel.addToBowl(it, navigateToBuilder = false) },
                    onLoadStarters = viewModel::loadStarterStaples,
                    onExportJson = viewModel::exportBackupJson,
                    onImportJson = viewModel::importBackupJson
                )

                AppTab.BUILDER -> MealBuilderScreen(
                    bowlIngredients = bowlIngredients,
                    availableItems = allItems,
                    savedBowls = savedBowls,
                    dailyTargetG = dailyTargetG,
                    onAddFromPantry = { viewModel.addToBowl(it, navigateToBuilder = false) },
                    onAddQuickManual = viewModel::addQuickManualToBowl,
                    onUpdatePortion = viewModel::updateBowlIngredientPortion,
                    onRemoveIngredient = viewModel::removeBowlIngredient,
                    onClearBowl = viewModel::clearBowl,
                    onSaveBowl = viewModel::saveCurrentBowl,
                    onLoadSavedBowl = viewModel::loadSavedBowl,
                    onDeleteSavedBowl = viewModel::deleteSavedBowl,
                    onLoadStarters = viewModel::loadStarterStaples
                )
            }
        }
    }

    if (showAiDisclosureDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAiDisclosure,
            title = { Text(stringResource(R.string.ai_disclosure_title)) },
            text = {
                Text(
                    text = stringResource(R.string.ai_disclosure_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmAiDisclosureAndAnalyze(context) },
                    modifier = Modifier.testTag("ai_disclosure_continue_button")
                ) {
                    Text("Continue & Scan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissAiDisclosure,
                    modifier = Modifier.testTag("ai_disclosure_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (isSettingsOpen) {
        SettingsDialog(
            scanEngineMode = scanEngineMode,
            apiKeyStatus = apiKeyStatus,
            currentUserKey = userGeminiApiKey,
            selectedModel = selectedModel,
            autoFallbackEnabled = autoFallbackEnabled,
            keyTestState = keyTestState,
            onSelectScanEngineMode = viewModel::setScanEngineMode,
            onSaveApiKey = viewModel::saveApiKey,
            onClearApiKey = viewModel::clearApiKey,
            onTestApiKey = viewModel::testGeminiConnection,
            onClearKeyTestState = viewModel::clearKeyTestState,
            onSelectModel = viewModel::selectGeminiModel,
            onToggleAutoFallback = viewModel::setAutoFallback,
            onDismiss = viewModel::closeSettings
        )
    }
}
