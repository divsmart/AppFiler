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
import org.appfiler.apps.LaunchableApp
import org.appfiler.data.AppKey
import java.util.concurrent.ConcurrentHashMap

/**
 * App icons, loaded off the main thread and kept in memory only, for as long
 * as the process lives. Nothing is written to storage.
 *
 * Each icon is kept with the install path it was read for. An update gives the
 * app a new path, even while AppFiler is closed, so its icon is read again.
 */
class IconCache internal constructor(context: Context, private val apps: InstalledApps = InstalledApps(context)) {
    private val sizePx = (ICON_SIZE_DP * context.resources.displayMetrics.density).toInt()
    private val icons = ConcurrentHashMap<AppKey, Loaded>()

    private class Loaded(val installPath: String, val icon: ImageBitmap)

    /** The icon if it's already loaded for this version of the app, without blocking. */
    fun peek(app: LaunchableApp): ImageBitmap? = icons[app.key]?.takeIf { it.installPath == app.installPath }?.icon

    suspend fun load(app: LaunchableApp): ImageBitmap = peek(app) ?: withContext(Dispatchers.IO) {
        drawIcon(apps.icon(app.key), sizePx).asImageBitmap().also { icons[app.key] = Loaded(app.installPath, it) }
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

// Lint suggests core-ktx's toBitmap(). core-ktx isn't among the dependencies
// the plan lets the code call (docs/plans/milestone-2.md, §7), and these four
// lines do the same.
/** An icon as a square picture, for the list and for widgets. */
@SuppressLint("UseKtx")
internal fun drawIcon(icon: Drawable, sizePx: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, sizePx, sizePx)
    icon.draw(Canvas(bitmap))
    return bitmap
}
