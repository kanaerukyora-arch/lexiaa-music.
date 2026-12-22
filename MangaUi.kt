package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// =====================================================================================
//  WARNA & KOMPONEN BERSAMA (gaya glass minimalis Lexiaa)
// =====================================================================================

val MgMuted = Color(0xFF9AA0B0)
val MgBlue = Color(0xFF2F6BFF)
val MgTop = Color(0xFF1B2547)

/** Efek kaca: dasar gelap tembus pandang + kilau tipis + garis tepi gradasi. Mode performa Rendah: solid biasa. */
fun Modifier.mgGlass(shape: Shape = RoundedCornerShape(20.dp), a: Float = 0.10f): Modifier =
    if (Perf.low) this.clip(shape).background(Color(0xF01A1F2E)).border(1.dp, Color.White.copy(alpha = 0.08f), shape)
    else this.clip(shape)
        .background(Color(0x99121726))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = a + 0.05f), Color.White.copy(alpha = a * 0.4f))))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.12f))),
            shape
        )

/** Model gambar untuk Coil. Gambar Komiku ditambah header Referer biar nggak ditolak CDN-nya. */
@Composable
fun mgImg(url: String?): Any? {
    if (url == null) return null
    if (Webtoon.isCdnImage(url) || Webtoon.isApiImage(url)) {
        val ctx = LocalContext.current
        return remember(url) {
            val b = ImageRequest.Builder(ctx)
            if (Webtoon.isApiImage(url) || Webtoon.proxyImages) {
                b.data(if (Webtoon.isApiImage(url)) url else Webtoon.proxied(url))
                    .addHeader("Authorization", "Bearer " + BuildConfig.WEBTOON_KEY)
            } else {
                b.data(url).addHeader("Referer", Webtoon.REFERER)
            }
            b.build()
        }
    }
    if (Doujin.isImage(url)) {
        val ctx = LocalContext.current
        return remember(url) {
            ImageRequest.Builder(ctx).data(url)
                .addHeader("Referer", Doujin.referer(url))
                .addHeader("User-Agent", Doujin.UA)
                .build()
        }
    }
    if (!Komiku.isKomikuImage(url)) return url
    val ctx = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(ctx).data(url)
            .addHeader("Referer", Komiku.REFERER)
            .addHeader("User-Agent", Komiku.UA)
            .build()
    }
}

@Composable
fun MgIcon(icon: ImageVector, size: Int = 42, tint: Color = Color.White, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).pressable(0.88f, onClick).mgGlass(CircleShape, 0.10f),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.5f).dp)) }
}

@Composable
fun MgChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Color.White else Color.Transparent, tween(180), label = "chip")
    Text(
        text, color = if (selected) Color.Black else Color.White, fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.pressable(0.94f, onClick).mgGlass(CircleShape, 0.08f).background(bg)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun MgTag(text: String) {
    Text(
        text, color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp, maxLines = 1,
        modifier = Modifier.mgGlass(CircleShape, 0.08f).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** Pilihan segmen kaca; yang aktif jadi pil putih yang geser halus */
@Composable
fun MgSegment(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.06f).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, name ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) Color.White else Color.Transparent, tween(200), label = "seg")
            Box(
                Modifier.weight(1f).height(38.dp).pressable(0.96f) { onSelect(i) }.clip(RoundedCornerShape(12.dp)).background(bg),
                contentAlignment = Alignment.Center
            ) {
                Text(tx(name), color = if (sel) Color.Black else Color.White, fontSize = if (options.size > 5) 12.sp else 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
fun MgCover(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(14.dp)) {
    val u = url?.let { if (Perf.low) it.replace(".512.jpg", ".256.jpg") else it }
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A))))) {
        if (u != null) AsyncImage(model = mgImg(u), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Kartu poster: cover + judul (dipakai baris horizontal & grid) */
@Composable
fun MgPoster(m: Manga, modifier: Modifier = Modifier, showKind: Boolean = false, onClick: () -> Unit) {
    Column(modifier.pressable(0.96f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            MgCover(m.cover, Modifier.fillMaxSize())
            if (showKind && m.kind.isNotEmpty()) {
                Text(
                    m.kind, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp).mgGlass(CircleShape, 0.12f).padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Text(m.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
    }
}

private suspend fun <T> mgTry(block: suspend () -> T): T? =
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

// =====================================================================================
//  ROOT: tumpukan layar manga (menutupi seluruh aplikasi, musik tetap jalan di latar)
// =====================================================================================

/** State halaman Jelajah/Cari manga; disimpan di MDest.Browse biar tetap ada pas balik dari detail. */
class MBrowseState {
    var text by mutableStateOf("")
    val res = mutableStateListOf<Manga>()
    var total by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var err by mutableStateOf(false)
    var loadKey by mutableIntStateOf(0)
    var sig: String? = null
    var focused = false
    val sugg = mutableStateListOf<Manga>()
    var suggBusy by mutableStateOf(false)
    val grid = LazyGridState()
    val suggGrid = LazyGridState()
}

sealed class MDest {
    data class Browse(val q: MQuery, val search: Boolean = false, val s: MBrowseState = MBrowseState()) : MDest()
    data class Detail(val m: Manga) : MDest()
    data class Read(val m: Manga, val chapters: List<MChapter>, val index: Int) : MDest()
    object Library : MDest()
}

class MNav(val push: (MDest) -> Unit, val back: () -> Unit)

@Composable
fun MangaApp(initialSearch: String? = null, locked: Boolean = false, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ms = remember { MangaStore.get(ctx) }
    val stack = remember { mutableStateListOf<MDest>() }
    val nav = remember { MNav(push = { stack.add(it) }, back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else onClose() }) }
    val home = remember { MangaHomeData() }
    val homeList = rememberLazyListState()
    val hub = remember { DoujinHubState() }
    val isDoujin = Doujin.isKind(MKinds[ms.kind].langs)
    // keluar dari Doujin: dari sidebar = tutup; dari pilihan jenis bacaan = balik ke Beranda manga
    val leaveHub = { if (locked) onClose() else ms.chooseKind(0) }
    // dari tombol Lexiaa AI: langsung buka halaman Cari dengan judul itu
    LaunchedEffect(initialSearch) {
        val q = initialSearch?.trim().orEmpty()
        if (q.isNotEmpty() && stack.isEmpty()) stack.add(MDest.Browse(MQuery(), true, MBrowseState().also { it.text = q; it.focused = true }))
    }
    LaunchedEffect(ms.kind, ms.lang, ms.djType, Doujin.lockType, Doujin.lockGenre) { if (!isDoujin) home.load(ms) } // di sini (bukan di Beranda) biar nggak batal pas pindah layar

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) { // blokir ketukan tembus ke aplikasi di belakang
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
            label = "manga"
        ) { d ->
            when (d) {
                null -> if (isDoujin) DoujinHub(ms, hub, nav, leaveHub) else MangaHome(ms, home, homeList, nav, onClose, locked)
                is MDest.Browse -> MangaBrowse(ms, nav, d.q, d.search, d.s)
                is MDest.Detail -> MangaDetail(d.m, ms, nav)
                is MDest.Read -> MangaReader(d.m, d.chapters, d.index, ms, nav)
                MDest.Library -> MangaLibrary(ms, nav)
            }
        }
    }
    BackHandler(stack.isEmpty()) { if (!isDoujin) onClose() else if (hub.tab != 0) hub.tab = 0 else leaveHub() }
    BackHandler(stack.isNotEmpty()) { nav.back() }
}

// =====================================================================================
//  BERANDA MANGA
// =====================================================================================

class MangaHomeData {
    var key by mutableStateOf("")
    var hero by mutableStateOf<List<Manga>?>(null)
    var latest by mutableStateOf<List<LatestItem>?>(null)
    val rows = mutableStateMapOf<String, List<Manga>>()
    var failed by mutableStateOf(false)

    suspend fun load(ms: MangaStore) {
        val k = "${ms.kind}|${ms.lang}|${ms.djType}|${Doujin.lockType}|${Doujin.lockGenre}"
        if (k == key && !failed) return
        key = ""; hero = null; latest = null; rows.clear(); failed = false
        val langs = MKinds[ms.kind].langs
        val lang = ms.lang
        if (Doujin.isKind(langs)) {
            // Doujin: satu pencarian "semua judul" (di-cache), dibagi ke hero + update terbaru + baris
            val all = mgTry { Doujin.home() }
            hero = all?.take(10) ?: emptyList()
            latest = mgTry { Doujin.latest(8) } ?: emptyList()
            rows["new"] = all?.take(15) ?: emptyList()
            rows["pop"] = all?.sortedByDescending { Doujin.rating(it) ?: 0.0 }?.take(15) ?: emptyList()
            rows["top"] = all?.shuffled()?.take(15) ?: emptyList()
            failed = all.isNullOrEmpty()
            key = k
            return
        }
        if (Webtoon.isKind(langs)) {
            // Webtoon: satu panggilan /home, dibagi ke hero + 3 baris
            val all = mgTry { Webtoon.home() }
            hero = all?.take(10) ?: emptyList()
            latest = emptyList()
            rows["pop"] = all?.take(15) ?: emptyList()
            rows["new"] = all?.drop(15)?.take(15) ?: emptyList()
            rows["top"] = all?.shuffled()?.take(15) ?: emptyList()
            failed = all.isNullOrEmpty()
            key = k
            return
        }
        val defs = if (lang == "id") listOf("pop" to "followedCount", "new" to "createdAt", "top" to "random")
                   else listOf("pop" to "followedCount", "top" to "rating", "new" to "createdAt")
        coroutineScope {
            launch {
                hero = mgTry { MangaHub.list(MQuery(order = "followedCount", origLang = langs, createdSince = MangaDex.sinceDays(90)), lang, 0, 10).items } ?: emptyList()
            }
            launch { latest = mgTry { MangaHub.latest(lang, langs, 8) } ?: emptyList() }
            defs.forEach { (name, order) ->
                launch { rows[name] = mgTry { MangaHub.list(MQuery(order = order, origLang = langs), lang, 0, 15).items } ?: emptyList() }
            }
        }
        if (hero.isNullOrEmpty()) hero = rows["pop"]?.take(8) ?: emptyList()
        failed = hero.isNullOrEmpty() && latest.isNullOrEmpty() && rows.values.all { it.isEmpty() }
        key = k // baru dianggap selesai kalau seluruh pemuatan tuntas (kalau dibatalin di tengah, nanti dimuat ulang)
    }
}

private val GenreNames = listOf("Action", "Romance", "Comedy", "Fantasy", "Drama", "Isekai", "Slice of Life", "Adventure", "Horror", "Sci-Fi", "Mystery", "School Life", "Martial Arts", "Psychological", "Sports")

@Composable
fun MangaHome(ms: MangaStore, data: MangaHomeData, listState: LazyListState, nav: MNav, onClose: () -> Unit, locked: Boolean = false) {
    Doujin.init(LocalContext.current)
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    val langs = MKinds[ms.kind].langs
    val loading = data.hero == null
    var askAdult by remember { mutableStateOf(false) }

    fun openGenre(name: String) {
        if (Doujin.isKind(langs)) return // genre Doujin nggak bisa dicari (API cuma cari judul)
        if (Webtoon.isKind(langs)) { nav.push(MDest.Browse(MQuery(title = name, origLang = langs, heading = name))); return }
        if (ms.lang == "id") { nav.push(MDest.Browse(MQuery(genre = Komiku.genreSlug(name), origLang = langs, heading = name))); return }
        scope.launch {
            val id = mgTry { MangaDex.tags() }?.get(name.lowercase()) ?: return@launch
            nav.push(MDest.Browse(MQuery(tagId = id, origLang = langs, heading = name)))
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.42f to Bg, 1f to Bg))) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
            // ---- header
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onClose() }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("Lexiaa Manga", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(if (locked) (if (Doujin.isKind(langs)) "Doujin 18+ · " + mapOf("desu" to "Doujindesu", "dojing" to "Dojing", "komiktap" to "Komiktap", "komdew" to "KomikDewasa", "area" to "AreaKomik")[Doujin.only].orEmpty() else MKinds[ms.kind].label + " saja") else if (Doujin.isKind(langs)) "Doujin 18+" else "MangaDex + Komiku + Webtoon · " + (MLangs.firstOrNull { it.code == ms.lang }?.name ?: ms.lang), color = MgMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MgIcon(Icons.Rounded.Search) { nav.push(MDest.Browse(MQuery(origLang = langs), true)) }
                        MgIcon(Icons.Rounded.Bookmarks) { nav.push(MDest.Library) }
                        MgIcon(Icons.Rounded.Tune) { settings = true }
                    }
                }
            }
            // ---- jenis bacaan
            if (!locked) item {
                Spacer(Modifier.height(18.dp))
                Entrance(0) {
                    Box(Modifier.padding(horizontal = 20.dp)) {
                        MgSegment(MKinds.map { it.label }, ms.kind) { i -> if (MKinds[i].langs == Doujin.LANGS && !ms.adultOk) askAdult = true else ms.chooseKind(i) }
                    }
                }
            }
            // ---- hero
            item {
                Spacer(Modifier.height(18.dp))
                Entrance(1) {
                    val hero = data.hero
                    if (hero == null) Skeleton(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(340.dp), RoundedCornerShape(28.dp))
                    else if (hero.isNotEmpty()) MangaHero(hero, ms) { nav.push(MDest.Detail(it)) }
                    else if (data.failed) MangaError(if (Doujin.isKind(langs)) Doujin.lastError.ifBlank { null } else null) { scope.launch { data.key = ""; data.load(ms) } }
                }
            }
            // ---- genre (Doujin: API cuma cari judul, jadi baris genre disembunyikan)
            if (!Doujin.isKind(langs)) item {
                Spacer(Modifier.height(18.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GenreNames) { g -> MgChip(g, false) { openGenre(g) } }
                }
            }
            // ---- Doujin: filter tipe (Semua / Manga / Manhwa / Manhua / Lokal / Toon)
            if (Doujin.isKind(langs) && !locked) item {
                Spacer(Modifier.height(18.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("" to "Semua", "manga" to "Manga", "manhwa" to "Manhwa", "manhua" to "Manhua", "lokal" to "Lokal", "toon" to "Toon")) { (v, label) ->
                        MgChip(label, ms.djType == v) { if (ms.djType != v) ms.chooseDjType(v) }
                    }
                }
            }
            // ---- satu sumber (dari sidebar): chip tipe & genre
            if (Doujin.isKind(langs) && locked) item {
                Spacer(Modifier.height(18.dp))
                if (Doujin.only in listOf("dojing", "komiktap", "area")) LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("" to "Semua", "manga" to "Manga", "manhwa" to "Manhwa", "manhua" to "Manhua", "lokal" to "Lokal", "toon" to "Toon")) { (v, label) ->
                        MgChip(label, Doujin.lockType == v) { Doujin.lockType = v }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Romance", "Comedy", "Drama", "Fantasy", "Action", "Isekai", "Harem", "School Life")) { g ->
                        MgChip(g, Doujin.lockGenre == g) { Doujin.lockGenre = if (Doujin.lockGenre == g) "" else g }
                    }
                }
            }
            // ---- lanjut baca
            if (!locked && ms.history.isNotEmpty()) {
                item { MgSectionHeader(tx("Lanjut baca"), null) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(ms.history.take(10), key = { it.id }) { m -> ContinueCard(m, ms) { nav.push(MDest.Detail(m)) } }
                    }
                }
            }
            // ---- update terbaru
            item { MgSectionHeader(tx("Update terbaru")) { nav.push(MDest.Browse(MQuery(order = "latestUploadedChapter", origLang = langs, heading = tx("Update terbaru")))) } }
            item {
                val lt = data.latest
                if (lt == null) Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(5) { Skeleton(Modifier.fillMaxWidth().height(62.dp), RoundedCornerShape(14.dp)) }
                } else if (lt.isEmpty()) Text(tx("Belum ada update."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                else Entrance(0) {
                    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f)) {
                        lt.forEachIndexed { i, li ->
                            Row(
                                Modifier.fillMaxWidth().pressable(0.99f) { nav.push(MDest.Detail(li.manga)) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MgCover(li.manga.cover, Modifier.size(width = 44.dp, height = 62.dp), RoundedCornerShape(10.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(li.manga.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(li.chapter.label + (if (li.chapter.title.isNotBlank()) " · " + li.chapter.title else ""), color = Color(0xFFC9CEDB), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(li.chapter.group, color = MgMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(mgAgo(li.chapter.publishAt), color = MgMuted, fontSize = 11.sp)
                            }
                            if (i < lt.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 12.dp), color = Color.White.copy(alpha = 0.07f))
                        }
                    }
                }
            }
            // ---- baris poster
            val rowDefs = if (ms.lang == "id") listOf(
                Triple("pop", tx("Populer"), "followedCount"),
                Triple("new", tx("Baru ditambahkan"), "createdAt"),
                Triple("top", tx("Acak buat lu"), "random")
            ) else listOf(
                Triple("pop", tx("Populer"), "followedCount"),
                Triple("top", tx("Rating tertinggi"), "rating"),
                Triple("new", tx("Baru ditambahkan"), "createdAt")
            )
            rowDefs.forEach { (key, title, order) ->
                item { MgSectionHeader(title) { nav.push(MDest.Browse(MQuery(order = order, origLang = langs, heading = title))) } }
                item {
                    val list = data.rows[key]
                    if (list == null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(3) { Skeleton(Modifier.width(118.dp).aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                    } else Entrance(0) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(list, key = { it.id }) { m -> MgPoster(m, Modifier.width(118.dp), ms.kind == 0) { nav.push(MDest.Detail(m)) } }
                        }
                    }
                }
            }
            item {
                Text(
                    tx("Sumber: MangaDex, Komiku, Webtoon & Doujin. Bab dibaca langsung dari server sumbernya."), color = Color(0xFF6B7285), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 28.dp)
                )
            }
        }
    }
    if (askAdult) Dialog(onDismissRequest = { askAdult = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogWindowFx()
        Column(
            Modifier.padding(horizontal = 28.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(28.dp), base = Color(0xF2121828)).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(tx("Konten 18+"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                tx("Bagian ini berisi doujin dewasa (NSFW). Lanjut hanya kalau umur lu 18 tahun ke atas."),
                color = Color(0xFFC9CEDB), fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 10.dp)
            )
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MgChip(tx("Batal"), false) { askAdult = false }
                MgChip(tx("Umur gue 18+"), true) {
                    ms.confirmAdult(); askAdult = false
                    ms.chooseKind(MKinds.indexOfFirst { it.langs == Doujin.LANGS })
                }
            }
        }
    }
    if (settings) MangaSettingsDialog(ms, showLang = true) { settings = false }
}

@Composable
private fun MangaError(detail: String? = null, onRetry: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().mgGlass(RoundedCornerShape(24.dp), 0.07f).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(tx("Gagal memuat manga"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(tx("Cek internet lu dulu, lalu coba lagi."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = if (detail.isNullOrBlank()) 14.dp else 6.dp))
        if (!detail.isNullOrBlank()) Text(detail, color = MgMuted.copy(alpha = 0.7f), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 14.dp))
        Text(
            tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.pressable(0.95f, onRetry).clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun MgSectionHeader(title: String, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onMore != null) MgIcon(Icons.AutoMirrored.Rounded.ArrowForward, 34, onClick = onMore)
    }
}

@Composable
private fun ContinueCard(m: Manga, ms: MangaStore, onClick: () -> Unit) {
    val p = ms.progressOf(m.id)
    Row(
        Modifier.width(270.dp).pressable(0.97f, onClick).mgGlass(RoundedCornerShape(20.dp), 0.07f).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MgCover(m.cover, Modifier.size(width = 56.dp, height = 80.dp), RoundedCornerShape(12.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(m.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (p != null) {
                Text(p.label + " · " + txf("hal {n}", "n" to (p.page + 1)), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                    val f = if (p.total > 0) ((p.page + 1).toFloat() / p.total).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}

// ---- hero: carousel "Populer baru"

@Composable
private fun MangaHero(list: List<Manga>, ms: MangaStore, onOpen: (Manga) -> Unit) {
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
            HeroCard(list[i], i, list.size, Modifier.graphicsLayer { alpha = a; val s = 1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.05f; scaleX = s; scaleY = s }) { onOpen(list[i]) }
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
private fun HeroCard(m: Manga, index: Int, total: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().height(340.dp).pressable(0.985f, onClick).surfaceCard(shape)) {
        if (m.cover != null) {
            AsyncImage(
                model = mgImg(m.cover), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.3f; scaleY = 1.3f }
                    .then(if (Perf.low) Modifier else Modifier.blur(26.dp, BlurredEdgeTreatment.Unbounded))
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x44000000), 0.5f to Color(0x66080B14), 1f to Color(0xEE0B0E17))))
        Text(
            tx("Populer baru"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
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
            MgCover(m.cover, Modifier.size(width = 92.dp, height = 134.dp), RoundedCornerShape(14.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(m.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
                if (m.author.isNotBlank()) Text(m.author, color = Color(0xFFC9CEDB), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.tags.take(3).forEach { MgTag(it) }
                }
                if (m.desc.isNotBlank()) Text(m.desc, color = MgMuted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

// =====================================================================================
//  JELAJAH / CARI (grid, scroll tak terbatas)
// =====================================================================================

@Composable
fun MangaBrowse(ms: MangaStore, nav: MNav, start: MQuery, searchMode: Boolean, s: MBrowseState) {
    val res = s.res
    val grid = s.grid
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    val query = if (searchMode) start.copy(title = s.text) else start
    val idle = searchMode && s.text.isBlank()

    // layar ini keluar dari komposisi (mis. buka detail): pemuatan yang terputus jangan bikin busy nyangkut
    DisposableEffect(Unit) { onDispose { s.busy = false; s.suggBusy = false } }

    // muat halaman pertama (cari: tunggu berhenti ngetik 0,6 dtk)
    LaunchedEffect(s.text, ms.lang, s.loadKey) {
        val sig = "${s.text}|${ms.lang}|${s.loadKey}"
        if (idle) { res.clear(); s.total = 0; s.err = false; s.busy = false; s.sig = null; return@LaunchedEffect }
        if (s.sig == sig && res.isNotEmpty()) return@LaunchedEffect // balik dari detail: pakai hasil & posisi scroll tadi
        s.busy = true; s.err = false
        if (searchMode) delay(600)
        val r = mgTry { MangaHub.list(query, ms.lang, 0, 24) }
        res.clear()
        if (r == null) s.err = true else { res.addAll(r.items); s.total = r.total; s.sig = sig }
        s.busy = false
    }
    // kolom cari masih kosong: tampilkan cover manga populer sebagai rekomendasi
    LaunchedEffect(idle, ms.lang) {
        if (!idle || s.sugg.isNotEmpty()) return@LaunchedEffect
        s.suggBusy = true
        val r = mgTry { MangaHub.list(MQuery(order = "followedCount", origLang = start.origLang), ms.lang, 0, 24) }
        if (r != null) { s.sugg.clear(); s.sugg.addAll(r.items) }
        s.suggBusy = false
    }
    // muat halaman berikutnya saat mendekati ujung
    val nearEnd by remember { derivedStateOf { val l = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0; res.isNotEmpty() && l >= res.size - 6 } }
    LaunchedEffect(nearEnd, res.size) {
        if (nearEnd && !s.busy && res.size < s.total && !idle) {
            s.busy = true
            val r = mgTry { MangaHub.list(query, ms.lang, res.size, 24) }
            if (r != null) res.addAll(r.items.filter { n -> res.none { it.id == n.id } }) else s.err = true
            s.busy = false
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
                        if (s.text.isEmpty()) Text(tx("Cari manga, manhwa, manhua…"), color = MgMuted, fontSize = 15.sp, maxLines = 1)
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
                    Text(tx("Populer"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
                if (s.sugg.isEmpty() && s.suggBusy) {
                    items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
                } else {
                    items(s.sugg, key = { it.id }) { m -> MgPoster(m, Modifier.fillMaxWidth(), ms.kind == 0) { nav.push(MDest.Detail(m)) } }
                }
            }
            res.isEmpty() && s.busy -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
            }
            res.isEmpty() && s.err -> Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) { MangaError { s.loadKey++ } }
            res.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tx("Nggak ada hasil"), color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 120.dp))
            }
            else -> LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(), state = grid,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(res, key = { it.id }) { m -> MgPoster(m, Modifier.fillMaxWidth(), ms.kind == 0) { nav.push(MDest.Detail(m)) } }
            }
        }
    }
}

// =====================================================================================
//  PUSTAKA: tersimpan & riwayat
// =====================================================================================

@Composable
fun MangaLibrary(ms: MangaStore, nav: MNav) {
    var tab by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val list = if (tab == 0) ms.library.toList() else ms.history.toList()

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.3f to Bg, 1f to Bg)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { nav.back() }
            Text(tx("Pustaka manga"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
            if (tab == 1 && list.isNotEmpty()) MgIcon(Icons.Rounded.DeleteOutline) { confirm = true }
        }
        Box(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            MgSegment(listOf("Tersimpan", "Riwayat"), tab) { tab = it }
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 120.dp, start = 40.dp, end = 40.dp)) {
                    Icon(if (tab == 0) Icons.Rounded.BookmarkBorder else Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.25f), modifier = Modifier.size(52.dp))
                    Text(
                        tx(if (tab == 0) "Belum ada manga tersimpan. Buka satu manga lalu ketuk ikon simpan." else "Belum ada riwayat baca."),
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
                items(list, key = { it.id }) { m ->
                    Column {
                        MgPoster(m, Modifier.fillMaxWidth()) { nav.push(MDest.Detail(m)) }
                        val p = ms.progressOf(m.id)
                        if (p != null) Text(p.label, color = MgMuted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog(tx("Hapus riwayat baca?"), tx("Daftar riwayat manga bakal dikosongin. Manga tersimpan nggak ikut kehapus."), tx("Hapus"),
        { ms.clearHistory(); confirm = false }, { confirm = false })
}

// =====================================================================================
//  PENGATURAN MANGA (dipakai Beranda & pembaca)
// =====================================================================================

@Composable
fun MangaSettingsDialog(ms: MangaStore, showLang: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogWindowFx()
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 600.dp)
                .liquidGlass(RoundedCornerShape(28.dp), base = Color(0xF2121828))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tx("Pengaturan manga"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                MgIcon(Icons.Rounded.Close, 36, onClick = onDismiss)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp)) {
                Text(tx("Mode baca"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                MgSegment(listOf("Gulir", "Halaman", "Manga (RTL)"), ms.readMode) { ms.chooseReadMode(it) }
                Spacer(Modifier.height(6.dp))
                Text(
                    tx(when (ms.readMode) {
                        0 -> "Gulir ke bawah terus, cocok buat manhwa/webtoon."
                        1 -> "Geser kiri ke kanan, satu halaman satu layar."
                        else -> "Geser kanan ke kiri, urutan baca manga Jepang."
                    }), color = MgMuted, fontSize = 12.sp, lineHeight = 17.sp
                )
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Hemat data"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Gambar dikompres, lebih irit kuota"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.saver) { ms.chooseSaver(it) }
                }
                if (showLang && ms.adultOk) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Doujin: sumber Dojing"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Tambah judul dari dojing.net (tanpa key, tanpa kuota)"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.djSite) { ms.chooseDjSite(it) }
                }
                if (showLang && ms.adultOk) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Doujin: sumber Komiktap"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Tambah judul dari komiktap.info (tanpa key, tanpa kuota)"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.djTap) { ms.chooseDjTap(it) }
                }
                if (showLang && ms.adultOk) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Doujin: sumber KomikDewasa"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Tambah judul dari komikdewasa.art (lewat WebView, bisa lebih lambat)"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.djKd) { ms.chooseDjKd(it) }
                }
                if (showLang && ms.adultOk) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Doujin: sumber AreaKomik"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Tambah judul dari areakomik.com. Filter tipe (Manga/Manhwa/…) selalu pakai AreaKomik"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.djArea) { ms.chooseDjArea(it) }
                }
                if (showLang && ms.adultOk) Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Doujin: cadangan API berkuota"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(tx("Sylvatica dipakai HANYA kalau situs gagal. Mati = hemat kuota"), color = MgMuted, fontSize = 12.sp)
                    }
                    LexSwitch(ms.djApi) { ms.chooseDjApi(it) }
                }
                if (showLang) {
                    Text(tx("Bahasa bab"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
                    Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.05f)) {
                        MLangs.forEachIndexed { i, l ->
                            val sel = ms.lang == l.code
                            Row(
                                Modifier.fillMaxWidth().pressable(0.99f) { ms.chooseLang(l.code) }.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(l.name, color = if (sel) Color.White else MgMuted, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                LexCheck(sel)
                            }
                            if (i < MLangs.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color.White.copy(alpha = 0.06f))
                        }
                    }
                    Text(tx("Judul yang nggak ada di bahasa ini otomatis diambil dari Komiku (Indonesia)."), color = MgMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}
