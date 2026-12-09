package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Muted = Color(0xFF9AA0B0)
private val Blue = Color(0xFF2F6BFF)
private val CardShape = RoundedCornerShape(14.dp)

private const val P_ROOT = 0
private const val P_HISTORY = 1
private const val P_GAME = 2
private const val P_SETTINGS = 3
private const val P_ABOUT = 4

/** Halaman yang lagi dibuka di tab Profil. Dipegang App supaya tombol back HP bisa mundur satu langkah. */
class ProfNav {
    var page by mutableIntStateOf(P_ROOT)
    val canBack: Boolean get() = page != P_ROOT
    fun back() { page = P_ROOT }
}

@Composable
fun ProfileScreen(store: Store, ctrl: PlayerController, nav: ProfNav, onMic: () -> Unit) {
    AnimatedContent(
        targetState = nav.page,
        transitionSpec = {
            if (Perf.low) fadeIn(tween(90)) togetherWith fadeOut(tween(60))
            else {
                val d = if (Perf.high) 320 else 260
                if (targetState != P_ROOT)
                    (slideInHorizontally(tween(d)) { it / 5 } + fadeIn(tween(d))) togetherWith fadeOut(tween(140))
                else
                    fadeIn(tween(d)) togetherWith (slideOutHorizontally(tween(d)) { it / 5 } + fadeOut(tween(160)))
            }
        },
        label = "profil"
    ) { p ->
        when (p) {
            P_HISTORY -> HistoryPage(store, ctrl, nav)
            P_GAME -> GameModePage(store, nav)
            P_SETTINGS -> SettingsPage(store, nav)
            P_ABOUT -> AboutScreen(onBack = { nav.back() })
            else -> ProfileRoot(store, nav, onMic)
        }
    }
}

// ------------------------------------------------------------------ halaman utama Profil

@Composable
private fun ProfileRoot(store: Store, nav: ProfNav, onMic: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg))
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Brand(Modifier.padding(top = 8.dp, bottom = 22.dp))
            Text(tx("Profil"), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))

            Entrance(0) {
                MenuGroup(
                    MenuItem(Icons.Rounded.History, "Riwayat", null, Color(0xFF6C9BFF)) { nav.page = P_HISTORY },
                    MenuItem(Icons.Rounded.Mic, "Kenali musik", "Cari lewat suara atau potongan lirik", Color(0xFFFF5C7A)) { onMic() }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(1) {
                MenuGroup(
                    MenuItem(Icons.Rounded.SportsEsports, "Mode Game", if (store.gameMode) "Aktif" else "Mati", Color(0xFF3DD68C)) { nav.page = P_GAME }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(2) {
                MenuGroup(
                    MenuItem(Icons.Rounded.Settings, "Pengaturan", "Performa dan bahasa", Color(0xFFFFB454)) { nav.page = P_SETTINGS },
                    MenuItem(Icons.Rounded.Info, null, "Versi, update, developer", Color(0xFFB57CFF), rawTitle = tx("Tentang") + " Lexiaa Music") { nav.page = P_ABOUT }
                )
            }
            Spacer(Modifier.height(160.dp)) // biar bisa di-scroll di atas mini player & bar bawah
        }
    }
}

private class MenuItem(
    val icon: ImageVector, val title: String?, val sub: String?, val tint: Color,
    val rawTitle: String? = null, val onClick: () -> Unit
)

@Composable
private fun MenuGroup(vararg items: MenuItem) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
        items.forEachIndexed { i, m ->
            Row(
                Modifier.fillMaxWidth().pressable(0.99f) { m.onClick() }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(m.tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) { Icon(m.icon, null, tint = m.tint, modifier = Modifier.size(20.dp)) }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(m.rawTitle ?: tx(m.title ?: ""), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    if (m.sub != null) Text(tx(m.sub), color = Muted, fontSize = 12.sp)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
            }
            if (i < items.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp), color = Color.White.copy(alpha = 0.07f))
        }
    }
}

@Composable
private fun PageFrame(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                actions()
            }
            content()
        }
    }
}

// ------------------------------------------------------------------ Riwayat

@Composable
private fun HistoryPage(store: Store, ctrl: PlayerController, nav: ProfNav) {
    var confirm by remember { mutableStateOf(false) }
    val list = store.history.toList()
    PageFrame(tx("Riwayat"), { nav.back() }, actions = {
        if (list.isNotEmpty()) RoundIcon(Icons.Rounded.DeleteOutline) { confirm = true }
    }) {
        if (list.isEmpty()) {
            Text(tx("Belum ada riwayat muter."), color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 28.dp))
        } else {
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PlayCircle(52.dp, Color.White, Color.Black) { ctrl.playList(list, 0) }
                Text(tx("Putar semua"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
        }
    }
    if (confirm) ConfirmDialog(tx("Hapus riwayat?"), tx("Semua riwayat muter lu bakal ilang."), tx("Hapus"),
        { store.clearHistory(); confirm = false }, { confirm = false })
}

// ------------------------------------------------------------------ Mode Game (jadi menu sendiri)

@Composable
private fun GameModePage(store: Store, nav: ProfNav) {
    val ctx = LocalContext.current
    var usageOk by remember { mutableStateOf(GameMode.hasUsageAccess(ctx)) }
    var overlayOk by remember { mutableStateOf(GameMode.canOverlay(ctx)) }
    // cek izin tiap detik (biar langsung kebaca pas balik dari Setelan)
    LaunchedEffect(Unit) {
        while (true) { usageOk = GameMode.hasUsageAccess(ctx); overlayOk = GameMode.canOverlay(ctx); delay(1000) }
    }
    // nyalakan/matikan pemantau game sesuai saklar + izin
    LaunchedEffect(store.gameMode, usageOk, overlayOk) { GameMode.sync(ctx) }

    PageFrame(tx("Mode Game"), { nav.back() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(CardShape).background(Tile).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tx("Musik otomatis pas main"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(tx("Pop up pilih musik muncul pas game kebuka"), color = Muted, fontSize = 12.sp)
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
                        PermRow(tx("Akses pemakaian"), tx("buat deteksi game lu kebuka"), usageOk) {
                            ctx.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                        PermRow(tx("Tampil di atas app lain"), tx("buat munculin pop up"), overlayOk) {
                            ctx.startActivity(
                                Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    if (!usageOk || !overlayOk) {
                        Spacer(Modifier.height(8.dp))
                        Text(tx("Nyalain dua izin di atas dulu, baru Mode Game bisa jalan."), color = Color(0xFFFFB454), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(tx("Game yang dipantau"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                        tx("Pop up muncul tiap lu buka game. Musik berhenti sendiri kalau game ditutup (di-swipe dari recent apps)."),
                        color = Muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
            }
            Spacer(Modifier.height(200.dp))
        }
    }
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
                Text(tx("Aktif"), color = Color(0xFF3DD68C), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
            }
        } else {
            Text(
                tx("Izinin"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable { onOpen() }.clip(CircleShape).background(Blue)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

// ------------------------------------------------------------------ Pengaturan: performa + bahasa

@Composable
private fun SettingsPage(store: Store, nav: ProfNav) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    val modes = listOf(
        Triple("Hemat", "Untuk HP RAM kecil", 0),
        Triple("Standar", "Untuk HP RAM standar", 1),
        Triple("Tinggi", "Untuk HP RAM besar, kualitas tertinggi", 2)
    )
    PageFrame(tx("Pengaturan"), { nav.back() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
            SettingTitle("Performa aplikasi")
            modes.forEach { (name, sub, id) ->
                val sel = store.audioMode == id
                val border by animateColorAsState(if (sel) Blue else Color.Transparent, tween(180), label = "perfborder")
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).pressable(0.98f) { store.chooseAudioMode(id) }
                        .clip(CardShape).background(Tile).border(1.5.dp, border, CardShape)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tx(name), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx(sub), color = Muted, fontSize = 12.sp)
                    }
                    LexCheck(sel)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                tx(
                    when (store.audioMode) {
                        0 -> "Animasi dimatiin, efek loading dikurangin, cover dikecilin, dan kualitas audio sekitar 48 kbps. Paling ringan buat HP RAM kecil dan paling irit kuota."
                        2 -> "Animasi paling halus, cover paling tajam, dan kualitas audio paling jernih. Lebih boros RAM, baterai, dan kuota."
                        else -> "Seimbang: animasi normal, kualitas audio sekitar 128 kbps. Ini bawaannya."
                    }
                ) + " " + tx("Lagu yang udah pernah diputar disimpen sementara (maks 300 MB) biar nggak download ulang."),
                color = Muted, fontSize = 12.sp, lineHeight = 17.sp
            )

            SettingTitle("Bahasa")
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
                Lang.all.forEachIndexed { i, l ->
                    val sel = Lang.code == l.code
                    Row(
                        Modifier.fillMaxWidth().pressable(0.99f) { Lang.choose(sp, l.code) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l.name, color = if (sel) Color.White else Muted, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        LexCheck(sel)
                    }
                    if (i < Lang.all.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(tx("Teks di aplikasi ikut berubah. Nama Lexiaa Music tetap sama."), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(200.dp))
        }
    }
}

@Composable
private fun SettingTitle(key: String) {
    Spacer(Modifier.height(18.dp))
    Text(tx(key), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
}
