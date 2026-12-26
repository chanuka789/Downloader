package com.chanuka.fitch.engine

/** yt-dlp's YouTube settings, in one place (yt-dlp keeps only the last --extractor-args for a site). */
object YtDlpArgs {
    /**
     * youtubedl-android always passes "--ffmpeg-location", but Fitch has no FFmpeg. The yt-dlp inside the app
     * (2025.11.12) then believes FFmpeg is there, tries to join video and sound with it and stops with
     * "'NoneType' object has no attribute 'lower'". The last value wins, and commands come after options,
     * so this empty one makes yt-dlp leave the two files for [com.chanuka.fitch.storage.Merger].
     */
    val NO_FFMPEG = listOf("--ffmpeg-location", "")

    fun youtube(site: Site, fast: Boolean, dashy: Boolean): String? {
        if (site != Site.YOUTUBE) return null
        val parts = buildList {
            if (fast) { add("player_client=visionos"); add("player_skip=webpage,configs") }
            if (dashy) add("formats=dashy")
        }
        return if (parts.isEmpty()) null else "youtube:" + parts.joinToString(";")
    }

    /** A fast read is good enough when it has 720p or better (or any video when the clip is small) and sound. */
    fun fastIsEnough(p: Preview): Boolean {
        val best = p.videoOptions.maxOfOrNull { it.height } ?: return false
        return p.hasAudio && p.audioOptions.isNotEmpty() && best >= 720
    }
}
