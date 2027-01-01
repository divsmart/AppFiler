// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.apps.LaunchableApp

/**
 * One app: its icon, its name and its tags as small chips, which wrap onto
 * more lines rather than being cut off. Nothing has a fixed height, so the
 * row grows with the font size. TalkBack reads it as one item.
 *
 * A tap opens the app. A long-press opens the tag sheet, and never also
 * opens the app when the finger lifts.
 *
 * In multi-select, [selected] is true or false instead of null: a tap or a
 * long-press toggles the row, which shows a checkbox and a tinted background,
 * and TalkBack reads it as checked or not checked.
 *
 * [tags] are the tags shown and read: in a tag's view, all but that tag.
 *
 * TalkBack also offers "Tag" as a custom action, first in the list, which
 * does what a long-press does: double-tap and hold is easy to miss. Not in
 * multi-select. [actions] are the custom actions after it, such as the moves
 * in a tag view.
 *
 * [trailing], such as a drag handle, sits at the end of the row, outside the
 * part that's tapped, long-pressed and read as one item: its touches and its
 * TalkBack label are its own.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    item: AppListItem,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    tags: List<String> = item.tags,
    selected: Boolean? = null,
    onToggle: () -> Unit = {},
    actions: List<CustomAccessibilityAction> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
) {
    val label = item.app.label
    val description = if (tags.isEmpty()) {
        label
    } else {
        stringResource(R.string.app_row_with_tags, label, tags.joinToString(", "))
    }
    val clicks = if (selected == null) {
        Modifier.combinedClickable(
            onClickLabel = stringResource(R.string.open_app),
            onClick = onOpen,
            onLongClickLabel = stringResource(R.string.tag_app),
            onLongClick = onLongPress,
        )
    } else {
        val toggleLabel = stringResource(if (selected) R.string.deselect_app else R.string.select_app)
        Modifier
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                onClickLabel = toggleLabel,
                onClick = onToggle,
                onLongClickLabel = toggleLabel,
                onLongClick = onToggle,
            )
    }
    val tagLabel = stringResource(R.string.tag_action)
    val allActions = if (selected == null) {
        listOf(CustomAccessibilityAction(tagLabel) { onLongPress(); true }) + actions
    } else {
        actions
    }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .then(clicks)
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                    if (allActions.isNotEmpty()) customActions = allActions
                    if (selected != null) {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(selected)
                    }
                }
                .padding(start = 16.dp, end = if (trailing == null) 16.dp else 0.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Not clickable itself: the whole row is. Its state is read from the row.
            if (selected != null) Checkbox(checked = selected, onCheckedChange = null)
            AppIcon(item.app)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
                if (tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        tags.forEach { TagChip(it, onHighlight = selected == true) }
                    }
                }
            }
        }
        if (trailing != null) {
            Box(Modifier.padding(end = 4.dp)) { trailing() }
        }
    }
}

/** An app's icon, decorative: the text next to it always names the app. */
@Composable
fun AppIcon(app: LaunchableApp, cache: IconCache = IconCache.get(LocalContext.current)) {
    val icon: ImageBitmap? by produceState(cache.peek(app), app.key, app.installPath) {
        value = cache.load(app)
    }
    val size = Modifier.size(IconCache.ICON_SIZE_DP.dp)
    icon?.let { Image(bitmap = it, contentDescription = null, modifier = size) } ?: Box(size)
}

/**
 * A tag on a row. A selected row is tinted with the chips' own colour, so
 * there ([onHighlight]) a chip takes the page's colour and an outline, and
 * still reads as a chip, in light and dark.
 */
@Composable
private fun TagChip(name: String, onHighlight: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (onHighlight) colors.surface else colors.secondaryContainer,
        contentColor = if (onHighlight) colors.onSurface else colors.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
        border = if (onHighlight) BorderStroke(1.dp, colors.outline) else null,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
