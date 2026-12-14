package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem

/** Jenis tab yang didukung. Urutannya = urutan tampil. Tab yang nggak dimiliki akun tersebut otomatis nggak muncul. */
private class TabKind(val filter: String, val label: String, val shorts: Boolean = false, val playlists: Boolean = false)

private val TAB_KINDS = listOf(
    TabKind(ChannelTabs.VIDEOS, "Video"),
    TabKind(ChannelTabs.SHORTS, "Shorts", shorts = true),
    TabKind(ChannelTabs.LIVESTREAMS, "Live"),
    TabKind(ChannelTabs.TRACKS, "Lagu"),
    TabKind(ChannelTabs.PLAYLISTS, "Playlist", playlists = true),
    TabKind(ChannelTabs.ALBUMS, "Album", playlists = true)
)

private class TabData(val handler: ListLinkHandler, val kind: TabKind)

private class PlItem(val name: String, val url: String, val thumb: String?, val count: Long)

/** Isi satu tab (atau satu playlist): video dan/atau playlist + halaman berikutnya */
private class Feed(val vids: List<YtVid>, val pls: List<PlItem>, val next: Page?) {
    operator fun plus(o: Feed) = Feed((vids + o.vids).distinctBy { it.id }, (pls + o.pls).distinctBy { it.url }, o.next)
}

private fun feedOf(items: List<InfoItem>, next: Page?) = Feed(
    YtTube.toVids(items),
    items.filterIsInstance<PlaylistInfoItem>().map { PlItem(it.name, it.url, it.thumbnails.maxByOrNull { i -> i.height }?.url, it.streamCount) },
    next?.takeIf { Page.isValid(it) }
)

private class ChannelData(val name: String, val avatar: String?, val banner: String?, val subs: Long, val desc: String, val tabs: List<TabData>)

private fun loadChannel(videoId: String): ChannelData {
    val url = Yt.info(videoId).uploaderUrl
    val c = ChannelInfo.getInfo(ServiceList.YouTube, url)
    val tabs = TAB_KINDS.mapNotNull { k -> c.tabs.firstOrNull { k.filter in it.contentFilters }?.let { TabData(it, k) } }
    return ChannelData(c.name, c.avatars.maxByOrNull { it.height }?.url, c.banners.maxByOrNull { it.width }?.url,
        c.subscriberCount, c.description.orEmpty(), tabs)
}

private fun loadTab(t: TabData): Feed {
    val i = ChannelTabInfo.getInfo(ServiceList.YouTube, t.handler)
    return feedOf(i.relatedItems, i.nextPage)
}

private fun loadTabMore(t: TabData, p: Page): Feed {
    val m = ChannelTabInfo.getMoreItems(ServiceList.YouTube, t.handler, p)
    return feedOf(m.items, m.nextPage)
}

private fun loadPlaylist(url: String): Feed {
    val i = PlaylistInfo.getInfo(ServiceList.YouTube, url)
    return feedOf(i.relatedItems, i.nextPage)
}

private fun loadPlaylistMore(url: String, p: Page): Feed {
    val m = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, p)
    return feedOf(m.items, m.nextPage)
}

private fun clock(s: Int): String =
    if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

@Composable
private fun DurationBadge(sec: Int, modifier: Modifier) {
    if (sec <= 0) return
    Text(clock(sec), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp))
}

/**
 * Profil channel pemilik video [videoId]. Dipakai Tube dan Cinema.
 * Tab-nya mengikuti akun: cuma yang dimiliki channel itu yang tampil (Video, Shorts, Live, Lagu, Playlist, Album).
 * Nggak ada tombol Subscribe / Gabung.
 */
@Composable
fun ChannelPage(videoId: String, onClose: () -> Unit, onPlay: (YtVid) -> Unit) {
    var data by remember(videoId) { mutableStateOf<ChannelData?>(null) }
    var failed by remember(videoId) { mutableStateOf(false) }
    var selected by remember(videoId) { mutableIntStateOf(0) }
    val feeds = remember(videoId) { mutableStateMapOf<String, Feed>() }
    val tabFailed = remember(videoId) { mutableStateMapOf<String, Boolean>() }
    var retry by remember(videoId) { mutableIntStateOf(0) }
    var openPl by remember(videoId) { mutableStateOf<PlItem?>(null) }
    var plFeed by remember(videoId) { mutableStateOf<Feed?>(null) }
    var plFailed by remember(videoId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(videoId) {
        val r = withContext(Dispatchers.IO) { runCatching { loadChannel(videoId) } }
        data = r.getOrNull(); failed = r.isFailure
    }
    // muat isi tab yang dipilih (sekali per tab, hasilnya disimpan)
    LaunchedEffect(data, selected, retry) {
        val t = data?.tabs?.getOrNull(selected) ?: return@LaunchedEffect
        if (feeds[t.kind.filter] != null) return@LaunchedEffect
        tabFailed.remove(t.kind.filter)
        val r = withContext(Dispatchers.IO) { runCatching { loadTab(t) } }
        r.onSuccess { feeds[t.kind.filter] = it }.onFailure { tabFailed[t.kind.filter] = true }
    }
    LaunchedEffect(openPl, retry) {
        val p = openPl ?: return@LaunchedEffect
        plFeed = null; plFailed = false
        val r = withContext(Dispatchers.IO) { runCatching { loadPlaylist(p.url) } }
        plFeed = r.getOrNull(); plFailed = r.isFailure
    }

    val d = data
    val tab = d?.tabs?.getOrNull(selected)
    val pl = openPl
    val feed = if (pl != null) plFeed else tab?.let { feeds[it.kind.filter] }
    val feedFailed = if (pl != null) plFailed else tab?.let { tabFailed[it.kind.filter] == true } ?: false
    val shortsGrid = pl == null && tab?.kind?.shorts == true
    val playHere: (YtVid) -> Unit = { onPlay(it); onClose() }

    Dialog(
        onDismissRequest = { if (openPl != null) openPl = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LazyColumn(Modifier.fillMaxSize().background(Color(0xFF0B0F1A))) {
            item {
                IconButton(onClick = { if (openPl != null) openPl = null else onClose() }) {
                    Icon(Icons.Rounded.ArrowBack, tx("Kembali"), tint = Color.White)
                }
                if (d == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    if (failed) Text(tx("Gagal memuat profil. Cek internet, lalu buka lagi."), color = Color.White)
                    else CircularProgressIndicator(color = Color.White)
                } else {
                    if (d.banner != null) AsyncImage(d.banner, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(6f))
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(d.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(CircleShape))
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(d.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            if (d.subs >= 0) Text(txf("{n} subscribers", "n" to "%,d".format(d.subs)), color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                    if (d.desc.isNotBlank()) Text(d.desc, color = Color.Gray, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
                    if (pl == null && d.tabs.isNotEmpty()) Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)
                    ) {
                        d.tabs.forEachIndexed { i, t ->
                            val sel = i == selected
                            Column(
                                Modifier.width(IntrinsicSize.Max).pressable(0.97f) { selected = i }.padding(horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(tx(t.kind.label), color = if (sel) Color.White else Color.Gray, fontSize = 15.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(vertical = 10.dp))
                                Box(Modifier.fillMaxWidth().height(2.dp).background(if (sel) Color.White else Color.Transparent))
                            }
                        }
                    }
                    if (pl != null) Text(pl.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(16.dp))
                    else Spacer(Modifier.height(8.dp))
                }
            }

            if (d != null) {
                if (feed == null) item(key = "state") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        when {
                            feedFailed -> TextButton(onClick = { retry++ }) { Text(tx("Coba lagi")) }
                            d.tabs.isEmpty() && pl == null -> Text(tx("Belum ada konten di channel ini."), color = Color.Gray)
                            else -> CircularProgressIndicator(color = Color.White)
                        }
                    }
                } else {
                    if (feed.vids.isEmpty() && feed.pls.isEmpty()) item(key = "empty") {
                        Text(tx("Belum ada konten di tab ini."), color = Color.Gray, modifier = Modifier.fillMaxWidth().padding(32.dp))
                    }

                    if (shortsGrid) items(feed.vids.chunked(2), key = { row -> "s" + row.first().id }) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { v ->
                                Column(Modifier.weight(1f).pressable(0.97f) { playHere(v) }) {
                                    AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)))
                                    Text(v.title, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                    v.ago?.let { Text(it, color = Color.Gray, fontSize = 11.sp) }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    } else items(feed.vids, key = { "v" + it.id }) { v ->
                        Column(Modifier.fillMaxWidth().pressable(0.98f) { playHere(v) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Box {
                                AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)))
                                DurationBadge(v.durationSec, Modifier.align(Alignment.BottomEnd))
                            }
                            Text(v.title, color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                            v.ago?.let { Text(it, color = Color.Gray, fontSize = 12.sp) }
                        }
                    }

                    items(feed.pls, key = { "p" + it.url }) { p ->
                        Row(Modifier.fillMaxWidth().pressable(0.98f) { openPl = p }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(p.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(p.name, color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (p.count >= 0) Text(txf("{n} videos", "n" to p.count), color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }

                    val next = feed.next
                    if (next != null) item(key = "more") {
                        TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                            busy = true
                            scope.launch {
                                val r = withContext(Dispatchers.IO) {
                                    runCatching { if (pl != null) loadPlaylistMore(pl.url, next) else loadTabMore(tab!!, next) }
                                }
                                val m = r.getOrNull()
                                if (m != null) {
                                    if (pl != null) {
                                        plFeed = plFeed?.plus(m)
                                    } else if (tab != null) {
                                        val key = tab.kind.filter
                                        val old = feeds[key]
                                        if (old != null) feeds[key] = old + m
                                    }
                                }
                                busy = false
                            }
                        }) { Text(tx(if (busy) "Memuat…" else "Muat lebih banyak")) }
                    }
                }
            }
        }
    }
}
