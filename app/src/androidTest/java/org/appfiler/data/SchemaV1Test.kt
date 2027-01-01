// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.tags.TagName
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Schema version 1 against Android's real SQLite, in memory. */
@RunWith(AndroidJUnit4::class)
class SchemaV1Test {
    private lateinit var db: AppFilerDatabase
    private lateinit var dao: TagDao

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppFilerDatabase::class.java).build()
        dao = db.tagDao()
    }

    @After
    fun close() = db.close()

    private fun tag(name: String, position: Int = 0) =
        TagEntity(name = TagName.normalize(name), nameKey = TagName.key(name), position = position)

    private fun appTag(tagId: Long, pkg: String = "org.example", position: Int = 0, source: TagSource = TagSource.USER) =
        AppTagEntity(pkg, "$pkg.Main", tagId, position, source)

    @Test
    fun createRenameAndDeleteATag() {
        val id = dao.insertTag(tag("Games"))
        assertEquals("Games", dao.getTag(id)?.name)

        dao.updateTag(tag("Play").copy(id = id))
        assertEquals("Play", dao.getTag(id)?.name)
        assertEquals("play", dao.getTag(id)?.nameKey)

        assertEquals(1, dao.deleteTag(id))
        assertNull(dao.getTag(id))
    }

    @Test
    fun aCaseOnlyRenameKeepsTheSameKeyAndIsAllowed() {
        val id = dao.insertTag(tag("bible study"))
        dao.updateTag(tag("Bible study").copy(id = id))
        assertEquals("Bible study", dao.getTag(id)?.name)
    }

    @Test
    fun tagIdsAreNeverReused() {
        val first = dao.insertTag(tag("Games"))
        dao.deleteTag(first)
        val second = dao.insertTag(tag("Work"))
        assertTrue("AUTOINCREMENT must not reuse $first", second > first)
    }

    @Test
    fun nameKeysAreUniqueIgnoringCase() {
        dao.insertTag(tag("Games"))
        assertThrows(SQLiteConstraintException::class.java) { dao.insertTag(tag("GAMES")) }
    }

    @Test
    fun nameKeysAreUniqueIgnoringCaseOutsideAscii() {
        dao.insertTag(tag("\u00C9glise"))
        assertThrows(SQLiteConstraintException::class.java) { dao.insertTag(tag("\u00E9glise")) }
        // The same letter written as e plus a combining accent is the same name too.
        assertThrows(SQLiteConstraintException::class.java) { dao.insertTag(tag("e\u0301glise")) }
    }

    @Test
    fun anAppCanCarrySeveralTags() {
        val ids = listOf("Chat", "Work", "Privacy").mapIndexed { i, name -> dao.insertTag(tag(name, i)) }
        ids.forEach { dao.insertAppTag(appTag(it)) }
        assertEquals(ids, dao.getAppTags("org.example", "org.example.Main").map { it.tagId })
    }

    @Test
    fun theSameAppAndTagCanOnlyBeAssignedOnce() {
        val id = dao.insertTag(tag("Chat"))
        dao.insertAppTag(appTag(id))
        assertThrows(SQLiteConstraintException::class.java) { dao.insertAppTag(appTag(id, position = 5)) }
    }

    @Test
    fun deletingATagCascadesToAssignmentsAndRemovalRecords() {
        val games = dao.insertTag(tag("Games", 0))
        val work = dao.insertTag(tag("Work", 1))
        dao.insertAppTag(appTag(games, "org.a"))
        dao.insertAppTag(appTag(work, "org.a"))
        dao.insertRemoved(AppTagRemovedEntity("org.b", "org.b.Main", games))
        dao.insertRemoved(AppTagRemovedEntity("org.b", "org.b.Main", work))

        dao.deleteTag(games)

        assertEquals(emptyList<AppTagEntity>(), dao.getAppsInTag(games))
        assertEquals(emptyList<AppTagRemovedEntity>(), dao.getRemovedForTag(games))
        // The other tag's rows are untouched.
        assertEquals(1, dao.getAppsInTag(work).size)
        assertEquals(1, dao.getRemovedForTag(work).size)
    }

    @Test
    fun everySourceRoundTrips() {
        val id = dao.insertTag(tag("Tools"))
        TagSource.entries.forEachIndexed { i, source -> dao.insertAppTag(appTag(id, "org.app$i", i, source)) }
        assertEquals(TagSource.entries, dao.getAppsInTag(id).map { it.source })
    }

    @Test
    fun sourcesAreStoredAsFixedText() {
        val id = dao.insertTag(tag("Tools"))
        dao.insertAppTag(appTag(id, source = TagSource.CATEGORY))
        db.openHelper.readableDatabase.query("SELECT source FROM app_tag").use { cursor ->
            cursor.moveToFirst()
            assertEquals("category", cursor.getString(0))
        }
    }

    @Test
    fun anUnknownSourceReadBackIsAnError() {
        val id = dao.insertTag(tag("Tools"))
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO app_tag (package_name, activity_name, tag_id, position, source) VALUES (?, ?, ?, ?, ?)",
            arrayOf<Any>("org.x", "org.x.Main", id, 0, "bogus"),
        )
        assertThrows(IllegalArgumentException::class.java) { dao.getAppsInTag(id) }
    }

    @Test
    fun foreignKeysAreEnforcedForAssignments() {
        assertThrows(SQLiteConstraintException::class.java) { dao.insertAppTag(appTag(tagId = 999)) }
    }

    @Test
    fun foreignKeysAreEnforcedForRemovalRecords() {
        assertThrows(SQLiteConstraintException::class.java) {
            dao.insertRemoved(AppTagRemovedEntity("org.x", "org.x.Main", 999))
        }
    }

    @Test
    fun appsInATagComeBackInPositionOrderWithGapsAllowed() {
        val id = dao.insertTag(tag("Games"))
        dao.insertAppTag(appTag(id, "org.c", 7))
        dao.insertAppTag(appTag(id, "org.a", 2))
        dao.insertAppTag(appTag(id, "org.b", 4))
        assertEquals(listOf("org.a", "org.b", "org.c"), dao.getAppsInTag(id).map { it.packageName })
    }
}
