package com.chanuka.fitch.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** A first look at a link (title, channel, picture) in under a second, shown while yt-dlp reads the rest. */
data class Peek(val title: String, val author: String?, val thumbnail: String?)

object Peeker {
    private val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()

    /** YouTube's public oEmbed address gives the title and picture at once. Other sites: null. */
    fun peek(link: LinkInfo): Peek? = runCatching {
        if (link.site != Site.YOUTUBE) return null
        val url = "https://www.youtube.com/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json").addQueryParameter("url", link.url).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) return null
            parse(res.body?.string() ?: return null)
        }
    }.getOrNull()

    fun parse(text: String): Peek? {
        val o = Json.parseToJsonElement(text).jsonObject
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        return Peek(o.s("title") ?: return null, o.s("author_name"), o.s("thumbnail_url"))
    }
}
