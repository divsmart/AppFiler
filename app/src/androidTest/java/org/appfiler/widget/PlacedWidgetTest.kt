// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.MainActivity
import org.appfiler.R
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.QueryResult
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagEntity
import org.appfiler.data.TagRepository
import org.appfiler.data.WidgetRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A widget that Android really placed, in a home screen made by the test. The
 * phone's own home screen isn't touched. The only other app it opens is
 * AppFiler's test app, if that's installed.
 */
@RunWith(AndroidJUnit4::class)
class PlacedWidgetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val db get() = AppFilerDatabase.get(app)
    private val widgets get() = WidgetRepository(db)
    private val manager = AppWidgetManager.getInstance(app)
    private val host = AppWidgetHost(app, 77)
    private var widgetId = 0
    private var games = 0L

    @Before
    fun place() {
        db.clearAllTables()
        games = db.tagDao().insertTag(TagEntity(name = "Games", nameKey = "games", position = 0))
        widgetId = host.allocateAppWidgetId()
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
        try {
            assertTrue(manager.bindAppWidgetIdIfAllowed(widgetId, ComponentName(app, AppFilerWidget::class.java)))
        } finally {
            instrumentation.uiAutomation.dropShellPermissionIdentity()
        }
    }

    @After
    fun remove() {
        window?.let { open -> instrumentation.runOnMainSync { open.finishAndRemoveTask() } }
        host.deleteHost()
        waitFor("the widget to be forgotten") { widgets.load(widgetId) == null }
        db.clearAllTables()
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(50)
        }
    }

    private fun onTop(text: String) = shell("dumpsys activity activities").lines().any { "topResumedActivity" in it && text in it }

    private fun windows() = shell("dumpsys activity activities").lines()
        .count { "* Hist" in it && "${app.packageName}/${MainActivity::class.java.name}" in it }

    @Test
    fun tappingAnAppOpensItAndNotAppFiler() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val testApp = (InstalledApps(app).query() as QueryResult.Ok).apps.firstOrNull { it.key.packageName == TEST_APP }
        assumeNotNull(testApp)
        TagRepository(db).addTag(listOf(testApp!!.key), games)
        assertTrue(widgets.setTags(widgetId, setOf(games)))
        assertTrue(WidgetDrawer.draw(app, intArrayOf(widgetId)))

        val behind = instrumentation.startActivitySync(MainActivity.open(app))
        waitFor("AppFiler") { onTop(app.packageName) }
        lateinit var view: AppWidgetHostView
        instrumentation.runOnMainSync {
            view = host.createView(behind, widgetId, manager.getAppWidgetInfo(widgetId))
            host.startListening()
        }
        lateinit var grid: GridView
        var row: View? = null
        waitFor("the app's row") {
            instrumentation.runOnMainSync {
                view.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 900, 600)
                view.findViewById<GridView>(R.id.widget_apps)?.let {
                    grid = it
                    row = it.getChildAt(0)
                }
            }
            row != null
        }
        // Android takes a tap on a whole row as a tap on the grid's item.
        instrumentation.runOnMainSync { assertTrue(grid.performItemClick(row, 0, grid.adapter.getItemId(0))) }
        waitFor("the test app") { onTop(TEST_APP) }
        Thread.sleep(500)
        assertTrue("AppFiler didn't come forward", onTop(TEST_APP))
        assertFalse("nothing of the tap is left", OpenAppActivity::class.java.name in shell("dumpsys activity recents"))
        instrumentation.runOnMainSync {
            host.stopListening()
            behind.finishAndRemoveTask()
        }
    }

    private var window: Activity? = null

    /** The widget as a home screen shows it, kept up to date by Android. It's in a real window, or nothing would scroll. */
    private fun show(): AppWidgetHostView {
        val activity = window ?: instrumentation.startActivitySync(MainActivity.open(app)).also { window = it }
        lateinit var view: AppWidgetHostView
        instrumentation.runOnMainSync {
            view = host.createView(activity, widgetId, manager.getAppWidgetInfo(widgetId))
            activity.addContentView(view, FrameLayout.LayoutParams(900, 600, Gravity.CENTER))
            host.startListening()
        }
        return view
    }

    private fun <T> AppWidgetHostView.laidOut(read: AppWidgetHostView.() -> T): T {
        var result: Result<T>? = null
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync { result = runCatching { read() } }
        return result!!.getOrThrow()
    }

    private fun AppWidgetHostView.tags() = findViewById<GridView>(R.id.widget_tags)
    private fun AppWidgetHostView.apps() = findViewById<GridView>(R.id.widget_apps)

    private fun AppWidgetHostView.selected(): List<String> = (0 until (tags()?.childCount ?: 0))
        .map { tags().getChildAt(it).findViewById<View>(R.id.widget_tag).contentDescription.toString() }
        .filter { it.endsWith(", selected") }

    /** Twelve tags with every app of the phone in each, so that both lists scroll. */
    private fun manyTags(): List<Long> {
        val apps = (InstalledApps(app).query() as QueryResult.Ok).apps.map { it.key }
        val ids = listOf(games) + (1..11).map { db.tagDao().insertTag(TagEntity(name = "Tag $it", nameKey = "tag $it", position = it)) }
        ids.forEach { TagRepository(db).addTag(apps, it) }
        assertTrue(widgets.setTags(widgetId, ids.toSet()))
        assertTrue(WidgetDrawer.draw(app, intArrayOf(widgetId)))
        return ids
    }

    private fun AppWidgetHostView.tap(position: Int) {
        // Android takes a tap on a whole row as a tap on the grid's item.
        val done = laidOut { tags().performItemClick(tags().getChildAt(position - tags().firstVisiblePosition), position, 0) }
        assertTrue(done)
    }

    @Test
    fun tappingATagShowsItsAppsFromTheTopAndLeavesTheColumn() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val ids = manyTags()
        val view = show()
        waitFor("the widget") { view.laidOut { selected() } == listOf("Games, selected") }
        view.laidOut {
            tags().setSelection(4)
            apps().setSelection(30)
        }
        val column = view.laidOut { tags().firstVisiblePosition }
        assertEquals(4, column)
        assertTrue(view.laidOut { apps().firstVisiblePosition } > 0)

        view.tap(5)
        waitFor("the tapped tag") { view.laidOut { selected() } == listOf("Tag 5, selected") }
        waitFor("its first apps") { view.laidOut { apps().firstVisiblePosition } == 0 }
        assertEquals("the column stays", column, view.laidOut { tags().firstVisiblePosition })
        assertEquals("remembered", ids[5], widgets.load(widgetId)?.widget?.selectedTagId)

        // An ordinary drawing scrolls nothing.
        view.laidOut { apps().setSelection(30) }
        val at = view.laidOut { apps().firstVisiblePosition }
        WidgetDrawer.draw(app, intArrayOf(widgetId))
        Thread.sleep(500)
        assertEquals(at, view.laidOut { apps().firstVisiblePosition })
        assertEquals(column, view.laidOut { tags().firstVisiblePosition })
    }

    @Test
    fun whenTheSelectedTagIsDeletedTheNextOneStartsAtItsTop() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val ids = manyTags()
        assertTrue(widgets.selectTag(widgetId, ids[5]))
        WidgetDrawer.draw(app, intArrayOf(widgetId), WidgetDrawer.Scroll.TAGS_TO_SHOWN)
        val view = show()
        waitFor("the widget") { view.laidOut { selected() } == listOf("Tag 5, selected") }
        view.laidOut { apps().setSelection(30) }
        assertTrue(view.laidOut { apps().firstVisiblePosition } > 0)
        db.tagDao().deleteTag(ids[5])
        WidgetDrawer.draw(app, intArrayOf(widgetId))
        waitFor("the first tag") { view.laidOut { tags().setSelection(0); selected() } == listOf("Games, selected") }
        waitFor("its first apps") { view.laidOut { apps().firstVisiblePosition } == 0 }

        // It goes on showing the first tag, but only the change scrolls.
        view.laidOut { apps().setSelection(30) }
        val at = view.laidOut { apps().firstVisiblePosition }
        WidgetDrawer.draw(app, intArrayOf(widgetId))
        Thread.sleep(700)
        assertEquals(at, view.laidOut { apps().firstVisiblePosition })
    }

    /** As after a restart: the home screen has a new view, and Android asks for a drawing. */
    @Test
    fun theSelectedTagIsInSightInANewView() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val ids = manyTags()
        assertTrue(widgets.selectTag(widgetId, ids.last()))
        WidgetDrawer.draw(app, intArrayOf(widgetId), WidgetDrawer.Scroll.TAGS_TO_SHOWN)
        val view = show()
        waitFor("the last tag") { view.laidOut { selected() } == listOf("Tag 11, selected") }
    }

    /**
     * The home screen also makes new views without asking, when it restarts
     * for example. They get the last drawing, which then followed a tap.
     */
    @Test
    fun theTappedTagIsInSightInANewViewWithoutANewDrawing() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        manyTags()
        val view = show()
        waitFor("the widget") { view.laidOut { selected() } == listOf("Games, selected") }
        view.laidOut { tags().setSelection(11) }
        view.tap(11)
        waitFor("the tapped tag") { view.laidOut { selected() } == listOf("Tag 11, selected") }
        val again = show()
        waitFor("the same tag in the new view") { again.laidOut { selected() } == listOf("Tag 11, selected") }
    }

    @Test
    fun aTappedTagOfADamagedDatabaseSaysOpenAppFiler() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        manyTags()
        val view = show()
        waitFor("the widget") { view.laidOut { selected() } == listOf("Games, selected") }
        // Known to be damaged, as SQLite would report it. Nothing is really damaged here:
        // DamagedDatabaseTest does that, and checks that nothing is written.
        runCatching { db.unlessDamaged { throw SQLiteDatabaseCorruptException("a test") } }
        view.tap(2)
        waitFor("the message") {
            view.laidOut { findViewById<TextView>(R.id.widget_message)?.let { it.visibility == View.VISIBLE && it.text == "Open AppFiler" } } == true
        }
        assertEquals("no column either", View.GONE, view.laidOut { tags().visibility })
        // AppFiler itself isn't told: the test opens the same file again.
        AppFilerDatabase.closeForTest()
    }

    @Test
    fun afterAWidgetOpenedAppFilerItsIconOpensTheSameWindow() {
        waitFor("no window left") { windows() == 0 }
        val first = instrumentation.startActivitySync(MainActivity.openTag(app, games).setData(address("appfiler-tag://$games")))
        shell(
            "am start -W -f 0x10200000 -a ${Intent.ACTION_MAIN} -c ${Intent.CATEGORY_LAUNCHER} " +
                "-n ${app.packageName}/${MainActivity::class.java.name}",
        )
        Thread.sleep(500)
        assertEquals(1, windows())
        instrumentation.runOnMainSync { first.finishAndRemoveTask() }
    }

    @Test
    fun setupClosesAtOnceForAWidgetThatIsNotOurs() {
        for ((id, closes) in listOf(widgetId to false, widgetId + 1000 to true)) {
            val monitor = Instrumentation.ActivityMonitor(WidgetSetupActivity::class.java.name, null, false)
            instrumentation.addMonitor(monitor)
            app.startActivity(
                Intent(app, WidgetSetupActivity::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            val setup = monitor.waitForActivityWithTimeout(10_000)
            assertNotNull(setup)
            Thread.sleep(300)
            assertEquals("number $id", closes, setup.isFinishing || setup.isDestroyed)
            instrumentation.runOnMainSync { setup.finish() }
            instrumentation.removeMonitor(monitor)
        }
    }

    private companion object {
        const val TEST_APP = "org.appfiler.testapp"
    }
}
