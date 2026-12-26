package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.IgLink
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.VideoVariant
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
        val body = api("media/$id/info/")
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
        val tries = mutableListOf<String>()
        // A story link with its number: ask for that story directly. Its answer also names the account.
        var single: JsonObject? = null
        if (link.storyId != null) try {
            single = (api("media/${link.storyId}/info/")["items"] as? JsonArray)?.firstOrNull() as? JsonObject
            if (single == null) tries += "story: no items"
        } catch (e: ReadProblem) {
            if (e is ReadProblem.Offline) throw e
            tries += "story: " + (e.detail ?: e.message)
        }
        val owner = single?.obj("user")
        val userId = (owner?.get("pk") as? JsonPrimitive)?.contentOrNull ?: owner?.str("pk_id") ?: owner?.str("id")
            ?: try { userId(link.username, url) } catch (e: ReadProblem) {
                if (e is ReadProblem.Offline) throw e
                tries += (e.detail ?: e.message ?: "")
                null
            }
        var reel: JsonObject? = null
        var answered = false // Instagram really answered the question "which stories are there?"
        if (userId != null) {
            val found = fullReel(userId, "https://www.instagram.com/stories/${link.username}/", tries)
            reel = found.first; answered = found.second
        }
        val list = reel?.let { InstagramParse.reelItems(it) } ?: emptyList()
        val shared = single?.let { InstagramParse.items(it) } ?: emptyList()
        // The shared story is always in the list, even when Instagram left it out.
        val items = (list + shared.filter { s -> list.none { it.id == s.id } }).takeIf { it.isNotEmpty() }
            ?: throw if (userId == null) ReadProblem.NothingFound("Fitch couldn't find the account @${link.username}.", tries.joinToString("\n"))
            else if (answered) ReadProblem.NothingFound(
                "Instagram shows no stories from @${link.username}. They may have ended (stories last 24 hours). If you can still see them in Instagram, sign in again under Accounts in Fitch.",
                tries.joinToString("\n").ifEmpty { null },
            )
            else ReadProblem.Failed("Instagram didn't give Fitch this story. Wait a few minutes and try again.", tries.joinToString("\n").ifEmpty { null })
        // One story is only sure to be all of them when the story page's own query said so.
        val partial = items.size == 1 && tries.none { it.matches(Regex("story page query: [1-9]\\d* items")) }
        val pre = link.storyId?.let { sid -> items.indexOfFirst { it.id == sid }.takeIf { it >= 0 }?.let { setOf(it) } } ?: items.indices.toSet()
        return Preview(
            url = url, site = Site.INSTAGRAM, title = "Stories from @${link.username}", author = "@${link.username}",
            thumbnail = items.first().thumb, durationSec = null, engine = EngineKind.DIRECT, items = items, preselected = pre,
            kindLine = "Stories · ${items.size} from the last 24h", usedSignIn = true,
            privateAccount = (reel?.obj("user") ?: owner)?.bool("is_private") == true,
            notice = if (partial) "Instagram gave Fitch only this story. There may be more." else null,
            noticeDetail = if (partial) tries.joinToString("\n") else null,
        )
    }

    private fun highlight(id: String, url: String): Preview {
        val tries = mutableListOf<String>()
        val reel = fullReel("highlight:$id", "https://www.instagram.com/stories/highlights/$id/", tries).first
            ?: throw ReadProblem.NothingFound("This highlight was not found.", tries.joinToString("\n"))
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
        val user = api("users/$id/info/").obj("user")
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
            api("users/web_profile_info/?username=$username").obj("data")?.obj("user")?.str("id")?.let { return it }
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
        val profile = "https://www.instagram.com/$username/"
        if (pageUrl != profile) try {
            val page = http.getText(profile, mapOf("Accept" to "text/html,application/xhtml+xml", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document"))
            InstagramParse.userIdFromPage(page, username)?.let { return it }
            tries += "2b profile page: no account number in ${page.length} characters"
        } catch (e: ReadProblem) {
            tries += "2b profile page: " + (e.detail ?: e.message)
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

    /**
     * All stories of one account (or one highlight), and whether Instagram answered at all. The simple address
     * often gives nothing or only one story, so then the query instagram.com's own story page uses is asked too,
     * and the longer list wins.
     */
    private fun fullReel(reelId: String, page: String, tries: MutableList<String>): Pair<JsonObject?, Boolean> {
        var best: JsonObject? = null
        var answered = false
        fun size(r: JsonObject?) = r?.let { InstagramParse.reelItems(it).size } ?: 0
        val ways = listOf<Pair<String, () -> JsonObject?>>(
            "stories" to { InstagramParse.findReel(api("feed/reels_media/?reel_ids=$reelId"), reelId) },
            "story page query" to { storyQuery(reelId, page) },
        )
        for ((name, ask) in ways) {
            try {
                val r = ask()
                answered = true
                tries += "$name: ${size(r)} items"
                if (size(r) > size(best)) best = r
                if (size(best) > 1) break
            } catch (e: ReadProblem) {
                if (e is ReadProblem.Offline) throw e
                tries += "$name: " + (e.detail ?: e.message)
            }
        }
        return best to answered
    }

    /** The query instagram.com's story page sends. It needs two codes that are written in the page itself. */
    private fun storyQuery(reelId: String, pageUrl: String): JsonObject? {
        val page = http.getText(pageUrl, mapOf("Accept" to "text/html,application/xhtml+xml", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document", "Sec-Fetch-Site" to "none"))
        val (lsd, dtsg) = InstagramParse.pageCodes(page)
        if (dtsg == null) throw ReadProblem.Failed("Instagram's page has changed.", "no page code (lsd ${lsd != null}) in ${page.length} characters")
        val headers = igHeaders() + buildMap {
            put("X-FB-Friendly-Name", STORY_QUERY)
            put("X-Root-Field-Name", "xdt_api__v1__feed__reels_media__connection")
            put("Referer", pageUrl)
            lsd?.let { put("X-FB-LSD", it) }
            http.cookie("csrftoken")?.let { put("X-CSRFToken", it) }
        }
        var problem = ""
        for (docId in STORY_QUERY_IDS) {
            val body = http.postForm("https://www.instagram.com/graphql/query", InstagramParse.storyForm(reelId, docId, lsd, dtsg), headers)
            val connection = InstagramParse.connection(body)
            if (connection != null) return InstagramParse.reelFromConnection(connection, reelId)
            problem = "query $docId: " + InstagramParse.queryError(body)
        }
        throw ReadProblem.Failed("Instagram refused the story list.", problem)
    }

    /**
     * One Instagram API call. Instagram sometimes refuses an address for one kind of browser, so it is tried
     * up to three ways: the web address as a computer browser, as a phone browser, then the i.instagram.com address.
     * The first answer that works is used; a sign-in problem is only reported when every way fails.
     */
    private fun api(path: String): JsonObject {
        val ways = listOf(
            "https://www.instagram.com/api/v1/$path" to DESKTOP_APP_ID,
            "https://www.instagram.com/api/v1/$path" to MOBILE_APP_ID,
            "https://i.instagram.com/api/v1/$path" to DESKTOP_APP_ID,
        )
        var first: ReadProblem? = null
        for ((u, app) in ways) {
            try {
                return http.getJson(u, igHeaders(app))
            } catch (e: ReadProblem) {
                // No internet, or Instagram asked to slow down: trying again now won't help.
                if (e is ReadProblem.Offline || e.detail?.startsWith("HTTP 429") == true || e.detail?.contains("wait a few minutes", ignoreCase = true) == true) throw e
                // "Not found" from the first way is a real answer for a removed post; still try once more as a phone.
                if (first == null) first = e
            }
        }
        throw first!!
    }

    /**
     * The headers instagram.com's own pages send with a data request. "Sec-Fetch-Site: same-origin" decides it
     * (checked Dec 2026): without it Instagram answers every data address with its web page.
     */
    internal fun igHeaders(appId: String = DESKTOP_APP_ID): Map<String, String> = mapOf(
        "X-IG-App-ID" to appId,
        "X-ASBD-ID" to "359341",
        "X-IG-WWW-Claim" to "0",
        "Origin" to "https://www.instagram.com",
        "Accept" to "*/*",
        "Sec-Fetch-Site" to "same-origin",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Dest" to "empty",
    )

    /** Throws [ReadProblem.SignInNeeded] when Instagram ended this sign-in. */
    fun checkSignIn() {
        val id = http.cookie("ds_user_id") ?: return
        http.getJson("https://www.instagram.com/api/v1/users/$id/info/", igHeaders())
    }

    /** Looks up the signed-in user's name for the Accounts screen. */
    fun whoAmI(): String? = runCatching {
        val id = http.cookie("ds_user_id") ?: return null
        val body = api("users/$id/info/")
        body.obj("user")?.str("username")?.let { "@$it" }
    }.getOrNull()

    private companion object {
        const val DESKTOP_APP_ID = "936619743392459"
        const val MOBILE_APP_ID = "1217981644879628"
        const val STORY_QUERY = InstagramParse.STORY_QUERY
        /** Instagram's numbers for that query, newest first (read from its page in Dec 2026). */
        val STORY_QUERY_IDS = listOf("29558612610465144", "29306733562261201")
    }
}

/** The parts of the Instagram reader that only read JSON, kept apart so they can be tested. */
object InstagramParse {
    const val STORY_QUERY = "PolarisStoriesV3ReelPageGalleryQuery"

    /** The two codes ("lsd", "fb_dtsg") a page gives its own data requests. */
    fun pageCodes(page: String): Pair<String?, String?> {
        fun first(vararg r: String) = r.firstNotNullOfOrNull { Regex(it).find(page)?.groupValues?.get(1)?.takeIf(String::isNotEmpty) }
            // The codes sit inside JSON text: undo its escapes.
            ?.let { runCatching { (lenientJson.parseToJsonElement("\"$it\"") as JsonPrimitive).content }.getOrDefault(it) }
        val eqmc = Regex("""id="__eqmc"[^>]*>(\{.*?\})</script>""", RegexOption.DOT_MATCHES_ALL).find(page)?.groupValues?.get(1)
            ?.let { runCatching { lenientJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        return (eqmc?.str("l")?.ifEmpty { null } ?: first(""""LSD",\[\],\{"token":"([^"]+)"""", """"lsd":"([^"]+)"""")) to
            (eqmc?.str("f")?.ifEmpty { null } ?: first(""""DTSGInitialData",\[\],\{"token":"([^"]+)"""", """"dtsg":\{"token":"([^"]+)""""))
    }

    fun storyForm(reelId: String, docId: String, lsd: String?, dtsg: String): Map<String, String> = mapOf(
        "__d" to "www", "__user" to "0", "__a" to "1", "__req" to "0", "__comet_req" to "7",
        "fb_dtsg" to dtsg, "jazoest" to "2" + dtsg.sumOf { it.code }, "lsd" to (lsd ?: ""),
        "fb_api_caller_class" to "RelayModern", "fb_api_req_friendly_name" to STORY_QUERY, "server_timestamps" to "true",
        "variables" to """{"initial_reel_id":"$reelId","reel_ids":["$reelId"],"first":3,"last":2,"__relay_internal__pv__PolarisCommunityNoteStoriesLabelEnabledrelayprovider":true,"__relay_internal__pv__PolarisLegalReportEnabledrelayprovider":true}""",
        "doc_id" to docId,
    )

    /** The answer's list ("edges"), or null when the query was refused. */
    fun connection(body: JsonObject): JsonObject? = body.obj("data")?.values?.firstNotNullOfOrNull { (it as? JsonObject)?.takeIf { o -> o["edges"] is JsonArray } }

    /** The asked account's stories only: Instagram may add the next accounts to the list. */
    fun reelFromConnection(connection: JsonObject, reelId: String): JsonObject? =
        (connection["edges"] as JsonArray).mapNotNull { (it as? JsonObject)?.obj("node") }
            .firstOrNull { n -> listOf("id", "pk").any { (n[it] as? JsonPrimitive)?.contentOrNull == reelId } }

    fun queryError(body: JsonObject): String =
        ((body["errors"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("message") ?: body.str("errorSummary") ?: "answer keys: ${body.keys.take(6)}"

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
        val variants = if (isVideo) videoVariants(m) else emptyList()
        val top = variants.firstOrNull()
        return MediaItem(
            url = top?.url ?: url, isVideo = isVideo, thumb = image?.str("url"),
            width = main.int("width") ?: 0, height = main.int("height") ?: 0,
            durationSec = m.num("video_duration"), takenAt = m.long("taken_at"),
            id = (m["pk"] as? JsonPrimitive)?.contentOrNull ?: m.str("id")?.substringBefore('_'),
            variants = variants,
        )
    }

    /**
     * Every quality of a video, best first. "video_versions" are single files with sound, but Instagram
     * often gives only small ones there; the sharp ones (up to 1080p) are in "video_dash_manifest",
     * as a video-only file plus a separate sound file, which Fitch joins after download (as yt-dlp does).
     */
    fun videoVariants(m: JsonObject): List<VideoVariant> {
        val plain = (m["video_versions"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.mapNotNull { v ->
            val u = v.str("url")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            VideoVariant(shortSide(v.int("width") ?: 0, v.int("height") ?: 0), u, null, m.str("video_codec")) to 0L
        } ?: emptyList()
        // Without a sound file, a DASH video would be silent: then only use it when the video has no sound anyway.
        val dash = (m.str("video_dash_manifest")?.let { dash(it) } ?: emptyList())
            .filter { it.audioUrl != null || m.bool("has_audio") == false }
        // Larger first; at the same size a single file (no joining) wins unless the DASH one is clearly better.
        return (dash.map { it to 1L } + plain).sortedWith(compareByDescending<Pair<VideoVariant, Long>> { it.first.height }.thenBy { it.second })
            .map { it.first }.distinctBy { it.height }
    }

    /** Video-only files in a DASH manifest (H.264 first at each size), each paired with the best AAC sound file. */
    fun dash(xml: String): List<VideoVariant> {
        data class Rep(val mime: String, val codecs: String, val w: Int, val h: Int, val bw: Long, val url: String)
        val reps = Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { r ->
            val attrs = r.groupValues[1]
            fun a(name: String) = Regex("""\b$name="([^"]*)"""").find(attrs)?.groupValues?.get(1)
            val url = Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""").find(r.groupValues[2])?.groupValues?.get(1)?.let(::xmlDecode)?.trim()
                ?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            Rep(a("mimeType") ?: "", (a("codecs") ?: "").lowercase(), a("width")?.toIntOrNull() ?: 0, a("height")?.toIntOrNull() ?: 0, a("bandwidth")?.toLongOrNull() ?: 0, url)
        }.toList()
        // The adaptation set may hold the type instead of each representation.
        val audio = reps.filter { (it.mime.startsWith("audio") || it.codecs.startsWith("mp4a")) && it.codecs.let { c -> c.isEmpty() || c.startsWith("mp4a") } }
            .maxByOrNull { it.bw }?.url ?: audioFromSets(xml)
        // H.264/H.265 join as they are; VP9 joins with the sound converted to Opus (WEBM); AV1 as MP4 on newer phones.
        fun rank(c: String) = when { c.startsWith("avc") -> 0; c.startsWith("hev") || c.startsWith("hvc") -> 1; c.startsWith("vp09") || c.startsWith("vp9") -> 2; c.startsWith("av01") -> 3; else -> 9 }
        val videos = reps.filter { it.h > 0 && rank(it.codecs) < 9 && com.chanuka.fitch.engine.PhoneCan.joinInMp4(it.codecs) }
        return videos.sortedWith(compareByDescending<Rep> { shortSide(it.w, it.h) }.thenBy { rank(it.codecs) }.thenByDescending { it.bw })
            .map { VideoVariant(shortSide(it.w, it.h), it.url, audio, it.codecs) }
    }

    /** The first sound file of an audio set, when its representations don't say they are audio. */
    private fun audioFromSets(xml: String): String? {
        val set = Regex("""<AdaptationSet\b[^>]*(?:contentType="audio"|mimeType="audio/mp4")[^>]*>(.*?)</AdaptationSet>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: return null
        return Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""").find(set)?.groupValues?.get(1)?.let(::xmlDecode)?.trim()?.takeIf { it.startsWith("https://") }
    }

    private fun shortSide(w: Int, h: Int) = if (w in 1 until h) w else h

    private fun xmlDecode(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")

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
