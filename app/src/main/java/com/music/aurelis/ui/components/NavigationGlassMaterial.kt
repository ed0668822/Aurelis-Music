package com.music.aurelis.ui.components

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings

/** Only the tab surfaces and their selection lens opt into this material. */
internal data class NavigationGlassMaterial(
    val clarity: Float,
    val outlines: Boolean,
    val still: Boolean,
) {
    val solid get() = clarity == 0f
    val tintAlpha get() = 0.24f + 0.76f * (1f - clarity) * (1f - clarity)
    val dispersion get() = 0.4f * clarity
}

@Composable
internal fun navigationGlassMaterial(): NavigationGlassMaterial? {
    val full by AppSettings.navigationFullLiquidGlass.collectAsStateWithLifecycle()
    if (!full || Build.VERSION.SDK_INT < 33) return null
    val clarity by AppSettings.navigationGlassClarity.collectAsStateWithLifecycle()
    val outlines by AppSettings.navigationGlassOutlines.collectAsStateWithLifecycle()
    val reduceBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val reduceMotion by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val view = LocalView.current
    val contrastKey = "high_text_contrast_enabled"
    fun highContrast() = Settings.Secure.getInt(resolver, contrastKey, 0) != 0
    var contrast by remember(resolver) { mutableStateOf(highContrast()) }
    var animations by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                contrast = highContrast()
                animations = ValueAnimator.areAnimatorsEnabled()
            }
        }
        resolver.registerContentObserver(Settings.Secure.getUriFor(contrastKey), false, observer)
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val solid = reduceBlur || contrast || !view.isHardwareAccelerated
    return NavigationGlassMaterial(
        clarity = if (solid) 0f else clarity / 100f,
        outlines = outlines,
        still = reduceMotion || !animations,
    )
}
