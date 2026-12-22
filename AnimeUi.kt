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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// =====================================================================================
//  NONTON ANIME - UI. Gaya, warna, dan animasi sengaja sama dengan menu Baca Manga
//  (komponen kaca Mg* dipakai ulang).
// =====================================================================================

internal suspend fun <T> anTry(block: suspend () -> T): T? =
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
fun AnPoster(a: Anime, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    Column(modifier.pressable(0.96f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            AnCover(a, Modifier.fillMaxSize())
            val tag = badge ?: a.latestEp.ifBlank { if (a.source == JikanSource.ID) a.tags.firstOrNull().orEmpty() else "" }
            if (tag.isNotBlank()) Text(
                tag, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(a.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
    }
}

@Composable
internal fun AnSectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onMore != null) MgIcon(Icons.AutoMirrored.Rounded.ArrowForward, 34, onClick = onMore)
    }
}

@Composable
internal fun AnError(title: String, msg: String, onRetry: () -> Unit) {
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

/** Catatan umum kalau ada sumber yang bermasalah (tanpa nama sumber) */
@Composable
private fun SourceStatusNote() {
    val bad = AnimeHub.sources.count { it.enabled && AnimeHub.status[it.id].let { s -> s == "blocked" || s == "error" } }
    if (bad == 0) return
    Text(
        tx("Sebagian sumber lagi nggak bisa dibuka, daftar mungkin lebih sedikit."), color = Color(0xFF6B7285), fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)
    )
}

// =====================================================================================
//  ROOT: tumpukan layar anime (menutupi seluruh aplikasi)
// =====================================================================================

class AQuery(val only: String? = null, val heading: String = "", val genre: String? = null, val nsfw: Boolean = false, val feed: String? = null) // feed = daftar Jikan (pop | season)

/**
 * State halaman Jelajah/Cari. Disimpan di ADest.Browse (bukan di dalam composable) supaya waktu kita buka
 * detail lalu tekan back, teks pencarian, hasil, dan posisi scroll-nya tetap ada.
 */
class ABrowseState {
    var text by mutableStateOf("")
    val res = mutableStateListOf<Anime>()
    var page by mutableIntStateOf(1)
    var end by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var err by mutableStateOf(false)
    var loadKey by mutableIntStateOf(0)
    var sig: String? = null          // "teks|loadKey" yang hasilnya sudah termuat di res
    var focused = false              // keyboard cukup dibuka sekali, jangan muncul lagi pas balik dari detail
    val sugg = mutableStateListOf<Anime>() // cover rekomendasi waktu kolom cari masih kosong
    var suggBusy by mutableStateOf(false)
    val grid = LazyGridState()
    val suggGrid = LazyGridState()
}

sealed class ADest {
    data class Browse(val q: AQuery, val search: Boolean = false, val s: ABrowseState = ABrowseState()) : ADest()
    data class Detail(val a: Anime) : ADest()
    data class Watch(val a: Anime, val eps: List<AEpisode>, val index: Int) : ADest()
    object Library : ADest()
    data class Neko(val s: NekoHomeState = NekoHomeState()) : ADest()
    data class NekoList(val s: NekoState) : ADest() // daftar penuh NekoPoi (grid, scroll tak terbatas)
}

class ANav(val push: (ADest) -> Unit, val back: () -> Unit)

@Composable
fun AnimeApp(ctrl: PlayerController, initialSearch: String? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val st = remember { AnimeStore.get(ctx) }
    val stack = remember { mutableStateListOf<ADest>() }
    val nav = remember { ANav(push = { stack.add(it) }, back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else onClose() }) }
    val home = remember { AnimeHomeData() }
    val homeList = rememberLazyListState()
    var watchFull by remember { mutableStateOf(false) }
    // dari tombol Lexiaa AI: langsung buka halaman Cari dengan judul itu
    LaunchedEffect(initialSearch) {
        val q = initialSearch?.trim().orEmpty()
        if (q.isNotEmpty() && stack.isEmpty()) stack.add(ADest.Browse(AQuery(null), true, ABrowseState().also { it.text = q; it.focused = true }))
    }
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
                is ADest.Browse -> AnimeBrowse(st, nav, d.q, d.search, d.s)
                is ADest.Detail -> AnimeDetail(d.a, st, nav)
                is ADest.Watch -> AnimeWatch(d.a, d.eps, d.index, st, ctrl, watchFull, { watchFull = it }, nav.back)
                ADest.Library -> AnimeLibrary(st, nav)
                is ADest.Neko -> NekoHome(nav, d.s)
                is ADest.NekoList -> NekoListing(nav, d.s)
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
    var items by mutableStateOf<List<Anime>?>(null)   // update terbaru dari sumber nonton (ada nomor episode)
    var hero by mutableStateOf<List<Anime>?>(null)    // null = Jikan belum jawab; kosong = gagal (pakai items)
    val rows = mutableStateMapOf<String, List<Anime>>() // pop | season | rand (katalog musim ini dari Jikan)

    private val coverMap = HashMap<String, String>() // titleKey -> cover dari Jikan

    private fun enrich(list: List<Anime>) {
        list.forEach { a -> a.cover?.let { c -> coverMap.putIfAbsent(titleKey(a.title), c); if (a.altTitle.isNotBlank()) coverMap.putIfAbsent(titleKey(a.altTitle), c) } }
        items?.let { items = withCovers(it) }
    }

    /** kartu sumber nonton tanpa sampul dipinjami sampul Jikan (judul sama); yang lagi tayang (ada di Jikan) naik ke atas */
    private fun withCovers(l: List<Anime>): List<Anime> {
        if (coverMap.isEmpty()) return l
        val filled = l.map { a -> if (a.cover == null) coverMap[titleKey(a.title)]?.let { a.copy(cover = it) } ?: a else a }
        return filled.sortedBy { a -> if (coverMap.containsKey(titleKey(a.title))) 0 else 1 }
    }

    suspend fun load(st: AnimeStore) {
        val k = "${st.source}|" + st.enabled.entries.joinToString { "${it.key}${it.value}" }
        if (k == key && !items.isNullOrEmpty() && !rows["pop"].isNullOrEmpty()) return
        if (items != null && items!!.isEmpty()) AnimeHub.resetHealth() // "Coba lagi" habis gagal: semua sumber dicoba lagi
        key = ""; items = null; hero = null; rows.clear()
        // cache dulu (langsung muncul), baru segarkan di belakang; kalau yang baru lebih sedikit, pakai yang lama
        val cached = AnimeHub.peekLatest(null, 1)
        if (cached.isNotEmpty()) items = cached
        coroutineScope {
            launch {
                // Jikan dibatasi 3 request/detik -> berurutan, tiap langkah berdiri sendiri (satu gagal nggak menahan yang lain)
                suspend fun feed(id: String): List<Anime> {
                    repeat(2) { val r = anTry { withTimeoutOrNull(15_000L) { Jikan.list(id) } }.orEmpty(); if (r.isNotEmpty()) return r; delay(800) }
                    return emptyList()
                }
                val pop = feed("pop")
                hero = pop.filter { it.cover != null }.take(6)
                rows["pop"] = pop
                enrich(pop)
                val season = feed("season"); rows["season"] = season; enrich(season)
                val top = feed("top"); rows["top"] = top; enrich(top)
                val movie = feed("movie"); rows["movie"] = movie
                val prev = feed("prev")
                val used = (pop + season + top).map { it.id }.toSet()
                rows["rand"] = (season + prev + movie).distinctBy { it.id }.filter { it.id !in used }.shuffled().take(20)
                enrich(rows["rand"].orEmpty())
            }
            launch {
                // batas waktu: kalau ada scraper yang nyangkut, beranda nggak "memuat terus"
                val fresh = anTry { withTimeoutOrNull(20_000L) { AnimeHub.latest(null, 1) } }.orEmpty()
                items = (if (fresh.size >= cached.size / 2 || cached.isEmpty()) fresh else cached).let { withCovers(it) }
            }
        }
        key = k
    }
}

@Composable
fun AnimeHome(st: AnimeStore, data: AnimeHomeData, listState: LazyListState, nav: ANav, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    val feed = data.items
    val only: String? = null // semua sumber digabung
    var nsfwAsk by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg))) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onClose() }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("Lexianime", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(tx("Sub Indo · update tiap hari"), color = MgMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MgIcon(Icons.Rounded.Search) { nav.push(ADest.Browse(AQuery(only), true)) }
                        MgIcon(Icons.Rounded.Bookmarks) { nav.push(ADest.Library) }
                        MgIcon(Icons.Rounded.Tune) { settings = true }
                    }
                }
            }
            item { Spacer(Modifier.height(18.dp)) }
            // ---- hero
            item {
                Spacer(Modifier.height(18.dp))
                Entrance(1) {
                    val jh = data.hero
                    val hero: List<Anime>? = when {
                        jh == null -> null                                                  // Jikan belum jawab
                        jh.isNotEmpty() -> jh
                        else -> feed?.filter { it.cover != null }?.take(6)                 // Jikan gagal: pakai dari sumber nonton
                    }
                    if (hero == null) Skeleton(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(340.dp), RoundedCornerShape(28.dp))
                    else {
                        if (hero.isNotEmpty()) AnimeHero(hero) { nav.push(ADest.Detail(it)) }
                        else AnError("Gagal memuat anime", "Sumber nggak bisa dibuka dari aplikasi. Cek internet, atau coba sumber lain.") { scope.launch { data.key = ""; data.load(st) } }
                    }
                }
            }
            item { SourceStatusNote() }
            // ---- genre (+ NSFW khusus sumber 18+)
            item {
                AnSectionHeader(tx("Genre"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AnimeGenres.list.size) { i ->
                        val (slug, label) = AnimeGenres.list[i]
                        MgChip(label, false) { nav.push(ADest.Browse(AQuery(null, label, genre = slug))) }
                    }
                    item {
                        MgChip("NSFW 18+", false) {
                            if (st.nsfwOk) nav.push(ADest.Neko()) else nsfwAsk = true
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
            // ---- lanjut nonton
            if (st.history.isNotEmpty()) {
                item { AnSectionHeader(tx("Lanjut nonton")) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(st.history.take(10), key = { it.id }) { a -> AnContinueCard(a, st) { nav.push(ADest.Detail(a)) } }
                    }
                }
            }
            // ---- update terbaru (dari sumber nonton: ada nomor episode)
            item { AnSectionHeader(tx("Update terbaru")) { nav.push(ADest.Browse(AQuery(only, tx("Update terbaru")))) } }
            item {
                if (feed == null) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(5) { Skeleton(Modifier.fillMaxWidth().height(62.dp), RoundedCornerShape(14.dp)) }
                } else if (feed.isEmpty()) Text(tx("Belum ada update."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                else Entrance(0) {
                    val top = feed.filter { it.latestEp.isNotBlank() }.ifEmpty { feed }.take(8)
                    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f)) {
                        top.forEachIndexed { i, a ->
                            Row(
                                Modifier.fillMaxWidth().pressable(0.99f) { nav.push(ADest.Detail(a)) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnCover(a, Modifier.size(width = 44.dp, height = 62.dp), RoundedCornerShape(10.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(a.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (a.latestEp.isNotBlank()) Text(a.latestEp, color = Color(0xFFC9CEDB), fontSize = 12.sp, maxLines = 1)
                                    Text(a.sourceName, color = MgMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (i < top.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 12.dp), color = Color.White.copy(alpha = 0.07f))
                        }
                    }
                }
            }
            // ---- poster update terbaru (pakai sampul, badge episode)
            val posters = feed?.filter { it.cover != null }?.take(20).orEmpty()
            if (posters.size >= 4) {
                item(key = "row_latest") {
                    Entrance(0) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(posters, key = { it.id }) { a -> AnPoster(a, Modifier.width(118.dp), badge = a.latestEp.ifBlank { null }) { nav.push(ADest.Detail(a)) } }
                        }
                    }
                }
            }
            // ---- baris poster (sama seperti beranda manga): Populer, Musim ini, Rating tertinggi, Film, Acak buat lu
            val rowDefs = listOf(
                Triple("pop", tx("Populer"), "pop"),
                Triple("season", tx("Musim ini"), "season"),
                Triple("top", tx("Rating tertinggi"), "top"),
                Triple("movie", tx("Film"), "movie"),
                Triple("rand", tx("Acak buat lu"), null as String?)
            )
            rowDefs.forEach { (rk, title, feedId) ->
                val list = data.rows[rk]?.filter { it.cover != null }
                if (list == null || list.isNotEmpty()) {
                    item(key = "hdr_$rk") { AnSectionHeader(title, feedId?.let { f -> { nav.push(ADest.Browse(AQuery(null, title, feed = f))) } }) }
                    item(key = "row_$rk") {
                        if (list == null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) { Skeleton(Modifier.width(118.dp).aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                        } else Entrance(0) {
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(list, key = { it.id }) { a -> AnPoster(a, Modifier.width(118.dp), badge = a.tags.firstOrNull()) { nav.push(ADest.Detail(a)) } }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    tx("Daftar: MyAnimeList & sumber nonton. Video diputar dari sumber API dulu, scraper cuma cadangan."), color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
    if (settings) AnimeSettingsDialog(st) { settings = false }
    if (nsfwAsk) Dialog(onDismissRequest = { nsfwAsk = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogWindowFx()
        Column(
            Modifier.padding(horizontal = 28.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(28.dp), base = Color(0xF2121828))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(tx("Konten 18+"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                tx("Bagian ini berisi anime dewasa (NSFW) dari sumber NekoPoi. Lanjut hanya kalau umur lu 18 tahun ke atas."),
                color = Color(0xFFC9CEDB), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)
            )
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MgChip(tx("Batal"), false) { nsfwAsk = false }
                MgChip(tx("Umur gue 18+"), true) {
                    st.confirmNsfw(); nsfwAsk = false
                    nav.push(ADest.Neko())
                }
            }
        }
    }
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
internal fun AnimeHero(list: List<Anime>, onOpen: (Anime) -> Unit) {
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
    Box(modifier.fillMaxWidth().height(340.dp).pressable(0.985f, onClick).surfaceCard(shape)) {
        if (a.cover != null) {
            AsyncImage(
                model = anImg(a.cover, refOf(a)), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (Perf.low) Modifier else Modifier.blur(26.dp, BlurredEdgeTreatment.Unbounded))
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x44000000), 0.5f to Color(0x66080B14), 1f to Color(0xEE0B0E17))))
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
fun AnimeBrowse(st: AnimeStore, nav: ANav, start: AQuery, searchMode: Boolean, s: ABrowseState) {
    val res = s.res
    val grid = s.grid
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    val idle = searchMode && s.text.isBlank()

    suspend fun fetch(p: Int): List<Anime>? = anTry {
        when {
            searchMode -> AnimeHub.search(start.only, s.text.trim(), p)
            start.nsfw -> AnimeHub.nsfw(p)
            start.feed != null -> Jikan.list(start.feed, p)
            start.genre != null -> AnimeHub.genre(start.genre, p)
            else -> AnimeHub.latest(start.only, p)
        }
    }

    // layar ini keluar dari komposisi (mis. buka detail): pemuatan yang terputus jangan bikin busy nyangkut
    DisposableEffect(Unit) { onDispose { s.busy = false; s.suggBusy = false } }

    LaunchedEffect(s.text, s.loadKey) {
        val sig = "${s.text}|${s.loadKey}"
        if (idle) { res.clear(); s.page = 1; s.end = false; s.err = false; s.busy = false; s.sig = null; return@LaunchedEffect }
        if (s.sig == sig && res.isNotEmpty()) return@LaunchedEffect // balik dari detail: pakai hasil & posisi scroll tadi
        s.busy = true; s.err = false; s.end = false; s.page = 1
        if (searchMode) delay(600)
        if (!searchMode) {
            val c = when {
                start.nsfw -> AnimeHub.peekNsfw(1)
                start.feed != null -> emptyList()
                start.genre != null -> AnimeHub.peekGenre(start.genre, 1)
                else -> AnimeHub.peekLatest(start.only, 1)
            }
            if (c.isNotEmpty()) { res.clear(); res.addAll(c) } // langsung tampil, lalu diganti yang terbaru
        }
        val r = fetch(1)
        if (r == null) { if (res.isEmpty()) s.err = true }
        else { res.clear(); res.addAll(r); if (r.isEmpty()) s.end = true; s.sig = sig }
        s.busy = false
    }
    // kolom cari masih kosong: tampilkan cover anime terbaru sebagai rekomendasi
    LaunchedEffect(idle) {
        if (!idle || s.sugg.isNotEmpty()) return@LaunchedEffect
        s.suggBusy = true
        val c = AnimeHub.peekLatest(start.only, 1)
        if (c.isNotEmpty()) s.sugg.addAll(c)
        val r = anTry { AnimeHub.latest(start.only, 1) }
        if (!r.isNullOrEmpty()) { s.sugg.clear(); s.sugg.addAll(r) }
        s.suggBusy = false
    }
    val nearEnd by remember { derivedStateOf { val l = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0; res.isNotEmpty() && l >= res.size - 6 } }
    // dijalankan di scope sendiri + finally: kalau efek ini restart di tengah jalan (scroll naik-turun), busy nggak nyangkut true
    val pageScope = rememberCoroutineScope()
    LaunchedEffect(nearEnd, res.size) {
        if (nearEnd && !s.busy && !s.end && !idle) {
            s.busy = true
            pageScope.launch {
                try {
                    val r = fetch(s.page + 1)
                    if (r == null) s.err = true
                    else {
                        val seenKeys = res.map { titleKey(it.title) }.toHashSet()
                        val fresh = r.filter { n -> seenKeys.add(titleKey(n.title)) }
                        if (fresh.isEmpty()) s.end = true else { res.addAll(fresh); s.page += 1 }
                    }
                } finally { s.busy = false }
            }
        }
    }
    if (searchMode && !s.focused) LaunchedEffect(Unit) { s.focused = true; delay(150); runCatching { focus.requestFocus() } }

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
                        if (s.text.isEmpty()) Text(tx("Cari judul anime…"), color = MgMuted, fontSize = 15.sp, maxLines = 1)
                        BasicTextField(
                            value = s.text, onValueChange = { s.text = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { fm.clearFocus(); s.loadKey++ }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        )
                    }
                    if (s.text.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = MgMuted, modifier = Modifier.size(20.dp).pressable(0.8f) { s.text = "" })
                }
            } else {
                Text(start.heading, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
            }
        }
        when {
            idle -> LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(), state = s.suggGrid,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(tx("Update terbaru"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
                if (s.sugg.isEmpty() && s.suggBusy) {
                    items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                } else {
                    items(s.sugg, key = { it.id }) { a -> AnPoster(a, Modifier.fillMaxWidth()) { nav.push(ADest.Detail(a)) } }
                }
            }
            res.isEmpty() && s.busy -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
            }
            res.isEmpty() && s.err -> Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { AnError("Gagal memuat anime", "Cek internet lu dulu, lalu coba lagi.") { s.loadKey++ } }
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
                items(res, key = { it.id }) { a -> AnPoster(a, Modifier.fillMaxWidth()) { nav.push(ADest.Detail(a)) } }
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
                        if (eps.isNotEmpty()) Text(txf("{n} episode", "n" to eps.size), color = MgMuted, fontSize = 12.sp)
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

/** Link langsung (.m3u8 / .mp4) lewat ExoPlayer, di dalam aplikasi */
@OptIn(UnstableApi::class)
@Composable
private fun AnDirectPlayer(
    s: AStream, fallbackReferer: String, startMs: Long, modifier: Modifier,
    onPos: (Long) -> Unit, onTick: (Long, Long) -> Unit, onEnded: () -> Unit, onFullscreen: () -> Unit, onError: () -> Unit,
    onVideoHeight: (Int) -> Unit = {}
) {
    val ctx = LocalContext.current
    val vh by rememberUpdatedState(onVideoHeight)
    val url = s.url
    val referer = s.referer.ifBlank { fallbackReferer }
    val pos by rememberUpdatedState(onPos)
    val tick by rememberUpdatedState(onTick)
    val ended by rememberUpdatedState(onEnded)
    val full by rememberUpdatedState(onFullscreen)
    val failed by rememberUpdatedState(onError)
    val player = remember(url) {
        val props: Map<String, String> = if (referer.isBlank()) emptyMap() else mapOf("Referer" to referer)
        val http = DefaultHttpDataSource.Factory().setUserAgent(AnimeHttp.UA)
            .setDefaultRequestProperties(props).setAllowCrossProtocolRedirects(true)
        val item = MediaItem.Builder().setUri(url).apply { if (s.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
            setMediaItem(item); prepare()
            if (startMs > 0) seekTo(startMs)
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended() }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { if (videoSize.height > 0) vh(videoSize.height) }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                AnimeHttp.note("exoplayer error ${error.errorCodeName} url=$url")
                failed()
            }
        }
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
    // kalau 25 detik belum siap diputar, anggap server ini mati
    LaunchedEffect(player) { delay(25_000); if (player.playbackState != Player.STATE_READY) { AnimeHttp.note("timeout url=$url"); failed() } }
    // posisi dicatat tiap detik (buat lanjut dari menit yang sama saat ganti kualitas/server), progres disimpan tiap 5 detik
    LaunchedEffect(player) {
        var n = 0
        while (true) {
            delay(1000); n++
            if (player.playbackState == Player.STATE_READY) pos(player.currentPosition)
            if (n % 5 == 0 && player.duration > 0) tick(player.currentPosition, player.duration)
        }
    }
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

/** Pilih video dari satu server sesuai kualitas favorit; kalau persis nggak ada, ambil yang terdekat */
private fun pickQuality(list: List<AStream>, pref: Int): AStream? {
    if (list.isEmpty()) return null
    val known = list.filter { it.quality > 0 }
    if (pref == 0) return list.firstOrNull { it.quality == 0 } ?: pickQuality(list, 720)
    known.firstOrNull { it.quality == pref }?.let { return it }
    known.filter { it.quality < pref }.maxByOrNull { it.quality }?.let { return it }
    known.filter { it.quality > pref }.minByOrNull { it.quality }?.let { return it }
    return list.first()
}

private fun qLabel(q: Int) = if (q == 0) "Auto" else "${q}p"

private fun servers0(l: List<AStream>) = l.groupBy { it.server }.toList()

/** Seberapa jauh grup server ini dari kualitas yang diinginkan (0 = pas) */
private fun qGap(g: List<AStream>, pref: Int): Int {
    if (pref == 0) return if (g.any { it.quality == 0 }) 0 else 1
    val known = g.map { it.quality }.filter { it > 0 }
    if (known.isEmpty()) return 10_000
    return known.minOf { kotlin.math.abs(it - pref) }
}

/** Server yang paling pas dengan kualitas favorit; yang gagal dilewati */
private fun bestServer(servers: List<Pair<String, List<AStream>>>, pref: Int, failed: List<String>): Int {
    val ok = servers.indices.filter { servers[it].first !in failed }
    return ok.minByOrNull { qGap(servers[it].second, pref) } ?: 0
}

/** Baris pilihan kualitas: Auto, 360p, 480p, 720p (+1080p kalau ada). Yang nggak tersedia di server ini diredupkan. */
@Composable
private fun AnQualityRow(have: Set<Int>, current: AStream?, onPick: (Int) -> Unit) {
    val all = (listOf(0).filter { it in have } + listOf(360, 480, 720) + listOf(1080).filter { it in have } + have.filter { it > 0 && it !in listOf(360, 480, 720, 1080) }).distinct().sorted()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(all.size) { i ->
            val q = all[i]
            val ok = q in have
            // yang dianggap terpilih: kualitas yang SEDANG diputar
            val sel = current != null && current.quality == q
            if (ok) MgChip(qLabel(q), sel) { onPick(q) }
            else Text(
                qLabel(q), color = Color.White.copy(alpha = 0.3f), fontSize = 13.sp,
                modifier = Modifier.mgGlass(CircleShape, 0.04f).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

/** Dialog server + kualitas (bisa dibuka dari tombol di pojok pemutar, termasuk saat layar penuh) */
@Composable
private fun AnPlayerSettings(
    servers: List<Pair<String, List<AStream>>>, srvIdx: Int, pref: Int, current: AStream?,
    onServer: (Int) -> Unit, onQuality: (Int) -> Unit, onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogWindowFx()
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 520.dp)
                .liquidGlass(RoundedCornerShape(28.dp), base = Color(0xF2121828))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tx("Kualitas video"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                MgIcon(Icons.Rounded.Close, 36, onClick = onDismiss)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp)) {
                AnQualityRow(servers.flatMap { it.second }.map { it.quality }.toSet(), current, onQuality)
                Text(tx("Kualitas yang redup nggak tersedia di semua server episode ini. Pilih kualitas, server yang punya otomatis dipakai."), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (servers.size > 1) {
                    Text(tx("Server"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(servers.size) { i -> MgChip(servers[i].first, srvIdx == i) { onServer(i) } }
                    }
                }
            }
        }
    }
}

@Composable
fun AnimeWatch(a: Anime, eps: List<AEpisode>, startIndex: Int, st: AnimeStore, ctrl: PlayerController, full: Boolean, setFull: (Boolean) -> Unit, onBack: () -> Unit) {
    var idx by remember { mutableIntStateOf(startIndex.coerceIn(0, eps.lastIndex.coerceAtLeast(0))) }
    val ep = eps[idx]
    var streams by remember(ep.url) { mutableStateOf<List<AStream>?>(null) }
    var errMsg by remember(ep.url) { mutableStateOf<String?>(null) }
    var srvIdx by remember(ep.url) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var allFailed by remember(ep.url) { mutableStateOf(false) }
    var searching by remember(ep.url) { mutableStateOf(false) }
    var elsewhereTried by remember(ep.url) { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    val failed = remember(ep.url) { mutableStateListOf<String>() }
    val actualH = remember(ep.url) { mutableStateMapOf<String, Int>() } // resolusi SEBENARNYA yang diputar, per URL
    var upgrading by remember(ep.url) { mutableStateOf(false) }
    var upgradeTried by remember(ep.url) { mutableStateOf(false) }
    val ref = refOf(a)

    AnWindowEffect(full)
    LaunchedEffect(Unit) { ctrl.player?.pause() } // musik berhenti selama nonton
    DisposableEffect(Unit) { onDispose { setFull(false) } }

    val resume = remember(ep.url) { st.progressOf(a.id)?.takeIf { it.epUrl == ep.url && it.durMs > 0 && it.posMs < it.durMs * 0.92 }?.posMs ?: 0L }
    val posRef = remember(ep.url) { longArrayOf(resume) }

    LaunchedEffect(ep.url, retry) {
        streams = null; errMsg = null; srvIdx = 0; allFailed = false; searching = false; elsewhereTried = false; failed.clear()
        try {
            val r = AnimeHub.streams(ep, a)
            streams = r
            if (r.isNotEmpty()) srvIdx = bestServer(r.groupBy { it.server }.toList(), st.quality, emptyList())
            if (r.isEmpty()) errMsg = "Nggak nemu video yang bisa diputar dari sumber ini."
        } catch (e: CancellationException) { throw e }
        catch (e: AnimeBlockedException) { streams = emptyList(); errMsg = "Sumber ini diblokir proteksi anti-bot." }
        catch (e: Exception) { streams = emptyList(); errMsg = "Gagal memuat episode." }
        st.saveProgress(a, ep, resume, 0L)
    }

    // sumber asal nggak bisa diputar di aplikasi -> cari episode yang sama di sumber lain secara otomatis
    LaunchedEffect(ep.url, allFailed, streams) {
        val cur = streams
        val dead = allFailed || (cur != null && cur.isEmpty())
        if (dead && !elsewhereTried) {
            elsewhereTried = true; searching = true
            val r = anTry { AnimeHub.streamsElsewhere(ep, a) }.orEmpty()
            searching = false
            if (r.isNotEmpty()) { failed.clear(); allFailed = false; errMsg = null; srvIdx = 0; streams = r }
            else errMsg = "Nggak ada sumber yang bisa memutar episode ini di aplikasi."
        }
    }

    // video jalan tapi cuma kualitas rendah (<720p): cari server yang sama di sumber lain buat nambah pilihan kualitas
    LaunchedEffect(ep.url, streams, allFailed) {
        val cur = streams
        if (cur != null && cur.isNotEmpty() && !upgradeTried && !allFailed && !searching && cur.maxOf { it.quality } < 720) {
            upgradeTried = true; upgrading = true
            val extra = anTry { AnimeHub.streamsElsewhere(ep, a, gatherAll = true) }.orEmpty()
            upgrading = false
            if (extra.isNotEmpty()) {
                val merged = (cur + extra).distinctBy { it.url }
                val oldGap = servers0(cur).let { g -> qGap(g.getOrNull(srvIdx)?.second.orEmpty(), st.quality) }
                streams = merged
                val g = servers0(merged)
                val b = bestServer(g, st.quality, failed)
                if (qGap(g[b].second, st.quality) < oldGap) srvIdx = b
            }
        }
    }

    val servers = remember(streams) { streams.orEmpty().groupBy { it.server }.toList() }
    val allQ = remember(streams) { streams.orEmpty().map { it.quality }.toSet() }
    // pilih kualitas: server yang sekarang dipakai kalau punya, kalau nggak pindah ke server yang punya
    fun pickQ(q: Int) {
        st.chooseQuality(q)
        if (servers.getOrNull(srvIdx)?.second?.any { it.quality == q } == true) return
        val i = servers.indices.firstOrNull { servers[it].first !in failed && servers[it].second.any { x -> x.quality == q } }
        if (i != null) { allFailed = false; srvIdx = i }
    }
    val group = servers.getOrNull(srvIdx)?.second
    val s = group?.let { pickQuality(it, st.quality) }

    // video "ditonton" kalau udah lewat 90%; ini dihitung di onTick pemutar
    fun go(i: Int) { if (i in eps.indices) idx = i }
    // server yang gagal otomatis diganti server berikutnya; kalau habis, tampilkan pesan
    fun failover() {
        val cur = servers.getOrNull(srvIdx)?.first
        if (cur != null && cur !in failed) failed.add(cur)
        val next = servers.indices.firstOrNull { servers[it].first !in failed }
        if (next != null) srvIdx = next else { allFailed = true; errMsg = "Semua server gagal memutar episode ini." }
    }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    Column(Modifier.fillMaxSize().background(Bg)) {
        Box(
            Modifier.fillMaxWidth().background(Color.Black)
                .then(if (full) Modifier.fillMaxHeight() else Modifier.statusBarsPadding().aspectRatio(16f / 9f))
        ) {
            when {
                searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Skeleton(Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                    Text(tx("Sumber ini nggak bisa diputar, nyari di sumber lain…"), color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                }
                streams == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Skeleton(Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                }
                allFailed || s == null -> AnWatchError(errMsg ?: "Nggak ada server.", clip, ep.url, onRetry = { retry++ })
                else -> key(s.url) {
                    AnDirectPlayer(
                        s, ref, posRef[0], Modifier.fillMaxSize(),
                        onPos = { posRef[0] = it },
                        onTick = { pos, dur ->
                            st.saveProgress(a, ep, pos, dur)
                            if (dur > 0 && pos > dur * 0.9) st.markWatched(ep.url)
                        },
                        onEnded = {
                            st.markWatched(ep.url)
                            if (st.autoNext && idx < eps.lastIndex) go(idx + 1)
                        },
                        onFullscreen = { setFull(!full) },
                        onError = { failover() },
                        onVideoHeight = { actualH[s.url] = it }
                    )
                }
            }
            // tombol atas: kembali & kualitas
            if (!full) {
                Box(Modifier.align(Alignment.TopStart).padding(10.dp)) { MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 38) { onBack() } }
            }
            if (s != null && !allFailed && !searching) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).pressable(0.94f) { settingsOpen = true }.mgGlass(CircleShape, 0.12f)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(actualH[s.url]?.let { "${it}p" } ?: qLabel(s.quality), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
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
                        Text(ep.label + (if (ep.title.isNotBlank()) " · " + ep.title else ""), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AnStepBtn(Icons.Rounded.SkipPrevious, tx("Sebelumnya"), idx > 0, Modifier.weight(1f)) { go(idx - 1) }
                            AnStepBtn(Icons.Rounded.SkipNext, tx("Berikutnya"), idx < eps.lastIndex, Modifier.weight(1f)) { go(idx + 1) }
                        }
                    }
                }
                if (group != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text(tx("Kualitas"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        AnQualityRow(allQ, s) { pickQ(it) }
                        if (upgrading) Text(tx("Mencari kualitas lebih tinggi di sumber lain…"), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        else if (s != null && actualH[s.url] != null) Text(txf("Resolusi video yang sedang diputar: {n}p", "n" to (actualH[s.url] ?: 0)), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                if (servers.size > 1) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text(tx("Server"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(servers.size) { i -> MgChip(servers[i].first, srvIdx == i) { allFailed = false; srvIdx = i } }
                        }
                        Text(tx("Server dipilih otomatis. Kalau macet, ganti manual di sini."), color = Color(0xFF6B7285), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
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
    if (settingsOpen) AnPlayerSettings(
        servers, srvIdx, st.quality, s,
        onServer = { allFailed = false; srvIdx = it },
        onQuality = { pickQ(it) },
        onDismiss = { settingsOpen = false }
    )
}

@Composable
private fun AnWatchError(msg: String?, clip: androidx.compose.ui.platform.ClipboardManager, pageUrl: String, onRetry: () -> Unit) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = MgMuted, modifier = Modifier.size(34.dp))
        Text(tx(msg ?: "Nggak ada server."), color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                tx("Coba lagi"), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable(0.95f, onRetry).clip(CircleShape).background(Color.White).padding(horizontal = 18.dp, vertical = 8.dp)
            )
            Text(
                tx("Salin info error"), color = Color.White, fontSize = 13.sp,
                modifier = Modifier.pressable(0.95f) { clip.setText(androidx.compose.ui.text.AnnotatedString(AnimeHttp.dump())) }.mgGlass(CircleShape, 0.1f).padding(horizontal = 18.dp, vertical = 8.dp)
            )
            if (pageUrl.startsWith("http")) Text(
                tx("Buka di browser"), color = Color.White, fontSize = 13.sp,
                modifier = Modifier.pressable(0.95f) { runCatching { uri.openUri(pageUrl) } }.mgGlass(CircleShape, 0.1f).padding(horizontal = 18.dp, vertical = 8.dp)
            )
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
        DialogWindowFx()
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 600.dp)
                .liquidGlass(RoundedCornerShape(28.dp), base = Color(0xF2121828))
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
                                    s.hosts.first() + when (status) { "ok" -> " · " + tx("jalan"); "blocked" -> " · " + tx("diblokir anti-bot"); "error" -> " · " + tx("gagal dimuat"); "auto" -> " · " + tx("dimatikan otomatis (gagal terus)"); else -> "" },
                                    color = when (status) { "ok" -> Color(0xFF3DD68C); "blocked", "error", "auto" -> Color(0xFFFF8A65); else -> MgMuted }, fontSize = 12.sp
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
