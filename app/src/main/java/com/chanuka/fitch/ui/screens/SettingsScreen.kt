package com.chanuka.fitch.ui.screens

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chanuka.fitch.BuildConfig
import com.chanuka.fitch.MainActivity
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.Sessions
import com.chanuka.fitch.data.normal
import com.chanuka.fitch.engine.EngineState
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchToggle
import com.chanuka.fitch.ui.components.FormatPill
import com.chanuka.fitch.ui.components.IconTile
import com.chanuka.fitch.ui.components.ListCard
import com.chanuka.fitch.ui.components.ListRow
import com.chanuka.fitch.ui.components.FitchCard
import com.chanuka.fitch.ui.components.ScreenTitle
import com.chanuka.fitch.ui.components.SecondaryButton
import com.chanuka.fitch.ui.components.SectionHeader
import com.chanuka.fitch.ui.components.ThinDivider
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons
import com.chanuka.fitch.work.Jobs
import androidx.work.WorkManager
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val s by repo.prefs.settings.collectAsState()
    val engine by repo.engines.state.collectAsState()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Android remembers this permission until you take it back.
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            repo.prefs.update { it.copy(saveTree = uri.toString()) }
        }
    }
    var checking by remember { mutableStateOf<String?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }
    var engineCheck by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf(batteryLimited(context)) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { battery = batteryLimited(context); kotlinx.coroutines.delay(1500) } }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Fitch.ScreenPadding, end = Fitch.ScreenPadding, top = 20.dp, bottom = Fitch.BottomSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { ScreenTitle("Settings", null, Modifier.widthIn(max = 640.dp)) }

        item { SectionHeader("Default choice in the popup", Modifier.widthIn(max = 640.dp)) }
        item {
            FitchCard(Modifier.widthIn(max = 640.dp)) {
                Text("Video quality", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Pills(listOf(2160, 1440, 1080, 720, 480).map { "${it}p" }, "${s.defaults.height}p") { v -> repo.prefs.update { it.copy(defaults = it.defaults.copy(height = v.removeSuffix("p").toInt())) } }
                Text("Video format", style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.padding(top = 14.dp))
                Pills(listOf("MP4", "WEBM"), s.defaults.normal().container) { v -> repo.prefs.update { it.copy(defaults = it.defaults.copy(container = v)) } }
                Text("Audio format", style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.padding(top = 14.dp))
                Pills(listOf("M4A", "OPUS"), s.defaults.normal().audioFormat) { v -> repo.prefs.update { it.copy(defaults = it.defaults.copy(audioFormat = v)) } }
            }
        }
        if (s.remember.isNotEmpty()) {
            item { SectionHeader("Starts at once (remembered)", Modifier.widthIn(max = 640.dp)) }
            item {
                ListCard(Modifier.widthIn(max = 640.dp)) {
                    s.remember.entries.forEachIndexed { i, (site, ch) ->
                        if (i > 0) ThinDivider()
                        val label = runCatching { Site.valueOf(site).label }.getOrDefault(site)
                        ListRow(label, subtitle = if (ch.mode == "AUDIO") ch.normal().audioFormat else "${ch.height}p · ${ch.normal().container}",
                            trailing = { SecondaryButton("Forget", { repo.prefs.update { it.copy(remember = it.remember - site) } }) })
                    }
                }
            }
        }

        item { SectionHeader("Speed", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                ListRow(
                    "Turbo downloads",
                    subtitle = if (s.turbo && !s.turboNow) "Didn't work on this phone last time, so normal downloads are used for a few days."
                    else "16 connections per file with aria2c. If it fails, Fitch finishes the normal way.",
                    leading = { IconTile(Lucide.Zap) },
                    trailing = { FitchToggle(s.turbo, { v -> repo.prefs.update { it.copy(turbo = v, turboFailedAt = 0) } }) },
                )
                ThinDivider()
                ListRow("Download on Wi-Fi only", subtitle = "Saves mobile data. Downloads wait until you are on Wi-Fi.", leading = { IconTile(MoreIcons.Globe) },
                    trailing = { FitchToggle(s.wifiOnly, { v -> repo.prefs.update { it.copy(wifiOnly = v) }; scope.launch { if (repo.db.downloads().waiting() > 0) Jobs.kick(context, restart = true) } }) })
            }
        }

        item { SectionHeader("Save folder", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                ListRow(s.saveTree?.let { com.chanuka.fitch.storage.Saver.folderName(it) } ?: "Download/Fitch", subtitle = if (s.saveTree == null) "Audio goes to Music/Fitch. Tap to choose your own folder." else "Everything is saved here, in a folder for each site.",
                    leading = { IconTile(MoreIcons.Folder) }, chevron = s.saveTree == null, onClick = { runCatching { pickFolder.launch(null) } },
                    trailing = if (s.saveTree == null) null else ({ SecondaryButton("Reset", { repo.prefs.update { it.copy(saveTree = null) } }) }))
            }
        }

        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                ListRow(
                    "Keep downloads running",
                    subtitle = if (battery) "Android may stop Fitch in the background. Tap to allow it." +
                        (if (isHuawei) " On Huawei, also: Settings → Apps → App launch → Fitch → Manage manually, and turn on all three." else "")
                    else "Allowed: Fitch can keep downloading in the background." +
                        (if (isHuawei) " On Huawei, also check App launch → Fitch → Manage manually." else ""),
                    leading = { IconTile(Lucide.ShieldCheck) },
                    chevron = battery,
                    onClick = if (battery) ({ askBatteryExemption(context) }) else null,
                )
            }
        }

        item { SectionHeader("Security", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                val can = MainActivity.canLock(context)
                ListRow(
                    "App lock", subtitle = if (can) "Fingerprint, face or PIN when Fitch opens" else "Set a screen lock on your phone first",
                    leading = { IconTile(Lucide.FingerprintPattern) },
                    trailing = { FitchToggle(s.lock && can, { v -> if (can) repo.prefs.update { it.copy(lock = v) } }) },
                )
            }
        }

        item { SectionHeader("Download engine", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                val version = (engine as? EngineState.Ready)?.version
                ListRow(
                    "yt-dlp", subtitle = when (engine) {
                        EngineState.Updating -> "Updating…"
                        is EngineState.Failed -> "Problem: ${(engine as EngineState.Failed).reason}"
                        EngineState.Starting -> "Starting…"
                        else -> "Version ${version ?: "unknown"}"
                    },
                    leading = { IconTile(Lucide.RefreshCw) },
                    trailing = {
                        SecondaryButton("Update", {
                            scope.launch {
                                message = runCatching { if (repo.engines.update(s.nightlyEngine)) "yt-dlp was updated." else "yt-dlp is already up to date." }
                                    .getOrElse { "Update failed: ${it.message ?: "no connection"}" }
                            }
                        }, soft = true, enabled = engine !is EngineState.Updating)
                    },
                )
                ThinDivider()
                ListRow("Engine check", subtitle = if (engine is EngineState.Failed) "The engine didn't start: tap to see why and repair it" else "See the engine's files and repair it",
                    leading = { IconTile(MoreIcons.Alert) }, chevron = true, onClick = { engineCheck = true })
                ThinDivider()
                ListRow("Update by itself every week", leading = { IconTile(Lucide.Clock) },
                    trailing = { FitchToggle(s.autoUpdateEngine, { v -> repo.prefs.update { it.copy(autoUpdateEngine = v) }; Jobs.scheduleEngineUpdates(context, v) }) })
                ThinDivider()
                ListRow("Use nightly versions", subtitle = "Newest fixes first, sometimes less tested", leading = { IconTile(Lucide.Sparkles) },
                    trailing = { FitchToggle(s.nightlyEngine, { v -> repo.prefs.update { it.copy(nightlyEngine = v) } }) })
            }
        }
        message?.let { m -> item { Text(m, style = MaterialTheme.typography.bodyMedium, color = c.accent, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) } }

        item { SectionHeader("Your data", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                ListRow("Delete all data", subtitle = "Signs out, clears history and settings. Downloaded files stay in Download/Fitch.",
                    leading = { IconTile(Lucide.Trash) }, chevron = true, onClick = { confirmWipe = true })
            }
        }

        item { SectionHeader("Fitch updates", Modifier.widthIn(max = 640.dp)) }
        item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                ListRow("Fitch ${BuildConfig.VERSION_NAME}", subtitle = checking ?: s.newVersion?.let { "Version $it is ready" } ?: "Looks on GitHub for new versions", leading = { IconTile(Lucide.Download) },
                    trailing = {
                        if (s.newVersion != null) SecondaryButton("Get it", { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(com.chanuka.fitch.data.Updates.PAGE))) } }, soft = true)
                        else SecondaryButton("Check", {
                            checking = "Checking…"
                            scope.launch { val ok = repo.updates.check(now = true); checking = if (!ok) "Couldn't check. Try again later." else if (repo.prefs.settings.value.newVersion == null) "No newer version on GitHub" else null }
                        }, soft = true)
                    })
                ThinDivider()
                ListRow("Tell me about new versions", leading = { IconTile(Lucide.Bell) }, trailing = { FitchToggle(s.updateAlerts, { v -> repo.prefs.update { it.copy(updateAlerts = v) } }) })
            }
        }

        item { SectionHeader("About", Modifier.widthIn(max = 640.dp)) }
        item {
            FitchCard(Modifier.widthIn(max = 640.dp)) {
                Text("Fitch ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(
                    "Download engine based on Seal by JunkFood02 (GPL-3.0). Uses yt-dlp (Unlicense), youtubedl-android (GPL-3.0), " +
                        "Python and aria2c (GPL-2.0). DM Sans font (SIL Open Font License), Lucide icons (ISC). " +
                        "Fitch is GPL-3.0. For personal use: only download what you have the right to keep.",
                    style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }

    if (engineCheck) EngineCheckDialog { engineCheck = false }

    if (confirmWipe) AlertDialog(
        onDismissRequest = { confirmWipe = false },
        title = { Text("Delete all data?") },
        text = { Text("This signs you out of Instagram and Facebook, and clears download history and settings. Files you downloaded are kept.") },
        confirmButton = {
            TextButton({
                confirmWipe = false
                scope.launch {
                    WorkManager.getInstance(context).cancelAllWork()
                    repo.db.downloads().deleteAll()
                    Site.entries.forEach { repo.sessions.signOut(it) }
                    repo.box.wipe()
                    repo.sessions.refresh()
                    repo.prefs.wipe()
                    Sessions.cleanCookieFiles(context)
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                    com.chanuka.fitch.storage.Thumbs.wipe(context)
                    context.cacheDir.deleteRecursively()
                    message = "All data was deleted."
                }
            }) { Text("Delete", color = c.dangerInk) }
        },
        dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Pills(options: List<String>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FormatPill(o, o == selected) { onPick(o) } }
    }
}
