package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import kotlinx.coroutines.launch

private val NvBg = Color(0xFF090B10)
private val NvCard = Color(0xFF171B25)
private val NvMuted = Color(0xFF9AA3B5)
private sealed class NovelPage {
    data object Home : NovelPage()
    data class Browse(val heading: String, val source: NovelSource, val country: String?, val genre: String?) : NovelPage()
    data object Search : NovelPage()
    data object Library : NovelPage()
    data class Detail(val item: NovelItem) : NovelPage()
    data class Reader(val item: NovelItem, val chapter: NovelChapter, val chapters: List<NovelChapter>, val index: Int) : NovelPage()
}

@Composable
fun NovelApp(onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { NovelStore.get(context) }
    remember { NovelScraper.init(context) }
    var source by remember { mutableStateOf(NovelSource.ARCH) }
    var page by remember { mutableStateOf<NovelPage>(NovelPage.Home) }
    var detailFrom by remember { mutableStateOf<NovelPage>(NovelPage.Home) }
    // beranda
    var archHome by remember { mutableStateOf<ArchScraper.ArchHome?>(null) }
    var sakuraHome by remember { mutableStateOf<List<NovelItem>?>(null) }
    var homeError by remember { mutableStateOf("") }
    val homeList = rememberLazyListState()
    // jelajah (genre / negara)
    var bItems by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var bLoading by remember { mutableStateOf(false) }
    var bMore by remember { mutableStateOf(false) }
    var bCanMore by remember { mutableStateOf(false) }
    var bError by remember { mutableStateOf("") }
    var bPage by remember { mutableIntStateOf(1) }
    // cari
    var query by remember { mutableStateOf("") }
    var sItems by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var sLoading by remember { mutableStateOf(false) }
    var sError by remember { mutableStateOf("") }
    var sSearched by remember { mutableStateOf(false) }
    // koleksi
    var libTab by remember { mutableIntStateOf(0) }
    // detail & pembaca
    var chapters by remember { mutableStateOf<List<NovelChapter>>(emptyList()) }
    var selected by remember { mutableStateOf<NovelItem?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var text by remember { mutableStateOf<NovelText?>(null) }
    var fontSize by remember { mutableFloatStateOf(18f) }
    var darkReader by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun loadHome(force: Boolean = false) {
        val src = source
        homeError = ""
        scope.launch {
            try {
                if (src == NovelSource.ARCH) archHome = ArchScraper.home(force)
                else sakuraHome = NovelScraper.latest(NovelSource.SAKURA, 1)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (src == source) homeError = e.message ?: "Gagal memuat beranda" }
        }
    }
    fun loadBrowse(p: NovelPage.Browse, pg: Int) {
        if (pg == 1) { bLoading = true; bError = ""; bItems = emptyList(); bCanMore = false } else bMore = true
        scope.launch {
            try {
                val r = NovelScraper.browse(p.source, p.country, p.genre, pg)
                bItems = if (pg == 1) r else (bItems + r).distinctBy { it.id }
                bPage = pg
                bCanMore = r.size >= 10
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (pg == 1) bError = e.message ?: "Gagal memuat" else bCanMore = false }
            finally { bLoading = false; bMore = false }
        }
    }
    fun openBrowse(heading: String, country: String?, genre: String?) {
        val p = NovelPage.Browse(heading, source, country, genre)
        bPage = 1
        page = p
        loadBrowse(p, 1)
    }
    fun runSearch() {
        val q = query.trim()
        if (q.isBlank()) return
        sLoading = true; sError = ""; sSearched = true; sItems = emptyList()
        val src = source
        scope.launch {
            try { sItems = NovelScraper.search(src, q, 1) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { sError = e.message ?: "Gagal mencari" }
            finally { sLoading = false }
        }
    }
    fun openNovel(n: NovelItem) {
        detailFrom = page; selected = n; store.opened(n); page = NovelPage.Detail(n); loading = true; error = ""
        scope.launch {
            try { val (updated, list) = NovelScraper.detail(sourceFor(n), n); selected = updated; chapters = list; page = NovelPage.Detail(updated) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Gagal memuat detail" }
            finally { loading = false }
        }
    }
    fun openChapter(n: NovelItem, list: List<NovelChapter>, index: Int) {
        val c = list.getOrNull(index) ?: return
        store.setProgress(n, index)
        page = NovelPage.Reader(n, c, list, index); text = null; loading = true; error = ""
        scope.launch {
            try { text = NovelScraper.read(sourceFor(n), c) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Gagal memuat isi chapter" }
            finally { loading = false }
        }
    }
    fun back() {
        page = when (val p = page) {
            is NovelPage.Reader -> NovelPage.Detail(p.item)
            is NovelPage.Detail -> detailFrom
            is NovelPage.Browse, NovelPage.Search, NovelPage.Library -> NovelPage.Home
            NovelPage.Home -> { onClose(); NovelPage.Home }
        }
    }
    BackHandler { back() }
    LaunchedEffect(source) {
        homeError = ""
        if (page == NovelPage.Home && ((source == NovelSource.ARCH && archHome == null) || (source == NovelSource.SAKURA && sakuraHome == null))) loadHome()
    }

    Box(Modifier.fillMaxSize().background(NvBg)) {
        AnimatedContent(page, transitionSpec = { (slideInHorizontally { it / 8 } + fadeIn()) togetherWith fadeOut() }, label = "novel_page") { p ->
            when (p) {
                NovelPage.Home -> NovelHomeScreen(
                    source = source, onSource = { s -> source = s },
                    arch = archHome, sakura = sakuraHome, error = homeError, store = store, listState = homeList,
                    onBack = { back() },
                    onSearch = { query = ""; sItems = emptyList(); sSearched = false; sError = ""; page = NovelPage.Search },
                    onLibrary = { page = NovelPage.Library },
                    onOpen = { n -> openNovel(n) },
                    onBrowse = { h, c, g -> openBrowse(h, c, g) },
                    onRetry = { loadHome(true) }
                )
                is NovelPage.Browse -> NovelGridScreen(
                    title = p.heading, sub = p.source.label, items = bItems, loading = bLoading, loadingMore = bMore, canMore = bCanMore, error = bError,
                    emptyText = "Tidak ada novel untuk filter ini.", onBack = { back() }, onOpen = { n -> openNovel(n) },
                    onMore = { loadBrowse(p, bPage + 1) }, onRetry = { loadBrowse(p, 1) }
                )
                NovelPage.Search -> NovelGridScreen(
                    title = "Cari novel", sub = source.label, items = sItems, loading = sLoading, loadingMore = false, canMore = false, error = sError,
                    emptyText = if (sSearched) "Tidak ada hasil. Coba judul lain." else "Ketik judul lalu tekan cari.",
                    onBack = { back() }, onOpen = { n -> openNovel(n) }, onMore = {}, onRetry = { runSearch() }
                ) { NovelSearchField(query, { query = it }, { runSearch() }) }
                NovelPage.Library -> NovelGridScreen(
                    title = "Koleksi", sub = "Tersimpan & riwayat baca",
                    items = if (libTab == 0) store.saved.toList() else store.history.toList(),
                    loading = false, loadingMore = false, canMore = false, error = "",
                    emptyText = if (libTab == 0) "Belum ada novel tersimpan." else "Belum ada riwayat baca.",
                    onBack = { back() }, onOpen = { n -> openNovel(n) }, onMore = {}, onRetry = {}
                ) { Box(Modifier.padding(top = 16.dp)) { MgSegment(listOf("Tersimpan " + store.saved.size, "Riwayat"), libTab) { libTab = it } } }
                is NovelPage.Detail -> Column(Modifier.fillMaxSize().background(NvBg).statusBarsPadding()) {
                    NvOldHeader { back() }
                val n = selected ?: p.item
                Column(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Row(verticalAlignment = Alignment.Top) {
                                AsyncImage(n.cover, null, Modifier.width(112.dp).height(156.dp).clip(RoundedCornerShape(12.dp)))
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(n.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    if (n.author.isNotBlank()) Text(n.author, color = NvMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
                                    Text(sourceFor(n).label, color = Color(0xFF9AB7FF), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                                    Text(if (store.isSaved(n)) "Tersimpan" else "Simpan novel", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(9.dp)).background(NvCard).clickable { store.toggle(n) }.padding(9.dp))
                                }
                            }
                            if (n.synopsis.isNotBlank()) Text(n.synopsis, color = NvMuted, fontSize = 13.sp, lineHeight = 20.sp)
                            if (n.genres.isNotEmpty()) Text(n.genres.joinToString(" · "), color = Color(0xFF9AB7FF), fontSize = 11.sp)
                            val prog = store.progress(n)
                            if (prog in chapters.indices) Text("LANJUT BACA · ${chapters[prog].title}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF30394D)).clickable { openChapter(n, chapters, prog) }.padding(14.dp))
                            Text("DAFTAR CHAPTER", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                        }
                        if (loading && chapters.isEmpty()) item { CircularProgressIndicator(color = Color(0xFF9AB7FF)) }
                        items(chapters.size) { i ->
                            val c = chapters[i]
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NvCard).clickable { openChapter(n, chapters, i) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(if (c.locked) "🔒 ${c.title}" else c.title, color = if (c.locked) NvMuted else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium); if (c.date.isNotBlank()) Text(c.date, color = NvMuted, fontSize = 10.sp) }
                                Text("BACA  ›", color = Color(0xFF9AB7FF), fontSize = 11.sp)
                            }
                        }
                        if (!loading && chapters.isEmpty()) item { Text(error.ifBlank { "Daftar chapter belum ditemukan dari struktur halaman ini." }, color = NvMuted, fontSize = 12.sp) }
                    }
                }
                }
                is NovelPage.Reader -> Column(Modifier.fillMaxSize().background(NvBg).statusBarsPadding()) {
                    NvOldHeader { back() }
                val bg = if (darkReader) NvBg else Color(0xFFF4F0E8)
                val fg = if (darkReader) Color(0xFFE7EAF1) else Color(0xFF242424)
                Column(Modifier.fillMaxSize().background(bg)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.chapter.title, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Aa", color = fg, modifier = Modifier.clickable { fontSize = if (fontSize >= 22f) 16f else fontSize + 1f }.padding(8.dp))
                        Text(if (darkReader) "☼" else "☾", color = fg, modifier = Modifier.clickable { darkReader = !darkReader }.padding(8.dp))
                    }
                    if (loading) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 23.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
                        item { Text(text?.title ?: p.chapter.title, color = fg, fontSize = (fontSize + 3).sp, fontWeight = FontWeight.Bold, lineHeight = (fontSize + 10).sp) }
                        if (text?.paragraphs.isNullOrEmpty()) item { Text(error.ifBlank { "Konten chapter tidak terbaca." }, color = fg, fontSize = fontSize.sp) }
                        items(text?.paragraphs ?: emptyList()) { para ->
                            if (para.startsWith(NOVEL_IMG)) AsyncImage(para.removePrefix(NOVEL_IMG), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.FillWidth)
                            else Text(para, color = fg, fontSize = fontSize.sp, lineHeight = (fontSize * 1.7f).sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("‹ Sebelumnya", color = if (p.index > 0) fg else NvMuted, modifier = Modifier.clickable(enabled = p.index > 0) { openChapter(p.item, p.chapters, p.index - 1) }.padding(8.dp))
                        Text("${p.index + 1}/${p.chapters.size}", color = NvMuted, fontSize = 11.sp)
                        Text("Selanjutnya ›", color = if (p.index < p.chapters.lastIndex) fg else NvMuted, modifier = Modifier.clickable(enabled = p.index < p.chapters.lastIndex) { openChapter(p.item, p.chapters, p.index + 1) }.padding(8.dp))
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun NvOldHeader(onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(24.dp).clickable { onBack() })
        Spacer(Modifier.width(14.dp))
        Text("LEXIAA NOVEL", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("LEXIAA", color = NvMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

private fun sourceFor(n: NovelItem) = NovelSource.values().firstOrNull { it.name.equals(n.source, true) } ?: NovelSource.SAKURA
