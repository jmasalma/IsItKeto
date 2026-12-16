package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ondevice.NutritionLabelOcrParser
import com.example.model.AnalysisSource
import com.example.model.FoodItem
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SourceType
import com.example.model.SweetenerCategory
import com.example.model.computeKetoVerdict
import com.example.model.formatOneDecimal
import com.example.ui.theme.LocalKetoColors
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium
import com.example.ui.theme.MonoMetricSmall
import kotlin.math.abs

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
    val isUnscaled = !item.ingredientsAudit.isNormalizedTo100g
    val missingFields = remember(item.ingredientsAudit.missingCoreFields) {
        item.ingredientsAudit.missingCoreFields.toSet()
    }
    val isPackaged = item.sourceType == SourceType.PACKAGED_LABEL
    val carbsMissing = isPackaged && "Total Carbs" in missingFields
    val fiberMissing = isPackaged && "Dietary Fiber" in missingFields
    val sugarsMissing = isPackaged && "Total Sugars" in missingFields
    val caloriesMissing = isPackaged && "Calories" in missingFields
    val fatMissing = isPackaged && "Fat" in missingFields
    val proteinMissing = isPackaged && "Protein" in missingFields
    val isIncompleteRead = isPackaged && (missingFields.isNotEmpty() || isUnscaled)
    val scaled = remember(item, selectedGrams) { item.per100g.scale(selectedGrams) }
    val pctOfTarget = scaled.percentOfTarget(dailyTargetG)
    var showAdjustDialog by remember(item.id) { mutableStateOf(false) }

    var customGramsInput by remember(item.id, selectedPortionLabel) {
        mutableStateOf(
            if (selectedPortionLabel == "Custom") selectedGrams.formatOneDecimal() else ""
        )
    }

    val (verdictTitle, verdictBg, verdictBorder, verdictFg, verdictIcon) = when {
        item.verdict == KetoVerdict.MODERATE && isIncompleteRead -> Tuple5(
            if (isUnscaled && !carbsMissing) "Needs Review — Unscaled Label" else "Needs Review — Incomplete Read",
            ketoColors.moderateBg,
            ketoColors.moderateBorder,
            ketoColors.moderateFg,
            Icons.Filled.Warning
        )
        item.verdict == KetoVerdict.KETO_FRIENDLY -> Tuple5(
            "Keto Friendly",
            ketoColors.ketoBg,
            ketoColors.ketoBorder,
            ketoColors.ketoFg,
            Icons.Filled.CheckCircle
        )
        item.verdict == KetoVerdict.MODERATE -> Tuple5(
            "Moderate — Watch Portion",
            ketoColors.moderateBg,
            ketoColors.moderateBorder,
            ketoColors.moderateFg,
            Icons.Filled.Warning
        )
        else -> Tuple5(
            "Not Keto",
            ketoColors.notKetoBg,
            ketoColors.notKetoBorder,
            ketoColors.notKetoFg,
            Icons.Filled.Warning
        )
    }

    val gaugeColor = when {
        carbsMissing -> ketoColors.moderateFg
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
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("ocr_banner_adjust_button")
                        ) {
                            Text(
                                text = "Adjust",
                                maxLines = 1,
                                softWrap = false
                            )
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
                            val needsReview = !ocrReviewNote.isNullOrBlank() || !item.ingredientsAudit.isNormalizedTo100g
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (needsReview) ketoColors.moderateBg else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (needsReview) BorderStroke(1.dp, ketoColors.moderateBorder) else null
                            ) {
                                Text(
                                    text = when {
                                        item.sourceType != SourceType.PACKAGED_LABEL -> "Whole Food Estimate"
                                        needsReview -> "Label · Needs Review"
                                        else -> "Label Verified"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (needsReview) ketoColors.moderateFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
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
                                        imageVector = if (engineIsAi) KetoIcons.AutoAwesome() else KetoIcons.PhoneAndroid(),
                                        contentDescription = null,
                                        tint = if (engineIsAi) MaterialTheme.colorScheme.primary else ketoColors.ketoFg,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = engineLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (engineIsAi) MaterialTheme.colorScheme.primary else ketoColors.ketoFg,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        val confidenceSummary = item.ingredientsAudit.ocrConfidenceSummary
                        if (!confidenceSummary.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = confidenceSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("result_ocr_confidence_summary")
                            )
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
                                imageVector = if (item.isStarred) Icons.Filled.Star else KetoIcons.StarBorder(),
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
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isUnscaled) {
                                    "Net Carbs (unscaled)"
                                } else {
                                    "Net Carbs (${selectedGrams.formatOneDecimal()}g)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .padding(end = 8.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = gaugeColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, gaugeColor.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .testTag("result_target_percent_badge")
                            ) {
                                Text(
                                    text = if (carbsMissing) {
                                        "Carbs not read"
                                    } else {
                                        "${pctOfTarget.formatOneDecimal()}% of ${dailyTargetG}g target"
                                    },
                                    style = MonoMetricSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = gaugeColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (carbsMissing) "—" else "${scaled.netCarbsG.formatOneDecimal()}g",
                                style = MonoMetricLarge,
                                color = gaugeColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag("result_net_carbs_value")
                            )
                            val calLabel = if (caloriesMissing) "?" else scaled.calories.formatOneDecimal()
                            val fatLabel = if (fatMissing) "?" else "${scaled.fatG.formatOneDecimal()}g"
                            val protLabel = if (proteinMissing) "?" else "${scaled.proteinG.formatOneDecimal()}g"
                            Text(
                                text = "$calLabel kcal • $fatLabel F • $protLabel P",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(bottom = 3.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        LinearProgressIndicator(
                            progress = { if (carbsMissing) 0f else (pctOfTarget / 100.0).toFloat().coerceIn(0f, 1f) },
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

                // Portion Selector (Label Serving + Cups/Grams + Custom g)
                val servingGramsMeta = item.ingredientsAudit.servingSizeGrams?.takeIf { it > 0.0 }
                val servingLabelMeta = item.ingredientsAudit.servingSizeLabel?.trim()?.takeIf { it.isNotEmpty() }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Portion Size",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .padding(end = 8.dp)
                    )
                    if (servingGramsMeta != null && item.sourceType == SourceType.PACKAGED_LABEL) {
                        val indicatorText = when {
                            servingLabelMeta != null && !servingLabelMeta.equals("${servingGramsMeta.formatOneDecimal()}g", ignoreCase = true) ->
                                "Label: $servingLabelMeta (${servingGramsMeta.formatOneDecimal()}g)"
                            else -> "Label: ${servingGramsMeta.formatOneDecimal()}g"
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("result_label_serving_indicator")
                        ) {
                            Text(
                                text = indicatorText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                val presets = remember(item.id, item.portionPresets, servingGramsMeta) {
                    val base = item.portionPresets.ifEmpty {
                        listOf(PortionPreset("100g", 100.0))
                    }.toMutableList()
                    if (servingGramsMeta != null &&
                        item.sourceType == SourceType.PACKAGED_LABEL &&
                        abs(servingGramsMeta - 100.0) > 0.5 &&
                        base.none { "serving" in it.label.lowercase() || abs(it.grams - servingGramsMeta) < 0.5 }
                    ) {
                        val title = if (servingLabelMeta != null) "1 serving · $servingLabelMeta" else "1 serving"
                        base.add(0, PortionPreset(title, servingGramsMeta))
                    }
                    base
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        val isSelected = selectedPortionLabel == preset.label &&
                            abs(selectedGrams - preset.grams) < 0.05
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
                                text = preset.displayLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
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
                        label = {
                            Text(
                                text = "Custom (g)",
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        placeholder = { Text(selectedGrams.formatOneDecimal()) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_grams_input")
                    )

                    Button(
                        onClick = onAddToBowl,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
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
                        Text(
                            text = "Add to Bowl",
                            maxLines = 1,
                            softWrap = false
                        )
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Carbohydrate Breakdown",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isUnscaled) {
                                "Unscaled label values"
                            } else {
                                "For ${selectedGrams.formatOneDecimal()}g selected"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (onUpdateItem != null) {
                        TextButton(
                            onClick = { showAdjustDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("carb_card_adjust_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Adjust",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                CarbRow(
                    label = "Total Carbohydrates",
                    value = if (carbsMissing) "Not read" else "${scaled.totalCarbsG.formatOneDecimal()}g",
                    isBold = true,
                    accentColor = if (carbsMissing) ketoColors.moderateFg else null
                )
                CarbRow(
                    label = "Dietary Fiber (100% subtracted)",
                    value = if (fiberMissing) "Not read" else "−${scaled.dietaryFiberG.formatOneDecimal()}g",
                    accentColor = if (fiberMissing) ketoColors.moderateFg else ketoColors.ketoFg
                )
                CarbRow(
                    label = if (scaled.addedSugarsG > 0.0) {
                        "Total Sugars (incl. ${scaled.addedSugarsG.formatOneDecimal()}g added)"
                    } else {
                        "Total Sugars"
                    },
                    value = if (sugarsMissing) "Not read" else "${scaled.totalSugarsG.formatOneDecimal()}g",
                    accentColor = when {
                        sugarsMissing -> ketoColors.moderateFg
                        scaled.addedSugarsG > 0.0 -> ketoColors.notKetoFg
                        else -> null
                    }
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
                        text = if (carbsMissing) "Not read" else "${scaled.netCarbsG.formatOneDecimal()}g",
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
    val audit = item.ingredientsAudit
    val initialServingGrams = audit.servingSizeGrams?.takeIf { it > 0.0 }
        ?: item.portionPresets.firstOrNull { "serving" in it.label.lowercase() }?.grams?.takeIf { it > 0.0 }
    val startPerServing = item.sourceType == SourceType.PACKAGED_LABEL &&
        (!audit.isNormalizedTo100g || (initialServingGrams != null && abs(initialServingGrams - 100.0) > 0.01))

    val initialFactor = if (startPerServing && audit.isNormalizedTo100g && initialServingGrams != null) {
        initialServingGrams / 100.0
    } else {
        1.0
    }

    var editPerServing by remember(item.id) { mutableStateOf(startPerServing) }
    var servingGramsInput by remember(item.id) {
        mutableStateOf(
            if (initialServingGrams != null && abs(initialServingGrams - 100.0) > 0.01) {
                initialServingGrams.formatOneDecimal()
            } else {
                ""
            }
        )
    }
    var servingWeightError by remember(item.id) { mutableStateOf(false) }

    val originallyMissing = remember(item.id) { audit.missingCoreFields.toSet() }
    fun initialField(fieldKey: String, value: Double): String =
        if (fieldKey in originallyMissing) "" else (value * initialFactor).formatOneDecimal()

    var nameInput by remember(item.id) { mutableStateOf(item.itemName) }
    var caloriesInput by remember(item.id) { mutableStateOf(initialField("Calories", item.per100g.calories)) }
    var carbsInput by remember(item.id) { mutableStateOf(initialField("Total Carbs", item.per100g.totalCarbsG)) }
    var fiberInput by remember(item.id) { mutableStateOf(initialField("Dietary Fiber", item.per100g.dietaryFiberG)) }
    var sugarsInput by remember(item.id) { mutableStateOf(initialField("Total Sugars", item.per100g.totalSugarsG)) }
    var zeroAlcInput by remember(item.id) { mutableStateOf((item.per100g.zeroImpactSugarAlcoholsG * initialFactor).formatOneDecimal()) }
    var partialAlcInput by remember(item.id) { mutableStateOf((item.per100g.partialImpactSugarAlcoholsG * initialFactor).formatOneDecimal()) }
    var proteinInput by remember(item.id) { mutableStateOf(initialField("Protein", item.per100g.proteinG)) }
    var fatInput by remember(item.id) { mutableStateOf(initialField("Fat", item.per100g.fatG)) }

    fun scaleInputs(multiplier: Double) {
        fun String.scaled(): String = toDoubleOrNull()?.let { (it * multiplier).formatOneDecimal() } ?: this
        caloriesInput = caloriesInput.scaled()
        carbsInput = carbsInput.scaled()
        fiberInput = fiberInput.scaled()
        sugarsInput = sugarsInput.scaled()
        zeroAlcInput = zeroAlcInput.scaled()
        partialAlcInput = partialAlcInput.scaled()
        proteinInput = proteinInput.scaled()
        fatInput = fatInput.scaled()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (editPerServing) "Adjust Nutrition (Per Serving)" else "Adjust Nutrition (Per 100g)",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (editPerServing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                if (!editPerServing) {
                                    servingGramsInput.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { g ->
                                        scaleInputs(g / 100.0)
                                    }
                                    editPerServing = true
                                    servingWeightError = false
                                }
                            }
                            .testTag("adjust_mode_per_serving")
                    ) {
                        Text(
                            text = "Per Serving",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (editPerServing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (!editPerServing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                if (editPerServing) {
                                    servingGramsInput.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { g ->
                                        scaleInputs(100.0 / g)
                                    }
                                    editPerServing = false
                                    servingWeightError = false
                                }
                            }
                            .testTag("adjust_mode_per_100g")
                    ) {
                        Text(
                            text = "Per 100g",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!editPerServing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                }

                Text(
                    text = if (editPerServing) {
                        "Enter values directly from the label's serving column. They are normalized to 100g automatically."
                    } else {
                        "Enter nutrition values per 100g."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Food Name", maxLines = 1) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (editPerServing) {
                    OutlinedTextField(
                        value = servingGramsInput,
                        onValueChange = { raw ->
                            servingGramsInput = raw.filter { it.isDigit() || it == '.' }
                            servingWeightError = false
                        },
                        label = { Text("Serving weight (g)", maxLines = 1) },
                        placeholder = { Text("e.g. 55") },
                        isError = servingWeightError,
                        supportingText = if (servingWeightError) {
                            { Text("Enter a serving weight in grams or switch to Per 100g.") }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_serving_grams_input")
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = carbsInput,
                        onValueChange = { carbsInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Carbs (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fiberInput,
                        onValueChange = { fiberInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Fiber (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = zeroAlcInput,
                        onValueChange = { zeroAlcInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Zero-GI Alc (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = partialAlcInput,
                        onValueChange = { partialAlcInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Partial Alc (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = proteinInput,
                        onValueChange = { proteinInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Protein (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fatInput,
                        onValueChange = { fatInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Fat (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sugarsInput,
                        onValueChange = { sugarsInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Sugars (g)", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = caloriesInput,
                        onValueChange = { caloriesInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Calories", maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedServingG = servingGramsInput.toDoubleOrNull()?.takeIf { it > 0.0 }
                    if (editPerServing && parsedServingG == null) {
                        servingWeightError = true
                        return@Button
                    }
                    val factor = if (editPerServing && parsedServingG != null) 100.0 / parsedServingG else 1.0
                    val remainingMissing = buildList {
                        if ("Total Carbs" in originallyMissing && carbsInput.toDoubleOrNull() == null) add("Total Carbs")
                        if ("Dietary Fiber" in originallyMissing && fiberInput.toDoubleOrNull() == null) add("Dietary Fiber")
                        if ("Calories" in originallyMissing && caloriesInput.toDoubleOrNull() == null) add("Calories")
                        if ("Fat" in originallyMissing && fatInput.toDoubleOrNull() == null) add("Fat")
                        if ("Protein" in originallyMissing && proteinInput.toDoubleOrNull() == null) add("Protein")
                        if ("Total Sugars" in originallyMissing && sugarsInput.toDoubleOrNull() == null) add("Total Sugars")
                    }
                    val totalC = (carbsInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.totalCarbsG / factor)) * factor
                    val fiber = (fiberInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.dietaryFiberG / factor)) * factor
                    val sugars = (sugarsInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.totalSugarsG / factor)) * factor
                    val zeroA = (zeroAlcInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.zeroImpactSugarAlcoholsG / factor)) * factor
                    val partialA = (partialAlcInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.partialImpactSugarAlcoholsG / factor)) * factor
                    val calories = (caloriesInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.calories / factor)) * factor
                    val protein = (proteinInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.proteinG / factor)) * factor
                    val fat = (fatInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: (item.per100g.fatG / factor)) * factor
                    val netC = Per100gMacros.computeNetCarbsPer100g(totalC, fiber, zeroA, partialA)
                    val rawVerdict = computeKetoVerdict(netC, audit.redFlags)
                    val verdict = if (remainingMissing.isNotEmpty() && rawVerdict == KetoVerdict.KETO_FRIENDLY) {
                        KetoVerdict.MODERATE
                    } else {
                        rawVerdict
                    }

                    val effectiveServingG = if (editPerServing) parsedServingG else (audit.servingSizeGrams ?: 100.0)
                    val effectiveServingLabel = if (editPerServing) {
                        audit.servingSizeLabel?.takeIf { it != "100g" }
                    } else {
                        audit.servingSizeLabel ?: "100g"
                    }
                    val updatedPresets = if (editPerServing && parsedServingG != null) {
                        NutritionLabelOcrParser.buildPortionPresets(
                            servingGrams = parsedServingG,
                            servingMeasureLabel = effectiveServingLabel
                        )
                    } else if (!audit.isNormalizedTo100g) {
                        NutritionLabelOcrParser.buildPortionPresets(
                            servingGrams = null,
                            isPer100gLabel = true
                        )
                    } else {
                        item.portionPresets
                    }

                    val reason = buildString {
                        if ("Total Carbs" in remainingMissing) {
                            append("Incomplete values — Total Carbs not yet entered (not treated as 0g).")
                        } else {
                            if (editPerServing && parsedServingG != null) {
                                append("Updated values (${parsedServingG.formatOneDecimal()}g serving normalized to 100g): ")
                            } else {
                                append("Updated values: ")
                            }
                            append("${netC.formatOneDecimal()}g net carbs per 100g.")
                            if (remainingMissing.isNotEmpty()) {
                                append(" Still missing: ${remainingMissing.joinToString(", ")}.")
                            }
                        }
                        if (audit.redFlags.isNotEmpty()) {
                            append(" Watch for ${audit.redFlags.joinToString { it.ingredient }}.")
                        }
                    }

                    onSave(
                        item.copy(
                            itemName = nameInput.trim().ifEmpty { item.itemName },
                            verdict = verdict,
                            verdictReason = reason,
                            per100g = item.per100g.copy(
                                calories = calories,
                                totalCarbsG = totalC,
                                dietaryFiberG = fiber,
                                totalSugarsG = sugars,
                                zeroImpactSugarAlcoholsG = zeroA,
                                partialImpactSugarAlcoholsG = partialA,
                                netCarbsG = netC,
                                proteinG = protein,
                                fatG = fat
                            ),
                            portionPresets = updatedPresets,
                            ingredientsAudit = audit.copy(
                                ocrNeedsReviewNote = if (remainingMissing.isEmpty()) {
                                    null
                                } else {
                                    "Still missing: ${remainingMissing.joinToString(", ")}. Tap Adjust to complete them."
                                },
                                servingSizeGrams = effectiveServingG,
                                servingSizeLabel = effectiveServingLabel,
                                isNormalizedTo100g = true,
                                ocrConfidenceSummary = if (remainingMissing.isEmpty()) "Verified manually" else "Partially updated",
                                missingCoreFields = remainingMissing
                            )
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
