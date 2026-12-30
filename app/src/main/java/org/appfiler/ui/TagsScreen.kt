// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.Move
import org.appfiler.data.Positions
import org.appfiler.data.TagEntity
import org.appfiler.tags.TagNameResult
import org.appfiler.ui.reorder.DragHandle
import org.appfiler.ui.reorder.rememberDragReorderState
import org.appfiler.ui.reorder.reorderableItem

/**
 * Every tag in order, with its app count and a drag handle. Tapping a tag
 * offers Rename, Delete and the moves; TalkBack offers the moves as actions
 * on the row and on its handle. A drag is one move, checked against the
 * order when it began, with one undo.
 * Delete happens at once, with an undo snackbar instead of "Are you sure?".
 * Back returns to the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagsScreen(
    state: AppListState,
    snackbars: SnackbarHostState,
    onBack: () -> Unit,
    onCreate: (TagNameResult.Valid) -> Unit,
    onRename: (TagEntity, TagNameResult.Valid) -> Unit,
    onDelete: (TagEntity) -> Unit,
    onMove: (TagEntity, Move) -> Unit,
    onDrop: (tagId: Long, expected: List<Long>, to: Int, done: (Boolean) -> Unit) -> Unit,
) {
    // Ids, not entities, so the dialogs survive rotation and always show the current tag.
    var actionsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val keys = state.tags.mapTo(HashSet()) { it.nameKey }
    val list = rememberLazyListState()
    val ids = state.tags.map { it.id }
    val byId = state.tags.associateBy { it.id }
    val reorder = rememberDragReorderState(list, ids, lazyKey = { it }, onDrop = onDrop)
    val tags = reorder.order(ids).mapNotNull(byId::get)
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tags_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { creating = true }) { Text(stringResource(R.string.new_tag_button)) }
        },
        // Rows stop above the navigation bar, so its buttons stay readable.
        bottomBar = { NavigationBarBackground() },
        snackbarHost = { SnackbarHost(snackbars) },
    ) { padding ->
        // Room under the last row, so the "New tag" button never covers its handle.
        val content = PaddingValues(
            start = padding.calculateStartPadding(layoutDirection),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(layoutDirection),
            bottom = padding.calculateBottomPadding() + FabClearance,
        )
        LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = content) {
            if (state.tags.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.no_tags),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            itemsIndexed(tags, key = { _, it -> it.id }) { index, tag ->
                val count = state.appCounts[tag.id] ?: 0
                val actions = moveActions(Positions.available(index, tags.size)) { onMove(tag, it) }
                Row(
                    modifier = Modifier
                        .reorderableItem(this, reorder, tag.id, MaterialTheme.colorScheme.surfaceContainerHigh)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clickable { actionsFor = tag.id }
                            .semantics { if (actions.isNotEmpty()) customActions = actions }
                            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Text(tag.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            pluralStringResource(R.plurals.tag_app_count, count, count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DragHandle(
                        reorder,
                        tag.id,
                        stringResource(R.string.reorder_handle, tag.name),
                        actions,
                        Modifier.padding(end = 4.dp),
                    )
                }
            }
        }
    }

    state.tags.firstOrNull { it.id == actionsFor }?.let { tag ->
        TagActionsSheet(
            tag,
            moves = Positions.available(state.tags.indexOf(tag), state.tags.size),
            onRename = { actionsFor = null; renaming = tag.id },
            onDelete = { actionsFor = null; onDelete(tag) },
            // The sheet closes, so the snackbar saying where the tag went can be seen.
            onMove = { move -> actionsFor = null; onMove(tag, move) },
            onDismiss = { actionsFor = null },
        )
    }
    state.tags.firstOrNull { it.id == renaming }?.let { tag ->
        RenameDialog(
            title = stringResource(R.string.rename_title),
            confirmLabel = stringResource(R.string.rename),
            initialName = tag.name,
            existingKeys = keys,
            currentKey = tag.nameKey,
            onConfirm = { onRename(tag, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    if (creating) {
        RenameDialog(
            title = stringResource(R.string.new_tag_title),
            confirmLabel = stringResource(R.string.create),
            initialName = "",
            existingKeys = keys,
            currentKey = null,
            onConfirm = { onCreate(it); creating = false },
            onDismiss = { creating = false },
        )
    }
}

/** An extended floating action button's height and margin, and a little more. */
private val FabClearance = 88.dp
