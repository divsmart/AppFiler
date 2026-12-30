// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui.reorder

import org.junit.Assert.assertEquals
import org.junit.Test

class DragMathTest {
    /** Rows laid out one after another from [top], with these heights. */
    private fun rows(vararg heights: Int, top: Int = 0): List<ItemSpan> {
        var offset = top
        return heights.map { h -> ItemSpan(offset, h).also { offset += h } }
    }

    /**
     * Where the row at [dragged] (one of [spans], which start at index
     * [first]) belongs once the finger has moved it [offset] pixels from its
     * laid-out place.
     */
    private fun target(spans: List<ItemSpan>, first: Int, dragged: Int, offset: Float): Int {
        val own = spans[dragged - first]
        val others = spans.filterIndexed { i, _ -> first + i != dragged }
        return DragMath.target(others, first, own.offset + offset + own.size / 2f)
    }

    @Test
    fun `an item that hasn't moved stays where it is`() {
        val spans = rows(100, 100, 100)
        for (i in 0..2) assertEquals(i, target(spans, 0, i, 0f))
    }

    @Test
    fun `equal rows swap once the centre passes the next row's centre`() {
        val spans = rows(100, 100, 100, 100)
        assertEquals(1, target(spans, 0, 1, 99f))
        assertEquals(2, target(spans, 0, 1, 101f))
        assertEquals(1, target(spans, 0, 1, -99f))
        assertEquals(0, target(spans, 0, 1, -101f))
    }

    @Test
    fun `a fast drag can pass several rows at once`() {
        val spans = rows(100, 100, 100, 100, 100)
        assertEquals(4, target(spans, 0, 0, 450f))
        assertEquals(0, target(spans, 0, 4, -450f))
    }

    @Test
    fun `a drag past either end stays in the list`() {
        val spans = rows(100, 100, 100)
        assertEquals(2, target(spans, 0, 0, 10_000f))
        assertEquals(0, target(spans, 0, 2, -10_000f))
    }

    @Test
    fun `a short row dragged past a tall one`() {
        // Row 0 is 60px, row 1 is 300px (centre 210). Row 0's centre is at 30.
        val spans = rows(60, 300)
        assertEquals(0, target(spans, 0, 0, 179f))
        assertEquals(1, target(spans, 0, 0, 181f))
    }

    @Test
    fun `after swapping with a tall row, it doesn't swap straight back`() {
        // Short row (60) dragged down past a tall one (300): it swapped at offset 181,
        // so its top is at 181 and its centre at 211. Laid out again, the tall row is at
        // 0..300 (centre 150) and the short one at 300..360.
        val after = rows(300, 60)
        val centreNow = 211f
        val offsetFromNewSlot = centreNow - (300 + 30)
        assertEquals(1, target(after, 0, 1, offsetFromNewSlot))
        // It has to go back above the tall row's new centre (150) to swap back.
        assertEquals(1, target(after, 0, 1, 151f - 330f))
        assertEquals(0, target(after, 0, 1, 149f - 330f))
    }

    @Test
    fun `a tall row dragged past short ones`() {
        // Large fonts: the dragged row is 400px, the others 80px.
        val spans = rows(400, 80, 80, 80)
        // Its centre is at 200; the short rows' centres are at 440, 520 and 600.
        assertEquals(0, target(spans, 0, 0, 239f))
        assertEquals(1, target(spans, 0, 0, 241f))
        assertEquals(2, target(spans, 0, 0, 321f))
        assertEquals(3, target(spans, 0, 0, 401f))
    }

    @Test
    fun `rows scrolled off above count as above`() {
        // The laid-out rows are items 5 to 8 of the list, the first one partly scrolled off.
        val spans = rows(100, 100, 100, 100, top = -40)
        assertEquals(6, target(spans, 5, 6, 0f))
        assertEquals(5, target(spans, 5, 6, -101f))
        assertEquals(8, target(spans, 5, 6, 201f))
    }

    @Test
    fun `a dragged item that isn't laid out still finds its place among the others`() {
        // The dragged item's own row is out of view for a moment. The laid-out
        // others come after 7 other items, and its centre is at 250: after
        // the rows centred at 50 and 150, before the one centred at 250.
        val others = rows(100, 100, 100, 100)
        assertEquals(9, DragMath.target(others, 7, 250f))
        assertEquals(7, DragMath.target(others, 7, -500f))
        assertEquals(11, DragMath.target(others, 7, 5_000f))
    }

    // Auto-scroll: a visible area from 0 to 1000, with a 100px zone at each edge.

    private fun scroll(top: Float, bottom: Float) = DragMath.autoScroll(top, bottom, 0f, 1000f, 100f)

    @Test
    fun `no auto-scroll away from the edges`() {
        assertEquals(0f, scroll(100f, 200f), 0f)
        assertEquals(0f, scroll(450f, 550f), 0f)
        assertEquals(0f, scroll(800f, 900f), 0f)
    }

    @Test
    fun `auto-scroll speeds up through the edge zone`() {
        assertEquals(-0.5f, scroll(50f, 150f), 0.001f)
        assertEquals(-1f, scroll(0f, 100f), 0.001f)
        assertEquals(0.5f, scroll(850f, 950f), 0.001f)
        assertEquals(1f, scroll(900f, 1000f), 0.001f)
    }

    @Test
    fun `auto-scroll is full speed past the edge, never faster`() {
        assertEquals(-1f, scroll(-300f, -200f), 0f)
        assertEquals(1f, scroll(1200f, 1300f), 0f)
    }

    @Test
    fun `a row taller than the area scrolls towards the edge it's further past`() {
        assertEquals(-1f, scroll(-200f, 1050f), 0f)
        assertEquals(1f, scroll(-50f, 1200f), 0f)
    }

    @Test
    fun `no zone, no auto-scroll`() {
        assertEquals(0f, DragMath.autoScroll(-50f, 50f, 0f, 1000f, 0f), 0f)
    }
}
