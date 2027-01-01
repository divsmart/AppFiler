// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.appfiler.R
import org.appfiler.apps.openApp
import org.appfiler.data.AppKey
import org.appfiler.data.ChipState
import org.appfiler.data.Positions
import org.appfiler.ui.reorder.DragHandle
import org.appfiler.ui.reorder.rememberDragReorderState
import org.appfiler.ui.reorder.reorderableItem
import org.appfiler.widget.WidgetSetupActivity

/** Which screen is showing. Screens are switched by state, with no navigation library. */
enum class Screen { LIST, TAGS, WIDGETS }

/** The whole app: the list, the Tags screen or the Widgets screen, sharing one snackbar host for undo. */
@Composable
fun AppFilerApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val tagsLost by viewModel.tagsLost.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.LIST) }

    // The message is on the list, so show the list, once per message.
    var tagsLostShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tagsLost) {
        if (tagsLost != null && !tagsLostShown) screen = Screen.LIST
        tagsLostShown = tagsLost != null
    }

    // The widget asked for a tag's view, which is on the list.
    val listWanted by viewModel.listWanted.collectAsStateWithLifecycle()
    LaunchedEffect(listWanted) {
        if (listWanted) {
            screen = Screen.LIST
            viewModel.onListShown()
        }
    }

    when (screen) {
        Screen.LIST -> AppListScreen(viewModel, snackbars, onOpenTags = { screen = Screen.TAGS })
        Screen.TAGS -> {
            BackHandler { screen = Screen.LIST }
            TagsScreen(
                state = state,
                snackbars = snackbars,
                onBack = { screen = Screen.LIST },
                onOpenWidgets = { screen = Screen.WIDGETS },
                onCreate = viewModel::createTag,
                onRename = viewModel::renameTag,
                onDelete = viewModel::deleteTag,
                onMove = viewModel::moveTag,
                onDrop = viewModel::dropTag,
            )
        }
        Screen.WIDGETS -> {
            val context = LocalContext.current
            val widgets by viewModel.widgets.collectAsStateWithLifecycle()
            BackHandler { screen = Screen.TAGS }
            // Each time it's shown, so also after one was changed, or removed from the home screen.
            LifecycleResumeEffect(viewModel) {
                viewModel.loadWidgets()
                onPauseOrDispose { }
            }
            WidgetsScreen(
                widgets,
                snackbars,
                onBack = { screen = Screen.TAGS },
                onChange = { context.startActivity(WidgetSetupActivity.change(context, it)) },
            )
        }
    }
    UndoSnackbar(
        undo,
        snackbars,
        onUndo = { id ->
            // A cancelled selection comes back on the list, so show it.
            if (undo?.let { it.id == id && it.target is UndoTarget.Reselect } == true) screen = Screen.LIST
            viewModel.undo(id)
        },
        onDismiss = viewModel::dismissUndo,
    )
}

/**
 * The home screen. Under the top bar, once a tag exists, the filter row:
 * "All" shows every launchable app alphabetically, and "Untagged" those
 * without a tag; a tag shows its apps in the tag's own order.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppListScreen(viewModel: MainViewModel, snackbars: SnackbarHostState, onOpenTags: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheet by viewModel.sheet.collectAsStateWithLifecycle()
    val selected by viewModel.filter.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val tagsLost by viewModel.tagsLost.collectAsStateWithLifecycle()
    val filter = resolveFilter(selected, state.tags)
    val guideFinished by viewModel.guideFinished.collectAsStateWithLifecycle()
    val viewedTag = (filter as? Filter.Tag)?.let { f -> state.tags.firstOrNull { it.id == f.id } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shown = when (filter) {
        Filter.All -> state.apps
        Filter.Untagged -> untaggedApps(state.apps)
        is Filter.Tag -> state.tagApps[filter.id].orEmpty()
    }

    // Each view opens at its first app. With one state for all of them, the
    // list would keep its place by row, and hide the apps above that row.
    val list = rememberSaveable(filter, saver = LazyListState.Saver) { LazyListState() }

    // In a tag view, outside multi-select, rows have drag handles. A drop is
    // one move, checked against the order when the drag began.
    val dragTag = (filter as? Filter.Tag)?.id?.takeIf { selection == null }
    val byKey = shown.associateBy { it.app.key }
    val reorder = rememberDragReorderState(
        list = list,
        order = if (dragTag != null) shown.map { it.app.key } else emptyList(),
        lazyKey = ::rowKey,
        onDrop = { key, expected, to, done ->
            if (dragTag != null) viewModel.dropApp(dragTag, key, expected, to, done) else done(false)
        },
    )
    val rows = if (dragTag != null) reorder.order(shown.map { it.app.key }).mapNotNull(byKey::get) else shown

    // Step 1 of the guide, above the first row. Steps 2 and 3 are in the tag
    // sheet, and step 4 in the bottom bar.
    val guide = if (selection == null) {
        guideCard(guideFinished, GuidePlace.AppList(rows = filter == Filter.All && state.loaded && rows.isNotEmpty()))
    } else {
        null
    }
    val entrance = rememberGuideEntrance(guide)
    // With TalkBack, the card and the hints name the "Tag" action, not the gesture.
    val talkBack = rememberTalkBackOn()
    // The list keeps its place by row, so a card added above would be out of sight.
    LaunchedEffect(guide) { if (guide != null) list.scrollToItem(0) }
    LaunchedEffect(tagsLost) { if (tagsLost != null) list.scrollToItem(0) }

    // Back leaves multi-select before it leaves the app.
    BackHandler(enabled = selection != null) { viewModel.cancelSelection() }

    Scaffold(
        topBar = {
            // One opaque header: the list scrolls under it, and without this
            // the action and filter rows (transparent) would show the rows through.
            Column(Modifier.background(TopAppBarDefaults.topAppBarColors().containerColor)) {
                val selecting = selection
                if (selecting == null) {
                    TopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        actions = {
                            IconAction(
                                R.drawable.ic_help,
                                stringResource(R.string.guide_show),
                                onClick = {
                                    viewModel.replayGuide()
                                    // If its card was already there, but scrolled away.
                                    scope.launch { list.scrollToItem(0) }
                                },
                            )
                            TextAction(stringResource(R.string.tags_button), onOpenTags)
                        },
                    )
                } else {
                    SelectionTopBar(
                        count = selecting.apps.size,
                        tag = viewedTag,
                        onCancel = viewModel::cancelSelection,
                        onSelectAll = { viewModel.selectAll(shown) },
                        onRemoveFromTag = viewModel::removeSelectionFromTag,
                    )
                }
                if (state.tags.isNotEmpty()) {
                    TagFilterRow(state.tags, filter, onSelect = viewModel::selectFilter, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
        },
        // In multi-select, the next step sits at the bottom: "Choose tags for 5
        // apps", or "Add to Games" with a carried tag.
        // Otherwise an opaque strip under the navigation bar. Either way the
        // Scaffold's bottom padding keeps the last row clear of it, and puts
        // the snackbar above it.
        bottomBar = {
            val selecting = selection
            if (selecting != null) {
                SelectionBottomBar(
                    count = selecting.apps.size,
                    showHint = selecting.hint,
                    carried = selecting.carriedTag?.let { id -> state.tags.firstOrNull { it.id == id } },
                    canAdd = selecting.carriedTag?.let { id ->
                        appsLackingTag(selecting.apps, state.apps, state.tagApps[id].orEmpty()).isNotEmpty()
                    } == true,
                    onAdd = viewModel::addCarriedTag,
                    onChooseTags = viewModel::openSelectionSheet,
                    guideFinished = guideFinished,
                    onSkipGuide = viewModel::skipGuide,
                )
            } else {
                NavigationBarBackground()
            }
        },
        snackbarHost = { SnackbarHost(snackbars) },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), state = list, contentPadding = padding) {
            tagsLost?.let { lost ->
                item(key = "tags-lost") { TagsLostMessage(lost, onClose = viewModel::closeTagsLost) }
            }
            if (state.refreshFailed) {
                item(key = "refresh-failed") { RefreshFailed(onRetry = viewModel::retry) }
            }
            // The card takes the hint's place. Neither shows until the guide's progress is loaded.
            if (guide != null) {
                item(key = "guide") {
                    GuideCard(
                        guide,
                        stringResource(if (talkBack) R.string.guide_hold_talkback else R.string.guide_hold),
                        entrance,
                        viewModel::skipGuide,
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        example = if (talkBack) stringResource(R.string.guide_hold_talkback_how) else null,
                    )
                }
            } else if (guideFinished != null &&
                showLongPressHint(filter, state.showHint, state.loaded, selecting = selection != null)
            ) {
                item(key = "hint") { Hint(stringResource(if (talkBack) R.string.hint_long_press_talkback else R.string.hint_long_press), HintPadding) }
            }
            if (filter is Filter.Tag && shown.isEmpty()) {
                item(key = "empty-tag") { Hint(stringResource(if (talkBack) R.string.empty_tag_talkback else R.string.empty_tag), HintPadding) }
            }
            // Not when there are no apps to speak of, because the list couldn't be read.
            if (filter == Filter.Untagged && shown.isEmpty() && state.apps.isNotEmpty()) {
                item(key = "none-untagged") { Hint(stringResource(R.string.none_untagged), HintPadding) }
            }
            itemsIndexed(rows, key = { _, it -> rowKey(it.app.key) }) { index, item ->
                val failed = stringResource(R.string.open_app_failed, item.app.label)
                // In a tag view, the moves are TalkBack actions on the row (not while selecting).
                val actions = if (filter is Filter.Tag && selection == null) {
                    moveActions(Positions.available(index, rows.size)) { viewModel.moveApp(filter.id, item.app.key, it) }
                } else {
                    emptyList()
                }
                AppRow(
                    item,
                    onOpen = { if (!openApp(context, item.app.key)) scope.launch { snackbars.showSnackbar(failed) } },
                    onLongPress = { viewModel.openSheet(item) },
                    tags = tagsOnRow(item, viewedTag),
                    selected = selection?.let { item.app.key in it.apps },
                    onToggle = { viewModel.toggleSelected(item.app.key) },
                    actions = actions,
                    modifier = when {
                        dragTag != null ->
                            Modifier.reorderableItem(this, reorder, item.app.key, MaterialTheme.colorScheme.surfaceContainerHigh)
                        // Inside the row, which reaches both edges of the screen.
                        guide != null && index == 0 -> Modifier.guideRing(entrance, gap = (-6).dp, corner = 12.dp)
                        else -> Modifier
                    },
                    trailing = if (dragTag != null) {
                        {
                            DragHandle(reorder, item.app.key, stringResource(R.string.reorder_handle, item.app.label), actions)
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }

    sheet?.let { open ->
        // In a tag view, one app's sheet offers the moves, while the app still has that tag.
        val tagId = (filter as? Filter.Tag)?.id
        val app = (open.header as? SheetHeader.App)?.item?.app?.key
        val stillTagged = open.chips.any { it.tagId == tagId && it.state == ChipState.ON }
        val moves = if (tagId != null && app != null && stillTagged) {
            Positions.available(shown.indexOfFirst { it.app.key == app }, shown.size)
        } else {
            emptyList()
        }
        TagSheet(
            sheet = open,
            existingKeys = state.tags.mapTo(HashSet()) { it.nameKey },
            onTap = viewModel::tapChip,
            onCreate = viewModel::createTagInSheet,
            onSelectMore = viewModel::selectMore,
            onDismiss = viewModel::closeSheet,
            guideFinished = guideFinished,
            onSkipGuide = viewModel::skipGuide,
            moves = moves,
            onMove = { move -> tagId?.let { viewModel.moveFromSheet(it, move) } },
        )
    }
}

/** A row's key in the LazyColumn. Keys must be saveable, so it's a string. */
private fun rowKey(key: AppKey): Any = "${key.packageName}/${key.activityName}"

/** A hint above the rows of a list. */
internal val HintPadding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)

/** "Your tags couldn't be read…", until it's closed. Announced by TalkBack when it appears. */
@Composable
internal fun TagsLostMessage(lost: TagsLost, onClose: () -> Unit) {
    val text = stringResource(
        when (lost) {
            TagsLost.STARTED_AGAIN -> R.string.tags_lost
            TagsLost.NEW_TAGS_NOT_KEPT -> R.string.tags_lost_not_kept
        },
    )
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 8.dp).announced(text),
            )
            TextAction(stringResource(R.string.close), onClose, Modifier.align(Alignment.End))
        }
    }
}

/** "Couldn't read the list of apps", with "Try again". Announced by TalkBack when it appears. */
@Composable
private fun RefreshFailed(onRetry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.refresh_failed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextAction(stringResource(R.string.try_again), onRetry)
        }
    }
}
