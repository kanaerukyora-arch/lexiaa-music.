package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val NvBg = Color(0xFF090B10)
private val NvMuted = Color(0xFF9AA3B5)

private sealed class NovelPage {
    data object Home : NovelPage()
    data class Browse(val heading: String, val country: String?, val genre: String?) : NovelPage()
    data object Search : NovelPage()
    data object Library : NovelPage()
    data object Profile : NovelPage()
    data object Settings : NovelPage()
    data class Detail(val item: NovelItem) : NovelPage()
    data class Reader(val item: NovelItem, val chapter: NovelChapter, val chapters: List<NovelChapter>, val index: Int) : NovelPage()
}

private fun browseTitle(country: String?, genre: String?): String = when {
    genre != null && country != null -> genre + " · " + (ARCH_COUNTRIES.firstOrNull { it.first == country }?.second ?: country)
    genre != null -> genre
    else -> nvCountryHeading(country)
}

@Composable
fun NovelApp(locked: Boolean = false, startCountry: String? = null, startGenre: String? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { NovelStore.get(context) }
    remember { NovelScraper.init(context) }
    var page by remember { mutableStateOf<NovelPage>(NovelPage.Home) }
    var detailFrom by remember { mutableStateOf<NovelPage>(NovelPage.Home) }
    // beranda
    var archHome by remember { mutableStateOf<ArchScraper.ArchHome?>(null) }
    var homeError by remember { mutableStateOf("") }
    val homeList = rememberLazyListState()
    // jelajah (negara / genre)
    var bItems by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var bLoading by remember { mutableStateOf(false) }
    var bMore by remember { mutableStateOf(false) }
    var bCanMore by remember { mutableStateOf(false) }
    var bError by remember { mutableStateOf("") }
    var bPage by remember { mutableIntStateOf(1) }
    val bTick = remember { intArrayOf(0) }
    // cari
    var query by remember { mutableStateOf("") }
    var sGenre by remember { mutableStateOf<String?>(null) }
    var sItems by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var sLoading by remember { mutableStateOf(false) }
    var sError by remember { mutableStateOf("") }
    var sSearched by remember { mutableStateOf(false) }
    var recs by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var sJob by remember { mutableStateOf<Job?>(null) }
    val sTick = remember { intArrayOf(0) }
    // koleksi
    var libTab by remember { mutableIntStateOf(0) }
    // detail & pembaca
    var chapters by remember { mutableStateOf<List<NovelChapter>>(emptyList()) }
    var selected by remember { mutableStateOf<NovelItem?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var text by remember { mutableStateOf<NovelText?>(null) }
    val scope = rememberCoroutineScope()

    fun loadHome(force: Boolean = false) {
        homeError = ""
        scope.launch {
            try { archHome = ArchScraper.home(force) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { homeError = e.message ?: "Gagal memuat beranda" }
        }
    }
    fun loadBrowse(p: NovelPage.Browse, pg: Int) {
        val my = ++bTick[0]
        if (pg == 1) { bLoading = true; bError = ""; bItems = emptyList(); bCanMore = false } else bMore = true
        scope.launch {
            try {
                val r = NovelScraper.browse(p.country, p.genre, pg)
                if (bTick[0] != my) return@launch
                bItems = if (pg == 1) r else (bItems + r).distinctBy { it.id }
                bPage = pg
                bCanMore = r.size >= 10
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (bTick[0] == my) { if (pg == 1) bError = e.message ?: "Gagal memuat" else bCanMore = false } }
            finally { if (bTick[0] == my) { bLoading = false; bMore = false } }
        }
    }
    fun openBrowse(heading: String, country: String?, genre: String?) {
        val p = NovelPage.Browse(heading, country, genre)
        bPage = 1
        page = p
        loadBrowse(p, 1)
    }
    fun shuffleRecs() {
        val h = archHome ?: return
        recs = (h.popular + h.japan + h.intl + h.local + h.hero + h.latest.map { it.item }).distinctBy { it.id }.shuffled().take(24)
    }
    fun runSearch() {
        val q = query.trim()
        val g = sGenre
        sJob?.cancel()
        val my = ++sTick[0]
        if (q.isBlank() && g == null) { sItems = emptyList(); sSearched = false; sError = ""; sLoading = false; return }
        sLoading = true; sError = ""; sSearched = true; sItems = emptyList()
        sJob = scope.launch {
            try {
                val r = if (q.isBlank()) NovelScraper.browse(null, g, 1)
                else {
                    val all = NovelScraper.search(q, 1)
                    // filter genre di sisi aplikasi hanya kalau hasil pencarian memang membawa info genre
                    if (g == null || all.none { it.genres.isNotEmpty() }) all else all.filter { n -> n.genres.any { it.equals(g, true) } }
                }
                if (sTick[0] == my) sItems = r.distinctBy { it.id }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (sTick[0] == my) sError = e.message ?: "Gagal mencari" }
            finally { if (sTick[0] == my) sLoading = false }
        }
    }
    fun loadDetail(n: NovelItem) {
        loading = true; error = ""
        scope.launch {
            try {
                val (updated, list) = NovelScraper.detail(n)
                if (selected?.id == n.id) {
                    // cover jangan sampai hilang: pakai cover baru, kalau kosong tetap cover dari kartu asal
                    val fixed = updated.copy(cover = updated.cover ?: n.cover)
                    selected = fixed; chapters = list
                    store.opened(fixed)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (selected?.id == n.id) error = e.message ?: "Gagal memuat detail" }
            finally { if (selected?.id == n.id) loading = false }
        }
    }
    fun openNovel(n: NovelItem) {
        detailFrom = page; selected = n; store.opened(n); chapters = emptyList()
        page = NovelPage.Detail(n)
        loadDetail(n)
    }
    fun openChapter(n: NovelItem, list: List<NovelChapter>, index: Int) {
        val c = list.getOrNull(index) ?: return
        store.setProgress(n, index)
        page = NovelPage.Reader(n, c, list, index); text = null; loading = true; error = ""
        scope.launch {
            try { text = NovelScraper.read(c) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Gagal memuat isi chapter" }
            finally { loading = false }
        }
    }
    fun back() {
        page = when (val p = page) {
            is NovelPage.Reader -> NovelPage.Detail(p.item)
            is NovelPage.Detail -> detailFrom
            is NovelPage.Browse -> if (locked) { onClose(); page } else NovelPage.Home
            NovelPage.Search, NovelPage.Library, NovelPage.Profile, NovelPage.Settings -> NovelPage.Home
            NovelPage.Home -> { onClose(); NovelPage.Home }
        }
    }
    fun openSearch() { query = ""; sGenre = null; sItems = emptyList(); sSearched = false; sError = ""; sJob?.cancel(); shuffleRecs(); page = NovelPage.Search }
    val tab = when (page) { NovelPage.Home -> 0; NovelPage.Search -> 1; NovelPage.Profile -> 2; NovelPage.Settings -> 3; else -> -1 }
    BackHandler { back() }
    // dibuka dari sidebar: langsung ke daftar negara/jenis yang dipilih
    LaunchedEffect(Unit) { if (locked) openBrowse(if (startGenre != null) "Light Novel · " + nvCountryHeading(startCountry) else nvCountryHeading(startCountry), startCountry, startGenre) }
    LaunchedEffect(Unit) { loadHome() }
    // rekomendasi acak buat halaman cari (dari beranda; kalau beranda gagal, dari katalog)
    LaunchedEffect(page, archHome, homeError) {
        if (page != NovelPage.Search || recs.isNotEmpty()) return@LaunchedEffect
        if (archHome != null) shuffleRecs()
        else if (homeError.isNotBlank()) recs = runCatching { NovelScraper.latest(1) }.getOrDefault(emptyList()).distinctBy { it.id }.shuffled().take(24)
    }

    Column(Modifier.fillMaxSize().background(NvBg)) {
        Box(Modifier.weight(1f).fillMaxWidth().then(if (tab >= 0) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
        AnimatedContent(
            page,
            transitionSpec = { (fadeIn(tween(340)) + slideInHorizontally(tween(380)) { it / 10 }) togetherWith fadeOut(tween(160)) },
            label = "novel_page"
        ) { p ->
            when (p) {
                NovelPage.Home -> NovelHomeScreen(
                    arch = archHome, error = homeError, store = store, listState = homeList,
                    onBack = { back() },
                    onSearch = { openSearch() },
                    onLibrary = { page = NovelPage.Library },
                    onOpen = { n -> openNovel(n) },
                    onBrowse = { h, c, g -> openBrowse(h, c, g) },
                    onRetry = { loadHome(true) }
                )
                is NovelPage.Browse -> NovelGridScreen(
                    title = p.heading, sub = "ArchNovel", items = bItems, loading = bLoading, loadingMore = bMore, canMore = bCanMore, error = bError,
                    emptyText = "Tidak ada novel untuk filter ini.", onBack = { back() }, onOpen = { n -> openNovel(n) },
                    onMore = { loadBrowse(p, bPage + 1) }, onRetry = { loadBrowse(p, 1) }
                ) {
                    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!locked) NvCountryRow(p.country, 0.dp) { code, _ ->
                            if (code != p.country) {
                                if (code == null && p.genre == null) page = NovelPage.Home
                                else openBrowse(browseTitle(code, p.genre), code, p.genre)
                            }
                        }
                        if (!locked) NvGenreRow(p.genre, 0.dp) { g -> openBrowse(browseTitle(p.country, g), p.country, g) }
                    }
                }
                NovelPage.Search -> NovelSearchScreen(
                    query = query, onQuery = { query = it }, onSubmit = { runSearch() },
                    genre = sGenre, onGenre = { sGenre = it; runSearch() },
                    items = sItems, recs = recs, showRecs = !sSearched,
                    loading = sLoading, error = sError, emptyText = "Tidak ada hasil. Coba judul atau genre lain.",
                    onShuffle = { shuffleRecs() }, onBack = { back() }, onOpen = { n -> openNovel(n) }, onRetry = { runSearch() }
                )
                NovelPage.Library -> NovelGridScreen(
                    title = "Koleksi", sub = "Tersimpan & riwayat baca",
                    items = if (libTab == 0) store.saved.toList() else store.history.toList(),
                    loading = false, loadingMore = false, canMore = false, error = "",
                    emptyText = if (libTab == 0) "Belum ada novel tersimpan." else "Belum ada riwayat baca.",
                    onBack = { back() }, onOpen = { n -> openNovel(n) }, onMore = {}, onRetry = {}
                ) { Box(Modifier.padding(top = 16.dp)) { MgSegment(listOf("Tersimpan " + store.saved.size, "Riwayat"), libTab) { libTab = it } } }
                NovelPage.Profile -> NovelProfileScreen(store, onOpen = { n -> openNovel(n) }, onLibrary = { page = NovelPage.Library })
                NovelPage.Settings -> NovelSettingsScreen(store)
                is NovelPage.Detail -> {
                    val n = selected?.takeIf { it.id == p.item.id } ?: p.item
                    NovelDetailScreen(
                        item = n, chapters = chapters, loading = loading, error = error,
                        saved = store.isSaved(n), progress = store.progress(n),
                        onBack = { back() }, onToggleSave = { store.toggle(n) },
                        onRead = { i -> openChapter(n, chapters, i) }, onRetry = { loadDetail(n) }
                    )
                }
                is NovelPage.Reader -> NovelReaderScreen(
                    chapter = p.chapter, text = text, loading = loading, error = error,
                    index = p.index, total = p.chapters.size, onBack = { back() },
                    onChapter = { openChapter(p.item, p.chapters, it) }
                )
            }
        }
    }
        if (tab >= 0) NovelBottomBar(tab) { i ->
            when (i) { 0 -> page = NovelPage.Home; 1 -> if (tab != 1) openSearch(); 2 -> page = NovelPage.Profile; else -> page = NovelPage.Settings }
        }
    }
}


