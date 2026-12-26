package app.dimmer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import app.dimmer.ui.theme.MOTION

private enum class Sheet { WAIT, UNLOCK, GREYSCALE, LIMIT, GREYSCALE_ACCESS }

private const val VIDEOS_BLOCKED = "Short videos are blocked, so there is nothing to turn grey."

/** Something in Android's settings would fix it. */
private val BLOCKED = setOf(GreyStatus.NEEDS_ACCESS, GreyStatus.MODE_OFF)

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
                "Wait shows a short pause first. Block takes you back or covers that part." +
                    if (state.noneProven) " These are not fully tested yet and may sometimes miss." else "",
                Modifier.padding(top = 12.dp, bottom = if (state.partsNote == null) 16.dp else 8.dp),
            )
            if (state.partsNote != null) Paragraph(state.partsNote, Modifier.padding(bottom = 16.dp))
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
        ValueRow(
            label = "Daily limit",
            value = shown(state.dailyLimitMinutes) { minutes ->
                when {
                    minutes == null -> Words.limit(null)
                    state.app == null -> Words.limitForEach(minutes)
                    else -> Words.aDay(minutes)
                }
            } +
                (state.usedTodayMinutes?.let { ", used ${Words.minutes(it)} today" } ?: ""),
            onClick = { sheet = Sheet.LIMIT },
        )
        // Below everything that can lead to a pause, and only once something does.
        AnimatedVisibility(
            visible = state.canPause,
            enter = expandVertically(tween(MOTION)) + fadeIn(tween(MOTION)),
            exit = shrinkVertically(tween(MOTION)) + fadeOut(tween(MOTION)),
        ) {
            Column {
                ValueRow("Wait length", shown(state.waitSeconds, Words::seconds), { sheet = Sheet.WAIT })
                ValueRow("Open for", shown(state.unlockMinutes, Words::minutes), { sheet = Sheet.UNLOCK })
            }
        }
        val unsupported = state.greyscaleStatus == GreyStatus.UNSUPPORTED
        ValueRow(
            label = "Greyscale",
            value = if (unsupported) "Unavailable on this phone" else shown(state.greyscale, Words::greyscale),
            note = when (state.greyscaleStatus) {
                GreyStatus.NEEDS_ACCESS -> "Needs Do Not Disturb access"
                GreyStatus.MODE_OFF -> "Turned off in Android's settings"
                GreyStatus.READY, GreyStatus.UNSUPPORTED -> null
            }.takeIf { state.greyscale.valueOrNull != GreyscaleMode.OFF }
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
        Sheet.WAIT -> Choices(
            "Wait length", "How long the pause lasts.", AppSettings.WAIT_SECONDS_CHOICES, Words::seconds,
            state.waitSeconds, { onEdit(Edit.WaitSeconds(it)) }, close,
        )
        Sheet.UNLOCK -> Choices(
            "Open for", "How long it stays open after a pause.", AppSettings.UNLOCK_MINUTES_CHOICES, Words::minutes,
            state.unlockMinutes, { onEdit(Edit.UnlockMinutes(it)) }, close,
        )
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
        Sheet.LIMIT -> Choices(
            "Daily limit",
            (if (state.app == null) "Each app has its own limit. " else "") + "At the limit you see the pause, and can carry on after it.",
            AppSettings.DAILY_LIMIT_CHOICES,
            Words::limit, state.dailyLimitMinutes, { onEdit(Edit.DailyLimit(it)) }, close,
        )
        Sheet.GREYSCALE_ACCESS -> {
            val off = state.greyscaleStatus == GreyStatus.MODE_OFF
            Ask(
                title = if (off) "Turn on Dimmer's greyscale mode" else "Allow Do Not Disturb access",
                text = if (off) "Dimmer turns the screen grey with an Android mode, and that mode is turned off. " +
                    "Your notifications still arrive as normal."
                else "Android turns the screen grey through Do Not Disturb. Your notifications still arrive as normal.",
                confirm = "Open settings",
                dismiss = "Not now",
                onConfirm = { close(); onOpenGreyscaleAccess() },
                onDismiss = close,
            )
        }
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
    note: (T) -> String? = { null },
) = ChoiceSheet(
    title, explanation, choices, label,
    isSelected = { current is Shared.Same && current.value == it },
    onPick, onDismiss, note,
)

/** How the choices sit beside or under the names. The same for every line on a page. */
private enum class Fit { ONE_LINE, UNDER_NAME, LIST }

/** The one grouped surface in the app. */
@Composable
private fun Parts(parts: List<PartLine>, onMode: (PartKey, SectionMode) -> Unit) = Inset {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Dimmer.colors.surface, RoundedCornerShape(24.dp)).padding(vertical = 8.dp),
    ) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labels = parts.map { it.name }
        val (segment, fit) = remember(labels, density, maxWidth) {
            with(density) {
                val word = SectionMode.entries.maxOf { measurer.measure(Words.mode(it), DimmerType.secondaryMedium).size.width }.toDp()
                val name = labels.maxOf { measurer.measure(it, DimmerType.body).size.width }.toDp()
                val segment = maxOf(word + 24.dp, 56.dp)
                segment to when {
                    name + 12.dp + segment * 3 <= maxWidth - 16.dp - 8.dp -> Fit.ONE_LINE
                    maxOf(word + 16.dp, DimmerSize.touch) * 3 <= maxWidth - 32.dp -> Fit.UNDER_NAME
                    else -> Fit.LIST
                }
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
                    ModeSelector(
                        part.name, part.mode.valueOrNull, { onMode(part.key, it) }, m,
                        segmentWidth = segment.takeIf { fit == Fit.ONE_LINE }, vertical = fit == Fit.LIST,
                    )
                }
                if (fit == Fit.ONE_LINE) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (note == null) DimmerSize.oneLineRow else DimmerSize.twoLineRow)
                            .padding(start = 16.dp, end = 8.dp),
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
