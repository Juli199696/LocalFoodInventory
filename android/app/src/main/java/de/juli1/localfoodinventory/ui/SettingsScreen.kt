package de.juli1.localfoodinventory.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, context: Context) {
    val serverUrl by Repo.serverUrl.collectAsState()
    var urlInput by remember(serverUrl) { mutableStateOf(serverUrl) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mehr", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Server-Verbindung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Adresse des LocalFoodInventory-Servers (z.B. im Docker-Container auf deinem PC). " +
                        "Im Waydroid-Emulator ist der Host unter 192.168.240.1 erreichbar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Server-URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    Button(onClick = {
                        Repo.saveServerUrl(context, urlInput)
                        status = "Gespeichert ✓"
                        scope.launch {
                            checking = true
                            val ok = runCatching { Repo.health() }.getOrDefault(false)
                            status = if (ok) "Verbunden ✓" else "Gespeichert, aber Server antwortet nicht"
                            checking = false
                        }
                    }) { Text("Speichern & testen") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        scope.launch {
                            checking = true
                            runCatching {
                                Repo.refreshFoods()
                                Repo.refreshItems()
                            }
                            checking = false
                        }
                    }) { Text("Daten aktualisieren") }
                }
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Über", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("LocalFoodInventory 1.0.0", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Vorrats-Tracker für zuhause: Kühlschrank & Lager, Barcode-Scan (OpenFoodFacts) " +
                        "und KI-Fotoanalyse über ein lokales LLM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
            }
        }
    }
}
