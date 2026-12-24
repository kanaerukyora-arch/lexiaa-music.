package com.lexiaa.music

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

// =====================================================================================
//  NONTON DRACIN - UI. Komponen kaca Mg* (MangaUi) dipakai ulang biar gayanya sama dengan Anime/Manga.
//  Beranda tetap hidup di bawah layar Detail/Tonton, jadi teks cari + hasil + posisi scroll nggak hilang saat back.
// =====================================================================================

private fun Context.dcActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
private fun dcImg(url: String?): Any? {
    if (url == null) return null
    val ctx = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(ctx).data(url).addHeader("Referer", Dracin.BASE + "/").addHeader("User-Agent", Dracin.UA).build()
    }
}

private class DcHomeState {
    var text by mutableStateOf("")
    var genre by mutableStateOf<String?>(null)
    var genres by mutableStateOf<List<DGenre>>(emptyList())
    var items by mutableStateOf<List<Drama>>(emptyList())
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)
    val grid = LazyGridState()
}

private sealed class DcDest {
    class Detail(val d: Drama) : DcDest()
    class Watch(val d: Drama, val eps: List<DEpisode>, val index: Int) : DcDest()
}

@Composable
fun DracinApp(ctrl: PlayerController, onClose: () -> Unit) {
    val home = remember { DcHomeState() }
    val stack = remember { mutableStateListOf<DcDest>() }
    var full by remember { mutableStateOf(false) }
    fun back() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else onClose() }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        DracinHome(home, onOpen = { stack.add(DcDest.Detail(it)) }, onClose = onClose)
        when (val d = stack.lastOrNull()) {
            is DcDest.Detail -> Box(Modifier.fillMaxSize().background(Bg)) {
                DracinDetail(d.d, onBack = ::back, onWatch = { drama, eps, i -> stack.add(DcDest.Watch(drama, eps, i)) })
            }
            is DcDest.Watch -> Box(Modifier.fillMaxSize().background(Bg)) {
                DracinWatch(d.d, d.eps, d.index, ctrl, full, { full = it }, ::back)
            }
            null -> {}
        }
    }
    BackHandler(stack.isEmpty()) { onClose() }
    BackHandler(stack.isNotEmpty()) { back() }
    BackHandler(full) { full = false } // didaftarkan paling akhir = prioritas tertinggi
}

// ------------------------------------------------------------------ beranda + cari

@Composable
private fun DracinHome(s: DcHomeState, onOpen: (Drama) -> Unit, onClose: () -> Unit) {
    LaunchedEffect(s.text, s.genre, s.reload) {
        s.loading = true; s.error = null
        if (s.text.isNotBlank()) delay(450) // tunggu user selesai ngetik
        try {
            if (s.text.isNotBlank()) s.items = Dracin.search(s.text)
            else {
                val c = Dracin.catalog(s.genre)
                s.items = c.items
                if (s.genre == null && c.genres.isNotEmpty()) s.genres = c.genres
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { s.items = emptyList(); s.error = e.message ?: "Gagal memuat" }
        s.loading = false
    }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = LocalContext.current
    val store = remember { DracinStore.get(ctx) }

    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize().statusBarsPadding(), state = s.grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onClose() }
                    Text(tx("Nonton Dracin"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
                }
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().mgGlass(CircleShape, 0.08f).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = MgMuted, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        if (s.text.isEmpty()) Text(tx("Cari judul drama…"), color = MgMuted, fontSize = 15.sp)
                        BasicTextField(
                            s.text, { s.text = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { s.reload++ }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (s.text.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = MgMuted, modifier = Modifier.size(20.dp).pressable(0.85f) { s.text = "" })
                }
                if (s.text.isBlank() && s.genres.isNotEmpty()) {
                    LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { MgChip(tx("Semua"), s.genre == null) { s.genre = null } }
                        items(s.genres, key = { it.slug }) { g -> MgChip(g.name, s.genre == g.slug) { s.genre = g.slug } }
                    }
                }
                if (s.text.isBlank() && s.genre == null) {
                    DcRow(tx("Lanjut nonton"), store.history, tx("Hapus riwayat"), { store.clearHistory() }, onOpen)
                    DcRow(tx("Tersimpan"), store.saved, null, {}, onOpen)
                }
                Text(
                    tx(if (s.text.isNotBlank()) "Hasil pencarian" else if (s.genre != null) "Genre" else "Terbaru"),
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp)
                )
            }
        }
        when {
            s.loading -> items(9) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
            s.error != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                DcError("Gagal memuat", s.error ?: "", { s.reload++ }, { clip.setText(androidx.compose.ui.text.AnnotatedString(Dracin.dump())) })
            }
            s.items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(tx("Nggak ada hasil."), color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp))
            }
            else -> items(s.items, key = { it.id }) { d -> DcPoster(d) { onOpen(d) } }
        }
    }
}

@Composable
private fun DcRow(title: String, list: List<Drama>, action: String?, onAction: () -> Unit, onOpen: (Drama) -> Unit) {
    if (list.isEmpty()) return
    Row(Modifier.padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = MgMuted, fontSize = 12.sp, modifier = Modifier.pressable(0.95f, onAction))
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { d -> Box(Modifier.width(104.dp)) { DcPoster(d) { onOpen(d) } } }
    }
}

@Composable
private fun DcPoster(d: Drama, onClick: () -> Unit) {
    Column(Modifier.pressable(0.95f, onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.68f).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A))))
        ) {
            if (d.cover != null) AsyncImage(model = dcImg(d.cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Text(d.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun DcError(title: String, msg: String, onRetry: () -> Unit, onCopyLog: () -> Unit) {
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().mgGlass(RoundedCornerShape(24.dp), 0.07f).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(tx(title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(msg, color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable(0.95f, onRetry).clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
            )
            Text(
                tx("Salin log"), color = Color.White, fontSize = 14.sp,
                modifier = Modifier.pressable(0.95f, onCopyLog).mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
            )
        }
    }
}

// ------------------------------------------------------------------ detail

@Composable
private fun DracinDetail(d0: Drama, onBack: () -> Unit, onWatch: (Drama, List<DEpisode>, Int) -> Unit) {
    var detail by remember(d0.id) { mutableStateOf<DDetail?>(null) }
    var err by remember(d0.id) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    LaunchedEffect(d0.id, retry) {
        detail = null; err = null
        try { detail = Dracin.detail(d0.url, d0) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { err = e.message ?: "Gagal memuat detail" }
    }
    val d = detail?.drama ?: d0
    val ctx = LocalContext.current
    val store = remember { DracinStore.get(ctx) }

    LazyVerticalGrid(
        GridCells.Fixed(5), Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 14.dp)) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onBack() }
                Row(Modifier.padding(top = 16.dp)) {
                    Box(
                        Modifier.width(120.dp).aspectRatio(0.68f).clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A))))
                    ) {
                        if (d.cover != null) AsyncImage(model = dcImg(d.cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(d.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        detail?.let { dd ->
                            if (dd.episodes.isNotEmpty()) Text(txf("{n} episode", "n" to dd.episodes.size), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                            if (dd.genres.isNotEmpty()) Text(dd.genres.joinToString(" · ") { it.name }, color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        val eps0 = detail?.episodes.orEmpty()
                        val last = store.progressOf(d.id)?.index?.takeIf { it in eps0.indices }
                        if (eps0.isNotEmpty()) Text(
                            if (last != null) tx("Lanjut") + " " + eps0[last].label else tx("Putar"),
                            color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 14.dp).pressable(0.95f) { onWatch(d, eps0, last ?: 0) }
                                .clip(CircleShape).background(Color.White).padding(horizontal = 26.dp, vertical = 10.dp)
                        )
                        Text(
                            tx(if (store.isSaved(d.id)) "Tersimpan" else "Simpan"), color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 10.dp).pressable(0.95f) { store.toggleSaved(d) }
                                .mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                }
                if (d.intro.isNotBlank()) Text(d.intro, color = Color(0xFFC9CEDB), fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 16.dp))
            }
        }
        when {
            err != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                DcError("Gagal memuat detail", err ?: "", { retry++ }, { clip.setText(androidx.compose.ui.text.AnnotatedString(Dracin.dump())) })
            }
            detail == null -> item(span = { GridItemSpan(maxLineSpan) }) { Skeleton(Modifier.fillMaxWidth().height(120.dp).padding(top = 16.dp), RoundedCornerShape(16.dp)) }
            detail!!.episodes.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(tx("Daftar episode nggak ketemu di halaman ini."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 20.dp))
            }
            else -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(tx("Daftar episode"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                }
                val eps = detail!!.episodes
                items(eps.size, key = { eps[it].url }) { i ->
                    Box(
                        Modifier.aspectRatio(1.15f).pressable(0.94f) { onWatch(d, eps, i) }.mgGlass(RoundedCornerShape(14.dp), 0.06f),
                        contentAlignment = Alignment.Center
                    ) { Text("${i + 1}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ tonton

@Composable
private fun DcWindowEffect(full: Boolean) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            view.context.dcActivity()?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    LaunchedEffect(full) {
        val act = view.context.dcActivity() ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(act.window, view)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) ctl.hide(WindowInsetsCompat.Type.systemBars()) else ctl.show(WindowInsetsCompat.Type.systemBars())
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun DcPlayer(s: DStream, modifier: Modifier, startMs: Long, onPosition: (Long) -> Unit, onEnded: () -> Unit, onFullscreen: () -> Unit, onError: () -> Unit) {
    val ctx = LocalContext.current
    val ended by rememberUpdatedState(onEnded)
    val full by rememberUpdatedState(onFullscreen)
    val failed by rememberUpdatedState(onError)
    val player = remember(s.url) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(Dracin.UA)
            .setDefaultRequestProperties(mapOf("Referer" to Dracin.BASE + "/")).setAllowCrossProtocolRedirects(true)
        val item = MediaItem.Builder().setUri(s.url).apply { if (s.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        // proxy HLS situs (/api/hlsq/...) minta X-API-Key; header ini hanya dikirim ke dracinema.com
        val keyed = androidx.media3.datasource.ResolvingDataSource.Factory(http, androidx.media3.datasource.ResolvingDataSource.Resolver { spec ->
            if (spec.uri.host?.endsWith("dracinema.com") == true) spec.withAdditionalHeaders(mapOf("X-API-Key" to Dracin.API_KEY, "Origin" to Dracin.BASE)) else spec
        })
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(keyed)).build().apply {
            setMediaItem(item, startMs); prepare(); playWhenReady = true
        }
    }
    // catat posisi: tiap 5 detik, dan sekali lagi pas pemutar ditutup
    val position by rememberUpdatedState(onPosition)
    LaunchedEffect(player) { while (true) { delay(5_000); if (player.isPlaying) position(player.currentPosition) } }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended() }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Dracin.note("exoplayer ${error.errorCodeName} url=${s.url}")
                failed()
            }
        }
        player.addListener(l)
        val owner = ctx.dcActivity() as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs); player.removeListener(l); if (player.currentPosition > 0) position(player.currentPosition); player.release() }
    }
    // 25 detik belum siap diputar = anggap link ini mati
    LaunchedEffect(player) { delay(25_000); if (player.playbackState != Player.STATE_READY) { Dracin.note("timeout url=${s.url}"); failed() } }
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                this.player = player
                useController = true
                setShowNextButton(false); setShowPreviousButton(false)
                setFullscreenButtonClickListener { full() }
            }
        },
        modifier = modifier
    )
}

@Composable
private fun DracinWatch(d: Drama, eps: List<DEpisode>, startIndex: Int, ctrl: PlayerController, full: Boolean, setFull: (Boolean) -> Unit, onBack: () -> Unit) {
    var idx by remember { mutableIntStateOf(startIndex.coerceIn(0, eps.lastIndex.coerceAtLeast(0))) }
    val ep = eps[idx]
    var streams by remember(ep.url) { mutableStateOf<List<DStream>?>(null) }
    var err by remember(ep.url) { mutableStateOf<String?>(null) }
    var qi by remember(ep.url) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    val failedUrls = remember(ep.url) { mutableStateListOf<String>() }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    val ctx = LocalContext.current
    val store = remember { DracinStore.get(ctx) }
    // posisi tersimpan episode ini (0 kalau episode lain); dibaca sekali tiap ganti episode
    val resumeAt = remember(idx) { store.progressOf(d.id)?.takeIf { it.index == idx }?.posMs ?: 0L }
    var lastPos by remember(idx) { mutableLongStateOf(resumeAt) }
    LaunchedEffect(idx) { store.setProgress(d, idx, resumeAt) }

    DcWindowEffect(full)
    LaunchedEffect(Unit) { ctrl.player?.pause() } // musik berhenti selama nonton
    DisposableEffect(Unit) { onDispose { setFull(false) } }

    LaunchedEffect(ep.url, retry) {
        streams = null; err = null; qi = 0; failedUrls.clear()
        try { streams = Dracin.stream(ep.url) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { streams = emptyList(); err = e.message ?: "Gagal memuat episode." }
    }
    val list = streams.orEmpty()
    val cur = if (err == null) list.getOrNull(qi) else null

    fun failover() {
        cur?.let { if (it.url !in failedUrls) failedUrls.add(it.url) }
        val next = list.indices.firstOrNull { list[it].url !in failedUrls }
        if (next != null) qi = next else err = "Semua link video gagal diputar."
    }
    fun go(i: Int) { if (i in eps.indices) idx = i }

    val screenH = LocalConfiguration.current.screenHeightDp
    Column(Modifier.fillMaxSize().background(Bg)) {
        Box(
            Modifier.fillMaxWidth().background(Color.Black)
                .then(if (full) Modifier.fillMaxHeight() else Modifier.statusBarsPadding().height((screenH * 0.52f).dp))
        ) {
            when {
                streams == null -> Skeleton(Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                err != null || cur == null -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    DcError("Episode nggak bisa diputar", err ?: "Link video nggak ada.", { retry++ }, { clip.setText(androidx.compose.ui.text.AnnotatedString(Dracin.dump())) })
                }
                else -> key(cur.url) {
                    DcPlayer(
                        cur, Modifier.fillMaxSize(),
                        startMs = lastPos, // ganti kualitas / link cadangan: lanjut dari posisi yang sama
                        onPosition = { p -> if (ep.url == eps[idx].url) { lastPos = p; store.setProgress(d, idx, p) } },
                        onEnded = { if (idx < eps.lastIndex) go(idx + 1) },
                        onFullscreen = { setFull(!full) },
                        onError = { failover() }
                    )
                }
            }
            if (!full) Box(Modifier.align(Alignment.TopStart).padding(10.dp)) { MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 38) { onBack() } }
        }

        if (!full) {
            LazyVerticalGrid(
                GridCells.Fixed(5), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(d.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(ep.label, color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DcStepBtn(Icons.Rounded.SkipPrevious, tx("Sebelumnya"), idx > 0, Modifier.weight(1f)) { go(idx - 1) }
                            DcStepBtn(Icons.Rounded.SkipNext, tx("Berikutnya"), idx < eps.lastIndex, Modifier.weight(1f)) { go(idx + 1) }
                        }
                    }
                }
                if (list.size > 1) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text(tx("Kualitas"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list.size) { i -> MgChip(list[i].label, qi == i && err == null) { err = null; qi = i } }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 22.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tx("Daftar episode"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(txf("{n} episode", "n" to eps.size), color = MgMuted, fontSize = 12.sp)
                    }
                }
                items(eps.size, key = { eps[it].url }) { i ->
                    val on = i == idx
                    Box(
                        Modifier.aspectRatio(1.15f).pressable(0.94f) { go(i) }.mgGlass(RoundedCornerShape(14.dp), 0.06f)
                            .background(if (on) Color.White else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) { Text("${i + 1}", color = if (on) Color.Black else Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun DcStepBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.pressable(0.95f) { if (enabled) onClick() }.mgGlass(CircleShape, 0.10f).padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        val c = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
        Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        Text(label, color = c, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
    }
}
