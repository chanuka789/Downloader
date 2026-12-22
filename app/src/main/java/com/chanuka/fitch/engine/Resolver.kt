package com.chanuka.fitch.engine

import com.chanuka.fitch.data.Sessions
import com.chanuka.fitch.engine.social.Facebook
import com.chanuka.fitch.engine.social.Instagram
import com.chanuka.fitch.engine.social.SocialHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Picks the right reader for a link: Fitch's Instagram/Facebook readers, or yt-dlp for everything else. */
class Resolver(private val engines: Engines, private val sessions: Sessions, private val defaultUserAgent: String) {

    suspend fun read(link: LinkInfo, processId: String): Preview = withContext(Dispatchers.IO) {
        when (link.site) {
            Site.INSTAGRAM -> instagram(link, processId)
            Site.FACEBOOK -> facebook(link, processId)
            else -> engines.info(link.url, link.site, null, null, processId)
        }
    }

    /** Follows a short share link to the post, story or video behind it. */
    private fun follow(link: LinkInfo, http: SocialHttp): LinkInfo {
        if (!Links.isShort(link.url)) return link
        val to = http.resolve(link.url).let { if (link.site == Site.FACEBOOK) Links.cleanFacebook(it) else it.substringBefore('?') }
        val real = Links.parse(to) ?: return link
        // Still a share link: the site didn't say. yt-dlp may know /share/v and /share/r; nothing knows the others.
        if (Links.isShort(real.url) && real.fb != FbKind.VIDEO) throw ReadProblem.Failed(
            "${link.site.label} didn't say where this short link leads. Open the post in the ${link.site.label} app and share it from there again.", "still ${real.url}")
        return real
    }

    private suspend fun instagram(shared: LinkInfo, processId: String): Preview {
        val session = sessions.get(Site.INSTAGRAM)
        val link = follow(shared, SocialHttp(Site.INSTAGRAM, session?.cookies, session?.userAgent ?: defaultUserAgent))
        val ig = link.ig
        if (session != null && ig != null) {
            val reader = Instagram(SocialHttp(Site.INSTAGRAM, session.cookies, session.userAgent))
            return try {
                reader.read(ig, link.url)
            } catch (e: ReadProblem) {
                if (ig is IgLink.Profile || e is ReadProblem.Offline) throw e
                // Last try: yt-dlp with the same sign-in (posts, reels, and video stories).
                try {
                    ytdlp(link, processId)
                } catch (y: ReadProblem) {
                    val detail = listOfNotNull(e.detail ?: e.message, "3 yt-dlp: " + (y.detail ?: y.message)).joinToString("\n")
                    throw if (e is ReadProblem.SignInNeeded) ReadProblem.SignInNeeded(Site.INSTAGRAM, e.message ?: "", detail)
                    else ReadProblem.Failed(e.message ?: "Instagram didn't give Fitch this post.", detail)
                }
            }
        }
        return when (ig) {
            is IgLink.Story, is IgLink.Highlight -> throw ReadProblem.SignInNeeded(Site.INSTAGRAM, "Instagram only shows stories to signed-in people. Sign in to Instagram in Fitch, then share it again.")
            is IgLink.Profile -> throw ReadProblem.SignInNeeded(Site.INSTAGRAM, "Sign in to Instagram in Fitch to download profile photos.")
            else -> ytdlp(link, processId)
        }
    }

    private suspend fun facebook(shared: LinkInfo, processId: String): Preview {
        val session = sessions.get(Site.FACEBOOK)
        val http = SocialHttp(Site.FACEBOOK, session?.cookies, session?.userAgent ?: defaultUserAgent)
        val link = follow(shared, http)
        return when (link.fb) {
            FbKind.VIDEO -> try { ytdlp(link, processId) } catch (e: ReadProblem) {
                if (e is ReadProblem.Offline) throw e
                // Last try: the video's own page, as a browser shows it.
                try { Facebook(http).video(link.url) } catch (_: ReadProblem) { throw e }
            }
            FbKind.PHOTO, FbKind.ALBUM, FbKind.STORY -> {
                if (session == null && link.fb == FbKind.STORY) throw ReadProblem.SignInNeeded(Site.FACEBOOK, "Facebook only shows stories to signed-in people. Sign in to Facebook in Fitch, then share it again.")
                try { Facebook(http).read(link.fb, link.url) } catch (e: ReadProblem.NothingFound) {
                    if (session == null) throw ReadProblem.SignInNeeded(Site.FACEBOOK, "Sign in to Facebook in Fitch to download this.") else throw e
                }
            }
            else -> try { ytdlp(link, processId) } catch (e: ReadProblem) {
                // A post may hold photos instead of a video.
                try { Facebook(http).read(FbKind.POST, link.url) } catch (_: ReadProblem) { throw e }
            }
        }
    }

    /** With your sign-in first; if that fails on Instagram or Facebook, once more as a visitor, because public videos don't need it. */
    private suspend fun ytdlp(link: LinkInfo, processId: String): Preview {
        val social = link.site == Site.INSTAGRAM || link.site == Site.FACEBOOK
        if (!social || !sessions.has(link.site)) return ytdlp(link, processId, sessions.has(link.site))
        return try { ytdlp(link, processId, true) } catch (e: ReadProblem) {
            if (e is ReadProblem.Offline) throw e
            try { ytdlp(link, processId, false) } catch (_: ReadProblem) { throw e }
        }
    }

    private suspend fun ytdlp(link: LinkInfo, processId: String, signedIn: Boolean): Preview {
        val session = if (signedIn) sessions.get(link.site) else null
        val agent = SocialHttp.agentFor(link.site, session?.userAgent)
        val cookies = session?.let { sessions.cookieFile(link.site, processId) }
        return try {
            if (link.site == Site.YOUTUBE) {
                // Fast read first; the full read (with JavaScript solving) only if it missed qualities.
                val fast = runCatching { engines.info(link.url, link.site, cookies, agent, processId, fast = true) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                if (fast != null && YtDlpArgs.fastIsEnough(fast)) return fast
            }
            engines.info(link.url, link.site, cookies, agent, processId).copy(usedSignIn = session != null)
        } finally {
            cookies?.delete()
        }
    }
}
