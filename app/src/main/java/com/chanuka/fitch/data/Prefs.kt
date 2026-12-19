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
    val audioFormat: String = "MP3",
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
) {
    fun remembered(site: Site): Choice? = remember[site.name]
}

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
