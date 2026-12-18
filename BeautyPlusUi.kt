package com.lexiaa.music

import android.content.Intent
import android.graphics.BitmapFactory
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

@Composable
private fun BpBar() {
    val infinite = rememberInfiniteTransition(label = "bpbar")
    val sweep by infinite.animateFloat(0.15f, 0.85f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "sweep")
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(TrackOff)) {
        Box(Modifier.fillMaxWidth(sweep).fillMaxHeight().background(Color.White))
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

/** Layar penuh "BeautyPlus AI HD" */
@Composable
fun BeautyPlusApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var input by remember { mutableStateOf<HdInput?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var phase by remember { mutableStateOf(BpPhase.IDLE) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var savedLocation by remember { mutableStateOf("") }
    var showResult by remember { mutableStateOf(true) }
    var confirmUpload by remember { mutableStateOf(false) }
    var consented by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun cancelWork() {
        job?.cancel()
        phase = BpPhase.IDLE
        status = ""
    }

    fun startEnhance() {
        val selected = input ?: return
        phase = BpPhase.WORKING
        error = ""
        output = null
        outputUri = null
        status = "Menyiapkan foto…"
        job = scope.launch {
            try {
                val (file, uri, location) = BeautyPlusApi.enhance(ctx, selected.file) { message -> scope.launch { status = message } }
                output = file
                outputUri = uri
                savedLocation = location
                showResult = true
                phase = BpPhase.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HdLog.note("BeautyPlus gagal: ${e.javaClass.simpleName}: ${e.message}")
                error = e.message ?: "Terjadi kesalahan saat memproses foto."
                phase = BpPhase.ERROR
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                val imported = HdFiles.import(ctx, uri, HdKind.PHOTO)
                if (imported.ext.lowercase() !in setOf("jpg", "jpeg", "png", "webp")) {
                    imported.file.delete()
                    throw IllegalArgumentException("Format foto yang didukung: JPG, PNG, dan WEBP.")
                }
                if (imported.file.length() > 20L * 1024 * 1024) {
                    imported.file.delete()
                    throw IllegalArgumentException("Ukuran foto maksimal 20 MB.")
                }
                input?.file?.delete()
                input = imported
                output = null
                outputUri = null
                error = ""
                status = ""
                savedLocation = ""
                phase = BpPhase.IDLE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Gagal membuka foto."
                phase = BpPhase.ERROR
            }
        }
    }

    fun pick() {
        if (phase != BpPhase.WORKING) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
            title = { Text("Izinkan unggah foto?") },
            text = {
                Text("Foto pilihan akan diunggah ke pone.rs sebagai tautan publik, lalu dikirim ke API Dinonic BeautyPlus untuk diproses. Jangan lanjutkan jika foto bersifat pribadi atau sensitif.")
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
                    Text("Pertajam dan perjelas foto otomatis", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BpPill("AI HD")
                BpPill("JPG · PNG · WEBP")
                BpPill("Maks 20 MB")
            }
            Spacer(Modifier.height(16.dp))

            // ---- pilih foto
            val source = input
            if (source == null) {
                Box(
                    Modifier.fillMaxWidth().height(210.dp).surfaceCard(cardShape)
                        .pressable(0.98f) { pick() },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(IconBg), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Pilih foto dari galeri", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Ketuk di sini untuk mulai", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(12.dp)) {
                    Box(Modifier.fillMaxWidth()) {
                        AsyncImage(
                            model = source.file, contentDescription = "Foto asli",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(photoShape)
                        )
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
                    val srcDims = remember(source.file) { bpDims(source.file) }
                    Text(
                        listOfNotNull(srcDims, bpSize(source.sizeBytes)).joinToString(" · "),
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
                    "Foto diunggah sementara ke pone.rs (tautan publik), lalu diproses API Dinonic. Hindari foto pribadi atau sensitif.",
                    color = BpWarn.copy(alpha = 0.9f), fontSize = 11.sp, lineHeight = 16.sp
                )
            }

            // ---- tombol utama
            Spacer(Modifier.height(18.dp))
            BpButton(
                if (phase == BpPhase.WORKING) "Batal" else "Tingkatkan dengan AI",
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
                    BpBar()
                    Spacer(Modifier.height(10.dp))
                    Text(status, color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("Biarkan layar ini tetap terbuka sampai selesai.", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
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
                        clipboard.setText(AnnotatedString("BeautyPlus gagal: $error\n\n" + HdLog.dump()))
                    }
                }
            }

            // ---- selesai
            val result = output
            if (phase == BpPhase.DONE && result != null) {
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
                        AsyncImage(
                            model = shown, contentDescription = if (showResult) "Hasil BeautyPlus HD" else "Foto asli",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(photoShape)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    val outDims = remember(result) { bpDims(result) }
                    val srcDims2 = remember(input?.file) { input?.file?.let { bpDims(it) } }
                    val resolution = if (srcDims2 != null && outDims != null) "$srcDims2 → $outDims" else outDims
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
                        BpButton("Buka foto", modifier = Modifier.fillMaxWidth()) {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW).setDataAndType(viewUri, "image/jpeg")
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    BpButton("Proses foto lain", primary = false, modifier = Modifier.fillMaxWidth()) {
                        output = null
                        outputUri = null
                        input?.file?.delete()
                        input = null
                        status = ""
                        phase = BpPhase.IDLE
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
