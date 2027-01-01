// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.PackageState
import org.appfiler.apps.QueryResult
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.AppKey
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An app is renamed by an update, or removed, while the tag sheet is open on
 * it (plan, §6, "An app that changes under the sheet"): the real ViewModel
 * and AppFiler's own database, which it empties before and after, with a
 * made-up list of apps.
 */
@RunWith(AndroidJUnit4::class)
class SheetAppGoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private val own = AppKey(app.packageName, "Main")
    private val chat = AppKey("made.up.chat", "Old")
    private val renamed = AppKey("made.up.chat", "New")
    private val maps = AppKey("made.up.maps", "Main")
    private lateinit var vm: MainViewModel

    private inner class FakeApps : InstalledApps(app) {
        @Volatile
        var keys = listOf(own, chat, maps)

        @Volatile
        var lookupFails = false

        override fun query() = QueryResult.Ok(keys.map { LaunchableApp(it, it.packageName) })

        override fun lookup(packageName: String) = if (lookupFails) PackageState.LookupFailed else
            if (keys.any { it.packageName == packageName }) PackageState.Installed(enabled = true, archived = false) else PackageState.NotFound
    }

    private val system = FakeApps()

    @Before
    fun start() {
        db.clearAllTables()
        onMain {
            vm = MainViewModel(app, SavedStateHandle(), system)
            vm.onStart()
        }
        waitFor("the list of apps") { vm.state.value.loaded }
    }

    @After
    fun stop() {
        onMain { vm.onStop() }
        settle()
        db.clearAllTables()
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun valid(name: String) =
        TagName.validate(name, { it.codePointCount(0, it.length) }) as TagNameResult.Valid

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun settle() {
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
    }

    /** The system's list changes to [keys], and AppFiler refreshes. */
    private fun change(vararg keys: AppKey) {
        system.keys = keys.toList()
        onMain { vm.retry() }
        settle()
    }

    private fun item(key: AppKey) = vm.state.value.apps.single { it.app.key == key }

    private fun open(key: AppKey) {
        onMain { vm.openSheet(item(key)) }
        settle()
    }

    private fun create(name: String): Long {
        onMain { vm.createTagInSheet(valid(name)) }
        settle()
        return repo.tags().single { it.name == name }.id
    }

    /** Every assignment, as app to tag name. */
    private fun rows(): Set<Pair<AppKey, String>> {
        val names = repo.tags().associate { it.id to it.name }
        return repo.assignments().mapTo(HashSet()) { AppKey(it.packageName, it.activityName) to names.getValue(it.tagId) }
    }

    /** Every way left to write from the sheet that was open. */
    private fun useTheOldSheet(tag: Long) {
        onMain {
            vm.tapChip(tag)
            vm.createTagInSheet(valid("Late"))
            vm.closeSheet()
        }
        settle()
        onMain { vm.undo.value?.let { vm.undo(it.id) } }
        settle()
    }

    @Test
    fun aRenameKeepsTheChangesUnderTheNewNameAndEndsTheSheet() {
        open(chat)
        val games = create("Games")
        change(own, renamed, maps)
        assertNull("the sheet closes", vm.sheet.value)
        assertNull("no Undo", vm.undo.value)
        useTheOldSheet(games)
        assertEquals(setOf(renamed to "Games"), rows())
        assertTrue(chat !in repo.storedApps())
    }

    @Test
    fun aRenameOfAnUntaggedAppEndsTheSheetToo() {
        open(maps)
        val games = create("Games")
        onMain { vm.closeSheet() }
        open(chat)
        change(own, renamed, maps)
        assertNull(vm.sheet.value)
        useTheOldSheet(games)
        assertTrue(chat !in repo.storedApps())
    }

    @Test
    fun oneRenamedAppEndsASelectionsSheetAndKeepsEveryonesChanges() {
        open(chat)
        onMain {
            vm.selectMore()
            vm.toggleSelected(maps)
            vm.openSelectionSheet()
        }
        settle()
        val games = create("Games")
        change(own, renamed, maps)
        assertNull(vm.sheet.value)
        assertNull(vm.undo.value)
        useTheOldSheet(games)
        assertEquals(setOf(renamed to "Games", maps to "Games"), rows())
    }

    /** The sheet can already be on the new name, if the refresh that first listed it couldn't finish. */
    @Test
    fun tagsMovedOntoTheSheetsAppEndTheSheet() {
        open(chat)
        val games = create("Games")
        onMain { vm.closeSheet() }
        settle()
        system.lookupFails = true
        change(own, renamed, maps)
        open(renamed)
        assertNotNull(vm.sheet.value)
        system.lookupFails = false
        change(own, renamed, maps)
        // Checked before the tap: its snapshot has no Games, so a tap would add the tag twice and crash.
        assertNull(vm.sheet.value)
        useTheOldSheet(games)
        assertEquals(setOf(renamed to "Games"), rows())
    }

    @Test
    fun aRemovedAppEndsTheSheet() {
        open(chat)
        val games = create("Games")
        change(own, maps)
        assertNull(vm.sheet.value)
        val kept = rows()
        useTheOldSheet(games)
        assertEquals("nothing more is written, and the uninstall check goes on", kept, rows())
    }

    @Test
    fun anUndoOfferedBeforeAnUnclearRenameGoes() {
        open(chat)
        create("Games")
        onMain { vm.closeSheet() }
        settle()
        assertNotNull(vm.undo.value)
        // Two icons now: AppFiler can't tell which one the old one became.
        change(own, renamed, renamed.copy(activityName = "Other"), maps)
        assertNull(vm.undo.value)
    }

    @Test
    fun aDeletedTagCanStillBeUndoneAfterItsAppWentAway() {
        open(chat)
        create("Games")
        onMain { vm.closeSheet() }
        settle()
        val games = repo.tags().single()
        onMain { vm.deleteTag(games) }
        settle()
        change(own, maps)
        onMain { vm.undo(vm.undo.value!!.id) }
        settle()
        assertEquals(setOf(chat to "Games"), rows())
    }

    @Test
    fun aSheetCannotOpenOnAnAppThatJustWentAway() {
        val old = item(chat)
        change(own, renamed, maps)
        onMain { vm.openSheet(old) }
        settle()
        assertNull(vm.sheet.value)
        onMain { vm.createTagInSheet(valid("Games")) }
        settle()
        assertTrue(rows().isEmpty())
    }

    @Test
    fun anotherAppsChangeLeavesTheSheetAndItsUndoAlone() {
        open(chat)
        create("Games")
        change(own, chat)
        assertNotNull(vm.sheet.value)
        onMain { vm.closeSheet() }
        settle()
        assertNotNull(vm.undo.value)
        change(own, chat, maps)
        assertNotNull(vm.undo.value)
    }
}
