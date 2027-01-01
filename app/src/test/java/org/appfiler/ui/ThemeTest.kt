// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.appfiler.ui.theme.DarkColors
import org.appfiler.ui.theme.DarkGuideCard
import org.appfiler.ui.theme.LightColors
import org.appfiler.ui.theme.LightGuideCard
import org.appfiler.ui.theme.SELECTED_TEXT_ALPHA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AppFiler's two colour schemes: every role is its own, and everything drawn with them is readable. */
class ThemeTest {
    private val schemes = mapOf("light" to LightColors, "dark" to DarkColors)

    /** Every colour role, by name. Colours are longs on the JVM, hence the reflection. */
    private fun roles(scheme: ColorScheme): Map<String, Color> = ColorScheme::class.java.methods
        .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
        .associate { it.name.removePrefix("get").substringBefore('-') to Color((it.invoke(scheme) as Long).toULong()) }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun surfaces(c: ColorScheme) = mapOf(
        "surface" to c.surface,
        "sheet" to c.surfaceContainerLow,
        "bar" to c.surfaceContainer,
        "dialog, dragged row" to c.surfaceContainerHigh,
        "highest" to c.surfaceContainerHighest,
    )

    private fun check(what: String, min: Float, a: Color, b: Color) {
        val ratio = contrast(a, b)
        assertTrue("$what: %.2f, needs $min".format(ratio), ratio >= min)
    }

    @Test
    fun `no role is blue or purple, or left at a tinted Material default`() {
        val defaults = mapOf("light" to lightColorScheme(), "dark" to darkColorScheme())
        for ((name, scheme) in schemes) {
            val roles = roles(scheme)
            assertTrue("found only ${roles.size} roles", roles.size >= 48)
            val default = roles(defaults.getValue(name))
            for ((role, color) in roles) {
                assertTrue("$name $role is bluish", color.blue <= color.green + 0.001f)
                val grey = color.red == color.green && color.green == color.blue
                val red = role.contains("error", ignoreCase = true)
                assertTrue("$name $role is a Material default", grey || red || color != default[role])
            }
        }
    }

    @Test
    fun `backgrounds, sheets and bars are pure greys`() {
        for ((name, scheme) in schemes) {
            for ((role, color) in roles(scheme).filterKeys { it.startsWith("Surface") || it == "Background" || it == "InverseSurface" }) {
                val argb = color.toArgb()
                assertEquals("$name $role", argb and 0xFF, argb shr 8 and 0xFF)
                assertEquals("$name $role", argb and 0xFF, argb shr 16 and 0xFF)
            }
        }
    }

    @Test
    fun `text has a contrast of 4,5 or more`() {
        for ((name, c) in schemes) {
            for ((where, surface) in surfaces(c)) {
                check("$name text on $where", 4.5f, c.onSurface, surface)
                check("$name secondary text on $where", 4.5f, c.onSurfaceVariant, surface)
                check("$name text button on $where", 4.5f, c.primary, surface)
                check("$name error text on $where", 4.5f, c.error, surface)
                val selected = c.primary.copy(alpha = SELECTED_TEXT_ALPHA).compositeOver(surface)
                check("$name selected text on $where", 4.5f, c.onSurface, selected)
            }
            check("$name filled button", 4.5f, c.onPrimaryContainer, c.primaryContainer)
            check("$name on chip", 4.5f, c.onSecondaryContainer, c.secondaryContainer)
            check("$name app name on a selected row", 4.5f, c.onSurface, c.secondaryContainer)
            check("$name snackbar text", 4.5f, c.inverseOnSurface, c.inverseSurface)
            check("$name snackbar button", 4.5f, c.inversePrimary, c.inverseSurface)
            check("$name error bar", 4.5f, c.onErrorContainer, c.errorContainer)
            check("$name error bar's button", 4.5f, c.primary, c.errorContainer)
        }
    }

    @Test
    fun `icons, and outlines that show a control or its state, have a contrast of 3 or more`() {
        for ((name, c) in schemes) {
            for ((where, surface) in surfaces(c) + ("selected row" to c.secondaryContainer)) {
                check("$name outline on $where", 3f, c.outline, surface)
                check("$name icon, empty checkbox on $where", 3f, c.onSurfaceVariant, surface)
                check("$name checkbox, cursor, focused field on $where", 3f, c.primary, surface)
            }
            check("$name tick in a checkbox", 3f, c.onPrimary, c.primary)
        }
    }

    @Test
    fun `the guide's ring stands out by its green or by its edge, on every surface`() {
        for ((name, c) in schemes) {
            for ((where, surface) in surfaces(c)) {
                val ratio = maxOf(contrast(c.primaryContainer, surface), contrast(c.onPrimaryContainer, surface))
                assertTrue("$name ring on $where: $ratio", ratio >= 3f)
            }
            check("$name ring's green and edge", 3f, c.primaryContainer, c.onPrimaryContainer)
        }
    }

    @Test
    fun `the guide's card is readable, and stands out from every surface`() {
        val cards = mapOf("light" to LightGuideCard, "dark" to DarkGuideCard)
        for ((name, c) in schemes) {
            val card = cards.getValue(name)
            check("$name card's title, count and button", 4.5f, card.content, card.container)
            check("$name card's small text", 4.5f, card.smallText, card.container)
            card.outline?.let { check("$name card's outline on the card", 3f, it, card.container) }
            // By its outline if it has one, and otherwise by its charcoal.
            for ((where, surface) in surfaces(c)) check("$name card on $where", 3f, card.outline ?: card.container, surface)
            assertTrue("$name card looks like a button", card.container != c.primaryContainer)
        }
    }
}
