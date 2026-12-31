// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LibraryViewType
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.font.FontWeight
import com.music.aurelis.ui.theme.AccentRed

internal data class LibraryOption(val id: String, val title: String)

internal fun List<LibraryOption>.orderedBy(ids: List<String>) =
    sortedBy { option -> ids.indexOf(option.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryLayoutEditor(
    categories: List<LibraryOption>,
    sections: List<LibraryOption>,
    hidden: Set<String>,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = AppSettings::resetLibraryLayout, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.reset_to_default))
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            listOf(R.string.library_categories to categories, R.string.library_sections to sections)
                .forEach { (label, group) ->
                    item {
                        Text(stringResource(label), style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                    }
                    itemsIndexed(group, key = { _, option -> option.id }) { index, option ->
                        val shown = option.id !in hidden
                        fun move(delta: Int) {
                            val ids = group.map { it.id }.toMutableList()
                            ids.add(index + delta, ids.removeAt(index))
                            AppSettings.setLibraryOrder(ids)
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).heightIn(min = 48.dp)
                                    .toggleable(shown, role = Role.Checkbox) { AppSettings.setLibraryVisible(option.id, it) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = shown, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                                Text(option.title, style = MaterialTheme.typography.bodyLarge)
                            }
                            IconButton(enabled = index > 0, onClick = { move(-1) }) {
                                Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.library_move_up, option.title))
                            }
                            IconButton(enabled = index < group.lastIndex, onClick = { move(1) }) {
                                Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.library_move_down, option.title))
                            }
                        }
                    }
                }
        }
    }
}

@Composable
internal fun LibraryViewSelector(id: String, selected: LibraryViewType) {
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup()
            .padding(horizontal = 16.dp).testTag("library_view_$id"),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        listOf(LibraryViewType.LIST, LibraryViewType.GRID).forEach { mode ->
            val active = selected == mode
            Box(
                modifier = Modifier.heightIn(min = 48.dp)
                    .selectable(active, role = Role.Tab) { AppSettings.setLibraryView(id, mode) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(if (mode == LibraryViewType.LIST) R.string.list_view else R.string.grid_view),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (active) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
internal fun libraryView(id: String, default: LibraryViewType): LibraryViewType {
    val views by AppSettings.libraryViews.collectAsStateWithLifecycle()
    return views[id] ?: default
}
