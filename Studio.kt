package com.lexiaa.music

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

private val Ease = CubicBezierEasing(.22f, 1f, .36f, 1f)

/** Animasi klik: lingkaran menyebar dari titik sentuh + tombol mengecil sedikit. */
object StudioIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node_(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1

    private class Node_(val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private val ripple = Animatable(1f)
        private val press = Animatable(1f)
        private var at = Offset.Zero
        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { i ->
                    if (i is PressInteraction.Press) {
                        at = i.pressPosition
                        launch { ripple.snapTo(0f); ripple.animateTo(1f, tween(700, easing = Ease)) { invalidateDraw() } }
                        launch { press.animateTo(.96f, tween(160, easing = Ease)) { invalidateDraw() } }
                    } else if (i is PressInteraction.Release || i is PressInteraction.Cancel) {
                        launch { press.animateTo(1f, tween(300, easing = Ease)) { invalidateDraw() } }
                    }
                }
            }
        }
        override fun ContentDrawScope.draw() {
            scale(press.value) {
                this@draw.drawContent()
                val p = ripple.value
                if (p < 1f) clipPath(Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(size.toRect(), androidx.compose.ui.geometry.CornerRadius(minOf(size.minDimension / 2f, 24.dp.toPx()))))
                }) {
                    drawCircle(Color.White.copy(alpha = .24f * (1f - p)), hypot(size.width, size.height) * 1.1f * p, at)
                }
            }
        }
    }
}

/** Animasi scroll: naik, membesar, dan dari buram jadi jelas. Sekali per item. */
@Composable
private fun StudioReveal(order: Int, content: @Composable () -> Unit) {
    var seen by rememberSaveable { mutableStateOf(Perf.low) }
    val a = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!seen) { delay((order % 5) * 70L); a.animateTo(1f, tween(900, easing = Ease)); seen = true }
    }
    Column(Modifier.graphicsLayer {
        val v = a.value
        alpha = v; translationY = (1 - v) * 28.dp.toPx()
        scaleX = .985f + .015f * v; scaleY = scaleX
        val r = (1 - v) * 6.dp.toPx()
        renderEffect = if (Build.VERSION.SDK_INT >= 31 && r > .5f) BlurEffect(r, r, TileMode.Decal) else null
    }) { content() }
}

class RevealList(private val base: LazyListScope) : LazyListScope by base {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) =
        base.item(key, contentType) { StudioReveal(0) { content() } }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) =
        base.items(count, key, contentType) { i -> StudioReveal(i) { itemContent(i) } }
}

class SideItem(val label: String, val icon: ImageVector, val subs: List<Pair<String, () -> Unit>> = emptyList(), val group: String = "MENU", val active: Boolean = false, val go: () -> Unit = {})

/** Sidebar gelap: dibuka lewat garis 3 atau digeser dari tepi kiri, ditutup dengan digeser balik. */
@Composable
fun BoxScope.SideMenu(items: List<SideItem>, showButton: Boolean = true, onProfile: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val width = with(LocalDensity.current) { 290.dp.toPx() }
    val p = remember { Animatable(0f) } // 0 tertutup, 1 terbuka
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf<String?>(null) }
    fun settle(open: Boolean) { scope.launch { p.animateTo(if (open) 1f else 0f, tween(500, easing = Ease)) } }
    val drag = Modifier.draggable(
        rememberDraggableState { d -> scope.launch { p.snapTo((p.value + d / width).coerceIn(0f, 1f)) } },
        Orientation.Horizontal,
        onDragStopped = { v -> settle(if (abs(v) > 500f) v > 0 else p.value > .5f) }
    )
    val shown by remember { derivedStateOf { p.value > 0f } }
    BackHandler(shown) { settle(false) }

    if (showButton) Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp).size(44.dp).clip(CircleShape)
        .background(CircleBtn).clickable { settle(true) }, contentAlignment = Alignment.Center
    ) { Icon(Icons.Rounded.Menu, "Menu", tint = Color.White) }
    // zona geser di tepi kiri
    Box(Modifier.fillMaxHeight().width(28.dp).systemGestureExclusion().then(drag))
    // gagang di tepi kiri: tanda kalau bisa digeser (bisa diketuk juga)
    Box(Modifier.align(Alignment.CenterStart).size(width = 16.dp, height = 96.dp).systemGestureExclusion().then(drag)
        .clickable(remember { MutableInteractionSource() }, null) { settle(true) }
        .background(CircleBtn, RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)), contentAlignment = Alignment.Center
    ) { Box(Modifier.size(width = 4.dp, height = 36.dp).background(Color.White.copy(alpha = .6f), CircleShape)) }

    if (!shown) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.value }.background(Color.Black.copy(alpha = .55f)).then(drag)
        .clickable(remember { MutableInteractionSource() }, null) { settle(false) })
    Column(
        Modifier.offset { IntOffset(((p.value - 1f) * width).roundToInt(), 0) }.fillMaxHeight().width(290.dp)
            .background(Color(0xFF10131D), RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)).then(drag)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.lexiaa_symbol), null, Modifier.height(34.dp).aspectRatio(810f / 646f))
            Text("Lexiaa", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Color(0xFF191D2A), RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = Color(0xFF9AA0B0), modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f).padding(start = 10.dp)) {
                if (query.isEmpty()) Text(tx("Cari menu..."), color = Color(0xFF6B7285), fontSize = 14.sp)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
            }
        }
        val found = items.filter { i -> i.label.contains(query, true) || i.subs.any { it.first.contains(query, true) } }
        var lastGroup = ""
        found.forEach { item -> key(item.label) {
            if (item.group != lastGroup) {
                lastGroup = item.group
                Text(tx(item.group), color = Color(0xFF6B7285), fontSize = 11.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp))
            }
            val open = expanded == item.label || (query.isNotEmpty() && item.subs.any { it.first.contains(query, true) })
            val turn by animateFloatAsState(if (open) 180f else 0f, tween(400, easing = Ease), label = "arrow")
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).background(if (item.active) Color(0xFF252B40) else Color.Transparent, RoundedCornerShape(12.dp)).pressable(.96f) {
                if (item.subs.isEmpty()) { settle(false); item.go() } else expanded = if (open) null else item.label
            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).background(if (item.active) Color(0xFF4A57C8) else Color(0xFF1C2130), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(item.icon, null, tint = if (item.active) Color.White else Color(0xFFB7BEF5), modifier = Modifier.size(19.dp))
                }
                Text(item.label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                if (item.subs.isNotEmpty()) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color(0xFF9AA0B0), modifier = Modifier.graphicsLayer { rotationZ = turn })
            }
            AnimatedVisibility(open, enter = expandVertically(tween(450, easing = Ease)) + fadeIn(tween(450)),
                exit = shrinkVertically(tween(300, easing = Ease)) + fadeOut(tween(200))) {
                Column {
                    item.subs.forEach { (label, go) ->
                        Row(Modifier.fillMaxWidth().pressable(.96f) { settle(false); go() }.padding(start = 23.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(5.dp).background(Color(0xFF7C8CFF), CircleShape))
                            Text(label, color = Color(0xFFC9CEDB), fontSize = 14.sp, modifier = Modifier.padding(start = 21.dp))
                        }
                    }
                }
            }
        } }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp).background(Color(0xFF191D2A), RoundedCornerShape(14.dp))
            .pressable(.96f) { settle(false); onProfile() }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF3A4260)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Person, null, tint = Color.White)
                if (Account.photo != null) coil.compose.AsyncImage(Account.photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(Account.name ?: tx("Profil"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(Account.email ?: tx("Belum masuk"), color = Color(0xFF9AA0B0), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
