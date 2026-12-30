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

    @Test
    fun `hidden items at either end stay there, and the visible first and last can't pass them`() {
        // x and y are hidden, at the very top and bottom of the tag.
        val list = listOf("x", "a", "b", "y")
        val visible = { s: String -> s != "x" && s != "y" }
        assertEquals(listOf("x", "b", "a", "y"), Positions.move(list, "b", Move.TOP, visible))
        assertEquals(listOf("x", "b", "a", "y"), Positions.move(list, "a", Move.BOTTOM, visible))
        assertSame(list, Positions.move(list, "a", Move.UP, visible))
        assertSame(list, Positions.move(list, "b", Move.DOWN, visible))
    }

    // The moves a menu offers (step 11)

    @Test
    fun `the first item offers only down and to bottom`() {
        assertEquals(listOf(Move.DOWN, Move.BOTTOM), Positions.available(0, 5))
    }

    @Test
    fun `the last item offers only up and to top`() {
        assertEquals(listOf(Move.UP, Move.TOP), Positions.available(4, 5))
    }

    @Test
    fun `an item in the middle offers all four, in menu order`() {
        assertEquals(listOf(Move.UP, Move.DOWN, Move.TOP, Move.BOTTOM), Positions.available(2, 5))
    }

    @Test
    fun `a single item offers no move, and an item not in the list neither`() {
        assertEquals(emptyList<Move>(), Positions.available(0, 1))
        assertEquals(emptyList<Move>(), Positions.available(-1, 5))
        assertEquals(emptyList<Move>(), Positions.available(5, 5))
    }

    @Test
    fun `with two items, each offers the two moves toward the other`() {
        assertEquals(listOf(Move.DOWN, Move.BOTTOM), Positions.available(0, 2))
        assertEquals(listOf(Move.UP, Move.TOP), Positions.available(1, 2))
    }

    @Test
    fun `every move a menu offers changes the order, and every move it leaves out doesn't, hidden items included`() {
        val visible = { s: String -> s != "b" && s != "d" }
        val shown = abcde.filter(visible)
        shown.forEachIndexed { index, item ->
            val offered = Positions.available(index, shown.size)
            Move.entries.forEach { move ->
                val moved = Positions.move(abcde, item, move, visible)
                assertEquals("$item, $move", move in offered, moved != abcde)
                assertEquals("hidden items keep their slots", listOf("b", "d"), listOf(moved[1], moved[3]))
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a hidden item can't be moved`() {
        Positions.move(abcde, "b", Move.UP) { it != "b" }
    }
}
