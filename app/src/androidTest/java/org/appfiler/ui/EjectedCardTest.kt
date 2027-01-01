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
import org.appfiler.apps.UNINSTALL_RECHECK_MS
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.AppKey
import org.appfiler.data.TagRepository
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An SD card is ejected with tagged apps on it (plan, §2): the real
 * ViewModel and AppFiler's own database, which it empties before and after,
 * with a made-up list of apps. Android's answers are played, not a card.
 */
@RunWith(AndroidJUnit4::class)
class EjectedCardTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db = AppFilerDatabase.get(app)
    private val repo = TagRepository(db)
    private val own = LaunchableApp(AppKey(app.packageName, "Main"), "AppFiler")
    private val onCard = LaunchableApp(AppKey("made.up.card", "Main"), "On the card", onOtherStorage = true)
    private val internal = LaunchableApp(AppKey("made.up.internal", "Main"), "Internal")
    private lateinit var vm: MainViewModel

    private val system = object : InstalledApps(app) {
        @Volatile
        var apps = listOf(own, onCard, internal)

        override fun query() = QueryResult.Ok(apps)

        // An app on an ejected card and an uninstalled one get the same answer.
        override fun lookup(packageName: String) = apps.firstOrNull { it.key.packageName == packageName }
            ?.let { PackageState.Installed(enabled = true, archived = false, onOtherStorage = it.onOtherStorage) }
            ?: PackageState.NotFound
    }

    @Before
    fun start() {
        db.clearAllTables()
        open()
    }

    @After
    fun stop() {
        close()
        db.clearAllTables()
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    /** AppFiler opens, as after its process was stopped. */
    private fun open() {
        onMain {
            vm = MainViewModel(app, SavedStateHandle(), system)
            vm.onStart()
        }
        settle()
    }

    private fun close() {
        onMain { vm.onStop() }
        settle()
    }

    private fun settle() {
        Thread.sleep(400)
        instrumentation.waitForIdleSync()
    }

    private fun refresh() {
        onMain { vm.retry() }
        settle()
    }

    /** Both uninstall checks have had time to run. */
    private fun waitOutTheChecks() {
        refresh()
        SystemClock.sleep(UNINSTALL_RECHECK_MS + 1_000)
        settle()
    }

    private fun tagBoth() {
        val games = repo.createTag(TagName.validate("Games", { it.length }) as TagNameResult.Valid).first
        for (item in listOf(onCard, internal)) {
            onMain { vm.openSheet(AppListItem(item, emptyList())) }
            onMain { vm.tapChip(games) }
            onMain { vm.closeSheet() }
        }
        settle()
        assertEquals(setOf(onCard.key, internal.key), tagged())
    }

    private fun tagged() = repo.assignments().mapTo(HashSet()) { AppKey(it.packageName, it.activityName) }

    @Test
    fun anEjectedAppKeepsItsTagsAndAnUninstalledOneLosesThem() {
        // Tagged after the last refresh, so the tap itself must note the card.
        tagBoth()
        system.apps = listOf(own)
        waitOutTheChecks()
        assertEquals(setOf(onCard.key), tagged())
        assertEquals("hidden", listOf(own), vm.state.value.apps.map { it.app })
        system.apps = listOf(own, onCard)
        refresh()
        assertEquals("back with its tag", listOf("Games"), vm.state.value.apps.single { it.app == onCard }.tags)
    }

    @Test
    fun aCardEjectedWhileAppFilerIsClosedLosesNothing() {
        tagBoth()
        close()
        system.apps = listOf(own, internal)
        open()
        waitOutTheChecks()
        assertEquals(setOf(onCard.key, internal.key), tagged())
    }

    @Test
    fun anAppMovedBackToInternalStorageIsUninstalledAsUsual() {
        tagBoth()
        system.apps = listOf(own, onCard.copy(onOtherStorage = false), internal)
        refresh()
        system.apps = listOf(own, internal)
        waitOutTheChecks()
        assertEquals(setOf(internal.key), tagged())
    }

    @Test
    fun undoingATagDeleteWhileTheCardIsOutKeepsTheAppProtected() {
        tagBoth()
        system.apps = listOf(own, internal)
        refresh()
        val games = repo.tags().single()
        onMain { vm.deleteTag(games) }
        settle()
        refresh()
        onMain { vm.undo(vm.undo.value!!.id) }
        settle()
        waitOutTheChecks()
        assertEquals(setOf(onCard.key, internal.key), tagged())
    }
}
