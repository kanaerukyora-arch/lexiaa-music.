package com.lexiaa.music

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
        placeholder = { Text("Nama playlist", color = Muted) },
        shape = RoundedCornerShape(14.dp),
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
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = Pink)) { Text(text) }
}

/** Dialog nama (buat playlist baru / ganti nama) */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile,
        title = { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = { NameField(name) { name = it } },
        confirmButton = { PinkButton(confirm) { onConfirm(name) } },
        dismissButton = { PinkButton("Batal", onDismiss) }
    )
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Tile,
        title = { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = { Text(message, color = Muted) },
        confirmButton = { PinkButton(confirm, onConfirm) },
        dismissButton = { PinkButton("Batal", onDismiss) }
    )
}

/** Pilih playlist tujuan untuk lagu (store.addTarget). Kalau belum punya playlist, langsung buat baru. */
@Composable
fun AddToPlaylistDialog(store: Store, ctrl: PlayerController) {
    val song = store.addTarget ?: return
    val ctx = LocalContext.current
    var creating by remember(song) { mutableStateOf(store.playlists.isEmpty()) }
    var name by remember(song) { mutableStateOf("") }
    fun close() { store.addTarget = null }

    AlertDialog(
        onDismissRequest = { close() }, containerColor = Tile,
        title = { Text(if (creating) "Playlist baru" else "Tambah ke playlist", color = Color.White, fontWeight = FontWeight.SemiBold) },
        text = {
            if (creating) {
                Column {
                    Text(song.title, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 10.dp))
                    NameField(name) { name = it }
                }
            } else {
                Column {
                    Row(
                        Modifier.fillMaxWidth().pressable(0.98f) { creating = true }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = Pink, modifier = Modifier.size(22.dp))
                        Text("Buat playlist baru", color = Pink, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
                    }
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(store.playlists.toList(), key = { it.id }) { p ->
                            Row(
                                Modifier.fillMaxWidth().pressable(0.98f) {
                                    val ok = store.addToPlaylist(p.id, song)
                                    Toast.makeText(ctx, if (ok) "Ditambahkan ke ${p.name}" else "Sudah ada di ${p.name}", Toast.LENGTH_SHORT).show()
                                    close()
                                }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Art(p.songs.firstOrNull() ?: Song("", ""), Modifier.size(42.dp), RoundedCornerShape(8.dp), 18.dp)
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(p.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${p.songs.size} lagu", color = Muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PinkButton("Putar berikutnya") { ctrl.playNext(song); close() }
                        PinkButton("Ke antrean") { ctrl.addToQueue(song); close() }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) PinkButton("Buat") {
                val p = store.createPlaylist(name, song)
                Toast.makeText(ctx, "Ditambahkan ke ${p.name}", Toast.LENGTH_SHORT).show()
                close()
            }
        },
        dismissButton = {
            PinkButton(if (creating && store.playlists.isNotEmpty()) "Kembali" else "Batal") {
                if (creating && store.playlists.isNotEmpty()) creating = false else close()
            }
        }
    )
}
