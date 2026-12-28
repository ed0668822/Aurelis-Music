// SPDX-FileCopyrightText: © 2026 Aurelis
// Layout, palette and grouped rows based on Mornye (zarzet), LGPL-3.0-only.
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import com.music.aurelis.ui.components.LocalAppBackdrop
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.backdrop.backdrops.rememberLayerBackdrop
import com.music.aurelis.ui.components.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.theme.AurelisPalette
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlin.math.PI
import kotlin.math.sin

internal val LocalSettingsSheetStyle = staticCompositionLocalOf { false }
internal val LocalSettingsAmoled = staticCompositionLocalOf { false }
private val LocalSettingsEmbedded = staticCompositionLocalOf { false }
internal val SettingsCardShape = RoundedCornerShape(28.dp)

private fun sheetShape(cornerPx: Float) = GenericShape { size, _ ->
    val radius = minOf(size.width / 2, size.height, cornerPx)
    moveTo(0f, radius)
    cubicTo(0f, radius * 0.38f, radius * 0.38f, 0f, radius, 0f)
    lineTo(size.width - radius, 0f)
    cubicTo(size.width - radius * 0.38f, 0f, size.width, radius * 0.38f, size.width, radius)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    close()
}
private val SettingsBody: TextStyle
    @Composable get() = TextStyle(
    fontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
    fontSize = 17.sp,
    lineHeight = 23.sp,
    letterSpacing = (-0.41).sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val SettingsCaption: TextStyle @Composable get() = SettingsBody.copy(fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = (-0.08).sp)
private val SettingsProfileTitle: TextStyle @Composable get() = SettingsBody.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsPageLayout(
    title: String,
    root: Boolean,
    scrollState: ScrollState,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
    studioLayout: Boolean = false,
    studioNavigation: Boolean = studioLayout,
    drawLargeTitle: Boolean = true,
    contentModifier: Modifier = Modifier,
    destinationKey: String? = null,
    content: @Composable () -> Unit,
) {
    val cornerPx = with(LocalDensity.current) { 38.dp.toPx() }
    val panelShape = remember(cornerPx) { sheetShape(cornerPx) }
    MornyeSurfaceTheme {
        val surface = MaterialTheme.colorScheme.surface
        Column(
            modifier.fillMaxSize()
                .statusBarsPadding()
                .padding(top = 10.dp)
                .clip(panelShape)
                .background(surface)
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val collapseAt = with(LocalDensity.current) { 48.dp.toPx() }
            val collapsed by remember(scrollState, collapseAt) {
                derivedStateOf { scrollState.value > collapseAt }
            }
            SettingsPanelHeader(title, root, onNavigateBack, collapsed = collapsed)
            if (studioLayout) {
                val backdrop = rememberLayerBackdrop()
                val glass = LocalLiquidGlassEnabled.current && isGlassSupported()
                Column(Modifier.weight(1f).widthIn(max = SettingsReadingWidth).fillMaxWidth()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            .then(if (glass) Modifier.layerBackdrop(backdrop) else Modifier)
                            .background(surface)
                            .then(contentModifier)
                            .semantics { testTagsAsResourceId = true }
                            .testTag("aurelis_studio_scroll")
                            .verticalScroll(scrollState)
                            .padding(bottom = 24.dp),
                    ) {
                        if (drawLargeTitle) SettingsLargeTitle(title)
                        key(destinationKey) { content() }
                    }
                    CompositionLocalProvider(LocalAppBackdrop provides backdrop) {
                        Box(Modifier.fillMaxWidth()) { footer() }
                    }
                }
            } else {
                Column(
                    Modifier.weight(1f).widthIn(max = SettingsReadingWidth).fillMaxWidth()
                        .then(
                            when {
                                studioNavigation -> Modifier
                                    .semantics { testTagsAsResourceId = true }
                                    .testTag("aurelis_studio_scroll")
                                root -> Modifier
                                    .semantics { testTagsAsResourceId = true }
                                    .testTag("aurelis_settings_root_scroll")
                                else -> Modifier
                            }
                        )
                        .verticalScroll(scrollState)
                        .padding(bottom = 24.dp),
                ) {
                    if (drawLargeTitle) SettingsLargeTitle(title)
                    key(destinationKey) { content() }
                }
                Box(Modifier.widthIn(max = SettingsReadingWidth).fillMaxWidth()) {
                    footer()
                }
            }
        }
    }
}

/**
 * Settings destinations that already own a content column share exactly one
 * scroll container with the page sheet. Direct entry points outside Settings
 * retain their original standalone scroll, back handling and app chrome.
 */
@Composable
internal fun SettingsAdjacentPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    SettingsPageLayout(
        title = title,
        root = false,
        scrollState = rememberScrollState(),
        onNavigateBack = onBack,
        drawLargeTitle = false,
    ) {
        CompositionLocalProvider(LocalSettingsEmbedded provides true, content = content)
    }
}

@Composable
internal fun Modifier.settingsStandaloneScroll(
    contentPadding: PaddingValues,
    surface: Modifier = Modifier,
): Modifier {
    if (LocalSettingsEmbedded.current) return this
    return verticalScroll(rememberScrollState()).then(surface).padding(contentPadding)
}

@Composable
private fun SettingsPanelHeader(
    title: String,
    root: Boolean,
    onNavigateBack: () -> Unit,
    collapsed: Boolean,
) {
    // Every page has the same large-to-small header, not only the root.
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val titleAlpha by animateFloatAsState(
        if (collapsed) 1f else 0f,
        tween(if (reduceAnimation || !android.animation.ValueAnimator.areAnimatorsEnabled()) 0 else 180),
        label = "settings title",
    )
    Row(
        Modifier.widthIn(max = SettingsReadingWidth).fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!root) SettingsHeaderButton(root = false, onClick = onNavigateBack)
        else Spacer(Modifier.size(44.dp))
        Text(
            title,
            Modifier.weight(1f).alpha(titleAlpha)
                .then(if (!collapsed) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() }),
            color = MaterialTheme.colorScheme.onSurface,
            style = SettingsBody.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (root) SettingsHeaderButton(root = true, onClick = onNavigateBack)
        else Spacer(Modifier.size(44.dp))
    }
}

@Composable
internal fun SettingsLargeTitle(title: String) {
    Text(
        title,
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface,
        style = SettingsBody.copy(fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = 0.37.sp, fontWeight = FontWeight.Bold),
    )
}

@Composable
private fun SettingsHeaderButton(root: Boolean, onClick: () -> Unit) {
    val description = stringResource(if (root) R.string.close else R.string.back)
    Box(
        Modifier.size(44.dp).settingsGlass(CircleShape, button = true)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SettingsGlyph(
            if (root) R.drawable.settings_close else R.drawable.settings_back,
            MaterialTheme.colorScheme.onSurface,
            Modifier.size(22.dp),
            null,
        )
    }
}

@Composable
internal fun SettingsSearchBox(query: String, onQueryChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val hint = stringResource(R.string.settings_search_hint)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth()
            .semantics { testTagsAsResourceId = true }
            .testTag("aurelis_settings_search")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        textStyle = SettingsBody.copy(color = scheme.onSurface),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        cursorBrush = SolidColor(scheme.primary),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().settingsGlass(RoundedCornerShape(28.dp))
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsGlyph(R.drawable.settings_search, scheme.onSurfaceVariant, Modifier.size(20.dp))
                Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    if (query.isEmpty()) {
                        Text(hint, color = scheme.onSurfaceVariant, style = SettingsBody, maxLines = 1)
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(role = Role.Button) { onQueryChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        SettingsGlyph(
                            R.drawable.settings_clear, scheme.onSurfaceVariant, Modifier.size(20.dp),
                            stringResource(R.string.clear_search),
                        )
                    }
                }
            }
        },
    )
}

@Composable
internal fun SettingsProfileCard(
    title: String,
    subtitle: String?,
    avatarUrl: String?,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 104.dp).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(palette.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            SettingsGlyph(R.drawable.settings_profile, palette.onSurfaceVariant, Modifier.size(26.dp))
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    avatarUrl, contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, style = SettingsProfileTitle, color = palette.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SettingsGlyph(R.drawable.settings_next, palette.onSurfaceVariant, Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsDestination(
    @DrawableRes icon: Int,
    tint: Color,
    title: String,
    status: String? = null,
    badge: String? = null,
    navigationTag: String? = null,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .then(if (navigationTag != null) Modifier.semantics { testTagsAsResourceId = true }.testTag(navigationTag) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsGlyph(icon, tint, Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(title, style = SettingsBody, color = palette.onSurface)
            if (status != null) {
                Text(status, style = SettingsCaption, color = palette.onSurfaceVariant)
            }
        }
        if (badge != null) {
            Box(Modifier.padding(end = 8.dp)) { Badge(badge) }
        }
        SettingsGlyph(R.drawable.settings_next, palette.onSurfaceVariant, Modifier.size(18.dp))
    }
}

@Composable
internal fun SettingsGlyph(
    @DrawableRes icon: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Icon(painterResource(icon), description, modifier, tint)
}

@Composable
private fun Modifier.settingsGlass(shape: RoundedCornerShape, button: Boolean = false): Modifier {
    // Settings chrome rests on the sheet's opaque surface; sampling that
    // same layer would create a rendering cycle. Keep one subtle, local fill.
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val fill = colors.onSurface.copy(alpha = if (dark) 0.10f else 0.07f)
    val rim = colors.onSurface.copy(alpha = if (dark) 0.14f else 0.17f)
    return clip(shape).background(if (button) fill else colors.surfaceContainer)
        .border(0.5.dp, rim, shape)
}

@Composable
internal fun IntelligenceProcessorGlyph(
    tint: Color,
    modifier: Modifier = Modifier,
    coreScale: Float = 1f,
    pinPhase: Float = 0f,
) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val strokePx = 1.75f * unit
        val pinStrokePx = 1.6f * unit
        val bodyRadius = 3f * unit
        drawRoundRect(
            color = tint,
            topLeft = Offset(6f * unit, 6f * unit),
            size = Size(12f * unit, 12f * unit),
            cornerRadius = CornerRadius(bodyRadius, bodyRadius),
            style = Stroke(width = strokePx),
        )
        val clampedScale = coreScale.coerceIn(0.85f, 1.18f)
        val coreSize = 5f * unit * clampedScale
        val coreOrigin = (24f * unit - coreSize) / 2f
        val coreRadius = 1.25f * unit * clampedScale
        drawRoundRect(
            color = tint,
            topLeft = Offset(coreOrigin, coreOrigin),
            size = Size(coreSize, coreSize),
            cornerRadius = CornerRadius(coreRadius, coreRadius),
        )
        val pins = listOf(
            Offset(9f * unit, 2.5f * unit) to Offset(9f * unit, 5f * unit),
            Offset(15f * unit, 2.5f * unit) to Offset(15f * unit, 5f * unit),
            Offset(21.5f * unit, 9f * unit) to Offset(19f * unit, 9f * unit),
            Offset(21.5f * unit, 15f * unit) to Offset(19f * unit, 15f * unit),
            Offset(15f * unit, 19f * unit) to Offset(15f * unit, 21.5f * unit),
            Offset(9f * unit, 19f * unit) to Offset(9f * unit, 21.5f * unit),
            Offset(2.5f * unit, 15f * unit) to Offset(5f * unit, 15f * unit),
            Offset(2.5f * unit, 9f * unit) to Offset(5f * unit, 9f * unit),
        )
        pins.forEachIndexed { index, (start, end) ->
            val alpha = if (pinPhase > 0f) {
                val wave = 0.5f + 0.5f * sin(((pinPhase + index / 8f) * 2.0 * PI)).toFloat()
                0.45f + 0.55f * wave
            } else {
                1f
            }
            drawLine(tint.copy(alpha = alpha), start, end, strokeWidth = pinStrokePx, cap = StrokeCap.Round)
        }
    }
}

/**
 * One settings-only Mornye/iOS material and type system, shared by the root,
 * categories, ASI panels, standalone settings destinations and their overlays.
 * Dark sheets use the next grouped fill; AMOLED remains truly black. Respect
 * the chosen Aurelis font and Crimson accent; nothing leaks to the player.
 * Reference: MornyeSettingsTheme and MornyeTheme at f302810.
 */
private val SettingsReadingWidth = 872.dp

@Composable
internal fun MornyeSurfaceTheme(enabled: Boolean = true, content: @Composable () -> Unit) {
    // Some old standalone settings routes bring their own theme. Reusing the
    // parent's instance avoids applying the dark/AMOLED detection twice.
    if (!enabled || LocalSettingsSheetStyle.current) {
        content()
        return
    }
    val base = MaterialTheme.colorScheme
    val amoledPref by AppSettings.amoledPalette.collectAsStateWithLifecycle()
    val amoled = LocalAmoledTheme.current || amoledPref ||
        (base.background == Color.Black && base.surface == Color.Black)
    val dark = amoled || base.background.luminance() < 0.5f
    val bg = if (amoled) Color.Black else if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val card = if (amoled) Color(0xFF141416) else if (dark) Color(0xFF2C2C2E) else Color.White
    val high = if (amoled) Color(0xFF1C1C20) else if (dark) Color(0xFF3A3A3C) else Color(0xFFF2F2F7)
    val highest = if (amoled) Color(0xFF262629) else if (dark) Color(0xFF48484A) else Color(0xFFE5E5EA)
    val text = if (dark) Color.White else Color.Black
    val muted = if (dark) Color(0xFF98989F) else Color(0xFF6C6C70)
    val accent = if (dark) AurelisPalette.Accent else AurelisPalette.AccentLight
    val outline = if (amoled) Color(0xFF262629) else if (dark) Color(0xFF48484A) else Color(0xFFC6C6C8)
    val error = if (dark) Color(0xFFFF453A) else Color(0xFFD70015)
    val typography = MaterialTheme.typography.copy(
        displayLarge = SettingsBody.copy(fontSize = 57.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold),
        displayMedium = SettingsBody.copy(fontSize = 45.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold),
        displaySmall = SettingsBody.copy(fontSize = 36.sp, lineHeight = 43.sp, fontWeight = FontWeight.Bold),
        headlineLarge = SettingsBody.copy(fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = 0.37.sp, fontWeight = FontWeight.Bold),
        headlineMedium = SettingsBody.copy(fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = 0.36.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = SettingsBody.copy(fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.35.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = SettingsProfileTitle,
        titleMedium = SettingsBody.copy(fontWeight = FontWeight.Medium),
        titleSmall = SettingsBody.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.23).sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = SettingsBody,
        bodyMedium = SettingsBody.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.23).sp),
        bodySmall = SettingsCaption,
        labelLarge = SettingsBody.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = SettingsCaption.copy(fontWeight = FontWeight.Medium),
        labelSmall = SettingsCaption.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = (-0.24).sp, fontWeight = FontWeight.Medium),
    )
    MaterialTheme(
        colorScheme = base.copy(
            background = bg,
            onBackground = text,
            surface = bg,
            onSurface = text,
            surfaceVariant = card,
            surfaceContainerLowest = bg,
            surfaceContainerLow = card,
            surfaceContainer = card,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            onSurfaceVariant = muted,
            primary = accent,
            onPrimary = if (accent.luminance() < 0.179f) Color.White else Color.Black,
            primaryContainer = card,
            onPrimaryContainer = accent,
            secondary = accent,
            secondaryContainer = card,
            onSecondary = if (accent.luminance() < 0.179f) Color.White else Color.Black,
            onSecondaryContainer = text,
            error = error,
            onError = Color.White,
            errorContainer = card,
            onErrorContainer = error,
            outline = muted,
            outlineVariant = outline,
            surfaceTint = Color.Transparent,
        ),
        typography = typography,
    ) {
        CompositionLocalProvider(
            LocalSettingsSheetStyle provides true,
            LocalSettingsAmoled provides amoled,
            LocalContentColor provides text,
            content = content,
        )
    }
}
