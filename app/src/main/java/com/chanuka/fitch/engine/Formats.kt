package com.chanuka.fitch.engine

/**
 * The yt-dlp options for one download, as a flat list (option, value or null).
 * Kept apart from Android so it can be tested.
 */
object Formats {
    fun options(r: DownloadRequest, outDir: String, cookieFile: String?, userAgent: String?, infoJson: String? = null, cacheDir: String? = null): List<Pair<String, String?>> {
        val o = mutableListOf<Pair<String, String?>>()
        if (cacheDir != null) o += "--cache-dir" to cacheDir
        // Turbo: aria2c opens 16 connections per file (yt-dlp falls back to its own downloader where aria2c can't help).
        if (r.turbo) o += "--downloader" to "libaria2c.so"
        // Reuse what the popup already read: no second, slow visit to the site.
        if (infoJson != null) o += "--load-info-json" to infoJson
        // Download up to 8 parts at the same time.
        o += "--concurrent-fragments" to "8"
        o += "--no-playlist" to null
        o += "--no-mtime" to null
        o += "--newline" to null
        o += "-P" to outDir
        o += "-o" to "%(title).80B [%(id)s].%(ext)s"
        o += "--retries" to "3"
        o += "--socket-timeout" to "20"
        if (cookieFile != null) o += "--cookies" to cookieFile
        if (userAgent != null) o += "--add-header" to "User-Agent:$userAgent"
        // No FFmpeg in the app: yt-dlp saves video and audio as separate files and Fitch joins them with Android's own tools.
        o += "--fixup" to "never"
        o += "--no-abort-on-error" to null
        if (r.subs != null && r.mode != "AUDIO") {
            val auto = r.subs.startsWith("auto:")
            o += (if (auto) "--write-auto-subs" else "--write-subs") to null
            o += "--sub-langs" to r.subs.removePrefix("auto:")
            o += "--sub-format" to "srt/vtt/best"
            // Missing subtitles must not stop the video.
            o += "--ignore-errors" to null
        }
        if (r.mode == "AUDIO") {
            // The site's own audio, not re-encoded: M4A (AAC) or Opus.
            o += "-f" to if (r.audioFormat == "OPUS") "ba[acodec=opus]/ba[ext=webm]/ba/b" else "ba[ext=m4a]/ba[acodec^=mp4a]/ba/b"
        } else {
            val h = r.height
            // No [height<=…] filter here: "height" is the long side of a tall video (a 1080×1920 reel has height 1920),
            // so it threw away the real 1080p and kept a small file. "-S res:h" sorts by the short side instead.
            val general = if (r.container == "WEBM") {
                "bv*[ext=webm]+ba[ext=webm]/b[ext=webm]/bv*[vcodec^=avc1]+ba[ext=m4a]/bv*[vcodec~='^(hev|hvc)']+ba[ext=m4a]/b"
            } else {
                // MP4 needs H.264 (or H.265) + AAC. YouTube has no H.264 above 1080p, so higher qualities come as WEBM (VP9 + Opus).
                "bv*[vcodec^=avc1]+ba[ext=m4a]/bv*[vcodec~='^(hev|hvc)']+ba[ext=m4a]/b[ext=mp4]/bv*[ext=webm]+ba[ext=webm]/b"
            }
            // The exact format picked in the popup comes first, so the saved file is the quality you chose.
            o += "-f" to (r.formatId?.takeIf { it.isNotBlank() }?.let { "$it/$general" } ?: general)
            o += "-S" to (if (h > 0) "res:$h" else "res")
        }
        return o
    }

    /** Reads "[download]  45.3% of ~ 148.21MiB at  4.10MiB/s ETA 00:14" into total bytes and a speed text. */
    fun parseProgressLine(line: String): Pair<Long?, String?> {
        val total = Regex("""of\s+~?\s*([\d.]+)\s*([KMG]i?B)""").find(line)?.let { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: return@let null
            val mult = when (m.groupValues[2].first()) { 'K' -> 1024.0; 'M' -> 1024.0 * 1024; 'G' -> 1024.0 * 1024 * 1024; else -> 1.0 }
            (n * mult).toLong()
        }
        val speed = Regex("""at\s+([\d.]+)\s*([KMG])i?B/s""").find(line)?.let { "${it.groupValues[1]} ${it.groupValues[2]}B/s" }
        if (total != null || speed != null) return total to speed
        // aria2c: "[#2089b0 400.0KiB/33.2MiB(1%) CN:16 DL:4.1MiB ETA:9s]"
        val a = Regex("""\[#\w+\s+[\d.]+[KMG]?i?B/([\d.]+)([KMG])i?B\(\d+%\).*?DL:([\d.]+)([KMG])i?B""").find(line) ?: return null to null
        val mult = when (a.groupValues[2]) { "K" -> 1024.0; "M" -> 1024.0 * 1024; "G" -> 1024.0 * 1024 * 1024; else -> 1.0 }
        return (a.groupValues[1].toDouble() * mult).toLong() to "${a.groupValues[3]} ${a.groupValues[4]}B/s"
    }
}
