package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private val BeautyBg = Color(0xFF080B14)
private val BeautyCard = Color(0xFF171D2B)
private val BeautyAccent = Color(0xFF9B8CFF)

@Composable
fun BeautyPlusApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf<HdInput?>(null) }
    var output by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var savedLocation by remember { mutableStateOf("") }
    var confirmUpload by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun startEnhance() {
        val selected = input ?: return
        busy = true
        error = ""
        output = null
        status = "Menyiapkan foto…"
        job = scope.launch {
            try {
                val (file, location) = BeautyPlusApi.enhance(ctx, selected.file) { message -> scope.launch { status = message } }
                output = file
                savedLocation = location
                status = "Selesai! Hasil sudah disimpan ke galeri."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Terjadi kesalahan saat memproses foto."
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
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
                error = ""
                status = ""
                savedLocation = ""
            } catch (e: Exception) {
                error = e.message ?: "Gagal membuka foto."
            }
        }
    }

    BackHandler {
        if (busy) {
            job?.cancel()
            busy = false
            status = "Proses dibatalkan."
        } else onClose()
    }

    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            input?.file?.delete()
            // Keep the final file in app cache; it is already saved in the public gallery.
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
                TextButton(onClick = { confirmUpload = false; startEnhance() }) {
                    Text("Setuju & proses")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUpload = false }) { Text("Batal") }
            },
            containerColor = BeautyCard,
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = .8f)
        )
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF17152D), BeautyBg, BeautyBg)))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = {
                    if (busy) { job?.cancel(); busy = false } else onClose()
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                }
                Spacer(Modifier.width(6.dp))
                Column {
                    Text("BeautyPlus AI HD", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("Tingkatkan kualitas foto dengan AI", color = Color.White.copy(alpha = .58f), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(18.dp))

            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(BeautyCard).padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = BeautyAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("AI Photo Enhancer", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Pilih foto JPG, PNG, atau WEBP. Lexiaa akan mengunggah foto ke layanan hosting publik agar API BeautyPlus bisa membacanya, lalu mengunduh hasil JPEG.",
                    color = Color.White.copy(alpha = .72f), fontSize = 12.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Privasi: foto akan dikirim ke pone.rs dan API Dinonic untuk diproses. Gunakan hanya foto yang memang boleh dibagikan ke layanan pihak ketiga.",
                    color = Color(0xFFFFD18A), fontSize = 11.sp, lineHeight = 16.sp
                )
            }

            Spacer(Modifier.height(16.dp))
            val source = input
            if (source == null) {
                Column(
                    Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(18.dp))
                        .background(BeautyCard).then(Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Image, null, tint = Color.White.copy(alpha = .8f), modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Belum ada foto dipilih", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("JPG · PNG · WEBP · Maksimal 20 MB", color = Color.White.copy(alpha = .5f), fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    BeautyButton("Pilih foto dari galeri", modifier = Modifier.padding(horizontal = 18.dp)) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(BeautyCard).padding(12.dp)) {
                    Text("Foto asli", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    AsyncImage(
                        model = source.file, contentDescription = "Foto asli",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(source.name, color = Color.White.copy(alpha = .65f), fontSize = 11.sp, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                    BeautyButton("Ganti foto", primary = false, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            if (source != null) {
                BeautyButton(
                    if (busy) "Batalkan proses" else "Mulai BeautyPlus HD",
                    enabled = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) { job?.cancel(); busy = false; status = "Proses dibatalkan." }
                    else confirmUpload = true
                }
            }

            if (busy) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = BeautyAccent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(status, color = Color.White, fontSize = 13.sp)
                }
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF3A2028)).padding(14.dp)) {
                    Text("Proses gagal", color = Color(0xFFFF9B9B), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(5.dp))
                    Text(error, color = Color.White, fontSize = 12.sp, lineHeight = 17.sp)
                    Spacer(Modifier.height(10.dp))
                    BeautyButton("Coba lagi", primary = false, modifier = Modifier.fillMaxWidth()) { startEnhance() }
                }
            }

            output?.let { result ->
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(BeautyCard).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF69E6A6))
                        Spacer(Modifier.width(8.dp))
                        Text("Hasil BeautyPlus HD", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    AsyncImage(
                        model = result, contentDescription = "Hasil BeautyPlus HD",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Tersimpan di galeri · $savedLocation", color = Color.White.copy(alpha = .65f), fontSize = 11.sp)
                    Spacer(Modifier.height(10.dp))
                    BeautyButton("Proses foto lain", primary = false, modifier = Modifier.fillMaxWidth()) {
                        output = null
                        input?.file?.delete()
                        input = null
                        status = ""
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}


@Composable
private fun BeautyButton(
    text: String,
    primary: Boolean = true,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) BeautyAccent else Color(0xFF293247),
            contentColor = Color.White,
            disabledContainerColor = Color(0xFF34394A),
            disabledContentColor = Color.White.copy(alpha = .45f)
        )
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}
