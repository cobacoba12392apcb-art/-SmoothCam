package com.jeffsukamakan.tweakdeck.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Splash saat awal buka: mata merah terbuka, cincin berputar, lalu fade ke app.
@Composable
fun IntroSplash(onFinished: () -> Unit) {
    val open = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { spin.animateTo(360f, tween(1800, easing = LinearEasing)) }
        open.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        delay(900)
        fade.animateTo(0f, tween(500))
        onFinished()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .graphicsLayer { alpha = fade.value },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.size(240.dp)) {
                val c = center
                val r = size.minDimension / 2f
                val lid = r * open.value
                drawOval(
                    brush = Brush.radialGradient(listOf(Color(0xFFFF1744), Color(0xFF7A0000)), center = c, radius = r),
                    topLeft = Offset(c.x - r, c.y - lid),
                    size = Size(2 * r, 2 * lid)
                )
                rotate(spin.value, pivot = c) {
                    for (i in 0..2) {
                        drawCircle(Color.Black, radius = r * (0.35f + i * 0.2f), center = c, style = Stroke(width = 4f))
                    }
                    drawCircle(Color.Black, radius = r * 0.12f, center = c)
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "TWEAKDECK V3",
                color = Color(0xFFFF1744).copy(alpha = open.value),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// Kartu masuk satu per satu: geser ke atas sambil muncul.
fun Modifier.staggerIn(index: Int): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 90L)
        progress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }
    this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 40f
    }
}
