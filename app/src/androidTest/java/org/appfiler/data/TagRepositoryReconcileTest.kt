// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Applying the reconciler's decisions: remaps and deletions, all or nothing. */
@RunWith(AndroidJUnit4::class)
class TagRepositoryReconcileTest {
    private lateinit var db: AppFilerDatabase
    private lateinit var dao: TagDao
    private lateinit var repo: TagRepository

    private val old = AppKey("org.signal", "org.signal.Main")
    private val new = AppKey("org.signal", "org.signal.NewMain")
    private val photo = AppKey("org.camera", "org.camera.Photo")
    private val video = AppKey("org.camera", "org.camera.Video")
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

    private fun create(name: String) =
        repo.createTag(TagName.validate(name, { it.length }) as TagNameResult.Valid).first

    private fun rows(app: AppKey) = dao.getAppTags(app.packageName, app.activityName)
    private fun removals(app: AppKey) = dao.getRemovedForApp(app.packageName, app.activityName)

    @Test
    fun aRemapKeepsPositionsAndSourcesAndMovesRemovalRecords() {
        val games = create("Games")
        val work = create("Work")
        dao.insertAppTag(AppTagEntity(other.packageName, other.activityName, games, 0, TagSource.USER))
        dao.insertAppTag(AppTagEntity(old.packageName, old.activityName, games, 4, TagSource.RULE))
        dao.insertRemoved(AppTagRemovedEntity(old.packageName, old.activityName, work))

        repo.applyReconcile(mapOf(old to new), emptySet())

        assertEquals(emptyList<AppTagEntity>(), rows(old))
        assertEquals(emptyList<AppTagRemovedEntity>(), removals(old))
        assertEquals(listOf(AppTagEntity(new.packageName, new.activityName, games, 4, TagSource.RULE)), rows(new))
        assertEquals(listOf(AppTagRemovedEntity(new.packageName, new.activityName, work)), removals(new))
    }

    @Test
    fun aRemapOntoAnAppThatAlreadyHasDataMergesWithoutDuplicates() {
        val games = create("Games")
        val work = create("Work")
        val chat = create("Chat")
        // old has Games, Work and a removal of Chat. new already has Games
        // (its own row) and a removal of Work.
        dao.insertAppTag(AppTagEntity(old.packageName, old.activityName, games, 1, TagSource.USER))
        dao.insertAppTag(AppTagEntity(old.packageName, old.activityName, work, 2, TagSource.USER))
        dao.insertRemoved(AppTagRemovedEntity(old.packageName, old.activityName, chat))
        dao.insertAppTag(AppTagEntity(new.packageName, new.activityName, games, 7, TagSource.RULE))
        dao.insertRemoved(AppTagRemovedEntity(new.packageName, new.activityName, work))

        repo.applyReconcile(mapOf(old to new), emptySet())

        // new keeps its own rows for Games and Work, and gains only Chat's removal.
        assertEquals(listOf(AppTagEntity(new.packageName, new.activityName, games, 7, TagSource.RULE)), rows(new))
        assertEquals(
            listOf(
                AppTagRemovedEntity(new.packageName, new.activityName, work),
                AppTagRemovedEntity(new.packageName, new.activityName, chat),
            ).sortedBy { it.tagId },
            removals(new),
        )
        assertTrue(rows(old).isEmpty() && removals(old).isEmpty())
        assertInvariant()
    }

    @Test
    fun deletingAPackageRemovesEveryRowOfEveryActivityInBothTables() {
        val games = create("Games")
        val work = create("Work")
        dao.insertAppTag(AppTagEntity(photo.packageName, photo.activityName, games, 0, TagSource.USER))
        dao.insertAppTag(AppTagEntity(video.packageName, video.activityName, games, 1, TagSource.USER))
        dao.insertRemoved(AppTagRemovedEntity(video.packageName, video.activityName, work))
        dao.insertAppTag(AppTagEntity(other.packageName, other.activityName, games, 2, TagSource.USER))

        repo.applyReconcile(emptyMap(), setOf("org.camera"))

        assertTrue(rows(photo).isEmpty() && rows(video).isEmpty() && removals(video).isEmpty())
        assertEquals("other packages are untouched", 1, rows(other).size)
    }

    @Test
    fun storedAppsIncludeAppsWithOnlyARemovalRecord() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(photo.packageName, photo.activityName, games, 0, TagSource.USER))
        dao.insertRemoved(AppTagRemovedEntity(other.packageName, other.activityName, games))
        assertEquals(setOf(photo, other), repo.storedApps())
    }

    @Test
    fun aReconcileIsAllOrNothing() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(old.packageName, old.activityName, games, 0, TagSource.USER))
        dao.insertAppTag(AppTagEntity(photo.packageName, photo.activityName, games, 1, TagSource.USER))
        dao.insertAppTag(AppTagEntity(other.packageName, other.activityName, games, 2, TagSource.USER))
        val before = dao.getAllAppTags() to dao.getAllRemoved()
        // The remap and the first deletion succeed; deleting org.other then fails.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_delete BEFORE DELETE ON app_tag WHEN OLD.package_name = 'org.other' " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END",
        )

        try {
            repo.applyReconcile(mapOf(old to new), listOf("org.camera", "org.other"))
            fail("expected the reconcile to fail")
        } catch (expected: Exception) {
            // The trigger aborted it.
        }

        assertEquals("a failed reconcile must change nothing", before, dao.getAllAppTags() to dao.getAllRemoved())
    }

    @Test
    fun onlyAppsWithStoredDataAreNotedAsOnOtherStorage() {
        val games = create("Games")
        dao.insertAppTag(AppTagEntity(photo.packageName, photo.activityName, games, 0, TagSource.USER))
        dao.insertRemoved(AppTagRemovedEntity(other.packageName, other.activityName, games))
        val onCard = mapOf("org.camera" to true, "org.other" to true, "org.signal" to true)

        repo.applyReconcile(emptyMap(), emptySet(), onCard)
        assertEquals(setOf("org.camera", "org.other"), repo.lastOnOtherStorage())

        // Tagged later: noted with the tag itself.
        repo.addTag(listOf(old), games)
        assertEquals(onCard.keys, repo.lastOnOtherStorage())

        // Missing now (org.camera), back on internal storage (org.other), and untagged (org.signal).
        repo.deleteTag(games)
        repo.applyReconcile(emptyMap(), emptySet(), mapOf("org.other" to false), canForget = false)
        assertEquals("an undo may be pending", setOf("org.camera", "org.signal"), repo.lastOnOtherStorage())
        repo.applyReconcile(emptyMap(), emptySet(), mapOf("org.other" to false))
        assertEquals(emptySet<String>(), repo.lastOnOtherStorage())
    }

    private fun assertInvariant() {
        val assigned = dao.getAllAppTags().map { Triple(it.packageName, it.activityName, it.tagId) }.toSet()
        val removed = dao.getAllRemoved().map { Triple(it.packageName, it.activityName, it.tagId) }.toSet()
        assertEquals(emptySet<Triple<String, String, Long>>(), assigned intersect removed)
    }
}
