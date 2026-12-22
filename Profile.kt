package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.TextButton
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage

private val Muted = Color(0xFF9AA0B0)
private val Blue = Color(0xFF2F6BFF)
private val CardShape = RoundedCornerShape(14.dp)

private const val P_ROOT = 0
private const val P_HISTORY = 1
private const val P_GAME = 2
private const val P_REC = 77
private const val P_SETTINGS = 3
private const val P_THEME = 4
private const val P_VERIFY = 5

/** Halaman yang lagi dibuka di tab Profil. Dipegang App supaya tombol back HP bisa mundur satu langkah. */
class ProfNav {
    var page by mutableIntStateOf(P_ROOT)
    val canBack: Boolean get() = page != P_ROOT
    fun back() { page = if (page == P_THEME) P_SETTINGS else P_ROOT } // dari Tema balik ke Pengaturan
    fun reset() { page = P_ROOT }
    var pendingImport by mutableStateOf(false) // diminta tombol Lexiaa AI: buka dialog Import dari Spotify
    /** Dipakai tombol Lexiaa AI: lompat ke halaman Profil tertentu */
    fun openPage(key: String) {
        page = when (key) { "history" -> P_HISTORY; "game" -> P_GAME; "record" -> P_REC; "settings" -> P_SETTINGS; "theme" -> P_THEME; "verify" -> P_VERIFY; else -> P_ROOT }
    }
}

@Composable
fun ProfileScreen(store: Store, ctrl: PlayerController, nav: ProfNav, onMic: () -> Unit, onAbout: () -> Unit, onManga: () -> Unit = {}, onAnime: () -> Unit = {}, onHd: () -> Unit = {}, onDracin: () -> Unit = {}, onTerabox: () -> Unit = {}, onMediaDl: () -> Unit = {}, onTxtImg: () -> Unit = {}, onNovel: () -> Unit = {}, onRoom: () -> Unit = {}, onAi: () -> Unit = {}, onBeautyPlus: () -> Unit = {}, onVirtualNumber: () -> Unit = {}, onTools: () -> Unit = {}, onStickers: () -> Unit = {}) {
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
            P_REC -> RecordPage(nav)
            P_SETTINGS -> SettingsPage(store, nav)
            P_THEME -> ThemePage(nav)
            P_VERIFY -> LexiaaVerificationPage(nav)
            else -> ProfileRoot(store, nav, onMic, onAbout, onManga, onAnime, onHd, onDracin, onTerabox, onMediaDl, onTxtImg, onNovel, onRoom, onAi, onBeautyPlus, onVirtualNumber, onTools, onStickers)
        }
    }
}

// ------------------------------------------------------------------ halaman utama Profil

@Composable
private fun ProfileRoot(store: Store, nav: ProfNav, onMic: () -> Unit, onAbout: () -> Unit, onManga: () -> Unit, onAnime: () -> Unit, onHd: () -> Unit, onDracin: () -> Unit, onTerabox: () -> Unit, onMediaDl: () -> Unit, onTxtImg: () -> Unit, onNovel: () -> Unit, onRoom: () -> Unit, onAi: () -> Unit, onBeautyPlus: () -> Unit, onVirtualNumber: () -> Unit, onTools: () -> Unit, onStickers: () -> Unit) {
    var importing by remember { mutableStateOf(false) }
    LaunchedEffect(nav.pendingImport) { if (nav.pendingImport) { importing = true; nav.pendingImport = false } }
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TopTint, 0.3f to Bg, 1f to Bg))
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 24.dp)
        ) {
            Entrance(0) { Text(tx("Profil"), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(18.dp))
            Entrance(1) { AccountCard() }
            Spacer(Modifier.height(14.dp))
            Entrance(2) {
                MenuGroup(
                    MenuItem(Icons.Outlined.Groups, "Watch Party", Room.info?.let { txf("Lagi di room: {n}", "n" to it.name) } ?: "Dengerin musik & nonton Tube bareng teman") { onRoom() }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(2) {
                MenuGroup(
                    MenuItem(Icons.Outlined.AutoAwesome, "Lexiaa AI", "Rekomendasi lagu, bikin playlist & ngobrol · GPT-4o") { onAi() }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(2) {
                MenuGroup(
                    MenuItem(Icons.Outlined.VerifiedUser, "Alight Motion", "Verifikasi Alight Motion lewat link dari Gmail") { nav.page = P_VERIFY }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(2) {
                MenuGroup(
                    MenuItem(Icons.Outlined.AutoStories, "Baca Manga", "Manga · Manhwa · Manhua") { onManga() },
                    MenuItem(Icons.Outlined.MenuBook, "Lexiaa Novel", "Light novel & web novel Sub Indo · Genre · Reader internal") { onNovel() },
                    MenuItem(Icons.Outlined.PlayCircle, "Nonton Anime", "16 sumber · Samehadaku · Otakudesu · Anichin · dll") { onAnime() },
                    MenuItem(Icons.Outlined.LiveTv, "Nonton Dracin", "Drama pendek China · Sub Indo · Dracinema") { onDracin() },
                    MenuItem(Icons.Outlined.VideoLibrary, "Unduh Media", "TikTok · Instagram · YouTube · Facebook · Pinterest · Spotify") { onMediaDl() },
                    MenuItem(Icons.Outlined.EmojiEmotions, "Cari Stiker", "Rekomendasi & populer · simpan ke WhatsApp") { onStickers() },
                    MenuItem(Icons.Outlined.AutoAwesome, "HD BeautyPlus", "BeautyPlus HD · Remini HD · Tingkatkan kualitas foto") { onBeautyPlus() },
                    MenuItem(Icons.Outlined.Build, "Lexiaa Tools", "Shortlink tools · WhatsApp Channel Reaction") { onTools() }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(3) {
                MenuGroup(
                    MenuItem(Icons.Outlined.History, "Riwayat", null) { nav.page = P_HISTORY },
                    MenuItem(Icons.Outlined.SportsEsports, "Mode Game", if (store.gameMode) "Aktif" else "Mati") { nav.page = P_GAME },
                    MenuItem(Icons.Outlined.Videocam, "Rekam layar", null) { nav.page = P_REC }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(4) {
                MenuGroup(
                    MenuItem(Icons.Outlined.Mic, "Kenali musik", null) { onMic() },
                    MenuItem(Icons.Outlined.FileDownload, "Import dari Spotify", null) { importing = true }
                )
            }
            Spacer(Modifier.height(14.dp))
            Entrance(5) {
                MenuGroup(
                    MenuItem(Icons.Outlined.Settings, "Pengaturan", null) { nav.page = P_SETTINGS },
                    MenuItem(Icons.Outlined.Info, null, null, rawTitle = tx("Tentang") + " Lexiaa Music") { onAbout() }
                )
            }
            Spacer(Modifier.height(160.dp)) // biar bisa di-scroll di atas mini player & bar bawah
        }
    }
    if (importing) SpotifyImportDialog(store) { importing = false }
}

private class MenuItem(
    val icon: ImageVector, val title: String?, val sub: String?,
    val rawTitle: String? = null, val onClick: () -> Unit
)

/** Kartu menu minimalis: ikon garis tipis polos (tanpa warna-warni), judul, panah, pemisah tipis */
@Composable
private fun MenuGroup(vararg items: MenuItem) {
    Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
        items.forEachIndexed { i, m ->
            Row(
                Modifier.fillMaxWidth().pressable(0.99f) { m.onClick() }.padding(horizontal = 18.dp, vertical = 17.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(m.icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(m.rawTitle ?: tx(m.title ?: ""), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    if (m.sub != null) Text(tx(m.sub), color = Muted, fontSize = 12.sp)
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = Color(0xFF7A8196), modifier = Modifier.size(22.dp))
            }
            if (i < items.lastIndex) HorizontalDivider(Modifier.padding(start = 56.dp, end = 18.dp), color = Color.White.copy(alpha = 0.07f))
        }
    }
}

@Composable
internal fun PageFrame(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to TopTint, 0.3f to Bg, 1f to Bg))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
            Row(Modifier.enter(0), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                actions()
            }
            Column(Modifier.fillMaxSize().enter(1)) { content() }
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
    val gsp = remember { ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    var autoBoost by remember { mutableStateOf(gsp.getBoolean(GameMode.KEY_AUTOBOOST, true)) }
    var hudOn by remember { mutableStateOf(gsp.getBoolean(GameMode.KEY_HUD, true)) }
    // cek izin tiap detik (biar langsung kebaca pas balik dari Setelan)
    LaunchedEffect(Unit) {
        while (true) { usageOk = GameMode.hasUsageAccess(ctx); overlayOk = GameMode.canOverlay(ctx); delay(1000) }
    }
    // nyalakan/matikan pemantau game sesuai saklar + izin
    LaunchedEffect(store.gameMode, usageOk, overlayOk) { GameMode.sync(ctx) }

    PageFrame(tx("Mode Game"), { nav.back() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
            Row(
                Modifier.fillMaxWidth().surfaceCard(CardShape).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tx("Booster & musik otomatis pas main"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(tx("Pop up booster FPS + pilih musik muncul pas game kebuka"), color = Muted, fontSize = 12.sp)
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
                    Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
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
                    Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tx("Boost otomatis"), color = Color.White, fontSize = 14.sp)
                                Text(tx("Bersihin RAM & kunci jaringan cepat pas game kebuka"), color = Muted, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            LexSwitch(autoBoost) { autoBoost = it; gsp.edit().putBoolean(GameMode.KEY_AUTOBOOST, it).apply() }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tx("Overlay FPS & ping"), color = Color.White, fontSize = 14.sp)
                                Text(tx("Angka FPS, ping, suhu tampil kecil di pojok pas main"), color = Muted, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            LexSwitch(hudOn) { hudOn = it; gsp.edit().putBoolean(GameMode.KEY_HUD, it).apply() }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(tx("Game yang dipantau"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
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
                        tx("Pop up muncul tiap lu buka game. Overlay & musik berhenti sendiri kalau game ditutup (di-swipe dari recent apps)."),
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

// ------------------------------------------------------------------ Pengaturan: performa aplikasi, performa lagu, bahasa

@Composable
private fun SettingsPage(store: Store, nav: ProfNav) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    PageFrame(tx("Pengaturan"), { nav.back() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
            SettingTitle("Tampilan")
            MenuGroup(MenuItem(Icons.Outlined.Palette, "Tema", if (AppTheme.studio) "Studio" else if (AppTheme.glass) "Glass" else "Klasik") { nav.page = P_THEME })

            SettingTitle("Performa aplikasi")
            Segmented(listOf("Rendah", "Standar", "Tinggi"), store.appMode) { store.chooseAppMode(it) }
            Spacer(Modifier.height(10.dp))
            Text(
                tx(
                    when (store.appMode) {
                        0 -> "Animasi dan efek dikurangi atau dimatikan, cover dikecilin. HP jadi lebih lancar, cocok buat HP RAM kecil."
                        2 -> "Animasi paling halus dan cover paling tajam. Kualitas tampilan tertinggi, tapi lebih boros RAM dan baterai."
                        else -> "Seimbang: animasi dan efek normal. Ini bawaannya."
                    }
                ),
                color = Muted, fontSize = 12.sp, lineHeight = 17.sp
            )

            SettingTitle("Performa lagu")
            Segmented(listOf("Hemat data", "Standar", "Tinggi"), store.audioMode) { store.chooseAudioMode(it) }
            Spacer(Modifier.height(10.dp))
            Text(
                tx(
                    when (store.audioMode) {
                        0 -> "Kualitas audio sekitar 48 kbps. Paling irit kuota."
                        2 -> "Kualitas audio paling jernih. Lebih boros kuota."
                        else -> "Kualitas audio sekitar 128 kbps. Ini bawaannya."
                    }
                ) + " " + tx("Lagu yang udah pernah diputar disimpen sementara (maks 300 MB) biar nggak download ulang."),
                color = Muted, fontSize = 12.sp, lineHeight = 17.sp
            )

            SettingTitle("Pemutar & lirik")
            Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
                ToggleRow(Icons.Outlined.ScreenLockPortrait, "Layar tetap menyala", "Layar nggak mati selama layar pemutar dibuka", store.keepScreenOn) { store.chooseKeepScreenOn(it) }
                HorizontalDivider(Modifier.padding(start = 56.dp, end = 18.dp), color = Color.White.copy(alpha = 0.07f))
                ToggleRow(Icons.Outlined.Translate, "Terjemahan lirik", "Tampilkan terjemahan Indonesia di bawah lirik lagu asing", store.translateLyrics) { store.chooseTranslateLyrics(it) }
            }

            SettingTitle("Unduhan")
            Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
                ToggleRow(Icons.Outlined.Wifi, "Unduh hanya lewat Wi-Fi", "Hemat kuota: unduhan ditolak kalau pakai data seluler", store.wifiOnlyDl) { store.chooseWifiOnlyDl(it) }
            }

            SettingTitle("Penyimpanan")
            var cacheBytes by remember { mutableLongStateOf(-1L) }
            var lyricBytes by remember { mutableLongStateOf(-1L) }
            val scope = rememberCoroutineScope()
            fun refreshSizes() {
                scope.launch {
                    cacheBytes = withContext(Dispatchers.IO) { audioCacheBytes(ctx) }
                    lyricBytes = withContext(Dispatchers.IO) {
                        listOf("lyrics", "lyrics_tr").sumOf { d -> java.io.File(ctx.cacheDir, d).walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                    }
                }
            }
            LaunchedEffect(Unit) { refreshSizes() }
            fun mb(b: Long) = if (b < 0) "…" else String.format("%.1f MB", b / 1048576.0)
            Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
                ActionRow(Icons.Outlined.DeleteSweep, "Hapus cache lagu", mb(cacheBytes) + " · " + tx("lagu unduhan tidak ikut terhapus")) {
                    scope.launch(Dispatchers.IO) { clearAudioCache(ctx); withContext(Dispatchers.Main) { refreshSizes(); android.widget.Toast.makeText(ctx, tx("Cache lagu dihapus"), android.widget.Toast.LENGTH_SHORT).show() } }
                }
                HorizontalDivider(Modifier.padding(start = 56.dp, end = 18.dp), color = Color.White.copy(alpha = 0.07f))
                ActionRow(Icons.Outlined.Lyrics, "Hapus cache lirik", mb(lyricBytes)) {
                    scope.launch(Dispatchers.IO) {
                        listOf("lyrics", "lyrics_tr").forEach { java.io.File(ctx.cacheDir, it).deleteRecursively() }
                        withContext(Dispatchers.Main) { refreshSizes(); android.widget.Toast.makeText(ctx, tx("Cache lirik dihapus"), android.widget.Toast.LENGTH_SHORT).show() }
                    }
                }
            }

            SettingTitle("Bahasa")
            Column(Modifier.fillMaxWidth().surfaceCard(CardShape)) {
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

// ------------------------------------------------------------------ Tema

@Composable
private fun ThemePage(nav: ProfNav) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    PageFrame(tx("Tema"), { nav.back() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ThemeOption(tx("Klasik"), tx("Gelap dengan kartu solid. Tampilan bawaan."), false, AppTheme.id == 0, Modifier.weight(1f)) { AppTheme.choose(sp, 0) }
                ThemeOption("Glass", tx("Kaca tipis, bersih, minimalis."), true, AppTheme.id == 1, Modifier.weight(1f)) { AppTheme.choose(sp, 1) }
                ThemeOption("Studio", tx("Kaca cair dengan cahaya dan animasi halus."), true, AppTheme.id == 2, Modifier.weight(1f), studio = true) { AppTheme.choose(sp, 2) }
            }
            Spacer(Modifier.height(18.dp))
            Text(tx("Tema berlaku di seluruh aplikasi: Beranda, Cari, Koleksi, Profil, dan Tentang."), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(200.dp))
        }
    }
}

@Composable
private fun ThemeOption(title: String, desc: String, glass: Boolean, selected: Boolean, modifier: Modifier, studio: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val ring by animateColorAsState(if (selected) Color.White else Color.White.copy(alpha = 0.10f), tween(180), label = "themering")
    Column(modifier.pressable(0.97f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.62f).clip(shape)) {
            ThemePreview(glass, Modifier.fillMaxSize(), studio)
            Box(Modifier.fillMaxSize().border(if (selected) 1.5.dp else 1.dp, ring, shape))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            LexCheck(selected)
        }
        Spacer(Modifier.height(4.dp))
        Text(desc, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** Pratinjau mini layar: warnanya ditulis langsung (bukan dari tema aktif) supaya kedua tema selalu kelihatan. */
@Composable
private fun ThemePreview(glass: Boolean, modifier: Modifier, studio: Boolean = false) {
    val top = if (studio) Color(0xFF3D2A9C) else if (glass) Color(0xFF1B2547) else Color(0xFF3B3114)
    val base = if (glass) Color(0xFF080B12) else Color(0xFF0B0E17)
    val cardShape = RoundedCornerShape(8.dp)
    Box(modifier.background(Brush.verticalGradient(0f to top, 0.6f to base, 1f to base))) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.width(38.dp).height(7.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.85f)))
            Spacer(Modifier.height(3.dp))
            repeat(3) {
                Box(
                    Modifier.fillMaxWidth().height(26.dp).clip(cardShape)
                        .background(if (glass) Color(0x14FFFFFF) else Color(0xFF161B2B))
                        .then(if (glass) Modifier.border(0.8.dp, Color.White.copy(alpha = 0.22f), cardShape) else Modifier)
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.fillMaxWidth().height(18.dp).clip(CircleShape)
                    .background(if (glass) Color(0xE60E1322) else Color(0xF01A1F2E))
                    .then(if (glass) Modifier.border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape) else Modifier)
            )
        }
    }
}

/** Pilihan 3 segmen yang rapi: yang aktif jadi pil terang */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().surfaceCard(RoundedCornerShape(14.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { i, name ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) ActiveBg else Color.Transparent, tween(180), label = "seg")
            Box(
                Modifier.weight(1f).height(42.dp).pressable(0.97f) { onSelect(i) }.clip(RoundedCornerShape(11.dp)).background(bg),
                contentAlignment = Alignment.Center
            ) {
                Text(tx(name), color = if (sel) Color.White else Muted, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun SettingTitle(key: String) {
    Spacer(Modifier.height(18.dp))
    Text(tx(key), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
}

// ------------------------------------------------------------------ Akun Google (login + sinkron)

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun AccountCard() {
    val ctx = LocalContext.current
    var confirmOut by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().surfaceCard(shape)
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(18.dp)
    ) {
        if (Account.uid == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF2F6BFF), Color(0xFF7A4DFF)))),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.Person, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(tx("Masuk biar data lu aman"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tx("Lagu yang disukai, playlist, riwayat, manga, anime, dan novel tersimpan di akun Google lu dan bisa dibuka lagi di HP lain."),
                        color = Muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountPerk(Icons.Outlined.FavoriteBorder, tx("Disukai & playlist"), Modifier.weight(1f))
                AccountPerk(Icons.Outlined.CloudSync, tx("Sinkron antar HP"), Modifier.weight(1f))
                AccountPerk(Icons.Outlined.History, tx("Riwayat, manga & anime"), Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            // tombol resmi gaya Google: putih, logo G asli, teks gelap
            Row(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(Color.White)
                    .pressable(0.97f) { if (!Account.busy) ctx.findActivity()?.let { Account.signIn(it) } }
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                if (Account.busy) CircularProgressIndicator(color = Color(0xFF4285F4), strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                else GoogleG(22.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    if (Account.busy) tx("Tunggu sebentar…") else tx("Masuk dengan Google"),
                    color = Color(0xFF1F1F1F), fontSize = 15.sp, fontWeight = FontWeight.Medium
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(58.dp).clip(CircleShape)
                        .background(Brush.sweepGradient(listOf(Color(0xFF4285F4), Color(0xFF34A853), Color(0xFFFBBC05), Color(0xFFEA4335), Color(0xFF4285F4))))
                        .padding(2.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        Account.photo, null,
                        Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF2A3045)),
                        contentScale = ContentScale.Crop
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(Account.name ?: tx("Akun Google"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(Account.email ?: "", color = Muted, fontSize = 13.sp, maxLines = 1)
                }
                Box(
                    Modifier.size(40.dp).pressable(0.88f) { confirmOut = true }.clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f)).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (Account.busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                else Icon(Icons.Outlined.CloudDone, null, tint = Color(0xFF3DD68C), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(Account.status ?: tx("Data tersinkron"), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (!Account.busy) Text(
                    tx("Sinkronkan"), color = Color(0xFF7FA6FF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).pressable { Account.syncNow() }.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
        if (Account.uid == null) Account.status?.let {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFB454)).padding(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = Color(0xFFFFB454), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(it, color = Color(0xFFFFB454), fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
    if (confirmOut) ConfirmDialog(
        tx("Keluar dari akun?"),
        tx("Data di HP ini tetap ada. Perubahan baru nggak akan tersimpan ke akun sampai lu masuk lagi."),
        tx("Keluar"),
        { Account.signOut(); confirmOut = false }, { confirmOut = false }
    )
}

@Composable
private fun AccountPerk(icon: ImageVector, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = Muted, fontSize = 10.5.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.99f) { onChange(!checked) }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(tx(title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(tx(sub), color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        LexSwitch(checked, onChange)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.99f) { onClick() }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(tx(title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = Color(0xFF7A8196), modifier = Modifier.size(22.dp))
    }
}


// ------------------------------------------------------------------ Lexiaa Verifikasi (Magic Link)

private val verifyHttp by lazy { OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build() }
private const val VERIFY_BASE = "https://satriam.satriadeveloperz.workers.dev"

@Composable
private fun LexiaaVerificationPage(nav: ProfNav) {
    var email by remember { mutableStateOf("") }
    var magicLink by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("Masukkan Gmail untuk memulai.") }
    var uid by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("") }
    var validUntil by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    PageFrame("Alight Motion", { nav.back() }) {
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        val fieldShape = RoundedCornerShape(18.dp)
        val emailOk = email.contains("@") && email.substringAfter('@').contains('.')
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = 260.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(26.dp)).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(58.dp).mgGlass(androidx.compose.foundation.shape.CircleShape, 0.16f), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.VerifiedUser, null, tint = Blue, modifier = Modifier.size(28.dp))
                }
                Text("Verifikasi Alight Motion", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Selesai dalam beberapa langkah lewat Gmail kamu.", color = Muted, fontSize = 13.sp)
            }
            Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Panduan", color = Color.White, fontWeight = FontWeight.SemiBold)
                listOf(
                    "Masukkan alamat Gmail kamu, lalu tekan Kirim Notifikasi.",
                    "Buka Gmail dan cari email verifikasinya. Cek juga folder Spam.",
                    "Tekan lama tombol atau link verifikasinya, lalu Salin alamat link. Jangan langsung dibuka.",
                    "Kembali ke sini, tempel link-nya, tekan Verifikasi, lalu lihat statusnya."
                ).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(26.dp).mgGlass(androidx.compose.foundation.shape.CircleShape, 0.14f), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(step, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
            Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = email, onValueChange = { email = it.trim() }, modifier = Modifier.fillMaxWidth(), shape = fieldShape,
                    label = { Text("Alamat Gmail") }, singleLine = true
                )
                Button(
                    onClick = {
                    scope.launch {
                        busy = true; message = "Mengirim notifikasi…"
                        try {
                            val result = withContext(Dispatchers.IO) {
                                val body = JSONObject().put("email", email).toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                                val req = Request.Builder().url("$VERIFY_BASE/api/satriam/send-link")
                                    .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                                    .header("Origin", VERIFY_BASE).header("Referer", "$VERIFY_BASE/")
                                    .post(body).build()
                                verifyHttp.newCall(req).execute().use { r ->
                                    val raw = r.body?.string().orEmpty()
                                    if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}: ${raw.take(300)}")
                                    JSONObject(raw)
                                }
                            }
                            if (!result.optBoolean("success")) throw IllegalStateException(result.optString("message", "Gagal mengirim Magic Link"))
                            stage = 1
                            message = result.optString("message", "Notifikasi terkirim. Cek Gmail kamu.")
                        } catch (e: Exception) { message = "Gagal: ${e.message ?: "Terjadi kesalahan"}" }
                        finally { busy = false }
                    }
                    }, enabled = !busy && emailOk, modifier = Modifier.fillMaxWidth().height(50.dp), shape = fieldShape
                ) { Text(if (stage >= 1) "Kirim Ulang Notifikasi" else "Kirim Notifikasi Verifikasi") }
                if (stage >= 1) {
                    OutlinedTextField(
                        value = magicLink, onValueChange = { magicLink = it }, modifier = Modifier.fillMaxWidth(), shape = fieldShape,
                        label = { Text("Link verifikasi") }, placeholder = { Text("https://…") }, maxLines = 3,
                        trailingIcon = { TextButton(onClick = { magicLink = clipboard.getText()?.text?.trim().orEmpty() }) { Text("Tempel") } }
                    )
                    Button(
                        onClick = {
                        scope.launch {
                            busy = true; message = "Memverifikasi link…"
                            try {
                                val uri = android.net.Uri.parse(magicLink.trim())
                                if (uri.scheme != "https" || uri.host.isNullOrBlank()) throw IllegalArgumentException("Masukkan URL HTTPS yang valid.")
                                val result = withContext(Dispatchers.IO) {
                                    val body = JSONObject().put("email", email).put("magicLink", magicLink.trim()).toString()
                                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                                    val req = Request.Builder().url("$VERIFY_BASE/api/satriam/verify-link")
                                        .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                                        .header("Origin", VERIFY_BASE).header("Referer", "$VERIFY_BASE/")
                                        .post(body).build()
                                    verifyHttp.newCall(req).execute().use { r ->
                                        val raw = r.body?.string().orEmpty()
                                        if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}: ${raw.take(300)}")
                                        JSONObject(raw)
                                    }
                                }
                                if (!result.optBoolean("success")) throw IllegalStateException(result.optString("message", "Verifikasi gagal"))
                                uid = result.optString("uid")
                                plan = result.optString("planName")
                                validUntil = result.optString("validUntil")
                                message = "Verifikasi berhasil."
                            } catch (e: Exception) { message = "Gagal: ${e.message ?: "Terjadi kesalahan"}" }
                            finally { busy = false }
                        }
                        }, enabled = !busy && magicLink.trim().startsWith("https://"), modifier = Modifier.fillMaxWidth().height(50.dp), shape = fieldShape
                    ) { Text("Verifikasi") }
                }
            }
            Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Status", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Text(message, color = if (message.startsWith("Gagal")) Color(0xFFFF8A8A) else if (uid.isNotBlank()) Color(0xFF7EE2A0) else Muted, fontSize = 13.sp)
                if (uid.isNotBlank()) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    listOf("UID" to uid, "Paket" to plan.ifBlank { "—" }, "Berlaku sampai" to validUntil.ifBlank { "—" }).forEach { (k, v) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(k, color = Muted, fontSize = 13.sp)
                            Text(v, color = Color.White, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Text("Email dan link kamu dikirim ke server pihak ketiga untuk diproses. Link verifikasi bersifat rahasia, jadi pakai hanya milik akun sendiri.", color = Muted, fontSize = 11.sp)
        }
    }
}
