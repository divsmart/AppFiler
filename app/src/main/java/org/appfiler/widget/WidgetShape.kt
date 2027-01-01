// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextPaint
import android.util.TypedValue
import android.widget.GridView
import org.appfiler.data.WidgetEntity
import org.appfiler.data.WidgetTextSize

/**
 * A name's two lines. It's broken only at a space, never in a word or at a
 * hyphen. Each line has its own view, which ends with "…" what doesn't fit, so
 * Android never breaks a word either. [second] is empty for a name that fits
 * on one line, or is a single word.
 */
data class NameLines(val first: String, val second: String)

fun nameLines(name: String, width: Float, measure: (String) -> Float): NameLines {
    val words = name.trim().split(Regex("\\s+"))
    var count = 1
    while (count < words.size && measure(words.take(count + 1).joinToString(" ")) <= width) count++
    return NameLines(words.take(count).joinToString(" "), words.drop(count).joinToString(" "))
}

/**
 * How many columns of apps fit in [width], in dp. Each is wide enough for an
 * ordinary long name, [nameWidth], even if that means one column fewer. At
 * least one, however narrow the widget is, and at most as many as there are
 * layouts for Android 8 to 11 (res/layout/widget_columns_8.xml).
 */
fun appColumns(width: Float, nameWidth: Float): Int =
    (width / maxOf(nameWidth + 2 * NAME_MARGIN_DP, MIN_APP_COLUMN_DP)).toInt().coerceIn(1, MAX_APP_COLUMNS)

const val MAX_APP_COLUMNS = 8

/**
 * How wide the tag column is, in a widget [width] wide, in dp. Null if there's
 * no room for it beside one column of apps. It's 84dp, or 30% of a wide
 * widget, and wider if "Favorites" needs it ([favoritesWidth]) with larger
 * text, but then never so wide that the apps lose out.
 */
fun tagColumnWidth(width: Float, favoritesWidth: Float): Float? {
    if (width < MIN_WIDTH_WITH_TAGS_DP) return null
    val usual = if (width < WIDE_DP) TAG_COLUMN_DP else width * WIDE_SHARE
    val most = minOf(width * MOST_SHARE, width - 2 * EDGE_DP - MIN_APP_COLUMN_DP)
    return maxOf(usual, minOf(favoritesWidth + TAG_MARGINS_DP, most))
}

private const val MIN_WIDTH_WITH_TAGS_DP = 160f
private const val TAG_COLUMN_DP = 84f
private const val WIDE_DP = 280f
private const val WIDE_SHARE = 0.3f
private const val MOST_SHARE = 0.45f

/** Around a tag's name, both sides together. The same as in res/layout/widget_tag.xml. */
private const val TAG_MARGINS_DP = 14f

/** Ordinary names that are about as wide as a single word gets. */
private val LONG_NAMES = listOf("Accrescent", "MegaGlass")

/** On each side of a name, so that two names never touch. The same as in res/layout/widget_app.xml. */
private const val NAME_MARGIN_DP = 2f

/** The icon, with some room around it. */
private const val MIN_APP_COLUMN_DP = 64f

/** At the edges of the widget. The same as in res/layout/widget.xml. */
private const val EDGE_DP = 4f

/** Also in res/layout/widget.xml, for when Android doesn't say how wide the widget is. */
private const val UNKNOWN_COLUMN_DP = 76f

/** On each side of the tag's name on top. The same as in res/layout/widget.xml. */
private const val TITLE_MARGIN_DP = 8f

/** In the widget. The system's text size multiplies it. */
val WidgetTextSize.sp: Float
    get() = when (this) {
        WidgetTextSize.SMALL -> 12f
        WidgetTextSize.MEDIUM -> 14f
        WidgetTextSize.LARGE -> 16f
    }

/** The measured width and the drawn one can differ a little, with bold system text for example. */
private const val TOLERANCE = 1.04f

/**
 * How one widget is laid out at its present width, or 0 if that isn't known,
 * with the settings in [widget]. [severalTags]: it has a tag column, if that fits.
 */
internal class WidgetShape(context: Context, private val widthDp: Int, severalTags: Boolean, widget: WidgetEntity = WidgetEntity(0)) {
    val textSp: Float = widget.textSize.sp
    val showNames: Boolean = widget.showNames

    /** With several tags, their names are in the column, or there's no room for them. */
    val showTagName: Boolean = widget.showTagName && !severalTags

    private val metrics = context.resources.displayMetrics
    private val paint = TextPaint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, metrics) }

    private val boldPaint = TextPaint(paint).apply { typeface = Typeface.DEFAULT_BOLD }

    /** In dp, with the system's text size taken in. */
    private fun measure(text: String): Float = paint.measureText(text) / metrics.density * TOLERANCE

    /** Every tag is measured in bold, so that selecting one never breaks its name elsewhere. */
    private fun measureBold(text: String): Float = boldPaint.measureText(text) / metrics.density * TOLERANCE

    /** In dp, or null without a tag column. */
    val tagColumn: Float? = when {
        !severalTags -> null
        widthDp > 0 -> tagColumnWidth(widthDp.toFloat(), measureBold("Favorites"))
        else -> TAG_COLUMN_DP
    }

    val tagColumnPx: Int = Math.round((tagColumn ?: 0f) * metrics.density)

    /** It has several tags, but is too narrow to show them. */
    val tooNarrowForTags: Boolean = severalTags && tagColumn == null

    private val appsWidth = widthDp - 2 * EDGE_DP - (tagColumn ?: 0f)

    val columns: Int = if (widthDp > 0) appColumns(appsWidth, if (showNames) LONG_NAMES.maxOf(::measure) else 0f) else GridView.AUTO_FIT

    private val nameWidth = (if (widthDp > 0) appsWidth / columns else UNKNOWN_COLUMN_DP) - 2 * NAME_MARGIN_DP

    fun appName(name: String): NameLines = nameLines(name, nameWidth, ::measure)

    fun tagName(name: String): NameLines = nameLines(name, (tagColumn ?: TAG_COLUMN_DP) - TAG_MARGINS_DP, ::measureBold)

    /** The name on top, across the whole widget. It breaks as in the column, in a very narrow widget. */
    fun title(name: String): NameLines =
        nameLines(name, if (widthDp > 0) widthDp - 2 * EDGE_DP - 2 * TITLE_MARGIN_DP else Float.MAX_VALUE, ::measureBold)

    companion object {
        /** The width when the phone is held upright, which is the narrower one. */
        fun of(context: Context, options: Bundle, severalTags: Boolean, widget: WidgetEntity): WidgetShape =
            WidgetShape(context, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), severalTags, widget)
    }
}
