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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "Untagged" view (docs/plans/milestone-3.md, step 1): the real
 * ViewModel, with a made-up list of apps, against AppFiler's own database,
 * which it empties before and after.
 */
@RunWith(AndroidJUnit4::class)
class UntaggedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private val saved = SavedStateHandle()
    private val one = AppKey("org.example.one", "org.example.one.Main")
    private val two = AppKey("org.example.two", "org.example.two.Main")
    private val self = AppKey(app.packageName, "${app.packageName}.Main")
    private var games = 0L
    private lateinit var vm: MainViewModel

    /** [one] can be disabled: installed, but missing from the launcher query. */
    private inner class FakeApps : InstalledApps(app) {
        @Volatile
        var oneDisabled = false

        override fun query() = QueryResult.Ok(
            listOf(one to "One", two to "Two", self to "AppFiler")
                .filterNot { (key, _) -> oneDisabled && key == one }
                .map { (key, label) -> LaunchableApp(key, label) },
        )

        override fun lookup(packageName: String) =
            PackageState.Installed(enabled = !(oneDisabled && packageName == one.packageName), archived = false)
    }

    private val installed = FakeApps()

    @Before
    fun start() {
        db.clearAllTables()
        games = repo.createTag(TagName.validate("Games", { it.length }) as TagNameResult.Valid).first
        open()
    }

    @After
    fun stop() {
        onMain { vm.onStop() }
        db.clearAllTables()
    }

    private fun open() {
        onMain {
            vm = MainViewModel(app, saved, installed)
            vm.onStart()
        }
        waitFor("the list of apps") { vm.state.value.loaded }
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun untagged() = untaggedApps(vm.state.value.apps).map { it.app.key }

    /** Opens [key]'s sheet, adds Games and closes it. */
    private fun tagInSheet(key: AppKey) {
        onMain { vm.openSheet(vm.state.value.apps.first { it.app.key == key }) }
        waitFor("the chips") { vm.sheet.value?.chips?.isNotEmpty() == true }
        onMain { vm.tapChip(games) }
        waitFor("the tag") { key !in untagged() }
        onMain { vm.closeSheet() }
        waitFor("the offer to undo") { vm.undo.value != null }
    }

    @Test
    fun aTaggedAppLeavesTheViewAndUndoBringsItBack() {
        onMain { vm.selectFilter(Filter.Untagged) }
        assertEquals(listOf(self, one, two), untagged())
        tagInSheet(one)
        assertEquals(listOf(self, two), untagged())
        assertEquals("the view stays", Filter.Untagged, vm.filter.value)

        onMain { vm.undo(vm.undo.value!!.id) }
        waitFor("the undo") { one in untagged() }
        assertEquals(listOf(self, one, two), untagged())
        assertEquals(Filter.Untagged, vm.filter.value)
    }

    @Test
    fun taggingEveryAppShownEmptiesTheView() {
        onMain {
            vm.selectFilter(Filter.Untagged)
            vm.openSheet(vm.state.value.apps.first { it.app.key == one })
        }
        waitFor("the chips") { vm.sheet.value?.chips?.isNotEmpty() == true }
        onMain { vm.tapChip(games) }
        waitFor("the carried tag") { vm.sheet.value?.carried?.id == games }
        onMain {
            vm.selectMore()
            vm.selectAll(untaggedApps(vm.state.value.apps))
        }
        onMain { vm.addCarriedTag() }
        waitFor("the tags") { untagged().isEmpty() }
        assertNull(vm.selection.value)
        assertEquals(3, repo.assignments().size)
        assertEquals(Filter.Untagged, vm.filter.value)
    }

    @Test
    fun aDisabledAppIsNotListed() {
        installed.oneDisabled = true
        onMain { vm.retry() }
        waitFor("the disabled app to go") { one !in untagged() }
        assertEquals(listOf(self, two), untagged())
    }

    @Test
    fun theViewIsStillSelectedAfterAndroidStopsAppFiler() {
        onMain {
            vm.selectFilter(Filter.Untagged)
            vm.onStop()
        }
        open()
        assertEquals(Filter.Untagged, vm.filter.value)

        // And another choice replaces it.
        onMain {
            vm.selectFilter(Filter.Tag(games))
            vm.onStop()
        }
        open()
        assertEquals(Filter.Tag(games), vm.filter.value)
    }

    /** "See all" in a widget can start AppFiler, before the tags are loaded. */
    @Test
    fun aWidgetOpensItsTagBeforeAndAfterTheListIsLoaded() {
        onMain { vm.onStop() }
        onMain {
            vm = MainViewModel(app, SavedStateHandle(), installed)
            vm.openTag(games)
            vm.onStart()
        }
        waitFor("the list of apps") { vm.state.value.loaded }
        instrumentation.waitForIdleSync()
        assertEquals(Filter.Tag(games), vm.filter.value)
        assertTrue("the list is to be shown", vm.listWanted.value)
        onMain { vm.openTag(games + 1) }
        onMain { vm.retry() }
        waitFor("All, for a tag that has gone") { vm.filter.value == Filter.All }
    }

    @Test
    fun deletingTheLastTagGoesBackToAll() {
        onMain {
            vm.selectFilter(Filter.Untagged)
            vm.deleteTag(vm.state.value.tags.single())
        }
        waitFor("the tag to go") { vm.state.value.tags.isEmpty() }
        waitFor("All") { vm.filter.value == Filter.All }
        assertTrue(repo.tags().isEmpty())
    }
}
