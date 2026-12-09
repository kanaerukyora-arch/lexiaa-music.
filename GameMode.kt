package com.lexiaa.music

import android.app.AppOpsManager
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

    /** Ambil lagu sesuai mode dari pencarian YouTube Music. BLOCKING, panggil dari thread background. */
    fun songsFor(m: ModeInfo): List<Song> {
        val out = java.util.Collections.synchronizedList(ArrayList<Song>())
        val jobs = ArrayList<Thread>()
        fun job(block: () -> Unit) { jobs.add(Thread { try { block() } catch (e: Exception) { } }.also { it.start() }) }
        // judul pilihan: ambil 1 hasil teratas per judul (paralel biar cepat)
        m.seeds.shuffled().take(10).forEach { q ->
            job { out.addAll(Yt.search(q).filter { it.durationSec in 60..420 }.take(1)) }
        }
        // pelengkap: hasil pencarian umum
        m.queries.shuffled().take(if (m.seeds.isEmpty()) 3 else 2).forEach { q ->
            job { out.addAll(Yt.search(q).take(if (m.seeds.isEmpty()) 12 else 5)) }
        }
        jobs.forEach { it.join(25_000L) }
        return synchronized(out) { out.toList() }
            .filter { it.durationSec in 60..420 }.distinctBy { it.id }.shuffled().take(30)
    }
}

/**
 * Pemantau game. Cek tiap 1,5 dtk lewat UsageStats: game pilihan lu kebuka -> pop up pilih mode (sekali per sesi game).
 * Sesi game selesai kalau game benar-benar ditutup (di-swipe dari riwayat HP) -> musik mode otomatis berhenti.
 */
class GameModeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var future: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private var overlay: View? = null
    private var running = false

    private val alive = HashMap<String, HashSet<String>>()   // paket -> activity yang masih hidup
    private var curGame: String? = null                      // game yang lagi di layar depan
    private val leftAt = HashMap<String, Long>()             // kapan game terakhir ditinggal (pindah ke app lain)
    private var modeGame: String? = null                     // game yang memulai musik mode
    private var missingSince = 0L
    private val modeIds = HashSet<String>()
    private var startedByMode = false
    private var fgPkg: String? = null
    private var lastQuery = 0L

    private val dismiss = Runnable { removeOverlay() }
    private val loop = object : Runnable {
        override fun run() {
            try { poll() } catch (e: Exception) { }
            if (running) main.postDelayed(this, 1500)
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

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        removeOverlay()
        prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
        future?.let { MediaController.releaseFuture(it) }
        future = null; player = null
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun startFg() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("gamemode", "Mode Game", NotificationManager.IMPORTANCE_MIN))
        }
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "gamemode")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Mode Game aktif")
            .setContentText("Lexiaa Music siap nawarin musik pas lu buka game")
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
                val left = leftAt.remove(fg)
                if (left == null || now - left >= 5000L) showPopup(fg)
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
        modeGame = null
        missingSince = 0L
        modeIds.clear()
        prefs().edit().putBoolean(GameMode.KEY_MIX, false).apply()
    }

    // ---------- pop up ----------
    private fun showPopup(game: String) {
        if (!Settings.canDrawOverlays(this)) return
        removeOverlay()
        val ctx: Context = this
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        fun round(fill: String, r: Int, stroke: String? = null) = GradientDrawable().apply {
            setColor(Color.parseColor(fill)); cornerRadius = dp(r).toFloat()
            if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
        }
        // efek tekan: mengecil dikit, balik pas dilepas (sama kayak tombol di aplikasi)
        fun View.pressFx() {
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
                false
            }
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(12))
            background = round("#161B2B", 24, "#26FFFFFF")
            alpha = 0f; scaleX = 0.94f; scaleY = 0.94f
        }
        card.addView(TextView(ctx).apply {
            text = "Mau mode apa kali ini, Bree?"
            setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD
        })
        card.addView(TextView(ctx).apply {
            text = game
            setTextColor(Color.parseColor("#9AA0B0")); textSize = 12f
            setPadding(0, dp(3), 0, dp(16))
        })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        GameMode.modes.forEach { m ->
            val tile = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(14), dp(12), dp(14))
                background = round("#1B2133", 16, "#33" + m.color.removePrefix("#"))
                isClickable = true
                setOnClickListener { startMode(game, m) }
                pressFx()
            }
            tile.addView(View(ctx).apply { background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.parseColor(m.color))
            } }, LinearLayout.LayoutParams(dp(8), dp(8)))
            tile.addView(TextView(ctx).apply {
                text = m.label
                setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(10), 0, 0)
            })
            tile.addView(TextView(ctx).apply {
                text = m.desc
                setTextColor(Color.parseColor("#9AA0B0")); textSize = 11f
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        card.addView(row)
        card.addView(TextView(ctx).apply {
            text = "Lewati"
            setTextColor(Color.parseColor("#9AA0B0")); textSize = 13f; gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
            setOnClickListener { removeOverlay() }
        })

        val dm = resources.displayMetrics
        val lp = WindowManager.LayoutParams(
            minOf(dm.widthPixels - dp(32), dp(460)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(card, lp)
            overlay = card
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
            main.postDelayed(dismiss, 15_000L) // nggak dipilih 15 dtk = sama kayak Lewati
        } catch (e: Exception) { }
    }

    private fun removeOverlay() {
        main.removeCallbacks(dismiss)
        overlay?.let {
            try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (e: Exception) { }
        }
        overlay = null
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
                p.setMediaItems(songs.map { it.toItem() }, 0, 0L)
                p.shuffleModeEnabled = false
                p.repeatMode = Player.REPEAT_MODE_ALL
                prefs().edit().putBoolean(GameMode.KEY_REPEAT, true).apply()
                p.prepare()
                p.play()
                startedByMode = true
                modeGame = game
                missingSince = 0L
            }
        }.start()
    }
}
