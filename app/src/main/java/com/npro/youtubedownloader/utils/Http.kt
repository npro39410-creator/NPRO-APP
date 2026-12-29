package com.npro.youtubedownloader.utils

import java.net.HttpURLConnection
import java.net.URL

object Http {
    fun open(
        url: String,
        userAgent: String? = null,
        headers: Map<String, String> = emptyMap(),
        readTimeoutMs: Int = 30000
    ): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent)
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        return conn
    }

    fun postJson(url: String, body: String, headers: Map<String, String>): String {
        val conn = open(url, headers = headers + ("Content-Type" to "application/json"))
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) throw Exception("HTTP $code")
        return text
    }

    data class Page(val body: String, val cookieHeader: String, val finalUrl: String)

    /** GET a page, capturing Set-Cookie values for later CDN requests. */
    fun fetchPage(
        url: String, userAgent: String,
        headers: Map<String, String> = emptyMap()
    ): Page {
        val conn = open(url, userAgent, headers)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw Exception("HTTP $code")
            val cookies = conn.headerFields["Set-Cookie"]
                ?.map { it.substringBefore(";") }
                ?.filter { it.contains("=") }
                ?.joinToString("; ") ?: ""
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return Page(body, cookies, conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Location header of a redirect WITHOUT following it. Facebook share
     * links 302 to /reel/ID but the reel page itself returns HTTP 400 to
     * non-browser clients - the ID in Location is all we need.
     */
    fun redirectLocation(
        url: String, userAgent: String,
        headers: Map<String, String> = emptyMap()
    ): String? {
        val conn = open(url, userAgent, headers)
        conn.instanceFollowRedirects = false
        return try {
            conn.responseCode
            conn.getHeaderField("Location")
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun getBytes(url: String, userAgent: String? = null): ByteArray {
        val conn = open(url, userAgent)
        try {
            if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
