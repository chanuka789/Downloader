package com.chanuka.fitch.storage

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Joins a video-only file and an audio-only file with Android's own MediaMuxer, in place of FFmpeg.
 * H.264/H.265/AV1 + AAC → MP4. VP8/VP9 + Opus/Vorbis → WEBM. Opus audio alone → .opus (Ogg).
 * Nothing is re-encoded, so it's fast and the quality stays the same. The one exception: VP9/VP8 video
 * with AAC sound (how Facebook and Instagram send their sharpest videos) can't share a file as they are,
 * so the sound is converted to Opus (the video is untouched) and both are saved as WEBM.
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

    /** Stream-type videos arrive as raw transport data under an ".mp4" name, which galleries can't open well. */
    fun isRawStream(f: File): Boolean = runCatching {
        f.inputStream().use { s -> val b = ByteArray(189); s.read(b) == 189 && b[0] == 0x47.toByte() && b[188] == 0x47.toByte() }
    }.getOrDefault(false)

    /** Joins a video-only file and a sound-only file in whatever way Android can. */
    fun joinAny(video: File, audio: File, outBase: File): File {
        val t = tracks(video); val a = tracks(audio)
        if (containerFor(t.video, a.audio) != null) {
            runCatching { return join(listOf(video, audio), outBase) }.onFailure { if (!needsOpus(t.video, a.audio)) throw it }
        }
        if (needsOpus(t.video, a.audio)) return joinWebmWithOpus(video, audio, outBase)
        error("Android can't join ${t.video} with ${a.audio}")
    }

    /** VP9/VP8 video with sound WEBM can't hold (AAC): the sound has to become Opus. AV1 too, as a last try. */
    fun needsOpus(videoMime: String?, audioMime: String?): Boolean =
        videoMime in setOf(MediaFormat.MIMETYPE_VIDEO_VP8, MediaFormat.MIMETYPE_VIDEO_VP9) &&
            audioMime != null && audioMime !in setOf(MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_VORBIS)

    /** VP9 video as it is, plus the sound converted to Opus, in one WEBM file. */
    fun joinWebmWithOpus(video: File, audio: File, outBase: File): File {
        val opusData = File(outBase.parentFile, "${outBase.name}.opus.tmp")
        try {
            val opusFormat = toOpus(audio, opusData)
            val out = File(outBase.parentFile, "${outBase.name}.webm")
            val vex = MediaExtractor().apply { setDataSource(video.absolutePath) }
            try {
                val vTrack = (0 until vex.trackCount).first { vex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
                try {
                    val vOut = muxer.addTrack(vex.getTrackFormat(vTrack))
                    val aOut = muxer.addTrack(opusFormat)
                    muxer.start()
                    val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    vex.selectTrack(vTrack)
                    // Video and sound written in time order (the WEBM writer keeps everything else waiting in memory).
                    DataInputStream(opusData.inputStream().buffered()).use { inp ->
                        var aPts = -1L; var aBytes: ByteArray? = null
                        fun nextAudio() {
                            aBytes = null
                            if (inp.available() > 0) { aPts = inp.readLong(); aBytes = ByteArray(inp.readInt()).also { inp.readFully(it) } }
                        }
                        nextAudio()
                        var videoLeft = true
                        while (videoLeft || aBytes != null) {
                            val vPts = if (videoLeft) vex.sampleTime else -1L
                            if (videoLeft && vPts < 0) { videoLeft = false; continue }
                            val a = aBytes
                            if (a != null && (!videoLeft || aPts < vPts)) {
                                buffer.clear(); buffer.put(a); buffer.flip()
                                info.set(0, a.size, aPts, 0)
                                muxer.writeSampleData(aOut, buffer, info)
                                nextAudio()
                            } else {
                                buffer.clear()
                                val size = vex.readSampleData(buffer, 0)
                                if (size < 0) { videoLeft = false; continue }
                                info.set(0, size, vPts, if (vex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                                muxer.writeSampleData(vOut, buffer, info)
                                vex.advance()
                            }
                        }
                    }
                    muxer.stop()
                } finally {
                    runCatching { muxer.release() }
                }
            } finally {
                vex.release()
            }
            return out
        } finally {
            opusData.delete()
        }
    }

    /**
     * Decodes [audio] and encodes it as Opus (48 kHz, up to stereo, 128 kbit/s) into [dest] as
     * (time, size, bytes) records. Returns the encoder's format, which holds the Opus header WEBM needs.
     */
    private fun toOpus(audio: File, dest: File): MediaFormat {
        val ex = MediaExtractor().apply { setDataSource(audio.absolutePath) }
        val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val inFormat = ex.getTrackFormat(track)
        ex.selectTrack(track)
        val decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(inFormat, null, null, 0)
        decoder.start()
        var encoder: MediaCodec? = null
        var resampler: Resampler? = null
        var outFormat: MediaFormat? = null
        var framesIn = 0L
        val pending = ArrayDeque<ShortArray>()
        var pendingOffset = 0
        var decoderDone = false; var extractorDone = false; var encoderInputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            DataOutputStream(dest.outputStream().buffered()).use { out ->
                while (true) {
                    // 1. Compressed sound into the decoder.
                    if (!extractorDone) {
                        val i = decoder.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val buf = decoder.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) { decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); extractorDone = true }
                            else { decoder.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    // 2. Plain sound out of the decoder (the real rate and channels are known only now, for HE-AAC).
                    if (!decoderDone) {
                        val o = decoder.dequeueOutputBuffer(info, 5_000)
                        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || (o >= 0 && encoder == null)) {
                            val f = decoder.outputFormat
                            val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (encoder == null) {
                                resampler = Resampler(rate, 48_000, ch)
                                val enc = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, resampler.outChannels).apply {
                                    setInteger(MediaFormat.KEY_BIT_RATE, if (resampler.outChannels == 2) 128_000 else 64_000)
                                }
                                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply { configure(enc, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
                            }
                        }
                        if (o >= 0) {
                            if (info.size > 0) {
                                val buf = decoder.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                                buf.position(info.offset); buf.limit(info.offset + info.size)
                                val pcm = ShortArray(info.size / 2).also { buf.asShortBuffer().get(it) }
                                val res = resampler!!.process(pcm)
                                if (res.isNotEmpty()) pending.addLast(res)
                            }
                            decoder.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderDone = true
                        }
                    }
                    val enc = encoder ?: if (decoderDone) error("No sound was found to convert.") else continue
                    val ch = resampler!!.outChannels
                    // 3. Plain sound into the Opus encoder.
                    if (!encoderInputDone && (pending.isNotEmpty() || decoderDone)) {
                        val i = enc.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val buf = enc.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                            buf.clear()
                            val pts = framesIn * 1_000_000L / 48_000
                            if (pending.isEmpty()) {
                                enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); encoderInputDone = true
                            } else {
                                val sb = buf.asShortBuffer()
                                var written = 0
                                while (pending.isNotEmpty() && sb.remaining() >= ch) {
                                    val head = pending.first()
                                    val count = minOf(head.size - pendingOffset, sb.remaining() / ch * ch)
                                    sb.put(head, pendingOffset, count)
                                    written += count; pendingOffset += count
                                    if (pendingOffset >= head.size) { pending.removeFirst(); pendingOffset = 0 }
                                }
                                enc.queueInputBuffer(i, 0, written * 2, pts, 0)
                                framesIn += written / ch
                            }
                        }
                    }
                    // 4. Opus out of the encoder, into the temporary file.
                    val o = enc.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outFormat = enc.outputFormat
                    else if (o >= 0) {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (info.size > 0 && !config) {
                            val buf = enc.getOutputBuffer(o)!!
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size).also { buf.get(it) }
                            out.writeLong(info.presentationTimeUs); out.writeInt(bytes.size); out.write(bytes)
                        }
                        enc.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { decoder.stop() }; runCatching { decoder.release() }
            encoder?.let { e -> runCatching { e.stop() }; runCatching { e.release() } }
            ex.release()
        }
        return outFormat ?: encoder?.let { runCatching { it.outputFormat }.getOrNull() } ?: error("The Opus encoder gave no format.")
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
