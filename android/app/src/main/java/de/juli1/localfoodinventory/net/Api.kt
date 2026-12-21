package de.juli1.localfoodinventory.net

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/** Dünner HTTP-Client für die LFI-API. */
object Api {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    var baseUrl: String = "http://192.168.240.1:8095"

    private fun url(path: String) = baseUrl.trimEnd('/') + path

    class ApiException(val code: Int, message: String) : Exception(message)

    private fun exec(request: Request): String {
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw ApiException(resp.code, "HTTP ${resp.code}: ${body.take(200)}")
            return body
        }
    }

    fun get(path: String): String =
        exec(Request.Builder().url(url(path)).build())

    fun post(path: String, jsonBody: String): String =
        exec(Request.Builder().url(url(path))
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build())

    fun patch(path: String, jsonBody: String): String =
        exec(Request.Builder().url(url(path))
            .patch(jsonBody.toRequestBody("application/json".toMediaType()))
            .build())

    fun delete(path: String): String =
        exec(Request.Builder().url(url(path)).delete().build())

    fun postMultipart(path: String, file: File, mediaType: String = "image/jpeg"): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file", file.name,
                file.asRequestBody(mediaType.toMediaType()),
            )
            .build()
        return exec(Request.Builder().url(url(path)).post(body).build())
    }

    /** Absolute URL für ein Server-Relativpfad (z.B. Fotos). */
    fun absolute(relativePath: String): String =
        if (relativePath.startsWith("http")) relativePath else url(relativePath)
}
