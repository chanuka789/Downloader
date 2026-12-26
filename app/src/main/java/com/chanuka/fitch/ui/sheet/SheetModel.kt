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
import com.chanuka.fitch.engine.heightFor
import com.chanuka.fitch.engine.sizeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface Phase {
    /** [peek] is a quick first look (title and picture) while the full reading goes on. */
    data class Reading(val peek: com.chanuka.fitch.engine.Peek? = null, val starting: String? = null) : Phase
    data class Ready(val preview: Preview) : Phase
    data class Problem(val title: String, val text: String, val signInSite: Site? = null, val detail: String? = null) : Phase
    /** Several links, or a playlist: tick what you want. */
    data class Several(val title: String, val rows: List<Row>, val playlist: Boolean) : Phase
    data class Row(val link: com.chanuka.fitch.engine.LinkInfo, val title: String, val thumbnail: String?, val durationSec: Double?, val savedBefore: Boolean)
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
    /** Ticked rows and the one quality choice, for several links or a playlist. */
    var picked by mutableStateOf(setOf<Int>())
    var batch by mutableStateOf(Choice())
    /** A finished download of the same post or video. */
    var savedBefore by mutableStateOf<com.chanuka.fitch.data.DownloadJob?>(null)
        private set
    /** The playlist the shared video is in, to offer it. */
    var playlistUrl by mutableStateOf<String?>(null)
        private set
    var subs by mutableStateOf<String?>(null)
    private var reading: Job? = null
    private val processId = "preview-${System.nanoTime()}"
    private var lastText: String? = null

    fun load(text: String?) {
        lastText = text
        reading?.cancel()
        savedBefore = null; playlistUrl = null; subs = null
        val urls = Links.allUrls(text)
        if (urls.size > 1) { several(urls); return }
        val url = urls.firstOrNull()
        if (url != null && Links.isOnlyPlaylist(url)) { openPlaylist(url); return }
        val link = url?.let { Links.parse(it) }
        if (link == null) {
            phase = Phase.Problem("No link found", "Share or paste a link that starts with https://")
            return
        }
        site = link.site
        lastLink = link
        playlistUrl = Links.playlist(link.url)
        phase = Phase.Reading()
        val social = link.site == Site.INSTAGRAM || link.site == Site.FACEBOOK
        // A quick first look (YouTube title and picture) in under a second.
        if (!social) scope.launch {
            val peek = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.chanuka.fitch.engine.Peeker.peek(link) }
            (phase as? Phase.Reading)?.let { if (peek != null) phase = it.copy(peek = peek) }
        }
        // "Remember this choice" is on for this site: download as soon as the reading is done, with no options step.
        pending = repo.prefs.settings.value.remembered(link.site)?.takeIf { !social }
        pending?.let { phase = Phase.Reading(starting = summaryOf(it)) }
        reading = scope.launch {
            try {
                val p = repo.resolver.read(link, processId)
                applyDefaults(p)
                savedBefore = repo.savedBefore()[Links.key(p.url)]
                phase = Phase.Ready(p)
                pending?.let { c -> applyChoice(p, c); download() }
            } catch (e: ReadProblem) {
                if (phase is Phase.Downloading) return@launch
                showProblem(e)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Anything else, errors included: show it in the popup instead of closing the app.
                if (phase is Phase.Downloading) return@launch
                phase = Phase.Problem("Couldn't read this link", e.message ?: "Something went wrong. Try again.", detail = e.javaClass.simpleName)
            }
        }
    }

    private fun usual() = repo.prefs.settings.value.defaults.normal().let { d -> d.copy(height = listOf(1080, 720, 480).firstOrNull { it <= d.height } ?: 480) }

    private fun several(urls: List<String>) {
        phase = Phase.Reading()
        site = Site.OTHER
        pending = null
        reading = scope.launch {
            val before = repo.savedBefore()
            val rows = urls.mapNotNull { Links.parse(it) }.map { l ->
                Phase.Row(l, l.url.removePrefix("https://").removePrefix("www."), null, null, Links.key(l.url) in before)
            }
            show("${rows.size} links", rows, playlist = false)
        }
    }

    /** Lists a playlist's videos. */
    fun openPlaylist(url: String) {
        reading?.cancel()
        phase = Phase.Reading()
        site = Site.YOUTUBE
        pending = null
        reading = scope.launch {
            try {
                val list = repo.engines.playlist(url, processId)
                val before = repo.savedBefore()
                show(list.title, list.videos.mapNotNull { v -> Links.parse(v.url)?.let { Phase.Row(it, v.title, v.thumbnail, v.durationSec, Links.key(v.url) in before) } }, playlist = true)
            } catch (e: ReadProblem) {
                showProblem(e)
            }
        }
    }

    /** What you saved before starts without a tick, so nothing is saved twice by mistake. */
    private fun show(title: String, rows: List<Phase.Row>, playlist: Boolean) {
        picked = rows.indices.filter { !rows[it].savedBefore }.toSet()
        batch = usual()
        phase = Phase.Several(title, rows, playlist)
    }

    fun downloadSeveral(p: Phase.Several) {
        val rows = picked.sorted().mapNotNull { p.rows.getOrNull(it) }
        val choice = batch
        repo.appScope.launch {
            repo.startAll(rows.map { r -> r.link to com.chanuka.fitch.engine.PlaylistVideo(r.link.url, r.title, r.thumbnail, r.durationSec) }, choice)
        }
    }

    private fun showProblem(e: ReadProblem) {
        if (e is ReadProblem.SignInNeeded) repo.accounts.signedOut(e)
        phase = when (e) {
            is ReadProblem.SignInNeeded -> Phase.Problem("Sign in needed", e.message ?: "", e.site, e.detail)
            is ReadProblem.Offline -> Phase.Problem("No internet", e.message ?: "", detail = e.detail)
            is ReadProblem.NothingFound -> Phase.Problem("Nothing to download", e.message ?: "", detail = e.detail)
            else -> Phase.Problem("Couldn't read this link", e.message ?: "", detail = e.detail)
        }
    }

    private var lastLink: com.chanuka.fitch.engine.LinkInfo? = null

    private var pending: Choice? = null

    /**
     * Download with your usual choice as soon as the reading finishes. The reading keeps going and is
     * reused by the download, so YouTube is read only once.
     */
    fun downloadNow() {
        val c = repo.prefs.settings.value.defaults.normal()
        val ready = (phase as? Phase.Ready)?.preview
        if (ready != null) { applyChoice(ready, c); download(); return }
        pending = c
        phase = Phase.Reading((phase as? Phase.Reading)?.peek, summaryOf(c))
    }

    fun summaryOf(c: Choice) = if (c.mode == "AUDIO") c.audioFormat else "${c.height}p ${c.container}"

    private fun applyChoice(p: Preview, c: Choice) {
        if (p.engine == EngineKind.DIRECT) return
        mode = if (c.mode == "AUDIO" || p.videoOptions.isEmpty()) Mode.AUDIO else Mode.VIDEO
        height = p.videoOptions.heightFor(c.height)
        container = c.container
        audioFormat = p.audioOptions.firstOrNull { it.format == c.audioFormat }?.format ?: p.audioOptions.firstOrNull()?.format ?: c.audioFormat
    }

    fun retry() = load(lastText)

    private fun applyDefaults(p: Preview) {
        val s = repo.prefs.settings.value
        val c = s.remembered(p.site) ?: s.defaults.normal()
        rememberChoice = s.remembered(p.site) != null
        selected = p.preselected
        // Photos and videos from direct links: the best quality, unless you pick another one.
        if (p.engine == EngineKind.DIRECT) { mode = Mode.PHOTO; height = directQualities(p).firstOrNull() ?: 0; return }
        mode = if (p.videoOptions.isEmpty() || c.mode == "AUDIO") Mode.AUDIO else Mode.VIDEO
        // The saved height, or the nearest lower one this video has.
        height = p.videoOptions.heightFor(c.height)
        container = c.container
        audioFormat = p.audioOptions.firstOrNull { it.format == c.audioFormat }?.format ?: p.audioOptions.firstOrNull()?.format ?: c.audioFormat
        bitrate = c.bitrate
    }

    fun close() {
        // Closed while waiting to start: hand the download to the background (it reads the link itself).
        val c = pending
        val link = lastLink
        if (c != null && link != null && phase is Phase.Reading) {
            pending = null
            val peek = (phase as Phase.Reading).peek
            val req = DownloadRequest(
                url = link.url, site = link.site, title = peek?.title ?: link.url, thumbnail = peek?.thumbnail, engine = "YTDLP",
                mode = c.mode, height = c.height, container = c.container, audioFormat = c.audioFormat, bitrate = c.bitrate,
                author = peek?.author, turbo = repo.prefs.settings.value.turboNow,
            )
            repo.appScope.launch { repo.start(req, summaryOf(c)) }
        }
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
            val q = if (vi > 0 && height > 0 && directQualities(p).isNotEmpty()) " · ${height}p" else ""
            listOfNotNull(ph.takeIf { it > 0 }?.let { "$it photo" + if (it > 1) "s" else "" }, vi.takeIf { it > 0 }?.let { "$it video" + (if (it > 1) "s" else "") + q }).joinToString(", ")
        }
        mode == Mode.AUDIO -> audioFormat + (p.audioOptions.firstOrNull { it.format == audioFormat }?.kbps?.let { " · $it kbps" } ?: "")
        else -> "${if (height > 0) "${height}p" else if (p.videoOptions.size > 1) "HD file" else "Best"} · $container"
    }

    fun download() {
        val p = (phase as? Phase.Ready)?.preview ?: return
        val req = if (p.engine == EngineKind.DIRECT) {
            val items = selected.sorted().mapNotNull { p.items.getOrNull(it) }
            if (items.isEmpty()) return
            DownloadRequest(url = p.url, site = p.site, title = p.title, thumbnail = p.thumbnail, engine = "DIRECT", items = items, author = p.author, height = height)
        } else {
            DownloadRequest(
                url = p.url, site = p.site, title = p.title, thumbnail = p.thumbnail, engine = "YTDLP",
                mode = if (mode == Mode.AUDIO) "AUDIO" else "VIDEO", height = height, container = container,
                audioFormat = audioFormat, bitrate = bitrate, author = p.author, useSignIn = p.usedSignIn, infoJson = p.infoJson, turbo = repo.prefs.settings.value.turboNow,
                // The exact files for the quality you picked, so the saved video is that quality.
                subs = subs.takeIf { mode != Mode.AUDIO },
                formatId = if (mode == Mode.AUDIO) null else p.videoOptions.firstOrNull { it.height == height }?.let { if (container == "WEBM") it.webm else it.mp4 },
            )
        }
        if (p.engine == EngineKind.YTDLP) {
            val choice = Choice(req.mode, req.height, req.container, req.audioFormat, req.bitrate)
            repo.remember(p.site, if (rememberChoice) choice else null)
            repo.prefs.update { it.copy(defaults = choice) }
        }
        val summary = summary(p)
        val auto = pending?.let { summaryOf(it) }
        pending = null
        scope.launch {
            val id = repo.start(req, summary)
            phase = Phase.Downloading(id, auto)
        }
    }

    /** The video qualities of the selected direct-link videos (short side, best first); empty when there is no choice. */
    fun directQualities(p: Preview, only: Set<Int>? = null): List<Int> {
        val videos = p.items.filterIndexed { i, it -> it.isVideo && (only == null || i in only) }
        val all = videos.flatMap { v -> v.variants.map { it.height } }.filter { it > 0 }.distinct().sortedDescending()
        return if (all.size > 1) all.take(6) else emptyList()
    }

    fun sizeLine(p: Preview): String = when {
        p.engine == EngineKind.DIRECT -> "${selected.size} of ${p.items.size} selected"
        else -> sizeText(sizeNow)
    }
}
