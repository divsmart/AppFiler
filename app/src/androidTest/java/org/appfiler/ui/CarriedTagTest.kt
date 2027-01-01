// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * Multi-select with a carried tag, and cancelling it (plan, step 12a): the
 * real ViewModel, on the phone's own list of apps, against AppFiler's own
 * database, which it empties before and after.
 */
@RunWith(AndroidJUnit4::class)
class CarriedTagTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private lateinit var vm: MainViewModel
    private lateinit var apps: List<AppListItem>

    @Before
    fun start() {
        db.clearAllTables()
        onMain {
            vm = MainViewModel(app, SavedStateHandle())
            vm.onStart()
        }
        waitFor("the list of apps") { vm.state.value.loaded }
        apps = vm.state.value.apps
        assertTrue("the phone needs at least 4 launchable apps", apps.size >= 4)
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

    private fun key(index: Int): AppKey = apps[index].app.key

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    /** Lets anything still queued on the worker finish. */
    private fun settle() {
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
    }

    /** Creates Games in the sheet of app [index], then "Add more apps to Games", selecting [others] too. */
    private fun carryGames(index: Int, vararg others: Int): Long {
        onMain { vm.openSheet(apps[index]) }
        onMain { vm.createTagInSheet(valid("Games")) }
        waitFor("the carried tag") { vm.sheet.value?.carried?.name == "Games" }
        onMain { vm.selectMore() }
        waitFor("the sheet's undo") { vm.undo.value?.message is UndoMessage.SheetChanged }
        onMain { others.forEach { vm.toggleSelected(key(it)) } }
        return repo.tags().single().id
    }

    @Test
    fun addToGamesWritesOnlyTheAppsThatLackItInListOrderAndUndoRestoresTheRows() {
        val games = carryGames(1, 3, 0, 2)
        val before = repo.assignments()
        onMain { vm.addCarriedTag() }
        waitFor("the snackbar") { vm.undo.value?.message == UndoMessage.AddedToTag("Games", 3) }

        assertNull(vm.selection.value)
        val rows = repo.assignments().filter { it.tagId == games }.sortedBy { it.position }
        assertEquals(listOf(1, 0, 2, 3).map(::key), rows.map { AppKey(it.packageName, it.activityName) })

        onMain { vm.undo(vm.undo.value!!.id) }
        waitFor("the undo") { repo.assignments().size == 1 }
        assertEquals(before, repo.assignments())
    }

    @Test
    fun addTappedJustAfterTheTagIsUndoneWritesNothingAndKeepsTheSelection() {
        carryGames(0, 1)
        onMain {
            vm.undo(vm.undo.value!!.id)
            vm.addCarriedTag()
        }
        settle()
        assertTrue(repo.tags().isEmpty())
        assertTrue(repo.assignments().isEmpty())
        assertEquals(Selection(setOf(key(0), key(1))), vm.selection.value)
        assertNull(vm.undo.value)
    }

    @Test
    fun cancellingTwoAppsCanBeUndoneWithTheCarriedTagAndWritesNothing() {
        carryGames(0, 1)
        val tags = repo.tags()
        val rows = repo.assignments()
        val selection = vm.selection.value
        assertNotNull(selection?.carriedTag)
        onMain { vm.cancelSelection() }
        assertNull(vm.selection.value)
        waitFor("the offer") { vm.undo.value?.message == UndoMessage.SelectionCancelled }
        onMain { vm.undo(vm.undo.value!!.id) }
        waitFor("the selection") { vm.selection.value != null }
        assertEquals(selection, vm.selection.value)
        assertEquals(tags, repo.tags())
        assertEquals(rows, repo.assignments())
    }

    @Test
    fun cancellingOneAppKeepsTheSheetsUndo() {
        carryGames(0)
        val sheetUndo = vm.undo.value
        onMain { vm.cancelSelection() }
        settle()
        assertNull(vm.selection.value)
        assertEquals(sheetUndo, vm.undo.value)
    }

    @Test
    fun aNewSelectionClearsACancelledOne() {
        carryGames(0, 1)
        onMain { vm.cancelSelection() }
        waitFor("the offer") { vm.undo.value?.message == UndoMessage.SelectionCancelled }
        onMain { vm.openSheet(apps[2]) }
        settle()
        assertNotNull("opening a sheet writes nothing", vm.undo.value)
        onMain { vm.selectMore() }
        settle()
        assertNull(vm.undo.value)
        assertEquals(Selection(setOf(key(2)), hint = true), vm.selection.value)
    }
}
