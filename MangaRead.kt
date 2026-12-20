package com.lexiaa.music

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// =====================================================================================
//  DETAIL MANGA
// =====================================================================================

@Composable
fun MangaDetail(m0: Manga, ms: MangaStore, nav: MNav) {
    var m by remember { mutableStateOf(m0) }
    var rating by remember { mutableStateOf<Double?>(null) }
    var chapters by remember { mutableStateOf<List<MChapter>>(emptyList()) }
    var loadingCh by remember { mutableStateOf(true) }
    var chErr by remember { mutableStateOf(false) }
    var desc by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    var settings by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(m0.id) {
        try { m = MangaHub.detail(m0) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
        try { rating = MangaHub.rating(m0) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
    }
    var chMsg by remember { mutableStateOf("") }
    LaunchedEffect(m0.id, ms.lang, retry) {
        loadingCh = true; chErr = false; chapters = emptyList()
        try {
            chapters = MangaHub.chapters(m0, ms.lang) { part -> chapters = part; if (part.isNotEmpty()) loadingCh = false }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { chErr = true; chMsg = if (m0.sourceId == Doujin.SRC) (e.message ?: "").take(160) else "" }
        loadingCh = false
    }

    val prog = ms.progressOf(m.id)
    val resumeIdx = prog?.let { p -> chapters.indexOfFirst { it.id == p.chapterId } }?.takeIf { it >= 0 }
    val startIdx = resumeIdx ?: 0
    val shown = remember(chapters, newestFirst) { if (newestFirst) chapters.asReversed() else chapters }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            // ---- header: cover buram + info
            item {
                Box(Modifier.fillMaxWidth()) {
                    if (m.cover != null) AsyncImage(
                        model = mgImg(m.cover), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                            .then(if (Perf.low) Modifier else Modifier.blur(30.dp, BlurredEdgeTreatment.Unbounded))
                    )
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.6f to Color(0xAA0B0E17), 1f to Bg)))
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 22.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
                            Spacer(Modifier.weight(1f))
                            MgIcon(if (ms.isSaved(m.id)) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { ms.toggleSaved(m) }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            MgCover(m.cover, Modifier.size(width = 124.dp, height = 182.dp), RoundedCornerShape(18.dp))
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(m.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (m.author.isNotBlank()) Text(m.author, color = Color(0xFFC9CEDB), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (m.kind.isNotEmpty()) MgTag(m.kind)
                                    if (m.status.isNotBlank()) MgTag(tx(statusLabel(m.status)))
                                    m.year?.let { MgTag(it.toString()) }
                                }
                                if (rating != null) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC857), modifier = Modifier.size(16.dp))
                                    Text(String.format("%.2f", rating), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
            // ---- tombol aksi
            item {
                Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val can = chapters.isNotEmpty()
                    val label = when {
                        prog != null && resumeIdx != null -> tx("Lanjut") + " " + chapters[resumeIdx].label
                        can -> tx("Mulai baca") + " " + chapters[0].label
                        loadingCh -> tx("Memuat bab…")
                        else -> tx("Belum ada bab")
                    }
                    Row(
                        Modifier.weight(1f).height(50.dp).pressable(0.97f) { if (can) nav.push(MDest.Read(m, chapters, startIdx)) }
                            .clip(CircleShape).background(if (can) Color.White else Color.White.copy(alpha = 0.18f)),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.AutoStories, null, tint = if (can) Color.Black else MgMuted, modifier = Modifier.size(20.dp))
                        Text(label, color = if (can) Color.Black else MgMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                    MgIcon(Icons.Rounded.Translate, 50) { settings = true }
                }
            }
            // ---- sinopsis
            if (m.desc.isNotBlank()) item {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp).fillMaxWidth().animateContentSize(tween(200))) {
                    Text(
                        m.desc, color = Color(0xFFC9CEDB), fontSize = 14.sp, lineHeight = 21.sp,
                        maxLines = if (desc) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis
                    )
                    if (m.desc.length > 180) Text(
                        tx(if (desc) "Tutup" else "Selengkapnya"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { desc = !desc }.padding(top = 8.dp)
                    )
                }
            }
            // ---- genre
            if (m.tags.isNotEmpty()) item {
                Spacer(Modifier.height(16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(m.tags) { t ->
                        MgChip(t, false) {
                            if (m.sourceId == Doujin.SRC) return@MgChip // pencarian Doujin cuma per judul, genre nggak bisa dicari
                            if (m.sourceId == Webtoon.SRC) { nav.push(MDest.Browse(MQuery(title = t, origLang = Webtoon.LANGS, heading = t))); return@MgChip }
                            if (m.sourceId == Komiku.SRC || ms.lang == "id") { nav.push(MDest.Browse(MQuery(genre = Komiku.genreSlug(t), heading = t))); return@MgChip }
                            scope.launch {
                                val id = try { MangaDex.tags()[t.lowercase()] } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                                if (id != null) nav.push(MDest.Browse(MQuery(tagId = id, heading = t)))
                            }
                        }
                    }
                }
            }
            // ---- daftar bab
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Bab"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(
                            run {
                                val fromKomiku = chapters.firstOrNull()?.source == Komiku.SRC
                                val fromWebtoon = chapters.firstOrNull()?.source == Webtoon.SRC
                                val fromDoujin = chapters.firstOrNull()?.source == Doujin.SRC
                                val langName = if (fromDoujin) "Doujin" else if (fromWebtoon) "Webtoon" else if (fromKomiku) "Bahasa Indonesia · Komiku" else (MLangs.firstOrNull { it.code == ms.lang }?.name ?: ms.lang)
                                if (chapters.isEmpty()) langName else txf("{n} bab", "n" to chapters.size) + " · " + langName
                            },
                            color = MgMuted, fontSize = 12.sp
                        )
                    }
                    if (chapters.size > 1) MgIcon(Icons.Rounded.SwapVert, 38) { newestFirst = !newestFirst }
                }
            }
            if (loadingCh && chapters.isEmpty()) items(6) {
                Skeleton(Modifier.padding(horizontal = 20.dp, vertical = 5.dp).fillMaxWidth().height(54.dp), RoundedCornerShape(14.dp))
            }
            if (!loadingCh && chapters.isEmpty()) item {
                Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(20.dp), 0.06f).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tx(if (chErr) "Gagal memuat daftar bab." else "Belum ada bab di bahasa ini."),
                        color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                    if (chErr && chMsg.isNotBlank()) Text(chMsg, color = Color(0xFF8A93A8), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        tx(if (chErr) "Coba lagi" else "Ganti bahasa bab"), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp).pressable(0.95f) { if (chErr) retry++ else settings = true }
                            .clip(CircleShape).background(Color.White).padding(horizontal = 20.dp, vertical = 9.dp)
                    )
                }
            }
            items(shown, key = { it.id }) { c ->
                val idx = chapters.indexOfFirst { it.id == c.id }
                val read = ms.isRead(c.id)
                val cur = prog != null && prog.chapterId == c.id
                Row(
                    Modifier.fillMaxWidth().pressable(0.985f) { nav.push(MDest.Read(m, chapters, idx.coerceAtLeast(0))) }
                        .padding(horizontal = 20.dp, vertical = 5.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(14.dp), 0.05f).padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.label + (if (c.title.isNotBlank()) " · " + c.title else ""),
                                color = if (read) MgMuted else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                c.group + (mgAgo(c.publishAt).let { if (it.isNotEmpty()) " · $it" else "" }),
                                color = Color(0xFF6B7285), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (cur && !read && prog != null) Text(txf("hal {n}", "n" to (prog.page + 1)), color = MgBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        else if (read) Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF3DD68C).copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    if (settings) MangaSettingsDialog(ms, showLang = true) { settings = false }
}

private fun statusLabel(s: String) = when (s) {
    "ongoing" -> "Berjalan"
    "completed" -> "Tamat"
    "hiatus" -> "Hiatus"
    "cancelled" -> "Dibatalkan"
    else -> s
}

// =====================================================================================
//  PEMBACA
// =====================================================================================

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** Layar tetap nyala + status bar/nav bar disembunyikan saat kontrol tertutup */
@Composable
private fun ReaderWindowEffect(hideBars: Boolean) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(hideBars) {
        val win = view.context.findActivity()?.window
        val ctl = win?.let { WindowCompat.getInsetsController(it, view) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) ctl?.hide(WindowInsetsCompat.Type.systemBars()) else ctl?.show(WindowInsetsCompat.Type.systemBars())
        onDispose { ctl?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
fun MangaReader(m: Manga, chapters: List<MChapter>, startIndex: Int, ms: MangaStore, nav: MNav) {
    var idx by remember { mutableIntStateOf(startIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))) }
    var overlay by remember { mutableStateOf(true) }
    var settings by remember { mutableStateOf(false) }
    ReaderWindowEffect(hideBars = !overlay && !settings)
    DisposableEffect(Unit) { onDispose { ms.flushProgress() } }

    val ch = chapters.getOrNull(idx)
    if (ch == null) { nav.back(); return }

    key(ch.id, ms.saver) {
        ReaderBody(
            m, chapters, idx, ms, overlay,
            onToggle = { overlay = !overlay },
            onSettings = { settings = true },
            onGo = { idx = it; overlay = true },
            onBack = { nav.back() }
        )
    }
    if (settings) MangaSettingsDialog(ms, showLang = false) { settings = false }
}

@Composable
private fun ReaderBody(
    m: Manga, chapters: List<MChapter>, idx: Int, ms: MangaStore, overlay: Boolean,
    onToggle: () -> Unit, onSettings: () -> Unit, onGo: (Int) -> Unit, onBack: () -> Unit
) {
    val ch = chapters[idx]
    var urls by remember { mutableStateOf<List<String>?>(null) }
    var err by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        urls = null; err = false
        try { urls = MangaHub.pages(ch, ms.saver) } catch (e: CancellationException) { throw e } catch (e: Exception) { err = true }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = urls
        when {
            list == null && !err -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Skeleton(Modifier.size(width = 150.dp, height = 8.dp), CircleShape)
                    Text(tx("Memuat halaman…"), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                }
            }
            list == null || list.isEmpty() -> Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onToggle() }) }, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Text(tx(if (err) "Gagal memuat halaman." else "Bab ini nggak punya halaman."), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                    Text(
                        tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp).pressable(0.95f) { reload++ }.clip(CircleShape).background(Color.White).padding(horizontal = 24.dp, vertical = 10.dp)
                    )
                }
            }
            else -> ReaderPages(m, ch, chapters, idx, list, ms, overlay, onToggle, onGo)
        }

        // ---- bar atas
        AnimatedVisibility(
            overlay, Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(160)) + slideInVertically(tween(220)) { -it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 2 }
        ) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp).mgGlass(RoundedCornerShape(26.dp), 0.10f).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 38) { onBack() }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(m.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ch.label + (if (ch.title.isNotBlank()) " · " + ch.title else ""), color = Color(0xFFC9CEDB), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MgIcon(Icons.Rounded.Tune, 38) { onSettings() }
            }
        }
    }
}

@Composable
private fun BoxScope.ReaderPages(
    m: Manga, ch: MChapter, chapters: List<MChapter>, idx: Int, urls: List<String>, ms: MangaStore,
    overlay: Boolean, onToggle: () -> Unit, onGo: (Int) -> Unit
) {
    val n = urls.size
    val scope = rememberCoroutineScope()
    val mode = ms.readMode
    val saved = remember { ms.progressOf(m.id)?.takeIf { it.chapterId == ch.id && it.page in 1 until n - 1 }?.page ?: 0 }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (mode == 0) saved else 0)
    val pager = rememberPagerState(initialPage = if (mode != 0) saved else 0, pageCount = { n + 1 })
    val cur by remember(mode) { derivedStateOf { (if (mode == 0) listState.firstVisibleItemIndex else pager.currentPage).coerceIn(0, n - 1) } }

    // simpan progres
    LaunchedEffect(cur) { ms.setProgress(m, ch, cur, n) }
    // gulir sampai footer = bab selesai
    val atEnd by remember(mode) { derivedStateOf { (if (mode == 0) listState.firstVisibleItemIndex else pager.currentPage) >= n } }
    LaunchedEffect(atEnd) { if (atEnd) ms.setProgress(m, ch, n - 1, n) }

    val hasNext = idx < chapters.lastIndex
    val hasPrev = idx > 0

    val tap = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onToggle() }) }
    Box(tap) {
        if (mode == 0) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(n, key = { it }) { i -> ReaderImage(urls[i], fit = false) }
                item { ChapterEnd(chapters, idx, hasNext, onGo, onBack = null) }
            }
        } else {
            HorizontalPager(pager, Modifier.fillMaxSize(), reverseLayout = mode == 2, beyondViewportPageCount = 1) { i ->
                if (i < n) ReaderImage(urls[i], fit = true)
                else ChapterEnd(chapters, idx, hasNext, onGo, onBack = null)
            }
        }
    }

    // ---- bar bawah: slider halaman + bab sebelumnya/berikutnya
    AnimatedVisibility(
        overlay, Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(tween(160)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 2 }
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp)
                .mgGlass(RoundedCornerShape(26.dp), 0.10f).padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.Rounded.SkipPrevious, 38, tint = if (hasPrev) Color.White else Color.White.copy(alpha = 0.25f)) { if (hasPrev) onGo(idx - 1) }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${cur + 1} / $n", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (n > 1) {
                        Slider(
                            value = cur.toFloat(),
                            onValueChange = { v ->
                                val t = v.toInt().coerceIn(0, n - 1)
                                scope.launch { if (mode == 0) listState.scrollToItem(t) else pager.scrollToPage(t) }
                            },
                            valueRange = 0f..(n - 1).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                            ),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                }
                MgIcon(Icons.Rounded.SkipNext, 38, tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.25f)) { if (hasNext) onGo(idx + 1) }
            }
        }
    }
}

/** Satu halaman. fit=false: lebar penuh, tinggi ikut gambar (webtoon). fit=true: muat di layar. */
@Composable
private fun ReaderImage(url: String, fit: Boolean) {
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) {
        SubcomposeAsyncImage(
            model = mgImg(url), contentDescription = null,
            contentScale = if (fit) ContentScale.Fit else ContentScale.FillWidth,
            modifier = if (fit) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            loading = {
                Box(Modifier.fillMaxWidth().then(if (fit) Modifier.fillMaxHeight() else Modifier.height(520.dp)).background(Color(0xFF0F1220)), contentAlignment = Alignment.Center) {
                    Skeleton(Modifier.size(width = 120.dp, height = 6.dp), CircleShape)
                }
            },
            error = {
                Column(
                    Modifier.fillMaxWidth().then(if (fit) Modifier.fillMaxHeight() else Modifier.height(260.dp)).background(Color(0xFF0F1220))
                        .pressable(0.99f) { attempt++ },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = MgMuted, modifier = Modifier.size(28.dp))
                    Text(tx("Gagal memuat. Ketuk buat ulang."), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        )
    }
}

/** Kartu akhir bab: lanjut ke bab berikutnya */
@Composable
private fun ChapterEnd(chapters: List<MChapter>, idx: Int, hasNext: Boolean, onGo: (Int) -> Unit, onBack: (() -> Unit)?) {
    Box(Modifier.fillMaxWidth().heightIn(min = 420.dp).background(Color(0xFF0B0E17)).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(26.dp), 0.08f).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF3DD68C), modifier = Modifier.size(34.dp))
            Text(tx("Bab selesai"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            Text(chapters[idx].label, color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            if (hasNext) {
                Row(
                    Modifier.padding(top = 18.dp).fillMaxWidth().height(50.dp).pressable(0.97f) { onGo(idx + 1) }.clip(CircleShape).background(Color.White),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tx("Bab berikutnya") + " · " + chapters[idx + 1].label, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            } else {
                Text(tx("Ini bab terakhir yang tersedia."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
            }
            if (idx > 0) Text(
                tx("Bab sebelumnya") + " · " + chapters[idx - 1].label, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.padding(top = 14.dp).pressable(0.95f) { onGo(idx - 1) }
            )
        }
    }
}
