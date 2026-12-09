package com.lexiaa.music

import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private val Muted = Color(0xFF9AA0B0)
private val CardShape = RoundedCornerShape(14.dp)
private const val KEY_NOTIFY_UPDATE = "notify_update"
private const val DEV_NAME = "EX Lexiaa"
private const val IG_HANDLE = "fathanmufadhil1"
private const val TT_HANDLE = "mufadhil4"

/** Cek pembaruan lewat GitHub Releases repo Lexiaa Music. */
object UpdateCheck {
    private const val REPO = "kanaerukyora-arch/lexiaa-music"
    private val client = OkHttpClient()

    sealed class Result {
        object NoRelease : Result()
        object Latest : Result()
        data class Newer(val tag: String, val url: String) : Result()
        data class Failed(val msg: String) : Result()
    }

    fun versionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.5"

    /** BLOCKING, panggil dari thread IO */
    fun check(current: String): Result {
        return try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LexiaaMusic")
                .build()
            client.newCall(req).execute().use { r ->
                if (r.code == 404) return Result.NoRelease
                if (!r.isSuccessful) return Result.Failed("HTTP ${r.code}")
                val j = JSONObject(r.body?.string() ?: "{}")
                val tag = j.optString("tag_name")
                val url = j.optString("html_url")
                if (tag.isBlank()) Result.NoRelease
                else if (isNewer(tag, current)) Result.Newer(tag, url) else Result.Latest
            }
        } catch (e: Exception) {
            Result.Failed(e.message ?: "nggak ada koneksi")
        }
    }

    private fun isNewer(tag: String, current: String): Boolean {
        val a = Regex("\\d+").findAll(tag).map { it.value.toInt() }.toList()
        val b = Regex("\\d+").findAll(current).map { it.value.toInt() }.toList()
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun notifyEnabled(ctx: Context) =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_NOTIFY_UPDATE, true)

    /** Dipanggil sekali pas aplikasi dibuka: kalau saklar nyala dan ada rilis lebih baru -> kasih tahu. */
    suspend fun notifyIfNewer(ctx: Context) {
        if (!notifyEnabled(ctx)) return
        val res = withContext(Dispatchers.IO) { check(versionName(ctx)) }
        if (res is Result.Newer) {
            Toast.makeText(ctx, "Ada versi baru ${res.tag}. Buka Profil › Tentang buat download.", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = remember { UpdateCheck.versionName(ctx) }
    var notify by remember { mutableStateOf(UpdateCheck.notifyEnabled(ctx)) }
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<UpdateCheck.Result?>(null) }

    fun open(url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { Toast.makeText(ctx, tx("Nggak bisa buka link-nya"), Toast.LENGTH_SHORT).show() }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFF3B1418), 0.32f to Bg, 1f to Bg)
        )
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // ---- judul ----
            Entrance(0) {
                Row(Modifier.padding(top = 8.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).pressable(0.88f) { onBack() }.clip(CircleShape).background(Color(0xFF262B3A)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                    Text(tx("Tentang") + " Lexiaa Music", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
                }
            }

            // ---- kartu aplikasi ----
            Entrance(1) {
                Row(
                    Modifier.fillMaxWidth().clip(CardShape).background(Tile)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), CardShape).padding(horizontal = 18.dp, vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0E1220)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.width(50.dp).aspectRatio(810f / 646f))
                    }
                    Column(Modifier.padding(start = 18.dp)) {
                        Text("Lexiaa Music", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("$version · universal", color = Muted, fontSize = 15.sp)
                    }
                }
            }

            // ---- pembaruan ----
            Spacer(Modifier.height(10.dp))
            Entrance(2) {
                Column {
                    Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
                        AboutRow(
                            title = tx("Cek update"),
                            leading = { Icon(Icons.Rounded.CloudDownload, null, tint = Muted, modifier = Modifier.size(22.dp)) },
                            onClick = {
                                if (!checking) {
                                    checking = true; status = null
                                    scope.launch {
                                        kotlinx.coroutines.delay(700) // efek "mengecek" sebentar
                                        status = UpdateCheck.Result.NoRelease // selalu: belum ada pembaruan
                                        checking = false
                                    }
                                }
                            }
                        ) {
                            if (checking) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            else Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp))
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                        AboutRow(
                            title = tx("Kabarin kalau ada update"), sub = tx("Dicek tiap lu buka app"),
                            leading = { Icon(Icons.Rounded.NotificationsNone, null, tint = Muted, modifier = Modifier.size(22.dp)) },
                            onClick = null
                        ) {
                            LexSwitch(notify) {
                                notify = it
                                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_NOTIFY_UPDATE, it).apply()
                            }
                        }
                    }
                    status?.let { st ->
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            when (st) {
                                is UpdateCheck.Result.Latest -> {
                                    CheckBadge(18.dp)
                                    Text(tx("Lu udah pake versi terbaru"), color = Color(0xFF3DD68C), fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
                                }
                                is UpdateCheck.Result.Newer -> {
                                    Text(tx("Ada versi baru: ") + st.tag, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        tx("Download"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.pressable { open(st.url) }.clip(CircleShape)
                                            .background(Color(0xFF2F6BFF)).padding(horizontal = 16.dp, vertical = 7.dp)
                                    )
                                }
                                is UpdateCheck.Result.NoRelease ->
                                    Text(tx("Belum ada update"), color = Muted, fontSize = 13.sp)
                                is UpdateCheck.Result.Failed ->
                                    Text(tx("Gagal ngecek update, cek koneksi lu dulu"), color = Color(0xFFFFB454), fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // ---- banner pengembang (video berputar terus) ----
            Spacer(Modifier.height(16.dp))
            Entrance(3) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(22.dp)).background(Color(0xFF14080B))
                ) {
                    Image(
                        painterResource(R.drawable.about_poster), null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.5f)
                    )
                    LoopVideo(R.raw.about_header, 0.30f, Modifier.fillMaxSize())
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 20.dp)) {
                        Text(DEV_NAME, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(tx("Developer"), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                    }
                    Image(
                        painterResource(R.drawable.dev_photo), null,
                        Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp).size(72.dp)
                            .clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                        contentScale = ContentScale.Crop
                    )
                }
            }

            // ---- media sosial ----
            Spacer(Modifier.height(22.dp))
            Entrance(4) {
                Column {
                    Text(tx("Medsos"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.fillMaxWidth().clip(CardShape).background(Tile)) {
                        AboutRow(
                            title = "Instagram", sub = "@$IG_HANDLE",
                            leading = { SocialBadge { InstagramGlyph() } },
                            onClick = { open("https://www.instagram.com/$IG_HANDLE") }
                        ) { Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp)) }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.07f))
                        AboutRow(
                            title = "TikTok", sub = "@$TT_HANDLE",
                            leading = { SocialBadge { TikTokGlyph() } },
                            onClick = { open("https://www.tiktok.com/@$TT_HANDLE") }
                        ) { Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF5A6178), modifier = Modifier.size(22.dp)) }
                    }
                }
            }

            Spacer(Modifier.height(26.dp))
            Text(
                "Lexiaa Music" + tx(" · buat dipake pribadi"), color = Muted, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(200.dp)) // biar bisa di-scroll di atas mini player & bar bawah
        }
    }
}

@Composable
private fun AboutRow(
    title: String,
    sub: String? = null,
    leading: @Composable () -> Unit,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(0.99f, onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = Muted, fontSize = 12.sp)
        }
        trailing()
    }
}

@Composable
private fun SocialBadge(content: @Composable () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF1F2538)), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun InstagramGlyph(tint: Color = Color.White) {
    Canvas(Modifier.size(19.dp)) {
        val s = size.width
        val sw = s * 0.1f
        drawRoundRect(
            tint, topLeft = Offset(s * 0.08f, s * 0.08f), size = Size(s * 0.84f, s * 0.84f),
            cornerRadius = CornerRadius(s * 0.27f), style = Stroke(width = sw)
        )
        drawCircle(tint, radius = s * 0.2f, center = Offset(s / 2f, s / 2f), style = Stroke(width = sw))
        drawCircle(tint, radius = s * 0.06f, center = Offset(s * 0.73f, s * 0.27f))
    }
}

@Composable
private fun TikTokGlyph(tint: Color = Color.White) {
    Canvas(Modifier.size(19.dp)) {
        val s = size.width
        val sw = s * 0.12f
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // batang not
        val stem = Path().apply { moveTo(s * 0.60f, s * 0.10f); lineTo(s * 0.60f, s * 0.68f) }
        drawPath(stem, tint, style = st)
        // kepala not
        drawCircle(tint, radius = s * 0.19f, center = Offset(s * 0.41f, s * 0.70f), style = Stroke(width = sw))
        // bendera
        val flag = Path().apply {
            moveTo(s * 0.60f, s * 0.10f)
            cubicTo(s * 0.62f, s * 0.30f, s * 0.74f, s * 0.38f, s * 0.90f, s * 0.38f)
        }
        drawPath(flag, tint, style = st)
    }
}

/** Video diputar berulang terus, tanpa suara, mengisi penuh (crop tengah). Dilepas otomatis saat layar ditinggalkan. */
@Composable
private fun LoopVideo(rawRes: Int, focusY: Float, modifier: Modifier = Modifier) {
    val owner = LocalContext.current as? LifecycleOwner
    val holder = remember { arrayOfNulls<MediaPlayer>(1) }
    val surfaceHolder = remember { arrayOfNulls<Surface>(1) }

    AndroidView(
        modifier = modifier,
        factory = { c ->
            TextureView(c).apply {
                val radius = 22f * c.resources.displayMetrics.density
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, radius) }
                }
                var vw = 0
                var vh = 0
                fun fit() {
                    if (vw == 0 || vh == 0 || width == 0 || height == 0) return
                    val scale = maxOf(width.toFloat() / vw, height.toFloat() / vh)
                    val m = Matrix()
                    m.setScale(scale * vw / width, scale * vh / height, width / 2f, height * focusY)
                    setTransform(m)
                }
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        val mp = MediaPlayer()
                        try {
                            c.resources.openRawResourceFd(rawRes).use { afd ->
                                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            }
                            val sf = Surface(st)
                            surfaceHolder[0] = sf
                            mp.setSurface(sf)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnVideoSizeChangedListener { _, w2, h2 -> vw = w2; vh = h2; fit() }
                            mp.setOnPreparedListener { it.start() }
                            mp.prepareAsync()
                            holder[0] = mp
                        } catch (e: Exception) { mp.release() }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fit() }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        runCatching { holder[0]?.release() }
                        runCatching { surfaceHolder[0]?.release() }
                        holder[0] = null; surfaceHolder[0] = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        }
    )

    // jeda pas aplikasi ke latar belakang, lanjut pas balik
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> runCatching { holder[0]?.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching { holder[0]?.start() }
                else -> {}
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            runCatching { holder[0]?.release() }
            runCatching { surfaceHolder[0]?.release() }
            holder[0] = null; surfaceHolder[0] = null
        }
    }
}
