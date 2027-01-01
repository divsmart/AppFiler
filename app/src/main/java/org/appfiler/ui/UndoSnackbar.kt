// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import org.appfiler.R
import org.appfiler.data.AppKey
import org.appfiler.data.UndoAction

/** What the undo snackbar says. */
sealed interface UndoMessage {
    /** "Signal: 2 tags changed". */
    data class SheetChanged(val label: String, val tags: Int) : UndoMessage

    /** "5 apps: 2 tags changed", after the sheet for a selection. */
    data class SelectionChanged(val apps: Int, val tags: Int) : UndoMessage

    /** "Deleted Games (12 apps)". */
    data class TagDeleted(val name: String, val apps: Int) : UndoMessage

    /** "Removed Games from 5 apps", from multi-select in a tag view. */
    data class RemovedFromTag(val name: String, val apps: Int) : UndoMessage

    /** "Moved Signal to position 2", for an app in a tag or for a tag. */
    data class Moved(val name: String, val position: Int) : UndoMessage

    /** "Moved Signal to position 2 and changed 1 tag": a Move from a sheet whose chips changed, undone as one. */
    data class MovedAfterSheet(val name: String, val position: Int, val tags: Int) : UndoMessage

    /** "Added Games to 3 apps", from multi-select with a carried tag. */
    data class AddedToTag(val name: String, val apps: Int) : UndoMessage

    /** "Selection cancelled". */
    data object SelectionCancelled : UndoMessage
}

/** What the pending undo puts back. */
sealed interface UndoTarget {
    /** A change to the tags, undone in the database. */
    data class Write(val action: UndoAction) : UndoTarget

    /** A cancelled selection, brought back on screen only. */
    data class Reselect(val selection: Selection) : UndoTarget
}

/** [sheetApps] are the apps of the tag sheet it undoes, and empty for any other change. */
data class PendingUndo(
    val id: Long,
    val message: UndoMessage,
    val target: UndoTarget,
    val sheetApps: Set<AppKey> = emptySet(),
)

/**
 * The one pending undo (DESIGN.md: undo instead of confirmations). A new
 * change replaces it, so only the latest change can be undone. Plain Kotlin,
 * so it's a JVM test.
 *
 * An undo puts back a snapshot, so it's only right while nothing else has
 * been written since its change. So every write clears it or replaces it,
 * and the slot is used only where the writes are made, in the same order:
 * an undo tapped while a newer change is still being written then finds
 * that change in the slot, and does nothing.
 */
class UndoSlot {
    private var nextId = 0L

    var pending: PendingUndo? = null
        private set

    fun offer(message: UndoMessage, action: UndoAction, sheetApps: Set<AppKey> = emptySet()): PendingUndo =
        offer(message, UndoTarget.Write(action), sheetApps)

    /** "Selection cancelled": replaces the pending undo, like a change. */
    fun offerReselect(selection: Selection): PendingUndo =
        offer(UndoMessage.SelectionCancelled, UndoTarget.Reselect(selection))

    private fun offer(message: UndoMessage, target: UndoTarget, sheetApps: Set<AppKey> = emptySet()): PendingUndo =
        PendingUndo(nextId++, message, target, sheetApps).also { pending = it }

    /**
     * The apps in [gone] left the list: a sheet's undo would write under the
     * name one of them had, so it goes. Any other undo stays. Undoing a tag
     * delete, for one, must still bring the tag back.
     */
    fun clearSheetUndoOf(gone: Set<AppKey>) {
        if (pending?.sheetApps.orEmpty().any { it in gone }) pending = null
    }

    /** What to undo, if [id] is still the pending one. Clears the slot. */
    fun take(id: Long): UndoTarget? = pending?.takeIf { it.id == id }?.also { pending = null }?.target

    /** A new selection started: a cancelled one is out of date. The undo of a write stays. */
    fun clearReselect() {
        if (pending?.target is UndoTarget.Reselect) pending = null
    }

    /**
     * Something was written that offers no undo of its own (a new tag, a
     * rename, a tap in the sheet, an app that was updated or uninstalled):
     * the pending undo would now put back more than its own change, so it goes.
     */
    fun clear() {
        pending = null
    }

    /** The snackbar went without "Undo": forget it, unless a newer change replaced it. */
    fun dismiss(id: Long) {
        if (pending?.id == id) pending = null
    }
}

/**
 * Shows the pending undo as a snackbar with "Undo", for a long time; Material
 * 3 lengthens it further to follow the system's "Time to take action"
 * setting. A newer undo replaces it on screen.
 */
@Composable
fun UndoSnackbar(pending: PendingUndo?, host: SnackbarHostState, onUndo: (Long) -> Unit, onDismiss: (Long) -> Unit) {
    val resources = LocalResources.current
    val undo = stringResource(R.string.undo)
    LaunchedEffect(pending?.id) {
        val shown = pending ?: return@LaunchedEffect
        val message = when (val m = shown.message) {
            is UndoMessage.SheetChanged -> resources.getQuantityString(R.plurals.sheet_changed, m.tags, m.label, m.tags)
            is UndoMessage.SelectionChanged -> {
                val apps = resources.getQuantityString(R.plurals.apps_count, m.apps, m.apps)
                resources.getQuantityString(R.plurals.sheet_changed, m.tags, apps, m.tags)
            }
            is UndoMessage.TagDeleted -> resources.getQuantityString(R.plurals.tag_deleted, m.apps, m.name, m.apps)
            is UndoMessage.RemovedFromTag -> resources.getQuantityString(R.plurals.removed_from_tag, m.apps, m.name, m.apps)
            is UndoMessage.AddedToTag -> resources.getQuantityString(R.plurals.added_to_tag, m.apps, m.name, m.apps)
            UndoMessage.SelectionCancelled -> resources.getString(R.string.selection_cancelled)
            is UndoMessage.Moved -> resources.getString(R.string.moved_to_position, m.name, m.position)
            is UndoMessage.MovedAfterSheet ->
                resources.getQuantityString(R.plurals.moved_and_tags_changed, m.tags, m.name, m.position, m.tags)
        }
        when (host.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> onUndo(shown.id)
            SnackbarResult.Dismissed -> onDismiss(shown.id)
        }
    }
}
