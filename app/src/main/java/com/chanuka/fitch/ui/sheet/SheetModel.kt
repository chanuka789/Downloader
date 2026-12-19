package com.chanuka.fitch.ui.sheet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.Choice
import com.chanuka.fitch.data.normal
import com.chanuka.fitch.engine.DownloadRequest
import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.Links
import com.chanuka.fitch.engine.Mode
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.sizeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface Phase {
    /** [peek] is a quick first look (title and picture) while the full reading goes on. */
    data class Reading(val peek: com.chanuka.fitch.engine.Peek? = null) : Phase
    data class Ready(val preview: Preview) : Phase
    data class Problem(val title: String, val text: String, val signInSite: Site? = null, val detail: String? = null) : Phase
    data class Downloading(val jobId: Long, val autoStarted: String? = null) : Phase
}

/** The popup's state: what was found, what you picked, and the running download. */
class SheetModel(private val repo: Repo, private val scope: CoroutineScope) {
    val repoContext get() = repo.context
    var phase by mutableStateOf<Phase>(Phase.Reading())
        private set
    var mode by mutableStateOf(Mode.VIDEO)
    var height by mutableStateOf(1080)
    var container by mutableStateOf("MP4")
    var audioFormat by mutableStateOf("M4A")
    var bitrate by mutableStateOf(320)
    var selected by mutableStateOf(setOf<Int>())
    var rememberChoice by mutableStateOf(false)
    var site by mutableStateOf(Site.OTHER)
        private set
    private var reading: Job? = null
    private val processId = "preview-${System.nanoTime()}"
    private var lastText: String? = null

    fun load(text: String?) {
        lastText = text
        reading?.cancel()
        val url = Links.firstUrl(text)
        val link = url?.let { Links.parse(it) }
        if (link == null) {
            phase = Phase.Problem("No link found", "Share or paste a link that starts with https://")
            return
        }
        site = link.site
        lastLink = link
        phase = Phase.Reading()
        val social = link.site == Site.INSTAGRAM || link.site == Site.FACEBOOK
        // A quick first look (YouTube title and picture) in under a second.
        if (!social) scope.launch {
            val peek = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.chanuka.fitch.engine.Peeker.peek(link) }
            if (peek != null && phase is Phase.Reading) phase = Phase.Reading(peek)
        }
        // "Remember this choice" is on for this site: start downloading at once, without waiting for the options.
        val saved = repo.prefs.settings.value.remembered(link.site)
        if (!social && saved != null) {
            scope.launch {
                val peek = kotlinx.coroutines.withTimeoutOrNull(1500) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.chanuka.fitch.engine.Peeker.peek(link) } }
                startQuick(saved, peek, auto = true)
            }
            return
        }
        reading = scope.launch {
            try {
                val p = repo.resolver.read(link, processId)
                applyDefaults(p)
                phase = Phase.Ready(p)
            } catch (e: ReadProblem.SignInNeeded) {
                phase = Phase.Problem("Sign in needed", e.message ?: "", e.site, e.detail)
            } catch (e: ReadProblem.Offline) {
                phase = Phase.Problem("No internet", e.message ?: "", detail = e.detail)
            } catch (e: ReadProblem.NothingFound) {
                phase = Phase.Problem("Nothing to download", e.message ?: "", detail = e.detail)
            } catch (e: ReadProblem) {
                phase = Phase.Problem("Couldn't read this link", e.message ?: "", detail = e.detail)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = Phase.Problem("Couldn't read this link", e.message ?: "Something went wrong. Try again.", detail = e.javaClass.simpleName)
            }
        }
    }

    private var lastLink: com.chanuka.fitch.engine.LinkInfo? = null

    /** Downloads now with your usual choice, without waiting for the list of qualities. */
    fun downloadNow() {
        val peek = (phase as? Phase.Reading)?.peek
        startQuick(repo.prefs.settings.value.defaults.normal(), peek, auto = false)
    }

    private fun startQuick(c: Choice, peek: com.chanuka.fitch.engine.Peek?, auto: Boolean) {
        val link = lastLink ?: return
        reading?.cancel()
        repo.engines.cancel(processId)
        val req = DownloadRequest(
            url = link.url, site = link.site, title = peek?.title ?: link.url, thumbnail = peek?.thumbnail, engine = "YTDLP",
            mode = c.mode, height = c.height, container = c.container, audioFormat = c.audioFormat, bitrate = c.bitrate,
            author = peek?.author, turbo = repo.prefs.settings.value.turboNow,
        )
        val summary = if (c.mode == "AUDIO") c.audioFormat else "${c.height}p · ${c.container}"
        scope.launch {
            val id = repo.start(req, summary)
            phase = Phase.Downloading(id, if (auto) summary else null)
        }
    }

    fun retry() = load(lastText)

    private fun applyDefaults(p: Preview) {
        val s = repo.prefs.settings.value
        val c = s.remembered(p.site) ?: s.defaults.normal()
        rememberChoice = s.remembered(p.site) != null
        selected = p.preselected
        if (p.engine == EngineKind.DIRECT) { mode = Mode.PHOTO; return }
        mode = if (p.videoOptions.isEmpty() || c.mode == "AUDIO") Mode.AUDIO else Mode.VIDEO
        // The saved height, or the nearest lower one this video has.
        height = p.videoOptions.firstOrNull { it.height <= c.height }?.height ?: p.videoOptions.lastOrNull()?.height ?: 0
        container = c.container
        audioFormat = p.audioOptions.firstOrNull { it.format == c.audioFormat }?.format ?: p.audioOptions.firstOrNull()?.format ?: c.audioFormat
        bitrate = c.bitrate
    }

    fun close() {
        reading?.cancel()
        repo.engines.cancel(processId)
    }

    val sizeNow: Long?
        get() {
            val p = (phase as? Phase.Ready)?.preview ?: return null
            return when {
                p.engine == EngineKind.DIRECT -> null
                mode == Mode.AUDIO -> p.audioOptions.firstOrNull { it.format == audioFormat }?.sizeBytes
                else -> p.videoOptions.firstOrNull { it.height == height }?.sizeBytes
            }
        }

    fun summary(p: Preview): String = when {
        p.engine == EngineKind.DIRECT -> {
            val items = selected.mapNotNull { p.items.getOrNull(it) }
            val ph = items.count { !it.isVideo }; val vi = items.size - ph
            listOfNotNull(ph.takeIf { it > 0 }?.let { "$it photo" + if (it > 1) "s" else "" }, vi.takeIf { it > 0 }?.let { "$it video" + if (it > 1) "s" else "" }).joinToString(", ")
        }
        mode == Mode.AUDIO -> audioFormat + (p.audioOptions.firstOrNull { it.format == audioFormat }?.kbps?.let { " · $it kbps" } ?: "")
        else -> "${if (height > 0) "${height}p" else "Best"} · $container"
    }

    fun download() {
        val p = (phase as? Phase.Ready)?.preview ?: return
        val req = if (p.engine == EngineKind.DIRECT) {
            val items = selected.sorted().mapNotNull { p.items.getOrNull(it) }
            if (items.isEmpty()) return
            DownloadRequest(url = p.url, site = p.site, title = p.title, thumbnail = p.thumbnail, engine = "DIRECT", items = items, author = p.author)
        } else {
            DownloadRequest(
                url = p.url, site = p.site, title = p.title, thumbnail = p.thumbnail, engine = "YTDLP",
                mode = if (mode == Mode.AUDIO) "AUDIO" else "VIDEO", height = height, container = container,
                audioFormat = audioFormat, bitrate = bitrate, author = p.author, useSignIn = p.usedSignIn, infoJson = p.infoJson, turbo = repo.prefs.settings.value.turboNow,
            )
        }
        if (p.engine == EngineKind.YTDLP) {
            val choice = Choice(req.mode, req.height, req.container, req.audioFormat, req.bitrate)
            repo.remember(p.site, if (rememberChoice) choice else null)
            repo.prefs.update { it.copy(defaults = choice) }
        }
        val summary = summary(p)
        scope.launch {
            val id = repo.start(req, summary)
            phase = Phase.Downloading(id, null)
        }
    }

    fun sizeLine(p: Preview): String = when {
        p.engine == EngineKind.DIRECT -> "${selected.size} of ${p.items.size} selected"
        else -> sizeText(sizeNow)
    }
}
