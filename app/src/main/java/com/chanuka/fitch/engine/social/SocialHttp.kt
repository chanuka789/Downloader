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

    fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val host = url.toHttpHost()
        require(url.startsWith("https://") && (host == allowedHost || host.endsWith(".$allowedHost"))) { "Wrong address" }
        val req = Request.Builder().url(url).header("User-Agent", userAgent).header("Accept-Language", "en-US,en;q=0.9")
            .apply { if (cookies != null) header("Cookie", cookies) }
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string() ?: ""
                val detail = "HTTP ${res.code} from ${res.request.url.host}${res.request.url.encodedPath}"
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

    fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonObject {
        val text = getText(url, headers + ("Accept" to "application/json"))
        return runCatching { lenientJson.parseToJsonElement(text).jsonObject }
            .getOrElse { throw ReadProblem.SignInNeeded(site, "Sign in to ${site.label} in Fitch to download this.") }
    }

    companion object {
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

private fun String.toHttpHost(): String = runCatching { java.net.URI(this).host.lowercase() }.getOrDefault("")
