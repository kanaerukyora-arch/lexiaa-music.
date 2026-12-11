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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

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
