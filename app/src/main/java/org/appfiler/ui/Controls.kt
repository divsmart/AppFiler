// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// The shared buttons and hint. Every button and hint in AppFiler is one of
// these, so they all look the same (DESIGN.md, "Look and feel"). Labels wrap
// at large font sizes. Disabled buttons are grey.

/** The main action: solid green, in both themes. */
@Composable
fun FilledAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(label, textAlign = TextAlign.Center)
    }
}

/** Any other action: text only, dark green in light and bright green in dark. */
@Composable
fun TextAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        modifier = modifier,
    ) {
        Text(label, textAlign = TextAlign.Center)
    }
}

/** A screen's main action, floating over its list: the same solid green. */
@Composable
fun FloatingAction(label: String, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(label)
    }
}

/**
 * A line that says what to do: a green bar down the leading edge, and the
 * text in the normal text colour. No fill, no outline and no tap, so it
 * doesn't look like a button.
 *
 * With [announce], TalkBack reads it when it appears. A live region is
 * announced when it changes, not reliably when it's new on screen, so its
 * description is set a moment later, once a closing tag sheet has gone.
 */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier, announce: Boolean = false) {
    var announced by remember { mutableStateOf(false) }
    if (announce) {
        LaunchedEffect(Unit) {
            delay(HINT_ANNOUNCE_DELAY_MS)
            announced = true
        }
    }
    Row(modifier = modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primaryContainer))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 4.dp).semantics {
                if (announce) liveRegion = LiveRegionMode.Polite
                if (announced) contentDescription = text
            },
        )
    }
}

private const val HINT_ANNOUNCE_DELAY_MS = 500L
