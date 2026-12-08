package com.lexiaa.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** 1) BUTTON ANIMATION: mengecil dikit pas ditekan, mantul pas dilepas */
fun Modifier.pressable(scaleDown: Float = 0.93f, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) scaleDown else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "press"
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

/** 2) SKELETON SHIMMER: kilau jalan pas loading */
private val ShimBase = Color(0xFF1A1F2E)
private val ShimHi = Color(0xFF343B52)

fun Modifier.shimmer(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val p by t.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "p"
    )
    drawBehind {
        val w = size.width
        drawRect(Brush.horizontalGradient(listOf(ShimBase, ShimHi, ShimBase), startX = w * p, endX = w * (p + 0.6f)))
    }
}

@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp)) {
    Box(modifier.clip(shape).background(ShimBase).shimmer())
}

/** 3) CARD ENTRANCE: muncul naik + fade, gantian per index */
@Composable
fun Entrance(index: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 70L)
        a.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 60f }) { content() }
}

@Composable
fun Section(loading: Boolean, index: Int, skeleton: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (loading) skeleton() else Entrance(index, content)
}

@Composable
fun Art(song: Song, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), iconSize: Dp = 24.dp) {
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(song.c1, song.c2))),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(iconSize))
        if (song.artUrl != null) {
            AsyncImage(model = song.artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun PlayCircle(
    size: Dp,
    bg: Color,
    tint: Color,
    icon: ImageVector = Icons.Rounded.PlayArrow,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(size).pressable(0.88f, onClick).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}
