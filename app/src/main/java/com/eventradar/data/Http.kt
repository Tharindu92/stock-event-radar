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

    /** Yahoo's report-date endpoints need a session cookie, so cookies are kept in memory. */
    private val cookieJar = object : okhttp3.CookieJar {
        private val cookies = mutableListOf<okhttp3.Cookie>()

        @Synchronized
        override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            this.cookies.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain } }
            this.cookies += cookies
        }

        @Synchronized
        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
            val now = System.currentTimeMillis()
            cookies.removeAll { it.expiresAt < now }
            return cookies.filter { it.matches(url) }
        }
    }

    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        execute(Request.Builder().url(url), headers)

    fun postJson(url: String, json: String): String =
        execute(Request.Builder().url(url).post(json.toRequestBody("application/json".toMediaType())), emptyMap())

    /**
     * Phones lose DNS / connectivity now and then, especially right after locking or unlocking
     * (and Android briefly caches the failed lookup). A network error is retried up to three times:
     * after a short pause, and once [NetworkGate] sees a working connection again (it waits up to
     * a minute). HTTP errors (4xx/5xx) are answers from the server and are not retried.
     */
    private fun execute(builder: Request.Builder, headers: Map<String, String>): String {
        var attempt = 0
        while (true) {
            try {
                return executeOnce(builder, headers)
            } catch (e: IOException) {
                if (e is HttpException || attempt >= RETRY_PAUSES_MS.size) throw e
                Thread.sleep(RETRY_PAUSES_MS[attempt++])
                if (!NetworkGate.await()) throw e // still offline: give up on this call
            }
        }
    }

    private val RETRY_PAUSES_MS = longArrayOf(2_000, 5_000, 10_000)

    private fun executeOnce(builder: Request.Builder, headers: Map<String, String>): String {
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
