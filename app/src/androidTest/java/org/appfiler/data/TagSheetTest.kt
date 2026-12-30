// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Decision A against a real database: the sheet's taps, and its one undo. */
@RunWith(AndroidJUnit4::class)
class TagSheetTest {
    private lateinit var db: AppFilerDatabase
    private lateinit var dao: TagDao
    private lateinit var repo: TagRepository

    private val a = AppKey("org.a", "org.a.Main")
    private val b = AppKey("org.b", "org.b.Main")
    private val c = AppKey("org.c", "org.c.Main")
    private val other = AppKey("org.other", "org.other.Main")

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppFilerDatabase::class.java).build()
        dao = db.tagDao()
        repo = TagRepository(db)
    }

    @After
    fun close() = db.close()

    private fun valid(name: String) = TagName.validate(name, { it.length }) as TagNameResult.Valid

    private fun create(name: String) = repo.createTag(valid(name)).first

    private data class State(val appTags: List<AppTagEntity>, val removed: List<AppTagRemovedEntity>)

    private fun state() = State(dao.getAllAppTags(), dao.getAllRemoved())

    private fun seed(app: AppKey, tag: Long, position: Int, source: TagSource = TagSource.USER) =
        dao.insertAppTag(AppTagEntity(app.packageName, app.activityName, tag, position, source))

    private fun seedRemoval(app: AppKey, tag: Long) =
        dao.insertRemoved(AppTagRemovedEntity(app.packageName, app.activityName, tag))

    private fun SheetEdits.tapTimes(tag: Long, times: Int): SheetEdits {
        var sheet = this
        repeat(times) { sheet = repo.tapInSheet(sheet, tag) }
        return sheet
    }

    @Test
    fun oneAppOffOnOffLeavesNoRemovalRecord() {
        val games = create("Games")
        val before = state()
        repo.openSheet(listOf(a)).tapTimes(games, 2) // off -> on -> off
        assertEquals(before, state())
        assertNull(dao.getRemoved(a.packageName, a.activityName, games))
    }

    @Test
    fun oneAppOffOnOffKeepsARemovalRecordFromBeforeTheSheet() {
        val games = create("Games")
        seedRemoval(a, games)
        val before = state()
        repo.openSheet(listOf(a)).tapTimes(games, 2) // off -> on -> off
        assertEquals(before, state())
    }

    @Test
    fun oneAppOnOffOnKeepsItsPositionAndItsRuleSource() {
        val games = create("Games")
        seed(other, games, 0)
        seed(a, games, 1, TagSource.RULE)
        seed(b, games, 2)
        val before = state()

        val afterOff = repo.openSheet(listOf(a)).tapTimes(games, 1)
        // Off in the middle: a removal record, and a gap at 1.
        assertEquals(AppTagRemovedEntity(a.packageName, a.activityName, games), dao.getRemoved(a.packageName, a.activityName, games))
        afterOff.tapTimes(games, 1)

        assertEquals(before, state())
        assertEquals(TagSource.RULE, dao.getAppTag(a.packageName, a.activityName, games)?.source)
    }

    @Test
    fun aSelectionMixedOnOffMixedLeavesEveryRowExactlyAsBefore() {
        val games = create("Games")
        seed(other, games, 0)
        seed(a, games, 4, TagSource.CATEGORY) // on
        // b: off, no record
        seedRemoval(c, games) // off, with a removal record
        val before = state()

        val sheet = repo.openSheet(listOf(a, b, c))
        assertEquals(ChipState.MIXED, sheet.chip(games))
        val back = sheet.tapTimes(games, 3)

        assertEquals(ChipState.MIXED, back.chip(games))
        assertEquals(before, state())
    }

    @Test
    fun aSelectionOnOffOnPutsEveryAppBackAtItsOwnPosition() {
        val games = create("Games")
        seed(a, games, 0)
        seed(other, games, 1)
        seed(b, games, 2)
        seed(c, games, 5, TagSource.RULE)
        val before = state()

        repo.openSheet(listOf(a, b, c)).tapTimes(games, 2)

        assertEquals(before, state())
        val positions = dao.getAppsInTag(games).map { it.position }
        assertEquals("no position is shared by two apps", positions.distinct(), positions)
    }

    @Test
    fun undoingTheSheetRestoresTheOpeningStateAndDeletesTagsCreatedInIt() {
        val games = create("Games")
        val chat = create("Chat")
        seed(a, games, 0)
        seedRemoval(b, chat)
        val before = state()
        val tagsBefore = dao.getTags()

        var sheet = repo.openSheet(listOf(a, b))
        sheet = repo.tapInSheet(sheet, games) // mixed -> on: b gets Games
        sheet = repo.tapInSheet(sheet, chat) // off -> on: both get Chat, b's removal record goes
        val (work, afterCreate) = repo.createTagInSheet(sheet, valid("Work"))
        sheet = afterCreate
        assertEquals(2, dao.getAppsInTag(work).size)

        repo.undo(sheet.undo())

        assertEquals(before, state())
        assertEquals(tagsBefore, dao.getTags())
        assertNull(dao.getTag(work))
    }
}
