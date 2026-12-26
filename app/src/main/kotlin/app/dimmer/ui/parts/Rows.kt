package app.dimmer.ui.parts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType

/** A line in a list: what it is, and under it what it's set to now. */
@Composable
fun ValueRow(
    label: String,
    value: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    note: String? = null,
    clickLabel: String? = null,
) = RowFrame(
    twoLines = value != null || note != null,
    modifier = modifier.then(
        if (onClick == null) Modifier.semantics(mergeDescendants = true) {}
        else Modifier.clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick),
    ),
) {
    // Something that can't be changed is drawn in the quieter grey, which still passes 4.5:1.
    RowText(label, value, note, labelColor = if (onClick == null) Dimmer.colors.secondaryText else Dimmer.colors.text)
}

@Composable
fun SwitchRow(
    label: String,
    value: String?,
    state: ToggleableState,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) = RowFrame(
    twoLines = value != null,
    // From mixed, the first tap turns it on everywhere.
    modifier = modifier.triStateToggleable(state, role = Role.Switch) { onChange(state != ToggleableState.On) },
) {
    RowText(label, value, null)
    DimmerSwitch(state)
}

@Composable
fun RowFrame(
    twoLines: Boolean,
    modifier: Modifier = Modifier,
    gap: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit,
) = Row(
    modifier
        .fillMaxWidth()
        .heightIn(min = if (twoLines) DimmerSize.twoLineRow else DimmerSize.oneLineRow)
        .padding(horizontal = DimmerSize.margin, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(gap),
    // Large text wraps to many lines. The icon then stays with the name instead of floating halfway down.
    verticalAlignment = if (LocalDensity.current.fontScale > 1.3f && twoLines) Alignment.Top else Alignment.CenterVertically,
    content = content,
)

@Composable
fun RowScope.RowText(label: String, value: String?, note: String?, labelColor: Color = Dimmer.colors.text) {
    Column(Modifier.weight(1f)) {
        Text(label, style = DimmerType.body, color = labelColor)
        if (value != null) Text(value, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
        if (note != null) Text(note, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
    }
}

@Composable
fun Paragraph(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    style = DimmerType.secondary,
    color = Dimmer.colors.secondaryText,
    modifier = modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin),
)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    style = DimmerType.secondaryMedium,
    color = Dimmer.colors.text,
    modifier = modifier
        .fillMaxWidth()
        .padding(horizontal = DimmerSize.margin)
        .semantics { heading() },
)

/** Keeps something inside the page's margins. */
@Composable
fun Inset(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin)) { content() }
