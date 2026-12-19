package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.IgLink
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.math.BigInteger

/**
 * Reads Instagram posts, carousels, reels, stories and highlights with your own signed-in session,
 * the same way instagram.com does in a browser. One request at a time, nothing in bulk.
 */
class Instagram(private val http: SocialHttp) {

    fun read(link: IgLink, url: String): Preview = when (link) {
        is IgLink.Post -> post(link.shortcode, url)
        is IgLink.Story -> story(link, url)
        is IgLink.Highlight -> highlight(link.id, url)
        is IgLink.Profile -> profilePhoto(link.username, url)
    }

    private fun post(shortcode: String, url: String): Preview = try {
        postFromApi(shortcode, url)
    } catch (e: ReadProblem) {
        // Keep what came back, labelled, for "Show details".
        val d = "1 media: " + (e.detail ?: e.message)
        throw when (e) {
            is ReadProblem.SignInNeeded -> ReadProblem.SignInNeeded(Site.INSTAGRAM, e.message ?: "", d)
            is ReadProblem.Offline -> e
            else -> ReadProblem.Failed(e.message ?: "Instagram didn't give Fitch this post.", d)
        }
    }

    private fun postFromApi(shortcode: String, url: String): Preview {
        val id = InstagramParse.mediaId(shortcode)
        val body = http.getJson("https://www.instagram.com/api/v1/media/$id/info/", igHeaders())
        val item = (body["items"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: throw ReadProblem.NothingFound("This post has no photos or videos, or it was removed.", "no items; answer keys: ${body.keys.take(6)}")
        val media = InstagramParse.items(item)
        if (media.isEmpty()) throw ReadProblem.NothingFound("This post has no photos or videos.", "items had no image or video links")
        val user = item.obj("user")
        return preview(url, media, item.obj("caption")?.str("text"), user?.str("username"), user?.bool("is_private") == true, item.str("product_type") == "clips")
    }

    private fun preview(url: String, media: List<MediaItem>, caption: String?, username: String?, private: Boolean, reel: Boolean): Preview {
        val photos = media.count { !it.isVideo }
        return Preview(
            url = url, site = Site.INSTAGRAM,
            title = caption?.lineSequence()?.firstOrNull()?.take(90)?.takeIf { it.isNotBlank() } ?: "Instagram post",
            author = username?.let { "@$it" },
            thumbnail = media.first().thumb ?: media.first().url.takeIf { !media.first().isVideo },
            durationSec = media.singleOrNull()?.durationSec,
            engine = EngineKind.DIRECT, items = media,
            kindLine = when {
                media.size > 1 -> "Post · ${media.size} items"
                photos == 0 -> if (reel) "Reel" else "Video"
                else -> "Photo"
            },
            usedSignIn = true, privateAccount = private,
        )
    }

    private fun story(link: IgLink.Story, url: String): Preview {
        val userId = userId(link.username, url)
        val reel = reels(userId) ?: throw ReadProblem.NothingFound("@${link.username} has no stories right now. Stories disappear after 24 hours.")
        val items = InstagramParse.reelItems(reel)
        if (items.isEmpty()) throw ReadProblem.NothingFound("@${link.username} has no stories right now.")
        val pre = link.storyId?.let { sid -> items.indexOfFirst { it.id == sid }.takeIf { it >= 0 }?.let { setOf(it) } } ?: items.indices.toSet()
        return Preview(
            url = url, site = Site.INSTAGRAM, title = "Stories from @${link.username}", author = "@${link.username}",
            thumbnail = items.first().thumb, durationSec = null, engine = EngineKind.DIRECT, items = items, preselected = pre,
            kindLine = "Stories · ${items.size} from the last 24h", usedSignIn = true,
            privateAccount = reel.obj("user")?.bool("is_private") == true,
        )
    }

    private fun highlight(id: String, url: String): Preview {
        val reel = reels("highlight:$id") ?: throw ReadProblem.NothingFound("This highlight was not found.")
        val items = InstagramParse.reelItems(reel)
        if (items.isEmpty()) throw ReadProblem.NothingFound("This highlight is empty.")
        val owner = reel.obj("user")?.str("username")
        return Preview(
            url = url, site = Site.INSTAGRAM, title = reel.str("title")?.let { "Highlight: $it" } ?: "Highlight",
            author = owner?.let { "@$it" }, thumbnail = items.first().thumb, durationSec = null, engine = EngineKind.DIRECT,
            items = items, kindLine = "Highlight · ${items.size} items", usedSignIn = true,
        )
    }

    private fun profilePhoto(username: String, url: String): Preview {
        val id = userId(username, "https://www.instagram.com/$username/")
        val user = http.getJson("https://www.instagram.com/api/v1/users/$id/info/", igHeaders()).obj("user")
            ?: throw ReadProblem.NothingFound("No profile photo found.")
        val pic = user.obj("hd_profile_pic_url_info")?.str("url") ?: user.str("profile_pic_url_hd") ?: user.str("profile_pic_url")
            ?: throw ReadProblem.NothingFound("No profile photo found.")
        val item = MediaItem(url = pic, isVideo = false, thumb = pic, id = id)
        return Preview(
            url = url, site = Site.INSTAGRAM, title = "Profile photo of @$username", author = "@$username", thumbnail = pic,
            durationSec = null, engine = EngineKind.DIRECT, items = listOf(item), kindLine = "Profile photo", usedSignIn = true,
            privateAccount = user.bool("is_private") == true,
        )
    }

    /**
     * The account's number, which Instagram's story address needs. Tried three ways, because Instagram
     * often refuses one of them: the profile-info address, the page itself (as yt-dlp does), then search.
     */
    private fun userId(username: String, pageUrl: String): String {
        val tries = mutableListOf<String>()
        try {
            http.getJson("https://www.instagram.com/api/v1/users/web_profile_info/?username=$username", igHeaders())
                .obj("data")?.obj("user")?.str("id")?.let { return it }
            tries += "1 profile info: no id"
        } catch (e: ReadProblem) {
            if (e is ReadProblem.Offline) throw e
            tries += "1 profile info: " + (e.detail ?: e.message)
        }
        try {
            val page = http.getText(pageUrl, mapOf("Accept" to "text/html,application/xhtml+xml", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document"))
            InstagramParse.userIdFromPage(page, username)?.let { return it }
            tries += "2 page: no account number in ${page.length} characters"
        } catch (e: ReadProblem) {
            tries += "2 page: " + (e.detail ?: e.message)
        }
        try {
            val body = http.getJson("https://www.instagram.com/web/search/topsearch/?context=blended&query=$username", igHeaders())
            InstagramParse.userIdFromSearch(body, username)?.let { return it }
            tries += "3 search: not in results"
        } catch (e: ReadProblem) {
            tries += "3 search: " + (e.detail ?: e.message)
        }
        throw ReadProblem.NothingFound("Fitch couldn't find the account @$username.", tries.joinToString("\n"))
    }

    private fun reels(reelId: String): JsonObject? {
        val body = http.getJson("https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$reelId", igHeaders())
        return InstagramParse.findReel(body, reelId)
    }

    /** The same headers yt-dlp sends; with more (like "Accept: application/json") Instagram answers with its web page. */
    private fun igHeaders(): Map<String, String> = mapOf(
        "X-IG-App-ID" to "936619743392459",
        "X-ASBD-ID" to "359341",
        "X-IG-WWW-Claim" to "0",
        "Origin" to "https://www.instagram.com",
        "Accept" to "*/*",
    )

    /** Looks up the signed-in user's name for the Accounts screen. */
    fun whoAmI(): String? = runCatching {
        val id = http.cookie("ds_user_id") ?: return null
        val body = http.getJson("https://www.instagram.com/api/v1/users/$id/info/", igHeaders())
        body.obj("user")?.str("username")?.let { "@$it" }
    }.getOrNull()
}

/** The parts of the Instagram reader that only read JSON, kept apart so they can be tested. */
object InstagramParse {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** Turns a post's short code (the part after /p/) into its number. Private posts add 28 extra characters. */
    fun mediaId(shortcode: String): String {
        val code = if (shortcode.length > 28) shortcode.dropLast(28) else shortcode
        var n = BigInteger.ZERO
        val b64 = BigInteger.valueOf(64)
        for (ch in code) {
            val i = ALPHABET.indexOf(ch)
            require(i >= 0) { "Not an Instagram post code" }
            n = n.multiply(b64).add(BigInteger.valueOf(i.toLong()))
        }
        return n.toString()
    }

    /** Photos and videos of one media item; a carousel gives one entry per slide. */
    fun items(item: JsonObject): List<MediaItem> {
        val slides = (item["carousel_media"] as? JsonArray)?.mapNotNull { it as? JsonObject }
        return (slides ?: listOf(item)).mapNotNull { one(it) }
    }

    private fun one(m: JsonObject): MediaItem? {
        val image = bestOf(m.obj("image_versions2")?.get("candidates") as? JsonArray)
        val video = bestOf(m["video_versions"] as? JsonArray)
        val isVideo = video != null && (m.int("media_type") == 2 || m.int("media_type") == null)
        val main = if (isVideo) video else image
        val url = main?.str("url") ?: return null
        return MediaItem(
            url = url, isVideo = isVideo, thumb = image?.str("url"),
            width = main.int("width") ?: 0, height = main.int("height") ?: 0,
            durationSec = m.num("video_duration"), takenAt = m.long("taken_at"),
            id = (m["pk"] as? JsonPrimitive)?.contentOrNull ?: m.str("id")?.substringBefore('_'),
        )
    }

    private fun bestOf(arr: JsonArray?): JsonObject? = arr?.mapNotNull { it as? JsonObject }?.maxByOrNull { (it.int("width") ?: 0) * (it.int("height") ?: 0) }

    /** The account number in an Instagram page: the first "user" object (as yt-dlp reads it), or other known spots. */
    fun userIdFromPage(page: String, username: String): String? {
        val u = Regex.escape(username)
        // Spots where the number sits right next to the username.
        listOf(
            Regex(""""pk"\s*:\s*"?(\d+)"?\s*,\s*"username"\s*:\s*"$u""""),
            Regex(""""id"\s*:\s*"(\d+)"\s*,\s*"username"\s*:\s*"$u""""),
            Regex(""""username"\s*:\s*"$u"\s*,\s*"(?:pk|id)"\s*:\s*"?(\d+)"""),
            Regex(""""profilePage_(\d+)""""),
            Regex(""""profile_id"\s*:\s*"(\d+)""""),
        ).forEach { r -> r.find(page)?.let { return it.groupValues[1] } }
        // yt-dlp's way: the first "user": {...} object in the page.
        val start = page.indexOf("\"user\":{").takeIf { it >= 0 }?.let { it + 7 } ?: return null
        val obj = jsonObjectAt(page, start) ?: return null
        val o = runCatching { lenientJson.parseToJsonElement(obj) as? JsonObject }.getOrNull() ?: return null
        return ((o["pk"] as? JsonPrimitive)?.contentOrNull ?: o.str("id"))?.takeIf { it.all(Char::isDigit) }
    }

    fun userIdFromSearch(body: JsonObject, username: String): String? =
        (body["users"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.obj("user") }
            ?.firstOrNull { it.str("username").equals(username, ignoreCase = true) }
            ?.let { (it["pk"] as? JsonPrimitive)?.contentOrNull ?: it.str("pk_id") ?: it.str("id") }

    /** The text of the JSON object that starts at [start] (a "{"), found by matching braces outside strings. */
    private fun jsonObjectAt(text: String, start: Int): String? {
        if (text.getOrNull(start) != '{') return null
        var depth = 0; var inString = false; var escape = false
        for (i in start until minOf(text.length, start + 200_000)) {
            val ch = text[i]
            if (inString) { if (escape) escape = false else if (ch == '\\') escape = true else if (ch == '"') inString = false; continue }
            when (ch) { '"' -> inString = true; '{' -> depth++; '}' -> { depth--; if (depth == 0) return text.substring(start, i + 1) } }
        }
        return null
    }

    fun findReel(body: JsonObject, reelId: String): JsonObject? {
        body.obj("reels")?.let { reels -> (reels[reelId] as? JsonObject ?: reels.values.firstOrNull() as? JsonObject)?.let { return it } }
        return (body["reels_media"] as? JsonArray)?.firstOrNull() as? JsonObject
    }

    fun reelItems(reel: JsonObject): List<MediaItem> =
        (reel["items"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::one) } ?: emptyList()
}

internal val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
internal fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
internal fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
