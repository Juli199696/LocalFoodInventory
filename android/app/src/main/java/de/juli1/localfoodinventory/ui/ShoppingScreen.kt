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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.launch

@Composable
fun ShoppingScreen(modifier: Modifier = Modifier) {
    val shopping by Repo.shopping.collectAsState()
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { runCatching { Repo.refreshShopping() } }

    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🛒 Einkaufsliste", style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        val open = shopping.count { it.done == 0 }
        Text(
            if (shopping.isEmpty()) "Noch nichts auf der Liste. Leere Artikel (Menge 0) landen automatisch hier!"
            else "$open offen · ${shopping.size - open} erledigt",
            style = MaterialTheme.typography.bodySmall,
            color = androidx.compose.ui.graphics.Color.Gray,
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(shopping, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = s.done == 1,
                            onCheckedChange = { checked ->
                                scope.launch { runCatching { Repo.toggleShopping(s.id, checked) } }
                            },
                        )
                        Text(s.emoji, fontSize = 24.sp)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            s.name,
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (s.done == 1) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { scope.launch { runCatching { Repo.deleteShopping(s.id) } } }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Löschen")
                        }
                    }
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
                        runCatching { Repo.addShopping(name.trim()) }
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