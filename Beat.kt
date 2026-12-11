package com.lexiaa.music

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentSkipListMap

/** Irama lagu yang lagi KEDENGERAN: level = kerasnya nada, pulse = ada ketukan / nada baru. */
object Beat {
    @Volatile var level = 0f
    @Volatile var pulse = 0f
}

/** Baca suara sebelum masuk speaker, lalu cocokin sama posisi yang lagi diputar biar nggak kecepetan. */
@UnstableApi
class BeatSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private val marks = ConcurrentSkipListMap<Long, Pair<Float, Float>>()
    private var lastPts = Long.MIN_VALUE
    private var low = 0f
    private var bass = 0f
    private var avg = 0f
    private var peak = 1000f

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (presentationTimeUs != lastPts) {
            lastPts = presentationTimeUs
            val d = buffer.duplicate().order(buffer.order())
            var sum = 0.0; var n = 0
            while (d.remaining() >= 2) {
                val x = d.short.toFloat()
                // ambil rentang nada tengah (melodi), bass dan desis dikurangi
                low += 0.35f * (x - low); bass += 0.03f * (low - bass)
                val m = low - bass
                sum += (m * m).toDouble(); n++
            }
            if (n > 0) {
                val rms = kotlin.math.sqrt(sum / n).toFloat()
                peak = maxOf(rms, peak * 0.998f, 1000f)
                val lv = rms / peak
                marks[presentationTimeUs] = lv to ((lv - avg) * 4f).coerceIn(0f, 1f)
                avg += 0.2f * (lv - avg)
            }
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val now = super.getCurrentPositionUs(sourceEnded)
        if (now == AudioSink.CURRENT_POSITION_NOT_SET) return now
        marks.floorEntry(now)?.let { Beat.level = it.value.first; Beat.pulse = it.value.second }
        marks.headMap(now - 500_000).clear()
        return now
    }

    override fun flush() { marks.clear(); lastPts = Long.MIN_VALUE; super.flush() }
}
