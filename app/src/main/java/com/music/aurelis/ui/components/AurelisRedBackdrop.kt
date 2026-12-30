// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.flow.collectLatest
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Scroll/tab state for [AurelisRedBackdrop]. Fields are snapshot state that is read
 * only in the draw phase, so scrolling never recomposes anything.
 */
@Stable
class MotionBackdropState {
    /** Accumulated scroll, wrapped to ±[WRAP_PX] so endless feeds never lose float precision. */
    var scrollOffsetPx by mutableFloatStateOf(0f)
    var scrollVelocity by mutableFloatStateOf(0f)
    var activeTab by mutableIntStateOf(0)

    /** 0..1; Search dims the backdrop ~30% at 1. */
    var dimFactor by mutableFloatStateOf(0f)

    val connection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (consumed.y != 0f) {
                val next = scrollOffsetPx - consumed.y
                scrollOffsetPx = next - WRAP_PX * 2f * (next / (WRAP_PX * 2f)).roundToInt()
                scrollVelocity = -consumed.y
            } else if (available.y > 0f) {
                // Nothing left to scroll backward: ease softly back to the rest position.
                scrollOffsetPx *= 0.86f
                if (abs(scrollOffsetPx) < 0.5f) scrollOffsetPx = 0f
                scrollVelocity = 0f
            }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            scrollVelocity = 0f
            return Velocity.Zero
        }
    }

    companion object {
        const val WRAP_PX = 6000f
        const val TAB_HOME = 0
        const val TAB_EXPLORE = 1
        const val TAB_LIBRARY = 3
        const val TAB_SEARCH = 4
    }
}

private class BackdropPalette(
    val base: Color,
    val orb1: Color,
    val orb1Alpha: Float,
    val orb2: Color,
    val orb2Alpha: Float,
    val accent: Color,
    val accentAlpha: Float,
)

private val DarkPalette = BackdropPalette(
    Color(0xFF0B0B0D), Color(0xFFDA304B), 0.09f, Color(0xFF80233E), 0.07f, Color(0xFFDC415D), 0.03f,
)
private val AmoledPalette = BackdropPalette(
    Color.Black, Color(0xFFE61C36), 0.05f, Color(0xFF690516), 0.06f, Color(0xFFFA243C), 0.02f,
)
private val LightPalette = BackdropPalette(
    Color.White, Color(0xFFFA243C), 0.05f, Color(0xFFFFB3BF), 0.10f, Color(0xFFFFD6DC), 0.06f,
)

/** Per-tab (orb1, orb2) tint; null keeps the theme palette (Home, classic crimson). */
private fun tabTint(tab: Int): Pair<Color, Color>? = when (tab) {
    MotionBackdropState.TAB_EXPLORE -> Color(0xFF8F51D8) to Color(0xFFDF4164)
    MotionBackdropState.TAB_LIBRARY -> Color(0xFF48324D) to Color(0xFF6D3344)
    MotionBackdropState.TAB_SEARCH -> Color(0xFF303344) to Color(0xFF4D3342)
    else -> null
}

@Composable
fun rememberMotionBackdropState(): MotionBackdropState = remember { MotionBackdropState() }

/**
 * Single full-screen red backdrop placed behind the content of Home, Explore, Library
 * and Search. API 33+ uses an AGSL shader; API 26–32 a Canvas gradient fallback.
 */
@Composable
fun AurelisRedBackdrop(
    state: MotionBackdropState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    motionVisible: () -> Boolean = { true },
) {
    if (!enabled) return
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val amoled = LocalAmoledTheme.current
    val palette = when {
        !dark -> LightPalette
        amoled -> AmoledPalette
        else -> DarkPalette
    }
    val tint = tabTint(state.activeTab)
    val reduced = rememberCatalogReducedMotion()
    val spec = compactTweenOrSnap<Color>(420, reduced)
    val orb1 by animateColorAsState(
        tint?.first?.let { if (dark) it else lerp(palette.orb1, it, 0.5f) } ?: palette.orb1, spec, label = "orb1",
    )
    val orb2 by animateColorAsState(
        tint?.second?.let { if (dark) it else lerp(palette.orb2, it, 0.35f) } ?: palette.orb2, spec, label = "orb2",
    )
    val accent by animateColorAsState(palette.accent, spec, label = "accent")
    val base by animateColorAsState(palette.base, compactTweenOrSnap(260, reduced), label = "base")
    val searchTab = state.activeTab == MotionBackdropState.TAB_SEARCH
    val dim = remember { Animatable(0f) }
    LaunchedEffect(state, reduced) {
        snapshotFlow { state.dimFactor }.collectLatest {
            if (reduced) dim.snapTo(it) else dim.animateTo(it, compactTweenOrSnap(320, reduced))
        }
    }

    val running = !reduced && rememberBackdropDrifting()
    val time = remember { mutableFloatStateOf(0f) }
    val visible by rememberUpdatedState(motionVisible)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        // Keep the same origin across occlusions. A real pause (lifecycle,
        // power, thermal or reduced motion) ends the run and freezes the phase.
        val phase = time.floatValue
        val start = System.nanoTime()
        snapshotFlow { visible() }.collectLatest { onScreen ->
            if (!onScreen) return@collectLatest
            while (true) {
                androidx.compose.runtime.withFrameNanos { now ->
                    time.floatValue = phase + (now - start).coerceAtLeast(0L) / 1_000_000_000f
                }
            }
        }
    }

    val layout = BackdropLayoutArgs(palette, orb1, orb2, accent, base, searchTab, reduced)
    Box(modifier.fillMaxSize()) {
        if (Build.VERSION.SDK_INT >= 33) {
            AgslBackdrop(state, layout, dim, time)
        } else {
            CanvasBackdrop(state, layout, dim, time)
        }
    }
}

private class BackdropLayoutArgs(
    val palette: BackdropPalette,
    val orb1: Color,
    val orb2: Color,
    val accent: Color,
    val base: Color,
    val searchTab: Boolean,
    val reduced: Boolean,
) {
    fun scroll(state: MotionBackdropState): Float =
        if (reduced) 0f else state.scrollOffsetPx / MotionBackdropState.WRAP_PX * PI.toFloat()
}

private fun BackdropLayoutArgs.intensity(dim: Float, state: MotionBackdropState): Float {
    val dimmed = if (searchTab) 1f - 0.30f * dim else 1f
    if (reduced) return dimmed
    return dimmed * (1f + (abs(state.scrollVelocity) / 80f).coerceAtMost(0.12f))
}

private const val AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform float uScroll;
uniform float4 uBase;
uniform float4 uO1;
uniform float4 uO2;
uniform float4 uAc;

float orb(float2 uv, float2 c, float r) {
    float2 d = (uv - c) * float2(1.0, uSize.y / uSize.x);
    float f = max(1.0 - length(d) / r, 0.0);
    return f * f * (3.0 - 2.0 * f);
}

half4 main(float2 p) {
    float2 uv = p / uSize;
    float3 col = mix(uBase.rgb, uBase.rgb * 0.975, uv.y);
    float s = sin(uScroll);
    float c = cos(uScroll);
    float b1 = 1.0 + 0.045 * sin(uTime * 0.31);
    float b2 = 1.0 + 0.045 * sin(uTime * 0.23 + 2.0);
    float b3 = 1.0 + 0.045 * sin(uTime * 0.27 + 4.0);
    float2 c1 = float2(0.18 + 0.05 * sin(uTime * 0.11) + 0.08 * c, 0.06 + 0.12 * s);
    float2 c2 = float2(0.88 - 0.05 * cos(uTime * 0.13) - 0.06 * s, 0.30 - 0.10 * c);
    float2 c3 = float2(0.50 + 0.07 * sin(uTime * 0.09 + 1.0) + 0.05 * s, 0.72 + 0.10 * c);
    col = mix(col, uO1.rgb, uO1.a * orb(uv, c1, 0.95 * b1));
    col = mix(col, uO2.rgb, uO2.a * orb(uv, c2, 0.85 * b2));
    col = mix(col, uAc.rgb, uAc.a * orb(uv, c3, 0.70 * b3));
    float n = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
    col += (n - 0.5) * 0.04;
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
"""

@RequiresApi(33)
@Composable
private fun AgslBackdrop(
    state: MotionBackdropState,
    a: BackdropLayoutArgs,
    dim: Animatable<Float, *>,
    time: androidx.compose.runtime.MutableFloatState,
) {
    val shader = remember { RuntimeShader(AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val k = a.intensity(dim.value, state)
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uTime", time.floatValue)
            shader.setFloatUniform(
                "uScroll",
                a.scroll(state),
            )
            shader.setFloatUniform("uBase", a.base.red, a.base.green, a.base.blue, 1f)
            shader.setFloatUniform("uO1", a.orb1.red, a.orb1.green, a.orb1.blue, a.palette.orb1Alpha * k)
            shader.setFloatUniform("uO2", a.orb2.red, a.orb2.green, a.orb2.blue, a.palette.orb2Alpha * k)
            shader.setFloatUniform("uAc", a.accent.red, a.accent.green, a.accent.blue, a.palette.accentAlpha * k)
            drawRect(brush)
        },
    )
}

@Composable
private fun CanvasBackdrop(
    state: MotionBackdropState,
    a: BackdropLayoutArgs,
    dim: Animatable<Float, *>,
    time: androidx.compose.runtime.MutableFloatState,
) {
    val noise = remember {
        val size = 64
        val rnd = java.util.Random(7)
        val pixels = IntArray(size * size) {
            val alpha = (4 + rnd.nextInt(6)) // ~1.5–2.5% alpha
            if (rnd.nextBoolean()) (alpha shl 24) or 0xFFFFFF else alpha shl 24
        }
        val bmp = android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
        ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val w = size.width
            val h = size.height
            val k = a.intensity(dim.value, state)
            val t = time.floatValue
            val sc = a.scroll(state)
            val s = sin(sc)
            val c = cos(sc)
            drawRect(Brush.verticalGradient(listOf(a.base, lerp(a.base, Color.Black, 0.025f))))
            fun orb(color: Color, alpha: Float, cx: Float, cy: Float, r: Float) {
                drawRect(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = (alpha * k).coerceIn(0f, 1f)), Color.Transparent),
                        center = Offset(w * cx, h * cy),
                        radius = w * r,
                    ),
                )
            }
            val br = 1f + 0.045f * sin(t * 0.31f)
            orb(a.orb1, a.palette.orb1Alpha, 0.18f + 0.05f * sin(t * 0.11f) + 0.08f * c, 0.06f + 0.12f * s, 0.95f * br)
            orb(a.orb2, a.palette.orb2Alpha, 0.88f - 0.05f * cos(t * 0.13f) - 0.06f * s, 0.30f - 0.10f * c, 0.85f * br)
            orb(a.accent, a.palette.accentAlpha, 0.50f + 0.07f * sin(t * 0.09f + 1f) + 0.05f * s, 0.72f + 0.10f * c, 0.70f * br)
            drawRect(noise)
        },
    )
}

/**
 * True only while resumed and when motion is allowed: animations on, no battery saver,
 * thermal status below moderate. Otherwise the backdrop keeps its last frame.
 */
@Composable
private fun rememberBackdropDrifting(): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateAsState()
    val power = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    val saver = remember { mutableStateOf(power.isPowerSaveMode) }
    val hot = remember { mutableStateOf(false) }
    DisposableEffect(power, context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                saver.value = power.isPowerSaveMode
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        saver.value = power.isPowerSaveMode
        var thermal: Any? = null
        if (Build.VERSION.SDK_INT >= 29) {
            val l = PowerManager.OnThermalStatusChangedListener {
                hot.value = it >= PowerManager.THERMAL_STATUS_MODERATE
            }
            power.addThermalStatusListener(l)
            hot.value = power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
            thermal = l
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            if (Build.VERSION.SDK_INT >= 29) {
                (thermal as? PowerManager.OnThermalStatusChangedListener)?.let { power.removeThermalStatusListener(it) }
            }
        }
    }
    return lifecycle.isAtLeast(Lifecycle.State.RESUMED) && !saver.value && !hot.value
}
