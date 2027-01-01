// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.animation.ValueAnimator
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.appfiler.R
import org.appfiler.ui.theme.LocalGuideCardColors

// The shared buttons, hint and guide card. Every one of them in AppFiler is
// one of these, so they all look the same (DESIGN.md, "Look and feel"). Labels wrap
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

/**
 * Any other action: text only, dark green in light and bright green in dark.
 * Another [color] is only for "Skip for now", on a guide card.
 */
@Composable
fun TextAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = color),
        modifier = modifier,
    ) {
        Text(label, textAlign = TextAlign.Center)
    }
}

/** An action shown as an icon, grey like the others. TalkBack reads [label]. */
@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = label)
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
 * With [announce], TalkBack reads it when it appears.
 */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier, announce: Boolean = false) {
    Row(modifier = modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primaryContainer))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 4.dp).then(if (announce) Modifier.announced(text) else Modifier),
        )
    }
}

/**
 * TalkBack reads [text] when it appears. A live region is announced when it
 * changes, not reliably when it's new on screen, so its description is set a
 * moment later, once a closing tag sheet has gone.
 */
@Composable
internal fun Modifier.announced(text: String): Modifier {
    var announced by remember(text) { mutableStateOf(false) }
    LaunchedEffect(text) {
        delay(HINT_ANNOUNCE_DELAY_MS)
        announced = true
    }
    return semantics {
        liveRegion = LiveRegionMode.Polite
        if (announced) contentDescription = text
    }
}

private const val HINT_ANNOUNCE_DELAY_MS = 500L

/**
 * What has happened since a guide card appeared: whether TalkBack was told,
 * and whether the ring has pulsed. It's kept outside the card and the ring,
 * so scrolling them away and back doesn't repeat either.
 */
@Stable
class GuideEntrance {
    var announced by mutableStateOf(false)
    var pulsed by mutableStateOf(false)
}

/** A new entrance each time another [step]'s card appears. */
@Composable
fun rememberGuideEntrance(step: Int?): GuideEntrance = remember(step) { GuideEntrance() }

/**
 * One card of the beginner's guide: charcoal with green text, never solid
 * green like a button, with an arrow at the bottom
 * pointing at the control, which comes right under it and has the
 * [guideRing]. It's part of the layout, so it covers and blocks nothing.
 * The arrow is near the leading edge, or in the middle if [arrowCentered].
 * With [scrolls], for a place that doesn't scroll itself, the text scrolls
 * inside the card if there isn't room for it, and the arrow stays in sight.
 *
 * TalkBack announces the card when it appears, like a [Hint], and reads its
 * text as one item, then "Skip for now", then the control.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideCard(
    step: Int,
    title: String,
    entrance: GuideEntrance,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    example: String? = null,
    arrowCentered: Boolean = false,
    scrolls: Boolean = false,
) {
    LaunchedEffect(entrance) {
        delay(HINT_ANNOUNCE_DELAY_MS)
        entrance.announced = true
    }
    val colors = LocalGuideCardColors.current
    val shape = if (arrowCentered) CenteredCardShape else LeadingCardShape
    val count = stringResource(R.string.guide_step, step, GuideStep.LAST)
    val description = stringResource(R.string.guide_card_description, listOfNotNull(title, example).joinToString(". "), count)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.container, shape)
            .then(colors.outline?.let { Modifier.border(2.dp, it, shape) } ?: Modifier)
            .padding(bottom = ArrowHeight)
            .semantics { isTraversalGroup = true }
            .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp),
    ) {
        Row(
            modifier = Modifier.padding(end = 8.dp).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                if (entrance.announced) contentDescription = description
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_guide),
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(32.dp),
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, color = colors.content)
                if (example != null) {
                    Text(example, style = MaterialTheme.typography.bodyLarge, color = colors.smallText)
                }
            }
        }
        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                count,
                style = MaterialTheme.typography.labelLarge,
                color = colors.content,
                // Already read with the title.
                modifier = Modifier.align(Alignment.CenterVertically).clearAndSetSemantics {},
            )
            TextAction(stringResource(R.string.guide_skip), onSkip, color = colors.content)
        }
    }
}

private val ArrowHeight = 12.dp
private val LeadingCardShape = GuideCardShape(centered = false)
private val CenteredCardShape = GuideCardShape(centered = true)

/** A rounded card with an arrow under it. Near the leading edge, it's on the right in right-to-left layouts. */
private class GuideCardShape(private val centered: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val arrow = ArrowHeight.toPx()
        val bottom = size.height - arrow
        val inset = 28.dp.toPx()
        val x = when {
            centered -> size.width / 2
            layoutDirection == LayoutDirection.Rtl -> size.width - inset
            else -> inset
        }
        val card = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, bottom, CornerRadius(12.dp.toPx()))) }
        val tip = Path().apply {
            // From just inside the card, so no seam shows.
            moveTo(x - arrow, bottom - 1f)
            lineTo(x + arrow, bottom - 1f)
            lineTo(x, size.height)
            close()
        }
        Outline.Generic(Path.combine(PathOperation.Union, card, tip))
    }
}

/**
 * The ring around the control a guide card points at: bright green between
 * two thin dark edges, so it shows on any background, and [gap] away, so it
 * stands out around a green button too. A negative [gap] draws it inside,
 * for a control that reaches the edge of the screen. [corner] is how round
 * it is, by default to match a button. It's only drawn: the
 * control's size, place and touches don't change.
 *
 * It pulses three times when the card appears, then stays still. If the
 * system's animations are off, it doesn't pulse.
 */
@Composable
fun Modifier.guideRing(entrance: GuideEntrance, gap: Dp = 3.dp, corner: Dp = 28.dp): Modifier {
    val green = MaterialTheme.colorScheme.primaryContainer
    val edge = MaterialTheme.colorScheme.onPrimaryContainer
    val strength = remember(entrance) { Animatable(1f) }
    LaunchedEffect(entrance) {
        if (!entrance.pulsed && ValueAnimator.areAnimatorsEnabled()) {
            repeat(RING_PULSES) {
                strength.animateTo(RING_FAINT, tween(RING_HALF_PULSE_MS))
                strength.animateTo(1f, tween(RING_HALF_PULSE_MS))
            }
        }
        entrance.pulsed = true
    }
    return drawWithContent {
        drawContent()
        val whole = RingWidth.toPx()
        // The middle of the ring's line, from the control's edge.
        val out = gap.toPx() + whole / 2
        val topLeft = Offset(-out, -out)
        val ring = Size(size.width + 2 * out, size.height + 2 * out)
        val radius = CornerRadius(minOf(ring.minDimension / 2, corner.toPx()))
        drawRoundRect(edge, topLeft, ring, radius, Stroke(whole), alpha = strength.value)
        drawRoundRect(green, topLeft, ring, radius, Stroke(whole - 2 * RingEdge.toPx()), alpha = strength.value)
    }
}

private val RingWidth = 5.dp
private val RingEdge = 1.dp
private const val RING_PULSES = 3
private const val RING_FAINT = 0.15f
private const val RING_HALF_PULSE_MS = 350
