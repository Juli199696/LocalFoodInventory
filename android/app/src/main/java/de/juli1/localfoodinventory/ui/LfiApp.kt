package de.juli1.localfoodinventory.ui

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.juli1.localfoodinventory.data.Repo

private enum class Tab(val label: String, val icon: ImageVector) {
    FRIDGE("Kühlschrank", Icons.Filled.AcUnit),
    PANTRY("Lager", Icons.Filled.Inventory2),
    SCAN("Scan", Icons.Filled.PhotoCamera),
    SETTINGS("Mehr", Icons.Filled.Settings),
}

@Composable
fun LfiApp(context: Context) {
    LfiTheme {
        val tab = remember { mutableStateOf(Tab.FRIDGE) }
        LaunchedEffect(Unit) {
            Repo.loadServerUrl(context)
            runCatching { Repo.refreshFoods() }
            runCatching { Repo.refreshItems() }
        }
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
        ) { padding ->
            when (tab.value) {
                Tab.FRIDGE -> InventoryScreen("fridge", Modifier.padding(padding), context)
                Tab.PANTRY -> InventoryScreen("pantry", Modifier.padding(padding), context)
                Tab.SCAN -> ScanScreen(Modifier.padding(padding))
                Tab.SETTINGS -> SettingsScreen(Modifier.padding(padding), context)
            }
        }
    }
}
