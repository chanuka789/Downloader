package com.chanuka.fitch.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.fitch.ui.theme.LocalReduceMotion
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide

// Components from Tally's design system, kept the same so both apps look alike.

object Fitch {
    val CardShape = RoundedCornerShape(27.dp)
    val ListShape = RoundedCornerShape(22.dp)
    val ChipShape = RoundedCornerShape(50)
    val IconShape = RoundedCornerShape(15.dp)
    val TileShape = RoundedCornerShape(13.dp)
    val FieldShape = RoundedCornerShape(17.dp)
    val SheetShape = RoundedCornerShape(topStart = 33.dp, topEnd = 33.dp)
    val ScreenPadding = 17.dp
    val BottomSpace = 128.dp
}

private val ButtonShape = RoundedCornerShape(30.dp)

/** Press feedback from the design: shrink to 96% while held, back in 180 ms. */
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val view = androidx.compose.ui.platform.LocalView.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed && enabled) 0.96f else 1f, tween(180), label = "press")
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role) {
            Haptics.play(view, Haptics.Kind.Tap)
            onClick()
        }
}

@Composable
fun FitchCard(modifier: Modifier = Modifier, padding: Dp = 17.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().let { if (onClick != null) it.pressable(onClick = onClick) else it }.glass(Fitch.CardShape).padding(padding),
        content = content,
    )
}

@Composable
fun ListCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().glass(Fitch.ListShape).padding(horizontal = 15.dp, vertical = 3.dp), content = content)
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, actions: (@Composable RowScope.() -> Unit)? = null) {
    val c = LocalTallyColors.current
    Row(modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge, color = c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
        }
        if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val c = LocalTallyColors.current
    Row(modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), color = c.ink, modifier = Modifier.weight(1f))
        if (action != null) LinkText(action, onAction)
    }
}

@Composable
fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = LocalTallyColors.current
    Row(
        modifier.heightIn(min = 40.dp).clip(Fitch.ChipShape).pressable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = c.accent, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = c.accent)
    }
}

@Composable
fun CircleButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, tint: Color? = null) {
    val c = LocalTallyColors.current
    Box(
        modifier.size(size).glass(CircleShape, strong = true, elevation = 8.dp).clip(CircleShape).pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = tint ?: c.ink, modifier = Modifier.size(size * 0.45f)) }
}

@Composable
fun IconTile(icon: ImageVector, size: Dp = 40.dp) {
    val c = LocalTallyColors.current
    Box(Modifier.size(size).background(c.iconTint, Fitch.IconShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = c.iconInk, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
        color = c.accent,
        maxLines = 1,
        modifier = modifier.background(c.iconTint, Fitch.ChipShape).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
fun Badge(text: String, ink: Color, bg: Color, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(modifier.background(bg, Fitch.ChipShape).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = ink, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), color = ink)
    }
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = 1.dp, color = LocalTallyColors.current.hairline)

@Composable
fun InfoRow(label: String, value: String) {
    val c = LocalTallyColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.soft)
        Spacer(Modifier.width(16.dp))
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), color = c.ink, textAlign = TextAlign.End,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalTallyColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 62.dp).let { if (onClick != null) it.pressable(onClick = onClick) else it }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(13.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
        if (chevron) { Spacer(Modifier.width(8.dp)); Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(20.dp)) }
    }
}

/** The design's switch: 45 x 27, ember when on. */
@Composable
fun FitchToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val view = androidx.compose.ui.platform.LocalView.current
    val reduce = LocalReduceMotion.current
    val pos by animateFloatAsState(if (checked) 1f else 0f, tween(if (reduce) 0 else 200, easing = FastOutSlowInEasing), label = "toggle")
    Box(
        modifier.size(45.dp, 27.dp).clip(Fitch.ChipShape)
            .background(if (checked) Brush.linearGradient(listOf(c.emberLight, c.ember)) else Brush.linearGradient(listOf(c.toggleOff, c.toggleOff)))
            .clickable(role = Role.Switch) { Haptics.play(view, Haptics.Kind.Toggle); onChange(!checked) }
            .padding(3.dp),
    ) {
        Box(Modifier.graphicsLayer { translationX = pos * 18.dp.toPx() }.size(21.dp).background(Color.White, CircleShape).border(0.5.dp, Color.Black.copy(alpha = 0.06f), CircleShape))
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = LocalTallyColors.current
    Row(
        modifier.heightIn(min = 52.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .shadow(if (c.isDark) 0.dp else 10.dp, ButtonShape, ambientColor = c.ember.copy(alpha = 0.35f), spotColor = c.ember.copy(alpha = 0.35f))
            .clip(ButtonShape)
            .background(Brush.linearGradient(listOf(c.emberLight, c.ember), start = Offset.Zero, end = Offset(400f, 900f)))
            .border(1.dp, Color.White.copy(alpha = 0.45f), ButtonShape)
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = Color.White, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, danger: Boolean = false, soft: Boolean = false, enabled: Boolean = true) {
    val c = LocalTallyColors.current
    Box(
        modifier.heightIn(min = 46.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .let {
                when {
                    danger -> it.clip(ButtonShape).background(c.dangerBg)
                    soft -> it.clip(ButtonShape).background(c.iconTint)
                    else -> it.clip(ButtonShape).border(1.dp, c.hairline, ButtonShape)
                }
            }
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
            color = when { danger -> c.dangerInk; soft -> c.accent; else -> c.soft }, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** Sunken track with a white thumb that slides, from Tally. Disabled options are greyed. */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector>? = null,
    enabled: List<Boolean>? = null,
) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val shape = RoundedCornerShape(16.dp)
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).clip(shape).background(c.segTrack).padding(4.dp)) {
        val w = maxWidth / options.size
        val x by animateDpAsState(w * selected, tween(if (reduce) 0 else 260, easing = FastOutSlowInEasing), label = "thumb")
        Box(
            Modifier.offset(x = x).width(w).fillMaxHeight()
                .shadow(if (c.isDark) 0.dp else 4.dp, RoundedCornerShape(12.dp), ambientColor = Color(0x296A4833), spotColor = Color(0x296A4833))
                .background(c.segOn, RoundedCornerShape(12.dp)),
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                val on = enabled?.getOrNull(i) ?: true
                Row(
                    Modifier.width(w).fillMaxHeight().clip(RoundedCornerShape(12.dp)).graphicsLayer { alpha = if (on) 1f else 0.45f }
                        .pressable(enabled = on, role = Role.Tab) { onSelect(i) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tint = if (i == selected) c.accent else c.soft
                    icons?.getOrNull(i)?.let { Icon(it, null, tint = tint, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
                    Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp), color = tint, maxLines = 1)
                }
            }
        }
    }
}

/** A choice chip: big text with a small line under it (quality chips with the file size). */
@Composable
fun OptionChip(label: String, sub: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.height(if (sub != null) 58.dp else 42.dp)
            .let {
                if (selected) it.shadow(if (c.isDark) 0.dp else 6.dp, shape, ambientColor = c.ember.copy(alpha = 0.3f), spotColor = c.ember.copy(alpha = 0.3f))
                    .clip(shape).background(Brush.verticalGradient(listOf(c.emberLight, c.ember)))
                else it.clip(shape).background(c.field).border(1.dp, c.cardEdge, shape)
            }
            .pressable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = if (selected) Color.White else c.ink, maxLines = 1)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = if (selected) Color.White.copy(alpha = 0.9f) else c.soft, maxLines = 1)
    }
}

/** Outlined pill for formats like MP4 / WEBM. */
@Composable
fun FormatPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    Box(
        Modifier.height(40.dp).clip(Fitch.ChipShape)
            .let { if (selected) it.background(c.iconTint).border(1.5.dp, c.ember, Fitch.ChipShape) else it.border(1.dp, c.hairline, Fitch.ChipShape) }
            .pressable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) c.accent else c.soft) }
}

/** Progress bar in the ember gradient. */
@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val c = LocalTallyColors.current
    Box(modifier.fillMaxWidth().height(height).clip(Fitch.ChipShape).background(c.track)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().clip(Fitch.ChipShape).background(Brush.horizontalGradient(listOf(c.emberLight, c.ember))))
    }
}
