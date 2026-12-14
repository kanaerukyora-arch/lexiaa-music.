package com.lexiaa.music

import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.saveable.rememberSaveable
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AColor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// =====================================================================================
//  TUBE CINEMA (bagian dari Watch Party): nonton video Lexiaa Tube bareng teman, posisi putar sama
//  Dipakai RoomLive (RoomUi.kt) saat mode Tube Cinema dipilih. Room, izin host, keluar / hapus room: semuanya
//  sama dengan Dengerin Bareng. Host / anggota yang diizinkan memutar, menjeda, menggeser, ganti video;
//  semua anggota otomatis menyamakan video dan detiknya. Video layar penuh cuma lewat tombol layar penuh.
// =====================================================================================

/**
 * Pencarian Watch Party (blocking, panggil dari thread IO).
 * video = true: pencarian YouTube umum (judul, nama channel, atau potongan lirik).
 * video = false: YT Music; kalau hasilnya sedikit atau query mirip potongan lirik (4 kata+), digabung dengan
 * pencarian YouTube umum (+ "lirik") yang lebih jago mencocokkan lirik, jadi lagu bisa ketemu cuma dari liriknya.
 */
internal fun partySearch(q: String, video: Boolean): List<Song> {
    fun tube(query: String) = YtTube.search(query).first.map { it.toSong().copy(video = video) }
    if (video) return tube(q)
    val lyricLike = q.trim().split(Regex("\\s+")).size >= 4
    val music = runCatching { Yt.search(q) }
    val m = music.getOrDefault(emptyList())
    if (m.size >= 6 && !lyricLike) return m
    val extra = runCatching { tube(if (lyricLike) "$q lirik" else q).map { it.copy(video = false) } }.getOrDefault(emptyList())
    if (m.isEmpty() && extra.isEmpty()) music.exceptionOrNull()?.let { throw it }
    return (m + extra).distinctBy { it.id }.take(25)
}

/** Pencarian otomatis: berhenti ngetik sebentar -> langsung nyari (tombol cari = langsung tanpa nunggu) */
internal const val PARTY_SEARCH_DELAY = 600L

private val WpMuted = Color(0xFF9AA0B0)
private val WpRed = Color(0xFFFF6B6B)

private fun Context.wpActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@OptIn(UnstableApi::class)
@Composable
fun CinemaPage(
    ctrl: PlayerController, info: RoomInfo, canControl: Boolean,
    full: Boolean, onFull: (Boolean) -> Unit,
    tail: LazyListScope.() -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val cur = ctrl.current?.takeIf { it.video }
    var overlayOn by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    val pvRef = remember { arrayOfNulls<PlayerView>(1) }

    // gambar video nyala selama halaman ini kelihatan; app ke latar / layar mati -> gambar dimatikan, suara lanjut
    LaunchedEffect(ctrl.player) { ctrl.setVideoEnabled(true) }
    DisposableEffect(Unit) {
        val owner = ctx.wpActivity() as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                if (!FloatingTube.onAppStop(ctx)) ctrl.setVideoEnabled(false)
            }
            if (e == Lifecycle.Event.ON_START) {
                val wasFloating = FloatingTube.onAppStart()
                ctrl.setVideoEnabled(true)
                if (wasFloating) pvRef[0]?.let { v -> v.player = null; v.player = ctrl.player }
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            ctrl.setVideoEnabled(false)
            // balikin layar kalau halaman ditutup / pindah mode pas lagi layar penuh
            ctx.wpActivity()?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(act.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    // layar tetap nyala selama video jalan
    DisposableEffect(ctrl.isPlaying) {
        view.keepScreenOn = ctrl.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    // layar penuh = landscape + bar sistem disembunyikan (cuma lewat tombol layar penuh)
    LaunchedEffect(full) {
        val act = ctx.wpActivity() ?: return@LaunchedEffect
        val wc = WindowCompat.getInsetsController(act.window, view)
        wc.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; wc.hide(WindowInsetsCompat.Type.systemBars()) }
        else { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; wc.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // di layar penuh, kontrol hilang sendiri kalau video lagi jalan
    LaunchedEffect(full, overlayOn, ctrl.isPlaying) {
        if (full && overlayOn && ctrl.isPlaying) { delay(3500); overlayOn = false }
    }
    BackHandler(full) { onFull(false) }

    // ---- layar video ----
    val vm = if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    Box(vm.background(Color.Black), contentAlignment = Alignment.Center) {
        if (cur == null) {
            Text(
                if (canControl) tx("Belum ada video. Cari atau pilih dari rekomendasi di bawah.") else tx("Nunggu host muter video…"),
                color = WpMuted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(24.dp)
            )
        } else {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        pvRef[0] = this
                        useController = false // kontrol sendiri (lewat ctrl) biar semua aksi ikut dikabarkan ke room
                        setBackgroundColor(AColor.BLACK)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                update = { if (it.player !== ctrl.player) it.player = ctrl.player },
                onRelease = { it.player = null; pvRef[0] = null },
                modifier = Modifier.fillMaxSize()
            )
            if (ctrl.buffering) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            // lapisan ketuk: tampil / sembunyikan kontrol
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { overlayOn = !overlayOn } })
            // pengaturan video (kualitas, kecepatan, ulangi, layar penuh, equalizer) + tombol layar penuh
            if (!full || overlayOn) Row(
                Modifier.align(Alignment.TopEnd).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color(0x99000000)).pressable(0.88f) { menuOpen = true; overlayOn = true },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.MoreVert, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color(0x99000000)).pressable(0.88f) { onFull(!full); overlayOn = true },
                    contentAlignment = Alignment.Center
                ) { Icon(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
            }
            if (full && overlayOn) Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp)
            ) { PartyControls(ctrl, canControl) }
        }
    }
    if (menuOpen) VideoMenu(ctrl, full, { onFull(!full) }, { menuOpen = false })
    if (full) return

    // ---- isi di bawah video + bar menu ----
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var profileOf by remember { mutableStateOf<String?>(null) }
    profileOf?.let { id -> ChannelPage(id, { profileOf = null }) { if (canControl) ctrl.playVideo(it.toSong()) } }
    Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp)) {
        item {
            if (cur != null) {
                Text(cur.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 23.sp)
                if (cur.artist.isNotBlank()) Text(cur.artist + "  ›", color = WpMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.pressable(0.97f) { profileOf = cur.id }.padding(vertical = 8.dp))
                Spacer(Modifier.height(10.dp))
            }
            Text(
                (if (Room.isHost) tx("Lu host room ini") else txf("Host: {n}", "n" to info.hostName.ifBlank { "-" })) +
                    " · " + txf("{n} anggota", "n" to maxOf(Room.members.size, 1)),
                color = WpMuted, fontSize = 13.sp
            )
            if (cur != null) {
                Spacer(Modifier.height(10.dp))
                PartyControls(ctrl, canControl)
            }
            Spacer(Modifier.height(22.dp))
        }
        if (tab <= 1) {
            if (canControl) item(key = "pick$tab") { CinemaPick(ctrl, search = tab == 1) { profileOf = it } }
            else item { RoomNoPickNotice() }
        }
        if (tab == 2 || tab == 3) {
            val saved = if (tab == 2) YtTube.liked(ctx) else YtTube.history(ctx)
            if (saved.isEmpty()) item { Text(tx(if (tab == 2) "Belum ada video disukai." else "Belum ada riwayat."), color = WpMuted) }
            items(saved.size) { i ->
                val v = saved[i]
                Row(Modifier.fillMaxWidth().then(if (canControl) Modifier.pressable(0.98f) { ctrl.playVideo(v.toSong()) } else Modifier).padding(vertical = 6.dp)) {
                    Art(v.toSong(), Modifier.width(112.dp).aspectRatio(16f / 9f), RoundedCornerShape(8.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(v.title, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(v.channel + "  ›", color = WpMuted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.pressable(0.95f) { profileOf = v.id }.padding(vertical = 4.dp))
                    }
                }
            }
        }
        val upcoming = ctrl.queue.drop(ctrl.queueIndex + 1).take(8)
        if ((tab == 0 || tab == 4) && upcoming.isNotEmpty()) {
            item {
                Spacer(Modifier.height(24.dp))
                Text(tx("Berikutnya"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
            }
            items(upcoming.size) { i ->
                val s = upcoming[i]
                val idx = ctrl.queueIndex + 1 + i
                Row(
                    Modifier.fillMaxWidth().then(if (canControl) Modifier.pressable(0.98f) { ctrl.skipTo(idx) } else Modifier).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Art(s, Modifier.width(88.dp).aspectRatio(16f / 9f), RoundedCornerShape(8.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(s.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, color = WpMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (tab == 0 || tab == 4) tail()
    }
    Row(Modifier.fillMaxWidth().background(Color(0xFF0E1322)).navigationBarsPadding().height(60.dp)) {
        listOf("Beranda" to Icons.Rounded.Home, "Cari" to Icons.Rounded.Search, "Koleksi" to Icons.Rounded.VideoLibrary,
            "Riwayat" to Icons.Rounded.History, "Antrean" to Icons.Rounded.QueueMusic).forEachIndexed { i, (label, icon) ->
            val color = if (tab == i) Color.White else WpMuted
            Column(Modifier.weight(1f).fillMaxHeight().pressable(0.9f) { tab = i },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.width(34.dp).height(3.dp).background(if (tab == i) WpRed else Color.Transparent))
                Icon(icon, null, tint = color, modifier = Modifier.padding(top = 5.dp).size(24.dp))
                Text(tx(label), color = color, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
    }
}

/** Bar durasi + tombol sebelumnya / putar / berikutnya. Semua lewat ctrl, jadi otomatis dikabarkan ke room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PartyControls(ctrl: PlayerController, canControl: Boolean) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = ctrl.durationMs.coerceAtLeast(1L)
    val frac = (drag ?: (ctrl.positionMs.toFloat() / dur)).coerceIn(0f, 1f)
    val shown = drag?.let { (it * dur).toLong() } ?: ctrl.positionMs

    Column(Modifier.fillMaxWidth()) {
        if (canControl) {
            Slider(
                value = frac,
                onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { ctrl.seekTo((it * dur).toLong()) }; drag = null },
                thumb = { Box(Modifier.size(12.dp).background(Color.White, CircleShape)) },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x40FFFFFF)
                )
            )
        } else {
            Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x40FFFFFF))) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(shown), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(fmt(dur), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canControl) PlayCircle(44.dp, Color.White.copy(alpha = 0.10f), Color.White, Icons.Rounded.SkipPrevious) { ctrl.previous() }
            PlayCircle(56.dp, Color.White, Color.Black, if (ctrl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { ctrl.toggle() }
            if (canControl) PlayCircle(44.dp, Color.White.copy(alpha = 0.10f), Color.White, Icons.Rounded.SkipNext) { ctrl.next() }
        }
    }
}

/** Pencarian + video rekomendasi. Ketuk video = putar di layar kecil (BUKAN layar penuh); ikon + = masuk antrean. */
@Composable
private fun CinemaPick(ctrl: PlayerController, search: Boolean, onProfile: (String) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var recs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var recLoading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    // rekomendasi: video terkait yang lagi diputar; kalau belum ada, feed "Untukmu" Lexiaa Tube
    val curId = ctrl.current?.takeIf { it.video }?.id
    LaunchedEffect(curId) {
        recLoading = true
        val r = withContext(Dispatchers.IO) {
            runCatching { if (curId != null) YtTube.related(curId) else YtTube.feed(ctx).first }
        }
        recs = r.getOrDefault(emptyList()).take(20).map { it.toSong() }
        recLoading = false
    }

    // cari otomatis setelah berhenti ngetik (bisa judul, channel, atau potongan lirik), tombol cari = langsung
    var submit by remember { mutableIntStateOf(0) }
    var seen by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, submit) {
        val q = query.trim()
        if (q.length < 2) { results = emptyList(); searched = false; failed = false; loading = false; return@LaunchedEffect }
        if (submit == seen) delay(PARTY_SEARCH_DELAY) else seen = submit
        loading = true; failed = false; searched = true
        val r = withContext(Dispatchers.IO) { runCatching { partySearch(q, video = true) } }
        results = r.getOrDefault(emptyList()); failed = r.isFailure; loading = false
    }

    Column {
        if (search) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RoomInput(query, { query = it }, tx("Cari judul, channel, atau lirik")) }
            Spacer(Modifier.width(10.dp))
            RoundIcon(Icons.Rounded.Search) { submit++ }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (searched) tx("Hasil pencarian") else tx("Rekomendasi"),
                color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            if (searched) Text(
                tx("Balik ke rekomendasi"), color = WpMuted, fontSize = 12.sp,
                modifier = Modifier.pressable(0.95f) { searched = false; failed = false; results = emptyList(); query = "" }.padding(8.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        val list = if (searched) results else recs
        when {
            (if (searched) loading else recLoading) -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
            searched && failed -> Text(tx("Gagal nyari. Cek internet lu, lalu coba lagi."), color = WpRed, fontSize = 13.sp)
            list.isEmpty() -> Text(tx("Nggak nemu apa-apa."), color = WpMuted, fontSize = 13.sp)
        }
        list.forEach { s ->
            Row(
                Modifier.fillMaxWidth().pressable(0.98f) { ctrl.playVideo(s) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Art(s, Modifier.width(112.dp).aspectRatio(16f / 9f), RoundedCornerShape(8.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(s.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(s.artist + "  ›", color = WpMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.pressable(0.95f) { onProfile(s.id) }.padding(vertical = 4.dp))
                }
                Box(Modifier.size(40.dp).pressable(0.85f) { ctrl.addToQueue(s) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = WpMuted, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (list.isNotEmpty()) Text(tx("Ketuk video buat muter. Ikon + buat masuk antrean."), color = WpMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
