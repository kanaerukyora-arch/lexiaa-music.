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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player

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
            .clip(CircleShape).background(Color(0xEE2A2D3A))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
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

/** Layar pemutar penuh: cover, seek bar, semua kontrol, dan antrean */
@Composable
fun NowPlaying(ctrl: PlayerController, store: Store, onArtist: (String) -> Unit = {}, onClose: () -> Unit) {
    val song = ctrl.current
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(32.dp).pressable(0.85f) { onClose() })
            Text(
                if (showQueue) tx("Antrean") else if (showLyrics) tx("Lirik") else tx("Lagi muter"), color = Color.White,
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.weight(1f).padding(start = 12.dp)
            )
            Icon(
                Icons.Rounded.QueueMusic, null, tint = if (showQueue) Pink else Color.White,
                modifier = Modifier.size(28.dp).pressable(0.85f) { showQueue = !showQueue; if (showQueue) showLyrics = false }
            )
        }

        if (song == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(tx("Belum ada lagu yang muter nih"), color = Muted)
            }
            return@Column
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (showQueue) {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(ctrl.queue) { i, s ->
                        val active = i == ctrl.queueIndex
                        Row(
                            Modifier.fillMaxWidth().pressable(0.98f) { ctrl.skipTo(i) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Art(s, Modifier.size(46.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(s.title, color = if (active) Pink else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!active) Icon(Icons.Rounded.Close, null, tint = Muted, modifier = Modifier.size(22.dp).pressable(0.8f) { ctrl.removeFromQueue(i) })
                        }
                    }
                }
            } else if (showLyrics) {
                LyricsPanel(ctrl, song, Modifier.fillMaxSize())
            } else {
                Art(song, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(20.dp), 72.dp)
            }
        }

        Spacer(Modifier.height(16.dp))
        val liked = store.isFav(song.id)
        val appCtx = LocalContext.current
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // merek: logo Lexiaa (simbol saja) + tulisan, kecil & halus di atas judul lagu
                Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.height(13.dp).aspectRatio(810f / 646f))
                    Spacer(Modifier.width(7.dp))
                    Text("Lexiaa Music", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                }
                Text(song.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    song.artist, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.pressable(0.96f) { onArtist(song.artist) }
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = Color.White,
                modifier = Modifier.size(30.dp).pressable(0.8f) { store.addTarget = song }
            )
            Spacer(Modifier.width(16.dp))
            DownloadButton(song, store, appCtx, 28.dp)
            Spacer(Modifier.width(16.dp))
            Icon(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                tint = if (liked) Pink else Color.White,
                modifier = Modifier.size(30.dp).pressable(0.8f) { store.toggleFav(song) }
            )
        }

        var drag by remember { mutableStateOf<Float?>(null) }
        val dur = ctrl.durationMs.coerceAtLeast(1L)
        val frac = drag ?: (ctrl.positionMs.toFloat() / dur)
        Slider(
            value = frac.coerceIn(0f, 1f),
            onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { ctrl.seekTo((it * dur).toLong()) }; drag = null },
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x33FFFFFF)
            )
        )
        val shown = if (drag != null) (drag!! * dur).toLong() else ctrl.positionMs
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(shown), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (ctrl.buffering) "loading…" else "-" + fmt(dur - shown), color = Muted, fontSize = 12.sp)
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Shuffle, null, tint = if (ctrl.shuffle) Pink else Color.White, modifier = Modifier.size(28.dp).pressable(0.85f) { ctrl.toggleShuffle() })
            Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(42.dp).pressable(0.85f) { ctrl.previous() })
            PlayCircle(68.dp, Color.White, Color.Black, if (ctrl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { ctrl.toggle() }
            Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(42.dp).pressable(0.85f) { ctrl.next() })
            Icon(
                if (ctrl.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null,
                tint = if (ctrl.repeat != Player.REPEAT_MODE_OFF) Pink else Color.White,
                modifier = Modifier.size(28.dp).pressable(0.85f) { ctrl.cycleRepeat() }
            )
        }

        // Lirik + kecepatan putar
        Row(
            Modifier.fillMaxWidth().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        ) {
            PlayerChip(tx("Lirik"), showLyrics) { showLyrics = !showLyrics; if (showLyrics) showQueue = false }
            PlayerChip(speedLabel(ctrl.speed), ctrl.speed != 1f) { showSpeed = true }
        }
    }
    if (showSpeed) SpeedDialog(ctrl.speed, { ctrl.changeSpeed(it) }, { showSpeed = false })
}

fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"

/** Pil kecil di bawah kontrol pemutar (gaya sama kayak tab Playlist/Favorit/Riwayat) */
@Composable
private fun PlayerChip(text: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (active) Color.White else Muted, fontSize = 14.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        modifier = Modifier.pressable(0.93f, onClick).clip(CircleShape)
            .background(if (active) Color(0xFF3A4260) else Color(0xFF1B2133))
            .padding(horizontal = 20.dp, vertical = 9.dp)
    )
}
