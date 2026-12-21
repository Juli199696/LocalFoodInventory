package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.sp
import de.juli1.localfoodinventory.data.Item
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Schnellaktionen für einen Artikel: auf die Einkaufsliste, löschen oder MHD korrigieren.
 * Wird z.B. angetippt, wenn ein Artikel abgelaufen ist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemQuickSheet(item: Item, onDismiss: () -> Unit, scope: CoroutineScope = rememberCoroutineScope()) {
    val sheetState = rememberModalBottomSheetState()
    var showMhd by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.emoji, fontSize = 34.sp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val expired = item.status == "expired"
                    val days = runCatching {
                        ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(item.expiresAt.take(10)))
                    }.getOrNull()
                    val label = when {
                        expired && days != null -> "⚠️ seit ${-days} Tagen abgelaufen"
                        days != null -> "⏰ läuft in $days Tagen ab"
                        else -> "Kein MHD hinterlegt"
                    }
                    Text(label, color = if (expired) StatusExpired else StatusSoon, fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = {
                    scope.launch {
                        runCatching {
                            Repo.addShopping(item.name, item.emoji, item.foodId ?: "")
                            Repo.deleteItem(item.id)
                        }
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("🛒 Auf die Einkaufsliste")
            }
            Text(
                "Der Artikel wird danach aus dem Bestand entfernt.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showMhd = !showMhd }) { Text("✏️ MHD korrigieren") }
                OutlinedButton(onClick = {
                    scope.launch {
                        runCatching { Repo.deleteItem(item.id) }
                        onDismiss()
                    }
                }) { Text("🗑 Löschen", color = StatusExpired) }
            }
            if (showMhd) {
                MhdRow(
                    effective = item.expiresAt.ifBlank { null },
                    auto = false,
                    onPick = { iso ->
                        scope.launch {
                            runCatching { Repo.updateItem(item.copy(expiresAt = iso)) }
                            onDismiss()
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}