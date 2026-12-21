package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.juli1.localfoodinventory.data.Food
import de.juli1.localfoodinventory.data.Item
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun AddItemDialog(location: String, onDismiss: () -> Unit) {
    val foods by Repo.foods.collectAsState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedFood by remember { mutableStateOf<Food?>(null) }
    var quantity by remember { mutableStateOf("1") }
    var targetLocation by remember { mutableStateOf(location) }
    var useMhd by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    val filtered = remember(query, foods) {
        if (query.isBlank()) foods.take(80)
        else foods.filter {
            it.name.contains(query, ignoreCase = true) || it.category.contains(query, ignoreCase = true)
        }.take(80)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                enabled = selectedFood != null && !busy,
                onClick = {
                    val food = selectedFood ?: return@Button
                    val qty = quantity.toDoubleOrNull() ?: 1.0
                    val mhd = if (useMhd) {
                        LocalDate.now().plusDays(food.shelfLifeDays.toLong()).toString()
                    } else ""
                    busy = true
                    scope.launch {
                        runCatching {
                            Repo.addItem(
                                Item(
                                    id = 0,
                                    foodId = food.id,
                                    name = food.name,
                                    category = food.category,
                                    location = targetLocation,
                                    quantity = qty,
                                    unit = food.unit,
                                    emoji = food.emoji,
                                    expiresAt = mhd,
                                ),
                            )
                        }
                        busy = false
                        onDismiss()
                    }
                },
            ) { Text(if (busy) "…" else "Hinzufügen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
        title = { Text("Artikel hinzufügen", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.height(420.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Suchen…") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = targetLocation == "fridge",
                        onClick = { targetLocation = "fridge" },
                        label = { Text("🧊 Kühlschrank") },
                    )
                    FilterChip(
                        selected = targetLocation == "pantry",
                        onClick = { targetLocation = "pantry" },
                        label = { Text("📦 Lager") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = quantity,
                        onValueChange = { quantity = it },
                        label = { Text("Menge") },
                        singleLine = true,
                        modifier = Modifier.width(110.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(selectedFood?.unit ?: "", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    FilterChip(
                        selected = useMhd,
                        onClick = { useMhd = !useMhd },
                        label = { Text(if (useMhd) "MHD: typisch" else "Ohne MHD") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(filtered, key = { it.id }) { food ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { selectedFood = food }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(food.emoji, fontSize = 24.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(food.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    food.category,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                            if (selectedFood?.id == food.id) {
                                Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                "Nichts gefunden – Artikel über den Scan-Reiter anlegen oder Suchbegriff ändern.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
    )
}

