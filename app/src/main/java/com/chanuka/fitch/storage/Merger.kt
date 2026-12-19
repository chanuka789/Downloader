package com.chanuka.fitch.storage

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Joins a video-only file and an audio-only file with Android's own MediaMuxer, in place of FFmpeg.
 * H.264/H.265/AV1 + AAC → MP4. VP8/VP9 + Opus/Vorbis → WEBM. Opus audio alone → .opus (Ogg).
 * Nothing is re-encoded, so it's fast and the quality stays the same.
 */
object Merger {
    data class Tracks(val video: String?, val audio: String?)

    fun tracks(file: File): Tracks {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            var v: String? = null; var a: String? = null
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && v == null) v = mime
                if (mime.startsWith("audio/") && a == null) a = mime
            }
            Tracks(v, a)
        } catch (e: Exception) {
            Tracks(null, null)
        } finally {
            ex.release()
        }
    }

    /** The container that can hold these codecs, or null when MediaMuxer can't join them. */
    fun containerFor(videoMime: String?, audioMime: String?): Pair<Int, String>? {
        val mp4Video = videoMime in setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, "video/av01")
        val webmVideo = videoMime in setOf(MediaFormat.MIMETYPE_VIDEO_VP8, MediaFormat.MIMETYPE_VIDEO_VP9)
        val aac = audioMime == MediaFormat.MIMETYPE_AUDIO_AAC
        val webmAudio = audioMime in setOf(MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_VORBIS)
        return when {
            videoMime == null && audioMime == MediaFormat.MIMETYPE_AUDIO_OPUS -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG to "opus"
            mp4Video && (aac || audioMime == null) -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "mp4"
            webmVideo && (webmAudio || audioMime == null) -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM to "webm"
            else -> null
        }
    }

    /** Copies the tracks of [inputs] (first video, first audio) into one new file. Returns it. */
    fun join(inputs: List<File>, outBase: File): File {
        val extractors = mutableListOf<Pair<MediaExtractor, Int>>()
        var videoMime: String? = null; var audioMime: String? = null
        try {
            for (f in inputs) {
                val ex = MediaExtractor().apply { setDataSource(f.absolutePath) }
                for (i in 0 until ex.trackCount) {
                    val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoMime == null) { videoMime = mime; extractors += ex to i }
                    else if (mime.startsWith("audio/") && audioMime == null) { audioMime = mime; extractors += ex to i }
                }
            }
            val (format, ext) = containerFor(videoMime, audioMime) ?: error("Android can't join $videoMime with $audioMime")
            val out = File(outBase.parentFile, "${outBase.name}.$ext")
            val muxer = MediaMuxer(out.absolutePath, format)
            try {
                val mapping = extractors.map { (ex, track) -> Triple(ex, track, muxer.addTrack(ex.getTrackFormat(track))) }
                muxer.start()
                val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                for ((ex, track, outTrack) in mapping) {
                    ex.selectTrack(track)
                    ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    while (true) {
                        buffer.clear()
                        val size = ex.readSampleData(buffer, 0)
                        if (size < 0) break
                        info.set(0, size, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(outTrack, buffer, info)
                        ex.advance()
                    }
                    ex.unselectTrack(track)
                }
                muxer.stop()
            } finally {
                runCatching { muxer.release() }
            }
            return out
        } finally {
            extractors.map { it.first }.distinct().forEach { runCatching { it.release() } }
        }
    }
}
