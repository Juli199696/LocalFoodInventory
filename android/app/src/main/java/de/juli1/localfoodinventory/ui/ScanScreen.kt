@file:OptIn(ExperimentalMaterial3Api::class)

package de.juli1.localfoodinventory.ui

import android.annotation.SuppressLint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import de.juli1.localfoodinventory.data.BarcodeProduct
import de.juli1.localfoodinventory.data.Item
import de.juli1.localfoodinventory.data.RecipeDetail
import de.juli1.localfoodinventory.data.Repo
import de.juli1.localfoodinventory.data.ScanItem
import de.juli1.localfoodinventory.data.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

private enum class ScanMode(val label: String) { BARCODE("🔎 Barcode"), PHOTO("🤖 KI-Foto"), REZEPT("📖 Rezept") }

@Composable
fun ScanScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(ScanMode.BARCODE) }
    var hasPermission by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        hasPermission = ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.CAMERA,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasPermission) permissionLauncher.launch(android.Manifest.permission.CAMERA)
    }

    Column(modifier.fillMaxSize().padding(16.dp)) {
        Text("Scannen", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ScanMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = { mode = m },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = ScanMode.entries.size),
                ) { Text(m.label) }
            }
        }
        Spacer(Modifier.height(12.dp))

        when (mode) {
            ScanMode.BARCODE -> BarcodeScanContent(hasPermission, Modifier.weight(1f))
            ScanMode.PHOTO -> PhotoScanContent(hasPermission, Modifier.weight(1f))
            ScanMode.REZEPT -> RecipeScanContent(hasPermission, Modifier.weight(1f))
        }
    }
}

/* ---------------- Barcode ---------------- */

@Composable
private fun BarcodeScanContent(hasPermission: Boolean, modifier: Modifier) {
    var product by remember { mutableStateOf<BarcodeProduct?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf(false) }
    var lastCode by remember { mutableStateOf("") }
    var lastScanAt by remember { mutableStateOf(0L) }
    var torch by remember { mutableStateOf(false) }
    var mhd by remember { mutableStateOf<String?>(null) }
    var shareUrl by remember { mutableStateOf<String?>(null) }
    var shareStatus by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    fun handleCode(code: String) {
        val now = System.currentTimeMillis()
        if (code == lastCode && now - lastScanAt < 5000) return
        lastCode = code
        lastScanAt = now
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (code.startsWith("http://") || code.startsWith("https://")) {
            // Geteilter Datenbank-Code (QR-Code vom anderen Gerät)
            shareUrl = code
            shareStatus = null
            product = null
            return
        }
        busy = true
        error = null
        added = false
        mhd = null
        scope.launch {
            product = runCatching { Repo.lookupBarcode(code) }.getOrNull()
            if (product == null) error = "Produkt nicht gefunden (Code $code)"
            busy = false
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hasPermission) {
            InfoBox("Kameraberechtigung wird benötigt, um Barcodes zu scannen.")
            return@Column
        }
        val p = product
        if (shareUrl != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("🔗 Geteilte Datenbank erkannt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(shareUrl!!, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Nach dem Verbinden nutzen beide Geräte dieselbe Vorrats-Datenbank.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                shareStatus = "Verbinde …"
                                Repo.saveServerUrl(context, shareUrl!!)
                                val ok = runCatching { Repo.health() }.getOrDefault(false)
                                if (ok) {
                                    Repo.refreshFoods()
                                    Repo.refreshItems()
                                    Repo.refreshShopping()
                                }
                                shareStatus = if (ok) "✅ Verbunden — beide Geräte sehen jetzt dieselbe Datenbank!"
                                else "Gespeichert, aber der Server antwortet nicht"
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Verbinden") }
                    shareStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    OutlinedButton(onClick = { shareUrl = null; lastCode = "" }) { Text("Abbrechen") }
                }
            }
        } else if (p == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                CameraBox(
                    barcodeEnabled = !busy,
                    onBarcode = ::handleCode,
                    torch = torch,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!busy) ViewfinderOverlay(Modifier.fillMaxSize())
                IconButton(
                    onClick = { torch = !torch },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
                ) {
                    Icon(
                        if (torch) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                        contentDescription = "Taschenlampe",
                    )
                }
                Text(
                    "Barcode ins Rahmen halten",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (p.image.isNotBlank()) {
                        AsyncImage(
                            model = p.image,
                            contentDescription = null,
                            modifier = Modifier.size(160.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Text(
                        p.name.ifBlank { "Unbekanntes Produkt" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (p.brand.isNotBlank()) Text(p.brand, color = Color.Gray)
                    if (p.quantity.isNotBlank()) Text("Inhalt: ${p.quantity}", style = MaterialTheme.typography.bodySmall)
                    Text("Code: ${p.code}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    val sug = p.suggested
                    if (sug != null) {
                        Spacer(Modifier.height(8.dp))
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    "Passt zu: ${sug.emoji} ${sug.name} · MHD ${sug.shelfLifeDays} Tage · ${if (sug.location == "fridge") "Kühlschrank" else "Lager"}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                    }
                    val eff = mhd ?: sug?.takeIf { it.shelfLifeDays > 0 }?.let {
                        LocalDate.now().plusDays(it.shelfLifeDays.toLong()).toString() + "T00:00:00"
                    }
                    MhdRow(effective = eff, auto = mhd == null, onPick = { mhd = it })
                    Spacer(Modifier.height(12.dp))
                    if (added) {
                        Text("✓ Hinzugefügt!", color = StatusOk, fontWeight = FontWeight.Bold)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { addScanned(p, "pantry", "🔎", eff, scope) { added = true } }) { Text("→ Lager") }
                            Button(onClick = { addScanned(p, "fridge", "🧊", eff, scope) { added = true } }) { Text("→ Kühlschrank") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { product = null; error = null; lastCode = "" }) {
                        Text("Nächstes Produkt scannen")
                    }
                }
            }
        }
    }
}

private fun addScanned(
    p: BarcodeProduct,
    location: String,
    emoji: String,
    expires: String?,
    scope: kotlinx.coroutines.CoroutineScope,
    onDone: () -> Unit,
) {
    scope.launch {
        val sug = p.suggested
        runCatching {
            Repo.addItem(
                Item(
                    id = 0,
                    foodId = sug?.id,
                    name = p.name.ifBlank { sug?.name ?: "Produkt ${p.code}" },
                    category = sug?.category?.ifBlank { null } ?: p.category,
                    location = sug?.location ?: location,
                    barcode = p.code,
                    photo = p.image,
                    emoji = sug?.emoji ?: emoji,
                    unit = sug?.unit?.ifBlank { null } ?: p.quantity.ifBlank { "Stück" },
                    expiresAt = expires ?: "",
                ),
            )
        }
        onDone()
    }
}

/* ---------------- KI-Foto ---------------- */

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
private fun PhotoScanContent(hasPermission: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var analyzing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ScanResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var targetLocation by remember { mutableStateOf("pantry") }
    var mhd by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateOf(setOf<Int>()) }

    fun analyzeFile(file: File) {
        analyzing = true
        error = null
        result = null
        selected.value = emptySet()
        mhd = null
        scope.launch {
            result = runCatching { Repo.scanPhoto(file) }.getOrNull()
            if (result == null) error = "Analyse fehlgeschlagen – läuft der Server mit LLM-Verbindung?"
            selected.value = result?.items?.indices?.filter { result!!.items[it].matched }?.toSet() ?: emptySet()
            analyzing = false
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            analyzing = true
            error = null
            result = null
            val file = withContext(Dispatchers.IO) {
                val f = File(context.cacheDir, "scan_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { input.copyTo(it) }
                }
                f
            }
            analyzeFile(file)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
                    CameraCapture.capture(file) { ok, err ->
                        if (ok) analyzeFile(file)
                        else error = err ?: "Kamera nicht verfügbar – bitte „Aus Galerie“ nutzen."
                    }
                },
                enabled = !analyzing,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.CameraAlt, null)
                Spacer(Modifier.width(6.dp))
                Text("Foto aufnehmen")
            }
            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                enabled = !analyzing,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.PhotoLibrary, null)
                Spacer(Modifier.width(6.dp))
                Text("Aus Galerie")
            }
        }

        if (!hasPermission) {
            InfoBox("Ohne Kamerafreigabe kannst du trotzdem ein Foto aus der Galerie auswerten.")
        }

        when {
            analyzing -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("🤖 KI analysiert das Foto …", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Das lokale LLM prüft, welche Artikel zu erkennen sind.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                }
            }

            result == null -> {
                if (hasPermission) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CameraBox(barcodeEnabled = false, onBarcode = {}, modifier = Modifier.fillMaxSize())
                    }
                } else {
                    InfoBox("Erlaube den Kamerazugriff oder wähle ein Foto aus der Galerie.")
                }
            }

            else -> {
                val res = result!!
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ziel:", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = targetLocation == "fridge",
                        onClick = { targetLocation = "fridge" },
                        label = { Text("🧊 Kühlschrank") },
                    )
                    Spacer(Modifier.width(6.dp))
                    FilterChip(
                        selected = targetLocation == "pantry",
                        onClick = { targetLocation = "pantry" },
                        label = { Text("📦 Lager") },
                    )
                }
                MhdRow(effective = mhd, auto = mhd == null, onPick = { mhd = it })
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(res.items.indices.toList()) { i ->
                        val si = res.items[i]
                        ScanItemRow(
                            scanItem = si,
                            checked = selected.value.contains(i),
                            onCheckedChange = { checked ->
                                selected.value = if (checked) selected.value + i else selected.value - i
                            },
                        )
                    }
                    if (res.items.isEmpty()) {
                        item {
                            Text("Keine Artikel erkannt. Versuche besseres Licht oder ein näheres Foto.")
                        }
                    }
                }
                Button(
                    enabled = selected.value.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            selected.value.toList().forEach { i ->
                                val si = res.items[i]
                                val food = si.food
                                val exp = mhd
                                    ?: food?.takeIf { it.shelfLifeDays > 0 }?.let {
                                        LocalDate.now().plusDays(it.shelfLifeDays.toLong()).toString() + "T00:00:00"
                                    }
                                    ?: ""
                                runCatching {
                                    Repo.addItem(
                                        Item(
                                            id = 0,
                                            foodId = food?.id,
                                            name = food?.name ?: si.name,
                                            category = food?.category ?: "",
                                            location = targetLocation,
                                            emoji = food?.emoji ?: "🤖",
                                            unit = food?.unit ?: "Portion",
                                            expiresAt = exp,
                                            note = if (si.menge.isNotBlank()) "KI-Schätzung: ${si.menge}" else "",
                                        ),
                                    )
                                }
                            }
                            result = null
                            selected.value = emptySet()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Auswahl hinzufügen (${selected.value.size})") }
                OutlinedButton(
                    onClick = { result = null },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Neues Foto") }
            }
        }
    }
}

@Composable
private fun ScanItemRow(scanItem: ScanItem, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = checked,
                onClick = { onCheckedChange(!checked) },
                label = { Text(if (checked) "✓" else "+") },
            )
            Spacer(Modifier.width(10.dp))
            Text(scanItem.food?.emoji ?: "❔", fontSize = 26.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    scanItem.food?.name ?: scanItem.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (scanItem.matched) FontWeight.SemiBold else FontWeight.Normal,
                )
                val info = buildString {
                    if (!scanItem.matched) append("nicht im Katalog · ")
                    if (scanItem.menge.isNotBlank()) append(scanItem.menge)
                    if (scanItem.sicherheit.isNotBlank()) append(" · Sicherheit: ${scanItem.sicherheit}")
                }
                if (info.isNotBlank()) {
                    Text(info, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        }
    }
}

@Composable
private fun InfoBox(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/* ---------------- Rezept-Scan (Zeitung/Kochbuch-Fotos) ---------------- */

private fun fmtScanMenge(v: Double): String {
    val r = kotlin.math.round(v * 100.0) / 100.0
    val s = if (r % 1.0 == 0.0) r.toLong().toString() else r.toString()
    return s.replace('.', ',')
}

@Composable
private fun RecipeScanContent(hasPermission: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var analyzing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<RecipeDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    fun analyzeFile(file: File) {
        analyzing = true
        error = null
        result = null
        saved = false
        scope.launch {
            result = runCatching { Repo.scanRecipe(file) }.getOrNull()
            if (result == null) {
                error = "Rezept nicht erkannt – läuft der Server mit LLM-Verbindung? Versuch es mit einem klareren Foto."
            }
            analyzing = false
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            analyzing = true
            error = null
            result = null
            saved = false
            val file = withContext(Dispatchers.IO) {
                val f = File(context.cacheDir, "recipe_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { input.copyTo(it) }
                }
                f
            }
            analyzeFile(file)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val file = File(dir, "recipe_${System.currentTimeMillis()}.jpg")
                    CameraCapture.capture(file) { ok, err ->
                        if (ok) analyzeFile(file)
                        else error = err ?: "Kamera nicht verfügbar – bitte „Aus Galerie“ nutzen."
                    }
                },
                enabled = !analyzing,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.CameraAlt, null)
                Spacer(Modifier.width(6.dp))
                Text("Rezept fotografieren")
            }
            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                enabled = !analyzing,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.PhotoLibrary, null)
                Spacer(Modifier.width(6.dp))
                Text("Aus Galerie")
            }
        }
        Text(
            "Foto von Zeitung, Kochbuch oder Zettel — die KI liest Zutaten, Mengen und Zubereitung " +
                "und du sicherst das Rezept in deinem Rezeptbuch.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray,
        )

        when {
            analyzing -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("🤖 KI liest das Rezept …", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Das lokale LLM extrahiert Zutaten und Schritte — das kann eine Weile dauern.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                }
            }

            error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)

            result == null -> InfoBox(
                if (hasPermission) "Tippe auf „Rezept fotografieren“ oder wähle ein Foto aus der Galerie."
                else "Ohne Kamerafreigabe kannst du ein Rezeptfoto aus der Galerie auswerten.",
            )

            else -> {
                val rec = result!!
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(rec.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "⏱ ${rec.zeitMinuten} Min · 👥 ${rec.portionen} Portionen",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("🛒 Zutaten", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        rec.zutaten.forEach { z ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (z.vorhanden) "✅" else "❌", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(8.dp))
                                Text(z.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (z.menge != null) {
                                    Text(
                                        "${fmtScanMenge(z.menge)} ${z.einheit}".trim(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        if (rec.zubereitung.isNotEmpty()) {
                            Text("👨‍🍳 Zubereitung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            rec.zubereitung.forEachIndexed { i, step ->
                                Row {
                                    Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    Text(step, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        if (saved) {
                            Text("✅ Gespeichert — findest du im Rezeptbuch!", color = StatusOk, fontWeight = FontWeight.Bold)
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching { Repo.saveCustomRecipe(rec) }
                                        saved = true
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("💾 In Rezeptbuch speichern") }
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- MHD-Auswahl ---------------- */

private fun isoDate(iso: String): LocalDate? =
    runCatching { LocalDate.parse(iso.substringBefore("T")) }.getOrNull()

private fun millisToIso(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString() + "T00:00:00"

@Composable
fun MhdRow(effective: String?, auto: Boolean, onPick: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val date = effective?.let { isoDate(it) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            "MHD: " + (date?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) ?: "kein Datum"),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (auto) {
            Text("(automatisch)", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Spacer(Modifier.width(6.dp))
        }
        TextButton(onClick = { show = true }) { Text(if (date == null) "Wählen" else "Ändern") }
        if (date != null) {
            TextButton(onClick = { onPick("") }) { Text("Keins") }
        }
    }
    if (show) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(millisToIso(it)) }
                    show = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Abbrechen") } },
        ) {
            DatePicker(state = state)
        }
    }
}

/* ---------------- Kamera-Anbindung ---------------- */

/** Hält die aktive ImageCapture-Funktion, damit der Foto-Button sie aufrufen kann. */
private object CameraCapture {
    @Volatile
    var active: ((File, (Boolean, String?) -> Unit) -> Unit)? = null

    fun capture(file: File, done: (Boolean, String?) -> Unit) {
        val a = active
        if (a == null) done(false, "Keine Kamera aktiv") else a(file, done)
    }
}

@Composable
private fun ViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val fw = 300.dp.toPx()
        val fh = 180.dp.toPx()
        val left = (size.width - fw) / 2
        val top = (size.height - fh) / 2 - 30.dp.toPx()
        val dim = Color.Black.copy(alpha = 0.45f)
        drawRect(dim, topLeft = Offset.Zero, size = Size(size.width, top))
        drawRect(dim, topLeft = Offset(0f, top + fh), size = Size(size.width, size.height - top - fh))
        drawRect(dim, topLeft = Offset(0f, top), size = Size(left, fh))
        drawRect(dim, topLeft = Offset(left + fw, top), size = Size(size.width - left - fw, fh))
        // Eck-Klammern
        val len = 30.dp.toPx()
        val stroke = 5.dp.toPx()
        val c = Color.White
        val tl = Offset(left, top)
        val tr = Offset(left + fw - len, top)
        val bl = Offset(left, top + fh - stroke)
        val br = Offset(left + fw - len, top + fh - stroke)
        drawRect(c, topLeft = tl, size = Size(len, stroke))
        drawRect(c, topLeft = tl, size = Size(stroke, len))
        drawRect(c, topLeft = tr, size = Size(len, stroke))
        drawRect(c, topLeft = Offset(left + fw - stroke, top), size = Size(stroke, len))
        drawRect(c, topLeft = bl, size = Size(len, stroke))
        drawRect(c, topLeft = Offset(left, top + fh - len), size = Size(stroke, len))
        drawRect(c, topLeft = br, size = Size(len, stroke))
        drawRect(c, topLeft = Offset(left + fw - stroke, top + fh - len), size = Size(stroke, len))
    }
}

@Composable
private fun CameraBox(
    barcodeEnabled: Boolean,
    onBarcode: (String) -> Unit,
    torch: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBarcode by rememberUpdatedState(onBarcode)
    val currentBarcodeEnabled by rememberUpdatedState(barcodeEnabled)
    val cameraRef = remember { arrayOfNulls<androidx.camera.core.Camera>(1) }
    LaunchedEffect(torch) {
        runCatching { cameraRef[0]?.cameraControl?.enableTorch(torch) }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
                    Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_CODE_128,
                    Barcode.FORMAT_QR_CODE,
                )
                .build(),
        )
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                runCatching {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setTargetResolution(android.util.Size(1280, 720))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy: ImageProxy ->
                        if (!currentBarcodeEnabled) {
                            proxy.close()
                            return@setAnalyzer
                        }
                        val media = proxy.image
                        if (media == null) {
                            proxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = com.google.mlkit.vision.common.InputImage.fromMediaImage(
                            media, proxy.imageInfo.rotationDegrees,
                        )
                        scanner.process(inputImage)
                            .addOnSuccessListener { bars ->
                                bars.firstOrNull { it.format != Barcode.FORMAT_UNKNOWN }?.rawValue
                                    ?.let { currentOnBarcode(it) }
                                proxy.close()
                            }
                            .addOnFailureListener { proxy.close() }
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    provider.unbindAll()
                    cameraRef[0] = provider.bindToLifecycle(
                        lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, capture,
                    )
                    CameraCapture.active = { file, done ->
                        val out = ImageCapture.OutputFileOptions.Builder(file).build()
                        capture.takePicture(
                            out,
                            ContextCompat.getMainExecutor(ctx),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                    done(true, null)
                                }

                                override fun onError(exc: ImageCaptureException) {
                                    done(false, exc.message)
                                }
                            },
                        )
                    }
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        },
        onRelease = {
            CameraCapture.active = null
            executor.shutdown()
        },
    )

    DisposableEffect(Unit) {
        onDispose { runCatching { scanner.close() } }
    }
}
