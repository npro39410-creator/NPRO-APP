package com.npro.youtubedownloader.model

data class StreamOption(
    val url: String,
    val height: Int,
    val sizeBytes: Long,
    val itag: Int,
    val width: Int = 0,
    /** H.264 / AV1 / VP9 / AAC / Opus */
    val codec: String = "",
    /** mp4 / webm */
    val container: String = "mp4",
    val hdr: Boolean = false,
    val ua: String = ""
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×$height" else "${height}p"
}

data class VideoInfo(
    val id: String,
    val title: String,
    val author: String,
    val durationSec: Long,
    val viewCount: Long,
    val thumbnailUrl: String,
    /** quality key (best/2160/1440/1080/720/480/360) -> real stream or null if unavailable */
    val videoByQuality: Map<String, StreamOption?>,
    val audio: StreamOption?,
    val audioOpus: StreamOption? = null,
    val progressive: StreamOption?
) {
    fun audioFor(video: StreamOption?): StreamOption? =
        if (video?.container == "webm") (audioOpus ?: audio) else (audio ?: audioOpus)

    fun estimateBytes(quality: String, format: String): Long {
        if (format == "mp3") return audio?.sizeBytes ?: 0L
        val v = videoByQuality[quality] ?: progressive ?: return 0L
        val a = if (videoByQuality[quality] != null) (audioFor(v)?.sizeBytes ?: 0L) else 0L
        return if (v.sizeBytes > 0) v.sizeBytes + a else 0L
    }

    fun maxHeight(): Int =
        videoByQuality.values.filterNotNull().maxOfOrNull { it.height } ?: 0
}

data class DownloadPlan(
    val video: StreamOption?,
    val audio: StreamOption?,
    val progressive: StreamOption?,
    val label: String,
    val totalBytes: Long,
    val userAgent: String,
    val container: String = "mp4",
    val mimeType: String = "video/mp4"
)

data class HistoryItem(
    val rowId: Long,
    val url: String,
    val videoId: String,
    val title: String,
    val quality: String,
    val format: String,
    val status: String,
    val fileName: String,
    val fileUri: String,
    val sizeBytes: Long,
    val createdAt: Long
)

enum class DlState { IDLE, CHECKING, READY, DOWNLOADING, PAUSED, MERGING, DONE, ERROR, CANCELLED }

data class SearchVideo(
    val id: String,
    val title: String,
    val channel: String,
    val viewsText: String,
    val durationText: String,
    val thumbnailUrl: String
)
