package com.chanuka.fitch.engine

import kotlinx.serialization.Serializable

/** One quality you can pick for a video, with its estimated file size. */
@Serializable
data class VideoOption(val height: Int, val sizeBytes: Long?, val detail: String)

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
)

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
)

enum class Mode { VIDEO, AUDIO, PHOTO }

/** Everything a download needs, stored with the job so it can run in the background. */
@Serializable
data class DownloadRequest(
    val url: String,
    val site: Site,
    val title: String,
    val thumbnail: String? = null,
    val engine: String,              // "YTDLP" or "DIRECT"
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
)

/** Why a link couldn't be read, in words for the popup. */
sealed class ReadProblem(message: String, val detail: String? = null) : Exception(message) {
    class SignInNeeded(val site: Site, why: String, detail: String? = null) : ReadProblem(why, detail)
    class NothingFound(why: String, detail: String? = null) : ReadProblem(why, detail)
    class Offline(detail: String? = null) : ReadProblem("No internet connection. Check your Wi-Fi or mobile data.", detail)
    class Failed(why: String, detail: String? = null) : ReadProblem(why, detail)
}
