// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

/** A move the user asks for, by drag (step 12) or by menu (step 11). */
enum class Move { UP, DOWN, TOP, BOTTOM }

/**
 * Ordering rules for tags and for apps within a tag. Plain Kotlin, so it's
 * unit-tested on the JVM.
 *
 * Positions are only an order. Adding appends; removing leaves a gap; only a
 * reorder renumbers, and then the whole list is renumbered from 0.
 */
object Positions {
    /** The position for something added at the end. */
    fun append(existingMax: Int?): Int = if (existingMax == null) 0 else existingMax + 1

    /**
     * Moves [item] among the visible items of [order] (the full list, in
     * position order). Hidden items, such as a disabled app, keep their exact
     * slot in the list, so they come back where they were. Returns the new
     * full order, or [order] itself if nothing moves.
     */
    fun <T> move(order: List<T>, item: T, move: Move, isVisible: (T) -> Boolean = { true }): List<T> {
        val visible = order.filter(isVisible)
        val from = visible.indexOf(item)
        require(from >= 0) { "The item to move must be visible and in the list" }
        val to = when (move) {
            Move.UP -> (from - 1).coerceAtLeast(0)
            Move.DOWN -> (from + 1).coerceAtMost(visible.lastIndex)
            Move.TOP -> 0
            Move.BOTTOM -> visible.lastIndex
        }
        return moveTo(order, item, to, isVisible)
    }

    /**
     * The moves a menu offers for the item at [index] of [size] visible items,
     * in menu order: none that would do nothing. The first item can't go up,
     * the last can't go down, and a single item can't move at all.
     */
    fun available(index: Int, size: Int): List<Move> {
        if (index !in 0 until size) return emptyList()
        return listOfNotNull(
            Move.UP.takeIf { index > 0 },
            Move.DOWN.takeIf { index < size - 1 },
            Move.TOP.takeIf { index > 0 },
            Move.BOTTOM.takeIf { index < size - 1 },
        )
    }

    /** Moves [item] to index [to] among the visible items: the general case behind [move] and dragging. */
    fun <T> moveTo(order: List<T>, item: T, to: Int, isVisible: (T) -> Boolean = { true }): List<T> {
        val visible = order.filter(isVisible).toMutableList()
        val from = visible.indexOf(item)
        require(from >= 0) { "The item to move must be visible and in the list" }
        require(to in visible.indices) { "Target index $to is outside the visible items" }
        if (from == to) return order
        visible.removeAt(from)
        visible.add(to, item)
        // Refill the slots the visible items used, in their new order. Hidden
        // items stay in their own slots.
        val reordered = visible.iterator()
        return order.map { if (isVisible(it)) reordered.next() else it }
    }
}
