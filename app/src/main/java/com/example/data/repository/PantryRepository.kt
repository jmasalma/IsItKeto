package com.example.data.repository

import com.example.data.local.KetoDao
import com.example.data.local.KetoJsonMapper
import com.example.model.FoodItem
import com.example.model.IngredientsAudit
import com.example.model.IsItKetoBackup
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SavedBowl
import com.example.model.SourceType
import com.example.model.SweetenerCategory
import com.example.model.SweetenerFinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PantryRepository(private val dao: KetoDao) {
    private val backupAdapter = KetoJsonMapper.moshi.adapter(IsItKetoBackup::class.java).indent("  ")

    val allItems: Flow<List<FoodItem>> = dao.observeAllItems().map { list ->
        list.map { KetoJsonMapper.toDomain(it) }
    }

    val savedBowls: Flow<List<SavedBowl>> = dao.observeSavedBowls().map { list ->
        list.map { KetoJsonMapper.toDomain(it) }
    }

    suspend fun saveItem(item: FoodItem) {
        dao.upsertItem(KetoJsonMapper.toEntity(item))
    }

    suspend fun setStarred(id: String, starred: Boolean) {
        dao.setStarred(id, starred)
    }

    suspend fun deleteItem(id: String) {
        dao.deleteItemById(id)
    }

    suspend fun saveBowl(bowl: SavedBowl) {
        dao.upsertBowl(KetoJsonMapper.toEntity(bowl))
    }

    suspend fun deleteBowl(id: String) {
        dao.deleteBowlById(id)
    }

    suspend fun exportBackupJson(dailyTargetG: Int): String {
        val items = dao.getAllItemsOnce().map { KetoJsonMapper.toDomain(it) }
        val bowls = dao.getSavedBowlsOnce().map { KetoJsonMapper.toDomain(it) }
        val backup = IsItKetoBackup(
            version = 1,
            exportedAtMillis = System.currentTimeMillis(),
            dailyNetCarbTargetG = dailyTargetG,
            items = items,
            savedBowls = bowls
        )
        return backupAdapter.toJson(backup)
    }

    suspend fun importBackupJson(json: String): Result<IsItKetoBackup> {
        return runCatching {
            val backup = backupAdapter.fromJson(json)
                ?: error("Could not parse backup JSON.")
            if (backup.items.isNotEmpty()) {
                dao.upsertItems(backup.items.map { KetoJsonMapper.toEntity(it) })
            }
            if (backup.savedBowls.isNotEmpty()) {
                dao.upsertBowls(backup.savedBowls.map { KetoJsonMapper.toEntity(it) })
            }
            backup
        }
    }

    suspend fun loadStarterPantryStaples() {
        val now = System.currentTimeMillis()
        val starters = listOf(
            FoodItem(
                id = "starter-greek-yogurt",
                itemName = "Plain Greek Yogurt 2%",
                sourceType = SourceType.PACKAGED_LABEL,
                verdict = KetoVerdict.MODERATE,
                verdictReason = "High protein with natural lactose carbs; easily fits keto in 1/4 to 1/2 cup portions.",
                per100g = Per100gMacros(
                    calories = 73.0,
                    totalCarbsG = 3.9,
                    dietaryFiberG = 0.0,
                    totalSugarsG = 3.6,
                    addedSugarsG = 0.0,
                    zeroImpactSugarAlcoholsG = 0.0,
                    partialImpactSugarAlcoholsG = 0.0,
                    netCarbsG = 3.9,
                    proteinG = 10.0,
                    fatG = 2.0
                ),
                portionPresets = listOf(
                    PortionPreset("1/4 cup", 60.0),
                    PortionPreset("1/2 cup", 120.0),
                    PortionPreset("1 serving (170g)", 170.0),
                    PortionPreset("1 cup", 240.0),
                    PortionPreset("100g", 100.0)
                ),
                isStarred = true,
                createdAtMillis = now - 3000L
            ),
            FoodItem(
                id = "starter-strawberries",
                itemName = "Frozen Strawberries (Unsweetened)",
                sourceType = SourceType.WHOLE_FOOD_ESTIMATE,
                verdict = KetoVerdict.MODERATE,
                verdictReason = "Lower-sugar berry with helpful fiber; ideal in 1/4 to 1/2 cup keto bowl toppings.",
                per100g = Per100gMacros(
                    calories = 35.0,
                    totalCarbsG = 9.1,
                    dietaryFiberG = 2.1,
                    totalSugarsG = 4.6,
                    addedSugarsG = 0.0,
                    zeroImpactSugarAlcoholsG = 0.0,
                    partialImpactSugarAlcoholsG = 0.0,
                    netCarbsG = 7.0,
                    proteinG = 0.4,
                    fatG = 0.1
                ),
                portionPresets = listOf(
                    PortionPreset("1/4 cup", 38.0),
                    PortionPreset("1/2 cup", 75.0),
                    PortionPreset("1 cup", 150.0),
                    PortionPreset("100g", 100.0)
                ),
                isStarred = true,
                createdAtMillis = now - 2000L
            ),
            FoodItem(
                id = "starter-keto-granola",
                itemName = "Keto Almond & Pecan Granola",
                sourceType = SourceType.PACKAGED_LABEL,
                verdict = KetoVerdict.KETO_FRIENDLY,
                verdictReason = "Nut-and-seed base sweetened with erythritol and monk fruit for minimal glycemic impact.",
                per100g = Per100gMacros(
                    calories = 510.0,
                    totalCarbsG = 28.0,
                    dietaryFiberG = 11.0,
                    totalSugarsG = 2.0,
                    addedSugarsG = 0.0,
                    zeroImpactSugarAlcoholsG = 12.0,
                    partialImpactSugarAlcoholsG = 0.0,
                    netCarbsG = 5.0,
                    proteinG = 16.0,
                    fatG = 42.0
                ),
                portionPresets = listOf(
                    PortionPreset("1/4 cup", 30.0),
                    PortionPreset("1 serving (35g)", 35.0),
                    PortionPreset("1/2 cup", 60.0),
                    PortionPreset("1 tbsp", 8.0),
                    PortionPreset("100g", 100.0)
                ),
                ingredientsAudit = IngredientsAudit(
                    sweetenersDetected = listOf(
                        SweetenerFinding(
                            name = "Erythritol",
                            category = SweetenerCategory.ZERO_GI,
                            note = "Zero glycemic impact — 100% subtracted from net carbs."
                        ),
                        SweetenerFinding(
                            name = "Monk Fruit Extract",
                            category = SweetenerCategory.ZERO_GI,
                            note = "Zero-carb natural sweetener."
                        )
                    )
                ),
                isStarred = true,
                createdAtMillis = now - 1000L
            )
        )
        dao.upsertItems(starters.map { KetoJsonMapper.toEntity(it) })
    }
}
