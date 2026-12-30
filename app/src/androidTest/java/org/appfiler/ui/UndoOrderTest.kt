// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.Move
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An Undo tapped while a newer change is still being written must not put
 * back its old snapshot over that change. Runs the real ViewModel against
 * the app's own database, which it empties before and after.
 */
@RunWith(AndroidJUnit4::class)
class UndoOrderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)

    @Before
    fun empty() = db.clearAllTables()

    @After
    fun emptyAgain() = db.clearAllTables()

    private fun valid(name: String) =
        TagName.validate(name, { it.codePointCount(0, it.length) }) as TagNameResult.Valid

    private fun names() = repo.tags().map { it.name }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    @Test
    fun anUndoTappedWhileANewerChangeIsBeingWrittenDoesNothing() {
        listOf("Alpha", "Bravo", "Charlie").forEach { repo.createTag(valid(it)) }
        lateinit var vm: MainViewModel
        instrumentation.runOnMainSync { vm = MainViewModel(app, SavedStateHandle()) }

        val alpha = repo.tags().first { it.name == "Alpha" }
        instrumentation.runOnMainSync { vm.moveTag(alpha, Move.DOWN) }
        waitFor("the first move's undo") { vm.undo.value != null }
        val first = vm.undo.value!!.id
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), names())

        // The second move is on its way to the worker when Undo is tapped on
        // the first move's snackbar, which is still on screen.
        val charlie = repo.tags().first { it.name == "Charlie" }
        instrumentation.runOnMainSync {
            vm.moveTag(charlie, Move.TOP)
            vm.undo(first)
        }
        waitFor("the second move's undo") { vm.undo.value.let { it != null && it.id != first } }
        // Let anything still queued on the worker finish.
        Thread.sleep(500)
        instrumentation.waitForIdleSync()

        assertEquals("both moves stay", listOf("Charlie", "Bravo", "Alpha"), names())
        val pending = vm.undo.value
        assertNotEquals("the second move can still be undone", null, pending)
        assertNotEquals(first, pending!!.id)
    }
}
