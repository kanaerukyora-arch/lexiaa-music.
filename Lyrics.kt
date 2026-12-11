package com.lexiaa.music

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class LyricLine(val ms: Long, val text: String, val tr: String = "")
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

    // ---- terjemahan ke Bahasa Indonesia (lagu bukan Indonesia) ----
    private const val TR_CHUNK = 3000

    /** Hasil terjemah + bahasa asli yang terdeteksi. null = gagal (jaringan dll). */
    private fun gtx(text: String): Pair<String, String>? {
        val body = FormBody.Builder()
            .add("client", "gtx").add("sl", "auto").add("tl", "id").add("dt", "t").add("q", text).build()
        val req = Request.Builder().url("https://translate.googleapis.com/translate_a/single")
            .header("User-Agent", AGENT).post(body).build()
        val raw = client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null } ?: return null
        val root = JSONArray(raw)
        val segs = root.getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until segs.length()) {
            val seg = segs.optJSONArray(i) ?: continue
            if (!seg.isNull(0)) sb.append(seg.getString(0))
        }
        return sb.toString() to root.optString(2, "")
    }

    /**
     * Tambah terjemahan Indonesia ke tiap baris. Lagu yang sudah berbahasa Indonesia dibiarkan apa adanya.
     * BLOCKING: panggil dari thread IO. Hasil disimpan di cache supaya lagu yang sama nggak diterjemahin ulang.
     */
    fun translate(ctx: Context, song: Song, res: LyricsResult): LyricsResult {
        if (res.lines.isEmpty() || res.lines.any { it.tr.isNotBlank() }) return res
        val dir = File(ctx.cacheDir, "lyrics_tr").apply { mkdirs() }
        val file = File(dir, "${song.id}.txt")
        if (file.exists()) {
            runCatching {
                val t = file.readLines()
                if (t.firstOrNull() == "ID") return res
                if (t.firstOrNull() == "TR" && t.size - 1 == res.lines.size)
                    return res.copy(lines = res.lines.mapIndexed { i, l -> l.copy(tr = t[i + 1]) })
            }
        }
        val idx = res.lines.indices.filter { res.lines[it].text.isNotBlank() }
        if (idx.isEmpty()) return res

        // kirim per potongan (baris digabung "\n"), balasannya dipecah lagi per baris
        val out = ArrayList<String>()
        var lang = ""
        var chunk = ArrayList<Int>()
        var size = 0
        fun flush(): Boolean {
            if (chunk.isEmpty()) return true
            val (t, l) = gtx(chunk.joinToString("\n") { res.lines[it].text }) ?: return false
            if (lang.isEmpty()) lang = l
            val parts = t.trimEnd('\n').split("\n")
            if (parts.size == chunk.size) out.addAll(parts.map { it.trim() })
            else chunk.forEach { i -> out.add(gtx(res.lines[i].text)?.first?.trim() ?: "") } // balasan nggak sejajar: terjemah satu-satu
            chunk = ArrayList(); size = 0
            return true
        }
        for (i in idx) {
            if (lang == "id") break
            val len = res.lines[i].text.length + 1
            if (size + len > TR_CHUNK && !flush()) return res
            chunk.add(i); size += len
            if (lang.isEmpty() && out.isEmpty() && chunk.size >= 8 && !flush()) return res // cek bahasa dari 8 baris pertama
        }
        if (lang != "id" && !flush()) return res

        if (lang == "id") { runCatching { file.writeText("ID") }; return res }
        val tr = Array(res.lines.size) { "" }
        idx.forEachIndexed { k, i -> tr[i] = out.getOrNull(k)?.takeIf { !it.equals(res.lines[i].text, ignoreCase = true) } ?: "" }
        runCatching { file.writeText("TR\n" + tr.joinToString("\n")) }
        return res.copy(lines = res.lines.mapIndexed { i, l -> l.copy(tr = tr[i]) })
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
        val base = withContext(Dispatchers.IO) { runCatching { Lyrics.fetch(ctx, song) }.getOrDefault(LyricsResult(emptyList(), false)) }
        state = base
        // lagu bukan Indonesia: terjemahan nyusul di bawah tiap baris
        if (base.lines.isNotEmpty() && Store.get(ctx).translateLyrics) {
            state = withContext(Dispatchers.IO) { runCatching { Lyrics.translate(ctx, song, base) }.getOrDefault(base) }
        }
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
    val store = Store.get(LocalContext.current.applicationContext)
    val family = lyricFamily(store.lyricFont)
    var pos by remember { mutableLongStateOf(ctrl.positionMs) }
    LaunchedEffect(Unit) { while (true) { pos = ctrl.player?.currentPosition ?: ctrl.positionMs; kotlinx.coroutines.delay(if (Perf.low) 150L else 60L) } }
    // baris kosong cuma jadi tanda nada kalau instrumennya memang panjang (6 detik ke atas)
    val lines = remember(res) {
        if (!res.synced) res.lines else buildList {
            fun silent(t: String) = t.none { it.isLetterOrDigit() }
            if ((res.lines.firstOrNull()?.ms ?: 0L) >= 6000) add(LyricLine(0, ""))
            res.lines.forEachIndexed { i, l ->
                val next = res.lines.drop(i + 1).firstOrNull { !silent(it.text) }?.ms
                if (!silent(l.text)) add(l)
                else if (next != null && next - l.ms >= 6000 && (isEmpty() || last().text.isNotEmpty())) add(l.copy(text = "", tr = ""))
            }
        }
    }
    val cur = if (res.synced) lines.indexOfLast { it.ms <= pos + 300 } else -1
    LaunchedEffect(cur) { if (cur >= 0) listState.animateScrollToItem((cur - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(vertical = 32.dp)) {
        itemsIndexed(lines) { i, l ->
            val active = !res.synced || i == cur
            val color by animateColorAsState(if (active) Color.White else Color(0x66FFFFFF), tween(320), label = "lyric")
            val trColor by animateColorAsState(if (active) Color(0xFFB0B5C4) else Color(0x44B0B5C4), tween(320), label = "lyricTr")
            val grow by animateFloatAsState(if (res.synced && i == cur) 1.07f else 1f, tween(380), label = "grow")
            val far = if (res.synced && cur >= 0 && !Perf.low) minOf(kotlin.math.abs(i - cur), 4) else 0
            val soft = if (far == 0) Modifier else Modifier.blur((far * 0.8f).dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
            val base = Modifier.fillMaxWidth().padding(vertical = 7.dp)
            Column(
                soft.then(if (res.synced) base.pressable(0.98f) { ctrl.seekTo(l.ms) } else base)
                    .padding(end = 22.dp)
                    .graphicsLayer { scaleX = grow; scaleY = grow; transformOrigin = TransformOrigin(0f, 0.5f) }
            ) {
                val size = if (store.bigLyrics) 26.sp else 22.sp
                val theme = androidx.compose.material3.LocalTextStyle.current
                val style = theme.copy(fontSize = size, lineHeight = if (store.bigLyrics) 34.sp else 29.sp, fontWeight = FontWeight.Bold, fontFamily = family ?: theme.fontFamily)
                val gap = (lines.getOrNull(i + 1)?.ms ?: (l.ms + 5000)) - l.ms
                if (l.text.isEmpty() && res.synced) {
                    val beat = if (i == cur) 1f + 0.18f * kotlin.math.sin(pos / 220f) else 1f
                    Text("♪", color = color, style = style, modifier = Modifier.graphicsLayer { scaleX = beat; scaleY = beat })
                } else if (store.lyricKaraoke && res.synced && i == cur) {
                    // LRCLIB cuma kasih waktu per baris: waktu tiap kata dikira-kira dari panjangnya
                    val dur = minOf(gap * 0.95f, l.text.length * 120f + 500f).coerceAtLeast(1f)
                    KaraokeLine(l.text, (pos + 120 - l.ms) / dur, style)
                } else Text(l.text, color = color, style = style)
                if (l.tr.isNotBlank()) Text(
                    l.tr, color = trColor, fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** Nyala nyapu huruf demi huruf; kata yang lagi dinyanyiin naik dan membesar dikit, lalu turun lagi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeLine(text: String, progress: Float, style: TextStyle) {
    val words = remember(text) { text.split(' ').filter { it.isNotEmpty() } }
    val total = words.sumOf { it.length + 1 }
    val head = progress.coerceIn(0f, 1f) * total
    var start = 0
    FlowRow {
        words.forEach { w ->
            val p = ((head - start) / (w.length + 1)).coerceIn(0f, 1f)
            start += w.length + 1
            val singing = p > 0f && p < 1f
            val lift by animateFloatAsState(if (singing) 1f else 0f, tween(180), label = "lift")
            val dim = Color(0x66FFFFFF)
            val paint = when {
                p <= 0f -> style.copy(color = dim)
                p >= 1f -> style.copy(color = Color.White)
                else -> {
                    val e = p * 1.2f
                    style.copy(brush = Brush.horizontalGradient(
                        0f to Color.White, (e - 0.2f).coerceIn(0f, 1f) to Color.White, e.coerceIn(0f, 1f) to dim, 1f to dim
                    ))
                }
            }
            Text(
                "$w ", style = if (singing) paint.copy(shadow = Shadow(Color.White.copy(alpha = 0.45f), blurRadius = 18f)) else paint,
                modifier = Modifier.graphicsLayer { scaleX = 1f + 0.07f * lift; scaleY = 1f + 0.07f * lift; translationY = -3.dp.toPx() * lift }
            )
        }
    }
}
