// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.appfiler.ui.theme.DarkColors
import org.appfiler.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** What the widget's resources have to agree with. Gradle runs the tests in app/. */
class WidgetResourcesTest {
    private fun root(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$path")).documentElement

    private fun widgetColors(path: String): Map<String, String> {
        val nodes = root(path).getElementsByTagName("color")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("name").startsWith("widget_") }
            .associate { it.getAttribute("name") to it.textContent }
    }

    private fun hex(color: Color) = "#%06X".format(color.toArgb() and 0xFFFFFF)

    private fun expected(scheme: ColorScheme) = mapOf(
        "widget_background" to hex(scheme.surfaceContainer),
        "widget_text" to hex(scheme.onSurface),
        "widget_action" to hex(scheme.primary),
        "widget_selected" to hex(scheme.secondaryContainer),
        "widget_selected_text" to hex(scheme.onSecondaryContainer),
    )

    @Test
    fun `the widget's colours are Theme's, in light and dark`() {
        assertEquals(expected(LightColors), widgetColors("values/colors.xml"))
        assertEquals(expected(DarkColors), widgetColors("values-night/colors.xml"))
    }

    private fun attributes(path: String): Map<String, String> {
        val all = root(path).attributes
        return (0 until all.length).associate { all.item(it).nodeName to all.item(it).nodeValue }
    }

    @Test
    fun `from Android 16 the widget is kept off the lock screen, and is otherwise the same`() {
        val category = "android:widgetCategory"
        val before = attributes("xml/widget_info.xml")
        val after = attributes("xml-v36/widget_info.xml")
        assertEquals("home_screen", before[category])
        assertEquals("home_screen|not_keyguard", after[category])
        assertEquals(before - category, after - category)
    }

    @Test
    fun `the icon is laid out at the size it's drawn at`() {
        val icon = root("layout/widget_app.xml").getElementsByTagName("ImageView").item(0) as Element
        assertEquals("${WIDGET_ICON_DP}dp", icon.getAttribute("android:layout_width"))
        assertEquals("${WIDGET_ICON_DP}dp", icon.getAttribute("android:layout_height"))
    }
}
