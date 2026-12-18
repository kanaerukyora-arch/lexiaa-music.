package com.lexiaa.music

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private enum class BpPhase { IDLE, WORKING, DONE, ERROR }

private val BpOk = Color(0xFF69F0AE)
private val BpWarn = Color(0xFFFFC857)
private val BpErr = Color(0xFFFF8A80)
private val BpInk = Color(0xFF0B0E17)

private fun bpSize(b: Long): String = when {
    b >= 1024L * 1024 -> "%.1f MB".format(b / 1024.0 / 1024.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

/** Resolusi gambar tanpa memuat bitmap penuh ke memori. */
private fun bpDims(f: File): String? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    if (o.outWidth > 0 && o.outHeight > 0) "${o.outWidth}×${o.outHeight}" else null
}.getOrNull()

@Composable
private fun BpButton(text: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.clip(shape)
            .background(if (!enabled) ChipOff else if (primary) Color.White else ChipOn)
            .pressable(0.97f) { if (enabled) onClick() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            color = if (!enabled) Color.White.copy(alpha = 0.35f) else if (primary) BpInk else Color.White
        )
    }
}

@Composable
private fun BpChip(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) ChipOn else ChipOff)
            .pressable(0.96f) { onClick() }
            .padding(horizontal = 18.dp, vertical = 9.dp)
    ) {
        Text(
            text, color = Color.White.copy(alpha = if (on) 1f else 0.65f), fontSize = 14.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun BpPill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(ChipOff).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
    }
}

/** progress < 0 = animasi bolak-balik (waktu proses tidak tentu); 0..1 = bar kemajuan nyata. */
@Composable
private fun BpBar(progress: Float = -1f) {
    val infinite = rememberInfiniteTransition(label = "bpbar")
    val sweep by infinite.animateFloat(0.15f, 0.85f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "sweep")
    val fraction = if (progress >= 0f) progress.coerceIn(0.02f, 1f) else sweep
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(TrackOff)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color.White))
    }
}

@Composable
private fun BpSteps(active: Int) {
    val labels = listOf("Unggah", "Proses AI", "Simpan")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(22.dp).clip(CircleShape)
                        .background(if (i < active) BpOk else if (i == active) Color.White else ChipOff),
                    contentAlignment = Alignment.Center
                ) {
                    if (i < active) {
                        Icon(Icons.Rounded.Check, null, tint = BpInk, modifier = Modifier.size(14.dp))
                    } else {
                        Text(
                            "${i + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (i == active) BpInk else Color.White.copy(alpha = 0.5f)
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(label, color = Color.White.copy(alpha = if (i <= active) 1f else 0.45f), fontSize = 12.sp)
            }
        }
    }
}

/** Metadata + satu frame pratinjau dari video (tanpa menambah dependensi). */
private class BpVideoMeta(val frame: ImageBitmap?, val dims: String?, val info: String?)

private fun bpVideoMeta(f: File): BpVideoMeta {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(f.absolutePath)
        var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if ((rot == 90 || rot == 270) && w != null && h != null) { val t = w; w = h; h = t }
        val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val dims = if (w != null && h != null && w > 0 && h > 0) "${w}×${h}" else null
        val time = dur?.let { val s = (it / 1000).toInt(); "%d:%02d".format(s / 60, s % 60) }
        var bmp: Bitmap? = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        if (bmp != null && bmp.width > 1080) {
            val scaled = Bitmap.createScaledBitmap(bmp, 1080, (bmp.height * 1080f / bmp.width).toInt().coerceAtLeast(1), true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        BpVideoMeta(bmp?.asImageBitmap(), dims, listOfNotNull(dims, time).joinToString(" · ").ifBlank { null })
    } catch (e: Exception) {
        BpVideoMeta(null, null, null)
    } finally {
        runCatching { r.release() }
    }
}

@Composable
private fun rememberBpVideoMeta(file: File?): State<BpVideoMeta?> =
    produceState<BpVideoMeta?>(null, file) {
        value = if (file == null) null else withContext(Dispatchers.IO) { bpVideoMeta(file) }
    }

@Composable
private fun BpVideoThumb(file: File, shape: Shape, modifier: Modifier = Modifier) {
    val meta by rememberBpVideoMeta(file)
    val frame = meta?.frame
    Box(modifier.clip(shape).background(IconBg), contentAlignment = Alignment.Center) {
        if (frame != null) {
            Image(bitmap = frame, contentDescription = "Pratinjau video", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
        } else {
            Box(Modifier.fillMaxWidth().height(160.dp))
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

/** Layar penuh "BeautyPlus AI HD" (tab Foto & Video) */
@Composable
fun BeautyPlusApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var kind by remember { mutableStateOf(HdKind.PHOTO) }
    var input by remember { mutableStateOf<HdInput?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var phase by remember { mutableStateOf(BpPhase.IDLE) }
    var status by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(-1f) }
    var error by remember { mutableStateOf("") }
    var savedLocation by remember { mutableStateOf("") }
    var showResult by remember { mutableStateOf(true) }
    var confirmUpload by remember { mutableStateOf(false) }
    var consented by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    val isVideo = kind == HdKind.VIDEO
    val noun = if (isVideo) "video" else "foto"

    fun cancelWork() {
        job?.cancel()
        phase = BpPhase.IDLE
        status = ""
        progress = -1f
    }

    fun resetResult() {
        output = null
        outputUri = null
        error = ""
        status = ""
        progress = -1f
        savedLocation = ""
        phase = BpPhase.IDLE
    }

    fun switchKind(k: HdKind) {
        if (phase == BpPhase.WORKING || k == kind) return
        input?.file?.delete()
        input = null
        resetResult()
        kind = k
    }

    fun startEnhance() {
        val selected = input ?: return
        phase = BpPhase.WORKING
        error = ""
        output = null
        outputUri = null
        progress = -1f
        status = "Menyiapkan $noun…"
        job = scope.launch {
            try {
                val (file, uri, location) = if (selected.kind == HdKind.VIDEO) {
                    BeautyPlusApi.enhanceVideo(
                        ctx, selected.file,
                        onStatus = { message -> scope.launch { status = message } },
                        onProgress = { p -> scope.launch { progress = p } }
                    )
                } else {
                    BeautyPlusApi.enhance(ctx, selected.file) { message -> scope.launch { status = message } }
                }
                output = file
                outputUri = uri
                savedLocation = location
                showResult = true
                progress = -1f
                phase = BpPhase.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HdLog.note("BeautyPlus ${selected.kind.name} gagal: ${e.javaClass.simpleName}: ${e.message}")
                error = e.message ?: "Terjadi kesalahan saat memproses $noun."
                progress = -1f
                phase = BpPhase.ERROR
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                val k = kind
                val imported = HdFiles.import(ctx, uri, k)
                if (k == HdKind.PHOTO) {
                    if (imported.ext.lowercase() !in setOf("jpg", "jpeg", "png", "webp")) {
                        imported.file.delete()
                        throw IllegalArgumentException("Format foto yang didukung: JPG, PNG, dan WEBP.")
                    }
                    if (imported.file.length() > 20L * 1024 * 1024) {
                        imported.file.delete()
                        throw IllegalArgumentException("Ukuran foto maksimal 20 MB.")
                    }
                } else {
                    if (imported.ext.lowercase() != "mp4") {
                        imported.file.delete()
                        throw IllegalArgumentException("Format video yang didukung: MP4.")
                    }
                    if (imported.file.length() > BeautyPlusApi.MAX_VIDEO_BYTES) {
                        imported.file.delete()
                        throw IllegalArgumentException("Ukuran video maksimal ${BeautyPlusApi.MAX_VIDEO_BYTES / 1024 / 1024} MB.")
                    }
                }
                input?.file?.delete()
                input = imported
                resetResult()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Gagal membuka $noun."
                phase = BpPhase.ERROR
            }
        }
    }

    fun pick() {
        if (phase == BpPhase.WORKING) return
        picker.launch(
            PickVisualMediaRequest(
                if (isVideo) ActivityResultContracts.PickVisualMedia.VideoOnly else ActivityResultContracts.PickVisualMedia.ImageOnly
            )
        )
    }

    BackHandler {
        if (phase == BpPhase.WORKING) cancelWork() else onClose()
    }

    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            input?.file?.delete()
            // Hasil akhir tetap ada di galeri publik; file cache boleh dibersihkan sistem.
        }
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text("Izinkan unggah $noun?") },
            text = {
                Text("${noun.replaceFirstChar { it.uppercase() }} pilihan akan diunggah ke pone.rs sebagai tautan publik, lalu dikirim ke API Dinonic BeautyPlus untuk diproses. Jangan lanjutkan jika $noun bersifat pribadi atau sensitif.")
            },
            confirmButton = {
                TextButton(onClick = { confirmUpload = false; consented = true; startEnhance() }) {
                    Text("Setuju & proses")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUpload = false }) { Text("Batal") }
            },
            containerColor = DialogBg,
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = .8f)
        )
    }

    val cardShape = RoundedCornerShape(20.dp)
    val photoShape = RoundedCornerShape(14.dp)

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { if (phase == BpPhase.WORKING) cancelWork(); onClose() }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("BeautyPlus AI HD", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (isVideo) "Pertajam dan perjelas video otomatis" else "Pertajam dan perjelas foto otomatis",
                        color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BpChip("Foto", !isVideo) { switchKind(HdKind.PHOTO) }
                BpChip("Video", isVideo) { switchKind(HdKind.VIDEO) }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BpPill("AI HD")
                if (isVideo) {
                    BpPill("MP4")
                    BpPill("Maks ${BeautyPlusApi.MAX_VIDEO_BYTES / 1024 / 1024} MB")
                } else {
                    BpPill("JPG · PNG · WEBP")
                    BpPill("Maks 20 MB")
                }
            }
            Spacer(Modifier.height(16.dp))

            // ---- pilih file
            val source = input
            if (source == null) {
                Box(
                    Modifier.fillMaxWidth().height(210.dp).surfaceCard(cardShape)
                        .pressable(0.98f) { pick() },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(IconBg), contentAlignment = Alignment.Center) {
                            Icon(
                                if (isVideo) Icons.Rounded.VideoLibrary else Icons.Rounded.AddPhotoAlternate,
                                null, tint = Color.White, modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Pilih $noun dari galeri", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Ketuk di sini untuk mulai", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(12.dp)) {
                    Box(Modifier.fillMaxWidth()) {
                        if (source.kind == HdKind.VIDEO) {
                            BpVideoThumb(source.file, photoShape, Modifier.fillMaxWidth().heightIn(max = 300.dp))
                        } else {
                            AsyncImage(
                                model = source.file, contentDescription = "Foto asli",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(photoShape)
                            )
                        }
                        if (phase != BpPhase.WORKING) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(8.dp)
                                    .clip(RoundedCornerShape(50)).background(Color(0xAA000000))
                                    .pressable(0.95f) { pick() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Ganti", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(source.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val srcInfo = if (source.kind == HdKind.VIDEO) {
                        val meta by rememberBpVideoMeta(source.file)
                        meta?.info
                    } else remember(source.file) { bpDims(source.file) }
                    Text(
                        listOfNotNull(srcInfo, bpSize(source.sizeBytes)).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp
                    )
                }
            }

            // ---- privasi (ringkas)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Info, null, tint = BpWarn, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "${noun.replaceFirstChar { it.uppercase() }} diunggah sementara ke pone.rs (tautan publik), lalu diproses API Dinonic. Hindari $noun pribadi atau sensitif.",
                    color = BpWarn.copy(alpha = 0.9f), fontSize = 11.sp, lineHeight = 16.sp
                )
            }

            // ---- tombol utama
            Spacer(Modifier.height(18.dp))
            BpButton(
                if (phase == BpPhase.WORKING) "Batal" else if (isVideo) "Tingkatkan video dengan AI" else "Tingkatkan dengan AI",
                primary = phase != BpPhase.WORKING,
                enabled = source != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (phase == BpPhase.WORKING) cancelWork()
                else if (consented) startEnhance()
                else confirmUpload = true
            }

            // ---- proses berjalan
            if (phase == BpPhase.WORKING) {
                val stage = when {
                    status.startsWith("Mengunggah") -> 0
                    status.startsWith("Memproses") -> 1
                    status.startsWith("Menyimpan") -> 2
                    else -> 0
                }
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                    BpSteps(stage)
                    Spacer(Modifier.height(14.dp))
                    BpBar(progress)
                    Spacer(Modifier.height(10.dp))
                    Text(status, color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (isVideo) "Video bisa makan beberapa menit. Biarkan layar ini tetap terbuka sampai selesai."
                        else "Biarkan layar ini tetap terbuka sampai selesai.",
                        color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp
                    )
                }
            }

            // ---- gagal
            if (phase == BpPhase.ERROR) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = BpErr, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Proses gagal", color = BpErr, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(12.dp))
                    if (input != null) {
                        BpButton("Coba lagi", modifier = Modifier.fillMaxWidth()) { startEnhance() }
                        Spacer(Modifier.height(8.dp))
                    }
                    BpButton("Salin detail error", primary = false, modifier = Modifier.fillMaxWidth()) {
                        clipboard.setText(AnnotatedString("BeautyPlus ${kind.name} gagal: $error\n\n" + HdLog.dump()))
                    }
                }
            }

            // ---- selesai
            val result = output
            if (phase == BpPhase.DONE && result != null) {
                val resultIsVideo = result.extension.lowercase() in setOf("mp4", "mov", "webm", "mkv")
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = BpOk, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Selesai, tersimpan di galeri", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BpChip("Hasil", showResult) { showResult = true }
                        BpChip("Asli", !showResult) { showResult = false }
                    }
                    Spacer(Modifier.height(10.dp))
                    val shown: File? = if (showResult) result else input?.file
                    if (shown != null) {
                        if (resultIsVideo) {
                            BpVideoThumb(shown, photoShape, Modifier.fillMaxWidth().heightIn(max = 380.dp))
                        } else {
                            AsyncImage(
                                model = shown, contentDescription = if (showResult) "Hasil BeautyPlus HD" else "Foto asli",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(photoShape)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val resolution: String? = if (resultIsVideo) {
                        val outMeta by rememberBpVideoMeta(result)
                        val srcMeta by rememberBpVideoMeta(input?.file)
                        val a = srcMeta?.dims
                        val b = outMeta?.dims
                        if (a != null && b != null) "$a → $b" else outMeta?.info
                    } else {
                        val outDims = remember(result) { bpDims(result) }
                        val srcDims2 = remember(input?.file) { input?.file?.let { bpDims(it) } }
                        if (srcDims2 != null && outDims != null) "$srcDims2 → $outDims" else outDims
                    }
                    Text(
                        listOfNotNull(resolution, bpSize(result.length())).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Text(
                        savedLocation, color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, maxLines = 2,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    val viewUri = outputUri
                    if (viewUri != null) {
                        val viewMime = if (!resultIsVideo) "image/jpeg" else when (result.extension.lowercase()) {
                            "mov" -> "video/quicktime"
                            "webm" -> "video/webm"
                            "mkv" -> "video/x-matroska"
                            else -> "video/mp4"
                        }
                        BpButton(if (resultIsVideo) "Putar video" else "Buka foto", modifier = Modifier.fillMaxWidth()) {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW).setDataAndType(viewUri, viewMime)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    BpButton(if (resultIsVideo) "Proses video lain" else "Proses foto lain", primary = false, modifier = Modifier.fillMaxWidth()) {
                        input?.file?.delete()
                        input = null
                        resetResult()
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Text(
                "Memakai API Dinonic (BeautyPlus). Kalau layanannya gangguan, kuotanya habis, atau key-nya ditolak, prosesnya bisa gagal.",
                color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}
