package com.lexiaa.music

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// =====================================================================================
//  TERABOX - UI. Tempel link share -> daftar file -> putar (ExoPlayer) atau unduh (DownloadManager).
//  Komponen kaca Mg* (MangaUi) dipakai ulang biar gayanya sama dengan Dracin/Anime.
// =====================================================================================

private fun Context.tbActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private class TbState {
    var link by mutableStateOf("")
    var result by mutableStateOf<TbResult?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@Composable
fun TeraboxApp(ctrl: PlayerController, onClose: () -> Unit) {
    val s = remember { TbState() }
    var playing by remember { mutableStateOf<TbFile?>(null) }
    var full by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun load() {
        val l = s.link.trim()
        if (l.isEmpty() || s.loading) return
        s.loading = true; s.error = null; s.result = null
        scope.launch {
            try { s.result = Terabox.fetch(l) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.error = e.message ?: "Gagal memuat" }
            s.loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        TeraboxHome(s, onLoad = ::load, onPlay = { playing = it }, onClose = onClose)
        playing?.let { f ->
            Box(Modifier.fillMaxSize().background(Bg)) {
                TeraboxWatch(f, ctrl, full, { full = it }, onBack = { playing = null })
            }
        }
    }
    BackHandler(playing == null) { onClose() }
    BackHandler(playing != null) { playing = null }
    BackHandler(full) { full = false }
}

@Composable
private fun TeraboxHome(s: TbState, onLoad: () -> Unit, onPlay: (TbFile) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onClose() }
                    Text(tx("Terabox"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
                }
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().mgGlass(CircleShape, 0.08f).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (s.link.isEmpty()) Text(tx("Tempel link Terabox…"), color = MgMuted, fontSize = 15.sp)
                        BasicTextField(
                            s.link, { s.link = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onLoad() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (s.link.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = MgMuted, modifier = Modifier.size(20.dp).pressable(0.85f) { s.link = "" })
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tx("Ambil file"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { onLoad() }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
                    )
                    Text(
                        tx("Tempel"), color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.pressable(0.95f) { clip.getText()?.text?.let { s.link = it.trim() } }
                            .mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                    )
                }
            }
        }
        when {
            s.loading -> items(3) { Skeleton(Modifier.fillMaxWidth().height(86.dp), RoundedCornerShape(16.dp)) }
            s.error != null -> item {
                Column(
                    Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(24.dp), 0.07f).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(tx("Gagal memuat"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.error ?: "", color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.pressable(0.95f) { onLoad() }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                        Text(
                            tx("Salin log"), color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.pressable(0.95f) { clip.setText(androidx.compose.ui.text.AnnotatedString(Terabox.dump())) }
                                .mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            s.result != null -> {
                val r = s.result!!
                item { Text(txf("{n} file", "n" to r.files.size), color = MgMuted, fontSize = 12.sp) }
                items(r.files, key = { it.name + it.sizeBytes }) { f ->
                    TbRow(f, onPlay = { if (f.playUrl != null) onPlay(f) else Toast.makeText(ctx, tx("File ini nggak punya link stream"), Toast.LENGTH_SHORT).show() },
                        onSave = { tbDownload(ctx, f) })
                }
            }
            else -> item { Text(tx("Tempel link share Terabox, lalu ketuk Ambil file."), color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

@Composable
private fun TbRow(f: TbFile, onPlay: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.07f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(96.dp).height(64.dp).clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A)))).pressable(0.95f, onPlay),
            contentAlignment = Alignment.Center
        ) {
            if (f.thumbnail != null) AsyncImage(model = f.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(f.name, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(f.size, f.duration, f.quality).filter { it.isNotBlank() }.joinToString(" · "),
                color = MgMuted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp)
            )
        }
        if (f.saveUrl != null) MgIcon(Icons.Rounded.Download, 38) { onSave() }
    }
}

private fun tbDownload(ctx: Context, f: TbFile) {
    val u = f.saveUrl ?: return
    try {
        val name = f.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val req = DownloadManager.Request(Uri.parse(u))
            .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            .addRequestHeader("User-Agent", Terabox.UA).addRequestHeader("Referer", Terabox.BASE + "/")
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        Toast.makeText(ctx, tx("Mengunduh… cek notifikasi"), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Terabox.note("unduh gagal: ${e.message} url=$u")
        Toast.makeText(ctx, tx("Unduhan gagal dimulai"), Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun TbWindowEffect(full: Boolean) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            view.context.tbActivity()?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    LaunchedEffect(full) {
        val act = view.context.tbActivity() ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(act.window, view)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) ctl.hide(WindowInsetsCompat.Type.systemBars()) else ctl.show(WindowInsetsCompat.Type.systemBars())
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TbPlayer(f: TbFile, modifier: Modifier, onFullscreen: () -> Unit, onError: () -> Unit) {
    val ctx = LocalContext.current
    val full by rememberUpdatedState(onFullscreen)
    val failed by rememberUpdatedState(onError)
    val url = f.playUrl!!
    val player = remember(url) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(Terabox.UA)
            .setDefaultRequestProperties(mapOf("Referer" to Terabox.BASE + "/")).setAllowCrossProtocolRedirects(true)
        val item = MediaItem.Builder().setUri(url).apply {
            if (url.contains(".m3u8", true)) setMimeType(MimeTypes.APPLICATION_M3U8)
            f.subtitleUrl?.let { sub ->
                val mime = if (sub.substringBefore('?').endsWith(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT
                setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub)).setMimeType(mime).setLanguage("id").build()))
            }
        }.build()
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
            setMediaItem(item); prepare(); playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Terabox.note("exoplayer ${error.errorCodeName} url=$url")
                failed()
            }
        }
        player.addListener(l)
        val owner = ctx.tbActivity() as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs); player.removeListener(l); player.release() }
    }
    LaunchedEffect(player) { delay(30_000); if (player.playbackState != Player.STATE_READY) { Terabox.note("timeout url=$url"); failed() } }
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                this.player = player
                useController = true
                setShowNextButton(false); setShowPreviousButton(false)
                setFullscreenButtonClickListener { full() }
            }
        },
        modifier = modifier
    )
}

@Composable
private fun TeraboxWatch(f: TbFile, ctrl: PlayerController, full: Boolean, setFull: (Boolean) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var failed by remember(f.name) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    TbWindowEffect(full)
    LaunchedEffect(Unit) { ctrl.player?.pause() } // musik berhenti selama nonton
    DisposableEffect(Unit) { onDispose { setFull(false) } }
    val screenH = LocalConfiguration.current.screenHeightDp

    Column(Modifier.fillMaxSize().background(Bg)) {
        Box(
            Modifier.fillMaxWidth().background(Color.Black)
                .then(if (full) Modifier.fillMaxHeight() else Modifier.statusBarsPadding().height((screenH * 0.40f).dp))
        ) {
            if (failed) Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tx("Video nggak bisa diputar"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(tx("Link stream mungkin sudah kedaluwarsa. Ambil ulang file dari link-nya."), color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { failed = false; retry++ }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp))
                    Text(tx("Salin log"), color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.pressable(0.95f) { clip.setText(androidx.compose.ui.text.AnnotatedString(Terabox.dump())) }.mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp))
                }
            } else key(f.playUrl, retry) {
                TbPlayer(f, Modifier.fillMaxSize(), onFullscreen = { setFull(!full) }, onError = { failed = true })
            }
            if (!full) Box(Modifier.align(Alignment.TopStart).padding(10.dp)) { MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 38) { onBack() } }
        }
        if (!full) Column(Modifier.padding(20.dp)) {
            Text(f.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOf(f.size, f.duration, f.quality).filter { it.isNotBlank() }.joinToString(" · "), color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            if (f.saveUrl != null) Row(
                Modifier.padding(top = 16.dp).pressable(0.95f) { tbDownload(ctx, f) }.mgGlass(CircleShape, 0.10f).padding(horizontal = 22.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text(tx("Unduh"), color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
