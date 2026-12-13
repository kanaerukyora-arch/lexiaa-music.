package com.lexiaa.music

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RMuted = Color(0xFF9AA0B0)
private val RRed = Color(0xFFFF6B6B)
private val RGreen = Color(0xFF3DD68C)
private val RCard = RoundedCornerShape(16.dp)

/**
 * Watch Party (dulu Dengarkan Bersama): dengerin musik atau nonton Tube bareng teman. Layar penuh di atas aplikasi.
 * Menutup halaman ini TIDAK keluar dari room: musik tetap nyala. Keluar cuma lewat tombol "Keluar room".
 */
@Composable
fun RoomApp(ctrl: PlayerController, store: Store, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to TopTint, 0.3f to Bg, 1f to Bg))
            .pointerInput(Unit) { detectTapGestures { } } // jangan teruskan ketukan ke layar di bawahnya
    ) {
        when {
            Account.uid == null -> NeedLogin(onClose)
            Room.info == null -> RoomHome(onClose)
            else -> RoomLive(ctrl, store, onClose)
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().enter(0).statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onBack() }
        Text(
            title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp)
        )
        actions()
    }
}

@Composable
private fun NeedLogin(onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Watch Party", onClose)
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Groups, null, tint = Color.White, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text(tx("Masuk dulu pakai Google"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                tx("Watch Party cuma buat akun yang sudah login Google. Buka Profil, lalu ketuk Masuk dengan Google."),
                color = RMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            GlassPrimary(tx("Oke")) { onClose() }
        }
    }
}

// ------------------------------------------------------------------ beranda room (belum di room)

@Composable
private fun RoomHome(onClose: () -> Unit) {
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<SavedRoom?>(null) }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Room.refreshSaved() }

    Column(Modifier.fillMaxSize()) {
        TopBar("Watch Party", onClose)
        LazyColumn(Modifier.fillMaxSize().enter(1), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 120.dp)) {
            item {
                Text(tx("Dengerin musik dan nonton Tube bareng teman. Yang diputar host otomatis sama di semua anggota."), color = RMuted, fontSize = 13.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigAction(Icons.Rounded.Add, tx("Buat room"), Modifier.weight(1f)) { showCreate = true }
                    BigAction(Icons.AutoMirrored.Rounded.Login, tx("Masuk room"), Modifier.weight(1f)) { showJoin = true }
                }
                Spacer(Modifier.height(26.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tx("Room saya"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (Room.loadingSaved) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(10.dp))
                if (Room.saved.isEmpty() && !Room.loadingSaved) {
                    Text(tx("Belum ada room. Buat satu, atau masuk pakai nama + sandi / QR dari teman."), color = RMuted, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
            items(Room.saved.toList(), key = { it.id }) { s ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).surfaceCard(RCard)
                        .pressable(0.98f) {
                            if (!Room.busy) Room.enter(s) { err -> if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() }
                        }
                        .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Groups, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(s.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (s.isHost) tx("Room lu") else txf("Host: {n}", "n" to s.hostName.ifBlank { "-" }),
                            color = RMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(Modifier.size(40.dp).pressable(0.85f) { removing = s }, contentAlignment = Alignment.Center) {
                        Icon(if (s.isHost) Icons.Rounded.Delete else Icons.Rounded.Close, null, tint = RMuted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    if (showCreate) CreateDialog { showCreate = false }
    if (showJoin) JoinDialog { showJoin = false }
    removing?.let { s ->
        if (s.isHost) {
            ConfirmDialog(
                tx("Hapus room?"),
                txf("\"{n}\" bakal dihapus buat semua anggota. Kalau mau dipakai lagi, harus dibuat ulang.", "n" to s.name),
                tx("Hapus"),
                { Room.enter(s) { err -> if (err == null) Room.deleteRoom() else Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() }; removing = null },
                { removing = null }
            )
        } else {
            ConfirmDialog(
                tx("Keluar dari daftar?"),
                txf("\"{n}\" dihapus dari Room saya. Buat masuk lagi, lu harus masukin nama room dan sandinya.", "n" to s.name),
                tx("Hapus"),
                { Room.forget(s); removing = null },
                { removing = null }
            )
        }
    }
}

@Composable
private fun BigAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.surfaceCard(RCard).pressable(0.96f, onClick).padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Kolom isian bergaya kaca; secret = sandi (disamarkan, ada tombol lihat) */
@Composable
private fun RoomField(value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
        cursorBrush = SolidColor(Color.White),
        visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.40f), fontSize = 15.sp)
                    inner()
                }
                if (secret) Text(
                    if (show) tx("Sembunyi") else tx("Lihat"), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                    modifier = Modifier.pressable(0.9f) { show = !show }.padding(start = 10.dp)
                )
            }
        }
    )
}

@Composable
private fun CreateDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    GlassDialog(onDismiss) {
        GlassTitle(tx("Buat room"))
        Spacer(Modifier.height(14.dp))
        RoomField(name, { name = it }, tx("Nama room"))
        Spacer(Modifier.height(10.dp))
        RoomField(pass, { pass = it }, tx("Sandi"), secret = true)
        Text(tx("Bagikan nama + sandi ini (atau QR) ke teman lu."), color = RMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        err?.let { Text(it, color = RRed, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
        GlassActions {
            GlassGhost(tx("Batal"), onDismiss)
            GlassPrimary(if (Room.busy) tx("Tunggu…") else tx("Buat")) {
                if (!Room.busy) { err = null; Room.create(name, pass) { e -> if (e == null) onDismiss() else err = e } }
            }
        }
    }
}

@Composable
private fun JoinDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    fun go(n: String, p: String) {
        if (Room.busy) return
        err = null
        Room.join(n, p) { e -> if (e == null) onDismiss() else err = e }
    }
    GlassDialog(onDismiss) {
        GlassTitle(tx("Masuk room"))
        Spacer(Modifier.height(14.dp))
        RoomField(name, { name = it }, tx("Nama room"))
        Spacer(Modifier.height(10.dp))
        RoomField(pass, { pass = it }, tx("Sandi"), secret = true)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))
                .pressable(0.97f) {
                    scanQr(ctx) { n, p -> name = n; pass = p; go(n, p) }
                }.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(tx("Scan QR room"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        err?.let { Text(it, color = RRed, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp)) }
        GlassActions {
            GlassGhost(tx("Batal"), onDismiss)
            GlassPrimary(if (Room.busy) tx("Tunggu…") else tx("Masuk")) { go(name, pass) }
        }
    }
}

/** Pemindai QR bawaan Google Play services (tanpa izin kamera) */
private fun scanQr(ctx: android.content.Context, onResult: (String, String) -> Unit) {
    val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(ctx, opts).startScan()
        .addOnSuccessListener { b ->
            val r = Room.parseQr(b.rawValue)
            if (r != null) onResult(r.first, r.second)
            else Toast.makeText(ctx, tx("Itu bukan QR room Lexiaa"), Toast.LENGTH_SHORT).show()
        }
        .addOnFailureListener { Toast.makeText(ctx, tx("Pemindai QR nggak bisa dibuka di HP ini"), Toast.LENGTH_SHORT).show() }
}

// ------------------------------------------------------------------ di dalam room

@Composable
private fun RoomLive(ctrl: PlayerController, store: Store, onClose: () -> Unit) {
    val info = Room.info ?: return
    var showShare by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showFx by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val canControl = Room.canControl

    // 0 = Dengerin Bareng, 1 = Tube Cinema. Ikut jenis yang lagi diputar (video / lagu), tapi tetap bisa dipindah manual.
    var mode by remember { mutableIntStateOf(if (ctrl.current?.video == true) 1 else 0) }
    var full by remember { mutableStateOf(false) }
    LaunchedEffect(ctrl.current?.video) { ctrl.current?.let { mode = if (it.video) 1 else 0 } }
    LaunchedEffect(mode) { if (mode != 1) full = false }

    Column(Modifier.fillMaxSize()) {
        if (!(mode == 1 && full)) {
            TopBar(info.name, onClose, actions = {
                RoundIcon(Icons.Rounded.QrCode) { showShare = true }
                if (Room.isHost) { Spacer(Modifier.width(8.dp)); RoundIcon(Icons.Rounded.Settings) { showSettings = true } }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.AutoMirrored.Rounded.Logout) { confirmLeave = true }
            })
            ModeSwitch(mode) { mode = it }
        }
        if (mode == 1) {
            CinemaPage(ctrl, info, canControl, full, { full = it }) { memberItems(info) }
        } else {
            LazyColumn(Modifier.fillMaxSize().enter(1), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 140.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (Room.isHost) tx("Lu host room ini") else txf("Host: {n}", "n" to info.hostName.ifBlank { "-" })) +
                                " · " + txf("{n} anggota", "n" to maxOf(Room.members.size, 1)),
                            color = RMuted, fontSize = 13.sp, modifier = Modifier.weight(1f)
                        )
                        AudioFxButton { showFx = true }
                    }
                    Spacer(Modifier.height(14.dp))
                    NowCard(ctrl, canControl)
                    Spacer(Modifier.height(18.dp))
                }
                if (canControl) {
                    item { PickSection(ctrl, store) }
                } else {
                    item { NoPickNotice() }
                }
                memberItems(info)
            }
        }
    }

    if (showShare) ShareDialog(info.name, Room.currentPw) { showShare = false }
    if (showFx) AudioFxDialog { showFx = false }
    if (showSettings) SettingsDialog(info, onDismiss = { showSettings = false }, onDelete = { showSettings = false; Room.deleteRoom() })
    if (confirmLeave) {
        ConfirmDialog(
            tx("Keluar room?"),
            if (Room.isHost) tx("Lu host: kalau keluar, semua anggota ikut keluar dan putarannya berhenti. Room-nya tetap ada dan bisa dimasuki lagi kapan aja.")
            else tx("Putaran di HP lu bakal berhenti. Anggota lain tetap lanjut. Lu bisa masuk lagi dari Room saya."),
            tx("Keluar"),
            { confirmLeave = false; Room.leave() },
            { confirmLeave = false }
        )
    }
}

/** Pilihan di dalam room: dengerin musik bareng, atau nonton Tube bareng */
@Composable
private fun ModeSwitch(mode: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Icons.Rounded.Headphones to tx("Dengerin Bareng"), Icons.Rounded.Theaters to "Tube Cinema").forEachIndexed { i, (icon, label) ->
            val on = mode == i
            Row(
                Modifier.pressable(0.95f) { onPick(i) }.clip(CircleShape)
                    .background(if (on) Color.White else Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = if (on) Color(0xFF0B0E17) else Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text(label, color = if (on) Color(0xFF0B0E17) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun NoPickNotice() {
    Text(
        tx("Host belum mengizinkan anggota memilih lagu atau video. Lu tinggal menikmati aja."),
        color = RMuted, fontSize = 13.sp, lineHeight = 19.sp,
        modifier = Modifier.fillMaxWidth().surfaceCard(RCard).padding(16.dp)
    )
}

private fun LazyListScope.memberItems(info: RoomInfo) {
    item {
        Spacer(Modifier.height(26.dp))
        Text(tx("Anggota"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
    }
    items(Room.members, key = { it.uid }) { m -> MemberRow(m, m.uid == info.host) }
}

// pintu masuk buat WatchParty.kt (komponen di file ini sengaja private, jadi dibuka lewat nama lain)
@Composable
internal fun RoomInput(value: String, onChange: (String) -> Unit, placeholder: String) = RoomField(value, onChange, placeholder)

@Composable
internal fun RoomNoPickNotice() = NoPickNotice()

@Composable
private fun NowCard(ctrl: PlayerController, canControl: Boolean) {
    val song = ctrl.current
    Column(Modifier.fillMaxWidth().surfaceCard(RoundedCornerShape(20.dp)).padding(16.dp)) {
        if (song == null) {
            Text(
                if (canControl) tx("Belum ada lagu. Cari lagu atau pilih playlist di bawah.") else tx("Nunggu host muter lagu…"),
                color = RMuted, fontSize = 14.sp, lineHeight = 20.sp
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Art(song, Modifier.size(64.dp), RoundedCornerShape(12.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(song.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = RMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val frac = if (ctrl.durationMs > 0) (ctrl.positionMs.toFloat() / ctrl.durationMs).coerceIn(0f, 1f) else 0f
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(fmt(ctrl.positionMs), color = RMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(fmt(ctrl.durationMs), color = RMuted, fontSize = 11.sp)
            }
            if (canControl) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    PlayCircle(44.dp, Color.White.copy(alpha = 0.10f), Color.White, Icons.Rounded.SkipPrevious) { ctrl.previous() }
                    PlayCircle(56.dp, Color.White, Color.Black, if (ctrl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { ctrl.toggle() }
                    PlayCircle(44.dp, Color.White.copy(alpha = 0.10f), Color.White, Icons.Rounded.SkipNext) { ctrl.next() }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    PlayCircle(44.dp, Color.White.copy(alpha = 0.10f), Color.White, if (ctrl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { ctrl.toggle() }
                }
            }
        }
    }
}

/** Cari lagu musik / YouTube, atau putar playlist sendiri */
@Composable
private fun PickSection(ctrl: PlayerController, store: Store) {
    var tab by remember { mutableIntStateOf(0) } // 0 Musik, 1 YouTube, 2 Playlist
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // cari otomatis setelah berhenti ngetik (judul, artis, atau potongan lirik), tombol cari = langsung
    var submit by remember { mutableIntStateOf(0) }
    var seen by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, tab, submit) {
        if (tab == 2) return@LaunchedEffect
        val q = query.trim()
        if (q.length < 2) { results = emptyList(); searched = false; failed = false; loading = false; return@LaunchedEffect }
        if (submit == seen) delay(PARTY_SEARCH_DELAY) else seen = submit
        loading = true; failed = false; searched = true
        // sumber YouTube di mode dengerin = suaranya saja (video = false); nonton videonya lewat Tube Cinema
        val r = withContext(Dispatchers.IO) { runCatching { partySearch(q, video = tab == 1).map { it.copy(video = false) } } }
        results = r.getOrDefault(emptyList()); failed = r.isFailure; loading = false
    }

    Column {
        Text(tx("Pilih lagu"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(tx("Musik"), tx("YouTube"), tx("Playlist")).forEachIndexed { i, l ->
                Text(
                    l, color = if (tab == i) Color(0xFF0B0E17) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.pressable(0.95f) { if (tab != i) { tab = i; results = emptyList(); searched = false; failed = false } }
                        .clip(CircleShape).background(if (tab == i) Color.White else Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        if (tab == 2) {
            if (store.playlists.isEmpty()) {
                Text(tx("Belum ada playlist. Bikin dulu di Koleksi."), color = RMuted, fontSize = 13.sp)
            } else store.playlists.toList().forEach { p ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).surfaceCard(RCard)
                        .pressable(0.98f) { if (p.songs.isNotEmpty()) ctrl.playList(p.songs, 0) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(txf("{n} lagu", "n" to p.songs.size), color = RMuted, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    RoomField(query, { query = it }, if (tab == 0) tx("Cari judul, artis, atau lirik") else tx("Cari judul, channel, atau lirik"))
                }
                Spacer(Modifier.width(10.dp))
                RoundIcon(Icons.Rounded.Search) { submit++ }
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
                failed -> Text(tx("Gagal nyari. Cek internet lu, lalu coba lagi."), color = RRed, fontSize = 13.sp)
                searched && results.isEmpty() -> Text(tx("Nggak nemu apa-apa."), color = RMuted, fontSize = 13.sp)
            }
            results.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { ctrl.playList(results, i) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Art(s, Modifier.size(52.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(s.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, color = RMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(40.dp).pressable(0.85f) { ctrl.addToQueue(s) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, null, tint = RMuted, modifier = Modifier.size(24.dp))
                    }
                }
            }
            if (results.isNotEmpty()) Text(tx("Ketuk lagu buat muter. Ikon + buat masuk antrean."), color = RMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun MemberRow(m: RoomMember, isHost: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF2A3045)), contentAlignment = Alignment.Center) {
            Text(m.name.take(1).uppercase(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (m.photo != null) AsyncImage(m.photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(m.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        if (isHost) Text(
            tx("Host"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(end = 10.dp).clip(CircleShape).background(Color(0xFF2F6BFF)).padding(horizontal = 10.dp, vertical = 3.dp)
        )
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (m.online) RGreen else Color(0xFF4A5068)))
    }
}

// ------------------------------------------------------------------ bagikan (QR + teks) & pengaturan

private fun qrBitmap(text: String, size: Int = 640): Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(
        text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.MARGIN to 1)
    )
    val px = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
private fun ShareDialog(name: String, pw: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val bmp = remember(name, pw) { runCatching { qrBitmap(Room.qrPayload(name, pw)) }.getOrNull() }
    GlassDialog(onDismiss) {
        GlassTitle(tx("Tambah anggota"))
        GlassBody(tx("Suruh teman lu scan QR ini lewat Masuk room, atau kirim nama + sandinya."), Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (bmp != null) Image(
                bmp.asImageBitmap(), null,
                Modifier.size(220.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).padding(8.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(tx("Sandi") + ": " + pw, color = RMuted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(tx("Siapa pun yang punya QR / sandi ini bisa masuk room."), color = RMuted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        GlassActions {
            GlassGhost(tx("Tutup"), onDismiss)
            GlassPrimary(tx("Bagikan")) {
                val text = tx("Yuk nonton dan dengerin bareng di Lexiaa Music!") + "\n" + tx("Nama room") + ": " + name + "\n" + tx("Sandi") + ": " + pw +
                    "\n\n" + tx("Buka Lexiaa Music > Profil > Watch Party > Masuk room.")
                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

@Composable
private fun SettingsDialog(info: RoomInfo, onDismiss: () -> Unit, onDelete: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    GlassDialog(onDismiss) {
        GlassTitle(tx("Pengaturan room"))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tx("Anggota boleh pilih lagu & video"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(tx("Kalau mati, cuma host yang bisa muter, jeda, geser, dan pilih lagu / video."), color = RMuted, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(12.dp))
            LexSwitch(info.allowControl) { Room.setAllowControl(it) }
        }
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(RRed.copy(alpha = 0.12f))
                .pressable(0.97f) { confirmDelete = true }.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Delete, null, tint = RRed, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tx("Hapus room"), color = RRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        GlassActions { GlassPrimary(tx("Selesai"), onDismiss) }
    }
    if (confirmDelete) ConfirmDialog(
        tx("Hapus room?"),
        tx("Room dihapus buat semua anggota. Mereka harus masukin nama + sandi lagi kalau room dibuat ulang."),
        tx("Hapus"), { confirmDelete = false; onDelete() }, { confirmDelete = false }
    )
}
