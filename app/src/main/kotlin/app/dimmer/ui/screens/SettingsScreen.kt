package app.dimmer.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import app.dimmer.ui.parts.Ask
import app.dimmer.ui.parts.AskGreyscaleAccess
import app.dimmer.ui.parts.ChoiceSheet
import app.dimmer.ui.parts.Heading
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.SwitchRow
import app.dimmer.ui.parts.ValueRow
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.Words

@Composable
fun SettingsScreen(
    state: SettingsState,
    onPause: (Boolean) -> Unit,
    onAccess: () -> Unit,
    onNeverSleeping: () -> Unit,
    onGreyscaleAccess: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onRemoveData: () -> Unit,
    onLicences: () -> Unit,
    onBack: () -> Unit,
) {
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var settingUpGrey by rememberSaveable { mutableStateOf(false) }

    Page(title = "Settings", onBack = onBack) {
        SwitchRow(
            label = "Pause everything",
            value = if (state.paused) "Every app works as normal" else null,
            state = ToggleableState(state.paused),
            onChange = onPause,
        )
        ValueRow("Theme", Words.theme(state.theme), { choosingTheme = true })
        Heading("Access", Modifier.padding(top = 24.dp, bottom = 4.dp))
        ValueRow("Accessibility", Words.access(state.access), onAccess)
        if (state.sleepsApps) ValueRow("Never sleeping apps", "Add Dimmer, or Samsung may stop it", onNeverSleeping)
        when (state.greyscaleStatus) {
            GreyStatus.NEEDS_ACCESS -> ValueRow(Words.greyscaleAccess(), "Off, needed for greyscale", onGreyscaleAccess)
            GreyStatus.MODE_OFF -> ValueRow("Dimmer greyscale mode", "Turned off in Android", onGreyscaleAccess)
            GreyStatus.NEEDS_SETUP -> ValueRow("Greyscale", Words.NEEDS_SETUP, { settingUpGrey = true })
            GreyStatus.NEEDS_COMPUTER -> ValueRow("Greyscale", Words.NEEDS_COMPUTER, { settingUpGrey = true })
            GreyStatus.READY, GreyStatus.UNSUPPORTED -> {}
        }
        Spacer(Modifier.height(24.dp))
        ValueRow("Remove all data", null, { asking = true })
        ValueRow("Version", state.version, null)
        ValueRow("Licences", null, onLicences)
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
    if (settingUpGrey) AskGreyscaleAccess(state.greyscaleStatus, onGreyscaleAccess) { settingUpGrey = false }
    if (asking) Ask(
        title = "Remove all data?",
        text = "This clears Dimmer's settings and usage history. Your apps stay installed.",
        confirm = "Remove",
        dismiss = "Cancel",
        onConfirm = { asking = false; onRemoveData() },
        onDismiss = { asking = false },
    )
}
