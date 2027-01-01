// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.AppKey
import org.appfiler.data.AppTagEntity
import org.appfiler.data.TagEntity

/** What the list shows: every app, the apps without any tag, or one tag's apps in their custom order. */
sealed interface Filter {
    data object All : Filter

    /** Not a tag: it follows from the assignments, so nothing is stored for it. */
    data object Untagged : Filter

    data class Tag(val id: Long) : Filter
}

/**
 * A selected tag that no longer exists (deleted) falls back to All. So does
 * Untagged once no tag is left: the filter row goes then, and with it the way
 * back to All.
 */
fun resolveFilter(filter: Filter, tags: List<TagEntity>): Filter = when (filter) {
    Filter.All -> filter
    Filter.Untagged -> if (tags.isEmpty()) Filter.All else filter
    is Filter.Tag -> if (tags.none { it.id == filter.id }) Filter.All else filter
}

/** The apps without any tag, in the order of [apps], the alphabetical list. Hidden apps aren't in it. */
fun untaggedApps(apps: List<AppListItem>): List<AppListItem> = apps.filter { it.tags.isEmpty() }

/**
 * The tags a row shows: in a tag's view, only the app's other tags, since
 * every app there has that one. Names are unique, so the name is enough.
 */
fun tagsOnRow(item: AppListItem, viewed: TagEntity?): List<String> =
    if (viewed == null) item.tags else item.tags - viewed.name

/**
 * Each tag's apps, in the tag's order. Only apps in [present] are listed:
 * a disabled, archived or not-yet-rechecked app is hidden, and keeps its
 * place, so it comes back where it was.
 */
fun appsByTag(tags: List<TagEntity>, assignments: List<AppTagEntity>, present: List<AppListItem>): Map<Long, List<AppListItem>> {
    val byKey = present.associateBy { it.app.key }
    val byTag = assignments.groupBy { it.tagId }
    return tags.associate { tag ->
        tag.id to byTag[tag.id].orEmpty()
            .sortedWith(compareBy<AppTagEntity>({ it.position }, { it.packageName }, { it.activityName }))
            .mapNotNull { byKey[AppKey(it.packageName, it.activityName)] }
    }
}

/** How many apps carry each tag, hidden ones included: what deleting the tag would remove. */
fun appCounts(tags: List<TagEntity>, assignments: List<AppTagEntity>): Map<Long, Int> {
    val counts = assignments.groupingBy { it.tagId }.eachCount()
    return tags.associate { it.id to (counts[it.id] ?: 0) }
}

/**
 * "All", "Untagged", then every tag in order. One is selected at a time; the selected
 * chip has a tick, so it doesn't rely on colour alone. TalkBack reads each
 * as a tab, selected or not. The row scrolls sideways when the tags don't fit.
 */
@Composable
fun TagFilterRow(tags: List<TagEntity>, filter: Filter, onSelect: (Filter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChoice(stringResource(R.string.filter_all), filter == Filter.All) { onSelect(Filter.All) }
        FilterChoice(stringResource(R.string.filter_untagged), filter == Filter.Untagged) { onSelect(Filter.Untagged) }
        tags.forEach { tag ->
            val choice = Filter.Tag(tag.id)
            FilterChoice(tag.name, filter == choice) { onSelect(choice) }
        }
    }
}

@Composable
private fun FilterChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    ChipFrame(
        background = if (selected) colors.secondaryContainer else Color.Transparent,
        border = if (selected) null else BorderStroke(1.dp, colors.outline),
        modifier = Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick),
    ) {
        if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}
