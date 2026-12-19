package com.chanuka.fitch.data

import android.content.Context
import com.chanuka.fitch.engine.Site
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A signed-in Instagram or Facebook session: only cookies, never a password. */
@Serializable
data class Session(val cookies: String, val userAgent: String, val name: String? = null, val savedAt: Long = System.currentTimeMillis())

/**
 * Keeps sessions encrypted with the Android Keystore. A session is decrypted only in memory,
 * and for yt-dlp written to a temporary cookie file in the app's private folder, deleted after the job.
 */
class Sessions(private val context: Context, private val box: SecretBox) {
    private val json = Json { ignoreUnknownKeys = true }
    private val signedIn = MutableStateFlow(Site.entries.associateWith { has(it) })
    val status: StateFlow<Map<Site, Boolean>> = signedIn

    private fun key(site: Site) = "session_${site.name.lowercase()}"

    fun has(site: Site) = box.has(key(site))

    fun get(site: Site): Session? = box.get(key(site))?.let { runCatching { json.decodeFromString<Session>(it) }.getOrNull() }

    fun save(site: Site, session: Session) {
        box.put(key(site), json.encodeToString(Session.serializer(), session))
        refresh()
    }

    fun signOut(site: Site) {
        box.put(key(site), null)
        refresh()
    }

    fun refresh() { signedIn.value = Site.entries.associateWith { has(it) } }

    /** A cookie file for yt-dlp in the private cache, or null when not signed in. The caller deletes it. */
    fun cookieFile(site: Site, jobKey: String): File? {
        val s = get(site) ?: return null
        val dir = File(context.noBackupFilesDir, "cookies").apply { mkdirs() }
        return File(dir, "$jobKey.txt").apply { writeText(CookieFile.netscape(site, s.cookies)) }
    }

    companion object {
        /** Removes every cookie file left behind (for example after a crash). */
        fun cleanCookieFiles(context: Context) {
            File(context.noBackupFilesDir, "cookies").listFiles()?.forEach { it.delete() }
        }
    }
}

/** Writes cookies in the Netscape format yt-dlp reads. */
object CookieFile {
    fun netscape(site: Site, cookieHeader: String, now: Long = System.currentTimeMillis()): String {
        val domain = when (site) { Site.INSTAGRAM -> ".instagram.com"; Site.FACEBOOK -> ".facebook.com"; else -> return "" }
        val expires = now / 1000 + 365L * 24 * 3600
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        cookieHeader.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=').trim()
            if (name.isNotEmpty() && !name.contains('\t') && !value.contains('\t') && !value.contains('\n')) {
                sb.append(domain).append("\tTRUE\t/\tTRUE\t").append(expires).append('\t').append(name).append('\t').append(value).append('\n')
            }
        }
        return sb.toString()
    }
}
