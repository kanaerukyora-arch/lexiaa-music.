package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0B0E17)
val Tile = Color(0xFF161B2B)
private val Pad = Modifier.padding(horizontal = 20.dp)

@Composable
fun HomeScreen(loading: Boolean, data: HomeData, onMood: (String) -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    var mood by remember { mutableIntStateOf(-1) }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFF3B3114), 0.4f to Bg, 1f to Bg)
        )
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 270.dp)) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 20.dp)) {
                    Brand()
                    Spacer(Modifier.height(18.dp))
                    Text(greeting(), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (data.failed) item {
                Text("Gagal memuat lagu. Periksa koneksi internet lu.", color = Color(0xFF9AA0B0), modifier = Pad.padding(bottom = 12.dp))
            }
            // Grid 2 kolom
            item {
                Section(loading, 0, { SkeletonGrid() }) {
                    Column(Pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        data.quick.chunked(2).forEachIndexed { r, row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEachIndexed { c, s -> QuickTile(s, Modifier.weight(1f)) { onPlay(data.quick, r * 2 + c) } }
                            }
                        }
                    }
                }
            }
            // Streak
            item {
                Spacer(Modifier.height(12.dp))
                Section(loading, 1, { Skeleton(Pad.fillMaxWidth().height(72.dp), RoundedCornerShape(14.dp)) }) {
                    Row(
                        Pad.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tile).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🔥", fontSize = 38.sp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text("5", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(" hari berturut-turut", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Menyala", color = Color(0xFF9AA0B0), fontSize = 13.sp)
                        }
                    }
                }
            }
            // Chips mood
            item {
                Spacer(Modifier.height(12.dp))
                Section(loading, 2, {
                    Row(Pad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(70, 90, 60, 80, 110).forEach { Skeleton(Modifier.width(it.dp).height(38.dp), CircleShape) }
                    }
                }) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(HomeData.moods.size) { i ->
                            val sel = mood == i
                            Text(
                                HomeData.moods[i],
                                color = Color.White, fontSize = 14.sp,
                                modifier = Modifier
                                    .pressable { mood = i; onMood(HomeData.moodQueries[i]) }
                                    .clip(CircleShape)
                                    .background(if (sel) Color(0xFF3A4260) else Color(0xFF1B2133))
                                    .padding(horizontal = 18.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
            // Lanjutkan
            item { SectionTitle("Lanjutkan", Modifier.padding(top = 32.dp, bottom = 14.dp)) }
            item {
                Section(loading, 3, {
                    Row(Pad, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(2) { Skeleton(Modifier.width(158.dp).height(188.dp), RoundedCornerShape(16.dp)) }
                    }
                }) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(data.resume) { i, s -> ResumeCard(s) { onPlay(data.resume, i) } }
                    }
                }
            }
            // Pilihan untuk kamu
            item {
                Row(
                    Pad.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pilihan untuk kamu", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    PlayCircle(40.dp, Color(0xFF262B3A), Color.White) { if (data.picks.isNotEmpty()) onPlay(data.picks, 0) }
                }
            }
            item {
                Section(loading, 4, {
                    Column(Pad, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        repeat(3) { Skeleton(Modifier.fillMaxWidth().height(52.dp)) }
                    }
                }) {
                    Column {
                        data.picks.forEachIndexed { i, s ->
                            SongRow(s) { onPlay(data.picks, i) }
                            if (i < data.picks.lastIndex) HorizontalDivider(Pad.padding(start = 64.dp), color = Color.White.copy(alpha = 0.07f))
                        }
                    }
                }
            }
            // Andalan kamu
            item { SectionTitle("Andalan kamu", Modifier.padding(top = 32.dp, bottom = 14.dp)) }
            item {
                Section(loading, 5, {
                    Row(Pad, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(2) { Skeleton(Modifier.size(140.dp), RoundedCornerShape(12.dp)) }
                    }
                }) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(data.favs) { i, s ->
                            Column(Modifier.width(140.dp).pressable { onPlay(data.favs, i) }) {
                                Art(s, Modifier.size(140.dp), RoundedCornerShape(12.dp), 40.dp)
                                Text(s.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                Text(s.artist, color = Color(0xFF9AA0B0), fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Pad.then(modifier))
}

@Composable
private fun SkeletonGrid() {
    Column(Pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { Skeleton(Modifier.weight(1f).height(56.dp), RoundedCornerShape(8.dp)) }
            }
        }
    }
}

@Composable
private fun QuickTile(song: Song, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(56.dp).pressable(onClick = onClick).clip(RoundedCornerShape(8.dp)).background(Tile),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(56.dp), RoundedCornerShape(0.dp))
        Text(
            song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun ResumeCard(song: Song, onClick: () -> Unit) {
    Box(
        Modifier.width(158.dp).height(188.dp).pressable(0.95f, onClick).clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(song.c1, song.c2)))
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.25f), modifier = Modifier.size(64.dp).align(Alignment.Center))
        if (song.artUrl != null) {
            AsyncImage(model = song.artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(80.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
        )
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 56.dp)) {
            PlayCircle(30.dp, Color.Black.copy(alpha = 0.45f), Color.White) { onClick() }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SongRow(song: Song, onClick: () -> Unit) {
    Row(
        Pad.fillMaxWidth().pressable(0.97f, onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(52.dp), RoundedCornerShape(6.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Color(0xFF9AA0B0), fontSize = 14.sp, maxLines = 1)
        }
        Icon(Icons.Rounded.MoreVert, null, tint = Color(0xFF9AA0B0))
    }
}

private fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when { h < 11 -> "Selamat pagi"; h < 15 -> "Selamat siang"; h < 18 -> "Selamat sore"; else -> "Selamat malam" }
}
