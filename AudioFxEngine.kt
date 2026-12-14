package com.lexiaa.music

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

// =====================================================================================
//  MESIN EFEK AUDIO (Kotlin murni, tanpa Android): equalizer 5 pita, bass boost, Spatial, dan 8D.
//  Dikerjakan langsung di sampel PCM (sama seperti SoundFx.kt), jadi hasilnya sama di semua HP
//  dan berlaku buat Musik, Lexiaa Tube, maupun Watch Party. Pembungkus pemutarnya ada di AudioFx.kt.
// =====================================================================================

const val FX_BANDS = 5
val FX_FREQS = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
const val FX_MAX_DB = 12f

const val FX_OFF = 0
const val FX_SPATIAL = 1
const val FX_8D = 2

/** Detik per satu putaran 8D: 0 = lambat, 1 = normal, 2 = cepat */
val FX_PERIODS = doubleArrayOf(14.0, 8.0, 4.5)

/** Setelan efek. Tidak bisa diubah (immutable), jadi aman dibaca thread audio sementara UI mengubahnya. */
data class FxCfg(
    val eqOn: Boolean = false,
    val gains: List<Float> = List(FX_BANDS) { 0f }, // dB per pita, -12..+12
    val bass: Int = 0,                                // 0..100
    val mode: Int = FX_OFF,                           // FX_OFF / FX_SPATIAL / FX_8D
    val rotate: Int = 1,                              // kecepatan putar 8D
    val volume: Int = 0                               // volume ekstra 0..100 (maks +6 dB)
) {
    val eqActive: Boolean get() = eqOn && gains.any { abs(it) >= 0.1f }
    val active: Boolean get() = eqActive || bass > 0 || volume > 0 || mode != FX_OFF
}

class FxPreset(val name: String, val desc: String, val gains: List<Float>)

val FxPresets = listOf(
    FxPreset("Normal", "Suara asli, tanpa diubah.", listOf(0f, 0f, 0f, 0f, 0f)),
    FxPreset("Bass", "Dentuman lebih nendang.", listOf(6f, 4f, 0f, -1f, 0f)),
    FxPreset("Treble", "Lebih jernih dan cring.", listOf(0f, 0f, 0f, 3f, 5f)),
    FxPreset("Vokal", "Suara penyanyi lebih maju.", listOf(-2f, 0f, 3f, 3f, 0f)),
    FxPreset("Pop", "Vokal dan melodi lebih hidup.", listOf(-1f, 2f, 4f, 2f, -1f)),
    FxPreset("Rock", "Drum dan gitar lebih galak.", listOf(5f, 3f, -1f, 3f, 5f)),
    FxPreset("Elektronik", "Beat tebal, synth terang.", listOf(5f, 3f, 0f, 2f, 4f))
)

private const val RING = 2048
private const val MASK = RING - 1
private const val BASS_HZ = 90.0
private const val BASS_MAX_DB = 12.0
private const val EQ_Q = 0.85
private const val WIDTH = 1.8f

class FxEngine {
    private var rate = 44100
    private var ch = 2
    private var cfg = FxCfg()

    // biquad: 5 pita EQ + 1 rak bass. co = b0, b1, b2, a1, a2 (a0 sudah dibagi)
    private val nB = FX_BANDS + 1
    private val co = Array(nB) { DoubleArray(5) }
    private val used = BooleanArray(nB)
    private var z = DoubleArray(0)
    private var pre = 1.0
    private var shaped = false

    // Spatial & 8D
    private val ringL = FloatArray(RING)
    private val ringR = FloatArray(RING)
    private var w = 0
    private var phase = 0.0
    private var lpL = 0f
    private var lpR = 0f

    fun configure(sampleRate: Int, channels: Int) {
        rate = sampleRate.coerceAtLeast(8000)
        ch = channels.coerceAtLeast(1)
        z = DoubleArray(nB * ch * 2)
        ringL.fill(0f); ringR.fill(0f); w = 0; phase = 0.0; lpL = 0f; lpR = 0f
        rebuild()
    }

    fun setConfig(c: FxCfg) {
        if (c === cfg) return
        cfg = c
        rebuild()
    }

    private fun rebuild() {
        val c = cfg
        var eqBoost = 0.0
        for (i in 0 until FX_BANDS) {
            val g = if (c.eqOn) c.gains.getOrElse(i) { 0f }.toDouble().coerceIn(-FX_MAX_DB.toDouble(), FX_MAX_DB.toDouble()) else 0.0
            used[i] = abs(g) >= 0.1
            if (used[i]) { peaking(co[i], FX_FREQS[i].toDouble(), g); eqBoost = max(eqBoost, g) }
        }
        val bd = c.bass.coerceIn(0, 100) / 100.0 * BASS_MAX_DB
        used[FX_BANDS] = bd >= 0.1
        if (used[FX_BANDS]) lowShelf(co[FX_BANDS], BASS_HZ, bd)
        // sisakan ruang (headroom) supaya dongkrak frekuensi nggak bikin suara pecah
        val boost = eqBoost + bd * 0.7
        val head = if (boost > 0) 10.0.pow(-(boost * 0.5) / 20.0).coerceAtLeast(0.4) else 1.0
        pre = head * 10.0.pow(c.volume.coerceIn(0, 100) * 0.06 / 20.0) // puncaknya ditahan soft()
        shaped = used.any { it } || c.volume > 0
    }

    private fun peaking(o: DoubleArray, f: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * min(f, rate * 0.45) / rate
        val alpha = sin(w0) / (2 * EQ_Q)
        val cw = cos(w0)
        val a0 = 1 + alpha / a
        o[0] = (1 + alpha * a) / a0
        o[1] = (-2 * cw) / a0
        o[2] = (1 - alpha * a) / a0
        o[3] = (-2 * cw) / a0
        o[4] = (1 - alpha / a) / a0
    }

    private fun lowShelf(o: DoubleArray, f: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * min(f, rate * 0.45) / rate
        val cw = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0)
        val beta = 2 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cw + beta
        o[0] = a * ((a + 1) - (a - 1) * cw + beta) / a0
        o[1] = 2 * a * ((a - 1) - (a + 1) * cw) / a0
        o[2] = a * ((a + 1) - (a - 1) * cw - beta) / a0
        o[3] = -2 * ((a - 1) + (a + 1) * cw) / a0
        o[4] = ((a + 1) + (a - 1) * cw - beta) / a0
    }

    /** Proses di tempat. x = sampel bergantian antar-kanal (-1..1), n = jumlah sampel (frame x kanal). */
    fun process(x: FloatArray, n: Int) {
        val c = cfg
        if (!c.active) return
        val chn = ch
        val frames = n / chn
        if (shaped) {
            var i = 0
            for (f in 0 until frames) {
                for (k in 0 until chn) {
                    var s = x[i].toDouble() * pre
                    for (b in 0 until nB) {
                        if (!used[b]) continue
                        val q = co[b]
                        val zi = (b * chn + k) * 2
                        val y = q[0] * s + z[zi]
                        z[zi] = q[1] * s - q[3] * y + z[zi + 1]
                        z[zi + 1] = q[2] * s - q[4] * y
                        s = y
                    }
                    x[i] = s.toFloat()
                    i++
                }
            }
        }
        if (chn == 2) {
            if (c.mode == FX_SPATIAL) spatial(x, frames) else if (c.mode == FX_8D) rotate8d(x, frames, c.rotate)
        }
        for (i in 0 until frames * chn) x[i] = soft(x[i])
    }

    /** Spatial: sisi stereo dilebarkan + pantulan awal kecil antar-kanal, jadi suara terasa lebih luas dan berruang */
    private fun spatial(x: FloatArray, frames: Int) {
        val dl = (rate * 0.013).toInt().coerceIn(1, MASK)
        val dr = (rate * 0.017).toInt().coerceIn(1, MASK)
        for (f in 0 until frames) {
            val l = x[2 * f]; val r = x[2 * f + 1]
            val m = (l + r) * 0.5f
            val s = (l - r) * 0.5f * WIDTH
            val l2 = m + s; val r2 = m - s
            ringL[w] = l2; ringR[w] = r2
            x[2 * f] = (l2 + 0.16f * ringR[(w - dl) and MASK]) * 0.9f
            x[2 * f + 1] = (r2 + 0.16f * ringL[(w - dr) and MASK]) * 0.9f
            w = (w + 1) and MASK
        }
    }

    /**
     * 8D: suara dibuat seolah berputar mengelilingi kepala. Tiga petunjuk yang dipakai telinga:
     * 1) selisih keras kiri-kanan, 2) telinga yang jauh mendengar sedikit lebih lambat (ITD),
     * 3) telinga yang jauh / posisi di belakang kepala meredam nada tinggi.
     */
    private fun rotate8d(x: FloatArray, frames: Int, speed: Int) {
        val step = 2 * PI / (rate * FX_PERIODS[speed.coerceIn(0, FX_PERIODS.size - 1)])
        val maxD = rate * 0.0006
        for (f in 0 until frames) {
            phase += step
            if (phase >= 2 * PI) phase -= 2 * PI
            val p = sin(phase) * 0.85                 // -0,85 (kiri) .. +0,85 (kanan)
            val back = max(0.0, -cos(phase))          // 0 = depan, 1 = tepat di belakang
            val l = x[2 * f]; val r = x[2 * f + 1]
            val m = (l + r) * 0.5f
            ringL[w] = m * 0.75f + l * 0.25f
            ringR[w] = m * 0.75f + r * 0.25f
            val farL = max(0.0, p) / 0.85             // sumber di kanan -> telinga kiri yang jauh
            val farR = max(0.0, -p) / 0.85
            val sl = read(ringL, max(0.0, p) * maxD)
            val sr = read(ringR, max(0.0, -p) * maxD)
            val a = (p + 1) * PI / 4
            val gl = (cos(a) * SQRT2).toFloat()
            val gr = (sin(a) * SQRT2).toFloat()
            val alL = (1.0 - 0.65 * farL - 0.3 * back).coerceIn(0.15, 1.0).toFloat()
            val alR = (1.0 - 0.65 * farR - 0.3 * back).coerceIn(0.15, 1.0).toFloat()
            lpL += alL * (sl * gl - lpL)
            lpR += alR * (sr * gr - lpR)
            x[2 * f] = lpL
            x[2 * f + 1] = lpR
            w = (w + 1) and MASK
        }
    }

    /** Baca ring buffer d sampel ke belakang (boleh pecahan) */
    private fun read(ring: FloatArray, d: Double): Float {
        val idx = w - d
        val i0 = floor(idx).toInt()
        val fr = (idx - i0).toFloat()
        return ring[i0 and MASK] * (1f - fr) + ring[(i0 + 1) and MASK] * fr
    }

    private fun soft(v: Float): Float {
        val a = abs(v)
        if (a <= 0.9f) return v
        val s = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
        return if (v < 0) -s else s
    }

    private companion object { val SQRT2 = sqrt(2.0) }
}
