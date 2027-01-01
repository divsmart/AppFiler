// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.MainActivity
import org.appfiler.R
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagEntity
import org.appfiler.ui.theme.AppFilerTheme
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** "See all" in a widget shows the list, whatever AppFiler showed last. */
@RunWith(AndroidJUnit4::class)
class OpenedFromWidgetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private var games = 0L
    private lateinit var activity: MainActivity

    @Before
    fun start() {
        val db = AppFilerDatabase.get(app)
        db.clearAllTables()
        games = db.tagDao().insertTag(TagEntity(name = "Games", nameKey = "games", position = 0))
        activity = instrumentation.startActivitySync(MainActivity.open(app)) as MainActivity
    }

    @After
    fun stop() {
        onMain { activity.finishAndRemoveTask() }
        instrumentation.waitForIdleSync()
        AppFilerDatabase.get(app).clearAllTables()
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what. On screen: ${shown()}" }
            Thread.sleep(50)
        }
    }

    /** Everything on screen, in any order. Android's own search by text doesn't find all of Compose's. */
    private fun nodes(): List<AccessibilityNodeInfo> {
        fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
            if (node == null) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
        return all(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun shown() = nodes().mapNotNull { it.text?.toString() }.take(20)

    /** In AppFiler's own window only. */
    private fun node(text: Int): AccessibilityNodeInfo? =
        nodes().firstOrNull { it.packageName == app.packageName && it.text?.toString() == app.getString(text) }

    private fun onTagsScreen() = node(R.string.new_tag_button) != null && node(R.string.filter_all) == null
    private fun onList() = node(R.string.filter_all) != null

    private fun open(viewModel: MainViewModel, saved: Map<String, List<Any?>>?): SaveableStateRegistry {
        val registry = SaveableStateRegistry(saved) { true }
        onMain {
            viewModel.onStart()
            activity.setContent {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    AppFilerTheme { AppFilerApp(viewModel) }
                }
            }
        }
        return registry
    }

    private fun openTags() {
        waitFor("the list") { onList() }
        waitFor("the Tags button") {
            generateSequence(node(R.string.tags_button)) { it.parent }.firstOrNull { it.isClickable }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        waitFor("the Tags screen") { onTagsScreen() }
    }

    @Test
    fun theListShowsAlsoAfterAndroidStoppedAppFilerOnTheTagsScreen() {
        lateinit var before: MainViewModel
        onMain { before = MainViewModel(app, SavedStateHandle()).apply { openTag(games) } }
        val registry = open(before, null)
        openTags()
        // Android stops the process: what's saved stays, the ViewModel doesn't.
        lateinit var saved: Map<String, List<Any?>>
        onMain {
            saved = registry.performSave()
            before.onStop()
        }
        lateinit var after: MainViewModel
        // "See all" is what starts it again, so the tag comes before the first drawing.
        onMain { after = MainViewModel(app, SavedStateHandle()).apply { openTag(games) } }
        open(after, saved)
        waitFor("the list") { onList() }
        onMain { after.onStop() }
    }

    @Test
    fun rotatingOnTheTagsScreenAfterwardsStaysThere() {
        lateinit var viewModel: MainViewModel
        onMain { viewModel = MainViewModel(app, SavedStateHandle()).apply { openTag(games) } }
        val registry = open(viewModel, null)
        openTags()
        // A rotation: both stay.
        lateinit var saved: Map<String, List<Any?>>
        onMain { saved = registry.performSave() }
        open(viewModel, saved)
        Thread.sleep(700)
        waitFor("the Tags screen still") { onTagsScreen() }
        onMain { viewModel.onStop() }
    }
}
