package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * HTTPS requests to Instagram or Facebook with your session cookies. Cookies are only ever
 * sent to that site's own address (instagram.com / facebook.com), never to file servers.
 */
class SocialHttp(
    private val site: Site,
    private val cookies: String?,
    private val userAgent: String,
    private val client: OkHttpClient = defaultClient,
) {
    private val allowedHost = when (site) { Site.INSTAGRAM -> "instagram.com"; Site.FACEBOOK -> "facebook.com"; else -> "" }

    private val shortHosts = when (site) { Site.INSTAGRAM -> setOf("instagr.am", "www.instagr.am"); Site.FACEBOOK -> setOf("fb.watch", "www.fb.watch", "fb.com", "www.fb.com", "fb.me"); else -> emptySet() }

    fun cookie(name: String): String? = cookies?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    fun getText(url: String, headers: Map<String, String> = emptyMap()): String = send(url, headers)

    /**
     * Where a short link leads, without opening the last page. Only this site's own addresses are followed;
     * a sign-in page is not followed, so the real address behind it is what comes back.
     */
    fun resolve(url: String): String {
        var at = url
        val once = client.newBuilder().followRedirects(false).build()
        repeat(4) {
            val host = at.toHttpHost()
            val own = host == allowedHost || host.endsWith(".$allowedHost")
            if (!at.startsWith("https://") || !(own || host in shortHosts)) return url
            // As a computer: phones get a page here instead of the real address.
            val req = Request.Builder().url(at).header("User-Agent", DESKTOP_AGENT)
                .header("Accept", "text/html,application/xhtml+xml").header("Sec-Fetch-Mode", "navigate").header("Sec-Fetch-Dest", "document").header("Sec-Fetch-Site", "none")
                // The sign-in goes only to the site itself, never to its short-link addresses.
                .apply { if (cookies != null && own) header("Cookie", cookies) }.build()
            val next = try {
                once.newCall(req).execute().use { res -> if (res.isRedirect) res.header("Location")?.let { res.request.url.resolve(it)?.toString() } else null }
            } catch (e: UnknownHostException) {
                throw ReadProblem.Offline()
            } catch (e: IOException) {
                throw ReadProblem.Failed("The connection to ${site.label} failed. Try again.", e.message)
            } ?: return at
            if (next.substringBefore('?').let { "/login" in it || "/checkpoint" in it }) return at
            at = next
        }
        return at
    }

    /** Sends a form, the way the site's own pages ask for data. */
    fun postForm(url: String, form: Map<String, String>, headers: Map<String, String>): JsonObject =
        parseJson(send(url, headers, FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()), url)

    private fun send(url: String, headers: Map<String, String>, form: FormBody? = null): String {
        val host = url.toHttpHost()
        require(url.startsWith("https://") && (host == allowedHost || host.endsWith(".$allowedHost"))) { "Wrong address" }
        val req = Request.Builder().url(url).header("User-Agent", agentFor(site, userAgent)!!).header("Accept-Language", "en-US,en;q=0.9")
            .apply { if (cookies != null) header("Cookie", cookies) }
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .apply { if (form != null) post(form) }
            .build()
        try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string() ?: ""
                val detail = "HTTP ${res.code} ${res.header("Content-Type")?.substringBefore(';') ?: ""} from ${res.request.url.host}${res.request.url.encodedPath}" +
                    (serverMessage(body)?.let { ": $it" } ?: "")
                if (res.code == 401 || res.code == 403 || body.contains("\"require_login\":true") || body.contains("login_required") ||
                    res.request.url.encodedPath.contains("/accounts/login") || res.request.url.encodedPath.startsWith("/login")
                ) throw ReadProblem.SignInNeeded(site, "Sign in to ${site.label} in Fitch to download this.", detail)
                if (res.code == 429) throw ReadProblem.Failed("${site.label} asked Fitch to slow down. Wait a few minutes and try again.", detail)
                if (res.code == 404) throw ReadProblem.NothingFound("This was not found. It may be removed, or only visible to people the owner allows.", detail)
                if (!res.isSuccessful) throw ReadProblem.Failed("${site.label} answered with an error (${res.code}). Try again later.", detail)
                if (body.contains("\"checkpoint_required\"") || body.contains("challenge_required")) {
                    throw ReadProblem.SignInNeeded(site, "${site.label} wants a security check. Open Accounts in Fitch and sign in again.", detail)
                }
                return body
            }
        } catch (e: UnknownHostException) {
            throw ReadProblem.Offline()
        } catch (e: IOException) {
            throw ReadProblem.Failed("The connection to ${site.label} failed. Try again.", e.message)
        }
    }

    fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonObject =
        parseJson(getText(url, mapOf("Accept" to "application/json") + headers), url)

    /** Not JSON means a web page came back instead of data: say what page it was, so the cause can be seen. */
    private fun parseJson(text: String, url: String): JsonObject =
        runCatching { lenientJson.parseToJsonElement(text.removePrefix("for (;;);")).jsonObject }.getOrElse {
            val title = Regex("""<title>\s*([^<]{1,80}?)\s*</title>""").find(text)?.groupValues?.get(1)?.replace("&bull;", "·")
            val path = runCatching { java.net.URI(url).path }.getOrDefault("")
            val what = "A web page came back instead of data from $path" + (title?.let { " (\"$it\")" } ?: "") + ", ${text.length} characters"
            if (title != null && title.contains("login", ignoreCase = true)) throw ReadProblem.SignInNeeded(site, "${site.label} signed you out. Open Accounts in Fitch and sign in again.", what)
            throw ReadProblem.Failed("${site.label} sent a page Fitch couldn't read.", what)
        }

    /** The short "message" Instagram or Facebook put in an error answer, if any (no cookies are in it). */
    private fun serverMessage(body: String): String? =
        Regex("\"message\"\\s*:\\s*\"([^\"]{1,120})\"").find(body)?.groupValues?.get(1)

    companion object {
        /** Facebook gives phone browsers an empty page that fills itself later; only computers get the photos and stories in it. */
        const val DESKTOP_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"

        /** The browser name to use for a site; also for yt-dlp. Facebook's videos can't be read as a phone, signed in or not. */
        fun agentFor(site: Site, own: String?): String? = if (site == Site.FACEBOOK) DESKTOP_AGENT else own

        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

private fun String.toHttpHost(): String = runCatching { java.net.URI(this).host.lowercase() }.getOrDefault("")
