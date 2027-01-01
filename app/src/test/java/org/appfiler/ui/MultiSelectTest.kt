// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.ui.state.ToggleableState
import org.appfiler.apps.LaunchableApp
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.ChipState
import org.appfiler.data.SheetEdits
import org.appfiler.data.TagEntity
import org.appfiler.data.TagSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Multi-select on the JVM: what a selection's chips show after each tap, and
 * the selection rules. The writes behind each tap (decision A) are tested in
 * SheetEditsTest and, against a real database, in TagSheetTest.
 */
class MultiSelectTest {
    private val games = TagEntity(1, "Games", "games", 0)
    private val work = TagEntity(2, "Work", "work", 1)
    private val chat = TagEntity(3, "Chat", "chat", 2)
    private val tags = listOf(games, work, chat)

    private fun item(name: String) = AppListItem(LaunchableApp(AppKey("org.$name", "org.$name.Main"), name), emptyList())

    private val a = item("a")
    private val b = item("b")
    private val c = item("c")
    private val keys = listOf(a, b, c).map { it.app.key }

    private fun row(item: AppListItem, tag: TagEntity, position: Int) =
        AppTagEntity(item.app.key.packageName, item.app.key.activityName, tag.id, position, TagSource.USER)

    /** A sheet on a, b and c: all have Games, none has Work, only a has Chat. */
    private fun sheet() = SheetEdits.open(
        keys,
        listOf(row(a, games, 0), row(b, games, 1), row(c, games, 2), row(a, chat, 0)),
        emptyList(),
    )

    /** What each chip shows, in tag order, as TalkBack reads it. */
    private fun SheetEdits.shown(): List<ToggleableState> = chipsFor(tags, this).map { it.state.toggleableState() }

    private fun SheetEdits.chipOf(tag: TagEntity) = chipsFor(tags, this).single { it.tagId == tag.id }.state

    /** Taps [tag]'s chip [times] times and returns the chip shown after each tap. */
    private fun taps(tag: TagEntity, times: Int): List<ChipState> {
        var edits = sheet()
        return List(times) {
            edits = edits.tap(tag.id, tagMax = 10).first
            edits.chipOf(tag)
        }
    }

    @Test
    fun `a selection's chips open as on, off or mixed, in tag order`() {
        val chips = chipsFor(tags, sheet())
        assertEquals(listOf(games.id, work.id, chat.id), chips.map { it.tagId })
        assertEquals(listOf("Games", "Work", "Chat"), chips.map { it.name })
        assertEquals(listOf(ChipState.ON, ChipState.OFF, ChipState.MIXED), chips.map { it.state })
    }

    @Test
    fun `TalkBack reads on, off and mixed as checked, not checked and partially checked`() {
        assertEquals(
            listOf(ToggleableState.On, ToggleableState.Off, ToggleableState.Indeterminate),
            sheet().shown(),
        )
    }

    @Test
    fun `a chip every selected app has goes off, then on`() {
        assertEquals(listOf(ChipState.OFF, ChipState.ON, ChipState.OFF), taps(games, 3))
    }

    @Test
    fun `a chip no selected app has goes on, then off`() {
        assertEquals(listOf(ChipState.ON, ChipState.OFF, ChipState.ON), taps(work, 3))
    }

    @Test
    fun `a mixed chip goes on, off, back to mixed, and round again`() {
        assertEquals(
            listOf(ChipState.ON, ChipState.OFF, ChipState.MIXED, ChipState.ON, ChipState.OFF, ChipState.MIXED),
            taps(chat, 6),
        )
    }

    @Test
    fun `a tap on one chip changes no other chip`() {
        val after = sheet().tap(chat.id, tagMax = 10).first
        assertEquals(
            listOf(ToggleableState.On, ToggleableState.Off, ToggleableState.On),
            after.shown(),
        )
    }

    // The selection rules

    @Test
    fun `a tap toggles an app in and out of the selection`() {
        val one = toggleSelection(setOf(a.app.key), b.app.key)
        assertEquals(setOf(a.app.key, b.app.key), one)
        assertEquals(setOf(a.app.key), toggleSelection(one, b.app.key))
        assertEquals(emptySet<AppKey>(), toggleSelection(setOf(a.app.key), a.app.key))
    }

    @Test
    fun `select all adds the apps shown and keeps the ones already selected`() {
        val other = item("z").app.key
        assertEquals(setOf(other, a.app.key, b.app.key), selectAllShown(setOf(other), listOf(a, b)))
    }

    @Test
    fun `an app that leaves the list drops out of the selection`() {
        assertEquals(setOf(a.app.key), pruneSelection(setOf(a.app.key, b.app.key), listOf(a, c)))
    }

    @Test
    fun `not selecting stays not selecting`() {
        assertNull(pruneSelection(null, listOf(a, b, c)))
    }

    @Test
    fun `the sheet gets the selection in list order, so apps are appended alphabetically`() {
        val selected = linkedSetOf(c.app.key, a.app.key, item("gone").app.key)
        assertEquals(listOf(a.app.key, c.app.key), selectionInListOrder(selected, listOf(a, b, c)))
    }

    @Test
    fun `the hint shows with the first app and goes for good with the second`() {
        val first = setOf(a.app.key)
        assertEquals(true, selectionHintAfter(true, first))
        assertEquals(true, selectionHintAfter(true, emptySet()))
        val second = selectionHintAfter(true, setOf(a.app.key, b.app.key))
        assertEquals(false, second)
        assertEquals("not back after deselecting down to one", false, selectionHintAfter(second, first))
        assertEquals("not when not selecting", false, selectionHintAfter(true, null))
    }

    @Test
    fun `closing the selection's sheet ends multi-select only if a tag was changed`() {
        val selected = Selection(setOf(a.app.key, b.app.key), carriedTag = games.id)
        assertNull(selectionAfterSheet(selected, changed = true))
        assertEquals(selected, selectionAfterSheet(selected, changed = false))
    }

    // The carried tag

    /** The sheet of one app, a, which has Chat. */
    private fun oneApp() = SheetEdits.open(listOf(a.app.key), listOf(row(a, chat, 0)), emptyList())

    private fun SheetEdits.tapped(vararg taps: TagEntity) = taps.fold(this) { edits, tag -> edits.tap(tag.id, 10).first }

    private fun carried(edits: SheetEdits) = carriedFromSheet(tags, edits)

    @Test
    fun `exactly one added tag is carried, tapped or created`() {
        assertEquals(games, carried(oneApp().tapped(games)))
        assertEquals(work, carried(oneApp().withCreatedTag(work.id).tapped(work)))
    }

    @Test
    fun `no added tag, or two, carries nothing`() {
        assertNull(carried(oneApp()))
        assertNull(carried(oneApp().tapped(games, work)))
    }

    @Test
    fun `a tag turned off again isn't added, tapped or created`() {
        assertNull(carried(oneApp().tapped(games, games)))
        assertNull(carried(oneApp().withCreatedTag(work.id).tapped(work, work)))
        assertEquals("the other one is left", work, carried(oneApp().tapped(games, work, games)))
    }

    @Test
    fun `a tag the app already had isn't added by going off and on`() {
        assertNull(carried(oneApp().tapped(chat, chat)))
    }

    @Test
    fun `removing another tag makes no difference`() {
        assertEquals(games, carried(oneApp().tapped(chat, games)))
    }

    @Test
    fun `only selected apps that lack the tag get it, in list order`() {
        val selected = linkedSetOf(c.app.key, a.app.key, b.app.key)
        assertEquals(listOf(a.app.key, c.app.key), appsLackingTag(selected, listOf(a, b, c), tagged = listOf(b)))
        assertEquals("nothing to add: disabled", emptyList<AppKey>(), appsLackingTag(setOf(b.app.key), listOf(a, b, c), listOf(b)))
        assertEquals(emptyList<AppKey>(), appsLackingTag(emptySet(), listOf(a, b, c), listOf(b)))
    }

    @Test
    fun `a carried tag that disappears is dropped and the selection stays`() {
        val selection = Selection(setOf(a.app.key), games.id, hint = true)
        assertEquals(selection, selection.keptIn(listOf(a, b), tags))
        assertEquals(selection.copy(carriedTag = null), selection.keptIn(listOf(a, b), listOf(work)))
    }

    // Cancelling

    @Test
    fun `cancelling offers Undo from two apps`() {
        assertEquals(false, offersReselect(Selection(emptySet())))
        assertEquals(false, offersReselect(Selection(setOf(a.app.key))))
        assertEquals(true, offersReselect(Selection(setOf(a.app.key, b.app.key))))
    }

    @Test
    fun `a restored selection drops what's gone, and starts only with an app`() {
        val cancelled = Selection(setOf(a.app.key, b.app.key), games.id)
        assertEquals(cancelled, cancelled.restoredIn(listOf(a, b, c), tags))
        assertEquals("no hint again", Selection(setOf(a.app.key)), cancelled.restoredIn(listOf(a, c), listOf(work)))
        assertNull(cancelled.restoredIn(listOf(c), tags))
    }
}
