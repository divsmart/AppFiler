// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Delete or Rename tapped for a tag that an earlier tap, still being
 * written, deletes. The real ViewModel, on AppFiler's own database, which it
 * empties before and after. Without the fix these don't just fail: AppFiler
 * crashes, and the test run with it.
 */
@RunWith(AndroidJUnit4::class)
class TagGoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private lateinit var vm: MainViewModel

    @Before
    fun start() {
        db.clearAllTables()
        repo.createTag(valid("Games"))
        instrumentation.runOnMainSync { vm = MainViewModel(app, SavedStateHandle()) }
    }

    @After
    fun empty() = db.clearAllTables()

    private fun valid(name: String) = TagName.validate(name, { it.length }) as TagNameResult.Valid

    private fun onMain(block: () -> Unit) {
        instrumentation.runOnMainSync(block)
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
    }

    @Test
    fun aSecondDeleteDoesNothingAndTheFirstCanStillBeUndone() {
        val games = repo.tags().single()
        onMain {
            vm.deleteTag(games)
            vm.deleteTag(games)
        }
        assertTrue(repo.tags().isEmpty())
        onMain { vm.undo(vm.undo.value!!.id) }
        assertEquals(listOf(games), repo.tags())
    }

    @Test
    fun renamingADeletedTagDoesNothingAndTheDeleteCanStillBeUndone() {
        val games = repo.tags().single()
        onMain {
            vm.deleteTag(games)
            vm.renameTag(games, valid("Play"))
        }
        assertTrue(repo.tags().isEmpty())
        onMain { vm.undo(vm.undo.value!!.id) }
        assertEquals(listOf(games), repo.tags())
    }
}
