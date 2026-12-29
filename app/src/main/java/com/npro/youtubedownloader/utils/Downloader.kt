package com.npro.youtubedownloader.utils

import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class DownloadControl {
    @Volatile var paused: Boolean = false
    @Volatile var cancelled: Boolean = false

    fun awaitWhilePaused() {
        while (paused && !cancelled) Thread.sleep(200)
        if (cancelled) throw InterruptedException("cancelled")
    }
}

/**
 * Parallel ranged downloader (YouTube throttles a single connection hard),
 * with real pause/resume and cancel. Falls back to single-stream when the
 * server ignores Range. Progress callback receives bytes done for this file.
 */
object Downloader {
    private const val CHUNK = 4L * 1024 * 1024
    private const val CONNECTIONS = 8

    fun download(
        url: String,
        dest: File,
        knownSize: Long,
        userAgent: String,
        control: DownloadControl,
        onProgress: (Long) -> Unit,
        headers: Map<String, String> = emptyMap()
    ): Long {
        val total = if (knownSize > 0) knownSize else probeSize(url, userAgent, headers)
        if (total <= 0) return singleStream(url, dest, userAgent, control, headers, onProgress)

        val chunkCount = ((total + CHUNK - 1) / CHUNK).toInt()
        RandomAccessFile(dest, "rw").use { it.setLength(total) }
        val downloaded = AtomicLong(0)
        val nextIndex = AtomicInteger(0)
        val error = AtomicReference<Exception?>(null)
        val rangeIgnored = AtomicReference(false)
        val live = java.util.Collections.synchronizedSet(HashSet<HttpURLConnection>())
        val workers = minOf(CONNECTIONS, chunkCount)
        val pool = Executors.newFixedThreadPool(workers)
        val futures = (0 until workers).map {
            pool.submit {
                val raf = RandomAccessFile(dest, "rw")
                try {
                    while (true) {
                        if (control.cancelled || error.get() != null || rangeIgnored.get()) break
                        control.awaitWhilePaused()
                        val idx = nextIndex.getAndIncrement()
                        if (idx >= chunkCount) break
                        val start = idx * CHUNK
                        val end = minOf(total - 1, start + CHUNK - 1)
                        var got = 0L
                        var attempt = 0
                        while (true) {
                            try {
                                control.awaitWhilePaused()
                                val from = start + got
                                val conn = Http.open(
                                    url, userAgent,
                                    headers + ("Range" to "bytes=$from-$end"),
                                    readTimeoutMs = 60000
                                )
                                live.add(conn)
                                try {
                                    val code = conn.responseCode
                                    if (code == 200 && chunkCount > 1) {
                                        rangeIgnored.set(true)
                                        break
                                    }
                                    if (code != 206 && code != 200) {
                                        throw Exception("HTTP $code from video server")
                                    }
                                    val buf = ByteArray(256 * 1024)
                                    conn.inputStream.use { input ->
                                        while (true) {
                                            if (control.cancelled) throw InterruptedException("cancelled")
                                            control.awaitWhilePaused()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            synchronized(raf) {
                                                raf.seek(from + got)
                                                raf.write(buf, 0, n)
                                            }
                                            got += n
                                            onProgress(downloaded.addAndGet(n.toLong()))
                                        }
                                    }
                                } finally {
                                    live.remove(conn)
                                    conn.disconnect()
                                }
                                if (rangeIgnored.get()) break
                                if (start + got > end) break
                                throw Exception("chunk ended early")
                            } catch (e: InterruptedException) {
                                throw e
                            } catch (e: Exception) {
                                if (control.cancelled) throw InterruptedException("cancelled")
                                attempt++
                                if (attempt >= 4) {
                                    error.compareAndSet(null, e)
                                    break
                                }
                                Thread.sleep(1000L * attempt)
                            }
                        }
                    }
                } catch (_: InterruptedException) {
                    // cancel: caller reports it
                } finally {
                    try { raf.close() } catch (_: Exception) {}
                }
            }
        }
        try {
            while (futures.any { !it.isDone }) {
                Thread.sleep(300)
                if (control.cancelled) {
                    synchronized(live) { live.forEach { try { it.disconnect() } catch (_: Exception) {} } }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        if (control.cancelled) throw InterruptedException("cancelled")
        if (rangeIgnored.get()) {
            return singleStream(url, dest, userAgent, control, headers, onProgress)
        }
        error.get()?.let { throw it }
        if (downloaded.get() < total) {
            throw Exception("Download incomplete (${Format.bytes(downloaded.get())} / ${Format.bytes(total)}). Try again.")
        }
        onProgress(total)
        return total
    }

    fun probeSize(
        url: String, userAgent: String,
        headers: Map<String, String> = emptyMap()
    ): Long {
        return try {
            val conn = Http.open(url, userAgent, headers + ("Range" to "bytes=0-0"))
            try {
                when (conn.responseCode) {
                    206 -> (conn.getHeaderField("Content-Range") ?: "")
                        .substringAfter('/').toLongOrNull() ?: 0L
                    in 200..299 -> conn.contentLengthLong
                    else -> 0L
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun singleStream(
        url: String, dest: File, userAgent: String,
        control: DownloadControl, headers: Map<String, String>,
        onProgress: (Long) -> Unit
    ): Long {
        val conn = Http.open(url, userAgent, headers, readTimeoutMs = 60000)
        try {
            if (conn.responseCode !in 200..299) {
                throw Exception("HTTP ${conn.responseCode} from video server")
            }
            var got = 0L
            val buf = ByteArray(256 * 1024)
            dest.outputStream().use { out ->
                conn.inputStream.use { input ->
                    while (true) {
                        if (control.cancelled) throw InterruptedException("cancelled")
                        control.awaitWhilePaused()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        onProgress(got)
                    }
                }
            }
            return got
        } finally {
            conn.disconnect()
        }
    }
}
