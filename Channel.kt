package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler

private class ChannelData(val name: String, val avatar: String?, val banner: String?, val subs: Long, val desc: String,
                          val tab: ListLinkHandler?, val vids: List<YtVid>, val next: Page?)

private fun loadChannel(videoId: String): ChannelData {
    val url = Yt.info(videoId).uploaderUrl
    val c = ChannelInfo.getInfo(ServiceList.YouTube, url)
    val tab = c.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
    val t = tab?.let { ChannelTabInfo.getInfo(ServiceList.YouTube, it) }
    return ChannelData(c.name, c.avatars.maxByOrNull { it.height }?.url, c.banners.maxByOrNull { it.width }?.url,
        c.subscriberCount, c.description.orEmpty(), tab, t?.let { YtTube.toVids(it.relatedItems) }.orEmpty(), t?.nextPage)
}

/** Profil channel pemilik video [videoId] beserta daftar videonya */
@Composable
fun ChannelPage(videoId: String, onClose: () -> Unit, onPlay: (YtVid) -> Unit) {
    var data by remember(videoId) { mutableStateOf<ChannelData?>(null) }
    var vids by remember(videoId) { mutableStateOf<List<YtVid>>(emptyList()) }
    var next by remember(videoId) { mutableStateOf<Page?>(null) }
    var failed by remember(videoId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(videoId) {
        val r = withContext(Dispatchers.IO) { runCatching { loadChannel(videoId) } }
        data = r.getOrNull(); vids = data?.vids.orEmpty(); next = data?.next; failed = r.isFailure
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LazyColumn(Modifier.fillMaxSize().background(Color(0xFF0B0F1A))) {
            item {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, tx("Kembali"), tint = Color.White) }
                val d = data
                if (d == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    if (failed) Text(tx("Gagal memuat profil. Cek internet, lalu buka lagi."), color = Color.White)
                    else CircularProgressIndicator(color = Color.White)
                } else {
                    if (d.banner != null) AsyncImage(d.banner, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(6f))
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(d.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(CircleShape))
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(d.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            if (d.subs >= 0) Text("%,d subscriber".format(d.subs), color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                    if (d.desc.isNotBlank()) Text(d.desc, color = Color.Gray, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
                    Text("Video", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                }
            }
            items(vids, key = { it.id }) { v ->
                Column(Modifier.fillMaxWidth().pressable(0.98f) { onPlay(v); onClose() }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    AsyncImage(v.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)))
                    Text(v.title, color = Color.White, fontSize = 15.sp, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
                    v.ago?.let { Text(it, color = Color.Gray, fontSize = 12.sp) }
                }
            }
            val tab = data?.tab
            val page = next
            if (tab != null && page != null && Page.isValid(page)) item {
                TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { ChannelTabInfo.getMoreItems(ServiceList.YouTube, tab, page) } }
                            .onSuccess { m -> vids = (vids + YtTube.toVids(m.items)).distinctBy { it.id }; next = m.nextPage }
                        busy = false
                    }
                }) { Text(tx(if (busy) "Memuat…" else "Muat lebih banyak")) }
            }
        }
    }
}
