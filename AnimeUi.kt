package com.lexiaa.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// =====================================================================================
//  NONTON ANIME - UI. Gaya, warna, dan animasi sengaja sama dengan menu Baca Manga
//  (komponen kaca Mg* dipakai ulang).
// =====================================================================================

private suspend fun <T> anTry(block: suspend () -> T): T? =
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

private fun Context.anActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private fun originOf(url: String) = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore("/") + "/"

private fun refOf(a: Anime): String = AnimeHub.byId(a.source)?.base?.let { "$it/" } ?: a.cover?.let { originOf(it) } ?: ""

/** Gambar dari situs anime sering minta header Referer */
@Composable
fun anImg(url: String?, referer: String): Any? {
    if (url == null) return null
    val ctx = LocalContext.current
    return remember(url, referer) {
        ImageRequest.Builder(ctx).data(url).addHeader("Referer", referer.ifBlank { originOf(url) }).addHeader("User-Agent", AnimeHttp.UA).build()
    }
}

@Composable
fun AnCover(a: Anime, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(14.dp)) {
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A))))) {
        if (a.cover != null) AsyncImage(model = anImg(a.cover, refOf(a)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun AnPoster(a: Anime, modifier: Modifier = Modifier, showSource: Boolean = false, onClick: () -> Unit) {
    Column(modifier.pressable(0.96f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            AnCover(a, Modifier.fillMaxSize())
            if (a.latestEp.isNotBlank()) Text(
                a.latestEp, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 8.dp, vertical = 3.dp)
            )
            if (showSource) Text(
                a.sourceName, color = Color.White.copy(alpha = 0.9f), fontSize = 9.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        Text(a.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
    }
}

@Composable
private fun AnSectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onMore != null) MgIcon(Icons.AutoMirrored.Rounded.ArrowForward, 34, onClick = onMore)
    }
}

@Composable
private fun AnError(title: String, msg: String, onRetry: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(24.dp), 0.07f).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(tx(title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(tx(msg), color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Text(
            tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.pressable(0.95f, onRetry).clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
        )
    }
}

/** Ringkasan sumber yang bermasalah (diblokir anti-bot / gagal), biar user tau kenapa daftarnya sepi */
@Composable
private fun SourceStatusNote() {
    val bad = AnimeHub.sources.filter { it.enabled && AnimeHub.status[it.id].let { s -> s == "blocked" || s == "error" } }
    if (bad.isEmpty()) return
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp).fillMaxWidth().mgGlass(RoundedCornerShape(18.dp), 0.06f).padding(14.dp)) {
        Text(tx("Ada sumber yang lagi bermasalah"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        bad.forEach { s ->
            val why = if (AnimeHub.status[s.id] == "blocked") tx("diblokir proteksi anti-bot") else tx("gagal dimuat / situs berubah")
            Text("${s.name} · $why", color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Text(tx("Sumber lain tetap jalan. Matikan sumber bermasalah lewat ikon pengaturan."), color = Color(0xFF6B7285), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

// =====================================================================================
//  ROOT: tumpukan layar anime (menutupi seluruh aplikasi)
// =====================================================================================

class AQuery(val only: String? = null, val heading: String = "")

sealed class ADest {
    data class Browse(val q: AQuery, val search: Boolean = false) : ADest()
    data class Detail(val a: Anime) : ADest()
    data class Watch(val a: Anime, val eps: List<AEpisode>, val index: Int) : ADest()
    object Library : ADest()
}

class ANav(val push: (ADest) -> Unit, val back: () -> Unit)

@Composable
fun AnimeApp(ctrl: PlayerController, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val st = remember { AnimeStore.get(ctx) }
    val stack = remember { mutableStateListOf<ADest>() }
    val nav = remember { ANav(push = { stack.add(it) }, back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else onClose() }) }
    val home = remember { AnimeHomeData() }
    val homeList = rememberLazyListState()
    var watchFull by remember { mutableStateOf(false) }
    LaunchedEffect(st.source, st.enabled.entries.joinToString { "${it.key}${it.value}" }) { home.load(st) }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        AnimatedContent(
            targetState = stack.lastOrNull(),
            transitionSpec = {
                if (Perf.low) fadeIn(tween(90)) togetherWith fadeOut(tween(60))
                else if (targetState == null)
                    fadeIn(tween(220)) togetherWith (slideOutHorizontally(tween(260)) { it / 4 } + fadeOut(tween(200)))
                else
                    (slideInHorizontally(tween(280)) { it / 4 } + fadeIn(tween(260))) togetherWith fadeOut(tween(160))
            },
            modifier = Modifier.fillMaxSize(),
            label = "anime"
        ) { d ->
            when (d) {
                null -> AnimeHome(st, home, homeList, nav, onClose)
                is ADest.Browse -> AnimeBrowse(st, nav, d.q, d.search)
                is ADest.Detail -> AnimeDetail(d.a, st, nav)
                is ADest.Watch -> AnimeWatch(d.a, d.eps, d.index, st, ctrl, watchFull, { watchFull = it }, nav.back)
                ADest.Library -> AnimeLibrary(st, nav)
            }
        }
    }
    BackHandler(stack.isEmpty()) { onClose() }
    BackHandler(stack.isNotEmpty()) { nav.back() }
    BackHandler(watchFull) { watchFull = false } // didaftarkan paling akhir = prioritas tertinggi
}

// =====================================================================================
//  BERANDA ANIME
// =====================================================================================

class AnimeHomeData {
    var key by mutableStateOf("")
    var items by mutableStateOf<List<Anime>?>(null)

    suspend fun load(st: AnimeStore) {
        val k = "${st.source}|" + st.enabled.entries.joinToString { "${it.key}${it.value}" }
        if (k == key && !items.isNullOrEmpty()) return
        key = ""; items = null
        items = anTry { AnimeHub.latest(st.source.ifBlank { null }, 1) } ?: emptyList()
        key = k
    }
}

@Composable
fun AnimeHome(st: AnimeStore, data: AnimeHomeData, listState: LazyListState, nav: ANav, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    val feed = data.items
    val only = st.source.ifBlank { null }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg))) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onClose() }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(tx("Anime"), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(AnimeHub.sources.filter { it.enabled }.joinToString(" · ") { it.name }.ifBlank { tx("Semua sumber mati") }, color = MgMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MgIcon(Icons.Rounded.Search) { nav.push(ADest.Browse(AQuery(only), true)) }
                        MgIcon(Icons.Rounded.Bookmarks) { nav.push(ADest.Library) }
                        MgIcon(Icons.Rounded.Tune) { settings = true }
                    }
                }
            }
            // ---- pilih sumber
            item {
                Spacer(Modifier.height(18.dp))
                Entrance(0) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { MgChip(tx("Semua"), st.source.isBlank()) { st.chooseSource("") } }
                        items(AnimeHub.sources.filter { it.enabled }, key = { it.id }) { s -> MgChip(s.name, st.source == s.id) { st.chooseSource(s.id) } }
                    }
                }
            }
            // ---- hero
            item {
                Spacer(Modifier.height(18.dp))
                Entrance(1) {
                    if (feed == null) Skeleton(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(340.dp), RoundedCornerShape(28.dp))
                    else {
                        val hero = feed.filter { it.cover != null }.take(8)
                        if (hero.isNotEmpty()) AnimeHero(hero) { nav.push(ADest.Detail(it)) }
                        else AnError("Gagal memuat anime", "Sumber nggak bisa dibuka dari aplikasi. Cek internet, atau coba sumber lain.") { scope.launch { data.key = ""; data.load(st) } }
                    }
                }
            }
            item { SourceStatusNote() }
            // ---- lanjut nonton
            if (st.history.isNotEmpty()) {
                item { AnSectionHeader(tx("Lanjut nonton")) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(st.history.take(10), key = { it.id }) { a -> AnContinueCard(a, st) { nav.push(ADest.Detail(a)) } }
                    }
                }
            }
            // ---- update terbaru
            item { AnSectionHeader(tx("Update terbaru")) { nav.push(ADest.Browse(AQuery(only, tx("Update terbaru")))) } }
            item {
                if (feed == null) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(5) { Skeleton(Modifier.fillMaxWidth().height(62.dp), RoundedCornerShape(14.dp)) }
                } else if (feed.isEmpty()) Text(tx("Belum ada update."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                else Entrance(0) {
                    val top = feed.take(8)
                    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f)) {
                        top.forEachIndexed { i, a ->
                            Row(
                                Modifier.fillMaxWidth().pressable(0.99f) { nav.push(ADest.Detail(a)) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnCover(a, Modifier.size(width = 62.dp, height = 44.dp), RoundedCornerShape(10.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(a.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(a.sourceName, color = MgMuted, fontSize = 11.sp, maxLines = 1)
                                }
                                if (a.latestEp.isNotBlank()) Text(a.latestEp, color = Color(0xFFC9CEDB), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                            if (i < top.lastIndex) HorizontalDivider(Modifier.padding(start = 86.dp, end = 12.dp), color = Color.White.copy(alpha = 0.07f))
                        }
                    }
                }
            }
            // ---- baris poster: per sumber (mode Semua) atau sisanya (mode satu sumber)
            if (feed != null && feed.isNotEmpty()) {
                if (only == null) {
                    val groups = feed.groupBy { it.source }
                    AnimeHub.sources.filter { it.enabled && groups[it.id].orEmpty().isNotEmpty() }.forEach { s ->
                        item { AnSectionHeader(s.name) { nav.push(ADest.Browse(AQuery(s.id, s.name))) } }
                        item {
                            Entrance(0) {
                                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(groups[s.id].orEmpty(), key = { it.id }) { a -> AnPoster(a, Modifier.width(118.dp)) { nav.push(ADest.Detail(a)) } }
                                }
                            }
                        }
                    }
                } else if (feed.size > 8) {
                    item { AnSectionHeader(tx("Lainnya")) { nav.push(ADest.Browse(AQuery(only, tx("Lainnya")))) } }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(feed.drop(8), key = { it.id }) { a -> AnPoster(a, Modifier.width(118.dp)) { nav.push(ADest.Detail(a)) } }
                        }
                    }
                }
            }
            item {
                Text(
                    tx("Video diputar langsung dari server sumbernya. Kalau satu sumber nggak jalan, coba sumber lain."), color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
    if (settings) AnimeSettingsDialog(st) { settings = false }
}

@Composable
private fun AnContinueCard(a: Anime, st: AnimeStore, onClick: () -> Unit) {
    val p = st.progressOf(a.id)
    Row(
        Modifier.width(270.dp).pressable(0.97f, onClick).mgGlass(RoundedCornerShape(20.dp), 0.07f).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnCover(a, Modifier.size(width = 56.dp, height = 80.dp), RoundedCornerShape(12.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (p != null) {
                Text(p.label + (if (p.durMs > 0) " · " + (p.posMs / 60000) + "/" + (p.durMs / 60000) + " mnt" else ""), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                    val f = if (p.durMs > 0) (p.posMs.toFloat() / p.durMs).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}

@Composable
private fun AnimeHero(list: List<Anime>, onOpen: (Anime) -> Unit) {
    val pager = rememberPagerState(pageCount = { list.size })
    LaunchedEffect(list) {
        if (Perf.low || list.size < 2) return@LaunchedEffect
        while (true) {
            delay(5500)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % list.size)
        }
    }
    Column {
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 20.dp), pageSpacing = 12.dp, modifier = Modifier.fillMaxWidth()) { i ->
            val off = (pager.currentPage - i) + pager.currentPageOffsetFraction
            val al = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.35f
            AnHeroCard(list[i], i, list.size, Modifier.graphicsLayer { alpha = al; val s = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.05f; scaleX = s; scaleY = s }) { onOpen(list[i]) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            repeat(list.size) { i ->
                val sel = pager.currentPage == i
                val w by animateDpAsState(if (sel) 18.dp else 6.dp, tween(220), label = "dot")
                Box(Modifier.padding(horizontal = 2.5.dp).height(6.dp).width(w).clip(CircleShape).background(if (sel) Color.White else Color.White.copy(alpha = 0.25f)))
            }
        }
    }
}

@Composable
private fun AnHeroCard(a: Anime, index: Int, total: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().height(340.dp).pressable(0.985f, onClick).clip(shape).background(Tile)) {
        if (a.cover != null) {
            AsyncImage(
                model = anImg(a.cover, refOf(a)), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (Perf.low) Modifier else Modifier.blur(26.dp, BlurredEdgeTreatment.Unbounded))
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x44000000), 0.5f to Color(0x66080B14), 1f to Color(0xEE0B0E17))))
        Text(
            a.sourceName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 12.dp, vertical = 5.dp)
        )
        Text(
            "${index + 1}/$total", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 12.dp, vertical = 5.dp)
        )
        Row(
            Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.10f).padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            AnCover(a, Modifier.size(width = 92.dp, height = 134.dp), RoundedCornerShape(14.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(a.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
                if (a.latestEp.isNotBlank()) Text(tx("Terbaru") + " · " + a.latestEp, color = Color(0xFFC9CEDB), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Row(
                    Modifier.padding(top = 14.dp).pressable(0.95f, onClick).clip(CircleShape).background(Color.White).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    Text(tx("Tonton"), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

// =====================================================================================
//  JELAJAH / CARI (grid, scroll tak terbatas)
// =====================================================================================

@Composable
fun AnimeBrowse(st: AnimeStore, nav: ANav, start: AQuery, searchMode: Boolean) {
    var text by remember { mutableStateOf("") }
    val res = remember { mutableStateListOf<Anime>() }
    var page by remember { mutableIntStateOf(1) }
    var end by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(false) }
    var loadKey by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    val idle = searchMode && text.isBlank()

    suspend fun fetch(p: Int): List<Anime>? = anTry {
        if (searchMode) AnimeHub.search(start.only, text.trim(), p) else AnimeHub.latest(start.only, p)
    }

    LaunchedEffect(text, loadKey) {
        if (idle) { res.clear(); page = 1; end = false; err = false; busy = false; return@LaunchedEffect }
        busy = true; err = false; end = false; page = 1
        if (searchMode) delay(600)
        val r = fetch(1)
        res.clear()
        if (r == null) err = true else { res.addAll(r); if (r.isEmpty()) end = true }
        busy = false
    }
    val nearEnd by remember { derivedStateOf { val l = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0; res.isNotEmpty() && l >= res.size - 6 } }
    LaunchedEffect(nearEnd, res.size) {
        if (nearEnd && !busy && !end && !idle) {
            busy = true
            val r = fetch(page + 1)
            if (r == null) err = true
            else {
                val fresh = r.filter { n -> res.none { it.id == n.id } }
                if (fresh.isEmpty()) end = true else { res.addAll(fresh); page += 1 }
            }
            busy = false
        }
    }
    if (searchMode) LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.3f to Bg, 1f to Bg)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
            if (searchMode) {
                Row(
                    Modifier.weight(1f).padding(start = 12.dp).height(44.dp).mgGlass(CircleShape, 0.08f).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = MgMuted, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        if (text.isEmpty()) Text(tx("Cari judul anime…"), color = MgMuted, fontSize = 15.sp, maxLines = 1)
                        BasicTextField(
                            value = text, onValueChange = { text = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { fm.clearFocus(); loadKey++ }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        )
                    }
                    if (text.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = MgMuted, modifier = Modifier.size(20.dp).pressable(0.8f) { text = "" })
                }
            } else {
                Text(start.heading, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
            }
        }
        when {
            idle -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 120.dp)) {
                    Icon(Icons.Rounded.Movie, null, tint = Color.White.copy(alpha = 0.25f), modifier = Modifier.size(56.dp))
                    Text(tx("Ketik judul buat mulai nyari"), color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                }
            }
            res.isEmpty() && busy -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
            }
            res.isEmpty() && err -> Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { AnError("Gagal memuat anime", "Cek internet lu dulu, lalu coba lagi.") { loadKey++ } }
            res.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 120.dp)) {
                    Text(tx("Nggak ada hasil"), color = MgMuted, fontSize = 14.sp)
                    SourceStatusNote()
                }
            }
            else -> LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(), state = grid,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(res, key = { it.id }) { a -> AnPoster(a, Modifier.fillMaxWidth(), start.only == null) { nav.push(ADest.Detail(a)) } }
            }
        }
    }
}

// =====================================================================================
//  DETAIL ANIME
// =====================================================================================

@Composable
fun AnimeDetail(a0: Anime, st: AnimeStore, nav: ANav) {
    var a by remember { mutableStateOf(a0) }
    var eps by remember { mutableStateOf<List<AEpisode>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var desc by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(a0.id) { anTry { AnimeHub.detail(a0) }?.let { a = it } }
    LaunchedEffect(a0.id, retry) {
        loading = true; err = null; eps = emptyList()
        try { eps = AnimeHub.episodes(a0) }
        catch (e: CancellationException) { throw e }
        catch (e: AnimeBlockedException) { err = "Sumber ini diblokir proteksi anti-bot, jadi nggak bisa dibuka dari aplikasi. Coba sumber lain." }
        catch (e: Exception) { err = "Gagal memuat daftar episode." }
        loading = false
    }

    val prog = st.progressOf(a.id)
    val resumeIdx = prog?.let { p -> eps.indexOfFirst { it.url == p.epUrl } }?.takeIf { it >= 0 }
    val startIdx = resumeIdx ?: 0
    val shown = remember(eps, newestFirst) { if (newestFirst) eps.asReversed() else eps }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item {
                Box(Modifier.fillMaxWidth()) {
                    if (a.cover != null) AsyncImage(
                        model = anImg(a.cover, refOf(a)), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                            .then(if (Perf.low) Modifier else Modifier.blur(30.dp, BlurredEdgeTreatment.Unbounded))
                    )
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.6f to Color(0xAA0B0E17), 1f to Bg)))
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 22.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
                            Spacer(Modifier.weight(1f))
                            MgIcon(if (st.isSaved(a.id)) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { st.toggleSaved(a) }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            AnCover(a, Modifier.size(width = 124.dp, height = 182.dp), RoundedCornerShape(18.dp))
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(a.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MgTag(a.sourceName)
                                    if (a.status.isNotBlank()) MgTag(a.status)
                                }
                                if (a.score.isNotBlank()) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC857), modifier = Modifier.size(16.dp))
                                    Text(a.score, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
            item {
                val can = eps.isNotEmpty()
                val label = when {
                    resumeIdx != null -> tx("Lanjut") + " " + eps[resumeIdx].label
                    can -> tx("Mulai nonton") + " " + eps[0].label
                    loading -> tx("Memuat episode…")
                    else -> tx("Belum ada episode")
                }
                Row(
                    Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(50.dp).pressable(0.97f) { if (can) nav.push(ADest.Watch(a, eps, startIdx)) }
                        .clip(CircleShape).background(if (can) Color.White else Color.White.copy(alpha = 0.18f)),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = if (can) Color.Black else MgMuted, modifier = Modifier.size(22.dp))
                    Text(label, color = if (can) Color.Black else MgMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            }
            if (a.desc.isNotBlank()) item {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp).fillMaxWidth().animateContentSize(tween(200))) {
                    Text(a.desc, color = Color(0xFFC9CEDB), fontSize = 14.sp, lineHeight = 21.sp, maxLines = if (desc) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                    if (a.desc.length > 180) Text(
                        tx(if (desc) "Tutup" else "Selengkapnya"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { desc = !desc }.padding(top = 8.dp)
                    )
                }
            }
            if (a.tags.isNotEmpty()) item {
                Spacer(Modifier.height(16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(a.tags) { t -> MgTag(t) }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Episode"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(if (eps.isEmpty()) a.sourceName else txf("{n} episode", "n" to eps.size) + " · " + a.sourceName, color = MgMuted, fontSize = 12.sp)
                    }
                    if (eps.size > 1) MgIcon(Icons.Rounded.SwapVert, 38) { newestFirst = !newestFirst }
                }
            }
            if (loading && eps.isEmpty()) items(6) {
                Skeleton(Modifier.padding(horizontal = 20.dp, vertical = 5.dp).fillMaxWidth().height(54.dp), RoundedCornerShape(14.dp))
            }
            if (!loading && eps.isEmpty()) item {
                Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(20.dp), 0.06f).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tx(err ?: "Belum ada episode."), color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Text(
                        tx("Coba lagi"), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp).pressable(0.95f) { retry++ }.clip(CircleShape).background(Color.White).padding(horizontal = 20.dp, vertical = 9.dp)
                    )
                }
            }
            items(shown, key = { it.url }) { e ->
                val idx = eps.indexOfFirst { it.url == e.url }
                val seen = st.isWatched(e.url)
                val cur = prog != null && prog.epUrl == e.url
                Row(Modifier.fillMaxWidth().pressable(0.985f) { nav.push(ADest.Watch(a, eps, idx.coerceAtLeast(0))) }.padding(horizontal = 20.dp, vertical = 5.dp)) {
                    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(14.dp), 0.05f).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                e.label + (if (e.title.isNotBlank()) " · " + e.title else ""),
                                color = if (seen) MgMuted else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            if (e.date.isNotBlank()) Text(e.date, color = Color(0xFF6B7285), fontSize = 11.sp, maxLines = 1)
                        }
                        if (cur && !seen) Text(tx("Lanjut"), color = MgBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        else if (seen) Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF3DD68C).copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================================
//  PEMUTAR
// =====================================================================================

/** Layar tetap nyala; mode layar penuh = landscape + bar sistem disembunyikan */
@Composable
private fun AnWindowEffect(full: Boolean) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            val act = view.context.anActivity()
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    LaunchedEffect(full) {
        val act = view.context.anActivity() ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(act.window, view)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; ctl.hide(WindowInsetsCompat.Type.systemBars()) }
        else { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; ctl.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Link langsung (.m3u8 / .mp4) lewat ExoPlayer */
@OptIn(UnstableApi::class)
@Composable
private fun AnDirectPlayer(
    url: String, referer: String, startMs: Long, modifier: Modifier,
    onTick: (Long, Long) -> Unit, onEnded: () -> Unit, onFullscreen: () -> Unit
) {
    val ctx = LocalContext.current
    val tick by rememberUpdatedState(onTick)
    val ended by rememberUpdatedState(onEnded)
    val full by rememberUpdatedState(onFullscreen)
    val player = remember(url) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(AnimeHttp.UA)
            .setDefaultRequestProperties(mapOf("Referer" to referer)).setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
            setMediaItem(MediaItem.fromUri(url)); prepare()
            if (startMs > 0) seekTo(startMs)
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended() } }
        player.addListener(l)
        val owner = ctx.anActivity() as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            if (player.duration > 0) tick(player.currentPosition, player.duration)
            player.removeListener(l); player.release()
        }
    }
    LaunchedEffect(player) { while (true) { delay(5000); if (player.duration > 0) tick(player.currentPosition, player.duration) } }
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

/** Halaman embed (iframe dari host pihak ketiga) lewat WebView. Navigasi keluar dari host embed karena klik (iklan) diblokir. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AnEmbedPlayer(url: String, referer: String, modifier: Modifier, onCustomView: (View?, WebChromeClient.CustomViewCallback?) -> Unit) {
    val host = remember(url) { Uri.parse(url).host.orEmpty() }
    val cb by rememberUpdatedState(onCustomView)
    key(url) {
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    setBackgroundColor(Color.Black.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.userAgentString = AnimeHttp.UA
                    settings.setSupportMultipleWindows(false)
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val h = request?.url?.host.orEmpty()
                            return request != null && request.isForMainFrame && request.hasGesture() && h != host
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) { cb(view, callback) }
                        override fun onHideCustomView() { cb(null, null) }
                    }
                    loadUrl(url, mapOf("Referer" to referer))
                }
            },
            modifier = modifier,
            onRelease = { it.stopLoading(); it.destroy() }
        )
    }
}

@Composable
fun AnimeWatch(a: Anime, eps: List<AEpisode>, startIndex: Int, st: AnimeStore, ctrl: PlayerController, full: Boolean, setFull: (Boolean) -> Unit, onBack: () -> Unit) {
    var idx by remember { mutableIntStateOf(startIndex.coerceIn(0, eps.lastIndex.coerceAtLeast(0))) }
    val ep = eps[idx]
    var streams by remember(ep.url) { mutableStateOf<List<AStream>?>(null) }
    var errMsg by remember(ep.url) { mutableStateOf<String?>(null) }
    var sel by remember(ep.url) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
    val ref = refOf(a)

    AnWindowEffect(full)
    LaunchedEffect(Unit) { ctrl.player?.pause() } // musik berhenti selama nonton
    DisposableEffect(Unit) { onDispose { setFull(false) } }
    LaunchedEffect(full) { if (!full) custom?.let { runCatching { it.second.onCustomViewHidden() }; custom = null } }

    val resume = remember(ep.url) { st.progressOf(a.id)?.takeIf { it.epUrl == ep.url && it.durMs > 0 && it.posMs < it.durMs * 0.92 }?.posMs ?: 0L }

    LaunchedEffect(ep.url, retry) {
        streams = null; errMsg = null; sel = 0
        try {
            val r = AnimeHub.streams(ep, a)
            streams = r
            if (r.isEmpty()) errMsg = "Nggak nemu pemutar di halaman episode ini. Coba sumber lain."
        } catch (e: CancellationException) { throw e }
        catch (e: AnimeBlockedException) { streams = emptyList(); errMsg = "Sumber ini diblokir proteksi anti-bot, jadi nggak bisa dibuka dari aplikasi. Coba sumber lain." }
        catch (e: Exception) { streams = emptyList(); errMsg = "Gagal memuat episode. Coba lagi atau pilih sumber lain." }
        st.saveProgress(a, ep, resume, 0L)
    }
    // pemutar embed nggak ngasih posisi: tandai "ditonton" setelah 3 menit
    LaunchedEffect(ep.url, streams, sel) {
        val s = streams?.getOrNull(sel)
        if (s != null && !s.direct) { delay(180_000); st.markWatched(ep.url) }
    }

    fun go(i: Int) { if (i in eps.indices) idx = i }

    Column(Modifier.fillMaxSize().background(Bg)) {
        Box(
            Modifier.fillMaxWidth().background(Color.Black)
                .then(if (full) Modifier.fillMaxHeight() else Modifier.statusBarsPadding().aspectRatio(16f / 9f))
        ) {
            val s = streams?.getOrNull(sel)
            when {
                streams == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Skeleton(Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                }
                s == null -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = MgMuted, modifier = Modifier.size(34.dp))
                    Text(tx(errMsg ?: "Nggak ada server."), color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        tx("Coba lagi"), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp).pressable(0.95f) { retry++ }.clip(CircleShape).background(Color.White).padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
                s.direct -> key(s.url) {
                    AnDirectPlayer(
                        s.url, ref, resume, Modifier.fillMaxSize(),
                        onTick = { pos, dur ->
                            st.saveProgress(a, ep, pos, dur)
                            if (dur > 0 && pos > dur * 0.9) st.markWatched(ep.url)
                        },
                        onEnded = {
                            st.markWatched(ep.url)
                            if (st.autoNext && idx < eps.lastIndex) go(idx + 1)
                        },
                        onFullscreen = { setFull(!full) }
                    )
                }
                else -> AnEmbedPlayer(s.url, ref, Modifier.fillMaxSize()) { v, c ->
                    if (v != null && c != null) { custom = v to c; setFull(true) } else if (custom != null) { custom = null; setFull(false) }
                }
            }
            custom?.let { (v, _) -> AndroidView(factory = { v }, modifier = Modifier.fillMaxSize().background(Color.Black)) }
            // tombol atas: kembali & layar penuh
            if (!full) {
                Box(Modifier.align(Alignment.TopStart).padding(10.dp)) { MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 38) { onBack() } }
            }
            if (streams?.getOrNull(sel)?.direct != true && streams?.getOrNull(sel) != null) {
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)) { MgIcon(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, 38) { setFull(!full) } }
            }
        }

        if (!full) {
            LazyVerticalGrid(
                GridCells.Fixed(5), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(a.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(ep.label + (if (ep.title.isNotBlank()) " · " + ep.title else "") + " · " + a.sourceName, color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AnStepBtn(Icons.Rounded.SkipPrevious, tx("Sebelumnya"), idx > 0, Modifier.weight(1f)) { go(idx - 1) }
                            AnStepBtn(Icons.Rounded.SkipNext, tx("Berikutnya"), idx < eps.lastIndex, Modifier.weight(1f)) { go(idx + 1) }
                        }
                    }
                }
                val list = streams.orEmpty()
                if (list.size > 1) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text(tx("Server"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list.size) { i -> MgChip(list[i].label + if (list[i].direct) "" else " ↗", sel == i) { sel = i } }
                        }
                        Text(tx("Kalau satu server nggak mau jalan, coba server lain."), color = Color(0xFF6B7285), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 22.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tx("Daftar episode"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(txf("{n} episode", "n" to eps.size), color = MgMuted, fontSize = 12.sp)
                    }
                }
                items(eps.size, key = { eps[it].url }) { i ->
                    val e = eps[i]
                    val cur = i == idx
                    val seen = st.isWatched(e.url)
                    val bg by animateColorAsState(if (cur) Color.White else Color.Transparent, tween(180), label = "epc")
                    Box(
                        Modifier.aspectRatio(1.15f).pressable(0.94f) { go(i) }.mgGlass(RoundedCornerShape(14.dp), 0.06f).background(bg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            e.num.ifBlank { (i + 1).toString() }, color = if (cur) Color.Black else if (seen) MgMuted else Color.White,
                            fontSize = 14.sp, fontWeight = if (cur) FontWeight.Bold else FontWeight.Medium, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnStepBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).then(if (enabled) Modifier.pressable(0.96f, onClick) else Modifier).mgGlass(CircleShape, 0.08f),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        val c = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
        Icon(icon, null, tint = c, modifier = Modifier.size(20.dp))
        Text(label, color = c, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))
    }
}

// =====================================================================================
//  PUSTAKA: tersimpan & riwayat
// =====================================================================================

@Composable
fun AnimeLibrary(st: AnimeStore, nav: ANav) {
    var tab by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val list = if (tab == 0) st.library.toList() else st.history.toList()

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.3f to Bg, 1f to Bg)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
            Text(tx("Pustaka anime"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
            if (tab == 1 && list.isNotEmpty()) MgIcon(Icons.Rounded.DeleteOutline) { confirm = true }
        }
        Box(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) { MgSegment(listOf("Tersimpan", "Riwayat"), tab) { tab = it } }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 120.dp, start = 40.dp, end = 40.dp)) {
                    Icon(if (tab == 0) Icons.Rounded.BookmarkBorder else Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.25f), modifier = Modifier.size(52.dp))
                    Text(
                        tx(if (tab == 0) "Belum ada anime tersimpan. Buka satu anime lalu ketuk ikon simpan." else "Belum ada riwayat nonton."),
                        color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp), lineHeight = 20.sp
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(list, key = { it.id }) { a ->
                    Column {
                        AnPoster(a, Modifier.fillMaxWidth()) { nav.push(ADest.Detail(a)) }
                        val p = st.progressOf(a.id)
                        if (p != null) Text(p.label, color = MgMuted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog(tx("Hapus riwayat nonton?"), tx("Daftar riwayat anime bakal dikosongin. Anime tersimpan nggak ikut kehapus."), tx("Hapus"),
        { st.clearHistory(); confirm = false }, { confirm = false })
}

// =====================================================================================
//  PENGATURAN
// =====================================================================================

@Composable
fun AnimeSettingsDialog(st: AnimeStore, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 600.dp)
                .clip(RoundedCornerShape(28.dp)).background(Color(0xF2121828))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f))), RoundedCornerShape(28.dp))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tx("Pengaturan anime"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                MgIcon(Icons.Rounded.Close, 36, onClick = onDismiss)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp)) {
                Text(tx("Sumber"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.05f)) {
                    AnimeHub.sources.forEachIndexed { i, s ->
                        val on = st.enabled[s.id] ?: true
                        val status = AnimeHub.status[s.id]
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    s.hosts.first() + when (status) { "ok" -> " · " + tx("jalan"); "blocked" -> " · " + tx("diblokir anti-bot"); "error" -> " · " + tx("gagal dimuat"); else -> "" },
                                    color = when (status) { "ok" -> Color(0xFF3DD68C); "blocked", "error" -> Color(0xFFFF8A65); else -> MgMuted }, fontSize = 12.sp
                                )
                            }
                            LexSwitch(on) { st.setEnabled(s.id, it) }
                        }
                        if (i < AnimeHub.sources.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color.White.copy(alpha = 0.06f))
                    }
                }
                Text(tx("Domain situs sering ganti. Kalau sumber kosong terus, kemungkinan domainnya pindah atau situsnya mengubah tampilan."), color = MgMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Putar episode berikutnya otomatis"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Berlaku untuk server video langsung"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(st.autoNext) { st.chooseAutoNext(it) }
                }
            }
        }
    }
}
