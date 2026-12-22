package com.lexiaa.music

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Tema aplikasi. 0 = Klasik (tampilan bawaan), 1 = Glass (kaca tipis, minimalis).
 * Semua warna permukaan di aplikasi dibaca lewat token di bawah ini, jadi ganti tema = seluruh layar ikut berubah.
 */
object AppTheme {
    private const val KEY = "app_theme"
    var id by mutableIntStateOf(0); private set
    val glass: Boolean get() = id == 1 || id == 2
    val studio: Boolean get() = id == 2
    fun load(sp: SharedPreferences) { id = sp.getInt(KEY, 0).coerceIn(0, 2) }
    fun choose(sp: SharedPreferences, v: Int) { id = v.coerceIn(0, 2); sp.edit().putInt(KEY, id).apply() }
}

// ---- token warna (dibaca saat komposisi, jadi otomatis recompose waktu tema ganti) ----
val Bg: Color get() = if (AppTheme.studio) Color(0xFF0D0B1A) else if (AppTheme.glass) Color(0xFF080B12) else Color(0xFF0B0E17)
val Tile: Color get() = if (AppTheme.studio) Color(0x12FFFFFF) else if (AppTheme.glass) Color(0x14FFFFFF) else Color(0xFF161B2B)
val DialogBg: Color get() = if (AppTheme.studio) Color(0xF21A1630) else if (AppTheme.glass) Color(0xF2111726) else Color(0xFF161B2B)
val TopTint: Color get() = if (AppTheme.glass) MgTop else Color(0xFF3B3114)
val TopTintAlt: Color get() = if (AppTheme.glass) MgTop else Color(0xFF3B1418)
val CircleBtn: Color get() = if (AppTheme.glass) Color(0xB3202840) else Color(0xFF262B3A)
val FieldBg: Color get() = if (AppTheme.glass) Color(0x1AFFFFFF) else Color(0xFF1A1F2E)
val ActiveBg: Color get() = if (AppTheme.glass) Color(0x26FFFFFF) else Color(0xFF2E3448)
val ChipOff: Color get() = if (AppTheme.glass) Color(0x14FFFFFF) else Color(0xFF1B2133)
val ChipOn: Color get() = if (AppTheme.glass) Color(0x38FFFFFF) else Color(0xFF3A4260)
val TrackOff: Color get() = if (AppTheme.glass) Color(0x33FFFFFF) else Color(0xFF2A3042)
val IconBg: Color get() = if (AppTheme.glass) Color(0x1FFFFFFF) else Color(0xFF1F2538)

/** Kartu: Klasik = kotak solid, Glass = kaca tipis dengan garis tepi halus. */
fun Modifier.surfaceCard(shape: Shape): Modifier =
    if (AppTheme.glass) mgGlass(shape, 0.06f) else clip(shape).background(Tile)

/** Bar melayang (bar bawah, sidebar, mini player). Glass dibuat lebih pekat supaya teks di belakangnya nggak ganggu. */
fun Modifier.barPanel(shape: Shape, solid: Color): Modifier = when {
    !AppTheme.glass -> clip(shape).background(solid)
    Perf.low -> clip(shape).background(Color(0xF0111726)).border(1.dp, Color.White.copy(alpha = 0.10f), shape)
    else -> clip(shape).background(Color(0xE60E1322))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.12f))),
            shape
        )
}
