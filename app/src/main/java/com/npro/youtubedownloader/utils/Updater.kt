package com.npro.youtubedownloader.utils

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases auto-update. Repo "owner/name" -> latest release ->
 * compare tag version with current -> download .apk asset.
 */
object Updater {

    data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String
    )

    const val CURRENT_VERSION = "7.13"

    fun compareVersions(a: String, b: String): Int {
        val pa = a.removePrefix("v").removePrefix("V").split(".")
            .map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").removePrefix("V").split(".")
            .map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun latestRelease(repo: String): Release? {
        val clean = repo.trim().trim('/')
            .removePrefix("https://github.com/")
        if (!clean.contains("/")) return null
        val conn = URL(
            "https://api.github.com/repos/$clean/releases/latest"
        ).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "NPRO-Android")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        if (conn.responseCode != 200) return null
        val json = JSONObject(
            conn.inputStream.readBytes().toString(Charsets.UTF_8)
        )
        val tag = json.optString("tag_name").removePrefix("v")
            .removePrefix("V")
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                return Release(
                    version = tag,
                    notes = json.optString("body"),
                    apkUrl = asset.optString("browser_download_url"),
                    apkName = name
                )
            }
        }
        return null
    }

    fun downloadApk(
        url: String, dest: File, onProgress: (Int) -> Unit
    ): Boolean {
        return try {
            dest.parentFile?.mkdirs()
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "NPRO-Android")
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            onProgress(((done * 100) / total).toInt())
                        }
                    }
                }
            }
            dest.length() > 100_000
        } catch (_: Exception) {
            false
        }
    }
}
