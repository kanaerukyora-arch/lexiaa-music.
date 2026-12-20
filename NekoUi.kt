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
//  NEKOPOI 18+ : layar sendiri. Beranda ala manga (NekoHome) + daftar penuh per kategori/genre (NekoListing).
//  Data: NekoPoi.feed() di AnimeApi.kt. Pembuka layar: chip "NSFW 18+" di beranda anime (sudah lewat gerbang umur).
// =====================================================================================

object NekoGenres {
    /** (label, slug) dari endpoint nekopoi-genres. Uncensored tetap ada. */
    val list: List<Pair<String, String>> = listOf(
        "Action" to "action",
        "Ahegao" to "ahegao",
        "Anal" to "anal",
        "Armpit" to "armpit",
        "BDSM" to "bdsm",
        "Big Oppai" to "big-oppai",
        "Blackmail" to "blackmail",
        "Blonde" to "blonde",
        "Blowjob" to "blowjob",
        "Bondage" to "bondage",
        "Cheating" to "cheating",
        "Comedy" to "comedy",
        "Creampie" to "creampie",
        "Dark Skin" to "dark-skin",
        "DILF" to "dilf",
        "Elf" to "elf",
        "Exhibitionist" to "exhibitionist",
        "Fellatio" to "fellatio",
        "Female Monster" to "female-monster",
        "Femdom" to "femdom",
        "Footjob" to "footjob",
        "Forced" to "forced",
        "Furry" to "furry",
        "Futanari" to "futanari",
        "Gangbang" to "gangbang",
        "Gore" to "gore",
        "Gyaru" to "gyaru",
        "Handjob" to "handjob",
        "Harem" to "harem",
        "Horror" to "horror",
        "Housewife" to "housewife",
        "Humiliation" to "humiliation",
        "Hypnotize" to "hypnotize",
        "Incest" to "incest",
        "Intercrural" to "intercrural",
        "JAV" to "jav",
        "Lactation" to "lactation",
        "Maid" to "maid",
        "Male Monster" to "male-monster",
        "Masturbation" to "masturbation",
        "Megane" to "megane",
        "MILF" to "milf",
        "Mind Control" to "mind-control",
        "Monster" to "monster",
        "Netorare" to "netorare",
        "Nipple Fuck" to "nipple-fuck",
        "Nurse" to "nurse",
        "Old man" to "old-man",
        "Onee-san" to "onee-san",
        "Oral" to "oral",
        "Paizuri" to "paizuri",
        "Pantyhose" to "pantyhose",
        "Pregnant" to "pregnant",
        "Prostitution" to "prostitution",
        "Rape" to "rape",
        "Romance" to "romance",
        "Saimin" to "saimin",
        "Schoolgirl" to "schoolgirl",
        "Semi-Hentai" to "semi-hentai",
        "Sex Toys" to "sex-toys",
        "Shibari" to "shibari",
        "Stocking" to "stocking",
        "Succubus" to "succubus",
        "Supranatural" to "supranatural",
        "Swimsuit" to "swimsuit",
        "Tentacles" to "tentacles",
        "Threesome" to "threesome",
        "Tsundere" to "tsundere",
        "Ugly Bastard" to "ugly-bastard",
        "Uncensored" to "uncensored",
        "Vanilla" to "vanilla",
        "Virgin" to "virgin",
        "Yaoi" to "yaoi",
        "Yuri" to "yuri"
    )
}

private val nekoTabs = listOf("Terbaru" to "latest", "Hentai" to "hentai", "3D" to "3d", "JAV" to "jav")

/** Satu baris di beranda NekoPoi: null = lagi dimuat, kosong = gagal/nggak ada. Ada batas waktu biar nggak nyangkut selamanya. */
private suspend fun nekoRow(kind: String): List<Anime>? =
    withTimeoutOrNull(30_000) { anTry { NekoPoi.feed(kind, null, 1) } }

/** Beranda NekoPoi (ADest.Neko): hero + baris poster ala beranda manga. Disimpan biar balik dari detail nggak muat ulang. */
class NekoHomeState {
    val rows = mutableStateMapOf<String, List<Anime>>() // latest | hentai | 3d | jav | rand
    var sched by mutableStateOf<List<NekoSched>?>(null)
    var loadKey by mutableIntStateOf(0)
    var doneKey by mutableIntStateOf(-1)
    var failed by mutableStateOf(false)
    val list = LazyListState()
}

/**
 * Daftar penuh (ADest.NekoList): tab / genre, grid 3 kolom, scroll tak terbatas.
 * Disimpan supaya tab, genre, hasil, dan posisi scroll tetap ada waktu balik dari detail.
 */
class NekoState {
    var tab by mutableIntStateOf(0)
    var genre by mutableStateOf<String?>(null)
    val items = mutableStateListOf<Anime>()
    var page by mutableIntStateOf(1)
    var end by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var err by mutableStateOf(false)
    var pageErr by mutableStateOf(false) // gagal muat halaman lanjutan: tampilkan tombol coba lagi, bukan loading terus
    var loadKey by mutableIntStateOf(0)
    var sig: String? = null
    var gen = 0                           // naik tiap pemuatan awal; hasil pemuatan lama (beda gen) dibuang
    val list = LazyListState()
}

// =====================================================================================
//  BERANDA NEKOPOI (sama gaya dengan beranda manga)
// =====================================================================================

@Composable
fun NekoHome(nav: ANav, s: NekoHomeState) {
    LaunchedEffect(s.loadKey) {
        if (s.doneKey == s.loadKey) return@LaunchedEffect // balik dari detail: pakai yang tadi
        s.failed = false
        coroutineScope {
            nekoTabs.forEach { (_, kind) -> launch { s.rows[kind] = nekoRow(kind).orEmpty() } }
        }
        val pool = (s.rows["hentai"].orEmpty() + s.rows["3d"].orEmpty() + s.rows["latest"].orEmpty()).filter { it.cover != null }.distinctBy { it.id }
        s.rows["rand"] = pool.shuffled().take(20)
        s.failed = nekoTabs.all { s.rows[it.second].isNullOrEmpty() }
        s.doneKey = s.loadKey
    }
    LaunchedEffect(s.loadKey) {
        if (s.sched.isNullOrEmpty()) s.sched = anTry { NekoApi.schedule() }.orEmpty()
    }

    val latest = s.rows["latest"]
    val heroList = latest.orEmpty().filter { it.cover != null }.take(6)

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg))) {
        LazyColumn(Modifier.fillMaxSize(), state = s.list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp).enter(0), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("NekoPoi", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(tx("18+ · Sub Indo"), color = MgMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MgIcon(Icons.Rounded.Search) { nav.push(ADest.Browse(AQuery("nekopoi", "NekoPoi"), true)) }
                        MgIcon(Icons.Rounded.Bookmarks) { nav.push(ADest.Library) }
                    }
                }
            }
            // ---- hero
            item {
                Spacer(Modifier.height(18.dp))
                Entrance(1) {
                    if (heroList.isNotEmpty()) AnimeHero(heroList) { nav.push(ADest.Detail(it)) }
                    else if (latest == null) Skeleton(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(340.dp), RoundedCornerShape(28.dp))
                }
            }
            if (s.failed) item {
                Spacer(Modifier.height(18.dp))
                AnError("Gagal memuat", "Cek internet lu dulu, lalu coba lagi.") { s.rows.clear(); s.loadKey++ }
            }
            // ---- kategori & genre: buka daftar penuh
            item {
                AnSectionHeader(tx("Kategori"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enter(1)) {
                    items(nekoTabs.size) { i ->
                        MgChip(tx(nekoTabs[i].first), false) { nav.push(ADest.NekoList(NekoState().also { it.tab = i })) }
                    }
                }
            }
            item {
                AnSectionHeader(tx("Genre"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enter(2)) {
                    items(NekoGenres.list.size) { i ->
                        val (label, slug) = NekoGenres.list[i]
                        MgChip(label, false) { nav.push(ADest.NekoList(NekoState().also { it.genre = slug })) }
                    }
                }
            }
            // ---- jadwal rilis
            val sched = s.sched.orEmpty()
            if (sched.isNotEmpty()) {
                item { AnSectionHeader(tx("Jadwal rilis")) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.enter(0)) {
                        items(sched.size) { i -> NekoSchedCard(sched[i]) { nav.push(ADest.Browse(AQuery("nekopoi", "NekoPoi"), true, ABrowseState().also { b -> b.text = sched[i].title; b.focused = true })) } }
                    }
                }
            }
            // ---- update terbaru (daftar kaca seperti manga)
            item { AnSectionHeader(tx("Update terbaru")) { nav.push(ADest.NekoList(NekoState())) } }
            item {
                if (latest == null) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(5) { Skeleton(Modifier.fillMaxWidth().height(62.dp), RoundedCornerShape(14.dp)) }
                } else if (latest.isEmpty()) Text(tx("Belum ada update."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                else Entrance(0) {
                    val top = latest.take(8)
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
                                }
                            }
                            if (i < top.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 12.dp), color = Color.White.copy(alpha = 0.07f))
                        }
                    }
                }
            }
            // ---- baris poster: Hentai, 3D, JAV, Acak buat lu
            val rowDefs = listOf(
                Triple("hentai", "Hentai", 1),
                Triple("3d", "3D", 2),
                Triple("jav", "JAV", 3),
                Triple("rand", tx("Acak buat lu"), -1)
            )
            rowDefs.forEach { (rk, title, tabIdx) ->
                val list = s.rows[rk]
                // JAV sering tanpa cover (katalog teks): baris posternya disembunyikan, tetap bisa dibuka lewat Kategori
                val show = if (list == null) rk != "jav" else list.isNotEmpty() && (rk != "jav" || list.any { it.cover != null })
                if (show) {
                    item(key = "hdr_$rk") { AnSectionHeader(title, if (tabIdx >= 0) ({ nav.push(ADest.NekoList(NekoState().also { it.tab = tabIdx })) }) else null) }
                    item(key = "row_$rk") {
                        if (list == null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) { Skeleton(Modifier.width(118.dp).aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                        } else Entrance(0) {
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(list.filter { it.cover != null }, key = { it.id }) { a -> AnPoster(a, Modifier.width(118.dp)) { nav.push(ADest.Detail(a)) } }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    tx("Video diputar dari server pihak ketiga. Server yang bisa diputar dipilih otomatis."), color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
}

// =====================================================================================
//  DAFTAR PENUH NEKOPOI (grid, scroll tak terbatas)
// =====================================================================================

@Composable
fun NekoListing(nav: ANav, s: NekoState) {
    val kind = nekoTabs[s.tab].second
    val genreLabel = NekoGenres.list.firstOrNull { it.second == s.genre }?.first
    val heading = genreLabel ?: tx(nekoTabs[s.tab].first.let { if (it == "Terbaru") "Update terbaru" else it })
    val scope = rememberCoroutineScope()

    // pemuatan awal (ganti tab / genre / coba lagi)
    LaunchedEffect(s.tab, s.genre, s.loadKey) {
        val sig = "${s.tab}|${s.genre}|${s.loadKey}"
        if (s.sig == sig && s.items.isNotEmpty()) return@LaunchedEffect // balik dari detail: pakai hasil tadi
        val my = ++s.gen
        s.busy = true; s.err = false; s.pageErr = false; s.end = false; s.page = 1; s.items.clear()
        try {
            val r = withTimeoutOrNull(30_000) { anTry { NekoPoi.feed(kind, s.genre, 1) } }
            if (s.gen == my) {
                if (r == null) s.err = true
                else { s.items.addAll(r); if (r.isEmpty()) s.end = true; s.sig = sig }
            }
        } finally { if (s.gen == my) s.busy = false } // dibatalkan di tengah jalan pun busy nggak boleh nyangkut true
    }

    /** Halaman lanjutan. Jalan di scope sendiri (bukan di LaunchedEffect) biar nggak ikut batal waktu daftar bergeser. */
    fun loadMore() {
        if (s.busy || s.end || s.pageErr || s.items.isEmpty()) return
        val my = s.gen; val k = kind; val g = s.genre; val pg = s.page + 1
        s.busy = true
        scope.launch {
            try {
                val r = withTimeoutOrNull(30_000) { anTry { NekoPoi.feed(k, g, pg) } }
                if (s.gen != my) return@launch // tab/genre sudah ganti: hasil ini sudah nggak relevan
                if (r == null) s.pageErr = true  // gagal: tombol coba lagi, jangan loading terus
                else {
                    val seen = s.items.map { it.id }.toHashSet()
                    val fresh = r.filter { seen.add(it.id) }
                    if (fresh.isEmpty()) s.end = true else { s.items.addAll(fresh); s.page = pg }
                }
            } finally { if (s.gen == my) s.busy = false }
        }
    }

    val nearEnd by remember { derivedStateOf { val l = s.list.layoutInfo; l.totalItemsCount > 0 && (l.visibleItemsInfo.lastOrNull()?.index ?: 0) >= l.totalItemsCount - 3 } }
    LaunchedEffect(nearEnd, s.items.size, s.busy) { if (nearEnd) loadMore() }

    val shown = s.items.toList()
    val listMode = shown.isNotEmpty() && shown.count { it.cover != null } < shown.size / 2 // JAV katalog: nggak ada cover

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg))) {
        LazyColumn(Modifier.fillMaxSize(), state = s.list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp).enter(0), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("NekoPoi", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(tx("18+ · Sub Indo"), color = MgMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MgIcon(Icons.Rounded.Search) { nav.push(ADest.Browse(AQuery("nekopoi", "NekoPoi"), true)) }
                        MgIcon(Icons.Rounded.Bookmarks) { nav.push(ADest.Library) }
                    }
                }
            }
            item {
                AnSectionHeader(tx("Kategori"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enter(1)) {
                    items(nekoTabs.size) { i ->
                        MgChip(tx(nekoTabs[i].first), s.genre == null && s.tab == i) { s.genre = null; s.tab = i }
                    }
                }
            }
            item {
                AnSectionHeader(tx("Genre"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enter(2)) {
                    items(NekoGenres.list.size) { i ->
                        val (label, slug) = NekoGenres.list[i]
                        MgChip(label, s.genre == slug) { s.genre = if (s.genre == slug) null else slug }
                    }
                }
            }
            item { AnSectionHeader(heading) }
            when {
                shown.isEmpty() && s.busy -> item {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        repeat(2) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(3) { Skeleton(Modifier.weight(1f).aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                            }
                        }
                    }
                }
                shown.isEmpty() && s.err -> item { AnError("Gagal memuat", "Cek internet lu dulu, lalu coba lagi.") { s.loadKey++ } }
                shown.isEmpty() -> item { Text(tx("Nggak ada hasil"), color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
                listMode -> items(shown, key = { it.id }) { a -> NekoTextRow(a, Modifier.enter(0)) { nav.push(ADest.Detail(a)) } }
                else -> items(shown.chunked(3), key = { it.first().id }) { row ->
                    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).fillMaxWidth().enter(0), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { a -> AnPoster(a, Modifier.weight(1f)) { nav.push(ADest.Detail(a)) } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (s.busy && shown.isNotEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                    Skeleton(Modifier.width(120.dp).height(8.dp), CircleShape)
                }
            }
            if (s.pageErr && shown.isNotEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    Text(
                        tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { s.pageErr = false; loadMore() }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
                    )
                }
            }
            item {
                Text(
                    tx("Video diputar dari server pihak ketiga. Server yang bisa diputar dipilih otomatis."), color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
}

@Composable
private fun NekoSchedCard(x: NekoSched, onClick: () -> Unit) {
    Column(Modifier.width(120.dp).pressable(0.96f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A))))) {
                if (x.cover != null) AsyncImage(model = anImg(x.cover, "https://nekopoi.care/"), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (x.episode.isNotBlank()) Text(
                x.episode.replace("Episode", "Ep"), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(x.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
        if (x.date.isNotBlank()) Text(x.date, color = MgMuted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Baris teks buat daftar tanpa cover (katalog JAV) */
@Composable
private fun NekoTextRow(a: Anime, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp).fillMaxWidth().pressable(0.985f, onClick)
            .mgGlass(RoundedCornerShape(16.dp), 0.07f).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(a.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp, modifier = Modifier.weight(1f))
        if (a.latestEp.isNotBlank()) Text(a.latestEp, color = Color(0xFFC9CEDB), fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp))
    }
}
