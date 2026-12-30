// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** Every write path of the plan's §4 table that step 5 covers, against real SQLite. */
@RunWith(AndroidJUnit4::class)
class TagRepositoryTest {
    private lateinit var db: AppFilerDatabase
    private lateinit var dao: TagDao
    private lateinit var repo: TagRepository

    private val a = AppKey("org.a", "org.a.Main")
    private val b = AppKey("org.b", "org.b.Main")
    private val c = AppKey("org.c", "org.c.Main")
    private val boom = AppKey("org.boom", "org.boom.Main")

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppFilerDatabase::class.java).build()
        dao = db.tagDao()
        repo = TagRepository(db)
    }

    @After
    fun close() = db.close()

    private fun valid(name: String) =
        TagName.validate(name, { it.codePointCount(0, it.length) }) as TagNameResult.Valid

    private fun create(name: String) = repo.createTag(valid(name)).first

    /** Everything in the two pair tables, for comparing whole states. */
    private data class State(val appTags: List<AppTagEntity>, val removed: List<AppTagRemovedEntity>)

    private fun state() = State(dao.getAllAppTags(), dao.getAllRemoved())

    private fun assertInvariant() {
        val assigned = dao.getAllAppTags().map { Triple(it.packageName, it.activityName, it.tagId) }.toSet()
        val removed = dao.getAllRemoved().map { Triple(it.packageName, it.activityName, it.tagId) }.toSet()
        assertEquals("a pair is in both tables", emptySet<Triple<String, String, Long>>(), assigned intersect removed)
    }

    private fun row(app: AppKey, tag: Long) = dao.getAppTag(app.packageName, app.activityName, tag)
    private fun removal(app: AppKey, tag: Long) = dao.getRemoved(app.packageName, app.activityName, tag)

    // Creating, renaming and deleting tags

    @Test
    fun createdTagsGoAtTheEndAndUndoDeletesThem() {
        val games = create("Games")
        val (work, undo) = repo.createTag(valid("Work"))
        assertEquals(listOf(games, work), dao.getTags().map { it.id })
        repo.undo(undo)
        assertNull(dao.getTag(work))
        assertEquals(listOf(games), dao.getTags().map { it.id })
    }

    @Test
    fun aDuplicateNameIsRefusedByTheDatabaseToo() {
        create("Games")
        assertThrows(SQLiteConstraintException::class.java) { create("GAMES") }
    }

    @Test
    fun renameAndUndoRestoreTheExactRow() {
        val id = create("bible study")
        val before = dao.getTag(id)
        val undo = repo.renameTag(id, valid("Bible study"))
        assertEquals("Bible study", dao.getTag(id)?.name)
        repo.undo(undo)
        assertEquals(before, dao.getTag(id))
    }

    @Test
    fun undoingATagDeleteBringsBackTheSameIdAssignmentsPositionsAndRemovalRecords() {
        val games = create("Games")
        val work = create("Work")
        repo.addTag(listOf(a, b, c), games)
        repo.removeTag(listOf(b), games)
        repo.addTag(listOf(a), work)
        val tagBefore = dao.getTag(games)
        val before = state()

        val undo = repo.deleteTag(games)
        assertNull(dao.getTag(games))
        assertTrue(dao.getAppsInTag(games).isEmpty())
        assertTrue(dao.getRemovedForTag(games).isEmpty())

        repo.undo(undo)
        assertEquals(tagBefore, dao.getTag(games))
        assertEquals(before, state())
        assertInvariant()
    }

    // Adding and removing a tag

    @Test
    fun addingAppendsWithSourceUserAndDeletesAnyRemovalRecord() {
        val games = create("Games")
        repo.addTag(listOf(a, b), games)
        repo.removeTag(listOf(a), games)
        assertTrue(removal(a, games) != null)

        repo.addTag(listOf(a), games)

        assertNull(removal(a, games))
        assertEquals(TagSource.USER, row(a, games)?.source)
        // Appended after b, at one past the highest position.
        assertEquals(listOf(b, a), dao.getAppsInTag(games).map { AppKey(it.packageName, it.activityName) })
        assertInvariant()
    }

    @Test
    fun addingATagAnAppAlreadyHasChangesNothing() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(a.packageName, a.activityName, games, 7, TagSource.RULE))
        val before = state()
        repo.addTag(listOf(a), games)
        assertEquals(before, state())
    }

    @Test
    fun removingWritesARemovalRecordOnlyWhenTheTagWasReallyThere() {
        val games = create("Games")
        repo.addTag(listOf(a), games)

        repo.removeTag(listOf(a, b), games)

        assertNull(row(a, games))
        assertTrue("a had the tag, so its removal is recorded", removal(a, games) != null)
        assertNull("b never had the tag, so nothing is recorded", removal(b, games))
        assertInvariant()
    }

    @Test
    fun removingFromARuleAssignmentRecordsTheRemovalToo() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(a.packageName, a.activityName, games, 0, TagSource.RULE))
        repo.removeTag(listOf(a), games)
        assertTrue(removal(a, games) != null)
    }

    @Test
    fun undoOfAnAddRestoresTheExactRowsIncludingARemovalRecord() {
        val games = create("Games")
        repo.addTag(listOf(a), games)
        repo.removeTag(listOf(a), games)
        val before = state()

        val undo = repo.addTag(listOf(a, b), games)
        repo.undo(undo)

        assertEquals(before, state())
    }

    @Test
    fun undoOfARemoveRestoresTheExactPositionAndSource() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(a.packageName, a.activityName, games, 3, TagSource.RULE))
        dao.insertAppTag(AppTagEntity(b.packageName, b.activityName, games, 9, TagSource.CATEGORY))
        val before = state()

        val undo = repo.removeTag(listOf(a, b), games)
        repo.undo(undo)

        assertEquals(before, state())
        assertEquals(TagSource.RULE, row(a, games)?.source)
        assertEquals(3, row(a, games)?.position)
    }

    // Multi-select is one transaction

    @Test
    fun multiSelectApplyWritesOneRowPerApp() {
        val games = create("Games")
        repo.addTag(listOf(a, b, c), games)
        assertEquals(3, dao.getAppsInTag(games).size)
        assertEquals(listOf(0, 1, 2), dao.getAppsInTag(games).map { it.position })
    }

    @Test
    fun multiSelectRemoveWritesOneRemovalRecordPerApp() {
        val games = create("Games")
        repo.addTag(listOf(a, b, c), games)
        repo.removeTag(listOf(a, b, c), games)
        assertTrue(dao.getAppsInTag(games).isEmpty())
        assertEquals(3, dao.getRemovedForTag(games).size)
    }

    @Test
    fun aMultiSelectApplyThatFailsPartWayChangesNothing() {
        val games = create("Games")
        repo.addTag(listOf(a), games)
        repo.removeTag(listOf(a), games)
        val before = state()
        // A trigger makes the third insert fail, after a and b were written.
        failWritesFor(boom, "app_tag", "INSERT")

        expectFailure { repo.addTag(listOf(a, b, boom, c), games) }

        assertEquals("a failed multi-select must leave no partial change", before, state())
    }

    @Test
    fun aMultiSelectRemoveThatFailsPartWayChangesNothing() {
        val games = create("Games")
        repo.addTag(listOf(a, b, boom, c), games)
        val before = state()
        failWritesFor(boom, "app_tag", "DELETE")

        expectFailure { repo.removeTag(listOf(a, b, boom, c), games) }

        assertEquals("a failed multi-select must leave no partial change", before, state())
    }

    // Reordering

    @Test
    fun movingATagRenumbersAndUndoRestoresTheOldPositions() {
        val games = create("Games")
        val work = create("Work")
        val chat = create("Chat")
        val before = dao.getTags()

        val undo = repo.moveTag(chat, Move.TOP)
        assertEquals(listOf(chat, games, work), dao.getTags().map { it.id })
        assertEquals(listOf(0, 1, 2), dao.getTags().map { it.position })

        repo.undo(undo)
        assertEquals(before, dao.getTags())
    }

    @Test
    fun movingAnAppSkipsHiddenAppsWhichKeepTheirPlace() {
        val games = create("Games")
        repo.addTag(listOf(a, b, c), games)
        val before = dao.getAppsInTag(games)

        // b is hidden (say, disabled): moving c up jumps over it, and b stays in the middle.
        val undo = repo.moveApp(games, c, Move.UP) { it != b }
        assertEquals(listOf(c, b, a), dao.getAppsInTag(games).map { AppKey(it.packageName, it.activityName) })

        repo.undo(undo)
        assertEquals(before, dao.getAppsInTag(games))
    }

    // The invariant under any sequence of operations

    @Test
    fun theInvariantHoldsAfterARandomSequenceOfOperations() {
        val random = Random(20261230)
        val apps = (0 until 6).map { AppKey("org.app$it", "org.app$it.Main") }
        val tags = mutableListOf(create("T0"), create("T1"), create("T2"))
        var lastUndo: UndoAction? = null
        var nextName = 3
        repeat(400) {
            val someApps = apps.shuffled(random).take(random.nextInt(1, apps.size + 1))
            lastUndo = when (random.nextInt(7)) {
                0, 1 -> repo.addTag(someApps, tags.random(random))
                2, 3 -> repo.removeTag(someApps, tags.random(random))
                4 -> lastUndo?.let { repo.undo(it); null }
                5 -> if (tags.size > 1) {
                    val tag = tags.random(random)
                    tags.remove(tag)
                    repo.deleteTag(tag)
                } else null
                else -> repo.createTag(valid("T${nextName++}")).let { (id, undo) -> tags += id; undo }
            }
            // Undoing a create or a delete changes which tags exist.
            tags.retainAll { dao.getTag(it) != null }
            dao.getTags().map { it.id }.filter { it !in tags }.forEach { tags += it }
            assertInvariant()
        }
    }

    // Drag to reorder (step 12): a drop is one move to an index, with one undo.

    @Test
    fun aDroppedAppMovesAmongVisibleAppsAndAHiddenOneKeepsItsSlot() {
        val games = create("Games")
        val hidden = AppKey("org.hidden", "org.hidden.Main")
        // Gaps and a rule-sourced row, to prove the undo restores them exactly.
        dao.insertAppTag(AppTagEntity(a.packageName, a.activityName, games, 0, TagSource.USER))
        dao.insertAppTag(AppTagEntity(hidden.packageName, hidden.activityName, games, 3, TagSource.RULE))
        dao.insertAppTag(AppTagEntity(b.packageName, b.activityName, games, 5, TagSource.USER))
        dao.insertAppTag(AppTagEntity(c.packageName, c.activityName, games, 9, TagSource.CATEGORY))
        val before = state()

        // Shown: a, b, c. Drop a at index 2, after c.
        val undo = repo.moveAppTo(games, a, 2) { it != hidden }
        assertEquals(listOf(b, hidden, c, a), dao.getAppsInTag(games).map { AppKey(it.packageName, it.activityName) })
        assertEquals(listOf(0, 1, 2, 3), dao.getAppsInTag(games).map { it.position })
        assertEquals(TagSource.RULE, row(hidden, games)?.source)

        repo.undo(undo)
        assertEquals(before, state())
    }

    @Test
    fun aDroppedTagMovesToItsIndexAndOneUndoPutsItBack() {
        val games = create("Games")
        val work = create("Work")
        val chat = create("Chat")
        val before = dao.getTags()

        val undo = repo.moveTagTo(chat, 0)
        assertEquals(listOf(chat, games, work), dao.getTags().map { it.id })

        repo.undo(undo)
        assertEquals(before, dao.getTags())
    }

    /** Installs a trigger that makes [operation] on [table] fail for [app]. */
    private fun failWritesFor(app: AppKey, table: String, operation: String) {
        val row = if (operation == "DELETE") "OLD" else "NEW"
        db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_${operation.lowercase()} BEFORE $operation ON $table " +
                "WHEN $row.package_name = '${app.packageName}' " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END",
        )
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            fail("expected the write to fail")
        } catch (expected: Exception) {
            // The trigger aborted the write.
        }
    }
}
