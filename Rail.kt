package com.lexiaa.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Sidebar kiri yang bisa digeser:
 * - geser dari tepi kiri layar / tarik gagangnya -> kebuka
 * - geser balik ke kiri -> nutup
 * - ketuk gagang -> toggle
 */
@Composable
fun BoxScope.SideRail(selected: Int, onSelect: (Int) -> Unit, onYoutube: () -> Unit = {}) {
    val closedX = with(LocalDensity.current) { -64.dp.toPx() } // sisa 10dp gagang kelihatan
    val offset = remember { Animatable(closedX) }
    val scope = rememberCoroutineScope()

    fun settle(open: Boolean) {
        scope.launch {
            offset.animateTo(if (open) 0f else closedX, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow))
        }
    }

    val dragState = rememberDraggableState { d ->
        scope.launch { offset.snapTo((offset.value + d).coerceIn(closedX, 0f)) }
    }
    val dragger = Modifier.draggable(
        state = dragState,
        orientation = Orientation.Horizontal,
        onDragStopped = { v -> settle(if (abs(v) > 500f) v > 0 else offset.value > closedX / 2) }
    )

    // zona swipe di tepi kiri layar
    Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(24.dp).then(dragger))

    Row(
        Modifier.align(Alignment.CenterStart)
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .then(dragger),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.width(52.dp).barPanel(RoundedCornerShape(26.dp), Color(0xF01A1F2E)).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            NavItems.forEachIndexed { i, n ->
                val bg by animateColorAsState(if (i == selected) ActiveBg else Color.Transparent, label = "navbg")
                Box(
                    Modifier.size(44.dp).pressable(0.85f) { onSelect(i); settle(false) }.clip(CircleShape).background(bg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (i == selected) n.solid else n.outline, null, tint = if (i == selected) Color.White else Color(0xFF9AA0B0), modifier = Modifier.size(24.dp))
                }
            }
            // menu YouTube: pencarian & tontonan YouTube sendiri, terpisah dari musik Lexiaa
            Box(Modifier.width(28.dp).height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            Box(
                Modifier.size(44.dp).pressable(0.85f) { onYoutube(); settle(false) }.clip(CircleShape),
                contentAlignment = Alignment.Center
            ) { YtLogo(26.dp) }
        }
        // gagang
        Box(
            Modifier.width(10.dp).height(110.dp).clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) { settle(offset.value < closedX / 2) },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.width(4.dp).height(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.45f)))
        }
    }
}
