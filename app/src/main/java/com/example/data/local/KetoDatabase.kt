package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.BowlIngredient
import com.example.model.FoodItem
import com.example.model.IngredientsAudit
import com.example.model.KetoVerdict
import com.example.model.Per100gMacros
import com.example.model.PortionPreset
import com.example.model.SavedBowl
import com.example.model.SourceType
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "food_items")
data class FoodItemEntity(
    @PrimaryKey val id: String,
    val itemName: String,
    val sourceType: String,
    val verdict: String,
    val verdictReason: String,
    val per100gJson: String,
    val portionPresetsJson: String,
    val ingredientsAuditJson: String,
    val isStarred: Boolean,
    val createdAtMillis: Long,
    val isSampleResponse: Boolean
)

@Entity(tableName = "saved_bowls")
data class SavedBowlEntity(
    @PrimaryKey val id: String,
    val name: String,
    val ingredientsJson: String,
    val createdAtMillis: Long
)

@Dao
interface KetoDao {
    @Query("SELECT * FROM food_items ORDER BY createdAtMillis DESC")
    fun observeAllItems(): Flow<List<FoodItemEntity>>

    @Query("SELECT * FROM food_items ORDER BY createdAtMillis DESC")
    suspend fun getAllItemsOnce(): List<FoodItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: FoodItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<FoodItemEntity>)

    @Query("UPDATE food_items SET isStarred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("DELETE FROM food_items WHERE id = :id")
    suspend fun deleteItemById(id: String)

    @Query("SELECT * FROM saved_bowls ORDER BY createdAtMillis DESC")
    fun observeSavedBowls(): Flow<List<SavedBowlEntity>>

    @Query("SELECT * FROM saved_bowls ORDER BY createdAtMillis DESC")
    suspend fun getSavedBowlsOnce(): List<SavedBowlEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBowl(bowl: SavedBowlEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBowls(bowls: List<SavedBowlEntity>)

    @Query("DELETE FROM saved_bowls WHERE id = :id")
    suspend fun deleteBowlById(id: String)
}

@Database(
    entities = [FoodItemEntity::class, SavedBowlEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ketoDao(): KetoDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "isitketo_text_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

object KetoJsonMapper {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val per100gAdapter = moshi.adapter(Per100gMacros::class.java)
    private val auditAdapter = moshi.adapter(IngredientsAudit::class.java)
    private val presetsType = Types.newParameterizedType(List::class.java, PortionPreset::class.java)
    private val presetsAdapter = moshi.adapter<List<PortionPreset>>(presetsType)
    private val bowlIngredientsType = Types.newParameterizedType(List::class.java, BowlIngredient::class.java)
    private val bowlIngredientsAdapter = moshi.adapter<List<BowlIngredient>>(bowlIngredientsType)

    fun toEntity(item: FoodItem): FoodItemEntity = FoodItemEntity(
        id = item.id,
        itemName = item.itemName,
        sourceType = item.sourceType.name,
        verdict = item.verdict.name,
        verdictReason = item.verdictReason,
        per100gJson = per100gAdapter.toJson(item.per100g),
        portionPresetsJson = presetsAdapter.toJson(item.portionPresets),
        ingredientsAuditJson = auditAdapter.toJson(item.ingredientsAudit),
        isStarred = item.isStarred,
        createdAtMillis = item.createdAtMillis,
        isSampleResponse = item.isSampleResponse
    )

    fun toDomain(entity: FoodItemEntity): FoodItem {
        val per100g = per100gAdapter.fromJson(entity.per100gJson)
            ?: Per100gMacros(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val presets = presetsAdapter.fromJson(entity.portionPresetsJson).orEmpty()
        val audit = auditAdapter.fromJson(entity.ingredientsAuditJson) ?: IngredientsAudit()
        return FoodItem(
            id = entity.id,
            itemName = entity.itemName,
            sourceType = runCatching { SourceType.valueOf(entity.sourceType) }
                .getOrDefault(SourceType.PACKAGED_LABEL),
            verdict = runCatching { KetoVerdict.valueOf(entity.verdict) }
                .getOrDefault(KetoVerdict.MODERATE),
            verdictReason = entity.verdictReason,
            per100g = per100g,
            portionPresets = presets,
            ingredientsAudit = audit,
            isStarred = entity.isStarred,
            createdAtMillis = entity.createdAtMillis,
            isSampleResponse = entity.isSampleResponse
        )
    }

    fun toEntity(bowl: SavedBowl): SavedBowlEntity = SavedBowlEntity(
        id = bowl.id,
        name = bowl.name,
        ingredientsJson = bowlIngredientsAdapter.toJson(bowl.ingredients),
        createdAtMillis = bowl.createdAtMillis
    )

    fun toDomain(entity: SavedBowlEntity): SavedBowl {
        val ingredients = bowlIngredientsAdapter.fromJson(entity.ingredientsJson).orEmpty()
        return SavedBowl(
            id = entity.id,
            name = entity.name,
            ingredients = ingredients,
            createdAtMillis = entity.createdAtMillis
        )
    }
}
