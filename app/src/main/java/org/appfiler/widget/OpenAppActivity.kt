// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import org.appfiler.MainActivity
import org.appfiler.R
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.openApp
import org.appfiler.data.AppKey

/**
 * Opens the app tapped in a widget, and ends at once without showing anything.
 * The home-screen app fills in which app, so it's checked: only an activity
 * with a launcher icon is ever started.
 *
 * It has a task of its own, so a tap never brings AppFiler's window forward.
 */
class OpenAppActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_OPEN_APPFILER, false)) {
            startActivity(MainActivity.open(this))
            finish()
            return
        }
        val key = target(intent)
        if (key == null || !InstalledApps(this).isLaunchable(key) || !openApp(this, key)) {
            val name = intent.getStringExtra(EXTRA_LABEL).orEmpty()
            Toast.makeText(this, getString(R.string.open_app_failed, name), Toast.LENGTH_SHORT).show()
        }
        // The apps may have changed since the widget was drawn.
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (AppFilerWidget.isPlaced(this, widgetId)) WidgetDrawer.drawLater(this, intArrayOf(widgetId))
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "org.appfiler.extra.PACKAGE"
        private const val EXTRA_ACTIVITY = "org.appfiler.extra.ACTIVITY"
        private const val EXTRA_LABEL = "org.appfiler.extra.LABEL"

        private const val EXTRA_OPEN_APPFILER = "org.appfiler.extra.OPEN_APPFILER"

        fun intent(context: Context, widgetId: Int): Intent = Intent(context, OpenAppActivity::class.java)
            .setData(address("appfiler-widget://$widgetId"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun fillIn(app: LaunchableApp): Intent = Intent()
            .putExtra(EXTRA_PACKAGE, app.key.packageName)
            .putExtra(EXTRA_ACTIVITY, app.key.activityName)
            .putExtra(EXTRA_LABEL, app.label)

        /** For the row that says "Open AppFiler". */
        fun fillInAppFiler(): Intent = Intent().putExtra(EXTRA_OPEN_APPFILER, true)

        internal fun target(intent: Intent): AppKey? {
            return AppKey(intent.getStringExtra(EXTRA_PACKAGE) ?: return null, intent.getStringExtra(EXTRA_ACTIVITY) ?: return null)
        }
    }
}
