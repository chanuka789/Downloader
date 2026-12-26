package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.FbKind
import com.chanuka.fitch.engine.Links
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Facebook photos, albums and stories, read from the page you would see in a browser.
 * Facebook has no open way to do this, so this reader is best effort: it may stop working
 * when Facebook changes its pages. Videos and reels go through yt-dlp instead.
 */
class Facebook(private val http: SocialHttp) {

    fun read(kind: FbKind, url: String): Preview {
        val page = http.getText(toWww(url), mapOf(
            "Accept" to "text/html,application/xhtml+xml", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document", "Sec-Fetch-Site" to "none",
        ))
        if (kind == FbKind.STORY) return story(page, url)
        val items = FacebookParse.media(page, stories = false)
        if (items.isEmpty()) throw ReadProblem.NothingFound(
            "No photos or videos were found on this page.", FacebookParse.about(page),
        )
        val title = FacebookParse.title(page) ?: when (kind) { FbKind.ALBUM -> "Facebook album"; else -> "Facebook photo" }
        val photos = items.count { !it.isVideo }
        return Preview(
            url = url, site = Site.FACEBOOK, title = title, author = FacebookParse.owner(page),
            thumbnail = items.first().thumb ?: items.first().url.takeIf { !items.first().isVideo },
            durationSec = null, engine = EngineKind.DIRECT, items = items,
            kindLine = when {
                items.size == 1 -> if (photos == 1) "Photo" else "Video"
                else -> "${items.size} items"
            },
            usedSignIn = http.cookie("c_user") != null,
        )
    }

    /** The one video of a reel or video page, in the best quality the page holds. */
    fun video(url: String): Preview {
        val page = http.getText(toWww(url), mapOf(
            "Accept" to "text/html,application/xhtml+xml", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document", "Sec-Fetch-Site" to "none",
        ))
        val item = FacebookParse.videoOf(page, Regex("""\d{8,}""").findAll(url.substringAfter("facebook.com")).lastOrNull()?.value)
            ?: throw ReadProblem.NothingFound("No video was found on this page.", FacebookParse.about(page))
        return Preview(
            url = url, site = Site.FACEBOOK, title = FacebookParse.title(page)?.let(com.chanuka.fitch.engine.YtDlpJson::cleanTitle) ?: "Facebook video", author = FacebookParse.owner(page),
            thumbnail = item.thumb, durationSec = item.durationSec, engine = EngineKind.DIRECT, items = listOf(item), kindLine = "Video", usedSignIn = http.cookie("c_user") != null,
        )
    }

    /** Every story of the person, with the shared one ticked. */
    private fun story(page: String, url: String): Preview {
        val (account, storyId) = Links.facebookStory(url)
        val found = FacebookParse.stories(page, account, storyId)
        // The page was laid out in an unknown way: take the large photos and videos it holds.
        val items = found.items.ifEmpty { FacebookParse.media(page, stories = true) }
        if (items.isEmpty()) throw ReadProblem.NothingFound(
            "Facebook didn't give Fitch this story. It may have ended (stories last 24 hours), or only be visible to some people.", FacebookParse.about(page),
        )
        val shared = storyId?.let { sid -> items.indexOfFirst { it.id?.trimEnd('=') == sid.trimEnd('=') } }?.takeIf { it >= 0 }
        return Preview(
            url = url, site = Site.FACEBOOK, title = found.owner?.let { "Stories from $it" } ?: "Facebook story", author = found.owner,
            thumbnail = items[shared ?: 0].let { it.thumb ?: it.url.takeIf { _ -> !it.isVideo } },
            durationSec = null, engine = EngineKind.DIRECT, items = items, preselected = shared?.let { setOf(it) } ?: items.indices.toSet(),
            kindLine = "Stories · ${items.size}", usedSignIn = http.cookie("c_user") != null,
        )
    }

    private fun toWww(url: String) = url.replace("://m.facebook.com", "://www.facebook.com").replace("://web.facebook.com", "://www.facebook.com")
        .replace("://facebook.com", "://www.facebook.com")

    /** Throws [ReadProblem.SignInNeeded] when Facebook ended this sign-in (it then sends its sign-in page). */
    fun checkSignIn() { http.getText("https://www.facebook.com/me", mapOf("Accept" to "text/html", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document", "Sec-Fetch-Site" to "none")) }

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

    class Stories(val owner: String?, val items: List<MediaItem>)

    /**
     * The stories of one account, read from the page's data blocks. Each account is an object with "unified_stories";
     * other accounts' stories can be on the page too, so the one in the address is used. One item per story.
     */
    fun stories(page: String, account: String?, storyId: String?): Stories {
        val buckets = mutableListOf<JsonObject>()
        Regex("""<script type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).findAll(page)
            .map { it.groupValues[1] }.filter { "unified_stories" in it }
            .forEach { t -> runCatching { lenientJson.parseToJsonElement(t) }.getOrNull()?.let { root -> walk(root) { if (storyNodes(it) != null) buckets += it } } }
        fun has(b: JsonObject) = storyId != null && storyNodes(b)!!.any { it.str("id")?.trimEnd('=') == storyId.trimEnd('=') }
        val mine = buckets.filter { account != null && it.str("id") == account }.ifEmpty { buckets.filter(::has) }
            .ifEmpty { if (buckets.size == 1) buckets else emptyList() }
        // The same account can appear more than once, sometimes with only a part: keep the fullest.
        val best = mine.map { b -> b to storyNodes(b)!!.mapNotNull(::storyItem).distinctBy { it.id ?: it.url } }.maxByOrNull { it.second.size }
            ?: return Stories(null, emptyList())
        val owner = best.first.obj("story_bucket_owner")?.str("name") ?: best.first.obj("owner")?.str("name")
        return Stories(owner, best.second)
    }

    private fun storyNodes(b: JsonObject): List<JsonObject>? =
        (b.obj("unified_stories")?.get("edges") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.obj("node") }

    /** One story: its best video, or else its largest picture (small stickers and profile pictures lose by size). */
    private fun storyItem(node: JsonObject): MediaItem? {
        // What was posted is in "attachments"; the rest of the story holds stickers, music and viewers.
        val from: JsonElement = (node["attachments"] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: node
        val videos = mutableMapOf<String, String>()
        val pictures = mutableListOf<Triple<String, Int, Int>>()
        var seconds: Double? = null
        walk(from) { o ->
            videoKeys.forEach { k -> o.str(k)?.takeIf { it.startsWith("https://") }?.let { videos.putIfAbsent(k, it) } }
            o.str("uri")?.takeIf { it.startsWith("https://") && "fbcdn" in it && ".mp4" !in it }?.let { pictures += Triple(it, o.int("width") ?: 0, o.int("height") ?: 0) }
            seconds = seconds ?: o.num("playable_duration_in_ms")?.div(1000)
        }
        val picture = pictures.maxByOrNull { it.second.toLong() * it.third }
        val video = videoKeys.firstNotNullOfOrNull { videos[it] }
        val at = node.long("creation_time")
        return when {
            video != null -> MediaItem(url = video, isVideo = true, thumb = picture?.first, durationSec = seconds, takenAt = at, id = node.str("id"))
            picture != null -> MediaItem(url = picture.first, isVideo = false, thumb = picture.first, width = picture.second, height = picture.third, takenAt = at, id = node.str("id"))
            else -> null
        }
    }

    private fun walk(e: JsonElement, visit: (JsonObject) -> Unit) {
        when (e) {
            is JsonObject -> { visit(e); e.values.forEach { walk(it, visit) } }
            is JsonArray -> e.forEach { walk(it, visit) }
            else -> {}
        }
    }

    /** The video with this number, from the page's data. Pages hold suggested videos too, so without a match nothing is taken. */
    fun videoOf(page: String, id: String?): MediaItem? {
        if (id == null) return null
        var found: MediaItem? = null
        Regex("""<script type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).findAll(page)
            .map { it.groupValues[1] }.filter { id in it && videoKeys.any { k -> k in it } }
            .forEach { t ->
                runCatching { lenientJson.parseToJsonElement(t) }.getOrNull()?.let { root ->
                    walk(root) { o -> if (found == null && (o.str("id") == id || o.str("video_id") == id)) storyItem(o)?.takeIf { it.isVideo }?.let { found = it.copy(id = id) } }
                }
            }
        return found
    }

    /** What the page was, in numbers only (nothing personal), for Show details. */
    fun about(page: String): String = "page of ${page.length} characters; " +
        listOf("unified_stories", "story_bucket_owner", "browser_native_hd_url", "browser_native_sd_url", "playable_url", "\"image\"", "login_form")
            .joinToString(", ") { k -> "${k.trim('"')} ${page.split(k).size - 1}" }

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

    private fun htmlDecode(s: String) = Regex("&#(x[0-9a-fA-F]+|[0-9]+);").replace(s) { m ->
        val n = m.groupValues[1]
        runCatching { String(Character.toChars(if (n[0] == 'x') n.drop(1).toInt(16) else n.toInt())) }.getOrDefault(m.value)
    }.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
