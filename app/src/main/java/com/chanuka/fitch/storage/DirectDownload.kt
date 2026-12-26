package com.chanuka.fitch.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** The file server no longer knows this link: Instagram and Facebook links stop working after some hours. */
class LinkExpired(code: Int) : IOException("The link to this file has expired ($code). Share the post again.")

/** Downloads one file from a direct link (photos and videos from Instagram and Facebook). No cookies are sent to file servers. */
object DirectDownload {
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** A half-finished [to] is continued where it stopped, when the server can do that. */
    suspend fun fetch(url: String, to: File, userAgent: String, onBytes: suspend (Long, Long) -> Unit): Unit = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only secure links are downloaded." }
        val have = to.length()
        val req = Request.Builder().url(url).header("User-Agent", userAgent)
            .apply { if (have > 0) header("Range", "bytes=$have-").header("Accept-Encoding", "identity") }.build()
        client.newCall(req).execute().use { res ->
            if (res.code == 416 && have > 0) {
                // Nothing after what we have: it was already complete, if the size matches.
                if (res.header("Content-Range")?.substringAfter('/')?.toLongOrNull() == have) return@withContext
                to.delete()
                throw IOException("The file changed on the server. Try again.")
            }
            if (res.code == 403 || res.code == 404 || res.code == 410) throw LinkExpired(res.code)
            if (!res.isSuccessful) throw IOException("The file server answered ${res.code}. Try again.")
            val body = res.body ?: throw IOException("Empty answer")
            val append = res.code == 206
            var done = if (append) have else 0L
            val total = body.contentLength().let { if (it > 0) it + done else it }
            FileOutputStream(to, append).use { out ->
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
            if (total > 0 && done < total) throw IOException("The connection stopped before the file was complete. Try again.")
        }
    }
}
