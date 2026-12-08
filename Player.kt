package com.example.musikku

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MiniPlayer(song: Song, playing: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    var liked by remember { mutableStateOf(false) }
    val heart = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) {
            heart.animateTo(1.45f, tween(120))
            heart.animateTo(1f, spring(Spring.DampingRatioMediumBouncy))
        }
    }

    Row(
        modifier.fillMaxWidth().height(60.dp)
            .clip(CircleShape).background(Color(0xEE2A2D3A))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(song, Modifier.size(42.dp), CircleShape)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Color(0xFFB0B5C4), fontSize = 12.sp, maxLines = 1)
        }
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
            tint = if (liked) Color(0xFFFF5C7A) else Color.White,
            modifier = Modifier.size(26.dp)
                .graphicsLayer { scaleX = heart.value; scaleY = heart.value }
                .pressable(0.8f) { liked = !liked }
        )
        Spacer(Modifier.width(10.dp))
        Crossfade(playing, label = "playpause") { p ->
            PlayCircle(
                44.dp, Color.White, Color.Black,
                if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
            ) { onToggle() }
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(34.dp).pressable(0.8f) { })
    }
}
