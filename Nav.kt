package com.lexiaa.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Header brand: simbol logo Lexiaa (tanpa tulisan di gambarnya) + teks "Lexiaa Music" */
@Composable
fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.lexiaa_symbol), null,
            Modifier.height(40.dp).aspectRatio(810f / 646f)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            "Lexiaa Music", color = Color.White, fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp
        )
    }
}

/** Ikon navigasi: garis tipis (outline) kalau tidak dipilih, solid kalau dipilih. Dipakai bar bawah & sidebar. */
class NavIcon(val outline: ImageVector, val solid: ImageVector, val label: String)

val NavItems = listOf(
    NavIcon(Icons.Outlined.Home, Icons.Filled.Home, "Beranda"),
    NavIcon(Icons.Outlined.Search, Icons.Filled.Search, "Cari"),
    NavIcon(Icons.Outlined.MusicNote, Icons.Filled.MusicNote, "Koleksi"),
    NavIcon(Icons.Outlined.PersonOutline, Icons.Filled.Person, "Profil"),
    NavIcon(Icons.Outlined.Info, Icons.Filled.Info, "Tentang")
)

/** Bar navigasi bawah: Beranda | Cari | Koleksi | Profil | Tentang */
@Composable
fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(33.dp))
            .background(Color(0xF01A1F2E)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavItems.forEachIndexed { i, n ->
            BarItem(if (i == selected) n.solid else n.outline, tx(n.label), i == selected, Modifier.weight(1f)) { onSelect(i) }
        }
    }
}

@Composable
private fun BarItem(icon: ImageVector, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint = if (active) Color.White else Color(0xFF9AA0B0)
    Column(
        modifier.fillMaxHeight().pressable(0.9f) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (active) Color(0xFF2E3448) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 3.dp)
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp)) }
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}
