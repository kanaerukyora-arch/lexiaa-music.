package com.lexiaa.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale

private val Muted = Color(0xFFB0B5C4)
private val PadH = Modifier.padding(horizontal = 20.dp)

// ---------------------------------------------------------------- navigasi

/** Tujuan layar detail yang numpuk di atas tab (artis / album) */
sealed class Dest {
    data class ArtistD(val name: String) : Dest()
    data class AlbumD(val album: AlbumInfo) : Dest()
}

/** Dipakai layar mana aja buat buka halaman artis / album tanpa oper-oper callback */
class NavActions(val artist: (String) -> Unit, val album: (AlbumInfo) -> Unit)

val LocalNav = staticCompositionLocalOf { NavActions({}, {}) }

data class ArtistCard(val name: String, val art: String?)

/** Nama artis cocok? k harus sudah lewat normArtist() */
fun sameArtist(a: String, k: String): Boolean {
    val x = normArtist(a)
    return x.isNotBlank() && k.isNotBlank() && (x.contains(k) || k.contains(x))
}

private fun Modifier.blockTouches(): Modifier = clickable(
    interactionSource = MutableInteractionSource(), indication = null
) { }

// ---------------------------------------------------------------- avatar & rail

private val thumbGate = Semaphore(3)

/** Lingkaran foto artis. Foto asli diambil pelan-pelan (di-cache); sebelum dapet, pakai cover lagu. */
@Composable
fun ArtistAvatar(name: String, fallback: String?, size: Dp, modifier: Modifier = Modifier) {
    val real by produceState<String?>(Yt.cachedArtistThumb(name), name) {
        if (value == null) value = withContext(Dispatchers.IO) { thumbGate.withPermit { Yt.artistThumb(name) } }
    }
    val url = real ?: fallback
    Box(
        modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF3A3F55), Color(0xFF14172A)))),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Person, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(size * 0.5f))
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun ArtistCircle(name: String, art: String?, onClick: () -> Unit, size: Dp = 112.dp) {
    Column(Modifier.width(size).pressable(0.95f, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtistAvatar(name, art, size)
        Text(
            name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)
        )
    }
}

/** Baris geser berisi lingkaran artis; ketuk = buka halaman artis */
@Composable
fun ArtistRow(list: List<ArtistCard>, edge: Dp = 20.dp) {
    val nav = LocalNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(list) { a -> ArtistCircle(a.name, a.art, { nav.artist(a.name) }) }
    }
}

// ---------------------------------------------------------------- halaman artis

private class ArtistData {
    var info by mutableStateOf<ArtistInfo?>(null)
    var songs by mutableStateOf<List<Song>?>(null)
    var albums by mutableStateOf<List<AlbumInfo>?>(null)
    var videos by mutableStateOf<List<Song>?>(null)
    var similar by mutableStateOf<List<ArtistCard>?>(null)
    var done = false
}

private val artistCache = HashMap<String, ArtistData>()

private fun fmtSubs(n: Long): String? = when {
    n <= 0 -> null
    n >= 1_000_000 -> String.format(Locale.US, "%.2f jt", n / 1_000_000.0).replace('.', ',') + " subscriber"
    n >= 1_000 -> String.format(Locale.US, "%.1f rb", n / 1_000.0).replace('.', ',') + " subscriber"
    else -> "$n subscriber"
}

@Composable
private fun BackBtn(onBack: () -> Unit) {
    Box(
        Modifier.size(40.dp).pressable(0.88f, onBack).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun ScreenTitle(text: String) {
    Text(
        text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
        modifier = PadH.padding(top = 32.dp, bottom = 14.dp)
    )
}

@Composable
private fun RowSkeleton(circle: Boolean = false) {
    Row(PadH, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { Skeleton(Modifier.size(if (circle) 112.dp else 140.dp), if (circle) CircleShape else RoundedCornerShape(10.dp)) }
    }
}

@Composable
fun ArtistScreen(name: String, ctrl: PlayerController, store: Store, onBack: () -> Unit) {
    val nav = LocalNav.current
    val d = remember(name) {
        if (artistCache.size > 24) artistCache.clear()
        artistCache.getOrPut(name) { ArtistData() }
    }

    LaunchedEffect(name) {
        if (d.done) return@LaunchedEffect
        val k = normArtist(name)
        withContext(Dispatchers.IO) {
            coroutineScope {
                launch {
                    val l = runCatching { Yt.searchArtists(name) }.getOrDefault(emptyList())
                    d.info = l.firstOrNull { normArtist(it.name) == k } ?: l.firstOrNull()
                }
                launch {
                    val all = runCatching { Yt.search(name) }.getOrDefault(emptyList())
                    val mine = all.filter { sameArtist(it.artist, k) }
                    val list = (if (mine.size >= 3) mine else all).take(10)
                    d.songs = list
                    val seed = list.firstOrNull { sameArtist(it.artist, k) } ?: list.firstOrNull()
                    d.similar = if (seed == null) emptyList()
                    else runCatching { Yt.similarArtists(seed.id, name) }.getOrDefault(emptyList())
                        .take(12).map { ArtistCard(it.name, it.thumb) }
                }
                launch {
                    val all = runCatching { Yt.searchAlbums(name) }.getOrDefault(emptyList())
                    val mine = all.filter { sameArtist(it.artist, k) }
                    d.albums = (if (mine.isNotEmpty()) mine else all).take(12)
                }
                launch {
                    val all = runCatching { Yt.searchVideos(name) }.getOrDefault(emptyList())
                    val mine = all.filter { sameArtist(it.artist, k) }
                    d.videos = (if (mine.size >= 2) mine else all).take(10)
                }
            }
        }
        d.done = !d.songs.isNullOrEmpty()
    }

    val songs = d.songs
    val title = d.info?.name ?: name
    val img = d.info?.thumb ?: songs?.firstOrNull()?.artUrl
    var showAll by remember(name) { mutableStateOf(false) }
    val following = store.isFollowing(name)
    val followBg by animateColorAsState(if (following) Color(0xFF2F6BFF) else Color.Transparent, label = "follow")

    Box(Modifier.fillMaxSize().background(Bg).blockTouches()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 270.dp)) {
            // Header: foto gede + nama
            item {
                Box(Modifier.fillMaxWidth().height(400.dp)) {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3B3114), Bg))))
                    if (img != null) {
                        AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Bg)))
                    Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp)) { BackBtn(onBack) }
                    Box(Modifier.align(Alignment.BottomStart)) {
                        Entrance(0) {
                            Text(
                                title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = PadH.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
            // Ikuti + acak + putar
            item {
                Column(PadH) {
                    fmtSubs(d.info?.subs ?: -1L)?.let { Text(it, color = Muted, fontSize = 13.sp) }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.weight(1f).height(44.dp).pressable(0.97f) { store.toggleFollow(name) }
                                .clip(CircleShape).background(followBg)
                                .border(1.dp, if (following) Color(0xFF2F6BFF) else Color.White.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (following) tx("Diikuti") else tx("Ikuti"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        PlayCircle(44.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Shuffle) {
                            if (!songs.isNullOrEmpty()) ctrl.playList(songs.shuffled(), 0)
                        }
                        PlayCircle(44.dp, Color.White, Color.Black, Icons.Rounded.PlayArrow) {
                            if (!songs.isNullOrEmpty()) ctrl.playList(songs, 0)
                        }
                    }
                }
            }
            // Lagu teratas
            item { ScreenTitle(tx("Lagu teratas")) }
            item {
                Section(songs == null, 0, {
                    Column(PadH, verticalArrangement = Arrangement.spacedBy(14.dp)) { repeat(4) { Skeleton(Modifier.fillMaxWidth().height(52.dp)) } }
                }) {
                    val list = songs.orEmpty()
                    Column(PadH) {
                        if (list.isEmpty()) {
                            Text(tx("Lagunya nggak ketemu. Cek internet lu ya."), color = Muted, fontSize = 14.sp)
                        }
                        (if (showAll) list else list.take(5)).forEachIndexed { i, s ->
                            SongRow(s, ctrl, store) { ctrl.playList(list, i) }
                        }
                        if (list.size > 5) {
                            Text(
                                if (showAll) tx("Tampilkan lebih sedikit") else tx("Tampilkan semua"),
                                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 10.dp).pressable(0.95f) { showAll = !showAll }
                                    .clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                    .padding(horizontal = 18.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
            // Album
            val albums = d.albums
            if (albums == null || albums.isNotEmpty()) {
                item { ScreenTitle(tx("Album")) }
                item {
                    Section(albums == null, 1, { RowSkeleton() }) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(albums.orEmpty()) { a ->
                                Column(Modifier.width(140.dp).pressable(0.95f) { nav.album(a) }) {
                                    Art(Song(a.title, a.artist, artUrl = a.thumb), Modifier.size(140.dp), RoundedCornerShape(10.dp), 36.dp)
                                    Text(a.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                    Text(a.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            // Video
            val videos = d.videos
            if (videos == null || videos.isNotEmpty()) {
                item { ScreenTitle(tx("Video")) }
                item {
                    Section(videos == null, 2, {
                        Row(PadH, horizontalArrangement = Arrangement.spacedBy(12.dp)) { repeat(2) { Skeleton(Modifier.width(200.dp).height(112.dp), RoundedCornerShape(10.dp)) } }
                    }) {
                        val vl = videos.orEmpty()
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(vl) { i, v ->
                                Column(Modifier.width(200.dp).pressable(0.95f) { ctrl.playList(vl, i) }) {
                                    Art(v, Modifier.width(200.dp).height(112.dp), RoundedCornerShape(10.dp), 36.dp)
                                    Text(v.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                    Text(v.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            // Penggemar mungkin juga suka
            val similar = d.similar
            if (similar == null || similar.isNotEmpty()) {
                item { ScreenTitle(tx("Penggemar mungkin juga suka")) }
                item {
                    Section(similar == null, 3, { RowSkeleton(circle = true) }) { ArtistRow(similar.orEmpty()) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- halaman album

@Composable
fun AlbumScreen(album: AlbumInfo, ctrl: PlayerController, store: Store, onBack: () -> Unit) {
    val nav = LocalNav.current
    var tracks by remember(album.url) { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(album.url) {
        tracks = withContext(Dispatchers.IO) { runCatching { Yt.albumTracks(album.url, album.thumb) }.getOrDefault(emptyList()) }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.4f to Bg, 1f to Bg)).blockTouches()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 270.dp)) {
            item {
                Column(PadH.padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth()) { BackBtn(onBack) }
                    Spacer(Modifier.height(8.dp))
                    Entrance(0) {
                        Art(Song(album.title, album.artist, artUrl = album.thumb), Modifier.size(230.dp), RoundedCornerShape(14.dp), 64.dp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        album.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (album.artist.isNotBlank()) {
                        Text(
                            album.artist, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp).pressable(0.95f) { nav.artist(album.artist) }
                        )
                    }
                    Row(
                        Modifier.padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        val saved = store.isAlbumSaved(album.url)
                        PlayCircle(44.dp, if (saved) Color(0xFF2F6BFF) else Color(0xFF262B3A), Color.White,
                            if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { store.toggleAlbum(album) }
                        PlayCircle(44.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Shuffle) {
                            tracks?.takeIf { it.isNotEmpty() }?.let { ctrl.playList(it.shuffled(), 0) }
                        }
                        PlayCircle(56.dp, Color.White, Color.Black, Icons.Rounded.PlayArrow) {
                            tracks?.takeIf { it.isNotEmpty() }?.let { ctrl.playList(it, 0) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
            item {
                val list = tracks
                Section(list == null, 0, {
                    Column(PadH, verticalArrangement = Arrangement.spacedBy(14.dp)) { repeat(5) { Skeleton(Modifier.fillMaxWidth().height(52.dp)) } }
                }) {
                    val l = list.orEmpty()
                    Column(PadH) {
                        if (l.isEmpty()) Text(tx("Lagu album-nya nggak kebuka. Cek internet lu ya."), color = Muted, fontSize = 14.sp)
                        l.forEachIndexed { i, s -> SongRow(s, ctrl, store) { ctrl.playList(l, i) } }
                    }
                }
            }
        }
    }
}
