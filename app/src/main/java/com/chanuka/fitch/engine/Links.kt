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
        return runCatching { URI(https).host }.getOrNull()?.takeIf { it.contains('.') }?.let { unwrap(https) }
    }

    /** Every different web link in a text, for pasting several at once. */
    fun allUrls(text: String?): List<String> =
        if (text.isNullOrBlank()) emptyList()
        else urlPattern.findAll(text).mapNotNull { firstUrl(it.value) }.distinctBy(::key).take(50).toList()

    /** The same post or video gives the same key, however its link was shared. */
    fun key(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return url
        val path = (uri.rawPath ?: "").trimEnd('/')
        fun q(name: String) = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
        val last = path.substringAfterLast('/')
        return when {
            host == "youtu.be" -> "yt:$last"
            host.endsWith("youtube.com") -> q("v")?.let { "yt:$it" } ?: if (path.startsWith("/shorts/") || path.startsWith("/live/")) "yt:$last" else q("list")?.let { "ytlist:$it" } ?: "$host$path"
            host.endsWith("instagram.com") -> when (val ig = instagram(path.split('/').filter { it.isNotEmpty() })) {
                is IgLink.Post -> "ig:${ig.shortcode}"
                else -> "$host$path"
            }
            host.endsWith("facebook.com") -> "fb:$path" + listOf("v", "fbid", "story_fbid", "id", "set").mapNotNull { n -> q(n)?.let { "&$n=$it" } }.joinToString("")
            else -> "$host$path" + (uri.rawQuery?.let { "?$it" } ?: "")
        }
    }

    /** The playlist behind a YouTube link, or null. Mixes ("RD…") are endless and personal, so they don't count. */
    fun playlist(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!(host.endsWith("youtube.com") || host == "youtu.be")) return null
        val id = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("list=") }?.substringAfter('=') ?: return null
        return if (id.isEmpty() || id.startsWith("RD") || id == "WL" || id == "LL") null else "https://www.youtube.com/playlist?list=$id"
    }

    /** True when the link is only a playlist, not one video in it. */
    fun isOnlyPlaylist(url: String) = playlist(url) != null && "/playlist" in url.substringBefore('?')

    fun parse(url: String): LinkInfo? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        val segs = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
        return when {
            host.endsWith("youtube.com") || host == "youtu.be" -> LinkInfo(url, Site.YOUTUBE)
            host.endsWith("instagram.com") || host == "instagr.am" -> LinkInfo(url, Site.INSTAGRAM, ig = instagram(segs))
            host.endsWith("facebook.com") || host == "fb.watch" || host == "fb.com" || host == "fb.me" -> LinkInfo(url, Site.FACEBOOK, fb = facebook(host, segs, uri.rawQuery))
            host.endsWith("tiktok.com") -> LinkInfo(url, Site.TIKTOK)
            host == "x.com" || host.endsWith("twitter.com") -> LinkInfo(url, Site.X)
            else -> LinkInfo(url, Site.OTHER)
        }
    }

    private val reserved = setOf("explore", "accounts", "direct", "about", "legal", "developer", "web", "api", "reels", "stories", "p", "reel", "tv", "s", "share")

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

    /**
     * Short links that say nothing sure about what is behind them: facebook.com/share/… (also /v/, /r/, /p/),
     * fb.watch, fb.me and instagram.com/share/…. Fitch asks the site where they lead before anything else.
     */
    fun isShort(url: String): Boolean =
        Regex("""^https://(([a-z]+\.)?(facebook|instagram)\.com/share/|(www\.)?(fb\.watch|fb\.me|fb\.com|instagr\.am)/).+""", RegexOption.IGNORE_CASE).containsMatchIn(url)

    /** The real address inside a "you are leaving" link (l.facebook.com/l.php?u=…, l.instagram.com, google.com/url). */
    fun unwrap(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host?.lowercase() ?: return url
        val name = when {
            host in setOf("l.facebook.com", "lm.facebook.com", "l.instagram.com") -> listOf("u")
            host.removePrefix("www.") == "google.com" && uri.path == "/url" -> listOf("q", "url")
            else -> return url
        }
        val inner = uri.rawQuery?.split('&')?.firstOrNull { it.substringBefore('=') in name }?.substringAfter('=') ?: return url
        return runCatching { java.net.URLDecoder.decode(inner, "UTF-8") }.getOrNull()?.let { firstUrl(it) } ?: url
    }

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
