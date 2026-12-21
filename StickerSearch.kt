package com.lexiaa.music

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class StickerFile(val fileName: String, val url: String)

private data class StickerPack(
    val id: String,
    val name: String,
    val author: String,
    val shareUrl: String,
    val previewUrl: String?,
    val animated: Boolean,
    val exports: Int,
    val views: Int,
    val stickers: List<StickerFile>
)

private object StickerlyApi {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    fun search(query: String): List<StickerPack> {
        val token = BuildConfig.STICKERLY_TOKEN.trim()
        if (token.isBlank()) throw IOException("Token Stickerly belum dipasang. Tambahkan GitHub Secret STICKERLY_TOKEN.")
        val url = HttpUrl.Builder().scheme("https").host("v1.fazzcode.eu.cc")
            .addPathSegments("api/stickerly/search").addQueryParameter("query", query).build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Server mengembalikan HTTP ${response.code}: ${raw.take(180)}")
            val root = JSONObject(raw)
            if (!root.optString("status").equals("success", true)) {
                throw IOException(root.optString("message").ifBlank { "Pencarian gagal." })
            }
            val packs = root.optJSONObject("result")?.optJSONArray("stickerPacks")
                ?: throw IOException("Format response tidak sesuai: stickerPacks tidak ditemukan.")
            return buildList {
                for (i in 0 until packs.length()) {
                    val p = packs.optJSONObject(i) ?: continue
                    val prefix = p.optString("resourceUrlPrefix").takeIf { it.startsWith("https://") } ?: continue
                    val files = p.optJSONArray("resourceFiles") ?: continue
                    val stickerFiles = buildList {
                        for (j in 0 until files.length()) {
                            val file = files.optString(j).trim()
                            if (file.isNotBlank() && !file.contains("/") && !file.contains("\\") && !file.contains("..")) {
                                add(StickerFile(file, prefix + Uri.encode(file)))
                            }
                        }
                    }
                    if (stickerFiles.isEmpty()) continue
                    val user = p.optJSONObject("user")
                    add(StickerPack(
                        id = p.optString("packId", p.optString("shareUrl").substringAfterLast('/')),
                        name = p.optString("name", "Sticker tanpa nama"),
                        author = p.optString("authorName").ifBlank { user?.optString("userName").orEmpty().ifBlank { "Tidak diketahui" } },
                        shareUrl = p.optString("shareUrl"),
                        previewUrl = stickerFiles.firstOrNull()?.url,
                        animated = p.optBoolean("animated") || p.optBoolean("isAnimated"),
                        exports = p.optInt("exportCount"),
                        views = p.optInt("viewCount"),
                        stickers = stickerFiles
                    ))
                }
            }
        }
    }

    fun download(url: String): ByteArray {
        if (!url.startsWith("https://stickerly.pstatic.net/")) throw IOException("Alamat stiker tidak valid.")
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Gagal mengunduh stiker (HTTP ${response.code}).")
            val body = response.body ?: throw IOException("File stiker kosong.")
            if (body.contentLength() > 8L * 1024L * 1024L) throw IOException("Ukuran stiker terlalu besar.")
            val bytes = body.bytes()
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) throw IOException("File stiker tidak valid atau terlalu besar.")
            return bytes
        }
    }
}

/** Persists selected sticker files and metadata for the WhatsApp ContentProvider. */
internal object WhatsAppStickerStore {
    const val AUTHORITY = "com.lexiaa.music.stickerprovider"
    private const val PREFS = "lexiaa_whatsapp_stickers"

    fun save(context: Context, packName: String, sourceAuthor: String, selected: List<StickerFile>): String {
        require(selected.size in 3..30) { "Pilih minimal 3 dan maksimal 30 stiker." }
        val id = "lx_" + UUID.randomUUID().toString().replace("-", "").take(18)
        val folder = File(context.filesDir, "whatsapp_stickers/$id")
        if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Tidak bisa membuat folder stiker.")
        try {
            val metadataStickers = JSONArray()
            selected.forEachIndexed { index, item ->
                val bytes = StickerlyApi.download(item.url)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IOException("Gambar stiker ke-${index + 1} tidak bisa dibaca.")
                val square = makeSquare(bitmap, 512)
                val webp = encodeWebpUnderLimit(square, 100 * 1024)
                val fileName = "sticker_$index.webp"
                File(folder, fileName).writeBytes(webp)
                metadataStickers.put(JSONObject()
                    .put("file", fileName)
                    .put("emoji", "😀")
                    .put("accessibility", "Stiker ${index + 1}"))
                if (index == 0) {
                    val tray = makeSquare(bitmap, 96)
                    val trayFile = File(folder, "tray.png")
                    trayFile.outputStream().use { out ->
                        if (!tray.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("Gagal membuat ikon pack.")
                    }
                    tray.recycle()
                }
                square.recycle()
                bitmap.recycle()
            }
            val json = JSONObject()
                .put("id", id)
                .put("name", packName.take(40).ifBlank { "Stiker Lexiaa" })
                .put("publisher", "Lexiaa Music")
                .put("source", sourceAuthor.take(80))
                .put("tray", "tray.png")
                .put("stickers", metadataStickers)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ids = prefs.getString("ids", "").orEmpty().split('|').filter { it.isNotBlank() }.toMutableList()
            ids.add(id)
            if (!prefs.edit().putString("pack_$id", json.toString()).putString("ids", ids.distinct().joinToString("|")).commit()) {
                throw IOException("Gagal menyimpan data sticker pack.")
            }
            return id
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
    }

    fun all(context: Context): List<JSONObject> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString("ids", "").orEmpty().split('|').filter { it.isNotBlank() }
            .mapNotNull { key -> prefs.getString("pack_$key", null)?.let { runCatching { JSONObject(it) }.getOrNull() } }
    }

    fun get(context: Context, id: String): JSONObject? = all(context).firstOrNull { it.optString("id") == id }
}

private fun makeSquare(source: Bitmap, size: Int): Bitmap {
    val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(AndroidColor.TRANSPARENT)
    val scale = minOf(size.toFloat() / source.width, size.toFloat() / source.height)
    val width = source.width * scale
    val height = source.height * scale
    val left = (size - width) / 2f
    val top = (size - height) / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(source, null, RectF(left, top, left + width, top + height), paint)
    return output
}

private fun encodeWebpUnderLimit(bitmap: Bitmap, maxBytes: Int): ByteArray {
    for (quality in listOf(92, 86, 80, 74, 68, 60, 52, 44, 36)) {
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.WEBP, quality, out)) throw IOException("Konversi WebP gagal.")
        val bytes = out.toByteArray()
        if (bytes.size <= maxBytes) return bytes
    }
    throw IOException("Ada stiker yang melebihi batas ukuran WhatsApp setelah dikompres.")
}

@Composable
fun StickerSearchApp(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
    var selectedPack by remember { mutableStateOf<StickerPack?>(null) }
    val selected = remember { mutableStateListOf<String>() }
    var loading by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var recs by remember { mutableStateOf(StickerRecs.cache) }
    var recsError by remember { mutableStateOf<String?>(null) }
    var recsAttempt by remember { mutableIntStateOf(0) }
    val played = remember { mutableSetOf<String>() }
    val homeList = rememberLazyListState()
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingPackId by remember { mutableStateOf<String?>(null) }
    var pendingPackName by remember { mutableStateOf<String?>(null) }

    // WhatsApp WAJIB dibuka "for result": ia memeriksa app pemanggil, dan hasilnya kita baca di sini.
    val whatsAppLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            error = null
            notice = "Pack stiker berhasil ditambahkan ke WhatsApp."
            pendingPackId = null
            pendingPackName = null
            selected.clear()
            selectedPack = null
        } else {
            val reason = result.data?.getStringExtra("validation_error")
            notice = "Pack sudah siap di Lexiaa."
            error = if (reason != null) "WhatsApp menolak pack: $reason"
                    else "Penambahan dibatalkan. Tekan Buka WhatsApp untuk mencoba lagi."
        }
    }

    fun openWhatsApp(packId: String, packName: String): Boolean {
        val targets = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (target in targets) {
            // Jangan pakai FLAG_ACTIVITY_NEW_TASK, hasilnya jadi tidak bisa diterima.
            val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
                setPackage(target)
                putExtra("sticker_pack_id", packId)
                putExtra("sticker_pack_authority", WhatsAppStickerStore.AUTHORITY)
                putExtra("sticker_pack_name", packName)
            }
            try {
                whatsAppLauncher.launch(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // Coba WhatsApp Messenger/Business berikutnya.
            } catch (_: SecurityException) {
                // Paket tujuan tidak dapat membuka integrasi ini.
            }
        }
        return false
    }

    fun search(keyword: String = query) {
        val q = keyword.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        query = q
        loading = true; searched = true; error = null; notice = null
        results = emptyList(); selectedPack = null; selected.clear()
        searchJob = scope.launch {
            try {
                results = withContext(Dispatchers.IO) { StickerlyApi.search(q) }
                homeList.scrollToItem(0)
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Terjadi kesalahan saat mencari stiker." }
            loading = false
        }
    }

    fun showRecommendations() {
        searchJob?.cancel()
        query = ""; searched = false; loading = false; results = emptyList(); error = null
    }

    fun openPack(pack: StickerPack) { selectedPack = pack; selected.clear(); error = null }

    fun goBack() {
        when {
            selectedPack != null -> { selectedPack = null; selected.clear(); error = null }
            searched -> showRecommendations()
            else -> onClose()
        }
    }

    LaunchedEffect(recsAttempt) {
        if (recs.isNotEmpty()) return@LaunchedEffect
        recsError = null
        val loaded = StickerRecs.load()
        recs = loaded.first
        recsError = loaded.second
    }

    fun addToWhatsApp() {
        val pack = selectedPack ?: return
        if (selected.size !in 3..30 || installing) return
        installing = true; error = null; notice = null
        val chosen = pack.stickers.filter { it.fileName in selected }
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    WhatsAppStickerStore.save(context, pack.name, pack.author, chosen)
                }
                pendingPackId = id
                pendingPackName = pack.name.take(40)
                notice = null
                if (!openWhatsApp(id, pack.name.take(40))) {
                    error = "WhatsApp tidak bisa dibuka. Pack sudah disiapkan; tekan tombol Buka WhatsApp untuk mencoba lagi."
                    notice = "Pack sudah siap di Lexiaa."
                }
            } catch (e: Exception) {
                error = e.message ?: "Gagal menyiapkan sticker pack."
            } finally { installing = false }
        }
    }

    Box(Modifier.fillMaxSize().background(Bg).lxGlow().pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            LxTopBar(if (selectedPack == null) "Cari Stiker" else "Pilih Stiker", ::goBack)

            if (notice != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
                    Text(notice.orEmpty(), color = Color(0xFF9BE7B0), fontSize = 12.sp)
                    if (pendingPackId != null && pendingPackName != null) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier.fillMaxWidth().clip(CircleShape).background(Color.White.copy(alpha = .12f))
                                .pressable {
                                    val opened = openWhatsApp(pendingPackId!!, pendingPackName!!)
                                    if (!opened) error = "WhatsApp tidak ditemukan atau tidak mendukung permintaan penambahan pack."
                                    else error = null
                                }.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Buka WhatsApp", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
            if (error != null) Text(error.orEmpty(), color = Color(0xFFFF9B9B), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))

            when {
                installing -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        Text("Menyiapkan stiker untuk WhatsApp...", color = Color.White.copy(alpha = .65f), fontFamily = LxFont, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                selectedPack != null -> {
                    val pack = selectedPack!!
                    if (pack.animated) {
                        Box(Modifier.weight(1f).fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Pack animasi belum didukung untuk pemasangan langsung. Pilih pack stiker statis.", color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selected.size} dipilih", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Text("Pilih maksimal 30", color = Color.White.copy(alpha = .48f), fontSize = 11.sp)
                        }
                        LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pack.stickers, key = { it.fileName }) { sticker ->
                                val isSelected = sticker.fileName in selected
                                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) Color(0xFF294C43) else Color.White.copy(alpha = .07f))
                                    .pressable {
                                        if (isSelected) selected.remove(sticker.fileName)
                                        else if (selected.size < 30) selected.add(sticker.fileName)
                                    }.padding(7.dp)) {
                                    AsyncImage(model = sticker.url, contentDescription = "Stiker", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                    if (isSelected) Box(Modifier.align(Alignment.TopEnd).size(23.dp).clip(CircleShape).background(Color(0xFF7EE0B2)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Check, "Dipilih", tint = Color(0xFF10251D), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(if (selected.size < 3) "Pilih minimal 3 stiker untuk melanjutkan" else "${selected.size} stiker akan dimasukkan ke pack pilihanmu", color = Color.White.copy(alpha = .6f), fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
                            Box(Modifier.fillMaxWidth().clip(CircleShape).background(if (selected.size in 3..30) Color.White else Color.White.copy(alpha = .18f))
                                .pressable { if (selected.size in 3..30) addToWhatsApp() }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                                Text("Tambahkan ${selected.size} Stiker ke WhatsApp", color = if (selected.size in 3..30) Color(0xFF101522) else Color.White.copy(alpha = .4f), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
                else -> LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(), state = homeList,
                    contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item("hero") {
                        LxHero("Stiker seru,", "tinggal pilih.", Modifier.padding(horizontal = 18.dp).rise("hero", 0, played))
                    }
                    item("search") {
                        Row(Modifier.padding(horizontal = 16.dp).rise("search", 1, played).fillMaxWidth().mgGlass(CircleShape, 0.08f)
                            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicTextField(value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f), singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontFamily = LxFont, fontSize = 14.sp), cursorBrush = SolidColor(Color.White),
                                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Cari meme, anime, ekspresi…", color = Color.White.copy(alpha = .45f), fontFamily = LxFont, fontSize = 14.sp); inner() } },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }))
                            if (query.isNotEmpty() || searched) {
                                Icon(Icons.Rounded.Close, "Hapus", tint = Color.White.copy(alpha = .6f), modifier = Modifier.size(20.dp).pressable { showRecommendations() })
                                Spacer(Modifier.width(10.dp))
                            }
                            Box(Modifier.pressable { search() }.clip(CircleShape).background(LxCoral).padding(10.dp)) {
                                Icon(Icons.Rounded.Search, "Cari", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    item("chips") {
                        LazyRow(Modifier.rise("chips", 2, played), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(StickerRecs.chips) { (label, keyword) ->
                                MgChip(label, searched && query == keyword) { search(keyword) }
                            }
                        }
                    }

                    if (searched) {
                        if (loading) items(4) { Skeleton(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(100.dp), RoundedCornerShape(20.dp)) }
                        else {
                            if (results.isEmpty() && error == null) item { StickerHint("Nggak ketemu. Coba kata kunci lain.") }
                            if (results.isNotEmpty()) item { StickerHint("${results.size} pack ditemukan") }
                            itemsIndexed(results) { i, pack ->
                                PackListRow(pack, Modifier.padding(horizontal = 16.dp).rise("res-$query-${pack.id}", minOf(i, 5), played)) { openPack(pack) }
                            }
                        }
                    } else if (recs.isEmpty()) {
                        if (recsError == null) items(3) { Skeleton(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(160.dp), RoundedCornerShape(22.dp)) }
                        else item {
                            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().mgGlass(RoundedCornerShape(22.dp), 0.07f).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Rekomendasi belum bisa dimuat", color = Color.White, fontFamily = LxFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(recsError.orEmpty(), color = MgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                                MgChip("Coba lagi", true) { recsAttempt++ }
                            }
                        }
                    } else {
                        val popular = recs.values.flatten().distinctBy { it.id }.sortedByDescending { it.exports }.take(10)
                        item("popular") {
                            PackShelf("Populer", popular, 188.dp, Modifier.rise("popular", 3, played), ::openPack)
                        }
                        StickerRecs.shelves.forEachIndexed { i, (title, keyword) ->
                            val packs = recs[keyword].orEmpty().take(12)
                            if (packs.isNotEmpty()) item(keyword) {
                                PackShelf(title, packs, 138.dp, Modifier.rise(keyword, minOf(4 + i, 6), played), ::openPack) { search(keyword) }
                            }
                        }
                    }
                }
            }
        }
    }
    BackHandler { goBack() }
}


/** Rekomendasi: API cuma punya pencarian, jadi baris-barisnya diisi dari kata kunci siap pakai. */
private object StickerRecs {
    val shelves = listOf("Meme lucu" to "meme", "Kucing" to "kucing", "Anime" to "anime", "Reaksi chat" to "reaction")
    val chips = listOf("Meme" to "meme", "Kucing" to "kucing", "Anime" to "anime", "Reaksi" to "reaction", "Bucin" to "bucin", "Islami" to "islami")
    var cache: Map<String, List<StickerPack>> = emptyMap()
        private set

    /** Ambil semua baris sekaligus. Hasil disimpan selama aplikasi hidup. */
    suspend fun load(): Pair<Map<String, List<StickerPack>>, String?> = coroutineScope {
        val jobs = shelves.map { (_, keyword) ->
            keyword to async(Dispatchers.IO) { runCatching { StickerlyApi.search(keyword) } }
        }
        var failure: String? = null
        val out = LinkedHashMap<String, List<StickerPack>>()
        jobs.forEach { (keyword, job) ->
            job.await()
                .onSuccess { packs ->
                    val usable = packs.filter { !it.animated && it.stickers.size >= 3 }
                    if (usable.isNotEmpty()) out[keyword] = usable
                }
                .onFailure { failure = it.message }
        }
        if (out.size == shelves.size) cache = out
        out to if (out.isEmpty()) failure ?: "Belum ada rekomendasi." else null
    }
}

@Composable
private fun StickerHint(text: String) {
    Text(text, color = MgMuted, fontFamily = LxFont, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp))
}

/** Satu baris pack yang digeser ke samping. */
@Composable
private fun PackShelf(title: String, packs: List<StickerPack>, width: Dp, modifier: Modifier, onOpen: (StickerPack) -> Unit, onMore: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontFamily = LxFont, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (onMore != null) Text("Lihat semua", color = LxCoral, fontFamily = LxFont, fontSize = 12.sp, modifier = Modifier.pressable { onMore() })
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(packs, key = { it.id }) { pack -> PackCard(pack, width) { onOpen(pack) } }
        }
    }
}

/** Kartu kaca dengan intipan 4 stiker. */
@Composable
private fun PackCard(pack: StickerPack, width: Dp, onClick: () -> Unit) {
    Column(Modifier.width(width).pressable(0.96f, onClick).mgGlass(RoundedCornerShape(22.dp), 0.07f).padding(10.dp)) {
        val preview = pack.stickers.take(if (Perf.low) 1 else 4)
        Column(Modifier.fillMaxWidth().aspectRatio(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            preview.chunked(2).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { AsyncImage(model = it.url, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
        Text(pack.name, color = Color.White, fontFamily = LxFont, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text("${pack.stickers.size} stiker", color = MgMuted, fontFamily = LxFont, fontSize = 10.sp)
    }
}

@Composable
private fun PackListRow(pack: StickerPack, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().pressable(0.98f, onClick).mgGlass(RoundedCornerShape(20.dp), 0.07f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(model = pack.previewUrl, contentDescription = pack.name, contentScale = ContentScale.Fit,
            modifier = Modifier.size(80.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .06f)).padding(6.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(pack.name, color = Color.White, fontFamily = LxFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(pack.author, color = MgMuted, fontFamily = LxFont, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${pack.stickers.size} stiker" + if (pack.animated) " · animasi (belum bisa dipasang)" else "", color = MgMuted, fontFamily = LxFont, fontSize = 11.sp)
        }
    }
}
