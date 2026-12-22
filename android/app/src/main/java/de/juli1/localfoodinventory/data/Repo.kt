package de.juli1.localfoodinventory.data

import android.content.Context
import de.juli1.localfoodinventory.net.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Zentraler Speicher: Server-URL, Lebensmittel-Katalog und Inventar. */
object Repo {
    private const val PREFS = "lfi"
    private const val KEY_URL = "server_url"
    const val DEFAULT_URL = "http://192.168.240.1:8095"

    private val _serverUrl = MutableStateFlow(DEFAULT_URL)
    val serverUrl = _serverUrl.asStateFlow()

    private val _foods = MutableStateFlow<List<Food>>(emptyList())
    val foods = _foods.asStateFlow()

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items = _items.asStateFlow()

    private val _shopping = MutableStateFlow<List<ShoppingItem>>(emptyList())
    val shopping = _shopping.asStateFlow()

    private val _saved = MutableStateFlow<List<SavedRecipe>>(emptyList())
    val saved = _saved.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun loadServerUrl(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val url = prefs.getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL
        _serverUrl.value = url
        Api.baseUrl = url
    }

    fun saveServerUrl(context: Context, url: String) {
        val clean = url.trim().ifEmpty { DEFAULT_URL }
        _serverUrl.value = clean
        Api.baseUrl = clean
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_URL, clean).apply()
    }

    private suspend fun <T> api(block: suspend () -> T): T {
        _loading.value = true
        _error.value = null
        try {
            return withContext(Dispatchers.IO) { block() }
        } catch (e: Exception) {
            _error.value = e.message ?: "Fehler"
            throw e
        } finally {
            _loading.value = false
        }
    }

    suspend fun refreshFoods() {
        api {
            val body = Api.get("/api/foods")
            val list = Api.json.decodeFromString<List<Food>>(body)
            _foods.value = list
        }
    }

    suspend fun refreshItems() {
        api {
            val body = Api.get("/api/items")
            _items.value = Api.json.decodeFromString<List<Item>>(body)
        }
    }

    suspend fun addItem(item: Item): Item = api {
        val payload = Api.json.encodeToString(Item.serializer(), item)
        val body = Api.post("/api/items", payload)
        val created = Api.json.decodeFromString<Item>(body)
        refreshItems()
        created
    }

    suspend fun updateItem(item: Item) = api {
        val payload = Api.json.encodeToString(Item.serializer(), item)
        Api.patch("/api/items/${item.id}", payload)
        refreshItems()
    }

    suspend fun deleteItem(id: Int) = api {
        Api.delete("/api/items/$id")
        refreshItems()
    }

    suspend fun refreshShopping() {
        api {
            val body = Api.get("/api/shopping")
            _shopping.value = Api.json.decodeFromString<List<ShoppingItem>>(body)
        }
    }

    suspend fun addShopping(name: String, emoji: String = "🛒", foodId: String = "", quantity: String = "") = api {
        val req = ShoppingInReq(name = name, emoji = emoji, foodId = foodId, quantity = quantity)
        val payload = Api.json.encodeToString(ShoppingInReq.serializer(), req)
        Api.post("/api/shopping", payload)
        refreshShopping()
    }

    suspend fun toggleShopping(id: Int, done: Boolean) = api {
        Api.patch("/api/shopping/$id", """{"done":$done}""")
        refreshShopping()
    }

    suspend fun deleteShopping(id: Int) = api {
        Api.delete("/api/shopping/$id")
        refreshShopping()
    }

    suspend fun lookupBarcode(code: String): BarcodeProduct = api {
        val body = Api.get("/api/barcode/$code")
        Api.json.decodeFromString(body)
    }

    suspend fun scanPhoto(file: java.io.File, location: String = ""): ScanResult = api {
        val path = if (location.isBlank()) "/api/scan" else "/api/scan?location=$location"
        val body = Api.postMultipart(path, file)
        Api.json.decodeFromString(body)
    }

    suspend fun health(): Boolean = api {
        Api.get("/api/health").contains("\"ok\":true")
    }

    suspend fun getRecipes(): RecipeResult = api {
        Api.json.decodeFromString(Api.get("/api/recipes"))
    }

    suspend fun getWeeklyPlan(): WeekPlan = api {
        Api.json.decodeFromString(Api.get("/api/weekly_plan"))
    }

    suspend fun getRecipeMatches(q: String = ""): RecipeResult = api {
        val query = if (q.isBlank()) "" else "?q=" + java.net.URLEncoder.encode(q, "UTF-8")
        Api.json.decodeFromString(Api.get("/api/recipe_matches$query"))
    }

    /** Stiller Abruf der Artikel für den Benachrichtigungs-Worker (ohne Lade-Status). */
    suspend fun refreshItemsForNotifier(): List<Item> = withContext(Dispatchers.IO) {
        val body = Api.get("/api/items")
        Api.json.decodeFromString<List<Item>>(body)
    }

    /** Komplettes Backup (JSON-String) vom Server holen. */
    suspend fun exportJson(): String = api { Api.get("/api/export") }

    /** Backup-JSON importiert (ersetzt Inventar, Einkaufsliste, gespeicherte Rezepte). */
    suspend fun importJson(json: String): String = api { Api.post("/api/import", json) }

    // ---------- Dark-Mode-Einstellung (null = System) ----------
    private val _darkMode = MutableStateFlow<Boolean?>(null)
    val darkMode = _darkMode.asStateFlow()

    fun loadDarkMode(context: Context) {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("dark_mode", "auto")
        _darkMode.value = when (v) { "on" -> true; "off" -> false; else -> null }
    }

    fun saveDarkMode(context: Context, mode: Boolean?) {
        _darkMode.value = mode
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("dark_mode", when (mode) { true -> "on"; false -> "off"; null -> "auto" }).apply()
    }

    suspend fun clearDoneShopping() = api {
        Api.delete("/api/shopping/done")
        refreshShopping()
    }

    suspend fun getUseUp(): UseUpResult = api {
        Api.json.decodeFromString(Api.get("/api/use_up"))
    }

    /** Rezeptfoto per KI lesen (ohne zu speichern). */
    suspend fun scanRecipe(file: java.io.File): RecipeDetail = api {
        val body = Api.postMultipart("/api/recipes_scan", file)
        Api.json.decodeFromString(body)
    }

    suspend fun saveCustomRecipe(d: RecipeDetail): String = api {
        val req = CustomRecipeInReq(
            id = d.id, name = d.name, portionen = d.portionen, zeitMinuten = d.zeitMinuten,
            zutaten = d.zutaten, zubereitung = d.zubereitung, source = d.source,
        )
        val payload = Api.json.encodeToString(CustomRecipeInReq.serializer(), req)
        val body = Api.post("/api/custom_recipes", payload)
        Api.json.decodeFromString<CustomSaveResp>(body).id
    }

    suspend fun deleteCustomRecipe(id: String) = api {
        Api.delete("/api/custom_recipes/$id")
    }

    suspend fun getRecipeDetail(id: String): RecipeDetail = api {
        Api.json.decodeFromString(Api.get("/api/recipe_detail/$id"))
    }

    suspend fun refreshSavedRecipes() {
        api {
            val body = Api.get("/api/recipes_saved")
            _saved.value = Api.json.decodeFromString<SavedResult>(body).rezepte
        }
    }

    suspend fun saveRecipe(detail: RecipeDetail) = api {
        val req = SavedInReq(id = detail.id, name = detail.name, data = detail.copy(saved = true))
        val payload = Api.json.encodeToString(SavedInReq.serializer(), req)
        Api.post("/api/recipes_saved", payload)
        refreshSavedRecipes()
    }

    suspend fun deleteSavedRecipe(id: String) = api {
        Api.delete("/api/recipes_saved/$id")
        refreshSavedRecipes()
    }

    /** Foto-URL eines Katalogartikels (oder leer, wenn noch keines gecacht ist). */
    fun foodPhotoUrl(foodId: String?): String {
        if (foodId == null) return ""
        val food = _foods.value.firstOrNull { it.id == foodId } ?: return ""
        return if (food.photo.isNotBlank()) Api.absolute(food.photo) else ""
    }
}
