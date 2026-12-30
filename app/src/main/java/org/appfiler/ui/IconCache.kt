// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.appfiler.apps.InstalledApps
import org.appfiler.data.AppKey
import java.util.concurrent.ConcurrentHashMap

/**
 * App icons, loaded off the main thread and kept in memory only, for as long
 * as the process lives. Nothing is written to storage.
 */
class IconCache private constructor(context: Context) {
    private val apps = InstalledApps(context)
    private val sizePx = (ICON_SIZE_DP * context.resources.displayMetrics.density).toInt()
    private val icons = ConcurrentHashMap<AppKey, ImageBitmap>()

    /** The icon if it's already loaded, without blocking. */
    fun peek(key: AppKey): ImageBitmap? = icons[key]

    suspend fun load(key: AppKey): ImageBitmap = icons[key] ?: withContext(Dispatchers.IO) {
        draw(apps.icon(key)).asImageBitmap().also { icons[key] = it }
    }

    // Lint suggests core-ktx's toBitmap(). core-ktx isn't among the
    // dependencies the plan lets the code call (docs/plans/milestone-2.md, §7),
    // and these four lines do the same.
    @SuppressLint("UseKtx")
    private fun draw(icon: Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, sizePx, sizePx)
        icon.draw(Canvas(bitmap))
        return bitmap
    }

    /** Forgets a package's icons, after the system says it changed (an update can change an icon). */
    fun evict(packageName: String) {
        icons.keys.removeAll { it.packageName == packageName }
    }

    companion object {
        /** The size icons are drawn at in the list. */
        const val ICON_SIZE_DP = 40

        @Volatile
        private var instance: IconCache? = null

        fun get(context: Context): IconCache =
            instance ?: synchronized(this) {
                instance ?: IconCache(context.applicationContext).also { instance = it }
            }
    }
}
