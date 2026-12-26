package app.dimmer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionMode
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.parts.AppFolder
import app.dimmer.ui.parts.AppHeader
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.Ask
import app.dimmer.ui.parts.ChoiceSheet
import app.dimmer.ui.parts.Inset
import app.dimmer.ui.parts.ModeSelector
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.parts.SwitchRow
import app.dimmer.ui.parts.ValueRow
import app.dimmer.ui.state.AppFace
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.PartLine
import app.dimmer.ui.state.RulesState
import app.dimmer.ui.state.Shared
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.valueOrNull
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType

private enum class Sheet { WAIT, UNLOCK, GREYSCALE, LIMIT, GREYSCALE_ACCESS }

/** The page for one app and for all of them. Every change is saved as it is made. */
@Composable
fun RulesScreen(
    state: RulesState,
    /** For the All apps icon. */
    allFaces: List<AppFace>,
    onEdit: (Edit) -> Unit,
    onOpenGreyscaleAccess: () -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val title = state.app?.name ?: "All apps"

    Page(
        title = title,
        onBack = onBack,
        header = {
            AppHeader(title) { if (state.app != null) AppIcon(state.app, size = 48.dp) else AppFolder(allFaces, size = 48.dp) }
        },
    ) {
        if (state.parts.isNotEmpty()) {
            Parts(state.parts) { key, mode -> onEdit(Edit.Mode(key, mode)) }
            Paragraph(
                "Wait shows a short pause first. Block takes you back to where you were." +
                    if (state.noneProven) " These are not fully tested yet and may sometimes miss." else "",
                Modifier.padding(top = 12.dp, bottom = 16.dp),
            )
        } else if (state.app != null) {
            Paragraph(
                "Dimmer can't tell the parts of ${state.app.name} apart yet. Everything below works for the whole app.",
                Modifier.padding(bottom = 16.dp),
            )
        }
        SwitchRow(
            label = "Wait before opening",
            value = waitBeforeOpening(state),
            state = when (state.waitBeforeOpening.valueOrNull) {
                true -> ToggleableState.On
                false -> ToggleableState.Off
                null -> ToggleableState.Indeterminate
            },
            onChange = { onEdit(Edit.WaitBeforeOpening(it)) },
        )
        ValueRow("Wait length", shown(state.waitSeconds, Words::seconds), { sheet = Sheet.WAIT })
        ValueRow("Unlock for", shown(state.unlockMinutes, Words::minutes), { sheet = Sheet.UNLOCK })
        val wantsGrey = state.greyscale.valueOrNull != GreyscaleMode.OFF
        ValueRow(
            label = "Greyscale",
            value = if (state.greyscaleAvailability == GreyscaleAvailability.UNSUPPORTED) "Needs Android 15 or newer"
            else shown(state.greyscale, Words::greyscale),
            note = "Needs Do Not Disturb access".takeIf {
                wantsGrey && state.greyscaleAvailability == GreyscaleAvailability.NEEDS_ACCESS
            },
            onClick = if (state.greyscaleAvailability == GreyscaleAvailability.UNSUPPORTED) null
            else ({ sheet = Sheet.GREYSCALE }),
        )
        ValueRow(
            label = "Daily limit",
            value = shown(state.dailyLimitMinutes, Words::limit) +
                (state.usedTodayMinutes?.let { ", ${Words.minutes(it)} used today" } ?: ""),
            onClick = { sheet = Sheet.LIMIT },
        )
        if (state.app != null) {
            Spacer(Modifier.height(16.dp))
            ValueRow("Remove ${state.app.name}", null, onRemove)
        }
    }

    val close = { sheet = null }
    when (sheet) {
        Sheet.WAIT -> Choices(
            "Wait length", "How long the pause lasts.", AppSettings.WAIT_SECONDS_CHOICES, Words::seconds,
            state.waitSeconds, { onEdit(Edit.WaitSeconds(it)) }, close,
        )
        Sheet.UNLOCK -> Choices(
            "Unlock for", "How long it stays open after a pause.", AppSettings.UNLOCK_MINUTES_CHOICES, Words::minutes,
            state.unlockMinutes, { onEdit(Edit.UnlockMinutes(it)) }, close,
        )
        Sheet.GREYSCALE -> Choices(
            "Greyscale", "Turns the whole screen grey while the app is open.", state.greyscaleChoices, Words::greyscale,
            state.greyscale,
            onPick = {
                onEdit(Edit.Greyscale(it))
                if (it != GreyscaleMode.OFF && state.greyscaleAvailability == GreyscaleAvailability.NEEDS_ACCESS) {
                    sheet = Sheet.GREYSCALE_ACCESS
                }
            },
            onDismiss = { if (sheet == Sheet.GREYSCALE) sheet = null },
        )
        Sheet.LIMIT -> Choices(
            "Daily limit", "At the limit you see the pause, and can carry on after it.", AppSettings.DAILY_LIMIT_CHOICES,
            Words::limit, state.dailyLimitMinutes, { onEdit(Edit.DailyLimit(it)) }, close,
        )
        Sheet.GREYSCALE_ACCESS -> Ask(
            title = "Allow Do Not Disturb access",
            text = "Android turns the screen grey through Do Not Disturb. Your notifications still arrive as normal.",
            confirm = "Open settings",
            dismiss = "Not now",
            onConfirm = { close(); onOpenGreyscaleAccess() },
            onDismiss = close,
        )
        null -> {}
    }
}

/** Says what happens, when that can be said in one line. */
private fun waitBeforeOpening(state: RulesState): String = shown(state.waitBeforeOpening) { on ->
    val wait = state.waitSeconds.valueOrNull
    val unlock = state.unlockMinutes.valueOrNull
    when {
        !on -> "Off"
        wait == null || unlock == null -> "On"
        else -> "${Words.seconds(wait)}, then open for ${Words.minutes(unlock)}"
    }
}

private fun <T> shown(value: Shared<T>, words: (T) -> String): String = when (value) {
    is Shared.Same -> words(value.value)
    Shared.Mixed -> Words.MIXED
}

@Composable
private fun <T> Choices(
    title: String,
    explanation: String,
    choices: List<T>,
    label: (T) -> String,
    current: Shared<T>,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) = ChoiceSheet(
    title, explanation, choices, label,
    isSelected = { current is Shared.Same && current.value == it },
    onPick, onDismiss,
)

/** The one grouped surface in the app. Names and choices share a line when all of them fit, otherwise none do. */
@Composable
private fun Parts(parts: List<PartLine>, onMode: (PartKey, SectionMode) -> Unit) = Inset {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Dimmer.colors.surface, RoundedCornerShape(24.dp)).padding(vertical = 8.dp),
    ) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labels = parts.map { it.name }
        val (segment, fits) = remember(labels, density, maxWidth) {
            with(density) {
                val word = SectionMode.entries.maxOf { measurer.measure(Words.mode(it), DimmerType.secondaryMedium).size.width }.toDp()
                val name = labels.maxOf { measurer.measure(it, DimmerType.body).size.width }.toDp()
                val segment = maxOf(word + 24.dp, 56.dp)
                segment to (name + 12.dp + segment * 3 <= maxWidth - 16.dp - 8.dp)
            }
        }
        Column {
            parts.forEach { part ->
                val note = part.note ?: Words.MIXED.takeIf { part.mode == Shared.Mixed }
                val text: @Composable (Modifier) -> Unit = { m ->
                    Column(m) {
                        Text(part.name, style = DimmerType.body, color = Dimmer.colors.text)
                        if (note != null) Text(note, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
                    }
                }
                val selector: @Composable (Modifier) -> Unit = { m ->
                    ModeSelector(part.name, part.mode.valueOrNull, { onMode(part.key, it) }, m, segment.takeIf { fits })
                }
                if (fits) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = DimmerSize.oneLineRow).padding(start = 16.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        text(Modifier.weight(1f))
                        selector(Modifier)
                    }
                } else {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        text(Modifier)
                        selector(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
