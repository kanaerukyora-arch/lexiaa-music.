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
import androidx.compose.foundation.border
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

/**
 * Bar navigasi bawah: pil kaca (glass ala referensi). Tab aktif ditandai pil kaca ungu yang meluncur,
 * ikon dan teks rata tengah, tanpa garis/gundukan. Konten di belakang bar tetap kelihatan (sengaja).
 */
@Composable
fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val n = NavItems.size
    val pos by animateFloatAsState(
        selected.toFloat(),
        if (Perf.low) tween(140) else spring(dampingRatio = 0.75f, stiffness = 380f),
        label = "navPos"
    )
    BackdropGlass(CircleShape, Modifier.fillMaxWidth().height(66.dp), solid = Color(0xE60E1322)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pad = 6.dp
            val itemW = (maxWidth - pad * 2) / n
            // pil kaca tab aktif (putih bening, netral)
            Box(
                Modifier.padding(vertical = 6.dp).offset(x = pad + itemW * pos).width(itemW).fillMaxHeight()
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.10f))))
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.12f))), CircleShape)
            )
            Row(Modifier.fillMaxSize().padding(horizontal = pad)) {
                NavItems.forEachIndexed { i, nv ->
                    BarItem(if (i == selected) nv.solid else nv.outline, tx(nv.label), i == selected, Modifier.weight(1f)) { onSelect(i) }
                }
            }
        }
    }
}

@Composable
private fun BarItem(icon: ImageVector, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint by animateColorAsState(if (active) Color.White else Color.White.copy(alpha = 0.62f), tween(200), label = "navTint")
    Column(
        modifier.fillMaxHeight().pressable(0.92f) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp), fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}
