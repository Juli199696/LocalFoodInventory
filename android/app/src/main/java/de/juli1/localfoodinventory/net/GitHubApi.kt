package de.juli1.localfoodinventory.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** GitHub-Release-Abfrage für den In-App-Updater (privates Repo → Token nötig). */
object GitHubApi {
    const val REPO = "Juli199696/LocalFoodInventory"

    @Serializable
    data class Asset(
        val name: String = "",
        val browser_download_url: String = "",
        val size: Long = 0,
    )

    @Serializable
    data class Release(
        val tag_name: String = "",
        val assets: List<Asset> = emptyList(),
        val draft: Boolean = false,
        val prerelease: Boolean = false,
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .build()

    /** Neuestes veröffentlichtes Release (Repo ist public, Token optional). */
    suspend fun latestRelease(token: String): Result<Release> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases?per_page=10")
                .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                if (!resp.isSuccessful) error("HTTP ${resp.code} – Token prüfen")
                val list = Api.json.decodeFromString(ListSerializer(Release.serializer()), body)
                list.firstOrNull { !it.draft && !it.prerelease } ?: error("Kein veröffentlichtes Release")
            }
        }
    }

    suspend fun download(
        url: String,
        target: File,
        onProgress: ((Int) -> Unit)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Leere Antwort")
                val total = body.contentLength()
                target.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress?.invoke(if (total > 0) (done * 100 / total).toInt() else 0)
                        }
                    }
                }
            }
            target
        }
    }
}