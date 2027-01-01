// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.Move
import org.appfiler.data.TagEntity

/** A move's label, the same in a sheet and in TalkBack's actions menu. */
@Composable
fun moveLabel(move: Move): String = stringResource(
    when (move) {
        Move.UP -> R.string.move_up
        Move.DOWN -> R.string.move_down
        Move.TOP -> R.string.move_to_top
        Move.BOTTOM -> R.string.move_to_bottom
    },
)

/**
 * The moves as TalkBack custom actions on a row, so reordering never needs
 * a drag or a long-press: TalkBack offers them in its actions menu.
 */
@Composable
fun moveActions(moves: List<Move>, onMove: (Move) -> Unit): List<CustomAccessibilityAction> =
    moves.map { move -> CustomAccessibilityAction(moveLabel(move)) { onMove(move); true } }

/**
 * What can be done to one tag, from the Tags screen: Rename, Delete, and the
 * [moves] that apply where the tag is now, the menu equivalents of dragging.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagActionsSheet(
    tag: TagEntity,
    moves: List<Move>,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Move) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                tag.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
            SheetAction(stringResource(R.string.rename), onRename)
            SheetAction(stringResource(R.string.delete), onDelete)
            moves.forEach { move -> SheetAction(moveLabel(move), { onMove(move) }) }
        }
    }
}

/** One action in a sheet: a full-width row with at least a 48dp target. */
@Composable
internal fun SheetAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, horizontalPadding: Dp = 24.dp) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 14.dp),
    )
}
