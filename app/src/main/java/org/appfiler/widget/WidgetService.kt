// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import org.appfiler.R
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.InstalledApps
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagEntity
import org.appfiler.data.WidgetEntity
import org.appfiler.data.WidgetRepository

/**
 * Gives a widget its tags and its apps one at a time, on Android 8 to 12.
 * Later versions get them with the update (WidgetViews). Android calls it off
 * the main thread.
 *
 * The home screen can ask when AppFiler's process is new and nothing has been
 * drawn in it, or when the tags can't be read. So nothing here may throw, and
 * a tag never looks empty because a read failed ([rowsFor]).
 */
class WidgetService : RemoteViewsService() {
    /** An address without a tag is the tag column's. */
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return if (intent.hasExtra(EXTRA_TAG)) Apps(widgetId, intent.getLongExtra(EXTRA_TAG, 0)) else Tags(widgetId)
    }

    private abstract inner class Rows(protected val widgetId: Int) : RemoteViewsFactory {
        protected val installed = InstalledApps(this@WidgetService)
        protected val views = WidgetViews(this@WidgetService, installed)
        protected var shape = WidgetShape(this@WidgetService, 0, severalTags = false)
            private set

        /** Null if it fails, in any way. */
        protected fun <T> orNull(what: String, block: () -> T?): T? = try {
            block()
        } catch (e: Throwable) {
            Log.w("AppFiler", "Widget: couldn't $what", e)
            null
        }

        protected fun measure(severalTags: Boolean, widget: WidgetEntity?) {
            if (widget == null) return
            orNull("get its size") { WidgetDrawer.shape(this@WidgetService, widgetId, severalTags, widget) }?.let { shape = it }
        }

        protected fun load() = WidgetRepository(AppFilerDatabase.get(this@WidgetService)).load(widgetId)

        override fun onCreate() = Unit

        override fun onDestroy() = Unit

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = false
    }

    private inner class Apps(widgetId: Int, private val tagId: Long) : Rows(widgetId) {
        /** Null until they're read, and if they can't be: then there's one row, "Open AppFiler". */
        private var rows: List<LaunchableApp>? = null

        /** The last good rows stay if this fails. */
        override fun onDataSetChanged() {
            val drawn = WidgetDrawer.lastDrawn(widgetId)
            var tags = drawn?.content?.tags
            var widget = drawn?.widget
            val read = rowsFor(tagId, drawn?.content) {
                orNull("read its apps") {
                    val apps = presentApps(installed.query(), installed.ownPackage) ?: return@orNull null
                    val data = load() ?: return@orNull null
                    val content = widgetContent(
                        data.copy(widget = data.widget.copy(selectedTagId = tagId)),
                        apps,
                        WidgetDrawer.iconLimit(this@WidgetService),
                    )
                    tags = data.widgetTags
                    widget = data.widget
                    content
                }
            }
            if (read != null) rows = read
            measure(severalTags = tags.orEmpty().size > 1, widget)
        }

        override fun getCount(): Int = rows?.size ?: 1

        override fun getViewAt(position: Int): RemoteViews =
            rows?.getOrNull(position)?.let { app -> orNull("draw an app") { views.app(app, shape) } } ?: views.openAppFilerRow(shape)

        override fun getLoadingView(): RemoteViews = RemoteViews(packageName, R.layout.widget_app)

        override fun getViewTypeCount(): Int = 1
    }

    /** If the tags can't be read, the column is empty until the next drawing, and the apps' list says "Open AppFiler". */
    private inner class Tags(widgetId: Int) : Rows(widgetId) {
        private var rows: List<TagEntity> = emptyList()
        private var shown: TagEntity? = null

        override fun onDataSetChanged() {
            val drawn = WidgetDrawer.lastDrawn(widgetId)
            var widget = drawn?.widget
            if (drawn != null) {
                rows = drawn.content.tags
                shown = drawn.content.tag
            } else {
                orNull("read its tags") { load() }?.let {
                    rows = it.widgetTags
                    shown = it.shownTag
                    widget = it.widget
                }
            }
            measure(severalTags = rows.size > 1, widget)
        }

        override fun getCount(): Int = rows.size

        override fun getViewAt(position: Int): RemoteViews =
            rows.getOrNull(position)?.let { tag -> orNull("draw a tag") { views.tag(tag, tag == shown, shape) } } ?: loadingView

        override fun getLoadingView(): RemoteViews = RemoteViews(packageName, R.layout.widget_tag)

        /** The selected one has its own layout. */
        override fun getViewTypeCount(): Int = 2
    }

    companion object {
        const val EXTRA_TAG = "org.appfiler.extra.TAG"
    }
}
