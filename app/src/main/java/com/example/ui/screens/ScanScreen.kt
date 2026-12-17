package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.data.preferences.ApiKeyStatus
import com.example.data.preferences.ScanEngineMode
import com.example.dev.DevSamplePreset
import com.example.model.FoodItem
import com.example.ui.ScanUiState
import com.example.ui.components.InteractiveResultCard
import com.example.ui.components.KetoIcons
import com.example.ui.theme.LocalKetoColors
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScanScreen(
    scanEngineMode: ScanEngineMode,
    apiKeyStatus: ApiKeyStatus,
    selectedModel: String,
    selectedPhotos: List<Uri>,
    scanNote: String,
    scanState: ScanUiState,
    dailyTargetG: Int,
    resultPortionLabel: String,
    resultGrams: Double,
    onOpenSettings: () -> Unit,
    onSwitchToOnDevice: () -> Unit,
    onAddPhotos: (List<Uri>) -> Unit,
    onRemovePhoto: (Uri) -> Unit,
    onUpdateScanNote: (String) -> Unit,
    onAnalyzeClick: () -> Unit,
    onQuickLookupFood: (String) -> Unit,
    onSwitchAlternative: (FoodItem) -> Unit,
    onSelectPortion: (String, Double) -> Unit,
    onToggleStar: (FoodItem) -> Unit,
    onAddToBowl: (FoodItem) -> Unit,
    onUpdateItem: (FoodItem) -> Unit,
    onClearResult: () -> Unit,
    devSamplePresets: List<DevSamplePreset> = emptyList(),
    onLoadDevSample: ((DevSamplePreset) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ketoColors = LocalKetoColors.current
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }

    val usesCloudGemini = when (scanEngineMode) {
        ScanEngineMode.ON_DEVICE -> false
        ScanEngineMode.GEMINI_BYOK -> true
        ScanEngineMode.AUTO -> apiKeyStatus !is ApiKeyStatus.Missing
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            onAddPhotos(listOf(uri))
        }
        pendingCameraUri = null
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionNotice = null
            val uri = createTempCaptureUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            permissionNotice = context.getString(R.string.scan_camera_permission_denied)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddPhotos(uris)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (scanState !is ScanUiState.Result) {
                item {
                    if (scanState is ScanUiState.MissingKey) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = ketoColors.moderateBg,
                            border = BorderStroke(1.dp, ketoColors.moderateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = KetoIcons.Key(),
                                        contentDescription = null,
                                        tint = ketoColors.moderateFg,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Enhanced AI Mode Selected (No Key Yet)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "You selected Gemini BYOK-only mode without a saved key. Switch to $0 Offline On-Device Mode right now, or paste a free Google AI Studio key in Settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onSwitchToOnDevice,
                                        modifier = Modifier.testTag("missing_key_use_on_device_button")
                                    ) {
                                        Text("Use On-Device Mode ($0)")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenSettings,
                                        modifier = Modifier.testTag("missing_key_open_settings_button")
                                    ) {
                                        Text("Add Key in Settings")
                                    }
                                }
                            }
                        }
                    } else {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (usesCloudGemini) MaterialTheme.colorScheme.primaryContainer else ketoColors.ketoBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (usesCloudGemini) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else ketoColors.ketoBorder
                                ),
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onOpenSettings() }
                                    .testTag("scan_engine_status_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (usesCloudGemini) KetoIcons.AutoAwesome() else KetoIcons.PhoneAndroid(),
                                        contentDescription = null,
                                        tint = if (usesCloudGemini) MaterialTheme.colorScheme.primary else ketoColors.ketoFg,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (usesCloudGemini) {
                                            "Enhanced AI (Gemini) • $selectedModel • $0 Free Tier"
                                        } else {
                                            "On-Device Mode ($0 • Offline OCR & Vision)"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (usesCloudGemini) MaterialTheme.colorScheme.primary else ketoColors.ketoFg
                                    )
                                }
                            }

                            if (!usesCloudGemini) {
                                TextButton(
                                    onClick = onOpenSettings,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .align(Alignment.CenterVertically)
                                        .testTag("optional_gemini_key_button")
                                ) {
                                    Text(
                                        text = "Optional Gemini Key",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Image(
                                painter = painterResource(id = R.drawable.img_keto_hero),
                                contentDescription = "Nutrition label and whole food keto scanner illustration",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(146.dp)
                            )
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = stringResource(R.string.scan_hero_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.scan_hero_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(14.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                val uri = createTempCaptureUri(context)
                                                pendingCameraUri = uri
                                                cameraLauncher.launch(uri)
                                            } else {
                                                permissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("camera_capture_button")
                                    ) {
                                        Icon(
                                            imageVector = KetoIcons.CameraFilled(),
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.scan_take_photo))
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                )
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("gallery_picker_button")
                                    ) {
                                        Icon(
                                            imageVector = KetoIcons.PhotoLibrary(),
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.scan_pick_photos))
                                    }
                                }

                                if (permissionNotice != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = permissionNotice.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                if (selectedPhotos.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Text(
                                        text = "Attached Photos (${selectedPhotos.size}/4 — discarded after scan)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(selectedPhotos) { uri ->
                                            Box(
                                                modifier = Modifier
                                                    .size(84.dp)
                                                    .clip(MaterialTheme.shapes.medium)
                                            ) {
                                                AsyncImage(
                                                    model = uri,
                                                    contentDescription = "Attached food photo",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(4.dp)
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                                                        .clickable { onRemovePhoto(uri) },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Close,
                                                        contentDescription = "Remove photo",
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedTextField(
                                    value = scanNote,
                                    onValueChange = onUpdateScanNote,
                                    label = { Text("Food description or label note (optional)") },
                                    placeholder = { Text("e.g., 2% Greek yogurt, Hass avocado, keto granola") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("scan_hint_input")
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Button(
                                    onClick = onAnalyzeClick,
                                    enabled = scanState !is ScanUiState.Analyzing,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("analyze_item_button")
                                ) {
                                    if (scanState is ScanUiState.Analyzing) {
                                        CircularProgressIndicator(
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = scanState.statusMessage ?: stringResource(R.string.scan_analyzing_status),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (usesCloudGemini) KetoIcons.AutoAwesome() else KetoIcons.PhoneAndroid(),
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            if (usesCloudGemini) {
                                                "Analyze with Gemini AI"
                                            } else {
                                                stringResource(R.string.scan_analyze_button)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Dev-only quick-test selector (stripped completely in release builds)
                if (BuildConfig.DEBUG && devSamplePresets.isNotEmpty() && onLoadDevSample != null) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dev_sample_label_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Build,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Load Sample Label",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "DEV ONLY",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.secondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Runs real bilingual OCR fixtures from test-data/ through the parser. Hidden in release builds.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    devSamplePresets.forEach { preset ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { onLoadDevSample(preset) },
                                            label = {
                                                Text(
                                                    text = preset.shortLabel,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            },
                                            modifier = Modifier.testTag("dev_sample_chip_${preset.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Whole Foods & Produce Quick Check ($0 Offline Bundled Dataset)
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = KetoIcons.Eco(),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Whole Foods & Produce Quick Check ($0 Offline)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Tap a common unlabeled food for instant net carbs & household portion sizing:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val quickFoods = listOf(
                                "Hass Avocado",
                                "Romaine Lettuce",
                                "Strawberries",
                                "Greek Yogurt",
                                "Keto Granola",
                                "Almonds"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                quickFoods.forEach { food ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { onQuickLookupFood(food) },
                                        label = { Text(food) },
                                        modifier = Modifier.testTag("quick_lookup_${food.lowercase().replace(" ", "_")}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (scanState is ScanUiState.Error) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Error",
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = scanState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (usesCloudGemini) {
                                    Button(
                                        onClick = onSwitchToOnDevice,
                                        modifier = Modifier.testTag("error_switch_on_device_button")
                                    ) {
                                        Text("Switch to On-Device Mode")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    modifier = Modifier.testTag("error_open_settings_button")
                                ) {
                                    Text("Check Key / Model in Settings")
                                }
                            }
                        }
                    }
                }
            }

            if (scanState is ScanUiState.Result) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Analysis Result",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("analysis_result_title")
                            )
                            OutlinedButton(
                                onClick = onClearResult,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                modifier = Modifier.testTag("scan_another_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "New Scan",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                if (scanState.suggestedAlternatives.isNotEmpty()) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = KetoIcons.SwapHoriz(),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Confirm or Switch Whole Food Match",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = true,
                                        onClick = { },
                                        label = { Text(scanState.item.itemName) }
                                    )
                                    scanState.suggestedAlternatives.forEach { alt ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { onSwitchAlternative(alt) },
                                            label = { Text(alt.itemName) },
                                            modifier = Modifier.testTag("alt_food_chip_${alt.itemName.lowercase().replace(" ", "_")}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    InteractiveResultCard(
                        item = scanState.item,
                        dailyTargetG = dailyTargetG,
                        selectedPortionLabel = resultPortionLabel,
                        selectedGrams = resultGrams,
                        onSelectPortion = onSelectPortion,
                        onToggleStar = { onToggleStar(scanState.item) },
                        onAddToBowl = { onAddToBowl(scanState.item) },
                        onUpdateItem = onUpdateItem
                    )
                }
            }
        }
    }
}

private fun createTempCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "scan_temp").apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}
