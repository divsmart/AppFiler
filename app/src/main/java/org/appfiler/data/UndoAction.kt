// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

/** One app: one launcher activity of one package. */
data class AppKey(val packageName: String, val activityName: String)

/**
 * The state of one (app, tag) pair before a change: its app_tag row and its
 * app_tag_removed row, either or both of which may be absent.
 */
data class PairSnapshot(
    val app: AppKey,
    val tagId: Long,
    val appTag: AppTagEntity?,
    val removed: AppTagRemovedEntity?,
)

/**
 * The inverse of one change, so the change can be undone exactly: the same
 * rows, ids, positions and sources as before. Applied by
 * [TagRepository.undo] in one transaction. Held only in memory, so it's lost
 * if the process dies, which is accepted (docs/plans/milestone-2.md, §4).
 */
sealed interface UndoAction {
    /** Puts every pair back to its snapshot, in both tables. */
    data class RestorePairs(val pairs: List<PairSnapshot>) : UndoAction

    /** Undoes creating a tag. */
    data class DeleteCreatedTag(val tagId: Long) : UndoAction

    /** Undoes a rename. */
    data class RestoreTagRow(val tag: TagEntity) : UndoAction

    /** Undoes deleting a tag: the tag under its old id, and all its rows. */
    data class RestoreDeletedTag(
        val tag: TagEntity,
        val appTags: List<AppTagEntity>,
        val removed: List<AppTagRemovedEntity>,
    ) : UndoAction

    /** Undoes a reorder of tags. */
    data class RestoreTagPositions(val tags: List<TagEntity>) : UndoAction

    /** Undoes a reorder of apps within a tag. */
    data class RestoreAppPositions(val rows: List<AppTagEntity>) : UndoAction

    /**
     * Undoes a whole tag-sheet session: every touched pair back to its rows
     * when the sheet opened, and every tag created in the sheet deleted.
     */
    data class RestoreSheet(val pairs: List<PairSnapshot>, val createdTags: List<Long>) : UndoAction

    /**
     * Undoes several changes as one, in one transaction: [actions] are
     * applied in the order given, the latest change's inverse first. Used
     * when a Move in a tag sheet follows chip changes in that sheet, so one
     * Undo reverses the move and then the whole sheet.
     */
    data class Combined(val actions: List<UndoAction>) : UndoAction

    companion object {
        /**
         * The one undo for a Move made from a tag sheet: the move's inverse,
         * then the sheet's, so the rows end exactly as when the sheet opened.
         * [sheet] is null when the sheet changed nothing.
         */
        fun moveFromSheet(move: UndoAction, sheet: RestoreSheet?): UndoAction =
            if (sheet == null) move else Combined(listOf(move, sheet))
    }
}
