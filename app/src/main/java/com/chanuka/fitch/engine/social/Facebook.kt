package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.FbKind
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Facebook photos, albums and stories, read from the page you would see in a browser.
 * Facebook has no open way to do this, so this reader is best effort: it may stop working
 * when Facebook changes its pages. Videos and reels go through yt-dlp instead.
 */
class Facebook(private val http: SocialHttp) {

    fun read(kind: FbKind, url: String): Preview {
        val page = http.getText(toWww(url), mapOf("Accept" to "text/html", "Sec-Fetch-Mode" to "navigate"))
        val items = FacebookParse.media(page, stories = kind == FbKind.STORY)
        if (items.isEmpty()) throw ReadProblem.NothingFound(
            if (kind == FbKind.STORY) "No story found. It may have ended, or Facebook changed its page (stories are experimental)."
            else "No photos or videos were found on this page."
        )
        val title = FacebookParse.title(page) ?: when (kind) { FbKind.STORY -> "Facebook story"; FbKind.ALBUM -> "Facebook album"; else -> "Facebook photo" }
        val photos = items.count { !it.isVideo }
        return Preview(
            url = url, site = Site.FACEBOOK, title = title, author = FacebookParse.owner(page),
            thumbnail = items.first().thumb ?: items.first().url.takeIf { !items.first().isVideo },
            durationSec = null, engine = EngineKind.DIRECT, items = items,
            kindLine = when {
                kind == FbKind.STORY -> "Story · ${items.size} items (experimental)"
                items.size == 1 -> if (photos == 1) "Photo" else "Video"
                else -> "${items.size} items"
            },
            usedSignIn = http.cookie("c_user") != null,
        )
    }

    private fun toWww(url: String) = url.replace("://m.facebook.com", "://www.facebook.com").replace("://web.facebook.com", "://www.facebook.com")
        .replace("://facebook.com", "://www.facebook.com")

    fun whoAmI(): String? = runCatching {
        val page = http.getText("https://www.facebook.com/me", mapOf("Accept" to "text/html"))
        FacebookParse.title(page)
    }.getOrNull()
}

/** Pulls photo and video links out of a Facebook page. Kept apart from the network so it can be tested. */
object FacebookParse {
    private val videoKeys = listOf("browser_native_hd_url", "playable_url_quality_hd", "browser_native_sd_url", "playable_url")
    private val imageRe = Regex(""""(?:viewer_image|photo_image|image|story_image|full_image)"\s*:\s*\{([^{}]*?)\}""")
    private val uriRe = Regex(""""uri"\s*:\s*("(?:[^"\\]|\\.)*")""")
    private val widthRe = Regex(""""width"\s*:\s*(\d+)""")
    private val heightRe = Regex(""""height"\s*:\s*(\d+)""")

    fun media(page: String, stories: Boolean): List<MediaItem> {
        val out = linkedMapOf<String, MediaItem>()
        // Videos: the best quality of each video found on the page. A video's HD and SD links sit side by side,
        // with different file names: a link close to a better one is the same video in lower quality, so it is skipped.
        val at = videoKeys.map { k -> Regex(""""$k"\s*:\s*"https""").findAll(page).map { it.range.first }.toList() }
        for ((k, key) in videoKeys.withIndex()) {
            val better = at.take(k).flatten()
            Regex(""""$key"\s*:\s*("(?:[^"\\]|\\.)*")""").findAll(page).forEach { m ->
                val u = unescape(m.groupValues[1]) ?: return@forEach
                if (!u.startsWith("https://")) return@forEach
                if (better.any { kotlin.math.abs(it - m.range.first) < 3000 }) return@forEach
                val id = Regex("""/(\d+)_\d+_\d+_n\.mp4""").find(u)?.groupValues?.get(1) ?: u.substringBefore('?')
                if (out.values.none { it.isVideo && it.id == id }) out[u.substringBefore('?')] = MediaItem(url = u, isVideo = true, id = id)
            }
        }
        // Photos: large images only, so small profile pictures and icons are left out.
        imageRe.findAll(page).forEach { m ->
            val inner = m.groupValues[1]
            val u = uriRe.find(inner)?.groupValues?.get(1)?.let(::unescape) ?: return@forEach
            val w = widthRe.find(inner)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val h = heightRe.find(inner)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (!u.startsWith("https://") || !u.contains("fbcdn") || maxOf(w, h) < (if (stories) 400 else 600)) return@forEach
            val key = u.substringBefore('?').substringAfterLast('/')
            val existing = out[key]
            if (existing == null || existing.width * existing.height < w * h) out[key] = MediaItem(url = u, isVideo = false, thumb = u, width = w, height = h, id = key)
        }
        if (out.isEmpty()) og(page, "og:image")?.let { out["og"] = MediaItem(url = it, isVideo = false, thumb = it) }
        return out.values.take(60)
    }

    fun title(page: String): String? = og(page, "og:title") ?: Regex("""<title>([^<]{1,120})</title>""").find(page)?.groupValues?.get(1)?.let(::htmlDecode)?.takeIf { it.isNotBlank() && it != "Facebook" }

    fun owner(page: String): String? = Regex(""""owner"\s*:\s*\{[^{}]*?"name"\s*:\s*("(?:[^"\\]|\\.)*")""").find(page)?.groupValues?.get(1)?.let(::unescape)

    private fun og(page: String, prop: String): String? =
        Regex("""<meta\s+property="$prop"\s+content="([^"]+)"""").find(page)?.groupValues?.get(1)?.let(::htmlDecode)

    private fun unescape(quoted: String): String? = runCatching { (lenientJson.parseToJsonElement(quoted) as JsonPrimitive).contentOrNull }.getOrNull()

    private fun htmlDecode(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
