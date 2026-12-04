// SPDX-FileCopyrightText: 2026 Aurelis
// Layout and palette based on Mornye (zarzet), LGPL-3.0-only.
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.ui.components.TopFadeBlur
import androidx.compose.runtime.derivedStateOf
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import coil3.compose.AsyncImage
import com.music.aurelis.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.components.LocalAppBackdrop
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.backdrop.backdrops.layerBackdrop
import com.music.aurelis.ui.components.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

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
private val Inter = FontFamily(Font(R.font.settings_inter))
private val SettingsBody = TextStyle(
    fontFamily = Inter,
    fontSize = 17.sp,
    lineHeight = 23.sp,
    letterSpacing = (-0.41).sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val SettingsCaption = SettingsBody.copy(fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = (-0.08).sp)
private val SettingsProfileTitle = SettingsBody.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)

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
    floatingFooterHaze: HazeState? = null,
    contentModifier: Modifier = Modifier,
    destinationKey: String? = null,
    content: @Composable () -> Unit,
) = key(destinationKey) {
    val cornerPx = with(LocalDensity.current) { 38.dp.toPx() }
    val panelShape = remember(cornerPx) { sheetShape(cornerPx) }
    val base = MaterialTheme.colorScheme
    val dark = base.background.luminance() < 0.5f
    val amoled = dark && base.surface == Color(0xFF080808)
    val sheet = if (amoled) Color.Black else if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val card = if (amoled) Color(0xFF121212) else if (dark) Color(0xFF2C2C2E) else Color.White
    val text = if (dark) Color.White else Color.Black
    val secondary = if (dark) Color(0xFF98989F) else Color(0xFF6C6C70)
    val blue = if (dark) Color(0xFF0A84FF) else Color(0xFF0071E3)
    val outline = if (dark) Color(0xFF38383A) else Color(0xFFC6C6C8)
    val typography = MaterialTheme.typography.copy(
        bodyLarge = SettingsBody,
        bodyMedium = SettingsBody.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.23).sp),
        bodySmall = SettingsCaption,
        labelSmall = SettingsCaption.copy(fontSize = 11.sp),
        titleLarge = SettingsProfileTitle,
        titleMedium = SettingsBody.copy(fontWeight = FontWeight.Medium),
    )
    MaterialTheme(
        colorScheme = base.copy(
            background = sheet,
            onBackground = text,
            surface = sheet,
            onSurface = text,
            surfaceVariant = card,
            surfaceContainer = card,
            onSurfaceVariant = secondary,
            primary = blue,
            onPrimary = Color.White,
            outline = outline,
            outlineVariant = outline,
        ),
        typography = typography,
    ) {
        CompositionLocalProvider(
            LocalSettingsSheetStyle provides true,
            LocalContentColor provides text,
            LocalStudioSettings provides (floatingFooterHaze != null),
        ) {
            Column(
                modifier.fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 10.dp)
                    .clip(panelShape)
                    .background(sheet)
                    .navigationBarsPadding()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SettingsPanelHeader(title, root, onNavigateBack, wrapTitle = floatingFooterHaze != null)
                if (floatingFooterHaze == null) {
                    Column(
                        Modifier.weight(1f).widthIn(max = 872.dp).fillMaxWidth()
                            .verticalScroll(scrollState).padding(bottom = 24.dp),
                    ) {
                        content()
                    }
                    footer()
                } else {
                    // Sample only the scrolling content, never the parent app
                    // backdrop which also contains this settings sheet and its bar.
                    val reduceBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
                    val progressiveBlur by AppSettings.progressiveBlur.collectAsStateWithLifecycle()
                    val glassPerformance by AppSettings.glassPerformance.collectAsStateWithLifecycle()
                    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
                    val glass = LocalLiquidGlassEnabled.current && isGlassSupported()
                    val backdrop = if (glass && !reduceBlur) rememberLayerBackdrop() else null
                    val progressiveEdge = glass && progressiveBlur && !reduceBlur && !glassPerformance
                    val edgeHaze = remember { HazeState() }
                    val density = LocalDensity.current
                    var footerHeight by remember { mutableIntStateOf(0) }
                    val reserve = if (footerHeight > 0) with(density) { footerHeight.toDp() } else 90.dp
                    Box(Modifier.weight(1f).widthIn(max = 872.dp).fillMaxWidth()) {
                        val source = when {
                            backdrop != null -> Modifier.layerBackdrop(backdrop)
                                .then(if (progressiveEdge && scrolled) Modifier.hazeSource(edgeHaze) else Modifier)
                            !glass && !reduceBlur -> Modifier.hazeSource(floatingFooterHaze)
                            else -> Modifier
                        }
                        Box(Modifier.fillMaxSize().then(source).background(sheet).clipToBounds()) {
                            // Animate the viewport, not the potentially very tall scroll document.
                            // Expose exactly one stable accessibility scroll target per destination.
                            Column(
                                Modifier.fillMaxSize().then(contentModifier)
                                    .semantics { testTagsAsResourceId = true }
                                    .testTag("aurelis_studio_scroll")
                                    .verticalScroll(scrollState)
                                    .padding(bottom = reserve + 16.dp),
                            ) {
                                content()
                            }
                        }
                        if (progressiveEdge && scrolled) {
                            TopFadeBlur(edgeHaze, sheet, Modifier.align(Alignment.TopCenter), compactEdge = true)
                        }
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .onSizeChanged { footerHeight = it.height }) {
                            if (backdrop != null) {
                                CompositionLocalProvider(LocalAppBackdrop provides backdrop) { footer() }
                            } else {
                                footer()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanelHeader(title: String, root: Boolean, onNavigateBack: () -> Unit, wrapTitle: Boolean) {
    val titleStyle = SettingsBody.copy(
        fontSize = if (root) 22.sp else 17.sp,
        lineHeight = if (root) 30.sp else 23.sp,
        letterSpacing = (-0.3).sp,
        fontWeight = FontWeight.SemiBold,
    )
    Row(
        Modifier.widthIn(max = 872.dp).fillMaxWidth()
            .padding(start = if (root) 20.dp else 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
            .heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!root) SettingsHeaderButton(root = false, onClick = onNavigateBack)
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            style = titleStyle,
            maxLines = if (wrapTitle) Int.MAX_VALUE else 1,
            overflow = if (wrapTitle) TextOverflow.Clip else TextOverflow.Ellipsis,
        )
        if (root) SettingsHeaderButton(root = true, onClick = onNavigateBack)
    }
}

@Composable
private fun SettingsHeaderButton(root: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).settingsGlass(CircleShape, button = true)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SettingsGlyph(
            if (root) R.drawable.settings_close else R.drawable.settings_back,
            MaterialTheme.colorScheme.onSurface,
            Modifier.size(22.dp),
            stringResource(if (root) R.string.close else R.string.back),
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        textStyle = SettingsBody.copy(color = scheme.onSurface),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        cursorBrush = SolidColor(scheme.primary),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().settingsGlass(RoundedCornerShape(28.dp))
                    .heightIn(min = 54.dp)
                    .padding(start = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsGlyph(R.drawable.settings_search, scheme.onSurfaceVariant, Modifier.size(24.dp))
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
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
            Modifier.size(56.dp).clip(CircleShape).background(palette.outline),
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
        SettingsGlyph(R.drawable.settings_next, palette.primary, Modifier.size(24.dp))
    }
}

@Composable
internal fun SettingsDestination(
    @DrawableRes icon: Int,
    tint: Color,
    title: String,
    status: String? = null,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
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
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val fill = if (dark) {
        if (button) listOf(Color(0xFF303032), Color(0xFF232325), Color(0xFF28282A))
        else listOf(Color(0xFF202022), Color(0xFF1D1D1F), Color(0xFF202022))
    } else {
        listOf(Color.White, Color(0xFFEEEEF3), Color(0xFFF9F9FB))
    }
    val rim = if (dark) {
        if (button) listOf(Color(0xFF656567), Color(0xFF131315), Color(0xFF505052))
        else listOf(Color(0xFF454547), Color(0xFF151517), Color(0xFF333335))
    } else {
        listOf(Color.White, Color(0xFFCDCDD2), Color.White)
    }
    return clip(shape).background(Brush.verticalGradient(fill))
        .border(0.5.dp, Brush.verticalGradient(rim), shape)
}
