package com.chanuka.fitch.storage

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Downloads one file from a direct link (photos and videos from Instagram and Facebook). No cookies are sent to file servers. */
object DirectDownload {
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    suspend fun fetch(url: String, to: File, userAgent: String, onBytes: suspend (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only secure links are downloaded." }
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("The file server answered ${res.code}. The link may have expired: open the post again and retry.")
            val body = res.body ?: throw IOException("Empty answer")
            val total = body.contentLength()
            var done = 0L
            to.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onBytes(done, total)
                    }
                }
            }
        }
    }
}
