package com.npro.youtubedownloader.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Format {
    fun bytes(n: Long): String = when {
        n <= 0 -> "—"
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", n / 1024.0)
        n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", n / 1073741824.0)
    }

    fun speed(bytesPerSec: Long): String =
        if (bytesPerSec <= 0) "— MB/s" else String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1048576.0)

    fun duration(sec: Long): String {
        if (sec <= 0) return "--:--"
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun eta(sec: Long): String = if (sec < 0) "--:--:--" else {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    fun views(n: Long): String = when {
        n <= 0 -> ""
        n < 1000 -> "$n views"
        n < 1_000_000 -> String.format(Locale.US, "%.1fK views", n / 1000.0)
        n < 1_000_000_000 -> String.format(Locale.US, "%.2fM views", n / 1000000.0)
        else -> String.format(Locale.US, "%.2fB views", n / 1000000000.0)
    }

    fun date(ms: Long): String =
        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(ms))

    fun safeFileName(title: String): String {
        val cleaned = title.replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        return cleaned.take(120).ifEmpty { "NPRO Video" }
    }

    private val ID_PATTERNS = listOf(
        Regex("[?&]v=([A-Za-z0-9_-]{6,})"),
        Regex("youtu\\.be/([A-Za-z0-9_-]{6,})"),
        Regex("/shorts/([A-Za-z0-9_-]{6,})"),
        Regex("/live/([A-Za-z0-9_-]{6,})"),
        Regex("/embed/([A-Za-z0-9_-]{6,})")
    )

    fun youtubeIdFromLink(link: String): String? {
        val s = link.trim()
        if (s.matches(Regex("[A-Za-z0-9_-]{11}"))) return s
        if (!s.contains("youtube.com") && !s.contains("youtu.be")) return null
        for (p in ID_PATTERNS) {
            p.find(s)?.let { return it.groupValues[1] }
        }
        return null
    }
}
