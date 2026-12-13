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
        put(
            FxCfg(
                eqOn = sp.getBoolean(K_EQ, false), gains = g,
                bass = sp.getInt(K_BASS, 0).coerceIn(0, 100),
                mode = sp.getInt(K_MODE, FX_OFF).coerceIn(FX_OFF, FX_8D),
                rotate = sp.getInt(K_ROT, 1).coerceIn(0, 2)
            )
        )
    }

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
            .putInt(K_BASS, c.bass).putInt(K_MODE, c.mode).putInt(K_ROT, c.rotate).apply()
    }

    /** Ringkasan singkat buat nilai di menu, contoh: "EQ · Bass · 8D" */
    fun summary(): String {
        val c = cfg
        val p = ArrayList<String>()
        if (c.eqActive) p += "EQ"
        if (c.bass > 0) p += "Bass"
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

/**
 * Pop-up Equalizer & efek audio: equalizer 5 pita + preset, bass boost, dan suara ruang (Spatial / 8D).
 * Langsung kepake pas diubah, berlaku buat semua yang diputar (musik, video Tube, Watch Party).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioFxDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = AudioFx.cfg
    fun upd(f: (FxCfg) -> FxCfg) = AudioFx.update(ctx, f)
    GlassDialog(onDismiss, maxWidth = 380.dp) {
        GlassTitle(tx("Equalizer & efek audio"))
        val maxH = (LocalConfiguration.current.screenHeightDp - 190).coerceIn(160, 520).dp
        Column(Modifier.padding(top = 14.dp).heightIn(max = maxH).verticalScroll(rememberScrollState())) {
            // ---- equalizer ----
            FxHead(tx("Equalizer")) { LexSwitch(c.eqOn) { on -> upd { it.copy(eqOn = on) } } }
            Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FxPresets.forEach { p ->
                    FxChip(tx(p.name), c.eqOn && c.gains == p.gains) { upd { it.copy(eqOn = true, gains = p.gains) } }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp).alpha(if (c.eqOn) 1f else 0.45f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                for (i in 0 until FX_BANDS) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dbLabel(c.gains[i]), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                        EqBand(c.gains[i]) { g ->
                            upd { cur -> cur.copy(eqOn = true, gains = cur.gains.toMutableList().also { l -> l[i] = g }) }
                        }
                        Text(freqLabel(i), color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            // ---- bass boost ----
            FxHead(tx("Bass boost")) { Text("${c.bass}%", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp) }
            Slider(
                value = c.bass.toFloat(),
                onValueChange = { v -> upd { it.copy(bass = v.roundToInt()) } },
                valueRange = 0f..100f,
                thumb = { Box(Modifier.size(14.dp).background(Color.White, CircleShape)) },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x40FFFFFF)
                )
            )

            Spacer(Modifier.height(14.dp))
            // ---- suara ruang ----
            FxHead(tx("Suara ruang"))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FxChip(tx("Mati"), c.mode == FX_OFF, Modifier.weight(1f)) { upd { it.copy(mode = FX_OFF) } }
                FxChip("Spatial", c.mode == FX_SPATIAL, Modifier.weight(1f)) { upd { it.copy(mode = FX_SPATIAL) } }
                FxChip("8D", c.mode == FX_8D, Modifier.weight(1f)) { upd { it.copy(mode = FX_8D) } }
            }
            if (c.mode != FX_OFF) {
                GlassBody(
                    if (c.mode == FX_SPATIAL) tx("Suara lebih lebar dan terasa punya ruang.")
                    else tx("Suara berputar mengelilingi kepala."),
                    Modifier.padding(top = 10.dp)
                )
            }
            if (c.mode == FX_8D) {
                Text(tx("Kecepatan putar"), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(tx("Lambat"), tx("Normal"), tx("Cepat")).forEachIndexed { i, t ->
                        FxChip(t, c.rotate == i, Modifier.weight(1f)) { upd { it.copy(rotate = i) } }
                    }
                }
            }
            if (c.mode != FX_OFF) {
                Text(tx("Paling terasa kalau pakai headphone."), color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
            }
            Text(tx("Berlaku di HP ini aja, buat musik, video Tube, dan Watch Party."), color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
        GlassActions {
            if (c.active || c.eqOn || c.gains.any { it != 0f }) GlassGhost(tx("Reset")) { upd { FxCfg() } }
            GlassPrimary(tx("Selesai"), onDismiss)
        }
    }
}
