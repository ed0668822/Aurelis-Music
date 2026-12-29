// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun EnterprisePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val exec = rememberExecutivePalette()
    val nativeSettings = LocalSettingsSheetStyle.current
    val shape = if (nativeSettings) SettingsCardShape else RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .then(if (nativeSettings) Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                else Modifier.background(Brush.verticalGradient(listOf(exec.cardTop, exec.cardBottom)))
                    .border(1.dp, exec.cardBorder, shape))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
internal fun EnterpriseAnimatedValue(value: String, reduceMotion: Boolean, size: Int = 26) {
    if (reduceMotion) {
        Text(
            value,
            fontSize = size.sp,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
        )
    } else {
        AnimatedContent(
            targetState = value,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "enterprise metric",
        ) { current ->
            Text(
                current,
                fontSize = size.sp,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
