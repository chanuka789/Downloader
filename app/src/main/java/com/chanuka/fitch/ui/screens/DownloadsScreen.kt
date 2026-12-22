package com.chanuka.fitch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.storage.Thumbs
import com.chanuka.fitch.ui.components.CircleButton
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchCard
import com.chanuka.fitch.ui.components.FormatPill
import com.chanuka.fitch.ui.components.LinkText
import com.chanuka.fitch.ui.components.ListCard
import com.chanuka.fitch.ui.components.ScreenTitle
import com.chanuka.fitch.ui.components.Segmented
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.sheet.FilesSheet
import com.chanuka.fitch.ui.sheet.openJob
import com.chanuka.fitch.ui.sheet.shareFiles
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons
import com.chanuka.fitch.work.Jobs
import kotlinx.coroutines.launch

private val stopped = listOf(Status.FAILED, Status.CANCELED)

@Composable
fun DownloadsScreen() {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val scope = rememberCoroutineScope()
    val all by repo.db.downloads().all().collectAsState(initial = emptyList())
    val settings by repo.prefs.settings.collectAsState()
    val deleting by repo.trash.pending.collectAsState()
    val jobs = all.filter { it.id != deleting?.id }
    val active = jobs.filter { it.active || it.state == Status.PAUSED }
    var tab by rememberSaveable { mutableIntStateOf(if (active.isEmpty()) 1 else 0) }
    var search by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("All") }
    var site by rememberSaveable { mutableStateOf<String?>(null) }
    var several by remember { mutableStateOf<DownloadJob?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val done = jobs.filter { it.state == Status.DONE }
    val failed = jobs.filter { it.state in stopped }
    val inTab = when (tab) { 0 -> active; 1 -> done; else -> failed }
    val shown = if (tab != 1) inTab else inTab.filter { j ->
        (kind == "All" || kindOf(j) == kind || kind == "Photos" && "photo" in j.summary || kind == "Videos" && ("video" in j.summary || kindOf(j) == "Video")) &&
            (site == null || j.site == site) &&
            (search.isBlank() || search.trim().split(' ').all { w -> j.title.contains(w, ignoreCase = true) || j.site.contains(w, ignoreCase = true) })
    }
    val wide = Modifier.widthIn(max = 640.dp)

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Fitch.ScreenPadding, end = Fitch.ScreenPadding, top = 20.dp, bottom = Fitch.BottomSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            ScreenTitle("Downloads", when (tab) { 0 -> "Pause or cancel any of them"; 1 -> "Tap one to open it"; else -> "Tap the arrow to try again" }, wide) {
                if (tab != 0 && inTab.isNotEmpty()) LinkText("Clear", { confirmClear = true })
                if (tab == 1) CircleButton(if (settings.gallery) Lucide.ListFilter else Lucide.LayoutGrid, if (settings.gallery) "Show as a list" else "Show as a gallery",
                    { repo.prefs.update { it.copy(gallery = !it.gallery) } }, size = 40.dp)
            }
        }
        item { Segmented(listOf("Running ${active.size}", "Done ${done.size}", "Failed ${failed.size}"), tab, { tab = it }, wide) }
        if (tab == 1 && done.isNotEmpty()) item {
            Column(wide, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Fitch.FieldShape).background(c.field).border(1.dp, c.hairline, Fitch.FieldShape).padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Lucide.Search, null, tint = c.soft, modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f)) {
                        if (search.isEmpty()) Text("Search by title or account", style = MaterialTheme.typography.bodyLarge, color = c.soft)
                        BasicTextField(search, { search = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.ember), modifier = Modifier.fillMaxWidth())
                    }
                    if (search.isNotEmpty()) Act(Lucide.X, "Clear search") { search = "" }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Videos", "Photos", "Audio").forEach { k -> FormatPill(k, kind == k) { kind = k } }
                    val sites = done.map { it.site }.distinct()
                    if (sites.size > 1) sites.forEach { s -> FormatPill(label(s), site == s) { site = if (site == s) null else s } }
                }
            }
        }
        if (shown.isEmpty()) item {
            FitchCard(wide) {
                Text(
                    when {
                        inTab.isNotEmpty() -> "Nothing matches. Try another word or filter."
                        tab == 0 -> "Nothing is downloading. Share a link to Fitch from any app."
                        tab == 1 -> "Finished downloads show here."
                        else -> "No failed downloads."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.soft,
                )
            }
        } else if (tab == 1 && settings.gallery) items(shown.chunked(2), key = { it.first().id }) { row ->
            Row(wide, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { j ->
                    GalleryTile(j, Modifier.weight(1f), { openJob(context, j) { several = it } }, { shareFiles(context, repo.files(j)) }, { repo.trash.put(j) })
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        } else items(shown, key = { it.id }) { j ->
            ListCard(wide) {
                JobRow(j, showProgress = j.active || j.state == Status.PAUSED, trailing = {
                    Row {
                        when (j.state) {
                            Status.QUEUED, Status.RUNNING -> {
                                Act(Pause, "Pause") { Jobs.pause(context, j.id) }
                                Act(Lucide.X, "Cancel") { Jobs.cancel(context, j.id) }
                            }
                            Status.PAUSED -> {
                                Act(MoreIcons.Play, "Resume") { Jobs.resume(context, j.id) }
                                Act(Lucide.X, "Cancel") { Jobs.cancel(context, j.id) }
                            }
                            Status.DONE -> {
                                Act(MoreIcons.Share, "Share") { shareFiles(context, repo.files(j)) }
                                Act(Lucide.Trash, "Delete file") { repo.trash.put(j) }
                            }
                            else -> {
                                Act(Lucide.RotateCcw, "Try again") { scope.launch { repo.retry(j) } }
                                Act(Lucide.Trash, "Remove from the list") { repo.trash.put(j) }
                            }
                        }
                    }
                }, onClick = if (j.state == Status.DONE) ({ openJob(context, j) { several = it } }) else null)
            }
        }
    }

    several?.let { FilesSheet(it) { several = null } }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(if (tab == 1) "Clear finished downloads?" else "Clear failed downloads?") },
        text = { Text(if (tab == 1) "This empties the list only. The files stay on your phone." else "This empties the Failed list. Your finished downloads are not touched.") },
        confirmButton = {
            TextButton({
                confirmClear = false
                val which = if (tab == 1) listOf(Status.DONE) else stopped
                val gone = inTab
                scope.launch { repo.db.downloads().clear(which.map { it.name }); gone.forEach { Thumbs.delete(context, it.id) } }
            }) { Text("Clear", color = c.dangerInk) }
        },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
    )
}

private fun label(site: String) = runCatching { Site.valueOf(site).label }.getOrDefault(site)

@Composable
private fun GalleryTile(j: DownloadJob, modifier: Modifier, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val c = LocalTallyColors.current
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(c.field).border(1.dp, c.cardEdge, RoundedCornerShape(20.dp))) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(c.iconTint).pressable(onClick = onOpen), contentAlignment = Alignment.Center) {
            if (j.thumbnail != null) AsyncImage(j.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(if (kindOf(j) == "Audio") MoreIcons.Music else Lucide.Download, null, tint = c.iconInk, modifier = Modifier.size(32.dp))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
            Text(label(j.site), style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
            val badge = if (j.itemCount > 1) "${j.itemCount}" else null
            if (badge != null) Row(
                Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.55f), Fitch.ChipShape).padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) { Icon(Lucide.Copy, null, tint = Color.White, modifier = Modifier.size(11.dp)); Text(badge, style = MaterialTheme.typography.labelSmall, color = Color.White) }
            else if (kindOf(j) == "Video") Box(Modifier.size(38.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) { Icon(MoreIcons.Play, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        Column(Modifier.padding(start = 11.dp, top = 9.dp, end = 4.dp)) {
            Text(j.title, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(j.summary, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Act(MoreIcons.Share, "Share", onShare)
                Act(Lucide.Trash, "Delete file", onDelete)
            }
        }
    }
}

/** Two bars; drawn here because the icon set has none. */
private val Pause: ImageVector by lazy {
    ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
        listOf(7f, 14f).forEach { x ->
            addPath(androidx.compose.ui.graphics.vector.PathBuilder().apply { moveTo(x, 5f); horizontalLineToRelative(3f); verticalLineToRelative(14f); horizontalLineToRelative(-3f); close() }.nodes, fill = SolidColor(Color.Black))
        }
    }.build()
}

@Composable
private fun Act(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    Box(Modifier.size(42.dp).clip(Fitch.ChipShape).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = c.soft, modifier = Modifier.size(18.dp))
    }
}
