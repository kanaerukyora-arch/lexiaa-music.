package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Muted = Color(0xFFB0B5C4)
private val Pink = Color(0xFFFF5C7A)

@Composable
fun LibraryScreen(ctrl: PlayerController, store: Store) {
    var tab by remember { mutableIntStateOf(0) }
    var openId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Song?>(null) }

    val open = openId?.let { store.playlist(it) }
    if (open != null) {
        PlaylistDetail(open, ctrl, store) { openId = null }
        return
    }

    val list = when (tab) { 1 -> store.favs.toList(); 2 -> store.history.toList(); 3 -> store.downloads.toList(); else -> emptyList() }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg))) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
        Text("Koleksi", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Playlist", "Favorit", "Riwayat", "Unduhan").forEachIndexed { i, name ->
                    Text(
                        name, color = Color.White, fontSize = 14.sp,
                        fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.pressable(0.93f) { tab = i }
                            .clip(CircleShape)
                            .background(if (tab == i) Color(0xFF3A4260) else Color(0xFF1B2133))
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (tab == 0) PlayCircle(40.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Add) { creating = true }
            else if (list.isNotEmpty()) PlayCircle(40.dp, Color(0xFF262B3A), Color.White) { ctrl.playList(list, 0) }
        }

        if (tab == 0) {
            if (store.playlists.isEmpty()) {
                Text("Belum ada playlist nih. Pencet + di atas, atau pencet ikon playlist di lagu mana aja.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 24.dp))
            }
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
                            Text("Import dari Spotify", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text("Pindahin playlist lu ke sini lewat link", color = Muted, fontSize = 13.sp)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                    }
                }
                items(store.playlists.toList(), key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().pressable(0.98f) { openId = p.id }
                            .clip(RoundedCornerShape(14.dp)).background(Tile).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Art(p.songs.firstOrNull() ?: Song("", ""), Modifier.size(56.dp), RoundedCornerShape(10.dp), 26.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(p.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.songs.size} lagu", color = Muted, fontSize = 13.sp)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                    }
                }
            }
        } else {
            if (list.isEmpty()) {
                Text(
                    when (tab) {
                        1 -> "Belum ada favorit. Pencet ♡ di lagu mana aja."
                        3 -> "Belum ada lagu yang diunduh. Buka pemutar, lalu pencet ikon unduh buat dengerin tanpa internet."
                        else -> "Belum ada riwayat muter."
                    },
                    color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 24.dp)
                )
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 260.dp)) {
                itemsIndexed(list) { i, s ->
                    if (tab == 3) {
                        // daftar unduhan: baris lagu + tombol hapus unduhan
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
                            Icon(
                                Icons.Rounded.DeleteOutline, null, tint = Muted,
                                modifier = Modifier.padding(start = 6.dp).size(24.dp).pressable(0.8f) { removing = s }
                            )
                        }
                    } else SongRow(s, ctrl, store) { ctrl.playList(list, i) }
                }
            }
        }
    }
    }

    if (creating) NameDialog("Playlist baru", "", "Buat", { store.createPlaylist(it); creating = false }, { creating = false })
    if (importing) SpotifyImportDialog(store) { importing = false }
    removing?.let { song ->
        ConfirmDialog("Hapus unduhan?", "\"${song.title}\" dihapus dari unduhan. Lagunya masih bisa diputar lewat internet.", "Hapus",
            { store.removeDownload(song.id); removing = null }, { removing = null })
    }
}

@Composable
private fun PlaylistDetail(p: Playlist, ctrl: PlayerController, store: Store, onBack: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF3B3114), 0.3f to Bg, 1f to Bg))) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(p.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${p.songs.size} lagu", color = Muted, fontSize = 13.sp)
            }
            RoundIcon(Icons.Rounded.Edit) { renaming = true }
            Spacer(Modifier.width(8.dp))
            RoundIcon(Icons.Rounded.Delete) { deleting = true }
        }
        Spacer(Modifier.height(18.dp))
        if (p.songs.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayCircle(52.dp, Color.White, Color.Black) { ctrl.playList(p.songs, 0) }
                Text("Putar semua", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
            }
        } else {
            Text("Playlist-nya masih kosong. Pencet ikon playlist di lagu mana aja buat nambahin.", color = Muted, fontSize = 14.sp)
        }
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
    }

    if (renaming) NameDialog("Ganti nama playlist", p.name, "Simpan", { store.renamePlaylist(p.id, it); renaming = false }, { renaming = false })
    if (deleting) ConfirmDialog("Hapus playlist?", "\"${p.name}\" bakal dihapus. Lagunya nggak ikut kehapus dari tempat lain kok.", "Hapus",
        { store.deletePlaylist(p.id); deleting = false; onBack() }, { deleting = false })
}

/** Tombol ikon bulat kecil (kembali / ubah / hapus), gaya sama dengan tombol putar di beranda */
@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).pressable(0.88f, onClick).clip(CircleShape).background(Color(0xFF262B3A)),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}
