package com.chanuka.fitch.work

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.engine.DownloadRequest
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.sizeText
import com.chanuka.fitch.storage.DirectDownload
import com.chanuka.fitch.storage.FileNames
import com.chanuka.fitch.storage.Merger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Runs one download in the background, with a progress notification, then saves the files. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val repo = Repo.get(context)
    private val dao = repo.db.downloads()
    private var lastWrite = 0L

    override suspend fun doWork(): Result {
        val id = inputData.getLong(JOB_ID, -1)
        val finished = AtomicBoolean(false)
        return coroutineScope {
            // yt-dlp runs as its own process: when the job is canceled, stop that process too.
            val watcher = launch { try { awaitCancellation() } finally { if (!finished.get()) cancelRunning(id) } }
            try { run(id) } finally { finished.set(true); watcher.cancel() }
        }
    }

    private suspend fun run(id: Long): Result {
        val job = dao.get(id) ?: return Result.success()
        if (job.state == Status.CANCELED || job.state == Status.DONE) return Result.success()
        val request = repo.json.decodeFromString(DownloadRequest.serializer(), job.request)
        val processId = "job-$id"
        running[id] = processId
        val work = File(applicationContext.cacheDir, "jobs/$id").apply { deleteRecursively(); mkdirs() }
        var cookieFile: File? = null
        try {
            setForeground(foreground(id, job.title, "Starting…", 0f))
            dao.progress(id, 0f, 0, null, 0, 0)
            val saved = mutableListOf<SavedFile>()
            val base = baseName(request)
            if (request.engine == "DIRECT") {
                val total = request.items.size
                request.items.forEachIndexed { i, item ->
                    val ext = FileNames.extFromUrl(item.url, item.isVideo)
                    val f = File(work, "item_$i.$ext")
                    DirectDownload.fetch(item.url, f, repo.userAgent) { done, size ->
                        val p = (i + if (size > 0) done.toFloat() / size else 0f) / total
                        report(id, job.title, p, size, null, 0, i, "${i + 1} of $total")
                    }
                    saved += repo.saver.save(f, request.site, if (total > 1) "$base ${i + 1}" else base)
                    f.delete()
                    // A short pause between items keeps a normal, human pace.
                    if (i < total - 1) delay(700)
                }
            } else {
                cookieFile = if (request.useSignIn) repo.sessions.cookieFile(request.site, processId) else null
                val ua = if (cookieFile != null) repo.sessions.get(request.site)?.userAgent else null
                val progress: suspend (Float, Long?, String?, Long) -> Unit = { p, total, speed, eta ->
                    report(id, job.title, p * 0.98f, total ?: 0, speed, eta, 0, speed?.let { "${(p * 100).toInt()}% · $it" } ?: "${(p * 100).toInt()}%")
                }
                val files = try {
                    repo.engines.download(request, work, cookieFile, ua, processId, progress)
                } catch (e: ReadProblem) {
                    val text = (e.detail ?: "") + " " + (e.message ?: "")
                    if (!request.turbo || !text.contains("aria2c")) throw e
                    // Turbo (aria2c) didn't work on this phone: finish the same download the normal way, and skip Turbo for a few days.
                    repo.prefs.update { it.copy(turboFailedAt = System.currentTimeMillis()) }
                    work.listFiles()?.forEach { it.deleteRecursively() }
                    dao.note(id, "Turbo didn't work, using normal download…")
                    repo.engines.download(request.copy(turbo = false), work, cookieFile, ua, processId, progress)
                }
                cookieFile?.delete(); cookieFile = null
                if (files.isEmpty()) throw ReadProblem.Failed("yt-dlp finished but no file was made. Update the engine in Settings and try again.")
                val media = files.filter { it.extension.lowercase() !in setOf("jpg", "jpeg", "webp", "png", "json", "vtt", "srt", "part", "ytdl") }.ifEmpty { files }
                val title = if (request.title.startsWith("http")) media.first().nameWithoutExtension.substringBefore(" [").substringBeforeLast(".f").ifBlank { "Download" } else null
                if (title != null) dao.rename(id, title)
                val niceBase = if (title != null) baseName(request.copy(title = title)) else base
                val outputs = finish(id, media, work, request)
                outputs.forEachIndexed { i, f -> saved += repo.saver.save(f, request.site, if (outputs.size > 1) "$niceBase ${i + 1}" else niceBase) }
            }
            dao.done(id, repo.json.encodeToString(ListSerializer(SavedFile.serializer()), saved))
            request.infoJson?.let { File(it).delete() }
            val size = saved.sumOf { it.size }
            Notifier.done(applicationContext, id, "Saved · ${sizeText(size)}", job.title, saved.firstOrNull()?.uri, saved.firstOrNull()?.mime)
            return Result.success()
        } catch (e: CancellationException) {
            dao.setStatus(id, Status.CANCELED.name, null)
            throw e
        } catch (e: Exception) {
            val now = dao.get(id)
            if (now?.state == Status.CANCELED) return Result.success()
            val why = when (e) {
                is ReadProblem -> e.message
                is java.net.UnknownHostException -> "No internet connection."
                else -> e.message
            } ?: "The download failed."
            dao.setStatus(id, Status.FAILED.name, why)
            Notifier.done(applicationContext, id, "Download failed", "${job.title}: $why", null, null)
            return Result.success()
        } finally {
            cookieFile?.delete()
            running.remove(id)
            work.deleteRecursively()
        }
    }

    /**
     * Joins separate video and audio files with Android's MediaMuxer (no FFmpeg), and turns
     * Opus-in-WEBM audio into a .opus file. If joining isn't possible, both files are kept as they are.
     */
    private suspend fun finish(id: Long, media: List<File>, work: File, request: DownloadRequest): List<File> {
        if (media.size == 2) {
            val t = media.map { Merger.tracks(it) }
            val videoOnly = media.indices.firstOrNull { t[it].video != null && t[it].audio == null }
            val audioOnly = media.indices.firstOrNull { t[it].video == null && t[it].audio != null }
            if (videoOnly != null && audioOnly != null) {
                dao.note(id, "Joining video and audio…")
                return runCatching { listOf(Merger.join(listOf(media[videoOnly], media[audioOnly]), File(work, "joined"))) }.getOrElse { media }
            }
        }
        if (media.size == 1 && request.mode == "AUDIO" && media[0].extension.lowercase() == "webm") {
            val t = Merger.tracks(media[0])
            if (t.video == null && t.audio == android.media.MediaFormat.MIMETYPE_AUDIO_OPUS) {
                return runCatching { listOf(Merger.join(media, File(work, "audio"))) }.getOrElse { media }
            }
        }
        return media
    }

    private suspend fun report(id: Long, title: String, p: Float, total: Long, speed: String?, eta: Long, done: Int, line: String) {
        val now = System.currentTimeMillis()
        if (now - lastWrite < 400 && p < 1f) return
        lastWrite = now
        dao.progress(id, p, total, speed, eta, done)
        runCatching { setForeground(foreground(id, title, line, p)) }
    }

    private fun foreground(id: Long, title: String, line: String, p: Float): ForegroundInfo {
        val cancel = WorkManager.getInstance(applicationContext).createCancelPendingIntent(getId())
        val n = Notifier.progress(applicationContext, "Fitch · $title", line, p, cancel)
        return ForegroundInfo((1000 + id).toInt(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun baseName(r: DownloadRequest): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val who = r.author?.removePrefix("@")?.take(30)
        val title = r.title.take(60)
        return listOfNotNull(who.takeIf { r.site == Site.INSTAGRAM || r.site == Site.FACEBOOK }, title, date).joinToString(" - ")
    }

    companion object {
        const val JOB_ID = "job"
        private val running = ConcurrentHashMap<Long, String>()

        fun cancelRunning(id: Long) {
            running[id]?.let { pid -> runCatching { com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(pid) } }
        }
    }
}
