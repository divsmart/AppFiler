// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PositionsTest {
    private val abcde = listOf("a", "b", "c", "d", "e")

    @Test
    fun `append starts at 0 and goes one past the highest, even with gaps`() {
        assertEquals(0, Positions.append(null))
        assertEquals(8, Positions.append(7))
    }

    @Test
    fun `move up, down, to top and to bottom`() {
        assertEquals(listOf("a", "c", "b", "d", "e"), Positions.move(abcde, "c", Move.UP))
        assertEquals(listOf("a", "b", "d", "c", "e"), Positions.move(abcde, "c", Move.DOWN))
        assertEquals(listOf("c", "a", "b", "d", "e"), Positions.move(abcde, "c", Move.TOP))
        assertEquals(listOf("a", "b", "d", "e", "c"), Positions.move(abcde, "c", Move.BOTTOM))
    }

    @Test
    fun `moving past either end changes nothing`() {
        assertSame(abcde, Positions.move(abcde, "a", Move.UP))
        assertSame(abcde, Positions.move(abcde, "a", Move.TOP))
        assertSame(abcde, Positions.move(abcde, "e", Move.DOWN))
        assertSame(abcde, Positions.move(abcde, "e", Move.BOTTOM))
    }

    @Test
    fun `a single item stays where it is`() {
        val one = listOf("a")
        Move.entries.forEach { assertSame(one, Positions.move(one, "a", it)) }
    }

    @Test
    fun `hidden items keep their exact slot when visible ones move around them`() {
        // b and d are hidden (say, disabled apps). Moving c up jumps over b,
        // and b stays in slot 1, d in slot 3.
        val hidden = setOf("b", "d")
        val visible = { s: String -> s !in hidden }
        assertEquals(listOf("c", "b", "a", "d", "e"), Positions.move(abcde, "c", Move.UP, visible))
        assertEquals(listOf("a", "b", "e", "d", "c"), Positions.move(abcde, "c", Move.DOWN, visible))
        assertEquals(listOf("e", "b", "a", "d", "c"), Positions.move(abcde, "e", Move.TOP, visible))
        assertEquals(listOf("c", "b", "e", "d", "a"), Positions.move(abcde, "a", Move.BOTTOM, visible))
    }

    @Test
    fun `moveTo places an item at any visible index`() {
        assertEquals(listOf("b", "c", "d", "a", "e"), Positions.moveTo(abcde, "a", 3))
        assertEquals(listOf("a", "e", "b", "c", "d"), Positions.moveTo(abcde, "e", 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a hidden item can't be moved`() {
        Positions.move(abcde, "b", Move.UP) { it != "b" }
    }
}
