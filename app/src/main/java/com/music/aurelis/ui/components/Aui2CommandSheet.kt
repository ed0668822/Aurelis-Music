// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.music.aurelis.ui.Aui2CommandFeedback

/**
 * Manual AI commands sheet retired: Aurelis Intelligence operates autonomously without
 * user-facing manual command prompts. Dismisses immediately if invoked.
 */
@Composable
internal fun Aui2CommandSheet(
    busy: Boolean,
    feedback: Aui2CommandFeedback?,
    onDispatch: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onDismiss() }
}
