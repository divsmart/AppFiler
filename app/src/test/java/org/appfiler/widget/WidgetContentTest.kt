// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.QueryResult
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.TagEntity
import org.appfiler.data.TagSource
import org.appfiler.data.WidgetData
import org.appfiler.data.WidgetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a widget shows, on the JVM. */
class WidgetContentTest {
    private val games = TagEntity(1, "Games", "games", 0)
    private val work = TagEntity(2, "Work", "work", 1)
    private val apps = ('a'..'e').map { app("$it") }

    private fun app(name: String) = LaunchableApp(AppKey("org.$name", "org.$name.Main"), name)

    private fun rows(tag: TagEntity, vararg names: String) =
        names.mapIndexed { i, name -> AppTagEntity("org.$name", "org.$name.Main", tag.id, i, TagSource.USER) }

    private fun data(assignments: List<AppTagEntity>, tagIds: Set<Long> = setOf(1), selected: Long? = null) =
        WidgetData(WidgetEntity(7, selected), tagIds, listOf(games, work), assignments)

    private fun shown(content: WidgetContent) = (content as WidgetContent.Apps).shown.map { it.label }

    @Test
    fun `the tag's apps show in the tag's own order`() {
        val content = widgetContent(data(rows(games, "c", "a", "b")), apps, 10)
        assertEquals(listOf("c", "a", "b"), shown(content))
        assertEquals(3, (content as WidgetContent.Apps).total)
    }

    @Test
    fun `an app that isn't there now is neither shown nor counted`() {
        val content = widgetContent(data(rows(games, "c", "gone", "b")), apps, 10)
        assertEquals(listOf("c", "b"), shown(content))
        assertEquals(2, (content as WidgetContent.Apps).total)
    }

    @Test
    fun `over the limit, the first ones show and all are counted`() {
        val content = widgetContent(data(rows(games, "e", "d", "c", "b", "a")), apps, 2)
        assertEquals(listOf("e", "d"), shown(content))
        assertEquals(5, (content as WidgetContent.Apps).total)
    }

    @Test
    fun `a widget without settings or without a tag asks for one`() {
        assertEquals(WidgetContent.ChooseTag, widgetContent(null, apps, 10))
        assertEquals(WidgetContent.ChooseTag, widgetContent(data(emptyList(), tagIds = emptySet()), apps, 10))
        assertEquals("its tag was deleted", WidgetContent.ChooseTag, widgetContent(data(emptyList(), tagIds = setOf(9)), apps, 10))
    }

    @Test
    fun `a tag without an app to show says so`() {
        assertEquals(WidgetContent.NoApps(games), widgetContent(data(emptyList()), apps, 10))
        assertEquals(WidgetContent.NoApps(games), widgetContent(data(rows(games, "gone")), apps, 10))
    }

    @Test
    fun `the selected tag shows, and the first one if it was deleted`() {
        val both = rows(games, "a") + rows(work, "b")
        assertEquals(listOf("b"), shown(widgetContent(data(both, setOf(1, 2), selected = 2), apps, 10)))
        assertEquals(listOf("a"), shown(widgetContent(data(both, setOf(1, 2), selected = 9), apps, 10)))
        assertEquals(listOf("a"), shown(widgetContent(data(both, setOf(1, 2)), apps, 10)))
    }

    @Test
    fun `a widget's own tags come with it, in AppFiler's order`() {
        val content = widgetContent(data(rows(work, "b"), setOf(2, 1), selected = 2), apps, 10) as WidgetContent.OfTag
        assertEquals(listOf(games, work), content.tags)
        assertEquals(work, content.tag)
        val empty = widgetContent(data(rows(work, "b"), setOf(2, 1)), apps, 10)
        assertEquals("also when the selected one is empty", WidgetContent.NoApps(games, listOf(games, work)), empty)
        assertEquals("not the others", listOf(work), (widgetContent(data(emptyList(), setOf(2)), apps, 10) as WidgetContent.OfTag).tags)
    }

    @Test
    fun `a failed, empty or implausible query is never drawn`() {
        assertNull(presentApps(QueryResult.Failed, "org.a"))
        assertNull(presentApps(QueryResult.Ok(emptyList()), "org.a"))
        assertNull("without AppFiler itself", presentApps(QueryResult.Ok(apps), "org.appfiler"))
        assertEquals(apps, presentApps(QueryResult.Ok(apps), "org.a"))
    }

    @Test
    fun `how many icons fit follows the display's size and density`() {
        assertEquals("Pixel 8a, default setting", 122, widgetIconLimit(1080, 2400, 2.625f))
        assertEquals("the same held sideways", 122, widgetIconLimit(2400, 1080, 2.625f))
        assertEquals("a larger display size: bigger icons, so fewer", 77, widgetIconLimit(1080, 2400, 3.28125f))
        assertEquals("a small phone", 75, widgetIconLimit(720, 1280, 2f))
        assertEquals("never none", 1, widgetIconLimit(10, 10, 4f))
    }

    @Test
    fun `the icons never take more than half of what Android allows`() {
        for ((width, height, density) in listOf(Triple(1080, 2400, 2.875f), Triple(720, 1280, 2f), Triple(1440, 3120, 3.5f), Triple(2208, 1840, 2.6f))) {
            val px = widgetIconPx(density).toLong()
            val used = widgetIconLimit(width, height, density) * px * px * 4
            assertTrue("$width x $height: $used", used <= 3L * width * height)
        }
    }

    @Test
    fun `a refused update is tried again with half as many, and one refusal too many is reported`() {
        val tried = mutableListOf<Int>()
        sendWithFewerIfRefused(100) { limit ->
            tried += limit
            require(limit <= 30)
        }
        assertEquals(listOf(100, 50, 25), tried)
        assertThrows(IllegalArgumentException::class.java) { sendWithFewerIfRefused(4) { require(false) } }
    }

    @Test
    fun `the service gives the rows that were drawn, without reading again`() {
        val drawn = WidgetContent.Apps(games, apps.take(2), 2)
        assertEquals(apps.take(2), rowsFor(games.id, drawn) { error("not read") })
        assertEquals("drawn as empty", emptyList<LaunchableApp>(), rowsFor(games.id, WidgetContent.NoApps(games)) { error("not read") })
    }

    @Test
    fun `in a new process, or for another tag, the service reads`() {
        val read = WidgetContent.Apps(work, apps.drop(3), 2)
        assertEquals(apps.drop(3), rowsFor(work.id, null) { read })
        assertEquals(apps.drop(3), rowsFor(work.id, WidgetContent.Apps(games, apps, 5)) { read })
    }

    @Test
    fun `a failed read is never an empty tag`() {
        assertNull(rowsFor(games.id, null) { null })
        assertNull(rowsFor(games.id, null) { throw IllegalStateException() })
        assertNull("an error, not only an exception", rowsFor(games.id, null) { throw OutOfMemoryError() })
        assertEquals("read, and really empty", emptyList<LaunchableApp>(), rowsFor(games.id, null) { WidgetContent.NoApps(games) })
    }
}
