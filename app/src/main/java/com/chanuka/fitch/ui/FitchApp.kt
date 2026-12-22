package com.chanuka.fitch.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.fitch.Repo
import com.chanuka.fitch.auth.SignInActivity
import com.chanuka.fitch.ui.components.GlassBackground
import com.chanuka.fitch.ui.components.glass
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.screens.AccountsScreen
import com.chanuka.fitch.ui.screens.DownloadsScreen
import com.chanuka.fitch.ui.screens.HomeScreen
import com.chanuka.fitch.ui.screens.SettingsScreen
import com.chanuka.fitch.ui.sheet.DownloadSheet
import com.chanuka.fitch.ui.sheet.PopupSurface
import com.chanuka.fitch.ui.sheet.SheetModel
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide

enum class Tab(val label: String, val icon: ImageVector, val secure: Boolean) {
    Home("Home", Lucide.House, false),
    Downloads("Downloads", Lucide.Download, false),
    Accounts("Accounts", Lucide.User, true),
    Settings("Settings", Lucide.Settings, true),
}

/** The app inside: four tabs and Tally's floating glass bar. [onSecure] hides screens with account details from screenshots. */
@Composable
fun FitchApp(openPage: String?, onOpened: () -> Unit, onSecure: (Boolean) -> Unit) {
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var sheetText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val model = remember { SheetModel(repo, scope) }

    LaunchedEffect(openPage) {
        if (openPage == "downloads") tab = Tab.Downloads
        if (openPage != null) onOpened()
    }
    LaunchedEffect(tab) { onSecure(tab.secure) }
    // Once a day: is there a newer Fitch, and do the sign-ins still work?
    LaunchedEffect(Unit) { runCatching { repo.updates.check() }; runCatching { repo.accounts.check() } }
    LaunchedEffect(tab) { if (tab == Tab.Accounts) runCatching { repo.accounts.check() } }

    Box(Modifier.fillMaxSize()) {
        GlassBackground()
        AnimatedContent(tab, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "tab") { t ->
            when (t) {
                Tab.Home -> HomeScreen(onCheck = { text -> sheetText = text; model.load(text) }, onSeeAll = { tab = Tab.Downloads }, onAccounts = { tab = Tab.Accounts })
                Tab.Downloads -> DownloadsScreen()
                Tab.Accounts -> AccountsScreen()
                Tab.Settings -> SettingsScreen()
            }
        }
        BottomBar(tab, { tab = it }, Modifier.align(Alignment.BottomCenter))
        val deleted by repo.trash.pending.collectAsState()
        deleted?.let { UndoBar(it.title, { repo.trash.undo() }, Modifier.align(Alignment.BottomCenter)) }
        if (sheetText != null) {
            PopupSurface(onDismiss = { model.close(); sheetText = null }) {
                DownloadSheet(
                    model = model,
                    onClose = { model.close(); sheetText = null },
                    onSignIn = { site -> context.startActivity(SignInActivity.intent(context, site)); sheetText = null; tab = Tab.Accounts },
                    autoCloseWhenDone = true,
                )
            }
        }
    }
}

/** "Deleted … Undo", for the few seconds before the files really go. */
@Composable
private fun UndoBar(title: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    Row(
        modifier.navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 92.dp).widthIn(max = 520.dp).fillMaxWidth()
            .glass(RoundedCornerShape(20.dp), strong = true).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Deleted: $title", style = MaterialTheme.typography.bodyMedium, color = c.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        com.chanuka.fitch.ui.components.LinkText("Undo", onUndo)
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    Row(
        modifier.navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp).widthIn(max = 520.dp).fillMaxWidth().height(66.dp)
            .glass(RoundedCornerShape(33.dp), strong = true).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Tab.entries.forEach { t ->
            val on = t == selected
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(27.dp))
                    .let { if (on) it.background(Brush.verticalGradient(listOf(c.navActiveTop, c.navActiveBottom))) else it }
                    .pressable(role = Role.Tab) { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon, null, tint = if (on) c.navActiveInk else c.soft, modifier = Modifier.size(20.dp))
                Text(t.label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = if (on) c.navActiveInk else c.soft, maxLines = 1)
            }
        }
    }
}
