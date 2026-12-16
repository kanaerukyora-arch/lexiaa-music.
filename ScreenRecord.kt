package com.lexiaa.music

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@Suppress("DEPRECATION")
internal fun screen(c: Context): DisplayMetrics = DisplayMetrics().also {
    c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
}

/** sisi pendek = res, sisi panjang ikut rasio layar */
internal fun sizeFor(c: Context, res: Int): Pair<Int, Int> {
    val m = screen(c)
    val short = minOf(m.widthPixels, m.heightPixels)
    val s = res / 8 * 8
    val l = s * maxOf(m.widthPixels, m.heightPixels) / short / 8 * 8
    return if (m.widthPixels < m.heightPixels) s to l else l to s
}

internal fun supported(c: Context, res: Int, fps: Int): Boolean = runCatching {
    val codec = MediaCodec.createEncoderByType("video/avc")
    val v = codec.codecInfo.getCapabilitiesForType("video/avc").videoCapabilities
    codec.release()
    val (w, h) = sizeFor(c, res)
    // banyak encoder cuma daftar ukuran lanskap
    v.areSizeAndRateSupported(maxOf(w, h), minOf(w, h), fps.toDouble()) || v.areSizeAndRateSupported(w, h, fps.toDouble())
}.getOrDefault(false)

class ScreenRecordService : Service() {
    private var proj: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var overlay: LinearLayout? = null
    private var recorder: Recorder? = null
    private var args = Bundle()
    private var paused = false
    private val main = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WindowManager::class.java) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "pause" -> togglePause()
            "stop" -> finishRecording()
            else -> if (proj == null) setup(i) 
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun setup(i: Intent?) {
        args = i?.extras ?: return stopSelf()
        var type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        if (Build.VERSION.SDK_INT >= 30 && args.getBoolean("mic")) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("rec", "Rekam layar", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, 7401, notif(), type)
        val data = args.getParcelable<Intent>("data") ?: return stopSelf()
        proj = getSystemService(MediaProjectionManager::class.java).getMediaProjection(args.getInt("code"), data)
        proj?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { finishRecording() }
        }, main)
        showOverlay()
    }

    private fun notif(): Notification {
        fun pi(a: String) = PendingIntent.getService(this, a.hashCode(),
            Intent(this, ScreenRecordService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, "rec").setSmallIcon(R.drawable.ic_stat_lexiaa)
            .setContentTitle(if (recorder == null) "Siap merekam" else if (paused) "Rekaman dijeda" else "Sedang merekam")
            .setOngoing(true)
        if (recorder != null) b.addAction(0, if (paused) "Lanjut" else "Jeda", pi("pause"))
        return b.addAction(0, "Stop", pi("stop")).build()
    }

    private var pos: WindowManager.LayoutParams? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun glassBg() = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xF22A3145.toInt(), 0xE6121828.toInt())).apply {
        cornerRadius = dp(32).toFloat(); setStroke(dp(1), 0x40FFFFFF)
    }

    private fun item(v: ImageView, pad: Int, tap: () -> Unit) = v.apply {
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        setOnClickListener {
            animate().scaleX(0.82f).scaleY(0.82f).setDuration(70).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(130).withEndAction { tap() }.start()
            }.start()
        }
    }

    private fun showOverlay(open: Boolean = false) {
        removeOverlay()
        val box = LinearLayout(this).apply { background = glassBg(); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        fun icon(kind: Int, f: () -> Unit) = box.addView(item(ImageView(this).apply { setImageDrawable(Glyph(kind)) }, 14, f))
        val logo = item(ImageView(this).apply { setImageResource(R.drawable.lexiaa_symbol) }, 9) {
            if (open) collapse() else showOverlay(true)
        }
        box.addView(logo)
        if (open) {
            if (recorder == null) icon(Glyph.REC) { removeOverlay(); main.postDelayed({ start() }, 400) }
            else icon(if (paused) Glyph.PLAY else Glyph.PAUSE) { togglePause() }
            icon(Glyph.STOP) { finishRecording() }
        }
        val lp = pos ?: WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = dp(12); y = resources.displayMetrics.heightPixels / 3
        }.also { pos = it }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        logo.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val mx = (e.rawX - dx).toInt(); val my = (e.rawY - dy).toInt()
                    if (abs(mx) + abs(my) > dp(8)) moved = true
                    if (moved) { lp.x = sx + mx; lp.y = sy + my; runCatching { wm.updateViewLayout(box, lp) } }
                }
                MotionEvent.ACTION_UP -> if (!moved) v.performClick()
            }
            true
        }
        wm.addView(box, lp)
        overlay = box
        // ikon muncul bergantian, halus
        for (k in 1 until box.childCount) box.getChildAt(k).apply {
            alpha = 0f; translationX = -dp(16).toFloat(); scaleX = 0.6f; scaleY = 0.6f
            animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setStartDelay(k * 45L)
                .setDuration(240).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    private fun collapse() {
        val box = overlay ?: return
        for (k in 1 until box.childCount) box.getChildAt(k).animate()
            .alpha(0f).translationX(-dp(16).toFloat()).setStartDelay(0).setDuration(150).start()
        main.postDelayed({ if (overlay === box) showOverlay() }, 160)
    }

    private fun removeOverlay() { overlay?.let { runCatching { wm.removeView(it) } }; overlay = null }

    private fun start() {
        val p = proj ?: return
        val (w, h) = sizeFor(this, args.getInt("res"))
        try {
            val r = Recorder(this, p, w, h, args.getInt("fps"), args.getBoolean("sound"), args.getBoolean("mic"))
            recorder = r
            display = p.createVirtualDisplay("lexiaa-rec", w, h, screen(this).densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            r.start()
            if (!args.getBoolean("hide")) showOverlay()
            getSystemService(NotificationManager::class.java).notify(7401, notif())
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal merekam: coba turunkan resolusi/FPS", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun togglePause() {
        val r = recorder ?: return
        paused = !paused
        r.pause(paused)
        if (overlay != null) showOverlay()
        getSystemService(NotificationManager::class.java).notify(7401, notif())
    }

    private var ending = false
    private fun finishRecording() {
        if (ending) return
        ending = true
        removeOverlay()
        val r = recorder
        thread {
            val ok = r?.stop()
            main.post {
                if (ok != null) Toast.makeText(this, if (ok) "Video tersimpan di Movies/Lexiaa" else "Rekaman gagal disimpan", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        removeOverlay(); display?.release(); proj?.stop()
        super.onDestroy()
    }
}

/** MediaCodec H.264 + AAC -> MP4 */
private class Recorder(
    private val ctx: Context, proj: MediaProjection, w: Int, h: Int, fps: Int, sound: Boolean, mic: Boolean
) {
    private val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
    private val file = File(dir, "Lexiaa_${System.currentTimeMillis()}.mp4")
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val video = MediaCodec.createEncoderByType("video/avc")
    val surface: android.view.Surface
    private val inputs = mutableListOf<AudioRecord>()
    private var audio: MediaCodec? = null
    private val ready: CountDownLatch
    @Volatile private var running = true
    @Volatile private var paused = false
    @Volatile private var pausedUs = 0L
    @Volatile private var failed = false
    private var pausedAt = 0L
    private val threads = mutableListOf<Thread>()

    init {
        val f = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            // ~0.3 bit per piksel: 1080x2400@60 ≈ 47 Mbps
            val max = video.codecInfo.getCapabilitiesForType("video/avc").videoCapabilities.bitrateRange.upper
            setInteger(MediaFormat.KEY_BIT_RATE, (w.toLong() * h * fps * 3 / 10).coerceIn(8_000_000L, minOf(100_000_000L, max.toLong())).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps)
            setFloat("max-fps-to-encoder", fps.toFloat())
        }
        // encoder hardware jalan realtime di kecepatan target (lebih ringan, bitrate tetap)
        f.setInteger(MediaFormat.KEY_PRIORITY, 0)
        f.setInteger(MediaFormat.KEY_OPERATING_RATE, fps)
        try { video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) } catch (e: Exception) {
            video.reset()
            f.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
            video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        surface = video.createInputSurface()

        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        if (sound && Build.VERSION.SDK_INT >= 29) inputs += AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(65536)
            .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()).build()
        if (mic) inputs += AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).setAudioFormat(fmt)
            .setBufferSizeInBytes(65536).build()
        if (inputs.isNotEmpty()) audio = MediaCodec.createEncoderByType("audio/mp4a-latm").apply {
            configure(MediaFormat.createAudioFormat("audio/mp4a-latm", 48000, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 320_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        ready = CountDownLatch(if (audio == null) 1 else 2)
    }

    fun start() {
        video.start()
        threads += thread {
            var first = -1L
            var last = -1L
            val s = Track()
            var waited = 0
            while (!s.done) {
                drain(video, s) { info ->
                    if (first < 0) first = info.presentationTimeUs
                    last = maxOf(last + 1, info.presentationTimeUs - first - pausedUs)
                    info.presentationTimeUs = last
                }
                if (!running && ++waited > 300) break
            }
        }
        val enc = audio ?: return
        enc.start()
        inputs.forEach { it.startRecording() }
        threads += thread {
            val s = Track()
            val buf = ShortArray(2048)
            val other = ShortArray(2048)
            var frames = 0L
            while (running) {
                val n = inputs[0].read(buf, 0, buf.size)
                if (n <= 0) continue
                if (inputs.size > 1) {
                    val m = inputs[1].read(other, 0, n)
                    for (k in 0 until m) buf[k] = (buf[k] + other[k]).coerceIn(-32768, 32767).toShort()
                }
                if (paused) continue
                val i = enc.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    enc.getInputBuffer(i)!!.apply { clear(); order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(buf, 0, n) }
                    enc.queueInputBuffer(i, 0, n * 2, frames * 1_000_000 / 48000, 0)
                }
                frames += n / 2
                drain(enc, s) {}
            }
            val i = enc.dequeueInputBuffer(100_000)
            if (i >= 0) enc.queueInputBuffer(i, 0, 0, frames * 1_000_000 / 48000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            var tries = 0
            while (!s.done && tries++ < 300) drain(enc, s) {}
        }
    }

    private class Track { var index = -1; var done = false; val info = MediaCodec.BufferInfo() }

    private fun drain(c: MediaCodec, t: Track, stamp: (MediaCodec.BufferInfo) -> Unit) {
        val i = c.dequeueOutputBuffer(t.info, 10_000)
        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            synchronized(muxer) {
                t.index = muxer.addTrack(c.outputFormat)
                ready.countDown()
                if (ready.count == 0L) muxer.start()
            }
            if (!ready.await(5, TimeUnit.SECONDS)) { failed = true; t.done = true }
        } else if (i >= 0) {
            if (t.info.size > 0 && t.index >= 0 && ready.count == 0L &&
                t.info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                stamp(t.info)
                synchronized(muxer) { muxer.writeSampleData(t.index, c.getOutputBuffer(i)!!, t.info) }
            }
            c.releaseOutputBuffer(i, false)
            if (t.info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) t.done = true
        }
    }

    fun pause(p: Boolean) {
        val now = System.nanoTime() / 1000
        if (p) pausedAt = now else pausedUs += now - pausedAt
        paused = p
        video.setParameters(Bundle().apply {
            putInt(MediaCodec.PARAMETER_KEY_SUSPEND, if (p) 1 else 0)
            if (!p) putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
        })
    }

    fun stop(): Boolean {
        if (paused) pause(false)
        running = false
        runCatching { video.signalEndOfInputStream() }
        threads.forEach { it.join() }
        inputs.forEach { runCatching { it.stop() }; it.release() }
        runCatching { video.stop() }; video.release()
        runCatching { audio?.stop() }; audio?.release()
        val closed = runCatching { muxer.stop() }.isSuccess
        runCatching { muxer.release() }
        if (!closed || failed) { file.delete(); return false }
        return runCatching { publish() }.isSuccess
    }

    /** salin apa adanya (tanpa encode ulang) ke galeri */
    private fun publish() {
        if (Build.VERSION.SDK_INT < 29) {
            MediaScannerConnection.scanFile(ctx, arrayOf(file.path), null, null); return
        }
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Lexiaa")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        file.delete()
    }
}

/** ikon digambar langsung: tajam di semua layar */
private class Glyph(private val kind: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        val r = RectF(bounds); val w = r.width(); val x = r.centerX(); val y = r.centerY()
        p.color = if (kind == REC) 0xFFFF4D5E.toInt() else Color.WHITE
        when (kind) {
            REC -> { c.drawCircle(x, y, w * 0.27f, p); p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.08f
                c.drawCircle(x, y, w * 0.45f, p); p.style = Paint.Style.FILL }
            PAUSE -> for (o in listOf(-0.22f, 0.08f)) c.drawRoundRect(x + w * o, y - w * 0.32f, x + w * (o + 0.14f), y + w * 0.32f, w * 0.07f, w * 0.07f, p)
            PLAY -> c.drawPath(Path().apply { moveTo(x - w * 0.2f, y - w * 0.32f); lineTo(x + w * 0.32f, y); lineTo(x - w * 0.2f, y + w * 0.32f); close() }, p)
            else -> c.drawRoundRect(x - w * 0.27f, y - w * 0.27f, x + w * 0.27f, y + w * 0.27f, w * 0.1f, w * 0.1f, p)
        }
    }
    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    companion object { const val REC = 0; const val PAUSE = 1; const val PLAY = 2; const val STOP = 3 }
}
