package com.chanuka.fitch.data

import com.chanuka.fitch.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** Looks once a day for a newer Fitch on its GitHub Releases page. Nothing about you or the phone is sent. */
class Updates(private val prefs: Prefs) {
    suspend fun check(now: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val s = prefs.settings.value
        if (!now && (!s.updateAlerts || System.currentTimeMillis() - s.updateCheckedAt < 24 * 3600_000L)) return@withContext false
        val tag = runCatching {
            OkHttpClient().newCall(Request.Builder().url(API).header("Accept", "application/vnd.github+json").header("User-Agent", "Fitch").build()).execute().use { r ->
                if (r.code == 404) "" else if (!r.isSuccessful) null
                else (Json.parseToJsonElement(r.body!!.string()).jsonObject["tag_name"] as? JsonPrimitive)?.contentOrNull
            }
        }.getOrNull() ?: return@withContext false
        val version = tag.removePrefix("v")
        prefs.update { it.copy(updateCheckedAt = System.currentTimeMillis(), newVersion = version.takeIf { v -> isNewer(v, BuildConfig.VERSION_NAME) }) }
        true
    }

    companion object {
        private const val API = "https://api.github.com/repos/chanuka789/Downloader/releases/latest"
        const val PAGE = "https://github.com/chanuka789/Downloader/releases/latest"

        fun isNewer(a: String, b: String): Boolean {
            fun parts(v: String) = v.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val x = parts(a); val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0); if (d != 0) return d > 0 }
            return false
        }
    }
}
