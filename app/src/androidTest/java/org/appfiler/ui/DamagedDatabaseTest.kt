// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.DamageNotice
import org.appfiler.data.Move
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * A database damaged on purpose, at opening and in use: the real ViewModel
 * starts again with an empty one, and the damaged files are kept. It uses
 * AppFiler's own database, and deletes it and the kept files before and after.
 */
@RunWith(AndroidJUnit4::class)
class DamagedDatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val file = app.getDatabasePath("appfiler.db")
    private val folder = file.parentFile!!
    private var vm: MainViewModel? = null

    private fun repo() = TagRepository(AppFilerDatabase.get(app))
    private fun names() = repo().tags().map { it.name }
    private fun kept() = folder.listFiles().orEmpty().filter { it.name.startsWith("appfiler-damaged-") }
    private fun keptDatabase() = kept().single { it.name.endsWith(".db") }
    private fun valid(name: String) = TagName.validate(name, { it.length }) as TagNameResult.Valid

    @Before
    fun start() {
        clean()
        listOf("Alpha", "Bravo", "Charlie").forEach { repo().createTag(valid(it)) }
    }

    @After
    fun clean() {
        folder.setWritable(true)
        vm?.let { open -> onMain { open.onStop() } }
        Thread.sleep(300)
        AppFilerDatabase.closeForTest()
        app.deleteDatabase("appfiler.db")
        kept().forEach(File::delete)
        DamageNotice(app).close()
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun open(): MainViewModel {
        vm?.let { old -> onMain { old.onStop() } }
        lateinit var new: MainViewModel
        onMain {
            new = MainViewModel(app, SavedStateHandle())
            new.onStart()
        }
        vm = new
        waitFor("the list") { new.state.value.loaded }
        return new
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    /** Writes over the closed file, and returns what's in it then. */
    private fun damageClosed(change: (ByteArray) -> Unit): ByteArray {
        AppFilerDatabase.closeForTest()
        return file.readBytes().also(change).also(file::writeBytes)
    }

    /** Writes over every page but the first while AppFiler has the file open, and returns what's in it then. */
    private fun damageInUse(): ByteArray {
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE) { }
        raw.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use {
            it.moveToFirst()
            assertEquals("the checkpoint was done", 0, it.getInt(0))
        }
        val page = raw.pageSize.toInt()
        RandomAccessFile(file, "rw").use {
            it.seek(page.toLong())
            it.write(ByteArray((it.length() - page).toInt()) { 0xFF.toByte() })
        }
        // Any write makes AppFiler's connections read the file again, not
        // their own copy. This one only touches the first page.
        raw.execSQL("PRAGMA application_id = 7")
        raw.close()
        assertTrue("there is a -wal to keep", File(file.path + "-wal").length() > 0)
        return file.readBytes()
    }

    private fun assertStartedAgain(vm: MainViewModel, damaged: ByteArray) {
        waitFor("the message") { vm.tagsLost.value == TagsLost.STARTED_AGAIN }
        waitFor("an empty list of tags") { vm.state.value.loaded && vm.state.value.tags.isEmpty() }
        assertTrue("the apps are listed", vm.state.value.apps.isNotEmpty())
        assertArrayEquals("kept as it was", damaged, keptDatabase().readBytes())
        // The new database works, and it's the file.
        onMain { vm.createTag(valid("New")) }
        waitFor("the new tag") { vm.state.value.tags.map { it.name } == listOf("New") }
        AppFilerDatabase.closeForTest()
        assertEquals(listOf("New"), names())
    }

    @Test
    fun aFileThatIsNoDatabaseAtOpening() {
        val damaged = damageClosed { it.fill(0x55) }
        assertStartedAgain(open(), damaged)
    }

    @Test
    fun aDamagedSchemaAtOpening() {
        val damaged = damageClosed { bytes ->
            val at = String(bytes, Charsets.ISO_8859_1).indexOf("CREATE TABLE `app_tag`")
            assertTrue(at > 0)
            bytes[at] = 'X'.code.toByte()
        }
        assertStartedAgain(open(), damaged)
    }

    private fun whileInUse(action: (MainViewModel) -> Unit) {
        val vm = open()
        assertEquals(3, vm.state.value.tags.size)
        assertNull(vm.tagsLost.value)
        val damaged = damageInUse()
        onMain { action(vm) }
        waitFor("the message") { vm.tagsLost.value != null }
        assertTrue("the -wal is kept too", File(keptDatabase().path + "-wal").length() > 0)
        assertStartedAgain(vm, damaged)
    }

    @Test
    fun inUseWhenTheListIsRefreshed() = whileInUse { it.retry() }

    @Test
    fun inUseWhenATagIsCreated() = whileInUse { it.createTag(valid("Delta")) }

    @Test
    fun inUseWhenATagIsMovedAndDeleted() = whileInUse {
        val tag = it.state.value.tags.first()
        it.moveTag(tag, Move.DOWN)
        it.deleteTag(tag)
    }

    @Test
    fun inUseWithATagSheetOpen() {
        whileInUse {
            it.openSheet(it.state.value.apps.first())
            it.tapChip(it.state.value.tags.first().id)
        }
        assertNull(vm!!.sheet.value)
    }

    @Test
    fun inUseWhenATagIsDropped() {
        var moved: Boolean? = null
        whileInUse { vm ->
            val ids = vm.state.value.tags.map { it.id }
            vm.dropTag(ids.first(), ids, 2) { moved = it }
        }
        assertEquals("the drag was told that nothing moved", false, moved)
    }

    @Test
    fun theMessageStaysUntilClosedAndDoesNotComeBack() {
        damageClosed { it.fill(0x55) }
        open().let { vm -> waitFor("the message") { vm.tagsLost.value != null } }
        val again = open()
        waitFor("the message again") { again.tagsLost.value == TagsLost.STARTED_AGAIN }
        onMain { again.closeTagsLost() }
        assertNull(again.tagsLost.value)
        val later = open()
        Thread.sleep(500)
        assertNull(later.tagsLost.value)
        assertEquals("closing the message keeps the file", 1, kept().size)
    }

    @Test
    fun ifTheFilesCannotBeMovedTheyStayAndAppFilerStillStarts() {
        val damaged = damageClosed { it.fill(0x55) }
        assertTrue(folder.setWritable(false))
        val vm = open()
        waitFor("the message") { vm.tagsLost.value == TagsLost.NEW_TAGS_NOT_KEPT }
        onMain { vm.createTag(valid("New")) }
        waitFor("the new tag") { vm.state.value.tags.map { it.name } == listOf("New") }
        assertTrue(kept().isEmpty())
        assertArrayEquals(damaged, file.readBytes())
    }

    /** What's in the database and its -wal. The -shm is only an index that SQLite makes again. */
    private fun stored() = listOf(file, File(file.path + "-wal")).map { it.readBytes() }

    @Test
    fun inUseIfTheFilesCannotBeMovedNothingInThemChanges() {
        val vm = open()
        damageInUse()
        val before = stored()
        assertTrue(folder.setWritable(false))
        onMain { vm.retry() }
        waitFor("the message") { vm.tagsLost.value == TagsLost.NEW_TAGS_NOT_KEPT }
        waitFor("an empty list of tags") { vm.state.value.tags.isEmpty() }
        assertTrue(kept().isEmpty())
        stored().zip(before).forEach { (now, then) -> assertArrayEquals(then, now) }
    }

    /**
     * Android stops AppFiler without closing the database, so the next start
     * usually finds a -wal. When that opening fails, SQLite itself writes the
     * -wal into the database as it closes it, before the files are moved. So
     * what was in the -wal is kept, but in the database.
     */
    @Test
    fun atOpeningWithAWalLeftByTheLastRun() {
        AppFilerDatabase.get(app).openHelper.writableDatabase
        damageInUse()
        val (database, wal) = stored()
        assertEquals("only in the -wal", 0, applicationId(database))
        AppFilerDatabase.closeForTest()
        file.writeBytes(database)
        File(file.path + "-wal").writeBytes(wal)
        File(file.path + "-shm").delete()
        val vm = open()
        waitFor("the message") { vm.tagsLost.value == TagsLost.STARTED_AGAIN }
        val kept = keptDatabase().readBytes()
        assertEquals("what was in the -wal is kept", 7, applicationId(kept))
        val page = 4096
        assertArrayEquals(
            "the damaged pages are as they were",
            database.copyOfRange(page, database.size),
            kept.copyOfRange(page, kept.size),
        )
        assertStartedAgain(vm, kept)
    }

    /** What damageInUse changed through the -wal: four bytes at 68 in SQLite's header. */
    private fun applicationId(database: ByteArray) = ByteBuffer.wrap(database).getInt(68)

    @Test
    fun aNewDatabaseDamagedBeforeItWasReadIsReplacedInMemoryOnly() {
        val first = AppFilerDatabase.get(app)
        val second = AppFilerDatabase.startAgain(app, first)
        assertFalse(second.temporary)
        assertEquals("the first caller's new database stays", second, AppFilerDatabase.startAgain(app, first))
        assertTrue(TagRepository(second).tags().isEmpty())
        val third = AppFilerDatabase.startAgain(app, second)
        assertTrue(third.temporary)
        assertTrue(TagRepository(third).tags().isEmpty())
        assertEquals("both files are kept", 2, kept().count { it.name.endsWith(".db") })
    }
}
