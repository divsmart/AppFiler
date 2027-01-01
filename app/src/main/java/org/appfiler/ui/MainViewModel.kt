// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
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
import org.appfiler.data.DamageNotice
import org.appfiler.data.Move
import org.appfiler.data.SheetEdits
import org.appfiler.data.TagEntity
import org.appfiler.data.TagRepository
import org.appfiler.data.WidgetRepository
import org.appfiler.widget.AppFilerWidget
import org.appfiler.data.UndoAction
import org.appfiler.tags.TagNameResult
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
    /** Every tag, in order: the sheet's chips, and the keys a new name must not repeat. */
    val tags: List<TagEntity> = emptyList(),
    /** Each tag's shown apps, in the tag's order. */
    val tagApps: Map<Long, List<AppListItem>> = emptyMap(),
    /** How many apps carry each tag, hidden ones included. */
    val appCounts: Map<Long, Int> = emptyMap(),
)

/** What the message after a damaged database says. In both cases, the damaged file is kept. */
enum class TagsLost {
    /** AppFiler has started again with an empty database. */
    STARTED_AGAIN,

    /** The same, but the new database is only in memory. */
    NEW_TAGS_NOT_KEPT,
}

/** Apps in alphabetical order for the user's language: accents and case sort as people expect. */
fun sortApps(apps: List<LaunchableApp>, collator: Collator): List<LaunchableApp> =
    apps.sortedWith(
        Comparator<LaunchableApp> { a, b -> collator.compare(a.label, b.label) }
            .thenBy { it.key.packageName }
            .thenBy { it.key.activityName },
    )

/** The hint shows only while nothing is tagged. It's derived from the data, so nothing extra is stored. */
fun showHint(assignments: List<AppTagEntity>): Boolean = assignments.isEmpty()

/**
 * Whether the list shows "Long-press an app to tag it.": in All, once the
 * list has loaded, while nothing is tagged ([showHint]), and not while
 * selecting, where the selection's own line says what to do. It returns when
 * selection mode ends, if nothing is tagged yet.
 */
fun showLongPressHint(filter: Filter, showHint: Boolean, loaded: Boolean, selecting: Boolean): Boolean =
    filter == Filter.All && showHint && loaded && !selecting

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
class MainViewModel internal constructor(
    application: Application,
    private val saved: SavedStateHandle,
    private val installed: InstalledApps,
) : AndroidViewModel(application) {
    /** The one Android uses, by reflection. The other lets tests stand in for the system's list of apps. */
    constructor(application: Application, saved: SavedStateHandle) : this(application, saved, InstalledApps(application))

    /** Both replaced by [startAgain], and only touched on [worker]. */
    private var database = AppFilerDatabase.get(application)
    private var repository = TagRepository(database)
    private val uninstallCheck = UninstallCheck(AppReconciler(installed.ownPackage), SystemClock::elapsedRealtime)

    /**
     * All package-manager and database work runs here, one task at a time, so
     * refreshes never overlap and the uninstall check is never read and
     * written at once.
     */
    private val worker = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(AppListState())
    val state: StateFlow<AppListState> = _state.asStateFlow()

    private val damageNotice = DamageNotice(application)
    private val _tagsLost = MutableStateFlow<TagsLost?>(null)
    /** The message at the top of the list after the database was found damaged, until it's closed. Changed on the main thread. */
    val tagsLost: StateFlow<TagsLost?> = _tagsLost.asStateFlow()

    private val _sheet = MutableStateFlow<SheetUi?>(null)
    /** The open tag sheet, or null. */
    val sheet: StateFlow<SheetUi?> = _sheet.asStateFlow()

    /**
     * The selected view is kept in the saved state, so it's still selected
     * when Android recreates AppFiler after stopping its process in the
     * background. It isn't checked until the first refresh: a tag deleted
     * meanwhile falls back to All then.
     */
    private val _filter = MutableStateFlow(savedFilter())
    /** All, Untagged, or the selected tag's view. */
    val filter: StateFlow<Filter> = _filter.asStateFlow()

    private val _selection = MutableStateFlow<Selection?>(null)
    /** Multi-select, or null when not selecting. Changed on the main thread. */
    val selection: StateFlow<Selection?> = _selection.asStateFlow()

    private val guideStore = GuideStore(application)
    private val _guideFinished = MutableStateFlow<Int?>(null)
    /** The highest step of the guide finished, or null until it's loaded. Changed on the main thread. */
    val guideFinished: StateFlow<Int?> = _guideFinished.asStateFlow()

    init {
        // Queued before the first refresh, so the list never shows without it.
        viewModelScope.launch {
            val stored = withContext(worker) { guideStore.load() }
            if (_guideFinished.value == null) _guideFinished.value = stored
        }
        viewModelScope.launch { _tagsLost.value = withContext(worker) { tagsLostNow() } }
    }

    private val _widgets = MutableStateFlow<List<PlacedWidget>?>(null)
    /** The widgets on the home screen, or null until [loadWidgets]. */
    val widgets: StateFlow<List<PlacedWidget>?> = _widgets.asStateFlow()

    fun loadWidgets() {
        viewModelScope.launch {
            _widgets.value = withTags {
                val stored = WidgetRepository(database)
                AppFilerWidget.placed(getApplication()).sorted()
                    .map { id -> PlacedWidget(id, stored.load(id)?.widgetTags.orEmpty().map { it.name }) }
            }
        }
    }

    /** Runs on [worker]. */
    private fun tagsLostNow(): TagsLost? = when {
        database.temporary -> TagsLost.NEW_TAGS_NOT_KEPT
        damageNotice.isDue() -> TagsLost.STARTED_AGAIN
        else -> null
    }

    /** "Close" on that message. */
    fun closeTagsLost() {
        _tagsLost.value = null
        viewModelScope.launch(worker) { damageNotice.close() }
    }

    /**
     * Runs [block] on [worker]. Everything that reads or writes tags goes
     * through here. If SQLite finds the database damaged, AppFiler starts
     * again with an empty one, and the caller's coroutine ends quietly:
     * what it was doing was about tags that are no longer there.
     */
    private suspend fun <T> withTags(block: suspend CoroutineScope.() -> T): T = withContext(worker) {
        try {
            // A widget may have found damage that this block wouldn't meet.
            if (database.foundDamaged) throw SQLiteDatabaseCorruptException("Found damaged by a widget")
            block()
        } catch (e: Exception) {
            if (e is CancellationException || !database.isDamaged(e)) throw e
            startAgain()
            throw CancellationException("The database was damaged", e)
        }
    }

    /** Sets the damaged database aside, and forgets everything that came from it. Runs on [worker]. */
    private fun startAgain() {
        database = AppFilerDatabase.startAgain(getApplication(), database)
        repository = TagRepository(database)
        // Their tag ids mean nothing in the new database, or another tag.
        withUndoSlot { clear() }
        sheetEdits = null
        sheetTarget = null
        uninstallCheck.onStop()
        val lost = tagsLostNow()
        viewModelScope.launch {
            _sheet.value = null
            _selection.value = null
            _tagsLost.value = lost
            val onScreen = session
            if (onScreen != null) onScreen.launch { refresh() } else show(withTags { buildState() })
        }
    }

    private fun setGuideFinished(finished: Int) {
        _guideFinished.value = finished
        guideStore.save(finished)
    }

    /** A step of the guide was done, whether or not its card was showing. */
    private fun finishGuideStep(step: Int) {
        // Not loaded: there's no list yet to do a step from, and a guess could overwrite a skip.
        val finished = _guideFinished.value ?: return
        setGuideFinished(finishedAfter(finished, step))
    }

    /** "Skip for now", on any card. */
    fun skipGuide() = setGuideFinished(GuideStep.LAST)

    /** "?": the guide starts again, on All. */
    fun replayGuide() {
        setGuideFinished(0)
        setFilter(Filter.All)
    }

    /** Only touched on [worker], in the same order as the writes; see [UndoSlot]. */
    private val undoSlot = UndoSlot()
    private val _undo = MutableStateFlow<PendingUndo?>(null)
    /** The change the snackbar offers to undo, or null. */
    val undo: StateFlow<PendingUndo?> = _undo.asStateFlow()

    /** Changes the undo slot and shows what it offers now. Runs on [worker]. */
    private fun <T> withUndoSlot(change: UndoSlot.() -> T): T = undoSlot.change().also { _undo.value = undoSlot.pending }

    /** Offers [change]'s undo, if there is one. Runs on [worker]. */
    private fun offerUndo(change: Pair<UndoMessage, UndoAction>?, sheetApps: Set<AppKey> = emptySet()) {
        if (change != null) withUndoSlot { offer(change.first, change.second, sheetApps) }
    }

    /** The open sheet's session. Only touched on [worker], so taps apply in order. */
    private var sheetEdits: SheetEdits? = null
    private var sheetTarget: SheetTarget? = null

    /** Everything started by onStart, cancelled together by onStop. Only touched on the main thread. */
    private var session: CoroutineScope? = null
    private var stopWatching: (() -> Unit)? = null
    private var debounce: Job? = null
    private var recheck: Job? = null

    /** The last query that could be used, kept to show while a refresh fails. Only touched on [worker]. */
    private var lastApps: List<LaunchableApp> = emptyList()
    private var lastRefreshFailed = false

    fun onStart() {
        if (session != null) return
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext.job))
        session = scope
        stopWatching = installed.watchChanges {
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
        val next = withTags {
            val query = installed.query()
            val result = uninstallCheck.refresh(
                query, repository.storedApps(), installed::lookup, repository.lastOnOtherStorage(),
            )
            // If AppFiler left the screen while this ran, change nothing.
            ensureActive()
            if (result is ReconcileResult.Done) {
                repository.applyReconcile(
                    result.remaps, result.deletedPackages, result.onOtherStorage, canForget = undoSlot.pending == null,
                )
                // An app moved to a new activity, or gone: a snapshot taken
                // before would put back rows under its old name.
                if (result.remaps.isNotEmpty() || result.deletedPackages.isNotEmpty()) withUndoSlot { clear() }
                // The new name can have a sheet open too, if an earlier
                // refresh listed it but couldn't finish: its snapshot lacks
                // the rows that have just arrived.
                endSheetOf(result.remaps.values.toSet())
            }
            // A failed lookup leaves the query itself usable; a failed, empty
            // or implausible query doesn't, so the last good list stays on screen.
            if (query is QueryResult.Ok && query.apps.any { it.key.packageName == installed.ownPackage }) {
                val now = query.apps.mapTo(HashSet()) { it.key }
                val gone = lastApps.mapTo(HashSet()) { it.key } - now
                lastApps = query.apps
                endSheetOf(gone)
            }
            lastRefreshFailed = result is ReconcileResult.Skipped
            buildState()
        }
        show(next)
        scheduleRecheck()
    }

    /**
     * The apps in [changed] just left the list (renamed by an update, removed,
     * disabled or archived) or were given another name's tags. An open sheet on any of them holds their old
     * names or rows, so it closes here, before anything more can be written from it,
     * and it offers no undo; nor does a sheet closed earlier. What was tapped
     * before is stored already, and moved with a renamed app. Runs on [worker].
     */
    private fun endSheetOf(changed: Set<AppKey>) {
        if (changed.isEmpty()) return
        withUndoSlot { clearSheetUndoOf(changed) }
        if (sheetEdits?.apps.orEmpty().none { it in changed }) return
        sheetEdits = null
        sheetTarget = null
        // A sheet just opened on another app stays; its session is queued behind this.
        _sheet.update { open -> open?.takeIf { it.header is SheetHeader.App && it.header.item.app.key !in changed } }
    }

    /** The list as stored now, without asking the system again. Runs on [worker]. */
    private fun buildState(): AppListState {
        val tags = repository.tags()
        val assignments = repository.assignments()
        WidgetRepository(database).check()
        val tagNames = tagNamesByApp(tags, assignments)
        database.proven()
        val apps = sortApps(lastApps, Collator.getInstance()).map { AppListItem(it, tagNames[it.key].orEmpty()) }
        return AppListState(
            loaded = true,
            apps = apps,
            showHint = showHint(assignments),
            refreshFailed = lastRefreshFailed,
            tags = tags,
            tagApps = appsByTag(tags, assignments, apps),
            appCounts = appCounts(tags, assignments),
        )
    }

    /**
     * Runs [write] on [worker], then shows the list, and the open sheet, as
     * stored afterwards. [write] offers no undo of its own, so it ends the
     * pending one, unless it [readsOnly].
     */
    private fun write(readsOnly: Boolean = false, write: () -> Unit) {
        viewModelScope.launch {
            val (list, sheet) = withTags {
                if (!readsOnly) withUndoSlot { clear() }
                write()
                val list = buildState()
                list to sheetUi(list)
            }
            show(list)
            _sheet.update { if (it == null) null else sheet }
        }
    }

    /**
     * Shows a new list. If the selected tag is gone, the view falls back to
     * All, and an app that's gone (uninstalled, disabled or archived) drops
     * out of the selection, as does a carried tag that's gone.
     */
    private fun show(list: AppListState) {
        _state.update { list }
        setFilter(resolveFilter(_filter.value, list.tags))
        _selection.update { it?.keptIn(list.apps, list.tags) }
    }

    fun selectFilter(filter: Filter) {
        setFilter(resolveFilter(filter, _state.value.tags))
    }

    private val _listWanted = MutableStateFlow(false)
    /** [openTag] was called, and the list isn't shown yet. Once it is, call [onListShown]. */
    val listWanted: StateFlow<Boolean> = _listWanted.asStateFlow()

    fun onListShown() {
        _listWanted.value = false
    }

    /**
     * "See all" in a widget: shows that tag's view. The tags may not be loaded
     * yet, so a tag that has gone falls back to All only when they are.
     */
    fun openTag(tagId: Long) {
        closeSheet()
        setFilter(Filter.Tag(tagId))
        _listWanted.value = true
    }

    private fun savedFilter(): Filter = when {
        saved.get<Boolean>(SAVED_FILTER_UNTAGGED) == true -> Filter.Untagged
        else -> saved.get<Long>(SAVED_FILTER_TAG)?.let(Filter::Tag) ?: Filter.All
    }

    /** Main thread, as the saved state requires. */
    private fun setFilter(filter: Filter) {
        _filter.value = filter
        saved[SAVED_FILTER_UNTAGGED] = filter == Filter.Untagged
        saved[SAVED_FILTER_TAG] = (filter as? Filter.Tag)?.id
    }

    /** "New tag" on the Tags screen. */
    fun createTag(name: TagNameResult.Valid) = write {
        try {
            repository.createTag(name)
        } catch (e: SQLiteConstraintException) {
            // Another tag took the name since the dialog checked it. Nothing was saved.
        }
    }

    /** Whether the tag is still there: a tap just before may have deleted it. Runs on [worker]. */
    private fun exists(tag: TagEntity) = repository.tags().any { it.id == tag.id }

    /**
     * Rename, from the Tags screen. A case-only rename is allowed. If the tag
     * has just gone, nothing is written and the pending undo stays.
     */
    fun renameTag(tag: TagEntity, name: TagNameResult.Valid) = write(readsOnly = true) {
        if (!exists(tag)) return@write
        withUndoSlot { clear() }
        try {
            repository.renameTag(tag.id, name)
        } catch (e: SQLiteConstraintException) {
            // Another tag took the name since the dialog checked it. Nothing was saved.
        }
    }

    /** Delete happens at once; the snackbar offers undo: "Deleted Games (12 apps)". A tag that has just gone is left alone. */
    fun deleteTag(tag: TagEntity) {
        viewModelScope.launch {
            val list = withTags {
                if (!exists(tag)) return@withTags buildState()
                val count = repository.assignments().count { it.tagId == tag.id }
                val undo = repository.deleteTag(tag.id)
                offerUndo(UndoMessage.TagDeleted(tag.name, count) to undo)
                buildState()
            }
            show(list)
        }
    }

    private fun sheetUi(list: AppListState): SheetUi? {
        val edits = sheetEdits ?: return null
        val header = when (val target = sheetTarget ?: return null) {
            is SheetTarget.One -> SheetHeader.App(list.apps.firstOrNull { it.app.key == target.item.app.key } ?: target.item)
            is SheetTarget.Many -> SheetHeader.Selection(target.apps.size)
        }
        val carried = if (header is SheetHeader.App) carriedFromSheet(list.tags, edits) else null
        return SheetUi(header, chipsFor(list.tags, edits), carried)
    }

    /** A long-press: the tag sheet for one app, with a snapshot of its rows (decision A). */
    fun openSheet(item: AppListItem) {
        _sheet.update { SheetUi(SheetHeader.App(item), emptyList()) }
        finishGuideStep(GuideStep.OPEN_SHEET)
        // Only a snapshot: the pending undo stays until a chip is tapped.
        write(readsOnly = true) { startSheet(SheetTarget.One(item), listOf(item.app.key)) }
    }

    /** "Choose tags for 5 apps" or "Choose other tags" in multi-select: the tag sheet for every selected app, with a snapshot of their rows. */
    fun openSelectionSheet() {
        val selected = _selection.value?.apps?.takeIf { it.isNotEmpty() } ?: return
        // In list order, so apps added to a tag in one go are appended alphabetically.
        val apps = selectionInListOrder(selected, _state.value.apps)
        if (apps.isEmpty()) return
        _sheet.update { SheetUi(SheetHeader.Selection(apps.size), emptyList()) }
        write(readsOnly = true) { startSheet(SheetTarget.Many(apps), apps) }
    }

    /** Starts the sheet's session, unless an app left the list since the tap: then no sheet opens. Runs on [worker]. */
    private fun startSheet(target: SheetTarget, apps: List<AppKey>) {
        val present = lastApps.mapTo(HashSet()) { it.key }
        if (!present.containsAll(apps)) return
        sheetTarget = target
        sheetEdits = repository.openSheet(apps)
    }

    /**
     * "Select more apps", or "Add more apps to Games", in one app's sheet: the
     * sheet closes as usual, and multi-select starts with that app and the
     * tag the label named. A selection cancelled earlier can't come back now.
     */
    fun selectMore() {
        val sheet = _sheet.value ?: return
        val app = (sheet.header as? SheetHeader.App)?.item ?: return
        closeSheet()
        if (sheet.carried != null) finishGuideStep(GuideStep.SELECT_MORE)
        viewModelScope.launch(worker) { withUndoSlot { clearReselect() } }
        _selection.value = Selection(setOf(app.app.key), sheet.carried?.id, hint = true)
    }

    /** A tap or long-press on a row in multi-select. */
    fun toggleSelected(key: AppKey) {
        _selection.update { it?.withApps(toggleSelection(it.apps, key)) }
    }

    /** "Select all": every app shown in the current view joins the selection. */
    fun selectAll(shown: List<AppListItem>) {
        _selection.update { it?.withApps(selectAllShown(it.apps, shown)) }
    }

    /**
     * Back or "Cancel" leaves multi-select. Two or more selected apps can be
     * brought back with Undo, which replaces the pending one; with fewer, the
     * pending undo stays.
     */
    fun cancelSelection() {
        val cancelled = _selection.value ?: return
        _selection.value = null
        if (offersReselect(cancelled)) viewModelScope.launch(worker) { withUndoSlot { offerReselect(cancelled) } }
    }

    /**
     * "Add to Games": the carried tag is added to the selected apps that lack
     * it, in list order, and the snackbar offers undo. Multi-select ends at
     * once, so nothing else can be done to the selection meanwhile. If the
     * tag turns out to be gone (an Undo tapped just before deleted it),
     * nothing is written and the selection comes back without it.
     */
    fun addCarriedTag() {
        val selected = _selection.value ?: return
        val tagId = selected.carriedTag ?: return
        _selection.value = null
        viewModelScope.launch {
            val (added, list) = withTags {
                val before = buildState()
                val tag = before.tags.firstOrNull { it.id == tagId }
                val apps = appsLackingTag(selected.apps, before.apps, before.tagApps[tagId].orEmpty())
                if (tag == null || apps.isEmpty()) return@withTags false to before
                offerUndo(UndoMessage.AddedToTag(tag.name, apps.size) to repository.addTag(apps, tagId))
                true to buildState()
            }
            show(list)
            if (added) finishGuideStep(GuideStep.ADD_TO_APPS)
            if (!added) _selection.update { it ?: selected.keptIn(list.apps, list.tags) }
        }
    }

    /**
     * "Remove from *tag*" in a tag view: the tag is removed from every selected
     * app that has it, in one transaction, and the snackbar offers undo. The
     * apps leave the view, so multi-select ends.
     */
    fun removeSelectionFromTag(tag: TagEntity) {
        val selected = _selection.value?.apps ?: return
        // At once, so a Cancel tapped meanwhile can't replace this undo.
        _selection.value = null
        viewModelScope.launch {
            val list = withTags {
                val had = repository.assignments().filter { it.tagId == tag.id }
                    .mapTo(HashSet()) { AppKey(it.packageName, it.activityName) }
                val apps = selected.filter { it in had }
                val offer = if (apps.isEmpty()) {
                    null
                } else {
                    UndoMessage.RemovedFromTag(tag.name, apps.size) to repository.removeTag(apps, tag.id)
                }
                offerUndo(offer)
                buildState()
            }
            show(list)
        }
    }

    /**
     * Moves an app within a tag, by menu or TalkBack action. The move counts
     * only the apps shown, so a hidden app keeps its place. The snackbar
     * says where the app is now, which TalkBack announces, and offers undo.
     */
    fun moveApp(tagId: Long, key: AppKey, move: Move) {
        viewModelScope.launch {
            val list = withTags {
                val (moved, after) = moveAppNow(tagId, key, move)
                offerUndo(moved?.let { UndoMessage.Moved(it.label, it.position) to it.undo })
                after
            }
            show(list)
        }
    }

    /** What a move did: where the app is now, and its undo. */
    private class Moved(val label: String, val position: Int, val undo: UndoAction)

    /**
     * Moves an app within a tag, and returns the move (null if nothing moved)
     * with the list as stored afterwards. Runs on [worker].
     */
    private fun moveAppNow(tagId: Long, key: AppKey, move: Move): Pair<Moved?, AppListState> {
        val present = lastApps.mapTo(HashSet()) { it.key }
        val inTag = repository.assignments().any {
            it.tagId == tagId && it.packageName == key.packageName && it.activityName == key.activityName
        }
        // The app left the tag or the list since the menu was shown: nothing to move.
        if (!inTag || key !in present) return null to buildState()
        val undo = repository.moveApp(tagId, key, move) { it in present }
        val list = buildState()
        val shown = list.tagApps[tagId].orEmpty()
        val item = shown.firstOrNull { it.app.key == key }
        return item?.let { Moved(it.app.label, shown.indexOf(it) + 1, undo) } to list
    }

    /**
     * A drag dropped an app at index [to] of a tag's shown apps: one drag,
     * one write, one undo. [expected] is the shown order when the drag began.
     * If it has changed since (an app came or went), the drop is out of date
     * and nothing moves. [done] gets whether anything moved, on the main thread.
     */
    fun dropApp(tagId: Long, key: AppKey, expected: List<AppKey>, to: Int, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var moved = false
            try {
                val (offer, list) = withTags {
                    val before = buildState()
                    val shown = before.tagApps[tagId].orEmpty().map { it.app.key }
                    val from = shown.indexOf(key)
                    if (shown != expected || from < 0 || to !in shown.indices || from == to) {
                        return@withTags null to before
                    }
                    val present = lastApps.mapTo(HashSet()) { it.key }
                    val undo = repository.moveAppTo(tagId, key, to) { it in present }
                    val list = buildState()
                    val after = list.tagApps[tagId].orEmpty()
                    val item = after.firstOrNull { it.app.key == key }
                    val offer = item?.let { UndoMessage.Moved(it.app.label, after.indexOf(it) + 1) to undo }
                    offerUndo(offer)
                    offer to list
                }
                show(list)
                moved = offer != null
            } finally {
                // Also when the database was damaged, or the drag would never settle.
                done(moved)
            }
        }
    }

    /** A drag dropped a tag at index [to] of the list of tags. Like [dropApp]: checked against [expected], one undo. */
    fun dropTag(tagId: Long, expected: List<Long>, to: Int, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var moved = false
            try {
                val (offer, list) = withTags {
                    val before = buildState()
                    val ids = before.tags.map { it.id }
                    val from = ids.indexOf(tagId)
                    if (ids != expected || from < 0 || to !in ids.indices || from == to) {
                        return@withTags null to before
                    }
                    val undo = repository.moveTagTo(tagId, to)
                    val list = buildState()
                    val index = list.tags.indexOfFirst { it.id == tagId }
                    val offer = UndoMessage.Moved(list.tags[index].name, index + 1) to undo
                    offerUndo(offer)
                    offer to list
                }
                show(list)
                moved = offer != null
            } finally {
                // Also when the database was damaged, or the drag would never settle.
                done(moved)
            }
        }
    }

    /** Moves a tag in the list of tags, by menu or TalkBack action, with undo. */
    fun moveTag(tag: TagEntity, move: Move) {
        viewModelScope.launch {
            val list = withTags {
                if (!exists(tag)) return@withTags buildState()
                val undo = repository.moveTag(tag.id, move)
                val after = buildState()
                val index = after.tags.indexOfFirst { it.id == tag.id }
                offerUndo(UndoMessage.Moved(tag.name, index + 1) to undo)
                after
            }
            show(list)
        }
    }

    /**
     * A Move action in one app's sheet, in a tag view. The sheet closes, which
     * ends its session, so no later tap restores a position the move has
     * renumbered; then the app moves. If chips were changed in the sheet,
     * one undo reverses both, in one transaction: the move first, then the
     * whole sheet, back to the rows as they were when it opened, deleting
     * any tag created in it. Otherwise the undo is the move's alone.
     */
    fun moveFromSheet(tagId: Long, move: Move) {
        val app = (_sheet.value?.header as? SheetHeader.App)?.item ?: return
        _sheet.update { null }
        viewModelScope.launch {
            val list = withTags {
                val sheet = endSheet()
                val (moved, after) = moveAppNow(tagId, app.app.key, move)
                val offer = when {
                    moved != null && sheet != null ->
                        UndoMessage.MovedAfterSheet(moved.label, moved.position, sheet.changedTags) to
                            UndoAction.moveFromSheet(moved.undo, sheet.undo)
                    moved != null -> UndoMessage.Moved(moved.label, moved.position) to moved.undo
                    sheet != null -> sheet.message to sheet.undo
                    else -> null
                }
                offerUndo(offer, sheet?.apps.orEmpty())
                after
            }
            show(list)
        }
    }

    /** A tap on a tag's chip in the sheet, saved at once. */
    fun tapChip(tagId: Long) = write {
        sheetEdits = repository.tapInSheet(sheetEdits ?: return@write, tagId)
        finishGuideIfTagAdded()
    }

    /** Step 2 of the guide: one app's sheet has added a tag. Runs on [worker]. */
    private fun finishGuideIfTagAdded() {
        if (sheetTarget is SheetTarget.One && sheetEdits?.addedTags().orEmpty().isNotEmpty()) {
            viewModelScope.launch { finishGuideStep(GuideStep.ADD_TAG) }
        }
    }

    /** "+ New tag" confirmed: the tag is created and applied straight away, and the sheet stays open. */
    fun createTagInSheet(name: TagNameResult.Valid) = write {
        val edits = sheetEdits ?: return@write
        try {
            sheetEdits = repository.createTagInSheet(edits, name).second
            finishGuideIfTagAdded()
        } catch (e: SQLiteConstraintException) {
            // Another tag took the name since the field checked it. Nothing was saved.
        }
    }

    /**
     * The sheet closed, by "Done", swipe, Back or "Select more apps": one undo for
     * everything done in it, if anything changed. A selection's sheet that
     * changed a tag also ends multi-select; one that changed nothing leaves
     * the selection as it was.
     */
    fun closeSheet() {
        _sheet.update { null }
        val carried = _selection.value?.carriedTag
        viewModelScope.launch {
            val ended = withTags { endSheet()?.also { offerUndo(it.message to it.undo, it.apps) } }
            // "Choose other tags" can add the carried tag too, which is step 4 of the guide.
            if (ended?.forSelection == true && carried in ended.addedTags) finishGuideStep(GuideStep.ADD_TO_APPS)
            if (ended?.forSelection == true) _selection.update { selectionAfterSheet(it, changed = true) }
        }
    }

    /**
     * A sheet session that changed something: how many tags, which were
     * added to every app, what the snackbar says, its undo, and whether it
     * was a selection's sheet.
     */
    private class EndedSheet(
        val changedTags: Int,
        val addedTags: Set<Long>,
        val message: UndoMessage,
        val undo: UndoAction.RestoreSheet,
        val forSelection: Boolean,
        val apps: Set<AppKey>,
    )

    /** Ends the open sheet's session. Returns null if it changed nothing. Runs on [worker]. */
    private fun endSheet(): EndedSheet? {
        val edits = sheetEdits
        val target = sheetTarget
        sheetEdits = null
        sheetTarget = null
        if (edits == null || target == null) return null
        val changed = edits.changedTags().size
        if (changed == 0) return null
        val message = when (target) {
            is SheetTarget.One -> UndoMessage.SheetChanged(target.item.app.label, changed)
            is SheetTarget.Many -> UndoMessage.SelectionChanged(target.apps.size, changed)
        }
        return EndedSheet(changed, edits.addedTags(), message, edits.undo(), target is SheetTarget.Many, edits.apps.toSet())
    }

    /**
     * "Undo" on the snackbar. Taken on [worker], just before it's written, so
     * a change written since (even one whose snackbar hasn't shown yet)
     * means this undo is out of date, and it does nothing. Undoing a
     * cancelled selection writes nothing: it only starts selecting again.
     */
    fun undo(id: Long) {
        viewModelScope.launch {
            val (target, list, sheet) = withTags {
                val target = withUndoSlot { take(id) } ?: return@withTags null
                if (target is UndoTarget.Write) repository.undo(target.action)
                val list = buildState()
                Triple(target, list, sheetUi(list))
            } ?: return@launch
            show(list)
            // A selection started meanwhile wins over the cancelled one.
            if (target is UndoTarget.Reselect) _selection.update { it ?: target.selection.restoredIn(list.apps, list.tags) }
            _sheet.update { if (it == null) null else sheet }
        }
    }

    /** The snackbar went without "Undo". */
    fun dismissUndo(id: Long) {
        viewModelScope.launch(worker) { withUndoSlot { dismiss(id) } }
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

    /** What the open sheet acts on: one app, or the selection it was opened on. */
    private sealed interface SheetTarget {
        data class One(val item: AppListItem) : SheetTarget

        data class Many(val apps: List<AppKey>) : SheetTarget
    }

    private companion object {
        const val CALLBACK_DEBOUNCE_MS = 500L
        const val SAVED_FILTER_TAG = "filter_tag"
        const val SAVED_FILTER_UNTAGGED = "filter_untagged"
    }
}
