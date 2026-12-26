package com.chanuka.fitch.data

import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.social.Facebook
import com.chanuka.fitch.engine.social.Instagram
import com.chanuka.fitch.engine.social.SocialHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Knows when Instagram or Facebook ended the sign-in, so Fitch can say so before a download fails. */
class Accounts(private val prefs: Prefs, private val sessions: Sessions) {

    /** A reading said "sign in": remember it, unless the site only asked to wait. */
    fun signedOut(e: ReadProblem.SignInNeeded) {
        if (sessions.has(e.site) && !isOnlyWait(e)) mark(e.site, true)
    }

    fun signedIn(site: Site) = mark(site, false)

    /** Asks each site once a day (or when [now]) whether the sign-in still works. */
    suspend fun check(now: Boolean = false) = withContext(Dispatchers.IO) {
        if (!now && System.currentTimeMillis() - prefs.settings.value.sessionsCheckedAt < DAY) return@withContext
        for (site in listOf(Site.INSTAGRAM, Site.FACEBOOK)) {
            val s = sessions.get(site) ?: continue
            val http = SocialHttp(site, s.cookies, s.userAgent)
            try {
                if (site == Site.INSTAGRAM) Instagram(http).checkSignIn() else Facebook(http).checkSignIn()
                mark(site, false)
            } catch (e: ReadProblem.SignInNeeded) {
                signedOut(e)
            } catch (_: ReadProblem) {
                // No network, or a busy site: that says nothing about the sign-in.
            }
        }
        prefs.update { it.copy(sessionsCheckedAt = System.currentTimeMillis()) }
    }

    private fun isOnlyWait(e: ReadProblem) = e.detail?.contains("wait a few minutes", ignoreCase = true) == true

    private fun mark(site: Site, out: Boolean) {
        if ((site.name in prefs.settings.value.expired) != out) prefs.update { it.copy(expired = if (out) it.expired + site.name else it.expired - site.name) }
    }

    private companion object { const val DAY = 24 * 3600_000L }
}
