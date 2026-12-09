package com.lexiaa.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Muted = Color(0xFFB0B5C4)
private val Pink = Color(0xFFFF5C7A)

/** Posisi di dalam tab Koleksi. Dipegang App supaya tombol back HP bisa mundur satu langkah. */
class LibNav {
    var section by mutableIntStateOf(-1)          // -1 = beranda Koleksi
    var playlistId by mutableStateOf<String?>(null) // playlist yang lagi dibuka
    val canBack: Boolean get() = section >= 0
    fun back() { if (playlistId != null) playlistId = null else section = -1 }
    fun reset() { section = -1; playlistId = null }
}

private const val S_FAV = 0
private const val S_DOWN = 1
private const val S_PLAYLIST = 2
private const val S_SONGS = 3
private const val S_ALBUM = 4
private const val S_ARTIST = 5

private class Entry(val id: Int, val title: String, val icon: ImageVector, val tint: Color)

private val Entries = listOf(
    Entry(S_FAV, "Disukai", Icons.Rounded.Favorite, Color(0xFFFF5C7A)),
    Entry(S_DOWN, "Diunduh", Icons.Rounded.CloudDownload, Color(0xFF3DD68C)),
    Entry(S_PLAYLIST, "Playlist", Icons.Rounded.QueueMusic, Color(0xFF6C9BFF)),
    Entry(S_SONGS, "Lagu", Icons.Rounded.MusicNote, Color(0xFFFFB454)),
    Entry(S_ALBUM, "Album", Icons.Rounded.Album, Color(0xFFB57CFF)),
    Entry(S_ARTIST, "Artis", Icons.Rounded.Person, Color(0xFF4FD1D9))
)

@Composable
fun LibraryScreen(ctrl: PlayerController, store: Store, nav: LibNav) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg))) {
        AnimatedContent(
            targetState = nav.section,
            transitionSpec = {
                if (Perf.low) fadeIn(tween(90)) togetherWith fadeOut(tween(60))
                else {
                    val d = if (Perf.high) 320 else 260
                    if (targetState >= 0)
                        (slideInHorizontally(tween(d)) { it / 5 } + fadeIn(tween(d))) togetherWith (fadeOut(tween(140)))
                    else
                        fadeIn(tween(d)) togetherWith (slideOutHorizontally(tween(d)) { it / 5 } + fadeOut(tween(160)))
                }
            },
            label = "koleksi"
        ) { s ->
            when (s) {
                S_FAV -> SongSection("Disukai", store.favs.toList(), "Belum ada lagu yang disukai. Pencet ♡ di lagu mana aja.", ctrl, store, nav)
                S_DOWN -> DownloadSection(ctrl, store, nav)
                S_PLAYLIST -> PlaylistSection(ctrl, store, nav)
                S_SONGS -> SongSection("Lagu", store.allSavedSongs(), "Belum ada lagu tersimpan. Suka, unduh, atau masukin ke playlist dulu.", ctrl, store, nav)
                S_ALBUM -> AlbumSection(store, nav)
                S_ARTIST -> ArtistSection(store, nav)
                else -> CollectionHome(store, nav)
            }
        }
    }
}

// ------------------------------------------------------------------ beranda Koleksi

@Composable
private fun CollectionHome(store: Store, nav: LibNav) {
    fun count(id: Int): String = when (id) {
        S_FAV -> txf("{n} lagu", "n" to store.favs.size)
        S_DOWN -> txf("{n} lagu", "n" to store.downloads.size)
        S_PLAYLIST -> txf("{n} playlist", "n" to store.playlists.size)
        S_SONGS -> txf("{n} lagu", "n" to store.allSavedSongs().size)
        S_ALBUM -> txf("{n} album", "n" to store.savedAlbums.size)
        else -> txf("{n} artis", "n" to store.followed.size)
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp)
    ) {
        Entrance(0) {
            Column {
                Text(tx("Koleksi"), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(tx("Semua musik lu, rapi di satu tempat"), color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        Entries.chunked(2).forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { c, e ->
                    Box(Modifier.weight(1f)) {
                        Entrance(1 + r * 2 + c) {
                            Column(
                                Modifier.fillMaxWidth().height(116.dp).pressable(0.96f) { nav.section = e.id }
                                    .clip(RoundedCornerShape(18.dp)).background(Tile).padding(16.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).background(e.tint.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(e.icon, null, tint = e.tint, modifier = Modifier.size(21.dp)) }
                                Column {
                                    Text(tx(e.title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text(count(e.id), color = Muted, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(260.dp)) // biar bisa di-scroll di atas mini player & bar bawah
    }
}

// ------------------------------------------------------------------ pembungkus halaman bagian

@Composable
private fun SectionFrame(
    title: String, subtitle: String?, nav: LibNav, onBack: () -> Unit = { nav.back() },
    actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp)
            }
            actions()
        }
        content()
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(text, color = Muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 28.dp))
}

@Composable
private fun PlayBar(list: List<Song>, ctrl: PlayerController) {
    if (list.isEmpty()) return
    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        PlayCircle(52.dp, Color.White, Color.Black) { ctrl.playList(list, 0) }
        Text(tx("Putar semua"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        PlayCircle(40.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Shuffle) { ctrl.playList(list.shuffled(), 0) }
    }
}

// ------------------------------------------------------------------ Disukai & Lagu

@Composable
private fun SongSection(titleKey: String, list: List<Song>, emptyKey: String, ctrl: PlayerController, store: Store, nav: LibNav) {
    SectionFrame(tx(titleKey), txf("{n} lagu", "n" to list.size), nav) {
        if (list.isEmpty()) EmptyText(tx(emptyKey))
        PlayBar(list, ctrl)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
        }
    }
}

// ------------------------------------------------------------------ Diunduh

@Composable
private fun DownloadSection(ctrl: PlayerController, store: Store, nav: LibNav) {
    var removing by remember { mutableStateOf<Song?>(null) }
    val list = store.downloads.toList()
    SectionFrame(tx("Diunduh"), txf("{n} lagu", "n" to list.size), nav) {
        if (list.isEmpty()) EmptyText(tx("Belum ada lagu yang diunduh. Buka pemutar, lalu pencet ikon unduh buat dengerin tanpa internet."))
        PlayBar(list, ctrl)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
                    Icon(
                        Icons.Rounded.DeleteOutline, null, tint = Muted,
                        modifier = Modifier.padding(start = 6.dp).size(24.dp).pressable(0.8f) { removing = s }
                    )
                }
            }
        }
    }
    removing?.let { song ->
        ConfirmDialog(tx("Hapus unduhan?"), tx("\"{t}\" dihapus dari unduhan. Lagunya masih bisa diputar lewat internet.").replace("{t}", song.title), tx("Hapus"),
            { store.removeDownload(song.id); removing = null }, { removing = null })
    }
}

// ------------------------------------------------------------------ Playlist

@Composable
private fun PlaylistSection(ctrl: PlayerController, store: Store, nav: LibNav) {
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val open = nav.playlistId?.let { store.playlist(it) }
    if (open != null) {
        PlaylistDetail(open, ctrl, store, nav)
        return
    }
    SectionFrame(tx("Playlist"), txf("{n} playlist", "n" to store.playlists.size), nav, actions = {
        PlayCircle(40.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Add) { creating = true }
    }) {
        if (store.playlists.isEmpty()) EmptyText(tx("Belum ada playlist nih. Pencet + di atas, atau pencet ikon playlist di lagu mana aja."))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "spotify-import") {
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { importing = true }
                        .clip(RoundedCornerShape(14.dp)).background(Tile).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1F2538)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.CloudDownload, null, tint = Color(0xFF1ED760), modifier = Modifier.size(26.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(tx("Import dari Spotify"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(tx("Pindahin playlist lu ke sini lewat link"), color = Muted, fontSize = 13.sp)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                }
            }
            items(store.playlists.toList(), key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { nav.playlistId = p.id }
                        .clip(RoundedCornerShape(14.dp)).background(Tile).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Art(p.songs.firstOrNull() ?: Song("", ""), Modifier.size(56.dp), RoundedCornerShape(10.dp), 26.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(p.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(txf("{n} lagu", "n" to p.songs.size), color = Muted, fontSize = 13.sp)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
    if (creating) NameDialog(tx("Playlist baru"), "", tx("Buat"), { store.createPlaylist(it); creating = false }, { creating = false })
    if (importing) SpotifyImportDialog(store) { importing = false }
}

@Composable
private fun PlaylistDetail(p: Playlist, ctrl: PlayerController, store: Store, nav: LibNav) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    SectionFrame(p.name, txf("{n} lagu", "n" to p.songs.size), nav, actions = {
        RoundIcon(Icons.Rounded.Edit) { renaming = true }
        Spacer(Modifier.width(8.dp))
        RoundIcon(Icons.Rounded.Delete) { deleting = true }
    }) {
        if (p.songs.isNotEmpty()) PlayBar(p.songs, ctrl)
        else EmptyText(tx("Playlist-nya masih kosong. Pencet ikon playlist di lagu mana aja buat nambahin."))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 260.dp)) {
            itemsIndexed(p.songs) { i, s ->
                val active = ctrl.current?.id == s.id
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).pressable(0.98f) { ctrl.playList(p.songs, i) }, verticalAlignment = Alignment.CenterVertically) {
                        Art(s, Modifier.size(50.dp), RoundedCornerShape(6.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(s.title, color = if (active) Pink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = if (i > 0) Color(0xFF7A8196) else Color.Transparent,
                        modifier = Modifier.size(24.dp).pressable(0.8f) { if (i > 0) store.moveInPlaylist(p.id, i, i - 1) })
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (i < p.songs.lastIndex) Color(0xFF7A8196) else Color.Transparent,
                        modifier = Modifier.size(24.dp).pressable(0.8f) { if (i < p.songs.lastIndex) store.moveInPlaylist(p.id, i, i + 1) })
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFF7A8196), modifier = Modifier.padding(start = 4.dp).size(20.dp).pressable(0.8f) { store.removeFromPlaylist(p.id, i) })
                }
            }
        }
    }
    if (renaming) NameDialog(tx("Ganti nama playlist"), p.name, tx("Simpan"), { store.renamePlaylist(p.id, it); renaming = false }, { renaming = false })
    if (deleting) ConfirmDialog(tx("Hapus playlist?"), tx("\"{t}\" bakal dihapus. Lagunya nggak ikut kehapus dari tempat lain kok.").replace("{t}", p.name), tx("Hapus"),
        { store.deletePlaylist(p.id); deleting = false; nav.playlistId = null }, { deleting = false })
}

// ------------------------------------------------------------------ Album

@Composable
private fun AlbumSection(store: Store, nav: LibNav) {
    val albums = store.savedAlbums.toList()
    val go = LocalNav.current
    SectionFrame(tx("Album"), txf("{n} album", "n" to albums.size), nav) {
        if (albums.isEmpty()) EmptyText(tx("Belum ada album tersimpan. Buka album, lalu pencet tombol simpan."))
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 16.dp, bottom = 260.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(albums, key = { it.url }) { a ->
                Column(Modifier.pressable(0.96f) { go.album(a) }) {
                    Box {
                        Art(Song(a.title, a.artist, artUrl = a.thumb), Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(14.dp), 44.dp)
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).pressable(0.85f) { store.toggleAlbum(a) }
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                    Text(a.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    if (a.artist.isNotBlank()) Text(a.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Artis

@Composable
private fun ArtistSection(store: Store, nav: LibNav) {
    val names = store.followed.toList()
    val go = LocalNav.current
    SectionFrame(tx("Artis"), txf("{n} artis", "n" to names.size), nav) {
        if (names.isEmpty()) EmptyText(tx("Belum ada artis yang diikuti. Buka halaman artis, lalu pencet Ikuti."))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 260.dp)) {
            itemsIndexed(names, key = { _, n -> n }) { _, n ->
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { go.artist(n) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtistAvatar(n, null, 56.dp)
                    Text(n, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** Tombol ikon bulat kecil (kembali / ubah / hapus), gaya sama dengan tombol putar di beranda */
@Composable
fun RoundIcon(icon: ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).pressable(0.88f, onClick).clip(CircleShape).background(Color(0xFF262B3A)),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}
