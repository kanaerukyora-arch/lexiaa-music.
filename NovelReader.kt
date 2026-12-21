package com.lexiaa.music

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt

private class ReaderTheme(val name: String, val bg: Color, val fg: Color)

private val THEMES = listOf(
    ReaderTheme("Malam", Color(0xFF090B10), Color(0xFFE7EAF1)),
    ReaderTheme("AMOLED", Color(0xFF000000), Color(0xFFC9C9C9)),
    ReaderTheme("Terang", Color(0xFFFFFFFF), Color(0xFF1C1C1E)),
    ReaderTheme("Kertas", Color(0xFFF4F0E8), Color(0xFF242424)),
    ReaderTheme("Sepia", Color(0xFFEAD9B8), Color(0xFF4A3520)),
    ReaderTheme("Abu", Color(0xFF2B2D31), Color(0xFFD8DADF)),
    ReaderTheme("Hijau", Color(0xFFD7E8D0), Color(0xFF22331F)),
    ReaderTheme("Biru laut", Color(0xFF0D1B2A), Color(0xFFC7D8EA)),
    ReaderTheme("Sakura", Color(0xFFFBE4EA), Color(0xFF4A2430)),
    ReaderTheme("Ungu", Color(0xFF1C1430), Color(0xFFDCD3F0))
)

private val FONTS: List<Pair<String, FontFamily>> = listOf(
    "Bawaan" to FontFamily.Default,
    "Poppins" to FontFamily(Font(R.font.poppins_regular), Font(R.font.poppins_medium, FontWeight.Medium), Font(R.font.poppins_bold, FontWeight.Bold)),
    "Serif" to FontFamily.Serif,
    "Mono" to FontFamily.Monospace,
    "Tulisan tangan" to FontFamily.Cursive
)

private fun Modifier.readerGlass(fg: Color, shape: Shape = CircleShape, a: Float = 0.08f): Modifier = this.clip(shape)
    .background(Brush.verticalGradient(listOf(fg.copy(alpha = a + 0.04f), fg.copy(alpha = a * 0.5f))))
    .border(1.dp, Brush.linearGradient(listOf(fg.copy(alpha = 0.28f), fg.copy(alpha = 0.05f), fg.copy(alpha = 0.14f))), shape)

/** 0% = 12sp, 50% = 18sp (ukuran lama), 100% = 30sp. */
private fun sizeOf(p: Int): Float = if (p <= 50) 12f + p * 0.12f else 18f + (p - 50) * 0.24f

@Composable
internal fun NovelReaderScreen(
    chapter: NovelChapter, text: NovelText?, loading: Boolean, error: String,
    index: Int, total: Int, onBack: () -> Unit, onChapter: (Int) -> Unit
) {
    val context = LocalContext.current
    // preferensi baca disimpan, jadi tidak balik ke awal tiap keluar
    val prefs = remember { context.getSharedPreferences("lexiaa_novel_reader", Context.MODE_PRIVATE) }
    var themeId by remember { mutableIntStateOf(prefs.getInt("theme", 0).coerceIn(0, THEMES.lastIndex)) }
    var fontId by remember { mutableIntStateOf(prefs.getInt("font", 0).coerceIn(0, FONTS.lastIndex)) }
    var percent by remember { mutableIntStateOf(prefs.getInt("size", 50).coerceIn(0, 100)) }
    var panel by remember { mutableStateOf(false) }

    val theme = THEMES[themeId]
    val family = FONTS[fontId].second
    val fg = theme.fg
    val soft = fg.copy(alpha = 0.55f)
    val line = fg.copy(alpha = 0.10f)
    val size = sizeOf(percent)

    Column(Modifier.fillMaxSize().background(theme.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).readerGlass(fg).clickable { onBack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = fg, modifier = Modifier.size(20.dp))
            }
            Text(chapter.title, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            Box(Modifier.size(40.dp).readerGlass(fg, a = if (panel) 0.20f else 0.08f).clickable { panel = !panel }, contentAlignment = Alignment.Center) {
                Text("Aa", color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (loading) CircularProgressIndicator(color = fg, modifier = Modifier.align(Alignment.Center))
            else key(chapter.url) {
                LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(horizontal = 23.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy((size * 0.9f).dp)) {
                    item { Text(text?.title ?: chapter.title, color = fg, fontFamily = family, fontSize = (size + 4).sp, fontWeight = FontWeight.Bold, lineHeight = (size * 1.6f).sp) }
                    if (text?.paragraphs.isNullOrEmpty()) item { Text(error.ifBlank { "Konten chapter tidak terbaca." }, color = fg, fontSize = size.sp) }
                    items(text?.paragraphs ?: emptyList()) { para ->
                        if (para.startsWith(NOVEL_IMG)) AsyncImage(para.removePrefix(NOVEL_IMG), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.FillWidth)
                        else Text(para, color = fg, fontFamily = family, fontSize = size.sp, lineHeight = (size * 1.7f).sp)
                    }
                }
            }
        }

        AnimatedVisibility(panel) {
            Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().readerGlass(fg, RoundedCornerShape(26.dp)).padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Pengaturan baca", color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("Reset", color = fg, fontSize = 12.sp, modifier = Modifier.readerGlass(fg).clickable {
                        themeId = 0; fontId = 0; percent = 50; prefs.edit().clear().apply()
                    }.padding(horizontal = 14.dp, vertical = 7.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(32.dp).readerGlass(fg).clickable { panel = false }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, "Tutup", tint = fg, modifier = Modifier.size(18.dp))
                    }
                }
                Text("Tema · ${theme.name}", color = soft, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(THEMES.size) { i ->
                        val t = THEMES[i]
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).background(t.bg)
                                .border(if (i == themeId) 3.dp else 1.dp, if (i == themeId) Color(0xFF5B8CFF) else soft, CircleShape)
                                .clickable { themeId = i; prefs.edit().putInt("theme", i).apply() },
                            contentAlignment = Alignment.Center
                        ) { Text("A", color = t.fg, fontWeight = FontWeight.Bold) }
                    }
                }
                Text("Font", color = soft, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FONTS.size) { i ->
                        Text(
                            FONTS[i].first, fontFamily = FONTS[i].second, fontSize = 13.sp,
                            color = if (i == fontId) theme.bg else fg,
                            modifier = Modifier.clip(CircleShape).background(if (i == fontId) fg else line)
                                .clickable { fontId = i; prefs.edit().putInt("font", i).apply() }.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
                Text("Ukuran · $percent%", color = soft, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
                Slider(
                    value = percent.toFloat(), onValueChange = { percent = it.roundToInt() },
                    onValueChangeFinished = { prefs.edit().putInt("size", percent).apply() },
                    valueRange = 0f..100f, modifier = Modifier.padding(horizontal = 20.dp),
                    colors = SliderDefaults.colors(thumbColor = fg, activeTrackColor = fg, inactiveTrackColor = line)
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Sebelumnya", color = if (index > 0) fg else soft, fontSize = 13.sp, modifier = Modifier.readerGlass(fg).clickable(enabled = index > 0) { onChapter(index - 1) }.padding(horizontal = 18.dp, vertical = 11.dp))
            Text("${index + 1}/$total", color = soft, fontSize = 11.sp)
            Text("Selanjutnya ›", color = if (index < total - 1) fg else soft, fontSize = 13.sp, modifier = Modifier.readerGlass(fg).clickable(enabled = index < total - 1) { onChapter(index + 1) }.padding(horizontal = 18.dp, vertical = 11.dp))
        }
    }
}
