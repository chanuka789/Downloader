package com.chanuka.fitch.work

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.engine.DownloadRequest
import com.chanuka.fitch.engine.Links
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.describe
import com.chanuka.fitch.engine.toRequest
import com.chanuka.fitch.engine.VideoVariant
import com.chanuka.fitch.engine.variantFor
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.sizeText
import com.chanuka.fitch.storage.DirectDownload
import com.chanuka.fitch.storage.FileNames
import com.chanuka.fitch.storage.LinkExpired
import com.chanuka.fitch.storage.Merger
import com.chanuka.fitch.storage.Thumbs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private var noSubtitles = false

    /** Android 10 and 11 ask for this before an urgent job may start; without it no download began there. */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        (dao.next()).let { j -> foreground(j?.id ?: 0, j?.title ?: "Downloading", "Starting…", j?.progress ?: 0f) }

    /** Takes waiting downloads one after another until none is left. */
    override suspend fun doWork(): Result = queue.withLock {
        while (true) {
            val job = dao.next() ?: break
            otherQuality = false; noSubtitles = false
            coroutineScope {
                val one = launch(start = CoroutineStart.LAZY) {
                    // yt-dlp runs as its own process: when the download is stopped, stop that process too.
                    val finished = AtomicBoolean(false)
                    val watcher = launch { try { awaitCancellation() } finally { if (!finished.get()) killProcess(job.id) } }
                    try { run(job) } finally { finished.set(true); watcher.cancel() }
                }
                running[job.id] = one
                try { one.join() } finally { running.remove(job.id) }
            }
        }
        Result.success()
    }

    private suspend fun run(job: DownloadJob) {
        val id = job.id
        // Paused or canceled in the moment between being picked and starting.
        if (dao.get(id)?.active != true) return
        val processId = processOf(id)
        // Kept after a pause or an interruption, so the download goes on where it stopped.
        val work = workDir(applicationContext, id).apply { mkdirs() }
        var cookieFile: File? = null
        try {
            var request = repo.json.decodeFromString(DownloadRequest.serializer(), job.request)
            // A join that was cut off starts again from its two parts; half of a joined file is of no use.
            work.listFiles()?.filter { it.name.startsWith("joined.") || it.name.startsWith("video.") || it.name.startsWith("audio.") || "_joined" in it.name || it.name.endsWith(".tmp") }?.forEach { it.delete() }
            setForeground(foreground(id, job.title, "Starting…", job.progress))
            dao.progress(id, job.progress, job.bytesTotal, null, 0, job.itemsDone)
            if (request.engine == "AUTO") request = resolve(id, request, processId)
            // Items of a post that were saved before a pause.
            val savedList = File(work, "saved.json")
            val saved = (if (savedList.isFile) runCatching { repo.json.decodeFromString(ListSerializer(SavedFile.serializer()), savedList.readText()) }.getOrNull() else null).orEmpty().toMutableList()
            val base = baseName(request)
            if (request.engine == "DIRECT") {
                val total = request.items.size
                var items = request.items
                for (i in saved.size until total) {
                    val step: suspend (Float, Long) -> Unit = { part, size ->
                        report(id, job.title, (i + part) / total, size, null, 0, i, "${i + 1} of $total")
                    }
                    val f = try { fetchItem(id, items[i], request.height, work, i, step) } catch (e: LinkExpired) {
                        // Links to Instagram and Facebook files stop working after some hours: read the post again, once.
                        dao.note(id, "Reading the post again…")
                        items = refresh(request, items, processId) ?: throw e
                        fetchItem(id, items[i], request.height, work, i, step)
                    }
                    saved += repo.saver.save(f, request.site, if (total > 1) "$base ${i + 1}" else base)
                    f.delete()
                    savedList.writeText(repo.json.encodeToString(ListSerializer(SavedFile.serializer()), saved))
                    // A short pause between items keeps a normal, human pace.
                    if (i < total - 1) delay(700)
                }
            } else {
                cookieFile = if (request.useSignIn) repo.sessions.cookieFile(request.site, processId) else null
                val ua = com.chanuka.fitch.engine.social.SocialHttp.agentFor(request.site, if (cookieFile != null) repo.sessions.get(request.site)?.userAgent else null)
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
                val subtitles = if (request.subs != null) work.listFiles()?.filter { it.extension.lowercase() in setOf("srt", "vtt") }.orEmpty() else emptyList()
                (outputs + subtitles.filter { it !in outputs }).let { all -> all.forEachIndexed { i, f -> saved += repo.saver.save(f, request.site, if (outputs.size > 1 && f in outputs) "$niceBase ${i + 1}" else niceBase) } }
                if (request.subs != null && subtitles.isEmpty()) noSubtitles = true
            }
            dao.done(id, repo.json.encodeToString(ListSerializer(SavedFile.serializer()), saved))
            val say = listOfNotNull(
                "The quality you picked couldn't be saved on this phone, so another one was saved.".takeIf { otherQuality },
                "The subtitles couldn't be downloaded.".takeIf { noSubtitles },
            )
            if (say.isNotEmpty()) dao.setStatus(id, Status.DONE.name, say.joinToString(" "))
            Thumbs.keep(applicationContext, id, saved.firstOrNull(), request.thumbnail, repo.userAgent)?.let { dao.thumb(id, it) }
            work.deleteRecursively()
            request.infoJson?.let { File(it).delete() }
            val size = saved.sumOf { it.size }
            Notifier.done(applicationContext, id, "Saved · ${sizeText(size)}", job.title, saved.firstOrNull()?.uri, saved.firstOrNull()?.mime)
        } catch (e: CancellationException) {
            // Paused or canceled by you: the list says so already. Stopped by Android (no network, for example): back in the queue.
            withContext(NonCancellable) { if (dao.get(id)?.state == Status.RUNNING) dao.setStatus(id, Status.QUEUED.name, null) }
            throw e
        } catch (e: Throwable) {
            val now = dao.get(id)
            if (now?.state == Status.CANCELED || now?.state == Status.PAUSED) return
            val why = when (e) {
                is ReadProblem -> e.message
                is java.net.UnknownHostException -> "No internet connection."
                else -> e.message
            } ?: "The download failed."
            dao.setStatus(id, Status.FAILED.name, why)
            if (e is ReadProblem.SignInNeeded) repo.accounts.signedOut(e)
            Notifier.done(applicationContext, id, "Download failed", "${job.title}: $why", null, null)
        } finally {
            cookieFile?.delete()
        }
    }

    /** Reads a link that was only queued (several links, a playlist), and picks your usual quality. */
    private suspend fun resolve(id: Long, r: DownloadRequest, processId: String): DownloadRequest {
        dao.note(id, "Reading the link…")
        val link = Links.parse(r.url) ?: throw ReadProblem.NothingFound("Fitch can't download from this link.")
        val p = repo.resolver.read(link, processId)
        val made = p.toRequest(r)
        val count = if (made.engine == "DIRECT") made.items.size else 1
        dao.resolved(id, made.title, made.thumbnail, made.describe(), count, repo.json.encodeToString(DownloadRequest.serializer(), made))
        return made
    }

    /** The same photos and videos with new links, matched by their number. */
    private suspend fun refresh(r: DownloadRequest, old: List<MediaItem>, processId: String): List<MediaItem>? {
        val link = Links.parse(r.url) ?: return null
        val now = repo.resolver.read(link, processId).items
        val byId = now.filter { it.id != null }.associateBy { it.id }
        val same = old.mapIndexed { i, o -> byId[o.id] ?: now.getOrNull(i)?.takeIf { o.id == null && now.size == old.size } ?: return null }
        return same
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
                if (last !is LinkExpired) last = e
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
        if (media.size == 1 && Merger.isRawStream(media[0])) {
            dao.note(id, "Finishing the video file…")
            return runCatching { listOf(Merger.join(media, File(work, "video"))) }.getOrElse { media }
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
        val n = Notifier.progress(applicationContext, "Fitch · $title", line, p, id)
        return ForegroundInfo(1000, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun baseName(r: DownloadRequest): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val who = r.author?.removePrefix("@")?.take(30)
        val title = r.title.take(60)
        return listOfNotNull(who.takeIf { r.site == Site.INSTAGRAM || r.site == Site.FACEBOOK }, title, date).joinToString(" - ")
    }

    companion object {
        /** Only one queue at a time, also while a stopped worker is still ending. */
        private val queue = Mutex()
        private val running = ConcurrentHashMap<Long, Job>()

        private fun processOf(id: Long) = "job-$id"
        fun workDir(context: Context, id: Long) = File(context.cacheDir, "jobs/$id")

        fun stopRunning(id: Long) { running[id]?.cancel(); killProcess(id) }

        private fun killProcess(id: Long) {
            runCatching { com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById(processOf(id)) }
        }
    }
}
