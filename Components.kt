package com.lexiaa.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** 1) BUTTON ANIMATION: mengecil dikit pas ditekan, mantul pas dilepas */
fun Modifier.pressable(scaleDown: Float = 0.93f, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val spec: AnimationSpec<Float> = when (Perf.mode) {
        0 -> tween(80)                                                       // hemat: tanpa mantul
        2 -> spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow) // tinggi: mantul lebih lembut
        else -> spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)
    }
    val scale by animateFloatAsState(
        targetValue = if (pressed) scaleDown else 1f,
        animationSpec = spec,
        label = "press"
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = if (AppTheme.studio) StudioIndication else null, onClick = onClick)
}

/** 2) SKELETON SHIMMER: kilau jalan pas loading */
private val ShimBase = Color(0xFF1A1F2E)
private val ShimHi = Color(0xFF343B52)

fun Modifier.shimmer(): Modifier = composed {
    if (Perf.low) return@composed drawBehind { drawRect(ShimBase) } // hemat: tanpa kilau jalan terus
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
    val a = remember { Animatable(if (Perf.low) 1f else 0f) } // hemat: langsung tampil, tanpa animasi
    LaunchedEffect(Unit) {
        if (Perf.low) return@LaunchedEffect
        delay(index * (if (Perf.high) 85L else 70L))
        a.animateTo(1f, tween(if (Perf.high) 540 else 450, easing = FastOutSlowInEasing))
    }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 60f }) { content() }
}

/** Arah muncul: Top = naik pelan dari bawah (gaya Beranda, kelihatan "mengalir" dari atas ke bawah karena gantian), Side = geser dari kanan */
enum class EnterFrom { Top, Side }

/**
 * Animasi masuk halus buat bagian halaman mana pun (fade + geser pendek), gantian per index.
 * Versi modifier dari Entrance: nggak mengubah ukuran / susunan, jadi aman ditempel di mana saja.
 */
fun Modifier.enter(index: Int = 0, from: EnterFrom = EnterFrom.Top): Modifier = composed {
    val a = remember { Animatable(if (Perf.low) 1f else 0f) } // hemat: langsung tampil
    LaunchedEffect(Unit) {
        if (Perf.low) return@LaunchedEffect
        delay(index * (if (Perf.high) 85L else 70L))
        a.animateTo(1f, tween(if (Perf.high) 540 else 450, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = a.value
        if (from == EnterFrom.Top) translationY = (1f - a.value) * 60f else translationX = (1f - a.value) * 80f
    }
}

@Composable
fun Section(loading: Boolean, index: Int, skeleton: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (loading) skeleton() else Entrance(index, content)
}

@Composable
fun Art(song: Song, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), iconSize: Dp = 24.dp) {
    // performa aplikasi Rendah: cover diminta versi kecil biar ringan
    val saver = Perf.low
    val art = song.artUrl?.let { if (saver) it.replace("=w544-h544", "=w240-h240") else it }
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(song.c1, song.c2))),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(iconSize))
        if (art != null) {
            AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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

/** Saklar minimalis: trek abu gelap -> biru, bulatan putih geser halus */
@Composable
fun LexSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (checked) Color(0xFF2F6BFF) else TrackOff, tween(180), label = "track")
    val x by animateDpAsState(if (checked) 21.dp else 3.dp, tween(180), label = "thumb")
    Box(
        Modifier.width(44.dp).height(26.dp).pressable(0.95f) { onChange(!checked) }
            .clip(CircleShape).background(track)
    ) {
        Box(Modifier.offset(x = x, y = 3.dp).size(20.dp).clip(CircleShape).background(Color.White))
    }
}

/** Ceklis status "aktif": lingkaran hijau tipis + tanda centang digambar sendiri (bukan teks ✓) */
@Composable
fun CheckBadge(badge: Dp = 22.dp, color: Color = Color(0xFF3DD68C)) {
    Canvas(Modifier.size(badge)) {
        val w = size.width
        val h = size.height
        drawCircle(color.copy(alpha = 0.16f))
        val p = Path().apply {
            moveTo(w * 0.28f, h * 0.52f); lineTo(w * 0.44f, h * 0.67f); lineTo(w * 0.73f, h * 0.35f)
        }
        drawPath(p, color, style = Stroke(width = w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Kotak pilihan bulat minimalis (buat daftar game) */
@Composable
fun LexCheck(checked: Boolean) {
    val blue = Color(0xFF2F6BFF)
    val bg by animateColorAsState(if (checked) blue else Color.Transparent, tween(150), label = "cb")
    Box(
        Modifier.size(22.dp).clip(CircleShape).background(bg)
            .border(1.5.dp, if (checked) blue else Color(0xFF3A4260), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) Canvas(Modifier.size(12.dp)) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.12f, h * 0.52f); lineTo(w * 0.40f, h * 0.80f); lineTo(w * 0.90f, h * 0.22f)
            }
            drawPath(p, Color.White, style = Stroke(width = w * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Logo "G" Google asli (4 warna resmi), digambar dari path vektor 48x48 */
private val GoogleParts: List<Pair<Color, String>> = listOf(
    Color(0xFFEA4335) to "M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z",
    Color(0xFF4285F4) to "M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z",
    Color(0xFFFBBC05) to "M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z",
    Color(0xFF34A853) to "M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
)

@Composable
fun GoogleG(size: Dp = 20.dp, modifier: Modifier = Modifier) {
    val paths = remember { GoogleParts.map { (c, d) -> c to PathParser().parsePathString(d).toPath() } }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 48f, pivot = Offset.Zero) {
            paths.forEach { (c, p) -> drawPath(p, c) }
        }
    }
}
