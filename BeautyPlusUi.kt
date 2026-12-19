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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
private enum class HdEngine(val label: String) { BEAUTY("BeautyPlus"), REMINI("Remini") }

@Composable
private fun BpPill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(ChipOff).padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(text, color = Color.White.copy(alpha = .72f), fontSize = 11.sp)
    }
}
private val BpOk = Color(0xFF69F0AE)
private val BpErr = Color(0xFFFF8A80)
private val BpInk = Color(0xFF0B0E17)

@Composable
private fun BpButton(text: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (!enabled) ChipOff else if (primary) Color.White else ChipOn)
            .pressable(0.97f) { if (enabled) onClick() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = if (!enabled) Color.White.copy(alpha = .35f) else if (primary) BpInk else Color.White)
    }
}

@Composable
private fun BpChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (selected) ChipOn else ChipOff)
        .pressable(0.96f) { onClick() }.padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text(text, color = Color.White.copy(alpha = if (selected) 1f else .65f), fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun BpBar() {
    val transition = rememberInfiniteTransition(label = "hd-progress")
    val width by transition.animateFloat(.18f, .82f,
        infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Reverse), label = "hd-progress-width")
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(TrackOff)) {
        Box(Modifier.fillMaxWidth(width).fillMaxHeight().background(Color.White))
    }
}

/** Satu menu HD berisi dua mesin foto: BeautyPlus dan Remini. */
@Composable
fun BeautyPlusApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var engine by remember { mutableStateOf(HdEngine.BEAUTY) }
    var input by remember { mutableStateOf<HdInput?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var phase by remember { mutableStateOf(BpPhase.IDLE) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var savedLocation by remember { mutableStateOf("") }
    var showResult by remember { mutableStateOf(true) }
    var confirmUpload by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun resetResult() {
        output = null; outputUri = null; error = ""; status = ""; savedLocation = ""; phase = BpPhase.IDLE
    }
    fun cancelWork() { job?.cancel(); phase = BpPhase.IDLE; status = "" }
    fun switchEngine(next: HdEngine) {
        if (phase == BpPhase.WORKING || engine == next) return
        input?.file?.delete(); input = null; resetResult(); engine = next
    }
    fun startEnhance() {
        val selected = input ?: return
        phase = BpPhase.WORKING; error = ""; output = null; outputUri = null
        status = "Menyiapkan foto…"
        job = scope.launch {
            try {
                val result = if (engine == HdEngine.BEAUTY) {
                    BeautyPlusApi.enhance(ctx, selected.file) { message -> scope.launch { status = message } }
                } else {
                    ReminiApi.enhance(ctx, selected.file) { message -> scope.launch { status = message } }
                }
                output = result.first; outputUri = result.second; savedLocation = result.third
                showResult = true; phase = BpPhase.DONE; status = "Selesai"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = e.message ?: "Pemrosesan foto gagal."
                HdLog.note("${engine.label} gagal: ${e.javaClass.simpleName}: ${e.message}")
                phase = BpPhase.ERROR
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                val imported = HdFiles.import(ctx, uri, HdKind.PHOTO)
                if (imported.ext.lowercase() !in setOf("jpg", "jpeg", "png", "webp")) {
                    imported.file.delete(); throw IllegalArgumentException("Format foto yang didukung: JPG, PNG, dan WEBP.")
                }
                if (imported.file.length() > 20L * 1024 * 1024) {
                    imported.file.delete(); throw IllegalArgumentException("Ukuran foto maksimal 20 MB.")
                }
                input?.file?.delete(); input = imported; resetResult()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Gagal membuka foto."; phase = BpPhase.ERROR }
        }
    }
    fun pickPhoto() {
        if (phase != BpPhase.WORKING) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    BackHandler { if (phase == BpPhase.WORKING) cancelWork() else onClose() }
    DisposableEffect(Unit) {
        onDispose { job?.cancel(); input?.file?.delete() }
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text("Izinkan unggah foto?") },
            text = { Text("Foto akan diunggah sementara ke pone.rs sebagai tautan publik, lalu dikirim ke API Dinonic ${engine.label} untuk diproses. Jangan lanjutkan dengan foto pribadi atau sensitif.") },
            confirmButton = { TextButton(onClick = { confirmUpload = false; startEnhance() }) { Text("Setuju & proses") } },
            dismissButton = { TextButton(onClick = { confirmUpload = false }) { Text("Batal") } },
            containerColor = DialogBg, titleContentColor = Color.White, textContentColor = Color.White.copy(alpha = .8f)
        )
    }

    val cardShape = RoundedCornerShape(20.dp)
    val photoShape = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { if (phase == BpPhase.WORKING) cancelWork(); onClose() }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("HD BeautyPlus", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Tingkatkan kualitas foto dengan AI", color = Color.White.copy(alpha = .55f), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BpChip("BeautyPlus HD", engine == HdEngine.BEAUTY) { switchEngine(HdEngine.BEAUTY) }
                BpChip("Remini HD", engine == HdEngine.REMINI) { switchEngine(HdEngine.REMINI) }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BpPill("JPG · PNG · WEBP")
                BpPill("Maks 20 MB")
            }
            Spacer(Modifier.height(16.dp))

            val source = input
            if (source == null) {
                Column(Modifier.fillMaxWidth().height(210.dp).surfaceCard(cardShape)
                    .pressable(0.98f) { pickPhoto() }, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(60.dp).clip(CircleShape).background(IconBg), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Pilih foto dari galeri", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("Ketuk di sini untuk memilih gambar", color = Color.White.copy(alpha = .5f), fontSize = 12.sp)
                }
            } else {
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(12.dp)) {
                    AsyncImage(model = source.file, contentDescription = "Foto asli", modifier = Modifier.fillMaxWidth()
                        .heightIn(max = 340.dp).clip(photoShape))
                    Spacer(Modifier.height(10.dp))
                    Text(source.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("${source.sizeBytes / 1024} KB", color = Color.White.copy(alpha = .5f), fontSize = 11.sp)
                    Spacer(Modifier.height(10.dp))
                    BpButton("Ganti foto", primary = false, modifier = Modifier.fillMaxWidth()) { pickPhoto() }
                }
                Spacer(Modifier.height(12.dp))
                BpButton(if (phase == BpPhase.WORKING) "Memproses…" else "Tingkatkan dengan ${engine.label}",
                    enabled = phase != BpPhase.WORKING, modifier = Modifier.fillMaxWidth()) { confirmUpload = true }
            }

            if (phase == BpPhase.WORKING) {
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                    Text(status.ifBlank { "Memproses foto…" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp)); BpBar()
                    Spacer(Modifier.height(12.dp))
                    BpButton("Batal", primary = false, modifier = Modifier.fillMaxWidth()) { cancelWork() }
                }
            }

            if (phase == BpPhase.ERROR) {
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = BpErr)
                        Spacer(Modifier.width(8.dp)); Text("Proses gagal", color = BpErr, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp)); Text(error, color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    if (input != null) BpButton("Coba lagi", modifier = Modifier.fillMaxWidth()) { confirmUpload = true }
                    Spacer(Modifier.height(8.dp))
                    BpButton("Salin detail error", primary = false, modifier = Modifier.fillMaxWidth()) {
                        clipboard.setText(AnnotatedString("${engine.label} gagal: $error\n${HdLog.dump()}"))
                    }
                }
            }

            val result = output
            if (phase == BpPhase.DONE && result != null) {
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = BpOk)
                        Spacer(Modifier.width(8.dp)); Text("Selesai · tersimpan di galeri", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BpChip("Hasil", showResult) { showResult = true }
                        BpChip("Asli", !showResult) { showResult = false }
                    }
                    Spacer(Modifier.height(10.dp))
                    AsyncImage(model = if (showResult) result else input?.file, contentDescription = "Pratinjau foto",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(photoShape))
                    Spacer(Modifier.height(8.dp))
                    Text("${result.length() / 1024} KB · $savedLocation", color = Color.White.copy(alpha = .55f), fontSize = 11.sp)
                    outputUri?.let { uri ->
                        Spacer(Modifier.height(10.dp))
                        BpButton("Buka hasil foto", modifier = Modifier.fillMaxWidth()) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    BpButton("Proses foto lain", primary = false, modifier = Modifier.fillMaxWidth()) {
                        input?.file?.delete(); input = null; resetResult()
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("Foto akan diunggah sementara ke Pone.rs dan diproses oleh API Dinonic ${engine.label}. Jangan unggah gambar sensitif.",
                color = Color.White.copy(alpha = .4f), fontSize = 11.sp)
            Spacer(Modifier.height(30.dp))
        }
    }
}
