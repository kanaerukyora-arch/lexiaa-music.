package com.lexiaa.music

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioPlaybackCaptureConfiguration
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

// =====================================================================================
//  DETEKSI LAGU
//  Alur: rekam mic ~10 dtk -> kirim ke AudD (pengenal lagu) -> dapat judul + artis
//        -> cari di Lexiaa Music (YT Music) -> kalau nggak ada, cari di Lexiaa Tube -> tampilkan -> putar
//  Token AudD diambil dari BuildConfig.AUDD_TOKEN (diisi dari GitHub Secret "AUDD_TOKEN" saat build).
// =====================================================================================

data class Heard(val title: String, val artist: String)

class Rec(val wav: ByteArray, val silent: Boolean)

object SongDetect {
    private const val RATE = 16000
    private const val REC_SEC = 10

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Rekam suara dari mic (mono 16 kHz) lalu bungkus jadi WAV. Panggil setelah izin RECORD_AUDIO diberikan. */
    @SuppressLint("MissingPermission")
    suspend fun record(): Rec = capture(400) {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        AudioRecord(
            MediaRecorder.AudioSource.MIC, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE)
        )
    }

    /** Rekam audio yang diputar app lain di HP ini (TikTok dll) lewat MediaProjection. Android 10+. */
    @RequiresApi(29)
    @SuppressLint("MissingPermission")
    suspend fun recordPlayback(proj: MediaProjection): Rec = capture(100) {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(proj)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid()) // suara dari Lexiaa sendiri jangan ikut
            .build()
        AudioRecord.Builder()
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(RATE * 2)
            .setAudioPlaybackCaptureConfig(cfg)
            .build()
    }

    private suspend fun capture(silentPeak: Int, make: () -> AudioRecord): Rec = withContext(Dispatchers.IO) {
        val rec = make()
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IOException("Perekam suara nggak bisa dipakai, coba lagi")
        }
        val total = RATE * 2 * REC_SEC
        val pcm = ByteArray(total)
        try {
            rec.startRecording()
            var off = 0
            while (off < total) {
                ensureActive()
                val n = rec.read(pcm, off, minOf(4096, total - off))
                if (n < 0) throw IOException("Gagal merekam suara")
                off += n
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        Rec(wav(pcm), isSilent(pcm, silentPeak))
    }

    /** Rekaman nyaris hening: nggak usah kirim ke server (hemat jatah request) */
    private fun isSilent(pcm: ByteArray, threshold: Int): Boolean {
        var peak = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val s = v.toShort().toInt()
            if (abs(s) > peak) peak = abs(s)
            i += 2
        }
        return peak < threshold
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val byteRate = RATE * 2
        val h = ByteArray(44)
        fun put32(o: Int, v: Int) { for (k in 0..3) h[o + k] = (v shr (8 * k)).toByte() }
        fun put16(o: Int, v: Int) { h[o] = v.toByte(); h[o + 1] = (v shr 8).toByte() }
        "RIFF".toByteArray().copyInto(h, 0)
        put32(4, 36 + pcm.size)
        "WAVEfmt ".toByteArray().copyInto(h, 8)
        put32(16, 16); put16(20, 1); put16(22, 1)
        put32(24, RATE); put32(28, byteRate); put16(32, 2); put16(34, 16)
        "data".toByteArray().copyInto(h, 36)
        put32(40, pcm.size)
        return h + pcm
    }

    /** Kirim rekaman ke AudD. Hasil null = lagu nggak dikenali. BLOCKING: panggil dari Dispatchers.IO */
    fun recognize(wav: ByteArray): Heard? {
        val token = BuildConfig.AUDD_TOKEN
        if (token.isBlank()) throw IOException("Token AudD belum dipasang di build aplikasi")
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("api_token", token)
            .addFormDataPart("file", "rec.wav", wav.toRequestBody("audio/wav".toMediaType()))
            .build()
        val req = Request.Builder().url("https://api.audd.io/").post(body).build()
        http.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            val j = try { JSONObject(txt) } catch (e: Exception) { throw IOException("Jawaban server nggak terbaca") }
            if (j.optString("status") != "success") {
                val msg = j.optJSONObject("error")?.optString("error_message").orEmpty()
                throw IOException(msg.ifBlank { "Server pengenal lagu menolak permintaan" })
            }
            val res = j.optJSONObject("result") ?: return null
            val title = res.optString("title")
            if (title.isBlank()) return null
            return Heard(title, res.optString("artist"))
        }
    }

    // ---------- pencocokan hasil ----------

    private fun norm(s: String): String = s.lowercase()
        .replace(Regex("[\\(\\[].*?[\\)\\]]"), " ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun titleHit(found: String, heard: String): Boolean {
        val x = norm(found); val y = norm(heard)
        return x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))
    }

    private fun artistHit(found: String, heard: String): Boolean {
        val x = norm(found); val y = norm(heard)
        if (y.isEmpty()) return true
        return x.contains(y) || y.contains(x) || y.split(" ").any { it.length > 2 && x.contains(it) }
    }

    /** Cari di Lexiaa Music (YT Music). BLOCKING */
    fun findInMusic(h: Heard): Song? =
        Yt.search("${h.title} ${h.artist}".trim())
            .firstOrNull { titleHit(it.title, h.title) && artistHit(it.artist, h.artist) }

    private val verWord = Regex(
        "remix|\\bdj\\b|slowed|sped up|reverb|bootleg|\\bmix\\b|\\bedit\\b|breakbeat|jedag|funkot|koplo|cover",
        RegexOption.IGNORE_CASE
    )

    /** Versi lain (remix / DJ / slowed dll) dari judul asli. Dicari otomatis walau yang kedengeran versi aslinya. BLOCKING */
    fun findVersions(h: Heard, skipId: String?): List<Song> {
        val out = LinkedHashMap<String, Song>()
        fun add(s: Song) {
            if (s.id != skipId && titleHit(s.title, h.title) && verWord.containsMatchIn(s.title)) out.putIfAbsent(s.id, s)
        }
        runCatching { Yt.search("${h.title} ${h.artist} remix".trim()) }.getOrNull()?.forEach { add(it) }
        runCatching { YtTube.search("${h.title} ${h.artist} dj remix".trim()).first }.getOrNull()?.forEach { add(it.toSong()) }
        runCatching { YtTube.search("${h.title} dj".trim()).first }.getOrNull()?.forEach { add(it.toSong()) }
        return out.values.take(4)
    }

    /** Cari di Lexiaa Tube (video YouTube). BLOCKING */
    fun findInTube(h: Heard): YtVid? =
        YtTube.search("${h.artist} ${h.title}".trim()).first
            .firstOrNull { titleHit(it.title, h.title) }
}

// =====================================================================================
//  UI
// =====================================================================================

private sealed interface Det {
    data object Listening : Det
    data object Searching : Det
    data object NeedPerm : Det
    data object NotHeard : Det
    data class FoundMusic(val heard: Heard, val song: Song) : Det
    data class FoundTube(val heard: Heard, val vid: YtVid) : Det
    data class Unmatched(val heard: Heard) : Det
    data class Fail(val msg: String) : Det
}

private val DetMuted = Color(0xFFB0B5C4)

@Composable
fun DetectSongDialog(ctrl: PlayerController, yt: YtNav, onSearch: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var st by remember { mutableStateOf<Det>(Det.Listening) }
    var round by remember { mutableIntStateOf(0) }
    var bubbleOn by remember { mutableStateOf(DetectBg.enabled(ctx)) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) st = Det.NeedPerm
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.RECORD_AUDIO) }

    // versi remix/DJ dicari otomatis dari judul asli begitu lagunya dikenali (null = lagi dicari)
    var versions by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(st) {
        val cur = st
        val heard: Heard? = when (cur) {
            is Det.FoundMusic -> cur.heard
            is Det.FoundTube -> cur.heard
            is Det.Unmatched -> cur.heard
            else -> null
        }
        val skip: String? = when (cur) {
            is Det.FoundMusic -> cur.song.id
            is Det.FoundTube -> cur.vid.id
            else -> null
        }
        versions = null
        if (heard != null) {
            versions = withContext(Dispatchers.IO) {
                runCatching { SongDetect.findVersions(heard, skip) }.getOrDefault(emptyList())
            }
        }
    }
    val pick: (Song) -> Unit = { v ->
        if (v.video) { ctrl.playVideo(v); yt.open = true; yt.watching = true } else ctrl.play(v)
        onDismiss()
    }

    LaunchedEffect(granted, round) {
        if (!granted) return@LaunchedEffect
        st = Det.Listening
        ctrl.player?.pause() // biar mic nggak ikut nangkap suara dari app ini sendiri
        try {
            val rec = SongDetect.record()
            if (rec.silent) { st = Det.NotHeard; return@LaunchedEffect }
            st = Det.Searching
            val result = withContext<Det>(Dispatchers.IO) {
                val heard = SongDetect.recognize(rec.wav) ?: return@withContext Det.NotHeard
                val song = runCatching { SongDetect.findInMusic(heard) }.getOrNull()
                if (song != null) return@withContext Det.FoundMusic(heard, song)
                val vid = runCatching { SongDetect.findInTube(heard) }.getOrNull()
                if (vid != null) Det.FoundTube(heard, vid) else Det.Unmatched(heard)
            }
            st = result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            st = Det.Fail(e.message?.takeIf { it.isNotBlank() } ?: "Ada yang error, coba lagi")
        }
    }

    GlassDialog(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.height(22.dp).aspectRatio(810f / 646f))
            Spacer(Modifier.width(10.dp))
            GlassTitle(tx("Deteksi Lagu"))
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(tx("Tombol melayang"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(tx("Deteksi lagu dari app lain (TikTok dll) tanpa buka Lexiaa"), color = DetMuted, fontSize = 11.sp, lineHeight = 15.sp)
            }
            Spacer(Modifier.width(10.dp))
            LexSwitch(bubbleOn) { want ->
                if (!want) {
                    DetectBg.disable(ctx); bubbleOn = false
                } else when {
                    Build.VERSION.SDK_INT < 29 -> ctrl.showMessage("Fitur ini butuh Android 10 ke atas")
                    !granted -> ask.launch(Manifest.permission.RECORD_AUDIO)
                    !FloatingTube.canDraw(ctx) -> { ctrl.showMessage("Aktifkan dulu izin \"Tampil di atas app lain\", lalu nyalakan lagi"); FloatingTube.askPermission(ctx) }
                    else -> { DetectBg.enable(ctx); bubbleOn = true }
                }
            }
        }
        when (val s = st) {
            Det.Listening -> {
                DetectPulse()
                DetectText(tx("Mendengarkan… dekatkan HP ke sumber suara."))
                GlassActions { GlassGhost(tx("Batal"), onDismiss) }
            }
            Det.Searching -> {
                Box(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                }
                DetectText(tx("Mencari lagunya…"))
                GlassActions { GlassGhost(tx("Batal"), onDismiss) }
            }
            Det.NeedPerm -> {
                DetectText(tx("Butuh izin mikrofon buat dengerin lagunya."))
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Izinkan")) { ask.launch(Manifest.permission.RECORD_AUDIO) }
                }
            }
            Det.NotHeard -> {
                DetectText(tx("Lagunya nggak kedengeran atau belum dikenali. Coba lagi lebih dekat ke sumber suara."))
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Coba lagi")) { round++ }
                }
            }
            is Det.Fail -> {
                DetectText(s.msg)
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Coba lagi")) { round++ }
                }
            }
            is Det.FoundMusic -> {
                DetectCard(s.song)
                Text(tx("Ketemu di Lexiaa Music"), color = DetMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                DetectVersions(versions, pick)
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Putar")) { ctrl.play(s.song); onDismiss() }
                }
            }
            is Det.FoundTube -> {
                DetectCard(Song(title = s.vid.title, artist = s.vid.channel, id = s.vid.id, artUrl = s.vid.thumb, video = true))
                Text(tx("Nggak ada di Lexiaa Music, ketemu di Lexiaa Tube"), color = DetMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                DetectVersions(versions, pick)
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Tonton")) {
                        ctrl.playVideo(s.vid.toSong())
                        yt.open = true
                        yt.watching = true
                        onDismiss()
                    }
                }
            }
            is Det.Unmatched -> {
                DetectCard(Song(title = s.heard.title, artist = s.heard.artist))
                Text(tx("Lagunya dikenali, tapi belum ketemu di Lexiaa Music maupun Lexiaa Tube."), color = DetMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                DetectVersions(versions, pick)
                GlassActions {
                    GlassGhost(tx("Tutup"), onDismiss)
                    GlassPrimary(tx("Cari manual")) { onSearch("${s.heard.title} ${s.heard.artist}".trim()); onDismiss() }
                }
            }
        }
    }
}

@Composable
private fun DetectText(text: String) {
    GlassBody(text, Modifier.fillMaxWidth().padding(top = 14.dp))
}

@Composable
private fun DetectCard(song: Song) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp)
            .clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.07f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(56.dp), RoundedCornerShape(12.dp))
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(song.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (song.artist.isNotBlank()) {
                Text(song.artist, color = DetMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun DetectVersions(list: List<Song>?, onPick: (Song) -> Unit) {
    if (list == null) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = Color.White.copy(alpha = 0.7f), strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(tx("Mencari versi remix / DJ…"), color = DetMuted, fontSize = 12.sp)
        }
        return
    }
    if (list.isEmpty()) return
    Text(tx("Versi remix / DJ"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
    list.forEach { v ->
        Row(
            Modifier.fillMaxWidth().pressable(0.98f) { onPick(v) }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Art(v, Modifier.size(40.dp), RoundedCornerShape(8.dp))
            Spacer(Modifier.width(10.dp))
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(v.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v.artist, color = DetMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (v.video) "Tube" else "Music", color = DetMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun DetectPulse() {
    val tr = rememberInfiniteTransition(label = "detPulse")
    val sc by tr.animateFloat(1f, 1.35f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "detSc")
    val al by tr.animateFloat(0.30f, 0.06f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "detAl")
    val still = Perf.low
    Box(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(88.dp)
                .graphicsLayer { val k = if (still) 1f else sc; scaleX = k; scaleY = k }
                .clip(CircleShape).background(Color.White.copy(alpha = if (still) 0.12f else al))
        )
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(34.dp))
        }
    }
}
