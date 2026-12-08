package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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

    val open = openId?.let { store.playlist(it) }
    if (open != null) {
        PlaylistDetail(open, ctrl, store) { openId = null }
        return
    }

    val list = when (tab) { 1 -> store.favs.toList(); 2 -> store.history.toList(); else -> emptyList() }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        Text("Koleksi", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Playlist", "Favorit", "Riwayat").forEachIndexed { i, name ->
                Text(
                    name, color = if (tab == i) Color.Black else Color.White, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp))
                        .background(if (tab == i) Color.White else Color(0xFF1A1F2E))
                        .pressable(0.93f) { tab = i }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            if (tab == 0) PlayCircle(40.dp, Color(0xFF262B3A), Color.White, Icons.Rounded.Add) { creating = true }
            else if (list.isNotEmpty()) PlayCircle(40.dp, Color.White, Color.Black) { ctrl.playList(list, 0) }
        }

        if (tab == 0) {
            if (store.playlists.isEmpty()) {
                Text("Belum ada playlist. Ketuk + di atas, atau ketuk ikon playlist di lagu mana pun.", color = Muted, modifier = Modifier.padding(top = 24.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 260.dp)) {
                items(store.playlists.toList(), key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().pressable(0.98f) { openId = p.id }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Art(p.songs.firstOrNull() ?: Song("", ""), Modifier.size(58.dp), RoundedCornerShape(10.dp), 26.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(p.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.songs.size} lagu", color = Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            if (list.isEmpty()) {
                Text(
                    if (tab == 1) "Belum ada favorit. Ketuk ♡ di lagu mana pun." else "Belum ada riwayat putar.",
                    color = Muted, modifier = Modifier.padding(top = 24.dp)
                )
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 260.dp)) {
                itemsIndexed(list) { i, s -> SongRow(s, ctrl, store) { ctrl.playList(list, i) } }
            }
        }
    }

    if (creating) NameDialog("Playlist baru", "", "Buat", { store.createPlaylist(it); creating = false }, { creating = false })
}

@Composable
private fun PlaylistDetail(p: Playlist, ctrl: PlayerController, store: Store, onBack: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(28.dp).pressable(0.85f) { onBack() })
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(p.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${p.songs.size} lagu", color = Muted, fontSize = 13.sp)
            }
            Icon(Icons.Rounded.Edit, null, tint = Muted, modifier = Modifier.size(24.dp).pressable(0.85f) { renaming = true })
            Spacer(Modifier.width(16.dp))
            Icon(Icons.Rounded.Delete, null, tint = Muted, modifier = Modifier.size(24.dp).pressable(0.85f) { deleting = true })
        }
        Spacer(Modifier.height(14.dp))
        if (p.songs.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayCircle(52.dp, Color.White, Color.Black) { ctrl.playList(p.songs, 0) }
                Text("Putar semua", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
            }
        } else {
            Text("Playlist masih kosong. Ketuk ikon playlist di lagu mana pun buat menambahkan.", color = Muted)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 260.dp)) {
            itemsIndexed(p.songs) { i, s ->
                val active = ctrl.current?.id == s.id
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).pressable(0.98f) { ctrl.playList(p.songs, i) }, verticalAlignment = Alignment.CenterVertically) {
                        Art(s, Modifier.size(50.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(s.title, color = if (active) Pink else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = if (i > 0) Muted else Color.Transparent,
                        modifier = Modifier.size(26.dp).pressable(0.8f) { if (i > 0) store.moveInPlaylist(p.id, i, i - 1) })
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (i < p.songs.lastIndex) Muted else Color.Transparent,
                        modifier = Modifier.size(26.dp).pressable(0.8f) { if (i < p.songs.lastIndex) store.moveInPlaylist(p.id, i, i + 1) })
                    Icon(Icons.Rounded.Close, null, tint = Muted, modifier = Modifier.size(22.dp).pressable(0.8f) { store.removeFromPlaylist(p.id, i) })
                }
            }
        }
    }

    if (renaming) NameDialog("Ganti nama playlist", p.name, "Simpan", { store.renamePlaylist(p.id, it); renaming = false }, { renaming = false })
    if (deleting) ConfirmDialog("Hapus playlist?", "\"${p.name}\" akan dihapus. Lagu-lagunya tidak ikut terhapus dari tempat lain.", "Hapus",
        { store.deletePlaylist(p.id); deleting = false; onBack() }, { deleting = false })
}
