package com.chanuka.fitch.engine

import java.net.URI
import java.util.Base64

/** Where a link comes from. [folder] is the sub-folder under Download/Fitch. */
enum class Site(val label: String, val folder: String) {
    YOUTUBE("YouTube", "YouTube"),
    INSTAGRAM("Instagram", "Instagram"),
    FACEBOOK("Facebook", "Facebook"),
    TIKTOK("TikTok", "TikTok"),
    X("X", "X"),
    OTHER("Web", "Other"),
}

/** What kind of Instagram page a link points at. */
sealed interface IgLink {
    data class Post(val shortcode: String) : IgLink
    data class Story(val username: String, val storyId: String?) : IgLink
    data class Highlight(val id: String) : IgLink
    data class Profile(val username: String) : IgLink
}

/** What kind of Facebook page a link points at. */
enum class FbKind { VIDEO, PHOTO, ALBUM, STORY, POST }

data class LinkInfo(val url: String, val site: Site, val ig: IgLink? = null, val fb: FbKind? = null)

object Links {
    private val urlPattern = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

    /**
     * The first web link in shared text. Apps often add words around the link
     * ("Watch this! https://… via App"), so the link is searched for, not assumed.
     * Plain http is upgraded to https: Fitch never uses unencrypted connections.
     */
    fun firstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val raw = urlPattern.find(text)?.value ?: return null
        val trimmed = raw.trimEnd('.', ',', ')', ']', '!', ';', '…')
        val https = if (trimmed.startsWith("http://", ignoreCase = true)) "https://" + trimmed.substring(7) else trimmed
        return runCatching { URI(https).host }.getOrNull()?.takeIf { it.contains('.') }?.let { https }
    }

    fun parse(url: String): LinkInfo? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        val segs = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
        return when {
            host.endsWith("youtube.com") || host == "youtu.be" -> LinkInfo(url, Site.YOUTUBE)
            host.endsWith("instagram.com") || host == "instagr.am" -> LinkInfo(url, Site.INSTAGRAM, ig = instagram(segs))
            host.endsWith("facebook.com") || host == "fb.watch" || host == "fb.com" -> LinkInfo(url, Site.FACEBOOK, fb = facebook(host, segs, uri.rawQuery))
            host.endsWith("tiktok.com") -> LinkInfo(url, Site.TIKTOK)
            host == "x.com" || host.endsWith("twitter.com") -> LinkInfo(url, Site.X)
            else -> LinkInfo(url, Site.OTHER)
        }
    }

    private val reserved = setOf("explore", "accounts", "direct", "about", "legal", "developer", "web", "api", "reels", "stories", "p", "reel", "tv", "s")

    internal fun instagram(segs: List<String>): IgLink? {
        if (segs.isEmpty()) return null
        val first = segs[0].lowercase()
        return when {
            first in setOf("p", "reel", "reels", "tv") && segs.size >= 2 -> IgLink.Post(segs[1])
            // Newer links: instagram.com/<user>/p/<code> or /<user>/reel/<code>
            segs.size >= 3 && segs[1].lowercase() in setOf("p", "reel", "tv") -> IgLink.Post(segs[2])
            first == "stories" && segs.size >= 3 && segs[1].lowercase() == "highlights" -> IgLink.Highlight(segs[2])
            first == "stories" && segs.size >= 2 -> IgLink.Story(segs[1], segs.getOrNull(2)?.takeIf { it.all(Char::isDigit) })
            // Shared highlight links: /s/<base64 of "highlight:123">
            first == "s" && segs.size >= 2 -> decodeShareId(segs[1])?.let { IgLink.Highlight(it) }
            segs.size == 1 && first !in reserved -> IgLink.Profile(segs[0])
            else -> null
        }
    }

    private fun decodeShareId(code: String): String? = runCatching {
        val text = String(Base64.getUrlDecoder().decode(code.padEnd((code.length + 3) / 4 * 4, '=')))
        text.removePrefix("highlight:").takeIf { text.startsWith("highlight:") && it.all(Char::isDigit) }
    }.getOrNull()

    /** Facebook's short share links (facebook.com/share/abc) say nothing about what is behind them. /share/r and /share/v are videos. */
    fun isFacebookShort(url: String): Boolean =
        Regex("""^https://([a-z]+\.)?facebook\.com/share/(?![rv]/).+""", RegexOption.IGNORE_CASE).containsMatchIn(url)

    /** The address without Facebook's tracking parts; for stories also without "view_single", which hides the other stories. */
    fun cleanFacebook(url: String): String {
        if ("/stories/" in url.substringBefore('?')) return url.substringBefore('?')
        val q = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in setOf("rdid", "share_url", "mibextid") }
        return url.substringBefore('?') + if (q.isEmpty()) "" else "?" + q.joinToString("&")
    }

    /** The account part and the story part of facebook.com/stories/<account>/<story>/. */
    fun facebookStory(url: String): Pair<String?, String?> {
        val segs = url.substringBefore('?').substringAfter("/stories/", "").split('/').filter { it.isNotEmpty() }
            .map { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
        return segs.getOrNull(0) to segs.getOrNull(1)
    }

    internal fun facebook(host: String, segs: List<String>, query: String?): FbKind {
        val path = segs.joinToString("/").lowercase()
        val q = query?.lowercase() ?: ""
        return when {
            host == "fb.watch" -> FbKind.VIDEO
            path.startsWith("stories") || path.contains("/stories/") || path.startsWith("story.php") && !q.contains("story_fbid") -> FbKind.STORY
            path.startsWith("share/r") || path.startsWith("share/v") || path.startsWith("reel") || path.contains("/videos/") ||
                path.startsWith("watch") || path.startsWith("video.php") || path.startsWith("videos") -> FbKind.VIDEO
            path.startsWith("media/set") || path.contains("/albums/") || q.contains("set=a.") && !path.startsWith("photo") -> FbKind.ALBUM
            path.startsWith("photo") || path.contains("/photos/") -> FbKind.PHOTO
            else -> FbKind.POST
        }
    }
}
