// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.WidgetRepository

/**
 * Android's messages about the widgets: draw them, or they were removed. It
 * listens to nothing else, and never hears of apps being installed or removed.
 *
 * Renaming this class would remove everyone's placed widgets.
 */
class AppFilerWidget : AppWidgetProvider() {
    /** A widget was added, the phone restarted, or AppFiler was updated. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        // Keeps the process going until the drawing is done.
        val pending = goAsync()
        WidgetDrawer.drawLater(context, widgetIds, askedByAndroid = true).invokeOnCompletion { pending.finish() }
    }

    /** It was resized, so other names fit, and maybe another number of columns. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, widgetId: Int, options: Bundle) {
        val pending = goAsync()
        WidgetDrawer.drawLater(context, intArrayOf(widgetId)).invokeOnCompletion { pending.finish() }
    }

    override fun onDeleted(context: Context, widgetIds: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        WidgetDrawer.forget(widgetIds)
        WidgetDrawer.run("forget a removed widget") {
            WidgetRepository(AppFilerDatabase.get(app)).delete(widgetIds.asList())
        }.invokeOnCompletion { pending.finish() }
    }

    companion object {
        /** Whether [widgetId] is one of AppFiler's own placed widgets. */
        fun isPlaced(context: Context, widgetId: Int): Boolean =
            widgetId in AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, AppFilerWidget::class.java))
    }
}
