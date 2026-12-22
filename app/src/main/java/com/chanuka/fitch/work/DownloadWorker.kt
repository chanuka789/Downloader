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
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.VideoVariant
import com.chanuka.fitch.engine.variantFor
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
    /** The chosen quality couldn't be saved and another one was: always said on the "Saved" card. */
    private var otherQuality = false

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
                    val step: suspend (Float, Long) -> Unit = { part, size ->
                        report(id, job.title, (i + part) / total, size, null, 0, i, "${i + 1} of $total")
                    }
                    val f = fetchItem(id, item, request.height, work, i, step)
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
                var outputs = finish(id, media, work, request)
                if (outputs.size == 2 && request.mode == "VIDEO" && request.formatId != null) {
                    // These two couldn't be joined on this phone: get the site's best single file (video with sound) instead.
                    dao.note(id, "Getting a single-file version…")
                    otherQuality = true
                    work.listFiles()?.forEach { it.deleteRecursively() }
                    cookieFile = if (request.useSignIn) repo.sessions.cookieFile(request.site, processId) else null
                    val again = repo.engines.download(request.copy(formatId = "b[ext=mp4]/b", turbo = false), work, cookieFile, ua, processId, progress)
                    cookieFile?.delete(); cookieFile = null
                    val one = again.filter { it.extension.lowercase() !in setOf("jpg", "jpeg", "webp", "png", "json", "vtt", "srt", "part", "ytdl") }.ifEmpty { again }
                    outputs = finish(id, one, work, request)
                }
                outputs.forEachIndexed { i, f -> saved += repo.saver.save(f, request.site, if (outputs.size > 1) "$niceBase ${i + 1}" else niceBase) }
            }
            dao.done(id, repo.json.encodeToString(ListSerializer(SavedFile.serializer()), saved))
            if (otherQuality) dao.setStatus(id, Status.DONE.name, "The quality you picked couldn't be saved on this phone, so another one was saved.")
            request.infoJson?.let { File(it).delete() }
            val size = saved.sumOf { it.size }
            Notifier.done(applicationContext, id, "Saved · ${sizeText(size)}", job.title, saved.firstOrNull()?.uri, saved.firstOrNull()?.mime)
            return Result.success()
        } catch (e: CancellationException) {
            dao.setStatus(id, Status.CANCELED.name, null)
            throw e
        } catch (e: Throwable) {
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
     * One photo or video from a direct link, in the chosen quality. A sharp video that comes as a
     * video-only file plus a sound file is joined into one MP4; if that fails, the next quality is used.
     */
    private suspend fun fetchItem(id: Long, item: MediaItem, height: Int, work: File, i: Int, step: suspend (Float, Long) -> Unit): File {
        val chosen = item.variantFor(height)
        // The chosen quality first, then smaller ones, then the item's own link.
        val tries = buildList {
            if (chosen != null) { add(chosen); addAll(item.variants.dropWhile { it != chosen }.drop(1)) }
            if (none { it.url == item.url }) add(VideoVariant(0, item.url, null, null))
        }
        var last: Exception? = null
        for ((n, v) in tries.withIndex()) {
            val ext = FileNames.extFromUrl(v.url, item.isVideo)
            val f = File(work, "item_${i}_$n.$ext")
            try {
                if (v.audioUrl == null) {
                    DirectDownload.fetch(v.url, f, repo.userAgent) { done, size -> step(if (size > 0) done.toFloat() / size else 0f, size) }
                    if (n > 0) otherQuality = true
                    return f
                }
                val video = File(work, "item_${i}_${n}_v.mp4")
                val audio = File(work, "item_${i}_${n}_a.m4a")
                DirectDownload.fetch(v.url, video, repo.userAgent) { done, size -> step(if (size > 0) 0.85f * done / size else 0f, size) }
                DirectDownload.fetch(v.audioUrl, audio, repo.userAgent) { done, size -> step(0.85f + if (size > 0) 0.15f * done / size else 0f, size) }
                dao.note(id, "Joining video and audio…")
                val joined = Merger.joinAny(video, audio, File(work, "item_${i}_${n}_joined"))
                video.delete(); audio.delete()
                if (n > 0) otherQuality = true
                return joined
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                work.listFiles()?.filter { it.name.startsWith("item_${i}_${n}") }?.forEach { it.delete() }
            }
        }
        throw last ?: java.io.IOException("Nothing to download.")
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
                val convert = Merger.needsOpus(t[videoOnly].video, t[audioOnly].audio)
                dao.note(id, if (convert) "Joining video and audio (converting the sound)…" else "Joining video and audio…")
                return runCatching { listOf(Merger.joinAny(media[videoOnly], media[audioOnly], File(work, "joined"))) }.getOrElse { media }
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
