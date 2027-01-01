// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.storage.StorageManager
import org.appfiler.data.AppKey

/**
 * The Android side of finding apps, with no permission: the launcher query
 * that the manifest's <queries> element allows, and per-package lookups.
 * Every failure is mapped to a type, so the reconciler can refuse to act on
 * it. The calls block, so callers run them off the main thread. Open only so
 * that tests can play an update or a missing app.
 */
open class InstalledApps(context: Context) {
    private val context = context.applicationContext
    private val pm = this.context.packageManager

    val ownPackage: String = context.packageName

    open fun query(): QueryResult = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
        QueryResult.Ok(
            infos.map {
                LaunchableApp(
                    key = AppKey(it.activityInfo.packageName, it.activityInfo.name),
                    label = it.loadLabel(pm).toString(),
                    onOtherStorage = isOnOtherStorage(it.activityInfo.applicationInfo),
                    installPath = it.activityInfo.applicationInfo.sourceDir.orEmpty(),
                )
            },
        )
    } catch (e: Exception) {
        QueryResult.Failed
    }

    open fun lookup(packageName: String): PackageState = try {
        val info = applicationInfo(packageName)
        PackageState.Installed(enabled = info.enabled, archived = isArchived(info), onOtherStorage = isOnOtherStorage(info))
    } catch (e: PackageManager.NameNotFoundException) {
        PackageState.NotFound
    } catch (e: Exception) {
        PackageState.LookupFailed
    }

    /**
     * Calls [onChange] with the package name whenever an app of this profile
     * is installed, updated, removed or changed, while registered. Returns the
     * function that unregisters it. A LauncherApps callback is not a broadcast
     * receiver: it needs no permission and nothing in the manifest.
     */
    fun watchChanges(onChange: (packageName: String) -> Unit): () -> Unit {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val me = Process.myUserHandle()
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                if (user == me) onChange(packageName)
            }

            override fun onPackageAdded(packageName: String, user: UserHandle) {
                if (user == me) onChange(packageName)
            }

            override fun onPackageChanged(packageName: String, user: UserHandle) {
                if (user == me) onChange(packageName)
            }

            override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) {
                if (user == me) packageNames.forEach(onChange)
            }

            override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) {
                if (user == me) packageNames.forEach(onChange)
            }
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        return { launcherApps.unregisterCallback(callback) }
    }

    /** Whether [key] is an activity with a launcher icon that can be opened now. */
    fun isLaunchable(key: AppKey): Boolean = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(key.packageName)
        val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
        found.any { it.activityInfo.name == key.activityName }
    } catch (e: Exception) {
        false
    }

    /** The icon of one launcher activity, or the system's default icon if it can't be read. */
    open fun icon(key: AppKey): Drawable = try {
        pm.getActivityIcon(ComponentName(key.packageName, key.activityName))
    } catch (e: Exception) {
        pm.defaultActivityIcon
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

/**
 * Whether an app is installed anywhere but the phone's own storage: on an SD
 * card used as internal storage ([ApplicationInfo.storageUuid], which Android
 * takes from the install path), or moved to one the old way, before Android 6
 * ([ApplicationInfo.FLAG_EXTERNAL_STORAGE]). Storage that isn't named counts
 * as other storage, since that's what keeps the tags.
 */
internal fun isOnOtherStorage(info: ApplicationInfo): Boolean =
    info.storageUuid != StorageManager.UUID_DEFAULT || info.flags and ApplicationInfo.FLAG_EXTERNAL_STORAGE != 0
