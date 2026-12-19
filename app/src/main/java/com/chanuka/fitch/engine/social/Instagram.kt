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

    /**
     * A post is asked for in two ways, because Instagram changes its web addresses often:
     * first the media address, then the same post query instagram.com itself uses.
     * What each attempt got back is kept for "Show details".
     */
    private fun post(shortcode: String, url: String): Preview {
        val tries = mutableListOf<String>()
        var signedOut: ReadProblem.SignInNeeded? = null
        try {
            return postFromApi(shortcode, url)
        } catch (e: ReadProblem) {
            tries += "1 media: " + (e.detail ?: e.message)
            if (e is ReadProblem.SignInNeeded) signedOut = e
            if (e is ReadProblem.Offline) throw e
        }
        try {
            return postFromQuery(shortcode, url)
        } catch (e: ReadProblem) {
            tries += "2 post query: " + (e.detail ?: e.message)
            if (e is ReadProblem.SignInNeeded && signedOut == null) signedOut = e
        }
        val detail = tries.joinToString("\n")
        signedOut?.let { throw ReadProblem.SignInNeeded(Site.INSTAGRAM, it.message ?: "Sign in again.", detail) }
        throw ReadProblem.Failed("Instagram didn't give Fitch this post.", detail)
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

    private fun postFromQuery(shortcode: String, url: String): Preview {
        val vars = """{"shortcode":"$shortcode","fetch_tagged_user_count":null,"hoisted_comment_id":null,"hoisted_reply_id":null}"""
        val body = http.postForm(
            "https://www.instagram.com/graphql/query",
            mapOf("variables" to vars, "doc_id" to POST_QUERY_DOC_ID),
            igHeaders() + mapOf("X-FB-Friendly-Name" to "PolarisPostActionLoadPostQueryQuery"),
        )
        val node = body.obj("data")?.let { it.obj("xdt_shortcode_media") ?: it.obj("shortcode_media") }
            ?: throw ReadProblem.NothingFound("This post was not found.", "no post in answer; keys: ${body.keys.take(6)}")
        val media = InstagramParse.graphItems(node)
        if (media.isEmpty()) throw ReadProblem.NothingFound("This post has no photos or videos.", "post had no image or video links")
        val caption = (node.obj("edge_media_to_caption")?.get("edges") as? JsonArray)?.firstOrNull()?.jsonObject?.obj("node")?.str("text")
        val owner = node.obj("owner")
        return preview(url, media, caption, owner?.str("username"), owner?.bool("is_private") == true, node.str("product_type") == "clips")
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
        val userId = userId(link.username)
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
        val user = profile(username)
        val pic = user.str("profile_pic_url_hd") ?: user.str("profile_pic_url") ?: throw ReadProblem.NothingFound("No profile photo found.")
        val item = MediaItem(url = pic, isVideo = false, thumb = pic, id = user.str("id"))
        return Preview(
            url = url, site = Site.INSTAGRAM, title = "Profile photo of @$username", author = "@$username", thumbnail = pic,
            durationSec = null, engine = EngineKind.DIRECT, items = listOf(item), kindLine = "Profile photo", usedSignIn = true,
            privateAccount = user.bool("is_private") == true,
        )
    }

    private fun profile(username: String): JsonObject {
        val body = http.getJson("https://www.instagram.com/api/v1/users/web_profile_info/?username=$username", igHeaders())
        return body.obj("data")?.obj("user") ?: throw ReadProblem.NothingFound("The account @$username was not found.")
    }

    private fun userId(username: String): String = profile(username).str("id") ?: throw ReadProblem.NothingFound("The account @$username was not found.")

    private fun reels(reelId: String): JsonObject? {
        val body = http.getJson("https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$reelId", igHeaders())
        return InstagramParse.findReel(body, reelId)
    }

    private fun igHeaders(): Map<String, String> = mapOf(
        "X-IG-App-ID" to "936619743392459",
        "X-ASBD-ID" to "129477",
        "X-IG-WWW-Claim" to "0",
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to "https://www.instagram.com/",
        "Origin" to "https://www.instagram.com",
    ) + (http.cookie("csrftoken")?.let { mapOf("X-CSRFToken" to it) } ?: emptyMap())

    companion object {
        /** The id of instagram.com's own "load post" query. If Instagram retires it, attempt 1 or yt-dlp still work. */
        const val POST_QUERY_DOC_ID = "8845758582119845"
    }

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

    /** Photos and videos from instagram.com's post query (a carousel is "edge_sidecar_to_children"). */
    fun graphItems(node: JsonObject): List<MediaItem> {
        val children = (node.obj("edge_sidecar_to_children")?.get("edges") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.obj("node") }
        return (children ?: listOf(node)).mapNotNull { n ->
            val best = (n["display_resources"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.maxByOrNull { it.int("config_width") ?: 0 }
            val image = best?.str("src") ?: n.str("display_url")
            val isVideo = n.bool("is_video") == true && n.str("video_url") != null
            val url = (if (isVideo) n.str("video_url") else image) ?: return@mapNotNull null
            val dims = n.obj("dimensions")
            MediaItem(
                url = url, isVideo = isVideo, thumb = image,
                width = dims?.int("width") ?: 0, height = dims?.int("height") ?: 0,
                durationSec = n.num("video_duration"), takenAt = n.long("taken_at_timestamp"), id = n.str("id"),
            )
        }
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
