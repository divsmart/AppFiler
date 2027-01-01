// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ChecksSdkIntAtLeast
import org.appfiler.MainActivity
import org.appfiler.R
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.data.TagEntity
import org.appfiler.ui.drawIcon

/** Turns a widget's content into the views that the home-screen app draws. */
internal class WidgetViews(
    private val context: Context,
    private val installed: InstalledApps,
    /** Android 12 and later let a widget set a grid's columns. Before that, they reject the whole update. */
    private val setsColumns: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
) {
    private val iconPx = widgetIconPx(context.resources.displayMetrics.density)

    fun build(
        widgetId: Int,
        content: WidgetContent,
        shape: WidgetShape,
        scroll: WidgetDrawer.Scroll = WidgetDrawer.Scroll.NOTHING,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layout(shape.columns))
        // Every view is set every time: the home screen reuses the old ones.
        views.setViewVisibility(R.id.widget_apps, if (content is WidgetContent.Apps) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_message, if (content is WidgetContent.Apps) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_more, View.GONE)
        val tooNarrow = content is WidgetContent.OfTag && shape.tooNarrowForTags
        views.setViewVisibility(R.id.widget_wider, if (tooNarrow) View.VISIBLE else View.GONE)
        setTitle(views, content, shape)
        setTags(views, widgetId, content, shape)
        when (content) {
            WidgetContent.ChooseTag -> {
                views.setTextViewText(R.id.widget_message, context.getString(R.string.widget_choose_tag))
                views.setOnClickPendingIntent(R.id.widget_message, openSetup(widgetId))
            }
            WidgetContent.Unreadable -> {
                views.setTextViewText(R.id.widget_message, context.getString(R.string.widget_open_appfiler))
                views.setOnClickPendingIntent(R.id.widget_message, fixed(MainActivity.open(context)))
            }
            is WidgetContent.NoApps -> {
                views.setTextViewText(R.id.widget_message, context.getString(R.string.widget_no_apps, content.tag.name))
                views.setOnClickPendingIntent(R.id.widget_message, openTag(content.tag))
            }
            is WidgetContent.Apps -> {
                setApps(views, widgetId, content, shape)
                if (content.shown.size < content.total) {
                    views.setViewVisibility(R.id.widget_more, View.VISIBLE)
                    views.setTextViewText(
                        R.id.widget_more,
                        context.resources.getQuantityString(R.plurals.widget_more, content.total, content.shown.size, content.total),
                    )
                    views.setOnClickPendingIntent(R.id.widget_more, openTag(content.tag))
                }
            }
        }
        // Last, once the lists have their new rows.
        if (scroll == WidgetDrawer.Scroll.APPS_TO_TOP && content is WidgetContent.Apps) views.setScrollPosition(R.id.widget_apps, 0)
        // After a tap too, though that tag is in sight already: the home screen
        // may put this same drawing into a new view, whose column is at its top.
        if (scroll != WidgetDrawer.Scroll.NOTHING && content is WidgetContent.OfTag && shape.tagColumn != null) {
            views.setScrollPosition(R.id.widget_tags, content.tags.indexOf(content.tag))
        }
        return views
    }

    /** Where the number of columns can't be set, each has a layout. An unknown one is left to the grid, in either case. */
    private fun layout(columns: Int): Int = if (setsColumns) R.layout.widget else when (columns) {
        1 -> R.layout.widget_columns_1
        2 -> R.layout.widget_columns_2
        3 -> R.layout.widget_columns_3
        4 -> R.layout.widget_columns_4
        5 -> R.layout.widget_columns_5
        6 -> R.layout.widget_columns_6
        7 -> R.layout.widget_columns_7
        8 -> R.layout.widget_columns_8
        else -> R.layout.widget
    }

    /** The tag's name on top, which opens the tag in AppFiler. */
    private fun setTitle(views: RemoteViews, content: WidgetContent, shape: WidgetShape) {
        val shows = content is WidgetContent.OfTag && shape.showTagName
        views.setViewVisibility(R.id.widget_title, if (shows) View.VISIBLE else View.GONE)
        if (content !is WidgetContent.OfTag || !shows) return
        val name = content.tag.name
        views.setLines(R.id.widget_title_name, R.id.widget_title_name_2, shape.title(name), shape)
        views.hideIfEmpty(R.id.widget_title_name_2, shape.title(name).second)
        views.setContentDescription(R.id.widget_title, context.getString(R.string.widget_open_tag, name))
        views.setOnClickPendingIntent(R.id.widget_title, openTag(content.tag))
    }

    private fun RemoteViews.hideIfEmpty(view: Int, text: String) =
        setViewVisibility(view, if (text.isEmpty()) View.GONE else View.VISIBLE)

    /** The tag column. It's as wide as an empty view's padding, which every version of Android lets a widget change. */
    private fun setTags(views: RemoteViews, widgetId: Int, content: WidgetContent, shape: WidgetShape) {
        val shows = content is WidgetContent.OfTag && shape.tagColumn != null
        views.setViewVisibility(R.id.widget_tags, if (shows) View.VISIBLE else View.GONE)
        views.setViewPadding(R.id.widget_tags_width, if (shows) shape.tagColumnPx else 0, 0, 0, 0)
        if (content !is WidgetContent.OfTag || !shows) return
        views.setPendingIntentTemplate(
            R.id.widget_tags,
            PendingIntent.getBroadcast(
                context,
                0,
                AppFilerWidget.tagTapped(context, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or changeable,
            ),
        )
        if (SENDS_ROWS) {
            val rows = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(2)
            content.tags.forEach { rows.addItem(it.id, tag(it, selected = it == content.tag, shape)) }
            views.setRemoteAdapter(R.id.widget_tags, rows.build())
        } else {
            // One address whichever tag shows, so the column stays where it is.
            val rows = Intent(context, WidgetService::class.java)
                .setData(address("appfiler-widget://$widgetId/tags"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_tags, rows)
        }
    }

    /** One tag in the column. The selected one is filled and bold, so it isn't told by colour alone. */
    fun tag(tag: TagEntity, selected: Boolean, shape: WidgetShape): RemoteViews {
        val layout = if (selected) R.layout.widget_tag_selected else R.layout.widget_tag
        return RemoteViews(context.packageName, layout).apply {
            val lines = shape.tagName(tag.name)
            setLines(R.id.widget_tag_name, R.id.widget_tag_name_2, lines, shape)
            // A tag is as high as its name, unlike an app.
            hideIfEmpty(R.id.widget_tag_name_2, lines.second)
            val label = if (selected) context.getString(R.string.widget_tag_selected, tag.name) else tag.name
            setContentDescription(R.id.widget_tag, label)
            setOnClickFillInIntent(R.id.widget_tag, AppFilerWidget.fillIn(tag))
        }
    }

    private fun setApps(views: RemoteViews, widgetId: Int, content: WidgetContent.Apps, shape: WidgetShape) {
        if (setsColumns) views.setInt(R.id.widget_apps, "setNumColumns", shape.columns)
        views.setPendingIntentTemplate(R.id.widget_apps, openApp(widgetId))
        if (SENDS_ROWS) {
            val rows = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
            content.shown.forEachIndexed { i, app -> rows.addItem(i.toLong(), app(app, shape)) }
            views.setRemoteAdapter(R.id.widget_apps, rows.build())
        } else {
            // A list with the same address is kept, and one with another starts
            // at the top, so the address names the tag.
            val rows = Intent(context, WidgetService::class.java)
                .setData(address("appfiler-widget://$widgetId/${content.tag.id}"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .putExtra(WidgetService.EXTRA_TAG, content.tag.id)
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_apps, rows)
        }
    }

    /**
     * One app: its icon and name. The whole name is the TalkBack
     * label, also when names are hidden. Every
     * app is equally high, with room for two lines: a grid takes the height
     * of a row from its last app only, so a higher one would run into the next row.
     */
    fun app(app: LaunchableApp, shape: WidgetShape): RemoteViews = RemoteViews(context.packageName, R.layout.widget_app).apply {
        setImageViewBitmap(R.id.widget_app_icon, drawIcon(installed.icon(app.key), iconPx))
        setName(app.label, shape)
        setContentDescription(R.id.widget_app, app.label)
        setOnClickFillInIntent(R.id.widget_app, OpenAppActivity.fillIn(app))
    }

    private fun RemoteViews.setName(name: String, shape: WidgetShape) {
        setLines(R.id.widget_app_name, R.id.widget_app_name_2, shape.appName(name), shape)
        val visibility = if (shape.showNames) View.VISIBLE else View.GONE
        setViewVisibility(R.id.widget_app_name, visibility)
        setViewVisibility(R.id.widget_app_name_2, visibility)
    }

    private fun RemoteViews.setLines(first: Int, second: Int, lines: NameLines, shape: WidgetShape) {
        for ((view, text) in listOf(first to lines.first, second to lines.second)) {
            setTextViewText(view, text)
            setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_SP, shape.textSp)
        }
    }

    /** The one row of a list whose apps couldn't be read. A tap opens AppFiler. */
    fun openAppFilerRow(shape: WidgetShape): RemoteViews = RemoteViews(context.packageName, R.layout.widget_app).apply {
        val label = context.getString(R.string.widget_open_appfiler)
        setImageViewResource(R.id.widget_app_icon, R.mipmap.ic_launcher)
        setName(label, shape)
        setContentDescription(R.id.widget_app, label)
        setOnClickFillInIntent(R.id.widget_app, OpenAppActivity.fillInAppFiler())
    }

    /**
     * What a tap on any app starts: a list shares one target, and each app adds
     * its own name to it. So it has to be changeable, and names AppFiler's own
     * activity, which checks what it's given.
     */
    private fun openApp(widgetId: Int): PendingIntent = PendingIntent.getActivity(
        context,
        widgetId,
        OpenAppActivity.intent(context, widgetId),
        PendingIntent.FLAG_UPDATE_CURRENT or changeable,
    )

    private val changeable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    private fun openTag(tag: TagEntity): PendingIntent =
        fixed(MainActivity.openTag(context, tag.id).setData(address("appfiler-tag://${tag.id}")))

    private fun openSetup(widgetId: Int): PendingIntent = fixed(
        WidgetSetupActivity.change(context, widgetId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    /** The data makes each one distinct: Android doesn't compare extras. */
    private fun fixed(intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        /**
         * Android 12L and later take all the rows with the update. Before
         * that, [WidgetService] gives them one at a time. Android 12 itself
         * could take them too, but AndroidX avoids it there as inefficient.
         */
        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S_V2)
        val SENDS_ROWS: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2
    }
}

/** Tells apart intents that only differ in their extras, which Android doesn't compare. */
// Lint suggests core-ktx's toUri(), which isn't called directly here (see drawIcon).
@SuppressLint("UseKtx")
internal fun address(text: String): Uri = Uri.parse(text)
