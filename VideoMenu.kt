package com.lexiaa.music

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay

private val QualityDesc = mapOf(
    240 to "Paling hemat data",
    360 to "Hemat data",
    480 to "Standar",
    720 to "HD (bawaan)",
    1080 to "Full HD, paling tajam, boros data"
)

/**
 * Menu titik tiga di halaman nonton video: kualitas, ulangi, kecepatan, timer, layar penuh.
 * Kualitas yang dipilih kepake langsung (video dimuat ulang dari posisi yang sama).
 */
@Composable
fun VideoMenu(ctrl: PlayerController, full: Boolean, onFull: () -> Unit, onClose: () -> Unit) {
    var page by remember { mutableStateOf("") }
    var left by remember { mutableStateOf("") }
    LaunchedEffect(SleepTimer.endAt) {
        while (SleepTimer.endAt > 0) { left = fmt(SleepTimer.endAt - SystemClock.elapsedRealtime()); delay(1000) }
        left = ""
    }
    when (page) {
        "quality" -> PickDialog(
            "Kualitas video", VideoHeights.map { "${it}p" to (QualityDesc[it] ?: "") },
            VideoHeights.indexOf(ctrl.videoH), onClose
        ) { ctrl.changeVideoQuality(VideoHeights[it]); onClose() }
        "speed" -> SpeedDialog(ctrl.speed, { ctrl.changeSpeed(it) }, onClose)
        "timer" -> TimerDialog(left, onClose)
        "fx" -> AudioFxDialog(onClose)
        else -> GlassDialog(onClose, maxWidth = 360.dp) {
            GlassTitle("Pengaturan video")
            val maxH = (LocalConfiguration.current.screenHeightDp - 200).coerceIn(120, 380).dp
            Column(Modifier.padding(top = 8.dp).heightIn(max = maxH).verticalScroll(rememberScrollState())) {
                val repeatOn = ctrl.repeat == Player.REPEAT_MODE_ONE
                VmItem(Icons.Rounded.HighQuality, "Kualitas", "${ctrl.videoH}p") { page = "quality" }
                VmItem(Icons.Rounded.RepeatOne, "Ulangi video", if (repeatOn) "Nyala" else "Mati", highlight = repeatOn) {
                    ctrl.setRepeatOne(!repeatOn)
                }
                VmItem(Icons.Rounded.Speed, "Kecepatan", speedLabel(ctrl.speed)) { page = "speed" }
                VmItem(Icons.Rounded.Equalizer, tx("Equalizer & efek audio"), AudioFx.summary(), highlight = AudioFx.cfg.active) { page = "fx" }
                VmItem(Icons.Rounded.Timer, "Timer tidur", left.ifEmpty { "Mati" }, highlight = left.isNotEmpty()) { page = "timer" }
                VmItem(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (full) "Keluar layar penuh" else "Layar penuh", "") {
                    onClose(); onFull()
                }
            }
            GlassActions { GlassPrimary("Tutup", onClose) }
        }
    }
}

@Composable
private fun VmItem(icon: ImageVector, title: String, value: String, highlight: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (highlight) Color(0xFFFF5C7A) else Color.White, modifier = Modifier.size(22.dp))
        Text(title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        if (value.isNotEmpty()) Text(value, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
}
