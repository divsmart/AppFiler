// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import org.appfiler.tags.TagNameResult

/**
 * The only place that writes tags. Every change runs in one transaction and
 * returns its [UndoAction], so undo never needs a confirmation dialog.
 *
 * It keeps one invariant on every write: a pair (app, tag) is never in both
 * app_tag and app_tag_removed (docs/plans/milestone-2.md, §4).
 *
 * The calls block, so callers run them off the main thread.
 */
class TagRepository(private val db: AppFilerDatabase) {
    private val dao = db.tagDao()

    /**
     * The packages on storage that can be taken out, such as an SD card, at
     * the last refresh. Kept in memory for every app, and noted in the
     * database only for those with stored data.
     */
    private var onOtherStorageNow: Set<String> = emptySet()

    /**
     * Every change notes, in its own transaction, the apps it gave data to
     * that are on storage that can be taken out. So a tag is protected from
     * the moment it's saved, even if the card goes before the next refresh.
     */
    private fun <T> transaction(block: () -> T): T = db.runInTransaction<T> {
        block().also { onOtherStorageNow.forEach(dao::noteOnOtherStorage) }
    }

    /** Creates a tag at the end of the list. Returns its id and the undo. */
    fun createTag(name: TagNameResult.Valid): Pair<Long, UndoAction> = transaction {
        val id = dao.insertTag(
            TagEntity(name = name.name, nameKey = name.key, position = Positions.append(dao.maxTagPosition())),
        )
        id to UndoAction.DeleteCreatedTag(id)
    }

    fun renameTag(tagId: Long, name: TagNameResult.Valid): UndoAction = transaction {
        val old = requireNotNull(dao.getTag(tagId)) { "No tag $tagId" }
        dao.updateTag(old.copy(name = name.name, nameKey = name.key))
        UndoAction.RestoreTagRow(old)
    }

    /** Deletes a tag with its assignments and removal records, keeping all of them for undo. */
    fun deleteTag(tagId: Long): UndoAction = transaction {
        val tag = requireNotNull(dao.getTag(tagId)) { "No tag $tagId" }
        val undo = UndoAction.RestoreDeletedTag(tag, dao.getAppsInTag(tagId), dao.getRemovedForTag(tagId))
        dao.deleteTag(tagId)
        undo
    }

    /**
     * The user adds [tagId] to [apps]: one app, or a multi-select. An app
     * without the tag gets it at the end of the tag, with source "user", and
     * any removal record for the pair goes. An app that already has the tag
     * is left exactly as it is.
     */
    fun addTag(apps: Collection<AppKey>, tagId: Long): UndoAction = transaction {
        val snapshots = apps.distinct().map { snapshot(tagId, it) }
        for (pair in snapshots) {
            if (pair.appTag != null) continue
            dao.deleteRemoved(pair.app.packageName, pair.app.activityName, tagId)
            dao.insertAppTag(
                AppTagEntity(
                    packageName = pair.app.packageName,
                    activityName = pair.app.activityName,
                    tagId = tagId,
                    position = Positions.append(dao.maxAppPosition(tagId)),
                    source = TagSource.USER,
                ),
            )
        }
        UndoAction.RestorePairs(snapshots)
    }

    /**
     * The user removes [tagId] from [apps]: one app, or a multi-select. Each
     * app that had the tag loses it and gets a removal record, so rules never
     * put it back. An app that didn't have the tag gets no record: the user
     * didn't remove anything from it.
     */
    fun removeTag(apps: Collection<AppKey>, tagId: Long): UndoAction = transaction {
        val snapshots = apps.distinct().map { snapshot(tagId, it) }
        for (pair in snapshots) {
            if (pair.appTag == null) continue
            dao.deleteAppTag(pair.app.packageName, pair.app.activityName, tagId)
            if (pair.removed == null) {
                dao.insertRemoved(AppTagRemovedEntity(pair.app.packageName, pair.app.activityName, tagId))
            }
        }
        UndoAction.RestorePairs(snapshots)
    }

    /** Moves a tag in the list of tags, renumbering them all. */
    fun moveTag(tagId: Long, move: Move): UndoAction = reorderTags(tagId) { tags, tag -> Positions.move(tags, tag, move) }

    /** Moves a tag to index [to] in the list of tags, as a drag drops it, renumbering them all. */
    fun moveTagTo(tagId: Long, to: Int): UndoAction = reorderTags(tagId) { tags, tag -> Positions.moveTo(tags, tag, to) }

    private fun reorderTags(tagId: Long, reorder: (List<TagEntity>, TagEntity) -> List<TagEntity>): UndoAction =
        transaction {
            val tags = dao.getTags()
            val tag = requireNotNull(tags.firstOrNull { it.id == tagId }) { "No tag $tagId" }
            dao.updateTags(reorder(tags, tag).mapIndexed { i, t -> t.copy(position = i) })
            UndoAction.RestoreTagPositions(tags)
        }

    /**
     * Moves an app within a tag among the apps for which [isVisible] is true,
     * renumbering the whole tag. Hidden apps, such as disabled ones, keep their
     * place relative to their neighbours.
     */
    fun moveApp(tagId: Long, app: AppKey, move: Move, isVisible: (AppKey) -> Boolean = { true }): UndoAction =
        reorderApps(tagId, app) { rows, row -> Positions.move(rows, row, move) { isVisible(it.key) } }

    /**
     * Moves an app to index [to] among the visible apps of a tag, as a drag
     * drops it. Like [moveApp], hidden apps keep their place.
     */
    fun moveAppTo(tagId: Long, app: AppKey, to: Int, isVisible: (AppKey) -> Boolean = { true }): UndoAction =
        reorderApps(tagId, app) { rows, row -> Positions.moveTo(rows, row, to) { isVisible(it.key) } }

    private fun reorderApps(
        tagId: Long,
        app: AppKey,
        reorder: (List<AppTagEntity>, AppTagEntity) -> List<AppTagEntity>,
    ): UndoAction = transaction {
        val rows = dao.getAppsInTag(tagId)
        val row = requireNotNull(rows.firstOrNull { it.key == app }) { "$app doesn't have tag $tagId" }
        dao.updateAppTags(reorder(rows, row).mapIndexed { i, r -> r.copy(position = i) })
        UndoAction.RestoreAppPositions(rows)
    }

    /** Every tag, in order. */
    fun tags(): List<TagEntity> = dao.getTags()

    /** Every assignment. */
    fun assignments(): List<AppTagEntity> = dao.getAllAppTags()

    /** Every app with stored data, for the reconciler. */
    fun storedApps(): Set<AppKey> = dao.getStoredApps().mapTo(HashSet()) { AppKey(it.packageName, it.activityName) }

    /** Packages with stored data last seen on storage that can be taken out: never to be deleted as NotFound. */
    fun lastOnOtherStorage(): Set<String> = dao.getOnOtherStorage().toSet()

    /**
     * Applies what the reconciler decided, all or nothing, in one transaction.
     * Not undoable: it follows what the system did, not a user's choice.
     *
     * A remap moves each assignment and removal record from the old activity
     * to the new one, keeping position and source. If the new activity
     * already has a row for a tag, its own row wins and the old one is
     * dropped, so nothing is duplicated and the invariant holds.
     *
     * A deleted package loses every row, for every activity, in both tables.
     *
     * [onOtherStorage] says where each installed package is now. A package
     * that isn't in it keeps its note: it's missing, which is what the note
     * is for. Notes with no data left go only when [canForget], since a
     * pending undo may still bring that data back.
     */
    fun applyReconcile(
        remaps: Map<AppKey, AppKey>,
        deletedPackages: Collection<String>,
        onOtherStorage: Map<String, Boolean> = emptyMap(),
        canForget: Boolean = true,
    ): Unit = transaction {
        onOtherStorageNow = onOtherStorage.filterValues { it }.keys
        for ((pkg, other) in onOtherStorage) if (!other) dao.forgetOnOtherStorage(pkg)
        for ((from, to) in remaps) remap(from, to)
        for (pkg in deletedPackages) {
            dao.deletePackageAppTags(pkg)
            dao.deletePackageRemoved(pkg)
        }
        if (canForget) dao.forgetUntaggedOnOtherStorage()
    }

    private fun remap(from: AppKey, to: AppKey) {
        val appTags = dao.getAppTags(from.packageName, from.activityName)
        val removed = dao.getRemovedForApp(from.packageName, from.activityName)
        val tagsOfTarget = dao.getAppTags(to.packageName, to.activityName).map { it.tagId } +
            dao.getRemovedForApp(to.packageName, to.activityName).map { it.tagId }
        for (row in appTags) {
            dao.deleteAppTag(from.packageName, from.activityName, row.tagId)
            if (row.tagId !in tagsOfTarget) {
                dao.insertAppTag(row.copy(packageName = to.packageName, activityName = to.activityName))
            }
        }
        for (row in removed) {
            dao.deleteRemoved(from.packageName, from.activityName, row.tagId)
            if (row.tagId !in tagsOfTarget) {
                dao.insertRemoved(row.copy(packageName = to.packageName, activityName = to.activityName))
            }
        }
    }

    /** Opens a tag sheet on [apps], with a snapshot of all their rows (decision A). */
    fun openSheet(apps: List<AppKey>): SheetEdits = transaction {
        val distinct = apps.distinct()
        SheetEdits.open(
            distinct,
            distinct.flatMap { dao.getAppTags(it.packageName, it.activityName) },
            distinct.flatMap { dao.getRemovedForApp(it.packageName, it.activityName) },
        )
    }

    /** One tap on a chip in the sheet, in one transaction. Returns the sheet's next state. */
    fun tapInSheet(sheet: SheetEdits, tagId: Long): SheetEdits = transaction {
        val (next, writes) = sheet.tap(tagId, dao.maxAppPosition(tagId))
        writes.forEach(::apply)
        next
    }

    /**
     * Creates a tag from the sheet and applies it to the sheet's apps, in one
     * transaction. The sheet stays open. Returns the new tag's id and the
     * sheet's next state; the sheet's undo deletes the tag.
     */
    fun createTagInSheet(sheet: SheetEdits, name: TagNameResult.Valid): Pair<Long, SheetEdits> = transaction {
        val id = dao.insertTag(
            TagEntity(name = name.name, nameKey = name.key, position = Positions.append(dao.maxTagPosition())),
        )
        val (next, writes) = sheet.withCreatedTag(id).tap(id, dao.maxAppPosition(id))
        writes.forEach(::apply)
        id to next
    }

    private fun apply(write: SheetWrite) {
        when (write) {
            is SheetWrite.Restore -> restore(write.snapshot)
            is SheetWrite.Add -> {
                val (pkg, activity) = write.app
                dao.deleteRemoved(pkg, activity, write.tagId)
                dao.insertAppTag(AppTagEntity(pkg, activity, write.tagId, write.position, TagSource.USER))
            }
            is SheetWrite.Remove -> {
                val (pkg, activity) = write.app
                // A removal record only where a row was really there.
                if (dao.deleteAppTag(pkg, activity, write.tagId) > 0 && dao.getRemoved(pkg, activity, write.tagId) == null) {
                    dao.insertRemoved(AppTagRemovedEntity(pkg, activity, write.tagId))
                }
            }
        }
    }

    /** Applies the inverse of a change, in one transaction. */
    fun undo(action: UndoAction): Unit = transaction { applyUndo(action) }

    private fun applyUndo(action: UndoAction) {
        when (action) {
            is UndoAction.RestorePairs -> action.pairs.forEach(::restore)
            is UndoAction.DeleteCreatedTag -> dao.deleteTag(action.tagId)
            is UndoAction.RestoreTagRow -> dao.updateTag(action.tag)
            is UndoAction.RestoreDeletedTag -> {
                dao.insertTag(action.tag)
                action.appTags.forEach(dao::insertAppTag)
                action.removed.forEach(dao::insertRemoved)
            }
            is UndoAction.RestoreTagPositions -> dao.updateTags(action.tags)
            is UndoAction.RestoreAppPositions -> dao.updateAppTags(action.rows)
            is UndoAction.RestoreSheet -> {
                // Deleting a created tag also deletes its rows (cascade).
                action.createdTags.forEach(dao::deleteTag)
                action.pairs.forEach(::restore)
            }
            is UndoAction.Combined -> action.actions.forEach(::applyUndo)
        }
    }

    private fun snapshot(tagId: Long, app: AppKey) = PairSnapshot(
        app = app,
        tagId = tagId,
        appTag = dao.getAppTag(app.packageName, app.activityName, tagId),
        removed = dao.getRemoved(app.packageName, app.activityName, tagId),
    )

    /** Puts one pair back exactly as its snapshot was, in both tables. */
    private fun restore(pair: PairSnapshot) {
        dao.deleteAppTag(pair.app.packageName, pair.app.activityName, pair.tagId)
        dao.deleteRemoved(pair.app.packageName, pair.app.activityName, pair.tagId)
        pair.appTag?.let(dao::insertAppTag)
        pair.removed?.let(dao::insertRemoved)
    }

    private val AppTagEntity.key get() = AppKey(packageName, activityName)
}
