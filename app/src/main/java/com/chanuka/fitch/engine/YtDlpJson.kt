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

    /** [av1Mp4]: this phone can put AV1 video in an MP4 (Android 14 and newer). */
    fun parse(text: String, url: String, site: Site, av1Mp4: Boolean = false): Preview {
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
        val videos = formats.filter { (it.int("height") ?: 0) > 0 && it.str("vcodec") != "none" && it.str("ext") != "mhtml" }
        val bestAac = audioOnly.filter { isAac(it) }.maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }
        val bestOpus = audioOnly.filter { isWebmAudio(it) }.maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }

        val byHeight = linkedMapOf<Int, VideoOption>()
        for (h in standard) {
            val fits = videos.filter { bucket(quality(it)) == h }
            if (fits.isEmpty()) continue
            val best = fits.maxBy { (it.num("tbr") ?: 0.0) }
            // The exact files for this quality. MP4: H.264/H.265 + AAC. WEBM: VP9 + Opus. Facebook and Instagram
            // send their sharpest videos only as VP9 or AV1 with AAC sound: VP9 is saved as WEBM with the sound
            // converted to Opus, AV1 as MP4 where the phone can (Android 14+).
            val mp4Pair = pick(fits, bestAac) { isMp4Video(it) }
            val vp9Pair = pick(fits, bestOpus) { isWebmVideo(it) } ?: pick(fits, bestAac) { isWebmVideo(it) && (it.str("ext") != "mp4" || PhoneCan.vp9Mp4) }
            val av1Pair = if (av1Mp4) pick(fits, bestAac) { it.str("vcodec")?.startsWith("av01") == true } else null
            val mp4 = mp4Pair ?: av1Pair ?: vp9Pair
            val webm = vp9Pair ?: mp4
            val chosen = mp4
            val video = chosen?.first ?: best
            val audio = chosen?.second
            val hasOwnAudio = video.str("acodec").let { it != null && it != "none" }
            val size = sizeOf(video, duration)?.let { v -> if (hasOwnAudio) v else v + (audio?.let { sizeOf(it, duration) } ?: bestAudioSize) }
            byHeight[h] = VideoOption(h, size, detail = codecName(video.str("vcodec")), mp4 = mp4?.let(::selector), webm = webm?.let(::selector))
        }
        // Qualities that can't be saved as one file (like VP9 video with only AAC sound) are left out when others can.
        val reachable = byHeight.filterValues { it.mp4 != null }
        if (reachable.isNotEmpty() && reachable.size < byHeight.size) byHeight.keys.retainAll(reachable.keys)
        // Some sites (Facebook's "hd"/"sd" files) give videos with no size info: still offer the best one as "Best".
        if (byHeight.isEmpty() || reachable.isEmpty() && formats.any { it.str("vcodec") != "none" && it.int("height") == null && it.str("url") != null }) {
            byHeight.clear()
            val plain = formats.filter { it.str("vcodec") != "none" && it.str("ext") != "mhtml" && it.str("url") != null }
            // yt-dlp lists formats from worst to best.
            val best = plain.lastOrNull { it.str("acodec").let { a -> a == null || a != "none" } } ?: plain.lastOrNull()
            if (best != null || entry.str("vcodec").let { it != null && it != "none" } || entry.int("height") != null ||
                // A bare video file: the site says nothing about it, but its type does.
                formats.isEmpty() && entry.str("ext") in setOf("mp4", "webm", "mkv", "mov", "m4v")) {
                val h = best?.let { quality(it) }?.takeIf { it > 0 } ?: 0
                val id = best?.str("format_id")
                // Size and type of this very file; the entry's own values describe another file when there are formats.
                byHeight[h] = VideoOption(h, sizeOf(best ?: entry, duration), detail = codecName((best ?: entry).str("vcodec")), mp4 = id, webm = id)
            }
        } else if (site == Site.FACEBOOK && !byHeight.containsKey(0)) {
            // Facebook's ready-made HD file: an MP4 with sound that plays everywhere, but Facebook doesn't say its size.
            formats.firstOrNull { it.str("format_id") == "hd" && it.int("height") == null }
                ?.let { byHeight[0] = VideoOption(0, sizeOf(it, duration), detail = "MP4 with sound", mp4 = "hd", webm = "hd") }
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
            subtitles = subtitles(entry),
            audioOptions = audioOptions,
            url = url,
            site = site,
            title = entry.str("title")?.takeIf { it.isNotBlank() }?.let { if (site == Site.FACEBOOK) cleanTitle(it) else it } ?: entry.str("description")?.take(80) ?: "Untitled",
            author = entry.str("uploader") ?: entry.str("channel") ?: entry.str("uploader_id"),
            thumbnail = entry.str("thumbnail") ?: (entry["thumbnails"] as? JsonArray)?.lastOrNull()?.jsonObject?.str("url"),
            durationSec = duration,
            engine = EngineKind.YTDLP,
            videoOptions = byHeight.values.toList(),
            hasAudio = hasAudio || byHeight.isEmpty(),
            kindLine = duration?.let { formatDuration(it) } ?: "",
        )
    }

    /** Subtitles people wrote (English first), then YouTube's automatic ones in the video's own language and English. */
    fun subtitles(entry: JsonObject): List<SubtitleOption> {
        fun name(code: String, formats: JsonElement?) = ((formats as? JsonArray)?.firstOrNull() as? JsonObject)?.str("name")
            ?: java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { code }
        val written = (entry["subtitles"] as? JsonObject).orEmpty().filterKeys { it != "live_chat" }
            .map { (k, v) -> SubtitleOption(k, name(k, v)) }.sortedBy { if (it.key.startsWith("en")) 0 else if (it.key.startsWith("si")) 1 else 2 }
        val auto = (entry["automatic_captions"] as? JsonObject).orEmpty()
        val own = auto.keys.firstOrNull { it.endsWith("-orig") }
        val made = listOfNotNull(own, "en".takeIf { it in auto && own?.startsWith("en") != true })
            .map { SubtitleOption("auto:$it", name(it.removeSuffix("-orig"), null) + " (automatic)") }
        return written + made
    }

    /** The file address of each format, by its number. */
    fun addresses(text: String): Map<String, String> = runCatching {
        val root = json.parseToJsonElement(text.substring(Regex("""(?m)^\s*\{""").find(text)!!.range.first).trim()).jsonObject
        val entry = (root["entries"] as? JsonArray)?.firstOrNull() as? JsonObject ?: root
        (entry["formats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { f -> f.str("format_id")?.let { id -> f.str("url")?.let { id to it } } }.toMap()
    }.getOrDefault(emptyMap())

    /** Facebook puts "6.5K views · 2.6K reactions | " before the real title; it doesn't belong in a file name. */
    fun cleanTitle(t: String): String =
        t.replace(Regex("""^\s*[\d.,]+\s?[KMB]? (views|reactions|comments|shares)( · [\d.,]+\s?[KMB]? (views|reactions|comments|shares))*\s*\|\s*"""), "").ifBlank { t }

    fun playlist(text: String): Playlist {
        val start = Regex("""(?m)^\s*\{""").find(text)?.range?.first ?: throw ReadProblem.NothingFound("This playlist couldn't be read.")
        val root = runCatching { json.parseToJsonElement(text.substring(start).trim()).jsonObject }.getOrElse { throw ReadProblem.NothingFound("This playlist couldn't be read.") }
        val videos = (root["entries"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
            val id = e.str("id") ?: return@mapNotNull null
            val title = e.str("title")?.takeIf { it != "[Private video]" && it != "[Deleted video]" } ?: return@mapNotNull null
            PlaylistVideo("https://www.youtube.com/watch?v=$id", title, (e["thumbnails"] as? JsonArray)?.lastOrNull()?.jsonObject?.str("url"), e.num("duration"))
        }
        if (videos.isEmpty()) throw ReadProblem.NothingFound("This playlist is empty or private.")
        return Playlist(root.str("title") ?: "Playlist", videos)
    }

    /**
     * Every photo and video in a post. yt-dlp lists a photo's full-size picture as its biggest
     * "thumbnail", and a video's files in "formats" (every quality is kept, best first).
     */
    fun mediaItems(root: JsonObject): List<MediaItem> {
        val entries = (root["entries"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.takeIf { it.isNotEmpty() } ?: listOf(root)
        return entries.mapNotNull { e ->
            val thumb = (e["thumbnails"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.filter { it.str("url")?.startsWith("https://") == true }
                ?.maxByOrNull { (it.int("width") ?: 0) * (it.int("height") ?: 0) }
            val thumbUrl = thumb?.str("url") ?: e.str("thumbnail")
            val formats = (e["formats"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            val variants = videoVariants(formats)
            val best = variants.firstOrNull()
            when {
                best != null -> {
                    val f = formats.firstOrNull { it.str("url") == best.url }
                    MediaItem(url = best.url, isVideo = true, thumb = thumbUrl, width = f?.int("width") ?: 0, height = f?.int("height") ?: 0,
                        durationSec = e.num("duration"), takenAt = e.long("timestamp"), id = e.str("id"), variants = variants)
                }
                thumbUrl != null && thumbUrl.startsWith("https://") -> MediaItem(url = thumbUrl, isVideo = false, thumb = thumbUrl,
                    width = thumb?.int("width") ?: 0, height = thumb?.int("height") ?: 0, takenAt = e.long("timestamp"), id = e.str("id"))
                else -> null
            }
        }
    }

    /**
     * Every quality of one video, best first: files that already have sound, and (sharper, on Instagram and
     * Facebook) video-only files paired with the best AAC sound, joined after download. One per quality.
     */
    fun videoVariants(formats: List<JsonObject>): List<VideoVariant> {
        val direct = formats.filter {
            it.str("url")?.startsWith("https://") == true && it.str("ext") != "mhtml" &&
                it.str("protocol").let { p -> p == null || p == "https" || p == "http" || p == "http_dash_segments" } &&
                ((it["fragments"] as? JsonArray)?.size ?: 0) <= 1
        }
        val audio = direct.filter { it.str("vcodec") == "none" && it.str("acodec").let { a -> a != null && a != "none" } && isAac(it) }
            .maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }
        val out = mutableListOf<Pair<VideoVariant, Double>>()
        for (f in direct) {
            if (f.str("vcodec") == "none") continue
            val withSound = f.str("acodec") != "none"
            val q = quality(f)
            val codec = f.str("vcodec")
            if (withSound) out += VideoVariant(q, f.str("url")!!, null, codec) to (f.num("tbr") ?: 0.0) + 0.5
            // Video-only files are joined with the sound after download (VP9 with the sound converted to Opus).
            else if (audio != null && PhoneCan.joinInMp4(codec)) out += VideoVariant(q, f.str("url")!!, audio.str("url"), codec) to (f.num("tbr") ?: 0.0) - codecRank(codec)
        }
        return out.sortedWith(compareByDescending<Pair<VideoVariant, Double>> { it.first.height }.thenByDescending { it.second })
            .map { it.first }.distinctBy { bucket(it.height) }
    }

    private fun bucket(h: Int): Int = standard.firstOrNull { h >= it - 8 } ?: 144

    /** The short side: a tall 1080×1920 reel is 1080p, like on the site itself. */
    internal fun quality(f: JsonObject): Int {
        val h = f.int("height") ?: 0
        val w = f.int("width") ?: 0
        return if (w in 1 until h) w else h
    }

    /** The best video in [fits] that [ok] accepts, with [audio] when the video has no sound of its own. */
    private fun pick(fits: List<JsonObject>, audio: JsonObject?, ok: (JsonObject) -> Boolean): Pair<JsonObject, JsonObject?>? {
        val v = fits.filter(ok).maxByOrNull { (if (it.str("vcodec")?.startsWith("avc") == true) 1_000_000.0 else 0.0) + (it.num("tbr") ?: 0.0) } ?: return null
        val own = v.str("acodec").let { it != null && it != "none" }
        if (own) return v to null
        return if (audio != null) v to audio else null
    }

    private fun selector(p: Pair<JsonObject, JsonObject?>): String? {
        val v = p.first.str("format_id") ?: return null
        val a = p.second?.let { it.str("format_id") ?: return null }
        return if (a != null) "$v+$a" else v
    }

    private fun isMp4Video(f: JsonObject): Boolean {
        val c = f.str("vcodec")?.lowercase() ?: return f.str("ext") == "mp4"
        return c.startsWith("avc") || c.startsWith("h264") || c.startsWith("hev") || c.startsWith("hvc") || c.startsWith("h265")
    }

    private fun isWebmVideo(f: JsonObject): Boolean {
        val c = f.str("vcodec")?.lowercase() ?: return f.str("ext") == "webm"
        return c.startsWith("vp9") || c.startsWith("vp09") || c.startsWith("vp8")
    }

    /** At the same size: H.264 first (plays everywhere, joins without converting), then H.265, VP9, AV1. */
    private fun codecRank(c: String?): Double = when {
        c == null -> 0.0
        c.startsWith("avc") || c.startsWith("h264") -> 0.0
        c.startsWith("hev") || c.startsWith("hvc") -> 1.0
        c.startsWith("vp9") || c.startsWith("vp09") -> 2.0
        else -> 1_000_000.0
    }

    private fun isAac(f: JsonObject) = f.str("ext") == "m4a" || f.str("acodec")?.startsWith("mp4a") == true || f.str("acodec") == "aac"
    private fun isWebmAudio(f: JsonObject) = f.str("acodec").let { it == "opus" || it == "vorbis" }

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
