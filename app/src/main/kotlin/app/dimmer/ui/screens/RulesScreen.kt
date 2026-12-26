package app.dimmer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.triStateToggleable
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
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.ui.parts.AppFolder
import app.dimmer.ui.parts.AppHeader
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.AskGreyscaleAccess
import app.dimmer.ui.parts.ChoiceSheet
import app.dimmer.ui.parts.DimmerSwitch
import app.dimmer.ui.parts.Inset
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Selector
import app.dimmer.ui.parts.ValueRow
import app.dimmer.ui.state.AppFace
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.PartLine
import app.dimmer.ui.state.RulesState
import app.dimmer.ui.state.Shared
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.valueOrNull
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType

private enum class Sheet { GREYSCALE, GREYSCALE_ACCESS }

private const val VIDEOS_BLOCKED = "Short videos are blocked, so there is nothing to turn grey."

/** The user can fix it. */
private val BLOCKED = setOf(GreyStatus.NEEDS_ACCESS, GreyStatus.MODE_OFF, GreyStatus.NEEDS_SETUP, GreyStatus.NEEDS_COMPUTER)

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
            Spacer(Modifier.height(16.dp))
        }
        val unsupported = state.greyscaleStatus == GreyStatus.UNSUPPORTED
        ValueRow(
            label = "Greyscale",
            value = if (unsupported) "Unavailable on this phone" else shown(state.greyscale, Words::greyscale),
            note = when (state.greyscaleStatus) {
                GreyStatus.NEEDS_ACCESS -> "Needs ${Words.greyscaleAccess()}"
                GreyStatus.MODE_OFF -> "Turned off in Android's settings"
                GreyStatus.NEEDS_SETUP -> Words.NEEDS_SETUP
                GreyStatus.NEEDS_COMPUTER -> Words.NEEDS_COMPUTER
                GreyStatus.READY, GreyStatus.UNSUPPORTED -> null
            }.takeIf { state.greyscale.valueOrNull != GreyscaleMode.OFF || state.greyscaleNote != null }
                ?: state.greyscaleNote
                ?: VIDEOS_BLOCKED.takeIf { state.greyscale.valueOrNull == GreyscaleMode.SHORT_VIDEOS && state.shortVideosBlocked },
            onClick = if (unsupported) null else ({ sheet = Sheet.GREYSCALE }),
        )
        if (state.app != null) {
            Spacer(Modifier.height(16.dp))
            ValueRow("Remove ${state.app.name}", null, onRemove)
        }
    }

    val close = { sheet = null }
    when (sheet) {
        Sheet.GREYSCALE -> Choices(
            "Greyscale", "Turns the whole screen grey.", state.greyscaleChoices, Words::greyscale,
            state.greyscale,
            onPick = {
                onEdit(Edit.Greyscale(it))
                if (it != GreyscaleMode.OFF && state.greyscaleStatus in BLOCKED) {
                    sheet = Sheet.GREYSCALE_ACCESS
                }
            },
            onDismiss = { if (sheet == Sheet.GREYSCALE) sheet = null },
            note = {
                when {
                    it != GreyscaleMode.SHORT_VIDEOS -> null
                    state.shortVideosBlocked -> VIDEOS_BLOCKED
                    state.shortVideoGreyscaleSkipsApps -> "Changes only the apps that have them"
                    else -> null
                }
            },
        )
        Sheet.GREYSCALE_ACCESS -> AskGreyscaleAccess(state.greyscaleStatus, onOpenGreyscaleAccess, close)
        null -> {}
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
    note: (T) -> String? = { null },
) = ChoiceSheet(
    title, explanation, choices, label,
    isSelected = { current is Shared.Same && current.value == it },
    onPick, onDismiss, note,
)

/** How the choices sit beside or under the names. The same for every line on a page. */
private enum class Fit { ONE_LINE, UNDER_NAME, LIST }

/** The one grouped surface in the app: the pages of the app first, then its switches. */
@Composable
private fun Parts(parts: List<PartLine>, onMode: (PartKey, SectionMode) -> Unit) = Inset {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Dimmer.colors.surface, RoundedCornerShape(24.dp)).padding(vertical = 8.dp),
    ) {
        val (pages, switches) = parts.partition { it.kind == SectionKind.PAGE }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labels = pages.map { it.name }
        val (segment, fit) = remember(labels, density, maxWidth) {
            with(density) {
                val choices = SectionMode.entries.size
                val word = SectionMode.entries.maxOf { measurer.measure(Words.mode(it), DimmerType.secondaryMedium).size.width }.toDp()
                val name = (labels.maxOfOrNull { measurer.measure(it, DimmerType.body).size.width } ?: 0).toDp()
                val segment = maxOf(word + 32.dp, 72.dp)
                segment to when {
                    name + 12.dp + segment * choices <= maxWidth - 16.dp - 8.dp -> Fit.ONE_LINE
                    maxOf(word + 16.dp, DimmerSize.touch) * choices <= maxWidth - 32.dp -> Fit.UNDER_NAME
                    else -> Fit.LIST
                }
            }
        }
        Column {
            pages.forEach { part ->
                val selector: @Composable (Modifier) -> Unit = { m ->
                    Selector(
                        part.name, SectionMode.entries, Words::mode, part.mode.valueOrNull, { onMode(part.key, it) }, m,
                        segmentWidth = segment.takeIf { fit == Fit.ONE_LINE }, vertical = fit == Fit.LIST,
                    )
                }
                if (fit == Fit.ONE_LINE) {
                    PartRow(part, Modifier.padding(start = 16.dp, end = 8.dp)) { selector(Modifier) }
                } else {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        PartName(part)
                        selector(Modifier.fillMaxWidth())
                    }
                }
            }
            switches.forEach { part ->
                val on = when (part.mode.valueOrNull) {
                    SectionMode.BLOCK -> ToggleableState.On
                    SectionMode.ALLOW -> ToggleableState.Off
                    null -> ToggleableState.Indeterminate
                }
                PartRow(
                    part,
                    // From mixed, the first tap turns it on everywhere.
                    Modifier
                        .triStateToggleable(on, role = Role.Switch) {
                            onMode(part.key, if (on == ToggleableState.On) SectionMode.ALLOW else SectionMode.BLOCK)
                        }
                        .padding(horizontal = 16.dp),
                ) { DimmerSwitch(on) }
            }
        }
    }
}

@Composable
private fun PartRow(part: PartLine, modifier: Modifier, control: @Composable () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .then(modifier)
        .heightIn(min = if (noteOf(part) == null) DimmerSize.oneLineRow else DimmerSize.twoLineRow)
        .padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    PartName(part, Modifier.weight(1f))
    control()
}

@Composable
private fun PartName(part: PartLine, modifier: Modifier = Modifier) = Column(modifier) {
    Text(part.name, style = DimmerType.body, color = Dimmer.colors.text)
    noteOf(part)?.let { Text(it, style = DimmerType.secondary, color = Dimmer.colors.secondaryText) }
}

private fun noteOf(part: PartLine): String? = part.note ?: Words.MIXED.takeIf { part.mode == Shared.Mixed }
