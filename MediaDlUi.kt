package com.lexiaa.music

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// =====================================================================================
//  UNDUH MEDIA - UI. Tempel link TikTok / Instagram / YouTube / Facebook / Pinterest / Spotify -> pilih format -> unduh.
//  Komponen kaca Mg* (MangaUi) dipakai ulang biar gayanya sama dengan Terabox/Dracin.
// =====================================================================================

private class MdState {
    var link by mutableStateOf("")
    var result by mutableStateOf<DlResult?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@Composable
fun MediaDlApp(onClose: () -> Unit) {
    val s = remember { MdState() }
    val scope = rememberCoroutineScope()

    fun load() {
        val l = s.link.trim()
        if (l.isEmpty() || s.loading) return
        s.loading = true; s.error = null; s.result = null
        scope.launch {
            try { s.result = MediaDl.fetch(l) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.error = e.message ?: "Gagal memuat" }
            s.loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        MediaDlHome(s, onLoad = ::load, onClose = onClose)
    }
    BackHandler { onClose() }
}

@Composable
private fun MediaDlHome(s: MdState, onLoad: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val detected = remember(s.link) { MediaDl.detectPlatform(s.link) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onClose() }
                    Text(tx("Unduh Media"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
                }
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().mgGlass(CircleShape, 0.08f).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (s.link.isEmpty()) Text(tx("Tempel link video / foto / lagu…"), color = MgMuted, fontSize = 15.sp)
                        BasicTextField(
                            s.link, { s.link = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onLoad() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (s.link.isNotEmpty()) Icon(Icons.Rounded.Close, null, tint = MgMuted, modifier = Modifier.size(20.dp).pressable(0.85f) { s.link = "" })
                }
                if (s.link.isNotBlank()) Text(
                    if (detected != null) txf("Terdeteksi: {p}", "p" to (MediaDl.platformNames[detected] ?: detected)) else tx("Platform belum dikenali"),
                    color = if (detected != null) Color(0xFF7BE0A0) else MgMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, top = 8.dp)
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tx("Ambil"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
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
            s.loading -> items(3) { Skeleton(Modifier.fillMaxWidth().height(70.dp), RoundedCornerShape(16.dp)) }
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
                            modifier = Modifier.pressable(0.95f) {
                                clip.setText(AnnotatedString(MediaDl.dump()))
                                Toast.makeText(ctx, tx("Log disalin"), Toast.LENGTH_SHORT).show()
                            }.mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            s.result != null -> {
                val r = s.result!!
                item { MdHeader(r) }
                items(r.options, key = { it.url }) { o -> MdRow(o) { mdDownload(ctx, r, o) } }
                item {
                    Text(
                        tx("Link unduhan dari layanan pihak ketiga bisa kedaluwarsa dalam waktu singkat. Kalau gagal, ketuk Ambil lagi."),
                        color = MgMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            else -> item {
                Text(
                    tx("Tempel link TikTok, Instagram, YouTube, Facebook, Pinterest, atau Spotify, lalu ketuk Ambil."),
                    color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun MdHeader(r: DlResult) {
    Row(Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.07f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color(0xFF262D45), Color(0xFF12162A)))),
            contentAlignment = Alignment.Center
        ) {
            if (r.thumbnail != null) AsyncImage(model = r.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(r.title, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(MediaDl.platformNames[r.platform] ?: r.platform, r.author).filter { it.isNotBlank() }.joinToString(" · "),
                color = MgMuted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

@Composable
private fun MdRow(o: DlOption, onSave: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(16.dp), 0.07f).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            when (o.kind) { DlKind.VIDEO -> Icons.Rounded.Videocam; DlKind.AUDIO -> Icons.Rounded.MusicNote; DlKind.IMAGE -> Icons.Rounded.Image },
            null, tint = Color.White, modifier = Modifier.size(22.dp)
        )
        Text(o.label, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        MgIcon(Icons.Rounded.Download, 38) { onSave() }
    }
}

private fun mdDownload(ctx: Context, r: DlResult, o: DlOption) {
    try {
        val safe = r.title.replace(Regex("[\\\\/:*?\"<>|\\n\\r#]"), " ").replace(Regex("\\s+"), " ").trim().take(50).ifBlank { r.platform }
        val kindTag = when (o.kind) { DlKind.VIDEO -> "video"; DlKind.AUDIO -> "audio"; DlKind.IMAGE -> "foto" }
        val name = "${r.platform}_${safe}_$kindTag${System.currentTimeMillis() % 100000}.${o.ext}"
        val req = DownloadManager.Request(Uri.parse(o.url))
            .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Lexiaa/$name")
            .addRequestHeader("User-Agent", MediaDl.UA)
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        Toast.makeText(ctx, tx("Mengunduh… cek notifikasi"), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        MediaDl.note("unduh gagal: ${e.message} url=${o.url}")
        Toast.makeText(ctx, tx("Unduhan gagal dimulai"), Toast.LENGTH_SHORT).show()
    }
}
