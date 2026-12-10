package com.lexiaa.music

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalClipboardManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Pink = Color(0xFFFF5C7A)
private val Muted = Color(0xFFB0B5C4)

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) {
    TextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(tx("Nama playlist"), color = Muted) },
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color(0xFF0B0E17), unfocusedContainerColor = Color(0xFF0B0E17),
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PinkButton(text: String, onClick: () -> Unit) {
    // tombol utama: pil biru (sama kayak tombol "Izinkan"/"Pulihkan" di aplikasi)
    Text(
        text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.pressable(0.95f, onClick).clip(CircleShape).background(Color(0xFF2F6BFF))
            .padding(horizontal = 18.dp, vertical = 9.dp)
    )
}

@Composable
private fun GhostButton(text: String, onClick: () -> Unit) {
    Text(
        text, color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.pressable(0.95f, onClick).padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/** Dialog nama (buat playlist baru / ganti nama) */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = { NameField(name) { name = it } },
        confirmButton = { PinkButton(confirm) { onConfirm(name) } },
        dismissButton = { GhostButton(tx("Batal"), onDismiss) }
    )
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = { Text(message, color = Muted) },
        confirmButton = { PinkButton(confirm, onConfirm) },
        dismissButton = { GhostButton(tx("Batal"), onDismiss) }
    )
}

/** Pop-up sementara buat menu Light Novel: fitur baca novel lagi ditutup. */
@Composable
fun NovelClosedDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.height(22.dp).aspectRatio(810f / 646f))
                Spacer(Modifier.width(10.dp))
                Text("Lexiaa Musik", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        },
        text = { Text("Sementara baca novel sedang tidak bisa dibuka. Gw males perbaiki, paling nanti aja.", color = Muted) },
        confirmButton = { PinkButton("OK", onDismiss) }
    )
}

private const val FAV_KEY = "__fav"

@Composable
private fun PickRow(song: Song?, title: String, sub: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onToggle).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (song == null) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1F2538)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Favorite, null, tint = Pink, modifier = Modifier.size(22.dp))
            }
        } else Art(song, Modifier.size(42.dp), RoundedCornerShape(8.dp), 18.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        LexCheck(checked)
    }
}

/**
 * Tambah lagu (store.addTarget) ke Favorit dan/atau playlist, boleh lebih dari satu, tanpa batas.
 * Pencet "Selesai" = terapkan pilihan. Kalau ditutup tanpa "Selesai", lagu otomatis masuk Favorit
 * (plus apa pun yang udah dicentang).
 */
@Composable
fun AddToPlaylistDialog(store: Store, ctrl: PlayerController) {
    val song = store.addTarget ?: return
    val ctx = LocalContext.current
    var creating by remember(song) { mutableStateOf(false) }
    var name by remember(song) { mutableStateOf("") }
    val sel = remember(song) {
        mutableStateListOf<String>().apply {
            if (store.isFav(song.id)) add(FAV_KEY)
            store.playlists.forEach { p -> if (p.songs.any { it.id == song.id }) add(p.id) }
        }
    }
    val had = remember(song) { sel.toList() }
    fun close() { store.addTarget = null }
    fun toggle(key: String) { if (key in sel) sel.remove(key) else sel.add(key) }

    fun commit(auto: Boolean) {
        val added = ArrayList<String>()
        if ((FAV_KEY in sel || auto) && !store.isFav(song.id)) { store.toggleFav(song); added.add(tx("Favorit")) }
        if (!auto && FAV_KEY !in sel && FAV_KEY in had && store.isFav(song.id)) store.toggleFav(song)
        store.playlists.toList().forEach { p ->
            val want = p.id in sel
            val was = p.id in had
            if (want && !was) { if (store.addToPlaylist(p.id, song)) added.add(p.name) }
            else if (!want && was && !auto) {
                val i = p.songs.indexOfFirst { it.id == song.id }
                if (i >= 0) store.removeFromPlaylist(p.id, i)
            }
        }
        if (added.isNotEmpty()) Toast.makeText(ctx, tx("Masuk ke ") + added.joinToString(", "), Toast.LENGTH_SHORT).show()
    }

    AlertDialog(
        onDismissRequest = { commit(auto = true); close() }, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = { Text(tx("Tambahin ke…"), color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(song.title, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    item { PickRow(null, tx("Favorit"), tx("Lagu yang lu sukain"), FAV_KEY in sel) { toggle(FAV_KEY) } }
                    items(store.playlists.toList(), key = { it.id }) { p ->
                        PickRow(p.songs.firstOrNull() ?: Song("", ""), p.name, txf("{n} lagu", "n" to p.songs.size), p.id in sel) { toggle(p.id) }
                    }
                    item {
                        if (creating) {
                            Column(Modifier.padding(top = 8.dp)) {
                                NameField(name) { name = it }
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    GhostButton(tx("Batal")) { creating = false }
                                    PinkButton(tx("Buat")) {
                                        val p = store.createPlaylist(name)
                                        sel.add(p.id)
                                        name = ""; creating = false
                                    }
                                }
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth().pressable(0.98f) { creating = true }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Add, null, tint = Color(0xFF6C9BFF), modifier = Modifier.size(22.dp))
                                Text(tx("Buat playlist baru"), color = Color(0xFF6C9BFF), fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(tx("Putar abis ini")) { ctrl.playNext(song); close() }
                    GhostButton(tx("Ke antrean")) { ctrl.addToQueue(song); close() }
                }
            }
        },
        confirmButton = { PinkButton(tx("Selesai")) { commit(auto = false); close() } }
    )
}

private val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Pilih kecepatan putar. Langsung kepake pas dipencet, pitch suara tetap normal. */
@Composable
fun SpeedDialog(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = { Text(tx("Kecepatan putar"), color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedOptions.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { v ->
                            val sel = v == current
                            Text(
                                speedLabel(v), color = if (sel) Color.White else Muted, fontSize = 15.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.weight(1f).pressable(0.95f) { onPick(v) }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) Color(0xFF3A4260) else Color(0xFF1B2133))
                                    .padding(vertical = 12.dp)
                            )
                        }
                    }
                }
                Text(tx("Suara tetap normal, nggak jadi cempreng."), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = { PinkButton(tx("Beres"), onDismiss) },
        dismissButton = { if (current != 1f) GhostButton(tx("Balikin ke 1x")) { onPick(1f) } }
    )
}

/** Import playlist/album Spotify (publik) lewat link. Lagunya dicocokin satu-satu ke YouTube Music. */
@Composable
fun SpotifyImportDialog(store: Store, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var link by remember { mutableStateOf("") }
    var phase by remember { mutableIntStateOf(0) } // 0 isi link, 1 lagi jalan, 2 beres, 3 gagal
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    fun close() { job?.cancel(); onDismiss() }

    fun start() {
        val p = SpotifyImport.parseLink(link)
        if (p == null) { msg = "Itu kayaknya bukan link playlist Spotify deh. Contoh: open.spotify.com/playlist/..."; return }
        phase = 1; done = 0; total = 0; msg = ""
        job = scope.launch {
            try {
                val r = SpotifyImport.fetchAll(p.first, p.second) { d, t -> done = d; total = t }
                if (r.songs.isEmpty()) {
                    msg = "Nggak ada satu pun lagu yang ketemu di YouTube Music."; phase = 3
                } else {
                    store.createPlaylistWith(r.name, r.songs)
                    msg = "\"${r.name}\" udah jadi playlist: ${r.songs.size} lagu masuk" +
                        if (r.missed > 0) ", ${r.missed} lagu nggak ketemu." else "."
                    phase = 2
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                msg = "Gagal ngimpor: ${e.message}"; phase = 3
            }
        }
    }

    AlertDialog(
        onDismissRequest = { close() }, containerColor = Tile, shape = RoundedCornerShape(24.dp),
        title = { Text(tx("Import dari Spotify"), color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                when (phase) {
                    0 -> {
                        Text(tx("Tempel link playlist atau album Spotify (harus publik)."), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
                        TextField(
                            value = link, onValueChange = { link = it; msg = "" }, singleLine = true,
                            placeholder = { Text("open.spotify.com/playlist/…", color = Muted) },
                            shape = RoundedCornerShape(16.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF0B0E17), unfocusedContainerColor = Color(0xFF0B0E17),
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.padding(top = 6.dp)) {
                            GhostButton(tx("Tempel dari clipboard")) { clip.getText()?.text?.let { link = it; msg = "" } }
                        }
                        if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFFB454), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        Text(tx("Maksimal sekitar 100 lagu per link."), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                    1 -> {
                        Text(
                            if (total == 0) "Ngambil daftar lagu dari Spotify…" else "Nyocokin lagu ke YouTube Music… $done/$total",
                            color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp)
                        )
                        if (total == 0) LinearProgressIndicator(color = Color(0xFF2F6BFF), trackColor = Color(0xFF2A3042), modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(
                            progress = { done.toFloat() / total }, color = Color(0xFF2F6BFF),
                            trackColor = Color(0xFF2A3042), modifier = Modifier.fillMaxWidth()
                        )
                        Text(tx("Jangan ditutup dulu ya, bentar lagi kelar."), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                    }
                    else -> Text(msg, color = if (phase == 2) Color.White else Color(0xFFFFB454), fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        },
        confirmButton = {
            when (phase) {
                0 -> PinkButton(tx("Import")) { start() }
                2 -> PinkButton(tx("Beres")) { onDismiss() }
                3 -> PinkButton(tx("Coba lagi")) { phase = 0; msg = "" }
                else -> {}
            }
        },
        dismissButton = { if (phase == 0 || phase == 1) GhostButton(if (phase == 1) tx("Batalin") else tx("Batal")) { close() } }
    )
}
