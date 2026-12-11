package com.lexiaa.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Header brand: simbol logo Lexiaa (tanpa tulisan di gambarnya) + teks "Lexiaa Music" */
@Composable
fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.lexiaa_symbol), null,
            Modifier.height(40.dp).aspectRatio(810f / 646f)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            "Lexiaa Music", color = Color.White, fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp
        )
    }
}

/** Ikon navigasi: garis tipis (outline) kalau tidak dipilih, solid kalau dipilih. Dipakai bar bawah & sidebar. */
class NavIcon(val outline: ImageVector, val solid: ImageVector, val label: String)

val NavItems = listOf(
    NavIcon(Icons.Outlined.Home, Icons.Filled.Home, "Beranda"),
    NavIcon(Icons.Outlined.Search, Icons.Filled.Search, "Cari"),
    NavIcon(Icons.Outlined.MusicNote, Icons.Filled.MusicNote, "Koleksi"),
    NavIcon(Icons.Outlined.PersonOutline, Icons.Filled.Person, "Profil"),
    NavIcon(Icons.Outlined.Info, Icons.Filled.Info, "Tentang")
)

private val Mint = Color(0xFF45E0C4)

/**
 * Bar navigasi bawah (gaya "Glassy Navigation Tabs"): pil liquid glass, garis tosca menyala di sisi bawah
 * yang melengkung naik membentuk gundukan di atas tab aktif. Gundukan meluncur ke tab yang dipilih
 * (agak membal & melar saat bergerak), ikon tab aktif terangkat ke dalam gundukan, titik tosca muncul di bawahnya.
 */
@Composable
fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val n = NavItems.size
    val pos by animateFloatAsState(
        selected.toFloat(),
        if (Perf.low) tween(140) else spring(dampingRatio = 0.68f, stiffness = 330f),
        label = "navPos"
    )
    Box(
        Modifier.fillMaxWidth().height(74.dp)
            .liquidGlass(RoundedCornerShape(37.dp), strength = 0.9f, base = Color(0x990F1422))
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val itemW = w / n
            val cx = (pos + 0.5f) * itemW
            val travel = (kotlin.math.abs(pos - selected) / 1.5f).coerceIn(0f, 1f)
            val hw = itemW * 0.78f * (1f + 0.22f * travel)      // melar saat bergerak
            val y0 = h - 2.5.dp.toPx()
            val yTop = 7.dp.toPx() + 6.dp.toPx() * travel        // sedikit turun saat meluncur
            val rr = h / 2f
            val left = minOf(rr, cx - hw)
            val right = maxOf(w - rr, cx + hw)
            val line = Path().apply {
                moveTo(left, y0)
                lineTo(cx - hw, y0)
                cubicTo(cx - hw * 0.58f, y0, cx - hw * 0.52f, yTop, cx, yTop)
                cubicTo(cx + hw * 0.52f, yTop, cx + hw * 0.58f, y0, cx + hw, y0)
                lineTo(right, y0)
            }
            // isi gundukan: kaca sedikit lebih terang
            val fill = Path().apply {
                moveTo(left, y0)
                lineTo(cx - hw, y0)
                cubicTo(cx - hw * 0.58f, y0, cx - hw * 0.52f, yTop, cx, yTop)
                cubicTo(cx + hw * 0.52f, yTop, cx + hw * 0.58f, y0, cx + hw, y0)
                lineTo(right, y0)
                lineTo(right, y0 + 2.dp.toPx()); lineTo(left, y0 + 2.dp.toPx()); close()
            }
            clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, androidx.compose.ui.geometry.CornerRadius(rr, rr))) }) {
                drawPath(fill, Brush.verticalGradient(listOf(Mint.copy(alpha = 0.00f), Mint.copy(alpha = 0.16f)), startY = yTop, endY = y0))
                // lengkung kanan-kiri mengikuti ujung pil, memudar ke atas
                val capL = Path().apply { moveTo(left, y0); arcTo(androidx.compose.ui.geometry.Rect(0f, h - 2 * rr + 2.5.dp.toPx(), 2 * rr, h + 2.5.dp.toPx()), 90f, 90f, false) }
                val capR = Path().apply { moveTo(right, y0); arcTo(androidx.compose.ui.geometry.Rect(w - 2 * rr, h - 2 * rr + 2.5.dp.toPx(), w, h + 2.5.dp.toPx()), 90f, -90f, false) }
                val capBrush = Brush.verticalGradient(listOf(Color.Transparent, Mint.copy(alpha = 0.55f)), startY = h * 0.35f, endY = h)
                drawPath(capL, capBrush, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(capR, capBrush, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                // cahaya menyala (3 lapis) + garis tajam
                drawPath(line, Mint.copy(alpha = 0.10f), style = Stroke(10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(line, Mint.copy(alpha = 0.22f), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(line, Mint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Row(Modifier.fillMaxSize()) {
            NavItems.forEachIndexed { i, nv ->
                BarItem(if (i == selected) nv.solid else nv.outline, tx(nv.label), i == selected, Modifier.weight(1f)) { onSelect(i) }
            }
        }
    }
}

@Composable
private fun BarItem(icon: ImageVector, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val spec: androidx.compose.animation.core.AnimationSpec<Float> =
        if (Perf.low) tween(120) else spring(dampingRatio = 0.62f, stiffness = 420f)
    val lift by animateFloatAsState(if (active) -9f else 0f, spec, label = "navLift")
    val dot by animateFloatAsState(if (active) 1f else 0f, tween(220), label = "navDot")
    val tint by animateColorAsState(if (active) Color.White else Color.White.copy(alpha = 0.58f), tween(200), label = "navTint")
    Column(
        modifier.fillMaxHeight().pressable(0.9f) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(24.dp).offset(y = lift.dp).graphicsLayer { val sc = 1f + 0.12f * (lift / -9f); scaleX = sc; scaleY = sc }) {
            Icon(icon, null, tint = tint, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.height(7.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(3.5.dp).graphicsLayer { alpha = dot; scaleX = dot; scaleY = dot }.clip(CircleShape).background(Mint))
        }
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}
