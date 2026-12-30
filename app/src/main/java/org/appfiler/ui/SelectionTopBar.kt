// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.AppKey
import org.appfiler.data.TagEntity

// The selection rules, plain Kotlin so they're JVM tests.

/** A tap or long-press on a row in multi-select toggles that app. */
fun toggleSelection(selected: Set<AppKey>, key: AppKey): Set<AppKey> =
    if (key in selected) selected - key else selected + key

/** "Select all" adds every app shown in the current view, and keeps the apps already selected elsewhere. */
fun selectAllShown(selected: Set<AppKey>, shown: List<AppListItem>): Set<AppKey> =
    selected + shown.map { it.app.key }

/**
 * Keeps only the selected apps that are still in the list. An app that was
 * uninstalled, disabled or archived while selected drops out, so no action
 * reaches an app the user can't see. Null (not selecting) stays null.
 */
fun pruneSelection(selected: Set<AppKey>?, present: List<AppListItem>): Set<AppKey>? {
    if (selected == null) return null
    val keys = present.mapTo(HashSet()) { it.app.key }
    return selected.filterTo(LinkedHashSet()) { it in keys }
}

/** The selected apps in the order of [apps], the alphabetical list. Apps no longer listed are left out. */
fun selectionInListOrder(selected: Set<AppKey>, apps: List<AppListItem>): List<AppKey> =
    apps.map { it.app.key }.filter { it in selected }

/**
 * The top bar in multi-select: ✕ to leave, "N selected" (announced by
 * TalkBack when it changes), "Tag…" for the selection's tag sheet, "Select
 * all", and in a tag view "Remove from *tag*". The actions wrap onto more
 * lines at large font sizes rather than being cut off.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SelectionTopBar(
    count: Int,
    tag: TagEntity?,
    onClose: () -> Unit,
    onTag: () -> Unit,
    onSelectAll: () -> Unit,
    onRemoveFromTag: (TagEntity) -> Unit,
) {
    Column {
        TopAppBar(
            title = {
                Text(
                    pluralStringResource(R.plurals.selection_count, count, count),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.end_selection))
                }
            },
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = onTag, enabled = count > 0) { Text(stringResource(R.string.tag_selection)) }
            TextButton(onClick = onSelectAll) { Text(stringResource(R.string.select_all)) }
            if (tag != null) {
                TextButton(onClick = { onRemoveFromTag(tag) }, enabled = count > 0) {
                    Text(stringResource(R.string.remove_from_tag, tag.name))
                }
            }
        }
    }
}
