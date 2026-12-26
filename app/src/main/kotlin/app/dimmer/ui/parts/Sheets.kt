package app.dimmer.ui.parts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
