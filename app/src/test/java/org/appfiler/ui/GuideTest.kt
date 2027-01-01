// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which card of the beginner's guide shows (plan, step 12b). */
class GuideTest {
    private val list = GuidePlace.AppList(rows = true)
    private val sheet = GuidePlace.AppSheet(carried = false, naming = false)
    private val naming = GuidePlace.AppSheet(carried = false, naming = true)
    private val sheetWithTag = GuidePlace.AppSheet(carried = true, naming = false)
    private val selecting = GuidePlace.Selecting(carried = false)
    private val selectingWithTag = GuidePlace.Selecting(carried = true)
    private val places = listOf(list, sheet, naming, sheetWithTag, selecting, selectingWithTag)

    @Test
    fun `nothing shows until the progress is loaded`() {
        places.forEach { assertNull(guideCard(null, it)) }
    }

    @Test
    fun `step 1 shows on the list, if it has an app to point at, until a sheet opens`() {
        assertEquals(1, guideCard(0, list))
        assertNull("a tag's view, or no apps", guideCard(0, GuidePlace.AppList(rows = false)))
        assertNull(guideCard(finishedAfter(0, GuideStep.OPEN_SHEET), list))
    }

    @Test
    fun `step 2 shows in an app's sheet, except while a tag is being named, until a tag is added`() {
        assertEquals(2, guideCard(1, sheet))
        assertNull(guideCard(1, naming))
        assertNull(guideCard(finishedAfter(1, GuideStep.ADD_TAG), sheet))
    }

    @Test
    fun `step 3 shows once the sheet has a carried tag, until multi-select starts with it`() {
        assertEquals(3, guideCard(2, sheetWithTag))
        assertNull(guideCard(finishedAfter(2, GuideStep.SELECT_MORE), sheetWithTag))
    }

    @Test
    fun `step 4 shows in multi-select with a carried tag, until it's added to apps`() {
        assertEquals(4, guideCard(3, selectingWithTag))
        assertNull(guideCard(finishedAfter(3, GuideStep.ADD_TO_APPS), selectingWithTag))
    }

    @Test
    fun `Done at step 3 makes it wait for the next sheet with a carried tag`() {
        assertNull("back on the list", guideCard(2, list))
        assertNull("another app's sheet, nothing added yet", guideCard(2, sheet))
        assertEquals(3, guideCard(2, sheetWithTag))
    }

    @Test
    fun `several tags added carry none, so steps 3 and 4 don't show`() {
        assertNull(guideCard(2, sheet))
        assertNull(guideCard(2, selecting))
    }

    @Test
    fun `skipping hides every card, and replaying starts at step 1`() {
        places.forEach { assertNull(guideCard(GuideStep.LAST, it)) }
        assertEquals(1, guideCard(0, list))
    }

    @Test
    fun `finishing a later step finishes the earlier ones, and never goes back`() {
        val finished = finishedAfter(0, GuideStep.SELECT_MORE)
        assertNull(guideCard(finished, list))
        assertNull(guideCard(finished, sheet))
        assertEquals(4, guideCard(finished, selectingWithTag))
        assertEquals(finished, finishedAfter(finished, GuideStep.OPEN_SHEET))
        assertEquals(GuideStep.LAST, finishedAfter(GuideStep.LAST, GuideStep.ADD_TAG))
    }

    @Test
    fun `a step reached out of order shows its own card`() {
        // "?" after cancelling a selection, then Undo: multi-select is back, at 0.
        assertEquals(4, guideCard(0, selectingWithTag))
        assertEquals(3, guideCard(0, sheetWithTag))
    }
}
