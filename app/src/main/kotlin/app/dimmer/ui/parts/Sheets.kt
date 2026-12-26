package app.dimmer.ui.parts

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimeInputDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import kotlinx.coroutines.launch

/** Pick one. Tapping saves and closes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceSheet(
    title: String,
    explanation: String?,
    choices: List<T>,
    label: (T) -> String,
    isSelected: (T) -> Boolean,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    /** A second line under a choice. */
    note: (T) -> String? = { null },
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Dimmer.colors.raised,
        contentColor = Dimmer.colors.text,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                title,
                style = DimmerType.bodyMedium,
                modifier = Modifier.padding(horizontal = DimmerSize.margin).semantics { heading() },
            )
            if (explanation != null) Paragraph(explanation, Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                choices.forEach { choice ->
                    val on = isSelected(choice)
                    RowFrame(
                        twoLines = note(choice) != null,
                        modifier = Modifier.selectable(on, role = Role.RadioButton) {
                            onPick(choice)
                            scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                        },
                    ) {
                        RadioButton(selected = on, onClick = null)
                        RowText(label(choice), note(choice), null)
                    }
                }
            }
        }
    }
}

/** A question with two answers. */
@Composable
fun Ask(title: String, text: String, confirm: String, dismiss: String, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dimmer.colors.raised,
        tonalElevation = 0.dp,
        title = { Text(title, style = DimmerType.title, color = Dimmer.colors.text) },
        text = { Text(text, style = DimmerType.body, color = Dimmer.colors.secondaryText) },
        confirmButton = { TextButton(onConfirm) { Text(confirm, style = DimmerType.bodyMedium) } },
        dismissButton = { TextButton(onDismiss) { Text(dismiss, style = DimmerType.bodyMedium) } },
    )

/** Pick any number. Each tap counts at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> PickSheet(
    title: String,
    choices: List<T>,
    label: (T) -> String,
    isOn: (T) -> Boolean,
    onToggle: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Dimmer.colors.raised,
        contentColor = Dimmer.colors.text,
        tonalElevation = 0.dp,
    ) {
        Text(
            title,
            style = DimmerType.bodyMedium,
            modifier = Modifier.padding(horizontal = DimmerSize.margin).semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            choices.forEach { choice ->
                val on = isOn(choice)
                RowFrame(twoLines = false, modifier = Modifier.toggleable(on, role = Role.Checkbox) { onToggle(choice) }) {
                    RowText(label(choice), null, null)
                    Checkbox(checked = on, onCheckedChange = null)
                }
            }
        }
        FilledButton(
            "Done",
            { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } },
            Modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin, vertical = 16.dp),
        )
    }
}

/** A clock, or two number fields where a clock or its numbers wouldn't fit. [minute] is of the day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(title: String, minute: Int, clock24: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val time = rememberTimePickerState(minute / 60, minute % 60, clock24)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dimmer.colors.raised,
        tonalElevation = 0.dp,
        title = { Text(title, style = DimmerType.bodyMedium, color = Dimmer.colors.text) },
        text = {
            Box(Modifier.fillMaxWidth(), Alignment.Center) {
                val c = Dimmer.colors
                // Dark sheets have the colour of surfaces.
                val well = if (c.raised == c.surface) c.background else c.surface
                if (LocalConfiguration.current.screenHeightDp < 560 || LocalDensity.current.fontScale > 1.3f) TimeInput(
                    time,
                    colors = TimeInputDefaults.colors(
                        periodSelectorSelectedContainerColor = c.text, periodSelectorSelectedContentColor = c.background,
                    ),
                ) else TimePicker(
                    time,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = well,
                        timeSelectorSelectedContainerColor = c.text, timeSelectorSelectedContentColor = c.background,
                        timeSelectorContainerColor = well, timeSelectorContentColor = c.text,
                        periodSelectorSelectedContainerColor = c.text, periodSelectorSelectedContentColor = c.background,
                    ),
                )
            }
        },
        confirmButton = { TextButton({ onPick(time.hour * 60 + time.minute) }) { Text("OK", style = DimmerType.bodyMedium) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", style = DimmerType.bodyMedium) } },
    )
}

/** Asks for what greyscale needs, from Android's settings or from a computer. */
@Composable
fun AskGreyscaleAccess(status: GreyStatus, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    when (status) {
        // It was allowed while this was open.
        GreyStatus.READY -> return LaunchedEffect(Unit) { onDismiss() }
        GreyStatus.NEEDS_SETUP -> return SetUpGreyscale(onOpenSettings, onDismiss)
        GreyStatus.NEEDS_COMPUTER -> return GreyscaleCommand(onDismiss)
        else -> {}
    }
    val off = status == GreyStatus.MODE_OFF
    Ask(
        title = if (off) "Turn on Dimmer's greyscale mode" else "Allow ${Words.greyscaleAccess()}",
        text = (if (off) "Android's settings have it turned off." else "Android turns the screen grey with a mode.") +
            " Your notifications still arrive as normal.",
        confirm = "Open settings",
        dismiss = "Not now",
        onConfirm = { onDismiss(); onOpenSettings() },
        onDismiss = onDismiss,
    )
}

private val SETUP_STEPS = listOf(
    "In Color correction, choose Grayscale. Its own switch has to be off.",
    "Give the shortcut with both volume keys to Color correction, and to nothing else.",
    "Come back to Dimmer. From then on it presses the shortcut for you.",
)

/** Stays open while the user is in Android's settings, because the steps are needed again on the way. */
@Composable
private fun SetUpGreyscale(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    var command by rememberSaveable { mutableStateOf(false) }
    if (command) return GreyscaleCommand(onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dimmer.colors.raised,
        tonalElevation = 0.dp,
        title = { Text("Set up greyscale", style = DimmerType.title, color = Dimmer.colors.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SETUP_STEPS.forEachIndexed { index, step ->
                    Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${index + 1}", Modifier.widthIn(min = 12.dp), style = DimmerType.bodyMedium, color = Dimmer.colors.text)
                        Text(step, style = DimmerType.body, color = Dimmer.colors.secondaryText)
                    }
                }
                Text(
                    "Use a computer instead",
                    style = DimmerType.secondary,
                    color = Dimmer.colors.secondaryText,
                    modifier = Modifier
                        .clickable(role = Role.Button) { command = true }
                        .heightIn(min = DimmerSize.touch)
                        .wrapContentHeight(),
                )
            }
        },
        confirmButton = { TextButton(onOpenSettings) { Text("Open settings", style = DimmerType.bodyMedium) } },
        dismissButton = { TextButton(onDismiss) { Text("Not now", style = DimmerType.bodyMedium) } },
    )
}

@Composable
private fun GreyscaleCommand(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val command = Words.greyscaleCommand(context.packageName)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dimmer.colors.raised,
        tonalElevation = 0.dp,
        title = { Text("Allow greyscale", style = DimmerType.title, color = Dimmer.colors.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Turn on USB debugging, connect this phone to a computer and run this there:",
                    style = DimmerType.body,
                    color = Dimmer.colors.secondaryText,
                )
                Spacer(Modifier.height(16.dp))
                SelectionContainer { Text(command, style = DimmerType.body, color = Dimmer.colors.text) }
            }
        },
        confirmButton = {
            TextButton({
                val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, command)
                context.startActivity(Intent.createChooser(text, null))
            }) { Text("Share", style = DimmerType.bodyMedium) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Close", style = DimmerType.bodyMedium) } },
    )
}
