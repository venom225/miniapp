package com.duckqueue.app

import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36 DuckApp/1.0"

    class Result(val code: Int, val body: String)

    /** Plain blocking HTTP call (always run it off the main thread). Throws on network errors. */
    fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        token: String? = null,
        readTimeoutMs: Int = 15000,
    ): Result {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = readTimeoutMs
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "application/json")
            if (token != null && token.isNotEmpty()) c.setRequestProperty("X-Telegram-Init-Data", token)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Result(code, text)
        } finally {
            c.disconnect()
        }
    }
}
