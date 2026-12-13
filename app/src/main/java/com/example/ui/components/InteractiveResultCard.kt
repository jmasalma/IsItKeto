package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AnalysisSource
import com.example.model.FoodItem
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SourceType
import com.example.model.SweetenerCategory
import com.example.model.formatOneDecimal
import com.example.ui.theme.LocalKetoColors
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium
import com.example.ui.theme.MonoMetricSmall

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InteractiveResultCard(
    item: FoodItem,
    dailyTargetG: Int,
    selectedPortionLabel: String,
    selectedGrams: Double,
    onSelectPortion: (label: String, grams: Double) -> Unit,
    onToggleStar: () -> Unit,
    onAddToBowl: () -> Unit,
    onUpdateItem: ((FoodItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val ketoColors = LocalKetoColors.current
    val scaled = remember(item, selectedGrams) { item.per100g.scale(selectedGrams) }
    val pctOfTarget = scaled.percentOfTarget(dailyTargetG)
    var showAdjustDialog by remember(item.id) { mutableStateOf(false) }

    var customGramsInput by remember(item.id, selectedPortionLabel) {
        mutableStateOf(
            if (selectedPortionLabel == "Custom") selectedGrams.formatOneDecimal() else ""
        )
    }

    val (verdictTitle, verdictBg, verdictBorder, verdictFg, verdictIcon) = when (item.verdict) {
        KetoVerdict.KETO_FRIENDLY -> Tuple5(
            "Keto Friendly",
            ketoColors.ketoBg,
            ketoColors.ketoBorder,
            ketoColors.ketoFg,
            Icons.Filled.CheckCircle
        )
        KetoVerdict.MODERATE -> Tuple5(
            "Moderate — Watch Portion",
            ketoColors.moderateBg,
            ketoColors.moderateBorder,
            ketoColors.moderateFg,
            Icons.Filled.Warning
        )
        KetoVerdict.NOT_KETO -> Tuple5(
            "Not Keto",
            ketoColors.notKetoBg,
            ketoColors.notKetoBorder,
            ketoColors.notKetoFg,
            Icons.Filled.Warning
        )
    }

    val gaugeColor = when {
        pctOfTarget < 35.0 -> ketoColors.ketoFg
        pctOfTarget <= 75.0 -> ketoColors.moderateFg
        else -> ketoColors.notKetoFg
    }

    val (engineLabel, engineIsAi) = when (item.analysisSource) {
        AnalysisSource.ON_DEVICE_OCR -> "On-Device OCR" to false
        AnalysisSource.ON_DEVICE_VISION -> "On-Device Vision" to false
        AnalysisSource.GEMINI_AI -> "Gemini AI" to true
        AnalysisSource.STARTER_CATALOG -> "Starter Catalog" to false
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val ocrReviewNote = item.ingredientsAudit.ocrNeedsReviewNote
        if (!ocrReviewNote.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = ketoColors.moderateBg,
                border = BorderStroke(1.dp, ketoColors.moderateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("result_ocr_review_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = ketoColors.moderateFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ocrReviewNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (onUpdateItem != null) {
                        TextButton(
                            onClick = { showAdjustDialog = true },
                            modifier = Modifier.testTag("ocr_banner_adjust_button")
                        ) {
                            Text("Adjust")
                        }
                    }
                }
            }
        }

        // Main Verdict & Header Card
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = if (item.sourceType == SourceType.PACKAGED_LABEL) {
                                        "Label Verified"
                                    } else {
                                        "Whole Food Estimate"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (engineIsAi) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    ketoColors.ketoBg
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (engineIsAi) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                    } else {
                                        ketoColors.ketoBorder
                                    }
                                ),
                                modifier = Modifier.testTag("result_analysis_source_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (engineIsAi) Icons.Filled.AutoAwesome else Icons.Filled.PhoneAndroid,
                                        contentDescription = null,
                                        tint = if (engineIsAi) MaterialTheme.colorScheme.primary else ketoColors.ketoFg,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = engineLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (engineIsAi) MaterialTheme.colorScheme.primary else ketoColors.ketoFg
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.itemName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onUpdateItem != null) {
                            IconButton(
                                onClick = { showAdjustDialog = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("result_adjust_values_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Adjust parsed nutrition values",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onToggleStar,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("result_star_button")
                        ) {
                            Icon(
                                imageVector = if (item.isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (item.isStarred) "Remove from Starred Pantry" else "Star to Pantry",
                                tint = if (item.isStarred) ketoColors.starGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Color-coded Verdict Banner
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = verdictBg,
                    border = BorderStroke(1.dp, verdictBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = verdictIcon,
                            contentDescription = verdictTitle,
                            tint = verdictFg,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = verdictTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = verdictFg
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.verdictReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Daily Target Impact Gauge
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Net Carbs (${selectedGrams.formatOneDecimal()}g portion)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${scaled.netCarbsG.formatOneDecimal()}g",
                                    style = MonoMetricLarge,
                                    color = gaugeColor,
                                    modifier = Modifier.testTag("result_net_carbs_value")
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${pctOfTarget.formatOneDecimal()}% of ${dailyTargetG}g target",
                                    style = MonoMetricMedium,
                                    color = gaugeColor
                                )
                                Text(
                                    text = "${scaled.calories.formatOneDecimal()} kcal • ${scaled.fatG.formatOneDecimal()}g F • ${scaled.proteinG.formatOneDecimal()}g P",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        LinearProgressIndicator(
                            progress = { (pctOfTarget / 100.0).toFloat().coerceIn(0f, 1f) },
                            color = gaugeColor,
                            trackColor = MaterialTheme.colorScheme.outlineVariant,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Portion Selector (Metric + Cups/Spoons + Custom g)
                Text(
                    text = "Portion Size",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))

                val presets = item.portionPresets.ifEmpty {
                    listOf(PortionPreset("100g", 100.0))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        val isSelected = selectedPortionLabel == preset.label &&
                            kotlin.math.abs(selectedGrams - preset.grams) < 0.05
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = if (isSelected) null else BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    customGramsInput = ""
                                    onSelectPortion(preset.label, preset.grams)
                                }
                                .testTag("portion_pill_${preset.label}")
                        ) {
                            Text(
                                text = "${preset.label} (${preset.grams.formatOneDecimal()}g)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = customGramsInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }
                            customGramsInput = filtered
                            val parsed = filtered.toDoubleOrNull()
                            if (parsed != null && parsed >= 0.0) {
                                onSelectPortion("Custom", parsed)
                            }
                        },
                        label = { Text("Custom grams (g)") },
                        placeholder = { Text(selectedGrams.formatOneDecimal()) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_grams_input")
                    )

                    Button(
                        onClick = onAddToBowl,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("result_add_to_bowl_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add to Bowl")
                    }
                }
            }
        }

        // Detailed Carbohydrate Breakdown Card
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Carbohydrate Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (onUpdateItem != null) {
                        TextButton(
                            onClick = { showAdjustDialog = true },
                            modifier = Modifier.testTag("carb_card_adjust_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Adjust Values")
                        }
                    }
                }

                CarbRow(
                    label = "Total Carbohydrates",
                    value = "${scaled.totalCarbsG.formatOneDecimal()}g",
                    isBold = true
                )
                CarbRow(
                    label = "Dietary Fiber (100% subtracted)",
                    value = "−${scaled.dietaryFiberG.formatOneDecimal()}g",
                    accentColor = ketoColors.ketoFg
                )
                CarbRow(
                    label = if (scaled.addedSugarsG > 0.0) {
                        "Total Sugars (incl. ${scaled.addedSugarsG.formatOneDecimal()}g added)"
                    } else {
                        "Total Sugars"
                    },
                    value = "${scaled.totalSugarsG.formatOneDecimal()}g",
                    accentColor = if (scaled.addedSugarsG > 0.0) ketoColors.notKetoFg else null
                )
                if (scaled.zeroImpactSugarAlcoholsG > 0.0) {
                    CarbRow(
                        label = "Zero-GI Sugar Alcohols (Erythritol/Allulose • 100% sub.)",
                        value = "−${scaled.zeroImpactSugarAlcoholsG.formatOneDecimal()}g",
                        accentColor = ketoColors.ketoFg
                    )
                }
                if (scaled.partialImpactSugarAlcoholsG > 0.0) {
                    CarbRow(
                        label = "Partial-GI Sugar Alcohols (Maltitol/Xylitol • 50% sub.)",
                        value = "−${(scaled.partialImpactSugarAlcoholsG * 0.5).formatOneDecimal()}g (of ${scaled.partialImpactSugarAlcoholsG.formatOneDecimal()}g)",
                        accentColor = ketoColors.moderateFg
                    )
                }
                if (scaled.zeroImpactSugarAlcoholsG == 0.0 && scaled.partialImpactSugarAlcoholsG == 0.0) {
                    CarbRow(
                        label = "Sugar Alcohols / Rare Sugars",
                        value = "0g"
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Net Carbs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${scaled.netCarbsG.formatOneDecimal()}g",
                        style = MonoMetricMedium,
                        color = gaugeColor
                    )
                }
            }
        }

        // Sweeteners & Ingredients Audit Card
        if (item.ingredientsAudit.sweetenersDetected.isNotEmpty() || item.ingredientsAudit.redFlags.isNotEmpty()) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Sweeteners & Ingredients Audit",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    item.ingredientsAudit.sweetenersDetected.forEach { sw ->
                        val (bg, border, fg) = when (sw.category) {
                            SweetenerCategory.ZERO_GI -> Triple(ketoColors.ketoBg, ketoColors.ketoBorder, ketoColors.ketoFg)
                            SweetenerCategory.PARTIAL_GI -> Triple(ketoColors.moderateBg, ketoColors.moderateBorder, ketoColors.moderateFg)
                            SweetenerCategory.HIGH_GI_SUGAR -> Triple(ketoColors.notKetoBg, ketoColors.notKetoBorder, ketoColors.notKetoFg)
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = bg,
                            border = BorderStroke(1.dp, border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = sw.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = fg
                                )
                                Text(
                                    text = sw.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    item.ingredientsAudit.redFlags.forEach { flag ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ketoColors.notKetoBg,
                            border = BorderStroke(1.dp, ketoColors.notKetoBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Red flag ingredient",
                                    tint = ketoColors.notKetoFg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = flag.ingredient,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ketoColors.notKetoFg
                                    )
                                    Text(
                                        text = flag.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.nutrition_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .testTag("result_nutrition_disclaimer")
        )
    }

    if (showAdjustDialog && onUpdateItem != null) {
        AdjustNutritionValuesDialog(
            item = item,
            onDismiss = { showAdjustDialog = false },
            onSave = { updated ->
                onUpdateItem(updated)
                showAdjustDialog = false
            }
        )
    }
}

@Composable
private fun AdjustNutritionValuesDialog(
    item: FoodItem,
    onDismiss: () -> Unit,
    onSave: (FoodItem) -> Unit
) {
    var nameInput by remember(item.id) { mutableStateOf(item.itemName) }
    var caloriesInput by remember(item.id) { mutableStateOf(item.per100g.calories.formatOneDecimal()) }
    var carbsInput by remember(item.id) { mutableStateOf(item.per100g.totalCarbsG.formatOneDecimal()) }
    var fiberInput by remember(item.id) { mutableStateOf(item.per100g.dietaryFiberG.formatOneDecimal()) }
    var zeroAlcInput by remember(item.id) { mutableStateOf(item.per100g.zeroImpactSugarAlcoholsG.formatOneDecimal()) }
    var partialAlcInput by remember(item.id) { mutableStateOf(item.per100g.partialImpactSugarAlcoholsG.formatOneDecimal()) }
    var proteinInput by remember(item.id) { mutableStateOf(item.per100g.proteinG.formatOneDecimal()) }
    var fatInput by remember(item.id) { mutableStateOf(item.per100g.fatG.formatOneDecimal()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Nutrition (per 100g)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Update any field below to match your package label or desired values.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Food Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = carbsInput,
                        onValueChange = { carbsInput = it },
                        label = { Text("Total Carbs /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fiberInput,
                        onValueChange = { fiberInput = it },
                        label = { Text("Fiber /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = zeroAlcInput,
                        onValueChange = { zeroAlcInput = it },
                        label = { Text("Zero-GI Alc /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = partialAlcInput,
                        onValueChange = { partialAlcInput = it },
                        label = { Text("Partial-GI Alc /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = proteinInput,
                        onValueChange = { proteinInput = it },
                        label = { Text("Protein /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fatInput,
                        onValueChange = { fatInput = it },
                        label = { Text("Fat /100g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = caloriesInput,
                    onValueChange = { caloriesInput = it },
                    label = { Text("Calories /100g") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val totalC = carbsInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.totalCarbsG
                    val fiber = fiberInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.dietaryFiberG
                    val zeroA = zeroAlcInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.zeroImpactSugarAlcoholsG
                    val partialA = partialAlcInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.partialImpactSugarAlcoholsG
                    val netC = Per100gMacros.computeNetCarbsPer100g(totalC, fiber, zeroA, partialA)
                    val verdict = when {
                        item.ingredientsAudit.redFlags.isNotEmpty() && netC > 15.0 -> KetoVerdict.NOT_KETO
                        netC <= 6.0 && item.ingredientsAudit.redFlags.isEmpty() -> KetoVerdict.KETO_FRIENDLY
                        netC <= 18.0 -> KetoVerdict.MODERATE
                        else -> KetoVerdict.NOT_KETO
                    }
                    onSave(
                        item.copy(
                            itemName = nameInput.trim().ifEmpty { item.itemName },
                            verdict = verdict,
                            verdictReason = "Updated values: ${netC.formatOneDecimal()}g net carbs per 100g.",
                            per100g = item.per100g.copy(
                                calories = caloriesInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.calories,
                                totalCarbsG = totalC,
                                dietaryFiberG = fiber,
                                zeroImpactSugarAlcoholsG = zeroA,
                                partialImpactSugarAlcoholsG = partialA,
                                netCarbsG = netC,
                                proteinG = proteinInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.proteinG,
                                fatG = fatInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.per100g.fatG
                            ),
                            ingredientsAudit = item.ingredientsAudit.copy(ocrNeedsReviewNote = null)
                        )
                    )
                },
                modifier = Modifier.testTag("adjust_dialog_save_button")
            ) {
                Text("Save Values")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CarbRow(
    label: String,
    value: String,
    isBold: Boolean = false,
    accentColor: androidx.compose.ui.graphics.Color? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isBold) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            style = MonoMetricSmall,
            fontWeight = if (isBold) FontWeight.Bold else FontWeight.Medium,
            color = accentColor ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

private data class Tuple5<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)
