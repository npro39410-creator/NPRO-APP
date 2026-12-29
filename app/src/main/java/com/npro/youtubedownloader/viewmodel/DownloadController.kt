package com.npro.youtubedownloader.viewmodel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import com.npro.youtubedownloader.data.SettingsStore
import com.npro.youtubedownloader.database.HistoryDb
import com.npro.youtubedownloader.model.DlState
import com.npro.youtubedownloader.model.VideoInfo
import com.npro.youtubedownloader.repository.DirectRepository
import com.npro.youtubedownloader.repository.YouTubeRepository
import com.npro.youtubedownloader.utils.DownloadControl
import com.npro.youtubedownloader.utils.Downloader
import com.npro.youtubedownloader.utils.Format
import com.npro.youtubedownloader.utils.Muxer
import java.io.File
import java.util.concurrent.Executors

/**
 * Holds download state and runs check/download work off the UI thread.
 * The Activity observes [listener] and re-renders.
 */
class DownloadController(private val context: Context) {

    val settings = SettingsStore(context)
    val db = HistoryDb(context)

    @Volatile var state: DlState = DlState.IDLE
    @Volatile var video: VideoInfo? = null
    @Volatile var statusText: String = ""
    @Volatile var percent: Int = 0
    @Volatile var speedBps: Long = 0
    @Volatile var etaSec: Long = -1
    @Volatile var activeLabel: String = ""
    @Volatile var downloadedBytes: Long = 0
    @Volatile var totalBytes: Long = 0
    @Volatile var activeTitle: String = ""
    @Volatile var activeFormatLabel: String = ""
    @Volatile var activeSavePath: String = "Movies/NPRO"
    val speedHistory: MutableList<Long> =
        java.util.Collections.synchronizedList(ArrayList())

    var listener: (() -> Unit)? = null

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var control: DownloadControl? = null
    private var lastNotifyAt = 0L
    private var lastBytes = 0L
    private var lastTime = 0L
    private var emaSpeed = 0.0

    val isBusy: Boolean
        get() = state == DlState.CHECKING || state == DlState.DOWNLOADING ||
            state == DlState.PAUSED || state == DlState.MERGING

    private fun emit() {
        listener?.invoke()
    }

    fun check(link: String) {
        if (isBusy) return
        state = DlState.CHECKING
        statusText = "Checking video..."
        emit()
        executor.execute {
            try {
                val info = YouTubeRepository.check(link)
                video = info
                state = DlState.READY
                statusText = "Video found. Pick quality, then DOWNLOAD NOW."
                db.insert(link.trim(), info.id, info.title, settings.quality, settings.format, "checked")
            } catch (e: Exception) {
                state = DlState.ERROR
                statusText = e.message ?: "Check failed."
            }
            emit()
        }
    }

    fun download(link: String, quality: String, format: String) {
        if (isBusy) return
        val ctrl = DownloadControl()
        control = ctrl
        state = DlState.CHECKING
        statusText = "Preparing download..."
        percent = 0; speedBps = 0; etaSec = -1; downloadedBytes = 0; totalBytes = 0
        emit()
        executor.execute {
            var rowId = -1L
            var wakeLock: PowerManager.WakeLock? = null
            try {
                val info = video?.takeIf { Format.youtubeIdFromLink(link) == it.id }
                    ?: YouTubeRepository.check(link).also { video = it }
                rowId = db.insert(link.trim(), info.id, info.title, quality, format, "downloading")
                val plan = YouTubeRepository.resolve(info.id, quality, format)
                activeLabel = plan.label
                activeTitle = info.title
                activeFormatLabel = if (format == "mp3") "MP3" else plan.container.uppercase()
                activeSavePath = if (format == "mp3") "Music/NPRO" else "Movies/NPRO"
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "NPRO:YouTubeDownloader"
                ).apply { acquire(6 * 60 * 60 * 1000L) }

                val workDir = File(context.cacheDir, "npro_dl").apply { mkdirs() }
                val total = plan.totalBytes
                totalBytes = total
                downloadedBytes = 0
                lastBytes = 0; lastTime = System.currentTimeMillis(); emaSpeed = 0.0
                state = DlState.DOWNLOADING
                statusText = "Downloading... (${plan.label})"
                emit()

                fun progress(base: Long): (Long) -> Unit = { done ->
                    val bytes = base + done
                    downloadedBytes = bytes
                    val now = System.currentTimeMillis()
                    if (now - lastTime >= 400) {
                        val inst = (bytes - lastBytes) * 1000.0 / (now - lastTime).coerceAtLeast(1)
                        emaSpeed = if (emaSpeed == 0.0) inst else emaSpeed * 0.6 + inst * 0.4
                        lastBytes = bytes; lastTime = now
                        speedBps = emaSpeed.toLong()
                        synchronized(speedHistory) {
                            speedHistory.add(speedBps)
                            while (speedHistory.size > 40) speedHistory.removeAt(0)
                        }
                        etaSec = if (emaSpeed > 1024 && total > bytes) {
                            ((total - bytes) / emaSpeed).toLong()
                        } else -1
                        percent = if (total > 0) {
                            (bytes * 98 / total).toInt().coerceIn(0, 98)
                        } else 0
                        if (!ctrl.paused) {
                            state = DlState.DOWNLOADING
                            statusText = "Downloading... (${plan.label})"
                        }
                        notifyProgress(info.title)
                        emit()
                    }
                }

                val baseName = Format.safeFileName(info.title)
                val result: Pair<String, Uri>
                if (format == "mp3") {
                    val audioFile = File(workDir, "audio.m4a")
                    Downloader.download(
                        plan.audio!!.url, audioFile, plan.audio.sizeBytes,
                        plan.userAgent, ctrl, progress(0)
                    )
                    state = DlState.MERGING
                    statusText = "Making MP3 audio..."
                    percent = 99; emit()
                    val mp3File = File(workDir, "audio.mp3")
                    var savedName = "$baseName.mp3"
                    var mime = "audio/mpeg"
                    try {
                        Muxer.transcodeToMp3(audioFile, mp3File)
                    } catch (_: Exception) {
                        // Honest fallback: phone has no MP3 encoder.
                        val m4aFile = File(workDir, "audio_out.m4a")
                        Muxer.extractM4a(audioFile, m4aFile)
                        m4aFile.copyTo(mp3File, overwrite = true)
                        savedName = "$baseName.m4a"
                        mime = "audio/mp4"
                        statusText = "This phone has no MP3 encoder - saved as M4A audio."
                    }
                    val uri = saveToMediaStore(mp3File, savedName, mime, isAudio = true)
                    result = savedName to uri
                    audioFile.delete(); mp3File.delete()
                } else if (plan.progressive != null) {
                    val outFile = File(workDir, "video.mp4")
                    Downloader.download(
                        plan.progressive.url, outFile, plan.progressive.sizeBytes,
                        plan.userAgent, ctrl, progress(0)
                    )
                    val savedName = "$baseName [${plan.label.substringBefore(' ')}].${plan.container}"
                    val uri = saveToMediaStore(outFile, savedName, plan.mimeType, isAudio = false)
                    result = savedName to uri
                    outFile.delete()
                } else {
                    val videoFile = File(workDir, "video_in.${plan.container}")
                    val audioFile = File(workDir, "audio_in.${plan.audio!!.container}")
                    Downloader.download(
                        plan.video!!.url, videoFile, plan.video.sizeBytes,
                        plan.userAgent, ctrl, progress(0)
                    )
                    Downloader.download(
                        plan.audio!!.url, audioFile, plan.audio.sizeBytes,
                        plan.userAgent, ctrl, progress(plan.video.sizeBytes)
                    )
                    state = DlState.MERGING
                    statusText = "Merging video + audio..."
                    percent = 99; emit()
                    val outFile = File(workDir, "merged.${plan.container}")
                    Muxer.muxMp4(videoFile, audioFile, outFile, webm = plan.container == "webm")
                    val savedName = "$baseName [${plan.label.substringBefore(' ')}].${plan.container}"
                    val uri = saveToMediaStore(outFile, savedName, plan.mimeType, isAudio = false)
                    result = savedName to uri
                    videoFile.delete(); audioFile.delete(); outFile.delete()
                }

                val size = querySize(result.second)
                if (rowId > 0) db.update(rowId, "done", result.first, result.second.toString(), size)
                state = DlState.DONE
                percent = 100
                speedBps = 0; etaSec = -1
                if (!statusText.contains("M4A")) {
                    statusText = "DONE: ${result.first} (${Format.bytes(size)})"
                } else {
                    statusText = "DONE: ${result.first} (${Format.bytes(size)}) - M4A, no MP3 encoder on this phone."
                }
                notifyDone(info.title, result.first)
            } catch (e: InterruptedException) {
                if (rowId > 0) db.update(rowId, "cancelled")
                state = DlState.CANCELLED
                statusText = "Download stopped."
                percent = 0; speedBps = 0; etaSec = -1
                cancelNotification()
            } catch (e: Exception) {
                if (rowId > 0) db.update(rowId, "error")
                state = DlState.ERROR
                statusText = "Error: ${e.message ?: "download failed"}"
                speedBps = 0; etaSec = -1
                cancelNotification()
            } finally {
                try { wakeLock?.release() } catch (_: Exception) {}
                emit()
            }
        }
    }

    fun recordWatched(url: String, videoId: String, title: String) {
        try {
            db.insert(url, videoId, title, settings.quality, settings.format, "watched")
        } catch (_: Exception) {
        }
    }

    /** TikTok / Facebook public link or direct file download. */
    fun downloadDirect(link: String) {
        if (isBusy) return
        state = DlState.CHECKING
        statusText = "Finding public video file..."
        percent = 0; speedBps = 0; etaSec = -1; downloadedBytes = 0; totalBytes = 0
        emit()
        executor.execute {
            try {
                val media = DirectRepository.resolve(link.trim())
                downloadResolvedNow(media, link.trim())
            } catch (e: Exception) {
                state = DlState.ERROR
                statusText = e.message ?: "Download failed."
                emit()
            }
        }
    }

    /** Download an already-checked TikTok/Facebook/direct media. */
    fun downloadResolved(media: DirectRepository.DirectMedia, link: String) {
        if (isBusy) return
        executor.execute { downloadResolvedNow(media, link) }
    }

    private fun downloadResolvedNow(
        media: DirectRepository.DirectMedia, link: String
    ) {
        val ctrl = DownloadControl()
        control = ctrl
        state = DlState.CHECKING
        statusText = "Preparing download..."
        percent = 0; speedBps = 0; etaSec = -1; downloadedBytes = 0; totalBytes = 0
        synchronized(speedHistory) { speedHistory.clear() }
        emit()
        run {
            var rowId = -1L
            var wakeLock: PowerManager.WakeLock? = null
            try {
                val isAudio = media.ext == "mp3" || media.ext == "m4a"
                activeTitle = media.title
                activeLabel = DirectRepository.platformOf(link)
                activeFormatLabel = media.ext.uppercase()
                activeSavePath = if (isAudio) "Music/NPRO" else "Movies/NPRO"
                rowId = db.insert(
                    link.trim(), "", media.title, "best",
                    if (isAudio) "mp3" else "mp4", "downloading"
                )
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "NPRO:Downloader"
                ).apply { acquire(6 * 60 * 60 * 1000L) }
                val workDir = File(context.cacheDir, "npro_dl").apply { mkdirs() }
                val outFile = File(workDir, "direct.${media.ext}")
                val dlHeaders = media.headers
                val size = Downloader.probeSize(media.fileUrl, DirectRepository.UA, dlHeaders)
                totalBytes = size
                lastBytes = 0; lastTime = System.currentTimeMillis(); emaSpeed = 0.0
                state = DlState.DOWNLOADING
                statusText = "Downloading... (${activeLabel})"
                emit()
                Downloader.download(
                    media.fileUrl, outFile, size, DirectRepository.UA, ctrl,
                    onProgress = { done ->
                    downloadedBytes = done
                    val now = System.currentTimeMillis()
                    if (now - lastTime >= 400) {
                        val inst = (done - lastBytes) * 1000.0 / (now - lastTime).coerceAtLeast(1)
                        emaSpeed = if (emaSpeed == 0.0) inst else emaSpeed * 0.6 + inst * 0.4
                        lastBytes = done; lastTime = now
                        speedBps = emaSpeed.toLong()
                        synchronized(speedHistory) {
                            speedHistory.add(speedBps)
                            while (speedHistory.size > 40) speedHistory.removeAt(0)
                        }
                        etaSec = if (emaSpeed > 1024 && size > done) {
                            ((size - done) / emaSpeed).toLong()
                        } else -1
                        percent = if (size > 0) {
                            (done * 98 / size).toInt().coerceIn(0, 98)
                        } else 0
                        if (!ctrl.paused) {
                            state = DlState.DOWNLOADING
                            statusText = "Downloading... (${activeLabel})"
                        }
                        notifyProgress(media.title)
                        emit()
                    }
                    },
                    headers = dlHeaders
                )
                state = DlState.MERGING
                percent = 99
                statusText = "Saving file..."
                emit()
                val savedName = "${Format.safeFileName(media.title)}.${media.ext}"
                val mime = when (media.ext) {
                    "mp3" -> "audio/mpeg"
                    "m4a" -> "audio/mp4"
                    "webm" -> "video/webm"
                    else -> "video/mp4"
                }
                val uri = saveToMediaStore(outFile, savedName, mime, isAudio)
                val finalSize = querySize(uri) ?: outFile.length()
                outFile.delete()
                db.update(rowId, "done", savedName, uri.toString(), finalSize)
                percent = 100
                state = DlState.DONE
                statusText = "Saved: $savedName"
                notifyDone(media.title, savedName)
            } catch (e: InterruptedException) {
                state = DlState.CANCELLED
                statusText = "Download cancelled."
                if (rowId > 0) db.update(rowId, "cancelled", "", "", 0)
                cancelNotification()
            } catch (e: Exception) {
                state = DlState.ERROR
                statusText = e.message ?: "Download failed."
                if (rowId > 0) db.update(rowId, "error", "", "", 0)
                cancelNotification()
            } finally {
                try { wakeLock?.release() } catch (_: Exception) {}
            }
            emit()
        }
    }

    fun pause() {
        control?.paused = true
        if (state == DlState.DOWNLOADING) {
            state = DlState.PAUSED
            statusText = "Paused. Tap RESUME to continue."
            speedBps = 0
            emit()
        }
    }

    fun resume() {
        control?.paused = false
        if (state == DlState.PAUSED) {
            state = DlState.DOWNLOADING
            statusText = "Downloading... ($activeLabel)"
            lastTime = System.currentTimeMillis()
            emit()
        }
    }

    fun stop() {
        control?.cancelled = true
        control?.paused = false
    }

    private fun saveToMediaStore(file: File, name: String, mime: String, isAudio: Boolean): Uri {
        val collection = if (isAudio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val folder = if (isAudio) {
            Environment.DIRECTORY_MUSIC + "/NPRO YouTube Downloader"
        } else {
            Environment.DIRECTORY_MOVIES + "/NPRO YouTube Downloader"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: throw Exception("Cannot save to phone storage.")
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: throw Exception("Cannot open saved file.")
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
        } catch (e: Exception) {
            try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
        return uri
    }

    private fun querySize(uri: Uri): Long {
        return try {
            context.contentResolver.query(
                uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    // ---------------- notifications ----------------
    private fun notificationManager(): NotificationManager? {
        if (!settings.notifications) return null
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    "downloads", "Downloads", NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        return nm
    }

    private fun notifyProgress(title: String) {
        val now = System.currentTimeMillis()
        if (now - lastNotifyAt < 1000) return
        lastNotifyAt = now
        val nm = notificationManager() ?: return
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            android.app.Notification.Builder(context, "downloads")
        } else {
            @Suppress("DEPRECATION") android.app.Notification.Builder(context)
        }
        val n = builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("NPRO YouTube Downloader")
            .setContentText("$percent% - $title")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .build()
        try { nm.notify(1001, n) } catch (_: Exception) {}
    }

    private fun notifyDone(title: String, fileName: String) {
        val nm = notificationManager() ?: return
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            android.app.Notification.Builder(context, "downloads")
        } else {
            @Suppress("DEPRECATION") android.app.Notification.Builder(context)
        }
        val n = builder
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download done")
            .setContentText(fileName)
            .setAutoCancel(true)
            .build()
        try { nm.notify(1001, n) } catch (_: Exception) {}
    }

    private fun cancelNotification() {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(1001)
        } catch (_: Exception) {}
    }
}
