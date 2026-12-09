package com.lexiaa.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Logo kata LEXIAA: tiga batang equalizer pink + huruf kapital tebal. Sengaja besar biar brand menonjol. */
@Composable
fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.height(38.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            listOf(0.55f, 1f, 0.75f).forEach {
                Box(
                    Modifier.width(9.dp).fillMaxHeight(it).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFFF9DB0), Color(0xFFFF4D6D))))
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(
            "LEXIAA", color = Color.White, fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = 6.sp
        )
    }
}

/** Bar navigasi bawah: Beranda | Cari | Playlist (Koleksi) | Profil | About */
@Composable
fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(33.dp))
            .background(Color(0xF01A1F2E)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BarItem(Icons.Rounded.Home, "Beranda", selected == 0, Modifier.weight(1f)) { onSelect(0) }
        BarItem(Icons.Rounded.Search, "Cari", selected == 1, Modifier.weight(1f)) { onSelect(1) }
        BarItem(Icons.Rounded.LibraryMusic, "Playlist", selected == 2, Modifier.weight(1f)) { onSelect(2) }
        BarItem(Icons.Rounded.Person, "Profil", selected == 3, Modifier.weight(1f)) { onSelect(3) }
        BarItem(Icons.Rounded.Info, "About", selected == 4, Modifier.weight(1f)) { onSelect(4) }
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
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}
