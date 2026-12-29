package com.npro.youtubedownloader.utils

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

object Muxer {

    /** Merge separate video + audio files into one MP4 (no re-encode). */
    fun muxMp4(videoFile: File, audioFile: File, outFile: File, webm: Boolean = false) {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)
            val vTrack = selectTrack(vExt, "video/")
            val aTrack = selectTrack(aExt, "audio/")
            if (vTrack < 0 || aTrack < 0) throw Exception("Merge failed: track missing")
            vExt.selectTrack(vTrack)
            aExt.selectTrack(aTrack)
            muxer = MediaMuxer(
                outFile.absolutePath,
                if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )
            val vOut = muxer.addTrack(vExt.getTrackFormat(vTrack))
            val aOut = muxer.addTrack(aExt.getTrackFormat(aTrack))
            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var vDone = false
            var aDone = false
            while (!vDone || !aDone) {
                val vTime = if (vDone) Long.MAX_VALUE else vExt.sampleTime
                val aTime = if (aDone) Long.MAX_VALUE else aExt.sampleTime
                if (vTime < 0 && aTime < 0) break
                if (vTime <= aTime) {
                    if (!writeSample(vExt, muxer, vOut, buffer, info)) vDone = true
                } else {
                    if (!writeSample(aExt, muxer, aOut, buffer, info)) aDone = true
                }
            }
            muxer.stop()
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            vExt.release()
            aExt.release()
        }
    }

    /** Put a single audio track into an .m4a container (no re-encode). */
    fun extractM4a(audioFile: File, outFile: File) {
        val ext = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ext.setDataSource(audioFile.absolutePath)
            val track = selectTrack(ext, "audio/")
            if (track < 0) throw Exception("Audio track missing")
            ext.selectTrack(track)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val out = muxer.addTrack(ext.getTrackFormat(track))
            muxer.start()
            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()
            while (writeSample(ext, muxer, out, buffer, info)) { /* until EOF */ }
            muxer.stop()
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            ext.release()
        }
    }

    private fun selectTrack(ext: MediaExtractor, prefix: String): Int {
        for (i in 0 until ext.trackCount) {
            val mime = ext.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun writeSample(
        ext: MediaExtractor, muxer: MediaMuxer, outTrack: Int,
        buffer: ByteBuffer, info: MediaCodec.BufferInfo
    ): Boolean {
        buffer.clear()
        val size = ext.readSampleData(buffer, 0)
        if (size < 0) return false
        info.offset = 0
        info.size = size
        info.presentationTimeUs = ext.sampleTime.coerceAtLeast(0)
        info.flags = if (ext.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
            MediaCodec.BUFFER_FLAG_KEY_FRAME
        } else 0
        muxer.writeSampleData(outTrack, buffer, info)
        ext.advance()
        return true
    }

    fun hasMp3Encoder(): Boolean {
        return try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals("audio/mpeg", true) }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Transcode AAC audio to real MP3 when the phone has an MP3 encoder.
     * Throws when unavailable so the caller can honestly fall back to M4A.
     */
    fun transcodeToMp3(audioFile: File, outFile: File) {
        if (!hasMp3Encoder()) throw Exception("No MP3 encoder on this phone")
        val ext = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        try {
            ext.setDataSource(audioFile.absolutePath)
            val track = selectTrack(ext, "audio/")
            if (track < 0) throw Exception("Audio track missing")
            ext.selectTrack(track)
            val inFormat = ext.getTrackFormat(track)
            val sampleRate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            val outFormat = MediaFormat.createAudioFormat("audio/mpeg", sampleRate, channels)
            outFormat.setInteger(MediaFormat.KEY_BIT_RATE, 192000)
            outFormat.setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC
            )
            encoder = MediaCodec.createEncoderByType("audio/mpeg")
            encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            outFile.outputStream().buffered().use { out ->
                while (!encoderDone) {
                    if (!inputDone) {
                        val idx = decoder.dequeueInputBuffer(10000)
                        if (idx >= 0) {
                            val buf = decoder.getInputBuffer(idx)!!
                            buf.clear()
                            val size = ext.readSampleData(buf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(
                                    idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(idx, 0, size, ext.sampleTime, 0)
                                ext.advance()
                            }
                        }
                    }
                    if (!decoderDone) {
                        val idx = decoder.dequeueOutputBuffer(decInfo, 10000)
                        if (idx >= 0) {
                            val pcm = decoder.getOutputBuffer(idx)
                            if (decInfo.size > 0 && pcm != null) {
                                pcm.position(decInfo.offset)
                                pcm.limit(decInfo.offset + decInfo.size)
                                feedEncoder(encoder, pcm, decInfo.presentationTimeUs, false)
                            }
                            decoder.releaseOutputBuffer(idx, false)
                            if (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                decoderDone = true
                                feedEncoder(encoder, null, 0, true)
                            }
                        }
                    }
                    var encIdx = encoder.dequeueOutputBuffer(encInfo, 10000)
                    while (encIdx >= 0) {
                        val encoded = encoder.getOutputBuffer(encIdx)
                        if (encInfo.size > 0 && encoded != null) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            val bytes = ByteArray(encInfo.size)
                            encoded.get(bytes)
                            out.write(bytes)
                        }
                        encoder.releaseOutputBuffer(encIdx, false)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encoderDone = true
                            break
                        }
                        encIdx = encoder.dequeueOutputBuffer(encInfo, 0)
                    }
                }
            }
            if (outFile.length() < 1024) throw Exception("MP3 encode produced empty file")
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            ext.release()
        }
    }

    private fun feedEncoder(
        encoder: MediaCodec, pcm: ByteBuffer?, ptsUs: Long, endOfStream: Boolean
    ) {
        var remaining = pcm
        while (true) {
            val idx = encoder.dequeueInputBuffer(10000)
            if (idx < 0) {
                if (remaining == null || !remaining.hasRemaining()) return
                continue
            }
            val buf = encoder.getInputBuffer(idx)!!
            buf.clear()
            var written = 0
            if (remaining != null && remaining.hasRemaining()) {
                written = minOf(buf.capacity(), remaining.remaining())
                val slice = remaining.slice()
                slice.limit(written)
                buf.put(slice)
                remaining.position(remaining.position() + written)
            }
            val flags = if (endOfStream && (remaining == null || !remaining.hasRemaining())) {
                MediaCodec.BUFFER_FLAG_END_OF_STREAM
            } else 0
            encoder.queueInputBuffer(idx, 0, written, ptsUs, flags)
            if (remaining == null || !remaining.hasRemaining()) return
        }
    }
}
