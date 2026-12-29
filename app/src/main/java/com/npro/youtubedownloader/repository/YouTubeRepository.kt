package com.npro.youtubedownloader.repository

import com.npro.youtubedownloader.model.DownloadPlan
import com.npro.youtubedownloader.model.SearchVideo
import com.npro.youtubedownloader.model.StreamOption
import com.npro.youtubedownloader.model.VideoInfo
import com.npro.youtubedownloader.utils.Format
import com.npro.youtubedownloader.utils.Http
import org.json.JSONObject

/**
 * YouTube info + stream resolve via the public InnerTube player endpoint
 * (no account, no cookies). Only videos the user owns or has permission
 * to save should be downloaded.
 */
object YouTubeRepository {

    private data class YtClient(
        val name: String, val version: String, val ua: String,
        val clientId: Int, val extra: Map<String, Any>
    )

    // ANDROID_VR + TVHTML5 carry VP9/AV1 up to 2160p/4320p; IOS_PRODUCER
    // is H.264 only (max 1080p). All clients are queried and merged.
    private val CLIENTS = listOf(
        // VISIONOS + visitorData = real plain-URL VP9 up to 2160p/4320p.
        // Verified live 2026-12-29 (itag 315/337 3840x2160). Without
        // visitorData it returns LOGIN_REQUIRED.
        YtClient(
            "VISIONOS", "1.02",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/26.0 Safari/605.1.15", 101,
            mapOf(
                "deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1",
                "osName" to "visionOS", "osVersion" to "26.5.23O471",
                "userAgent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) " +
                    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
            )
        ),
        YtClient(
            "ANDROID_VR", "1.60.19",
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; Quest 3) gzip", 28,
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L")
        ),
        YtClient(
            "TVHTML5", "7.20240724.13.00",
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version", 7,
            emptyMap()
        ),
        YtClient(
            "IOS_PRODUCER", "0.147.945",
            "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)", 92,
            mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82")
        ),
        YtClient(
            "ANDROID", "21.26.364",
            "com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip", 3,
            mapOf("androidSdkVersion" to 30, "osName" to "Android", "osVersion" to "11")
        )
    )

    val QUALITIES = listOf("best", "4320", "2160", "1440", "1080", "720", "480", "360")

    private fun targetHeight(quality: String): Int = when (quality) {
        "4320" -> 4320
        "2160" -> 2160
        "1440" -> 1440
        "1080" -> 1080
        "720" -> 720
        "480" -> 480
        "360" -> 360
        else -> 0
    }

    /**
     * Codec preference: <=1080p H.264 first (plays everywhere);
     * >1080p VP9 first (WebM mux is reliable), then AV1, then H.264.
     */
    private fun codecRank(codec: String, height: Int): Int =
        if (height > 1080) when (codec) {
            "VP9" -> 0
            "AV1" -> 1
            "H.264" -> 2
            else -> 3
        } else when (codec) {
            "H.264" -> 0
            "AV1" -> 1
            "VP9" -> 2
            else -> 3
        }

    @Volatile
    private var cachedVisitorData: String = ""

    /** visitorData from the watch page; required for VISIONOS 4K streams. */
    private fun visitorData(videoId: String): String {
        if (cachedVisitorData.isNotEmpty()) return cachedVisitorData
        return try {
            val html = String(
                Http.getBytes(
                    "https://www.youtube.com/watch?v=$videoId",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"
                ), Charsets.UTF_8
            )
            val m = Regex(""""VISITOR_DATA":"([^"]+)"""").find(html)
                ?: Regex(""""visitorData":"([^"]+)"""").find(html)
            cachedVisitorData = m?.groupValues?.get(1) ?: ""
            cachedVisitorData
        } catch (_: Exception) {
            ""
        }
    }

    private data class MergedPlayer(
        val root: JSONObject,
        val parsed: ParsedStreams,
        val ua: String
    )

    /**
     * Queries every client and merges their streams (union by itag).
     * This is what unlocks real 2160p/4320p: IOS_PRODUCER alone caps at
     * 1080p H.264, ANDROID_VR/TVHTML5 add VP9/AV1 4K/8K.
     */
    private fun ytPlayer(id: String): MergedPlayer {
        var lastReason = ""
        var bestRoot: JSONObject? = null
        var bestUa = ""
        val videosByItag = LinkedHashMap<Int, StreamOption>()
        var audioAac: StreamOption? = null
        var audioOpus: StreamOption? = null
        val vd = visitorData(id)
        for (c in CLIENTS) {
            try {
                val client = JSONObject()
                    .put("clientName", c.name).put("clientVersion", c.version)
                    .put("hl", "en").put("gl", "US")
                for ((k, v) in c.extra) client.put(k, v)
                if (vd.isNotEmpty()) client.put("visitorData", vd)
                val body = JSONObject()
                    .put("context", JSONObject().put("client", client))
                    .put("videoId", id)
                    .put("racyCheckOk", true).put("contentCheckOk", true)
                    .put(
                        "playbackContext", JSONObject().put(
                            "contentPlaybackContext",
                            JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
                        )
                    )
                val text = Http.postJson(
                    "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                    body.toString(),
                    buildMap {
                        put("User-Agent", c.ua)
                        put("X-YouTube-Client-Name", c.clientId.toString())
                        put("X-YouTube-Client-Version", c.version)
                        put("Origin", "https://www.youtube.com")
                        put("Referer", "https://www.youtube.com/")
                        if (vd.isNotEmpty()) put("X-Goog-Visitor-Id", vd)
                    }
                )
                val root = JSONObject(text)
                val play = root.optJSONObject("playabilityStatus")
                if (play?.optString("status") == "OK" &&
                    root.optJSONObject("streamingData") != null
                ) {
                    val parsed = adaptive(root, c.ua)
                    for (v in parsed.videos) {
                        if (!videosByItag.containsKey(v.itag)) videosByItag[v.itag] = v
                    }
                    if (audioAac == null) audioAac = parsed.audioAac
                    if (audioOpus == null) audioOpus = parsed.audioOpus
                    if (bestRoot == null &&
                        root.optJSONObject("videoDetails") != null
                    ) {
                        bestRoot = root
                        bestUa = c.ua
                    }
                } else {
                    lastReason = play?.optString("reason")
                        ?: play?.optString("status") ?: "unavailable"
                }
            } catch (e: Exception) {
                lastReason = e.message ?: e.javaClass.simpleName
            }
        }
        val root = bestRoot ?: throw Exception(
            "YouTube blocked this on this network ($lastReason). " +
                "Wait a bit, try again, or try another video."
        )
        return MergedPlayer(
            root,
            ParsedStreams(
                videosByItag.values.sortedBy { it.height }, audioAac, audioOpus
            ),
            bestUa
        )
    }

    private data class ParsedStreams(
        val videos: List<StreamOption>,
        val audioAac: StreamOption?,
        val audioOpus: StreamOption?
    )

    private fun adaptive(root: JSONObject, ua: String = ""): ParsedStreams {
        val arr = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
        val videos = ArrayList<StreamOption>()
        var audioAac: StreamOption? = null
        var audioOpus: StreamOption? = null
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val url = f.optString("url")
                if (url.isEmpty()) continue
                val mime = f.optString("mimeType")
                val width = f.optInt("width", 0)
                val height = f.optInt("height", 0)
                val effH = if (width > 0 && height > 0) minOf(width, height) else height
                val size = f.optString("contentLength").toLongOrNull() ?: 0L
                val hdr = f.optJSONObject("colorInfo")
                    ?.optString("primaries")?.contains("BT2020") == true
                val itag = f.optInt("itag")
                when {
                    mime.startsWith("video/mp4") && mime.contains("avc1") ->
                        videos.add(StreamOption(url, effH, size, itag, width, "H.264", "mp4", hdr, ua))
                    mime.startsWith("video/mp4") && mime.contains("av01") ->
                        videos.add(StreamOption(url, effH, size, itag, width, "AV1", "mp4", hdr, ua))
                    mime.startsWith("video/webm") && (mime.contains("vp9") || mime.contains("vp09")) ->
                        videos.add(StreamOption(url, effH, size, itag, width, "VP9", "webm", hdr, ua))
                    mime.startsWith("audio/mp4") && mime.contains("mp4a") -> {
                        if (audioAac == null || itag == 140) {
                            audioAac = StreamOption(url, 0, size, itag, 0, "AAC", "mp4", false, ua)
                        }
                    }
                    mime.startsWith("audio/webm") && mime.contains("opus") -> {
                        if (audioOpus == null || itag == 251) {
                            audioOpus = StreamOption(url, 0, size, itag, 0, "Opus", "webm", false, ua)
                        }
                    }
                }
            }
        }
        return ParsedStreams(videos.sortedBy { it.height }, audioAac, audioOpus)
    }

    private fun progressive(root: JSONObject, quality: String): StreamOption? {
        val want = if (quality == "best") 10000 else targetHeight(quality) + 40
        val arr = root.optJSONObject("streamingData")?.optJSONArray("formats") ?: return null
        var best: StreamOption? = null
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isEmpty() || !f.optString("mimeType").startsWith("video/mp4")) continue
            val effH = minOf(f.optInt("width", 9999), f.optInt("height", 9999))
            val opt = StreamOption(url, effH, f.optString("contentLength").toLongOrNull() ?: 0L, f.optInt("itag"), f.optInt("width", 0), "H.264", "mp4")
            if (effH <= want && (best == null || effH > best.height)) best = opt
        }
        return best
    }

    /**
     * Real stream for a quality card, or null when the source does not
     * actually provide that resolution (card shows disabled - never faked).
     * BEST AVAILABLE = highest real height, best codec at that height.
     */
    private fun pick(videos: List<StreamOption>, quality: String): StreamOption? {
        if (videos.isEmpty()) return null
        if (quality == "best") {
            val maxH = videos.maxOf { it.height }
            return videos.filter { it.height == maxH }
                .minWithOrNull(compareBy({ codecRank(it.codec, it.height) }, { -it.sizeBytes }))
        }
        val target = targetHeight(quality)
        if (target <= 0) return null
        val candidates = videos.filter {
            it.height >= (target * 0.85).toInt() && it.height <= (target * 1.15).toInt()
        }
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(
            compareBy(
                { codecRank(it.codec, it.height) },
                { kotlin.math.abs(it.height - target) },
                { -it.sizeBytes }
            )
        )
    }

    fun check(link: String): VideoInfo {
        val id = Format.youtubeIdFromLink(link)
            ?: throw Exception("Paste a real YouTube / Shorts link bro.")
        val merged = ytPlayer(id)
        val root = merged.root
        val vd = root.optJSONObject("videoDetails")
            ?: throw Exception("Video info not found. Check the link.")
        val parsed = merged.parsed
        val videos = parsed.videos
        val thumbs = vd.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        var thumb = ""
        if (thumbs != null && thumbs.length() > 0) {
            thumb = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: ""
        }
        thumb = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
        return VideoInfo(
            id = id,
            title = vd.optString("title").ifEmpty { "Untitled" },
            author = vd.optString("author"),
            durationSec = vd.optString("lengthSeconds").toLongOrNull() ?: 0L,
            viewCount = vd.optString("viewCount").toLongOrNull() ?: 0L,
            thumbnailUrl = thumb,
            videoByQuality = QUALITIES.associateWith { q -> pick(videos, q) },
            audio = parsed.audioAac,
            audioOpus = parsed.audioOpus,
            progressive = progressive(root, "best")
        )
    }

    // Search needs WEB first: IOS_PRODUCER rejects search (HTTP 400) and
    // ANDROID returns compactVideoRenderer. Verified live 2026-12-29.
    private val SEARCH_CLIENTS = listOf(
        YtClient(
            "WEB", "2.20250101.00.00",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Safari/537.36", 1, emptyMap()
        ),
        YtClient(
            "ANDROID", "21.26.364",
            "com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip", 3,
            mapOf("androidSdkVersion" to 30, "osName" to "Android", "osVersion" to "11")
        ),
        YtClient(
            "MWEB", "2.20250101.00.00",
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36", 2, emptyMap()
        )
    )

    /** Real InnerTube search results (Explore / Trending / related). */
    fun search(query: String): List<SearchVideo> {
        var lastReason = ""
        for (c in SEARCH_CLIENTS) {
            try {
                val client = JSONObject()
                    .put("clientName", c.name).put("clientVersion", c.version)
                    .put("hl", "km").put("gl", "KH")
                for ((k, v) in c.extra) client.put(k, v)
                val body = JSONObject()
                    .put("context", JSONObject().put("client", client))
                    .put("query", query)
                val text = Http.postJson(
                    "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
                    body.toString(),
                    mapOf(
                        "User-Agent" to c.ua,
                        "X-YouTube-Client-Name" to c.clientId.toString(),
                        "X-YouTube-Client-Version" to c.version,
                        "Origin" to "https://www.youtube.com",
                        "Referer" to "https://www.youtube.com/"
                    )
                )
                val found = ArrayList<SearchVideo>()
                collectVideos(JSONObject(text), found)
                if (found.isNotEmpty()) return found.distinctBy { it.id }.take(30)
                lastReason = "no results"
            } catch (e: Exception) {
                lastReason = e.message ?: e.javaClass.simpleName
            }
        }
        throw Exception("Search failed on this network ($lastReason). Paste a link instead bro.")
    }

    private fun collectVideos(node: Any?, out: MutableList<SearchVideo>) {
        when (node) {
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                    ?: node.optJSONObject("compactVideoRenderer")
                    ?: node.optJSONObject("videoWithContextRenderer")
                if (vr != null) {
                    val id = vr.optString("videoId")
                    val title = runsText(vr.optJSONObject("title"))
                    if (id.isNotEmpty() && title.isNotEmpty()) {
                        // maxresdefault = 1280x720 HD thumbnail
                        val thumb = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
                        out.add(
                            SearchVideo(
                                id = id,
                                title = title,
                                channel = runsText(vr.optJSONObject("ownerText"))
                                    .ifEmpty { runsText(vr.optJSONObject("shortBylineText")) }
                                    .ifEmpty { runsText(vr.optJSONObject("longBylineText")) },
                                viewsText = runsText(vr.optJSONObject("viewCountText"))
                                    .ifEmpty { runsText(vr.optJSONObject("shortViewCountText")) },
                                durationText = runsText(vr.optJSONObject("lengthText")),
                                thumbnailUrl = thumb
                            )
                        )
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) collectVideos(node.opt(keys.next()), out)
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) collectVideos(node.opt(i), out)
            }
        }
    }

    private fun runsText(obj: JSONObject?): String {
        if (obj == null) return ""
        obj.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString()
    }

    /** Fresh stream URLs for the actual download (check URLs expire). */
    fun resolve(id: String, quality: String, format: String): DownloadPlan {
        val merged = ytPlayer(id)
        val root = merged.root
        val ua = merged.ua
        val parsed = merged.parsed
        if (format == "mp3") {
            val a = parsed.audioAac ?: parsed.audioOpus
                ?: throw Exception("No audio stream found for this video.")
            return DownloadPlan(null, a, null, "MP3 Audio", a.sizeBytes, ua)
        }
        val v = pick(parsed.videos, quality)
        if (v != null) {
            val audio = if (v.container == "webm") parsed.audioOpus else parsed.audioAac
            if (audio != null) {
                val label = "${v.height}p ${v.codec}"
                return DownloadPlan(
                    v, audio, null, label,
                    v.sizeBytes + audio.sizeBytes, v.ua.ifEmpty { ua },
                    container = v.container,
                    mimeType = if (v.container == "webm") "video/webm" else "video/mp4"
                )
            }
        }
        if (quality != "best" && quality != "360" && quality != "480") {
            throw Exception(
                "This video does not provide real ${quality}p. " +
                    "Pick an available quality card (not greyed out)."
            )
        }
        val p = progressive(root, quality)
            ?: throw Exception("No downloadable stream for this video on this network.")
        return DownloadPlan(
            null, null, p, "${p.height}p H.264", p.sizeBytes, ua,
            container = "mp4", mimeType = "video/mp4"
        )
    }
}
