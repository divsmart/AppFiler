// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagEntity
import org.appfiler.data.WidgetRepository

/**
 * Android's messages about the widgets: draw them, or they were removed. And
 * taps on a tag, which only the widget itself can send. It listens to nothing
 * else, and never hears of apps being installed or removed.
 *
 * Renaming this class would remove everyone's placed widgets.
 */
class AppFilerWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TAG) return super.onReceive(context, intent)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (!intent.hasExtra(EXTRA_TAG) || !isPlaced(context, widgetId)) return
        val pending = goAsync()
        WidgetDrawer.showTag(context, widgetId, intent.getLongExtra(EXTRA_TAG, 0)).invokeOnCompletion { pending.finish() }
    }

    /** A widget was added, the phone restarted, or AppFiler was updated. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        // Keeps the process going until the drawing is done.
        val pending = goAsync()
        WidgetDrawer.drawForAndroid(context, widgetIds).invokeOnCompletion { pending.finish() }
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
        private const val ACTION_TAG = "org.appfiler.action.WIDGET_TAG"
        private const val EXTRA_TAG = "org.appfiler.extra.TAG"

        /** What a tap on any tag sends. [fillIn] adds which one. */
        fun tagTapped(context: Context, widgetId: Int): Intent = Intent(context, AppFilerWidget::class.java)
            .setAction(ACTION_TAG)
            .setData(address("appfiler-widget://$widgetId"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            // The person is waiting, so it isn't held back.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

        fun fillIn(tag: TagEntity): Intent = Intent().putExtra(EXTRA_TAG, tag.id)

        /** Whether [widgetId] is one of AppFiler's own placed widgets. */
        fun isPlaced(context: Context, widgetId: Int): Boolean =
            widgetId in placed(context)

        /** The numbers of AppFiler's widgets on the home screen. */
        fun placed(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, AppFilerWidget::class.java))
    }
}
