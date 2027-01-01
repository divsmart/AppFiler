// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.data.WidgetEntity
import org.appfiler.data.WidgetTextSize
import org.appfiler.widget.WidgetSetupState

/**
 * Chooses a widget's tags and how it looks. With no tag to choose, or if the tags can't be
 * read, it says so, and the button opens AppFiler instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetSetupScreen(state: WidgetSetupState, adding: Boolean, onSave: (Set<Long>, WidgetEntity) -> Unit, onOpenAppFiler: () -> Unit) {
    var ticked by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var textSize by rememberSaveable { mutableStateOf<WidgetTextSize?>(null) }
    var showNames by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showTagName by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val choose = state as? WidgetSetupState.Choose
    // What's changed here, over what the widget has.
    val settings = (choose?.settings ?: WidgetEntity(0)).let {
        it.copy(
            textSize = textSize ?: it.textSize,
            showNames = showNames ?: it.showNames,
            showTagName = showTagName ?: it.showTagName,
        )
    }
    val changing = choose?.isSetUp ?: !adding
    val tags = choose?.tags.orEmpty()
    val before = ticked?.toSet() ?: choose?.current.orEmpty()
    val chosen = tags.map { it.id }.filter { it in before }.toSet()
    val problem = when {
        state == WidgetSetupState.Failed -> R.string.widget_setup_failed
        choose != null && tags.isEmpty() -> R.string.widget_setup_no_tags
        else -> null
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(if (changing) R.string.widget_setup_change_title else R.string.widget_setup_title)) }) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    // Here, not in the list, so that it's seen when the second tag is ticked.
                    if (chosen.size > 1) {
                        Text(
                            stringResource(R.string.widget_setup_size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    if (problem != null) {
                        FilledAction(stringResource(R.string.widget_setup_open), onOpenAppFiler, Modifier.fillMaxWidth())
                    } else {
                        FilledAction(
                            stringResource(if (changing) R.string.widget_setup_save else R.string.widget_setup_add),
                            onClick = { onSave(chosen, settings) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = chosen.isNotEmpty(),
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (problem != null) {
                item(key = "problem") { Hint(stringResource(problem), HintPadding) }
            }
            items(tags, key = { it.id }) { tag ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .toggleable(value = tag.id in chosen, role = Role.Checkbox) { on ->
                            ticked = (if (on) chosen + tag.id else chosen - tag.id).toLongArray()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = tag.id in chosen, onCheckedChange = null)
                    Text(tag.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                }
            }
            if (tags.isNotEmpty()) {
                item(key = "text-size") {
                    Column(Modifier.selectableGroup()) {
                        Text(
                            stringResource(R.string.widget_setup_text_size),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
                                .semantics { heading() },
                        )
                        WidgetTextSize.entries.forEach { size ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(selected = size == settings.textSize, role = Role.RadioButton) { textSize = size }
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = size == settings.textSize, onClick = null)
                                Text(
                                    stringResource(size.label),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(start = 16.dp),
                                )
                            }
                        }
                    }
                }
                item(key = "show-names") {
                    SwitchRow(stringResource(R.string.widget_setup_show_names), settings.showNames, Modifier.padding(top = 16.dp)) {
                        showNames = it
                    }
                }
                // With several tags, the column shows their names.
                if (chosen.size <= 1) {
                    item(key = "show-tag-name") {
                        SwitchRow(stringResource(R.string.widget_setup_show_tag_name), settings.showTagName) { showTagName = it }
                    }
                }
                item(key = "who-sees") {
                    Text(
                        stringResource(R.string.widget_setup_who_sees),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}

private val WidgetTextSize.label: Int
    get() = when (this) {
        WidgetTextSize.SMALL -> R.string.widget_text_small
        WidgetTextSize.MEDIUM -> R.string.widget_text_medium
        WidgetTextSize.LARGE -> R.string.widget_text_large
    }

@Composable
private fun SwitchRow(label: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}
