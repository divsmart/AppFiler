// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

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
        assertEquals(otherUndo, slot.take(second.id))
        assertNull(slot.pending)
    }

    @Test
    fun `an undo is taken only once`() {
        val slot = UndoSlot()
        val pending = slot.offer(UndoMessage.SheetChanged("Signal", 1), someUndo)
        assertEquals(someUndo, slot.take(pending.id))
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
}
