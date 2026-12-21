package com.lexiaa.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Genre yang ada di filter Arch (nama persis seperti tombol di situsnya). */
val ARCH_GENRES = listOf(
    "Romance", "Comedy", "Slice Of Life", "School Life", "Drama", "Fantasy", "Harem", "Action", "Adventure",
    "Supernatural", "Ecchi", "Isekai", "Mystery", "Psychological", "Yuri", "Horror", "Seinen", "Reincarnation"
)

private val NvSoft = Color(0xFFC9CEDB)

/** Latar halaman bergaya Manga: gradasi biru tua ke warna dasar. */
@Composable
fun NvPageBackground(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg)), content = content)
}

@Composable
private fun NvHeader(title: String, sub: String, onBack: () -> Unit, hPad: androidx.compose.ui.unit.Dp = 20.dp, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = hPad, end = hPad, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = MgMuted, fontSize = 12.sp, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

/** Muncul perlahan (fade + naik sedikit) saat item pertama kali masuk layar; dipakai di beranda, grid, dan halaman detail. */
@Composable
internal fun Reveal(index: Int = 0, content: @Composable () -> Unit) {
    val a = remember { Animatable(if (Perf.low) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (Perf.low) return@LaunchedEffect
        delay((index % 6) * 70L)
        a.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 40f }) { content() }
}

@Composable
private fun NvSectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Reveal {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (onMore != null) MgIcon(Icons.AutoMirrored.Rounded.ArrowForward, 34, onClick = onMore)
        }
    }
}

/** Filter negara (kode situs Arch). null = semua. */
val ARCH_COUNTRIES: List<Pair<String?, String>> = listOf(
    null to "Semua", "JP" to "Jepang", "KR" to "Korea", "CN" to "Cina", "EN" to "Inggris", "ID" to "Lokal"
)

fun nvCountryHeading(code: String?): String = when (code) {
    "JP" -> "Novel Jepang"
    "KR" -> "Novel Korea"
    "CN" -> "Novel Cina"
    "EN" -> "Novel Inggris"
    "ID" -> "Karya lokal"
    else -> "Semua novel"
}

@Composable
internal fun NvCountryRow(selected: String?, hPad: androidx.compose.ui.unit.Dp = 20.dp, onSelect: (code: String?, label: String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = hPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ARCH_COUNTRIES) { (code, label) -> MgChip(label, code == selected) { onSelect(code, label) } }
    }
}

@Composable
internal fun NvGenreRow(selected: String?, hPad: androidx.compose.ui.unit.Dp = 20.dp, onSelect: (String?) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = hPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ARCH_GENRES) { g -> MgChip(g, g == selected) { onSelect(if (g == selected) null else g) } }
    }
}

/** Kode negara dari baris info kartu ("JP · LN · Ongoing" -> "JP"). */
private fun kindOf(n: NovelItem): String? = n.synopsis.substringBefore(" · ").trim().takeIf { it.length == 2 && it.all { c -> c.isUpperCase() } }

@Composable
private fun NvPoster(n: NovelItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val kind = kindOf(n)
    Column(modifier.pressable(0.96f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            MgCover(n.cover, Modifier.fillMaxSize())
            if (kind != null) Text(
                kind, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(n.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
    }
}

@Composable
private fun NvPosterRow(list: List<NovelItem>?, onOpen: (NovelItem) -> Unit) {
    if (list == null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { Skeleton(Modifier.width(118.dp).aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
    } else if (list.isEmpty()) Text("Belum ada data.", color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
    else Entrance(0) {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { n -> NvPoster(n, Modifier.width(118.dp)) { onOpen(n) } }
        }
    }
}

@Composable
private fun NvContinueCard(n: NovelItem, index: Int, onClick: () -> Unit) {
    Row(
        Modifier.width(270.dp).pressable(0.97f, onClick).mgGlass(RoundedCornerShape(20.dp), 0.07f).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MgCover(n.cover, Modifier.size(width = 56.dp, height = 80.dp), RoundedCornerShape(12.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(n.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (index >= 0) "Terakhir: bab ke-${index + 1}" else "Belum mulai baca", color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

// ---- hero: carousel

@Composable
private fun NvHero(list: List<NovelItem>, label: String, onOpen: (NovelItem) -> Unit) {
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
            val a = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.35f
            NvHeroCard(list[i], label, i, list.size, Modifier.graphicsLayer { alpha = a; val s = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.05f; scaleX = s; scaleY = s }) { onOpen(list[i]) }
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
private fun NvHeroCard(n: NovelItem, label: String, index: Int, total: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().height(340.dp).pressable(0.985f, onClick).surfaceCard(shape)) {
        if (n.cover != null) {
            AsyncImage(
                model = mgImg(n.cover), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (Perf.low) Modifier else Modifier.blur(26.dp, BlurredEdgeTreatment.Unbounded))
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x44000000), 0.5f to Color(0x66080B14), 1f to Color(0xEE0B0E17))))
        Text(
            label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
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
            MgCover(n.cover, Modifier.size(width = 92.dp, height = 134.dp), RoundedCornerShape(14.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(n.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
                if (n.author.isNotBlank()) Text(n.author, color = NvSoft, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                if (n.genres.isNotEmpty()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    n.genres.take(3).forEach { MgTag(it) }
                }
                if (n.synopsis.isNotBlank()) Text(n.synopsis, color = MgMuted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun NvError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Gagal memuat", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(message, color = MgMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
        Box(Modifier.padding(top = 14.dp)) { MgChip("Coba lagi", true, onRetry) }
    }
}

// =====================================================================================
//  BERANDA
// =====================================================================================

@Composable
internal fun NovelHomeScreen(
    arch: ArchScraper.ArchHome?,
    error: String,
    store: NovelStore,
    listState: LazyListState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onLibrary: () -> Unit,
    onOpen: (NovelItem) -> Unit,
    onBrowse: (heading: String, country: String?, genre: String?) -> Unit,
    onRetry: () -> Unit
) {
    NvPageBackground {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            // ---- header
            item {
                NvHeader("Lexiaa Novel", "Jepang, Korea, Cina, Inggris & karya lokal", onBack) {
                    MgIcon(Icons.Rounded.Search) { onSearch() }
                    MgIcon(Icons.Rounded.Bookmarks) { onLibrary() }
                }
            }
            // ---- filter negara
            item {
                Spacer(Modifier.height(18.dp))
                Reveal(1) { NvCountryRow(null) { code, label -> if (code != null) onBrowse(nvCountryHeading(code), code, null) } }
            }
            // ---- hero
            item {
                Spacer(Modifier.height(18.dp))
                val hero = arch?.hero
                if (error.isNotBlank() && hero == null) NvError(error, onRetry)
                else if (hero == null) Skeleton(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(340.dp), RoundedCornerShape(28.dp))
                else if (hero.isNotEmpty()) Entrance(1) { NvHero(hero, "Top Spotlight", onOpen) }
            }
            // ---- genre
            item {
                Spacer(Modifier.height(18.dp))
                Reveal(2) { NvGenreRow(null) { g -> if (g != null) onBrowse(g, null, g) } }
            }
            // ---- lanjut baca
            if (store.history.isNotEmpty()) {
                item { NvSectionHeader("Lanjut baca") }
                item {
                    Reveal {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(store.history.take(10), key = { it.id }) { n -> NvContinueCard(n, store.progress(n)) { onOpen(n) } }
                        }
                    }
                }
            }
            archSections(arch, error, onOpen, onBrowse)
            item {
                Text(
                    "Sumber: archtranslation.com. Bab dibaca langsung dari situs sumbernya.",
                    color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.updateList(rows: List<NovelUpdateRow>?, onOpen: (NovelItem) -> Unit) {
    item {
        if (rows == null) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(5) { Skeleton(Modifier.fillMaxWidth().height(62.dp), RoundedCornerShape(14.dp)) }
        } else if (rows.isEmpty()) Text("Belum ada update.", color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
        else Entrance(0) {
            Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f)) {
                rows.forEachIndexed { i, r ->
                    Row(
                        Modifier.fillMaxWidth().pressable(0.99f) { onOpen(r.item) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MgCover(r.item.cover, Modifier.size(width = 44.dp, height = 62.dp), RoundedCornerShape(10.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(r.item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (r.line.isNotBlank()) Text(r.line, color = NvSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (r.sub.isNotBlank()) Text(r.sub, color = MgMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (r.ago.isNotBlank()) Text(r.ago, color = MgMuted, fontSize = 11.sp)
                    }
                    if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 12.dp), color = Color.White.copy(alpha = 0.07f))
                }
            }
        }
    }
}

/** Baris daftar "update terbaru": judul, bab terbaru, dan waktu rilis. */
private class NovelUpdateRow(val item: NovelItem, val line: String, val sub: String, val ago: String)

private fun androidx.compose.foundation.lazy.LazyListScope.archSections(
    h: ArchScraper.ArchHome?, error: String,
    onOpen: (NovelItem) -> Unit, onBrowse: (String, String?, String?) -> Unit
) {
    if (error.isNotBlank() && h == null) return
    item { NvSectionHeader("Update terbaru") { onBrowse("Update terbaru", null, null) } }
    updateList(h?.latest?.take(8)?.map { NovelUpdateRow(it.item, it.chapter, it.item.author, it.ago) }, onOpen)
    item { NvSectionHeader("Top novel Jepang") { onBrowse("Novel Jepang", "JP", null) } }
    item { NvPosterRow(h?.japan, onOpen) }
    item { NvSectionHeader("Paling populer") }
    item { NvPosterRow(h?.popular, onOpen) }
    item { NvSectionHeader("Novel Korea, Cina & Inggris") { onBrowse("Korea, Cina & Inggris", "KR,CN,EN", null) } }
    item { NvPosterRow(h?.intl, onOpen) }
    item { NvSectionHeader("Karya lokal Indonesia") { onBrowse("Karya lokal Indonesia", "ID", null) } }
    item { NvPosterRow(h?.local, onOpen) }
}

// =====================================================================================
//  GRID: jelajah per genre/negara, pencarian, koleksi
// =====================================================================================

@Composable
fun NovelGridScreen(
    title: String,
    sub: String,
    items: List<NovelItem>,
    loading: Boolean,
    loadingMore: Boolean,
    canMore: Boolean,
    error: String,
    emptyText: String,
    onBack: () -> Unit,
    onOpen: (NovelItem) -> Unit,
    onMore: () -> Unit,
    onRetry: () -> Unit,
    topContent: @Composable () -> Unit = {}
) {
    NvPageBackground {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    NvHeader(title, sub, onBack, 6.dp)
                    Box(Modifier.padding(horizontal = 6.dp)) { topContent() }
                    Spacer(Modifier.height(6.dp))
                }
            }
            when {
                loading && items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
                }
                error.isNotBlank() && items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(top = 20.dp)) { NvError(error, onRetry) } }
                items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(emptyText, color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, top = 40.dp))
                }
                else -> {
                    itemsIndexed(items, key = { _, n -> n.id }) { i, n -> Reveal(i % 3) { NvPoster(n, Modifier.padding(horizontal = 6.dp)) { onOpen(n) } } }
                    if (canMore) item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            if (loadingMore) CircularProgressIndicator(color = Color.White)
                            else MgChip("Muat lebih banyak", false, onMore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NovelSearchField(query: String, onQuery: (String) -> Unit, onSubmit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp).mgGlass(RoundedCornerShape(18.dp), 0.07f).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = MgMuted)
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            query, onQuery, modifier = Modifier.weight(1f), singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { inner -> if (query.isEmpty()) Text("Cari judul novel...", color = MgMuted, fontSize = 15.sp); inner() }
        )
        Text("CARI", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.pressable(0.92f) { onSubmit() }.padding(start = 10.dp))
    }
}

// =====================================================================================
//  PENCARIAN: kolom cari + filter genre + grid cover (rekomendasi acak sebelum mencari)
// =====================================================================================

@Composable
private fun NvCard(n: NovelItem, onClick: () -> Unit) {
    val kind = kindOf(n)
    val info = n.synopsis.split(" · ").drop(if (kind != null) 1 else 0).joinToString(" · ").takeIf { it.isNotBlank() && !it.contains("dimuat saat dibuka") }
    Column(Modifier.fillMaxWidth().pressable(0.97f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f)) {
            MgCover(n.cover, Modifier.fillMaxSize(), RoundedCornerShape(20.dp))
            if (kind != null) Text(
                kind, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
        if (n.genres.isNotEmpty()) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            n.genres.take(2).forEach { MgTag(it) }
        }
        Text(n.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
        if (info != null) Text(info, color = MgMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelSearchScreen(
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    genre: String?,
    onGenre: (String?) -> Unit,
    items: List<NovelItem>,
    recs: List<NovelItem>,
    showRecs: Boolean,
    loading: Boolean,
    error: String,
    emptyText: String,
    onShuffle: () -> Unit,
    onBack: () -> Unit,
    onOpen: (NovelItem) -> Unit,
    onRetry: () -> Unit
) {
    var genresOpen by remember { mutableStateOf(true) }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    NvPageBackground {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(span = full) { NvHeader("Cari novel", "Judul, genre, atau jelajahi rekomendasi", onBack, 0.dp) }
            item(span = full) {
                Reveal(0) {
                    Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(26.dp), 0.07f).padding(16.dp)) {
                        // kolom cari
                        Row(
                            Modifier.fillMaxWidth().mgGlass(CircleShape, 0.05f).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = MgMuted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            BasicTextField(
                                query, onQuery, modifier = Modifier.weight(1f), singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                                cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                                decorationBox = { inner -> if (query.isEmpty()) Text("Cari novel...", color = MgMuted, fontSize = 15.sp); inner() }
                            )
                            if (query.isNotEmpty()) Icon(
                                Icons.Rounded.Close, null, tint = MgMuted,
                                modifier = Modifier.padding(horizontal = 8.dp).size(18.dp).pressable(0.85f) { onQuery("") }
                            )
                            Text(
                                "Cari", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.pressable(0.94f) { onSubmit() }.clip(CircleShape).background(Color.White).padding(horizontal = 18.dp, vertical = 9.dp)
                            )
                        }
                        // filter genre
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("FILTER GENRE", color = MgMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                            Text(
                                if (genresOpen) "Sembunyikan" else "Tampilkan", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                                modifier = Modifier.pressable(0.95f) { genresOpen = !genresOpen }.mgGlass(CircleShape, 0.06f).padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        AnimatedVisibility(genresOpen, enter = fadeIn(tween(260)) + expandVertically(tween(300)), exit = fadeOut(tween(160)) + shrinkVertically(tween(220))) {
                            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ARCH_GENRES.forEach { g -> MgChip(g, g == genre) { onGenre(if (g == genre) null else g) } }
                            }
                        }
                        if (genre != null || query.isNotBlank()) Text(
                            "Hapus semua", color = Color(0xFF9AB7FF), fontSize = 12.sp,
                            modifier = Modifier.align(Alignment.End).padding(top = 12.dp).pressable(0.95f) { onQuery(""); onGenre(null) }
                        )
                    }
                }
            }
            item(span = full) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            showRecs -> "Rekomendasi untukmu"
                            query.isBlank() && genre != null -> "Genre: $genre"
                            else -> "Hasil pencarian" + if (items.isNotEmpty()) " · ${items.size}" else ""
                        },
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                    )
                    if (showRecs) MgIcon(Icons.Rounded.Refresh, 36) { onShuffle() }
                }
            }
            val list = (if (showRecs) recs else items).distinctBy { it.id }
            when {
                showRecs && list.isEmpty() -> items(4) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.72f), RoundedCornerShape(20.dp)) }
                !showRecs && loading && list.isEmpty() -> item(span = full) {
                    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
                }
                !showRecs && error.isNotBlank() && list.isEmpty() -> item(span = full) { NvError(error, onRetry) }
                list.isEmpty() -> item(span = full) { Text(emptyText, color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp)) }
                else -> itemsIndexed(list, key = { _, n -> n.id }) { i, n -> Reveal(i % 2) { NvCard(n) { onOpen(n) } } }
            }
        }
    }
}
