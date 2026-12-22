package de.juli1.localfoodinventory.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import de.juli1.localfoodinventory.data.ExpiryNotifier
import de.juli1.localfoodinventory.data.Repo
import kotlinx.coroutines.launch

private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    OVERVIEW("Übersicht", Icons.Filled.Dashboard),
    FRIDGE("Kühlschrank", Icons.Filled.AcUnit),
    PANTRY("Lager", Icons.Filled.Inventory2),
    SHOPPING("Einkauf", Icons.Filled.ShoppingCart),
    REZEPTE("Rezepte", Icons.Filled.RestaurantMenu),
    SCAN("Scan", Icons.Filled.PhotoCamera),
    SETTINGS("Mehr", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun LfiApp(activity: ComponentActivity) {
    val darkMode by Repo.darkMode.collectAsState()
    LfiTheme(darkOverride = darkMode) {
        val windowSize = calculateWindowSizeClass(activity)
        val wide = windowSize.widthSizeClass != WindowWidthSizeClass.Compact
        val tab = remember { mutableStateOf(Tab.OVERVIEW) }
        val recipeTab = remember { mutableStateOf("recipes") }
        LaunchedEffect(Unit) {
            Repo.loadServerUrl(activity)
            Repo.loadDarkMode(activity)
            // Erneut laden, bis es geklappt hat + regelmäßige Aktualisierung
            while (true) {
                runCatching { Repo.refreshFoods() }
                runCatching { Repo.refreshItems() }
                runCatching { Repo.refreshShopping() }
                kotlinx.coroutines.delay(30_000)
            }
        }
        // Beim Tab-Wechsel sofort neu synchronisieren (Geräte sehen sich gegenseitig)
        LaunchedEffect(tab.value) {
            runCatching { Repo.refreshFoods() }
            runCatching { Repo.refreshItems() }
            runCatching { Repo.refreshShopping() }
        }

        // Benachrichtigungs-Erlaubnis (Android 13+) + sofortige Ablauf-Prüfung beim Start
        val notifContext = LocalContext.current
        val notifScope = rememberCoroutineScope()
        val notifLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) notifScope.launch { runCatching { ExpiryNotifier.checkAndNotify(notifContext) } }
        }
        LaunchedEffect(Unit) {
            val granted = ContextCompat.checkSelfPermission(
                notifContext, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                runCatching { ExpiryNotifier.checkAndNotify(notifContext) }
            } else {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val content: @Composable (Modifier) -> Unit = { modifier ->
            when (tab.value) {
                Tab.OVERVIEW -> OverviewScreen(
                    modifier,
                    onUseUp = { recipeTab.value = "useup"; tab.value = Tab.REZEPTE },
                )
                Tab.FRIDGE -> InventoryScreen("fridge", modifier, activity)
                Tab.PANTRY -> InventoryScreen("pantry", modifier, activity)
                Tab.SHOPPING -> ShoppingScreen(modifier)
                Tab.REZEPTE -> RecipesScreen(modifier, initialMode = recipeTab.value)
                Tab.SCAN -> ScanScreen(modifier)
                Tab.SETTINGS -> SettingsScreen(modifier, activity, onOpenScan = { tab.value = Tab.SCAN })
            }
        }

        if (!wide) {
            // Smartphone: untere NavigationBar
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab.value == t,
                                onClick = { tab.value = t; if (t == Tab.REZEPTE) recipeTab.value = "recipes" },
                                icon = { Icon(t.icon, contentDescription = t.label) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                },
            ) { padding -> content(Modifier.padding(padding)) }
        } else {
            // Tablet: NavigationRail links + TopAppBar
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                "LocalFoodInventory",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                    )
                },
                content = { padding ->
                    Row(Modifier.padding(padding)) {
                        NavigationRail {
                            Tab.entries.forEach { t ->
                                NavigationRailItem(
                                    selected = tab.value == t,
                                    onClick = { tab.value = t; if (t == Tab.REZEPTE) recipeTab.value = "recipes" },
                                    icon = { Icon(t.icon, contentDescription = t.label) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                        content(Modifier.fillMaxHeight())
                    }
                },
            )
        }
    }
}
