// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import org.appfiler.apps.LaunchableApp
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.TagEntity
import org.appfiler.data.TagSource
import org.junit.Assert.assertEquals
import org.junit.Test

/** The filter state and the tag views, on the JVM. */
class TagViewsTest {
    private val games = TagEntity(1, "Games", "games", 0)
    private val work = TagEntity(2, "Work", "work", 1)

    private fun item(name: String) = AppListItem(LaunchableApp(AppKey("org.$name", "org.$name.Main"), name), emptyList())

    private fun row(item: AppListItem, tag: TagEntity, position: Int) =
        AppTagEntity(item.app.key.packageName, item.app.key.activityName, tag.id, position, TagSource.USER)

    @Test
    fun `All stays All`() {
        assertEquals(Filter.All, resolveFilter(Filter.All, emptyList()))
        assertEquals(Filter.All, resolveFilter(Filter.All, listOf(games)))
    }

    @Test
    fun `a selected tag that exists stays selected`() {
        assertEquals(Filter.Tag(1), resolveFilter(Filter.Tag(1), listOf(games, work)))
    }

    @Test
    fun `when the selected tag is deleted, the view falls back to All`() {
        assertEquals(Filter.All, resolveFilter(Filter.Tag(1), listOf(work)))
        assertEquals(Filter.All, resolveFilter(Filter.Tag(1), emptyList()))
    }

    @Test
    fun `Untagged stays selected while there are tags, and falls back to All without any`() {
        assertEquals(Filter.Untagged, resolveFilter(Filter.Untagged, listOf(games)))
        assertEquals(Filter.All, resolveFilter(Filter.Untagged, emptyList()))
    }

    @Test
    fun `Untagged lists only the apps without a tag, in the list's order`() {
        val a = item("a")
        val b = item("b").copy(tags = listOf("Games"))
        val c = item("c")
        assertEquals(listOf(a, c), untaggedApps(listOf(a, b, c)))
        assertEquals(emptyList<AppListItem>(), untaggedApps(listOf(b)))
    }

    @Test
    fun `a tag's apps come in the tag's order, gaps allowed, not alphabetically`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")
        val rows = listOf(row(a, games, 9), row(b, games, 0), row(c, games, 4))
        assertEquals(listOf(b, c, a), appsByTag(listOf(games), rows, listOf(a, b, c))[games.id])
    }

    @Test
    fun `a hidden app is left out of the view and keeps its place for when it's back`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")
        val rows = listOf(row(a, games, 0), row(b, games, 1), row(c, games, 2))
        // b is disabled: not in the launcher query, so not present.
        assertEquals(listOf(a, c), appsByTag(listOf(games), rows, listOf(a, c))[games.id])
        // Back: in the middle again.
        assertEquals(listOf(a, b, c), appsByTag(listOf(games), rows, listOf(a, b, c))[games.id])
    }

    @Test
    fun `every tag has a view, empty ones included, and counts include hidden apps`() {
        val a = item("a")
        val hidden = item("hidden")
        val rows = listOf(row(a, games, 0), row(hidden, games, 1))
        val views = appsByTag(listOf(games, work), rows, listOf(a))
        assertEquals(listOf(a), views[games.id])
        assertEquals(emptyList<AppListItem>(), views[work.id])
        assertEquals(mapOf(games.id to 2, work.id to 0), appCounts(listOf(games, work), rows))
    }

    @Test
    fun `a row shows every tag in All, and only the other tags in a tag's view`() {
        val both = item("a").copy(tags = listOf("Games", "Work"))
        assertEquals(listOf("Games", "Work"), tagsOnRow(both, null))
        assertEquals(listOf("Work"), tagsOnRow(both, games))
        assertEquals(emptyList<String>(), tagsOnRow(both.copy(tags = listOf("Games")), games))
    }
}
