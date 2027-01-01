// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.appfiler.R
import org.appfiler.apps.InstalledApps
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.WidgetRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * Draws the placed widgets. It only reads. If the tags or the apps can't be
 * read, nothing is sent, so each widget keeps what it shows, unless Android
 * asked for the drawing: then the home screen usually has nothing to keep, as
 * after a restart, and the widget says "Open AppFiler". A damaged database is
 * left alone: AppFiler sets it aside when it's next opened.
 */
object WidgetDrawer {
    /** One thing at a time, in order, so an older drawing never replaces a newer one. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** Runs [block] off the main thread, after the drawings already asked for. A failure changes nothing. */
    fun run(what: String, block: () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: Exception) {
            Log.w("AppFiler", "Widget: couldn't $what", e)
        }
    }

    /** What each widget was last drawn with, for [WidgetService]: only while this process lives, and only where it's used. */
    private val drawn = ConcurrentHashMap<Int, WidgetContent.Apps>()

    fun lastDrawn(widgetId: Int): WidgetContent.Apps? = drawn[widgetId]

    fun forget(widgetIds: IntArray) = widgetIds.forEach { drawn.remove(it) }

    /** [askedByAndroid]: the home screen may have nothing to keep if this fails. */
    fun drawLater(context: Context, widgetIds: IntArray, askedByAndroid: Boolean = false): Job {
        val app = context.applicationContext
        return run("draw") {
            val done = try {
                draw(app, widgetIds)
            } catch (e: Exception) {
                Log.w("AppFiler", "Widget: couldn't read the tags", e)
                false
            }
            if (!done && askedByAndroid) {
                val views = WidgetViews(app, InstalledApps(app))
                widgetIds.forEach { AppWidgetManager.getInstance(app).updateAppWidget(it, views.build(it, WidgetContent.Unreadable, shape(app, it))) }
            }
        }
    }

    /** False if the apps can't be read. Blocks, so not on the main thread. */
    internal fun draw(context: Context, widgetIds: IntArray): Boolean {
        if (widgetIds.isEmpty()) return true
        val installed = InstalledApps(context)
        val apps = presentApps(installed.query(), installed.ownPackage) ?: return false
        val repository = WidgetRepository(AppFilerDatabase.get(context))
        val manager = AppWidgetManager.getInstance(context)
        val views = WidgetViews(context, installed)
        // All read before anything is sent: a failure then changes no widget.
        val read = widgetIds.associateWith(repository::load)
        for ((id, data) in read) {
            val shape = shape(context, id)
            sendWithFewerIfRefused(iconLimit(context)) { limit ->
                val content = widgetContent(data, apps, limit)
                if (!WidgetViews.SENDS_ROWS) {
                    if (content is WidgetContent.Apps) drawn[id] = content else drawn.remove(id)
                }
                manager.updateAppWidget(id, views.build(id, content, shape))
            }
            // The service's list keeps its rows until it's told that they
            // changed. The new ones are in [drawn] by now.
            if (!WidgetViews.SENDS_ROWS) @Suppress("DEPRECATION") manager.notifyAppWidgetViewDataChanged(id, R.id.widget_apps)
        }
        return true
    }

    internal fun shape(context: Context, widgetId: Int): WidgetShape =
        WidgetShape.of(context, AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId))

    /** Worked out at every drawing, from the display as it is now. */
    internal fun iconLimit(context: Context): Int {
        val size = Point()
        // The same measure as Android's own limit.
        @Suppress("DEPRECATION")
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        return widgetIconLimit(size.x, size.y, context.resources.displayMetrics.density)
    }
}

/** Sends with [limit] icons. If Android refuses, for using too much memory, tries half as many, down to one. */
internal fun sendWithFewerIfRefused(limit: Int, send: (Int) -> Unit) {
    var next = limit
    while (true) {
        try {
            return send(next)
        } catch (e: IllegalArgumentException) {
            if (next <= 1) throw e
            next /= 2
        }
    }
}
