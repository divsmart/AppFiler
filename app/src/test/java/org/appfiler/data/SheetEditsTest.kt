// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Decision A's per-app decision, for one app and for a selection, without a database. */
class SheetEditsTest {
    private val a = AppKey("org.a", "org.a.Main")
    private val b = AppKey("org.b", "org.b.Main")
    private val c = AppKey("org.c", "org.c.Main")
    private val games = 1L

    private fun row(app: AppKey, position: Int, source: TagSource = TagSource.USER) =
        AppTagEntity(app.packageName, app.activityName, games, position, source)

    private fun removal(app: AppKey) = AppTagRemovedEntity(app.packageName, app.activityName, games)

    private fun snapshot(app: AppKey, appTag: AppTagEntity? = null, removed: AppTagRemovedEntity? = null) =
        PairSnapshot(app, games, appTag, removed)

    /** Taps [tag] and returns the next state and the writes, with [tagMax] as the database's highest position. */
    private fun SheetEdits.tapped(tagMax: Int? = null) = tap(games, tagMax)

    // One app

    @Test
    fun `one app, off then on then off, adds then restores the absence`() {
        val sheet = SheetEdits.open(listOf(a), emptyList(), emptyList())
        assertEquals(ChipState.OFF, sheet.chip(games))

        val (on, add) = sheet.tapped(tagMax = 4)
        assertEquals(listOf(SheetWrite.Add(a, games, 5)), add)
        assertEquals(ChipState.ON, on.chip(games))

        val (off, restore) = on.tapped(tagMax = 5)
        assertEquals(listOf(SheetWrite.Restore(snapshot(a))), restore)
        assertEquals(ChipState.OFF, off.chip(games))
        assertEquals(emptySet<Long>(), off.changedTags())
    }

    @Test
    fun `one app, off with a removal record, gets that record back`() {
        val sheet = SheetEdits.open(listOf(a), emptyList(), listOf(removal(a)))
        val (on, _) = sheet.tapped()
        val (_, writes) = on.tapped()
        assertEquals(listOf(SheetWrite.Restore(snapshot(a, removed = removal(a)))), writes)
    }

    @Test
    fun `one app, on then off then on, removes then restores the exact row`() {
        val original = row(a, 3, TagSource.RULE)
        val sheet = SheetEdits.open(listOf(a), listOf(original), emptyList())
        assertEquals(ChipState.ON, sheet.chip(games))

        val (off, remove) = sheet.tapped()
        assertEquals(listOf(SheetWrite.Remove(a, games)), remove)
        assertEquals(setOf(games), off.changedTags())

        val (on, restore) = off.tapped()
        assertEquals(listOf(SheetWrite.Restore(snapshot(a, appTag = original))), restore)
        assertEquals(emptySet<Long>(), on.changedTags())
    }

    // A selection

    @Test
    fun `a selection with a mixed chip cycles mixed, on, off and back to the exact mix`() {
        // a has the tag; b doesn't; c doesn't and has a removal record.
        val sheet = SheetEdits.open(listOf(a, b, c), listOf(row(a, 2)), listOf(removal(c)))
        assertEquals(ChipState.MIXED, sheet.chip(games))
        assertTrue(sheet.openedMixed(games))

        // Mixed -> on: b and c get the ordinary add; a already has it.
        val (on, toOn) = sheet.tapped(tagMax = 2)
        assertEquals(listOf(SheetWrite.Add(b, games, 3), SheetWrite.Add(c, games, 4)), toOn)
        assertEquals(ChipState.ON, on.chip(games))

        // On -> off: a differs from its opening state (ordinary remove);
        // b and c are back to theirs (restored).
        val (off, toOff) = on.tapped(tagMax = 4)
        assertEquals(
            listOf(SheetWrite.Remove(a, games), SheetWrite.Restore(snapshot(b)), SheetWrite.Restore(snapshot(c, removed = removal(c)))),
            toOff,
        )
        assertEquals(ChipState.OFF, off.chip(games))

        // Off -> the original mix: only a changes, and gets its exact row back.
        val (mixed, toMixed) = off.tapped(tagMax = 2)
        assertEquals(listOf(SheetWrite.Restore(snapshot(a, appTag = row(a, 2)))), toMixed)
        assertEquals(ChipState.MIXED, mixed.chip(games))
        assertEquals(emptySet<Long>(), mixed.changedTags())
    }

    @Test
    fun `a selection where all have the tag goes off then back on, each app restored`() {
        val sheet = SheetEdits.open(listOf(a, b), listOf(row(a, 0), row(b, 7, TagSource.RULE)), emptyList())
        assertEquals(ChipState.ON, sheet.chip(games))
        val (off, removes) = sheet.tapped()
        assertEquals(listOf(SheetWrite.Remove(a, games), SheetWrite.Remove(b, games)), removes)
        val (_, restores) = off.tapped()
        assertEquals(
            listOf(SheetWrite.Restore(snapshot(a, appTag = row(a, 0))), SheetWrite.Restore(snapshot(b, appTag = row(b, 7, TagSource.RULE)))),
            restores,
        )
    }

    @Test
    fun `a chip that wasn't mixed at opening only toggles between on and off`() {
        val sheet = SheetEdits.open(listOf(a, b), emptyList(), emptyList())
        val (on, _) = sheet.tapped()
        val (off, _) = on.tapped()
        val (onAgain, _) = off.tapped()
        assertEquals(listOf(ChipState.ON, ChipState.OFF, ChipState.ON), listOf(on, off, onAgain).map { it.chip(games) })
    }

    // Positions

    @Test
    fun `an appended position is above both the tag's highest and the snapshot's highest`() {
        // The snapshot holds a at 9; the database's highest is now 4 (say a
        // was removed in this sheet). Appending must not take a slot a
        // restore could need.
        val sheet = SheetEdits.open(listOf(a, b), listOf(row(a, 9)), emptyList())
        assertEquals(10, sheet.appendPosition(games, tagMax = 4))
        assertEquals(13, sheet.appendPosition(games, tagMax = 12))
        assertEquals(0, SheetEdits.open(listOf(a), emptyList(), emptyList()).appendPosition(games, tagMax = null))
    }

    @Test
    fun `a position given out in the sheet is never reused while it's open`() {
        val sheet = SheetEdits.open(listOf(a), emptyList(), emptyList())
        val (on, _) = sheet.tapped(tagMax = 4) // a at 5
        val (off, _) = on.tapped(tagMax = 5) // a's row gone; the database's highest is 4 again
        val (_, again) = off.tapped(tagMax = 4)
        assertEquals(listOf(SheetWrite.Add(a, games, 6)), again)
    }

    // Created tags and the session's undo

    @Test
    fun `a tag created in the sheet is applied to every app and counts as a change`() {
        val work = 2L
        val sheet = SheetEdits.open(listOf(a, b), emptyList(), emptyList()).withCreatedTag(work)
        val (next, writes) = sheet.tap(work, null)
        assertEquals(listOf(SheetWrite.Add(a, work, 0), SheetWrite.Add(b, work, 1)), writes)
        assertEquals(setOf(work), next.changedTags())
        assertEquals(listOf(work), next.undo().createdTags)
    }

    @Test
    fun `one session gives one undo, covering every tag touched and nothing else`() {
        val work = 2L
        val chat = 3L
        val sheet = SheetEdits.open(
            listOf(a),
            listOf(row(a, 1), AppTagEntity(a.packageName, a.activityName, chat, 0, TagSource.USER)),
            emptyList(),
        )
        var state = sheet.tap(games, 1).first // off
        state = state.tap(work, null).first // on
        state = state.tap(work, 0).first // off again: back to the opening state
        val undo = state.undo()
        assertEquals(
            listOf(snapshot(a, appTag = row(a, 1)), PairSnapshot(a, work, null, null)),
            undo.pairs,
        )
        assertEquals(emptyList<Long>(), undo.createdTags)
        assertEquals("only Games really changed", setOf(games), state.changedTags())
    }

    @Test
    fun `rows of apps outside the sheet are ignored`() {
        val sheet = SheetEdits.open(listOf(a), listOf(row(b, 0)), listOf(removal(c)))
        assertEquals(ChipState.OFF, sheet.chip(games))
        assertEquals(0, sheet.appendPosition(games, tagMax = null))
    }
}
