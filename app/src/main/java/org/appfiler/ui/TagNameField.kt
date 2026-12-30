// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import org.appfiler.R
import org.appfiler.tags.GraphemeCounter
import org.appfiler.tags.TAG_NAME_MAX_LENGTH
import org.appfiler.tags.TagName
import org.appfiler.tags.TagNameResult

/** What the name field shows for the text typed so far. Plain Kotlin, so it's a JVM test. */
data class NameFieldState(val length: Int, val result: TagNameResult) {
    /** "7/20". */
    val counter: String get() = "$length/$TAG_NAME_MAX_LENGTH"

    /** Past the limit, the counter turns to the error colour. */
    val overLimit: Boolean get() = length > TAG_NAME_MAX_LENGTH

    val canConfirm: Boolean get() = result is TagNameResult.Valid

    /** The message under the field, if any. An empty field shows none: confirm is simply disabled. */
    val error: NameError?
        get() = when (result) {
            is TagNameResult.TooLong -> NameError.TOO_LONG
            TagNameResult.Duplicate -> NameError.DUPLICATE
            TagNameResult.ForbiddenCharacter -> NameError.FORBIDDEN_CHARACTER
            TagNameResult.Empty, is TagNameResult.Valid -> null
        }

    companion object {
        /**
         * Typing past the limit isn't blocked: filtering text while a keyboard
         * is still composing it breaks emoji and CJK input (plan §5).
         */
        fun of(text: String, counter: GraphemeCounter, existingKeys: Set<String>, currentKey: String? = null) =
            NameFieldState(TagName.length(text, counter), TagName.validate(text, counter, existingKeys, currentKey))
    }
}

enum class NameError { TOO_LONG, DUPLICATE, FORBIDDEN_CHARACTER }

/**
 * The tag-name field, with its live counter. Used in the tag sheet, and by
 * the rename dialog in step 9.
 */
@Composable
fun TagNameField(
    text: String,
    onTextChange: (String) -> Unit,
    state: NameFieldState,
    confirmLabel: String,
    onConfirm: (TagNameResult.Valid) -> Unit,
    modifier: Modifier = Modifier,
    /** False in a dialog, which has its own confirm button. */
    inlineConfirm: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val confirm = { (state.result as? TagNameResult.Valid)?.let(onConfirm) }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text(stringResource(R.string.tag_name_label)) },
            singleLine = true,
            isError = state.error != null,
            supportingText = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.error?.let { errorText(it) }.orEmpty(), modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        state.counter,
                        color = if (state.overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { confirm() }),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        if (inlineConfirm) {
            TextButton(
                onClick = { confirm() },
                enabled = state.canConfirm,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
            ) { Text(confirmLabel) }
        }
    }
}

@Composable
private fun errorText(error: NameError): String = when (error) {
    NameError.TOO_LONG -> pluralStringResource(R.plurals.tag_name_too_long, TAG_NAME_MAX_LENGTH, TAG_NAME_MAX_LENGTH)
    NameError.DUPLICATE -> stringResource(R.string.tag_name_duplicate)
    NameError.FORBIDDEN_CHARACTER -> stringResource(R.string.tag_name_forbidden)
}
