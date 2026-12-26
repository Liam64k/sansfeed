package app.dimmer.ui.parts

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.SectionMode
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.MOTION

private val Pill = RoundedCornerShape(percent = 50)

/** Fades after a tap. A change of theme shows at once, like the page around it. */
@Composable
private fun fade(target: Color): State<Color> =
    key(Dimmer.colors) { animateColorAsState(target, tween(MOTION), label = "colour") }

/** Allow, Wait, Block. Nothing is filled in while [selected] is null. */
@Composable
fun ModeSelector(
    name: String,
    selected: SectionMode?,
    onSelect: (SectionMode) -> Unit,
    modifier: Modifier = Modifier,
    /** Null shares the available width equally. */
    segmentWidth: Dp? = null,
    /** One choice per line, for when they don't fit beside each other. */
    vertical: Boolean = false,
) {
    val choice: @Composable (SectionMode, Modifier) -> Unit = { mode, m ->
        ModeChoice("$name, ${Words.mode(mode)}", Words.mode(mode), mode == selected, { onSelect(mode) }, vertical, m)
    }
    if (vertical) Column(modifier.selectableGroup()) {
        SectionMode.entries.forEach { choice(it, Modifier.fillMaxWidth()) }
    } else Row(modifier.selectableGroup()) {
        SectionMode.entries.forEach { choice(it, if (segmentWidth != null) Modifier.width(segmentWidth) else Modifier.weight(1f)) }
    }
}

@Composable
private fun ModeChoice(
    spoken: String,
    label: String,
    on: Boolean,
    onClick: () -> Unit,
    vertical: Boolean,
    modifier: Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val fill by fade(if (on) Dimmer.colors.text else Dimmer.colors.text.copy(alpha = 0f))
    val ink by fade(if (on) Dimmer.colors.background else Dimmer.colors.secondaryText)
    val place = if (vertical) Alignment.CenterStart else Alignment.Center
    Box(
        modifier
            .heightIn(min = DimmerSize.touch)
            .selectable(on, source, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = spoken },
        contentAlignment = place,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clip(Pill)
                .background(fill)
                .indication(source, ripple())
                .padding(horizontal = if (vertical) 16.dp else 0.dp, vertical = 6.dp),
            contentAlignment = place,
        ) {
            Text(
                text = label,
                style = DimmerType.secondaryMedium,
                color = ink,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

/** Drawn here because Material's switch can't show "some on, some off". */
@Composable
fun DimmerSwitch(state: ToggleableState, modifier: Modifier = Modifier) {
    val c = Dimmer.colors
    val on = state == ToggleableState.On
    val mixed = state == ToggleableState.Indeterminate
    val track by fade(if (on) c.text else c.background)
    val edge by fade(if (on) c.text else c.outline)
    val thumb by fade(if (on) c.background else c.outline)
    val thumbWidth by animateDpAsState(if (on) 24.dp else 16.dp, tween(MOTION), label = "width")
    val thumbHeight by animateDpAsState(if (on) 24.dp else if (mixed) 4.dp else 16.dp, tween(MOTION), label = "height")
    val centre by animateDpAsState(if (on) 36.dp else if (mixed) 26.dp else 16.dp, tween(MOTION), label = "place")
    Canvas(modifier.size(52.dp, 32.dp)) {
        val line = 2.dp.toPx()
        val round = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = round)
        drawRoundRect(
            edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
            CornerRadius((size.height - line) / 2), Stroke(line),
        )
        val w = thumbWidth.toPx()
        val h = thumbHeight.toPx()
        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) centre.toPx() else size.width - centre.toPx()
        drawRoundRect(thumb, Offset(x - w / 2, (size.height - h) / 2), Size(w, h), CornerRadius(h / 2))
    }
}

@Composable
fun FilledButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Lower for a button inside a page than for the main one at its foot. */
    minHeight: Dp = DimmerSize.oneLineRow,
) = PillButton(
    label, onClick, enabled, minHeight,
    textColor = if (enabled) Dimmer.colors.background else Dimmer.colors.secondaryText,
    modifier = modifier,
    look = Modifier.background(if (enabled) Dimmer.colors.text else Dimmer.colors.surface, Pill),
)

@Composable
fun OutlinedButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) = PillButton(
    label, onClick, enabled = true, DimmerSize.oneLineRow,
    textColor = Dimmer.colors.text,
    modifier = modifier,
    look = Modifier.border(1.dp, Dimmer.colors.outline, Pill),
)

@Composable
private fun PillButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    minHeight: Dp,
    textColor: Color,
    modifier: Modifier,
    look: Modifier,
) = Box(
    modifier
        .then(look)
        .clip(Pill)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = minHeight)
        .padding(horizontal = 24.dp, vertical = 8.dp),
    contentAlignment = Alignment.Center,
) {
    Text(label, style = DimmerType.bodyMedium, color = textColor, textAlign = TextAlign.Center)
}
