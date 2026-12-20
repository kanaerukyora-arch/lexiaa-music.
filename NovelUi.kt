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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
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
    data class Detail(val item: NovelItem) : NovelPage()
    data class Reader(val item: NovelItem, val chapter: NovelChapter, val chapters: List<NovelChapter>, val index: Int) : NovelPage()
}

@Composable
fun NovelApp(onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { NovelStore.get(context) }
    remember { NovelScraper.init(context) }
    var source by remember { mutableStateOf(NovelSource.SAKURA) }
    var page by remember { mutableStateOf<NovelPage>(NovelPage.Home) }
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<NovelItem>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<NovelChapter>>(emptyList()) }
    var selected by remember { mutableStateOf<NovelItem?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) } // 0 jelajah, 1 tersimpan, 2 riwayat
    var genre by remember { mutableStateOf<String?>(null) }
    var catalogPage by remember { mutableIntStateOf(1) }
    var canMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var skipReload by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf<NovelText?>(null) }
    var fontSize by remember { mutableFloatStateOf(18f) }
    var darkReader by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun loadCatalog(search: String = query) {
        scope.launch {
            loading = true; error = ""; catalogPage = 1; canMore = false; tab = 0
            // Arch dibuka lewat WebView (lebih lambat): jangan jadi tujuan lompat otomatis, dan kalau Arch yang dipilih, tampilkan errornya apa adanya
            val order = if (source == NovelSource.ARCH) listOf(source) else listOf(source) + NovelSource.values().filter { it != source && it != NovelSource.ARCH }
            var lastErr = ""
            var done = false
            for (s in order) {
                try {
                    val r = if (search.isBlank()) NovelScraper.latest(s, 1, genre.takeIf { s == NovelSource.SAKURA }) else NovelScraper.search(s, search)
                    if (r.isNotEmpty()) { items = r; canMore = r.size >= 10; if (s != source) { skipReload = true; source = s }; done = true; break }
                    lastErr = "Tidak ada hasil di ${s.label}"
                } catch (e: CancellationException) { throw e } catch (e: Exception) { lastErr = "${s.label}: ${e.message ?: "gagal memuat"}" }
            }
            if (!done) { items = emptyList(); error = lastErr.ifBlank { "Gagal memuat katalog" } }
            loading = false
        }
    }
    fun loadMore() {
        if (loadingMore) return
        scope.launch {
            loadingMore = true
            try {
                val next = catalogPage + 1
                val r = if (query.isBlank()) NovelScraper.latest(source, next, genre.takeIf { source == NovelSource.SAKURA }) else NovelScraper.search(source, query, next)
                val known = items.map { it.url }.toSet()
                val fresh = r.filter { it.url !in known }
                if (fresh.isEmpty()) canMore = false else { items = items + fresh; catalogPage = next }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { canMore = false }
            finally { loadingMore = false }
        }
    }
    fun openNovel(n: NovelItem) {
        selected = n; store.opened(n); page = NovelPage.Detail(n); loading = true; error = ""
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
    fun back() { page = when (val p = page) { is NovelPage.Reader -> NovelPage.Detail(p.item); is NovelPage.Detail -> NovelPage.Home; NovelPage.Home -> { onClose(); NovelPage.Home } } }
    BackHandler { back() }
    LaunchedEffect(source) { if (skipReload) skipReload = false else if (page == NovelPage.Home) loadCatalog() }

    Column(Modifier.fillMaxSize().background(NvBg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(24.dp).clickable { back() })
            Spacer(Modifier.width(14.dp))
            Text("LEXIAA NOVEL", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("LEXIAA", color = NvMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        AnimatedContent(page, transitionSpec = { (slideInHorizontally { it / 8 } + fadeIn()) togetherWith fadeOut() }, label = "novel_page") { p ->
            when (p) {
                NovelPage.Home -> {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NvCard).padding(5.dp)) {
                            NovelSource.values().forEach { s ->
                                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (source == s) Color(0xFF30394D) else Color.Transparent).clickable { source = s }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                    Text(s.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NvCard).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Search, null, tint = NvMuted)
                            Spacer(Modifier.width(10.dp))
                            BasicTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp), decorationBox = { inner -> if (query.isEmpty()) Text("Cari judul novel...", color = NvMuted); inner() })
                            Text("CARI", color = Color(0xFF9AB7FF), fontSize = 12.sp, modifier = Modifier.clickable { loadCatalog() })
                        }
                        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NvCard).padding(5.dp)) {
                            listOf("Jelajah", "Tersimpan ${store.saved.size}", "Riwayat").forEachIndexed { i, label ->
                                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (tab == i) Color(0xFF30394D) else Color.Transparent).clickable { tab = i }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (tab == 0 && source == NovelSource.SAKURA) LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp), contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { GenreChip("Semua", genre == null) { genre = null; query = ""; loadCatalog("") } }
                            items(NOVEL_GENRES) { g -> GenreChip(g.replace('-', ' ').replaceFirstChar { it.uppercase() }, genre == g) { genre = g; query = ""; loadCatalog("") } }
                        }
                        Row(Modifier.padding(horizontal = 18.dp).padding(top = 14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(when {
                                tab == 1 -> "Novel tersimpan"
                                tab == 2 -> "Terakhir dibuka"
                                query.isNotBlank() -> "Hasil pencarian"
                                genre != null && source == NovelSource.SAKURA -> "Genre: " + genre!!.replace('-', ' ').replaceFirstChar { it.uppercase() }
                                else -> "Pembaruan terbaru"
                            }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        }
                        when {
                            tab != 0 -> {
                                val list = if (tab == 1) store.saved else store.history
                                if (list.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text(if (tab == 1) "Belum ada novel tersimpan." else "Belum ada riwayat baca.", color = NvMuted) }
                                else LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    items(list.toList(), key = { it.id }) { n -> NovelCard(n, store.isSaved(n)) { openNovel(n) } }
                                }
                            }
                            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFF9AB7FF)) }
                            error.isNotBlank() -> Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(error, color = NvMuted, fontSize = 13.sp)
                                    Text("COBA LAGI", color = Color(0xFF9AB7FF), fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(10.dp)).background(NvCard).clickable { loadCatalog() }.padding(horizontal = 18.dp, vertical = 10.dp))
                                }
                            }
                            items.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text("Belum ada hasil. Coba cari judul lain.", color = NvMuted) }
                            else -> LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                items(items, key = { it.id }) { n -> NovelCard(n, store.isSaved(n)) { openNovel(n) } }
                                if (canMore) item {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        if (loadingMore) CircularProgressIndicator(color = Color(0xFF9AB7FF))
                                        else Text("MUAT LEBIH BANYAK", color = Color(0xFF9AB7FF), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(NvCard).clickable { loadMore() }.padding(horizontal = 18.dp, vertical = 10.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                is NovelPage.Detail -> {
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
                is NovelPage.Reader -> {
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

private fun sourceFor(n: NovelItem) = NovelSource.values().firstOrNull { it.name.equals(n.source, true) } ?: if (n.source.equals("mg", true)) NovelSource.MEIO else NovelSource.SAKURA

@Composable
private fun GenreChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) Color(0xFF3B4D78) else NvCard).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
private fun NovelCard(n: NovelItem, saved: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NvCard).clickable { onClick() }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(n.cover, null, Modifier.width(68.dp).height(94.dp).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sourceFor(n).label, color = Color(0xFF9AB7FF), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
            if (n.synopsis.isNotBlank()) Text(n.synopsis, color = NvMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        }
        Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null, tint = NvMuted, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}
