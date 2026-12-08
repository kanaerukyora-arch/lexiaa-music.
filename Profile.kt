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
        Text(
            "Hapus riwayat putar", color = Color.White, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile)
                .pressable(0.98f) { confirm = true }.padding(16.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text("LEXIAA MUSIC · untuk pemakaian pribadi", color = Color(0xFF9AA0B0), fontSize = 12.sp)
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
