package app.dimmer.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.ThemeMode
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.parts.Ask
import app.dimmer.ui.parts.ChoiceSheet
import app.dimmer.ui.parts.Heading
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.SwitchRow
import app.dimmer.ui.parts.ValueRow
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.Words

@Composable
fun SettingsScreen(
    state: SettingsState,
    onPause: (Boolean) -> Unit,
    onAccess: () -> Unit,
    onGreyscaleAccess: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onRemoveData: () -> Unit,
    onBack: () -> Unit,
) {
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }

    Page(title = "Settings", onBack = onBack) {
        SwitchRow(
            label = "Pause everything",
            value = if (state.paused) "Every app works as normal" else "Turns off blocking, waits, greyscale and limits",
            state = ToggleableState(state.paused),
            onChange = onPause,
        )
        ValueRow("Theme", Words.theme(state.theme), { choosingTheme = true })
        Heading("Access", Modifier.padding(top = 24.dp, bottom = 4.dp))
        ValueRow("Accessibility", if (state.accessOn) "On" else "Off", onAccess)
        when (state.greyscaleAvailability) {
            GreyscaleAvailability.NEEDS_ACCESS ->
                ValueRow("Do Not Disturb", "Off, greyscale needs it", onGreyscaleAccess)
            GreyscaleAvailability.READY, GreyscaleAvailability.UNSUPPORTED -> {}
        }
        Heading("Dimmer", Modifier.padding(top = 24.dp, bottom = 4.dp))
        ValueRow("Remove all data", "Deletes your settings and usage times", { asking = true })
        ValueRow("Version", state.version, null)
    }

    if (choosingTheme) ChoiceSheet(
        title = "Theme",
        explanation = null,
        choices = ThemeMode.entries,
        label = Words::theme,
        isSelected = { it == state.theme },
        onPick = onTheme,
        onDismiss = { choosingTheme = false },
    )
    if (asking) Ask(
        title = "Remove all data?",
        text = "Your apps, settings and usage times are deleted from this phone. Blocking stops.",
        confirm = "Remove",
        dismiss = "Cancel",
        onConfirm = { asking = false; onRemoveData() },
        onDismiss = { asking = false },
    )
}
