// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.text.TextPaint
import android.util.TypedValue
import android.widget.GridView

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
 * least one, however narrow the widget is.
 */
fun appColumns(width: Float, nameWidth: Float): Int =
    (width / maxOf(nameWidth + 2 * NAME_MARGIN_DP, MIN_APP_COLUMN_DP)).toInt().coerceAtLeast(1)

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

/** The measured width and the drawn one can differ a little, with bold system text for example. */
private const val TOLERANCE = 1.04f

/** How one widget is laid out at its present width, with its text at [textSp]. */
internal class WidgetShape(context: Context, widthDp: Int, val textSp: Float = TEXT_SP) {
    private val metrics = context.resources.displayMetrics
    private val paint = TextPaint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, metrics) }

    /** In dp, with the system's text size taken in. */
    private fun measure(text: String): Float = paint.measureText(text) / metrics.density * TOLERANCE

    private val appsWidth = widthDp - 2 * EDGE_DP

    val columns: Int = if (widthDp > 0) appColumns(appsWidth, LONG_NAMES.maxOf(::measure)) else GridView.AUTO_FIT

    private val nameWidth = (if (widthDp > 0) appsWidth / columns else UNKNOWN_COLUMN_DP) - 2 * NAME_MARGIN_DP

    fun appName(name: String): NameLines = nameLines(name, nameWidth, ::measure)

    companion object {
        const val TEXT_SP = 12f

        /** The width when the phone is held upright, which is the narrower one. */
        fun of(context: Context, options: Bundle): WidgetShape =
            WidgetShape(context, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
    }
}
