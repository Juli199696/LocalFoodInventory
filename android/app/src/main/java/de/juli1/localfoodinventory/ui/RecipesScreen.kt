package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.launch

@Composable
fun RecipesScreen(modifier: Modifier = Modifier) {
    var mode by remember { mutableStateOf("recipes") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recipes by remember { mutableStateOf<List<Recipe>>(emptyList()) }
    var plan by remember { mutableStateOf<List<DayPlan>>(emptyList()) }
    val scope = rememberCoroutineScope()

    fun load(m: String) {
        mode = m
        loading = true
        error = null
        scope.launch {
            runCatching {
                if (m == "recipes") {
                    recipes = Repo.getRecipes().rezepte
                } else if (m == "base") {
                    recipes = Repo.getRecipeMatches().rezepte
                } else {
                    plan = Repo.getWeeklyPlan().plan
                }
            }.onFailure { error = it.message ?: "Fehler" }
            loading = false
        }
    }

    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("🤖 KI-Rezepte", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Vorschläge auf Basis deines aktuellen Lagerbestands — das lokale LLM kocht mit, was da ist.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == "recipes",
                onClick = { mode = "recipes" },
                label = { Text("🍳 Vorschläge") },
            )
            FilterChip(
                selected = mode == "week",
                onClick = { mode = "week" },
                label = { Text("📅 Wochenplan") },
            )
            FilterChip(
                selected = mode == "base",
                onClick = { mode = "base" },
                label = { Text("📚 Vorrats-Matching") },
            )
        }
        Button(
            onClick = { load(mode) },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when (mode) {
                    "recipes" -> "🍳 Rezeptvorschläge holen"
                    "week" -> "📅 Wochenplan erstellen"
                    else -> "📚 Vorrat mit Rezeptbuch abgleichen"
                },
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
                    Text("🤖 KI kocht und rechnet……", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Das lokale LLM analysiert deinen Vorrat — das kann eine Weile dauern.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (mode == "recipes" || mode == "base") {
                items(recipes) { rec -> RecipeCard(rec) }
            } else {
                items(plan) { day -> DayCard(day) }
            }
        }
    }
}

@Composable
private fun RecipeCard(rec: Recipe) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(rec.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "⏱ ${rec.zeitMinuten} Min · 👥 ${rec.portionen} Portionen · ✅ ${rec.vorhanden}/${rec.zutaten.size} Zutaten da",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(rec.beschreibung, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                rec.zutaten.forEach { z ->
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