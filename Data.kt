package com.lexiaa.music

import androidx.compose.ui.graphics.Color

data class Song(
    val title: String,
    val artist: String,
    val c1: Color = Color(0xFF3A3F55),
    val c2: Color = Color(0xFF14172A),
    val id: String = "",          // videoId YouTube; kosong = lagu dummy
    val artUrl: String? = null,
    val durationSec: Int = 0,
    val video: Boolean = false     // true = video YouTube biasa (menu YouTube), bukan lagu YT Music
)

private fun s(t: String, a: String, c1: Long, c2: Long) = Song(t, a, Color(c1), Color(c2))

object Dummy {
    val current = s("Menemukanmu", "Seventeen", 0xFF8A6A2F, 0xFF2B2111)

    val quick = listOf(
        s("Separuh Nafas", "Dewa 19", 0xFF7A6A3A, 0xFF3A3217),
        s("Luluh", "Sheila", 0xFF8C8C8C, 0xFF3A3A3A),
        s("Sampai Akhir Waktu", "Vierra", 0xFF2D6FB5, 0xFF12284A),
        s("Hingga Akhir Waktu (Piano Version)", "Nineball", 0xFFE08A4A, 0xFF7A3A1A),
        s("Sadrah", "Artis", 0xFF2A8FB8, 0xFF0F3A5A),
        s("Kau Masih Kekasihku", "Naff", 0xFF5AB8C8, 0xFF1A4F6A),
    )

    val resume = listOf(
        s("Untuk Starla", "Virgoun · Child", 0xFF8A5A3A, 0xFF2A1A12),
        s("Maju Terus Pantang Mundur (Deluxe)", "Armada", 0xFFB02A2A, 0xFF3A0F0F),
        s("D'MASIV", "D'MASIV", 0xFF4A4F5A, 0xFF1A1D24),
    )

    val picks = listOf(
        s("Kelingan Mantan", "NDX A.K.A.", 0xFF3A3A3A, 0xFF111111),
        s("Jika Itu Yang Terbaik", "UNGU", 0xFFC8782A, 0xFF4A2A10),
        s("Hal Terindah", "Seventeen", 0xFFB89A4A, 0xFF4A3A12),
    )

    val favs = listOf(
        s("Menemukanmu", "Seventeen", 0xFF8A6A2F, 0xFF2B2111),
        s("Untuk Starla", "Virgoun", 0xFF8A5A3A, 0xFF2A1A12),
        s("Maju Terus", "Armada", 0xFFB02A2A, 0xFF3A0F0F),
        s("Sadrah", "Artis", 0xFF2A8FB8, 0xFF0F3A5A),
    )

    val moods = listOf("Senang", "Bersantai", "Sedih", "Romansa", "Mengisi energi", "Fokus", "Olahraga")
}
