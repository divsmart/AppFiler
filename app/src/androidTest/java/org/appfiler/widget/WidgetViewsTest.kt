// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.MainActivity
import org.appfiler.R
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.QueryResult
import org.appfiler.data.AppKey
import org.appfiler.data.TagEntity
import org.appfiler.data.WidgetEntity
import org.appfiler.data.WidgetTextSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The widget's views, drawn as a home screen does, with the phone's own apps. Nothing is placed on the home screen. */
@RunWith(AndroidJUnit4::class)
class WidgetViewsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val installed = InstalledApps(context)
    private val games = TagEntity(1, "Games", "games", 0)
    private val apps = (installed.query() as QueryResult.Ok).apps

    /** The size of a cell or so on the Pixel's home screen, in dp. */
    private fun draw(
        content: WidgetContent,
        night: Boolean = false,
        width: Int = 340,
        height: Int = 200,
        fontScale: Float = 1f,
        textSize: WidgetTextSize = WidgetTextSize.SMALL,
        showNames: Boolean = true,
        showTagName: Boolean = false,
    ): View {
        lateinit var host: AppWidgetHostView
        instrumentation.runOnMainSync {
            val configuration = Configuration(context.resources.configuration).apply {
                this.fontScale = fontScale
                uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
                    if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val configured = context.createConfigurationContext(configuration)
            host = object : AppWidgetHostView(configured) {
                // As the stock home screen does: the widget gets all of its size.
                override fun setAppWidget(id: Int, info: android.appwidget.AppWidgetProviderInfo?) {
                    super.setAppWidget(id, info)
                    setPadding(0, 0, 0, 0)
                }
            }
            val several = (content as? WidgetContent.OfTag)?.tags.orEmpty().size > 1
            val shape = WidgetShape(configured, width, several, WidgetEntity(0, null, textSize, showNames, showTagName))
            // Android 8 takes the widget's resources from here.
            host.setAppWidget(0, AppWidgetManager.getInstance(context).installedProviders.first { it.provider.packageName == context.packageName })
            host.updateAppWidget(WidgetViews(configured, installed).build(0, content, shape))
            host.layOut(width, height)
        }
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync { host.layOut(width, height) }
        return host
    }

    private fun View.layOut(width: Int, height: Int) {
        val density = resources.displayMetrics.density
        val w = (width * density).toInt()
        val h = (height * density).toInt()
        measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.shows(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun appsShowWithTheirNamesInOrder() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val some = apps.take(3)
        val widget = draw(WidgetContent.Apps(games, some, 3))
        val grid = widget.findViewById<GridView>(R.id.widget_apps)
        assertEquals(3, grid.adapter.count)
        assertEquals(
            some.map { it.label },
            (0 until 3).map { i -> grid.getChildAt(i).let { it.text(R.id.widget_app_name) + " " + it.text(R.id.widget_app_name_2) }.trim() },
        )
        assertEquals("read by TalkBack", some[0].label, grid.getChildAt(0).findViewById<View>(R.id.widget_app).contentDescription)
        assertFalse(widget.shows(R.id.widget_more))
        assertFalse(widget.shows(R.id.widget_message))
    }

    /**
     * As on Android 8 to 11, which reject a whole update that sets the number
     * of columns. So each number has a layout. The names are split for the
     * same number, or they'd be cut.
     */
    @Test
    fun beforeAndroid12TheLayoutItselfHasTheColumns() {
        val old = WidgetViews(context, installed, setsColumns = false)
        val content = WidgetContent.Apps(games, apps.take(3), 3)
        val layouts = mutableSetOf<Int>()
        for (width in 60..900 step 20) {
            val shape = WidgetShape(context, width, severalTags = false)
            val update = old.build(0, content, shape)
            layouts += update.layoutId
            val grid = emptyLayout(update.layoutId).findViewById<GridView>(R.id.widget_apps)
            grid.layOut(width, 200)
            assertEquals("$width dp", shape.columns, grid.numColumns)
        }
        assertEquals("one for each number", 8, layouts.size)
    }

    /** The layout before anything is set in it. */
    private fun emptyLayout(layout: Int): View {
        lateinit var view: View
        instrumentation.runOnMainSync { view = LayoutInflater.from(context).inflate(layout, null) }
        return view
    }

    @Test
    fun aNarrowWidgetStillHasAColumnOfApps() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val grid = draw(WidgetContent.Apps(games, apps.take(3), 3), width = 76).findViewById<GridView>(R.id.widget_apps)
        assertEquals(1, grid.numColumns)
        assertTrue(grid.getChildAt(0).width >= 48 * context.resources.displayMetrics.density)
    }

    private fun named(vararg names: String) = names.map { LaunchableApp(apps.first().key, it) }

    /** At every text size, also with larger system text. */
    @Test
    fun namesBreakOnlyAtSpacesAndNeverReachTheRowBelow() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val all = named(
            "Play Books and Audiobooks", "Accrescent", "MegaGlass", "A", "Extraordinarily Long", "F-Droid", "Supercalifragilistic",
            "Église Ågot", "日本語のとても長いアプリ名", "B", "Simple Calendar Pro", "C", "D", "E", "F", "G",
        )
        for (fontScale in listOf(1f, 1.15f, 1.3f, 2f)) for (textSize in WidgetTextSize.entries) for (width in listOf(76, 252, 341)) {
            val case = "text $textSize at $fontScale, $width dp"
            val grid = draw(WidgetContent.Apps(games, all, all.size), width = width, height = 900, fontScale = fontScale, textSize = textSize)
                .findViewById<GridView>(R.id.widget_apps)
            assertTrue(case, grid.childCount > grid.numColumns)
            for (i in 0 until grid.childCount) {
                val cell = grid.getChildAt(i)
                val name = all[i].label
                val lines = listOf(R.id.widget_app_name, R.id.widget_app_name_2).map { cell.findViewById<TextView>(it) }
                lines.forEach { assertEquals("$case: $name", 1, it.lineCount) }
                assertEquals("$case: broken at a space", name, lines.joinToString(" ") { it.text }.trim())
                val row = cell.findViewById<View>(R.id.widget_app)
                assertTrue("$case: $name is inside its cell", lines.last().bottom <= row.height && row.height <= cell.height)
                val below = grid.getChildAt(i + grid.numColumns) ?: continue
                assertTrue("$case: $name ends above the next row", cell.top + row.top + lines.last().bottom < below.top)
            }
        }
    }

    @Test
    fun ordinaryLongNamesFitWhole() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        for (fontScale in listOf(1f, 1.15f, 1.3f, 2f)) for (textSize in WidgetTextSize.entries) for (width in listOf(252, 341)) {
            val grid = draw(WidgetContent.Apps(games, named("Accrescent", "MegaGlass"), 2), width = width, fontScale = fontScale, textSize = textSize)
                .findViewById<GridView>(R.id.widget_apps)
            for (i in 0 until grid.childCount) {
                val name = grid.getChildAt(i).findViewById<TextView>(R.id.widget_app_name)
                assertEquals("${name.text}, text $textSize at $fontScale, $width dp", 0, name.layout.getEllipsisCount(0))
            }
        }
    }

    private val several = listOf("Favorites", "Games", "Work and travel", "Internationalization", "A")
        .mapIndexed { i, name -> TagEntity(i + 1L, name, name.lowercase(), i) }

    private fun View.tags() = findViewById<GridView>(R.id.widget_tags)
    private fun GridView.rows() = (0 until childCount).map { getChildAt(it) }

    @Test
    fun theNameOfASingleTagIsOnTopAndCanBeTapped() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        for (content in listOf(WidgetContent.Apps(games, apps.take(3), 3), WidgetContent.NoApps(games))) {
            val widget = draw(content, showTagName = true)
            assertTrue(widget.shows(R.id.widget_title))
            assertEquals("Games", widget.text(R.id.widget_title_name))
            val title = widget.findViewById<View>(R.id.widget_title)
            assertTrue(title.hasOnClickListeners())
            assertEquals("Open Games in AppFiler", title.contentDescription)
            assertTrue("easy to tap", title.height >= (48 * context.resources.displayMetrics.density).toInt())
            assertTrue("above the apps", title.bottom <= widget.findViewById<View>(R.id.widget_apps).top || content is WidgetContent.NoApps)
            assertFalse("turned off", draw(content, showTagName = false).shows(R.id.widget_title))
        }
        assertFalse("nothing to name", draw(WidgetContent.ChooseTag, showTagName = true).shows(R.id.widget_title))
    }

    @Test
    fun withSeveralTagsThereIsNoNameOnTop() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        for (width in listOf(100, 341)) {
            assertFalse(draw(WidgetContent.Apps(several[1], apps.take(3), 3, several), width = width, showTagName = true).shows(R.id.widget_title))
        }
    }

    @Test
    fun aLongNameOnTopBreaksOnlyAtASpace() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        for (textSize in WidgetTextSize.entries) for (name in listOf("Work and travel", "Internationalization")) {
            val widget = draw(WidgetContent.Apps(games.copy(name = name), apps.take(3), 3), width = 76, textSize = textSize, showTagName = true)
            val lines = listOf(R.id.widget_title_name, R.id.widget_title_name_2).map { widget.findViewById<TextView>(it) }.filter { it.visibility == View.VISIBLE }
            lines.forEach { assertEquals(1, it.lineCount) }
            assertEquals(name, lines.joinToString(" ") { it.text })
        }
    }

    @Test
    fun namesCanBeHiddenAndTalkBackStillReadsThem() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val some = apps.take(8)
        val grid = draw(WidgetContent.Apps(games, some, 8), showNames = false).findViewById<GridView>(R.id.widget_apps)
        val named = draw(WidgetContent.Apps(games, some, 8)).findViewById<GridView>(R.id.widget_apps)
        val first = grid.getChildAt(0)
        assertEquals(View.GONE, first.findViewById<View>(R.id.widget_app_name).visibility)
        assertEquals(View.GONE, first.findViewById<View>(R.id.widget_app_name_2).visibility)
        assertEquals(some[0].label, first.findViewById<View>(R.id.widget_app).contentDescription)
        assertTrue("lower rows", first.height < named.getChildAt(0).height)
        assertTrue("easy to tap", first.height >= (48 * context.resources.displayMetrics.density).toInt())
        assertEquals("as many as fit", 5, grid.numColumns)
    }

    @Test
    fun severalTagsAreInAColumnBesideTheApps() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val widget = draw(WidgetContent.Apps(several[1], apps.take(3), 3, several), height = 600)
        val rows = widget.tags().rows()
        assertEquals(
            "read by TalkBack",
            listOf("Favorites", "Games, selected", "Work and travel", "Internationalization", "A"),
            rows.map { it.findViewById<View>(R.id.widget_tag).contentDescription },
        )
        assertEquals("bold, not only coloured", listOf(1), rows.indices.filter { rows[it].findViewById<TextView>(R.id.widget_tag_name).typeface.isBold })
        val density = context.resources.displayMetrics.density
        rows.forEach { assertTrue("easy to tap", it.height >= (48 * density).toInt()) }
        val grid = widget.findViewById<GridView>(R.id.widget_apps)
        assertEquals("the apps begin where the column ends", widget.tags().width + widget.tags().left, (grid.parent as View).left)
        assertEquals(0.3f * 340, widget.tags().width / density, 1f)
        assertFalse(widget.shows(R.id.widget_wider))
    }

    @Test
    fun theColumnStaysWhenTheTagHasNoApps() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val widget = draw(WidgetContent.NoApps(several[1], several))
        assertTrue(widget.shows(R.id.widget_tags))
        assertEquals("No apps in Games", widget.text(R.id.widget_message))
    }

    @Test
    fun aWidgetTooNarrowForTagsSaysSo() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        val narrow = draw(WidgetContent.Apps(several[1], apps.take(3), 3, several), width = 159)
        assertFalse(narrow.shows(R.id.widget_tags))
        assertTrue(narrow.shows(R.id.widget_wider))
        assertTrue("the apps are still there", narrow.findViewById<GridView>(R.id.widget_apps).childCount > 0)
        val enough = draw(WidgetContent.Apps(several[1], apps.take(3), 3, several), width = 160)
        assertTrue(enough.shows(R.id.widget_tags))
        assertFalse(enough.shows(R.id.widget_wider))
        assertFalse("one tag needs no column", draw(WidgetContent.Apps(games, apps.take(3), 3), width = 76).shows(R.id.widget_wider))
    }

    /** The same rule as for apps. "Favorites" is whole at the usual text size, in the smallest widget with a column. */
    @Test
    fun tagNamesBreakOnlyAtSpaces() {
        assumeTrue(WidgetViews.SENDS_ROWS)
        for (fontScale in listOf(1f, 1.15f, 1.3f, 2f)) for (textSize in WidgetTextSize.entries) for (width in listOf(160, 252, 341)) {
            val case = "text $textSize at $fontScale, $width dp"
            val rows = draw(WidgetContent.NoApps(several[0], several), width = width, height = 900, fontScale = fontScale, textSize = textSize).tags().rows()
            assertEquals(case, several.size, rows.size)
            rows.forEachIndexed { i, row ->
                val lines = listOf(R.id.widget_tag_name, R.id.widget_tag_name_2).map { row.findViewById<TextView>(it) }.filter { it.visibility == View.VISIBLE }
                lines.forEach { assertEquals("$case: ${several[i].name}", 1, it.lineCount) }
                assertEquals("$case: broken at a space", several[i].name, lines.joinToString(" ") { it.text })
                assertTrue("$case: ends above the next", lines.last().bottom <= (lines.last().parent as View).height)
            }
            if (fontScale <= 1f || (width >= 252 && fontScale * textSize.sp <= 18.5f)) {
                val favorites = rows[0].findViewById<TextView>(R.id.widget_tag_name)
                assertEquals("$case: Favorites is whole", 0, favorites.layout.getEllipsisCount(0))
            }
        }
    }

    @Test
    fun itSaysWhenSomeAppsAreNotShown() {
        val widget = draw(WidgetContent.Apps(games, apps.take(2), 140))
        assertTrue(widget.shows(R.id.widget_more))
        assertEquals("2 of 140 apps. See all", widget.text(R.id.widget_more))
        assertTrue(widget.findViewById<View>(R.id.widget_more).hasOnClickListeners())
    }

    @Test
    fun theMessagesCanBeTapped() {
        val expected = mapOf(
            WidgetContent.ChooseTag to "Choose tags for this widget",
            WidgetContent.NoApps(games) to "No apps in Games",
            WidgetContent.Unreadable to "Open AppFiler",
        )
        for ((content, text) in expected) {
            val widget = draw(content)
            assertEquals(text, widget.text(R.id.widget_message))
            assertTrue(text, widget.findViewById<View>(R.id.widget_message).hasOnClickListeners())
            assertFalse(text, widget.shows(R.id.widget_apps))
        }
    }

    @Test
    fun itFollowsLightAndDarkByItself() {
        val content = WidgetContent.NoApps(games)
        val colors = listOf(false, true).map { draw(content, night = it).findViewById<TextView>(R.id.widget_message).currentTextColor }
        assertEquals(listOf(0xFF1B1B1B.toInt(), 0xFFE8E8E8.toInt()), colors)
    }

    @Test
    fun onlyAnActivityWithALauncherIconIsOpened() {
        val own = context.packageName
        assertTrue(installed.isLaunchable(AppKey(own, MainActivity::class.java.name)))
        assertFalse(installed.isLaunchable(AppKey(own, WidgetSetupActivity::class.java.name)))
        assertFalse(installed.isLaunchable(AppKey("com.android.settings", "com.android.settings.NoSuchActivity")))
        assertFalse(installed.isLaunchable(AppKey("org.example.gone", "org.example.gone.Main")))
    }

    @Test
    fun whatIsTappedIsReadBack() {
        val app = LaunchableApp(AppKey("org.a", "org.a.Main"), "A")
        val intent = OpenAppActivity.intent(context, 7).apply { fillIn(OpenAppActivity.fillIn(app), 0) }
        assertEquals(app.key, OpenAppActivity.target(intent))
        assertEquals("still AppFiler's own activity", OpenAppActivity::class.java.name, intent.component?.className)
        assertNull(OpenAppActivity.target(OpenAppActivity.intent(context, 7)))
    }

    @Test
    fun aNumberThatIsNoWidgetOfOursIsRefused() {
        assertFalse(AppFilerWidget.isPlaced(context, 0))
        assertFalse(AppFilerWidget.isPlaced(context, Int.MAX_VALUE))
    }

    @Test
    fun theWidgetIsInTheLaunchersListAndNotOnTheLockScreen() {
        val info = AppWidgetManager.getInstance(context)
            .getInstalledProvidersForPackage(context.packageName, null).single()
        assertEquals(WidgetSetupActivity::class.java.name, info.configure.className)
        if (android.os.Build.VERSION.SDK_INT >= 36) {
            assertEquals(1 or 8, info.widgetCategory) // home_screen and not_keyguard
        }
    }
}
