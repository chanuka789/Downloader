package com.chanuka.fitch.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Facebook tells only the highest speed of a video, which made the sizes in the popup up to twice too big.
 * So its file server is asked for the real size of each file (only the size, nothing is downloaded).
 */
object RealSizes {
    private val client = OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS).build()

    suspend fun of(p: Preview, urls: Map<String, String>): Preview = coroutineScope {
        val ids = p.videoOptions.flatMap { it.mp4?.split('+').orEmpty() }.distinct().filter { urls[it]?.startsWith("https://") == true }
        val sizes = ids.map { id -> async(Dispatchers.IO) { id to ask(urls.getValue(id)) } }.awaitAll().mapNotNull { (id, n) -> n?.let { id to it } }.toMap()
        apply(p, sizes)
    }

    /** An option gets the sum of its files when all are known; otherwise it keeps its estimate. */
    fun apply(p: Preview, sizes: Map<String, Long>): Preview = p.copy(videoOptions = p.videoOptions.map { o ->
        val parts = o.mp4?.split('+')?.map { sizes[it] }
        if (parts.isNullOrEmpty() || parts.any { it == null }) o else o.copy(sizeBytes = parts.sumOf { it!! })
    })

    private fun ask(url: String): Long? = runCatching {
        client.newCall(Request.Builder().url(url).head().header("Accept-Encoding", "identity").build()).execute().use { r ->
            r.header("Content-Length")?.toLongOrNull()?.takeIf { r.isSuccessful && it > 0 }
        }
    }.getOrNull()
}
