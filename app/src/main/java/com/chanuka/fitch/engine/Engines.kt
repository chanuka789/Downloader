package com.chanuka.fitch.engine

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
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

/** yt-dlp (with its own Python) and ffmpeg, both inside the app. Start-up is from Seal's App.kt. */
class Engines(private val context: Context) {
    private val _state = MutableStateFlow<EngineState>(EngineState.Starting)
    val state: StateFlow<EngineState> = _state
    private val startLock = Mutex()
    @Volatile private var started = false

    /** Unpacks Python and yt-dlp the first time (a few seconds), then is instant. */
    suspend fun ensureStarted() = withContext(Dispatchers.IO) {
        if (started) return@withContext
        startLock.withLock {
            if (started) return@withLock
            try {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                started = true
                _state.value = EngineState.Ready(runCatching { YoutubeDL.getInstance().version(context) }.getOrNull())
            } catch (e: Exception) {
                _state.value = EngineState.Failed(e.message ?: "The download engine could not start.")
                throw ReadProblem.Failed("The download engine could not start. Restart Fitch and try again.")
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
    suspend fun info(url: String, site: Site, cookieFile: File?, userAgent: String?, processId: String): Preview = withContext(Dispatchers.IO) {
        ensureStarted()
        val req = YoutubeDLRequest(url).apply {
            addOption("-J")
            addOption("--no-playlist")
            addOption("--socket-timeout", "20")
            if (cookieFile != null) addOption("--cookies", cookieFile.absolutePath)
            if (userAgent != null) addOption("--add-header", "User-Agent:$userAgent")
        }
        val res = try {
            YoutubeDL.getInstance().execute(req, processId, null)
        } catch (e: YoutubeDL.CanceledException) {
            throw ReadProblem.Failed("Canceled.")
        } catch (e: YoutubeDLException) {
            throw explain(e.message ?: "", site)
        }
        YtDlpJson.parse(res.out, url, site)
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
        val req = YoutubeDLRequest(r.url)
        Formats.options(r, outDir.absolutePath, cookieFile?.absolutePath, userAgent).forEach { (k, v) -> if (v == null) req.addOption(k) else req.addOption(k, v) }
        try {
            val scope = this
            YoutubeDL.getInstance().execute(req, processId) { progress, eta, line ->
                val (total, speed) = Formats.parseProgressLine(line)
                scope.launch { onProgress((progress / 100f).coerceIn(0f, 1f), total, speed, eta) }
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw kotlinx.coroutines.CancellationException("Canceled")
        } catch (e: YoutubeDLException) {
            throw explain(e.message ?: "", r.site)
        }
        outDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && it.length() > 0 }?.sortedBy { it.name }
            ?: emptyList()
    }

    fun cancel(processId: String) { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }

    /** Turns yt-dlp's error text into a short, plain reason. */
    private fun explain(msg: String, site: Site): ReadProblem {
        val m = msg.lowercase()
        return when {
            "unable to download webpage" in m && ("name or service not known" in m || "no address" in m || "network is unreachable" in m || "failed to resolve" in m) -> ReadProblem.Offline()
            "login" in m || "log in" in m || "sign in to confirm" in m || "cookies" in m && "required" in m || "registered users" in m || "private" in m ->
                if (site == Site.INSTAGRAM || site == Site.FACEBOOK) ReadProblem.SignInNeeded(site, "This is only visible when signed in. Sign in to ${site.label} in Fitch, then try again.")
                else ReadProblem.Failed("This site asks for a sign-in, which Fitch doesn't support for ${site.label}.")
            "there is no video in this post" in m || "no video formats found" in m || "no video found" in m ->
                if (site == Site.INSTAGRAM || site == Site.FACEBOOK) ReadProblem.SignInNeeded(site, "This post has photos. Sign in to ${site.label} in Fitch to download photos.")
                else ReadProblem.NothingFound("This link has no video or audio.")
            "unsupported url" in m -> ReadProblem.NothingFound("Fitch can't download from this link.")
            "video unavailable" in m || "not available" in m || "removed" in m || "404" in m -> ReadProblem.NothingFound("This video is not available. It may be removed or private.")
            "429" in m || "too many requests" in m -> ReadProblem.Failed("${site.label} asked to slow down. Wait a few minutes and try again.")
            else -> ReadProblem.Failed(msg.lineSequence().lastOrNull { it.contains("ERROR") }?.substringAfter("ERROR:")?.trim()?.take(200)
                ?: "Something went wrong. Update the engine in Settings and try again.")
        }
    }
}
