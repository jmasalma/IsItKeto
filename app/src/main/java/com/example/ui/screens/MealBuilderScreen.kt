package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BowlIngredient
import com.example.model.FoodItem
import com.example.model.PortionPreset
import com.example.model.SavedBowl
import com.example.model.formatOneDecimal
import com.example.ui.components.KetoIcons
import com.example.ui.theme.LocalKetoColors
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium
import com.example.ui.theme.MonoMetricSmall

@Composable
fun MealBuilderScreen(
    bowlIngredients: List<BowlIngredient>,
    availableItems: List<FoodItem>,
    savedBowls: List<SavedBowl>,
    dailyTargetG: Int,
    onAddFromPantry: (FoodItem) -> Unit,
    onAddQuickManual: (name: String, grams: Double, netCarbsG: Double, proteinG: Double, fatG: Double, calories: Double) -> Unit,
    onUpdatePortion: (ingredientId: String, label: String, grams: Double) -> Unit,
    onRemoveIngredient: (String) -> Unit,
    onClearBowl: () -> Unit,
    onSaveBowl: (String) -> Unit,
    onLoadSavedBowl: (SavedBowl) -> Unit,
    onDeleteSavedBowl: (String) -> Unit,
    onLoadStarters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ketoColors = LocalKetoColors.current
    var showPickerDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showSaveBowlDialog by remember { mutableStateOf(false) }
    var bowlNameInput by remember { mutableStateOf("") }

    val totals = remember(bowlIngredients) {
        val scaledList = bowlIngredients.map { it.scaledMacros }
        object {
            val netCarbs = scaledList.sumOf { it.netCarbsG }
            val totalCarbs = scaledList.sumOf { it.totalCarbsG }
            val fiber = scaledList.sumOf { it.dietaryFiberG }
            val sugars = scaledList.sumOf { it.totalSugarsG }
            val sugarAlcohols = scaledList.sumOf { it.totalSugarAlcoholsG }
            val protein = scaledList.sumOf { it.proteinG }
            val fat = scaledList.sumOf { it.fatG }
            val calories = scaledList.sumOf { it.calories }
        }
    }

    val pctOfTarget = if (dailyTargetG <= 0) {
        if (totals.netCarbs > 0.0) 100.0 else 0.0
    } else {
        (totals.netCarbs / dailyTargetG.toDouble()) * 100.0
    }

    val gaugeColor = when {
        pctOfTarget < 35.0 -> ketoColors.ketoFg
        pctOfTarget <= 75.0 -> ketoColors.moderateFg
        else -> ketoColors.notKetoFg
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Combined Summary Panel
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Combined Bowl Net Carbs",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${totals.netCarbs.formatOneDecimal()}g",
                                    style = MonoMetricLarge,
                                    color = gaugeColor,
                                    modifier = Modifier.testTag("builder_total_net_carbs")
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${pctOfTarget.formatOneDecimal()}% of ${dailyTargetG}g target",
                                    style = MonoMetricMedium,
                                    color = gaugeColor,
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = "${totals.calories.formatOneDecimal()} kcal",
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

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MacroStatCell("Carbs", "${totals.totalCarbs.formatOneDecimal()}g")
                            MacroStatCell("Fiber", "${totals.fiber.formatOneDecimal()}g")
                            MacroStatCell("Sugars", "${totals.sugars.formatOneDecimal()}g")
                            MacroStatCell("Sugar Alc", "${totals.sugarAlcohols.formatOneDecimal()}g")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MacroStatCell("Protein", "${totals.protein.formatOneDecimal()}g")
                            MacroStatCell("Fat", "${totals.fat.formatOneDecimal()}g")
                            MacroStatCell("Items", "${bowlIngredients.size}")
                            MacroStatCell("Calories", totals.calories.formatOneDecimal())
                        }
                    }
                }
            }

            // Action Buttons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showPickerDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("builder_pick_pantry_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Item")
                    }

                    OutlinedButton(
                        onClick = { showManualDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("builder_manual_entry_button")
                    ) {
                        Text("Quick Entry")
                    }
                }
            }

            if (bowlIngredients.isEmpty()) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = KetoIcons.Restaurant(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.builder_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.builder_empty_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (availableItems.isEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(onClick = onLoadStarters) {
                                    Text("Load Yogurt + Berries + Granola Starters")
                                }
                            }
                        }
                    }
                }
            } else {
                items(bowlIngredients, key = { it.id }) { ingredient ->
                    val scaled = ingredient.scaledMacros
                    val sharePct = if (totals.netCarbs > 0.0) {
                        (scaled.netCarbsG / totals.netCarbs) * 100.0
                    } else {
                        0.0
                    }
                    BowlIngredientRow(
                        ingredient = ingredient,
                        sharePercent = sharePct,
                        onUpdatePortion = { label, grams ->
                            onUpdatePortion(ingredient.id, label, grams)
                        },
                        onRemove = { onRemoveIngredient(ingredient.id) }
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onClearBowl,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Clear Bowl")
                        }
                        Button(
                            onClick = { showSaveBowlDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_bowl_button")
                        ) {
                            Icon(KetoIcons.BookmarkAdd(), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Combo")
                        }
                    }
                }
            }

            if (savedBowls.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Saved Bowls (${savedBowls.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(savedBowls, key = { it.id }) { bowl ->
                    val bowlNetCarbs = bowl.ingredients.sumOf { it.scaledMacros.netCarbsG }
                    val bowlPct = if (dailyTargetG > 0) (bowlNetCarbs / dailyTargetG) * 100.0 else 0.0
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLoadSavedBowl(bowl) }
                            .testTag("saved_bowl_${bowl.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bowl.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${bowl.ingredients.size} items • ${bowlNetCarbs.formatOneDecimal()}g net (${bowlPct.formatOneDecimal()}% of ${dailyTargetG}g)",
                                    style = MonoMetricSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onDeleteSavedBowl(bowl.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete saved bowl",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.nutrition_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag("builder_nutrition_disclaimer")
                )
            }
        }
    }

    // Pantry / History Picker Dialog
    if (showPickerDialog) {
        AlertDialog(
            onDismissRequest = { showPickerDialog = false },
            title = { Text("Add From Pantry & History") },
            text = {
                if (availableItems.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("No saved foods yet. Load starter keto staples or scan an item first.")
                        Button(onClick = {
                            onLoadStarters()
                        }) {
                            Text("Load Starter Staples")
                        }
                    }
                } else {
                    val sorted = remember(availableItems) {
                        availableItems.sortedByDescending { it.isStarred }
                    }
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sorted.forEach { item ->
                            val firstPreset = item.portionPresets.firstOrNull() ?: PortionPreset("100g", 100.0)
                            val scaled = item.per100g.scale(firstPreset.grams)
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAddFromPantry(item)
                                        showPickerDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (item.isStarred) {
                                                Icon(
                                                    imageVector = Icons.Filled.Star,
                                                    contentDescription = "Starred",
                                                    tint = ketoColors.starGold,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                            }
                                            Text(
                                                text = item.itemName,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                        }
                                        Text(
                                            text = "${firstPreset.label}: ${scaled.netCarbsG.formatOneDecimal()}g net carbs",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Add",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPickerDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Quick Manual Entry Dialog
    if (showManualDialog) {
        var name by remember { mutableStateOf("") }
        var grams by remember { mutableStateOf("50") }
        var netCarbs by remember { mutableStateOf("2.0") }
        var protein by remember { mutableStateOf("5.0") }
        var fat by remember { mutableStateOf("10.0") }
        var calories by remember { mutableStateOf("120") }

        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Quick Manual Entry") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Food Name") },
                        placeholder = { Text("e.g., Chia Seeds") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = grams,
                            onValueChange = { grams = it },
                            label = { Text("Portion (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = netCarbs,
                            onValueChange = { netCarbs = it },
                            label = { Text("Net Carbs (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = protein,
                            onValueChange = { protein = it },
                            label = { Text("Protein (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = fat,
                            onValueChange = { fat = it },
                            label = { Text("Fat (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = calories,
                        onValueChange = { calories = it },
                        label = { Text("Calories (kcal)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = name.trim().ifEmpty { "Custom Ingredient" }
                        onAddQuickManual(
                            trimmed,
                            grams.toDoubleOrNull() ?: 50.0,
                            netCarbs.toDoubleOrNull() ?: 0.0,
                            protein.toDoubleOrNull() ?: 0.0,
                            fat.toDoubleOrNull() ?: 0.0,
                            calories.toDoubleOrNull() ?: 0.0
                        )
                        showManualDialog = false
                    }
                ) {
                    Text("Add to Bowl")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Save Bowl Dialog
    if (showSaveBowlDialog) {
        AlertDialog(
            onDismissRequest = { showSaveBowlDialog = false },
            title = { Text("Save Meal / Bowl Combo") },
            text = {
                OutlinedTextField(
                    value = bowlNameInput,
                    onValueChange = { bowlNameInput = it },
                    label = { Text("Bowl Name") },
                    placeholder = { Text("e.g., Morning Berry Yogurt Bowl") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (bowlNameInput.isNotBlank()) {
                            onSaveBowl(bowlNameInput)
                            bowlNameInput = ""
                            showSaveBowlDialog = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveBowlDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun BowlIngredientRow(
    ingredient: BowlIngredient,
    sharePercent: Double,
    onUpdatePortion: (label: String, grams: Double) -> Unit,
    onRemove: () -> Unit
) {
    val scaled = ingredient.scaledMacros
    var dropdownExpanded by remember { mutableStateOf(false) }
    var showCustomGramsDialog by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ingredient.foodNameSnapshot,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${scaled.netCarbsG.formatOneDecimal()}g net • ${scaled.calories.formatOneDecimal()} kcal • ${sharePercent.formatOneDecimal()}% of bowl carbs",
                        style = MonoMetricSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove ingredient",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { (sharePercent / 100.0).toFloat().coerceIn(0f, 1f) },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )

            Spacer(modifier = Modifier.height(10.dp))

            Box {
                OutlinedButton(
                    onClick = { dropdownExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Portion: ${PortionPreset(ingredient.selectedLabel, ingredient.grams).displayLabel()}",
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = "Choose portion"
                    )
                }

                DropdownMenu(
                    expanded = dropdownExpanded,
                    onDismissRequest = { dropdownExpanded = false }
                ) {
                    val options = ingredient.portionPresetsSnapshot.ifEmpty {
                        listOf(
                            PortionPreset("1/4 cup", 30.0),
                            PortionPreset("1/2 cup", 75.0),
                            PortionPreset("1 cup", 150.0),
                            PortionPreset("1 tbsp", 15.0),
                            PortionPreset("100g", 100.0)
                        )
                    }
                    options.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.displayLabel()) },
                            onClick = {
                                onUpdatePortion(preset.label, preset.grams)
                                dropdownExpanded = false
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Custom grams (g)...") },
                        onClick = {
                            dropdownExpanded = false
                            showCustomGramsDialog = true
                        }
                    )
                }
            }
        }
    }

    if (showCustomGramsDialog) {
        var customInput by remember(ingredient.id) { mutableStateOf(ingredient.grams.formatOneDecimal()) }
        AlertDialog(
            onDismissRequest = { showCustomGramsDialog = false },
            title = { Text("Custom Portion (${ingredient.foodNameSnapshot})") },
            text = {
                OutlinedTextField(
                    value = customInput,
                    onValueChange = { customInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Grams (g)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = customInput.toDoubleOrNull()
                        if (parsed != null && parsed >= 0.0) {
                            onUpdatePortion("Custom", parsed)
                        }
                        showCustomGramsDialog = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomGramsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MacroStatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MonoMetricSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
