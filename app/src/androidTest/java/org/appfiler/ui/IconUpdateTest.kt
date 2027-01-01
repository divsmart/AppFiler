// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.appfiler.MainActivity
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.QueryResult
import org.appfiler.data.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** An update can change an app's icon. The app is made up, and so are its icons: plain colours. */
@RunWith(AndroidJUnit4::class)
class IconUpdateTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val before = LaunchableApp(AppKey("org.appfiler.nosuchapp", "Main"), "Made-up app", installPath = "/data/app/1")
    private val after = before.copy(installPath = "/data/app/2")

    @Volatile
    private var colour = Color.RED

    @Volatile
    private var reads = 0

    private val cache = IconCache(
        instrumentation.targetContext,
        object : InstalledApps(instrumentation.targetContext) {
            override fun icon(key: AppKey): Drawable = ColorDrawable(colour).also { reads++ }
        },
    )

    private fun colourOf(icon: ImageBitmap) = icon.asAndroidBitmap().getPixel(0, 0)

    private fun load(app: LaunchableApp) = runBlocking { cache.load(app) }

    /** As when the update came while AppFiler was closed, and nothing told it. */
    @Test
    fun anUpdatedAppsIconIsReadAgainAndAnUnchangedOnesIsNot() {
        assertEquals(Color.RED, colourOf(load(before)))
        load(before)
        assertEquals("kept in memory", 1, reads)

        colour = Color.BLUE
        assertNull("the old icon isn't the new version's", cache.peek(after))
        assertEquals(Color.BLUE, colourOf(load(after)))
        assertNotNull(cache.peek(after))
    }

    @Test
    fun anIconAlreadyOnScreenIsReadAgainAfterAnUpdate() {
        var shown by mutableStateOf(before)
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent) as MainActivity
        try {
            instrumentation.runOnMainSync { activity.setContent { AppIcon(shown, cache) } }
            waitFor("the first icon") { reads == 1 }
            instrumentation.runOnMainSync { shown = after }
            waitFor("the new icon") { reads == 2 }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    /** The system really gives every app an install path. */
    @Test
    fun everyAppInTheListHasAnInstallPath() {
        val apps = (InstalledApps(instrumentation.targetContext).query() as QueryResult.Ok).apps
        assertTrue(apps.isNotEmpty() && apps.all { it.installPath.isNotEmpty() })
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (!check()) {
            check(SystemClock.uptimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(20)
        }
    }
}
