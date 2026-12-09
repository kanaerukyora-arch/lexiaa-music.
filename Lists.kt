package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Pink = Color(0xFFFF5C7A)
private val Muted = Color(0xFFB0B5C4)
private val ListPad = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 260.dp)

@Composable
fun SongRow(song: Song, ctrl: PlayerController, store: Store, onPlay: () -> Unit) {
    val active = song.id.isNotEmpty() && ctrl.current?.id == song.id
    val liked = store.isFav(song.id)
    Row(
        Modifier.fillMaxWidth().pressable(0.98f) { onPlay() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, color = if (active) Pink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = if (song.durationSec > 0) "${song.artist} · ${fmt(song.durationSec * 1000L)}" else song.artist
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
            tint = if (liked) Pink else Muted, modifier = Modifier.size(24.dp).pressable(0.8f) { store.toggleFav(song) }
        )
        Spacer(Modifier.width(14.dp))
        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = Muted, modifier = Modifier.size(26.dp).pressable(0.8f) { store.addTarget = song })
    }
}

/** Baris "baru dicari": cover, judul, lalu tombol tambah (+) dan hapus (X) */
@Composable
private fun RecentPickRow(song: Song, ctrl: PlayerController, store: Store) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f) { store.addSearchPick(song); ctrl.play(song) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            val active = ctrl.current?.id == song.id
            Text(song.title, color = if (active) Pink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (store.isFav(song.id)) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, null,
            tint = if (store.isFav(song.id)) Color(0xFF3DD68C) else Muted,
            modifier = Modifier.size(26.dp).pressable(0.8f) { store.addTarget = song }
        )
        Icon(
            Icons.Rounded.Close, null, tint = Muted,
            modifier = Modifier.padding(start = 14.dp).size(24.dp).pressable(0.8f) { store.removeSearchPick(song.id) }
        )
    }
}

@Composable
private fun SearchHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(top = 26.dp, bottom = 14.dp))
}

private val Shortcuts = listOf(
    "Mood dan genre" to "playlist mood indonesia",
    "Tangga lagu" to "top 50 lagu indonesia",
    "Rilis baru" to "lagu indonesia terbaru"
)

private val Genres = listOf(
    "Pop" to 0xFFB02A6B, "Dangdut" to 0xFFC8782A, "Rock" to 0xFF8A2A2A, "Hip hop" to 0xFF4A4F8A,
    "Jazz" to 0xFF2A6B8A, "K-Pop" to 0xFF8A2AB0, "Indie" to 0xFF3A7A4A, "Religi" to 0xFF2A8A7A,
    "Akustik" to 0xFF8A6A2F, "Galau" to 0xFF3A4260
)

@Composable
fun SearchScreen(
    ctrl: PlayerController, store: Store, pending: String?,
    onMic: () -> Unit = {}, onActive: (Boolean) -> Unit = {}, onConsumed: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var artists by remember { mutableStateOf<List<ArtistInfo>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var submit by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val active = focused || q.isNotBlank()

    LaunchedEffect(pending) { if (pending != null) { q = pending; onConsumed() } }
    LaunchedEffect(active) { onActive(active) }
    DisposableEffect(Unit) { onDispose { onActive(false) } }
    fun leave() { q = ""; focusManager.clearFocus() }
    BackHandler(active) { leave() }

    // cari otomatis 0,7 dtk setelah berhenti ngetik, atau langsung pas tekan tombol cari
    LaunchedEffect(q, submit) {
        if (q.isBlank()) { results = emptyList(); artists = emptyList(); busy = false; err = null; return@LaunchedEffect }
        delay(700)
        busy = true; err = null
        try {
            val query = q.trim()
            val (songs, arts) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val ds = async { Yt.search(query) }
                    val da = async { runCatching { Yt.searchArtists(query) }.getOrDefault(emptyList()) }
                    ds.await() to da.await()
                }
            }
            results = songs
            artists = arts.take(8)
            if (songs.isEmpty() && arts.isEmpty()) err = tx("Nggak ada hasil")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err = "Pencarian gagal: ${e.message}"
        } finally { busy = false }
    }

    val recent = remember(store.history.size, store.history.firstOrNull()?.id) { store.history.take(10) }
    val most = remember(store.history.size, store.history.firstOrNull()?.id) { store.mostPlayed(6) }
    val topArtists = remember(store.history.size, store.followed.size) { topArtistCards(store) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        val barShape = RoundedCornerShape(28.dp)
        TextField(
            value = q, onValueChange = { q = it },
            placeholder = { Text(tx("Cari lagu, album, artis…"), color = Muted) },
            leadingIcon = {
                if (active) Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.pressable(0.85f) { leave() })
                else Icon(Icons.Rounded.Search, null, tint = Muted)
            },
            trailingIcon = {
                if (q.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = Muted, modifier = Modifier.pressable(0.8f) { q = "" })
                else Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.pressable(0.8f) { onMic() })
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit++ }),
            shape = barShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF1A1F2E), unfocusedContainerColor = Color(0xFF1A1F2E),
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth().border(1.dp, Color.White.copy(alpha = 0.22f), barShape).onFocusChanged { focused = it.isFocused }
        )
        if (busy) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp) }
        err?.let { Text(it, color = Muted, modifier = Modifier.padding(top = 16.dp)) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 260.dp)) {
            if (!active) {
                // ---- landing: kayak foto 1 ----
                if (recent.isNotEmpty()) {
                    item { SearchHeading(tx("Terakhir diputar")) }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(recent) { i, s ->
                                Column(Modifier.width(150.dp).pressable(0.95f) { ctrl.playList(recent, i) }) {
                                    Art(s, Modifier.size(150.dp), RoundedCornerShape(14.dp), 40.dp)
                                    Text(s.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                    Text(s.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                if (most.isNotEmpty()) {
                    item { SearchHeading(tx("Paling sering diputar")) }
                    itemsIndexed(most) { i, s ->
                        Row(
                            Modifier.fillMaxWidth().pressable(0.98f) { ctrl.playList(most, i) }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${i + 1}", color = Muted, fontSize = 15.sp, modifier = Modifier.width(30.dp))
                            Art(s, Modifier.size(62.dp), RoundedCornerShape(6.dp))
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(s.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (topArtists.isNotEmpty()) {
                    item { SearchHeading(tx("Artis favorit")) }
                    item { ArtistRow(topArtists, edge = 0.dp) }
                }
                item { SearchHeading(tx("Jelajahi")) }
                items(Shortcuts.chunked(2)) { row ->
                    Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (label, query) ->
                            Box(
                                Modifier.weight(1f).height(76.dp).pressable(0.97f) { q = query }
                                    .clip(RoundedCornerShape(16.dp)).background(Tile).padding(horizontal = 18.dp),
                                contentAlignment = Alignment.CenterStart
                            ) { Text(tx(label), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                item { SearchHeading(tx("Jelajahi semua")) }
                items(Genres.chunked(2)) { row ->
                    Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (label, color) ->
                            Box(
                                Modifier.weight(1f).height(76.dp).pressable(0.97f) { q = "lagu $label indonesia" }
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(Color(color), Color(color).copy(alpha = 0.55f))))
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.CenterStart
                            ) { Text(tx(label), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else if (q.isBlank()) {
                // ---- kolom diklik, belum ngetik: bekas lagu yang dipilih (+ tambah, X hapus) ----
                if (store.searchPicks.isEmpty()) {
                    item {
                        Text(
                            tx("Ketik judul lagu atau nama artis, terus pilih. Lagu yang lu pilih bakal nongol di sini."),
                            color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp)
                        )
                    }
                } else {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(tx("Baru dicari"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                tx("Hapus semua"), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.pressable(0.93f) { store.clearSearchPicks() }.padding(4.dp)
                            )
                        }
                    }
                    items(store.searchPicks.toList(), key = { it.id }) { s -> RecentPickRow(s, ctrl, store) }
                }
            } else {
                // ---- hasil pencarian ----
                if (artists.isNotEmpty()) {
                    item { SearchHeading(tx("Artis")) }
                    item { ArtistRow(artists.map { ArtistCard(it.name, it.thumb) }, edge = 0.dp) }
                }
                if (results.isNotEmpty()) item { SearchHeading(tx("Lagu")) }
                itemsIndexed(results) { _, s ->
                    SongRow(s, ctrl, store) { store.addSearchPick(s); ctrl.play(s) }
                }
            }
        }
    }
}
