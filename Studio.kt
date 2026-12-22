package com.lexiaa.music

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.*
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
private fun Reveal(order: Int, content: @Composable () -> Unit) {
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
        base.item(key, contentType) { Reveal(0) { content() } }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) =
        base.items(count, key, contentType) { i -> Reveal(i) { itemContent(i) } }
}

class RevealGrid(private val base: LazyGridScope) : LazyGridScope by base {
    override fun item(key: Any?, span: (LazyGridItemSpanScope.() -> GridItemSpan)?, contentType: Any?, content: @Composable LazyGridItemScope.() -> Unit) =
        base.item(key, span, contentType) { Reveal(0) { content() } }
    override fun items(count: Int, key: ((Int) -> Any)?, span: (LazyGridItemSpanScope.(Int) -> GridItemSpan)?, contentType: (Int) -> Any?, itemContent: @Composable LazyGridItemScope.(Int) -> Unit) =
        base.items(count, key, span, contentType) { i -> Reveal(i) { itemContent(i) } }
}

/** Tiga cahaya yang bergerak pelan di belakang kaca. */
@Composable
fun StudioLights() {
    val t = if (Perf.low) null else rememberInfiniteTransition(label = "lights")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(18000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
    Box(Modifier.fillMaxSize().drawBehind {
        val d = t?.value ?: 0f
        val w = size.width
        fun glow(c: Color, x: Float, y: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = .55f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        glow(Color(0xFF5B3DF0), w * (.05f + .14f * d), size.height * (.06f + .05f * d), w * .95f)
        glow(Color(0xFFB02A78), w * (1f - .16f * d), size.height * (.46f - .05f * d), w * .8f)
        glow(Color(0xFF1480B0), w * (.2f + .2f * d), size.height * (.9f - .06f * d), w * .75f)
    })
}

/** Tombol garis 3 di kiri atas + bar samping kaca. */
@Composable
fun StudioMenu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    val p by animateFloatAsState(if (open) 1f else 0f, tween(600, easing = Ease), label = "drawer")
    BackHandler(open) { open = false }
    if (p > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f * p))
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { open = false })
    if (p > 0f) BackdropGlass(
        RoundedCornerShape(28.dp),
        Modifier.offset { IntOffset((-(1 - p) * 344.dp.toPx()).roundToInt(), 0) }
            .statusBarsPadding().navigationBarsPadding().padding(12.dp).fillMaxHeight().width(280.dp)
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 68.dp, bottom = 16.dp)) {
            items.forEachIndexed { i, (label, go) ->
                val a by animateFloatAsState(if (open) 1f else 0f, tween(500, if (open) 100 + i * 50 else 0, Ease), label = "item")
                Box(Modifier.fillMaxWidth().graphicsLayer { alpha = a; translationX = -(1 - a) * 14.dp.toPx() }
                    .heightIn(min = 48.dp).pressable(.96f) { open = false; go() }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) { Text(label, color = Color.White, fontSize = 16.sp) }
            }
        }
    }
    Box(Modifier.statusBarsPadding().padding(start = 18.dp, top = 14.dp).size(44.dp)
        .barPanel(RoundedCornerShape(22.dp), Color(0xF01A1F2E)).clickable { open = !open }
        .drawBehind {
            val w = 20.dp.toPx(); val x = (size.width - w) / 2; val mid = size.height / 2; val gap = 6.dp.toPx()
            fun line(y: Float, deg: Float, alpha: Float) = rotate(deg, Offset(size.width / 2, y)) {
                drawLine(Color.White.copy(alpha = alpha), Offset(x, y), Offset(x + w, y), 2.dp.toPx(), StrokeCap.Round)
            }
            line(mid - gap * (1 - p), 45f * p, 1f)
            line(mid, 0f, 1f - p)
            line(mid + gap * (1 - p), -45f * p, 1f)
        })
}
