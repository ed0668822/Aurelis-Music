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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.ui.theme.AurelisPalette
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlin.math.PI
import kotlin.math.sin

internal val LocalSettingsSheetStyle = staticCompositionLocalOf { false }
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

internal val LocalStudioSettings = staticCompositionLocalOf { false }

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
    intelligenceV3: Boolean = studioNavigation,
    contentModifier: Modifier = Modifier,
    destinationKey: String? = null,
    content: @Composable () -> Unit,
) {
    val cornerPx = with(LocalDensity.current) { 38.dp.toPx() }
    val panelShape = remember(cornerPx) { sheetShape(cornerPx) }
    val base = MaterialTheme.colorScheme
    val amoledPref by AppSettings.amoledPalette.collectAsStateWithLifecycle()
    val amoled = LocalAmoledTheme.current || amoledPref || (base.background == Color.Black && base.surface == Color.Black)
    val dark = amoled || base.background.luminance() < 0.5f
    val sheet = if (dark) Color.Black else Color(0xFFF2F2F7)
    val card = if (amoled) Color(0xFF141416) else if (dark) Color(0xFF1C1C1E) else Color.White
    val text = if (dark) Color.White else Color.Black
    val secondary = if (dark) Color(0xFF98989F) else Color(0xFF6C6C70)
    val blue = if (dark) AurelisPalette.Accent else AurelisPalette.AccentLight
    val outline = if (amoled) Color(0xFF262629) else if (dark) Color(0xFF38383A) else Color(0xFFC6C6C8)
    val v3 = intelligenceV3
    // Unify Intelligence V3 strictly with the native Settings palette across Dark, AMOLED, and Light.
    val hubSheet = sheet
    val hubCardLow = if (v3) {
        if (amoled) Color(0xFF070709) else if (dark) Color(0xFF242426) else Color(0xFFF7F7FA)
    } else if (studioLayout) card else base.surfaceContainerLow
    val hubCard = card
    val hubCardHigh = if (v3) {
        if (amoled) Color(0xFF131318) else if (dark) Color(0xFF343436) else Color(0xFFECECF1)
    } else if (studioLayout) base.surfaceContainerHighest else base.surfaceContainerHigh
    val hubTile = if (v3) {
        if (amoled) Color(0xFF1A1A20) else if (dark) Color(0xFF3A3A3C) else Color(0xFFE5E5EA)
    } else base.surfaceContainerHighest
    val hubText = text
    val hubMuted = secondary
    val hubBlue = blue
    val hubOnPrimary = Color.White
    val hubPrimaryContainer = if (v3) {
        blue.copy(alpha = if (dark) 0.18f else 0.12f)
    } else if (studioLayout) blue.copy(alpha = .16f) else base.primaryContainer
    val hubOnPrimaryContainer = if (v3) blue else base.onPrimaryContainer
    val hubSecondary = if (v3) {
        if (dark) AurelisPalette.AccentSoft else AurelisPalette.AccentSoftLight
    } else base.secondary
    val hubOnSecondary = if (v3) {
        if (dark) Color(0xFF2B080E) else Color.White
    } else base.onSecondary
    val hubSecondaryContainer = if (v3) {
        hubSecondary.copy(alpha = if (dark) 0.16f else 0.12f)
    } else base.secondaryContainer
    val hubOnSecondaryContainer = if (v3) hubSecondary else base.onSecondaryContainer
    val hubOutline = outline
    val hubOutlineVariant = outline
    val hubError = if (v3) {
        if (dark) Color(0xFFFF453A) else Color(0xFFD70015)
    } else base.error
    val hubOnError = Color.White
    val hubErrorContainer = if (v3) {
        hubError.copy(alpha = if (dark) 0.18f else 0.12f)
    } else base.errorContainer
    val hubOnErrorContainer = if (v3) hubError else base.onErrorContainer
    val typography = if (v3) {
        MaterialTheme.typography.copy(
            displaySmall = SettingsBody.copy(
                fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.25).sp,
                fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
            ),
            headlineLarge = SettingsBody.copy(
                fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.2).sp, fontWeight = FontWeight.SemiBold,
            ),
            headlineMedium = SettingsBody.copy(
                fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
            ),
            titleLarge = SettingsBody.copy(
                fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
            ),
            titleMedium = SettingsBody.copy(
                fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
            ),
            titleSmall = SettingsBody.copy(
                fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
            ),
            bodyLarge = SettingsBody.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
            bodyMedium = SettingsBody.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            bodySmall = SettingsBody.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
            labelLarge = SettingsBody.copy(
                fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp, fontWeight = FontWeight.SemiBold,
            ),
            labelMedium = SettingsBody.copy(
                fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp, fontWeight = FontWeight.Medium,
            ),
            labelSmall = SettingsBody.copy(
                fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp, fontWeight = FontWeight.Medium,
            ),
        )
    } else {
        MaterialTheme.typography.copy(
            bodyLarge = SettingsBody,
            bodyMedium = SettingsBody.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.23).sp),
            bodySmall = SettingsCaption,
            labelSmall = SettingsCaption.copy(fontSize = 11.sp),
            titleLarge = SettingsProfileTitle,
            titleMedium = SettingsBody.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
        )
    }
    MaterialTheme(
        colorScheme = base.copy(
            background = hubSheet,
            onBackground = hubText,
            surface = hubSheet,
            onSurface = hubText,
            surfaceVariant = hubCard,
            surfaceContainerLowest = if (v3) (if (amoled) Color.Black else if (dark) Color(0xFF161618) else Color.White) else base.surfaceContainerLowest,
            surfaceContainerLow = hubCardLow,
            surfaceContainer = hubCard,
            surfaceContainerHigh = hubCardHigh,
            surfaceContainerHighest = hubTile,
            onSurfaceVariant = hubMuted,
            primary = hubBlue,
            onPrimary = hubOnPrimary,
            primaryContainer = hubPrimaryContainer,
            onPrimaryContainer = hubOnPrimaryContainer,
            secondary = hubSecondary,
            onSecondary = hubOnSecondary,
            secondaryContainer = hubSecondaryContainer,
            onSecondaryContainer = hubOnSecondaryContainer,
            error = hubError,
            onError = hubOnError,
            errorContainer = hubErrorContainer,
            onErrorContainer = hubOnErrorContainer,
            tertiary = base.tertiary,
            outline = hubOutline,
            outlineVariant = hubOutlineVariant,
        ),
        typography = typography,
    ) {
        CompositionLocalProvider(
            LocalSettingsSheetStyle provides true,
            LocalContentColor provides hubText,
        ) {
            Column(
                modifier.fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 10.dp)
                    .clip(panelShape)
                    .background(hubSheet)
                    .navigationBarsPadding()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (v3) IntelligenceV3Header(title, onNavigateBack)
                else {
                    val collapseAt = with(LocalDensity.current) { 48.dp.toPx() }
                    val collapsed by remember(scrollState, collapseAt) {
                        derivedStateOf { scrollState.value > collapseAt }
                    }
                    SettingsPanelHeader(title, root, onNavigateBack, wrapTitle = studioLayout, collapsed = collapsed)
                }
                if (studioLayout) {
                    val backdrop = rememberLayerBackdrop()
                    val glass = LocalLiquidGlassEnabled.current && isGlassSupported()
                    // Measure the footer as a sibling of the scrolling content.
                    // Its glass still samples the content backdrop, without intercepting scroll gestures.
                    Column(Modifier.weight(1f).widthIn(max = 872.dp).fillMaxWidth()) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth()
                                .then(if (glass) Modifier.layerBackdrop(backdrop) else Modifier)
                                .background(hubSheet)
                                .then(contentModifier)
                                .semantics { testTagsAsResourceId = true }
                                .testTag("aurelis_studio_scroll")
                                .verticalScroll(scrollState)
                                .padding(top = if (v3) 12.dp else 0.dp, bottom = if (v3) 24.dp else 16.dp),
                        ) { key(destinationKey) { content() } }
                        CompositionLocalProvider(LocalAppBackdrop provides backdrop) {
                            Box(Modifier.fillMaxWidth()) { footer() }
                        }
                    }
                } else {
                    Column(
                        Modifier.weight(1f).widthIn(max = 872.dp).fillMaxWidth()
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
                        if (root && !studioNavigation) SettingsLargeTitle(title)
                        key(destinationKey) { content() }
                    }
                    Box(Modifier.widthIn(max = 872.dp).fillMaxWidth()) {
                        footer()
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanelHeader(
    title: String,
    root: Boolean,
    onNavigateBack: () -> Unit,
    wrapTitle: Boolean,
    collapsed: Boolean,
) {
    // At the root the large title below the bar leads; the small one only takes over once it scrolls away.
    val titleAlpha by animateFloatAsState(if (!root || collapsed) 1f else 0f, tween(180), label = "settings title")
    Row(
        Modifier.widthIn(max = 872.dp).fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = if (wrapTitle) 6.dp else 8.dp)
            .heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!root) SettingsHeaderButton(root = false, onClick = onNavigateBack)
        else Spacer(Modifier.size(44.dp))
        Text(
            title,
            Modifier.weight(1f).alpha(titleAlpha)
                .then(if (root) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() }),
            color = MaterialTheme.colorScheme.onSurface,
            style = SettingsBody.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center,
            maxLines = if (wrapTitle) Int.MAX_VALUE else 1,
            overflow = if (wrapTitle) TextOverflow.Clip else TextOverflow.Ellipsis,
        )
        if (root) SettingsHeaderButton(root = true, onClick = onNavigateBack)
        else Spacer(Modifier.size(44.dp))
    }
}

@Composable
private fun SettingsLargeTitle(title: String) {
    Text(
        title,
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp).semantics { heading() },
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
                    subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant,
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
    // Keep this local: sampling the parent backdrop from within it makes a rendering cycle.
    val amoled = LocalAmoledTheme.current || MaterialTheme.colorScheme.surface == Color.Black
    val dark = amoled || MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val fill = when {
        amoled && button -> listOf(Color(0xFF18181C), Color(0xFF0E0E12), Color(0xFF121216))
        amoled -> listOf(Color(0xFF101014), Color(0xFF0A0A0D), Color(0xFF0E0E12))
        dark && button -> listOf(Color(0xFF303032), Color(0xFF232325), Color(0xFF28282A))
        dark -> listOf(Color(0xFF202022), Color(0xFF1D1D1F), Color(0xFF202022))
        else -> listOf(Color.White, Color(0xFFEEEEF3), Color(0xFFF9F9FB))
    }
    val rim = when {
        amoled && button -> listOf(Color(0xFF44444A), Color(0xFF101014), Color(0xFF2C2C32))
        amoled -> listOf(Color(0xFF2C2C32), Color(0xFF0E0E12), Color(0xFF202026))
        dark && button -> listOf(Color(0xFF656567), Color(0xFF131315), Color(0xFF505052))
        dark -> listOf(Color(0xFF454547), Color(0xFF151517), Color(0xFF333335))
        else -> listOf(Color.White, Color(0xFFCDCDD2), Color.White)
    }
    return clip(shape).background(Brush.verticalGradient(fill))
        .border(0.5.dp, Brush.verticalGradient(rim), shape)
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

@Composable
private fun IntelligenceV3Header(title: String, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val intelligenceEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val isProcessing by AndroidFusionCore.isProcessing.collectAsStateWithLifecycle()
    val isLearning by IntelligenceMemory.isLearning.collectAsStateWithLifecycle()
    val isActiveWork = intelligenceEnabled && (isProcessing || isLearning)
    val animateGlyph = intelligenceEnabled && !reduceAnimation

    val coreScale = if (animateGlyph) {
        rememberInfiniteTransition(label = "header processor core").animateFloat(
            initialValue = if (isActiveWork) 0.90f else 0.96f,
            targetValue = if (isActiveWork) 1.14f else 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isActiveWork) 950 else 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "header core scale",
        ).value
    } else 1f

    val pinPhase = if (animateGlyph) {
        rememberInfiniteTransition(label = "header processor pins").animateFloat(
            initialValue = 0.01f,
            targetValue = 1.01f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isActiveWork) 1400 else 3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "header pin phase",
        ).value
    } else 0f

    val glyphBg = if (intelligenceEnabled) colors.primaryContainer else colors.surfaceContainer
    val glyphTint = if (intelligenceEnabled) colors.primary else colors.onSurfaceVariant
    val glyphBorder = if (intelligenceEnabled) {
        colors.primary.copy(alpha = if (isActiveWork) 0.55f else 0.32f)
    } else {
        colors.outlineVariant
    }

    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        Row(
            Modifier.widthIn(max = 872.dp).fillMaxWidth()
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val backDescription = stringResource(R.string.back)
            Box(
                Modifier.size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backDescription },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(36.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceContainer)
                        .border(1.dp, colors.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SettingsGlyph(
                        R.drawable.settings_back,
                        colors.onSurface,
                        Modifier.size(18.dp),
                        null,
                    )
                }
            }
            Box(
                Modifier.size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(glyphBg)
                    .border(1.dp, glyphBorder, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                IntelligenceProcessorGlyph(
                    tint = glyphTint,
                    modifier = Modifier.size(20.dp),
                    coreScale = coreScale,
                    pinPhase = pinPhase,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.intelligence_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.clip(CircleShape)
                    .background(colors.primaryContainer)
                    .border(1.dp, colors.primary.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    stringResource(R.string.intelligence_beta),
                    color = colors.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
    }
}

/**
 * Applies Mornye's iOS-inspired grouped surface palette (AMOLED `#000000` /
 * Dark `#141416` with `#1C1C1E` cards and Aurelis Crimson accent) to secondary
 * settings-adjacent screens such as [SourcesScreen] so they match Settings
 * seamlessly without duplicating palette tokens.
 */
@Composable
internal fun MornyeSurfaceTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val amoledPref by AppSettings.amoledPalette.collectAsStateWithLifecycle()
    val amoled = LocalAmoledTheme.current || amoledPref || (base.background == Color.Black && base.surface == Color.Black)
    val dark = amoled || base.background.luminance() < 0.5f
    val bg = if (dark) Color.Black else Color(0xFFF2F2F7)
    val card = if (amoled) Color(0xFF141416) else if (dark) Color(0xFF1C1C1E) else Color.White
    val text = if (dark) Color.White else Color.Black
    val secondary = if (dark) Color(0xFF98989F) else Color(0xFF6C6C70)
    val accent = if (dark) AurelisPalette.Accent else AurelisPalette.AccentLight
    val outline = if (amoled) Color(0xFF262629) else if (dark) Color(0xFF38383A) else Color(0xFFC6C6C8)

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
            surfaceContainerHigh = if (amoled) Color(0xFF1C1C20) else if (dark) Color(0xFF28282C) else Color(0xFFEBEBF0),
            onSurfaceVariant = secondary,
            primary = accent,
            outline = outline,
            outlineVariant = outline,
        ),
    ) {
        CompositionLocalProvider(LocalSettingsSheetStyle provides true) {
            content()
        }
    }
}
