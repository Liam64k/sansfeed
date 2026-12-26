package app.dimmer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.Ask
import app.dimmer.ui.parts.AskGreyscaleAccess
import app.dimmer.ui.parts.DimmerSwitch
import app.dimmer.ui.parts.FilledButton
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.parts.PickSheet
import app.dimmer.ui.parts.RowFrame
import app.dimmer.ui.parts.RowText
import app.dimmer.ui.parts.Selector
import app.dimmer.ui.parts.SwitchRow
import app.dimmer.ui.parts.TimeDialog
import app.dimmer.ui.parts.ValueRow
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.ScheduleFacts
import app.dimmer.ui.state.ScheduleLine
import app.dimmer.ui.state.UsageLine
import app.dimmer.ui.state.UsagePeriod
import app.dimmer.ui.state.UsageState
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.Symbols
import kotlinx.serialization.json.Json

@Composable
fun AdvancedScreen(onSchedules: () -> Unit, onUsage: () -> Unit, onBack: () -> Unit) =
    Page(title = "Advanced", onBack = onBack) {
        ValueRow("Schedules", "Block or grey out at set times", onSchedules)
        ValueRow("Usage", "Your time per app and section", onUsage)
    }

@Composable
fun SchedulesScreen(
    schedules: List<ScheduleLine>,
    onOpen: (Int) -> Unit,
    onTurn: (Int, Boolean) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
) = Page(title = "Schedules", onBack = onBack) {
    if (schedules.isEmpty()) Paragraph("For example, no Reels during work, or everything grey after 10 PM.", Modifier.padding(bottom = 8.dp))
    schedules.forEach { line ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button) { onOpen(line.id) }
                    .heightIn(min = DimmerSize.twoLineRow)
                    .padding(start = DimmerSize.margin, end = 8.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Text(line.time, style = DimmerType.body, color = if (line.on) Dimmer.colors.text else Dimmer.colors.secondaryText)
                Text(line.whenAndWhere, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
                Text(line.what, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
            }
            Box(
                Modifier
                    .toggleable(line.on, role = Role.Switch) { onTurn(line.id, it) }
                    .semantics { contentDescription = "${line.time}, ${line.whenAndWhere}" }
                    .padding(start = 16.dp, end = DimmerSize.margin, top = 12.dp, bottom = 12.dp),
            ) { DimmerSwitch(ToggleableState(line.on)) }
        }
    }
    RowFrame(twoLines = false, modifier = Modifier.clickable(role = Role.Button, onClick = onAdd)) {
        Icon(Symbols.Add, contentDescription = null, tint = Dimmer.colors.text)
        RowText("Add schedule", null, null)
    }
}

private enum class Part { FROM, TO, APPS, BLOCK, GREYSCALE_ACCESS, LEAVE }

private val ScheduleSaver = Saver<Schedule, String>(
    save = { Json.encodeToString(Schedule.serializer(), it) },
    restore = { Json.decodeFromString(Schedule.serializer(), it) },
)

/** [saved] is what it starts from. Nothing changes until Save. */
@Composable
fun ScheduleScreen(
    saved: Schedule,
    isNew: Boolean,
    facts: ScheduleFacts,
    onSave: (Schedule) -> Unit,
    onDelete: () -> Unit,
    onOpenGreyscaleAccess: () -> Unit,
    onBack: () -> Unit,
) {
    var draft by rememberSaveable(saved.id, stateSaver = ScheduleSaver) { mutableStateOf(saved) }
    var open by rememberSaveable { mutableStateOf<Part?>(null) }
    val groups = facts.groups(draft)
    val close = { open = null }
    val leave = { if (draft == saved) onBack() else open = Part.LEAVE }
    BackHandler(draft != saved) { leave() }

    Page(
        title = if (isNew) "Add schedule" else "Schedule",
        onBack = leave,
        bottom = {
            FilledButton(
                "Save", { onSave(draft) }, Modifier.fillMaxWidth(),
                // Without these it would never do anything.
                enabled = draft.days.isNotEmpty() && (draft.greyscale || groups.any { group -> blocks(draft, group) }),
            )
        },
    ) {
        Days(draft.days) { day -> draft = draft.copy(days = if (day in draft.days) draft.days - day else draft.days + day) }
        Spacer(Modifier.height(8.dp))
        ValueRow("From", Words.time(draft.start, facts.clock24), { open = Part.FROM })
        ValueRow(
            "To",
            Words.time(draft.end, facts.clock24) + if (draft.end <= draft.start) ", the next day" else "",
            { open = Part.TO },
        )
        ValueRow("Apps", draft.apps?.let(Words::apps) ?: "All apps", { open = Part.APPS })
        ValueRow("Block", Words.blocks(draft, groups), if (groups.isEmpty()) null else ({ open = Part.BLOCK }))
        if (facts.greyscaleStatus != GreyStatus.UNSUPPORTED) SwitchRow(
            label = "Greyscale",
            value = null,
            state = ToggleableState(draft.greyscale),
            onChange = {
                draft = draft.copy(greyscale = it)
                if (it && facts.greyscaleStatus != GreyStatus.READY) open = Part.GREYSCALE_ACCESS
            },
        )
        val missing = when (facts.greyscaleStatus) {
            GreyStatus.NEEDS_ACCESS -> "Needs ${Words.greyscaleAccess()}"
            GreyStatus.MODE_OFF -> "Turned off in Android's settings"
            GreyStatus.NEEDS_SETUP -> Words.NEEDS_SETUP
            GreyStatus.NEEDS_COMPUTER -> Words.NEEDS_COMPUTER
            GreyStatus.READY, GreyStatus.UNSUPPORTED -> null
        }
        // A row of its own, because tapping the switch only turns it.
        if (draft.greyscale && missing != null) ValueRow("Set up greyscale", missing, { open = Part.GREYSCALE_ACCESS })
        if (!isNew) ValueRow("Delete schedule", null, onDelete, Modifier.padding(top = 16.dp))
    }

    when (open) {
        Part.FROM -> TimeDialog("From", draft.start, facts.clock24, { draft = draft.copy(start = it); close() }, close)
        Part.TO -> TimeDialog("To", draft.end, facts.clock24, { draft = draft.copy(end = it); close() }, close)
        Part.APPS -> PickSheet(
            title = "Apps",
            // First every app, also one that is added later. One that was removed stays, or it could never be unchosen.
            choices = listOf<SocialApp?>(null) + SocialApp.entries.filter { it in facts.apps || it in saved.apps.orEmpty() },
            label = { it?.displayName ?: "All apps" },
            isOn = { if (it == null) draft.apps == null else draft.apps.orEmpty().contains(it) },
            onToggle = { app ->
                val chosen = draft.apps.orEmpty()
                draft = draft.copy(
                    apps = if (app == null) null
                    else (if (app in chosen) chosen - app else chosen + app).ifEmpty { null },
                )
            },
            onDismiss = close,
        )
        Part.BLOCK -> PickSheet(
            title = "Block",
            choices = groups,
            label = { it.displayName },
            isOn = { blocks(draft, it) },
            onToggle = { draft = SettingsEdits.setGroup(draft, it, !blocks(draft, it)) },
            onDismiss = close,
        )
        Part.GREYSCALE_ACCESS -> AskGreyscaleAccess(facts.greyscaleStatus, onOpenGreyscaleAccess, close)
        Part.LEAVE -> Ask("Discard changes?", "This schedule isn't saved yet.", "Discard", "Keep editing", { close(); onBack() }, close)
        null -> {}
    }
}

private fun blocks(schedule: Schedule, group: SectionGroup) = group.sections.any { it in schedule.sections }

@Composable
private fun Days(chosen: Set<Weekday>, onToggle: (Weekday) -> Unit) = Row(
    // The outer circles touch the margins. On a narrow phone all of them are a little smaller.
    Modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin - 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    Weekday.entries.forEach { day ->
        val on = day in chosen
        val c = Dimmer.colors
        Box(
            Modifier
                .weight(1f, fill = false)
                .size(DimmerSize.touch)
                .clip(CircleShape)
                .toggleable(on, role = Role.Checkbox) { onToggle(day) }
                .semantics { contentDescription = Words.day(day) }
                .padding(4.dp)
                .aspectRatio(1f)
                .then(if (on) Modifier.background(c.text, CircleShape) else Modifier.border(1.dp, c.outline, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                Words.day(day).take(1),
                style = DimmerType.secondaryMedium,
                color = if (on) c.background else c.text,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

/** [state] is null until it has been read. */
@Composable
fun UsageScreen(period: UsagePeriod, onPeriod: (UsagePeriod) -> Unit, state: UsageState?, onBack: () -> Unit) =
    Page(title = "Usage", onBack = onBack) {
        Selector(
            "Show", UsagePeriod.entries, { if (it == UsagePeriod.TODAY) "Today" else "7 days" }, period, onPeriod,
            Modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin),
        )
        if (state == null) return@Page
        if (state.total == null) {
            Paragraph("Nothing yet.", Modifier.padding(top = 16.dp))
            return@Page
        }
        Text(
            state.total,
            style = DimmerType.title,
            color = Dimmer.colors.text,
            modifier = Modifier.padding(horizontal = DimmerSize.margin, vertical = 16.dp),
        )
        state.apps.forEach { AppUsage(it) }
    }

@Composable
private fun AppUsage(line: UsageLine) = Row(
    Modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    AppIcon(line.face)
    Column(Modifier.weight(1f)) {
        UsageRow(line.face.name, line.time, main = true, Modifier.heightIn(min = 40.dp))
        line.parts.forEach { (name, time) -> UsageRow(name, time, main = false, Modifier.padding(vertical = 4.dp)) }
    }
}

@Composable
private fun UsageRow(name: String, time: String, main: Boolean, modifier: Modifier) = FlowRow(
    // With large text the time goes under the name.
    modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalArrangement = Arrangement.Center,
) {
    val style = if (main) DimmerType.body else DimmerType.secondary
    val color = if (main) Dimmer.colors.text else Dimmer.colors.secondaryText
    Text(name, style = style, color = color, modifier = Modifier.padding(end = 16.dp))
    Text(time, style = style, color = color)
}
