// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.appfiler.apps.AppReconciler
import org.appfiler.apps.InstalledApps
import org.appfiler.apps.LaunchableApp
import org.appfiler.apps.QueryResult
import org.appfiler.apps.ReconcileResult
import org.appfiler.apps.UninstallCheck
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.TagEntity
import org.appfiler.data.TagRepository
import java.text.Collator
import java.util.Comparator

/** One row of the list: an app and the names of its tags, in tag order. */
data class AppListItem(val app: LaunchableApp, val tags: List<String>)

data class AppListState(
    /** False until the first refresh finishes, so nothing flashes on start. */
    val loaded: Boolean = false,
    val apps: List<AppListItem> = emptyList(),
    /** "Long-press an app to tag it", while no app has a tag. */
    val showHint: Boolean = false,
    /** The last refresh was skipped: "Couldn't read the list of apps". */
    val refreshFailed: Boolean = false,
)

/** Apps in alphabetical order for the user's language: accents and case sort as people expect. */
fun sortApps(apps: List<LaunchableApp>, collator: Collator): List<LaunchableApp> =
    apps.sortedWith(
        Comparator<LaunchableApp> { a, b -> collator.compare(a.label, b.label) }
            .thenBy { it.key.packageName }
            .thenBy { it.key.activityName },
    )

/** The hint shows only while nothing is tagged. It's derived from the data, so nothing extra is stored. */
fun showHint(assignments: List<AppTagEntity>): Boolean = assignments.isEmpty()

/** Each app's tag names, in the order of the tags. */
fun tagNamesByApp(tags: List<TagEntity>, assignments: List<AppTagEntity>): Map<AppKey, List<String>> {
    val order = tags.withIndex().associate { (i, tag) -> tag.id to i }
    val names = tags.associate { it.id to it.name }
    return assignments
        .groupBy { AppKey(it.packageName, it.activityName) }
        .mapValues { (_, rows) -> rows.sortedBy { order[it.tagId] }.mapNotNull { names[it.tagId] } }
}

/**
 * Keeps the list current while AppFiler is on screen (plan §1 and §2): a full
 * refresh on every ON_START, another after LauncherApps callbacks (debounced),
 * and the uninstall recheck 5 seconds after a first NotFound. ON_STOP cancels
 * all of it and clears the pending uninstall checks.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val installed = InstalledApps(application)
    private val repository = TagRepository(AppFilerDatabase.get(application))
    private val icons = IconCache.get(application)
    private val uninstallCheck = UninstallCheck(AppReconciler(installed.ownPackage), SystemClock::elapsedRealtime)

    /**
     * All package-manager and database work runs here, one task at a time, so
     * refreshes never overlap and the uninstall check is never read and
     * written at once.
     */
    private val worker = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(AppListState())
    val state: StateFlow<AppListState> = _state.asStateFlow()

    /** Everything started by onStart, cancelled together by onStop. Only touched on the main thread. */
    private var session: CoroutineScope? = null
    private var stopWatching: (() -> Unit)? = null
    private var debounce: Job? = null
    private var recheck: Job? = null

    /** The last query that could be used, kept to show while a refresh fails. Only touched on [worker]. */
    private var lastApps: List<LaunchableApp> = emptyList()

    fun onStart() {
        if (session != null) return
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext.job))
        session = scope
        stopWatching = installed.watchChanges { pkg ->
            icons.evict(pkg)
            debounce?.cancel()
            debounce = scope.launch {
                // An update sends a burst of callbacks: refresh once, after it settles.
                delay(CALLBACK_DEBOUNCE_MS)
                scope.launch { refresh() }
            }
        }
        scope.launch { refresh() }
    }

    fun onStop() {
        stopWatching?.invoke()
        stopWatching = null
        session?.cancel()
        session = null
        debounce = null
        recheck = null
        // Queued behind any refresh still running, so nothing re-records a
        // NotFound after this: leaving the screen cancels every pending
        // uninstall (decision B).
        viewModelScope.launch(worker) { uninstallCheck.onStop() }
    }

    /** "Try again" after a failed refresh. */
    fun retry() {
        session?.launch { refresh() }
    }

    private suspend fun refresh() {
        val next = withContext(worker) {
            val query = installed.query()
            val result = uninstallCheck.refresh(query, repository.storedApps(), installed::lookup)
            // If AppFiler left the screen while this ran, change nothing.
            ensureActive()
            if (result is ReconcileResult.Done) {
                repository.applyReconcile(result.remaps, result.deletedPackages)
            }
            // A failed lookup leaves the query itself usable; a failed, empty
            // or implausible query doesn't, so the last good list stays on screen.
            if (query is QueryResult.Ok && query.apps.any { it.key.packageName == installed.ownPackage }) {
                lastApps = query.apps
            }

            val assignments = repository.assignments()
            val tagNames = tagNamesByApp(repository.tags(), assignments)
            AppListState(
                loaded = true,
                apps = sortApps(lastApps, Collator.getInstance()).map { AppListItem(it, tagNames[it.key].orEmpty()) },
                showHint = showHint(assignments),
                refreshFailed = result is ReconcileResult.Skipped,
            )
        }
        _state.update { next }
        scheduleRecheck()
    }

    /** Runs the full refresh again when the earliest pending uninstall check is due. */
    private suspend fun scheduleRecheck() {
        val scope = session ?: return
        val due = withContext(worker) { uninstallCheck.nextRecheckAt() } ?: return
        recheck?.cancel()
        recheck = scope.launch {
            delay((due - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            refresh()
        }
    }

    private companion object {
        const val CALLBACK_DEBOUNCE_MS = 500L
    }
}
