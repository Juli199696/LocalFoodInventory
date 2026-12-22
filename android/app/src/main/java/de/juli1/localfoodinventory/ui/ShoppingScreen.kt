package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.juli1.localfoodinventory.data.Repo
import de.juli1.localfoodinventory.data.ShoppingItem
import kotlinx.coroutines.launch

private fun categoryEmoji(cat: String): String = when {
    cat.contains("Getränk", true) -> "🥤"
    cat.contains("Obst", true) -> "🍎"
    cat.contains("Gemüse", true) -> "🥕"
    cat.contains("Milch", true) -> "🥛"
    cat.contains("Käse", true) || cat.contains("Wurst", true) -> "🧀"
    cat.contains("Gewürz", true) -> "🧂"
    cat.contains("Fleisch", true) -> "🥩"
    cat.contains("Fisch", true) -> "🐟"
    cat.contains("Brot", true) || cat.contains("Gebäck", true) -> "🍞"
    cat.contains("Nudel", true) || cat.contains("Reis", true) || cat.contains("Getreide", true) -> "🍚"
    cat.contains("Konserv", true) || cat.contains("Dos", true) -> "🥫"
    cat.equals("Sonstiges", true) -> "📦"
    else -> "🛒"
}

@Composable
fun ShoppingScreen(modifier: Modifier = Modifier) {
    val shopping by Repo.shopping.collectAsState()
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { runCatching { Repo.refreshShopping() } }

    val doneCount = shopping.count { it.done == 1 }
    // Nach Kategorie gruppieren („Sonstiges" ans Ende)
    val grouped = shopping.groupBy { it.category.ifBlank { "Sonstiges" } }
    val sections = grouped.entries.sortedWith(
        compareBy({ it.key.equals("Sonstiges", true) }, { it.key.lowercase() }),
    )

    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🛒 Einkaufsliste", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val open = shopping.count { it.done == 0 }
        Text(
            if (shopping.isEmpty()) "Noch nichts auf der Liste. Leere Artikel (Menge 0) landen automatisch hier!"
            else "$open offen · $doneCount erledigt",
            style = MaterialTheme.typography.bodySmall,
            color = androidx.compose.ui.graphics.Color.Gray,
        )
        if (doneCount > 0) {
            OutlinedButton(
                onClick = { scope.launch { runCatching { Repo.clearDoneShopping() } } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("🧹 $doneCount erledigte Einträge entfernen") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(sections, key = { it.key }) { (cat, list) ->
                if (sections.size > 1 || cat != "Sonstiges") {
                    Text(
                        "${categoryEmoji(cat)} $cat",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { s -> ShoppingRow(
                        s,
                        onToggle = { checked ->
                            scope.launch { runCatching { Repo.toggleShopping(s.id, checked) } }
                        },
                        onDelete = { scope.launch { runCatching { Repo.deleteShopping(s.id) } } },
                    ) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Artikel nachkaufen …") },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    scope.launch {
                        // Emoji + Katalog-Zuordnung automatisch aus den bekannten Lebensmitteln holen
                        val clean = name.trim()
                        val food = Repo.foods.value.firstOrNull {
                            it.name.contains(clean, true) || clean.contains(it.name, true)
                        }
                        runCatching {
                            Repo.addShopping(clean, emoji = food?.emoji ?: "🛒", foodId = food?.id ?: "")
                        }
                        name = ""
                    }
                },
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("Hinzufügen")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ShoppingRow(s: ShoppingItem, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = s.done == 1,
                onCheckedChange = onToggle,
            )
            Text(s.emoji, fontSize = 24.sp)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.name,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (s.done == 1) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (s.quantity.isNotBlank()) {
                    Text(
                        s.quantity,
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.Gray,
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Löschen")
            }
        }
    }
}