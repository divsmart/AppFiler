// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.QueryResult
import org.appfiler.data.TagEntity
import org.appfiler.data.WidgetData
import org.appfiler.ui.AppListItem
import org.appfiler.ui.appsByTag

// What a widget shows (docs/plans/milestone-3.md, §3 and §5). Plain Kotlin,
// so the rules are JVM tests.

sealed interface WidgetContent {
    /** Not set up yet, or its tags are gone. */
    data object ChooseTag : WidgetContent

    /** The tags or the apps couldn't be read, and there's nothing older to show. */
    data object Unreadable : WidgetContent

    /** The widget shows [tag], one of its [tags]. With more than one, they're in a column beside the apps. */
    sealed interface OfTag : WidgetContent {
        val tag: TagEntity
        val tags: List<TagEntity>
    }

    /** The tag has no app that can be shown. */
    data class NoApps(override val tag: TagEntity, override val tags: List<TagEntity> = listOf(tag)) : OfTag

    /** The first [shown] of the tag's [total] apps, in the tag's own order. */
    data class Apps(
        override val tag: TagEntity,
        val shown: List<LaunchableApp>,
        val total: Int,
        override val tags: List<TagEntity> = listOf(tag),
    ) : OfTag
}

/**
 * What to draw, with at most [limit] icons. Only the apps in [present] are
 * shown or counted. An app missing from it is left out and nothing more: the
 * widget never decides that an app is uninstalled.
 */
fun widgetContent(data: WidgetData?, present: List<LaunchableApp>, limit: Int): WidgetContent {
    val tag = data?.shownTag ?: return WidgetContent.ChooseTag
    val tags = data.widgetTags
    val apps = appsByTag(listOf(tag), data.assignments, present.map { AppListItem(it, emptyList()) })
        .getValue(tag.id).map { it.app }
    return if (apps.isEmpty()) WidgetContent.NoApps(tag, tags) else WidgetContent.Apps(tag, apps.take(limit), apps.size, tags)
}

/**
 * The apps to draw from, or null if the widget must keep what it shows: the
 * query failed, or doesn't include AppFiler itself, as a real one always does.
 */
fun presentApps(query: QueryResult, ownPackage: String): List<LaunchableApp>? =
    (query as? QueryResult.Ok)?.apps?.takeIf { apps -> apps.any { it.key.packageName == ownPackage } }

/**
 * What [WidgetService] lists for a tag: the rows of the last drawing if
 * they're still in memory ([drawn]), or else what [read] gives now. Null if
 * that fails, in any way: then the list says "Open AppFiler". An empty list
 * always means that the tag was read, and has no app to show.
 */
fun rowsFor(tagId: Long, drawn: WidgetContent.OfTag?, read: () -> WidgetContent?): List<LaunchableApp>? {
    if (drawn != null && drawn.tag.id == tagId) return (drawn as? WidgetContent.Apps)?.shown.orEmpty()
    val content = try {
        read() ?: return null
    } catch (e: Throwable) {
        return null
    }
    return (content as? WidgetContent.Apps)?.shown.orEmpty()
}

/** The size of a widget's icons, in dp. The same as in res/layout/widget_app.xml. */
const val WIDGET_ICON_DP = 48

/** An icon's width and height in pixels. */
fun widgetIconPx(density: Float): Int = Math.round(WIDGET_ICON_DP * density)

/**
 * How many icons one widget gets, on a display of [width] × [height] pixels
 * as it is now. Android refuses an update whose images take more than 6 bytes
 * for each pixel of the display. AppFiler uses half: Android works its limit
 * out only when the phone starts, so it can be lower than the display now
 * suggests, after a change of resolution or on a folding phone.
 */
fun widgetIconLimit(width: Int, height: Int, density: Float): Int {
    val icon = widgetIconPx(density).toLong().let { it * it } * BYTES_PER_PIXEL
    return (ANDROID_BYTES_PER_PIXEL * width * height / 2 / icon).toInt().coerceAtLeast(1)
}

private const val BYTES_PER_PIXEL = 4L
private const val ANDROID_BYTES_PER_PIXEL = 6L
