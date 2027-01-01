// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import org.appfiler.data.AppKey
import org.appfiler.data.UndoAction
import org.appfiler.tags.GraphemeCounter
import org.appfiler.tags.TagNameResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The name field's state and the undo slot, on the JVM. */
class TagSheetStateTest {
    /** Counts code points: enough for these tests (real graphemes are tested on the Pixel). */
    private val counter = GraphemeCounter { it.codePointCount(0, it.length) }

    private fun field(text: String, existing: Set<String> = emptySet()) = NameFieldState.of(text, counter, existing)

    // The name field

    @Test
    fun `the counter shows the normalised length out of 20`() {
        assertEquals("11/20", field("  Bible   study ").counter)
        assertEquals("0/20", field("").counter)
    }

    @Test
    fun `an empty field shows no error, but confirm is disabled`() {
        val state = field("   ")
        assertNull(state.error)
        assertFalse(state.canConfirm)
        assertFalse(state.overLimit)
    }

    @Test
    fun `20 characters can be confirmed, 21 turn the counter red and show the error`() {
        val twenty = field("a".repeat(20))
        assertTrue(twenty.canConfirm)
        assertFalse(twenty.overLimit)

        val twentyOne = field("a".repeat(21))
        assertFalse(twentyOne.canConfirm)
        assertTrue(twentyOne.overLimit)
        assertEquals(NameError.TOO_LONG, twentyOne.error)
        assertEquals("21/20", twentyOne.counter)
    }

    @Test
    fun `a duplicate in another case is refused with a message`() {
        val state = field("GAMES", existing = setOf("games"))
        assertEquals(NameError.DUPLICATE, state.error)
        assertFalse(state.canConfirm)
        assertFalse("a duplicate isn't over the limit", state.overLimit)
    }

    @Test
    fun `a forbidden character is refused with a message`() {
        assertEquals(NameError.FORBIDDEN_CHARACTER, field("a\tb").error)
    }

    @Test
    fun `a valid name gives the normalised name and its key`() {
        assertEquals(TagNameResult.Valid("Bible study", "bible study"), field(" Bible  study").result)
    }

    // The undo slot

    private val someUndo = UndoAction.DeleteCreatedTag(1)
    private val otherUndo = UndoAction.DeleteCreatedTag(2)

    @Test
    fun `a new change replaces the pending undo`() {
        val slot = UndoSlot()
        val first = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        val second = slot.offer(UndoMessage.SheetChanged("Camera", 2), otherUndo)
        assertEquals(second, slot.pending)
        assertNull("the replaced undo can't be taken any more", slot.take(first.id))
        assertEquals(UndoTarget.Write(otherUndo), slot.take(second.id))
        assertNull(slot.pending)
    }

    @Test
    fun `an undo is taken only once`() {
        val slot = UndoSlot()
        val pending = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        assertEquals(UndoTarget.Write(someUndo), slot.take(pending.id))
        assertNull(slot.take(pending.id))
    }

    @Test
    fun `dismissing an old snackbar doesn't clear a newer undo`() {
        val slot = UndoSlot()
        val first = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        val second = slot.offer(UndoMessage.SheetChanged("Camera", 1), otherUndo)
        slot.dismiss(first.id)
        assertEquals(second, slot.pending)
        slot.dismiss(second.id)
        assertNull(slot.pending)
    }

    // The slot is used on the ViewModel's worker, in the order the writes are
    // made. These are the orders a tap can meet there.

    @Test
    fun `an undo tapped while a newer change is still being written does nothing`() {
        val slot = UndoSlot()
        val first = slot.offer(UndoMessage.Moved("Signal", 2), someUndo)
        // Undo is tapped on the first snackbar, but the second change's write
        // is already ahead of it on the worker, and offers its own undo first.
        val second = slot.offer(UndoMessage.Moved("Camera", 1), otherUndo)
        assertNull("the first snapshot would overwrite the second change", slot.take(first.id))
        assertEquals("the second change can still be undone", second, slot.pending)
    }

    @Test
    fun `a change with no undo of its own ends the pending undo`() {
        val slot = UndoSlot()
        val moved = slot.offer(UndoMessage.Moved("Games", 1), someUndo)
        // A rename, a new tag, a tap in the sheet, or an app updated or uninstalled.
        slot.clear()
        assertNull(slot.pending)
        assertNull("the move's snapshot would put back more than the move", slot.take(moved.id))
    }

    @Test
    fun `a late dismiss after a clear changes nothing`() {
        val slot = UndoSlot()
        val first = slot.offer(UndoMessage.Moved("Games", 1), someUndo)
        slot.clear()
        val second = slot.offer(UndoMessage.Moved("Music", 2), otherUndo)
        slot.dismiss(first.id)
        assertEquals(second, slot.pending)
        assertEquals(UndoTarget.Write(otherUndo), slot.take(second.id))
    }

    // A cancelled selection in the slot

    private val cancelled = Selection(setOf(AppKey("org.a", "a"), AppKey("org.b", "b")), carriedTag = 1)

    @Test
    fun `a cancelled selection replaces the pending undo, and comes back with its tag`() {
        val slot = UndoSlot()
        val sheet = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        val offer = slot.offerReselect(cancelled)
        assertEquals(UndoMessage.SelectionCancelled, offer.message)
        assertNull(slot.take(sheet.id))
        assertEquals(UndoTarget.Reselect(cancelled), slot.take(offer.id))
    }

    @Test
    fun `a later write clears or replaces a cancelled selection`() {
        val slot = UndoSlot()
        val first = slot.offerReselect(cancelled)
        slot.clear()
        assertNull(slot.take(first.id))
        val second = slot.offerReselect(cancelled)
        slot.offer(UndoMessage.Moved("Games", 1), someUndo)
        assertNull(slot.take(second.id))
    }

    @Test
    fun `a new selection clears a cancelled one, but not the undo of a write`() {
        val slot = UndoSlot()
        slot.offerReselect(cancelled)
        slot.clearReselect()
        assertNull(slot.pending)
        val write = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        slot.clearReselect()
        assertEquals(write, slot.pending)
    }
}
