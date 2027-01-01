// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.appfiler.R
import org.appfiler.data.ChipState
import org.appfiler.data.Move
import org.appfiler.data.SheetEdits
import org.appfiler.data.TagEntity
import org.appfiler.tags.IcuGraphemeCounter
import org.appfiler.tags.TagNameResult

/** One tag's chip in the sheet. */
data class ChipUi(val tagId: Long, val name: String, val state: ChipState)

/** The top of the sheet: the app, or how many apps are selected. */
sealed interface SheetHeader {
    data class App(val item: AppListItem) : SheetHeader

    data class Selection(val count: Int) : SheetHeader
}

/**
 * What the open tag sheet shows. [carried] is the tag that "Select more
 * apps" would carry into multi-select, or null: the action's label and what
 * it does both come from it, so they always agree.
 */
data class SheetUi(val header: SheetHeader, val chips: List<ChipUi>, val carried: TagEntity? = null)

/** The one tag added in the sheet, to carry into multi-select. Null if none was added, or several. */
fun carriedFromSheet(tags: List<TagEntity>, edits: SheetEdits): TagEntity? =
    edits.addedTags().singleOrNull()?.let { id -> tags.firstOrNull { it.id == id } }

/** Every tag's chip, in tag order, as the sheet's session sees it now: on, off or mixed. */
fun chipsFor(tags: List<TagEntity>, edits: SheetEdits): List<ChipUi> =
    tags.map { ChipUi(it.id, it.name, edits.chip(it.id)) }

/** What TalkBack reads for a chip: "checked", "not checked" or "partially checked". */
fun ChipState.toggleableState(): ToggleableState = when (this) {
    ChipState.ON -> ToggleableState.On
    ChipState.OFF -> ToggleableState.Off
    ChipState.MIXED -> ToggleableState.Indeterminate
}

/**
 * The tag sheet for one app or a selection (decision A, plan §6). Each tap
 * is saved at once, so nothing is lost if the sheet is swiped away. Undo for
 * the whole sheet is offered once it closes, by "Done" or a swipe down.
 * "Done" stays at the bottom; everything above it scrolls when it doesn't
 * fit. One app's sheet also offers "Select more apps", which starts
 * multi-select with that app (or "Add more apps to Games", if Games is the
 * one tag added here), and in a tag view the [moves] that apply to the app
 * there. One app's sheet also has steps 2 and 3 of the guide, if they're
 * higher than [guideFinished].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagSheet(
    sheet: SheetUi,
    existingKeys: Set<String>,
    onTap: (Long) -> Unit,
    onCreate: (TagNameResult.Valid) -> Unit,
    onSelectMore: () -> Unit,
    onDismiss: () -> Unit,
    guideFinished: Int?,
    onSkipGuide: () -> Unit,
    moves: List<Move> = emptyList(),
    onMove: (Move) -> Unit = {},
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }

    // The sheet as it was when a new tag's name was confirmed: until it
    // changes, the tag is still being saved, and step 2 mustn't come back.
    var confirmedIn by remember { mutableStateOf<SheetUi?>(null) }
    val guide = if (sheet.header is SheetHeader.App) {
        guideCard(guideFinished, GuidePlace.AppSheet(sheet.carried != null, naming = creating || sheet === confirmedIn))
    } else {
        null
    }
    val entrance = rememberGuideEntrance(guide)

    // Opens at its full height, never half-way, where "Done" would be out of sight.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val title = when (val header = sheet.header) {
                        is SheetHeader.App -> header.item.app.label
                        is SheetHeader.Selection -> pluralStringResource(R.plurals.apps_selected, header.count, header.count)
                    }
                    (sheet.header as? SheetHeader.App)?.let { AppIcon(it.item.app.key) }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            stringResource(R.string.sheet_instructions),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (guide == GuideStep.ADD_TAG) {
                    // From the stored tags: the chips aren't there yet when the sheet opens.
                    val first = existingKeys.isEmpty()
                    GuideCard(
                        guide,
                        stringResource(if (first) R.string.guide_first_tag else R.string.guide_choose_tag),
                        entrance,
                        onSkipGuide,
                        example = if (first) stringResource(R.string.guide_first_tag_example) else null,
                    )
                }
                // Before the first tag, the only chip is "+ New tag", so the ring is around that.
                FlowRow(
                    modifier = if (guide == GuideStep.ADD_TAG) Modifier.guideRing(entrance, gap = 0.dp, corner = 12.dp) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sheet.chips.forEach { chip ->
                        TagToggleChip(chip.name, chip.state, onClick = { onTap(chip.tagId) })
                    }
                    if (!creating) {
                        NewTagChip(onClick = { creating = true })
                    }
                }
                if (creating) {
                    TagNameField(
                        text = name,
                        onTextChange = { name = it },
                        state = NameFieldState.of(name, IcuGraphemeCounter, existingKeys),
                        confirmLabel = stringResource(R.string.add_tag),
                        onConfirm = { valid ->
                            confirmedIn = sheet
                            onCreate(valid)
                            name = ""
                            creating = false
                        },
                    )
                }
                if (sheet.header is SheetHeader.App) {
                    // Full width, under the chips, as the sheet's actions (plan §6).
                    val selectMore = sheet.carried?.let { stringResource(R.string.add_more_apps_to_tag, it.name) }
                        ?: stringResource(R.string.select_more_apps)
                    val pointed = sheet.carried?.takeIf { guide == GuideStep.SELECT_MORE }
                    if (pointed == null) {
                        SheetAction(selectMore, onSelectMore, horizontalPadding = 0.dp)
                    } else {
                        // With many tags or large text, this would be out of sight below.
                        val view = remember { BringIntoViewRequester() }
                        LaunchedEffect(entrance.announced) { view.bringIntoView() }
                        Column(Modifier.bringIntoViewRequester(view), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            GuideCard(GuideStep.SELECT_MORE, stringResource(R.string.guide_more_apps, pointed.name), entrance, onSkipGuide)
                            SheetAction(selectMore, onSelectMore, Modifier.guideRing(entrance, corner = 12.dp), horizontalPadding = 0.dp)
                        }
                    }
                    moves.forEach { move -> SheetAction(moveLabel(move), { onMove(move) }, horizontalPadding = 0.dp) }
                }
            }
            // Not while a name is being typed: "Add" is the only button then,
            // so the name isn't lost by mistake.
            if (!creating) {
                FilledAction(
                    stringResource(R.string.done),
                    onClick = {
                        // Slides away as a swipe does, then closes the same way.
                        scope.launch { sheetState.hide() }
                            .invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                )
            }
        }
    }
}

/**
 * A tag chip: a tri-state toggle, read by TalkBack as "checked", "not
 * checked" or "partially checked". The states differ by more than colour: an
 * "on" chip has a tick and a filled background, a "mixed" chip (some of the
 * selected apps have the tag) a dash and an outline, an "off" chip only an
 * outline.
 */
@Composable
private fun TagToggleChip(name: String, state: ChipState, onClick: () -> Unit) {
    val on = state == ChipState.ON
    val colors = MaterialTheme.colorScheme
    val content = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant
    ChipFrame(
        background = if (on) colors.secondaryContainer else Color.Transparent,
        border = if (on) null else BorderStroke(1.dp, colors.outline),
        modifier = Modifier.triStateToggleable(
            state = state.toggleableState(),
            role = Role.Checkbox,
            onClick = onClick,
        ),
    ) {
        val mark = when (state) {
            ChipState.ON -> R.drawable.ic_check
            ChipState.MIXED -> R.drawable.ic_mixed
            ChipState.OFF -> null
        }
        mark?.let { Icon(painterResource(it), contentDescription = null, tint = content, modifier = Modifier.size(18.dp)) }
        Text(name, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@Composable
private fun NewTagChip(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ChipFrame(
        background = Color.Transparent,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    ) {
        Text(stringResource(R.string.new_tag), style = MaterialTheme.typography.labelLarge, color = colors.primary)
    }
}

/** The chip's shape. No fixed height: it grows with the font, and keeps a 48dp touch target. */
@Composable
internal fun ChipFrame(
    background: Color,
    border: BorderStroke?,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .then(modifier)
            .background(background, shape)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .heightIn(min = 32.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        content()
    }
}
