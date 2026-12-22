package de.juli1.localfoodinventory.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.juli1.localfoodinventory.BuildConfig
import de.juli1.localfoodinventory.data.Repo
import de.juli1.localfoodinventory.data.Updater
import de.juli1.localfoodinventory.net.GitHubApi
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, context: Context, onOpenScan: () -> Unit = {}) {
    val serverUrl by Repo.serverUrl.collectAsState()
    val darkMode by Repo.darkMode.collectAsState()
    var urlInput by remember(serverUrl) { mutableStateOf(serverUrl) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf(Updater.token(context)) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<GitHubApi.Release?>(null) }
    var downloadProgress by remember { mutableStateOf<Int?>(null) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingExport
        pendingExport = null
        if (uri != null && json != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    backupStatus = "✅ Export gespeichert"
                }.onFailure { backupStatus = "Export-Fehler: ${it.message}" }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            scope.launch {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                        ?: error("Datei nicht lesbar")
                    Repo.importJson(text)
                    runCatching { Repo.refreshFoods() }
                    runCatching { Repo.refreshItems() }
                    runCatching { Repo.refreshShopping() }
                    backupStatus = "✅ Import erfolgreich — alle Geräte synchronisieren sich neu"
                }.onFailure { backupStatus = "Import-Fehler: ${it.message}" }
                backupBusy = false
            }
        }
    }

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
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🎨 Dark Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = darkMode == null,
                        onClick = { Repo.saveDarkMode(context, null) },
                        label = { Text("📱 System") },
                    )
                    FilterChip(
                        selected = darkMode == false,
                        onClick = { Repo.saveDarkMode(context, false) },
                        label = { Text("☀️ Hell") },
                    )
                    FilterChip(
                        selected = darkMode == true,
                        onClick = { Repo.saveDarkMode(context, true) },
                        label = { Text("🌙 Dunkel") },
                    )
                }
                Text(
                    "Gilt sofort für die ganze App. „System“ folgt der Android-Einstellung.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🔄 Update via GitHub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Installiert: ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Die App prüft GitHub-Releases und installiert neue Versionen direkt. " +
                        "Das Repo ist public — ein Token ist nicht nötig. (Falls du es jemals wieder privat machst: " +
                        "hier ein fine-grained-Token eintragen, er bleibt lokal auf dem Gerät.)",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub-Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        updateChecking = true
                        updateStatus = null
                        pendingRelease = null
                        scope.launch {
                            Updater.saveToken(context, tokenInput)
                            GitHubApi.latestRelease(tokenInput.trim()).fold(
                                onSuccess = { rel ->
                                    val code = Updater.versionCodeFromTag(rel.tag_name)
                                    if (code > BuildConfig.VERSION_CODE) {
                                        pendingRelease = rel
                                        updateStatus = "Neues Release gefunden: ${rel.tag_name} 🎉"
                                    } else {
                                        updateStatus = "✅ Aktuell (${rel.tag_name})"
                                    }
                                },
                                onFailure = { updateStatus = "Fehler: ${it.message}" },
                            )
                            updateChecking = false
                        }
                    },
                    enabled = !updateChecking,
                ) { Text("Prüfen & speichern") }
                if (updateChecking) LinearProgressIndicator(Modifier.fillMaxWidth())
                pendingRelease?.let { rel ->
                    Button(
                        onClick = {
                            val asset = rel.assets.firstOrNull { it.name.endsWith(".apk") }
                            if (asset == null) {
                                updateStatus = "Keine APK im Release"
                                return@Button
                            }
                            downloadProgress = 0
                            scope.launch {
                                val dir = java.io.File(context.cacheDir, "updates").apply { mkdirs() }
                                val target = java.io.File(dir, "update.apk")
                                GitHubApi.download(asset.browser_download_url, target) { p ->
                                    downloadProgress = p
                                }.fold(
                                    onSuccess = { file ->
                                        downloadProgress = null
                                        updateStatus = "Download fertig — Installer wird geöffnet"
                                        Updater.installApk(context, file)
                                    },
                                    onFailure = {
                                        downloadProgress = null
                                        updateStatus = "Download-Fehler: ${it.message}"
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("⬇️ ${rel.tag_name} laden & installieren") }
                }
                downloadProgress?.let { p ->
                    LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("$p %", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
                updateStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🔗 Datenbank teilen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Zeig diesen QR-Code jemandem, der denselben Vorrat nutzen soll. " +
                        "Die andere Person tippt hier auf „QR-Code scannen“, richtet die Kamera auf den Code " +
                        "und bestätigt „Verbinden“ — fertig, beide sehen dieselbe Datenbank und alles synchronisiert sich automatisch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                ShareQr(serverUrl)
                OutlinedButton(onClick = onOpenScan, modifier = Modifier.fillMaxWidth()) {
                    Text("📷 QR-Code scannen (Geteiltes Datenbank-Verbinden)")
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("💾 Sicherung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Exportiert Inventar, Einkaufsliste und gespeicherte Rezepte als JSON-Datei. " +
                        "Beim Import wird der aktuelle Bestand auf dem Server ERSETZT.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            backupBusy = true
                            scope.launch {
                                runCatching {
                                    pendingExport = Repo.exportJson()
                                    val datum = java.text.SimpleDateFormat("yyyy-MM-dd").format(java.util.Date())
                                    exportLauncher.launch("vorrat-export-$datum.json")
                                }.onFailure { backupStatus = "Export-Fehler: ${it.message}" }
                                backupBusy = false
                            }
                        },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f),
                    ) { Text("⬇️ Exportieren") }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f),
                    ) { Text("⬆️ Importieren") }
                }
                if (backupBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                backupStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Über", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("LocalFoodInventory ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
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


/** QR-Code mit der Server-URL zum Teilen der Datenbank. */
@Composable
private fun ShareQr(url: String) {
    val bmp = remember(url) {
        runCatching {
            val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
                url, com.google.zxing.BarcodeFormat.QR_CODE, 480, 480,
            )
            val bm = android.graphics.Bitmap.createBitmap(480, 480, android.graphics.Bitmap.Config.ARGB_8888)
            val pixels = IntArray(480 * 480)
            for (y in 0 until 480) for (x in 0 until 480) {
                pixels[y * 480 + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
            bm.setPixels(pixels, 0, 480, 0, 0, 480, 480)
            bm
        }.getOrNull()
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "QR-Code für $url",
            modifier = Modifier
                .background(Color.White, RoundedCornerShape(8.dp))
                .padding(8.dp)
                .size(260.dp),
        )
        Text(url, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    } else {
        Text("QR-Code konnte nicht erstellt werden", color = Color.Gray)
    }
}
