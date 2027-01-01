// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where names break and how many columns fit, with every letter 7dp wide. */
class WidgetShapeTest {
    private fun lines(name: String, width: Int = 70) =
        nameLines(name, width.toFloat()) { it.length * 7f }.let { listOf(it.first, it.second) }

    @Test
    fun `a name that fits stays on one line`() {
        assertEquals(listOf("Camera", ""), lines("Camera"))
        assertEquals("exactly ten letters", listOf("Play Store", ""), lines("Play Store"))
    }

    @Test
    fun `a longer name breaks at a space, as late as possible`() {
        assertEquals(listOf("Simple", "Calendar"), lines("Simple Calendar"))
        assertEquals(listOf("My own old", "notes"), lines("My own old notes"))
        assertEquals("the rest is cut by its view", listOf("Simple", "Calendar Pro Extra"), lines("Simple Calendar Pro Extra"))
    }

    @Test
    fun `a word is never broken, and a hyphen is no place to break`() {
        assertEquals(listOf("Extraordinarily", ""), lines("Extraordinarily"))
        assertEquals(listOf("Extraordinarily", "Long"), lines("Extraordinarily Long"))
        assertEquals(listOf("F-Droid-Basic", ""), lines("F-Droid-Basic"))
        assertEquals("spaces that ask not to be broken", listOf("My\u00A0calendars", ""), lines("My\u00A0calendars"))
    }

    @Test
    fun `odd spaces are no lines of their own`() {
        assertEquals(listOf("Simple", "Calendar"), lines("  Simple   Calendar "))
        assertEquals(listOf("", ""), lines("  "))
    }

    @Test
    fun `columns are wide enough for a long name, even if that means one fewer`() {
        assertEquals("the Pixel's full width, text at 1.15", 4, appColumns(333f, 70.5f))
        assertEquals("three cells", 3, appColumns(244f, 70.5f))
        assertEquals("text twice as large", 2, appColumns(333f, 126f))
        assertEquals("small text: the icon decides", 5, appColumns(333f, 40f))
        assertEquals("one cell", 1, appColumns(60f, 70f))
        assertEquals("a tablet: no more than there are layouts for", 8, appColumns(1200f, 70f))
    }

    @Test
    fun `the tag column is 84dp, or 30 percent of a wide widget, or not there`() {
        val favorites = 58f
        assertNull(tagColumnWidth(159f, favorites))
        assertEquals(84f, tagColumnWidth(160f, favorites)!!, 0.01f)
        assertEquals(84f, tagColumnWidth(279f, favorites)!!, 0.01f)
        assertEquals(84f, tagColumnWidth(280f, favorites)!!, 0.01f)
        assertEquals(102.3f, tagColumnWidth(341f, favorites)!!, 0.01f)
    }

    @Test
    fun `larger text widens the tag column, but leaves a column of apps and most of the width`() {
        assertEquals("as much as Favorites needs", 99f, tagColumnWidth(252f, 85f)!!, 0.01f)
        assertEquals("at most 45 percent", 113.4f, tagColumnWidth(252f, 160f)!!, 0.01f)
        assertEquals("one column of apps stays", 84f, tagColumnWidth(160f, 160f)!!, 0.01f)
    }
}
