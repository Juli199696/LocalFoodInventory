package de.juli1.localfoodinventory.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Token-Speicher, Versions-Vergleich und APK-Installation für den GitHub-Updater. */
object Updater {
    private const val PREFS = "lfi"
    private const val KEY_TOKEN = "github_token"

    fun token(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, "") ?: ""

    fun saveToken(context: Context, token: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TOKEN, token.trim()).apply()
    }

    /** "v3" oder "v3.1.0" -> 3 */
    fun versionCodeFromTag(tag: String): Int =
        tag.trim().trimStart('v', 'V').substringBefore('.').toIntOrNull() ?: -1

    /** Öffnet den Android-Installer für die geladene APK. */
    fun installApk(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}