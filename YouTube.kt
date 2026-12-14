package com.lexiaa.music

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AColor
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

// =====================================================================================
//  DATA: pencarian & rekomendasi video YouTube biasa (terpisah dari pencarian lagu Lexiaa)
// =====================================================================================

private val YtRed = Color(0xFFFF0033)
private val YtMuted = Color(0xFFB0B5C4)

data class YtVid(
    val id: String,
    val title: String,
    val channel: String,
    val thumb: String?,
    val durationSec: Int = 0,
    val views: Long = -1L,
    val ago: String? = null,
    val avatar: String? = null
) {
    fun toSong() = Song(title = title, artist = channel, id = id, artUrl = thumb, durationSec = durationSec, video = true)
}

data class YtDetails(
    val title: String,
    val channel: String,
    val avatar: String?,
    val views: Long,
    val likes: Long,
    val ago: String?,
    val desc: String,
    val related: List<YtVid>
)

/** Lanjutan hasil cari (scroll terus = muat halaman berikutnya) */
class YtPager internal constructor(private val ex: SearchExtractor?, private var page: Page?) {
    val hasMore: Boolean get() = ex != null && page != null
    /** BLOCKING */
    fun more(): List<YtVid> {
        val e = ex ?: return emptyList()
        val p = page ?: return emptyList()
        val r = e.getPage(p)
        page = r.nextPage?.takeIf { Page.isValid(it) }
        return YtTube.toVids(r.items)
    }
}

/** Semua fungsi jaringan di sini BLOCKING: panggil dari Dispatchers.IO */
object YtTube {
    private const val KEY_HIST = "yt_watch_hist"
    private const val KEY_QUERIES = "yt_search_hist"
    private const val KEY_LIKED = "yt_liked"
    private const val KEY_HIST_ON = "yt_hist_on"
    private const val KEY_Q_ON = "yt_q_on"

    private fun idOf(url: String): String? =
        runCatching { ServiceList.YouTube.streamLHFactory.getId(url) }.getOrNull()

    private fun bestThumb(list: List<org.schabi.newpipe.extractor.Image>): String? =
        (list.maxByOrNull { it.height } ?: list.lastOrNull())?.url

    internal fun toVids(items: List<InfoItem>): List<YtVid> = items.filterIsInstance<StreamInfoItem>()
        .filter { it.streamType != StreamType.LIVE_STREAM && it.streamType != StreamType.AUDIO_LIVE_STREAM } // live (HLS) belum didukung
        .mapNotNull { s ->
            val id = idOf(s.url) ?: return@mapNotNull null
            YtVid(
                id = id, title = s.name, channel = s.uploaderName ?: "",
                thumb = bestThumb(s.thumbnails), durationSec = s.duration.toInt().coerceAtLeast(0),
                views = s.viewCount, ago = s.textualUploadDate,
                avatar = runCatching { bestThumb(s.uploaderAvatars) }.getOrNull()
            )
        }
        .distinctBy { it.id }

    /** Cari video YouTube (bukan YT Music) */
    fun search(query: String): Pair<List<YtVid>, YtPager> {
        Yt.ensureInit()
        val yt = ServiceList.YouTube
        val handler = yt.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val ex = yt.getSearchExtractor(handler)
        ex.fetchPage()
        val first = ex.initialPage
        return toVids(first.items) to YtPager(ex, first.nextPage?.takeIf { Page.isValid(it) })
    }

    /** Saran kata kunci saat ngetik */
    fun suggestions(query: String): List<String> {
        Yt.ensureInit()
        return runCatching { ServiceList.YouTube.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList()).take(8)
    }

    fun related(id: String): List<YtVid> = toVids(Yt.info(id).relatedItems)

    /** Rekomendasi "Untukmu": video terkait dari yang terakhir ditonton; kalau belum pernah nonton, video viral */
    fun feed(ctx: Context): Pair<List<YtVid>, YtPager> {
        val hist = history(ctx)
        if (hist.isEmpty()) return search("video musik viral indonesia terbaru")
        val seen = hist.map { it.id }.toSet()
        val mixed = hist.take(4).flatMap { h -> runCatching { related(h.id).take(12) }.getOrDefault(emptyList()) }
            .distinctBy { it.id }.filter { it.id !in seen }.shuffled()
        if (mixed.isEmpty()) return search("video musik viral indonesia terbaru")
        return mixed to YtPager(null, null)
    }

    fun details(id: String): YtDetails {
        val i = Yt.info(id)
        val d = i.description
        val text = when {
            d == null -> ""
            d.type == Description.HTML -> androidx.core.text.HtmlCompat.fromHtml(d.content, androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
            else -> d.content ?: ""
        }
        return YtDetails(
            title = i.name, channel = i.uploaderName ?: "",
            avatar = runCatching { bestThumb(i.uploaderAvatars) }.getOrNull(),
            views = i.viewCount, likes = i.likeCount, ago = i.textualUploadDate,
            desc = text.trim(), related = toVids(i.relatedItems)
        )
    }

    // ---- riwayat tonton & riwayat cari (lokal di HP, terpisah dari riwayat lagu) ----

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun history(ctx: Context): List<YtVid> = runCatching {
        val a = JSONArray(prefs(ctx).getString(KEY_HIST, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            YtVid(it.getString("id"), it.optString("t"), it.optString("c"), it.optString("u").ifBlank { null }, it.optInt("d"))
        }
    }.getOrDefault(emptyList())

    fun addHistory(ctx: Context, s: Song) {
        if (!historyOn(ctx)) return
        val list = (listOf(YtVid(s.id, s.title, s.artist, s.artUrl, s.durationSec)) + history(ctx).filter { it.id != s.id }).take(50)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("c", it.channel).put("u", it.thumb ?: "").put("d", it.durationSec)) }
        prefs(ctx).edit().putString(KEY_HIST, a.toString()).apply()
    }

    fun queries(ctx: Context): List<String> = runCatching {
        val a = JSONArray(prefs(ctx).getString(KEY_QUERIES, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun addQuery(ctx: Context, q: String) {
        if (!queriesOn(ctx)) return
        val list = (listOf(q) + queries(ctx).filter { !it.equals(q, true) }).take(15)
        prefs(ctx).edit().putString(KEY_QUERIES, JSONArray(list).toString()).apply()
    }

    fun removeQuery(ctx: Context, q: String) {
        prefs(ctx).edit().putString(KEY_QUERIES, JSONArray(queries(ctx).filter { it != q }).toString()).apply()
    }

    // ---- koleksi (video yang disukai), pengaturan riwayat ----

    private fun readVids(ctx: Context, key: String): List<YtVid> = runCatching {
        val a = JSONArray(prefs(ctx).getString(key, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            YtVid(it.getString("id"), it.optString("t"), it.optString("c"), it.optString("u").ifBlank { null }, it.optInt("d"))
        }
    }.getOrDefault(emptyList())

    private fun writeVids(ctx: Context, key: String, list: List<YtVid>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("c", it.channel).put("u", it.thumb ?: "").put("d", it.durationSec)) }
        prefs(ctx).edit().putString(key, a.toString()).apply()
    }

    fun liked(ctx: Context): List<YtVid> = readVids(ctx, KEY_LIKED)
    fun isLiked(ctx: Context, id: String): Boolean = liked(ctx).any { it.id == id }

    /** @return true kalau sekarang jadi disukai, false kalau suka dibatalkan */
    fun toggleLike(ctx: Context, s: Song): Boolean {
        val cur = liked(ctx)
        return if (cur.any { it.id == s.id }) {
            writeVids(ctx, KEY_LIKED, cur.filter { it.id != s.id }); false
        } else {
            writeVids(ctx, KEY_LIKED, listOf(YtVid(s.id, s.title, s.artist, s.artUrl, s.durationSec)) + cur); true
        }
    }

    fun removeLike(ctx: Context, id: String) = writeVids(ctx, KEY_LIKED, liked(ctx).filter { it.id != id })
    fun clearLiked(ctx: Context) = prefs(ctx).edit().remove(KEY_LIKED).apply()
    fun removeHistory(ctx: Context, id: String) = writeVids(ctx, KEY_HIST, history(ctx).filter { it.id != id })
    fun clearHistory(ctx: Context) = prefs(ctx).edit().remove(KEY_HIST).apply()
    fun clearQueries(ctx: Context) = prefs(ctx).edit().remove(KEY_QUERIES).apply()
    fun historyOn(ctx: Context) = prefs(ctx).getBoolean(KEY_HIST_ON, true)
    fun setHistoryOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_HIST_ON, on).apply()
    fun queriesOn(ctx: Context) = prefs(ctx).getBoolean(KEY_Q_ON, true)
    fun setQueriesOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_Q_ON, on).apply()
}

// =====================================================================================
//  NAVIGASI menu YouTube (dibuka dari sidebar)
// =====================================================================================

class YtNav {
    var profileOf by mutableStateOf<String?>(null)
    var open by mutableStateOf(false)
    var tab by mutableIntStateOf(0)         // 0 Beranda, 1 Cari, 2 Koleksi, 3 Riwayat, 4 Pengaturan
    var watching by mutableStateOf(false)   // halaman nonton terbuka
    var full by mutableStateOf(false)       // layar penuh (landscape)
    var q by mutableStateOf("")             // teks di kolom cari
    var focused by mutableStateOf(false)
    var submitted by mutableStateOf<String?>(null) // kata kunci yang sedang ditampilkan hasilnya
    var chip by mutableIntStateOf(0)
    var blurTick by mutableIntStateOf(0)

    /** Tombol back HP: layar penuh -> halaman nonton -> kolom cari -> hasil cari -> balik ke Beranda -> tutup menu YouTube */
    fun back() {
        when {
            full -> full = false
            watching -> watching = false
            tab == 1 && focused -> { blurTick++; if (submitted == null) q = "" }
            tab == 1 && submitted != null -> { submitted = null; q = "" }
            tab != 0 -> tab = 0
            else -> open = false
        }
    }
}

private val Chips = listOf(
    "Untukmu" to "",
    "Musik" to "musik indonesia terbaru",
    "DJ Remix" to "dj remix viral terbaru",
    "Cover" to "cover lagu akustik terbaru",
    "Podcast" to "podcast indonesia terbaru",
    "Gaming" to "gaming indonesia",
    "Komedi" to "komedi lucu indonesia",
    "Berita" to "berita terkini hari ini",
    "Film" to "trailer film terbaru"
)

// =====================================================================================
//  UI
// =====================================================================================

/** Logo Lexiaa Tube (gambar lexiaa_tube.png, rasio 384:279) */
@Composable
fun YtLogo(width: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.lexiaa_tube), null,
        modifier = modifier.size(width, width * 279f / 384f),
        contentScale = ContentScale.Fit
    )
}

/** Menu YouTube: layar penuh di atas aplikasi. Isinya 5 tab (Beranda, Cari, Koleksi, Riwayat, Pengaturan) + halaman nonton. */
@Composable
fun YtApp(ctrl: PlayerController, nav: YtNav) {
    // clickable kosong: sentuhan di area kosong nggak tembus ke layar Lexiaa di belakangnya
    val blockTouch = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    Box(Modifier.fillMaxSize().background(Bg).then(blockTouch)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                YtBrowse(ctrl, nav, search = false) // Beranda tetap hidup di belakang, jadi feed nggak dimuat ulang tiap pindah tab
                if (nav.tab != 0) Box(Modifier.fillMaxSize().background(Bg).then(blockTouch)) {
                    when (nav.tab) {
                        1 -> YtBrowse(ctrl, nav, search = true)
                        2 -> YtCollection(ctrl, nav)
                        3 -> YtHistory(ctrl, nav)
                        else -> YtSettings(ctrl, nav)
                    }
                }
            }
            YtMiniBar(ctrl, nav)
            YtTabBar(nav)
        }
        AnimatedVisibility(
            nav.watching,
            enter = slideInVertically(tween(260)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(180))
        ) { YtWatch(ctrl, nav) }
        nav.profileOf?.let { id ->
            ChannelPage(id, { nav.profileOf = null }) { ctrl.playVideo(it.toSong()); nav.watching = true }
        }
    }
}

@Composable
private fun YtBrowse(ctrl: PlayerController, nav: YtNav, search: Boolean) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var vids by remember { mutableStateOf<List<YtVid>>(emptyList()) }
    var pager by remember { mutableStateOf<YtPager?>(null) }
    var busy by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var sugg by remember { mutableStateOf<List<String>>(emptyList()) }
    var recentQ by remember { mutableStateOf(YtTube.queries(ctx)) }
    val list = rememberLazyListState()
    val typing = search && nav.focused

    LaunchedEffect(nav.blurTick) { if (nav.blurTick > 0) focusManager.clearFocus() }

    fun submit(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        nav.q = t; nav.submitted = t
        YtTube.addQuery(ctx, t); recentQ = YtTube.queries(ctx)
        focusManager.clearFocus()
    }

    // isi halaman: hasil cari, atau rekomendasi sesuai chip yang dipilih
    LaunchedEffect(if (search) nav.submitted else null, nav.chip, reload) {
        busy = true; err = null; vids = emptyList(); pager = null
        try {
            val sub = if (search) nav.submitted else null
            if (search && sub == null) return@LaunchedEffect // tab Cari: belum ada kata kunci, nggak ada yang dimuat
            val (v, p) = withContext(Dispatchers.IO) {
                when {
                    sub != null -> YtTube.search(sub)
                    nav.chip == 0 -> YtTube.feed(ctx)
                    else -> YtTube.search(Chips[nav.chip].second)
                }
            }
            vids = v; pager = p
            if (v.isEmpty()) err = tx("Nggak ada hasil")
            list.scrollToItem(0)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            err = "Gagal memuat Lexiaa Tube: ${e.message}"
        } finally { busy = false }
    }

    // saran kata kunci saat ngetik
    LaunchedEffect(nav.q, typing) {
        if (!typing || nav.q.isBlank()) { sugg = emptyList(); return@LaunchedEffect }
        delay(250)
        val q = nav.q.trim()
        sugg = withContext(Dispatchers.IO) { YtTube.suggestions(q) }
    }

    // scroll mendekati bawah -> muat halaman berikutnya
    LaunchedEffect(list, pager) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            val p = pager ?: return@collect
            if (!more && p.hasMore && vids.isNotEmpty() && last >= list.layoutInfo.totalItemsCount - 4) {
                more = true
                scope.launch {
                    try {
                        val add = withContext(Dispatchers.IO) { runCatching { p.more() }.getOrDefault(emptyList()) }
                        val have = vids.map { it.id }.toSet()
                        vids = vids + add.filter { it.id !in have }
                    } finally { more = false }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        YtHeader(nav)
        // kolom cari khusus YouTube
        val barShape = RoundedCornerShape(28.dp)
        if (search) TextField(
            value = nav.q, onValueChange = { nav.q = it },
            placeholder = { Text(tx("Cari di Lexiaa Tube…"), color = YtMuted) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = YtMuted) },
            trailingIcon = {
                if (nav.q.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = YtMuted, modifier = Modifier.pressable(0.8f) {
                    nav.q = ""; if (!nav.focused) nav.submitted = null
                })
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit(nav.q) }),
            shape = barShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = FieldBg, unfocusedContainerColor = FieldBg,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = YtRed
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .border(1.dp, Color.White.copy(alpha = 0.22f), barShape)
                .onFocusChanged { nav.focused = it.isFocused }
        )

        if (typing) {
            // saran / riwayat cari
            val rows = if (nav.q.isBlank()) recentQ else sugg
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                items(rows) { s ->
                    Row(
                        Modifier.fillMaxWidth().pressable(0.98f) { submit(s) }.padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(if (nav.q.isBlank()) Icons.Rounded.History else Icons.Rounded.Search, null, tint = YtMuted, modifier = Modifier.size(22.dp))
                        Text(s, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
                        if (nav.q.isBlank()) Icon(Icons.Rounded.Close, null, tint = YtMuted, modifier = Modifier.size(20.dp).pressable(0.8f) {
                            YtTube.removeQuery(ctx, s); recentQ = YtTube.queries(ctx)
                        })
                        else Icon(Icons.Rounded.NorthWest, null, tint = YtMuted, modifier = Modifier.size(20.dp).pressable(0.8f) { nav.q = s })
                    }
                }
            }
            return@Column
        }

        // chip kategori (rekomendasi)
        if (!search) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                itemsIndexed(Chips) { i, c ->
                    val on = i == nav.chip
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Color.White else ChipOff)
                            .pressable(0.92f) { if (on) reload++ else nav.chip = i }.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) { Text(tx(c.first), color = if (on) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 4.dp, bottom = 140.dp)) {
                items(vids, key = { it.id }) { v ->
                    VideoCard(v) { ctrl.playVideo(v.toSong()); nav.watching = true }
                }
                if (more) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = YtRed, strokeWidth = 2.dp, modifier = Modifier.size(26.dp)) } }
            }
            if (busy) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.TopCenter) { CircularProgressIndicator(color = YtRed, strokeWidth = 2.dp) }
            err?.let {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(it, color = YtMuted, fontSize = 14.sp)
                    Text(tx("Coba lagi"), color = Color.White, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(ChipOff).pressable(0.9f) { reload++ }.padding(horizontal = 18.dp, vertical = 8.dp))
                }
            }
            if (search && nav.submitted == null && !busy) YtEmpty(Icons.Rounded.Search, tx("Cari video di Lexiaa Tube"))
        }
    }
}

@Composable
private fun VideoCard(v: YtVid, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().pressable(0.98f) { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Tile)) {
            AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (v.durationSec > 0) DurationBadge(v.durationSec, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
        Row(Modifier.padding(top = 10.dp)) {
            if (v.avatar != null) AsyncImage(v.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(36.dp).clip(CircleShape).background(Tile))
            else Box(Modifier.size(36.dp).clip(CircleShape).background(IconBg), contentAlignment = Alignment.Center) {
                Text(v.channel.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(v.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
                Text(meta(v.channel, v.views, v.ago), color = YtMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

@Composable
private fun DurationBadge(sec: Int, modifier: Modifier) {
    Text(
        durText(sec), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

private fun durText(sec: Int): String {
    val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun countText(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1f M".format(n / 1e9).replace(".0 ", " ")
    n >= 1_000_000 -> "%.1f jt".format(n / 1e6).replace(".0 ", " ")
    n >= 1_000 -> "%.1f rb".format(n / 1e3).replace(".0 ", " ")
    else -> n.toString()
}

private fun meta(channel: String, views: Long, ago: String?): String =
    listOfNotNull(channel.ifBlank { null }, if (views >= 0) "${countText(views)} ${tx("x ditonton")}" else null, ago?.ifBlank { null })
        .joinToString(" · ")

private fun Context.ytActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** Halaman nonton: video diputar lewat service pemutar Lexiaa, jadi suaranya tetap jalan di latar / layar mati */
@OptIn(UnstableApi::class)
@Composable
private fun YtWatch(ctrl: PlayerController, nav: YtNav) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val cur = ctrl.current?.takeIf { it.video }
    var liked by remember(cur?.id) { mutableStateOf(cur?.let { YtTube.isLiked(ctx, it.id) } ?: false) }
    var details by remember { mutableStateOf<YtDetails?>(null) }
    var loadErr by remember { mutableStateOf(false) }
    var descOpen by remember { mutableStateOf(false) }
    var lyricsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var ctrlShown by remember { mutableStateOf(true) }
    var pipAsk by remember { mutableStateOf(false) }          // dialog minta izin "Tampil di atas app lain"
    val pvRef = remember { arrayOfNulls<PlayerView>(1) }       // PlayerView halaman ini (dipasang ulang setelah jendela melayang ditutup)

    // tombol mini-player: jendela video melayang + app turun ke latar
    fun goPip() {
        if (!FloatingTube.canDraw(ctx)) { pipAsk = true; return }
        if (FloatingTube.show(ctx, ctrl)) ctx.ytActivity()?.moveTaskToBack(true)
    }

    // gambar video nyala selama halaman ini kelihatan; app ke latar / layar mati -> gambar dimatikan, suara lanjut
    LaunchedEffect(ctrl.player) { ctrl.setVideoEnabled(true) }
    DisposableEffect(Unit) {
        val owner = ctx.ytActivity() as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                // keluar app: kalau jendela melayang (tombol PiP) tampil, gambar tetap jalan; kalau nggak, gambar dimatikan dan suara saja yang lanjut
                if (!FloatingTube.onAppStop(ctx)) ctrl.setVideoEnabled(false)
            }
            if (e == Lifecycle.Event.ON_START) {
                val wasFloating = FloatingTube.onAppStart()
                ctrl.setVideoEnabled(true)
                // jendela melayang tadi "meminjam" gambar video; kembalikan ke pemutar halaman ini
                if (wasFloating) pvRef[0]?.let { v -> v.player = null; v.player = ctrl.player }
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            ctrl.setVideoEnabled(false)
            nav.full = false
        }
    }
    // layar tetap nyala selama video jalan
    DisposableEffect(ctrl.isPlaying) {
        view.keepScreenOn = ctrl.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    // layar penuh = landscape + bar sistem disembunyikan
    LaunchedEffect(nav.full) {
        val act = ctx.ytActivity() ?: return@LaunchedEffect
        val wc = WindowCompat.getInsetsController(act.window, view)
        wc.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (nav.full) { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; wc.hide(WindowInsetsCompat.Type.systemBars()) }
        else { act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; wc.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // detail + video terkait; terkait juga masuk antrean biar autoplay kayak YouTube
    LaunchedEffect(cur?.id) {
        val id = cur?.id ?: return@LaunchedEffect
        details = null; loadErr = false; descOpen = false
        val d = withContext(Dispatchers.IO) { runCatching { YtTube.details(id) }.getOrNull() }
        if (d == null) { loadErr = true; return@LaunchedEffect }
        details = d
        ctrl.appendVideos(id, d.related.map { it.toSong() })
    }

    Column(Modifier.fillMaxSize().background(if (nav.full) Color.Black else Bg)) {
        if (!nav.full) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).pressable(0.85f) { nav.watching = false }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(30.dp))
                }
                YtLogo(24.dp)
                Spacer(Modifier.width(6.dp))
                Text("Lexiaa Tube", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        val pm = if (nav.full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        Box(pm.background(Color.Black), contentAlignment = Alignment.Center) {
            if (cur == null) Text(tx("Belum ada video yang diputar"), color = YtMuted)
            else AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        pvRef[0] = this
                        useController = true
                        setBackgroundColor(AColor.BLACK)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> ctrlShown = v == android.view.View.VISIBLE })
                    }
                },
                update = { if (it.player !== ctrl.player) it.player = ctrl.player },
                onRelease = { it.player = null; pvRef[0] = null },
                modifier = Modifier.fillMaxSize()
            )
            // tombol mini-player + layar penuh + titik tiga: ikut muncul/hilang bareng kontrol pemutar
            if (cur != null && ctrlShown) Row(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf<Pair<androidx.compose.ui.graphics.vector.ImageVector, () -> Unit>>(
                    PipIcon to { goPip() },
                    (if (nav.full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen) to { nav.full = !nav.full },
                    Icons.Rounded.MoreVert to { menuOpen = true }
                ).forEach { (ic, act) ->
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color(0x99000000)).pressable(0.85f) { act() },
                        contentAlignment = Alignment.Center
                    ) { Icon(ic, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                }
            }
        }
        if (menuOpen) VideoMenu(ctrl, nav.full, { nav.full = !nav.full }, { menuOpen = false })
        if (pipAsk) ConfirmDialog(
            tx("Mini-player melayang"),
            tx("Biar video tetap kelihatan di atas app lain, nyalain izin \"Tampil di atas app lain\" buat Lexiaa. Habis itu tekan tombolnya lagi."),
            tx("Buka pengaturan"),
            { pipAsk = false; FloatingTube.askPermission(ctx) },
            { pipAsk = false }
        )
        if (nav.full) return@Column

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(details?.title ?: cur?.title ?: "", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
                    val d = details
                    if (d != null) {
                        val stats = listOfNotNull(
                            if (d.views >= 0) "${countText(d.views)} ${tx("x ditonton")}" else null,
                            d.ago?.ifBlank { null }
                        ).joinToString(" · ")
                        if (stats.isNotEmpty()) Text(stats, color = YtMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (d.avatar != null) AsyncImage(d.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp).clip(CircleShape).background(Tile))
                            Text(d.channel + "  ›", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).pressable(0.97f) { nav.profileOf = cur?.id }.padding(horizontal = 12.dp, vertical = 10.dp))
                            // tombol suka: simpan / buang video dari Koleksi
                            Row(
                                Modifier.clip(RoundedCornerShape(18.dp)).background(ChipOff)
                                    .pressable(0.92f) { if (cur != null) liked = YtTube.toggleLike(ctx, cur) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.ThumbUp, null, tint = if (liked) YtRed else Color.White, modifier = Modifier.size(18.dp))
                                Text(
                                    if (d.likes >= 0) countText(d.likes + if (liked) 1 else 0) else tx(if (liked) "Disukai" else "Suka"),
                                    color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                        }
                        if (cur != null) YtLyricsCard(ctrl, cur, lyricsOpen) { lyricsOpen = !lyricsOpen }
                        if (d.desc.isNotBlank()) {
                            Text(
                                d.desc, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 18.sp,
                                maxLines = if (descOpen) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tile)
                                    .pressable(0.99f) { descOpen = !descOpen }.padding(12.dp)
                            )
                        }
                    } else if (loadErr) {
                        Text(tx("Detail video gagal dimuat"), color = YtMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        if (cur != null) YtLyricsCard(ctrl, cur, lyricsOpen) { lyricsOpen = !lyricsOpen }
                    } else if (cur != null) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = YtRed, strokeWidth = 2.dp, modifier = Modifier.size(26.dp)) }
                    }
                }
            }
            val rel = details?.related.orEmpty()
            if (rel.isNotEmpty()) {
                item { Text(tx("Berikutnya"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp)) }
                items(rel, key = { "r" + it.id }) { v -> RelatedRow(v) { ctrl.playVideo(v.toSong()) } }
            }
        }
    }
}

/** Lirik buat video musik: ketuk buat buka. Jalan otomatis ngikutin lagu (sama kayak di pemutar Musik) */
@Composable
private fun YtLyricsCard(ctrl: PlayerController, song: Song, open: Boolean, onToggle: () -> Unit) {
    Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tile)) {
        Row(Modifier.fillMaxWidth().pressable(0.99f) { onToggle() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lyrics, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(tx("Lirik"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 10.dp))
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = YtMuted, modifier = Modifier.size(22.dp))
        }
        if (open) LyricsPanel(ctrl, song, Modifier.fillMaxWidth().height(380.dp).padding(horizontal = 4.dp, vertical = 4.dp))
    }
}

@Composable
private fun RelatedRow(v: YtVid, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressable(0.98f) { onClick() }.padding(horizontal = 16.dp, vertical = 7.dp)) {
        Box(Modifier.width(160.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Tile)) {
            AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (v.durationSec > 0) DurationBadge(v.durationSec, Modifier.align(Alignment.BottomEnd).padding(5.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(v.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Text(v.channel, color = YtMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            if (v.views >= 0) Text("${countText(v.views)} ${tx("x ditonton")}", color = YtMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}


// =====================================================================================
//  BAR BAWAH + TAB: Beranda, Cari, Koleksi, Riwayat, Pengaturan
// =====================================================================================

/** Header Lexiaa Tube (tombol kembali + logo + nama), dipakai semua tab */
@Composable
private fun YtHeader(nav: YtNav) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).pressable(0.85f) { nav.open = false }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White)
        }
        YtLogo(30.dp)
        Spacer(Modifier.width(8.dp))
        Text("Lexiaa Tube", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    }
}

private val YtTabs = listOf(
    Triple("Beranda", Icons.Rounded.Home, 0),
    Triple("Cari", Icons.Rounded.Search, 1),
    Triple("Koleksi", Icons.Rounded.VideoLibrary, 2),
    Triple("Riwayat", Icons.Rounded.History, 3),
    Triple("Pengaturan", Icons.Rounded.Settings, 4)
)

@Composable
private fun YtTabBar(nav: YtNav) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF0E1322))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(60.dp)) {
            YtTabs.forEach { (label, icon, i) ->
                val on = nav.tab == i
                Column(
                    Modifier.weight(1f).fillMaxHeight().pressable(0.9f) { nav.tab = i },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.width(34.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (on) YtRed else Color.Transparent)
                    )
                    Icon(icon, null, tint = if (on) Color.White else YtMuted, modifier = Modifier.padding(top = 5.dp).size(24.dp))
                    Text(tx(label), color = if (on) Color.White else YtMuted, fontSize = 11.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            }
        }
    }
}

/** Mini bar video yang lagi diputar (suara tetap jalan saat halaman nonton ditutup), duduk di atas bar tab */
@Composable
private fun YtMiniBar(ctrl: PlayerController, nav: YtNav) {
    val cur = ctrl.current?.takeIf { it.video } ?: return
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(64.dp)
            .barPanel(RoundedCornerShape(16.dp), Color(0xF01A1F2E)).pressable(0.985f) { nav.watching = true }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(cur.artUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.width(84.dp).height(48.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(cur.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(cur.artist, color = YtMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (ctrl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White,
            modifier = Modifier.size(40.dp).pressable(0.8f) { ctrl.toggle() }.padding(6.dp))
    }
}

@Composable
private fun YtEmpty(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 90.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = YtMuted.copy(alpha = 0.6f), modifier = Modifier.size(56.dp))
        Text(text, color = YtMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
    }
}

/** Baris video ringkas + tombol aksi di kanan (hapus) */
@Composable
private fun YtMiniRow(v: YtVid, actionIcon: androidx.compose.ui.graphics.vector.ImageVector, onAction: () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressable(0.98f) { onClick() }.padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Tile)) {
            AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (v.durationSec > 0) DurationBadge(v.durationSec, Modifier.align(Alignment.BottomEnd).padding(5.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(v.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Text(v.channel, color = YtMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        Box(Modifier.size(44.dp).pressable(0.8f) { onAction() }, contentAlignment = Alignment.Center) {
            Icon(actionIcon, null, tint = YtMuted, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun YtSectionTitle(text: String, trailing: String? = null, onTrailing: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = YtRed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.pressable(0.9f) { onTrailing() }.padding(6.dp))
    }
}

/** Tab Koleksi: video yang disukai (tombol suka di halaman nonton) */
@Composable
private fun YtCollection(ctrl: PlayerController, nav: YtNav) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(YtTube.liked(ctx)) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        YtHeader(nav)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { YtSectionTitle(tx("Video yang disukai"), if (items.isNotEmpty()) "${items.size} video" else null) }
            if (items.isEmpty()) item { YtEmpty(Icons.Rounded.ThumbUp, tx("Belum ada video yang disukai.\nTekan tombol Suka di halaman nonton buat nyimpen video ke sini.")) }
            items(items, key = { it.id }) { v ->
                YtMiniRow(v, Icons.Rounded.Close, { YtTube.removeLike(ctx, v.id); items = YtTube.liked(ctx) }) {
                    ctrl.playVideo(v.toSong()); nav.watching = true
                }
            }
        }
    }
}

/** Tab Riwayat: video yang pernah ditonton (maks 50) + riwayat pencarian */
@Composable
private fun YtHistory(ctrl: PlayerController, nav: YtNav) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(YtTube.history(ctx)) }
    var qs by remember { mutableStateOf(YtTube.queries(ctx)) }
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        YtHeader(nav)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (qs.isNotEmpty()) {
                item { YtSectionTitle(tx("Pencarian terakhir")) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(qs) { q ->
                            Row(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(ChipOff).pressable(0.92f) { nav.q = q; nav.submitted = q; nav.tab = 1 }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.History, null, tint = YtMuted, modifier = Modifier.size(16.dp))
                                Text(q, color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
            item { YtSectionTitle(tx("Terakhir ditonton"), if (items.isNotEmpty()) tx("Hapus semua") else null) { confirmClear = true } }
            if (items.isEmpty()) item { YtEmpty(Icons.Rounded.History, tx("Belum ada video yang ditonton.")) }
            items(items, key = { it.id }) { v ->
                YtMiniRow(v, Icons.Rounded.Close, { YtTube.removeHistory(ctx, v.id); items = YtTube.history(ctx) }) {
                    ctrl.playVideo(v.toSong()); nav.watching = true
                }
            }
        }
    }
    if (confirmClear) ConfirmDialog(
        tx("Hapus riwayat tonton?"), tx("Semua video di riwayat tonton Lexiaa Tube akan dihapus."), tx("Hapus"),
        { YtTube.clearHistory(ctx); items = emptyList(); confirmClear = false }, { confirmClear = false }
    )
}

/** Tab Pengaturan Lexiaa Tube */
@Composable
private fun YtSettings(ctrl: PlayerController, nav: YtNav) {
    val ctx = LocalContext.current
    var histOn by remember { mutableStateOf(YtTube.historyOn(ctx)) }
    var qOn by remember { mutableStateOf(YtTube.queriesOn(ctx)) }
    var qualityPick by remember { mutableStateOf(false) }
    var fxOpen by remember { mutableStateOf(false) }
    var overlayOk by remember { mutableStateOf(FloatingTube.canDraw(ctx)) }
    LaunchedEffect(Unit) { while (true) { overlayOk = FloatingTube.canDraw(ctx); delay(1000) } } // ikut berubah setelah balik dari halaman izin
    var confirm by remember { mutableStateOf("") } // "hist" | "query" | "liked"
    var tick by remember { mutableIntStateOf(0) }   // paksa hitung ulang jumlah setelah hapus
    val histN = remember(tick) { YtTube.history(ctx).size }
    val qN = remember(tick) { YtTube.queries(ctx).size }
    val likedN = remember(tick) { YtTube.liked(ctx).size }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        YtHeader(nav)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            YtSectionTitle(tx("Pemutaran"))
            YtSetRow(Icons.Rounded.HighQuality, tx("Kualitas video"), "${ctrl.videoH}p") { qualityPick = true }
            YtSetRow(Icons.Rounded.Equalizer, tx("Equalizer & efek audio"), AudioFx.summary()) { fxOpen = true }

            YtSectionTitle(tx("Mini-player melayang"))
            YtSetRow(PipIcon, tx("Izin tampil di atas app lain"), if (overlayOk) tx("Aktif") else tx("Belum aktif")) { FloatingTube.askPermission(ctx) }
            Text(
                tx("Tekan tombol PiP di samping layar penuh buat munculin jendela video kecil. Geser buat pindah, tarik pegangan di pojok bawah buat atur ukuran (ketuk dua kali = kecil/besar). Keluar app tanpa tombol itu = cuma suaranya yang lanjut."),
                color = YtMuted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            YtSectionTitle(tx("Privasi & riwayat"))
            YtSetSwitch(Icons.Rounded.History, tx("Simpan riwayat tonton"), histOn) { histOn = it; YtTube.setHistoryOn(ctx, it) }
            YtSetSwitch(Icons.Rounded.Search, tx("Simpan riwayat pencarian"), qOn) { qOn = it; YtTube.setQueriesOn(ctx, it) }
            YtSetRow(Icons.Rounded.DeleteSweep, tx("Hapus riwayat tonton"), "$histN video") { if (histN > 0) confirm = "hist" }
            YtSetRow(Icons.Rounded.DeleteSweep, tx("Hapus riwayat pencarian"), "$qN") { if (qN > 0) confirm = "query" }

            YtSectionTitle(tx("Koleksi"))
            YtSetRow(Icons.Rounded.ThumbUp, tx("Kosongkan video yang disukai"), "$likedN video") { if (likedN > 0) confirm = "liked" }

            YtSectionTitle(tx("Tentang"))
            Text(
                tx("Lexiaa Tube memutar video lewat pemutar Lexiaa, jadi suara tetap jalan di latar / layar mati. Riwayat dan koleksi disimpan di HP ini."),
                color = YtMuted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
    if (fxOpen) AudioFxDialog { fxOpen = false }
    if (qualityPick) PickDialog(
        tx("Kualitas video"), VideoHeights.map { "${it}p" to "" }, VideoHeights.indexOf(ctrl.videoH), { qualityPick = false }
    ) { ctrl.changeVideoQuality(VideoHeights[it]); qualityPick = false }
    if (confirm.isNotEmpty()) {
        val (t, m) = when (confirm) {
            "hist" -> tx("Hapus riwayat tonton?") to tx("Semua video di riwayat tonton akan dihapus.")
            "query" -> tx("Hapus riwayat pencarian?") to tx("Semua kata kunci yang pernah dicari akan dihapus.")
            else -> tx("Kosongkan video yang disukai?") to tx("Semua video di Koleksi akan dihapus.")
        }
        ConfirmDialog(t, m, tx("Hapus"), {
            when (confirm) { "hist" -> YtTube.clearHistory(ctx); "query" -> YtTube.clearQueries(ctx); else -> YtTube.clearLiked(ctx) }
            tick++; confirm = ""
        }, { confirm = "" })
    }
}

@Composable
private fun YtSetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressable(0.98f) { onClick() }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        Text(value, color = YtMuted, fontSize = 14.sp)
    }
}

@Composable
private fun YtSetSwitch(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().pressable(0.98f) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        androidx.compose.material3.Switch(
            checked, null,
            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = YtRed, checkedThumbColor = Color.White)
        )
    }
}
