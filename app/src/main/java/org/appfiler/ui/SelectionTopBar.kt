// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.appfiler.R
import org.appfiler.data.AppKey
import org.appfiler.data.TagEntity

// The selection rules, plain Kotlin so they're JVM tests.

/** A tap or long-press on a row in multi-select toggles that app. */
fun toggleSelection(selected: Set<AppKey>, key: AppKey): Set<AppKey> =
    if (key in selected) selected - key else selected + key

/** "Select all" adds every app shown in the current view, and keeps the apps already selected elsewhere. */
fun selectAllShown(selected: Set<AppKey>, shown: List<AppListItem>): Set<AppKey> =
    selected + shown.map { it.app.key }

/**
 * Keeps only the selected apps that are still in the list. An app that was
 * uninstalled, disabled or archived while selected drops out, so no action
 * reaches an app the user can't see. Null (not selecting) stays null.
 */
fun pruneSelection(selected: Set<AppKey>?, present: List<AppListItem>): Set<AppKey>? {
    if (selected == null) return null
    val keys = present.mapTo(HashSet()) { it.app.key }
    return selected.filterTo(LinkedHashSet()) { it in keys }
}

/**
 * Whether "Tap the apps you want to tag." still shows once the selection is
 * [next]. It shows from the start of multi-select, while only the first app
 * is selected, and goes for good once a second app is selected.
 */
fun selectionHintAfter(showing: Boolean, next: Set<AppKey>?): Boolean =
    next != null && showing && next.size < 2

/**
 * The selection after the selection's tag sheet closes: if any tag was
 * changed, the job is done and multi-select ends (the snackbar offers Undo);
 * if nothing changed, the selection stays as it was.
 */
fun selectionAfterSheet(selected: Selection?, changed: Boolean): Selection? =
    if (changed) null else selected

/** The selected apps in the order of [apps], the alphabetical list. Apps no longer listed are left out. */
fun selectionInListOrder(selected: Set<AppKey>, apps: List<AppListItem>): List<AppKey> =
    apps.map { it.app.key }.filter { it in selected }

/**
 * The selected apps that don't have the tag yet, in list order: the ones
 * "Add to Games" adds. [tagged] are the listed apps that have it.
 */
fun appsLackingTag(selected: Set<AppKey>, apps: List<AppListItem>, tagged: List<AppListItem>): List<AppKey> {
    val have = tagged.mapTo(HashSet()) { it.app.key }
    return selectionInListOrder(selected, apps).filter { it !in have }
}

/**
 * Multi-select: the apps selected, the tag carried over from the sheet it
 * started from ("Add to Games"), held by ID, and whether the hint shows. One
 * value, so ending a selection or bringing it back handles all of it.
 */
data class Selection(val apps: Set<AppKey>, val carriedTag: Long? = null, val hint: Boolean = false) {
    fun withApps(next: Set<AppKey>) = copy(apps = next, hint = selectionHintAfter(hint, next))
}

/**
 * The selection once the list has changed: apps no longer listed drop out,
 * and so does a carried tag that no longer exists. The rest stays.
 */
fun Selection.keptIn(apps: List<AppListItem>, tags: List<TagEntity>): Selection =
    withApps(pruneSelection(this.apps, apps).orEmpty())
        .copy(carriedTag = carriedTag?.takeIf { id -> tags.any { it.id == id } })

/** Whether cancelling offers Undo: with one app, there's nothing much to lose. */
fun offersReselect(selection: Selection): Boolean = selection.apps.size >= 2

/** What Undo brings back after "Selection cancelled". Null if none of its apps is still listed. */
fun Selection.restoredIn(apps: List<AppListItem>, tags: List<TagEntity>): Selection? =
    keptIn(apps, tags).copy(hint = false).takeIf { it.apps.isNotEmpty() }

/**
 * The top bar in multi-select: "Cancel", "N selected" (announced by TalkBack
 * when it changes), "Select all", and in a tag view "Remove from *tag*".
 * Not a TopAppBar, whose height is fixed: here everything wraps onto more
 * lines at large font sizes rather than being cut off. Tagging the selection
 * is at the bottom, [SelectionBottomBar].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SelectionTopBar(
    count: Int,
    tag: TagEntity?,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
    onRemoveFromTag: (TagEntity) -> Unit,
) {
    Column(Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(horizontal = 8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterVertically)) {
                Text(stringResource(R.string.cancel))
            }
            Text(
                pluralStringResource(R.plurals.selection_count, count, count),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = onSelectAll) { Text(stringResource(R.string.select_all)) }
            if (tag != null) {
                TextButton(onClick = { onRemoveFromTag(tag) }, enabled = count > 0) {
                    Text(stringResource(R.string.remove_from_tag, tag.name))
                }
            }
        }
    }
}

/**
 * The next step in multi-select, where the thumb is. With a [carried] tag, a
 * full-width "Add to Games" button, enabled when [canAdd], and under it
 * "Choose other tags". Without one, "Choose tags for 5 apps". Both "Choose"
 * buttons open the tag sheet for the selection, and are disabled while
 * nothing is selected. Above them, until a second app is selected, a line
 * says what to do. The bar is opaque and reaches the bottom edge of the
 * screen, under the navigation bar, so no row shows through or around it.
 * The Scaffold puts the snackbar above it.
 */
@Composable
fun SelectionBottomBar(
    count: Int,
    showHint: Boolean,
    carried: TagEntity?,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onChooseTags: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showHint) {
                SelectionHint(
                    carried?.let { stringResource(R.string.selection_hint_tag, it.name) }
                        ?: stringResource(R.string.selection_hint),
                )
            }
            val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            if (carried != null) {
                Button(onClick = onAdd, enabled = canAdd, modifier = wide) {
                    Text(stringResource(R.string.add_to_tag, carried.name), textAlign = TextAlign.Center)
                }
                TextButton(onClick = onChooseTags, enabled = count > 0, modifier = wide) {
                    Text(stringResource(R.string.choose_other_tags), textAlign = TextAlign.Center)
                }
            } else {
                Button(onClick = onChooseTags, enabled = count > 0, modifier = wide) {
                    Text(pluralStringResource(R.plurals.choose_tags, count, count), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/**
 * The hint line, announced by TalkBack when it appears. A live region is
 * announced when it changes, not reliably when it's new on screen, so its
 * description is set a moment later, once the tag sheet has gone.
 */
@Composable
private fun SelectionHint(text: String) {
    var announce by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(HINT_ANNOUNCE_DELAY_MS)
        announce = true
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            if (announce) contentDescription = text
        },
    )
}

private const val HINT_ANNOUNCE_DELAY_MS = 500L

/**
 * An opaque strip behind the system navigation bar, as a Scaffold's bottom
 * bar when there's nothing else there. Rows stop above it instead of
 * scrolling under the three navigation buttons, which stay readable.
 */
@Composable
fun NavigationBarBackground() {
    Spacer(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsBottomHeight(WindowInsets.navigationBars),
    )
}
