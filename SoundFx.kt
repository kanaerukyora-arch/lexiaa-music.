package com.lexiaa.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val KEY_STYLE = "sound_style"

enum class SoundStyle(
    val title: String, val desc: String, val speed: Float = 1f, val pitch: Float = 1f,
    val wet: Float = 0f, val tone: Float = 1f, val rotate: Boolean = false
) {
    NORMAL("Normal", "Lagu asli"),
    SPED("Sped up", "Lebih cepat dan tinggi", 1.2f, 1.15f),
    SLOWED("Slowed + reverb", "Lebih lambat dan rendah, dengan gema", 0.85f, 0.88f, wet = 0.3f),
    NIGHTCORE("Nightcore", "Jauh lebih cepat dan tinggi", 1.35f, 1.3f),
    LOFI("Lo-fi", "Hangat, lembut, sedikit lambat", 0.93f, 0.95f, wet = 0.08f, tone = 0.35f),
    EIGHT_D("8D", "Suara berputar di sekitar kepala. Pakai headphone.", wet = 0.15f, rotate = true),
    CONCERT("Konser", "Seperti di aula besar", wet = 0.4f)
}

/** Efek gema, lo-fi, dan 8D langsung di sampel PCM, jadi jalan sama di semua HP. */
@UnstableApi
class SoundFxProcessor : BaseAudioProcessor() {
    private var lines = emptyArray<Array<FloatArray>>()
    private var pos = emptyArray<IntArray>()
    private var low = FloatArray(0)
    private var angle = 0.0

    override fun onConfigure(f: AudioProcessor.AudioFormat) =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() {
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        lines = Array(ch) { c -> Array(4) { k -> FloatArray((rate * (intArrayOf(30, 37, 41, 44)[k] + c % 2 * 2)) / 1000) } }
        pos = Array(ch) { IntArray(4) }
        low = FloatArray(ch)
    }

    override fun queueInput(input: ByteBuffer) {
        val out = replaceOutputBuffer(input.remaining())
        val s = SoundFx.style
        val rot = s.rotate && AudioFx.live.mode != FX_8D // 8D dari menu Equalizer menggantikan gaya suara 8D (biar nggak berputar dobel)
        val ch = inputAudioFormat.channelCount
        while (input.remaining() >= ch * 2) {
            if (rot) angle += 2 * PI / (inputAudioFormat.sampleRate * 8) // satu putaran 8 detik
            for (c in 0 until ch) {
                var x = input.short.toFloat()
                if (s.tone < 1f) { low[c] += s.tone * (x - low[c]); x = low[c] }
                if (s.wet > 0f) {
                    var echo = 0f
                    for (k in 0 until 4) {
                        val line = lines[c][k]; val i = pos[c][k]
                        echo += line[i]
                        line[i] = x * 0.25f + line[i] * 0.78f
                        pos[c][k] = (i + 1) % line.size
                    }
                    x = x * (1f - s.wet * 0.5f) + echo * s.wet
                }
                if (rot && ch == 2) {
                    val a = (sin(angle) + 1) * PI / 4
                    x *= (if (c == 0) cos(a) else sin(a)).toFloat() * 1.2f
                }
                out.putShort(x.coerceIn(-32768f, 32767f).toInt().toShort())
            }
        }
        out.flip()
    }
}

object SoundFx { @Volatile var style = SoundStyle.NORMAL }
