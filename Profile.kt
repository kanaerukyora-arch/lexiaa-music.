package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Muted = Color(0xFF9AA0B0)
private val Blue = Color(0xFF2F6BFF)
private val CardShape = RoundedCornerShape(14.dp)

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

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg)
        )
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Brand(Modifier.padding(top = 8.dp, bottom = 22.dp))
            Text("Profil", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Favorit", store.favs.size, Modifier.weight(1f))
                Stat("Playlist", store.playlists.size, Modifier.weight(1f))
                Stat("Riwayat", store.history.size, Modifier.weight(1f))
            }

            // ---- Kualitas audio ----
            Title("Kualitas audio")
            Row(Modifier.fillMaxWidth().clip(CardShape).background(Tile).padding(4.dp)) {
                listOf("Hemat", "Standar", "Tinggi").forEachIndexed { i, label ->
                    val sel = store.audioMode == i
                    val bg by animateColorAsState(if (sel) Color(0xFF3A4260) else Color.Transparent, tween(180), label = "seg")
                    Text(
                        label, color = if (sel) Color.White else Muted, fontSize = 14.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).pressable(0.97f) { store.chooseAudioMode(i) }
                            .clip(RoundedCornerShape(11.dp)).background(bg).padding(vertical = 10.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when (store.audioMode) {
                    0 -> "Paling irit kuota (sekitar 48 kbps) dan cover lagu ikut dikecilin. Suara agak tipis, tapi kuota aman."
                    2 -> "Kualitas paling jernih, tapi kuotanya lebih boros."
                    else -> "Pas di tengah (sekitar 128 kbps): enak didenger, kuota nggak boros. Ini bawaannya, di Wi-Fi atau data sama aja."
                } + " Lagu yang udah pernah diputar disimpen sementara (maks 300 MB) biar nggak download ulang.",
                color = Muted, fontSize = 12.sp, lineHeight = 17.sp
            )

            // ---- Mode Game ----
            Title("Mode Game")
            Row(
                Modifier.fillMaxWidth().clip(CardShape).background(Tile).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Musik otomatis pas main", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Pop up pilih musik muncul pas game kebuka", color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.width(12.dp))
                LexSwitch(store.gameMode) { store.chooseGameMode(it) }
            }
            AnimatedVisibility(
                visible = store.gameMode,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
                        PermRow("Akses pemakaian", "buat deteksi game lu kebuka", usageOk) {
                            ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                        PermRow("Tampil di atas app lain", "buat munculin pop up", overlayOk) {
                            ctx.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    if (!usageOk || !overlayOk) {
                        Spacer(Modifier.height(8.dp))
                        Text("Nyalain dua izin di atas dulu, baru Mode Game bisa jalan.", color = Color(0xFFFFB454), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Game yang dipantau", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
                        GameMode.games.forEachIndexed { i, g ->
                            val on = g.name in store.gameSel
                            Row(
                                Modifier.fillMaxWidth().pressable(0.99f) { store.toggleGame(g.name) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(g.name, color = if (on) Color.White else Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                LexCheck(on)
                            }
                            if (i < GameMode.games.lastIndex) {
                                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Pop up muncul tiap lu buka game. Musik berhenti sendiri kalau game ditutup (di-swipe dari recent apps).",
                        color = Muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth().pressable(0.98f) { confirm = true }
                    .clip(CardShape).background(Tile).padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = Muted, modifier = Modifier.size(22.dp))
                Text("Hapus riwayat muter", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Lexiaa Music · buat dipake pribadi", color = Muted, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(160.dp)) // biar bisa di-scroll di atas mini player & bar bawah
        }
    }
    if (confirm) ConfirmDialog("Hapus riwayat?", "Semua riwayat muter lu bakal ilang.", "Hapus",
        { store.clearHistory(); confirm = false }, { confirm = false })
}

@Composable
private fun Title(text: String) {
    Spacer(Modifier.height(26.dp))
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun PermRow(label: String, sub: String, ok: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 14.sp)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        if (ok) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CheckBadge()
                Text("Aktif", color = Color(0xFF3DD68C), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
            }
        } else {
            Text(
                "Izinin", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable { onOpen() }.clip(CircleShape).background(Blue)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier) {
    Column(
        modifier.clip(CardShape).background(Tile).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("$value", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}
