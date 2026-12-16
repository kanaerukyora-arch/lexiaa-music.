package com.lexiaa.music

import android.content.Intent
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private enum class HdPhase { IDLE, WORKING, DONE, ERROR }

private fun fmtSize(b: Long): String = when {
    b >= 1024L * 1024 -> "%.1f MB".format(b / 1024.0 / 1024.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

@Composable
private fun HdButton(text: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
            color = if (!enabled) Color.White.copy(alpha = 0.35f) else if (primary) Color(0xFF0B0E17) else Color.White
        )
    }
}

@Composable
private fun HdChip(text: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) ChipOn else ChipOff)
            .pressable(0.96f) { if (enabled) onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Text(text, color = Color.White.copy(alpha = if (on) 1f else 0.65f), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun HdBar(progress: Float) {
    val infinite = rememberInfiniteTransition(label = "hdbar")
    val sweep by infinite.animateFloat(0.15f, 0.85f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "sweep")
    val p = if (progress >= 0f) progress.coerceIn(0f, 1f) else sweep
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(TrackOff)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(Color.White))
    }
}

/** Layar penuh "HD-in Foto & Video" */
@Composable
fun HdApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current

    var kind by remember { mutableStateOf(HdKind.PHOTO) }
    var picked by remember { mutableStateOf<HdInput?>(null) }
    var photoScale by remember { mutableIntStateOf(4) }
    var videoScale by remember { mutableIntStateOf(2) }

    var phase by remember { mutableStateOf(HdPhase.IDLE) }
    var stepText by remember { mutableStateOf("") }
    var stepProg by remember { mutableFloatStateOf(-1f) }
    var errorText by remember { mutableStateOf("") }
    var resultFile by remember { mutableStateOf<File?>(null) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var resultWhere by remember { mutableStateOf("") }
    var resultMime by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }

    fun reset() { phase = HdPhase.IDLE; errorText = ""; resultFile = null; resultUri = null; stepText = ""; stepProg = -1f }

    DisposableEffect(Unit) { onDispose { job?.cancel(); HdFiles.cleanup(ctx) } }

    BackHandler {
        if (phase == HdPhase.WORKING) { job?.cancel(); reset() } else onClose()
    }

    val onPicked: (Uri?) -> Unit = { uri ->
        if (uri != null) scope.launch {
            try {
                val k = kind
                val inp = HdFiles.import(ctx, uri, k)
                picked?.file?.delete()
                picked = inp
                reset()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { phase = HdPhase.ERROR; errorText = e.message ?: "Gagal membuka file" }
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), onPicked)
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), onPicked)

    fun pick() {
        if (kind == HdKind.PHOTO) pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        else pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    fun start() {
        val inp = picked ?: return
        reset()
        phase = HdPhase.WORKING
        stepText = "Mulai…"
        job = scope.launch {
            try {
                val out = HdFiles.cacheDir(ctx)
                val onStep: (String, Float) -> Unit = { t, p -> stepText = t; stepProg = p }
                val (file, mime) = if (inp.kind == HdKind.PHOTO) Pixelcut.run(inp, photoScale, out, onStep)
                else Photocat.run(inp, videoScale, out, onStep)
                stepText = "Menyimpan ke galeri…"; stepProg = -1f
                val (uri, where) = HdFiles.saveToGallery(ctx, file, mime, inp.kind)
                resultFile = file; resultUri = uri; resultWhere = where; resultMime = mime
                phase = HdPhase.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HdLog.note("GAGAL: ${e.javaClass.simpleName}: ${e.message}")
                errorText = e.message ?: e.javaClass.simpleName
                phase = HdPhase.ERROR
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { if (phase == HdPhase.WORKING) { job?.cancel(); reset() }; onClose() }
                Spacer(Modifier.width(12.dp))
                Text("HD-in Foto & Video", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HdChip("Foto", kind == HdKind.PHOTO, phase != HdPhase.WORKING) { if (kind != HdKind.PHOTO) { kind = HdKind.PHOTO; picked?.file?.delete(); picked = null; reset() } }
                HdChip("Video", kind == HdKind.VIDEO, phase != HdPhase.WORKING) { if (kind != HdKind.VIDEO) { kind = HdKind.VIDEO; picked?.file?.delete(); picked = null; reset() } }
            }
            Spacer(Modifier.height(16.dp))

            // ---- pilih file
            val cardShape = RoundedCornerShape(16.dp)
            val inp = picked
            if (inp == null) {
                Box(
                    Modifier.fillMaxWidth().height(180.dp).clip(cardShape).background(Tile)
                        .pressable(0.98f) { if (phase != HdPhase.WORKING) pick() },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (kind == HdKind.PHOTO) Icons.Rounded.Image else Icons.Rounded.Videocam, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.height(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(if (kind == HdKind.PHOTO) "Pilih foto" else "Pilih video", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (kind == HdKind.PHOTO) "JPG · PNG · HEIC · WEBP, maks 50 MB" else "MP4 · MOV · AVI · MKV · WEBM, maks 500 MB",
                            color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().clip(cardShape).background(Tile).padding(12.dp)) {
                    if (inp.kind == HdKind.PHOTO) {
                        AsyncImage(model = inp.file, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(10.dp)))
                    } else {
                        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)).background(IconBg), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Videocam, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.height(44.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(inp.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(fmtSize(inp.sizeBytes), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    HdButton("Ganti file", primary = false, enabled = phase != HdPhase.WORKING, modifier = Modifier.fillMaxWidth()) { pick() }
                }
            }

            // ---- skala
            Spacer(Modifier.height(18.dp))
            Text("Perbesar resolusi", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (kind == HdKind.PHOTO) Pixelcut.scales.forEach { s -> HdChip("${s}x", photoScale == s, phase != HdPhase.WORKING) { photoScale = s } }
                else Photocat.scales.forEach { s -> HdChip("${s}x", videoScale == s, phase != HdPhase.WORKING) { videoScale = s } }
            }

            Spacer(Modifier.height(20.dp))
            HdButton(
                if (phase == HdPhase.WORKING) "Batal" else "Mulai HD-in",
                primary = phase != HdPhase.WORKING,
                enabled = picked != null,
                modifier = Modifier.fillMaxWidth()
            ) { if (phase == HdPhase.WORKING) { job?.cancel(); reset() } else start() }

            // ---- status
            if (phase == HdPhase.WORKING) {
                Spacer(Modifier.height(18.dp))
                Text(stepText, color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                HdBar(stepProg)
                if (kind == HdKind.VIDEO) {
                    Spacer(Modifier.height(8.dp))
                    Text("Video bisa makan beberapa menit. Biarkan layar ini tetap terbuka.", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }
            }

            if (phase == HdPhase.ERROR) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().clip(cardShape).background(Tile).padding(14.dp)) {
                    Text("Gagal", color = Color(0xFFFF8A80), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(errorText, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    HdButton("Salin log buat dikirim ke Claude", primary = false, modifier = Modifier.fillMaxWidth()) {
                        clip.setText(AnnotatedString("HD-in ${kind.name} gagal: $errorText\n\n" + HdLog.dump()))
                    }
                }
            }

            if (phase == HdPhase.DONE) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().clip(cardShape).background(Tile).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF69F0AE), modifier = Modifier.height(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Selesai, tersimpan di galeri", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    val rf = resultFile
                    if (kind == HdKind.PHOTO && rf != null) {
                        Spacer(Modifier.height(10.dp))
                        AsyncImage(model = rf, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(10.dp)))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text((rf?.let { fmtSize(it.length()) + " · " } ?: "") + resultWhere, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                    val ru = resultUri
                    if (ru != null) {
                        Spacer(Modifier.height(10.dp))
                        HdButton(if (kind == HdKind.PHOTO) "Buka foto" else "Putar video", modifier = Modifier.fillMaxWidth()) {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW).setDataAndType(ru, resultMime)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Text(
                "Memakai layanan web PixelCut (foto) dan PhotoCat (video) lewat jalur non-resmi. Kalau situsnya berubah, minta login, atau kuotanya habis, prosesnya bisa gagal.",
                color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}
