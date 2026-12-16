package com.lexiaa.music

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// =====================================================================================
//  DETEKSI LAGU DI LATAR BELAKANG
//  Tombol melayang (bubble) di atas app lain -> ketuk -> izin sistem (MediaProjection) ->
//  rekam ~10 dtk AUDIO YANG DIPUTAR app lain (TikTok dll) -> kenali (AudD) -> cari di Lexiaa Music / Tube
//  -> hasil muncul sebagai notifikasi; ketuk notifikasinya buat memutar lagunya.
//  Cuma audio yang direkam (nggak ada layar yang direkam). Android 10+.
// =====================================================================================

/** Dibaca MainActivity/App waktu notifikasi hasil diketuk */
val detectPlayRequest = mutableStateOf(false)
val detectSearchRequest = mutableStateOf(false)
val detectMicRequest = mutableStateOf(false)
@Volatile var detectPending: Song? = null
@Volatile var detectPendingQuery: String? = null

object DetectBg {
    private const val KEY_ON = "detect_bubble_on"
    private const val KEY_X = "detect_bubble_x"
    private const val KEY_Y = "detect_bubble_y"
    const val CH_BUBBLE = "detect_bubble"
    const val CH_RESULT = "detect_result"
    const val ID_BUBBLE = 72
    const val ID_CAPTURE = 73
    const val ID_RESULT = 74

    /** true selama proses rekam/kenali lagi jalan */
    @Volatile var busy = false

    fun supported(): Boolean = Build.VERSION.SDK_INT >= 29

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun enabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ON, false)

    fun enable(c: Context) {
        prefs(c).edit().putBoolean(KEY_ON, true).apply()
        startBubble(c)
    }

    fun disable(c: Context) {
        prefs(c).edit().putBoolean(KEY_ON, false).apply()
        c.stopService(Intent(c, DetectBubbleService::class.java))
    }

    /** Dipanggil saat app dibuka: kalau saklar tombol melayang menyala, munculin lagi */
    fun resume(c: Context) { if (enabled(c)) startBubble(c) }

    private fun startBubble(c: Context) {
        if (!supported() || !Settings.canDrawOverlays(c)) return
        try { ContextCompat.startForegroundService(c, Intent(c, DetectBubbleService::class.java)) } catch (e: Exception) { }
    }

    fun bubbleX(c: Context): Int = prefs(c).getInt(KEY_X, 0)
    fun bubbleY(c: Context): Int = prefs(c).getInt(KEY_Y, -1)
    fun saveBubble(c: Context, x: Int, y: Int) { prefs(c).edit().putInt(KEY_X, x).putInt(KEY_Y, y).apply() }

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BUBBLE, "Deteksi lagu (tombol melayang)", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_RESULT, "Hasil deteksi lagu", NotificationManager.IMPORTANCE_HIGH))
    }

    fun toast(c: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(c.applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    /** Buka layar transparan yang minta izin rekam, lalu mulai merekam */
    fun launchCapture(c: Context) {
        if (busy) { toast(c, "Lagi mendeteksi, tunggu sebentar"); return }
        val i = Intent(c, DetectCaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (e: Exception) { toast(c, "Nggak bisa membuka deteksi lagu") }
    }
}

// ---------------------------------------------------------------------------------
//  Tombol melayang
// ---------------------------------------------------------------------------------

private class BubbleView(ctx: Context) : View(ctx) {
    var active = false
    private val d = ctx.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = 0x66FFFFFF }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val hs = floatArrayOf(0.26f, 0.46f, 0.66f, 0.46f, 0.26f)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = w / 2f
        bg.color = if (active) 0xF2FF5C7A.toInt() else 0xE6121828.toInt()
        c.drawCircle(r, h / 2f, r - d, bg)
        c.drawCircle(r, h / 2f, r - d, ring)
        val bw = w * 0.075f; val gap = w * 0.07f
        val total = 5 * bw + 4 * gap
        val x0 = (w - total) / 2f + bw / 2f
        bar.strokeWidth = bw
        for (i in 0..4) {
            val hh = h * hs[i]
            val cx = x0 + i * (bw + gap)
            c.drawLine(cx, h / 2f - hh / 2f, cx, h / 2f + hh / 2f, bar)
        }
    }
}

class DetectBubbleService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: BubbleView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastBusy = false
    private val tick = object : Runnable {
        override fun run() {
            val v = bubble ?: return
            if (DetectBg.busy != lastBusy) { lastBusy = DetectBg.busy; v.active = lastBusy; v.invalidate() }
            handler.postDelayed(this, 400)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DetectBg.channels(this)
        startFg()
        if (intent?.action == ACTION_STOP) {
            DetectBg.disable(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this) || !DetectBg.supported()) { stopSelf(); return START_NOT_STICKY }
        addBubble()
        return START_STICKY
    }

    private fun startFg() {
        val open = PendingIntent.getActivity(this, 1, Intent(this, DetectCaptureActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 2, Intent(this, DetectBubbleService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, DetectBg.CH_BUBBLE)
            .setSmallIcon(R.drawable.ic_stat_lexiaa)
            .setContentTitle("Deteksi lagu aktif")
            .setContentText("Ketuk tombol melayang buat mengenali lagu dari app lain")
            .setContentIntent(open)
            .addAction(0, "Deteksi sekarang", open)
            .addAction(0, "Matikan", stop)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        ServiceCompat.startForeground(
            this, DetectBg.ID_BUBBLE, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    @Suppress("DEPRECATION")
    private fun addBubble() {
        if (bubble != null) return
        val size = dp(52)
        val v = BubbleView(this)
        val lp = WindowManager.LayoutParams(
            size, size,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = DetectBg.bubbleX(this@DetectBubbleService)
            y = DetectBg.bubbleY(this@DetectBubbleService).let { if (it < 0) resources.displayMetrics.heightPixels / 3 else it }
        }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val mx = e.rawX - downX; val my = e.rawY - downY
                    if (abs(mx) > slop || abs(my) > slop) moved = true
                    if (moved) {
                        lp.x = startX + mx.toInt(); lp.y = startY + my.toInt()
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) DetectBg.saveBubble(this, lp.x, lp.y) else DetectBg.launchCapture(this)
                    true
                }
                else -> false
            }
        }
        try {
            wm.addView(v, lp)
            bubble = v
            handler.post(tick)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    companion object { const val ACTION_STOP = "com.lexiaa.music.DETECT_STOP" }
}

// ---------------------------------------------------------------------------------
//  Layar transparan: minta izin mic + izin rekam audio sistem, lalu serahkan ke service
// ---------------------------------------------------------------------------------

class DetectCaptureActivity : ComponentActivity() {
    private val projLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == Activity.RESULT_OK && d != null) {
            val i = Intent(this, DetectCaptureService::class.java).putExtra("code", r.resultCode).putExtra("data", d)
            try { ContextCompat.startForegroundService(this, i) } catch (e: Exception) { DetectBg.toast(this, "Gagal memulai deteksi") }
        }
        finish()
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) askProjection() else { DetectBg.toast(this, "Butuh izin mikrofon buat merekam audio"); finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (DetectBg.busy) { finish(); return }
        if (!DetectBg.supported()) { DetectBg.toast(this, "Fitur ini butuh Android 10 ke atas"); finish(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            askProjection()
        }
    }

    private fun askProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        try { projLauncher.launch(mpm.createScreenCaptureIntent()) } catch (e: Exception) {
            DetectBg.toast(this, "HP ini nggak mendukung rekam audio sistem"); finish()
        }
    }
}

// ---------------------------------------------------------------------------------
//  Service rekam + kenali + notifikasi hasil
// ---------------------------------------------------------------------------------

private class BgOutcome(val title: String, val text: String, val song: Song? = null, val search: String? = null, val mic: Boolean = false)

class DetectCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DetectBg.channels(this)
        // wajib langsung jadi foreground (tipe mediaProjection) setelah izin diberikan
        foreground("Mendengarkan audio HP…")
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, "data", Intent::class.java) }
        if (!DetectBg.supported() || data == null || DetectBg.busy) { endService(); return START_NOT_STICKY }
        DetectBg.busy = true
        job = scope.launch { doDetect(code, data) }
        return START_NOT_STICKY
    }

    private fun buildNotif(text: String): Notification =
        NotificationCompat.Builder(this, DetectBg.CH_BUBBLE)
            .setSmallIcon(R.drawable.ic_stat_lexiaa)
            .setContentTitle("Deteksi lagu")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /** Dipanggil SEKALI di awal: wajib langsung jadi foreground bertipe mediaProjection selagi izin rekam masih aktif */
    private fun foreground(text: String) {
        ServiceCompat.startForeground(
            this, DetectBg.ID_CAPTURE, buildNotif(text),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )
    }

    /** Ganti teks notifikasi tanpa memanggil startForeground lagi (setelah rekaman selesai izin rekam sudah dicabut, jadi startForeground tipe mediaProjection akan ditolak sistem) */
    private fun updateNotif(text: String) {
        getSystemService(NotificationManager::class.java).notify(DetectBg.ID_CAPTURE, buildNotif(text))
    }

    private fun endService() {
        DetectBg.busy = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun doDetect(code: Int, data: Intent) {
        var proj: MediaProjection? = null
        try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val p = mpm.getMediaProjection(code, data)
            proj = p
            p.registerCallback(object : MediaProjection.Callback() {}, Handler(Looper.getMainLooper()))
            val rec = SongDetect.recordPlayback(p)
            runCatching { p.stop() }
            proj = null
            if (rec.silent) {
                post(BgOutcome(
                    "Audio nggak tertangkap",
                    "Pastikan lagunya lagi diputar. Kalau tetap kosong, app sumbernya mungkin memblokir perekaman audio. Ketuk buat coba lewat mic.",
                    mic = true
                ))
                return
            }
            updateNotif("Mencari lagunya…")
            val out = withContext(Dispatchers.IO) {
                val heard = SongDetect.recognize(rec.wav)
                    ?: return@withContext BgOutcome("Lagu belum dikenali", "Coba lagi pas bagian lagunya lebih jelas.")
                val label = "${heard.title} - ${heard.artist}".trimEnd(' ', '-')
                val song = runCatching { SongDetect.findInMusic(heard) }.getOrNull()
                if (song != null) return@withContext BgOutcome(label, "Ketemu di Lexiaa Music. Ketuk buat memutar.", song = song)
                val vid = runCatching { SongDetect.findInTube(heard) }.getOrNull()
                if (vid != null) {
                    val s = Song(title = vid.title, artist = vid.channel, id = vid.id, artUrl = vid.thumb, durationSec = vid.durationSec, video = true)
                    return@withContext BgOutcome(label, "Nggak ada di Lexiaa Music, ketemu di Lexiaa Tube. Ketuk buat menonton.", song = s)
                }
                BgOutcome(label, "Dikenali, tapi belum ketemu di Lexiaa Music maupun Tube. Ketuk buat cari manual.", search = "${heard.title} ${heard.artist}".trim())
            }
            post(out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            post(BgOutcome("Deteksi gagal", e.message?.takeIf { it.isNotBlank() } ?: "Ada yang error, coba lagi"))
        } finally {
            runCatching { proj?.stop() }
            endService()
        }
    }

    private fun post(o: BgOutcome) {
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        when {
            o.song != null -> { detectPending = o.song; open.putExtra("detectPlay", true) }
            o.search != null -> { detectPendingQuery = o.search; open.putExtra("detectSearch", true) }
            o.mic -> open.putExtra("detectMic", true)
        }
        val pi = PendingIntent.getActivity(this, 10, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, DetectBg.CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_lexiaa)
            .setContentTitle(o.title)
            .setContentText(o.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(o.text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        getSystemService(NotificationManager::class.java).notify(DetectBg.ID_RESULT, n)
    }

    override fun onDestroy() {
        scope.cancel()
        DetectBg.busy = false
        super.onDestroy()
    }
}
