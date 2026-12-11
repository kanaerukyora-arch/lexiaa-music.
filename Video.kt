package com.lexiaa.music

import android.media.AudioManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Cari video klip resmi, balikin (url video, url audio atau null kalau sudah nyatu). BLOCKING. */
private fun clipUrls(song: Song): Pair<String, String?> {
    val found = Yt.searchVideos("${song.title} ${song.artist} official music video")
    val key = song.title.substringBefore('(').trim()
    val clip = found.firstOrNull { it.title.contains(key, ignoreCase = true) } ?: error("Video klip nggak ketemu")
    val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=${clip.id}")
    val max = if (Perf.low) 360 else 1080
    val video = info.videoOnlyStreams
        .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.format == MediaFormat.MPEG_4 }
        .map { it to (it.resolution.substringBefore('p').toIntOrNull() ?: 0) }
        .filter { it.second <= max }.maxByOrNull { it.second }?.first
    val audio = info.audioStreams
        .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.format == MediaFormat.M4A }
        .maxByOrNull { it.averageBitrate }
    if (video != null && audio != null) return video.content to audio.content
    return (info.videoStreams.firstOrNull { it.isUrl }?.content ?: error("Stream video kosong")) to null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoDialog(song: Song, ctrl: PlayerController, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember { ExoPlayer.Builder(ctx).build() }
    var status by remember { mutableStateOf("Nyari video klip…") }
    val wasPlaying = remember { ctrl.isPlaying }
    DisposableEffect(Unit) {
        if (wasPlaying) ctrl.toggle()
        onDispose { player.release(); if (wasPlaying && !ctrl.isPlaying) ctrl.toggle() }
    }
    LaunchedEffect(song.id) {
        runCatching { withContext(Dispatchers.IO) { clipUrls(song) } }.onSuccess { (v, a) ->
            val data = ResolvingDataSource.Factory(DefaultHttpDataSource.Factory()) { ytPrepareSpec(it, it.uri) }
            fun source(u: String) = ProgressiveMediaSource.Factory(data).createMediaSource(MediaItem.fromUri(Uri.parse(u)))
            player.setMediaSource(if (a == null) source(v) else MergingMediaSource(source(v), source(a)))
            player.prepare(); player.play(); status = ""
        }.onFailure { status = it.message ?: "Gagal muat video" }
    }
    var timed by remember { mutableStateOf(false) }
    LaunchedEffect(SleepTimer.endAt) { if (SleepTimer.endAt > 0) timed = true else if (timed) player.pause() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView({ PlayerView(it).apply { this.player = player; keepScreenOn = true } }, Modifier.fillMaxSize())
            if (status.isNotEmpty()) Text(status, color = Color.White)
            Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp)) { GlassGhost("Audio", onClose) }
        }
    }
}

/** Cover tajam: gambar YT Music diminta 1200px; thumbnail video diganti cover album asli dari iTunes. */
@Composable
fun rememberHdArt(song: Song): String? {
    var url by remember(song.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(song.id, song.artUrl) {
        val u = song.artUrl ?: return@LaunchedEffect
        url = if (u.contains("googleusercontent")) u.replace(Regex("=w\\d+-h\\d+.*$"), "=w1200-h1200-l95-rj")
        else withContext(Dispatchers.IO) {
            runCatching {
                val term = Uri.encode("${song.artist} ${song.title.substringBefore('(')}")
                val req = Request.Builder().url("https://itunes.apple.com/search?entity=song&limit=5&term=$term").build()
                OkHttpClient().newCall(req).execute().use { r ->
                    val list = JSONObject(r.body!!.string()).getJSONArray("results")
                    (0 until list.length()).map { list.getJSONObject(it) }
                        .firstOrNull { it.optString("artistName").contains(song.artist, true) || song.artist.contains(it.optString("artistName"), true) }
                        ?.getString("artworkUrl100")?.replace("100x100bb", "1200x1200bb")
                }
            }.getOrNull()
        }
    }
    return url
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeBar() {
    val am = LocalContext.current.getSystemService(AudioManager::class.java)
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    LaunchedEffect(Unit) { while (true) { delay(700); vol = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() } }
    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.VolumeDown, null, tint = Color.White.copy(alpha = 0.7f))
        Slider(
            value = vol, valueRange = 0f..max,
            onValueChange = { vol = it; am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(it), 0) },
            thumb = {}, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            colors = SliderDefaults.colors(activeTrackColor = Color.White.copy(alpha = 0.8f), inactiveTrackColor = Color(0x40FFFFFF))
        )
        Icon(Icons.Rounded.VolumeUp, null, tint = Color.White.copy(alpha = 0.7f))
    }
}
