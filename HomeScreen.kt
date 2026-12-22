package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border

private val Pad = Modifier.padding(horizontal = 20.dp)

@Composable
fun HomeScreen(loading: Boolean, data: HomeData, store: Store, onMood: (String) -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    var mood by remember { mutableIntStateOf(-1) }
    val top = remember(store.history.size, store.followed.size, data.loaded) { data.topArtists() }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to TopTint, 0.4f to Bg, 1f to Bg)
        )
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 270.dp)) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)) {
                    Brand(Modifier.padding(start = 48.dp))
                    Spacer(Modifier.height(22.dp))
                    Text(greeting(), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (data.failed) item {
                Text(tx("Gagal loading lagu. Cek internet lu dulu ya."), color = Color(0xFF9AA0B0), modifier = Pad.padding(bottom = 12.dp))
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
                                    .background(if (sel) ChipOn else ChipOff)
                                    .padding(horizontal = 18.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
            // Lanjutkan
            item { SectionTitle(tx("Lanjutin"), Modifier.padding(top = 32.dp, bottom = 14.dp)) }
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
                    Text(tx("Pilihan buat lu"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    PlayCircle(40.dp, CircleBtn, Color.White) { if (data.picks.isNotEmpty()) onPlay(data.picks, 0) }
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
            item { SectionTitle(tx("Andalan lu"), Modifier.padding(top = 32.dp, bottom = 14.dp)) }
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
            // ---- rekomendasi ala YT Music ----
            if (top.isNotEmpty()) {
                item { SectionTitle(tx("Artis andalan lu"), Modifier.padding(top = 32.dp, bottom = 14.dp)) }
                item { Entrance(0) { ArtistRow(top) } }
            }
            if (data.rails.isEmpty() && data.railsLoading && data.loaded) item { RailSkeleton() }
            data.rails.forEachIndexed { idx, rail ->
                item { RailHeader(rail) }
                item { Entrance(0) { ArtistRow(rail.items) } }
                if (idx == 0) mixBlock(data.mix, onPlay)
                if (idx == 1) songSquares(tx("Rilis baru"), data.fresh, onPlay)
                if (idx == 2) songSquares(tx("Lagi trending \uD83D\uDD25"), data.trending, onPlay)
            }
            if (data.rails.size < 1) mixBlock(data.mix, onPlay)
            if (data.rails.size < 2) songSquares(tx("Rilis baru"), data.fresh, onPlay)
            if (data.rails.size < 3) songSquares(tx("Lagi trending \uD83D\uDD25"), data.trending, onPlay)
        }
    }
}

/** Header rail: foto artis kecil + "Mirip dengan" + nama (ketuk = buka halaman artis) */
@Composable
private fun RailHeader(rail: ArtistRail) {
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 14.dp)
            .pressable(0.98f) { nav.artist(rail.seed) }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtistAvatar(rail.seed, rail.art, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tx("Mirip dengan"), color = Color(0xFF9AA0B0), fontSize = 12.sp)
            Text(rail.seed, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF9AA0B0), modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun RailSkeleton() {
    Column(Modifier.padding(top = 32.dp)) {
        Row(Pad, verticalAlignment = Alignment.CenterVertically) {
            Skeleton(Modifier.size(42.dp), CircleShape)
            Spacer(Modifier.width(12.dp))
            Skeleton(Modifier.width(150.dp).height(24.dp), RoundedCornerShape(8.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Pad, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) { Skeleton(Modifier.size(112.dp), CircleShape) }
        }
    }
}

private fun LazyListScope.mixBlock(list: List<Song>, onPlay: (List<Song>, Int) -> Unit) {
    if (list.isEmpty()) return
    item {
        Row(
            Pad.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tx("Mix lagu"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            PlayCircle(40.dp, CircleBtn, Color.White) { onPlay(list, 0) }
        }
    }
    item {
        Entrance(0) {
            Column {
                list.forEachIndexed { i, s ->
                    SongRow(s) { onPlay(list, i) }
                    if (i < list.lastIndex) HorizontalDivider(Pad.padding(start = 64.dp), color = Color.White.copy(alpha = 0.07f))
                }
            }
        }
    }
}

private fun LazyListScope.songSquares(title: String, list: List<Song>, onPlay: (List<Song>, Int) -> Unit) {
    if (list.isEmpty()) return
    item { SectionTitle(title, Modifier.padding(top = 32.dp, bottom = 14.dp)) }
    item {
        Entrance(0) {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(list) { i, s ->
                    Column(Modifier.width(140.dp).pressable { onPlay(list, i) }) {
                        Art(s, Modifier.size(140.dp), RoundedCornerShape(12.dp), 40.dp)
                        Text(s.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text(s.artist, color = Color(0xFF9AA0B0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        modifier.height(56.dp).pressable(onClick = onClick).surfaceCard(RoundedCornerShape(8.dp)),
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
    return when { h < 11 -> tx("Pagi, bre"); h < 15 -> tx("Siang, bre"); h < 18 -> tx("Sore, bre"); else -> tx("Malem, bre") }
}

