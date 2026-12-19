package com.chanuka.fitch.ui.sheet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.theme.LocalReduceMotion
import com.chanuka.fitch.ui.theme.LocalTallyColors

/** Tally's glass sheet: rises from the bottom over a soft dark wash. Tapping the wash closes it. */
@Composable
fun PopupSurface(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(c.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        val maxH = maxHeight * 0.94f
        AnimatedVisibility(
            shown,
            enter = if (reduce) fadeIn(tween(0)) else slideInVertically(tween(320)) { it } + fadeIn(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxH)
                    .shadow(24.dp, Fitch.SheetShape, ambientColor = c.shadow, spotColor = c.shadow)
                    .clip(Fitch.SheetShape)
                    .background(Brush.linearGradient(listOf(c.sheetTop, c.sheetBottom)))
                    .border(1.dp, c.cardEdge, Fitch.SheetShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding().imePadding()
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
        }
    }
}
