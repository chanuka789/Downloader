package com.chanuka.fitch.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.engine.EngineState
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.ui.components.Badge
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchCard
import com.chanuka.fitch.ui.components.ListCard
import com.chanuka.fitch.ui.components.Pill
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.ProgressBar
import com.chanuka.fitch.ui.components.ScreenTitle
import com.chanuka.fitch.ui.components.SectionHeader
import com.chanuka.fitch.ui.components.ThinDivider
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.sheet.FilesSheet
import com.chanuka.fitch.ui.sheet.openJob
import com.chanuka.fitch.ui.sheet.progressLine
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons

@Composable
fun HomeScreen(onCheck: (String) -> Unit, onSeeAll: () -> Unit, onAccounts: () -> Unit) {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val jobs by repo.db.downloads().all().collectAsState(initial = emptyList())
    val engine by repo.engines.state.collectAsState()
    var link by rememberSaveable { mutableStateOf("") }
    var engineCheck by remember { mutableStateOf(false) }
    if (engineCheck) EngineCheckDialog { engineCheck = false }
    val settings by repo.prefs.settings.collectAsState()
    val deleting by repo.trash.pending.collectAsState()
    var several by remember { mutableStateOf<DownloadJob?>(null) }
    // Only "a link was copied" is looked at here; the text itself is read when you tap.
    var copiedAt by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(0L) }
    var ignored by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(0L) }
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    androidx.compose.runtime.LaunchedEffect(focused) { if (focused) copiedAt = copiedLinkTime(context) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Fitch.ScreenPadding, end = Fitch.ScreenPadding, top = 20.dp, bottom = Fitch.BottomSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            ScreenTitle("Fitch", "Share a link, or paste one here", Modifier.widthIn(max = 640.dp)) {
                when (val e = engine) {
                    is EngineState.Ready -> Badge("Engine ready", c.goodInk, c.goodBg, Lucide.Check)
                    EngineState.Updating -> Badge("Updating…", c.warnInk, c.warnBg)
                    is EngineState.Failed -> Badge("Engine problem", c.dangerInk, c.dangerBg, MoreIcons.Alert, Modifier.clip(Fitch.ChipShape).pressable { engineCheck = true })
                    EngineState.Starting -> Badge("Starting…", c.warnInk, c.warnBg)
                }
            }
        }
        settings.newVersion?.let { v ->
            item {
                Notice("Fitch $v is ready", "Tap to open its download page.", Lucide.Sparkles) {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(com.chanuka.fitch.data.Updates.PAGE))) }
                }
            }
        }
        settings.expired.mapNotNull { n -> runCatching { Site.valueOf(n) }.getOrNull() }.forEach { s ->
            item { Notice("${s.label} signed you out", "Tap to sign in again. Private posts and stories need it.", Lucide.Lock, onClick = onAccounts) }
        }
        if (copiedAt > 0 && copiedAt != ignored && link.isEmpty()) item {
            Notice("You copied a link", "Tap to download it.", MoreIcons.Link, onDismiss = { ignored = copiedAt }) {
                ignored = copiedAt
                clipboardText(context)?.let { link = ""; onCheck(it) }
            }
        }
        item {
            FitchCard(Modifier.widthIn(max = 640.dp)) {
                Text("Link", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).heightIn(min = 50.dp).clip(Fitch.FieldShape).background(c.field).border(1.dp, c.hairline, Fitch.FieldShape).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (link.isEmpty()) Text("One link or several", style = MaterialTheme.typography.bodyLarge, color = c.soft)
                        BasicTextField(
                            link, { link = it }, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
                            cursorBrush = SolidColor(c.ember),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { if (link.isNotBlank()) onCheck(link) }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        Modifier.size(50.dp).clip(Fitch.FieldShape).background(c.iconTint).pressable { clipboardText(context)?.let { link = it } },
                        contentAlignment = Alignment.Center,
                    ) { Icon(MoreIcons.Clipboard, "Paste", tint = c.accent, modifier = Modifier.size(20.dp)) }
                }
                PrimaryButton("Check link", { onCheck(link.ifBlank { clipboardText(context) ?: "" }) }, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        }
        val running = jobs.filter { it.active || it.state == Status.PAUSED }
        if (running.isNotEmpty()) {
            item { SectionHeader("Now", Modifier.widthIn(max = 640.dp)) }
            item {
                ListCard(Modifier.widthIn(max = 640.dp)) {
                    running.forEachIndexed { i, j -> if (i > 0) ThinDivider(); JobRow(j, showProgress = true) }
                }
            }
        }
        val recent = jobs.filter { !it.active && it.state != Status.PAUSED && it.id != deleting?.id }.take(5)
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recent", Modifier.widthIn(max = 640.dp), action = "See all", onAction = onSeeAll) }
            item {
                ListCard(Modifier.widthIn(max = 640.dp)) {
                    recent.forEachIndexed { i, j -> if (i > 0) ThinDivider(); JobRow(j, showProgress = false, onClick = if (j.state == Status.DONE) ({ openJob(context, j) { several = it } }) else null) }
                }
            }
        }
        if (jobs.isEmpty()) item { HowTo(Modifier.widthIn(max = 640.dp)) }
    }
    several?.let { FilesSheet(it) { several = null } }
}

/** A card that asks for one tap: a new version, a copied link, a lost sign-in. */
@Composable
private fun Notice(title: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onDismiss: (() -> Unit)? = null, onClick: () -> Unit) {
    ListCard(Modifier.widthIn(max = 640.dp)) {
        com.chanuka.fitch.ui.components.ListRow(title, subtitle = text, leading = { com.chanuka.fitch.ui.components.IconTile(icon) }, chevron = onDismiss == null, onClick = onClick,
            trailing = onDismiss?.let { d -> { com.chanuka.fitch.ui.components.CircleButton(Lucide.X, "Not now", d, size = 36.dp) } })
    }
}

/** When a link was copied in the last 10 minutes, or 0. Only the clipboard's label is read, not its text. */
private fun copiedLinkTime(context: Context): Long = runCatching {
    val d = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClipDescription ?: return 0
    if (!d.hasMimeType("text/*") || System.currentTimeMillis() - d.timestamp > 10 * 60_000) return 0
    val isLink = if (android.os.Build.VERSION.SDK_INT >= 31 && d.classificationStatus == android.content.ClipDescription.CLASSIFICATION_COMPLETE)
        d.getConfidenceScore(android.view.textclassifier.TextClassifier.TYPE_URL) > 0.5f else false
    if (isLink) d.timestamp else 0
}.getOrDefault(0)

@Composable
private fun HowTo(modifier: Modifier) {
    val c = LocalTallyColors.current
    FitchCard(modifier) {
        Text("How to download", style = MaterialTheme.typography.titleMedium, color = c.ink)
        listOf(
            "In YouTube, Instagram, Facebook or any app, tap Share.",
            "Pick Fitch. A small popup opens over that app.",
            "Choose video, audio or photos, the quality and format, then Download.",
            "For private Instagram or Facebook posts, sign in once in Accounts.",
        ).forEachIndexed { i, s ->
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}", style = MaterialTheme.typography.titleSmall, color = c.accent, modifier = Modifier.background(c.iconTint, Fitch.ChipShape).padding(horizontal = 8.dp, vertical = 2.dp))
                Text(s, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
            }
        }
    }
}

@Composable
fun JobRow(j: DownloadJob, showProgress: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = LocalTallyColors.current
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.pressable(onClick = onClick) else it }.padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(Fitch.TileShape).background(c.iconTint), contentAlignment = Alignment.Center) {
            if (j.thumbnail != null) AsyncImage(j.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Lucide.Download, null, tint = c.iconInk, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(j.title, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val site = runCatching { Site.valueOf(j.site).label }.getOrDefault(j.site)
            val line = when (j.state) {
                Status.DONE -> "$site · ${j.summary}"
                Status.FAILED -> j.error ?: "Failed"
                Status.CANCELED -> "Canceled"
                else -> progressLine(j)
            }
            Text(line, style = MaterialTheme.typography.bodySmall, color = if (j.state == Status.FAILED) c.dangerInk else c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (showProgress && (j.active || j.state == Status.PAUSED)) ProgressBar(j.progress, height = 5.dp)
        }
        if (trailing != null) trailing() else if (!showProgress) Pill(kindOf(j))
    }
}

internal fun kindOf(j: DownloadJob) = when {
    j.summary.contains("kbps") || j.summary == "M4A" || j.summary == "OPUS" -> "Audio"
    j.summary.contains("photo") && !j.summary.contains("video") -> "Photos"
    j.itemCount > 1 -> "Items"
    else -> "Video"
}

fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.take(4000)
}
