// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.app.Application
import android.app.Instrumentation
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.widget.GridView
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
    private val db = AppFilerDatabase.get(app)
    private val widgets = WidgetRepository(db)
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
