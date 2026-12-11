package com.lexiaa.music

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
private fun NameField(value: String, onChange: (String) -> Unit) = GlassField(value, onChange, tx("Nama playlist"))

@Composable
private fun PinkButton(text: String, onClick: () -> Unit) = GlassPrimary(text, onClick)

@Composable
private fun GhostButton(text: String, onClick: () -> Unit) = GlassGhost(text, onClick)

/** Dialog nama (buat playlist baru / ganti nama) */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    GlassDialog(onDismiss) {
        GlassTitle(title)
        Spacer(Modifier.height(16.dp))
        NameField(name) { name = it }
        GlassActions { GlassGhost(tx("Batal"), onDismiss); GlassPrimary(confirm) { onConfirm(name) } }
    }
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    GlassDialog(onDismiss) {
        GlassTitle(title)
        GlassBody(message, Modifier.padding(top = 8.dp))
        GlassActions { GlassGhost(tx("Batal"), onDismiss); GlassPrimary(confirm, onConfirm) }
    }
}

/** Pop-up sementara buat menu Light Novel: fitur baca novel lagi ditutup. */
@Composable
fun NovelClosedDialog(onDismiss: () -> Unit) {
    GlassDialog(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.height(22.dp).aspectRatio(810f / 646f))
            Spacer(Modifier.width(10.dp))
            GlassTitle("Lexiaa Musik")
        }
        GlassBody("Sementara baca novel sedang tidak bisa dibuka. Gw males perbaiki, paling nanti aja.", Modifier.padding(top = 10.dp))
        GlassActions { GlassPrimary("OK", onDismiss) }
    }
}

private const val FAV_KEY = "__fav"

@Composable
private fun PickRow(song: Song?, title: String, sub: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onToggle).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (song == null) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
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

    GlassDialog({ commit(auto = true); close() }, maxWidth = 380.dp) {
        GlassTitle(tx("Tambahin ke…"))
        Text(song.title, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        LazyColumn(Modifier.heightIn(max = 300.dp)) {
            item { PickRow(null, tx("Favorit"), tx("Lagu yang lu sukain"), FAV_KEY in sel) { toggle(FAV_KEY) } }
            items(store.playlists.toList(), key = { it.id }) { p ->
                PickRow(p.songs.firstOrNull() ?: Song("", ""), p.name, txf("{n} lagu", "n" to p.songs.size), p.id in sel) { toggle(p.id) }
            }
            item {
                if (creating) {
                    Column(Modifier.padding(top = 8.dp)) {
                        NameField(name) { name = it }
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassGhost(tx("Batal")) { creating = false }
                            GlassPrimary(tx("Buat")) {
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
                        Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Text(tx("Buat playlist baru"), color = Color.White, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassGhost(tx("Putar abis ini")) { ctrl.playNext(song); close() }
            GlassGhost(tx("Ke antrean")) { ctrl.addToQueue(song); close() }
        }
        GlassActions { GlassPrimary(tx("Selesai")) { commit(auto = false); close() } }
    }
}

private val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Pilih kecepatan putar. Langsung kepake pas dipencet, pitch suara tetap normal. */
@Composable
fun SpeedDialog(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    GlassDialog(onDismiss) {
        GlassTitle(tx("Kecepatan putar"))
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedOptions.chunked(3).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { v ->
                        val sel = v == current
                        Text(
                            speedLabel(v), color = if (sel) Color.White else Color.White.copy(alpha = 0.65f), fontSize = 15.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.weight(1f).pressable(0.95f) { onPick(v) }
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = if (sel) 0.24f else 0.07f))
                                .border(1.dp, Color.White.copy(alpha = if (sel) 0.45f else 0.12f), RoundedCornerShape(14.dp))
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }
        GlassBody(tx("Suara tetap normal, nggak jadi cempreng."), Modifier.padding(top = 12.dp))
        GlassActions {
            if (current != 1f) GlassGhost(tx("Balikin ke 1x")) { onPick(1f) }
            GlassPrimary(tx("Beres"), onDismiss)
        }
    }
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

    GlassDialog({ close() }, maxWidth = 380.dp) {
        GlassTitle(tx("Import dari Spotify"))
        Column(Modifier.padding(top = 12.dp)) {
            when (phase) {
                0 -> {
                    GlassBody(tx("Tempel link playlist atau album Spotify (harus publik)."), Modifier.padding(bottom = 12.dp))
                    GlassField(link, { link = it; msg = "" }, "open.spotify.com/playlist/…")
                    Row(Modifier.padding(top = 10.dp)) {
                        GlassGhost(tx("Tempel dari clipboard")) { clip.getText()?.text?.let { link = it; msg = "" } }
                    }
                    if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFFB454), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    Text(tx("Maksimal sekitar 100 lagu per link."), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                }
                1 -> {
                    Text(
                        if (total == 0) "Ngambil daftar lagu dari Spotify…" else "Nyocokin lagu ke YouTube Music… $done/$total",
                        color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(bottom = 14.dp)
                    )
                    if (total == 0) LinearProgressIndicator(color = Color.White, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(
                        progress = { done.toFloat() / total }, color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth()
                    )
                    Text(tx("Jangan ditutup dulu ya, bentar lagi kelar."), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                }
                else -> Text(msg, color = if (phase == 2) Color.White else Color(0xFFFFB454), fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        GlassActions {
            when (phase) {
                0 -> { GlassGhost(tx("Batal")) { close() }; GlassPrimary(tx("Import")) { start() } }
                1 -> GlassGhost(tx("Batalin")) { close() }
                2 -> GlassPrimary(tx("Beres")) { onDismiss() }
                3 -> GlassPrimary(tx("Coba lagi")) { phase = 0; msg = "" }
            }
        }
    }
}
