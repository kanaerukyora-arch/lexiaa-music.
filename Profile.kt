package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun ProfileScreen(store: Store) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var usageOk by remember { mutableStateOf(GameMode.hasUsageAccess(ctx)) }
    var overlayOk by remember { mutableStateOf(GameMode.canOverlay(ctx)) }
    // cek izin tiap detik (biar langsung kebaca pas balik dari Setelan)
    LaunchedEffect(Unit) {
        while (true) { usageOk = GameMode.hasUsageAccess(ctx); overlayOk = GameMode.canOverlay(ctx); delay(1000) }
    }
    // nyalakan/matikan pemantau game sesuai saklar + izin
    LaunchedEffect(store.gameMode, usageOk, overlayOk) { GameMode.sync(ctx) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Brand(Modifier.padding(top = 8.dp, bottom = 24.dp))
        Text("Profil", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Favorit", store.favs.size, Modifier.weight(1f))
            Stat("Playlist", store.playlists.size, Modifier.weight(1f))
            Stat("Riwayat", store.history.size, Modifier.weight(1f))
        }

        // ---- Kualitas audio ----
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

        // ---- Mode Game ----
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Mode Game", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Pop up pilih musik pas game dibuka", color = Color(0xFF9AA0B0), fontSize = 12.sp)
            }
            Switch(checked = store.gameMode, onCheckedChange = { store.chooseGameMode(it) })
        }
        if (store.gameMode) {
            Spacer(Modifier.height(8.dp))
            PermRow("Akses penggunaan (buat deteksi game)", usageOk) {
                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Spacer(Modifier.height(8.dp))
            PermRow("Tampil di atas aplikasi lain (buat pop up)", overlayOk) {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            if (!usageOk || !overlayOk) {
                Spacer(Modifier.height(6.dp))
                Text("Aktifkan kedua izin di atas dulu, baru Mode Game jalan.", color = Color(0xFFFFB454), fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            Text("Game yang dipantau", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            GameMode.games.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = g.name in store.gameSel, onCheckedChange = { store.toggleGame(g.name) })
                }
            }
            Text(
                "Pop up muncul sekali tiap game dibuka. Musik berhenti sendiri kalau game ditutup (di-swipe dari riwayat HP).",
                color = Color(0xFF9AA0B0), fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "Hapus riwayat putar", color = Color.White, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile)
                .pressable(0.98f) { confirm = true }.padding(16.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text("Lexiaa Music · untuk pemakaian pribadi", color = Color(0xFF9AA0B0), fontSize = 12.sp)
        Spacer(Modifier.height(160.dp)) // biar bisa di-scroll di atas mini player & bar bawah
    }
    if (confirm) ConfirmDialog("Hapus riwayat?", "Semua riwayat putar akan dihapus.", "Hapus",
        { store.clearHistory(); confirm = false }, { confirm = false })
}

@Composable
private fun PermRow(label: String, ok: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tile).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (ok) Text("Aktif ✓", color = Color(0xFF3DD68C), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        else Text(
            "Izinkan", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(Color(0xFF2F6BFF))
                .pressable { onOpen() }.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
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
