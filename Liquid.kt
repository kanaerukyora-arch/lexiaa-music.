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

/** Warna kaca bergaya referensi: ungu-biru lembut, bening, ada kilau tipis di pinggir atas. */
val GlassViolet = Color(0xFF8B7CFF)

/**
 * Glass ala desain referensi (Lexiaa glass UI): isi bening kebiruan-ungu (konten di belakang tetap kelihatan),
 * gradasi terang di atas -> gelap lembut di bawah, kilau pinggir diagonal. Dipakai bar bawah & mini player.
 * glass nonaktif -> solid; Perf.low -> versi ringan.
 */
fun Modifier.refGlass(shape: Shape, solid: Color = Color(0xEE2A2D3A), tint: Float = 1f): Modifier = when {
    !AppTheme.glass -> clip(shape).background(solid)
    Perf.low -> clip(shape).background(Color(0xF0171A33)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)
    else -> clip(shape)
        .background(Color(0xFF0D0B22).copy(alpha = 0.50f))                               // dasar gelap tipis biar teks kebaca
        .background(Brush.verticalGradient(listOf(
            GlassViolet.copy(alpha = 0.30f * tint), GlassViolet.copy(alpha = 0.10f * tint), Color(0xFF3B2F9E).copy(alpha = 0.16f * tint)
        )))
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.13f), 0.45f to Color.Transparent))   // kilau atas
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.26f))),
            shape
        )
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
