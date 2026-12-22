package com.chanuka.fitch.ui.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.chanuka.fitch.engine.YtDlpJson
import com.chanuka.fitch.ui.components.CircleButton
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FormatPill
import com.chanuka.fitch.ui.components.LinkText
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.pressable
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import com.chanuka.fitch.ui.theme.MoreIcons

/** Several links at once, or the videos of a playlist: tick what you want, one choice of quality for all. */
@Composable
internal fun Several(model: SheetModel, p: Phase.Several, onClose: () -> Unit) {
    val c = LocalTallyColors.current
    val picked = model.picked
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${picked.size} of ${p.rows.size} selected", style = MaterialTheme.typography.bodySmall, color = c.soft)
        }
        LinkText(if (picked.size == p.rows.size) "Clear" else "Select all", { model.picked = if (picked.size == p.rows.size) emptySet() else p.rows.indices.toSet() })
        CircleButton(Lucide.X, "Close", onClose, size = 36.dp, tint = c.soft)
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(Fitch.ListShape).background(c.field).border(1.dp, c.cardEdge, Fitch.ListShape).padding(horizontal = 12.dp)) {
        itemsIndexed(p.rows) { i, r ->
            val on = i in picked
            Row(
                Modifier.fillMaxWidth().pressable { model.picked = if (on) picked - i else picked + i }.padding(vertical = 8.dp)
                    .semantics { contentDescription = r.title + if (on) ", selected" else "" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    Modifier.size(22.dp).background(if (on) c.ember else Color.Transparent, CircleShape).border(1.5.dp, if (on) c.ember else c.soft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) Icon(Lucide.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
                Box(Modifier.size(64.dp, 38.dp).clip(Fitch.TileShape).background(c.iconTint), contentAlignment = Alignment.Center) {
                    if (r.thumbnail != null) AsyncImage(r.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Icon(MoreIcons.Link, null, tint = c.iconInk, modifier = Modifier.size(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = MaterialTheme.typography.bodyMedium, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val line = listOfNotNull(r.link.site.label.takeIf { !p.playlist }, r.durationSec?.let { YtDlpJson.formatDuration(it) }, "saved before".takeIf { r.savedBefore })
                    if (line.isNotEmpty()) Text(line.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.soft)
                }
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1080, 720, 480).forEach { h -> FormatPill("${h}p", model.batch.mode == "VIDEO" && model.batch.height == h) { model.batch = model.batch.copy(mode = "VIDEO", height = h) } }
        FormatPill("Audio only", model.batch.mode == "AUDIO") { model.batch = model.batch.copy(mode = "AUDIO") }
    }
    Text("Photos are saved in full size. A smaller quality is used where a video doesn't have this one.", style = MaterialTheme.typography.bodySmall, color = c.soft)
    PrimaryButton(if (picked.isEmpty()) "Select something to download" else "Download ${picked.size}", { model.downloadSeveral(p); onClose() }, Modifier.fillMaxWidth(), enabled = picked.isNotEmpty(), icon = Lucide.Download)
}
