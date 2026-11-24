package com.eventradar.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, message: String) : IOException(message)

object Http {
    // Nasdaq and Yahoo reject requests without a browser-like User-Agent.
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        execute(Request.Builder().url(url), headers)

    fun postJson(url: String, json: String): String =
        execute(Request.Builder().url(url).post(json.toRequestBody("application/json".toMediaType())), emptyMap())

    private fun execute(builder: Request.Builder, headers: Map<String, String>): String {
        val request = builder
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpException(response.code, "HTTP ${response.code} from ${request.url.host}")
            }
            return response.body?.string() ?: throw IOException("Empty response from ${request.url.host}")
        }
    }
}
