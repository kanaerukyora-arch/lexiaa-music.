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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// =====================================================================================
//  TEKS KE GAMBAR - UI. Tulis prompt -> tunggu (polling tiap 5 detik) -> gambar muncul -> simpan.
//  Komponen kaca Mg* (MangaUi) dipakai ulang biar gayanya sama dengan menu lain.
// =====================================================================================

private class TiState {
    var prompt by mutableStateOf("")
    var negative by mutableStateOf("")
    var showNeg by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var status by mutableStateOf("")
    var result by mutableStateOf<TxtImgResult?>(null)
    var error by mutableStateOf<String?>(null)
}

@Composable
fun TextToImageApp(onClose: () -> Unit) {
    val s = remember { TiState() }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }

    fun run() {
        if (s.prompt.isBlank() || s.loading) return
        s.loading = true; s.error = null; s.result = null; s.status = "Membuat tugas…"
        job = scope.launch {
            try { s.result = TxtImg.generate(s.prompt, s.negative) { s.status = it } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.error = e.message ?: "Gagal membuat gambar" }
            s.loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        TextToImageHome(s, onRun = ::run, onClose = onClose)
    }
    BackHandler { job?.cancel(); onClose() }
}

@Composable
private fun TextToImageHome(s: TiState, onRun: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MgIcon(Icons.AutoMirrored.Rounded.ArrowBack, 40) { onClose() }
                    Text(tx("Teks ke Gambar"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
                }
                Box(
                    Modifier.padding(top = 14.dp).fillMaxWidth().mgGlass(RoundedCornerShape(20.dp), 0.08f).padding(16.dp)
                ) {
                    if (s.prompt.isEmpty()) Text(tx("Deskripsikan gambar yang kamu mau (lebih bagus pakai bahasa Inggris)…"), color = MgMuted, fontSize = 15.sp)
                    BasicTextField(
                        s.prompt, { if (it.length <= 1000) s.prompt = it },
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp)
                    )
                }
                Text(
                    tx(if (s.showNeg) "Sembunyikan prompt negatif" else "+ Prompt negatif (opsional)"),
                    color = MgMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp, start = 4.dp).pressable(0.95f) { s.showNeg = !s.showNeg }
                )
                if (s.showNeg) Box(
                    Modifier.padding(top = 8.dp).fillMaxWidth().mgGlass(RoundedCornerShape(20.dp), 0.06f).padding(16.dp)
                ) {
                    if (s.negative.isEmpty()) Text(tx("Hal yang TIDAK ingin muncul (kosongkan untuk bawaan)"), color = MgMuted, fontSize = 14.sp)
                    BasicTextField(
                        s.negative, { if (it.length <= 500) s.negative = it },
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    )
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tx(if (s.loading) "Membuat…" else "Buat gambar"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) { onRun() }.clip(CircleShape)
                            .background(if (s.loading || s.prompt.isBlank()) Color.White.copy(alpha = 0.45f) else Color.White)
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    )
                    if (s.prompt.isNotEmpty() && !s.loading) Text(
                        tx("Hapus"), color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.pressable(0.95f) { s.prompt = ""; s.negative = ""; s.result = null; s.error = null }
                            .mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                    )
                }
            }
        }
        when {
            s.loading -> {
                item { Skeleton(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(20.dp)) }
                item { Text(tx(s.status), color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            }
            s.error != null -> item {
                Column(
                    Modifier.fillMaxWidth().mgGlass(RoundedCornerShape(24.dp), 0.07f).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(tx("Gagal membuat gambar"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.error ?: "", color = MgMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            tx("Coba lagi"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.pressable(0.95f) { onRun() }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                        Text(
                            tx("Salin log"), color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.pressable(0.95f) {
                                clip.setText(AnnotatedString(TxtImg.dump()))
                                Toast.makeText(ctx, tx("Log disalin"), Toast.LENGTH_SHORT).show()
                            }.mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            s.result != null -> {
                val r = s.result!!
                item {
                    AsyncImage(
                        model = r.imageUrl, contentDescription = null, contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF12162A))
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            tx("Simpan"), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.pressable(0.95f) { tiSave(ctx, r) }.clip(CircleShape).background(Color.White).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                        Text(
                            tx("Salin link"), color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.pressable(0.95f) {
                                clip.setText(AnnotatedString(r.imageUrl))
                                Toast.makeText(ctx, tx("Link disalin"), Toast.LENGTH_SHORT).show()
                            }.mgGlass(CircleShape, 0.12f).padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                }
                item {
                    Text(
                        tx("Simpan gambarnya segera, link dari layanan pihak ketiga bisa kedaluwarsa."),
                        color = MgMuted, fontSize = 11.sp
                    )
                }
            }
            else -> item {
                Text(
                    tx("Tulis deskripsi gambar, lalu ketuk Buat gambar. Prosesnya sekitar setengah sampai dua menit."),
                    color = MgMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

private fun tiSave(ctx: Context, r: TxtImgResult) {
    try {
        val ext = r.imageUrl.substringBefore('?').substringAfterLast('.', "").lowercase().takeIf { it in setOf("png", "jpg", "jpeg", "webp") } ?: "png"
        val name = "txt2img_${System.currentTimeMillis()}.$ext"
        val req = DownloadManager.Request(Uri.parse(r.imageUrl))
            .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Lexiaa/$name")
            .addRequestHeader("User-Agent", TxtImg.UA)
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        Toast.makeText(ctx, tx("Mengunduh… cek notifikasi"), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        TxtImg.note("simpan gagal: ${e.message} url=${r.imageUrl}")
        Toast.makeText(ctx, tx("Unduhan gagal dimulai"), Toast.LENGTH_SHORT).show()
    }
}
