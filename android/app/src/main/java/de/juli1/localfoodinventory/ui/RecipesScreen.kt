package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.juli1.localfoodinventory.data.DayPlan
import de.juli1.localfoodinventory.data.Recipe
import de.juli1.localfoodinventory.data.RecipeDetail
import de.juli1.localfoodinventory.data.RecipeIngredient
import de.juli1.localfoodinventory.data.Repo
import de.juli1.localfoodinventory.data.UseUpItem
import kotlinx.coroutines.launch
import kotlin.math.round

private fun fmtMenge(v: Double): String {
    val r = round(v * 100.0) / 100.0
    val s = if (r % 1.0 == 0.0) r.toLong().toString() else r.toString()
    return s.replace('.', ',')
}

@Composable
fun RecipesScreen(modifier: Modifier = Modifier, initialMode: String = "recipes") {
    var mode by remember { mutableStateOf(initialMode) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recipes by remember { mutableStateOf<List<Recipe>>(emptyList()) }
    var plan by remember { mutableStateOf<List<DayPlan>>(emptyList()) }
    var detail by remember { mutableStateOf<RecipeDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var useUpRecipes by remember { mutableStateOf<List<Recipe>>(emptyList()) }
    var ablaufend by remember { mutableStateOf<List<UseUpItem>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(initialMode) { mode = initialMode }

    fun loadSaved() {
        loading = true
        error = null
        detail = null
        scope.launch {
            runCatching {
                Repo.refreshSavedRecipes()
                recipes = Repo.saved.value.mapNotNull { s ->
                    val d = s.data
                    Recipe(
                        id = s.id,
                        name = d?.name ?: s.name,
                        beschreibung = d?.beschreibung ?: "",
                        zeitMinuten = d?.zeitMinuten ?: 0,
                        portionen = d?.portionen ?: 0,
                        zutaten = d?.zutaten?.map { it.name } ?: emptyList(),
                    )
                }
            }.onFailure { error = it.message ?: "Fehler" }
            loading = false
        }
    }

    fun loadBase() {
        loading = true
        error = null
        detail = null
        scope.launch {
            runCatching {
                recipes = Repo.getRecipeMatches(query).rezepte
            }.onFailure { error = it.message ?: "Fehler" }
            loading = false
        }
    }

    fun load(m: String) {
        mode = m
        when (m) {
            "base" -> loadBase()
            "saved" -> loadSaved()
            else -> {
                loading = true
                error = null
                detail = null
                scope.launch {
                    runCatching {
                        when (m) {
                            "recipes" -> recipes = Repo.getRecipes().rezepte
                            else -> plan = Repo.getWeeklyPlan().plan
                        }
                    }.onFailure { error = it.message ?: "Fehler" }
                    loading = false
                }
            }
        }
    }

    // Rezeptbuch + Gespeichert + Verwerten laden automatisch (Suche mit Debounce)
    LaunchedEffect(mode, query) {
        when (mode) {
            "base" -> {
                if (query.isBlank()) loadBase()
                else {
                    kotlinx.coroutines.delay(450)
                    loadBase()
                }
            }
            "saved" -> loadSaved()
            "useup" -> {
                loading = true
                error = null
                detail = null
                runCatching {
                    val res = Repo.getUseUp()
                    useUpRecipes = res.rezepte
                    ablaufend = res.ablaufend
                }.onFailure { error = it.message ?: "Fehler" }
                loading = false
            }
            else -> {}
        }
    }

    fun openDetail(rec: Recipe) {
        scope.launch {
            if (rec.id.isNotBlank()) {
                detailLoading = true
                error = null
                val d = runCatching { Repo.getRecipeDetail(rec.id) }.getOrNull()
                if (d == null) error = "Rezept-Details konnten nicht geladen werden (läuft der Server mit LLM?)"
                else detail = d
                detailLoading = false
            } else {
                // LLM-Vorschlag ohne Rezept-ID: lokal aus den Daten bauen
                val id = "llm:" + rec.name
                detail = RecipeDetail(
                    id = id,
                    name = rec.name,
                    beschreibung = rec.beschreibung,
                    zeitMinuten = rec.zeitMinuten,
                    portionen = if (rec.portionen > 0) rec.portionen else 4,
                    zutaten = rec.zutaten.map { z -> RecipeIngredient(name = z, vorhanden = !rec.fehlend.contains(z)) },
                    saved = Repo.saved.value.any { it.id == id },
                )
            }
        }
    }

    val d = detail
    if (d != null) {
        RecipeDetailView(
            modifier = modifier,
            detail = d,
            onDetailChange = { detail = it },
            onBack = { detail = null },
            onError = { error = it },
        )
        return
    }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("🤖 Rezepte", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Vorschläge und Rezeptbuch — das lokale LLM scannt die Rezepte und gleicht sie mit deinem Inventar ab. " +
                "Tippe ein Rezept für Zutaten mit Mengen, Portionsrechner und Zubereitung an.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == "recipes", onClick = { mode = "recipes" }, label = { Text("🍳 Vorschläge") })
            FilterChip(selected = mode == "base", onClick = { mode = "base" }, label = { Text("📚 Rezeptbuch") })
            FilterChip(selected = mode == "useup", onClick = { mode = "useup" }, label = { Text("⏰ Verwerten") })
            FilterChip(selected = mode == "saved", onClick = { mode = "saved" }, label = { Text("💾 Gespeichert") })
            FilterChip(selected = mode == "week", onClick = { mode = "week" }, label = { Text("📅 Wochenplan") })
        }
        if (mode == "base") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("🔍 Rezept oder Zutat suchen (z.B. Linsen)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (loading) {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        when (mode) {
                            "week" -> "🤖 KI plant die Woche ……"
                            "saved" -> "Lade gespeicherte Rezepte ……"
                            else -> "🤖 KI scannt Rezepte und prüft deinen Vorrat ……"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (mode != "saved") {
                        Text(
                            "Das lokale LLM analysiert Zutaten und Inventar — das kann eine Weile dauern.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                        )
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (!loading) {
            when (mode) {
                "week" -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (plan.isEmpty()) {
                            OutlinedButton(onClick = { load("week") }, modifier = Modifier.fillMaxWidth()) {
                                Text("📅 Wochenplan erstellen")
                            }
                        } else {
                            val fehlend = plan.flatMap { it.fehlend }.distinct()
                            if (fehlend.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            fehlend.forEach { z -> runCatching { Repo.addShopping(z) } }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("🛒 ${fehlend.size} fehlende Zutaten auf die Einkaufsliste") }
                            }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(plan) { day -> DayCard(day) }
                        }
                    }
                }
                "useup" -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (ablaufend.isNotEmpty()) {
                            Text(
                                "⏰ Laufen bald ab: " + ablaufend.joinToString(", ") { it.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusSoon,
                            )
                        }
                        if (useUpRecipes.isEmpty()) {
                            Text(
                                "Gerade verwertet kein Rezept diese Artikel — alles andere ist noch lange gut.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                            )
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(useUpRecipes) { rec -> RecipeCard(rec, verwertet = rec.verwertet) { openDetail(rec) } }
                        }
                    }
                }
                "saved" -> {
                    if (recipes.isEmpty()) {
                        Text(
                            "Noch keine Rezepte gespeichert. Öffne ein Rezept aus dem Rezeptbuch und tippe auf 💾.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray,
                        )
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recipes) { rec -> RecipeCard(rec) { openDetail(rec) } }
                    }
                }
                else -> {
                    if (recipes.isEmpty()) {
                        OutlinedButton(onClick = { load(mode) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (mode == "recipes") "🍳 Rezeptvorschläge holen" else "📚 Vorrat mit Rezeptbuch abgleichen")
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recipes) { rec -> RecipeCard(rec) { openDetail(rec) } }
                    }
                }
            }
        }
    }
}

/** Kompakte Rezeptkarte ohne Bild-Platzhalter: Name, Kurzinfo und Zutaten-Chips. */
@Composable
private fun RecipeCard(rec: Recipe, verwertet: List<String> = emptyList(), onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(rec.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (verwertet.isNotEmpty()) {
                Text(
                    "♻️ Verwertet: " + verwertet.joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusOk,
                )
            }
            val meta = buildString {
                if (rec.zeitMinuten > 0) append("⏱ ${rec.zeitMinuten} Min")
                if (rec.portionen > 0) {
                    if (isNotBlank()) append(" · ")
                    append("👥 ${rec.portionen} Portionen")
                }
            }
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (rec.zutaten.isNotEmpty()) {
                val vorhanden = rec.vorhanden
                Text(
                    if (vorhanden > 0 || rec.fehlend.isNotEmpty()) "✅ $vorhanden/${rec.zutaten.size} Zutaten da" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    rec.zutaten.take(8).forEach { z ->
                        val missing = rec.fehlend.contains(z)
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (missing) StatusExpired.copy(alpha = 0.12f) else StatusOk.copy(alpha = 0.12f),
                            ),
                        ) {
                            Text(
                                (if (missing) "❌ " else "✅ ") + z,
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    if (rec.zutaten.size > 8) {
                        Text("+${rec.zutaten.size - 8}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                }
            }
            Text(
                "Antippen für Details →",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Detailansicht: Zutaten mit Mengen + Portionsrechner + Zubereitung, speicherbar. */
@Composable
private fun RecipeDetailView(
    modifier: Modifier,
    detail: RecipeDetail,
    onDetailChange: (RecipeDetail) -> Unit,
    onBack: () -> Unit,
    onError: (String) -> Unit,
) {
    var portions by remember(detail.id) { mutableIntStateOf(if (detail.portionen > 0) detail.portionen else 4) }
    var busy by remember(detail.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val factor = if (detail.portionen > 0) portions.toDouble() / detail.portionen else 1.0
    val missing = detail.zutaten.filter { !it.vorhanden }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("⬅ Zurück") }
            Spacer(Modifier.weight(1f))
            if (detail.custom) {
                TextButton(onClick = {
                    busy = true
                    scope.launch {
                        runCatching { Repo.deleteCustomRecipe(detail.id) }
                            .onSuccess { onBack() }
                            .onFailure { onError(it.message ?: "Fehler beim Löschen") }
                        busy = false
                    }
                }, enabled = !busy) { Text("🗑 Löschen") }
            } else {
                TextButton(onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            if (detail.saved) {
                                Repo.deleteSavedRecipe(detail.id)
                                onDetailChange(detail.copy(saved = false))
                            } else {
                                Repo.saveRecipe(detail)
                                onDetailChange(detail.copy(saved = true))
                            }
                        }.onFailure { onError(it.message ?: "Fehler beim Speichern") }
                        busy = false
                    }
                }, enabled = !busy) {
                    Text(if (detail.saved) "✅ Gespeichert – entfernen?" else "💾 Speichern")
                }
            }
        }

        Text(detail.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (detail.beschreibung.isNotBlank()) {
            Text(detail.beschreibung, style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    if (detail.zeitMinuten > 0) append("⏱ ${detail.zeitMinuten} Min")
                    if (detail.source.isNotBlank()) {
                        if (isNotBlank()) append(" · ")
                        append(detail.source)
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.Gray,
            )
        }

        // Portionsrechner
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("👥 Portionen:", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { if (portions > 1) portions-- }) { Text("−", style = MaterialTheme.typography.headlineSmall) }
                Text("$portions", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { if (portions < 20) portions++ }) { Text("+", style = MaterialTheme.typography.headlineSmall) }
            }
        }

        Text("🛒 Benötigte Artikel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        detail.zutaten.forEach { z ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (z.vorhanden) "✅" else "❌", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                Text(z.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (z.menge != null) {
                    val menge = z.menge * factor
                    Text(
                        "${fmtMenge(menge)} ${z.einheit}".trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (z.vorhanden) StatusOk else StatusExpired,
                    )
                }
            }
        }
        if (missing.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        missing.forEach { z ->
                            val menge = if (z.menge != null) "${fmtMenge(z.menge * factor)} ${z.einheit}".trim() else ""
                            runCatching { Repo.addShopping(z.name, "🛒", quantity = menge) }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("🛒 ${missing.size} fehlende Artikel auf die Einkaufsliste") }
        }

        if (detail.zubereitung.isNotEmpty()) {
            Text("👨‍🍳 Zubereitung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            detail.zubereitung.forEachIndexed { i, step ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(step, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun DayCard(day: DayPlan) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(day.tag, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(day.gericht, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(day.kurz, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            if (day.fehlend.isNotEmpty()) {
                Text(
                    "Fehlt: " + day.fehlend.joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusSoon,
                )
            }
        }
    }
}