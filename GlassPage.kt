package com.lexiaa.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Gaya bersama halaman Cari Stiker & Unduh Media: font Poppins, latar bercahaya, animasi naik pelan.

val LxFont = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_bold, FontWeight.Bold)
)

val LxCoral = Color(0xFFFF7868)

/** Dua cahaya lembut di latar supaya efek kacanya kelihatan. */
fun Modifier.lxGlow(): Modifier = drawBehind {
    fun glow(color: Color, center: Offset, radius: Float) =
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
    glow(Color(0x66304A9C), Offset(size.width * 0.1f, size.height * 0.08f), size.width * 0.9f)
    glow(LxCoral.copy(alpha = 0.16f), Offset(size.width, size.height * 0.42f), size.width * 0.8f)
}

/** Muncul pelan dari bawah, sekali tiap halaman dibuka (nggak diulang waktu di-scroll). */
fun Modifier.rise(key: String, order: Int, played: MutableSet<String>): Modifier = composed {
    val skip = remember { Perf.low || key in played } // mode performa Rendah: langsung tampil
    val a = remember { Animatable(if (skip) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!skip) {
            played.add(key)
            delay(order * 90L)
            a.animateTo(1f, tween(620, easing = LinearOutSlowInEasing))
        }
    }
    graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 36.dp.toPx() }
}

@Composable
fun LxTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onBack() }
        Text(title, color = Color.White, fontFamily = LxFont, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
    }
}

/** Judul besar dua baris; baris kedua di atas balok kaca warna karang. */
@Composable
fun LxHero(first: String, second: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(first, color = Color.White, fontFamily = LxFont, fontSize = 27.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.padding(top = 4.dp).mgGlass(androidx.compose.foundation.shape.RoundedCornerShape(12.dp), 0.06f)
            .drawBehind { drawRect(LxCoral.copy(alpha = 0.72f)) }.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text(second, color = Color.White, fontFamily = LxFont, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
        }
    }
}
