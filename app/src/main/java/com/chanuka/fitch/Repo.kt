package com.chanuka.fitch

import android.content.Context
import android.webkit.WebSettings
import com.chanuka.fitch.data.Choice
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.FitchDatabase
import com.chanuka.fitch.data.Prefs
import com.chanuka.fitch.data.SecretBox
import com.chanuka.fitch.data.Sessions
import com.chanuka.fitch.engine.DownloadRequest
import com.chanuka.fitch.engine.Engines
import com.chanuka.fitch.engine.Resolver
import com.chanuka.fitch.storage.Saver
import com.chanuka.fitch.work.Jobs
import kotlinx.serialization.json.Json

/** One place that holds the app's parts, like Tally's repository. */
class Repo private constructor(val context: Context) {
    val prefs = Prefs(context)
    val box = SecretBox(context)
    val sessions = Sessions(context, box)
    val accounts = com.chanuka.fitch.data.Accounts(prefs, sessions)
    val updates = com.chanuka.fitch.data.Updates(prefs)
    val db = FitchDatabase.create(context)
    val engines = Engines(context) { prefs.settings.value.turboNow }
    val saver = Saver(context) { prefs.settings.value.saveTree }
    val userAgent: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault(
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        )
    }
    val resolver by lazy { Resolver(engines, sessions, userAgent) }
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val trash by lazy { com.chanuka.fitch.ui.components.Trash(this) }
    /** For work that must finish even when the popup closes (starting a download). */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    /** Saves the job and starts it in the background. Returns its id. */
    suspend fun start(request: DownloadRequest, summary: String): Long {
        val count = if (request.engine == "DIRECT") request.items.size else 1
        val id = db.downloads().insert(
            DownloadJob(
                title = request.title, site = request.site.name, thumbnail = request.thumbnail, summary = summary,
                itemCount = count, request = json.encodeToString(DownloadRequest.serializer(), request),
            ),
        )
        Jobs.kick(context)
        return id
    }

    suspend fun retry(job: DownloadJob) {
        db.downloads().requeue(job.id)
        Jobs.kick(context)
    }

    /** Many links at once: each is read in the background and saved with your usual choice. */
    suspend fun startAll(links: List<Pair<com.chanuka.fitch.engine.LinkInfo, com.chanuka.fitch.engine.PlaylistVideo?>>, choice: Choice) {
        for ((link, video) in links) {
            val r = DownloadRequest(
                url = link.url, site = link.site, title = video?.title ?: link.url, thumbnail = video?.thumbnail, engine = "AUTO",
                mode = choice.mode, height = choice.height, container = choice.container, audioFormat = choice.audioFormat, turbo = prefs.settings.value.turboNow,
            )
            db.downloads().insert(DownloadJob(title = r.title, site = r.site.name, thumbnail = r.thumbnail, summary = if (choice.mode == "AUDIO") choice.audioFormat else "${choice.height}p",
                request = json.encodeToString(DownloadRequest.serializer(), r)))
        }
        Jobs.kick(context)
    }

    fun files(j: DownloadJob): List<com.chanuka.fitch.data.SavedFile> =
        runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(com.chanuka.fitch.data.SavedFile.serializer()), j.files) }.getOrDefault(emptyList())

    /** Finished downloads by what they came from (see [com.chanuka.fitch.engine.Links.key]), for "you saved this before". */
    suspend fun savedBefore(): Map<String, DownloadJob> = db.downloads().finished().reversed().mapNotNull { j ->
        runCatching { json.decodeFromString(DownloadRequest.serializer(), j.request).url }.getOrNull()?.let { com.chanuka.fitch.engine.Links.key(it) to j }
    }.toMap()

    /** Removes a finished download: its files, its picture and its line in the list. */
    suspend fun delete(j: DownloadJob) {
        files(j).forEach { saver.delete(it) }
        com.chanuka.fitch.storage.Thumbs.delete(context, j.id)
        db.downloads().delete(j.id)
    }

    fun remember(site: com.chanuka.fitch.engine.Site, choice: Choice?) = prefs.update { s ->
        s.copy(remember = if (choice == null) s.remember - site.name else s.remember + (site.name to choice))
    }

    companion object {
        @Volatile private var instance: Repo? = null
        fun get(context: Context): Repo = instance ?: synchronized(this) { instance ?: Repo(context.applicationContext).also { instance = it } }
    }
}
