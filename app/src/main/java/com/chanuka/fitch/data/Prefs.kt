package com.chanuka.fitch.data

import android.content.Context
import com.chanuka.fitch.engine.Site
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The choices the popup remembers for one site. */
@Serializable
data class Choice(
    val mode: String = "VIDEO",
    val height: Int = 1080,
    val container: String = "MP4",
    val audioFormat: String = "M4A",
    val bitrate: Int = 320,
)

@Serializable
data class Settings(
    val lock: Boolean = true,
    val autoUpdateEngine: Boolean = true,
    val nightlyEngine: Boolean = false,
    val defaults: Choice = Choice(),
    /** Sites where the popup skips its options and starts at once with the saved choice. */
    val remember: Map<String, Choice> = emptyMap(),
    val bulkWarningSeen: Boolean = false,
    /** aria2c with 16 connections per file: much faster on most connections. */
    val turbo: Boolean = true,
    /** When Turbo last failed on this phone; Fitch then skips it for 3 days and uses normal downloads. */
    val turboFailedAt: Long = 0,
    /** Downloads wait until the phone is on Wi-Fi (or another connection without a data limit). */
    val wifiOnly: Boolean = false,
    /** Your own folder (picked with Android's folder picker); null = Download/Fitch. */
    val saveTree: String? = null,
    val gallery: Boolean = true,
    /** Sites that signed Fitch out since the last sign-in. */
    val expired: Set<String> = emptySet(),
    val sessionsCheckedAt: Long = 0,
    val updateAlerts: Boolean = true,
    val updateCheckedAt: Long = 0,
    /** A newer Fitch on GitHub, like "1.5.0". */
    val newVersion: String? = null,
) {
    fun remembered(site: Site): Choice? = remember[site.name]?.normal()
    val turboNow: Boolean get() = turbo && System.currentTimeMillis() - turboFailedAt > 3L * 24 * 3600_000
}

/** Older versions offered MP3 and MKV, which need FFmpeg: they become M4A and MP4. */
fun Choice.normal(): Choice = copy(
    // "Best" / "HD file" was saved as 0, which then picked the lowest quality of the next video.
    height = if (height > 0) height else 1080,
    audioFormat = if (audioFormat == "OPUS") "OPUS" else "M4A",
    container = if (container == "WEBM") "WEBM" else "MP4",
)

/** Plain settings (nothing secret here; sessions live in [SecretBox]). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("fitch_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow(load())
    val settings: StateFlow<Settings> = state

    private fun load(): Settings = sp.getString("s", null)?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()

    fun update(change: (Settings) -> Settings) {
        val next = change(state.value)
        state.value = next
        sp.edit().putString("s", json.encodeToString(Settings.serializer(), next)).apply()
    }

    fun wipe() {
        sp.edit().clear().commit()
        state.value = Settings()
    }
}
