package com.chanuka.fitch.ui.sheet

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.data.normal
import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.Mode
import com.chanuka.fitch.engine.Preview
import com.chanuka.fitch.engine.YtDlpJson
import com.chanuka.fitch.engine.sizeText
import com.chanuka.fitch.ui.components.CircleButton
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchToggle
import com.chanuka.fitch.ui.components.FormatPill
import com.chanuka.fitch.ui.components.InfoRow
import com.chanuka.fitch.ui.components.LinkText
import com.chanuka.fitch.ui.components.OptionChip
import com.chanuka.fitch.ui.components.Pill
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.ProgressBar
import com.chanuka.fitch.ui.components.SecondaryButton
import com.chanuka.fitch.ui.components.Segmented
import com.chanuka.fitch.ui.components.ThinDivider
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons
import com.chanuka.fitch.work.Jobs
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.chanuka.fitch.engine.presets
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

/**
 * The popup's content, used both over other apps (Share → Fitch) and inside Fitch (Check link).
 * [onHide] closes the popup while the download carries on in the notification.
 */
@Composable
fun DownloadSheet(
    model: SheetModel,
    onClose: () -> Unit,
    onSignIn: (com.chanuka.fitch.engine.Site) -> Unit,
    autoCloseWhenDone: Boolean,
) {
    val c = LocalTallyColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 5.dp).clip(Fitch.ChipShape).background(c.soft.copy(alpha = 0.4f)))
        AnimatedContent(model.phase, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, contentKey = { it::class }, label = "phase") { phase ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (phase) {
                    is Phase.Reading -> Reading(model, phase.peek, phase.starting, onClose)
                    is Phase.Problem -> Problem(phase, onClose, onSignIn, model::retry)
                    is Phase.Ready -> Ready(model, phase.preview, onClose)
                    is Phase.Several -> Several(model, phase, onClose)
                    is Phase.Downloading -> Downloading(phase, onClose, autoCloseWhenDone)
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, siteLabel: String, author: String?, thumb: String?, badge: String?, private: Boolean, onClose: () -> Unit) {
    val c = LocalTallyColors.current
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(116.dp, 66.dp).clip(Fitch.TileShape).background(c.iconTint), contentAlignment = Alignment.Center) {
            if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(MoreIcons.Link, null, tint = c.iconInk, modifier = Modifier.size(24.dp))
            if (badge != null) Text(
                badge, style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(siteLabel)
                if (author != null) Text(author, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (private) Icon(Lucide.Lock, "Private account", tint = c.soft, modifier = Modifier.size(13.dp))
            }
        }
        CircleButton(Lucide.X, "Close", onClose, size = 36.dp, tint = c.soft)
    }
}

@Composable
private fun ColumnScope.Reading(model: SheetModel, peek: com.chanuka.fitch.engine.Peek?, starting: String?, onClose: () -> Unit) {
    val c = LocalTallyColors.current
    val t = rememberInfiniteTransition(label = "shimmer").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    if (peek != null) Header(peek.title, model.site.label, peek.author, peek.thumbnail, null, false, onClose)
    else Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(116.dp, 66.dp).graphicsLayer { alpha = t.value }.clip(Fitch.TileShape).background(c.track))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.9f).height(14.dp).graphicsLayer { alpha = t.value }.clip(Fitch.ChipShape).background(c.track))
            Box(Modifier.fillMaxWidth(0.55f).height(12.dp).graphicsLayer { alpha = t.value }.clip(Fitch.ChipShape).background(c.track))
        }
        CircleButton(Lucide.X, "Close", onClose, size = 36.dp, tint = c.soft)
    }
    Box(Modifier.fillMaxWidth().height(48.dp).graphicsLayer { alpha = t.value }.clip(RoundedCornerShape(16.dp)).background(c.track))
    Text("Reading the qualities from ${model.site.label}…", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.align(Alignment.CenterHorizontally))
    val social = model.site == com.chanuka.fitch.engine.Site.INSTAGRAM || model.site == com.chanuka.fitch.engine.Site.FACEBOOK
    if (starting != null) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.iconTint).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Lucide.Zap, null, tint = c.accent, modifier = Modifier.size(18.dp))
        Text("Downloading $starting as soon as ${model.site.label} answers. You can close this.", style = MaterialTheme.typography.bodyMedium, color = c.accent)
    } else if (!social) {
        val d = remember { Repo.get(model.repoContext).prefs.settings.value.defaults.normal() }
        // No need to wait: the download starts the moment the reading finishes.
        PrimaryButton("Download now · " + model.summaryOf(d), { model.downloadNow() }, Modifier.fillMaxWidth(), icon = Lucide.Zap)
    }
}

/** "Show details": the technical text, hidden until asked for. */
@Composable
private fun Details(detail: String?) {
    if (detail.isNullOrBlank()) return
    val c = LocalTallyColors.current
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val context = LocalContext.current
    var copied by remember(detail) { androidx.compose.runtime.mutableStateOf(false) }
    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LinkText(if (open) "Hide details" else "Show details", { open = !open })
        LinkText(if (copied) "Copied" else "Copy details", { copyDetails(context, detail); copied = true }, icon = Lucide.Copy)
    }
    if (open) androidx.compose.foundation.text.selection.SelectionContainer {
        Text(
            detail, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp),
            color = c.soft, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.track).padding(8.dp),
        )
    }
}

@Composable
private fun Problem(p: Phase.Problem, onClose: () -> Unit, onSignIn: (com.chanuka.fitch.engine.Site) -> Unit, onRetry: () -> Unit) {
    val c = LocalTallyColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(42.dp).background(c.warnBg, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (p.signInSite != null) Lucide.Lock else MoreIcons.Alert, null, tint = c.warnInk, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            Text(p.text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.soft)
            com.chanuka.fitch.engine.adviceFor(p.text, p.detail)?.let { Text("What to do: $it", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.accent) }
            Details(p.detail)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Close", onClose, Modifier.weight(1f))
        if (p.signInSite != null) PrimaryButton("Sign in", { onSignIn(p.signInSite) }, Modifier.weight(1f))
        else PrimaryButton("Try again", onRetry, Modifier.weight(1f), icon = Lucide.RotateCcw)
    }
}

@Composable
private fun ColumnScope.Ready(model: SheetModel, p: Preview, onClose: () -> Unit) {
    val c = LocalTallyColors.current
    val badge = p.durationSec?.let { YtDlpJson.formatDuration(it) }
    Header(p.title, p.site.label, p.author, p.thumbnail, badge, p.privateAccount, onClose)
    SavedBefore(model)
    if (p.engine == EngineKind.DIRECT) ItemsPicker(model, p) else {
        val hasVideo = p.videoOptions.isNotEmpty()
        Segmented(
            listOf("Video", "Audio", "Photo"),
            selected = if (model.mode == Mode.AUDIO) 1 else 0,
            onSelect = { model.mode = if (it == 1) Mode.AUDIO else Mode.VIDEO },
            icons = listOf(MoreIcons.Video, MoreIcons.Music, Lucide.ImageIcon),
            enabled = listOf(hasVideo, p.hasAudio, false),
        )
        if (model.mode == Mode.VIDEO) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quality", style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                    val best = p.videoOptions.firstOrNull { it.height <= 1080 }?.height
                    if (best != null && best > 0) Text("Best for your phone: ${best}p", style = MaterialTheme.typography.bodySmall, color = c.soft)
                }
                val presets = p.videoOptions.presets()
                if (presets.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { (name, h) -> FormatPill(name, model.height == h) { model.height = h } }
                }
                Grid(p.videoOptions, columns = 3) { o ->
                    OptionChip(if (o.height > 0) "${o.height}p" else if (p.videoOptions.size > 1) "HD file" else "Best", sizeText(o.sizeBytes).replace("size unknown", "—"), model.height == o.height, { model.height = o.height }, Modifier.fillMaxWidth())
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Format", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("MP4", "WEBM").forEach { f -> FormatPill(f, model.container == f) { model.container = f } }
                }
                val codec = p.videoOptions.firstOrNull { it.height == model.height }?.detail
                val webm = model.container == "WEBM" || codec == "VP9"
                if (webm || codec == "AV1") Text(
                    "Sending it to an iPhone? This type may not play there." + when {
                        p.videoOptions.any { it.height == 0 && it.detail.startsWith("MP4") } -> " HD file plays everywhere."
                        webm && codec == "H.264" -> " MP4 plays everywhere."
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall, color = c.warnInk,
                )
                if (model.container == "MP4" && codec == "VP9") Text(
                    "${p.site.label} sends this quality only as VP9, so it saves as WEBM (plays in most video apps).",
                    style = MaterialTheme.typography.bodySmall, color = c.soft,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Audio", style = MaterialTheme.typography.titleSmall, color = c.ink)
                val options = p.audioOptions.ifEmpty { listOf(com.chanuka.fitch.engine.AudioOption("M4A", null, null)) }
                Grid(options, columns = 2) { a ->
                    val sub = listOfNotNull(a.kbps?.let { "$it kbps" }, a.sizeBytes?.let { sizeText(it) }).joinToString(" · ").ifEmpty { "Best quality" }
                    OptionChip(a.format, sub, model.audioFormat == a.format, { model.audioFormat = a.format }, Modifier.fillMaxWidth())
                }
                Text("Saved as the site sends it, with no quality loss.", style = MaterialTheme.typography.bodySmall, color = c.soft)
            }
        }
        Column(Modifier.fillMaxWidth().clip(Fitch.ListShape).background(c.field).border(1.dp, c.cardEdge, Fitch.ListShape).padding(horizontal = 15.dp, vertical = 3.dp)) {
            InfoRow("File size", sizeText(model.sizeNow))
            ThinDivider()
            InfoRow("Details", if (model.mode == Mode.AUDIO) model.summary(p) else p.videoOptions.firstOrNull { it.height == model.height }?.detail ?: "Video")
            ThinDivider()
            InfoRow("Saves to", if (model.mode == Mode.AUDIO && Repo.get(model.repoContext).prefs.settings.value.saveTree == null) "Music/Fitch" else saveFolder(model.repoContext, p.site.folder))
        }
        if (model.mode == Mode.VIDEO && p.subtitles.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Subtitles", style = MaterialTheme.typography.titleSmall, color = c.ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormatPill("None", model.subs == null) { model.subs = null }
                p.subtitles.forEach { s -> FormatPill(s.label, model.subs == s.key) { model.subs = s.key } }
            }
            if (model.subs != null) Text("Saved as an SRT file next to the video.", style = MaterialTheme.typography.bodySmall, color = c.soft)
        }
        model.playlistUrl?.let { url -> LinkText("This video is in a playlist. Show all videos", { model.openPlaylist(url) }, icon = Lucide.LayoutGrid) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Remember this choice for ${p.site.label}", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.ink, modifier = Modifier.weight(1f))
            FitchToggle(model.rememberChoice, { model.rememberChoice = it })
        }
        val size = model.sizeNow
        PrimaryButton(if (size != null) "Download · ${sizeText(size)}" else "Download", { model.download() }, Modifier.fillMaxWidth(), icon = Lucide.Download)
    }
}

/** "You saved this before": a reminder, not a stop. */
@Composable
private fun SavedBefore(model: SheetModel) {
    val j = model.savedBefore ?: return
    val c = LocalTallyColors.current
    val context = LocalContext.current
    var several by remember { androidx.compose.runtime.mutableStateOf<DownloadJob?>(null) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.warnBg).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(j.createdAt))
        Text("You saved this on $day (${j.summary}).", style = MaterialTheme.typography.bodyMedium, color = c.warnInk, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        LinkText("Open", { openJob(context, j) { several = it } })
    }
    several?.let { androidx.compose.ui.window.Dialog({ several = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { FilesSheet(it) { several = null } } }
}

@Composable
private fun ColumnScope.ItemsPicker(model: SheetModel, p: Preview) {
    val c = LocalTallyColors.current
    val items = p.items
    val story = p.kindLine.startsWith("Stor") || p.kindLine.startsWith("Highlight")
    if (items.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
        val sel = model.selected.mapNotNull { items.getOrNull(it) }
        val ph = sel.count { !it.isVideo }
        Text("${sel.size} of ${items.size} selected · $ph photo${if (ph == 1) "" else "s"}, ${sel.size - ph} video${if (sel.size - ph == 1) "" else "s"}",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), color = c.ink, modifier = Modifier.weight(1f))
        val all = model.selected.size == items.size
        LinkText(if (all) "Clear" else "Select all", { model.selected = if (all) emptySet() else items.indices.toSet() })
    }
    var looking by remember { androidx.compose.runtime.mutableStateOf<MediaItem?>(null) }
    looking?.let { PreviewItem(it) { looking = null } }
    // Three in a row also for stories, so there is room for the preview button.
    Grid(items.indices.toList(), columns = 3) { i ->
        Tile(items[i], i in model.selected, story, onLook = { looking = items[i] }) { model.selected = if (i in model.selected) model.selected - i else model.selected + i }
    }
    p.notice?.let {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = c.warnInk)
            Details(p.noticeDetail)
        }
    }
    // Videos that come in several qualities: pick one (the best is chosen to start with).
    val qualities = model.directQualities(p)
    if (qualities.isNotEmpty() && model.selected.any { items.getOrNull(it)?.isVideo == true }) Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("Video quality", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Grid(qualities, columns = 3) { h ->
            OptionChip("${h}p", if (h == qualities.first()) "Best" else "Smaller file", model.height == h, { model.height = h }, Modifier.fillMaxWidth())
        }
    }
    Column(Modifier.fillMaxWidth().clip(Fitch.ListShape).background(c.field).border(1.dp, c.cardEdge, Fitch.ListShape).padding(horizontal = 15.dp, vertical = 3.dp)) {
        InfoRow("Quality", if (qualities.isNotEmpty() && model.height > 0) "Photos original · videos up to ${model.height}p" else "Original · photos JPG, videos MP4")
        ThinDivider()
        InfoRow("Saves to", saveFolder(model.repoContext, p.site.folder))
    }
    if (p.usedSignIn) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.goodBg).padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Lucide.ShieldCheck, null, tint = c.goodInk, modifier = Modifier.size(15.dp))
        Text(
            (if (p.privateAccount) "Private account — " else "") + "using your ${p.site.label} sign-in, kept encrypted",
            style = MaterialTheme.typography.bodySmall, color = c.goodInk,
        )
    }
    val n = model.selected.size
    PrimaryButton(if (n == 0) "Select something to download" else "Download $n item${if (n == 1) "" else "s"}", { model.download() }, Modifier.fillMaxWidth(), enabled = n > 0, icon = Lucide.Download)
}

@Composable
private fun Tile(item: MediaItem, on: Boolean, story: Boolean, onLook: () -> Unit, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(if (story) 9f / 16f else 4f / 5f).clip(shape).background(c.track)
            .border(2.5.dp, if (on) c.ember else Color.Transparent, shape)
            .graphicsLayer { alpha = if (on) 1f else 0.55f }
            .pressable(onClick = onClick)
            .semantics { contentDescription = (if (item.isVideo) "Video" else "Photo") + if (on) ", selected" else "" },
    ) {
        val img = item.thumb ?: item.url.takeIf { !item.isVideo }
        if (img != null) AsyncImage(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(MoreIcons.Play, null, tint = c.soft, modifier = Modifier.align(Alignment.Center).size(24.dp))
        if (item.isVideo) Row(
            Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MoreIcons.Play, null, tint = Color.White, modifier = Modifier.size(9.dp))
            item.durationSec?.let { Text(" " + YtDlpJson.formatDuration(it), style = MaterialTheme.typography.labelSmall, color = Color.White) }
        }
        if (story && item.takenAt != null) {
            val hours = ((System.currentTimeMillis() / 1000 - item.takenAt) / 3600).coerceAtLeast(0)
            Text(if (hours < 1) "now" else "${hours}h", style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(44.dp).pressable(onClick = onLook).semantics { contentDescription = "Preview" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.Eye, null, tint = Color.White, modifier = Modifier.size(15.dp)) }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                .background(if (on) c.ember else Color.Black.copy(alpha = 0.25f), CircleShape)
                .border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Lucide.Check, null, tint = Color.White, modifier = Modifier.size(12.dp)) }
    }
}

@Composable
internal fun <T> Grid(items: List<T>, columns: Int, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { Box(Modifier.weight(1f)) { cell(it) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Downloading(phase: Phase.Downloading, onClose: () -> Unit, autoClose: Boolean) {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val job by repo.db.downloads().watch(phase.jobId).collectAsState(initial = null)
    val j = job ?: return
    val files = remember(j.files) { runCatching { repo.json.decodeFromString(ListSerializer(SavedFile.serializer()), j.files) }.getOrDefault(emptyList()) }
    when (j.state) {
        Status.DONE -> {
            var several by remember { androidx.compose.runtime.mutableStateOf<DownloadJob?>(null) }
            LaunchedEffect(several) { if (autoClose && several == null) { delay(if (j.error != null) 8000 else 3000); onClose() } }
            several?.let { androidx.compose.ui.window.Dialog({ several = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { FilesSheet(it) { several = null } } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(c.goodBg, CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.Check, null, tint = c.goodInk, modifier = Modifier.size(20.dp)) }
                Column(Modifier.weight(1f)) {
                    Text("Saved · ${sizeText(files.sumOf { it.size })}", style = MaterialTheme.typography.titleMedium, color = c.ink)
                    Text(files.firstOrNull()?.folder ?: "", style = MaterialTheme.typography.bodySmall, color = c.soft)
                    // Said when another quality than the picked one had to be saved.
                    j.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.soft) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Share", { files.firstOrNull()?.let { shareFiles(context, files) } }, Modifier.weight(1f), soft = true)
                PrimaryButton("Open", { openJob(context, j) { several = it } }, Modifier.weight(1f))
            }
        }
        Status.FAILED, Status.CANCELED -> {
            Problem(
                Phase.Problem(if (j.state == Status.CANCELED) "Canceled" else "Download failed", j.error ?: "The download was stopped."),
                onClose, {}, onRetry = { scope.launch { repo.retry(j) } },
            )
        }
        Status.PAUSED -> {
            Text("Paused at ${(j.progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = c.ink)
            Text(j.title, style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ProgressBar(j.progress)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Close", onClose, Modifier.weight(1f))
                PrimaryButton("Resume", { Jobs.resume(context, j.id) }, Modifier.weight(1f), icon = MoreIcons.Play)
            }
        }
        else -> {
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp, 38.dp).clip(RoundedCornerShape(10.dp)).background(c.iconTint)) {
                    if (j.thumbnail != null) AsyncImage(j.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    Text(j.title, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(j.summary, style = MaterialTheme.typography.bodySmall, color = c.soft)
                }
            }
            if (phase.autoStarted != null) Text("Started with your saved choice: ${phase.autoStarted}", style = MaterialTheme.typography.bodySmall, color = c.accent)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ProgressBar(j.progress)
                Row {
                    Text(progressLine(j), style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.weight(1f))
                    if (j.etaSec > 0) Text("${j.etaSec} s left", style = MaterialTheme.typography.bodySmall, color = c.soft)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Cancel", { Jobs.cancel(context, j.id) }, Modifier.weight(1f))
                SecondaryButton("Pause", { Jobs.pause(context, j.id) }, Modifier.weight(1f))
                SecondaryButton("Hide", onClose, Modifier.weight(1f), soft = true)
            }
        }
    }
}

fun progressLine(j: DownloadJob): String = when {
    j.state == Status.QUEUED -> "Waiting for its turn…"
    j.state == Status.PAUSED -> "Paused at ${(j.progress * 100).toInt()}%"
    j.itemCount > 1 -> "${(j.itemsDone + 1).coerceAtMost(j.itemCount)} of ${j.itemCount} · ${(j.progress * 100).toInt()}%"
    j.bytesTotal > 0 -> "${sizeText((j.bytesTotal * j.progress).toLong())} of ${sizeText(j.bytesTotal)}" + (j.speed?.let { " · $it" } ?: "")
    else -> "${(j.progress * 100).toInt()}%" + (j.speed?.let { " · $it" } ?: "")
}

/** The error text with the app and Android versions, ready to paste. No account details are in it. */
private fun copyDetails(context: Context, detail: String) {
    val text = "Fitch ${com.chanuka.fitch.BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n$detail"
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Fitch details", text))
}

/** Where a download goes: your own folder, or the normal one. */
private fun saveFolder(context: Context, folder: String): String =
    Repo.get(context).prefs.settings.value.saveTree?.let { com.chanuka.fitch.storage.Saver.folderName(it) + "/" + folder } ?: "Download/Fitch/$folder"

fun openFile(context: Context, f: SavedFile) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.uri), f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }
}

fun shareFiles(context: Context, files: List<SavedFile>) {
    val uris = ArrayList(files.map { Uri.parse(it.uri) })
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(files[0].mime)
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
