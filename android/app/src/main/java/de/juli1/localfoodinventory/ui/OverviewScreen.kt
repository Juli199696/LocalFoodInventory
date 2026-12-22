package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import de.juli1.localfoodinventory.net.Api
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.juli1.localfoodinventory.data.Item
import de.juli1.localfoodinventory.data.Repo
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewScreen(modifier: Modifier = Modifier, onUseUp: () -> Unit = {}) {
    val items by Repo.items.collectAsState()
    val soon = items.filter { it.status == "soon" }.sortedBy { it.expiresAt }
    val expired = items.filter { it.status == "expired" }.sortedBy { it.expiresAt }
    val fridgeCount = items.count { it.location == "fridge" }
    val pantryCount = items.count { it.location == "pantry" }
    var actionItem by remember { mutableStateOf<Item?>(null) }

    LazyColumn(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Übersicht", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Gesamt", "${items.size}", "Artikel", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatCard("Bald fällig", "${soon.size}", "≤ 3 Tage", StatusSoon, Modifier.weight(1f))
                StatCard("Abgelaufen", "${expired.size}", "handeln!", StatusExpired, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("🧊 Kühlschrank", "$fridgeCount", "Artikel", FridgeBlue, Modifier.weight(1f))
                StatCard("📦 Lager", "$pantryCount", "Artikel", PantryAmber, Modifier.weight(1f))
            }
        }

        if (expired.isNotEmpty() || soon.isNotEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("⏰ Vorrat retten", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val names = (expired + soon).take(4).joinToString(", ") { it.name }
                        val rest = (expired.size + soon.size).let { if (it > 4) " +${it - 4} weitere" else "" }
                        Text(
                            "$names$rest",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                        )
                        OutlinedButton(onClick = onUseUp, modifier = Modifier.fillMaxWidth()) {
                            Text("🍳 Rezepte finden, die sie verwerten")
                        }
                    }
                }
            }
        }

        if (expired.isNotEmpty() || soon.isEmpty()) {
            item { SectionHeader(if (expired.isNotEmpty()) "⚠️ Abgelaufen" else "Ablauf-Liste") }
            item {
                Text(
                    "💡 Tippe auf einen Artikel für Schnellaktionen: Einkaufsliste, Löschen oder MHD korrigieren.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
            }
        }
        if (expired.isNotEmpty()) {
            items(expired) { ItemRow(it, onClick = { actionItem = it }) }
        }
        if (soon.isNotEmpty()) {
            if (expired.isEmpty()) item { SectionHeader("⏰ Bald fällig") }
            items(soon) { ItemRow(it, onClick = { actionItem = it }) }
        }
        if (expired.isEmpty() && soon.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🎉", fontSize = 40.sp)
                        Text(
                            "Alles im grünen Bereich — nichts läuft bald ab.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
        if (items.isNotEmpty()) {
            item { SectionHeader("📦 Alle Artikel (${items.size})") }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items.sortedBy { it.name.lowercase() }.forEach { it ->
                        Card(
                            Modifier.width(96.dp).clickable { actionItem = it },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ) {
                            Column(
                                Modifier.padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val url = photoUrl(it)
                                if (url.isNotBlank()) {
                                    AsyncImage(
                                        model = url,
                                        contentDescription = it.name,
                                        modifier = Modifier.size(56.dp),
                                        contentScale = ContentScale.Fit,
                                    )
                                } else {
                                    Text(
                                        it.emoji,
                                        fontSize = 28.sp,
                                        modifier = Modifier.size(56.dp),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    it.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    "${it.quantity.toInt()} ${it.unit}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Gray,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    actionItem?.let { item ->
        ItemQuickSheet(item = item, onDismiss = { actionItem = null })
    }
}

@Composable
private fun StatCard(label: String, value: String, sub: String, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = color)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun ItemRow(item: Item, onClick: () -> Unit) {
    val color = if (item.status == "expired") StatusExpired else StatusSoon
    val days = runCatching {
        ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(item.expiresAt.take(10)))
    }.getOrNull()
    val daysLabel = when {
        days == null -> ""
        days < 0 -> "${-days} Tage über"
        days == 0L -> "heute!"
        else -> "in $days Tagen"
    }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.emoji, fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (item.location == "fridge") "🧊 Kühlschrank" else "📦 Lager") +
                        " · " + item.quantity.toInt() + " " + item.unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
            }
            Text(daysLabel, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
        }
    }
}

/** Foto-URL eines Artikels: eigenes Foto (Barcode) oder Katalog-Photo, sonst leer. */
private fun photoUrl(item: Item): String {
    if (item.photo.isNotBlank()) {
        return if (item.photo.startsWith("http")) item.photo else Api.absolute(item.photo)
    }
    return Repo.foodPhotoUrl(item.foodId)
}
