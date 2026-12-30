// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.AppKey

/**
 * One app: its icon, its name and its tags as small chips, which wrap onto
 * more lines rather than being cut off. Nothing has a fixed height, so the
 * row grows with the font size. TalkBack reads it as one item.
 *
 * A tap opens the app. A long-press opens the tag sheet, and never also
 * opens the app when the finger lifts.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AppRow(item: AppListItem, onOpen: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val label = item.app.label
    val description = if (item.tags.isEmpty()) {
        label
    } else {
        stringResource(R.string.app_row_with_tags, label, item.tags.joinToString(", "))
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .combinedClickable(
                onClickLabel = stringResource(R.string.open_app),
                onClick = onOpen,
                onLongClickLabel = stringResource(R.string.tag_app),
                onLongClick = onLongPress,
            )
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(item.app.key)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            if (item.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item.tags.forEach { TagChip(it) }
                }
            }
        }
    }
}

/** An app's icon, decorative: the text next to it always names the app. */
@Composable
fun AppIcon(key: AppKey) {
    val cache = IconCache.get(LocalContext.current)
    val icon: ImageBitmap? by produceState(cache.peek(key), key) {
        value = cache.load(key)
    }
    val size = Modifier.size(IconCache.ICON_SIZE_DP.dp)
    icon?.let { Image(bitmap = it, contentDescription = null, modifier = size) } ?: Box(size)
}

@Composable
private fun TagChip(name: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
