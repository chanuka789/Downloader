package com.chanuka.fitch.engine.social

import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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

    fun cookie(name: String): String? = cookies?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    fun getText(url: String, headers: Map<String, String> = emptyMap()): String = send(url, headers, null)

    /** A form POST, used for Instagram's own post query. */
    fun postForm(url: String, form: Map<String, String>, headers: Map<String, String> = emptyMap()): JsonObject {
        val text = send(url, headers + ("Accept" to "*/*"), form)
        return parseJson(text, url)
    }

    private fun send(url: String, headers: Map<String, String>, form: Map<String, String>?): String {
        val host = url.toHttpHost()
        require(url.startsWith("https://") && (host == allowedHost || host.endsWith(".$allowedHost"))) { "Wrong address" }
        val req = Request.Builder().url(url).header("User-Agent", userAgent).header("Accept-Language", "en-US,en;q=0.9")
            .apply { if (cookies != null) header("Cookie", cookies) }
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .apply { if (form != null) post(okhttp3.FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()) }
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
        parseJson(getText(url, headers + ("Accept" to "application/json")), url)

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
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

private fun String.toHttpHost(): String = runCatching { java.net.URI(this).host.lowercase() }.getOrDefault("")
