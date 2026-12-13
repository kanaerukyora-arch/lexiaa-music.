package com.lexiaa.music

import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Timer tidur: begitu waktunya habis, musik di-pause. onFire dipasang PlaybackService. */
object SleepTimer {
    var endAt by mutableLongStateOf(0L); private set
    var onFire: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (endAt == 0L) return
            if (SystemClock.elapsedRealtime() >= endAt) { endAt = 0L; onFire?.invoke() }
            else handler.postDelayed(this, 1000)
        }
    }
    fun start(minutes: Int) { cancel(); endAt = SystemClock.elapsedRealtime() + minutes * 60_000L; handler.post(tick) }
    fun cancel() { handler.removeCallbacks(tick); endAt = 0L }
}

val LyricFonts = listOf("Bawaan", "Serif", "Mono", "Kursif", "Santai", "Ramping")
fun lyricFamily(i: Int): FontFamily? = when (i) {
    1 -> FontFamily.Serif
    2 -> FontFamily.Monospace
    3 -> FontFamily.Cursive
    4 -> FontFamily(Typeface.create("casual", Typeface.BOLD))
    5 -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))
    else -> null
}

/** Menu titik tiga: panel kaca di kanan bawah */
@Composable
fun PlayerMenu(ctrl: PlayerController, store: Store, song: Song, onArtist: () -> Unit, onQueue: () -> Unit, onLyrics: () -> Unit, onClose: () -> Unit) {
    var page by remember { mutableStateOf("") }
    var left by remember { mutableStateOf("") }
    LaunchedEffect(SleepTimer.endAt) {
        while (SleepTimer.endAt > 0) { left = fmt(SleepTimer.endAt - SystemClock.elapsedRealtime()); delay(1000) }
        left = ""
    }
    BackHandler { onClose() }
    when (page) {
        "style" -> PickDialog("Gaya suara", SoundStyle.entries.map { it.title to it.desc }, ctrl.style.ordinal, onClose) { ctrl.changeStyle(SoundStyle.entries[it]) }
        "font" -> PickDialog("Font lirik", LyricFonts.mapIndexed { i, s -> s to "" }, store.lyricFont, onClose, { lyricFamily(it) }) { store.chooseLyricFont(it) }
        "mode" -> PickDialog("Nyala lirik", listOf("Per baris" to "Satu baris nyala sekaligus", "Ikut lagu" to "Nyala jalan ngikutin lagu"),
            if (store.lyricKaraoke) 1 else 0, onClose) { store.chooseLyricKaraoke(it == 1) }
        "speed" -> SpeedDialog(ctrl.speed, { ctrl.changeSpeed(it) }, onClose)
        "timer" -> TimerDialog(left, onClose)
        "fx" -> AudioFxDialog(onClose)
        else -> Box(
            Modifier.fillMaxSize().background(Color(0x55000000)).pointerInput(Unit) { detectTapGestures { onClose() } }
                .statusBarsPadding().navigationBarsPadding().padding(12.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            Column(
                Modifier.width(290.dp).heightIn(max = 560.dp).pointerInput(Unit) { detectTapGestures { } }
                    .liquidGlass(RoundedCornerShape(24.dp), base = Color(0xF2121828))
                    .verticalScroll(rememberScrollState())
            ) {
                val liked = store.isFav(song.id)
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(song, Modifier.size(46.dp), RoundedCornerShape(10.dp), 18.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(song.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                    }
                    Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                        tint = if (liked) Color(0xFFFF5C7A) else Color.White, modifier = Modifier.size(24.dp).pressable(0.8f) { store.toggleFav(song) })
                }
                Band()
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Quick(Icons.Rounded.PlaylistAdd, "Playlist") { onClose(); store.addTarget = song }
                    Quick(Icons.Rounded.Lyrics, "Lirik") { onClose(); onLyrics() }
                    Quick(Icons.Rounded.QueueMusic, "Antrean") { onClose(); onQueue() }
                    Quick(Icons.Rounded.Timer, left.ifEmpty { "Timer" }) { page = "timer" }
                }
                Section("Lagu")
                Item("Buka artis", Icons.Rounded.Person) { onClose(); onArtist() }
                Section("Suara")
                Item("Gaya suara", Icons.Rounded.AutoAwesome, ctrl.style.title) { page = "style" }
                Item("Kecepatan", Icons.Rounded.Speed, speedLabel(ctrl.speed)) { page = "speed" }
                Item(tx("Equalizer & efek audio"), Icons.Rounded.Equalizer, AudioFx.summary()) { page = "fx" }
                Section("Tampilan")
                Item("Tampilan lirik", Icons.Rounded.Fullscreen, if (store.bigLyrics) "Penuh" else "Klasik") { store.chooseBigLyrics(!store.bigLyrics) }
                Item("Font lirik", Icons.Rounded.TextFields, LyricFonts[store.lyricFont]) { page = "font" }
                Item("Nyala lirik", Icons.Rounded.Mic, if (store.lyricKaraoke) "Ikut lagu" else "Per baris") { page = "mode" }
            }
        }
    }
}

@Composable private fun Band() = Box(Modifier.fillMaxWidth().height(7.dp).background(Color(0x55000000)))

@Composable private fun Section(t: String) {
    Band()
    Text(t, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp))
}

@Composable private fun Quick(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.pressable(0.9f, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun Item(text: String, icon: ImageVector, value: String = "", onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
    Row(Modifier.fillMaxWidth().pressable(0.99f, onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(21.dp))
    }
}

@Composable internal fun PickDialog(
    title: String, options: List<Pair<String, String>>, selected: Int, onDismiss: () -> Unit,
    family: (Int) -> FontFamily? = { null }, onPick: (Int) -> Unit
) = GlassDialog(onDismiss) {
    GlassTitle(title)
    val maxH = (LocalConfiguration.current.screenHeightDp - 200).coerceIn(120, 430).dp
    Column(Modifier.padding(top = 10.dp).heightIn(max = maxH).verticalScroll(rememberScrollState())) {
        options.forEachIndexed { i, (name, desc) ->
            Row(Modifier.fillMaxWidth().pressable(0.98f) { onPick(i) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(30.dp)) { if (i == selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                Column {
                    Text(name, color = Color.White, fontSize = 16.sp, fontFamily = family(i))
                    if (desc.isNotEmpty()) Text(desc, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                }
            }
        }
    }
    GlassActions { GlassPrimary("Oke", onDismiss) }
}

@Composable internal fun TimerDialog(left: String, onDismiss: () -> Unit) = GlassDialog(onDismiss) {
    var input by remember { mutableStateOf("") }
    GlassTitle("Timer tidur")
    GlassBody(if (left.isEmpty()) "Musik mati otomatis setelah waktunya habis." else "Mati dalam $left", Modifier.padding(vertical = 10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(15, 30, 60).forEach { m -> GlassGhost("$m mnt") { SleepTimer.start(m); onDismiss() } }
    }
    Spacer(Modifier.height(12.dp))
    GlassField(input, { v -> input = v.filter { it.isDigit() }.take(4) }, "Atur sendiri (menit)")
    GlassActions {
        if (left.isNotEmpty()) GlassGhost("Matikan timer") { SleepTimer.cancel(); onDismiss() }
        GlassPrimary("Mulai") { input.toIntOrNull()?.takeIf { it > 0 }?.let { SleepTimer.start(it); onDismiss() } }
    }
}
