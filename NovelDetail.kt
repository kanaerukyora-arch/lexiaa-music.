package com.lexiaa.music

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private val DtSoft = Color(0xFFC9CEDB)

@Composable
private fun RowScope.DtStat(label: String, value: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = MgMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun DtDivider() {
    Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.10f)))
}

@Composable
private fun DtChapterRow(c: NovelChapter, read: Boolean, current: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().pressable(0.985f, onClick)
            .clip(shape)
            .background(Color.White.copy(alpha = if (current) 0.13f else 0.05f))
            .then(if (current) Modifier.border(1.dp, Color.White.copy(alpha = 0.28f), shape) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                c.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (c.locked || read) Color.White.copy(alpha = 0.5f) else Color.White
            )
            if (c.date.isNotBlank()) Text(c.date, color = MgMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
        when {
            c.locked -> Icon(Icons.Rounded.Lock, null, tint = MgMuted, modifier = Modifier.size(18.dp))
            current -> Text("Terakhir", color = Color(0xFF9AB7FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            else -> Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun NovelDetailScreen(
    item: NovelItem,
    chapters: List<NovelChapter>,
    loading: Boolean,
    error: String,
    saved: Boolean,
    progress: Int,
    onBack: () -> Unit,
    onToggleSave: () -> Unit,
    onRead: (Int) -> Unit,
    onRetry: () -> Unit
) {
    val listState = rememberLazyListState()
    var descending by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val hasProgress = progress in chapters.indices

    Box(Modifier.fillMaxSize().background(Bg)) {
        // latar: cover diburamkan, ikut bergeser pelan saat scroll (paralaks)
        Box(
            Modifier.fillMaxWidth().height(440.dp).graphicsLayer {
                val off = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 2000f
                translationY = -off * 0.4f
                alpha = (1f - off / 900f).coerceIn(0f, 1f)
            }
        ) {
            if (item.cover != null) AsyncImage(
                model = mgImg(item.cover), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.35f; scaleY = 1.35f }
                    .then(if (Perf.low) Modifier else Modifier.blur(32.dp, BlurredEdgeTreatment.Unbounded))
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x77080B12), 0.6f to Color(0xCC080B12), 1f to Bg)))
        }

        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 48.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
                }
            }
            // ---- cover + judul
            item {
                Reveal(0) {
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(158.dp).aspectRatio(0.68f).border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(24.dp))) {
                            MgCover(item.cover, Modifier.fillMaxSize().padding(1.dp), RoundedCornerShape(23.dp))
                        }
                        Text(
                            item.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            lineHeight = 29.sp, modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp)
                        )
                        if (item.author.isNotBlank()) Text(item.author, color = DtSoft, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        if (item.genres.isNotEmpty()) Row(
                            Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) { item.genres.take(6).forEach { MgTag(it) } }
                    }
                }
            }
            // ---- ringkasan angka
            item {
                Reveal(1) {
                    Row(
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f).padding(vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DtStat("Bab", if (chapters.isEmpty() && loading) "…" else chapters.size.toString())
                        DtDivider()
                        DtStat("Terakhir dibaca", if (hasProgress) "Bab ${progress + 1}" else "Belum")
                        DtDivider()
                        DtStat("Sumber", "Arch")
                    }
                }
            }
            // ---- tombol aksi
            item {
                Reveal(2) {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.weight(1f).height(54.dp)
                                .pressable(0.97f) { if (chapters.isNotEmpty()) onRead(if (hasProgress) progress else 0) }
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White.copy(alpha = if (chapters.isEmpty()) 0.35f else 1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                when {
                                    chapters.isEmpty() && loading -> "Memuat bab…"
                                    hasProgress -> "Lanjut bab ${progress + 1}"
                                    else -> "Mulai baca"
                                },
                                color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            Modifier.height(54.dp).pressable(0.95f) { onToggleSave() }.mgGlass(RoundedCornerShape(20.dp), 0.08f).padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (saved) "Tersimpan" else "Simpan", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            // ---- sinopsis
            if (item.synopsis.isNotBlank()) item {
                Reveal(3) {
                    Column(
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.06f)
                            .animateContentSize().padding(18.dp)
                    ) {
                        Text("SINOPSIS", color = MgMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Text(
                            item.synopsis, color = DtSoft, fontSize = 14.sp, lineHeight = 22.sp,
                            maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                        if (item.synopsis.length > 220) Text(
                            if (expanded) "Tutup" else "Selengkapnya", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 10.dp).pressable(0.95f) { expanded = !expanded }
                        )
                    }
                }
            }
            // ---- daftar bab
            item {
                Reveal(4) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Daftar bab", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        if (chapters.isNotEmpty()) Text("  ${chapters.size}", color = MgMuted, fontSize = 14.sp)
                        Spacer(Modifier.weight(1f))
                        if (chapters.size > 1) MgChip(if (descending) "Terbaru dulu" else "Terlama dulu", false) { descending = !descending }
                    }
                }
            }
            when {
                loading && chapters.isEmpty() -> items(6) {
                    Skeleton(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().height(56.dp), RoundedCornerShape(16.dp))
                }
                chapters.isEmpty() -> item {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error.ifBlank { "Daftar bab belum ditemukan dari struktur halaman ini." }, color = MgMuted, fontSize = 13.sp, lineHeight = 19.sp)
                        MgChip("Coba lagi", true, onRetry)
                    }
                }
                else -> items(chapters.size, key = { i -> if (descending) chapters.lastIndex - i else i }) { i ->
                    val idx = if (descending) chapters.lastIndex - i else i
                    Reveal(0) { DtChapterRow(chapters[idx], read = hasProgress && idx < progress, current = hasProgress && idx == progress) { onRead(idx) } }
                }
            }
        }
    }
}
