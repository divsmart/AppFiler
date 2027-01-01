// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import org.appfiler.apps.LaunchableApp
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.TagEntity
import org.appfiler.data.TagSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale

class AppListTest {
    private fun app(label: String, pkg: String = "org.${label.lowercase()}", activity: String = "$pkg.Main") =
        LaunchableApp(AppKey(pkg, activity), label)

    private fun labels(apps: List<LaunchableApp>) = apps.map { it.label }

    @Test
    fun `apps sort alphabetically for the language, not by code point`() {
        val apps = listOf("Zoom", "éclair", "apple", "Eclair", "Banana", "Öl", "Orange").map { app(it) }
        // By code point this would be: Banana, Eclair, Orange, Zoom, apple, éclair, Öl.
        assertEquals(
            listOf("apple", "Banana", "Eclair", "éclair", "Öl", "Orange", "Zoom"),
            labels(sortApps(apps, Collator.getInstance(Locale.FRENCH))),
        )
    }

    @Test
    fun `case doesn't split the list in two`() {
        val apps = listOf("signal", "Calendar", "camera", "Settings").map { app(it) }
        assertEquals(
            listOf("Calendar", "camera", "Settings", "signal"),
            labels(sortApps(apps, Collator.getInstance(Locale.ENGLISH))),
        )
    }

    @Test
    fun `apps with the same label keep a stable order, by package then activity`() {
        val photo = app("Camera", "org.camera", "org.camera.Photo")
        val video = app("Camera", "org.camera", "org.camera.Video")
        val other = app("Camera", "com.other", "com.other.Main")
        assertEquals(
            listOf(other, photo, video),
            sortApps(listOf(video, photo, other), Collator.getInstance(Locale.ENGLISH)),
        )
    }

    @Test
    fun `the hint shows only while nothing is tagged`() {
        assertTrue(showHint(emptyList()))
        assertFalse(showHint(listOf(AppTagEntity("org.a", "org.a.Main", 1, 0, TagSource.USER))))
    }

    @Test
    fun `the long-press hint hides while selecting and returns when selection ends`() {
        assertTrue(showLongPressHint(Filter.All, showHint = true, loaded = true, selecting = false))
        assertFalse("hidden while selecting", showLongPressHint(Filter.All, showHint = true, loaded = true, selecting = true))
        assertTrue("back when selection ends, nothing tagged", showLongPressHint(Filter.All, showHint = true, loaded = true, selecting = false))
        assertFalse("not once something is tagged", showLongPressHint(Filter.All, showHint = false, loaded = true, selecting = false))
        assertFalse("not in a tag view", showLongPressHint(Filter.Tag(1), showHint = true, loaded = true, selecting = false))
        assertFalse("not in Untagged", showLongPressHint(Filter.Untagged, showHint = true, loaded = true, selecting = false))
        assertFalse("not before the list loads", showLongPressHint(Filter.All, showHint = true, loaded = false, selecting = false))
    }

    @Test
    fun `each app's tags come in tag order`() {
        val tags = listOf(TagEntity(3, "Work", "work", 0), TagEntity(1, "Chat", "chat", 1))
        val a = AppKey("org.a", "org.a.Main")
        val assignments = listOf(
            AppTagEntity(a.packageName, a.activityName, 1, 0, TagSource.USER),
            AppTagEntity(a.packageName, a.activityName, 3, 5, TagSource.RULE),
        )
        assertEquals(mapOf(a to listOf("Work", "Chat")), tagNamesByApp(tags, assignments))
    }
}
