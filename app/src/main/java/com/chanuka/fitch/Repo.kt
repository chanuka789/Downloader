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
    val db = FitchDatabase.create(context)
    val engines = Engines(context) { prefs.settings.value.turboNow }
    val saver = Saver(context)
    val userAgent: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault(
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        )
    }
    val resolver by lazy { Resolver(engines, sessions, userAgent) }
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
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
        Jobs.enqueue(context, id)
        return id
    }

    suspend fun retry(job: DownloadJob) {
        db.downloads().update(job.copy(status = "QUEUED", error = null, progress = 0f, itemsDone = 0, speed = null))
        Jobs.enqueue(context, job.id)
    }

    fun remember(site: com.chanuka.fitch.engine.Site, choice: Choice?) = prefs.update { s ->
        s.copy(remember = if (choice == null) s.remember - site.name else s.remember + (site.name to choice))
    }

    companion object {
        @Volatile private var instance: Repo? = null
        fun get(context: Context): Repo = instance ?: synchronized(this) { instance ?: Repo(context.applicationContext).also { instance = it } }
    }
}
