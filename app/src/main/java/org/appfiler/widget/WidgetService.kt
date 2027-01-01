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
import org.appfiler.data.WidgetRepository

/**
 * Gives a widget its apps one at a time, on Android 8 to 12. Later versions
 * get them with the update (WidgetViews). Android calls it off the main thread.
 *
 * The home screen can ask when AppFiler's process is new and nothing has been
 * drawn in it, or when the tags can't be read. So nothing here may throw, and
 * a tag never looks empty because a read failed ([rowsFor]).
 */
class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Apps(
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID),
        intent.getLongExtra(EXTRA_TAG, -1),
    )

    private inner class Apps(private val widgetId: Int, private val tagId: Long) : RemoteViewsFactory {
        private val installed = InstalledApps(this@WidgetService)
        private val views = WidgetViews(this@WidgetService, installed)

        /** Null until they're read, and if they can't be: then there's one row, "Open AppFiler". */
        private var rows: List<LaunchableApp>? = null

        private var shape = WidgetShape(this@WidgetService, 0)

        override fun onCreate() = Unit

        override fun onDestroy() = Unit

        override fun onDataSetChanged() {
            try {
                shape = WidgetDrawer.shape(this@WidgetService, widgetId)
            } catch (e: Throwable) {
                Log.w("AppFiler", "Widget: couldn't get its size", e)
            }
            // The last good rows stay if this fails.
            rowsFor(tagId, WidgetDrawer.lastDrawn(widgetId), ::read)?.let { rows = it }
        }

        private fun read(): WidgetContent? {
            try {
                val apps = presentApps(installed.query(), installed.ownPackage) ?: return null
                val data = WidgetRepository(AppFilerDatabase.get(this@WidgetService)).load(widgetId) ?: return null
                val thisTag = data.copy(widget = data.widget.copy(selectedTagId = tagId))
                return widgetContent(thisTag, apps, WidgetDrawer.iconLimit(this@WidgetService))
            } catch (e: Throwable) {
                Log.w("AppFiler", "Widget: couldn't read its apps", e)
                throw e
            }
        }

        override fun getCount(): Int = rows?.size ?: 1

        override fun getViewAt(position: Int): RemoteViews = try {
            val app = rows?.getOrNull(position)
            if (app != null) views.app(app, shape) else views.openAppFilerRow(shape)
        } catch (e: Throwable) {
            Log.w("AppFiler", "Widget: couldn't draw an app", e)
            views.openAppFilerRow(shape)
        }

        override fun getLoadingView(): RemoteViews = RemoteViews(packageName, R.layout.widget_app)

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = false
    }

    companion object {
        const val EXTRA_TAG = "org.appfiler.extra.TAG"
    }
}
