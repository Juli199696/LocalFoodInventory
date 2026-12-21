package de.juli1.localfoodinventory.ui

import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.juli1.localfoodinventory.data.Repo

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
    LfiTheme {
        val windowSize = calculateWindowSizeClass(activity)
        val wide = windowSize.widthSizeClass != WindowWidthSizeClass.Compact
        val tab = remember { mutableStateOf(Tab.OVERVIEW) }
        LaunchedEffect(Unit) {
            Repo.loadServerUrl(activity)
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

        val content: @Composable (Modifier) -> Unit = { modifier ->
            when (tab.value) {
                Tab.OVERVIEW -> OverviewScreen(modifier)
                Tab.FRIDGE -> InventoryScreen("fridge", modifier, activity)
                Tab.PANTRY -> InventoryScreen("pantry", modifier, activity)
                Tab.SHOPPING -> ShoppingScreen(modifier)
                Tab.REZEPTE -> RecipesScreen(modifier)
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
                                onClick = { tab.value = t },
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
                                    onClick = { tab.value = t },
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
