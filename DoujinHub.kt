package com.lexiaa.music

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// ===================== Data: gabungan halaman semua sumber =====================
object DoujinPages {
    val types = listOf("" to "Semua", "manhwa" to "Manhwa", "manga" to "Manga", "manhua" to "Manhua", "lokal" to "Lokal", "toon" to "Toon")
    val sorts = listOf("update" to "Update", "popular" to "Populer", "latest" to "Baru")
    private class Src(val key: String, val load: suspend (Int) -> MsListing)
    private val totals = HashMap<String, Int>()

    /** Sumber yang cocok dengan tipe & urutan. Sumber yang nggak punya filternya dilewati. */
    private fun sources(type: String, sort: String): List<Src> {
        val only = Doujin.only
        fun on(k: String, enabled: Boolean) = if (only.isEmpty()) enabled else only == k
        val out = ArrayList<Src>()
        if (on("desu", true) && type.isEmpty() && sort == "update") out += Src("desu") { Doujin.desuPage(it) }
        listOf(Triple("dojing", Dojing, Doujin.useDojing), Triple("komiktap", Komiktap, Doujin.useKomiktap), Triple("komdew", Komikdewasa, Doujin.useKomdew)).forEach { (k, site, en) ->
            val typed = type.isEmpty() || (k != "komdew" && type in listOf("manga", "manhwa", "manhua"))
            if (on(k, en) && typed) out += Src(k) { p -> if (type.isEmpty() && sort == "update") site.list(null, p) else site.filtered(type, "", p, sort) }
        }
        if (on("area", Doujin.useArea) && sort == "update") out += Src("area") { AreaKomikSite.listTyped(null, it, type) }
        return out
    }

    private suspend fun <T> safe(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    suspend fun page(type: String, sort: String, n: Int): MsListing = coroutineScope {
        val rs = sources(type, sort).map { s -> async { safe { s.load(n) } } }.awaitAll()
        if (rs.isNotEmpty() && rs.all { it == null }) throw java.io.IOException("Semua sumber gagal dimuat")
        val lists = rs.map { it?.items.orEmpty() }
        val out = ArrayList<Manga>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { l -> l.getOrNull(i)?.let(out::add) }
        MsListing(out.distinctBy { it.id }, rs.any { it?.hasNext == true })
    }

    /** Situs nggak ngasih jumlah halaman, jadi dicari: lompat 2,4,8... lalu belah dua. 0 = belum diketahui. */
    private suspend fun lastPage(s: Src): Int {
        val first = s.load(1)
        if (first.items.isEmpty()) return 0
        if (!first.hasNext) return 1
        val head = first.items.first().id
        suspend fun has(p: Int): Boolean = try {
            s.load(p).items.let { it.isNotEmpty() && it.first().id != head }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            val m = e.message.orEmpty()
            if ("404" in m || "daftar kosong" in m) false else throw e
        }
        var lo = 1; var hi = 2
        while (hi <= 4096 && has(hi)) { lo = hi; hi *= 2 }
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (has(mid)) lo = mid else hi = mid }
        return lo
    }

    suspend fun total(type: String, sort: String): Int = coroutineScope {
        sources(type, sort).filterNot { it.key == "desu" && Doujin.allowApi } // jangan habiskan kuota API cadangan
            .map { s -> async {
                val k = "${s.key}|$type|$sort"
                totals[k] ?: (safe { lastPage(s) } ?: 0).also { if (it > 0) totals[k] = it }
            } }.awaitAll().maxOrNull() ?: 0
    }
}

// ===================== State (tetap ada saat balik dari detail) =====================
class DoujinHubState {
    var tab by mutableIntStateOf(0)
    var type by mutableStateOf("")
    var sort by mutableStateOf("update")
    var page by mutableIntStateOf(1)
    var total by mutableIntStateOf(0)
    var items by mutableStateOf<List<Manga>?>(null)
    var hasNext by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var retry by mutableIntStateOf(0)
    var shown = ""
    var totalKey = ""
    val home = mutableStateMapOf<String, List<Manga>>()
    var homeKey = ""
    var profileTab by mutableIntStateOf(0)
    val grid = LazyGridState()
    fun explore(t: String = type, s: String = sort) { type = t; sort = s; page = 1; tab = 1 }
}

private fun srcKey() = "${Doujin.only}|${Doujin.useDojing}${Doujin.useKomiktap}${Doujin.useKomdew}${Doujin.useArea}"

// ===================== Layar utama =====================
@Composable
fun DoujinHub(ms: MangaStore, st: DoujinHubState, nav: MNav, onLeave: () -> Unit) {
    Doujin.init(androidx.compose.ui.platform.LocalContext.current)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.35f to Bg, 1f to Bg)).statusBarsPadding()) {
        AnimatedContent(st.tab, transitionSpec = {
            (fadeIn(tween(280)) + slideInVertically(tween(320)) { it / 30 }) togetherWith fadeOut(tween(140))
        }, label = "dj") { tab ->
            when (tab) {
                0 -> HubHome(ms, st, nav, onLeave)
                1 -> HubExplore(st, nav)
                2 -> HubProfile(ms, st, nav)
                else -> HubSettings(ms)
            }
        }
        GlassBar(st.tab, Modifier.align(Alignment.BottomCenter)) { st.tab = it }
    }
}

@Composable
private fun GlassBar(selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val bar = listOf(
        Triple("Beranda", Icons.Outlined.Home, Icons.Rounded.Home),
        Triple("Jelajahi", Icons.Outlined.Explore, Icons.Rounded.Explore),
        Triple("Profil", Icons.Outlined.Person, Icons.Rounded.Person),
        Triple("Pengaturan", Icons.Outlined.Tune, Icons.Rounded.Tune)
    )
    BoxWithConstraints(modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth().mgGlass(RoundedCornerShape(30.dp), 0.10f).padding(6.dp)) {
        val w = maxWidth / bar.size
        val x by animateDpAsState(w * selected, spring(0.75f, 380f), label = "pill")
        Box(Modifier.offset(x = x).width(w).height(52.dp).background(Color.White.copy(alpha = 0.13f), RoundedCornerShape(24.dp)))
        Row {
            bar.forEachIndexed { i, (label, off, on) ->
                val tint = if (i == selected) Color.White else MgMuted
                Column(Modifier.width(w).height(52.dp).pressable(0.88f) { onSelect(i) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(if (i == selected) on else off, label, tint = tint, modifier = Modifier.size(22.dp))
                    Text(tx(label), color = tint, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(tx(text), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = modifier)

@Composable
private fun HubHome(ms: MangaStore, st: DoujinHubState, nav: MNav, onLeave: () -> Unit) {
    LaunchedEffect(srcKey(), st.retry) {
        val k = srcKey() + st.retry
        if (st.homeKey == k) return@LaunchedEffect
        st.home.clear()
        coroutineScope {
            DoujinPages.sorts.forEach { (s, _) -> async {
                st.home[s] = try { DoujinPages.page("", s, 1).items.take(30) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            } }
        }
        st.homeKey = k
    }
    val history = ms.history.filter { it.id.startsWith(Doujin.PREFIX) }.take(12)
    val rows = listOf("update" to "Update terbaru", "popular" to "Paling populer", "latest" to "Baru ditambahkan")
    LazyColumn(Modifier.fillMaxSize(), flingBehavior = rememberSmoothFling(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(20.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onLeave() }
                Title("Doujin", Modifier.weight(1f).padding(horizontal = 14.dp))
                MgIcon(Icons.Rounded.Search) { nav.push(MDest.Browse(MQuery(origLang = Doujin.LANGS), true)) }
            }
        }
        fun section(title: String, list: List<Manga>?, more: (() -> Unit)?) = item {
            Row(Modifier.fillMaxWidth().padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tx(title), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (more != null) Text(tx("Lihat semua"), color = MgMuted, fontSize = 12.sp, modifier = Modifier.pressable(0.92f, more))
            }
            if (list != null && list.isEmpty()) Text(tx("Belum ada judul. Cek sumber di Pengaturan."), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
            else LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (list == null) items(4) { Skeleton(Modifier.width(116.dp).height(170.dp), RoundedCornerShape(14.dp)) }
                else items(list, key = { it.id }) { m -> Entrance(list.indexOf(m).coerceAtMost(3)) { MgPoster(m, Modifier.width(116.dp)) { nav.push(MDest.Detail(m)) } } }
            }
        }
        if (history.isNotEmpty()) section("Lanjut baca", history, null)
        rows.forEach { (s, title) -> section(title, st.home[s]) { st.explore("", s) } }
    }
}

@Composable
private fun HubExplore(st: DoujinHubState, nav: MNav) {
    val filter = "${srcKey()}|${st.type}|${st.sort}"
    LaunchedEffect(filter, st.page, st.retry) {
        val k = "$filter|${st.page}|${st.retry}"
        if (st.shown == k) return@LaunchedEffect
        st.items = null; st.failed = false
        try {
            val r = DoujinPages.page(st.type, st.sort, st.page)
            st.items = r.items; st.hasNext = r.hasNext; st.shown = k
            st.grid.scrollToItem(0)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { st.items = emptyList(); st.failed = true }
    }
    LaunchedEffect(filter) {
        if (st.totalKey == filter) return@LaunchedEffect
        st.total = 0
        st.total = DoujinPages.total(st.type, st.sort)
        st.totalKey = filter
    }
    val list = st.items
    Column(Modifier.fillMaxSize()) {
        Title("Jelajahi", Modifier.padding(20.dp, 16.dp, 20.dp, 10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DoujinPages.types) { (v, label) -> MgChip(label, st.type == v) { st.explore(t = v) } }
        }
        Box(Modifier.padding(20.dp, 10.dp)) {
            MgSegment(DoujinPages.sorts.map { it.second }, DoujinPages.sorts.indexOfFirst { it.first == st.sort }) { st.explore(s = DoujinPages.sorts[it].first) }
        }
        LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), st.grid, flingBehavior = rememberSmoothFling(),
            contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 120.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (list == null) items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(0.68f), RoundedCornerShape(14.dp)) }
            else {
                itemsIndexed(list, key = { _, m -> m.id }) { i, m -> Entrance(i % 6) { MgPoster(m) { nav.push(MDest.Detail(m)) } } }
                if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tx(if (st.failed) "Gagal memuat halaman ini." else "Nggak ada judul untuk filter ini."), color = MgMuted, fontSize = 13.sp)
                        if (st.failed) MgIcon(Icons.Rounded.Refresh) { st.retry++ }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { Pager(st.page, st.total, st.hasNext) { st.page = it } }
            }
        }
    }
}

@Composable
private fun Pager(page: Int, total: Int, hasNext: Boolean, go: (Int) -> Unit) {
    val last = if (total > 0) maxOf(total, page) else if (hasNext) page + 1 else page
    val start = (page - 2).coerceIn(1, maxOf(1, last - 4))
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (page > 1) MgIcon(Icons.Rounded.ChevronLeft, 34) { go(page - 1) }
        (start..minOf(last, start + 4)).forEach { n ->
            Box(Modifier.padding(horizontal = 2.dp).size(34.dp)
                .then(if (n == page) Modifier.background(Color.White, CircleShape) else Modifier.mgGlass(CircleShape, 0.06f))
                .pressable(0.85f) { if (n != page) go(n) }, contentAlignment = Alignment.Center) {
                Text("$n", color = if (n == page) Color.Black else Color.White, fontSize = if (n > 999) 10.sp else 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // jumlah total: cuma teks, nggak bisa diklik
        Text(if (total > 0) "… $last" else "…", color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
        if (page < last) MgIcon(Icons.Rounded.ChevronRight, 34) { go(page + 1) }
    }
}

@Composable
private fun HubProfile(ms: MangaStore, st: DoujinHubState, nav: MNav) {
    val saved = ms.library.filter { it.id.startsWith(Doujin.PREFIX) }
    val read = ms.history.filter { it.id.startsWith(Doujin.PREFIX) }
    val list = if (st.profileTab == 0) saved else read
    Column(Modifier.fillMaxSize()) {
        Title("Profil", Modifier.padding(20.dp, 16.dp))
        Box(Modifier.padding(horizontal = 20.dp)) { MgSegment(listOf("Tersimpan (${saved.size})", "Riwayat (${read.size})"), st.profileTab) { st.profileTab = it } }
        if (list.isEmpty()) Text(tx(if (st.profileTab == 0) "Belum ada doujin tersimpan. Buka judul lalu ketuk ikon simpan." else "Belum ada riwayat baca."), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
        else LazyVerticalGrid(GridCells.Adaptive(104.dp), flingBehavior = rememberSmoothFling(), contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 120.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(list, key = { _, m -> m.id }) { i, m -> Entrance(i % 6) { MgPoster(m) { nav.push(MDest.Detail(m)) } } }
        }
    }
}

@Composable
private fun HubSettings(ms: MangaStore) {
    @Composable
    fun toggle(i: Int, label: String, value: Boolean, set: (Boolean) -> Unit) = Entrance(i) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).mgGlass(RoundedCornerShape(18.dp), 0.07f).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tx(label), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(value, set)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), flingBehavior = rememberSmoothFling(), contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 120.dp)) {
        item {
            Title("Pengaturan", Modifier.padding(bottom = 16.dp))
            if (Doujin.only.isEmpty()) {
                toggle(0, "Sumber Dojing", ms.djSite) { ms.chooseDjSite(it) }
                toggle(1, "Sumber Komiktap", ms.djTap) { ms.chooseDjTap(it) }
                toggle(2, "Sumber KomikDewasa", ms.djKd) { ms.chooseDjKd(it) }
                toggle(3, "Sumber AreaKomik", ms.djArea) { ms.chooseDjArea(it) }
                toggle(4, "Cadangan API berkuota", ms.djApi) { ms.chooseDjApi(it) }
            }
            toggle(5, "Hemat data", ms.saver) { ms.chooseSaver(it) }
            Text(tx("Mode baca"), color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp))
            MgSegment(listOf("Gulir", "Halaman", "Manga (RTL)"), ms.readMode) { ms.chooseReadMode(it) }
        }
    }
}
