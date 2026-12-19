package com.chanuka.fitch.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** Reads the JSON that `yt-dlp -J` prints and turns it into what the popup shows. */
object YtDlpJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Standard heights offered as chips; others (like 1088) are folded into the nearest below. */
    private val standard = listOf(4320, 2160, 1440, 1080, 720, 480, 360, 240, 144)

    fun parse(text: String, url: String, site: Site): Preview {
        // yt-dlp may print warnings before the JSON line.
        val start = Regex("""(?m)^\s*\{""").find(text)?.range?.first ?: throw ReadProblem.NothingFound("Nothing to download was found in this link.")
        val root = runCatching { json.parseToJsonElement(text.substring(start).trim()).jsonObject }
            .getOrElse { throw ReadProblem.NothingFound("Nothing to download was found in this link.") }
        // Instagram and Facebook posts can be photos or several items: list them for the item picker.
        if (site == Site.INSTAGRAM || site == Site.FACEBOOK) {
            val items = mediaItems(root)
            if (items.size > 1 || items.singleOrNull()?.isVideo == false) {
                val first = (root["entries"] as? JsonArray)?.firstOrNull() as? JsonObject ?: root
                val author = (root.str("uploader") ?: first.str("uploader") ?: root.str("channel") ?: first.str("channel"))
                return Preview(
                    url = url, site = site,
                    title = (first.str("description") ?: root.str("description") ?: first.str("title") ?: root.str("title"))
                        ?.lineSequence()?.firstOrNull()?.take(90)?.takeIf { it.isNotBlank() } ?: "${site.label} post",
                    author = author?.let { if (site == Site.INSTAGRAM && !it.startsWith("@") && !it.contains(' ')) "@$it" else it },
                    thumbnail = items.first().thumb ?: items.first().url, durationSec = null, engine = EngineKind.DIRECT, items = items,
                    kindLine = if (items.size > 1) "Post · ${items.size} items" else "Photo",
                )
            }
        }
        val entry = if (root.str("_type") == "playlist") root["entries"]?.let { (it as? JsonArray)?.firstOrNull()?.jsonObject } ?: root else root
        val duration = entry.num("duration")
        val formats = (entry["formats"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

        val audioOnly = formats.filter { it.str("vcodec") == "none" && it.str("acodec").let { a -> a != null && a != "none" } }
        val bestAudioSize = audioOnly.mapNotNull { sizeOf(it, duration) }.maxOrNull() ?: 0L
        val videos = formats.filter { (it.int("height") ?: 0) > 0 && it.str("vcodec") != "none" }

        val byHeight = linkedMapOf<Int, VideoOption>()
        for (h in standard) {
            val fits = videos.filter { bucket(it.int("height")!!) == h }
            if (fits.isEmpty()) continue
            val best = fits.maxBy { (it.num("tbr") ?: 0.0) }
            val hasOwnAudio = best.str("acodec").let { it != null && it != "none" }
            val size = sizeOf(best, duration)?.let { if (hasOwnAudio) it else it + bestAudioSize }
            val codec = codecName(best.str("vcodec"))
            byHeight[h] = VideoOption(h, size, detail = codec)
        }
        // Some sites give one file with no height info: still offer it as "Best".
        if (byHeight.isEmpty() && (entry.str("vcodec").let { it != null && it != "none" } || entry.int("height") != null)) {
            val h = entry.int("height") ?: 0
            byHeight[h] = VideoOption(h, sizeOf(entry, duration), detail = codecName(entry.str("vcodec")))
        }
        val hasAudio = audioOnly.isNotEmpty() || formats.any { it.str("acodec").let { a -> a != null && a != "none" } } ||
            entry.str("acodec").let { it != null && it != "none" }

        // Audio choices: the best M4A (AAC) and the best Opus file the site has.
        val audioOptions = buildList {
            audioOnly.filter { it.str("ext") == "m4a" || it.str("acodec")?.startsWith("mp4a") == true }.maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }
                ?.let { add(AudioOption("M4A", (it.num("abr") ?: it.num("tbr"))?.toInt(), sizeOf(it, duration))) }
            audioOnly.filter { it.str("acodec") == "opus" }.maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }
                ?.let { add(AudioOption("OPUS", (it.num("abr") ?: it.num("tbr"))?.toInt(), sizeOf(it, duration))) }
            if (isEmpty() && (audioOnly.isNotEmpty() || hasAudio)) add(AudioOption("M4A", null, audioOnly.mapNotNull { sizeOf(it, duration) }.maxOrNull()))
        }
        return Preview(
            audioOptions = audioOptions,
            url = url,
            site = site,
            title = entry.str("title")?.takeIf { it.isNotBlank() } ?: entry.str("description")?.take(80) ?: "Untitled",
            author = entry.str("uploader") ?: entry.str("channel") ?: entry.str("uploader_id"),
            thumbnail = entry.str("thumbnail") ?: (entry["thumbnails"] as? JsonArray)?.lastOrNull()?.jsonObject?.str("url"),
            durationSec = duration,
            engine = EngineKind.YTDLP,
            videoOptions = byHeight.values.toList(),
            hasAudio = hasAudio || byHeight.isEmpty(),
            kindLine = duration?.let { formatDuration(it) } ?: "",
        )
    }

    /**
     * Every photo and video in a post. yt-dlp lists a photo's full-size picture as its biggest
     * "thumbnail", and a video's file in "formats" (one that already has sound is preferred).
     */
    fun mediaItems(root: JsonObject): List<MediaItem> {
        val entries = (root["entries"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.takeIf { it.isNotEmpty() } ?: listOf(root)
        return entries.mapNotNull { e ->
            val thumb = (e["thumbnails"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.filter { it.str("url")?.startsWith("https://") == true }
                ?.maxByOrNull { (it.int("width") ?: 0) * (it.int("height") ?: 0) }
            val thumbUrl = thumb?.str("url") ?: e.str("thumbnail")
            val formats = (e["formats"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.filter { it.str("url")?.startsWith("https://") == true && it.str("vcodec") != "none" && it.str("ext") != "mhtml" && it.str("protocol").let { p -> p == null || p.startsWith("http") } }
                ?: emptyList()
            val video = formats.filter { it.str("acodec") != "none" }.maxByOrNull { (it.int("height") ?: 0) * 10000 + (it.int("width") ?: 0) }
                ?: formats.maxByOrNull { it.int("height") ?: 0 }
            when {
                video != null -> MediaItem(url = video.str("url")!!, isVideo = true, thumb = thumbUrl, width = video.int("width") ?: 0, height = video.int("height") ?: 0,
                    durationSec = e.num("duration"), takenAt = e.long("timestamp"), id = e.str("id"))
                thumbUrl != null && thumbUrl.startsWith("https://") -> MediaItem(url = thumbUrl, isVideo = false, thumb = thumbUrl,
                    width = thumb?.int("width") ?: 0, height = thumb?.int("height") ?: 0, takenAt = e.long("timestamp"), id = e.str("id"))
                else -> null
            }
        }
    }

    private fun bucket(h: Int): Int = standard.firstOrNull { h >= it - 8 } ?: 144

    internal fun sizeOf(f: JsonObject, duration: Double?): Long? =
        f.long("filesize") ?: f.long("filesize_approx") ?: run {
            val tbr = f.num("tbr") ?: return@run null
            val d = duration ?: return@run null
            (tbr * 1000 / 8 * d).toLong()
        }

    private fun codecName(v: String?): String = when {
        v == null -> "Video"
        v.startsWith("avc") || v.startsWith("h264") -> "H.264"
        v.startsWith("vp09") || v.startsWith("vp9") -> "VP9"
        v.startsWith("av01") -> "AV1"
        v.startsWith("hev") || v.startsWith("hvc") || v.startsWith("h265") -> "H.265"
        else -> v.substringBefore('.').uppercase()
    }

    fun formatDuration(sec: Double): String {
        val s = sec.toLong()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull ?: num(k)?.toInt()
    private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull ?: num(k)?.toLong()
}

/** "148 MB", "1.2 GB", "820 KB". */
fun sizeText(bytes: Long?): String {
    if (bytes == null || bytes <= 0) return "size unknown"
    val mb = bytes / 1_000_000.0
    return when {
        mb >= 1000 -> "%.1f GB".format(mb / 1000)
        mb >= 100 -> "%.0f MB".format(mb)
        mb >= 1 -> "%.1f MB".format(mb)
        else -> "%.0f KB".format(bytes / 1000.0)
    }
}

/** Audio file size for a bitrate in kbit/s. */
fun audioSize(kbps: Int, durationSec: Double?): Long? = durationSec?.let { (kbps * 1000 / 8 * it).toLong() }
