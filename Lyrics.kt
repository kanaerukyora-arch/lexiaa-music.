package com.lexiaa.music

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class LyricLine(val ms: Long, val text: String)
/** synced = true: tiap baris punya waktu (jalan otomatis). false: teks biasa. lines kosong = nggak ketemu. */
data class LyricsResult(val lines: List<LyricLine>, val synced: Boolean)

/** Ngambil lirik dari LRCLIB (gratis, tanpa API key). Hasil disimpan di cache HP biar lagu yang sama nggak ngunduh ulang. */
object Lyrics {
    private val NONE = LyricsResult(emptyList(), false)
    private val mem = ConcurrentHashMap<String, LyricsResult>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private const val AGENT = "LexiaaMusic (https://github.com/kanaerukyora-arch/lexiaa-music)"

    private val junk = Regex("""(?i)[(\[].*?[)\]]|\b(official|lyrics?|lirik|video|audio|mv|music video|hd|4k|remaster(ed)?)\b""")
    private fun clean(s: String) = s.replace(junk, " ").replace(Regex("""\s+"""), " ").trim(' ', '-', '|', '–')

    /** BLOCKING: panggil dari thread IO */
    fun fetch(ctx: Context, song: Song): LyricsResult {
        mem[song.id]?.let { return it }
        val dir = File(ctx.cacheDir, "lyrics").apply { mkdirs() }
        val file = File(dir, "${song.id}.txt")
        if (file.exists()) {
            runCatching {
                val t = file.readText()
                val r = if (t.startsWith("S\n")) parseLrc(t.substring(2)) else plain(t.substring(2))
                if (r.lines.isNotEmpty()) { mem[song.id] = r; return r }
            }
        }
        val title = clean(song.title).ifBlank { song.title }
        val artist = clean(song.artist).ifBlank { song.artist }
        val found = runCatching { get(title, artist, song.durationSec) }.getOrNull()
            ?: runCatching { search(title, artist, song.durationSec) }.getOrNull()
            ?: return NONE
        val (synced, plainText) = found
        val res = when {
            synced.isNotBlank() -> parseLrc(synced)
            plainText.isNotBlank() -> plain(plainText)
            else -> NONE
        }
        if (res.lines.isNotEmpty()) {
            mem[song.id] = res
            runCatching { file.writeText(if (res.synced) "S\n$synced" else "P\n$plainText") }
        }
        return res
    }

    private fun call(url: okhttp3.HttpUrl): String? {
        val req = Request.Builder().url(url).header("User-Agent", AGENT).build()
        client.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)

    private fun get(title: String, artist: String, dur: Int): Pair<String, String>? {
        val b = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title).addQueryParameter("artist_name", artist)
        if (dur > 0) b.addQueryParameter("duration", dur.toString())
        val o = JSONObject(call(b.build()) ?: return null)
        return o.str("syncedLyrics") to o.str("plainLyrics")
    }

    private fun search(title: String, artist: String, dur: Int): Pair<String, String>? {
        val u = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q", "$title $artist").build()
        val arr = JSONArray(call(u) ?: return null)
        var best: JSONObject? = null
        var bestScore = Double.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val hasSynced = o.str("syncedLyrics").isNotBlank()
            if (!hasSynced && o.str("plainLyrics").isBlank()) continue
            val d = if (dur > 0 && !o.isNull("duration")) Math.abs(o.optDouble("duration") - dur) else 0.0
            if (dur > 0 && d > 8.0) continue // durasi jauh beda = kemungkinan lagu lain / versi lain
            val score = d + (if (hasSynced) 0.0 else 3.0)
            if (score < bestScore) { bestScore = score; best = o }
        }
        val o = best ?: return null
        return o.str("syncedLyrics") to o.str("plainLyrics")
    }

    private val stamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")

    private fun parseLrc(raw: String): LyricsResult {
        val out = ArrayList<LyricLine>()
        raw.lineSequence().forEach { line ->
            val stamps = stamp.findAll(line).toList()
            if (stamps.isEmpty()) return@forEach
            val text = line.substring(stamps.last().range.last + 1).trim()
            stamps.forEach { m ->
                val ms = ((m.groupValues[1].toLong() * 60 + 0.0 + m.groupValues[2].toDouble()) * 1000).toLong()
                out.add(LyricLine(ms, text))
            }
        }
        out.sortBy { it.ms }
        return if (out.isEmpty()) NONE else LyricsResult(out, true)
    }

    private fun plain(raw: String): LyricsResult {
        val lines = raw.lines().map { LyricLine(-1L, it.trim()) }
        return if (lines.all { it.text.isBlank() }) NONE else LyricsResult(lines, false)
    }
}

/** Panel lirik di layar pemutar: lirik jalan otomatis ngikutin lagu, ketuk baris buat loncat ke bagian itu */
@Composable
fun LyricsPanel(ctrl: PlayerController, song: Song, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    var state by remember(song.id) { mutableStateOf<LyricsResult?>(null) }
    LaunchedEffect(song.id) {
        state = null
        state = withContext(Dispatchers.IO) { runCatching { Lyrics.fetch(ctx, song) }.getOrDefault(LyricsResult(emptyList(), false)) }
    }
    val res = state
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            res == null -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            res.lines.isEmpty() -> Text(
                "Lirik lagu ini belum ketemu, bre.\nCoba lagu lain ya.", color = Color(0xFFB0B5C4),
                fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 22.sp
            )
            else -> key(song.id) { LyricsList(ctrl, res) }
        }
    }
}

@Composable
private fun LyricsList(ctrl: PlayerController, res: LyricsResult) {
    val listState = rememberLazyListState()
    val pos = ctrl.positionMs
    val cur = if (res.synced) res.lines.indexOfLast { it.ms <= pos + 300 } else -1
    LaunchedEffect(cur) { if (cur >= 0) listState.animateScrollToItem((cur - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(vertical = 32.dp)) {
        itemsIndexed(res.lines) { i, l ->
            val active = !res.synced || i == cur
            val color by animateColorAsState(if (active) Color.White else Color(0x66FFFFFF), tween(220), label = "lyric")
            val base = Modifier.fillMaxWidth().padding(vertical = 7.dp)
            Text(
                if (l.text.isBlank()) "♪" else l.text, color = color, fontSize = 22.sp, lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                modifier = if (res.synced) base.pressable(0.98f) { ctrl.seekTo(l.ms) } else base
            )
        }
    }
}
