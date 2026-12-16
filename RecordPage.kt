package com.lexiaa.music

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun RecPill(text: String, on: Boolean, modifier: Modifier, tap: () -> Unit) {
    val bg by animateColorAsState(if (on) Color.White else Color.White.copy(alpha = 0.08f), label = "bg")
    Box(modifier.pressable(0.94f, tap).clip(CircleShape).background(bg).padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (on) Color(0xFF0B0E17) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RecCard(index: Int, title: String, content: @Composable RowScope.() -> Unit) = Entrance(index) {
    Column(Modifier.fillMaxWidth().liquidGlass().padding(16.dp)) {
        Text(title, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun RecordPage(nav: ProfNav) {
    val ctx = LocalContext.current
    var res by remember { mutableIntStateOf(1080) }
    var fps by remember { mutableIntStateOf(60) }
    var sound by remember { mutableStateOf(Build.VERSION.SDK_INT >= 29) }
    var mic by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(true) }
    @Suppress("DEPRECATION")
    val hz = remember { (ctx as? Activity)?.windowManager?.defaultDisplay?.supportedModes?.maxOf { it.refreshRate }?.toInt()?.plus(1) ?: 61 }
    val fpsList = remember(res) { listOf(30, 60, 90, 120).filter { it <= hz && supported(ctx, res, it) }.ifEmpty { listOf(30) } }
    LaunchedEffect(fpsList) { if (fps !in fpsList) fps = fpsList.last() }

    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == Activity.RESULT_OK && d != null) {
            ctx.startForegroundService(Intent(ctx, ScreenRecordService::class.java)
                .putExtra("code", r.resultCode).putExtra("data", d).putExtra("res", res).putExtra("fps", fps)
                .putExtra("sound", sound).putExtra("mic", mic).putExtra("hide", hide))
            (ctx as? Activity)?.moveTaskToBack(true)
        }
    }
    fun ask() = projection.launch(ctx.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!(sound || mic) || granted(Manifest.permission.RECORD_AUDIO)) ask()
    }
    fun begin() {
        if (Build.VERSION.SDK_INT < 26) return
        if (!Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            return
        }
        val need = buildList {
            if (sound || mic) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filterNot { granted(it) }
        if (need.isEmpty()) ask() else perms.launch(need.toTypedArray())
    }

    PageFrame("Rekam layar", { nav.back() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RecCard(1, "Resolusi") { listOf(480, 720, 1080).forEach { RecPill("${it}p", res == it, Modifier.weight(1f)) { res = it } } }
            RecCard(2, "FPS") { fpsList.forEach { RecPill("$it", fps == it, Modifier.weight(1f)) { fps = it } } }
            RecCard(3, "Suara") {
                if (Build.VERSION.SDK_INT >= 29) RecPill("Suara HP", sound, Modifier.weight(1f)) { sound = !sound }
                RecPill("Mikrofon", mic, Modifier.weight(1f)) { mic = !mic }
            }
            RecCard(4, "Tombol saat merekam") {
                RecPill("Sembunyikan", hide, Modifier.weight(1f)) { hide = true }
                RecPill("Tampilkan", !hide, Modifier.weight(1f)) { hide = false }
            }
            Entrance(5) { RecPill("Mulai", true, Modifier.fillMaxWidth()) { begin() } }
        }
    }
}
