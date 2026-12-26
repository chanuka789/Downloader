package com.chanuka.fitch.engine

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File

sealed interface EngineState {
    data object Starting : EngineState
    data class Ready(val version: String?) : EngineState
    data class Failed(val reason: String) : EngineState
    data object Updating : EngineState
}

/** yt-dlp (with its own Python) and aria2c, inside the app. Video and audio are joined by Android itself (storage/Merger.kt). */
class Engines(private val context: Context, private val turbo: () -> Boolean = { true }) {
    /** yt-dlp keeps YouTube's player files and solved checks here, so later links start faster. */
    private val cacheDir: String get() = File(context.filesDir, "yt-dlp-cache").apply { mkdirs() }.absolutePath
    private val _state = MutableStateFlow<EngineState>(EngineState.Starting)
    val state: StateFlow<EngineState> = _state
    private val startLock = Mutex()
    /** The full reason the engine last failed to start, for the Engine check screen. */
    @Volatile var lastError: String? = null
        private set
    private var fixNotes: List<String> = emptyList()

    /** Engine check: deletes what was unpacked and starts the engine again from the APK. */
    suspend fun repair(): Boolean = withContext(Dispatchers.IO) {
        startLock.withLock { started = false; NativePackages.reset(context) }
        _state.value = EngineState.Starting
        runCatching { ensureStarted() }.isSuccess
    }

    fun report(): String = NativePackages.report(context, lastError ?: fixNotes.takeIf { it.isNotEmpty() }?.joinToString("\n"))
    @Volatile private var started = false

    /** Unpacks Python and yt-dlp the first time (a few seconds), then is instant. */
    suspend fun ensureStarted() = withContext(Dispatchers.IO) {
        if (started) return@withContext
        startLock.withLock {
            if (started) return@withLock
            try {
                fixNotes = runCatching { NativePackages.prepare(context) }.getOrElse { listOf("Unpacking from the APK failed: ${it.message}") }
                YoutubeDL.getInstance().init(context)
                runCatching { com.yausername.aria2c.Aria2c.getInstance().init(context) }
                started = true
                _state.value = EngineState.Ready(runCatching { YoutubeDL.getInstance().version(context) }.getOrNull())
            } catch (e: Throwable) {
                // Errors too (not only exceptions): a broken engine must show a message, never close the app.
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = (fixNotes.map { "Note: $it" } + generateSequence<Throwable>(e) { it.cause }.take(5)
                    .map { "${it.javaClass.simpleName}: ${it.message}" }).joinToString("\n")
                _state.value = EngineState.Failed(e.message ?: e.javaClass.simpleName)
                throw ReadProblem.Failed("The download engine could not start. Open Settings → Engine check and tap Repair engine.", lastError)
            }
        }
    }

    /** Updates yt-dlp from its official GitHub releases. Returns true when a new version was installed. */
    suspend fun update(nightly: Boolean): Boolean = withContext(Dispatchers.IO) {
        ensureStarted()
        _state.value = EngineState.Updating
        try {
            val channel = if (nightly) YoutubeDL.UpdateChannel.NIGHTLY else YoutubeDL.UpdateChannel.STABLE
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, channel)
            status == YoutubeDL.UpdateStatus.DONE
        } finally {
            _state.value = EngineState.Ready(runCatching { YoutubeDL.getInstance().version(context) }.getOrNull())
        }
    }

    /** Asks yt-dlp what is behind a link, without downloading. */
    /**
     * Asks yt-dlp what is behind a link. With [fast] on YouTube, only the "visionos" client is asked:
     * it needs no JavaScript solving (the slowest step on a phone) and no extra page loads.
     */
    suspend fun info(url: String, site: Site, cookieFile: File?, userAgent: String?, processId: String, fast: Boolean = false): Preview = withContext(Dispatchers.IO) {
        val social = site == Site.INSTAGRAM || site == Site.FACEBOOK
        ensureStarted()
        val req = YoutubeDLRequest(url).apply {
            addOption("-J")
            addOption("--cache-dir", cacheDir)
            addOption("--no-playlist")
            // Photo posts have no video: still list them, so their pictures can be saved.
            if (social) addOption("--ignore-no-formats-error")
            addOption("--socket-timeout", "20")
            if (cookieFile != null) addOption("--cookies", cookieFile.absolutePath)
            if (userAgent != null) addOption("--add-header", "User-Agent:$userAgent")
            // Without this Instagram answers data requests with its web page (see Instagram.igHeaders).
            if (site == Site.INSTAGRAM) addOption("--add-header", "Sec-Fetch-Site:same-origin")
            // Without Turbo, split YouTube files into parts so yt-dlp can fetch 8 at once. (aria2c needs whole files.)
            YtDlpArgs.youtube(site, fast, dashy = !turbo())?.let { addOption("--extractor-args", it) }
        }
        val res = try {
            YoutubeDL.getInstance().execute(req, processId, null)
        } catch (e: YoutubeDL.CanceledException) {
            // Stopped on purpose (popup closed, or the download took over): not an error to show.
            throw kotlinx.coroutines.CancellationException("Reading stopped")
        } catch (e: YoutubeDLException) {
            throw YtDlpErrors.classify(e.message ?: "", site, signedIn = cookieFile != null, url = url)
        }
        val preview = YtDlpJson.parse(res.out, url, site, av1Mp4 = PhoneCan.av1Mp4)
            .let { if (site == Site.FACEBOOK) RealSizes.of(it, YtDlpJson.addresses(res.out)) else it }
        val saved = runCatching {
            val dir = File(context.cacheDir, "info").apply { mkdirs() }
            val start = res.out.indexOf('{')
            File(dir, "${processId.filter { it.isLetterOrDigit() || it == '-' }}-${System.nanoTime()}.json").apply { writeText(res.out.substring(start)) }.absolutePath
        }.getOrNull()
        preview.copy(infoJson = saved)
    }

    /** The videos of a YouTube playlist (titles only, so it is quick), at most 200. */
    suspend fun playlist(url: String, processId: String): Playlist = withContext(Dispatchers.IO) {
        ensureStarted()
        val req = YoutubeDLRequest(url).apply {
            addOption("-J"); addOption("--flat-playlist"); addOption("--playlist-end", "200"); addOption("--socket-timeout", "20"); addOption("--cache-dir", cacheDir)
        }
        val res = try { YoutubeDL.getInstance().execute(req, processId, null) } catch (e: YoutubeDL.CanceledException) {
            throw kotlinx.coroutines.CancellationException("Reading stopped")
        } catch (e: YoutubeDLException) {
            throw YtDlpErrors.classify(e.message ?: "", Site.YOUTUBE, signedIn = false)
        }
        YtDlpJson.playlist(res.out)
    }

    /** Removes saved page readings older than two hours (the links inside them expire). */
    fun cleanInfo(maxAgeMs: Long = 2 * 3600_000L) {
        val now = System.currentTimeMillis()
        File(context.cacheDir, "info").listFiles()?.forEach { if (now - it.lastModified() > maxAgeMs) it.delete() }
    }

    /** Downloads with yt-dlp into [outDir]. [onProgress] gets 0..1, total bytes, speed text and seconds left. */
    suspend fun download(
        r: DownloadRequest,
        outDir: File,
        cookieFile: File?,
        userAgent: String?,
        processId: String,
        onProgress: suspend (Float, Long?, String?, Long) -> Unit,
    ): List<File> = withContext(Dispatchers.IO) {
        ensureStarted()
        outDir.mkdirs()
        // A saved reading is used while it's fresh (under two hours old); otherwise the site is read again.
        val info = r.infoJson?.let { File(it) }?.takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() < 2 * 3600_000L }
        val req = if (info != null) YoutubeDLRequest(emptyList<String>()) else YoutubeDLRequest(r.url)
        if (info == null) YtDlpArgs.youtube(r.site, fast = false, dashy = !r.turbo)?.let { req.addOption("--extractor-args", it) }
        Formats.options(r, outDir.absolutePath, cookieFile?.absolutePath, userAgent, info?.absolutePath, cacheDir).forEach { (k, v) -> if (v == null) req.addOption(k) else req.addOption(k, v) }
        req.addCommands(YtDlpArgs.NO_FFMPEG)
        try {
            val scope = this
            YoutubeDL.getInstance().execute(req, processId) { progress, eta, line ->
                val (total, speed) = Formats.parseProgressLine(line)
                scope.launch { onProgress((progress / 100f).coerceIn(0f, 1f), total, speed, eta) }
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw kotlinx.coroutines.CancellationException("Canceled")
        } catch (e: YoutubeDLException) {
            throw YtDlpErrors.classify(e.message ?: "", r.site, signedIn = cookieFile != null, url = r.url)
        }
        outDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".aria2") && it.length() > 0 }?.sortedBy { it.name }
            ?: emptyList()
    }

    fun cancel(processId: String) { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }

}
