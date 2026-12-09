package com.lexiaa.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Animasi buka aplikasi (gaya sama kayak referensi): busur loading muter -> simbol Lexiaa kebuka
 * dari kiri ke kanan -> tulisan LEXIAA MUSIC muncul naik halus -> tahan sebentar -> pudar ke beranda.
 */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val spin = remember { Animatable(0f) }
    val arcAlpha = remember { Animatable(1f) }
    val reveal = remember { Animatable(0f) }
    val textA = remember { Animatable(0f) }
    val out = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        launch { spin.animateTo(540f, tween(850, easing = LinearEasing)) }
        delay(520)
        launch { arcAlpha.animateTo(0f, tween(220)) }
        reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
        textA.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
        delay(850)
        out.animateTo(0f, tween(380))
        onDone()
    }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = out.value }
            .background(Bg)
            .pointerInput(Unit) { }, // tahan sentuhan selama animasi
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(132.dp).width(154.dp), contentAlignment = Alignment.Center) {
                // busur loading
                Canvas(
                    Modifier.size(60.dp).graphicsLayer { rotationZ = spin.value; alpha = arcAlpha.value }
                ) {
                    val sw = 4.dp.toPx()
                    drawArc(
                        Color.White, startAngle = -140f, sweepAngle = 100f, useCenter = false,
                        topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw),
                        style = Stroke(width = sw, cap = StrokeCap.Round)
                    )
                }
                // simbol Lexiaa: kebuka kiri -> kanan
                Image(
                    painterResource(R.drawable.lexiaa_symbol), null,
                    Modifier.width(150.dp).aspectRatio(810f / 646f)
                        .graphicsLayer {
                            alpha = (reveal.value * 3f).coerceAtMost(1f)
                            val sc = 0.9f + 0.1f * reveal.value
                            scaleX = sc; scaleY = sc
                        }
                        .drawWithContent {
                            clipRect(right = size.width * reveal.value) { this@drawWithContent.drawContent() }
                        }
                )
            }
            Spacer(Modifier.height(10.dp))
            Image(
                painterResource(R.drawable.lexiaa_wordmark), null,
                Modifier.width(150.dp).aspectRatio(902f / 297f)
                    .graphicsLayer { alpha = textA.value; translationY = (1f - textA.value) * 18.dp.toPx() }
            )
        }
    }
}
