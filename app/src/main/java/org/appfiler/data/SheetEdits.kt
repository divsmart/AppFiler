// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

/** How a tag's chip shows in the sheet: every app has it, none has, or some have. */
enum class ChipState { ON, OFF, MIXED }

/** One write that a tap in the sheet asks for, for one app and one tag. */
sealed interface SheetWrite {
    /** The app's tag is back to its state when the sheet opened: restore its exact rows, in both tables. */
    data class Restore(val snapshot: PairSnapshot) : SheetWrite

    /** The ordinary add (§4): a `user` row at [position], and any removal record deleted. */
    data class Add(val app: AppKey, val tagId: Long, val position: Int) : SheetWrite

    /** The ordinary remove (§4): the row deleted, and a removal record written. */
    data class Remove(val app: AppKey, val tagId: Long) : SheetWrite
}

/**
 * One session of the tag sheet, for one app or a selection (decision A in
 * docs/plans/milestone-2.md). Plain Kotlin and immutable: [tap] returns the
 * next state with the writes to apply, and the caller keeps the new state
 * only once the writes are saved.
 *
 * Each tap decides separately for each app: if the app's tag is now back to
 * its state when the sheet opened, its original rows are restored exactly;
 * otherwise the ordinary write path applies.
 */
class SheetEdits private constructor(
    val apps: List<AppKey>,
    /** Every pair's rows when the sheet opened. A pair that isn't here had no rows. */
    private val opening: Map<Pair<AppKey, Long>, PairSnapshot>,
    /** Which apps carry which tags now. */
    private val has: Set<Pair<AppKey, Long>>,
    /** Tags created in this sheet, which undo deletes. */
    val createdTags: Set<Long>,
    /** Tags whose chip was tapped at least once. */
    private val touched: Set<Long>,
    /** The highest position given out per tag in this sheet, so none is reused while it's open. */
    private val highestGiven: Map<Long, Int>,
) {
    private fun openingOf(app: AppKey, tagId: Long) =
        opening[app to tagId] ?: PairSnapshot(app, tagId, appTag = null, removed = null)

    private fun hadAtOpening(app: AppKey, tagId: Long) = openingOf(app, tagId).appTag != null

    private fun stateOf(hasTag: (AppKey) -> Boolean): ChipState {
        val count = apps.count(hasTag)
        return when (count) {
            apps.size -> ChipState.ON
            0 -> ChipState.OFF
            else -> ChipState.MIXED
        }
    }

    fun chip(tagId: Long): ChipState = stateOf { (it to tagId) in has }

    /** Whether the chip was mixed when the sheet opened, so its taps cycle back to that mix. */
    fun openedMixed(tagId: Long): Boolean = stateOf { hadAtOpening(it, tagId) } == ChipState.MIXED

    /**
     * The tags whose state, for at least one app, differs from when the sheet
     * opened, plus every tag created in it. Empty means the sheet changed
     * nothing and needs no undo.
     */
    fun changedTags(): Set<Long> =
        createdTags + touched.filter { tag -> apps.any { ((it to tag) in has) != hadAtOpening(it, tag) } }

    /**
     * The tags every app has now and at least one didn't when the sheet
     * opened, tapped or created here. A tag turned off and on again isn't
     * added, nor is one created here and then turned off.
     */
    fun addedTags(): Set<Long> =
        touched.filterTo(LinkedHashSet()) { tag -> chip(tag) == ChipState.ON && apps.any { !hadAtOpening(it, tag) } }

    /**
     * One tap on a tag's chip. For one app it toggles. For a selection, a
     * mixed or off chip adds the tag to every app and an on chip removes it
     * from all of them; a chip that was mixed when the sheet opened cycles
     * mixed, on, off, and back to the original mix.
     *
     * [tagMax] is the tag's highest position in the database now, read in the
     * same transaction that applies the writes.
     */
    fun tap(tagId: Long, tagMax: Int?): Pair<SheetEdits, List<SheetWrite>> {
        val current = chip(tagId)
        val target: (AppKey) -> Boolean = when {
            current == ChipState.OFF && openedMixed(tagId) -> { app -> hadAtOpening(app, tagId) }
            current == ChipState.ON -> { _ -> false }
            else -> { _ -> true }
        }
        var next = appendPosition(tagId, tagMax)
        var highest = highestGiven[tagId]
        val writes = mutableListOf<SheetWrite>()
        val nextHas = has.toMutableSet()
        for (app in apps) {
            val want = target(app)
            if (want == ((app to tagId) in has)) continue
            writes += when {
                want == hadAtOpening(app, tagId) -> SheetWrite.Restore(openingOf(app, tagId))
                want -> SheetWrite.Add(app, tagId, next).also { highest = next; next++ }
                else -> SheetWrite.Remove(app, tagId)
            }
            if (want) nextHas += app to tagId else nextHas -= app to tagId
        }
        val nextHighest = highest?.let { highestGiven + (tagId to it) } ?: highestGiven
        return SheetEdits(apps, opening, nextHas, createdTags, touched + tagId, nextHighest) to writes
    }

    /**
     * The position for the next app added to [tagId]: one past the highest of
     * the tag now, the sheet's snapshot of it, and every position already given
     * in this sheet. So an append never collides with a later restore.
     */
    fun appendPosition(tagId: Long, tagMax: Int?): Int {
        val snapshotMax = opening.values.filter { it.tagId == tagId }.mapNotNull { it.appTag?.position }.maxOrNull()
        return listOfNotNull(tagMax, snapshotMax, highestGiven[tagId]).maxOrNull()?.plus(1) ?: 0
    }

    /** A tag just created in this sheet. Nobody had it when the sheet opened. */
    fun withCreatedTag(tagId: Long) =
        SheetEdits(apps, opening, has, createdTags + tagId, touched, highestGiven)

    /**
     * The one undo for the whole session: every touched pair back to its
     * opening rows, and every tag created in the sheet deleted.
     */
    fun undo(): UndoAction.RestoreSheet = UndoAction.RestoreSheet(
        pairs = (touched - createdTags).flatMap { tag -> apps.map { openingOf(it, tag) } },
        createdTags = createdTags.toList(),
    )

    companion object {
        /**
         * Opens a sheet on [apps], with every row they have in either table.
         * Rows of other apps are ignored.
         */
        fun open(apps: List<AppKey>, appTags: List<AppTagEntity>, removed: List<AppTagRemovedEntity>): SheetEdits {
            val distinct = apps.distinct()
            val wanted = distinct.toSet()
            val opening = mutableMapOf<Pair<AppKey, Long>, PairSnapshot>()
            for (row in appTags) {
                val app = AppKey(row.packageName, row.activityName)
                if (app !in wanted) continue
                val pair = app to row.tagId
                opening[pair] = (opening[pair] ?: PairSnapshot(app, row.tagId, null, null)).copy(appTag = row)
            }
            for (row in removed) {
                val app = AppKey(row.packageName, row.activityName)
                if (app !in wanted) continue
                val pair = app to row.tagId
                opening[pair] = (opening[pair] ?: PairSnapshot(app, row.tagId, null, null)).copy(removed = row)
            }
            val has = opening.filterValues { it.appTag != null }.keys
            return SheetEdits(distinct, opening, has, emptySet(), emptySet(), emptyMap())
        }
    }
}
