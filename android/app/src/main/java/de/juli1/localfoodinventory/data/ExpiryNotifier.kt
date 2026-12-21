package de.juli1.localfoodinventory.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.juli1.localfoodinventory.MainActivity
import java.time.LocalDate

/**
 * Prüft den Vorrat auf abgelaufene/bald ablaufende Artikel und posts
 * eine Sammel-Notification. Läuft beim App-Start und täglich per Worker.
 */
object ExpiryNotifier {
    const val CHANNEL_ID = "lfi_expiry"
    private const val NOTIFICATION_ID = 4711

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Vorrat & Ablauf",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Erinnert an abgelaufene Artikel" }
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    /** Holt die Artikel vom Server und benachrichtigt. Wirft bei Netzwerkfehlern. */
    suspend fun checkAndNotify(context: Context) {
        ensureChannel(context)
        val items = Repo.refreshItemsForNotifier()
        val today = LocalDate.now()
        val expired = mutableListOf<String>()
        val soon = mutableListOf<String>()
        for (it in items) {
            if (it.expiresAt.isBlank()) continue
            val date = runCatching { LocalDate.parse(it.expiresAt.substringBefore("T")) }.getOrNull() ?: continue
            val label = "${it.emoji} ${it.name}"
            when {
                date.isBefore(today) -> expired += label
                (date.toEpochDay() - today.toEpochDay()) <= 3 -> soon += label
            }
        }
        val nm = NotificationManagerCompat.from(context)
        if (expired.isEmpty() && soon.isEmpty()) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        val names = (expired + soon).take(6).joinToString(", ")
        val more = (expired.size + soon.size).let { if (it > 6) " +${it - 6} weitere" else "" }
        val text = buildString {
            if (expired.isNotEmpty()) append("⚠️ Abgelaufen: ").append(expired.joinToString(", ").take(120))
            if (soon.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append("🕒 Bald abgelaufen: ").append(soon.joinToString(", ").take(120))
            }
            append(more)
        }
        val intent = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("🥫 ${expired.size + soon.size} Artikel brauchen Aufmerksamkeit")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }
}