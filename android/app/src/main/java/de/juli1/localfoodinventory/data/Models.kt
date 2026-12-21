package de.juli1.localfoodinventory.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Food(
    val id: String,
    val name: String,
    val category: String = "",
    val location: String = "pantry",
    val unit: String = "Stück",
    @SerialName("shelf_life_days") val shelfLifeDays: Int = 30,
    val emoji: String = "📦",
    @SerialName("off_query") val offQuery: String = "",
    val photo: String = "",
)

@Serializable
data class Item(
    val id: Int,
    @SerialName("food_id") val foodId: String? = null,
    val name: String,
    val category: String = "",
    val location: String = "pantry",
    val quantity: Double = 1.0,
    val unit: String = "Stück",
    val barcode: String = "",
    val emoji: String = "📦",
    val photo: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("added_at") val addedAt: String = "",
    val note: String = "",
    val status: String = "ok",
)

@Serializable
data class BarcodeProduct(
    val code: String,
    val name: String = "",
    val brand: String = "",
    val quantity: String = "",
    val image: String = "",
    val category: String = "",
    val suggested: Food? = null,
)

@Serializable
data class ShoppingItem(
    val id: Int,
    val name: String,
    @SerialName("food_id") val foodId: String = "",
    val emoji: String = "🛒",
    val quantity: String = "",
    val done: Int = 0,
)

@Serializable
data class ShoppingInReq(
    val name: String,
    @SerialName("food_id") val foodId: String = "",
    val emoji: String = "🛒",
    val quantity: String = "",
)

@Serializable
data class Recipe(
    val id: String = "",
    val name: String,
    val beschreibung: String = "",
    @SerialName("zeit_minuten") val zeitMinuten: Int = 0,
    val portionen: Int = 0,
    val zutaten: List<String> = emptyList(),
    val vorhanden: Int = 0,
    val fehlend: List<String> = emptyList(),
)

@Serializable
data class RecipeResult(val rezepte: List<Recipe> = emptyList())

@Serializable
data class RecipeIngredient(
    val name: String,
    val menge: Double? = null,
    val einheit: String = "",
    val vorhanden: Boolean = false,
)

@Serializable
data class RecipeDetail(
    val id: String,
    val name: String,
    val beschreibung: String = "",
    @SerialName("zeit_minuten") val zeitMinuten: Int = 0,
    val portionen: Int = 4,
    val zutaten: List<RecipeIngredient> = emptyList(),
    val zubereitung: List<String> = emptyList(),
    val source: String = "",
    val saved: Boolean = false,
)

@Serializable
data class SavedRecipe(
    val id: String,
    val name: String,
    val data: RecipeDetail? = null,
    @SerialName("added_at") val addedAt: String = "",
)

@Serializable
data class SavedResult(val rezepte: List<SavedRecipe> = emptyList())

@Serializable
data class SavedInReq(
    val id: String,
    val name: String,
    val data: RecipeDetail,
)

@Serializable
data class DayPlan(
    val tag: String = "",
    val gericht: String = "",
    val kurz: String = "",
    val zutaten: List<String> = emptyList(),
    val fehlend: List<String> = emptyList(),
)

@Serializable
data class WeekPlan(val plan: List<DayPlan> = emptyList())

@Serializable
data class ScanItem(
    val name: String,
    val menge: String = "",
    val sicherheit: String = "",
    val matched: Boolean = false,
    val food: Food? = null,
)

@Serializable
data class ScanResult(
    val location: String = "pantry",
    val raw: String = "",
    val items: List<ScanItem> = emptyList(),
)
