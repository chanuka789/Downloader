package com.chanuka.fitch.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchCard
import com.chanuka.fitch.ui.components.LinkText
import com.chanuka.fitch.ui.components.ListCard
import com.chanuka.fitch.ui.components.ScreenTitle
import com.chanuka.fitch.ui.components.Segmented
import com.chanuka.fitch.ui.components.ThinDivider
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.sheet.openFile
import com.chanuka.fitch.ui.sheet.shareFiles
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons
import com.chanuka.fitch.work.Jobs
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

@Composable
fun DownloadsScreen() {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val scope = rememberCoroutineScope()
    val jobs by repo.db.downloads().all().collectAsState(initial = emptyList())
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = when (tab) {
        0 -> jobs.filter { it.active }
        1 -> jobs.filter { it.state == Status.DONE }
        else -> jobs.filter { it.state == Status.FAILED || it.state == Status.CANCELED }
    }
    fun files(j: DownloadJob) = runCatching { repo.json.decodeFromString(ListSerializer(SavedFile.serializer()), j.files) }.getOrDefault(emptyList())

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Fitch.ScreenPadding, end = Fitch.ScreenPadding, top = 20.dp, bottom = Fitch.BottomSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            ScreenTitle("Downloads", "Tap a finished download to open it", Modifier.widthIn(max = 640.dp)) {
                if (tab != 0 && shown.isNotEmpty()) LinkText("Clear", { scope.launch { repo.db.downloads().clearFinished() } })
            }
        }
        item {
            val counts = listOf(jobs.count { it.active }, jobs.count { it.state == Status.DONE }, jobs.count { it.state == Status.FAILED || it.state == Status.CANCELED })
            Segmented(listOf("Running ${counts[0]}", "Done ${counts[1]}", "Failed ${counts[2]}"), tab, { tab = it }, Modifier.widthIn(max = 640.dp))
        }
        if (shown.isEmpty()) item {
            FitchCard(Modifier.widthIn(max = 640.dp)) {
                Text(
                    when (tab) { 0 -> "Nothing is downloading. Share a link to Fitch from any app."; 1 -> "Finished downloads show here."; else -> "No failed downloads." },
                    style = MaterialTheme.typography.bodyMedium, color = c.soft,
                )
            }
        } else item {
            ListCard(Modifier.widthIn(max = 640.dp)) {
                shown.forEachIndexed { i, j ->
                    if (i > 0) ThinDivider()
                    JobRow(j, showProgress = j.active, trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            when (j.state) {
                                Status.QUEUED, Status.RUNNING -> Act(Lucide.X, "Cancel") { Jobs.cancel(context, j.id) }
                                Status.DONE -> {
                                    Act(MoreIcons.Share, "Share") { shareFiles(context, files(j)) }
                                    Act(Lucide.Trash, "Delete file") { scope.launch { files(j).forEach { repo.saver.delete(it) }; repo.db.downloads().delete(j.id) } }
                                }
                                else -> {
                                    Act(Lucide.RotateCcw, "Retry") { scope.launch { repo.retry(j) } }
                                    Act(Lucide.Trash, "Remove") { scope.launch { repo.db.downloads().delete(j.id) } }
                                }
                            }
                        }
                    }, onClick = { if (j.state == Status.DONE) files(j).firstOrNull()?.let { openFile(context, it) } })
                }
            }
        }
    }
}

@Composable
private fun Act(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    Box(Modifier.size(38.dp).clip(Fitch.ChipShape).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = c.soft, modifier = Modifier.size(18.dp))
    }
}
