package com.lexiaa.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ToolsBg = Color(0xFF090B12)
private val ToolsCard = Color(0xFF151925)
private val ToolsMuted = Color(0xFF9AA3B5)

@Composable
fun LexiaaToolsApp(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf("shortlink") }
    var url by remember { mutableStateOf("") }
    var emojis by remember { mutableStateOf("😂,,,") }
    var turnstile by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<LexiaaToolsApi.ToolResult?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    fun runTool(block: () -> LexiaaToolsApi.ToolResult) {
        if (busy) return
        busy = true; error = null; result = null; showRaw = false
        scope.launch {
            try { result = withContext(Dispatchers.IO) { block() } }
            catch (e: Exception) { error = e.message ?: "Terjadi kesalahan" }
            finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().background(ToolsBg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Lexiaa Tools", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("Shortlink dan WhatsApp Channel", color = ToolsMuted, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolTab("Shortlink", section == "shortlink", Modifier.weight(1f)) { section = "shortlink"; result = null; error = null }
            ToolTab("WA Reaction", section == "reaction", Modifier.weight(1f)) { section = "reaction"; result = null; error = null }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (section == "shortlink") {
                ToolInfo("Shortlink tools", "Masukkan URL yang memang boleh lu akses. Respons provider akan ditampilkan apa adanya.")
                OutlinedTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("URL shortlink") }, placeholder = { Text("https://...") }, singleLine = true)
                ToolAction("Fazzcode Bypass", busy) { runTool { LexiaaToolsApi.fazzcodeBypass(url) } }
                ToolAction("Fazzcode RIP Bypass", busy) { runTool { LexiaaToolsApi.fazzcodeRipBypass(url) } }
                ToolAction("Sylvatica Linkvertise", busy) { runTool { LexiaaToolsApi.sylvaticaLinkvertise(url) } }
                Text("Catatan: parameter input Fazzcode belum dikonfirmasi dokumentasinya. Tombol memakai parameter `url` untuk GET dan `param` untuk POST sesuai contoh yang tersedia.", color = ToolsMuted, fontSize = 11.sp)
            } else {
                ToolInfo("WhatsApp Channel Reaction", "Request mengikuti endpoint, method, header, dan nama field dari script Khafa. Token verifikasi harus asli dan valid.")
                OutlinedTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("URL channel WhatsApp") }, placeholder = { Text("https://whatsapp.com/channel/...") }, singleLine = true)
                OutlinedTextField(value = emojis, onValueChange = { emojis = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Emoji (pisahkan dengan koma)") }, singleLine = true)
                OutlinedTextField(value = turnstile, onValueChange = { turnstile = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Turnstile token valid") }, placeholder = { Text("Token dari verifikasi resmi Keyyss") }, singleLine = true)
                Text("Fingerprint instalasi: ${LexiaaToolsApi.installationFingerprint(context)}", color = ToolsMuted, fontSize = 11.sp)
                ToolAction("Kirim Reaction", busy) {
                    runTool { LexiaaToolsApi.keyyssReaction(url, emojis, turnstile, LexiaaToolsApi.installationFingerprint(context)) }
                }
                Text("Lexiaa tidak membuat token palsu atau mengganti fingerprint untuk menghindari cooldown. Kalau token kosong/tidak valid, request tidak dikirim.", color = ToolsMuted, fontSize = 11.sp)
            }

            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White)
            error?.let { ToolResultCard("Gagal", it, isError = true) }
            result?.let { r ->
                ToolResultCard(r.title, r.detail)
                TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Sembunyikan JSON" else "Lihat respons JSON") }
                if (showRaw) Text(r.raw, color = ToolsMuted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ToolTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(14.dp), color = if (selected) Color.White else ToolsCard) {
        Box(Modifier.padding(vertical = 12.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(label, color = if (selected) ToolsBg else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ToolInfo(title: String, description: String) {
    Column(Modifier.fillMaxWidth().background(ToolsCard, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(description, color = ToolsMuted, fontSize = 12.sp)
    }
}

@Composable
private fun ToolAction(label: String, busy: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = ToolsBg)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToolResultCard(title: String, detail: String, isError: Boolean = false) {
    Column(Modifier.fillMaxWidth().background(ToolsCard, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, color = if (isError) Color(0xFFFF8A80) else Color.White, fontWeight = FontWeight.Bold)
        Text(detail, color = ToolsMuted, fontSize = 12.sp)
    }
}
