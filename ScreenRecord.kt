package com.lexiaa.music

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts as C
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@Suppress("DEPRECATION")
private fun screen(c: Context): DisplayMetrics = DisplayMetrics().also {
    c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
}

/** sisi pendek = res, sisi panjang ikut rasio layar */
private fun sizeFor(c: Context, res: Int): Pair<Int, Int> {
    val m = screen(c)
    val short = minOf(m.widthPixels, m.heightPixels)
    val s = minOf(res, short) / 8 * 8
    val l = s * maxOf(m.widthPixels, m.heightPixels) / short / 8 * 8
    return if (m.widthPixels < m.heightPixels) s to l else l to s
}

private fun supported(c: Context, res: Int, fps: Int): Boolean = runCatching {
    val codec = MediaCodec.createEncoderByType("video/avc")
    val v = codec.codecInfo.getCapabilitiesForType("video/avc").videoCapabilities
    codec.release()
    val (w, h) = sizeFor(c, res)
    // banyak encoder cuma daftar ukuran lanskap
    v.areSizeAndRateSupported(maxOf(w, h), minOf(w, h), fps.toDouble()) || v.areSizeAndRateSupported(w, h, fps.toDouble())
}.getOrDefault(false)

class ScreenRecordActivity : ComponentActivity() {
    private var res = 1080
    private var fps = 60
    private var sound = true
    private var mic = false
    private var hide = true

    private val projection = registerForActivityResult(C.StartActivityForResult()) { r ->
        val d = r.data ?: return@registerForActivityResult
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        startForegroundService(Intent(this, ScreenRecordService::class.java)
            .putExtra("code", r.resultCode).putExtra("data", d).putExtra("res", res).putExtra("fps", fps)
            .putExtra("sound", sound).putExtra("mic", mic).putExtra("hide", hide))
        moveTaskToBack(true)
        finish()
    }
    private val perms = registerForActivityResult(C.RequestMultiplePermissions()) { ask() }

    private fun begin() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val need = buildList {
            if (sound || mic) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) ask() else perms.launch(need.toTypedArray())
    }

    private fun ask() {
        if ((sound || mic) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Izin audio ditolak", Toast.LENGTH_SHORT).show(); return
        }
        projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT < 26) { finish(); return }
        val m = screen(this)
        val short = minOf(m.widthPixels, m.heightPixels)
        val hz = windowManager.defaultDisplay.supportedModes.maxOf { it.refreshRate }.toInt() + 1
        val resList = listOf(480, 720, 1080).filter { it <= maxOf(short, 480) }
        res = resList.last()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var tick by remember { mutableIntStateOf(0) }
                    val fpsList = remember(tick) {
                        listOf(30, 60, 90, 120).filter { it <= hz && supported(this, res, it) }.ifEmpty { listOf(30) }
                    }
                    if (fps !in fpsList) fps = fpsList.last()
                    Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        key(tick) {
                            Text("Rekam Layar", style = MaterialTheme.typography.headlineSmall)
                            Text("Resolusi")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                resList.forEach { FilterChip(res == it, { res = it; tick++ }, { Text("${it}p") }) }
                            }
                            Text("FPS (sesuai kemampuan HP)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                fpsList.forEach { FilterChip(fps == it, { fps = it; tick++ }, { Text("$it") }) }
                            }
                            if (Build.VERSION.SDK_INT >= 29) FilterChip(sound, { sound = !sound; tick++ }, { Text("Suara HP") })
                            else sound = false
                            FilterChip(mic, { mic = !mic; tick++ }, { Text("Mikrofon") })
                            FilterChip(hide, { hide = !hide; tick++ }, { Text("Sembunyikan tombol saat merekam") })
                            Button({ begin() }, Modifier.fillMaxWidth()) { Text("Tampilkan tombol rekam") }
                        }
                    }
                }
            }
        }
    }
}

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

    private fun showOverlay(open: Boolean = false) {
        removeOverlay()
        val box = LinearLayout(this).apply { setBackgroundColor(0xDD111111.toInt()) }
        fun btn(t: String, f: () -> Unit) = box.addView(TextView(this).apply {
            text = t; setTextColor(Color.WHITE); textSize = 16f; setPadding(32, 24, 32, 24); setOnClickListener { f() }
        })
        if (!open) btn("⏺") { showOverlay(true) } else {
            if (recorder == null) btn("Mulai") { removeOverlay(); main.postDelayed({ start() }, 400) }
            else btn(if (paused) "Lanjut" else "Jeda") { togglePause() }
            btn("Stop") { finishRecording() }
            btn("✕") { showOverlay() }
        }
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        wm.addView(box, lp)
        overlay = box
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
        video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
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
