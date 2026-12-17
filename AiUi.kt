package com.lexiaa.music

import android.widget.Toast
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

    BackHandler { onClose() }

    // gulir ke pesan terbaru tiap ada pesan baru / AI lagi mikir
    LaunchedEffect(chat.msgs.size, chat.busy) {
        val n = chat.msgs.size + (if (chat.busy) 1 else 0)
        if (n > 0) list.animateScrollToItem(n - 1)
    }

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
                    Text(tx("Teman ngobrol & tukang rekomendasi"), color = MgMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (chat.msgs.isNotEmpty()) MgIcon(Icons.Rounded.Edit) { if (!chat.busy) chat.reset() }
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
                        if (chat.busy) item { Typing() }
                    }
                }
            }

            // ---- kolom ketik
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(FieldBg)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    if (input.isEmpty()) Text(tx("Tanya apa aja soal musik…"), color = MgMuted, fontSize = 15.sp)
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
}

@Composable
private fun AiWelcome(now: Song?, onPick: (String) -> Unit) {
    val ideas = buildList {
        if (now != null) add(tx("Ceritain soal lagu") + " \"${now.title}\" – ${now.artist}")
        add(tx("Rekomendasiin lagu buat nemenin malam ini"))
        add(tx("Bikinin playlist buat fokus belajar atau kerja"))
        add(tx("Lagu galau yang bikin nangis tapi enak didengar"))
        add(tx("Lagu semangat buat olahraga"))
        add(tx("Rekomen anime yang seru buat maraton"))
        add(tx("Menu baca manga di mana?"))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(28.dp))
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(AiAccent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.AutoAwesome, null, tint = AiAccent, modifier = Modifier.size(36.dp)) }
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
                if (songs.size > 1) Text(
                    if (loadingKey == "all") tx("Menyiapkan…") else tx("Putar semua"),
                    color = AiAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp).pressable(0.95f) {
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
                                if (h != null) h(a.key) else toast(tx("Menunya belum bisa dibuka"))
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tx("Buka") + " " + tx(a.label), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = AiAccent, modifier = Modifier.size(20.dp))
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
