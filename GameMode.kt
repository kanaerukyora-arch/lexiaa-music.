package com.lexiaa.music

import android.app.AppOpsManager
import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Telephony
import android.telecom.TelecomManager
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

data class GameApp(val name: String, val pkgs: List<String>)
class ModeInfo(val emoji: String, val label: String, val color: String, val desc: String, val queries: List<String>, val seeds: List<String> = emptyList())

/** Daftar game, mode musik, dan helper izin untuk Mode Game. */
object GameMode {
    const val KEY_ON = "gm_on"
    const val KEY_GAMES = "gm_games"
    const val KEY_REPEAT = "gm_repeat" // true = repeat ALL dinyalakan oleh Mode Game (bukan pilihan lu)
    const val KEY_MIX = "gm_mix" // true = musik boleh jalan bareng suara game (nggak rebutan audio focus)
    const val KEY_HUD = "gm_hud" // true = tampilkan overlay kecil FPS / ping / suhu selama main (default nyala)
    const val KEY_AUTOBOOST = "gm_autoboost" // true = booster jalan otomatis pas game kebuka (default nyala)

    val games = listOf(
        GameApp("Mobile Legends", listOf("com.mobile.legends", "com.mobilelegends.hwag")),
        GameApp("Free Fire", listOf("com.dts.freefireth", "com.dts.freefiremax")),
        GameApp("PUBG Mobile", listOf("com.tencent.ig", "com.pubg.imobile")),
        GameApp("Honor of Kings", listOf("com.levelinfinite.sgameGlobal")),
        GameApp("Call of Duty Mobile", listOf("com.activision.callofduty.shooter")),
        GameApp("Genshin Impact", listOf("com.miHoYo.GenshinImpact")),
        GameApp("Roblox", listOf("com.roblox.client")),
    )

    val modes = listOf(
        ModeInfo("🔥", "Kompe", "#E5484D", "DJ & remix viral", listOf(
            "dj remix viral tiktok", "dj indo remix terbaru viral", "dj remix full bass tiktok", "dj tiktok viral jedag jedug"
        )),
        // Sad: judul pilihan dicari satu-satu (ambil hasil teratas), dicampur sedikit hasil pencarian umum
        ModeInfo("💔", "Sad", "#6E56CF", "Galau lagi tren", listOf(
            "lagu galau indo viral tiktok 2026", "lagu sedih indonesia viral tiktok", "lagu patah hati indo terpopuler"
        ), listOf(
            "Ku Tetap Menanti", "Duka Last Child", "Cinta Ini Membunuhku D'Masiv", "Dunia Yang Nanti",
            "Untungnya Hidup Harus Tetap Berjalan Bernadya", "Satu Bulan Bernadya", "Mangu Fourtwnty Charita Utami",
            "Monolog Pamungkas", "Sedih Tak Berujung Glenn Fredly", "Usai Tiara Andini"
        )),
        // Cool: lagu Inggris viral/tren TikTok
        ModeInfo("😎", "Cool", "#0090FF", "Barat viral", listOf(
            "english songs viral tiktok 2026", "trending english songs tiktok 2026", "tiktok viral english pop hits"
        ), listOf(
            "Die On This Hill Sienna Spiro", "Birds of a Feather Billie Eilish", "Espresso Sabrina Carpenter",
            "Die With A Smile Lady Gaga Bruno Mars", "APT. ROSE Bruno Mars", "Beautiful Things Benson Boone",
            "Golden HUNTR/X", "Ordinary Alex Warren", "Sailor Song Gigi Perez", "Manchild Sabrina Carpenter"
        )),
    )

    fun selected(ctx: Context): Set<String> =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getStringSet(KEY_GAMES, null) ?: setOf("Mobile Legends")

    fun watchedPackages(ctx: Context): Set<String> {
        val sel = selected(ctx)
        return games.filter { it.name in sel }.flatMap { it.pkgs }.toSet()
    }

    fun gameOf(ctx: Context, pkg: String?): String? {
        if (pkg == null) return null
        val sel = selected(ctx)
        return games.firstOrNull { it.name in sel && pkg in it.pkgs }?.name
    }

    @Suppress("DEPRECATION")
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun canOverlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    /** Nyalakan/matikan service pemantau sesuai saklar + izin. Aman dipanggil berkali-kali. */
    fun sync(ctx: Context) {
        val on = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)
        val i = Intent(ctx, GameModeService::class.java)
        if (on && hasUsageAccess(ctx) && canOverlay(ctx)) {
            try { ContextCompat.startForegroundService(ctx, i) } catch (e: Exception) { }
        } else {
            ctx.stopService(i)
        }
    }

    /**
     * Cari lagu sesuai mode lewat pencarian YouTube biasa (BUKAN YouTube Music).
     * Hasilnya diputar sebagai audio saja (video = false): hemat data, CPU, dan baterai selama main.
     * BLOCKING, panggil dari thread background.
     */
    private fun ytSearch(q: String): List<Song> =
        YtTube.search(q).first.map { it.toSong().copy(video = false) }

    fun songsFor(m: ModeInfo): List<Song> {
        val out = java.util.Collections.synchronizedList(ArrayList<Song>())
        val jobs = ArrayList<Thread>()
        fun job(block: () -> Unit) { jobs.add(Thread { try { block() } catch (e: Exception) { } }.also { it.start() }) }
        // judul pilihan: ambil 1 hasil teratas per judul (paralel biar cepat)
        m.seeds.shuffled().take(10).forEach { q ->
            job { out.addAll(ytSearch(q).filter { it.durationSec in 60..420 }.take(1)) }
        }
        // pelengkap: hasil pencarian umum
        m.queries.shuffled().take(if (m.seeds.isEmpty()) 3 else 2).forEach { q ->
            job { out.addAll(ytSearch(q).take(if (m.seeds.isEmpty()) 12 else 5)) }
        }
        jobs.forEach { it.join(25_000L) }
        return synchronized(out) { out.toList() }
            .filter { it.durationSec in 60..420 }.distinctBy { it.id }.shuffled().take(30)
    }
}

// ======================================================================= warna & ikon pop up

private val C_GOOD = Color.parseColor("#3DD68C")
private val C_WARN = Color.parseColor("#FFB454")
private val C_BAD = Color.parseColor("#FF6369")
private val MUTED = Color.parseColor("#A3AABF")
private val BLUE1 = Color.parseColor("#3E7BFF")
private val BLUE2 = Color.parseColor("#7A5CFF")
private val GREEN1 = Color.parseColor("#1FB97A")
private val GREEN2 = Color.parseColor("#2FD9A0")

/** Ikon vektor digambar manual (grid 24x24) biar tajam di semua ukuran layar dan nggak perlu file gambar. */
class GmIcon(ctx: Context, private val kind: Int) : View(ctx) {
    companion object {
        const val BOLT = 0; const val FLAME = 1; const val HEART = 2; const val SPARK = 3; const val GAUGE = 4
        const val SIGNAL = 5; const val TEMP = 6; const val CLOSE = 7; const val CHECK = 8; const val GAME = 9
    }

    var tint: Int = Color.WHITE
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rf = RectF()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        c.scale(s / 24f, s / 24f)
        p.color = tint
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.style = Paint.Style.FILL
        path.reset()
        when (kind) {
            BOLT -> {
                path.moveTo(13.5f, 2f); path.lineTo(5f, 13.5f); path.lineTo(11f, 13.5f)
                path.lineTo(10f, 22f); path.lineTo(19f, 10f); path.lineTo(13f, 10f); path.close()
                p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 1.4f
                c.drawPath(path, p)
            }
            FLAME -> {
                path.moveTo(12f, 2.5f)
                path.cubicTo(13f, 6f, 18f, 8.5f, 18f, 14.5f)
                path.cubicTo(18f, 18.5f, 15.3f, 21.5f, 12f, 21.5f)
                path.cubicTo(8.7f, 21.5f, 6f, 18.5f, 6f, 14.5f)
                path.cubicTo(6f, 12f, 7.3f, 10.3f, 8.5f, 9f)
                path.cubicTo(8.7f, 10.8f, 9.6f, 11.8f, 10.6f, 12f)
                path.cubicTo(10.2f, 8.5f, 10.8f, 5f, 12f, 2.5f)
                path.close()
                p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 1.2f
                c.drawPath(path, p)
                p.style = Paint.Style.FILL; p.color = Color.argb(95, 255, 255, 255)
                c.drawCircle(12f, 16.4f, 2.7f, p)
            }
            HEART -> {
                path.moveTo(12f, 21.35f); path.lineTo(10.55f, 20.03f)
                path.cubicTo(5.4f, 15.36f, 2f, 12.28f, 2f, 8.5f)
                path.cubicTo(2f, 5.42f, 4.42f, 3f, 7.5f, 3f)
                path.cubicTo(9.24f, 3f, 10.91f, 3.81f, 12f, 5.09f)
                path.cubicTo(13.09f, 3.81f, 14.76f, 3f, 16.5f, 3f)
                path.cubicTo(19.58f, 3f, 22f, 5.42f, 22f, 8.5f)
                path.cubicTo(22f, 12.28f, 18.6f, 15.36f, 13.45f, 20.03f)
                path.close()
                c.drawPath(path, p)
            }
            SPARK -> {
                path.moveTo(12f, 2f); path.quadTo(13f, 11f, 22f, 12f)
                path.quadTo(13f, 13f, 12f, 22f); path.quadTo(11f, 13f, 2f, 12f)
                path.quadTo(11f, 11f, 12f, 2f); path.close()
                p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 1.2f
                c.drawPath(path, p)
            }
            GAUGE -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.3f
                rf.set(3f, 4f, 21f, 22f)
                c.drawArc(rf, 150f, 240f, false, p)
                c.drawLine(12f, 13f, 16.5f, 8.5f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 13f, 1.9f, p)
            }
            SIGNAL -> {
                for (i in 0..3) {
                    val l = 3.5f + 5f * i
                    val h = 5f + 4f * i
                    rf.set(l, 20f - h, l + 3f, 20f)
                    c.drawRoundRect(rf, 1.2f, 1.2f, p)
                }
            }
            TEMP -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.9f
                rf.set(9.6f, 2.5f, 14.4f, 15f)
                c.drawRoundRect(rf, 2.4f, 2.4f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 17.6f, 3.7f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2f
                c.drawLine(12f, 8f, 12f, 16f, p)
            }
            CLOSE -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f
                c.drawLine(6f, 6f, 18f, 18f, p); c.drawLine(18f, 6f, 6f, 18f, p)
            }
            CHECK -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.9f
                path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f)
                c.drawPath(path, p)
            }
            GAME -> {
                rf.set(2f, 7f, 22f, 18f)
                c.drawRoundRect(rf, 5.5f, 5.5f, p)
                p.color = Color.parseColor("#0E1320")
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f
                c.drawLine(5.7f, 12.5f, 9.7f, 12.5f, p); c.drawLine(7.7f, 10.5f, 7.7f, 14.5f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(15.5f, 11.6f, 1.25f, p); c.drawCircle(18.2f, 13.8f, 1.25f, p)
            }
        }
        c.restore()
    }
}

// ======================================================================= booster

class BoostResult(val targeted: Int, val freedMb: Long, val availMb: Long)

/**
 * Booster yang beneran kerja (tanpa root): nutup proses app di latar lewat killBackgroundProcesses()
 * supaya RAM dan CPU kepake game, lalu ukur RAM kosong sebelum dan sesudah.
 */
object GameBooster {
    fun availMb(ctx: Context): Long {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem / 1048576L
    }

    fun fmtMem(mb: Long): String =
        if (mb >= 1024L) String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0) else "$mb MB"

    /** App yang JANGAN disentuh: sistem, launcher, keyboard, telepon, SMS, dan app ini sendiri. */
    private fun protectedPkgs(ctx: Context): Set<String> {
        val s = HashSet<String>()
        s.add(ctx.packageName)
        s.addAll(listOf("android", "com.android.systemui", "com.android.phone", "com.google.android.gms",
            "com.google.android.gsf", "com.android.providers.telephony", "com.android.settings"))
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager.resolveActivity(home, 0)?.activityInfo?.packageName?.let { s.add(it) }
        } catch (e: Exception) { }
        try {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.forEach { s.add(it.packageName) }
        } catch (e: Exception) { }
        try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.defaultDialerPackage?.let { s.add(it) }
        } catch (e: Exception) { }
        try { Telephony.Sms.getDefaultSmsPackage(ctx)?.let { s.add(it) } } catch (e: Exception) { }
        return s
    }

    /** BLOCKING (~1,5 dtk). Panggil dari thread background. */
    fun boost(ctx: Context, gamePkgs: List<String>): BoostResult {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val before = availMb(ctx)
        val skip = protectedPkgs(ctx) + gamePkgs
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pkgs = ctx.packageManager.queryIntentActivities(q, 0)
            .map { it.activityInfo.packageName }.distinct().filter { it !in skip }
        var n = 0
        for (p in pkgs) {
            try { am.killBackgroundProcesses(p); n++ } catch (e: Exception) { }
        }
        try { Thread.sleep(1500L) } catch (e: InterruptedException) { }
        val after = availMb(ctx)
        return BoostResult(n, (after - before).coerceAtLeast(0L), after)
    }
}

private class Stat(val box: LinearLayout, val value: TextView, val label: TextView, val icon: GmIcon)
private class PopupStats(val fps: Stat, val ping: Stat, val temp: Stat)
private class HudViews(val fps: TextView, val ping: TextView, val temp: TextView)

/**
 * Pemantau game. Cek tiap 1,5 dtk lewat UsageStats: game pilihan lu kebuka -> pop up (booster FPS + pilih mode musik).
 * Selama main, overlay kecil nampilin FPS / ping / suhu. Sesi game selesai kalau game benar-benar ditutup
 * (di-swipe dari riwayat HP) -> musik mode berhenti, overlay hilang, kunci Wi-Fi dilepas.
 */
class GameModeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var future: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private var running = false

    private val alive = HashMap<String, HashSet<String>>()   // paket -> activity yang masih hidup
    private var curGame: String? = null                      // game yang lagi di layar depan
    private val leftAt = HashMap<String, Long>()             // kapan game terakhir ditinggal (pindah ke app lain)
    private var modeGame: String? = null                     // game yang memulai musik mode
    private var missingSince = 0L
    private val modeIds = HashSet<String>()
    private var startedByMode = false
    private var pausedByLeave = false                        // musik mode di-pause karena lu pindah ke app non-game
    private var fgPkg: String? = null
    private var lastQuery = 0L

    // sesi main (terpisah dari musik)
    private var sessionGame: String? = null
    private var sessEnd = 0L
    private var wifiLock: WifiManager.WifiLock? = null
    private var boosting = false
    private var lastBoost: BoostResult? = null

    // UI
    private var overlay: FrameLayout? = null
    private var popupCard: View? = null
    private var popupGame: String? = null
    private var popupStats: PopupStats? = null
    private var boostUi: BoostUi? = null
    private var warnTv: TextView? = null
    private var liveAnim: ObjectAnimator? = null
    private var hud: View? = null
    private var hudViews: HudViews? = null
    private var hudAnim: ObjectAnimator? = null

    // telemetri
    private var frames = 0
    private var lastTickAt = 0L
    private var ticking = false
    private var tickCount = 0
    private var fpsNow = -1
    private var pingNow = -1
    private var pingBusy = false
    private val pings = ArrayList<Int>()
    private var tempC = -1f
    private var netText = ""
    private var kfpsBad = false

    private val drawCounter = ViewTreeObserver.OnDrawListener { frames++ }
    private val dismiss = Runnable { removeOverlay(true) }
    private val loop = object : Runnable {
        override fun run() {
            try { poll() } catch (e: Exception) { }
            if (running) main.postDelayed(this, 1500)
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            try { onTick() } catch (e: Exception) { }
            if (ticking) main.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener({
            try { player = f.get() } catch (e: Exception) { }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (!running) { running = true; main.post(loop) }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // HP diputar (game biasanya landscape): susun ulang pop up / overlay sesuai orientasi baru
        val g = popupGame
        if (overlay != null && g != null) { removeOverlay(false); showPopup(g, false) }
        else if (hud != null) { removeHud(); showHud() }
    }

    override fun onDestroy() {
        running = false
        ticking = false
        main.removeCallbacksAndMessages(null)
        removeOverlay(false)
        removeHud()
        releaseWifi()
        prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
        future?.let { MediaController.releaseFuture(it) }
        future = null; player = null
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun wm() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private fun startFg() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("gamemode", "Mode Game", NotificationManager.IMPORTANCE_MIN))
        }
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "gamemode")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Mode Game aktif")
            .setContentText("Lexiaa Music siap nge-boost & nawarin musik pas lu buka game")
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        ServiceCompat.startForeground(
            this, 71, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    // ---------- deteksi game ----------
    private fun poll() {
        val watched = GameMode.watchedPackages(this)
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = if (lastQuery == 0L) now - 6 * 3600_000L else lastQuery - 2000L
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val cls = e.className ?: ""
            when (e.eventType) {
                1 -> { // ACTIVITY_RESUMED: layar depan berganti
                    fgPkg = pkg
                    if (pkg in watched) alive.getOrPut(pkg) { HashSet() }.add(cls)
                }
                24 -> { // ACTIVITY_DESTROYED: activity ditutup (termasuk di-swipe dari riwayat)
                    alive[pkg]?.let { set -> set.remove(cls); if (set.isEmpty()) alive.remove(pkg) }
                }
            }
        }
        lastQuery = now

        // Pop up muncul TIAP game dibuka / dibuka lagi setelah ditinggal >= 5 dtk (login ulang, buka lagi, balik dari app lain).
        // Pindah sebentar < 5 dtk (misal tarik notifikasi / ganti activity di dalam game) nggak dianggap buka baru.
        val fg = GameMode.gameOf(this, fgPkg)
        if (fg != curGame) {
            curGame?.let { leftAt[it] = now }
            curGame = fg
            if (fg != null) {
                sessionGame = fg
                sessEnd = 0L
                val left = leftAt.remove(fg)
                if (left == null || now - left >= 5000L) showPopup(fg, true) else showHud()
            } else {
                removeHud() // pindah ke app lain: overlay ikut sembunyi
            }
        }

        // Musik Mode Game cuma boleh "numpang bareng" suara game selama game lagi di layar.
        // Pindah ke app lain (TikTok, YouTube, video, dll): mode numpang dimatiin + musik di-pause, balik ke game: lanjut lagi.
        val pm = player
        if (startedByMode && pm != null) {
            val inGame = fg != null
            val inOurApp = fgPkg == packageName
            if (inGame) {
                if (!prefs().getBoolean(GameMode.KEY_MIX, false)) prefs().edit().putBoolean(GameMode.KEY_MIX, true).apply()
                if (pausedByLeave) { pausedByLeave = false; pm.play() }
            } else if (!inOurApp) {
                if (prefs().getBoolean(GameMode.KEY_MIX, false)) prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
                if (pm.isPlaying || pm.playWhenReady) { pausedByLeave = true; pm.pause() }
            }
        }

        // Sesi main selesai: game benar-benar ditutup -> lepas kunci Wi-Fi + overlay
        val sg = sessionGame
        if (sg != null) {
            val g = GameMode.games.firstOrNull { it.name == sg }
            val open = g != null && g.pkgs.any { alive.containsKey(it) }
            if (open) sessEnd = 0L
            else {
                if (sessEnd == 0L) sessEnd = now
                if (now - sessEnd >= 4000L) endSession()
            }
        }

        // Best-effort: game yang memulai musik mode sudah ditutup (di-swipe dari riwayat) -> musik berhenti
        val mg = modeGame
        if (mg != null && startedByMode) {
            val g = GameMode.games.firstOrNull { it.name == mg }
            val open = g != null && g.pkgs.any { alive.containsKey(it) }
            if (open) missingSince = 0L
            else {
                if (missingSince == 0L) missingSince = now
                if (now - missingSince >= 4000L) stopModeMusic()
            }
        }
    }

    private fun endSession() {
        sessionGame = null
        sessEnd = 0L
        lastBoost = null
        releaseWifi()
        removeHud()
    }

    private fun stopModeMusic() {
        removeOverlay()
        val p = player
        if (startedByMode && p != null) {
            val id = p.currentMediaItem?.mediaId
            if (id == null || id in modeIds) { // jangan matiin musik yang lu putar sendiri
                p.pause(); p.clearMediaItems()
            }
            p.repeatMode = Player.REPEAT_MODE_OFF // repeat dari Mode Game selalu dibalikin, apa pun lagunya
        }
        prefs().edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
        startedByMode = false
        pausedByLeave = false
        modeGame = null
        missingSince = 0L
        modeIds.clear()
        prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
    }

    // ---------- booster ----------
    @Suppress("DEPRECATION")
    private fun holdWifi() {
        try {
            if (wifiLock?.isHeld == true) return
            val w = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            val l = w.createWifiLock(mode, "lexiaa:gamemode")
            l.setReferenceCounted(false)
            l.acquire()
            wifiLock = l
        } catch (e: Exception) { }
    }

    private fun releaseWifi() {
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (e: Exception) { }
        wifiLock = null
    }

    private fun runBoost() {
        if (boosting) return
        boosting = true
        boostUi?.busy()
        val game = sessionGame ?: popupGame
        val pkgs = GameMode.games.firstOrNull { it.name == game }?.pkgs ?: emptyList()
        holdWifi()
        if (overlay != null) { main.removeCallbacks(dismiss); main.postDelayed(dismiss, 20_000L) }
        Thread {
            val r = try { GameBooster.boost(applicationContext, pkgs) } catch (e: Exception) { null }
            main.post {
                boosting = false
                if (r != null) { lastBoost = r; boostUi?.done(r, true) } else boostUi?.idle()
            }
        }.start()
    }

    // ---------- telemetri: FPS, ping, suhu ----------
    private fun startTicking() {
        if (ticking) return
        ticking = true
        frames = 0
        lastTickAt = SystemClock.elapsedRealtime()
        main.postDelayed(tick, 1000)
    }

    private fun stopTickingIfIdle() {
        if (overlay == null && hud == null) { ticking = false; main.removeCallbacks(tick) }
    }

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()
        val dt = (now - lastTickAt).coerceAtLeast(1L)
        lastTickAt = now
        val measured = (frames * 1000f / dt + 0.5f).toInt()
        frames = 0
        // Sumber utama: penghitung frame kernel (kalau HP ngizinin baca). Kalau nggak, hitung frame yang beneran
        // digambar overlay ini; kalau GPU lagi mentok, angka ini ikut turun.
        fpsNow = (if (kfpsBad) null else readKernelFps()) ?: measured
        tickCount++
        if (tickCount % 2 == 1) probePing()
        tempC = batteryTemp()
        netText = netLabel()
        render()
    }

    private fun readKernelFps(): Int? {
        return try {
            val txt = java.io.File("/sys/class/graphics/fb0/measured_fps").readText()
            val m = Regex("(\\d+(?:\\.\\d+)?)").find(txt)
            val v = m?.value?.toFloat()?.toInt() ?: -1
            if (v in 1..240) v else { kfpsBad = true; null }
        } catch (e: Exception) { kfpsBad = true; null }
    }

    private fun probePing() {
        if (pingBusy) return
        pingBusy = true
        Thread {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) } catch (e: Exception) { }
            val ms = tcpPing()
            main.post {
                pingBusy = false
                if (ms >= 0) {
                    pings.add(ms)
                    if (pings.size > 4) pings.removeAt(0)
                    pingNow = pings.average().toInt()
                } else { pings.clear(); pingNow = -1 }
            }
        }.start()
    }

    private fun tcpPing(): Int {
        val targets = listOf("1.1.1.1" to 443, "8.8.8.8" to 53)
        for (t in targets) {
            try {
                java.net.Socket().use { s ->
                    val t0 = System.nanoTime()
                    s.connect(java.net.InetSocketAddress(t.first, t.second), 1500)
                    return ((System.nanoTime() - t0) / 1_000_000L).toInt()
                }
            } catch (e: Exception) { }
        }
        return -1
    }

    private fun batteryTemp(): Float {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (t > 0) t / 10f else -1f
    }

    private fun netLabel(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val nc = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Offline"
            val base = when {
                nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
                nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "LAN"
                else -> "Online"
            }
            val ss = if (Build.VERSION.SDK_INT >= 29) nc.signalStrength else Int.MIN_VALUE
            if (ss != Int.MIN_VALUE && ss < 0) "$base ${ss}dBm" else base
        } catch (e: Exception) { "" }
    }

    private fun warnText(): String? {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (Build.VERSION.SDK_INT >= 29 && pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
            return "HP lagi panas, sistem bisa nurunin FPS otomatis. Istirahat bentar."
        if (pm.isPowerSaveMode) return "Hemat baterai lagi nyala, matiin biar FPS maksimal."
        if (netText == "Offline") return "Nggak ada koneksi internet."
        return null
    }

    private fun setVal(tv: TextView, num: String, unit: String, color: Int) {
        val sp = SpannableString(num + unit)
        if (unit.isNotEmpty()) sp.setSpan(RelativeSizeSpan(0.55f), num.length, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        tv.text = sp
        tv.setTextColor(color)
    }

    private fun render() {
        val fpsTxt = if (fpsNow < 0) "--" else fpsNow.toString()
        val fpsCol = if (fpsNow < 0) Color.WHITE else if (fpsNow >= 50) C_GOOD else if (fpsNow >= 30) C_WARN else C_BAD
        val pingTxt = if (pingNow < 0) "--" else pingNow.toString()
        val pingCol = if (pingNow < 0) Color.WHITE else if (pingNow < 60) C_GOOD else if (pingNow < 120) C_WARN else C_BAD
        val tTxt = if (tempC < 0f) "--" else tempC.toInt().toString()
        val tCol = if (tempC < 0f) Color.WHITE else if (tempC < 38f) C_GOOD else if (tempC < 42f) C_WARN else C_BAD

        popupStats?.let { s ->
            setVal(s.fps.value, fpsTxt, "", fpsCol)
            setVal(s.ping.value, pingTxt, if (pingNow < 0) "" else " ms", pingCol)
            setVal(s.temp.value, tTxt, if (tempC < 0f) "" else "°C", tCol)
            s.ping.label.text = if (netText.isEmpty()) "PING" else "PING · $netText"
            s.fps.icon.tint = fpsCol; s.ping.icon.tint = pingCol; s.temp.icon.tint = tCol
        }
        hudViews?.let { h ->
            h.fps.text = "$fpsTxt FPS"; h.fps.setTextColor(fpsCol)
            h.ping.text = if (pingNow < 0) "-- ms" else "$pingNow ms"; h.ping.setTextColor(pingCol)
            h.temp.text = if (tempC < 0f) "--°" else "$tTxt°"; h.temp.setTextColor(tCol)
        }
        warnTv?.let { w ->
            val m = warnText()
            if (m == null) w.visibility = View.GONE else { w.text = m; w.visibility = View.VISIBLE }
        }
        if (!boosting && boostUi != null && lastBoost == null) boostUi?.idle()
    }

    // ---------- helper tampilan ----------
    private fun glass(r: Int, base: Int, hi: Int, lo: Int, stroke: Int): Drawable {
        val b = GradientDrawable().apply { setColor(base); cornerRadius = dp(r).toFloat() }
        val s = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(hi, lo)).apply {
            cornerRadius = dp(r).toFloat(); setStroke(dp(1), stroke)
        }
        return LayerDrawable(arrayOf(b, s))
    }

    /** Pop up: kartu bisa digeser (tahan di area kosong kartu, tombol di dalamnya tetap bisa ditekan). Mentok di tepi layar. */
    private fun makeCardDraggable(card: View) {
        var sx = 0f; var sy = 0f; var tx0 = 0f; var ty0 = 0f
        card.setOnTouchListener { v, ev ->
            val parent = v.parent as? View ?: return@setOnTouchListener false
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    sx = ev.rawX; sy = ev.rawY; tx0 = v.translationX; ty0 = v.translationY
                    main.removeCallbacks(dismiss); main.postDelayed(dismiss, 20_000L) // lagi disentuh: jangan ketutup sendiri
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val nx = (tx0 + ev.rawX - sx).coerceIn(-v.left.toFloat(), (parent.width - v.right).toFloat().coerceAtLeast(-v.left.toFloat()))
                    val ny = (ty0 + ev.rawY - sy).coerceIn(-v.top.toFloat(), (parent.height - v.bottom).toFloat().coerceAtLeast(-v.top.toFloat()))
                    v.translationX = nx; v.translationY = ny
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    /** Overlay kecil FPS / ping: bisa digeser ke mana aja, posisinya diingat. Tap biasa = buka pop up. */
    private fun makeHudDraggable(row: View, lp: WindowManager.LayoutParams) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        row.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    sx = ev.rawX; sy = ev.rawY; ox = lp.x; oy = lp.y; moved = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - sx; val dy = ev.rawY - sy
                    if (!moved && kotlin.math.hypot(dx, dy) > slop) moved = true
                    if (moved) {
                        val dm = resources.displayMetrics
                        lp.x = (ox + dx).toInt().coerceIn(0, (dm.widthPixels - v.width).coerceAtLeast(0))
                        lp.y = (oy + dy).toInt().coerceIn(0, (dm.heightPixels - v.height).coerceAtLeast(0))
                        try { wm().updateViewLayout(v, lp) } catch (e: Exception) { }
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (moved) prefs().edit().putInt("gm_hud_x", lp.x).putInt("gm_hud_y", lp.y).apply()
                    else v.performClick()
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> { v.animate().scaleX(1f).scaleY(1f).setDuration(140).start(); true }
                else -> false
            }
        }
    }

    // efek tekan: mengecil dikit, balik pas dilepas
    private fun View.pressFx(scale: Float = 0.96f) {
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    private fun enter(v: View, delay: Long) {
        v.alpha = 0f
        v.translationY = dp(14).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(340)
            .setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    private fun mix(a: Int, b: Int, f: Float): Int = ArgbEvaluator().evaluate(f, a, b) as Int

    private fun circle(color: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    /** Tombol booster: biru (siap) -> pulsa (jalan) -> hijau (selesai). */
    private inner class BoostUi(
        val box: LinearLayout, val bg: GradientDrawable, val title: TextView, val sub: TextView,
        val wrap: FrameLayout, val bolt: GmIcon, val check: GmIcon
    ) {
        private var pulse: ObjectAnimator? = null
        private var cur = intArrayOf(BLUE1, BLUE2)
        private var countAnim: ValueAnimator? = null

        private fun tint(to: IntArray, animate: Boolean) {
            val from = cur
            cur = to
            if (!animate) { bg.setColors(to); return }
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380
                addUpdateListener { a ->
                    val f = a.animatedFraction
                    bg.setColors(intArrayOf(mix(from[0], to[0], f), mix(from[1], to[1], f)))
                }
                start()
            }
        }

        fun idle() {
            pulse?.cancel(); countAnim?.cancel()
            title.text = "Boost FPS"
            sub.text = "RAM kosong ${GameBooster.fmtMem(GameBooster.availMb(this@GameModeService))} · tap buat bersihin"
            if (cur[0] != BLUE1) tint(intArrayOf(BLUE1, BLUE2), true)
            bolt.alpha = 1f; bolt.scaleX = 1f; bolt.scaleY = 1f; check.alpha = 0f
        }

        fun busy() {
            countAnim?.cancel()
            title.text = "Mengoptimalkan…"
            sub.text = "Nutup app di latar & ngunci jaringan cepat"
            tint(intArrayOf(BLUE1, BLUE2), true)
            check.animate().alpha(0f).setDuration(150).start()
            bolt.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start()
            pulse?.cancel()
            pulse = ObjectAnimator.ofPropertyValuesHolder(
                wrap, PropertyValuesHolder.ofFloat("scaleX", 1f, 1.18f), PropertyValuesHolder.ofFloat("scaleY", 1f, 1.18f)
            ).apply {
                duration = 520; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator(); start()
            }
        }

        fun done(r: BoostResult, animate: Boolean) {
            pulse?.cancel(); countAnim?.cancel()
            wrap.scaleX = 1f; wrap.scaleY = 1f
            title.text = "Boost selesai"
            tint(intArrayOf(GREEN1, GREEN2), animate)
            val tail = "${r.targeted} app dibersihin · kosong ${GameBooster.fmtMem(r.availMb)}"
            if (animate) {
                bolt.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(180).start()
                check.scaleX = 0.5f; check.scaleY = 0.5f
                check.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(OvershootInterpolator(2f)).start()
            } else {
                bolt.alpha = 0f; check.alpha = 1f; check.scaleX = 1f; check.scaleY = 1f
            }
            if (r.freedMb <= 0L) { sub.text = "RAM udah lega · $tail"; return }
            if (!animate) { sub.text = "+${r.freedMb} MB lega · $tail"; return }
            countAnim = ValueAnimator.ofInt(0, r.freedMb.toInt()).apply {
                duration = 750
                addUpdateListener { a -> sub.text = "+${a.animatedValue} MB lega · $tail" }
                start()
            }
        }
    }

    // ---------- pop up ----------
    private fun showPopup(game: String, first: Boolean, autoBoost: Boolean = true) {
        if (!Settings.canDrawOverlays(this)) return
        removeHud()
        removeOverlay(false)
        popupGame = game
        if (first && autoBoost && !boosting) lastBoost = null
        val ctx: Context = this
        val dm = resources.displayMetrics
        val land = dm.widthPixels > dm.heightPixels
        val w = wm()

        // blur latar (Android 12+) cuma di HP yang ngizinin; sisanya pakai gelapan halus
        var blur = false
        if (Build.VERSION.SDK_INT >= 31) { try { blur = w.isCrossWindowBlurEnabled } catch (e: Exception) { } }

        val stagger = ArrayList<View>()
        val root = FrameLayout(ctx)
        root.setBackgroundColor(Color.argb(if (first) 0 else 160, 6, 9, 18))
        root.setOnClickListener { removeOverlay(true) }

        val card = LinearLayout(ctx).apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(16))
            background = glass(32, (if (blur) 0xB30C111D else 0xF00C111D).toInt(), 0x2EFFFFFF, 0x08FFFFFF, 0x33FFFFFF)
            isClickable = true // tap di dalam kartu jangan nutup pop up
        }

        // ---- header ----
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val badge = FrameLayout(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(BLUE1, BLUE2)).apply { shape = GradientDrawable.OVAL }
        }
        badge.addView(GmIcon(ctx, GmIcon.GAME), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        head.addView(badge, LinearLayout.LayoutParams(dp(48), dp(48)))
        val titles = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
        titles.addView(TextView(ctx).apply {
            text = "Mode Game"; setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
        })
        val sub = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(2), 0, 0) }
        val dot = View(ctx).apply { background = circle(C_GOOD) }
        sub.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)))
        sub.addView(TextView(ctx).apply { text = game; setTextColor(MUTED); textSize = 13f; setPadding(dp(7), 0, 0, 0) })
        titles.addView(sub)
        head.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val closeBtn = FrameLayout(ctx).apply {
            background = glass(17, 0x14FFFFFF, 0x1FFFFFFF, 0x08FFFFFF, 0x22FFFFFF)
            isClickable = true
            setOnClickListener { removeOverlay(true) }
            pressFx(0.9f)
        }
        closeBtn.addView(GmIcon(ctx, GmIcon.CLOSE).also { it.tint = MUTED }, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        head.addView(closeBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        stagger.add(head)

        // ---- statistik: FPS / ping / suhu ----
        fun chip(kind: Int, title: String): Stat {
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = glass(18, 0x14FFFFFF, 0x1FFFFFFF, 0x06FFFFFF, 0x1FFFFFFF)
            }
            val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val ic = GmIcon(ctx, kind)
            top.addView(ic, LinearLayout.LayoutParams(dp(15), dp(15)))
            val lb = TextView(ctx).apply {
                text = title; setTextColor(MUTED); textSize = 10.5f; letterSpacing = 0.08f
                typeface = Typeface.DEFAULT_BOLD; setPadding(dp(6), 0, 0, 0); maxLines = 1
            }
            top.addView(lb)
            box.addView(top)
            val v = TextView(ctx).apply {
                textSize = 24f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(6), 0, 0); fontFeatureSettings = "tnum"
            }
            setVal(v, "--", "", Color.WHITE)
            box.addView(v)
            return Stat(box, v, lb, ic)
        }
        val sFps = chip(GmIcon.GAUGE, "FPS")
        val sPing = chip(GmIcon.SIGNAL, "PING")
        val sTemp = chip(GmIcon.TEMP, "SUHU")
        val statsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(sFps, sPing, sTemp).forEachIndexed { i, s ->
            statsRow.addView(s.box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(if (i == 0) 0 else dp(4), 0, if (i == 2) 0 else dp(4), 0)
            })
        }
        stagger.add(statsRow)
        popupStats = PopupStats(sFps, sPing, sTemp)
        if (first) { fpsNow = -1; pingNow = -1; tempC = -1f }
        render()

        // ---- tombol booster ----
        val boostBg = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(BLUE1, BLUE2)).apply { cornerRadius = dp(22).toFloat() }
        val boostBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = boostBg
            isClickable = true
            pressFx(0.97f)
        }
        val wrap = FrameLayout(ctx).apply { background = circle(0x33FFFFFF) }
        val bolt = GmIcon(ctx, GmIcon.BOLT)
        val check = GmIcon(ctx, GmIcon.CHECK).also { it.alpha = 0f }
        wrap.addView(bolt, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        wrap.addView(check, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        boostBox.addView(wrap, LinearLayout.LayoutParams(dp(46), dp(46)))
        val bt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val bTitle = TextView(ctx).apply { setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD }
        val bSub = TextView(ctx).apply { setTextColor(Color.argb(215, 255, 255, 255)); textSize = 12f; setPadding(0, dp(2), 0, 0) }
        bt.addView(bTitle); bt.addView(bSub)
        boostBox.addView(bt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val ui = BoostUi(boostBox, boostBg, bTitle, bSub, wrap, bolt, check)
        boostUi = ui
        boostBox.setOnClickListener { runBoost() }
        stagger.add(boostBox)
        if (boosting) ui.busy() else { val lb = lastBoost; if (lb != null) ui.done(lb, false) else ui.idle() }

        val warn = TextView(ctx).apply {
            setTextColor(C_WARN); textSize = 12f; setPadding(dp(4), dp(10), dp(4), 0); visibility = View.GONE
        }
        warnTv = warn

        // ---- pilihan musik ----
        val modesLabel = TextView(ctx).apply {
            text = "PUTAR MUSIK"; setTextColor(MUTED); textSize = 11f; letterSpacing = 0.14f; typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, 0, dp(10))
        }
        fun modeIcon(m: ModeInfo) = when (m.label) { "Kompe" -> GmIcon.FLAME; "Sad" -> GmIcon.HEART; else -> GmIcon.SPARK }
        fun tile(m: ModeInfo, horizontal: Boolean): LinearLayout {
            val col = Color.parseColor(m.color)
            val rgb = col and 0xFFFFFF
            val t = LinearLayout(ctx).apply {
                orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = if (horizontal) Gravity.CENTER_VERTICAL else Gravity.START
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = glass(22, 0x12FFFFFF, (0x2C shl 24) or rgb, 0x08FFFFFF, (0x55 shl 24) or rgb)
                isClickable = true
                setOnClickListener { startMode(game, m) }
                pressFx(0.95f)
            }
            val ic = FrameLayout(ctx).apply { background = circle((0x33 shl 24) or rgb) }
            ic.addView(GmIcon(ctx, modeIcon(m)).also { it.tint = col }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            t.addView(ic, LinearLayout.LayoutParams(dp(44), dp(44)))
            val tx = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                if (horizontal) setPadding(dp(14), 0, 0, 0) else setPadding(0, dp(12), 0, 0)
            }
            tx.addView(TextView(ctx).apply { text = m.label; setTextColor(Color.WHITE); textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
            tx.addView(TextView(ctx).apply { text = m.desc; setTextColor(MUTED); textSize = 11.5f; setPadding(0, dp(2), 0, 0) })
            t.addView(tx)
            return t
        }
        val skip = TextView(ctx).apply {
            text = "Lewati"; setTextColor(MUTED); textSize = 13.5f; gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(8)); isClickable = true
            setOnClickListener { removeOverlay(true) }
        }

        if (land) {
            // landscape (kebanyakan game): kiri = status + booster, kanan = pilihan musik
            val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            left.addView(head)
            left.addView(statsRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            left.addView(boostBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            left.addView(warn)
            val div = View(ctx).apply { setBackgroundColor(0x1AFFFFFF) }
            val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            right.addView(modesLabel)
            val tiles = GameMode.modes.map { tile(it, true) }
            tiles.forEachIndexed { i, t ->
                right.addView(t, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(8) })
            }
            right.addView(skip)
            card.addView(left, LinearLayout.LayoutParams(0, -2, 1.1f))
            card.addView(div, LinearLayout.LayoutParams(dp(1), -1).apply { setMargins(dp(18), dp(4), dp(18), dp(8)) })
            card.addView(right, LinearLayout.LayoutParams(0, -2, 0.95f))
            stagger.add(modesLabel); stagger.addAll(tiles)
        } else {
            card.addView(head)
            card.addView(statsRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
            card.addView(boostBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            card.addView(warn)
            card.addView(modesLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val tiles = GameMode.modes.map { tile(it, false) }
            tiles.forEachIndexed { i, t ->
                row.addView(t, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(if (i == 0) 0 else dp(4), 0, if (i == tiles.lastIndex) 0 else dp(4), 0)
                })
            }
            card.addView(row)
            card.addView(skip, LinearLayout.LayoutParams(-1, -2))
            stagger.add(modesLabel); stagger.add(row)
        }
        stagger.add(skip)

        val cardW = if (land) minOf(dm.widthPixels - dp(48), dp(640)) else minOf(dm.widthPixels - dp(28), dp(440))
        root.addView(card, FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        makeCardDraggable(card)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (blur && Build.VERSION.SDK_INT >= 31) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = if (first) 0 else 24
        }
        try {
            w.addView(root, lp)
        } catch (e: Exception) { return }
        overlay = root
        popupCard = card
        try { root.viewTreeObserver.addOnDrawListener(drawCounter) } catch (e: Exception) { }
        liveAnim = ObjectAnimator.ofFloat(dot, "alpha", 0.3f, 1f).apply {
            duration = 900; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
        }
        startTicking()
        main.postDelayed(dismiss, 20_000L) // nggak dipilih 20 dtk = sama kayak Lewati

        if (first) {
            card.alpha = 0f; card.scaleX = 0.9f; card.scaleY = 0.9f; card.translationY = dp(24).toFloat()
            ValueAnimator.ofInt(0, 160).apply {
                duration = 320
                addUpdateListener { a -> root.setBackgroundColor(Color.argb(a.animatedValue as Int, 6, 9, 18)) }
                start()
            }
            if (blur && Build.VERSION.SDK_INT >= 31) {
                ValueAnimator.ofInt(0, 24).apply {
                    duration = 320
                    addUpdateListener { a ->
                        if (overlay === root) {
                            lp.blurBehindRadius = a.animatedValue as Int
                            try { w.updateViewLayout(root, lp) } catch (e: Exception) { }
                        }
                    }
                    start()
                }
            }
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(400)
                .setInterpolator(OvershootInterpolator(0.7f)).start()
            stagger.forEachIndexed { i, v -> enter(v, 110L + i * 55L) }
            // booster otomatis jalan begitu pop up kelihatan
            if (autoBoost && prefs().getBoolean(GameMode.KEY_AUTOBOOST, true)) {
                main.postDelayed({ if (overlay === root) runBoost() }, 650L)
            }
        }
    }

    private fun removeOverlay(animate: Boolean = true) {
        main.removeCallbacks(dismiss)
        val v = overlay
        val card = popupCard
        overlay = null; popupCard = null; popupStats = null; boostUi = null; warnTv = null; popupGame = null
        liveAnim?.cancel(); liveAnim = null
        if (v == null) { stopTickingIfIdle(); return }
        try { v.viewTreeObserver.removeOnDrawListener(drawCounter) } catch (e: Exception) { }
        val w = wm()
        fun kill() { try { w.removeView(v) } catch (e: Exception) { } }
        if (!animate) { kill(); stopTickingIfIdle(); return }
        card?.animate()?.scaleX(0.96f)?.scaleY(0.96f)?.translationY(dp(10).toFloat())?.setDuration(190)?.start()
        v.animate().alpha(0f).setDuration(210).withEndAction {
            kill()
            showHud() // lanjut main: overlay kecil FPS / ping
            stopTickingIfIdle()
        }.start()
    }

    // ---------- overlay kecil selama main ----------
    private fun showHud() {
        if (hud != null || overlay != null || curGame == null) return
        if (!prefs().getBoolean(GameMode.KEY_HUD, true) || !Settings.canDrawOverlays(this)) return
        val ctx: Context = this
        fun t(): TextView = TextView(ctx).apply {
            textSize = 11.5f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE); fontFeatureSettings = "tnum"; setPadding(dp(9), 0, 0, 0)
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(6), dp(12), dp(6))
            background = glass(14, 0xCC0B0F1A.toInt(), 0x22FFFFFF, 0x08FFFFFF, 0x26FFFFFF)
        }
        // tap overlay = buka lagi pop up (ganti mode musik / boost ulang); sentuhan di luar pill tetap tembus ke game
        row.isClickable = true
        row.setOnClickListener { val g = curGame ?: sessionGame; if (g != null) showPopup(g, true, false) }
        val dot = View(ctx).apply { background = circle(C_GOOD) }
        row.addView(dot, LinearLayout.LayoutParams(dp(6), dp(6)))
        val f = t(); val p = t(); val tm = t()
        row.addView(f); row.addView(p); row.addView(tm)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val dm0 = resources.displayMetrics
            x = prefs().getInt("gm_hud_x", dp(10)).coerceIn(0, (dm0.widthPixels - dp(60)).coerceAtLeast(0))
            y = prefs().getInt("gm_hud_y", dp(6)).coerceIn(0, (dm0.heightPixels - dp(40)).coerceAtLeast(0))
            alpha = 0.8f // <= 0,8 sesuai aturan sentuhan overlay Android 12+
        }
        makeHudDraggable(row, lp)
        try { wm().addView(row, lp) } catch (e: Exception) { return }
        hud = row
        hudViews = HudViews(f, p, tm)
        try { row.viewTreeObserver.addOnDrawListener(drawCounter) } catch (e: Exception) { }
        hudAnim = ObjectAnimator.ofFloat(dot, "alpha", 0.3f, 1f).apply {
            duration = 900; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
        }
        row.alpha = 0f
        row.animate().alpha(1f).setDuration(260).start()
        startTicking()
        render()
    }

    private fun removeHud() {
        val v = hud
        hud = null; hudViews = null
        hudAnim?.cancel(); hudAnim = null
        if (v != null) {
            try { v.viewTreeObserver.removeOnDrawListener(drawCounter) } catch (e: Exception) { }
            try { wm().removeView(v) } catch (e: Exception) { }
        }
        stopTickingIfIdle()
    }

    // ---------- putar musik ----------
    private fun startMode(game: String, m: ModeInfo) {
        removeOverlay()
        Toast.makeText(this, "Mode ${m.label}: nyari lagu…", Toast.LENGTH_SHORT).show()
        Thread {
            val songs = try { GameMode.songsFor(m) } catch (e: Exception) { emptyList() }
            main.post {
                val p = player
                if (songs.isEmpty() || p == null) {
                    Toast.makeText(this, "Gagal ambil lagu, cek internet", Toast.LENGTH_LONG).show()
                    return@post
                }
                modeIds.clear(); songs.forEach { modeIds.add(it.id) }
                prefs().edit().putBoolean(GameMode.KEY_MIX, true).apply()
                p.repeatMode = Player.REPEAT_MODE_OFF
                p.setMediaItems(songs.map { it.toItem() }, 0, 0L)
                p.shuffleModeEnabled = false
                // Repeat SELALU mati di Mode Game (Kompe/Sad/Cool): lagu jalan satu-satu dari daftar, nggak muter lagu yang sama.
                // Kalau daftar hampir habis, antrean diisi otomatis lagi oleh Smart Queue (maybeRefill di PlayerController).
                p.repeatMode = Player.REPEAT_MODE_OFF
                prefs().edit().putBoolean(GameMode.KEY_REPEAT, false).apply()
                p.prepare()
                p.play()
                startedByMode = true
                pausedByLeave = false
                modeGame = game
                missingSince = 0L
            }
        }.start()
    }
}
