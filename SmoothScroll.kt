package com.lexiaa.music

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.compose.foundation.horizontalScroll as foundationHorizontalScroll
import androidx.compose.foundation.lazy.LazyColumn as FoundationLazyColumn
import androidx.compose.foundation.lazy.LazyRow as FoundationLazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid as FoundationLazyVerticalGrid
import androidx.compose.foundation.verticalScroll as foundationVerticalScroll

/**
 * Smooth scroll ala Lenis (Lenis sendiri library JavaScript buat web, nggak bisa dipasang di app Android).
 * Di sini diganti fling dengan peluruhan eksponensial yang halus & lebih panjang, dipasang ke SEMUA
 * daftar/halaman yang bisa di-scroll lewat wrapper LazyColumn / LazyRow / LazyVerticalGrid /
 * verticalScroll / horizontalScroll di bawah (nama sama dgn aslinya, jadi kode layar lain nggak perlu diubah).
 * Biayanya hampir nol, jadi aman dipakai di semua mode performa (Rendah/Standar/Tinggi).
 */
class SmoothFling(private val decay: DecayAnimationSpec<Float>) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) < 1f) return initialVelocity
        var last = 0f
        var left = initialVelocity
        AnimationState(0f, initialVelocity).animateDecay(decay) {
            val delta = value - last
            val consumed = scrollBy(delta)
            last = value
            left = velocity
            // mentok di ujung daftar: berhenti, sisa kecepatan dikembalikan
            if (abs(delta - consumed) > 0.5f) cancelAnimation()
        }
        return left
    }
}

/** Seberapa panjang gliding-nya per mode performa: Rendah (1.0, mirip bawaan) · Standar · Tinggi (paling lepas). */
@Composable
fun rememberSmoothFling(): FlingBehavior {
    val mode = Perf.mode
    return remember(mode) {
        val friction = when (mode) { 0 -> 1.0f; 2 -> 0.7f; else -> 0.8f }
        SmoothFling(exponentialDecay(frictionMultiplier = friction, absVelocityThreshold = 2f))
    }
}

@Composable
fun LazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = rememberSmoothFling(),
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit
) = FoundationLazyColumn(
    modifier, state, contentPadding, reverseLayout, verticalArrangement, horizontalAlignment,
    flingBehavior, userScrollEnabled, { if (AppTheme.studio) RevealList(this).content() else content() }
)

@Composable
fun LazyRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    horizontalArrangement: Arrangement.Horizontal = if (!reverseLayout) Arrangement.Start else Arrangement.End,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    flingBehavior: FlingBehavior = rememberSmoothFling(),
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit
) = FoundationLazyRow(
    modifier, state, contentPadding, reverseLayout, horizontalArrangement, verticalAlignment,
    flingBehavior, userScrollEnabled, content
)

@Composable
fun LazyVerticalGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    flingBehavior: FlingBehavior = rememberSmoothFling(),
    userScrollEnabled: Boolean = true,
    content: LazyGridScope.() -> Unit
) = FoundationLazyVerticalGrid(
    columns, modifier, state, contentPadding, reverseLayout, verticalArrangement, horizontalArrangement,
    flingBehavior, userScrollEnabled, { if (AppTheme.studio) RevealGrid(this).content() else content() }
)

fun Modifier.verticalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false
): Modifier = composed {
    val fling = flingBehavior ?: rememberSmoothFling()
    this.foundationVerticalScroll(state, enabled, fling, reverseScrolling)
}

fun Modifier.horizontalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false
): Modifier = composed {
    val fling = flingBehavior ?: rememberSmoothFling()
    this.foundationHorizontalScroll(state, enabled, fling, reverseScrolling)
}
