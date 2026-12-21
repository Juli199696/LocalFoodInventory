@file:OptIn(ExperimentalMaterial3Api::class)

package de.juli1.localfoodinventory.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.juli1.localfoodinventory.data.Item
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun InventoryScreen(location: String, modifier: Modifier = Modifier, context: Context) {
    val items by Repo.items.collectAsState()
    val loading by Repo.loading.collectAsState()
    val error by Repo.error.collectAsState()
    val scoped = items.filter { it.location == location }
    val alerts = scoped.filter { it.status != "ok" }
    val expiredCount = alerts.count { it.status == "expired" }
    val soonCount = alerts.count { it.status == "soon" }
    var showAdd by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Item?>(null) }
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 12.dp),
            ) {
                Text(
                    if (location == "fridge") "🧊 Kühlschrank" else "📦 Lager",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(12.dp))
                SuggestionChip(onClick = {}, label = { Text("${scoped.size} Artikel") })
            }

            if (alerts.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (expiredCount > 0) StatusExpired.copy(alpha = 0.12f)
                        else StatusSoon.copy(alpha = 0.12f),
                    ),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Warning, null,
                            tint = if (expiredCount > 0) StatusExpired else StatusSoon,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$expiredCount abgelaufen · $soonCount laufen bald ab",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            if (error != null && scoped.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("⚠️ Server nicht erreichbar", style = MaterialTheme.typography.titleMedium)
                    Text(error ?: "", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { scope.launch { runCatching { Repo.refreshItems() } } }) {
                        Text("Erneut versuchen")
                    }
                }
            } else if (loading && scoped.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 48.dp))
            } else if (scoped.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(if (location == "fridge") "🧊" else "📦", fontSize = 64.sp)
                    Text("Noch nichts hier drin", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tippe auf „+“ um Artikel hinzuzufügen oder zu scannen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 170.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(scoped, key = { it.id }) { item ->
                        ItemCard(item = item, onClick = { selected = item })
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text("Artikel") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (showAdd) {
        AddItemDialog(location = location, onDismiss = { showAdd = false })
    }

    selected?.let { item ->
        ItemActionsSheet(item = item, onDismiss = { selected = null }, scope = scope)
    }
}

@Composable
private fun ItemCard(item: Item, onClick: () -> Unit) {
    val borderColor = when (item.status) {
        "expired" -> StatusExpired
        "soon" -> StatusSoon
        else -> Color.Transparent
    }
    val photoUrl = Repo.foodPhotoUrl(item.foodId).ifBlank { item.photo }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().border(2.dp, borderColor, MaterialTheme.shapes.medium),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.4f)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                if (photoUrl.isNotBlank()) {
                    AsyncImage(
                        model = photoUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp),
                    )
                } else {
                    Text(item.emoji, fontSize = 44.sp)
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val qty = if (item.quantity % 1.0 == 0.0) item.quantity.toInt().toString() else item.quantity.toString()
                Text("$qty ${item.unit}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                if (item.expiresAt.isNotBlank()) {
                    val days = runCatching {
                        java.time.temporal.ChronoUnit.DAYS.between(
                            LocalDate.now(),
                            LocalDate.parse(item.expiresAt.take(10)),
                        )
                    }.getOrNull()
                    if (days != null) {
                        val label = when {
                            days < 0 -> "abgelaufen seit ${-days} T."
                            days == 0L -> "heute abgelaufen!"
                            else -> "noch $days Tage"
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = when (item.status) {
                                "expired" -> StatusExpired
                                "soon" -> StatusSoon
                                else -> Color.Gray
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemActionsSheet(item: Item, onDismiss: () -> Unit, scope: CoroutineScope) {
    val sheetState = rememberModalBottomSheetState()
    var current by remember { mutableStateOf(item) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.emoji, fontSize = 36.sp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(current.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        current.category.ifBlank { current.unit },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    scope.launch {
                        val updated = current.copy(quantity = (current.quantity - 1).coerceAtLeast(0.0))
                        current = updated
                        Repo.updateItem(updated)
                    }
                }) { Text("− 1") }
                val q = if (current.quantity % 1.0 == 0.0) current.quantity.toInt() else current.quantity
                Text(
                    "$q ${current.unit}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                OutlinedButton(onClick = {
                    scope.launch {
                        val updated = current.copy(quantity = current.quantity + 1)
                        current = updated
                        Repo.updateItem(updated)
                    }
                }) { Text("+ 1") }
            }
            Spacer(Modifier.height(16.dp))
            Text("Ablaufdatum:", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("In 3 Tagen" to 3L, "In 1 Woche" to 7L, "In 2 Wochen" to 14L).forEach { (label, days) ->
                    SuggestionChip(
                        onClick = {
                            scope.launch {
                                val updated = current.copy(
                                    expiresAt = LocalDate.now().plusDays(days).format(DateTimeFormatter.ISO_DATE),
                                )
                                current = updated
                                Repo.updateItem(updated)
                            }
                        },
                        label = { Text(label) },
                    )
                }
                SuggestionChip(
                    onClick = {
                        scope.launch {
                            val updated = current.copy(expiresAt = "")
                            current = updated
                            Repo.updateItem(updated)
                        }
                    },
                    label = { Text("Kein MHD") },
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val target = if (current.location == "fridge") "pantry" else "fridge"
                OutlinedButton(onClick = {
                    scope.launch {
                        Repo.updateItem(current.copy(location = target))
                        onDismiss()
                    }
                }) { Text(if (target == "fridge") "→ Kühlschrank" else "→ Lager") }
                OutlinedButton(onClick = {
                    scope.launch {
                        Repo.addShopping(current.name, current.emoji, current.foodId ?: "")
                        onDismiss()
                    }
                }) { Text("🛒 Einkaufsliste") }
                OutlinedButton(onClick = {
                    scope.launch {
                        Repo.deleteItem(current.id)
                        onDismiss()
                    }
                }) { Text("Löschen", color = StatusExpired) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
