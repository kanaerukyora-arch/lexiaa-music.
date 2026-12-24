package com.lexiaa.music

import android.widget.Toast
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val AiAccent = Color(0xFF8B7BFF)

/** Cari satu lagu di YouTube Music lalu kembalikan hasil pertamanya (null kalau gagal) */
private suspend fun aiResolve(s: AiSong): Song? = withContext(Dispatchers.IO) {
    try {
        Yt.search(s.title + " " + s.artist).firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

@Composable
fun AiApp(ctrl: PlayerController, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val chat = remember { AiChat.get(ctx) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var showHist by remember { mutableStateOf(false) }
    val store = remember { Store.get(ctx) }

    BackHandler { onClose() }

    // konteks pribadi (lagu diputar, favorit, riwayat, dll) ikut dikirim ke AI tiap pesan
    SideEffect { chat.ctxProvider = { aiContext(ctrl, store) } }
    DisposableEffect(Unit) { onDispose { chat.ctxProvider = null } }

    // input suara
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == android.app.Activity.RESULT_OK && !t.isNullOrBlank()) input = (input + " " + t).trim().take(LexAi.MAX_PROMPT)
    }
    fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ngomong aja, nanti aku tulis")
        }
        try { voice.launch(i) } catch (e: Exception) {
            Toast.makeText(ctx, tx("HP lu nggak support pengenal suara"), Toast.LENGTH_SHORT).show()
        }
    }

    // gulir ke pesan terbaru tiap ada pesan baru / AI lagi mikir
    LaunchedEffect(chat.msgs.size, chat.busy, chat.session) {
        val n = chat.msgs.size + (if (chat.busy && chat.msgs.lastOrNull()?.mine != false) 1 else 0)
        if (n > 0) list.animateScrollToItem(n - 1)
    }
    // jawaban lagi mengalir: terus ikuti sampai bawah
    val tailLen = chat.msgs.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(tailLen) { if (chat.busy && chat.msgs.isNotEmpty()) list.scrollBy(100_000f) }

    fun send(t: String) {
        if (t.isBlank() || chat.busy) return
        input = ""
        chat.send(scope, t)
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to MgTop, 0.4f to Bg, 1f to Bg))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            // ---- header
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                MgIcon(Icons.AutoMirrored.Rounded.ArrowBack) { onClose() }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = AiAccent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Lexiaa AI", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(chat.provider.label + " • " + tx("Teman ngobrol & tukang rekomendasi"), color = MgMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (chat.convs.isNotEmpty()) MgIcon(Icons.Rounded.History) { showHist = true }
                if (chat.msgs.isNotEmpty()) { Spacer(Modifier.size(8.dp)); MgIcon(Icons.Rounded.Edit) { if (!chat.busy) chat.reset() } }
            }

            // ---- isi
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (chat.msgs.isEmpty() && !chat.busy) {
                    AiWelcome(ctrl.current) { send(it) }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(), state = list,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(chat.msgs) { i, m ->
                            if (m.mine) UserBubble(m.text)
                            else if (m.err) ErrorBubble(m.text) { chat.retry(scope) }
                            else AiBubble(m.text, ctrl, last = i == chat.msgs.lastIndex)
                        }
                        if (chat.busy && chat.msgs.lastOrNull()?.mine != false) item { Typing() }
                    }
                }
            }

            // ---- karakter AI (di layar awal sudah ada di AiWelcome)
            if (chat.msgs.isNotEmpty() || chat.busy) {
                val last = chat.msgs.lastOrNull()
                val thinking = chat.busy && (last == null || last.mine || last.text.isBlank())
                // kalau balasan datang sekaligus (nggak mengalir), tetap ngomong sebentar
                var justReplied by remember { mutableStateOf(false) }
                var wasBusy by remember { mutableStateOf(false) }
                LaunchedEffect(chat.busy) {
                    if (chat.busy) { wasBusy = true; justReplied = false }
                    else if (wasBusy) {
                        wasBusy = false
                        if (chat.msgs.lastOrNull()?.let { !it.mine && !it.err } == true) {
                            justReplied = true
                            delay(2000)
                            justReplied = false
                        }
                    }
                }
                AiAvatar(
                    thinking = thinking,
                    talking = (chat.busy && !thinking) || justReplied,
                    modifier = Modifier.padding(start = 16.dp).size(96.dp)
                )
            }

            // ---- kolom ketik
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                // ---- pilih model AI
                Box {
                    var pickOpen by remember { mutableStateOf(false) }
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(ChipOff)
                            .pressable(0.9f) { if (!chat.busy) pickOpen = true },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.AutoAwesome, "Pilih AI", tint = AiAccent, modifier = Modifier.size(22.dp)) }
                    DropdownMenu(expanded = pickOpen, onDismissRequest = { pickOpen = false }) {
                        AiProvider.values().forEach { p ->
                            DropdownMenuItem(
                                text = { Text((if (p == chat.provider) "✓ " else "    ") + p.label + if (p == AiProvider.AUTO) " · cadangan otomatis" else "") },
                                onClick = { chat.pick(p); pickOpen = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(FieldBg)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    if (input.isEmpty()) Text(tx("Tanya soal musik, menu, atau apa aja…"), color = MgMuted, fontSize = 15.sp)
                    BasicTextField(
                        value = input, onValueChange = { if (it.length <= LexAi.MAX_PROMPT) input = it },
                        maxLines = 4,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send(input) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.size(10.dp))
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(ChipOff).pressable(0.9f) { if (!chat.busy) startVoice() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                Spacer(Modifier.size(8.dp))
                val ready = input.isNotBlank() && !chat.busy
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(if (ready) AiAccent else ChipOff)
                        .pressable(0.9f) { send(input) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, tint = if (ready) Color.White else MgMuted, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
    if (showHist) AiHistoryDialog(chat) { showHist = false }
}

@Composable
private fun AiHistoryDialog(chat: AiChat, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF181C2B)).padding(16.dp)) {
            Text(tx("Riwayat obrolan"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (chat.convs.isEmpty()) {
                Text(tx("Belum ada obrolan tersimpan"), color = MgMuted, fontSize = 14.sp)
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(chat.convs.toList(), key = { it.id }) { c ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(if (c.id == chat.session) AiAccent.copy(alpha = 0.25f) else FieldBg)
                                .pressable(0.98f) { chat.open(c.id); onDismiss() }
                                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(c.title.ifBlank { "…" }, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.Rounded.Delete, null, tint = MgMuted,
                                modifier = Modifier.size(40.dp).pressable(0.9f) { chat.delete(c.id) }.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiWelcome(now: Song?, onPick: (String) -> Unit) {
    val ideas = remember(now?.id) {
        val pool = listOf(
            tx("Rekomendasiin lagu buat nemenin malam ini"),
            tx("Bikinin playlist buat fokus belajar atau kerja"),
            tx("Lagu galau yang bikin nangis tapi enak didengar"),
            tx("Lagu semangat buat olahraga"),
            tx("Rekomen anime yang seru buat maraton"),
            tx("Menu baca manga di mana?"),
            tx("Rekomen manga action yang lagi populer"),
            tx("Gimana cara download lagu biar bisa offline?"),
            tx("Lagu yang mirip sama favorit gue apa aja?"),
            tx("Bikinin playlist buat road trip"),
            tx("Lagu indie santai buat sore hari"),
            tx("Apa aja fitur di Lexiaa Music?"),
            tx("Rekomen anime romance yang nggak bikin bosen")
        ).shuffled().take(5)
        if (now != null) listOf(tx("Ceritain soal lagu") + " \"${now.title}\" – ${now.artist}") + pool.take(4) else pool
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(28.dp))
        AiAvatar(thinking = false, talking = false, modifier = Modifier.size(112.dp))
        Spacer(Modifier.height(16.dp))
        Text(tx("Mau dengerin apa hari ini?"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            tx("Ceritain mood atau situasimu, nanti aku carikan lagunya. Tinggal ketuk buat langsung diputar."),
            color = MgMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp), lineHeight = 19.sp
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ideas.forEach { s ->
                Text(
                    s, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().surfaceCard(RoundedCornerShape(18.dp)).pressable(0.98f) { onPick(s) }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
            text, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp,
            modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                .background(Color(0xFF4A3FA8)).padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun AiBubble(text: String, ctrl: PlayerController, last: Boolean) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val songs = remember(text) { aiSongs(text) }
    val shown = remember(text) { aiClean(text) }
    val acts = remember(text) { aiActions(text) }
    val plName = remember(text) { aiPlaylistName(text) }
    val store = remember { Store.get(ctx) }
    var loadingKey by remember { mutableStateOf<String?>(null) }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        if (shown.isNotEmpty()) {
            Text(
                aiFormat(shown), color = Color(0xFFE6E9F2), fontSize = 15.sp, lineHeight = 22.sp,
                modifier = Modifier.widthIn(max = 320.dp).surfaceCard(RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        if (songs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                songs.forEach { s ->
                    val k = s.title + "|" + s.artist
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AiAccent.copy(alpha = 0.14f))
                            .pressable(0.98f) {
                                if (loadingKey != null) return@pressable
                                loadingKey = k
                                scope.launch {
                                    val song = aiResolve(s)
                                    loadingKey = null
                                    if (song != null) ctrl.play(song) else toast(tx("Lagunya nggak ketemu"))
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(if (loadingKey == k) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow, null, tint = AiAccent, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(s.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artist, color = MgMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (songs.size > 1) Row(Modifier.padding(start = 4.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(
                        if (loadingKey == "all") tx("Menyiapkan…") else tx("Putar semua"),
                        color = AiAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) {
                            if (loadingKey != null) return@pressable
                            loadingKey = "all"
                            scope.launch {
                                val found = try {
                                    coroutineScope { songs.map { async { aiResolve(it) } }.awaitAll() }.filterNotNull()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    emptyList()
                                }
                                loadingKey = null
                                if (found.isNotEmpty()) ctrl.playList(found, 0) else toast(tx("Lagunya nggak ketemu"))
                            }
                        }
                    )
                    Text(
                        if (loadingKey == "save") tx("Menyimpan…") else tx("Simpan jadi playlist"),
                        color = AiAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.pressable(0.95f) {
                            if (loadingKey != null) return@pressable
                            loadingKey = "save"
                            scope.launch {
                                val found = try {
                                    coroutineScope { songs.map { async { aiResolve(it) } }.awaitAll() }.filterNotNull()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    emptyList()
                                }
                                loadingKey = null
                                if (found.isNotEmpty()) {
                                    val p = store.createPlaylistWith(plName ?: tx("Playlist Lexiaa AI"), found)
                                    toast(tx("Playlist disimpan di Koleksi") + ": " + p.name + " (" + found.size + ")")
                                } else toast(tx("Lagunya nggak ketemu"))
                            }
                        }
                    )
                }
            }
        }
        if (acts.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                acts.forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AiAccent.copy(alpha = 0.22f))
                            .pressable(0.98f) {
                                val h = AiNav.handler
                                when (a.kind) {
                                    "buka" -> if (h != null) h(a.arg, null) else toast(tx("Menunya belum bisa dibuka"))
                                    "anime" -> if (h != null) h("cari_anime", a.arg) else toast(tx("Menunya belum bisa dibuka"))
                                    "manga" -> if (h != null) h("cari_manga", a.arg) else toast(tx("Menunya belum bisa dibuka"))
                                    "kontrol" -> when (a.arg) {
                                        "play", "pause" -> if (ctrl.current != null) ctrl.toggle() else toast(tx("Belum ada lagu yang muter nih"))
                                        "next" -> ctrl.next()
                                        "prev" -> ctrl.previous()
                                        "acak" -> ctrl.toggleShuffle()
                                        "ulang" -> ctrl.cycleRepeat()
                                        "favorit" -> {
                                            val cur = ctrl.current
                                            if (cur == null || cur.id.isEmpty()) toast(tx("Belum ada lagu yang muter nih"))
                                            else {
                                                val was = store.isFav(cur.id)
                                                store.toggleFav(cur)
                                                toast(if (was) tx("Dihapus dari favorit") else tx("Ditambahkan ke favorit"))
                                            }
                                        }
                                        else -> {}
                                    }
                                    else -> {}
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (a.kind == "anime" || a.kind == "manga") a.label else tx(a.label),
                            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            when (a.kind) {
                                "anime", "manga" -> Icons.Rounded.Search
                                "kontrol" -> Icons.Rounded.PlayArrow
                                else -> Icons.AutoMirrored.Rounded.ArrowForward
                            },
                            null, tint = AiAccent, modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        if (last && shown.isNotEmpty()) {
            Row(
                Modifier.padding(start = 4.dp, top = 6.dp).pressable(0.95f) { clip.setText(AnnotatedString(shown)); toast(tx("Disalin")) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ContentCopy, null, tint = MgMuted, modifier = Modifier.size(14.dp))
                Text(tx("Salin"), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
private fun ErrorBubble(text: String, onRetry: () -> Unit) {
    Column(
        Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp))
            .background(Color(0x33FF5A5A)).padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(text, color = Color(0xFFFFB4B4), fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.padding(top = 8.dp).pressable(0.95f) { onRetry() }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(tx("Coba lagi"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun Typing() {
    Row(Modifier.fillMaxWidth()) {
        Skeleton(Modifier.size(width = 64.dp, height = 36.dp), RoundedCornerShape(18.dp))
    }
}

@Composable
private fun AiAvatar(thinking: Boolean, talking: Boolean, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf(R.drawable.waifu_diem) }
    var reaksi by remember { mutableStateOf<Int?>(null) }
    var taps by remember { mutableStateOf(0) }
    val lompat = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }

    LaunchedEffect(thinking, talking) {
        when {
            thinking -> frame = R.drawable.waifu_mikir
            talking -> while (true) { // mulut buka-tutup dengan ritme acak
                frame = R.drawable.waifu_ngomong
                delay((90L..200L).random())
                frame = R.drawable.waifu_diem
                delay((70L..180L).random())
            }
            else -> while (true) {
                frame = R.drawable.waifu_diem
                delay((2500L..4500L).random())
                frame = R.drawable.waifu_kedip
                delay(150)
            }
        }
    }
    // disentuh: ekspresi acak + loncat
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        reaksi = listOf(R.drawable.waifu_seneng, R.drawable.waifu_kaget, R.drawable.waifu_malu)
            .filter { it != reaksi }.random()
        lompat.snapTo(0f)
        lompat.animateTo(-14f, tween(120))
        lompat.animateTo(0f, spring(dampingRatio = 0.35f))
        delay(1200)
        reaksi = null
    }
    // efek "pop" tiap ganti pose
    LaunchedEffect(thinking, reaksi) {
        pop.snapTo(0.92f)
        pop.animateTo(1f, spring(dampingRatio = 0.4f))
    }

    val gerak = rememberInfiniteTransition(label = "gerak")
    val napas by gerak.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "napas"
    )
    val goyang by gerak.animateFloat(
        -1f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "goyang"
    )

    Image(
        painterResource(reaksi ?: frame), "Karakter Lexiaa AI",
        modifier
            .graphicsLayer {
                val skala = pop.value * (1f + napas * 0.025f)
                scaleX = skala
                scaleY = skala
                translationY = (lompat.value - napas * 2f).dp.toPx()
                rotationZ = if (talking) goyang * 3f else 0f
            }
            .clip(CircleShape)
            .background(Color.White)
            .pressable(0.9f) { taps++ }
    )
}
