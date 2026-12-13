package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.FoodItem
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SourceType
import com.example.model.formatOneDecimal
import com.example.ui.PantryFilter
import com.example.ui.components.InteractiveResultCard
import com.example.ui.theme.LocalKetoColors
import com.example.ui.theme.MonoMetricSmall
import kotlinx.coroutines.launch

@Composable
fun PantryScreen(
    items: List<FoodItem>,
    totalCount: Int,
    dailyTargetG: Int,
    filter: PantryFilter,
    searchQuery: String,
    inspectedItem: FoodItem?,
    onSelectFilter: (PantryFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleStar: (FoodItem) -> Unit,
    onDeleteItem: (String) -> Unit,
    onInspectItem: (String?) -> Unit,
    onUpdateItem: (FoodItem) -> Unit,
    onAddToBowl: (FoodItem) -> Unit,
    onLoadStarters: () -> Unit,
    onExportJson: suspend () -> String,
    onImportJson: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showBackupDialog by remember { mutableStateOf(false) }
    var backupJsonPreview by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = onExportJson()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader().readText()
                }
                if (!json.isNullOrBlank()) {
                    onImportJson(json)
                }
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search"
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    },
                    placeholder = { Text("Search pantry & scan history...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pantry_search_input")
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = filter == PantryFilter.ALL,
                            onClick = { onSelectFilter(PantryFilter.ALL) },
                            label = { Text("All") },
                            modifier = Modifier.testTag("filter_all")
                        )
                        FilterChip(
                            selected = filter == PantryFilter.STARRED,
                            onClick = { onSelectFilter(PantryFilter.STARRED) },
                            label = { Text("Starred") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("filter_starred")
                        )
                        FilterChip(
                            selected = filter == PantryFilter.KETO_FRIENDLY,
                            onClick = { onSelectFilter(PantryFilter.KETO_FRIENDLY) },
                            label = { Text("Keto") },
                            modifier = Modifier.testTag("filter_keto")
                        )
                    }

                    TextButton(
                        onClick = {
                            scope.launch {
                                backupJsonPreview = onExportJson()
                                showBackupDialog = true
                            }
                        },
                        modifier = Modifier.testTag("pantry_backup_button")
                    ) {
                        Text("JSON Backup")
                    }
                }
            }

            if (items.isEmpty()) {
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
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Kitchen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (totalCount == 0) {
                                    stringResource(R.string.pantry_empty_title)
                                } else {
                                    "No Matching Items"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (totalCount == 0) {
                                    stringResource(R.string.pantry_empty_subtitle)
                                } else {
                                    "Try clearing your search or switching filters."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (totalCount == 0) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = onLoadStarters,
                                    modifier = Modifier.testTag("load_starters_button")
                                ) {
                                    Text("Load Starter Keto Staples")
                                }
                            }
                        }
                    }
                }
            } else {
                items(items, key = { it.id }) { item ->
                    PantryItemCard(
                        item = item,
                        dailyTargetG = dailyTargetG,
                        onToggleStar = { onToggleStar(item) },
                        onInspect = { onInspectItem(item.id) },
                        onAddToBowl = { onAddToBowl(item) },
                        onDelete = { onDeleteItem(item.id) }
                    )
                }
            }
        }
    }

    // Inspect / Edit Modal
    if (inspectedItem != null) {
        InspectEditFoodDialog(
            item = inspectedItem,
            dailyTargetG = dailyTargetG,
            onDismiss = { onInspectItem(null) },
            onToggleStar = { onToggleStar(inspectedItem) },
            onAddToBowl = {
                onAddToBowl(inspectedItem)
                onInspectItem(null)
            },
            onSaveEdits = { updated ->
                onUpdateItem(updated)
            }
        )
    }

    // JSON Export / Import Backup Dialog
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text("Text DB Backup (JSON)") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Your Pantry, History, and Saved Bowls are stored strictly as text/numeric JSON (zero images).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                exportFileLauncher.launch("isitketo-backup.json")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export File")
                        }
                        OutlinedButton(
                            onClick = {
                                importFileLauncher.launch(arrayOf("application/json", "text/plain"))
                                showBackupDialog = false
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Import File")
                        }
                    }

                    OutlinedTextField(
                        value = importText.ifEmpty { backupJsonPreview },
                        onValueChange = { importText = it },
                        label = { Text("Backup JSON (edit or paste to import)") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (importText.isNotBlank()) {
                            onImportJson(importText)
                        }
                        showBackupDialog = false
                    }
                ) {
                    Text(if (importText.isNotBlank()) "Import Pasted JSON" else "Done")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun PantryItemCard(
    item: FoodItem,
    dailyTargetG: Int,
    onToggleStar: () -> Unit,
    onInspect: () -> Unit,
    onAddToBowl: () -> Unit,
    onDelete: () -> Unit
) {
    val ketoColors = LocalKetoColors.current
    val defaultPreset = item.portionPresets.firstOrNull() ?: PortionPreset("100g", 100.0)
    val scaled = remember(item, defaultPreset) { item.per100g.scale(defaultPreset.grams) }
    val pct = scaled.percentOfTarget(dailyTargetG)

    val (verdictLabel, badgeBg, badgeFg) = when (item.verdict) {
        KetoVerdict.KETO_FRIENDLY -> Triple("Keto Friendly", ketoColors.ketoBg, ketoColors.ketoFg)
        KetoVerdict.MODERATE -> Triple("Moderate", ketoColors.moderateBg, ketoColors.moderateFg)
        KetoVerdict.NOT_KETO -> Triple("Not Keto", ketoColors.notKetoBg, ketoColors.notKetoFg)
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onInspect() }
            .testTag("pantry_item_${item.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = badgeBg
                        ) {
                            Text(
                                text = verdictLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            text = if (item.sourceType == SourceType.PACKAGED_LABEL) "Label" else "Whole Food",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = item.itemName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pantry_star_${item.id}")
                ) {
                    Icon(
                        imageVector = if (item.isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (item.isStarred) "Unstar" else "Star to Pantry",
                        tint = if (item.isStarred) ketoColors.starGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${defaultPreset.label} (${defaultPreset.grams.formatOneDecimal()}g): ${scaled.netCarbsG.formatOneDecimal()}g net • ${pct.formatOneDecimal()}% of ${dailyTargetG}g",
                    style = MonoMetricSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onInspect,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Inspect / Edit", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete item",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Button(
                    onClick = onAddToBowl,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("pantry_add_bowl_${item.id}")
                ) {
                    Icon(Icons.Filled.AddCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add to Bowl", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun InspectEditFoodDialog(
    item: FoodItem,
    dailyTargetG: Int,
    onDismiss: () -> Unit,
    onToggleStar: () -> Unit,
    onAddToBowl: () -> Unit,
    onSaveEdits: (FoodItem) -> Unit
) {
    var editMode by remember { mutableStateOf(false) }
    var portionLabel by remember(item.id) {
        mutableStateOf(item.portionPresets.firstOrNull()?.label ?: "100g")
    }
    var portionGrams by remember(item.id) {
        mutableStateOf(item.portionPresets.firstOrNull()?.grams ?: 100.0)
    }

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
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (editMode) "Edit Nutrition (per 100g)" else "Item Details")
                TextButton(onClick = { editMode = !editMode }) {
                    Text(if (editMode) "View Card" else "Edit Values")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!editMode) {
                    InteractiveResultCard(
                        item = item,
                        dailyTargetG = dailyTargetG,
                        selectedPortionLabel = portionLabel,
                        selectedGrams = portionGrams,
                        onSelectPortion = { lbl, g ->
                            portionLabel = lbl
                            portionGrams = g
                        },
                        onToggleStar = onToggleStar,
                        onAddToBowl = onAddToBowl
                    )
                } else {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Item Name") },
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
            }
        },
        confirmButton = {
            if (editMode) {
                Button(
                    onClick = {
                        val totalC = carbsInput.toDoubleOrNull() ?: item.per100g.totalCarbsG
                        val fiber = fiberInput.toDoubleOrNull() ?: item.per100g.dietaryFiberG
                        val zeroA = zeroAlcInput.toDoubleOrNull() ?: item.per100g.zeroImpactSugarAlcoholsG
                        val partialA = partialAlcInput.toDoubleOrNull() ?: item.per100g.partialImpactSugarAlcoholsG
                        val netC = Per100gMacros.computeNetCarbsPer100g(totalC, fiber, zeroA, partialA)
                        val verdict = when {
                            netC <= 6.0 -> KetoVerdict.KETO_FRIENDLY
                            netC <= 18.0 -> KetoVerdict.MODERATE
                            else -> KetoVerdict.NOT_KETO
                        }
                        onSaveEdits(
                            item.copy(
                                itemName = nameInput.trim().ifEmpty { item.itemName },
                                verdict = verdict,
                                per100g = item.per100g.copy(
                                    calories = caloriesInput.toDoubleOrNull() ?: item.per100g.calories,
                                    totalCarbsG = totalC,
                                    dietaryFiberG = fiber,
                                    zeroImpactSugarAlcoholsG = zeroA,
                                    partialImpactSugarAlcoholsG = partialA,
                                    netCarbsG = netC,
                                    proteinG = proteinInput.toDoubleOrNull() ?: item.per100g.proteinG,
                                    fatG = fatInput.toDoubleOrNull() ?: item.per100g.fatG
                                )
                            )
                        )
                        editMode = false
                    }
                ) {
                    Text("Save Changes")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        },
        dismissButton = {
            if (editMode) {
                TextButton(onClick = { editMode = false }) {
                    Text("Cancel")
                }
            }
        }
    )
}
