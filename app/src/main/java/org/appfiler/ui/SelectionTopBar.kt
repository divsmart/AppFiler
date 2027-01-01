// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
 *
 * In a short window ([isShortWindow]) everything shares one line if it fits,
 * to leave room for the apps.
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
    val cancelAndCount: @Composable FlowRowScope.() -> Unit = {
        TextAction(stringResource(R.string.cancel), onCancel, Modifier.align(Alignment.CenterVertically))
        Text(
            pluralStringResource(R.plurals.selection_count, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    val actions: @Composable FlowRowScope.() -> Unit = {
        TextAction(stringResource(R.string.select_all), onSelectAll)
        if (tag != null) {
            TextAction(stringResource(R.string.remove_from_tag, tag.name), { onRemoveFromTag(tag) }, enabled = count > 0)
        }
    }
    Column(Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets).padding(horizontal = 8.dp)) {
        if (isShortWindow()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cancelAndCount()
                actions()
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { cancelAndCount() }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) { actions() }
        }
    }
}

/**
 * The next step in multi-select, where the thumb is. With a [carried] tag, a
 * full-width "Add to Games" button, enabled when [canAdd], and under it
 * "Choose other tags". Without one, "Choose tags for 5 apps". Both "Choose"
 * buttons open the tag sheet for the selection, and are disabled while
 * nothing is selected. Above them, until a second app is selected, a line
 * says what to do. With a carried tag, step 4 of the guide takes that line's
 * place, if it's higher than [guideFinished] and the screen is tall enough.
 * In a short window ([isShortWindow]) the line and the buttons sit side by
 * side if they fit, to leave room for the apps.
 * The bar is opaque and reaches the bottom edge of the screen, under the navigation bar, so no row shows through or around it.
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
    guideFinished: Int?,
    onSkipGuide: () -> Unit,
) {
    val short = isShortWindow()
    // On a phone held sideways, the card would be squashed to a sliver, so
    // the hint does its job there.
    val guide = guideCard(guideFinished, GuidePlace.Selecting(carried != null))
        ?.takeIf { !short }
    val entrance = rememberGuideEntrance(guide)
    // With the card, at most this much of the screen: the card scrolls if
    // it has to, so the buttons and some apps stay in sight.
    val maxHeight = windowHeight() * MAX_BAR_WITH_CARD
    val hint: (@Composable () -> Unit)? = if (showHint && guideFinished != null) {
        {
            Hint(
                carried?.let { stringResource(R.string.selection_hint_tag, it.name) }
                    ?: stringResource(R.string.selection_hint),
                announce = true,
            )
        }
    } else {
        null
    }
    // The main button, and "Choose other tags" if a tag is carried.
    val mainAction: @Composable (Modifier) -> Unit = { modifier ->
        if (carried != null) {
            FilledAction(stringResource(R.string.add_to_tag, carried.name), onAdd, modifier, enabled = canAdd)
        } else {
            FilledAction(pluralStringResource(R.plurals.choose_tags, count, count), onChooseTags, modifier, enabled = count > 0)
        }
    }
    val otherAction: @Composable (Modifier) -> Unit = { modifier ->
        if (carried != null) TextAction(stringResource(R.string.choose_other_tags), onChooseTags, modifier, enabled = count > 0)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        if (short) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                hint?.invoke()
                mainAction(Modifier.weight(1f))
                otherAction(Modifier.heightIn(min = 48.dp))
            }
            return@Surface
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (guide != null) Modifier.heightIn(max = maxHeight) else Modifier)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (guide != null && carried != null) {
                GuideCard(
                    guide,
                    stringResource(R.string.guide_add_to_tag, carried.name),
                    entrance,
                    onSkipGuide,
                    Modifier.weight(1f, fill = false),
                    arrowCentered = true,
                    scrolls = true,
                )
            } else {
                hint?.invoke()
            }
            val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            val ring = if (guide != null) Modifier.padding(vertical = 4.dp).guideRing(entrance) else Modifier
            mainAction(ring.then(wide))
            otherAction(wide)
        }
    }
}

private const val MAX_BAR_WITH_CARD = 0.5f

/** Under this, multi-select's bars would leave no room for the apps. */
private val SHORT_WINDOW = 480.dp

@Composable
private fun windowHeight(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

/** Whether the window is short, such as a phone held sideways. */
@Composable
private fun isShortWindow(): Boolean = windowHeight() < SHORT_WINDOW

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
