package com.lexiaa.music

import android.os.Build
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.draw.drawWithContent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Kaca bergaya tema Glass (kaca tipis gelap + kilau halus + garis tepi gradasi). Dipakai pop-up & bar bawah.
 * Parameter [strength] mengatur terang kilau; [angle] diabaikan (dipertahankan biar pemanggil lama tetap jalan).
 * Mode performa Rendah: solid biasa.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    strength: Float = 1f,
    base: Color = Color(0xCC121726),
    angle: State<Float>? = null
): Modifier =
    if (Perf.low) this.clip(shape).background(Color(0xF01A1F2E)).border(1.dp, Color.White.copy(alpha = 0.08f), shape)
    else this.clip(shape)
        .background(base)
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f * strength), Color.White.copy(alpha = 0.04f * strength))))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.12f))),
            shape
        )

/**
 * Glass bening netral (tanpa warna): dipakai kalau blur beneran nggak tersedia (Android < 12, mode hemat, tema non-glass).
 * Konten di belakang tetap tembus; cuma ada gelapan tipis + kilau putih di pinggir.
 */
fun Modifier.refGlass(shape: Shape, solid: Color = Color(0xEE2A2D3A)): Modifier = when {
    !AppTheme.glass -> clip(shape).background(solid)
    Perf.low -> clip(shape).background(Color(0xF0171A26)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)
    else -> clip(shape)
        .background(Color.Black.copy(alpha = 0.34f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f))))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.30f))),
            shape
        )
}

// =====================================================================================
//  BLUR BELAKANG (frosted glass beneran): isi layar direkam ke satu layer, lalu tiap kaca
//  menggambar salinan layer itu tepat di belakangnya dengan di-blur. Butuh Android 12+ (RenderEffect).
// =====================================================================================

@Stable
class Backdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)   // posisi sumber (isi layar) di root
}

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** Tandai isi layar yang mau di-blur di belakang kaca. Jangan dipasang di parent yang berisi kacanya sendiri. */
fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record(this, layoutDirection, IntSize(size.width.toInt(), size.height.toInt())) { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

/**
 * Kaca bening: konten di belakang tembus dan ke-blur. Isi (teks, ikon) tetap tajam.
 * Kalau blur nggak tersedia otomatis pakai [refGlass].
 */
@Composable
fun BackdropGlass(
    shape: Shape,
    modifier: Modifier = Modifier,
    blur: Dp = 24.dp,
    solid: Color = Color(0xEE2A2D3A),
    content: @Composable BoxScope.() -> Unit
) {
    val b = LocalBackdrop.current
    val real = b != null && Build.VERSION.SDK_INT >= 31 && AppTheme.glass && !Perf.low
    if (!real || b == null) {
        Box(
            modifier.refGlass(shape, solid).then(if (AppTheme.glass) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), shape)),
            content = content
        )
        return
    }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val effect = rememberGraphicsLayer()   // layer khusus berisi salinan layar yang di-blur
    Box(modifier.clip(shape)) {
        // 1) salinan isi layar di belakang, di-blur (efek blur dipasang di layer-nya sendiri, bukan di isi kaca)
        Box(
            Modifier.matchParentSize()
                .onGloballyPositioned { pos = it.positionInRoot() }
                .drawWithContent {
                    val r = blur.toPx()
                    effect.renderEffect = BlurEffect(r, r, TileMode.Clamp)
                    effect.clip = true
                    effect.record(this, layoutDirection, IntSize(size.width.toInt(), size.height.toInt())) {
                        translate(b.origin.x - pos.x, b.origin.y - pos.y) { drawLayer(b.layer) }
                    }
                    drawLayer(effect)
                }
        )
        // 2) kaca: gelapan tipis biar teks kebaca + kilau putih (netral, tanpa warna)
        Box(
            Modifier.matchParentSize()
                .background(Color.Black.copy(alpha = 0.10f))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f))))
        )
        // 3) pinggir kaca
        Box(
            Modifier.matchParentSize().border(
                1.dp,
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.60f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.34f))),
                shape
            )
        )
        content()
    }
}

/** Latar jendela dialog: gelapin dikit + blur isi aplikasi di belakangnya (Android 12+, kalau perangkat mendukung). */
@Composable
fun DialogWindowFx(dim: Float = 0.55f, blurPx: Int = 32) {
    val v = LocalView.current
    SideEffect {
        val w = (v.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        w.setDimAmount(dim)
    }
}

/** Wadah pop-up standar: liquid glass, muncul halus (fade + membesar sedikit), pantulan cahaya bergerak pelan. */
@Composable
fun GlassDialog(
    onDismiss: () -> Unit,
    maxWidth: Dp = 340.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogWindowFx()
        val enter = remember { Animatable(if (Perf.low) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
        Column(
            Modifier.padding(horizontal = 28.dp).widthIn(max = maxWidth).fillMaxWidth()
                .graphicsLayer { alpha = enter.value; val sc = 0.94f + 0.06f * enter.value; scaleX = sc; scaleY = sc }
                .liquidGlass(RoundedCornerShape(30.dp), base = Color(0xE6121828))
                .padding(22.dp),
            content = content
        )
    }
}

@Composable
fun GlassTitle(text: String) {
    Text(text, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun GlassBody(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)
}

/** Baris tombol di bawah pop-up, rata kanan */
@Composable
fun GlassActions(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** Tombol utama: pil putih bersih, teks gelap */
@Composable
fun GlassPrimary(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color(0xFF0B0E17), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.pressable(0.95f, onClick).clip(CircleShape).background(Color.White.copy(alpha = 0.94f))
            .padding(horizontal = 20.dp, vertical = 10.dp)
    )
}

/** Tombol sekunder: pil kaca tipis */
@Composable
fun GlassGhost(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.pressable(0.95f, onClick).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f)).border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    )
}

/** Kolom isian bergaya kaca */
@Composable
fun GlassField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
        cursorBrush = SolidColor(Color.White),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                if (value.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.40f), fontSize = 15.sp)
                inner()
            }
        }
    )
}

/** Menu kecil (pengganti DropdownMenu): liquid glass, muncul di pojok kanan-atas induknya */
@Composable
fun GlassMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!expanded) return
    Popup(alignment = Alignment.TopStart, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.width(220.dp).liquidGlass(RoundedCornerShape(22.dp), base = Color(0xCC0E1322)).padding(vertical = 6.dp),
            content = content
        )
    }
}

@Composable
fun GlassMenuItem(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onClick).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text, color = if (selected) Color.White else Color.White.copy(alpha = 0.72f), fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f)
        )
        if (selected) Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
    }
}
