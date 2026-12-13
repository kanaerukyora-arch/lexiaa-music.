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
        // judul video YouTube biasanya "Artis - Judul": kalau ada pola itu, dicoba dulu dengan pembagian tersebut
        val parts = title.split(" - ", " – ", " | ").map { it.trim() }.filter { it.isNotBlank() }
        val alt = if (parts.size >= 2) parts[1] to parts[0] else null
        val found = alt?.let { (t, a) -> runCatching { get(t, a, song.durationSec) }.getOrNull() }
            ?: runCatching { get(title, artist, song.durationSec) }.getOrNull()
            ?: alt?.let { (t, a) -> runCatching { search(t, a, song.durationSec) }.getOrNull() }
            ?: runCatching { search(title, artist, song.durationSec) }.getOrNull()
            ?: runCatching { fromVideo(song) }.getOrNull()   // database nggak punya: ambil dari video itu sendiri (caption / deskripsi)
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

    private fun searchRaw(q: String): JSONArray? {
        val u = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q", q).build()
        return JSONArray(call(u) ?: return null)
    }

    // ---- lirik dari video itu sendiri: caption/subtitle YouTube (timing pas), atau deskripsi kalau isinya lirik ----

    private const val BROWSER = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    private fun fetchText(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", BROWSER).build()
        client.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    /** Hasil: (lirik bertimestamp format LRC, teks biasa). Kosong semua = nggak ada. */
    private fun fromVideo(song: Song): Pair<String, String>? {
        val info = Yt.info(song.id)
        // 1) caption: urut non-otomatis dulu, bahasa Indonesia, lalu Inggris, lalu sisanya
        val subs = info.subtitles.sortedWith(compareBy({ it.isAutoGenerated }, {
            when (it.languageTag.substringBefore('-').lowercase()) { "id" -> 0; "en" -> 1; else -> 2 }
        })).filter { it.isUrl }.take(3)
        for (sub in subs) {
            val raw = runCatching { fetchText(sub.content) }.getOrNull() ?: continue
            val lrc = captionsToLrc(raw)
            if (lrc.isNotBlank()) return lrc to ""
        }
        // 2) deskripsi: dipakai kalau isinya kelihatan kayak lirik
        val d = info.description
        val text = when {
            d == null -> ""
            d.type == org.schabi.newpipe.extractor.stream.Description.HTML ->
                androidx.core.text.HtmlCompat.fromHtml(d.content, androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
            else -> d.content ?: ""
        }
        return lyricsFromDescription(text)?.let { "" to it }
    }

    private val promo = Regex(
        """(?i)https?://|www\.|@\w|#\w|subscribe|follow|instagram|tiktok|whatsapp|download|copyright|©|provided to youtube|music by|""" +
            """credit|booking|donasi|donate|channel|support|hak cipta|jangan lupa|like|share|komen"""
    )

    private fun lyricsFromDescription(text: String): String? {
        val all = text.lines().map { it.trim() }
        val body = all.filter { it.isNotBlank() }
        if (body.size < 8) return null
        val clean = all.filter { it.isBlank() || (it.length <= 90 && !promo.containsMatchIn(it)) }
        val cleanBody = clean.count { it.isNotBlank() }
        if (cleanBody < 8 || cleanBody.toDouble() / body.size < 0.6) return null
        return clean.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    private fun unescape(s: String) = s.replace(Regex("""<br\s*/?>"""), " ").replace(Regex("""<[^>]+>"""), "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&apos;", "'").replace("\n", " ").replace("♪", " ")
        .replace(Regex("""\s+"""), " ").trim()

    private fun lrcStamp(ms: Long): String {
        val t = ms.coerceAtLeast(0) / 10
        return "[%02d:%02d.%02d]".format(t / 6000, t / 100 % 60, t % 100)
    }

    /** Ubah caption (VTT / SRT / TTML / XML YouTube) jadi teks LRC. Baris kembar berurutan dibuang. */
    private fun captionsToLrc(raw: String): String {
        val cues = ArrayList<Pair<Long, String>>()
        fun clock(g: String): Long {
            if (g.endsWith("s")) return (g.dropLast(1).toDouble() * 1000).toLong()
            val p = g.replace(',', '.').split(':').map { it.toDouble() }
            return when (p.size) { 3 -> ((p[0] * 3600 + p[1] * 60 + p[2]) * 1000).toLong(); 2 -> ((p[0] * 60 + p[1]) * 1000).toLong(); else -> (p[0] * 1000).toLong() }
        }
        when {
            raw.contains("-->") -> {
                val time = Regex("""((?:\d+:)?\d{1,2}:\d{2}[.,]\d{3})\s*-->""")
                val blocks = raw.replace("\r", "").split(Regex("""\n\s*\n"""))
                for (b in blocks) {
                    val m = time.find(b) ?: continue
                    val start = clock(m.groupValues[1])
                    // caption otomatis "bergulir" (baris lama diulang di cue berikutnya): dipecah per baris, kembaran dibuang di bawah
                    for (ln in b.substring(m.range.last + 1).substringAfter('\n', "").lines()) {
                        val text = unescape(ln)
                        if (text.isNotBlank()) cues += start to text
                    }
                }
            }
            raw.contains("<p ") && raw.contains(" t=\"") -> // format srv3 YouTube: t dalam milidetik
                Regex("""<p t="(\d+)"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL).findAll(raw)
                    .forEach { cues += it.groupValues[1].toLong() to unescape(it.groupValues[2]) }
            raw.contains("begin=") -> // TTML
                Regex("""<p[^>]*begin="([\d:.,]+s?)"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL).findAll(raw)
                    .forEach { cues += clock(it.groupValues[1]) to unescape(it.groupValues[2]) }
            else -> // <text start="1.36" dur="1.6">
                Regex("""<text start="([\d.]+)"[^>]*>(.*?)</text>""", RegexOption.DOT_MATCHES_ALL).findAll(raw)
                    .forEach { cues += clock(it.groupValues[1] + "s") to unescape(it.groupValues[2]) }
        }
        val out = StringBuilder()
        var last = ""
        for ((ms, t) in cues.sortedBy { it.first }) {
            if (t.isBlank() || t == last || Regex("""^\[[^\]]*]$""").matches(t)) continue // buang baris kembar & penanda "[Musik]"
            out.append(lrcStamp(ms)).append(t).append('\n')
            last = t
        }
        return out.toString()
    }

    private fun search(title: String, artist: String, dur: Int): Pair<String, String>? {
        val arr = searchRaw("$title $artist") ?: return null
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
                    KaraokeLine(ctrl, l.ms, gap, l.text, style)
                } else Text(l.text, color = color, style = style)
                if (l.tr.isNotBlank()) Text(
                    l.tr, color = trColor, fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** Satu kalimat menonjol, nyalanya ngalir ikut irama: nada panjang = pelan, ada ketukan = maju. */
@Composable
private fun KaraokeLine(ctrl: PlayerController, startMs: Long, gap: Long, text: String, style: TextStyle) {
    var progress by remember(startMs) { mutableFloatStateOf(0f) }
    var glow by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(startMs, gap) {
        val dur = (gap * 0.94f).coerceAtLeast(300f) // dibentang selama kalimatnya, biar nggak buru-buru
        var last = 0L
        var first = true
        while (true) {
            androidx.compose.runtime.withFrameMillis { now ->
                val dt = if (last == 0L) 0L else now - last
                last = now
                val t = (((ctrl.player?.currentPosition ?: 0L) - startMs) / dur).coerceIn(0f, 1f)
                if (first) { progress = t; first = false }
                if (ctrl.isPlaying) {
                    val next = progress + dt / dur * (0.45f + 3f * Beat.pulse + 0.4f * Beat.level)
                    val room = 0.16f * (1f - t) // nggak boleh kejauhan dari waktu lagunya
                    progress = next.coerceIn((t - room).coerceAtLeast(0f), (t + room).coerceAtMost(1f))
                }
                glow += (Beat.level - glow) * 0.12f
            }
        }
    }
    val soft = 4f // lebar tepi nyala, dalam huruf
    val head = progress * (text.length + soft)
    val shown = androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        text.indices.forEach { i ->
            val a = ((head - i) / soft).coerceIn(0f, 1f)
            addStyle(androidx.compose.ui.text.SpanStyle(color = Color.White.copy(alpha = 0.4f + 0.6f * a)), i, i + 1)
        }
    }
    Text(
        shown, style = style.copy(shadow = Shadow(Color.White.copy(alpha = 0.15f + 0.35f * glow), blurRadius = 8f + 16f * glow)),
        modifier = Modifier.graphicsLayer { val z = 1f + 0.02f * glow; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(0f, 0.5f) }
    )
}
