package com.lexiaa.music

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private data class StickerPack(
    val name: String,
    val author: String,
    val shareUrl: String,
    val previewUrl: String?,
    val animated: Boolean,
    val exports: Int,
    val views: Int,
    val stickerCount: Int
)

private object StickerlyApi {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun search(query: String): List<StickerPack> {
        val token = BuildConfig.STICKERLY_TOKEN.trim()
        if (token.isBlank()) throw IOException("Token Stickerly belum dipasang. Tambahkan GitHub Secret STICKERLY_TOKEN.")
        val url = HttpUrl.Builder()
            .scheme("https").host("v1.fazzcode.eu.cc")
            .addPathSegments("api/stickerly/search")
            .addQueryParameter("query", query)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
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
                    val prefix = p.optString("resourceUrlPrefix").takeIf { it.startsWith("https://") }
                    val files = p.optJSONArray("resourceFiles")
                    val first = files?.optString(0)?.takeIf { it.isNotBlank() }
                    val preview = if (prefix != null && first != null) prefix + first else null
                    add(
                        StickerPack(
                            name = p.optString("name", "Sticker tanpa nama"),
                            author = p.optString("authorName", p.optString("owner", "Tidak diketahui")),
                            shareUrl = p.optString("shareUrl"),
                            previewUrl = preview,
                            animated = p.optBoolean("animated") || p.optBoolean("isAnimated"),
                            exports = p.optInt("exportCount"),
                            views = p.optInt("viewCount"),
                            stickerCount = files?.length() ?: 0
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun StickerSearchApp(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun search() {
        val q = query.trim()
        if (q.isEmpty() || loading) return
        loading = true
        searched = true
        error = null
        results = emptyList()
        scope.launch {
            try {
                results = withContext(Dispatchers.IO) { StickerlyApi.search(q) }
            } catch (e: Exception) {
                error = e.message ?: "Terjadi kesalahan saat mencari stiker."
            } finally {
                loading = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StickerIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", onClose)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Cari Stiker", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Temukan sticker pack dari Sticker.ly", color = Color.White.copy(alpha = .58f), fontSize = 12.sp)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .08f))
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Color.White),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text("Cari meme, anime, ekspresi...", color = Color.White.copy(alpha = .4f), fontSize = 14.sp)
                            inner()
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() })
                )
                if (query.isNotEmpty()) {
                    Icon(Icons.Rounded.Close, "Hapus", tint = Color.White.copy(alpha = .6f), modifier = Modifier.size(20.dp).pressable { query = "" })
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.clip(CircleShape).background(Color.White).pressable { search() }.padding(9.dp),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Search, "Cari", tint = Color(0xFF101522), modifier = Modifier.size(20.dp)) }
            }

            when {
                loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        Text("Sedang mencari stiker...", color = Color.White.copy(alpha = .65f), fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                error != null -> Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Pencarian gagal", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(error.orEmpty(), color = Color.White.copy(alpha = .65f), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        Text("Coba lagi", color = Color(0xFF101522), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp).clip(CircleShape).background(Color.White).pressable { search() }.padding(horizontal = 22.dp, vertical = 10.dp))
                    }
                }
                results.isNotEmpty() -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { Text("${results.size} sticker pack ditemukan", color = Color.White.copy(alpha = .58f), fontSize = 12.sp) }
                    items(results) { pack ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .07f)).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = pack.previewUrl,
                                contentDescription = pack.name,
                                modifier = Modifier.size(88.dp).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = .06f)),
                                contentScale = ContentScale.Crop
                            )
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(pack.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(pack.author, color = Color.White.copy(alpha = .55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                                Text("${pack.stickerCount} stiker  •  ${pack.exports} ekspor  •  ${pack.views} dilihat${if (pack.animated) "  •  Animasi" else ""}", color = Color.White.copy(alpha = .5f), fontSize = 10.sp, maxLines = 2, modifier = Modifier.padding(top = 5.dp))
                                if (pack.shareUrl.startsWith("https://")) {
                                    Text("Buka di Sticker.ly ↗", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 7.dp).pressable {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pack.shareUrl))) }
                                        })
                                }
                            }
                        }
                    }
                }
                searched -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("Belum ada sticker pack untuk kata kunci ini.", color = Color.White.copy(alpha = .6f), fontSize = 13.sp)
                }
                else -> Box(Modifier.fillMaxWidth().weight(1f).padding(28.dp), contentAlignment = Alignment.Center) {
                    Text("Ketik kata kunci untuk menemukan sticker pack.", color = Color.White.copy(alpha = .45f), fontSize = 14.sp)
                }
            }
        }
    }
    BackHandler { onClose() }
}

@Composable
private fun StickerIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = .08f)).pressable { onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}
