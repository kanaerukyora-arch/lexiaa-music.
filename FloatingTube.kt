package com.lexiaa.music

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt

// =====================================================================================
//  MINI-PLAYER MELAYANG (Lexiaa Tube)
//  Video tetap kelihatan di jendela kecil di atas app lain (WA, game, home screen).
//  Pakai izin "Tampil di atas app lain" yang sudah ada. Hanya buat video Lexiaa Tube.
//  Jendela ini murni View biasa (bukan Compose), jadi nggak butuh Activity dan ringan.
// =====================================================================================

private const val KEY_FLOAT_X = "yt_float_x"
private const val KEY_FLOAT_Y = "yt_float_y"
private const val KEY_FLOAT_BIG = "yt_float_big" // dulu: ukuran kecil/besar (cuma dibaca sekali buat pindah ke KEY_FLOAT_W)
private const val KEY_FLOAT_W = "yt_float_w"     // lebar jendela (dp), bisa diatur bebas lewat pegangan di pojok bawah

private const val FLOAT_MIN_W = 176f   // dp, paling kecil
private const val FLOAT_DEF_W = 224f   // dp, bawaan
private const val FLOAT_BIG_W = 320f   // dp, ukuran "besar" waktu diketuk dua kali

private const val FLOAT_RED = 0xFFFF0033.toInt() // sama dengan warna aksen Lexiaa Tube

/** Ikon PiP (jendela kecil di dalam jendela). Dipakai tombol di halaman nonton dan di Pengaturan Tube. */
val PipIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "LexiaaPip", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
    )
        .addPath(
            pathData = addPathNodes("M6,4 H18 A2,2 0 0 1 20,6 V18 A2,2 0 0 1 18,20 H6 A2,2 0 0 1 4,18 V6 A2,2 0 0 1 6,4 Z"),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        )
        .addPath(
            pathData = addPathNodes("M12.5,12 H17 A1,1 0 0 1 18,13 V16 A1,1 0 0 1 17,17 H12.5 A1,1 0 0 1 11.5,16 V13 A1,1 0 0 1 12.5,12 Z"),
            fill = SolidColor(Color.Black)
        )
        .build()
}

object FloatingTube {
    private var host: Host? = null

    /** true selama jendela melayang lagi tampil */
    val showing: Boolean get() = host != null

    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

    /** Buka halaman izin "Tampil di atas app lain" untuk Lexiaa */
    fun askPermission(c: Context) {
        val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))
        if (c !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(i) }
    }

    /** Munculin jendela melayang. false kalau izin belum ada / pemutar belum siap. */
    fun show(c: Context, ctrl: PlayerController): Boolean {
        if (host != null) return true
        if (!canDraw(c) || ctrl.player == null) return false
        val h = Host(c.applicationContext, ctrl)
        if (!h.attach()) return false
        host = h
        return true
    }

    fun hide() {
        host?.detach()
        host = null
    }

    /**
     * Dipanggil saat app ke latar. Return true kalau jendela melayang sedang tampil (jadi gambar video jangan dimatikan).
     * Jendela cuma muncul kalau user menekan tombol PiP; keluar app tanpa itu = suara saja yang lanjut di latar.
     */
    fun onAppStop(c: Context): Boolean {
        val screenOn = c.getSystemService(PowerManager::class.java)?.isInteractive != false
        return screenOn && host != null
    }

    /** Dipanggil saat app balik ke depan. Return true kalau tadi jendela melayang sedang tampil (sekarang sudah ditutup). */
    fun onAppStart(): Boolean {
        val was = host != null
        hide()
        return was
    }
}

// ---------------------------------------------------------------------------------
//  Jendela melayang
// ---------------------------------------------------------------------------------

private class Host(private val app: Context, private val ctrl: PlayerController) {
    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = app.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var widthDp: Float = if (prefs.contains(KEY_FLOAT_W)) prefs.getFloat(KEY_FLOAT_W, FLOAT_DEF_W)
        else if (prefs.getBoolean(KEY_FLOAT_BIG, false)) FLOAT_BIG_W else FLOAT_DEF_W
    private var posX = 0f
    private var posY = 0f
    private var anim: ValueAnimator? = null
    private var controlsOn = true
    private var lastTouch = SystemClock.uptimeMillis()

    private fun px(v: Float): Int = (v * density).roundToInt()
    private fun screenW(): Int = app.resources.displayMetrics.widthPixels
    private fun screenH(): Int = app.resources.displayMetrics.heightPixels
    private fun minW(): Int = px(FLOAT_MIN_W)
    private fun winW(): Int = px(widthDp).coerceIn(minW(), maxOf(minW(), screenW() - px(24f)))
    private fun winH(): Int = winW() * 9 / 16

    private val lp = WindowManager.LayoutParams(
        winW(), winH(),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    // ---- tampilan ----
    private val root = DragFrame(
        app,
        whenDrag = { dx, dy -> dragBy(dx, dy) },
        whenDragEnd = { snapToEdge() },
        whenTap = { showControls(!controlsOn) },
        whenDoubleTap = { toggleSize() }
    )
    private val video = TextureView(app)
    private val controls = FrameLayout(app)
    private val btnPlay = IconView(app, Ico.PLAY)
    private val spinner = ProgressBar(app)
    private val track = View(app)
    private val fill = View(app)
    private val gripL = ResizeGrip(app, left = true, whenResize = { dx, dy -> resizeBy(dx, dy, true) }, whenEnd = { saveGeometry() })
    private val gripR = ResizeGrip(app, left = false, whenResize = { dx, dy -> resizeBy(dx, dy, false) }, whenEnd = { saveGeometry() })

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    handler.removeCallbacks(tick)
                    root.visibility = View.INVISIBLE
                    ctrl.setVideoEnabled(false) // layar mati: gambar berhenti diproses, suara lanjut
                }
                Intent.ACTION_USER_PRESENT -> {
                    root.visibility = View.VISIBLE
                    ctrl.setVideoEnabled(true)
                    handler.removeCallbacks(tick)
                    handler.post(tick)
                }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (ctrl.player == null || ctrl.current?.video != true) { FloatingTube.hide(); return }
            ctrl.tick()
            refresh()
            handler.postDelayed(this, 300)
        }
    }

    init {
        val radius = px(14f).toFloat()
        root.setBackgroundColor(AColor.BLACK)
        root.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        root.clipToOutline = true
        // garis tepi tipis biar jendela kelihatan jelas di atas latar gelap
        root.foreground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(AColor.TRANSPARENT)
            setStroke(px(1f).coerceAtLeast(1), 0x2EFFFFFF)
        }

        root.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        // lapisan kontrol (redup + tombol), muncul saat diketuk, hilang sendiri
        controls.setBackgroundColor(0x5C000000)
        root.addView(controls, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val prev = IconView(app, Ico.PREV).apply { setPadding(px(8f), px(8f), px(8f), px(8f)); pressFx() }
        val next = IconView(app, Ico.NEXT).apply { setPadding(px(8f), px(8f), px(8f), px(8f)); pressFx() }
        btnPlay.apply {
            setPadding(px(13f), px(13f), px(13f), px(13f))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            pressFx()
        }
        val row = LinearLayout(app).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(prev, LinearLayout.LayoutParams(px(40f), px(40f)))
        row.addView(btnPlay, LinearLayout.LayoutParams(px(50f), px(50f)).apply { setMargins(px(10f), 0, px(10f), 0) })
        row.addView(next, LinearLayout.LayoutParams(px(40f), px(40f)))
        controls.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        val expand = cornerButton(Ico.EXPAND)
        val close = cornerButton(Ico.CLOSE)
        val m = px(6f)
        controls.addView(expand, FrameLayout.LayoutParams(px(32f), px(32f), Gravity.TOP or Gravity.START).apply { setMargins(m, m, m, m) })
        controls.addView(close, FrameLayout.LayoutParams(px(32f), px(32f), Gravity.TOP or Gravity.END).apply { setMargins(m, m, m, m) })

        prev.setOnClickListener { touched(); ctrl.previous() }
        next.setOnClickListener { touched(); ctrl.next() }
        btnPlay.setOnClickListener { touched(); ctrl.toggle() }
        expand.setOnClickListener { openApp() }
        close.setOnClickListener {
            // tutup = jeda + tutup jendela (suara nggak jalan diam-diam tanpa jendela)
            if (ctrl.isPlaying) ctrl.toggle()
            FloatingTube.hide()
            ctrl.setVideoEnabled(false)
        }

        // loading
        spinner.isIndeterminate = true
        spinner.indeterminateTintList = ColorStateList.valueOf(AColor.WHITE)
        spinner.visibility = View.GONE
        root.addView(spinner, FrameLayout.LayoutParams(px(26f), px(26f), Gravity.CENTER))

        // garis progres tipis di bawah (selalu kelihatan)
        track.setBackgroundColor(0x40FFFFFF)
        root.addView(track, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(3f), Gravity.BOTTOM))
        fill.setBackgroundColor(FLOAT_RED)
        fill.pivotX = 0f
        fill.scaleX = 0f
        root.addView(fill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(3f), Gravity.BOTTOM))

        // pegangan ubah ukuran di pojok kiri & kanan bawah (selalu kelihatan): tarik buat memperbesar / memperkecil
        root.addView(gripL, FrameLayout.LayoutParams(px(40f), px(40f), Gravity.BOTTOM or Gravity.START))
        root.addView(gripR, FrameLayout.LayoutParams(px(40f), px(40f), Gravity.BOTTOM or Gravity.END))

        initPosition()
    }

    private fun cornerButton(icon: Ico): IconView = IconView(app, icon).apply {
        setPadding(px(8f), px(8f), px(8f), px(8f))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
        pressFx()
    }

    private fun View.pressFx() {
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    private fun touched() { lastTouch = SystemClock.uptimeMillis() }

    // ---- siklus hidup ----
    fun attach(): Boolean {
        return try {
            wm.addView(root, lp)
            ctrl.player?.setVideoTextureView(video)
            ctrl.setVideoEnabled(true)
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(app, screenRx, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            layoutVideo()
            root.alpha = 0f
            root.scaleX = 0.92f
            root.scaleY = 0.92f
            root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start()
            showControls(true)
            handler.post(tick)
            true
        } catch (e: Exception) {
            runCatching { wm.removeViewImmediate(root) }
            false
        }
    }

    fun detach() {
        handler.removeCallbacksAndMessages(null)
        anim?.cancel()
        runCatching { app.unregisterReceiver(screenRx) }
        runCatching { ctrl.player?.clearVideoTextureView(video) }
        runCatching { wm.removeViewImmediate(root) }
    }

    private fun openApp() {
        val i = Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { app.startActivity(i) } // jendela ditutup otomatis oleh halaman nonton begitu app muncul
    }

    // ---- isi ----
    private fun refresh() {
        btnPlay.icon = if (ctrl.isPlaying) Ico.PAUSE else Ico.PLAY
        spinner.visibility = if (ctrl.buffering && !controlsOn) View.VISIBLE else View.GONE
        val dur = ctrl.durationMs
        fill.scaleX = if (dur > 0) (ctrl.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
        layoutVideo()
        // kontrol hilang sendiri setelah 3 detik kalau video lagi jalan
        if (controlsOn && ctrl.isPlaying && SystemClock.uptimeMillis() - lastTouch > 3000) showControls(false)
    }

    /** Video diskalakan muat di jendela 16:9 (video tegak / 4:3 dapat bar hitam, nggak gepeng) */
    private fun layoutVideo() {
        val cw = lp.width
        val ch = lp.height
        val vs = ctrl.player?.videoSize
        val ratio = if (vs != null && vs.width > 0 && vs.height > 0) vs.width * vs.pixelWidthHeightRatio / vs.height else 16f / 9f
        var w = cw
        var h = (cw / ratio).toInt()
        if (h > ch) { h = ch; w = (ch * ratio).toInt() }
        val p = video.layoutParams as FrameLayout.LayoutParams
        if (p.width != w || p.height != h) { p.width = w; p.height = h; video.layoutParams = p }
    }

    private fun showControls(on: Boolean) {
        controlsOn = on
        touched()
        controls.animate().cancel()
        if (on) {
            controls.visibility = View.VISIBLE
            controls.animate().alpha(1f).setDuration(160).start()
        } else {
            controls.animate().alpha(0f).setDuration(200).withEndAction { if (!controlsOn) controls.visibility = View.GONE }.start()
        }
    }

    // ---- posisi & ukuran ----
    private fun initPosition() {
        val sx = prefs.getInt(KEY_FLOAT_X, Int.MIN_VALUE)
        val sy = prefs.getInt(KEY_FLOAT_Y, Int.MIN_VALUE)
        posX = if (sx == Int.MIN_VALUE) (screenW() - lp.width - px(12f)).toFloat() else sx.toFloat()
        posY = if (sy == Int.MIN_VALUE) (screenH() - lp.height - px(140f)).toFloat() else sy.toFloat()
        posX = clampX(posX)
        posY = clampY(posY)
        lp.x = posX.roundToInt()
        lp.y = posY.roundToInt()
    }

    private fun clampX(x: Float): Float = x.coerceIn(0f, (screenW() - lp.width).coerceAtLeast(0).toFloat())
    private fun clampY(y: Float): Float = y.coerceIn(0f, (screenH() - lp.height).coerceAtLeast(0).toFloat())

    private fun applyPosition() {
        lp.x = posX.roundToInt()
        lp.y = posY.roundToInt()
        runCatching { wm.updateViewLayout(root, lp) }
    }

    private fun dragBy(dx: Float, dy: Float) {
        anim?.cancel()
        posX = clampX(posX + dx)
        posY = clampY(posY + dy)
        applyPosition()
    }

    /** Lepas jari: jendela menempel ke tepi kiri / kanan terdekat */
    private fun snapToEdge() {
        val margin = px(10f).toFloat()
        val top = px(28f).toFloat()
        val bottom = maxOf(top, screenH() - lp.height - px(28f).toFloat())
        val toX = if (posX + lp.width / 2f < screenW() / 2f) margin else maxOf(margin, screenW() - lp.width - margin)
        val toY = posY.coerceIn(top, bottom)
        val fromX = posX
        val fromY = posY
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                posX = fromX + (toX - fromX) * f
                posY = fromY + (toY - fromY) * f
                applyPosition()
            }
            start()
        }
        prefs.edit().putInt(KEY_FLOAT_X, toX.roundToInt()).putInt(KEY_FLOAT_Y, toY.roundToInt()).apply()
    }

    /** Ketuk dua kali: lompat antara ukuran bawaan dan besar. Sisi kiri / kanan tempat jendela menempel dipertahankan. */
    private fun toggleSize() {
        val onRight = posX + lp.width / 2f >= screenW() / 2f
        val rightEdge = posX + lp.width
        widthDp = if (widthDp < (FLOAT_DEF_W + FLOAT_BIG_W) / 2f) FLOAT_BIG_W else FLOAT_DEF_W
        lp.width = winW()
        lp.height = winH()
        posX = clampX(if (onRight) rightEdge - lp.width else posX)
        posY = clampY(posY)
        applyPosition()
        layoutVideo()
        saveGeometry()
    }

    /**
     * Tarik pegangan pojok bawah. Rasio 16:9 dijaga; sisi yang berlawanan dengan pegangan diam di tempat
     * (tarik pegangan kanan = tepi kiri tetap, tarik pegangan kiri = tepi kanan tetap).
     */
    private fun resizeBy(dx: Float, dy: Float, fromLeft: Boolean) {
        anim?.cancel()
        val fromY = dy * 16f / 9f
        val horizontal = abs(dx) >= abs(fromY)
        val dw = when {
            horizontal && fromLeft -> -dx
            horizontal -> dx
            else -> fromY // tarik ke bawah = membesar, ke atas = mengecil
        }
        val oldW = lp.width
        val rightEdge = posX + oldW
        val space = if (fromLeft) rightEdge else screenW() - posX // ruang yang masih ada ke arah tarikan
        val hi = minOf(screenW() - px(24f).toFloat(), space).coerceAtLeast(minW().toFloat())
        val newW = (oldW + dw).coerceIn(minW().toFloat(), hi).roundToInt()
        if (newW == oldW) return
        lp.width = newW
        lp.height = newW * 9 / 16
        widthDp = newW / density
        posX = clampX(if (fromLeft) rightEdge - newW else posX)
        posY = clampY(posY)
        applyPosition()
        layoutVideo()
    }

    private fun saveGeometry() {
        prefs.edit()
            .putFloat(KEY_FLOAT_W, widthDp)
            .putInt(KEY_FLOAT_X, posX.roundToInt())
            .putInt(KEY_FLOAT_Y, posY.roundToInt())
            .apply()
    }
}

// ---------------------------------------------------------------------------------
//  Wadah yang bisa digeser: geser di mana saja = pindah jendela; ketuk = tampil/sembunyi kontrol
// ---------------------------------------------------------------------------------

private class DragFrame(
    ctx: Context,
    private val whenDrag: (Float, Float) -> Unit,
    private val whenDragEnd: () -> Unit,
    private val whenTap: () -> Unit,
    private val whenDoubleTap: () -> Unit
) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { whenTap(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { whenDoubleTap(); return true }
    })

    private fun movedFar(e: MotionEvent): Boolean = abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (!dragging && movedFar(e)) { dragging = true; lastX = e.rawX; lastY = e.rawY }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && movedFar(e)) { dragging = true; lastX = e.rawX; lastY = e.rawY }
                if (dragging) {
                    whenDrag(e.rawX - lastX, e.rawY - lastY)
                    lastX = e.rawX
                    lastY = e.rawY
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) { dragging = false; whenDragEnd() }
        }
        if (!dragging) gestures.onTouchEvent(e)
        return true
    }
}

// ---------------------------------------------------------------------------------
//  Pegangan ubah ukuran: tiga garis diagonal di pojok, di atas bulatan gelap tipis biar kelihatan di video terang maupun gelap
// ---------------------------------------------------------------------------------

private class ResizeGrip(
    ctx: Context,
    private val left: Boolean,
    private val whenResize: (Float, Float) -> Unit,
    private val whenEnd: () -> Unit
) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var lastX = 0f
    private var lastY = 0f
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59000000; style = Paint.Style.FILL }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6FFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * d
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(c: Canvas) {
        val r = 11f * d
        val cx = if (left) 17f * d else width - 17f * d
        val cy = height - 17f * d
        c.drawCircle(cx, cy, r, back)
        // tiga garis diagonal sejajar, makin ke pojok makin dekat
        val g = 2.6f * d
        for (k in -1..1) {
            if (left) {
                val x = cx - k * g
                val y = cy + k * g
                c.drawLine(x - g, y - g, x + g, y + g, ink)
            } else {
                val x = cx + k * g
                val y = cy + k * g
                c.drawLine(x - g, y + g, x + g, y - g, ink)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // jangan dianggap geser jendela
                lastX = e.rawX; lastY = e.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                whenResize(e.rawX - lastX, e.rawY - lastY)
                lastX = e.rawX; lastY = e.rawY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                whenEnd()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}

// ---------------------------------------------------------------------------------
//  Ikon digambar langsung di kanvas (bentuk bersih, sudut membulat, seragam semua)
// ---------------------------------------------------------------------------------

private enum class Ico { PLAY, PAUSE, NEXT, PREV, CLOSE, EXPAND }

private class IconView(ctx: Context, icon: Ico) : View(ctx) {
    var icon: Ico = icon
        set(value) { if (field != value) { field = value; invalidate() } }

    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AColor.WHITE
        style = Paint.Style.FILL_AND_STROKE // garis tipis ikut diisi biar ujung segitiga membulat
        strokeWidth = 1.6f
        strokeJoin = Paint.Join.ROUND
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AColor.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tmp = Path()
    private val box = RectF()

    init { isClickable = true }

    private fun bar(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        box.set(l, t, r, b)
        c.drawRoundRect(box, 0.9f, 0.9f, solid)
    }

    private fun triangle(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        tmp.reset()
        tmp.moveTo(x1, y1); tmp.lineTo(x2, y2); tmp.lineTo(x3, y3); tmp.close()
        c.drawPath(tmp, solid)
    }

    private fun corner(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        tmp.reset()
        tmp.moveTo(x1, y1); tmp.lineTo(x2, y2); tmp.lineTo(x3, y3)
        c.drawPath(tmp, line)
    }

    override fun onDraw(c: Canvas) {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        val s = minOf(w, h) / 24f
        if (s <= 0f) return
        c.save()
        c.translate(paddingLeft + (w - 24f * s) / 2f, paddingTop + (h - 24f * s) / 2f)
        c.scale(s, s)
        when (icon) {
            Ico.PLAY -> triangle(c, 8.5f, 5.5f, 8.5f, 18.5f, 18.5f, 12f)
            Ico.PAUSE -> { bar(c, 7f, 5.5f, 10.5f, 18.5f); bar(c, 13.5f, 5.5f, 17f, 18.5f) }
            Ico.NEXT -> { triangle(c, 6.5f, 6.5f, 6.5f, 17.5f, 14.5f, 12f); bar(c, 16.5f, 6.5f, 18.2f, 17.5f) }
            Ico.PREV -> { triangle(c, 17.5f, 6.5f, 17.5f, 17.5f, 9.5f, 12f); bar(c, 5.8f, 6.5f, 7.5f, 17.5f) }
            Ico.CLOSE -> { c.drawLine(7f, 7f, 17f, 17f, line); c.drawLine(17f, 7f, 7f, 17f, line) }
            Ico.EXPAND -> {
                c.drawLine(14.5f, 9.5f, 19.5f, 4.5f, line)
                corner(c, 14.5f, 4.5f, 19.5f, 4.5f, 19.5f, 9.5f)
                c.drawLine(9.5f, 14.5f, 4.5f, 19.5f, line)
                corner(c, 9.5f, 19.5f, 4.5f, 19.5f, 4.5f, 14.5f)
            }
        }
        c.restore()
    }
}
