package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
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

val Bg = Color(0xFF0B0E17)
val Tile = Color(0xFF161B2B)
private val Pad = Modifier.padding(horizontal = 20.dp)

@Composable
fun HomeScreen(loading: Boolean, data: HomeData, store: Store, onMood: (String) -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    var mood by remember { mutableIntStateOf(-1) }
    val top = remember(store.history.size, store.followed.size, data.loaded) { data.topArtists() }
    LaunchedEffect(Unit) { while (true) { store.refreshStreak(); kotlinx.coroutines.delay(30_000) } }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFF3B3114), 0.4f to Bg, 1f to Bg)
        )
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 270.dp)) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 20.dp)) {
                    Brand()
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
            // Streak
            item {
                Spacer(Modifier.height(12.dp))
                Section(loading, 1, { Skeleton(Pad.fillMaxWidth().height(72.dp), RoundedCornerShape(14.dp)) }) {
                    StreakCard(store)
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
            PlayCircle(40.dp, Color(0xFF262B3A), Color.White) { onPlay(list, 0) }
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
    return when { h < 11 -> tx("Pagi, bre"); h < 15 -> tx("Siang, bre"); h < 18 -> tx("Sore, bre"); else -> tx("Malem, bre") }
}

@Composable
fun StreakCard(store: Store, modifier: Modifier = Pad) {
    val streak = store.streak
    val lit = streak >= 3
    val count = store.todayCount.coerceAtMost(3)
    val canRecover = store.lostStreak > 0 && store.recoveriesLeft > 0
    val sub = when {
        store.lostStreak > 0 && store.recoveriesLeft > 0 ->
            txf("Api mati. Streak {n} hari masih bisa diselamatin (sisa {r}/3 minggu ini)", "n" to store.lostStreak, "r" to store.recoveriesLeft)
        store.lostStreak > 0 -> tx("Api mati. Jatah pemulihan minggu ini abis")
        lit -> txf("Api nyala · hari ini {c}/3 lagu", "c" to count)
        streak > 0 -> txf("Api nyala di hari ke-3 · hari ini {c}/3 lagu", "c" to count)
        else -> txf("Muter 3 lagu sehari · hari ini {c}/3", "c" to count)
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Tile)
            .then(if (lit) Modifier.border(BorderStroke(1.dp, Color(0x663D8BFF)), shape) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Flame(lit, Modifier.width(44.dp).height(56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$streak", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(tx(" hari beruntun"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(sub, color = Color(0xFF9AA0B0), fontSize = 13.sp)
        }
        if (canRecover) {
            Spacer(Modifier.width(8.dp))
            Text(
                tx("Pulihin"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable { store.recoverStreak() }
                    .clip(CircleShape).background(Color(0xFF2F6BFF)).padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

/** Api: abu-abu diam kalau belum nyala; biru bergoyang + percikan kalau nyala. Digambar di Canvas. */
@Composable
private fun Flame(lit: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "flame")
    val sway by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sway")
    val flick by t.animateFloat(0f, 1f, infiniteRepeatable(tween(330, easing = LinearEasing), RepeatMode.Reverse), label = "flick")
    val flick2 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(470, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "flick2")
    val glow by t.animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val sp1 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "sp1")
    val sp2 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "sp2")
    val sp3 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "sp3")

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // bentuk api dalam koordinat 0..1: lidah api dengan ujung yang goyang
        fun flame(tipShift: Float, tipLift: Float): Path = Path().apply {
            val tx = 0.5f + tipShift
            val ty = 0.02f + tipLift
            moveTo(0.5f * w, h)
            cubicTo(0.10f * w, h, 0.02f * w, 0.62f * h, 0.28f * w, 0.40f * h)
            cubicTo(0.36f * w, 0.30f * h, (0.40f + tipShift * 0.5f) * w, 0.16f * h, tx * w, ty * h)
            cubicTo((0.60f + tipShift * 0.5f) * w, 0.20f * h, 0.64f * w, 0.32f * h, 0.74f * w, 0.42f * h)
            cubicTo(0.99f * w, 0.66f * h, 0.90f * w, h, 0.5f * w, h)
            close()
        }
        val base = Offset(w / 2f, h)

        if (!lit) {
            // api mati: abu-abu, diam
            drawPath(flame(0f, 0f), Brush.verticalGradient(listOf(Color(0xFF8A8F9C), Color(0xFF4A4F5C))))
            scale(0.62f, 0.62f, base) { drawPath(flame(0f, 0f), Brush.verticalGradient(listOf(Color(0xFFA4A9B5), Color(0xFF666B78)))) }
            return@Canvas
        }

        // cahaya di belakang api
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF3D8BFF).copy(alpha = glow), Color.Transparent), center = Offset(w / 2f, h * 0.62f), radius = w * 0.95f),
            radius = w * 0.95f, center = Offset(w / 2f, h * 0.62f)
        )
        val sh = sway * 0.10f
        // lidah api kecil kiri & kanan (gerak beda ritme)
        scale(0.55f, 0.55f + 0.12f * flick2, Offset(w * 0.12f, h)) {
            drawPath(flame(-sh * 1.6f, 0f), Brush.verticalGradient(listOf(Color(0xFF2B7BFF), Color(0xFF123BB8))))
        }
        scale(0.5f, 0.5f + 0.14f * flick, Offset(w * 0.9f, h)) {
            drawPath(flame(sh * 1.8f, 0f), Brush.verticalGradient(listOf(Color(0xFF2B7BFF), Color(0xFF123BB8))))
        }
        // api utama
        val lift = 0.05f * flick
        scale(1f, 1f - 0.05f * flick2, base) {
            drawPath(flame(sh, lift), Brush.verticalGradient(listOf(Color(0xFF55B6FF), Color(0xFF1F5CFF), Color(0xFF0E2A9E))))
        }
        // lapisan tengah (lebih terang)
        scale(0.66f, 0.66f - 0.06f * flick, base) {
            drawPath(flame(sh * 0.7f, 0f), Brush.verticalGradient(listOf(Color(0xFFB8E6FF), Color(0xFF3FA2FF))))
        }
        // inti putih kebiruan
        scale(0.34f, 0.34f + 0.08f * flick2, base) {
            drawPath(flame(sh * 0.4f, 0f), Brush.verticalGradient(listOf(Color.White, Color(0xFFCFEFFF))))
        }
        // percikan naik
        listOf(Triple(sp1, 0.38f, 2.2f), Triple(sp2, 0.62f, 1.8f), Triple(sp3, 0.5f, 1.5f)).forEach { (p, x, r) ->
            drawCircle(
                Color(0xFF9FD4FF).copy(alpha = (1f - p).coerceIn(0f, 1f) * 0.9f),
                radius = r.dp.toPx(),
                center = Offset(w * x + sway * 4.dp.toPx() * p, h * (0.5f - 0.5f * p))
            )
        }
    }
}
