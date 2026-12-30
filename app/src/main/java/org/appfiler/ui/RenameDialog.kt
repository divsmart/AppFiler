// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import org.appfiler.R
import org.appfiler.tags.IcuGraphemeCounter
import org.appfiler.tags.TagNameResult

/**
 * The dialog to rename a tag, or to name a new one from the Tags screen. It
 * does the editing, so it isn't a confirmation. For a rename, [currentKey] is
 * the tag's own key, so a case-only rename ("bible study" to "Bible study")
 * is allowed.
 */
@Composable
fun RenameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    existingKeys: Set<String>,
    currentKey: String?,
    onConfirm: (TagNameResult.Valid) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    val state = NameFieldState.of(name, IcuGraphemeCounter, existingKeys, currentKey)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TagNameField(
                text = name,
                onTextChange = { name = it },
                state = state,
                confirmLabel = confirmLabel,
                onConfirm = onConfirm,
                inlineConfirm = false,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { (state.result as? TagNameResult.Valid)?.let(onConfirm) },
                enabled = state.canConfirm,
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
