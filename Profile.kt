package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ProfileScreen(store: Store) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Brand(Modifier.padding(top = 8.dp, bottom = 24.dp))
        Text("Profil", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Favorit", store.favs.size, Modifier.weight(1f))
            Stat("Playlist", store.playlists.size, Modifier.weight(1f))
            Stat("Riwayat", store.history.size, Modifier.weight(1f))
        }
        Spacer(Modifier.height(20.dp))
        Text("Kualitas audio", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile).padding(4.dp)) {
            listOf("Otomatis", "Hemat", "Tinggi").forEachIndexed { i, label ->
                val sel = store.audioMode == i
                Text(
                    label, color = if (sel) Color.White else Color(0xFF9AA0B0), fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (sel) Color(0xFF2F6BFF) else Color.Transparent)
                        .pressable(0.97f) { store.chooseAudioMode(i) }.padding(vertical = 10.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when (store.audioMode) {
                1 -> "Selalu irit kuota (sekitar 50–70 kbps), baik di Wi-Fi maupun data seluler."
                2 -> "Selalu kualitas terbaik, tapi lebih boros kuota."
                else -> "Irit kuota saat pakai data seluler, kualitas terbaik saat pakai Wi-Fi."
            } + " Lagu yang sudah diputar disimpan sementara (maks 300 MB) biar gak download ulang.",
            color = Color(0xFF9AA0B0), fontSize = 12.sp
        )
        Spacer(Modifier.height(20.dp))
        Text(
            "Hapus riwayat putar", color = Color.White, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile)
                .pressable(0.98f) { confirm = true }.padding(16.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text("Lexiaa Music · untuk pemakaian pribadi", color = Color(0xFF9AA0B0), fontSize = 12.sp)
    }
    if (confirm) ConfirmDialog("Hapus riwayat?", "Semua riwayat putar akan dihapus.", "Hapus",
        { store.clearHistory(); confirm = false }, { confirm = false })
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Tile).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("$value", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color(0xFF9AA0B0), fontSize = 12.sp)
    }
}
