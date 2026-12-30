// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import org.appfiler.data.AppKey

/**
 * The Android side of finding apps, with no permission: the launcher query
 * that the manifest's <queries> element allows, and per-package lookups.
 * Every failure is mapped to a type, so the reconciler can refuse to act on
 * it. The calls block, so callers run them off the main thread.
 */
class InstalledApps(context: Context) {
    private val pm = context.packageManager

    val ownPackage: String = context.packageName

    fun query(): QueryResult = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
        QueryResult.Ok(
            infos.map {
                LaunchableApp(AppKey(it.activityInfo.packageName, it.activityInfo.name), it.loadLabel(pm).toString())
            },
        )
    } catch (e: Exception) {
        QueryResult.Failed
    }

    fun lookup(packageName: String): PackageState = try {
        val info = applicationInfo(packageName)
        PackageState.Installed(enabled = info.enabled, archived = isArchived(info))
    } catch (e: PackageManager.NameNotFoundException) {
        PackageState.NotFound
    } catch (e: Exception) {
        PackageState.LookupFailed
    }

    // MATCH_DISABLED_COMPONENTS is what makes a disabled app findable at all;
    // without it, a disabled app would look uninstalled. On Android 15+,
    // MATCH_ARCHIVED_PACKAGES does the same for archived apps.
    private fun applicationInfo(packageName: String): ApplicationInfo =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> pm.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(
                    PackageManager.MATCH_DISABLED_COMPONENTS.toLong() or PackageManager.MATCH_ARCHIVED_PACKAGES,
                ),
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> pm.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()),
            )
            else -> pm.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
        }

    private fun isArchived(info: ApplicationInfo): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && info.isArchived
}
