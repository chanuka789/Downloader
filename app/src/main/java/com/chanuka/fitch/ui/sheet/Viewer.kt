package com.chanuka.fitch.ui.sheet

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.chanuka.fitch.Repo
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.engine.MediaItem
import com.chanuka.fitch.engine.sizeText
import com.chanuka.fitch.storage.Thumbs
import com.chanuka.fitch.ui.components.CircleButton
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A photo or video of a post, full screen, before anything is saved. Photos can be pinched larger. */
@Composable
fun PreviewItem(item: MediaItem, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (item.isVideo) VideoPreview(item) else {
                var scale by remember { mutableFloatStateOf(1f) }
                var move by remember { mutableStateOf(Offset.Zero) }
                AsyncImage(
                    item.url, "Photo preview", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 5f); move = if (scale == 1f) Offset.Zero else move + pan } }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = move.x; translationY = move.y },
                )
            }
            CircleButton(Lucide.X, "Close preview", onClose, Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(16.dp))
        }
    }
}

@Composable
private fun VideoPreview(item: MediaItem) {
    // A file that already has sound plays as it is; the sharpest ones keep sound apart and are joined only when saved.
    val withSound = item.variants.firstOrNull { it.audioUrl == null }
    val url = withSound?.url ?: item.url
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                setOnPreparedListener { ready = true; start() }
                setOnErrorListener { _, _, _ -> failed = true; true }
                setVideoURI(Uri.parse(url))
            }
        },
        onRelease = { it.stopPlayback() },
    )
    if (failed) Text("This video can't be previewed here, but it can still be downloaded.", color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(40.dp))
    else if (!ready) CircularProgressIndicator(color = Color.White)
    if (ready && withSound == null && item.variants.isNotEmpty()) Box(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp), contentAlignment = Alignment.TopStart) {
        Text("Preview without sound", style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), Fitch.ChipShape).padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

/** All files of one download (a post with several photos), to open one or share them all. */
@Composable
fun FilesSheet(job: DownloadJob, onClose: () -> Unit) {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val files = remember(job.id) { Repo.get(context).files(job) }
    PopupSurface(onClose) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(job.title, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 2)
            Text("${files.size} files · ${sizeText(files.sumOf { it.size })} · tap one to open it", style = MaterialTheme.typography.bodySmall, color = c.soft)
            Grid(files, columns = 3) { f -> SavedTile(f) { openFile(context, f) } }
            PrimaryButton("Share all", { shareFiles(context, files) }, Modifier.fillMaxWidth(), icon = MoreIcons.Share)
        }
    }
}

@Composable
private fun SavedTile(f: SavedFile, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.uri) { value = withContext(Dispatchers.IO) { Thumbs.of(context, f, 400)?.asImageBitmap() } }
    Box(
        Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(14.dp)).background(c.track).pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { Image(it, f.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: Text(f.name.substringAfterLast('.').uppercase(), style = MaterialTheme.typography.titleSmall, color = c.soft)
        if (f.mime.startsWith("video/")) Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(MoreIcons.Play, null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** Opens a finished download: the file itself, or the list when a post had several. */
fun openJob(context: android.content.Context, job: DownloadJob, onSeveral: (DownloadJob) -> Unit) {
    val files = Repo.get(context).files(job)
    val media = files.filter { it.mime.substringBefore('/') in setOf("image", "video", "audio") }.ifEmpty { files }
    if (media.size > 1) onSeveral(job) else media.firstOrNull()?.let { openFile(context, it) }
}
