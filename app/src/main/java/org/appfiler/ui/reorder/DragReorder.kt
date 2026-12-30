// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui.reorder

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.appfiler.R

/*
 * Drag to reorder, built only from Compose foundation gestures: no library
 * (docs/DESIGN.md, "Interaction design").
 *
 * A drag starts only from a row's handle, so scrolling the list and tapping
 * or long-pressing a row work as before. While the finger is down, nothing is
 * written: the list shows a preview of the new order. Only a drag that ends
 * with the finger lifting is handed on, as one drop, so one drag is one write
 * and one undo. A drag that's interrupted (cancelled by the system, the
 * screen changing, or the list changing under it) changes nothing.
 */

/** One laid-out item of a list: its offset from the top of the list's content area, and its height, in pixels. */
data class ItemSpan(val offset: Int, val size: Int)

/** The arithmetic of dragging, in plain Kotlin so it's tested on the JVM. */
object DragMath {
    /**
     * The index where a dragged item belongs, given where its centre is.
     *
     * [others] are the laid-out items other than the dragged one, in order,
     * and [before] is how many other items come before the first of them
     * (scrolled off above). [centre] is the dragged item's centre, where the
     * finger has taken it. The dragged item itself needn't be laid out.
     *
     * The item goes after every other item whose centre is above its own.
     * Comparing centres works with rows of different heights (large fonts,
     * tags wrapping onto more lines): after a swap, the item has to move back
     * past the other item's new centre to swap again, so it never flickers
     * between two places.
     */
    fun target(others: List<ItemSpan>, before: Int, centre: Float): Int =
        before + others.count { it.offset + it.size / 2f < centre }

    /**
     * How fast the list scrolls by itself while an item is dragged, from -1
     * (towards the top, full speed) to 1 (towards the bottom). The item spans
     * [top] to [bottom]; the visible area spans [start] to [end]. Inside a
     * [zone] at either edge, the speed grows the closer the item gets, and
     * it's full once the item reaches the edge. Elsewhere it's 0.
     */
    fun autoScroll(top: Float, bottom: Float, start: Float, end: Float, zone: Float): Float {
        if (zone <= 0f) return 0f
        val intoTop = (start + zone - top) / zone
        val intoBottom = (bottom - (end - zone)) / zone
        return when {
            intoTop > 0f && intoTop >= intoBottom -> -intoTop.coerceAtMost(1f)
            intoBottom > 0f -> intoBottom.coerceAtMost(1f)
            else -> 0f
        }
    }
}

/** Where the list starts scrolling by itself, from each edge of the visible area. */
private val EdgeZone = 64.dp

/** How fast it scrolls at most, per second. */
private val MaxScrollSpeed = 1200.dp

/** The longest time one auto-scroll step covers, in seconds. */
private const val MaxStepSeconds = 0.033f

/**
 * The state of one reorderable [LazyListState]'s drags. [K] identifies an
 * item to the caller; [lazyKey] gives the key the item has in the LazyColumn.
 * Use [rememberDragReorderState].
 */
@Stable
class DragReorderState<K : Any> internal constructor(
    private val list: LazyListState,
    private val lazyKey: (K) -> Any,
) {
    /** The item being dragged, or null. */
    var dragged: K? by mutableStateOf(null)
        private set

    /** The order shown while a drag lasts, and after a drop until the stored order arrives. */
    private var preview: List<K>? by mutableStateOf(null)

    /** The order when the drag began. A drop is checked against it, and a change to it cancels the drag. */
    private var startOrder: List<K>? by mutableStateOf(null)

    /** Dropped, and waiting for the new order to arrive, so the row doesn't flick back for a frame. */
    private var settling by mutableStateOf(false)

    /** The latest order from the caller. */
    private var base: List<K> = emptyList()

    /** Counts resets, so a late answer about an old drop is ignored. */
    private var generation = 0

    private var startTop = 0f
    private var draggedSize = 0
    private var grabY = 0f
    private var fingerY by mutableFloatStateOf(0f)

    internal var onDrop: (key: K, expected: List<K>, to: Int, done: (Boolean) -> Unit) -> Unit = { _, _, _, done -> done(false) }

    /** True while an item is dragged, or a dropped order is on its way. */
    val active: Boolean get() = dragged != null || settling

    /** The order to show: [base] itself, or the drag's preview while it lasts. */
    fun order(base: List<K>): List<K> = preview?.takeIf { active && base == startOrder } ?: base

    /** A new order from the caller. If it changes while a drag lasts or settles, the drag is dropped unwritten. */
    internal fun onBase(order: List<K>) {
        base = order
        if (active && order != startOrder) reset()
    }

    /** Where the finger puts the dragged item's top, in the list's item offsets. */
    private val targetTop: Float get() = startTop + fingerY - grabY

    private fun info(key: K): LazyListItemInfo? {
        val lazy = lazyKey(key)
        return list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == lazy }
    }

    /** The finger, at [y] on the screen, has picked up [key]'s handle. Returns false if it can't be dragged now. */
    internal fun start(key: K, y: Float): Boolean {
        if (active || key !in base) return false
        val item = info(key) ?: return false
        startOrder = base
        preview = base
        startTop = item.offset.toFloat()
        draggedSize = item.size
        grabY = y
        fingerY = y
        dragged = key
        return true
    }

    /** The finger is now at [y] on the screen. */
    internal fun drag(y: Float) {
        if (dragged == null) return
        fingerY = y
        update()
    }

    /**
     * Moves the dragged item in the preview to where the finger has taken it.
     * Also run after each auto-scroll step. It works from the other rows, so
     * it still works if the dragged row isn't laid out for a moment.
     */
    internal fun update() {
        val key = dragged ?: return
        val order = preview ?: return
        val indices = HashMap<Any, Int>(order.size * 2)
        order.forEachIndexed { i, k -> indices[lazyKey(k)] = i }
        val from = indices.getValue(lazyKey(key))
        val shown = list.layoutInfo.visibleItemsInfo.filter { it.key in indices }
        shown.firstOrNull { it.key == lazyKey(key) }?.let { draggedSize = it.size }
        val others = shown.filter { indices[it.key] != from }
        if (others.isEmpty()) return
        // Until the layout has caught up with the last change, its places
        // don't match the preview: wait for it. The others must be in the
        // preview's order, with nothing between them but the dragged item.
        val places = others.map { indices.getValue(it.key) }
        val inStep = places.zipWithNext().all { (a, b) -> b == a + 1 || (b == a + 2 && from == a + 1) }
        if (!inStep) return
        val before = places.first().let { if (from < it) it - 1 else it }
        val to = DragMath.target(others.map { ItemSpan(it.offset, it.size) }, before, targetTop + draggedSize / 2f)
        if (to == from) return
        // The list keeps its first visible item in place by key. If that's one
        // of the items swapping, it would scroll along with it, so this swap
        // keeps the scroll position by index instead.
        val firstShown = list.layoutInfo.visibleItemsInfo.firstOrNull()?.key?.let(indices::get)
        if (firstShown != null && firstShown in minOf(from, to)..maxOf(from, to)) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        preview = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** How far to shift [key]'s row from its laid-out place: only the dragged one moves, with the finger. */
    fun translation(key: K): Float {
        if (key != dragged) return 0f
        val item = info(key) ?: return 0f
        return targetTop - item.offset
    }

    /** The auto-scroll speed for where the dragged item is now, from -1 to 1. */
    internal fun autoScroll(zone: Float): Float {
        if (dragged == null) return 0f
        val layout = list.layoutInfo
        // Offset 0 is just under the content padding (the top bar); the end
        // is just above the bottom padding.
        val end = (layout.viewportEndOffset - layout.afterContentPadding).toFloat()
        return DragMath.autoScroll(targetTop, targetTop + draggedSize, 0f, end, zone)
    }

    /** The finger lifted: hand the new order on, if it differs, as one drop. */
    internal fun drop() {
        val key = dragged ?: return
        val order = preview
        val start = startOrder
        val to = order?.indexOf(key) ?: -1
        if (order == null || start == null || to < 0 || order == start) {
            reset()
            return
        }
        dragged = null
        settling = true
        val token = ++generation
        onDrop(key, start, to) { moved -> if (!moved && token == generation) reset() }
    }

    /** The drag was interrupted: nothing is written, and the list shows the stored order again. */
    internal fun cancel() {
        if (dragged != null) reset()
    }

    internal fun reset() {
        generation++
        dragged = null
        preview = null
        startOrder = null
        settling = false
    }
}

/**
 * Drag-to-reorder for the items of [list]. [order] is the stored order, as
 * the caller's keys; show [DragReorderState.order] of it instead. [onDrop] is
 * called once per drag that moved something: [K] to index `to`, checked
 * against `expected`, the order when the drag began. It must call `done`
 * with whether anything moved.
 */
@Composable
fun <K : Any> rememberDragReorderState(
    list: LazyListState,
    order: List<K>,
    lazyKey: (K) -> Any,
    onDrop: (key: K, expected: List<K>, to: Int, done: (Boolean) -> Unit) -> Unit,
): DragReorderState<K> {
    val state = remember(list) { DragReorderState(list, lazyKey) }
    SideEffect {
        state.onDrop = onDrop
        state.onBase(order)
    }
    DisposableEffect(state) { onDispose { state.reset() } }

    val density = LocalDensity.current
    val dragging = state.dragged != null
    LaunchedEffect(state, dragging) {
        if (!dragging) return@LaunchedEffect
        val zone = with(density) { EdgeZone.toPx() }
        val speed = with(density) { MaxScrollSpeed.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // A slow frame doesn't make one big jump: at most two frames' worth.
            val seconds = ((now - last) / 1_000_000_000f).coerceAtMost(MaxStepSeconds)
            val step = state.autoScroll(zone) * speed * seconds
            last = now
            if (step != 0f) {
                try {
                    list.scrollBy(step)
                } catch (e: CancellationException) {
                    // Another scroll took over this step; carry on unless this loop itself is ending.
                    ensureActive()
                }
            }
            // Every frame, not only after a step: the finger may be still
            // while the list settles, and the dragged row has to catch up.
            state.update()
        }
    }
    return state
}

/**
 * For the root of each item of a reorderable list, called in [scope], the
 * item's scope: the dragged row follows the finger, raised above the others
 * on a [raised] background; while a drag lasts, the others slide into their
 * new places.
 */
fun <K : Any> Modifier.reorderableItem(scope: LazyItemScope, state: DragReorderState<K>, key: K, raised: Color): Modifier {
    val dragging = state.dragged == key
    val slide = if (state.active) {
        with(scope) {
            Modifier.animateItem(
                fadeInSpec = null,
                fadeOutSpec = null,
                // The dragged row's place is set by the finger, not animated.
                placementSpec = if (dragging) null else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntOffset.VisibilityThreshold),
            )
        }
    } else {
        Modifier
    }
    return this
        .then(slide)
        .zIndex(if (dragging) 1f else 0f)
        .graphicsLayer {
            translationY = state.translation(key)
            shadowElevation = if (dragging) RaisedElevation.toPx() else 0f
        }
        .then(if (dragging) Modifier.background(raised) else Modifier)
}

/** How high the dragged row is raised. */
private val RaisedElevation = 6.dp

/** Holds a handle's layout coordinates, to place the finger on the screen however the row has moved. */
private class HandlePlace {
    var coordinates: LayoutCoordinates? = null

    fun screenY(position: Offset): Float? = coordinates?.takeIf { it.isAttached }?.localToRoot(position)?.y
}

/**
 * A drag handle for [key]'s row: a 48dp target. Dragging starts here only,
 * once the finger has moved past the touch slop. TalkBack reads [label] and
 * offers [actions], the same moves as the row, since a screen reader user
 * reorders with those rather than by dragging.
 */
@Composable
fun <K : Any> DragHandle(
    state: DragReorderState<K>,
    key: K,
    label: String,
    actions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
) {
    val place = remember { HandlePlace() }
    // While its row is dragged, the list keeps the row composed even if its
    // place is scrolled out of view for a moment, so the drag isn't cut off.
    val pinnable = LocalPinnableContainer.current
    val dragging = state.dragged == key
    DisposableEffect(pinnable, dragging) {
        val pin = if (dragging) pinnable?.pin() else null
        onDispose { pin?.release() }
    }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .onGloballyPositioned { place.coordinates = it }
            .pointerInput(state, key) { dragFromHandle(state, key, place) }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (actions.isNotEmpty()) customActions = actions
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_drag_handle),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The handle's gesture. The finger's position is taken on the screen, not
 * within the handle, because the handle moves with the row under the finger.
 * Only a drag that ends with the finger lifting is dropped; any other end
 * (the system cancelling it, the row leaving the screen) cancels it.
 */
private suspend fun <K : Any> PointerInputScope.dragFromHandle(state: DragReorderState<K>, key: K, place: HandlePlace) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // The handle's touches are its own: never a tap or long-press on the row.
        down.consume()
        val slop = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            ?: return@awaitEachGesture
        val startY = place.screenY(down.position) ?: return@awaitEachGesture
        if (!state.start(key, startY)) return@awaitEachGesture
        var lifted = false
        try {
            place.screenY(slop.position)?.let(state::drag)
            lifted = verticalDrag(slop.id) { change ->
                place.screenY(change.position)?.let(state::drag)
                change.consume()
            }
        } finally {
            if (lifted) state.drop() else state.cancel()
        }
    }
}
