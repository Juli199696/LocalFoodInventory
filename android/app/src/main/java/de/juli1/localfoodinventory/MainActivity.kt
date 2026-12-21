package de.juli1.localfoodinventory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.juli1.localfoodinventory.data.ExpiryNotifier
import de.juli1.localfoodinventory.data.ExpiryWorker
import de.juli1.localfoodinventory.ui.LfiApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Tägliche Ablauf-Prüfung im Hintergrund sicherstellen
        ExpiryWorker.schedule(this)
        setContent {
            LfiApp(this)
        }
    }
}
