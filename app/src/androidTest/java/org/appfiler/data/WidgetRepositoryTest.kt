// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The widgets' settings, against Android's real SQLite, in memory. */
@RunWith(AndroidJUnit4::class)
class WidgetRepositoryTest {
    private lateinit var db: AppFilerDatabase
    private lateinit var widgets: WidgetRepository
    private var games = 0L
    private var work = 0L

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppFilerDatabase::class.java).build()
        widgets = WidgetRepository(db)
        games = db.tagDao().insertTag(TagEntity(name = "Games", nameKey = "games", position = 1))
        work = db.tagDao().insertTag(TagEntity(name = "Work", nameKey = "work", position = 0))
    }

    @After
    fun close() = db.close()

    @Test
    fun eachWidgetHasItsOwnTags() {
        assertNull("not set up", widgets.load(1))
        assertTrue(widgets.setTags(1, setOf(games)))
        assertTrue(widgets.setTags(2, setOf(work)))
        assertEquals(setOf(games), widgets.load(1)?.tagIds)
        assertEquals(setOf(work), widgets.load(2)?.tagIds)
        assertEquals("tags come in their own order", listOf("Work", "Games"), widgets.load(1)?.tags?.map { it.name })
    }

    @Test
    fun changingTheTagKeepsTheOtherSettings() {
        val settings = WidgetEntity(1, games, WidgetTextSize.LARGE, showNames = false)
        widgets.setTags(1, setOf(games))
        db.widgetDao().putWidget(settings)
        assertEquals("changing a widget keeps its tags", setOf(games), widgets.load(1)?.tagIds)
        widgets.setTags(1, setOf(work))
        assertEquals(settings, widgets.load(1)?.widget)
        assertEquals(setOf(work), widgets.load(1)?.tagIds)
    }

    @Test
    fun savingChangesOnlyThatWidgetAndKeepsTheTagItShows() {
        widgets.setTags(1, setOf(games, work))
        widgets.setTags(2, setOf(games, work))
        widgets.selectTag(1, games)
        val other = widgets.load(2)
        assertTrue(widgets.setTags(1, setOf(games)) { it.copy(textSize = WidgetTextSize.LARGE, showNames = false, showTagName = false) })
        assertEquals(WidgetEntity(1, games, WidgetTextSize.LARGE, showNames = false, showTagName = false), widgets.load(1)?.widget)
        assertEquals(setOf(games), widgets.load(1)?.tagIds)
        assertEquals(other, widgets.load(2))
    }

    @Test
    fun eachWidgetRemembersTheTagTappedInIt() {
        widgets.setTags(1, setOf(games, work))
        widgets.setTags(2, setOf(games, work))
        fun shown(id: Int) = widgets.load(id)?.shownTag?.name
        assertEquals("at first, the first", "Work", shown(1))
        assertTrue("it shows already, but only as the first", widgets.selectTag(1, work))
        assertEquals("so it's saved", work, widgets.load(1)?.widget?.selectedTagId)
        assertTrue(widgets.selectTag(1, games))
        assertFalse(widgets.selectTag(1, games))
        assertEquals("Games", shown(1))
        assertEquals("the other one is as it was", "Work", shown(2))
        db.tagDao().deleteTag(games)
        assertEquals("the first again, once it's deleted", "Work", shown(1))
        assertTrue("and tapping that one saves it too", widgets.selectTag(1, work))
        assertEquals(work, widgets.load(1)?.widget?.selectedTagId)
    }

    @Test
    fun aTagThatIsNotTheWidgetsCannotBeSelected() {
        widgets.setTags(1, setOf(work))
        assertFalse(widgets.selectTag(1, games))
        assertFalse(widgets.selectTag(1, 999))
        assertFalse("no such widget", widgets.selectTag(3, work))
        assertNull(widgets.load(1)?.widget?.selectedTagId)
        assertNull(widgets.load(3))
    }

    @Test
    fun aTagThatHasGoneIsNotSaved() {
        db.tagDao().deleteTag(games)
        assertFalse(widgets.setTags(1, setOf(games)))
        assertNull(widgets.load(1))
    }

    @Test
    fun aRemovedWidgetAndADeletedTagLeaveNothingBehind() {
        widgets.setTags(1, setOf(games))
        widgets.setTags(2, setOf(games))
        widgets.delete(listOf(1))
        assertNull(widgets.load(1))
        assertTrue(db.widgetDao().getTagIds(1).isEmpty())
        db.tagDao().deleteTag(games)
        assertEquals("the widget stays, without a tag", emptySet<Long>(), widgets.load(2)?.tagIds)
        assertEquals("its removal touched no tag", listOf(work), db.tagDao().getTags().map { it.id })
    }

    @Test
    fun anUnknownTextSizeIsAnError() {
        db.openHelper.writableDatabase.execSQL("INSERT INTO widget VALUES (1, NULL, 'huge', 1, 1)")
        assertThrows(IllegalArgumentException::class.java) { widgets.load(1) }
    }
}
