package com.chanuka.fitch.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.fitch.ui.components.GlassBackground
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.glass
import com.chanuka.fitch.ui.theme.LocalReduceMotion
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide

/** Shown while Fitch is locked: nothing about your downloads is visible here. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val breathe = if (reduce) 1f else rememberInfiniteTransition(label = "lock")
        .animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b").value
    Box(Modifier.fillMaxSize()) {
        GlassBackground()
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(96.dp).graphicsLayer { scaleX = breathe; scaleY = breathe }.glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
                Box(Modifier.size(66.dp).background(c.iconTint, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Lucide.FingerprintPattern, null, tint = c.iconInk, modifier = Modifier.size(34.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("Fitch is locked", style = MaterialTheme.typography.headlineLarge, color = c.ink)
            Spacer(Modifier.height(8.dp))
            Text("Unlock to see your downloads and accounts.", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = c.soft, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            PrimaryButton("Unlock", onUnlock, Modifier.widthIn(max = 320.dp).fillMaxWidth(), icon = Lucide.Lock)
        }
    }
}
