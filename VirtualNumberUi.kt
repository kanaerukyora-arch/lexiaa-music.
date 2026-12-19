package com.lexiaa.music

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val VnOk = Color(0xFF69F0AE)
private val VnErr = Color(0xFFFF8A80)
private val VnInk = Color(0xFF0B0E17)

@Composable
private fun VnButton(text: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (!enabled) ChipOff else if (primary) Color.White else ChipOn)
            .pressable(0.97f) { if (enabled) onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (!enabled) Color.White.copy(alpha = .35f) else if (primary) VnInk else Color.White)
    }
}

@Composable
private fun VnChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (selected) ChipOn else ChipOff)
        .pressable(0.96f) { onClick() }.padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text(text, color = Color.White.copy(alpha = if (selected) 1f else .65f), fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Menu Nomor Virtual: tab "Nomor" (pilih satu) dan tab "OTP" (cek OTP masuk untuk nomor yang dipilih). */
@Composable
fun VirtualNumberApp(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val cardShape = RoundedCornerShape(20.dp)

    var tab by rememberSaveable { mutableStateOf(0) }
    var selected by remember { mutableStateOf(VirtualNumberApi.loadSelected(ctx)) }

    // daftar nomor
    val numbers = remember { mutableStateListOf<VNumber>() }
    var page by remember { mutableStateOf(0) }
    var totalPages by remember { mutableStateOf(1) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf("") }

    // cek OTP
    var otpResult by remember { mutableStateOf<VOtpResult?>(null) }
    var otpLoading by remember { mutableStateOf(false) }
    var otpError by remember { mutableStateOf("") }
    var lastChecked by remember { mutableStateOf("") }
    var autoRefresh by remember { mutableStateOf(false) }

    fun toast(msg: String) { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
    fun copy(text: String, what: String) { clipboard.setText(AnnotatedString(text)); toast("$what disalin") }

    fun loadPage(reset: Boolean) {
        if (listLoading) return
        val next = if (reset) 1 else page + 1
        if (!reset && next > totalPages) return
        listLoading = true; listError = ""
        scope.launch {
            try {
                val p = VirtualNumberApi.list(next)
                if (reset) numbers.clear()
                val known = numbers.map { it.id }.toSet()
                numbers.addAll(p.numbers.filter { it.id !in known })
                page = p.page; totalPages = p.totalPages
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                listError = e.message ?: "Gagal memuat daftar nomor."
                HdLog.note("Nomor virtual gagal: ${e.javaClass.simpleName}: ${e.message}")
            } finally { listLoading = false }
        }
    }

    fun checkOtp() {
        val n = selected ?: return
        if (otpLoading) return
        otpLoading = true; otpError = ""
        scope.launch {
            try {
                otpResult = VirtualNumberApi.checkOtp(n)
                lastChecked = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                otpError = e.message ?: "Gagal mengecek OTP."
                HdLog.note("Cek OTP gagal: ${e.javaClass.simpleName}: ${e.message}")
            } finally { otpLoading = false }
        }
    }

    fun select(n: VNumber) {
        selected = n; VirtualNumberApi.saveSelected(ctx, n)
        otpResult = null; otpError = ""; lastChecked = ""
    }

    LaunchedEffect(Unit) { loadPage(true) }

    // Cek sekali saat tab OTP dibuka (atau nomor diganti); kalau auto-refresh nyala, ulangi tiap 10 detik.
    LaunchedEffect(tab, selected?.number, autoRefresh) {
        if (tab == 1 && selected != null) {
            checkOtp()
            while (autoRefresh) { delay(10_000); checkOtp() }
        }
    }

    BackHandler { onClose() }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onClose() }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Nomor Virtual", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Pilih nomor, lalu cek OTP yang masuk", color = Color.White.copy(alpha = .55f), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VnChip("Nomor", tab == 0) { tab = 0 }
                VnChip("Cek OTP", tab == 1) { tab = 1 }
            }
            Spacer(Modifier.height(14.dp))

            // nomor yang sedang dipilih (tampil di dua tab)
            val sel = selected
            Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                Text("Nomor dipilih", color = Color.White.copy(alpha = .55f), fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                if (sel == null) {
                    Text("Belum ada. Pilih salah satu nomor di tab Nomor.", color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
                } else {
                    Text(sel.display, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    if (sel.country.isNotBlank()) Text(sel.countryLabel, color = Color.White.copy(alpha = .55f), fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VnButton("Salin nomor", primary = false, modifier = Modifier.weight(1f)) { copy(sel.display, "Nomor") }
                        if (tab == 0) VnButton("Cek OTP", modifier = Modifier.weight(1f)) { tab = 1 }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (tab == 0) {
                // ------------------------------------------------------------ TAB NOMOR
                if (listError.isNotBlank()) {
                    Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = VnErr)
                            Spacer(Modifier.width(8.dp)); Text("Gagal memuat nomor", color = VnErr, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp)); Text(listError, color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        VnButton("Coba lagi", modifier = Modifier.fillMaxWidth()) { loadPage(numbers.isEmpty()) }
                        Spacer(Modifier.height(8.dp))
                        VnButton("Salin detail error", primary = false, modifier = Modifier.fillMaxWidth()) {
                            copy("Nomor virtual gagal: $listError\n${HdLog.dump()}", "Detail error")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (numbers.isEmpty() && listLoading) {
                    Text("Memuat nomor…", color = Color.White.copy(alpha = .6f), fontSize = 13.sp)
                } else if (numbers.isEmpty() && listError.isBlank()) {
                    Text("Belum ada nomor tersedia.", color = Color.White.copy(alpha = .6f), fontSize = 13.sp)
                }

                numbers.forEach { n ->
                    val isSel = selected?.id == n.id
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).surfaceCard(RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.display, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                            if (n.country.isNotBlank()) Text(n.countryLabel, color = Color.White.copy(alpha = .55f), fontSize = 11.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        VnButton("Salin", primary = false) { copy(n.display, "Nomor") }
                        Spacer(Modifier.width(6.dp))
                        VnButton(if (isSel) "Dipilih" else "Pilih", primary = !isSel, enabled = !isSel) { select(n) }
                    }
                }

                if (numbers.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Halaman $page dari $totalPages · ${numbers.size} nomor dimuat",
                        color = Color.White.copy(alpha = .45f), fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (page < totalPages) {
                            VnButton(if (listLoading) "Memuat…" else "Muat lagi", enabled = !listLoading, modifier = Modifier.weight(1f)) { loadPage(false) }
                        }
                        VnButton("Muat ulang", primary = false, enabled = !listLoading, modifier = Modifier.weight(1f)) { loadPage(true) }
                    }
                } else if (listError.isBlank() && !listLoading) {
                    Spacer(Modifier.height(8.dp))
                    VnButton("Muat ulang", primary = false, modifier = Modifier.fillMaxWidth()) { loadPage(true) }
                }
            } else {
                // -------------------------------------------------------------- TAB OTP
                if (sel == null) {
                    Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                        Text("Pilih nomor virtual dulu. Cek OTP hanya untuk nomor yang kamu pilih.", color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        VnButton("Pilih nomor", modifier = Modifier.fillMaxWidth()) { tab = 0 }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        VnButton(if (otpLoading) "Mengecek…" else "Cek OTP sekarang", enabled = !otpLoading, modifier = Modifier.weight(1f)) { checkOtp() }
                        VnChip("Auto 10 dtk", autoRefresh) { autoRefresh = !autoRefresh }
                    }
                    if (lastChecked.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Terakhir dicek $lastChecked", color = Color.White.copy(alpha = .45f), fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(12.dp))

                    if (otpError.isNotBlank()) {
                        Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = VnErr)
                                Spacer(Modifier.width(8.dp)); Text("Cek OTP gagal", color = VnErr, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp)); Text(otpError, color = Color.White.copy(alpha = .85f), fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            VnButton("Salin detail error", primary = false, modifier = Modifier.fillMaxWidth()) {
                                copy("Cek OTP gagal: $otpError\n${HdLog.dump()}", "Detail error")
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    val res = otpResult
                    if (res != null) {
                        if (res.otps.isEmpty()) {
                            Column(Modifier.fillMaxWidth().surfaceCard(cardShape).padding(16.dp)) {
                                Text("Belum ada OTP masuk", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text("Pakai nomor ini untuk mendaftar, lalu cek lagi beberapa detik kemudian.", color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = VnOk)
                                Spacer(Modifier.width(8.dp))
                                Text("${res.otps.size} OTP masuk", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(10.dp))
                            res.otps.forEach { otp ->
                                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).surfaceCard(RoundedCornerShape(16.dp)).padding(14.dp)) {
                                    val code = otp.code
                                    if (code != null) {
                                        Text(code, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    otp.fields.filter { code == null || it.second != code }.forEach { (k, v) ->
                                        Text("$k: $v", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    VnButton(if (code != null) "Salin kode" else "Salin isi", primary = false, modifier = Modifier.fillMaxWidth()) {
                                        copy(code ?: otp.raw, if (code != null) "Kode" else "Isi OTP")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Text("Nomor ini bersifat publik dan dipakai bersama: siapa pun bisa melihat OTP-nya. Jangan dipakai untuk akun penting seperti bank, e-wallet, atau akun utama.",
                color = Color.White.copy(alpha = .4f), fontSize = 11.sp)
            Spacer(Modifier.height(30.dp))
        }
    }
}
