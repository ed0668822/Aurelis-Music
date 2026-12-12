// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligencePerformanceMode

/**
 * Compact 3-to-5 thread budget selector and live counter for Aurelis Intelligence & AutoMix.
 * - Low (3): 3 shared threads between Aurelis Intelligence and AutoMix.
 * - Balanced (Auto): dynamically scales between 3 and 5 threads based on device load.
 * - Maximum (5): 3 dedicated Intelligence threads + 2 dedicated AutoMix threads (idle when done),
 *   with automatic step-down under heavy thermal or memory load.
 */
@Composable
internal fun IntelligenceThreadBudgetCard(
    enabled: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val budget by IntelligenceComputeBudget.snapshot.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme

    val selectedIndex = when (performance) {
        IntelligencePerformanceMode.REDUCED -> 0
        IntelligencePerformanceMode.MAXIMUM -> 2
        IntelligencePerformanceMode.AUTO, IntelligencePerformanceMode.BALANCED -> 1
    }
    val modeOptions = listOf(
        stringResource(R.string.ai_exec_threads_mode_low),
        stringResource(R.string.ai_exec_threads_mode_balanced),
        stringResource(R.string.ai_exec_threads_mode_max),
    )
    val descriptionRes = when (selectedIndex) {
        0 -> R.string.ai_exec_threads_desc_low
        2 -> R.string.ai_exec_threads_desc_max
        else -> R.string.ai_exec_threads_desc_balanced
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainer,
        border = BorderStroke(width = 1.dp, color = colors.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .alpha(if (enabled) 1f else 0.55f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (enabled) colors.primaryContainer else colors.surfaceContainerHighest,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = if (enabled) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(R.string.ai_exec_threads_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.ai_exec_threads_section),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val activeNow = enabled && budget.totalActive > 0
                Surface(
                    shape = CircleShape,
                    color = if (activeNow) colors.primaryContainer else colors.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        if (activeNow) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant,
                    ),
                ) {
                    Text(
                        text = stringResource(
                            R.string.ai_exec_threads_counter_short,
                            budget.totalActive,
                            budget.totalLimit,
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (activeNow) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // 3-mode segmented selector: Low (3) · Balanced (Auto) · Max (5)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceContainerHigh)
                    .border(1.dp, colors.outlineVariant, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                modeOptions.forEachIndexed { idx, label ->
                    val isSelected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) colors.primaryContainer else Color.Transparent)
                            .selectable(
                                selected = isSelected,
                                enabled = enabled,
                                role = Role.Tab,
                                onClick = {
                                    val target = when (idx) {
                                        0 -> IntelligencePerformanceMode.REDUCED
                                        2 -> IntelligencePerformanceMode.MAXIMUM
                                        else -> IntelligencePerformanceMode.BALANCED
                                    }
                                    AppSettings.setIntelligencePerformance(target)
                                },
                            )
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Live pool split pills: Aurelis AI vs AutoMix (shows idle when AutoMix is done)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThreadPoolPill(
                    label = stringResource(
                        R.string.ai_exec_threads_pool_ai,
                        budget.intelligenceActive,
                        budget.intelligenceLimit,
                    ),
                    active = enabled && budget.intelligenceActive > 0,
                    activeColor = colors.primary,
                    modifier = Modifier.weight(1f),
                )
                ThreadPoolPill(
                    label = if (budget.automixActive > 0) {
                        stringResource(
                            R.string.ai_exec_threads_pool_automix_active,
                            budget.automixActive,
                            budget.automixLimit,
                        )
                    } else {
                        stringResource(
                            R.string.ai_exec_threads_pool_automix_idle,
                            budget.automixLimit,
                        )
                    },
                    active = enabled && budget.automixActive > 0,
                    activeColor = colors.tertiary,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = stringResource(descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )

            val showOverload = budget.throttledByLoad && enabled
            if (reduceMotion) {
                if (showOverload) OverloadNoticeBanner()
            } else {
                AnimatedVisibility(
                    visible = showOverload,
                    enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                ) {
                    OverloadNoticeBanner()
                }
            }
        }
    }
}

@Composable
private fun ThreadPoolPill(
    label: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (active) activeColor else colors.outline),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Medium,
            color = if (active) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OverloadNoticeBanner() {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tertiaryContainer)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(colors.tertiary),
        )
        Text(
            text = stringResource(R.string.ai_exec_threads_overload_note),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onTertiaryContainer,
        )
    }
}
