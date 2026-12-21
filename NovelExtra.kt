package com.lexiaa.music

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt

/** Bar bawah khusus Lexia Novel (beda dengan bar utama aplikasi). */
@Composable
internal fun NovelBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(
        "Beranda" to Icons.Rounded.Home, "Pencarian" to Icons.Rounded.Search,
        "Profil" to Icons.Rounded.Person, "Pengaturan" to Icons.Rounded.Settings
    )
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).mgGlass(RoundedCornerShape(28.dp)).padding(6.dp)) {
        tabs.forEachIndexed { i, (name, icon) ->
            val on = i == selected
            val bg by animateColorAsState(Color.White.copy(alpha = if (on) 0.16f else 0f), label = "bg")
            val tint by animateColorAsState(if (on) Color.White else MgMuted, label = "tint")
            val zoom by animateFloatAsState(if (on) 1.12f else 1f, spring(dampingRatio = 0.5f), label = "zoom")
            Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(bg).clickable { onSelect(i) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, name, tint = tint, modifier = Modifier.size(22.dp).scale(zoom))
                Text(name, color = tint, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NvTitle(title: String, sub: String) = Reveal(0) {
    Column(Modifier.statusBarsPadding().padding(top = 16.dp, bottom = 4.dp)) {
        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = MgMuted, fontSize = 13.sp)
    }
}

@Composable
private fun NvRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(20.dp)).clickable { onClick() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = MgMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = MgMuted)
    }
}

@Composable
internal fun NovelProfileScreen(store: NovelStore, onOpen: (NovelItem) -> Unit, onLibrary: () -> Unit) {
    NvPageBackground {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { NvTitle("Profil Baca", "Jejak bacaan kamu di Lexia Novel") }
            item {
                Reveal(1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(
                            "Tersimpan" to store.saved.size,
                            "Dibuka" to store.history.size,
                            "Dibaca" to store.history.count { store.progress(it) >= 0 }
                        ).forEach { (label, n) ->
                            Column(Modifier.weight(1f).mgGlass(RoundedCornerShape(20.dp)).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$n", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                Text(label, color = MgMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            item { Reveal(2) { NvRow(Icons.Rounded.Bookmarks, "Koleksi saya", "Novel tersimpan & riwayat", onLibrary) } }
            if (store.history.isEmpty()) item { Text("Belum ada bacaan. Mulai dari Beranda, ya.", color = MgMuted, fontSize = 13.sp) }
            else item { Text("Terakhir dibaca", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            items(store.history.take(10), key = { it.id }) { n ->
                Reveal {
                    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(20.dp)).clickable { onOpen(n) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(n.cover, null, Modifier.size(52.dp, 74.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(n.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val p = store.progress(n)
                            Text(if (p >= 0) "Terakhir bab ke-${p + 1}" else "Belum mulai baca", color = MgMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelSettingsScreen(store: NovelStore) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("lexiaa_novel_reader", Context.MODE_PRIVATE) }
    var percent by remember { mutableIntStateOf(prefs.getInt("size", 50)) }
    var confirm by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf("") }
    NvPageBackground {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { NvTitle("Pengaturan", "Atur kenyamanan bacamu") }
            item {
                Reveal(1) {
                    Column(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(22.dp)).padding(18.dp)) {
                        Text("Ukuran teks bacaan · $percent%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Slider(percent.toFloat(), { percent = it.roundToInt() }, valueRange = 0f..100f, onValueChangeFinished = { prefs.edit().putInt("size", percent).apply() })
                        Text("Tema dan font bisa dipilih lewat tombol Aa di halaman baca.", color = MgMuted, fontSize = 12.sp)
                    }
                }
            }
            item {
                Reveal(2) {
                    NvRow(Icons.Rounded.RestartAlt, "Reset tampilan baca", "Tema, font, dan ukuran kembali ke awal") {
                        prefs.edit().clear().apply(); percent = 50; done = "Tampilan baca sudah direset."
                    }
                }
            }
            item {
                Reveal(3) {
                    NvRow(Icons.Rounded.DeleteSweep, if (confirm) "Tekan sekali lagi untuk menghapus" else "Hapus riwayat baca", "Koleksi tersimpan tidak ikut terhapus") {
                        if (confirm) { store.clearHistory(); done = "Riwayat baca dihapus." }
                        confirm = !confirm
                    }
                }
            }
            if (done.isNotBlank()) item { Text(done, color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(4.dp).clip(CircleShape)) }
        }
    }
}
