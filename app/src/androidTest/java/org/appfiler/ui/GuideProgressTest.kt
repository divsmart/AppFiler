// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What finishes each step of the guide (plan, step 12b): the real ViewModel,
 * on the phone's own list of apps, against AppFiler's own database and
 * guide file, which it empties before and after.
 */
@RunWith(AndroidJUnit4::class)
class GuideProgressTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private val store = GuideStore(app)
    private lateinit var vm: MainViewModel

    private val finished get() = vm.guideFinished.value
    private val apps get() = vm.state.value.apps

    @Before
    fun start() {
        db.clearAllTables()
        store.save(0)
        open()
    }

    @After
    fun stop() {
        onMain { vm.onStop() }
        settle()
        db.clearAllTables()
        store.save(0)
    }

    private fun open() {
        onMain {
            vm = MainViewModel(app, SavedStateHandle())
            vm.onStart()
        }
        waitFor("the list of apps") { vm.state.value.loaded }
        assertNotNull("the guide's progress is loaded before the list", finished)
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

    /** Lets anything still queued on the worker finish. */
    private fun settle() {
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
    }

    private fun carryGames() {
        onMain { vm.openSheet(apps[0]) }
        onMain { vm.createTagInSheet(valid("Games")) }
        waitFor("the carried tag") { vm.sheet.value?.carried != null }
        onMain { vm.selectMore() }
    }

    @Test
    fun eachStepIsFinishedByDoingItAndIsRemembered() {
        assertEquals(0, finished)
        onMain { vm.openSheet(apps[0]) }
        assertEquals(1, finished)
        onMain { vm.createTagInSheet(valid("Games")) }
        waitFor("the carried tag") { vm.sheet.value?.carried != null }
        assertEquals(2, finished)
        onMain { vm.selectMore() }
        assertEquals(3, finished)
        onMain { vm.toggleSelected(apps[1].app.key) }
        settle()
        assertEquals("selecting isn't adding", 3, finished)
        onMain { vm.addCarriedTag() }
        waitFor("step 4") { finished == 4 }

        onMain { vm.onStop() }
        open()
        assertEquals(4, finished)
    }

    @Test
    fun removingATagOrPuttingItBackDoesNotFinishStep2() {
        val games = repo.createTag(valid("Games")).first
        repo.addTag(listOf(apps[0].app.key), games)
        onMain { vm.openSheet(apps[0]) }
        onMain { vm.tapChip(games) }
        settle()
        onMain { vm.tapChip(games) }
        settle()
        assertEquals(1, finished)
    }

    @Test
    fun doneOrSeveralTagsLeaveStep3Waiting() {
        onMain { vm.openSheet(apps[0]) }
        onMain { vm.createTagInSheet(valid("Games")) }
        onMain { vm.createTagInSheet(valid("Work")) }
        waitFor("both tags") { vm.sheet.value?.chips?.size == 2 }
        onMain { vm.selectMore() }
        settle()
        assertNull(vm.selection.value?.carriedTag)
        assertEquals(2, finished)
        onMain { vm.cancelSelection() }

        onMain { vm.openSheet(apps[1]) }
        val games = repo.tags().first().id
        onMain { vm.tapChip(games) }
        waitFor("the carried tag") { vm.sheet.value?.carried != null }
        onMain { vm.closeSheet() }
        settle()
        assertEquals(2, finished)
    }

    @Test
    fun addingTheCarriedTagThroughChooseOtherTagsFinishesStep4() {
        carryGames()
        onMain { vm.toggleSelected(apps[1].app.key) }
        onMain { vm.openSelectionSheet() }
        waitFor("the chips") { vm.sheet.value?.chips?.size == 1 }
        val games = repo.tags().single().id
        onMain { vm.tapChip(games) }
        onMain { vm.closeSheet() }
        waitFor("step 4") { finished == 4 }
    }

    @Test
    fun skippingIsRememberedAndReplayingStartsAgainOnAll() {
        val games = repo.createTag(valid("Games")).first
        onMain { vm.retry() }
        waitFor("the tag") { vm.state.value.tags.isNotEmpty() }
        onMain {
            vm.skipGuide()
            vm.selectFilter(Filter.Tag(games))
        }
        assertEquals(4, store.load())
        onMain { vm.openSheet(apps[0]) }
        assertEquals("a skipped guide stays skipped", 4, finished)
        onMain { vm.closeSheet() }
        onMain { vm.replayGuide() }
        assertEquals(0, finished)
        assertEquals(0, store.load())
        assertEquals(Filter.All, vm.filter.value)
    }
}
