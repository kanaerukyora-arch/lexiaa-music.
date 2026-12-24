package com.lexiaa.music

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

// =====================================================================================
//  EQUALIZER, BASS BOOST, SPATIAL, 8D. Satu pengaturan buat semua: Musik, Lexiaa Tube, dan Watch Party
//  (semuanya lewat satu pemutar di PlaybackService). Mesinnya ada di AudioFxEngine.kt.
//  Pengaturannya milik tiap HP: nggak ikut disinkronkan ke room.
// =====================================================================================

/** Setelan efek yang berlaku sekarang. Disimpan di HP, dipakai UI (state Compose) dan thread audio (salinan @Volatile). */
object AudioFx {
    private const val K_EQ = "fx_eq"
    private const val K_GAINS = "fx_gains"
    private const val K_BASS = "fx_bass"
    private const val K_MODE = "fx_mode"
    private const val K_ROT = "fx_rot"
    private const val K_VOL = "fx_vol"
    private const val K_MINE = "fx_mine"

    /** Gaya buatan sendiri (null = belum pernah disimpan) */
    var mine by mutableStateOf<List<Float>?>(null); private set

    fun saveMine(ctx: Context) {
        mine = cfg.gains
        ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(K_MINE, cfg.gains.joinToString(",")).apply()
    }

    /** true = sementara putar suara asli (buat membandingkan), setelan tidak berubah */
    fun compare(on: Boolean) { live = if (on) FxCfg() else cfg }

    var cfg by mutableStateOf(FxCfg()); private set
    @Volatile var live = FxCfg(); private set

    private var loaded = false
    private val handler = Handler(Looper.getMainLooper())
    private var saver: Runnable? = null

    private fun put(c: FxCfg) { cfg = c; live = c }

    /** Baca pengaturan tersimpan. Aman dipanggil berkali-kali (dari app maupun dari service pemutar). */
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val sp = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val g = sp.getString(K_GAINS, null)?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }
            ?.takeIf { it.size == FX_BANDS }?.map { it.coerceIn(-FX_MAX_DB, FX_MAX_DB) }
            ?: List(FX_BANDS) { 0f }
        mine = sp.getString(K_MINE, null)?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == FX_BANDS }
        put(
            FxCfg(
                volume = sp.getInt(K_VOL, 0).coerceIn(0, 100),
                eqOn = sp.getBoolean(K_EQ, false), gains = g,
                bass = sp.getInt(K_BASS, 0).coerceIn(0, 100),
                mode = sp.getInt(K_MODE, FX_OFF).coerceIn(FX_OFF, FX_8D),
                rotate = sp.getInt(K_ROT, 1).coerceIn(0, 2)
            )
        )
    }

    /** Baca ulang setelah pengaturan dari akun masuk */
    fun reload(ctx: Context) { loaded = false; load(ctx) }

    /** Ubah pengaturan: langsung kedengeran, penyimpanan ditunda sebentar biar geser slider nggak nulis terus-terusan */
    fun update(ctx: Context, f: (FxCfg) -> FxCfg) {
        load(ctx)
        val n = f(cfg)
        put(n)
        saver?.let { handler.removeCallbacks(it) }
        val app = ctx.applicationContext
        val r = Runnable { save(app, n) }
        saver = r
        handler.postDelayed(r, 400)
    }

    private fun save(ctx: Context, c: FxCfg) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(K_EQ, c.eqOn).putString(K_GAINS, c.gains.joinToString(","))
            .putInt(K_BASS, c.bass).putInt(K_MODE, c.mode).putInt(K_ROT, c.rotate).putInt(K_VOL, c.volume).apply()
    }

    /** Ringkasan singkat buat nilai di menu, contoh: "EQ · Bass · 8D" */
    fun summary(): String {
        val c = cfg
        val p = ArrayList<String>()
        if (c.eqActive) p += "EQ"
        if (c.bass > 0) p += "Bass"
        if (c.volume > 0) p += "Vol+"
        if (c.mode == FX_SPATIAL) p += "Spatial" else if (c.mode == FX_8D) p += "8D"
        return if (p.isEmpty()) tx("Mati") else p.joinToString(" · ")
    }
}

/** Pembungkus mesin efek buat pemutar (dipasang di PlaybackService, setelah SoundFxProcessor) */
@UnstableApi
class AudioFxProcessor : BaseAudioProcessor() {
    private val eng = FxEngine()
    private var buf = FloatArray(0)

    override fun onConfigure(f: AudioProcessor.AudioFormat) =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() { eng.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) }

    override fun queueInput(input: ByteBuffer) {
        // buffer kosong: jangan disalin. Pemutar kadang ngasih buffer kosong yang SAMA dengan buffer keluaran
        // (EMPTY_BUFFER bersama), dan ByteBuffer.put(dirinya sendiri) melempar "The source buffer is this buffer".
        if (!input.hasRemaining()) return
        val out = replaceOutputBuffer(input.remaining())
        val cfg = AudioFx.live
        eng.setConfig(cfg)
        if (!cfg.active) { out.put(input); out.flip(); return }
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val n = input.remaining() / (2 * ch) * ch
        if (buf.size < n) buf = FloatArray(n)
        for (i in 0 until n) buf[i] = input.short / 32768f
        eng.process(buf, n)
        for (i in 0 until n) out.putShort((buf[i] * 32768f).coerceIn(-32768f, 32767f).toInt().toShort())
        out.put(input) // sisa byte (kalau ada) diteruskan apa adanya
        out.flip()
    }
}

// ------------------------------------------------------------------ UI

/** Tombol kecil "Audio" (pil) buat halaman yang nggak punya menu titik tiga, contoh: Dengerin Bareng */
@Composable
fun AudioFxButton(onClick: () -> Unit) {
    val on = AudioFx.cfg.active
    Row(
        Modifier.pressable(0.95f, onClick).clip(CircleShape)
            .background(Color.White.copy(alpha = if (on) 0.18f else 0.08f))
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Equalizer, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(tx("Audio"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FxHead(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun FxChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Text(
        text, color = if (selected) Color.White else Color.White.copy(alpha = 0.65f), fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1,
        modifier = modifier.pressable(0.95f, onClick).clip(shape)
            .background(Color.White.copy(alpha = if (selected) 0.24f else 0.07f))
            .border(1.dp, Color.White.copy(alpha = if (selected) 0.45f else 0.12f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

private fun dbLabel(g: Float): String {
    val sign = if (g > 0) "+" else ""
    return when {
        abs(g) < 0.05f -> "0"
        g == g.roundToInt().toFloat() -> sign + g.roundToInt()
        else -> sign + "%.1f".format(g)
    }
}

private fun freqLabel(i: Int): String {
    val f = FX_FREQS[i].toInt()
    return if (f >= 1000) (if (f % 1000 == 0) "${f / 1000}k" else "%.1fk".format(f / 1000f)) else "$f"
}

private fun bandGain(y: Float, h: Float, pad: Float): Float {
    val t = ((y - pad) / (h - 2 * pad)).coerceIn(0f, 1f)
    val g = ((1f - 2f * t) * FX_MAX_DB * 2f).roundToInt() / 2f // atas = +12 dB, bawah = -12 dB, per 0,5 dB
    return if (abs(g) <= 0.5f) 0f else g
}

/** Satu pita equalizer: slider vertikal, ketuk atau geser. Garis tengah = 0 dB. */
@Composable
private fun EqBand(gain: Float, onChange: (Float) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    Canvas(
        Modifier.width(40.dp).height(132.dp)
            .pointerInput(Unit) {
                val pad = 9.dp.toPx()
                detectTapGestures { cb(bandGain(it.y, size.height.toFloat(), pad)) }
            }
            .pointerInput(Unit) {
                val pad = 9.dp.toPx()
                detectVerticalDragGestures(onDragStart = { cb(bandGain(it.y, size.height.toFloat(), pad)) }) { change, _ ->
                    change.consume()
                    cb(bandGain(change.position.y, size.height.toFloat(), pad))
                }
            }
    ) {
        val pad = 9.dp.toPx()
        val cx = size.width / 2
        val top = pad
        val bot = size.height - pad
        val mid = (top + bot) / 2
        val y = top + (1f - (gain + FX_MAX_DB) / (2 * FX_MAX_DB)) * (bot - top)
        val sw = 3.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.14f), Offset(cx, top), Offset(cx, bot), sw, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.9f), Offset(cx, mid), Offset(cx, y), sw, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.35f), Offset(cx - 8.dp.toPx(), mid), Offset(cx + 8.dp.toPx(), mid), 1.dp.toPx())
        drawCircle(Color.White, 8.dp.toPx(), Offset(cx, y))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FxSlider(title: String, hint: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 14.dp)) {
        FxHead(title) { Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
        Text(hint, color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp)
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            thumb = { Box(Modifier.size(16.dp).background(Color.White, CircleShape)) },
            colors = SliderDefaults.colors(activeTrackColor = Color.White, inactiveTrackColor = Color(0x40FFFFFF))
        )
    }
}

@Composable
private fun FxNote(text: String) = Text(text, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))

/**
 * Pop-up Equalizer: 1) pilih gaya, 2) atur sendiri (mode Gampang 3 slider / Detail 5 pita), lalu efek tambahan.
 * Langsung kedengeran, berlaku buat semua yang diputar (musik, video Tube, Watch Party).
 */
@Composable
fun AudioFxDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = AudioFx.cfg
    var detail by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    fun upd(f: (FxCfg) -> FxCfg) = AudioFx.update(ctx, f)
    fun setBands(v: Float, main: Int, side: Int = -1) = upd { cur ->
        cur.copy(eqOn = true, gains = cur.gains.toMutableList().also {
            val g = (v * 2).roundToInt() / 2f
            it[main] = g
            if (side >= 0) it[side] = g * 0.6f
        })
    }
    DisposableEffect(Unit) { onDispose { AudioFx.compare(false) } }
    GlassDialog(onDismiss, maxWidth = 380.dp) {
        GlassTitle(tx("Equalizer & efek audio"))
        val maxH = (LocalConfiguration.current.screenHeightDp - 190).coerceIn(160, 560).dp
        Column(Modifier.padding(top = 14.dp).heightIn(max = maxH).verticalScroll(rememberScrollState())) {
            FxHead(tx("Equalizer")) { LexSwitch(c.eqOn) { on -> upd { it.copy(eqOn = on) } } }
            FxNote(tx("Putar lagu dulu, terus coba-coba. Perubahannya langsung kedengeran."))
            Text(
                if (comparing) tx("Lagi muter suara asli") else tx("Tahan buat dengar suara asli"),
                color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (comparing) 0.28f else 0.09f))
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            comparing = true; AudioFx.compare(true)
                            tryAwaitRelease()
                            comparing = false; AudioFx.compare(false)
                        })
                    }
                    .padding(vertical = 11.dp)
            )

            Spacer(Modifier.height(20.dp))
            FxHead(tx("1. Pilih gaya"))
            Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioFx.mine?.let { m -> FxChip(tx("Punya gue"), c.eqOn && c.gains == m) { upd { it.copy(eqOn = true, gains = m) } } }
                FxPresets.forEach { p ->
                    FxChip(tx(p.name), c.eqOn && c.gains == p.gains) { upd { it.copy(eqOn = true, gains = p.gains) } }
                }
            }
            val picked = FxPresets.firstOrNull { c.eqOn && c.gains == it.gains }
            FxNote(
                when {
                    !c.eqOn -> tx("Equalizer lagi mati. Pilih gaya buat nyalain.")
                    picked != null -> tx(picked.desc)
                    else -> tx("Racikan lu sendiri.")
                }
            )

            Spacer(Modifier.height(20.dp))
            FxHead(tx("2. Atur sendiri"))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FxChip(tx("Gampang"), !detail, Modifier.weight(1f)) { detail = false }
                FxChip(tx("Detail"), detail, Modifier.weight(1f)) { detail = true }
            }
            Column(Modifier.alpha(if (c.eqOn) 1f else 0.5f)) {
                if (!detail) {
                    val r = -FX_MAX_DB..FX_MAX_DB
                    FxSlider(tx("Nada rendah"), tx("Dentuman drum dan bass"), c.gains[0], r, dbLabel(c.gains[0]) + " dB") { setBands(it, 0, 1) }
                    FxSlider(tx("Nada tengah"), tx("Suara penyanyi dan gitar"), c.gains[2], r, dbLabel(c.gains[2]) + " dB") { setBands(it, 2) }
                    FxSlider(tx("Nada tinggi"), tx("Kejernihan dan cring-cring"), c.gains[4], r, dbLabel(c.gains[4]) + " dB") { setBands(it, 4, 3) }
                    FxNote(tx("Geser ke kanan buat nambah, ke kiri buat ngurangin."))
                } else {
                    val names = listOf("Dentum", "Bass", "Vokal", "Jelas", "Kilau")
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (i in 0 until FX_BANDS) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(dbLabel(c.gains[i]), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                                EqBand(c.gains[i]) { g -> setBands(g, i) }
                                Text(tx(names[i]), color = Color.White, fontSize = 12.sp)
                                Text(freqLabel(i) + " Hz", color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp)
                            }
                        }
                    }
                    FxNote(tx("Titik ke atas = lebih keras, ke bawah = lebih pelan."))
                }
            }
            if (c.eqOn && picked == null && c.gains != AudioFx.mine) {
                Spacer(Modifier.height(10.dp))
                FxChip(tx("Simpan jadi gaya gue"), false, Modifier.fillMaxWidth()) { AudioFx.saveMine(ctx) }
            }

            Spacer(Modifier.height(20.dp))
            FxHead(tx("Efek tambahan"))
            FxSlider(tx("Bass ekstra"), tx("Tambahan gebukan di nada paling bawah"), c.bass.toFloat(), 0f..100f, "${c.bass}%") { v -> upd { it.copy(bass = v.roundToInt()) } }
            FxSlider(tx("Volume ekstra"), tx("Buat lagu yang kekecilan. Jangan kelamaan kenceng ya."), c.volume.toFloat(), 0f..100f, "${c.volume}%") { v -> upd { it.copy(volume = v.roundToInt()) } }

            Spacer(Modifier.height(12.dp))
            FxHead(tx("Suara ruang"))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FxChip(tx("Mati"), c.mode == FX_OFF, Modifier.weight(1f)) { upd { it.copy(mode = FX_OFF) } }
                FxChip("Spatial", c.mode == FX_SPATIAL, Modifier.weight(1f)) { upd { it.copy(mode = FX_SPATIAL) } }
                FxChip("8D", c.mode == FX_8D, Modifier.weight(1f)) { upd { it.copy(mode = FX_8D) } }
            }
            if (c.mode != FX_OFF) {
                FxNote(if (c.mode == FX_SPATIAL) tx("Suara lebih lebar dan terasa punya ruang.") else tx("Suara berputar mengelilingi kepala."))
                FxNote(tx("Paling terasa kalau pakai headphone."))
            }
            if (c.mode == FX_8D) {
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Lambat", "Normal", "Cepat").forEachIndexed { i, t ->
                        FxChip(tx(t), c.rotate == i, Modifier.weight(1f)) { upd { it.copy(rotate = i) } }
                    }
                }
            }
            FxNote(tx("Berlaku di HP ini aja, buat musik, video Tube, dan Watch Party."))
        }
        GlassActions {
            if (c.active || c.eqOn || c.gains.any { it != 0f }) GlassGhost(tx("Reset")) { upd { FxCfg() } }
            GlassPrimary(tx("Selesai"), onDismiss)
        }
    }
}
