package app.dimmer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.FilledButton
import app.dimmer.ui.parts.Heading
import app.dimmer.ui.parts.OutlinedButton
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.parts.RowFrame
import app.dimmer.ui.parts.RowText
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.AppFace
import app.dimmer.ui.state.PickLine
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WelcomeScreen(installed: List<AppFace>, onStart: () -> Unit) = Page(
    title = "Dimmer",
    header = {
        Column(Modifier.padding(horizontal = DimmerSize.margin)) {
            Spacer(Modifier.height(24.dp))
            Text("Dimmer", style = DimmerType.bodyMedium, color = Dimmer.colors.text)
            Spacer(Modifier.height(96.dp))
            if (installed.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { installed.forEach { AppIcon(it, size = 48.dp) } }
                Spacer(Modifier.height(24.dp))
            }
            Text(
                "Block, delay or grey out the parts of social apps that pull you in.",
                style = DimmerType.title,
                color = Dimmer.colors.text,
                modifier = Modifier.semantics { heading() },
            )
        }
    },
    bottom = { FilledButton("Get started", onStart, Modifier.fillMaxWidth()) },
) {}

/** Used while setting up, and later to add more apps. */
@Composable
fun PickAppsScreen(
    apps: List<PickLine>,
    picked: Set<SocialApp>,
    settingUp: Boolean,
    onToggle: (SocialApp) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) = Page(
    title = if (settingUp) "Choose apps" else "Add apps",
    onBack = onBack,
    bottom = {
        if (settingUp) FilledButton("Continue", onDone, Modifier.fillMaxWidth())
        else if (apps.isNotEmpty()) FilledButton("Add", onDone, Modifier.fillMaxWidth(), enabled = picked.isNotEmpty())
    },
) {
    if (apps.isEmpty()) {
        Text(
            if (settingUp) "None of the apps Dimmer works with are on this phone."
            else "Every app Dimmer works with on this phone is already added.",
            style = DimmerType.body,
            color = Dimmer.colors.text,
            modifier = Modifier.padding(horizontal = DimmerSize.margin),
        )
        Paragraph(
            "It works with ${Words.list(SocialApp.entries.map { it.displayName })}. Install one and it will show up here.",
            Modifier.padding(top = 8.dp),
        )
        return@Page
    }
    Paragraph("Under each app is what it starts with. You can change all of it later.")
    Spacer(Modifier.height(8.dp))
    apps.forEach { line ->
        val on = line.face.app in picked
        RowFrame(
            twoLines = true,
            modifier = Modifier.toggleable(on, role = Role.Checkbox) { onToggle(line.face.app) },
        ) {
            AppIcon(line.face)
            RowText(line.face.name, line.startsWith, null)
            Checkbox(checked = on, onCheckedChange = null)
        }
    }
}

@Composable
fun AccessScreen(
    state: AccessState,
    onAgree: () -> Unit,
    onNotNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onBack: () -> Unit,
) = Page(
    title = when (state.step) {
        AccessStep.ASK -> "Let Dimmer see which screen is open"
        AccessStep.TURN_ON -> "Turn on Dimmer in Android settings"
        AccessStep.ON -> "Access is on"
    },
    onBack = onBack,
    bottom = {
        when (state.step) {
            AccessStep.ASK -> {
                FilledButton("Agree", onAgree, Modifier.fillMaxWidth())
                OutlinedButton("Not now", onNotNow, Modifier.fillMaxWidth())
            }
            AccessStep.TURN_ON -> {
                FilledButton("Open settings", onOpenSettings, Modifier.fillMaxWidth())
                if (state.mayBeRestricted) OutlinedButton("Open App info", onOpenAppInfo, Modifier.fillMaxWidth())
            }
            AccessStep.ON -> OutlinedButton("Turn off in Android settings", onOpenSettings, Modifier.fillMaxWidth())
        }
    },
) {
    if (state.step == AccessStep.TURN_ON) {
        Fact("Find Dimmer", "In Accessibility, tap Dimmer, then turn on its switch.")
        if (state.mayBeRestricted) Fact(
            "If Android says the setting is restricted",
            "This happens when Dimmer wasn't installed from the Play Store. Open App info, tap the three dots in the " +
                "corner, then Allow restricted settings.",
        )
    }
    Fact(
        "What it reads",
        "Which app is in front, and the layout of the screen in the apps you add. That is how it tells Reels " +
            "from your messages.",
    )
    Fact(
        "Why",
        "To block, delay or grey out the parts you choose, and to keep daily limits. It uses Android's " +
            "Accessibility permission for this.",
    )
    Fact(
        "Where it goes",
        "Nowhere. Nothing leaves this phone, and Dimmer has no internet access. It never saves messages, names or " +
            "anything you type.",
    )
    if (state.step == AccessStep.ASK) Paragraph("Agree opens Android's Accessibility settings, where you turn Dimmer on.")
}

@Composable
private fun Fact(title: String, text: String) = Column(Modifier.padding(bottom = 24.dp)) {
    Heading(title)
    Text(
        text,
        style = DimmerType.body,
        color = Dimmer.colors.secondaryText,
        modifier = Modifier.padding(horizontal = DimmerSize.margin).padding(top = 4.dp),
    )
}
