package com.npro.youtubedownloader.repository

import com.npro.youtubedownloader.utils.Http
import java.net.URLDecoder

/**
 * Best-effort public-link extraction for TikTok / Facebook / direct files.
 * Only public pages, no login, no DRM or protection bypass. If the page
 * needs login or hides the file, this fails with a plain message.
 */
object DirectRepository {

    const val UA =
        "Mozilla/5.0 (Linux; Android 13; SM-S918B) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    data class DirectMedia(
        val fileUrl: String, val title: String, val ext: String,
        val headers: Map<String, String> = emptyMap(),
        val thumbnailUrl: String = ""
    )

    fun isDirectFile(link: String): Boolean {
        val lower = link.lowercase().substringBefore("?")
        return lower.endsWith(".mp4") || lower.endsWith(".webm") ||
            lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".mov")
    }

    fun platformOf(link: String): String {
        val lower = link.lowercase()
        return when {
            lower.contains("tiktok.com") -> "TikTok"
            lower.contains("facebook.com") || lower.contains("fb.watch") -> "Facebook"
            lower.contains("youtube.com") || lower.contains("youtu.be") -> "YouTube"
            isDirectFile(link) -> "Direct file"
            else -> "Link"
        }
    }

    fun resolve(link: String): DirectMedia {
        if (isDirectFile(link)) {
            val name = link.substringBefore("?").substringAfterLast("/")
                .substringBeforeLast(".").replace('-', ' ').replace('_', ' ')
                .ifBlank { "NPRO download" }
            return DirectMedia(link, name, link.substringBefore("?")
                .substringAfterLast(".").lowercase())
        }
        val platform = platformOf(link)
        val browserHeaders = mapOf(
            "Accept-Language" to "en-US,en;q=0.9",
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Sec-Fetch-Dest" to "document",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-Site" to "none",
            "Upgrade-Insecure-Requests" to "1"
        )
        // Facebook: mobile UA gets HTTP 400, watch page hides the file.
        // Normalize any link form (fb.watch / reel / share / videos) to a
        // canonical watch URL, then read the embed-plugin page (hd_src).
        // Facebook attempts carry a short label for diagnostics.
        val attempts: List<Triple<String, String, String>> = when (platform) {
            "Facebook" -> {
                val canonical = facebookCanonicalUrl(link, browserHeaders)
                val vid = Regex("""[?&]v=(\d+)""").find(canonical)
                    ?.groupValues?.get(1) ?: ""
                listOf(
                    Triple(
                        "embed-plugin",
                        "https://www.facebook.com/plugins/video.php?show_text=false&href=" +
                            java.net.URLEncoder.encode(canonical, "UTF-8"),
                        DESKTOP_UA
                    ),
                    Triple(
                        "video-embed",
                        "https://www.facebook.com/video/embed?video_id=$vid",
                        DESKTOP_UA
                    ),
                    Triple(
                        "embed-reel",
                        "https://www.facebook.com/plugins/video.php?show_text=false&href=" +
                            java.net.URLEncoder.encode(
                                "https://www.facebook.com/reel/$vid", "UTF-8"
                            ),
                        DESKTOP_UA
                    )
                )
            }
            "TikTok" -> listOf(
                Triple("tiktok-mobile", link, UA),
                Triple("tiktok-desktop", link, DESKTOP_UA)
            )
            else -> listOf(Triple("page", link, UA))
        }
        // Warm Facebook cookies first (datr etc.) like a real browser.
        var warmCookies = ""
        if (platform == "Facebook") {
            try {
                warmCookies = Http.fetchPage(
                    "https://www.facebook.com/", DESKTOP_UA, browserHeaders
                ).cookieHeader
            } catch (_: Exception) {
            }
        }
        var html = ""
        var fileUrl: String? = null
        var cookieHeader = ""
        val attemptLog = ArrayList<String>()
        for ((label, pageUrl, pageUa) in attempts) {
            try {
                val reqHeaders = if (warmCookies.isNotEmpty()) {
                    browserHeaders + ("Cookie" to warmCookies)
                } else {
                    browserHeaders
                }
                val page = Http.fetchPage(pageUrl, pageUa, reqHeaders)
                if (html.isEmpty()) html = page.body
                val found = extractFileUrl(page.body)
                if (found != null) {
                    fileUrl = found
                    html = page.body
                    cookieHeader = page.cookieHeader.ifEmpty { warmCookies }
                    break
                }
                attemptLog.add("$label: no file")
            } catch (e: Exception) {
                attemptLog.add("$label: ${e.message}")
            }
        }
        if (fileUrl == null) {
            throw Exception(
                "No public video file found in this $platform link. " +
                    "Tried: ${attemptLog.joinToString(", ")}. " +
                    "It may be private or need login - NPRO only downloads " +
                    "public links you have permission to save."
            )
        }
        val title = extractTitle(html) ?: "$platform video"
        val ext = if (fileUrl.lowercase().substringBefore("?").endsWith(".webm")) "webm" else "mp4"
        // TikTok CDN needs Referer AND the page cookies (ttwid): 403
        // without either, 206 with both. Verified live 2026-12-29.
        val headers = buildMap {
            when (platform) {
                "TikTok" -> put("Referer", "https://www.tiktok.com/")
                "Facebook" -> put("Referer", "https://www.facebook.com/")
            }
            if (cookieHeader.isNotEmpty()) put("Cookie", cookieHeader)
        }
        return DirectMedia(fileUrl, title, ext, headers, extractThumbnail(html))
    }

    /** Any Facebook link form -> https://www.facebook.com/watch/?v=ID */
    private fun facebookCanonicalUrl(
        link: String, headers: Map<String, String>
    ): String {
        fun idFrom(u: String): String? =
            Regex("""[?&]v=(\d+)""").find(u)?.groupValues?.get(1)
                ?: Regex("""/(?:videos|reel|watch)/(\d+)""").find(u)?.groupValues?.get(1)
                ?: Regex("""/video/(\d+)""").find(u)?.groupValues?.get(1)
        idFrom(link)?.let { return "https://www.facebook.com/watch/?v=$it" }
        // Share/short link: read the 302 Location only, never follow it
        // (the target reel page returns HTTP 400). Verified 2026-12-29
        // with facebook.com/share/v/1ABZfBAbkh -> /reel/1406139674481456.
        val location = Http.redirectLocation(link, DESKTOP_UA, headers)
        val id = location?.let { idFrom(it) }
        return if (id != null) {
            "https://www.facebook.com/watch/?v=$id"
        } else {
            location ?: link
        }
    }

    fun extractFileUrl(html: String): String? {
        val patterns = listOf(
            Regex("""property="og:video(?::url)?" content="([^"]+)""""),
            Regex("""content="([^"]+)" property="og:video(?::url)?""""),
            Regex("""name="twitter:player:stream" content="([^"]+)""""),
            Regex(""""playAddr"\s*:\s*"([^"]+)""""),
            Regex(""""url_list"\s*:\s*\["(https:[^"]+)""""),
            Regex(""""UrlList"\s*:\s*\["(https:[^"]+)""""),
            Regex(""""downloadAddr"\s*:\s*"([^"]+)""""),
            Regex(""""hd_src"\s*:\s*"([^"]+)""""),
            Regex(""""sd_src"\s*:\s*"([^"]+)""""),
            Regex(""""browser_native_hd_url"\s*:\s*"([^"]+)""""),
            Regex(""""browser_native_sd_url"\s*:\s*"([^"]+)""""),
            Regex(""""playable_url_quality_hd"\s*:\s*"([^"]+)""""),
            Regex(""""playable_url"\s*:\s*"([^"]+)"""")
        )
        for (pattern in patterns) {
            val raw = pattern.find(html)?.groupValues?.get(1) ?: continue
            val cleaned = decode(raw)
            if (cleaned.startsWith("http")) return cleaned
        }
        return null
    }

    fun extractThumbnail(html: String): String {
        val patterns = listOf(
            Regex("""property="og:image" content="([^"]+)""""),
            Regex("""content="([^"]+)" property="og:image""""),
            Regex(""""cover"\s*:\s*"(https:[^"]+)""""),
            Regex(""""originCover"\s*:\s*"(https:[^"]+)""""),
            Regex(""""dynamicCover"\s*:\s*"(https:[^"]+)""""),
            Regex("""(https:\\/\\/scontent[^"\\ ]+\.(?:jpg|jpeg|png|webp)[^"\\ ]*)""")
        )
        for (pattern in patterns) {
            val raw = pattern.find(html)?.groupValues?.get(1) ?: continue
            val cleaned = decode(raw)
            if (cleaned.startsWith("http")) return cleaned
        }
        return ""
    }

    fun extractTitle(html: String): String? {
        val raw = Regex("""property="og:title" content="([^"]+)"""")
            .find(html)?.groupValues?.get(1)
            ?: Regex(""""desc"\s*:\s*"([^"]{3,120})"""").find(html)?.groupValues?.get(1)
            ?: Regex("""<title>([^<]+)</title>""").find(html)?.groupValues?.get(1)
            ?: return null
        return decode(raw).trim().take(120).ifBlank { null }
    }

    private fun decode(raw: String): String {
        var out = raw
            .replace("\\u002F", "/").replace("\\u0026", "&")
            .replace("\\/", "/").replace("&amp;", "&")
            .replace("&quot;", "\"").replace("&#39;", "'")
        out = try {
            URLDecoder.decode(out, "UTF-8")
        } catch (_: Exception) {
            out
        }
        return out
    }
}
