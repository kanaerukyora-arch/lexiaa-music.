package com.lexiaa.music

import android.os.Build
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
 * LIQUID GLASS: kaca bening tipis yang memantulkan cahaya.
 * Lapisan: dasar gelap tembus pandang -> kilau badan kaca -> bloom pantulan di pojok kiri-atas ->
 * kaustik di pojok kanan-bawah -> tepi tebal lembut (efek pembiasan) -> garis tepi tajam yang terang
 * di dua sudut berseberangan. [angle] (derajat) menggeser arah cahaya; kalau diisi State, pantulan bisa bergerak pelan.
 * Mode performa Rendah: kaca solid biasa.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    strength: Float = 1f,
    base: Color = Color(0x66101627),
    angle: State<Float>? = null
): Modifier {
    if (Perf.low) return this.clip(shape).background(Color(0xF0151B2C)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)
    return this.clip(shape).background(base).drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        val w = size.width
        val h = size.height
        val s = strength
        // badan kaca: terang di atas, makin bening ke bawah (kayak kaca buram tipis kena cahaya dari atas)
        drawOutline(
            outline,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.20f * s), Color.White.copy(alpha = 0.05f * s), Color.White.copy(alpha = 0.10f * s))
            )
        )
        // pita pantulan tipis di tepi atas
        drawOutline(
            outline,
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.30f * s), 0.22f to Color.Transparent,
                endY = minOf(h, 160.dp.toPx())
            )
        )
        // bloom cahaya kiri-atas
        drawOutline(
            outline,
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.26f * s), Color.Transparent),
                center = Offset(w * 0.10f, 0f), radius = maxOf(w, h) * 0.75f
            )
        )
        // kaustik kanan-bawah
        drawOutline(
            outline,
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.14f * s), Color.Transparent),
                center = Offset(w * 0.96f, h), radius = maxOf(w, h) * 0.5f
            )
        )
        // arah cahaya di tepi (bisa bergerak)
        val a = Math.toRadians((angle?.value ?: 45f).toDouble())
        val r = hypot(w, h) / 2f
        val dx = (cos(a) * r).toFloat()
        val dy = (sin(a) * r).toFloat()
        val start = Offset(w / 2f - dx, h / 2f - dy)
        val end = Offset(w / 2f + dx, h / 2f + dy)
        // cahaya lembut di dalam tepi (kaca tebal)
        drawOutline(outline, Color.White.copy(alpha = 0.07f * s), style = Stroke(width = 16.dp.toPx()))
        drawOutline(
            outline,
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.26f * s), 0.4f to Color.White.copy(alpha = 0.04f * s),
                0.6f to Color.White.copy(alpha = 0.04f * s), 1f to Color.White.copy(alpha = 0.18f * s),
                start = start, end = end
            ),
            style = Stroke(width = 6.dp.toPx())
        )
        // garis tepi tajam
        drawOutline(
            outline,
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.95f * s), 0.3f to Color.White.copy(alpha = 0.22f * s),
                0.62f to Color.White.copy(alpha = 0.10f * s), 1f to Color.White.copy(alpha = 0.65f * s),
                start = start, end = end
            ),
            style = Stroke(width = 1.3.dp.toPx())
        )
    }
}

/** Latar jendela dialog: gelapin dikit + blur isi aplikasi di belakangnya (Android 12+, kalau perangkat mendukung). */
@Composable
fun DialogWindowFx(dim: Float = 0.30f, blurPx: Int = 32) {
    val v = LocalView.current
    SideEffect {
        val w = (v.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        w.setDimAmount(dim)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !Perf.low) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = w.attributes
            lp.blurBehindRadius = blurPx
            w.attributes = lp
        }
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
        val ang: State<Float>? = if (Perf.low) null else
            rememberInfiniteTransition(label = "glassSheen").animateFloat(
                25f, 70f, infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sheenAngle"
            )
        val enter = remember { Animatable(if (Perf.low) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
        Column(
            Modifier.padding(horizontal = 28.dp).widthIn(max = maxWidth).fillMaxWidth()
                .graphicsLayer { alpha = enter.value; val sc = 0.94f + 0.06f * enter.value; scaleX = sc; scaleY = sc }
                .liquidGlass(RoundedCornerShape(30.dp), angle = ang)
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
