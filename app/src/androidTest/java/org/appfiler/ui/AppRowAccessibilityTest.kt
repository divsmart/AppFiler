// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.appfiler.MainActivity
import org.appfiler.apps.LaunchableApp
import org.appfiler.data.AppKey
import org.appfiler.ui.theme.AppFilerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What an app row offers to TalkBack, read the way TalkBack reads it, as
 * accessibility nodes. The app is made up, so nothing real is opened.
 */
@RunWith(AndroidJUnit4::class)
class AppRowAccessibilityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val item = AppListItem(LaunchableApp(AppKey("org.appfiler.nosuchapp", "Main"), "Made-up app"), emptyList())
    private val moveUp = CustomAccessibilityAction("Move up") { done += "up"; true }
    private val done = mutableListOf<String>()
    private lateinit var activity: MainActivity

    @Before
    fun start() {
        // Connects first: the accessibility nodes are only built once something listens.
        instrumentation.uiAutomation
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = instrumentation.startActivitySync(intent) as MainActivity
    }

    @After
    fun stop() = instrumentation.runOnMainSync { activity.finish() }

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }

    /** Shows [content] instead of the list, and returns the made-up app's row: the node that's clicked. */
    private fun row(content: @Composable () -> Unit): AccessibilityNodeInfo {
        instrumentation.runOnMainSync { activity.setContent { AppFilerTheme { content() } } }
        val end = SystemClock.uptimeMillis() + 10_000
        while (true) {
            val label = all(instrumentation.uiAutomation.rootInActiveWindow).firstOrNull { it.contentDescription == "Made-up app" }
            generateSequence(label) { it.parent }.firstOrNull { it.isClickable }?.let { return it }
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for the row" }
            Thread.sleep(50)
        }
    }

    /** Custom actions in the order offered. Their IDs are resource IDs, far above the standard actions'. */
    private fun AccessibilityNodeInfo.customActions() =
        actionList.filter { it.id ushr 24 != 0 && it.label in listOf("Tag", "Move up") }

    private fun performed(): List<String> {
        instrumentation.waitForIdleSync()
        return done.toList()
    }

    @Test
    fun tagIsAnActionAndOpensTheSheet() {
        val row = row { AppRow(item, onOpen = { done += "open" }, onLongPress = { done += "sheet" }) }
        assertEquals(listOf("Tag"), row.customActions().map { it.label })
        assertTrue(row.performAction(row.customActions().single().id))
        assertEquals(listOf("sheet"), performed())
    }

    @Test
    fun tagComesBeforeTheMoves() {
        val row = row { AppRow(item, onOpen = {}, onLongPress = { done += "sheet" }, actions = listOf(moveUp)) }
        assertEquals(listOf("Tag", "Move up"), row.customActions().map { it.label })
        row.customActions().forEach { row.performAction(it.id) }
        assertEquals(listOf("sheet", "up"), performed())
    }

    @Test
    fun doubleTapAndHoldStillOpensTheSheet() {
        val row = row { AppRow(item, onOpen = { done += "open" }, onLongPress = { done += "sheet" }) }
        assertTrue(row.isLongClickable)
        assertEquals("tag", row.actionList.single { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }.label)
        assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertEquals(listOf("sheet"), performed())
    }

    @Test
    fun noTagActionInMultiSelect() {
        for (selected in listOf(false, true)) {
            val row = row { AppRow(item, onOpen = {}, onLongPress = { done += "sheet" }, selected = selected, onToggle = { done += "toggle" }) }
            assertFalse(row.customActions().any { it.label == "Tag" })
        }
    }
}
