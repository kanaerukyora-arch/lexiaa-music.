package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** Baris "bekas" lagu yang pernah dipilih dari hasil pencarian */
@Composable
private fun RecentPickRow(song: Song, ctrl: PlayerController, store: Store) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f) { store.addSearchPick(song); ctrl.play(song) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            Icons.Rounded.Close, null, tint = Muted,
            modifier = Modifier.padding(start = 8.dp).size(22.dp).pressable(0.8f) { store.removeSearchPick(song.id) }
        )
    }
}

@Composable
fun SearchScreen(ctrl: PlayerController, store: Store, pending: String?, onConsumed: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var artists by remember { mutableStateOf<List<ArtistInfo>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var submit by remember { mutableIntStateOf(0) }

    LaunchedEffect(pending) { if (pending != null) { q = pending; onConsumed() } }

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
            if (songs.isEmpty() && arts.isEmpty()) err = "Nggak ada hasil"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err = "Pencarian gagal: ${e.message}"
        } finally { busy = false }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        Text("Cari", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        TextField(
            value = q, onValueChange = { q = it },
            placeholder = { Text("Cari judul, artis, atau potongan lirik", color = Muted) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
            trailingIcon = { if (q.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = Muted, modifier = Modifier.pressable(0.8f) { q = "" }) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit++ }),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF1A1F2E), unfocusedContainerColor = Color(0xFF1A1F2E),
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
        if (busy) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp) }
        err?.let { Text(it, color = Muted, modifier = Modifier.padding(top = 16.dp)) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 260.dp)) {
            if (q.isBlank()) {
                // kolom kosong: tampilkan bekas lagu yang dipilih
                if (store.searchPicks.isEmpty()) {
                    item {
                        Text(
                            "Ketik judul lagu atau nama artis, terus pilih. Lagu yang lu pilih bakal nongol di sini.",
                            color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp)
                        )
                    }
                } else {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Terakhir dipilih", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                "Hapus semua", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.pressable(0.93f) { store.clearSearchPicks() }.padding(4.dp)
                            )
                        }
                    }
                    items(store.searchPicks.toList(), key = { it.id }) { s -> RecentPickRow(s, ctrl, store) }
                }
            } else {
                if (artists.isNotEmpty()) {
                    item { Text("Artis", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 12.dp)) }
                    item { ArtistRow(artists.map { ArtistCard(it.name, it.thumb) }, edge = 0.dp) }
                }
                if (results.isNotEmpty()) {
                    item { Text("Lagu", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                }
                itemsIndexed(results) { _, s ->
                    SongRow(s, ctrl, store) { store.addSearchPick(s); ctrl.play(s) }
                }
            }
        }
    }
}
