package com.chanuka.fitch.engine

import kotlinx.serialization.Serializable

/**
 * One quality you can pick for a video, with its estimated file size. [height] is the short side
 * (a 1080×1920 reel is "1080p"). [mp4] and [webm] are the exact yt-dlp formats for this quality.
 */
@Serializable
data class VideoOption(val height: Int, val sizeBytes: Long?, val detail: String, val mp4: String? = null, val webm: String? = null)

/** One quality of a direct video: [audioUrl] is set when the sound is a separate file (DASH). [height] is the short side. */
@Serializable
data class VideoVariant(val height: Int, val url: String, val audioUrl: String? = null, val codec: String? = null)

/** One audio choice: the site's own file in this format (nothing is re-encoded). */
@Serializable
data class AudioOption(val format: String, val kbps: Int?, val sizeBytes: Long?)

/** One photo or video in a post, carousel, album or story, with a direct file link. */
@Serializable
data class MediaItem(
    val url: String,
    val isVideo: Boolean,
    val thumb: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Double? = null,
    val takenAt: Long? = null,
    val id: String? = null,
    /** Every quality of a video, best first. Empty for photos and single-quality videos. */
    val variants: List<VideoVariant> = emptyList(),
)

/** The variant of [item] for a chosen quality: the best one no bigger than [height] (0 = best). */
fun MediaItem.variantFor(height: Int): VideoVariant? {
    if (variants.isEmpty()) return null
    if (height <= 0) return variants.first()
    return variants.firstOrNull { it.height <= height + 8 } ?: variants.last()
}

/**
 * The option to start with for a wanted quality: that height or the nearest lower one, else the lowest there is.
 * Height 0 (a file whose size the site doesn't tell) is used only when there is nothing else.
 */
fun List<VideoOption>.heightFor(wanted: Int): Int {
    val known = filter { it.height > 0 }
    return (known.firstOrNull { it.height <= wanted } ?: known.lastOrNull())?.height ?: 0
}

enum class EngineKind { YTDLP, DIRECT }

/** What Fitch found behind a link, shown in the popup. */
data class Preview(
    val url: String,
    val site: Site,
    val title: String,
    val author: String?,
    val thumbnail: String?,
    val durationSec: Double?,
    val engine: EngineKind,
    val videoOptions: List<VideoOption> = emptyList(),
    val hasAudio: Boolean = true,
    val items: List<MediaItem> = emptyList(),
    /** Items ticked when the popup opens (for a story link: only that story). */
    val preselected: Set<Int> = items.indices.toSet(),
    val kindLine: String = "",
    val usedSignIn: Boolean = false,
    val privateAccount: Boolean = false,
    /** What yt-dlp found, saved so the download doesn't ask the site again (faster start). */
    val infoJson: String? = null,
    val audioOptions: List<AudioOption> = emptyList(),
    /** Something the popup must say (like "only this story could be read"), with details for Show details. */
    val notice: String? = null,
    val noticeDetail: String? = null,
    val subtitles: List<SubtitleOption> = emptyList(),
)

/** One subtitle language; [key] is what [DownloadRequest.subs] takes. */
data class SubtitleOption(val key: String, val label: String)

/** A YouTube playlist: its videos, to tick. */
data class Playlist(val title: String, val videos: List<PlaylistVideo>)
data class PlaylistVideo(val url: String, val title: String, val thumbnail: String?, val durationSec: Double?)

enum class Mode { VIDEO, AUDIO, PHOTO }

/** Everything a download needs, stored with the job so it can run in the background. */
@Serializable
data class DownloadRequest(
    val url: String,
    val site: Site,
    val title: String,
    val thumbnail: String? = null,
    val engine: String,              // "YTDLP", "DIRECT", or "AUTO" (read the link first, then the usual choice)
    val mode: String = "VIDEO",      // VIDEO or AUDIO for yt-dlp
    val height: Int = 1080,
    val container: String = "MP4",   // MP4, WEBM, MKV
    val audioFormat: String = "MP3", // MP3, M4A, OPUS
    val bitrate: Int = 320,
    val items: List<MediaItem> = emptyList(),
    val author: String? = null,
    val useSignIn: Boolean = false,
    val infoJson: String? = null,
    val turbo: Boolean = true,
    /** The exact yt-dlp format picked in the popup (like "137+140"); the general rule is the fallback. */
    val formatId: String? = null,
    /** Subtitles to save next to the video: a language code, or "auto:" and a code for the automatic ones. */
    val subs: String? = null,
)

/** Why a link couldn't be read, in words for the popup. */
sealed class ReadProblem(message: String, val detail: String? = null) : Exception(message) {
    class SignInNeeded(val site: Site, why: String, detail: String? = null) : ReadProblem(why, detail)
    class NothingFound(why: String, detail: String? = null) : ReadProblem(why, detail)
    class Offline(detail: String? = null) : ReadProblem("No internet connection. Check your Wi-Fi or mobile data.", detail)
    class Failed(why: String, detail: String? = null) : ReadProblem(why, detail)
}
