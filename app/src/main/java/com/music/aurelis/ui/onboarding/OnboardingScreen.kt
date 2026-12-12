// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.onboarding

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.sharedui.resources.Res
import com.music.aurelis.sharedui.resources.ic_google_g
import com.music.aurelis.sharedui.resources.ic_logo
import com.music.aurelis.ui.icons.AurelisIcons
import com.music.aurelis.ui.icons.SfIcons
import com.music.aurelis.ui.player.MESH_CYCLE_MILLIS
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.MeshPalette
import com.music.aurelis.ui.player.WelcomeMeshPalettes
import com.music.aurelis.ui.player.cyclingMeshPalette
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import org.jetbrains.compose.resources.painterResource

/**
 * The two welcome pages: a name for Listen Together, then the YouTube sign-in.
 *
 * Shown once — to new installs and, because the flag it sets is new, to anyone
 * updating from a build without it. The second page is skipped for an account
 * that is already signed in; asking somebody to connect what is connected
 * reads as the app having forgotten them.
 *
 * Always drawn dark, whatever the theme, for the same reason Replay is: the
 * mesh is colour, and white type is what sits on colour.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    signedIn: Boolean,
    initialName: String,
    /** Saves the party name. Called on Next, before the second page. */
    onNameChosen: (String) -> Unit,
    /** Opens the Google sign-in. The caller finishes onboarding once it lands. */
    onSignIn: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableIntStateOf(PAGE_NAME) }
    var name by rememberSaveable { mutableStateOf(initialName) }
    val photoUri by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !LocalProfile.setPhoto(context, uri)) {
            Toast.makeText(context, uiResources.getString(R.string.local_profile_photo_error), Toast.LENGTH_LONG).show()
        }
    }
    val focusManager = LocalFocusManager.current

    BackHandler(enabled = page == PAGE_CONNECT) { page = PAGE_NAME }
    // "Sign in with Google" goes through the app's own sign-in WebView, raised
    // over this page; the account landing is what ends the welcome.
    LaunchedEffect(signedIn, page) {
        if (signedIn && page == PAGE_CONNECT) onFinish()
    }

    // The mesh never settles on one palette unless the user opted to reduce animations.
    val palette = cyclingMeshPalette(if (page == PAGE_NAME) WelcomeMeshPalettes else ConnectPalettes)
    val keyboardUp = WindowInsets.isImeVisible

    Box(
        modifier
            .fillMaxSize()
            .background(Color(0xFF07080C))
            // Swallows every touch the pages don't, so nothing reaches the app
            // laid out underneath — and a tap on the backdrop puts the keyboard
            // away, which is where a thumb goes to dismiss one.
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } },
    ) {
        // Stable trackKey avoids orb snap when switching between NamePage and ConnectPage,
        // letting colors crossfade smoothly across WelcomeMeshPalettes and ConnectPalettes.
        MeshGradientBackground(
            palette = palette,
            trackKey = Unit,
            continuous = !reduceAnimation,
            driftMillis = 6_000,
            colorFadeMillis = MESH_CYCLE_MILLIS,
        )
        OnboardingTrendingSongsBackdrop(
            reduceAnimation = reduceAnimation,
            keyboardUp = keyboardUp,
        )
        // Balanced scrim preserves WCAG AA contrast over the 70% trending songs backdrop
        // while keeping the diagonal lanes luminous in the upper-middle viewport.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF06070C).copy(alpha = 0.42f),
                        0.34f to Color(0xFF06070C).copy(alpha = 0.14f),
                        0.66f to Color(0xFF06070C).copy(alpha = 0.56f),
                        1f to Color(0xFF06070C).copy(alpha = 0.90f),
                    ),
                ),
        )

        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (reduceAnimation) {
                    fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                } else {
                    val forward = targetState > initialState
                    val enterSlide = tween<IntOffset>(440, easing = OnboardingEase)
                    val exitSlide = tween<IntOffset>(360, easing = OnboardingEase)
                    (
                        slideInHorizontally(enterSlide) { if (forward) it / 3 else -it / 3 } +
                            scaleIn(tween(440, easing = OnboardingEase), initialScale = 0.96f) +
                            fadeIn(tween(320, 80))
                        ).togetherWith(
                        slideOutHorizontally(exitSlide) { if (forward) -it / 4 else it / 4 } +
                            scaleOut(tween(320), targetScale = 0.96f) +
                            fadeOut(tween(200)),
                    )
                }
            },
            label = "onboardingPage",
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
        ) { shown ->
            OnboardingPage {
                when (shown) {
                    PAGE_NAME -> NamePage(
                        name = name,
                        photoUri = photoUri,
                        reduceAnimation = reduceAnimation,
                        onPickPhoto = { photoPicker.launch("image/*") },
                        onNameChange = { name = it.take(NAME_LIMIT) },
                        onNext = next@{
                            val chosen = name.trim()
                            if (chosen.isEmpty()) return@next
                            focusManager.clearFocus()
                            onNameChosen(chosen)
                            if (signedIn) onFinish() else page = PAGE_CONNECT
                        },
                    )
                    else -> ConnectPage(
                        reduceAnimation = reduceAnimation,
                        onBack = { page = PAGE_NAME },
                        onSignIn = onSignIn,
                        onSkip = onFinish,
                    )
                }
            }
        }
    }
}

/** The column every page is laid out in, capped for tablets and scrollable on compact displays. */
@Composable
private fun OnboardingPage(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp),
            content = content,
        )
    }
}

/** Choreographed GPU-layer entrance with stagger; becomes instant when [reduceAnimation] is active. */
@Composable
private fun StaggeredEntrance(
    index: Int,
    reduceAnimation: Boolean,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(if (reduceAnimation) 1f else 0f) }
    val offsetPx = with(LocalDensity.current) { 18.dp.toPx() }
    LaunchedEffect(reduceAnimation) {
        if (reduceAnimation) {
            progress.snapTo(1f)
        } else {
            delay(index * 55L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            translationY = (1f - p) * offsetPx
            val s = 0.97f + 0.03f * p
            scaleX = s
            scaleY = s
        },
    ) {
        content()
    }
}

@Composable
private fun OnboardingStepHeader(
    activePage: Int,
    reduceAnimation: Boolean,
    onBack: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            BackButton(onClick = onBack, reduceAnimation = reduceAnimation)
        } else {
            Spacer(Modifier.size(48.dp))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (step in 0..1) {
                val active = step == activePage
                val pillWidth by animateDpAsState(
                    targetValue = if (active) 28.dp else 12.dp,
                    animationSpec = if (reduceAnimation) tween(0) else spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                    label = "stepPillWidth",
                )
                val pillColor by animateColorAsState(
                    targetValue = if (active) Color.White else Color.White.copy(alpha = 0.28f),
                    animationSpec = tween(if (reduceAnimation) 0 else 260),
                    label = "stepPillColor",
                )
                Box(
                    Modifier
                        .width(pillWidth)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(pillColor),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.NamePage(
    name: String,
    photoUri: String?,
    reduceAnimation: Boolean,
    onPickPhoto: () -> Unit,
    onNameChange: (String) -> Unit,
    onNext: () -> Unit,
) {
    // With the keyboard up there is room for the title or the logo, not both;
    // the title is the one that says where you are.
    val keyboardUp = WindowInsets.isImeVisible
    val logoFloatOffset = if (reduceAnimation) {
        0f
    } else {
        val infinite = rememberInfiniteTransition(label = "logoFloat")
        val value by infinite.animateFloat(
            initialValue = 0f,
            targetValue = -4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = OnboardingEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "logoFloatY",
        )
        value
    }

    OnboardingStepHeader(activePage = PAGE_NAME, reduceAnimation = reduceAnimation)

    AnimatedVisibility(
        visible = !keyboardUp,
        enter = fadeIn(tween(240)) + expandVertically() + scaleIn(initialScale = 0.92f),
        exit = fadeOut(tween(180)) + shrinkVertically() + scaleOut(targetScale = 0.92f),
    ) {
        StaggeredEntrance(index = 0, reduceAnimation = reduceAnimation) {
            Column {
                Spacer(Modifier.height(18.dp))
                Image(
                    painter = painterResource(Res.drawable.ic_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(width = 46.dp, height = 30.dp)
                        .graphicsLayer { translationY = logoFloatOffset },
                )
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    StaggeredEntrance(index = 1, reduceAnimation = reduceAnimation) {
        Title(stringResource(R.string.onboarding_title))
    }

    Spacer(Modifier.weight(1f))

    AnimatedVisibility(
        visible = !keyboardUp,
        enter = fadeIn(tween(240)) + expandVertically() + scaleIn(initialScale = 0.95f),
        exit = fadeOut(tween(180)) + shrinkVertically() + scaleOut(targetScale = 0.95f),
    ) {
        StaggeredEntrance(index = 2, reduceAnimation = reduceAnimation) {
            LocalPhotoChooser(
                photoUri = photoUri,
                reduceAnimation = reduceAnimation,
                onClick = onPickPhoto,
            )
        }
    }
    Spacer(Modifier.height(16.dp))

    StaggeredEntrance(index = 3, reduceAnimation = reduceAnimation) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.onboarding_name_prompt),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 17.sp,
                    color = Color.White.copy(alpha = 0.82f),
                )
                Text(
                    text = "${name.length}/$NAME_LIMIT",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.56f),
                )
            }
            Spacer(Modifier.height(10.dp))
            NameField(
                value = name,
                reduceAnimation = reduceAnimation,
                onValueChange = onNameChange,
                onClear = { onNameChange("") },
                onDone = onNext,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.onboarding_name_footer),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.62f),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    Spacer(Modifier.height(22.dp))
    StaggeredEntrance(index = 4, reduceAnimation = reduceAnimation) {
        PillButton(
            label = stringResource(R.string.onboarding_next),
            onClick = onNext,
            enabled = name.isNotBlank(),
            primary = true,
            reduceAnimation = reduceAnimation,
        )
    }

    AnimatedVisibility(
        visible = !keyboardUp,
        enter = fadeIn(tween(240)) + expandVertically(),
        exit = fadeOut(tween(140)) + shrinkVertically(),
    ) {
        StaggeredEntrance(index = 5, reduceAnimation = reduceAnimation) {
            OnboardingPrivacyNotice(modifier = Modifier.padding(top = 12.dp))
        }
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun ColumnScope.ConnectPage(
    reduceAnimation: Boolean,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSkip: () -> Unit,
) {
    OnboardingStepHeader(
        activePage = PAGE_CONNECT,
        reduceAnimation = reduceAnimation,
        onBack = onBack,
    )
    Spacer(Modifier.height(16.dp))
    StaggeredEntrance(index = 0, reduceAnimation = reduceAnimation) {
        Column {
            Title(stringResource(R.string.onboarding_connect_title))
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.onboarding_connect_body),
                style = MaterialTheme.typography.bodyLarge,
                fontSize = 17.sp,
                lineHeight = 23.sp,
                color = Color.White.copy(alpha = 0.76f),
            )
        }
    }

    Spacer(Modifier.height(22.dp))
    StaggeredEntrance(index = 1, reduceAnimation = reduceAnimation) {
        ConnectTypewriterCard(reduceAnimation = reduceAnimation)
    }

    Spacer(Modifier.weight(1f))
    Spacer(Modifier.height(18.dp))

    StaggeredEntrance(index = 2, reduceAnimation = reduceAnimation) {
        Column {
            PillButton(
                label = stringResource(R.string.onboarding_sign_in_google),
                onClick = onSignIn,
                primary = true,
                reduceAnimation = reduceAnimation,
                leading = {
                    Image(
                        painter = painterResource(Res.drawable.ic_google_g),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
            Spacer(Modifier.height(12.dp))
            PillButton(
                label = stringResource(R.string.onboarding_skip_sign_in),
                onClick = onSkip,
                primary = false,
                reduceAnimation = reduceAnimation,
            )
        }
    }

    StaggeredEntrance(index = 3, reduceAnimation = reduceAnimation) {
        OnboardingPrivacyNotice(modifier = Modifier.padding(top = 12.dp))
    }
    Spacer(Modifier.height(14.dp))
}

/**
 * Editorial typewriter card cycling naturally through YouTube Music sync highlights
 * with a blinking vertical cursor; falls back to static copy when [reduceAnimation] is on.
 */
@Composable
private fun ConnectTypewriterCard(reduceAnimation: Boolean) {
    val prefix = stringResource(R.string.onboarding_connect_sync_prefix)
    val phrases = listOf(
        stringResource(R.string.onboarding_connect_sync_albums),
        stringResource(R.string.onboarding_connect_sync_likes),
        stringResource(R.string.onboarding_connect_sync_playlists),
        stringResource(R.string.onboarding_connect_sync_history),
        stringResource(R.string.onboarding_connect_sync_artists),
    )
    val staticCopy = stringResource(R.string.onboarding_connect_sync_static)

    var phraseIndex by remember { mutableIntStateOf(0) }
    var visibleChars by remember { mutableIntStateOf(0) }

    LaunchedEffect(reduceAnimation, phrases) {
        if (reduceAnimation) return@LaunchedEffect
        var idx = 0
        while (true) {
            val current = phrases[idx]
            phraseIndex = idx
            for (c in 1..current.length) {
                visibleChars = c
                delay(42L)
            }
            delay(1_450L)
            for (c in current.length - 1 downTo 0) {
                visibleChars = c
                delay(22L)
            }
            delay(220L)
            idx = (idx + 1) % phrases.size
        }
    }

    val cursorAlpha = if (reduceAnimation) {
        0f
    } else {
        val infinite = rememberInfiniteTransition(label = "typewriterCursor")
        val alpha by infinite.animateFloat(
            initialValue = 1f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 460),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cursorBlink",
        )
        alpha
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF0C0E16).copy(alpha = 0.64f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.onboarding_connect_sync_eyebrow).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            letterSpacing = 0.5.sp,
            color = Color.White.copy(alpha = 0.58f),
        )
        Spacer(Modifier.height(8.dp))
        val activePhrase = phrases[phraseIndex]
        val typedText = if (reduceAnimation) {
            staticCopy
        } else {
            activePhrase.take(visibleChars.coerceIn(0, activePhrase.length))
        }
        Text(
            text = if (reduceAnimation) {
                buildAnnotatedString { append(staticCopy) }
            } else {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White.copy(alpha = 0.72f), fontWeight = FontWeight.W600)) {
                        append(prefix)
                    }
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.W700)) {
                        append(typedText)
                    }
                    withStyle(SpanStyle(color = Color.White.copy(alpha = cursorAlpha), fontWeight = FontWeight.W400)) {
                        append("|")
                    }
                }
            },
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = (-0.3).sp,
            ),
            color = Color.White,
            modifier = Modifier.heightIn(min = 54.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            phrases.indices.forEach { i ->
                val active = if (reduceAnimation) i == 0 else i == phraseIndex
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 24.dp else 10.dp,
                    animationSpec = if (reduceAnimation) tween(0) else spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                    label = "syncDotWidth",
                )
                Box(
                    Modifier
                        .width(dotWidth)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(if (active) Color.White else Color.White.copy(alpha = 0.24f)),
                )
            }
        }
    }
}

/** Ultra-compact, unobtrusive privacy fine print aligned with Settings › Your data. */
@Composable
private fun OnboardingPrivacyNotice(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.onboarding_privacy_notice_line1),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 13.5.sp,
                fontWeight = FontWeight.W400,
            ),
            color = Color.White.copy(alpha = 0.56f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.onboarding_privacy_notice_line2),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 13.5.sp,
                fontWeight = FontWeight.W500,
            ),
            color = Color.White.copy(alpha = 0.46f),
            textAlign = TextAlign.Center,
        )
    }
}

/** Replay's heading, scaled up: the one line each page exists to say. */
@Composable
private fun Title(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.displayLarge.copy(
            fontSize = 40.sp,
            lineHeight = 44.sp,
            letterSpacing = (-1.2).sp,
        ),
        color = Color.White,
    )
}

/** Optional image chosen with Android's picker and copied to private on-device storage. */
@Composable
private fun LocalPhotoChooser(
    photoUri: String?,
    reduceAnimation: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceAnimation) 0.97f else 1f,
        animationSpec = spring(stiffness = 900f),
        label = "photoCardScale",
    )
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(photoUri) {
        if (!photoUri.isNullOrBlank() && !reduceAnimation) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(520, easing = OnboardingEase))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF0C0F18).copy(alpha = 0.54f))
            .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(28.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (pulse.value in 0.01f..0.99f) {
                Box(
                    Modifier
                        .size(74.dp)
                        .graphicsLayer {
                            val s = 1f + 0.34f * pulse.value
                            scaleX = s
                            scaleY = s
                            alpha = (1f - pulse.value) * 0.75f
                        }
                        .border(1.5.dp, Color.White, CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .size(74.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(targetState = photoUri, label = "avatarCrossfade") { currentUri ->
                    if (!currentUri.isNullOrBlank()) {
                        AsyncImage(
                            model = currentUri,
                            contentDescription = stringResource(R.string.local_profile_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                SfIcons.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.local_profile_change_photo),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.onboarding_photo_optional_subtitle),
                color = Color.White.copy(alpha = 0.62f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * The name, set in the heading's own face and weight so what you type reads
 * as part of the page rather than a form on top of it.
 */
@Composable
private fun NameField(
    value: String,
    reduceAnimation: Boolean,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = Color.White.copy(
            alpha = when {
                focused -> 0.88f
                value.isNotBlank() -> 0.48f
                else -> 0.34f
            },
        ),
        animationSpec = tween(if (reduceAnimation) 0 else 220),
        label = "nameFieldBorder",
    )
    val fillColor by animateColorAsState(
        targetValue = Color(0xFF0E1018).copy(alpha = if (focused) 0.68f else 0.56f),
        animationSpec = tween(if (reduceAnimation) 0 else 220),
        label = "nameFieldFill",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (focused) 1.5.dp else 1.dp,
        animationSpec = tween(if (reduceAnimation) 0 else 200),
        label = "nameFieldBorderWidth",
    )

    val style = MaterialTheme.typography.displayLarge.copy(
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.6).sp,
        color = Color.White,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(70.dp)
            .clip(CircleShape)
            .background(fillColor)
            .border(borderWidth, borderColor, CircleShape)
            .padding(start = 24.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = stringResource(R.string.onboarding_name_hint),
                    style = style,
                    color = Color.White.copy(alpha = 0.38f),
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onNext = { onDone() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        AnimatedVisibility(
            visible = value.isNotEmpty(),
            enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.8f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.onboarding_name_clear),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * A full-width capsule. Primary is white on the mesh, the way Apple Music's
 * own welcome sheet does it; secondary uses a dark translucent capsule with
 * a crisp hairline border so it stays readable across warm mesh cycles.
 */
@Composable
private fun PillButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean,
    enabled: Boolean = true,
    reduceAnimation: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceAnimation) 0.97f else 1f,
        animationSpec = spring(stiffness = 900f),
        label = "pillScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.4f,
        animationSpec = tween(if (reduceAnimation) 0 else 180),
        label = "pillAlpha",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .clip(CircleShape)
            .background(if (primary) Color.White else Color(0xFF0A0C12).copy(alpha = 0.58f))
            .then(
                if (primary) {
                    Modifier
                } else {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 17.sp,
            fontWeight = FontWeight.W700,
            color = if (primary) Color.Black else Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun BackButton(
    onClick: () -> Unit,
    reduceAnimation: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceAnimation) 0.90f else 1f,
        animationSpec = spring(stiffness = 900f),
        label = "backScale",
    )
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(Color(0xFF0C0E16).copy(alpha = 0.46f))
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = AurelisIcons.ChevronRight,
            contentDescription = stringResource(R.string.onboarding_back),
            tint = Color.White,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer { scaleX = -1f },
        )
    }
}

/**
 * Five parallax diagonal marquee lanes showcasing curated global and Latin
 * trending tracks over [MeshGradientBackground].
 *
 * Uses zero network requests on first launch (procedural gradient artwork) and
 * reads animation clocks strictly inside [graphicsLayer] and [Canvas] draw
 * scopes to hold 60fps+ with zero per-frame recompositions. Freezes into a
 * static editorial composition when [reduceAnimation] is enabled, and dims
 * smoothly while the IME is open so typing stays distraction-free.
 */
@Composable
private fun OnboardingTrendingSongsBackdrop(
    reduceAnimation: Boolean,
    keyboardUp: Boolean,
    modifier: Modifier = Modifier,
) {
    val backdropAlpha by animateFloatAsState(
        targetValue = if (keyboardUp) BACKDROP_IME_ALPHA else BACKDROP_DEFAULT_ALPHA,
        animationSpec = tween(durationMillis = if (reduceAnimation) 0 else 280),
        label = "trendingBackdropAlpha",
    )

    val density = LocalDensity.current
    val unitWidthPx = with(density) { (BACKDROP_CARD_WIDTH + BACKDROP_CARD_GAP).toPx() }
    val loopWidthPx = unitWidthPx * BACKDROP_LOOP_TRACKS
    val bobAmplitudePx = with(density) { 3.5.dp.toPx() }

    val infinite = if (reduceAnimation) null else rememberInfiniteTransition(label = "onboardingSongsMotion")

    val tiltWaveState = if (infinite != null) {
        infinite.animateFloat(
            initialValue = -0.9f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9_000, easing = OnboardingEase),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "backdropTiltWave",
        )
    } else {
        null
    }
    val eqPhaseState = if (infinite != null) {
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2_800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "backdropEqPhase",
        )
    } else {
        null
    }
    val bobPhaseState = if (infinite != null) {
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 7_400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "backdropBobPhase",
        )
    } else {
        null
    }
    val laneProgressStates = BACKDROP_LANES.mapIndexed { idx, lane ->
        if (infinite != null) {
            infinite.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = lane.durationMillis, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "backdropLaneProgress$idx",
            )
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .wrapContentWidth(unbounded = true)
                .graphicsLayer {
                    rotationZ = BACKDROP_BASE_TILT_DEG + (tiltWaveState?.value ?: 0f)
                    alpha = backdropAlpha
                },
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BACKDROP_LANES.forEachIndexed { laneIdx, lane ->
                val laneProgress = laneProgressStates[laneIdx]
                val laneTracks = remember(lane.trackOffset) {
                    List(BACKDROP_LOOP_TRACKS * BACKDROP_LOOP_REPEATS) { slot ->
                        TrendingBackdropTracks[(lane.trackOffset + (slot % BACKDROP_LOOP_TRACKS)) % TrendingBackdropTracks.size]
                    }
                }
                Row(
                    modifier = Modifier.graphicsLayer {
                        val progress = laneProgress?.value ?: 0f
                        translationX = if (lane.direction < 0) {
                            -progress * loopWidthPx
                        } else {
                            (progress - 1f) * loopWidthPx
                        }
                        val bobPhase = bobPhaseState?.value ?: 0f
                        translationY = if (reduceAnimation) {
                            0f
                        } else {
                            sin(bobPhase + laneIdx * 1.4f) * bobAmplitudePx
                        }
                        scaleX = lane.scale
                        scaleY = lane.scale
                        alpha = lane.alpha
                    },
                    horizontalArrangement = Arrangement.spacedBy(BACKDROP_CARD_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    laneTracks.forEachIndexed { cardIdx, track ->
                        TrendingBackdropSongCard(
                            track = track,
                            featured = lane.featured && (cardIdx % 2 == 0),
                            reduceAnimation = reduceAnimation,
                            eqPhaseProvider = { (eqPhaseState?.value ?: 0f) + laneIdx * 1.2f + cardIdx * 0.7f },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendingBackdropSongCard(
    track: TrendingBackdropTrack,
    featured: Boolean,
    reduceAnimation: Boolean,
    eqPhaseProvider: () -> Float,
) {
    val shape = RoundedCornerShape(16.dp)
    val cardBrush = remember(featured) {
        Brush.linearGradient(
            colors = listOf(
                if (featured) Color(0xFF1A1E2C).copy(alpha = 0.86f) else Color(0xFF10131E).copy(alpha = 0.78f),
                Color(0xFF0A0C14).copy(alpha = 0.84f),
            ),
        )
    }
    val borderColor = if (featured) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.20f)
    val artBrush = remember(track.startColor, track.endColor) {
        Brush.linearGradient(colors = listOf(track.startColor, track.endColor))
    }

    Row(
        modifier = Modifier
            .width(BACKDROP_CARD_WIDTH)
            .height(BACKDROP_CARD_HEIGHT)
            .clip(shape)
            .background(cardBrush)
            .border(if (featured) 1.2.dp else 0.9.dp, borderColor, shape)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(artBrush),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Soft upper-left cover sheen + subtle vinyl groove ring
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.32f, size.height * 0.28f),
                        radius = size.minDimension * 0.72f,
                    ),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.46f),
                    radius = size.minDimension * 0.24f,
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.W600,
                ),
                color = Color.White.copy(alpha = 0.97f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.W400,
                ),
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Canvas(
            modifier = Modifier
                .width(18.dp)
                .height(18.dp),
        ) {
            val barWidth = 2.4.dp.toPx()
            val barStep = 4.2.dp.toPx()
            val corner = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
            val barColor = if (featured) track.accentColor else Color.White.copy(alpha = 0.76f)
            val phase = eqPhaseProvider()
            for (b in 0 until 4) {
                val fraction = if (reduceAnimation) {
                    0.35f + ((b * 0.2f) % 0.55f)
                } else {
                    0.24f + (0.5f + 0.5f * sin(phase + b * 1.15f)) * 0.76f
                }
                val barHeight = size.height * fraction
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x = b * barStep, y = size.height - barHeight),
                    size = Size(width = barWidth, height = barHeight),
                    cornerRadius = corner,
                )
            }
        }
    }
}

@Immutable
private data class TrendingBackdropTrack(
    val title: String,
    val artist: String,
    val startColor: Color,
    val endColor: Color,
    val accentColor: Color,
)

@Immutable
private data class BackdropLaneSpec(
    val direction: Int,
    val durationMillis: Int,
    val scale: Float,
    val alpha: Float,
    val trackOffset: Int,
    val featured: Boolean,
)

private val BACKDROP_CARD_WIDTH = 178.dp
private val BACKDROP_CARD_HEIGHT = 50.dp
private val BACKDROP_CARD_GAP = 12.dp
private const val BACKDROP_LOOP_TRACKS = 4
private const val BACKDROP_LOOP_REPEATS = 3
private const val BACKDROP_BASE_TILT_DEG = -11.5f
private const val BACKDROP_DEFAULT_ALPHA = 0.70f
private const val BACKDROP_IME_ALPHA = 0.24f

private val BACKDROP_LANES = listOf(
    BackdropLaneSpec(direction = -1, durationMillis = 36_000, scale = 0.90f, alpha = 0.72f, trackOffset = 0, featured = false),
    BackdropLaneSpec(direction = 1, durationMillis = 27_000, scale = 1.02f, alpha = 0.98f, trackOffset = 3, featured = true),
    BackdropLaneSpec(direction = -1, durationMillis = 22_000, scale = 0.96f, alpha = 0.92f, trackOffset = 6, featured = true),
    BackdropLaneSpec(direction = 1, durationMillis = 31_000, scale = 0.92f, alpha = 0.78f, trackOffset = 9, featured = false),
    BackdropLaneSpec(direction = -1, durationMillis = 38_000, scale = 0.88f, alpha = 0.56f, trackOffset = 2, featured = false),
)

private val TrendingBackdropTracks = listOf(
    TrendingBackdropTrack("DtMF", "Bad Bunny", Color(0xFFFF3B5C), Color(0xFF6B21A8), Color(0xFFFF8FA3)),
    TrendingBackdropTrack("La Villa", "Ryan Castro, Kapo", Color(0xFF10B981), Color(0xFF0F766E), Color(0xFF6EE7B7)),
    TrendingBackdropTrack("End of Beginning", "Djo", Color(0xFF2563EB), Color(0xFF312E81), Color(0xFF93C5FD)),
    TrendingBackdropTrack("I Just Might", "Bruno Mars", Color(0xFFF59E0B), Color(0xFFB45309), Color(0xFFFDE68A)),
    TrendingBackdropTrack("The Fate of Ophelia", "Taylor Swift", Color(0xFF8B5CF6), Color(0xFFBE185D), Color(0xFFE9D5FF)),
    TrendingBackdropTrack("SWIM", "BTS", Color(0xFF06B6D4), Color(0xFF1D4ED8), Color(0xFFA5F3FC)),
    TrendingBackdropTrack("BAILE INoLVIDABLE", "Bad Bunny", Color(0xFFF43F5E), Color(0xFF9F1239), Color(0xFFFDA4AF)),
    TrendingBackdropTrack("back to friends", "sombr", Color(0xFF6366F1), Color(0xFF1E1B4B), Color(0xFFC7D2FE)),
    TrendingBackdropTrack("Coleccionando Heridas", "KAROL G", Color(0xFFEC4899), Color(0xFF7E22CE), Color(0xFFFBCFE8)),
    TrendingBackdropTrack("Babydoll", "Dominic Fike", Color(0xFFFB923C), Color(0xFFDC2626), Color(0xFFFED7AA)),
    TrendingBackdropTrack("Man I Need", "Olivia Dean", Color(0xFF14B8A6), Color(0xFF155E75), Color(0xFF99F6E4)),
    TrendingBackdropTrack("La Plena", "W Sound, Beéle", Color(0xFFA855F7), Color(0xFF4338CA), Color(0xFFD8B4FE)),
)

private const val PAGE_NAME = 0
private const val PAGE_CONNECT = 1

/** Long enough for a full name; the party server keeps the first 80. */
private const val NAME_LIMIT = 40

private val OnboardingEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** The account page keeps leaning into YouTube's red while it moves. */
private val ConnectPalettes = listOf(
    MeshPalette(listOf(Color(0xFFFF1E3C), Color(0xFFC2185B), Color(0xFFFF8F3D), Color(0xFF4A1C8C))),
    MeshPalette(listOf(Color(0xFFE53935), Color(0xFFFF6E40), Color(0xFFAD1457), Color(0xFF311B92))),
    MeshPalette(listOf(Color(0xFFFF3D00), Color(0xFFD81B60), Color(0xFF8E24AA), Color(0xFFB71C1C))),
    MeshPalette(listOf(Color(0xFFF50057), Color(0xFFFF9100), Color(0xFFC51162), Color(0xFF4527A0))),
)
