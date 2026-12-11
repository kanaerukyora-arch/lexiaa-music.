package com.lexiaa.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Pink = Color(0xFFFF5C7A)
private val Muted = Color(0xFFB0B5C4)

@Composable
fun MiniPlayer(ctrl: PlayerController, store: Store, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val song = ctrl.current ?: return
    val liked = store.isFav(song.id)
    val heart = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) {
            heart.animateTo(1.45f, tween(120))
            heart.animateTo(1f, spring(Spring.DampingRatioMediumBouncy))
        }
    }

    Row(
        modifier.fillMaxWidth().height(60.dp)
            .barPanel(CircleShape, Color(0xEE2A2D3A))
            .then(if (AppTheme.glass) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape))
            .pressable(0.985f) { onOpen() }
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(42.dp), CircleShape)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
            tint = if (liked) Pink else Color.White,
            modifier = Modifier.size(26.dp)
                .graphicsLayer { scaleX = heart.value; scaleY = heart.value }
                .pressable(0.8f) { store.toggleFav(song) }
        )
        Spacer(Modifier.width(10.dp))
        Crossfade(ctrl.isPlaying, label = "playpause") { p ->
            PlayCircle(44.dp, Color.White, Color.Black, if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { ctrl.toggle() }
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(34.dp).pressable(0.8f) { ctrl.next() })
    }
}

/** Warna dominan cover (digelapkan) buat latar pemutar. Fallback ke warna bawaan lagu. */
@Composable
private fun rememberCoverTint(song: Song): Color {
    val ctx = LocalContext.current
    var target by remember(song.id) { mutableStateOf(song.c2) }
    LaunchedEffect(song.id, song.artUrl) {
        val url = song.artUrl ?: return@LaunchedEffect
        val c = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(ctx).data(url).size(48).allowHardware(false).build()
                val bmp = (ctx.imageLoader.execute(req) as? SuccessResult)?.drawable?.toBitmap() ?: return@runCatching null
                var r = 0L; var g = 0L; var b = 0L; var n = 0
                for (x in 0 until bmp.width step 2) for (y in 0 until bmp.height step 2) {
                    val p = bmp.getPixel(x, y)
                    r += android.graphics.Color.red(p); g += android.graphics.Color.green(p); b += android.graphics.Color.blue(p); n++
                }
                if (n == 0) return@runCatching null
                val hsv = FloatArray(3)
                android.graphics.Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (b / n).toInt(), hsv)
                hsv[1] = (hsv[1] * 1.15f).coerceIn(0f, 0.85f)
                hsv[2] = hsv[2].coerceIn(0.14f, 0.30f) // gelap biar teks putih tetap kebaca
                Color(android.graphics.Color.HSVToColor(hsv))
            }.getOrNull()
        }
        if (c != null) target = c
    }
    val tint by animateColorAsState(target, tween(600), label = "coverTint")
    return tint
}

private fun bigArt(song: Song): String? {
    val u = song.artUrl ?: return null
    return if (!Perf.low) u.replace("=w544-h544", "=w900-h900") else u
}

/** Layar pemutar penuh: cover memenuhi layar, latar ngikut warna cover; lirik & antrean tampil di atas cover yang diburamkan */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NowPlaying(ctrl: PlayerController, store: Store, onArtist: (String) -> Unit = {}, onClose: () -> Unit) {
    val song = ctrl.current
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    val panel = showQueue || showLyrics
    val view = LocalView.current
    var expanded by remember { mutableStateOf(false) }
    var showVideo by remember { mutableStateOf(false) }
    DisposableEffect(store.keepScreenOn) {
        view.keepScreenOn = store.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    if (song == null) {
        Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding(), contentAlignment = Alignment.Center) {
            Text(tx("Belum ada lagu yang muter nih"), color = Muted)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp).size(32.dp).pressable(0.85f) { onClose() })
        }
        return
    }

    val tint = rememberCoverTint(song)
    val art = bigArt(song)
    val hd = rememberHdArt(song)
    val full = showLyrics && store.bigLyrics
    val hideBars = full && expanded
    val panelA by animateFloatAsState(if (panel) 1f else 0f, tween(350), label = "panelA")

    Box(Modifier.fillMaxSize().background(tint)) {
        // lapisan 1: cover di bagian atas, memudar ke warna cover
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - panelA }) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.68f).clipToBounds().background(Brush.linearGradient(listOf(song.c1, song.c2)))) {
                if (art != null) AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(
                    if (store.coverMotion && !panel) coverVideo(ctrl.isPlaying) else Modifier
                ))
                if (hd != null) AsyncImage(hd, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(
                    if (store.coverMotion && !panel) coverVideo(ctrl.isPlaying) else Modifier
                ))
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color(0x66000000), 0.22f to Color.Transparent, 0.55f to Color.Transparent, 1f to tint)
                    )
                )
            }
        }
        // lapisan 2: mode lirik / antrean: cover diburamkan memenuhi layar
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = panelA }) {
            if (art != null) AsyncImage(
                art, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (Perf.low) Modifier else Modifier.blur(36.dp))
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.78f), tint.copy(alpha = 0.92f)))))
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (!full) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 14.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(tx("Sedang diputar"), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    Text(
                        if (showQueue) tx("Antrean") else if (showLyrics) tx("Lirik") else song.artist,
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier.size(40.dp).pressable(0.88f) { onClose() }.clip(CircleShape).background(Color(0x33000000)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
            }

            // area tengah: lirik / antrean (kosong = cover kelihatan)
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp)) {
                if (showQueue) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
                        itemsIndexed(ctrl.queue) { i, s ->
                            val active = i == ctrl.queueIndex
                            Row(
                                Modifier.fillMaxWidth().pressable(0.98f) { ctrl.skipTo(i) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Art(s, Modifier.size(46.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(s.title, color = if (active) Pink else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(s.artist, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (!active) Icon(Icons.Rounded.Close, null, tint = Muted, modifier = Modifier.size(22.dp).pressable(0.8f) { ctrl.removeFromQueue(i) })
                            }
                        }
                    }
                } else if (showLyrics) {
                    LyricsPanel(ctrl, song, Modifier.fillMaxSize())
                }
            }

            // judul + tombol love & more
            val liked = store.isFav(song.id)
            val appCtx = LocalContext.current
            if (!full && !panel) Row(
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).clip(CircleShape).background(Color(0x44000000)).padding(4.dp)
            ) {
                Text("Audio", color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 22.dp, vertical = 6.dp))
                Text("Video", color = Color.White, fontSize = 13.sp, modifier = Modifier.pressable(0.95f) { showVideo = true }.padding(horizontal = 22.dp, vertical = 6.dp))
            }
            if (full) Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(song, Modifier.size(46.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(song.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1)
                }
                BarIcon(if (expanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull, false) { expanded = !expanded }
                BarIcon(Icons.Rounded.MoreHoriz, false) { showMore = true }
            } else Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artist, color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.pressable(0.96f) { onArtist(song.artist) }
                    )
                }
                Spacer(Modifier.width(12.dp))
                GlassCircle(52.dp, onClick = { store.toggleFav(song) }) {
                    Icon(
                        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                        tint = if (liked) Pink else Color.White, modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                GlassCircle(52.dp, onClick = { showMore = true }) {
                    Icon(Icons.Rounded.MoreVert, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }

            Spacer(Modifier.height(14.dp))
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = ctrl.durationMs.coerceAtLeast(1L)
            val frac = drag ?: (ctrl.positionMs.toFloat() / dur)
            Slider(
                value = frac.coerceIn(0f, 1f),
                onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { ctrl.seekTo((it * dur).toLong()) }; drag = null },
                thumb = { Box(Modifier.size(12.dp).background(Color.White, CircleShape)) },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x40FFFFFF)
                ),
                modifier = Modifier.padding(horizontal = 14.dp)
            )
            val shown = if (drag != null) (drag!! * dur).toLong() else ctrl.positionMs
            Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp)) {
                Text(fmt(shown), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(if (ctrl.buffering) "loading…" else "-" + fmt(dur - shown), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
            }

            if (!hideBars) Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Shuffle, null, tint = if (ctrl.shuffle) Pink else Color.White, modifier = Modifier.size(26.dp).pressable(0.85f) { ctrl.toggleShuffle() })
                Icon(Icons.Rounded.FastRewind, null, tint = Color.White, modifier = Modifier.size(48.dp).pressable(0.85f) { ctrl.previous() })
                Crossfade(ctrl.isPlaying, label = "npPlay") { p ->
                    Icon(
                        if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White,
                        modifier = Modifier.size(72.dp).pressable(0.88f) { ctrl.toggle() }
                    )
                }
                Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(48.dp).pressable(0.85f) { ctrl.next() })
                Icon(
                    if (ctrl.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null,
                    tint = if (ctrl.repeat != Player.REPEAT_MODE_OFF) Pink else Color.White,
                    modifier = Modifier.size(26.dp).pressable(0.85f) { ctrl.cycleRepeat() }
                )
            }

            if (full) VolumeBar()
            // bar ikon bawah: lirik, antrean, unduh, kecepatan
            if (!hideBars) Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(top = 4.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
            ) {
                BarIcon(Icons.Rounded.Lyrics, showLyrics) { showLyrics = !showLyrics; if (showLyrics) showQueue = false }
                BarIcon(Icons.Rounded.QueueMusic, showQueue) { showQueue = !showQueue; if (showQueue) showLyrics = false }
                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { DownloadButton(song, store, appCtx, 26.dp) }
                BarIcon(Icons.Rounded.Speed, ctrl.speed != 1f) { showSpeed = true }
            }
        }

        if (showMore) PlayerMenu(
            ctrl, store, song, { onArtist(song.artist) },
            { showQueue = true; showLyrics = false }, { showLyrics = true; showQueue = false }
        ) { showMore = false }
    }

    if (showVideo) VideoDialog(song, ctrl) { showVideo = false }
    if (showSpeed) SpeedDialog(ctrl.speed, { ctrl.changeSpeed(it) }, { showSpeed = false })
}

/** Cover jadi "video": zoom dan geser pelan selama lagu jalan */
@Composable
private fun coverVideo(playing: Boolean): Modifier {
    val t = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        while (playing) {
            t.animateTo(t.value + 1f, tween(12000, easing = androidx.compose.animation.core.LinearEasing))
        }
    }
    return Modifier.graphicsLayer {
        val a = t.value * 6.2832f / 2f
        val z = 1.14f + 0.08f * kotlin.math.sin(a)
        scaleX = z; scaleY = z
        translationX = size.width * 0.04f * kotlin.math.sin(a * 0.7f)
        translationY = size.height * 0.03f * kotlin.math.cos(a * 0.9f)
    }
}

@Composable
private fun GlassCircle(size: Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size).pressable(0.9f, onClick).clip(CircleShape)
            .background(Color(0x33000000)).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun BarIcon(icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).pressable(0.85f, onClick).clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.2f) else Color.Transparent),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
}

fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"
