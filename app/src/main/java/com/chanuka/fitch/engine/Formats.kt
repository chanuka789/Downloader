package com.chanuka.fitch.engine

/**
 * The yt-dlp options for one download, as a flat list (option, value or null).
 * Kept apart from Android so it can be tested.
 */
object Formats {
    fun options(r: DownloadRequest, outDir: String, cookieFile: String?, userAgent: String?, infoJson: String? = null): List<Pair<String, String?>> {
        val o = mutableListOf<Pair<String, String?>>()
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
        if (r.mode == "AUDIO") {
            o += "-f" to "ba/b"
            o += "-x" to null
            o += "--audio-format" to r.audioFormat.lowercase()
            o += "--audio-quality" to "${r.bitrate}K"
            o += "--embed-metadata" to null
            if (r.audioFormat != "OPUS") {
                o += "--embed-thumbnail" to null
                o += "--convert-thumbnails" to "jpg"
            }
        } else {
            val h = r.height
            val limit = if (h > 0) "[height<=$h]" else ""
            o += "-f" to "bv*$limit+ba/b$limit/bv*+ba/b"
            val prefer = when (r.container) {
                "WEBM" -> "vcodec:vp9,acodec:opus"
                "MKV" -> "vcodec,acodec"
                else -> "vcodec:h264,acodec:m4a"
            }
            o += "-S" to (if (h > 0) "res:$h,$prefer" else prefer)
            o += "--merge-output-format" to r.container.lowercase()
            o += "--embed-metadata" to null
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
        return total to speed
    }
}
