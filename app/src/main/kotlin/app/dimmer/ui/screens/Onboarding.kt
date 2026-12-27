package app.dimmer.ui.screens

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.FilledButton
import app.dimmer.ui.parts.Heading
import app.dimmer.ui.parts.OutlinedButton
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.PageTitle
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.parts.RowFrame
import app.dimmer.ui.parts.RowText
import app.dimmer.ui.parts.SwitchRow
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.PickLine
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType

@Composable
fun WelcomeScreen(resetAfterDamage: Boolean = false, onStart: () -> Unit) = Page(
    title = "Dimmer",
    header = {
        Text(
            "Choose what to block or turn grey.",
            style = DimmerType.title,
            color = Dimmer.colors.text,
            modifier = Modifier
                .padding(horizontal = DimmerSize.margin)
                .padding(top = 24.dp, bottom = 16.dp)
                .semantics { heading() },
        )
    },
    bottom = { FilledButton("Get started", onStart, Modifier.fillMaxWidth()) },
    anchorBottom = true,
) {
    if (resetAfterDamage) {
        Paragraph("Dimmer's settings were damaged and had to be reset. Nothing is blocked until you set it up again.")
    }
}

/** Instead of a page that stays empty when the settings can't be read. */
@Composable
fun LoadFailedScreen(retrying: Boolean, onRetry: () -> Unit) = Page(
    title = "Couldn't load your settings",
    header = { PageTitle("Couldn't load your settings", Modifier.padding(top = 56.dp)) },
    bottom = {
        FilledButton(if (retrying) "Retrying" else "Retry", onRetry, Modifier.fillMaxWidth(), enabled = !retrying)
    },
) {
    Text(
        "If Retry doesn't help, restart your phone.",
        style = DimmerType.body,
        color = Dimmer.colors.secondaryText,
        modifier = Modifier.padding(horizontal = DimmerSize.margin),
    )
}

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
            if (settingUp) "No supported apps installed."
            else "All supported apps on this phone are already added.",
            style = DimmerType.body,
            color = Dimmer.colors.text,
            modifier = Modifier.padding(horizontal = DimmerSize.margin),
        )
        if (settingUp) Paragraph(Words.WORKS_WITH)
        return@Page
    }
    Paragraph("Each app starts with the setting shown under it. You can change everything later.")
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
    onPictures: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onBack: () -> Unit,
) = Page(
    title = when (state.step) {
        AccessStep.ASK -> "Let Dimmer see which screen is open"
        AccessStep.TURN_ON -> "Turn on Dimmer in Android settings"
        AccessStep.RESTART -> "Turn Dimmer off and on again"
        AccessStep.PICTURES -> "Match each app's background"
        AccessStep.ON -> "Access is on"
    },
    onBack = onBack,
    bottom = {
        when (state.step) {
            AccessStep.ASK, AccessStep.PICTURES -> {
                FilledButton("Agree", onAgree, Modifier.fillMaxWidth())
                OutlinedButton("Not now", onNotNow, Modifier.fillMaxWidth())
            }
            AccessStep.TURN_ON -> {
                FilledButton("Open settings", onOpenSettings, Modifier.fillMaxWidth())
                if (state.mayBeRestricted) OutlinedButton("Open App info", onOpenAppInfo, Modifier.fillMaxWidth())
            }
            AccessStep.RESTART -> FilledButton("Open settings", onOpenSettings, Modifier.fillMaxWidth())
            AccessStep.ON -> OutlinedButton("Turn off in Android settings", onOpenSettings, Modifier.fillMaxWidth())
        }
    },
) {
    if (state.step == AccessStep.TURN_ON) {
        Fact("Find Dimmer", "In Accessibility, tap Dimmer, then turn on its switch.")
        if (state.mayBeRestricted) Fact(
            "If Dimmer is grey there",
            "Android does this because Dimmer wasn't installed from the Play Store. Tap the grey Dimmer once and close " +
                "Android's message. Then come back, open App info, tap the three dots in the corner and choose Allow " +
                "restricted settings.",
        )
    }
    if (state.step == AccessStep.RESTART) {
        Fact("Find Dimmer", "Its switch is on, but Dimmer isn't running. In Accessibility, tap Dimmer, then turn the switch off and on again.")
        return@Page
    }
    if (state.step == AccessStep.PICTURES) {
        PicturesFact()
        Paragraph("Without it, blocked feeds may not match in colour, and hidden buttons stay visible but blocked.")
        return@Page
    }
    Fact(
        "What it reads",
        "Which app is in front, and the layout of the screen in the apps you add. That is how it tells Reels " +
            "from your messages.",
    )
    // Someone who hasn't agreed to pictures yet is asked once access is on.
    if (state.pictures != null && (state.step != AccessStep.TURN_ON || state.pictures)) PicturesFact()
    if (state.step == AccessStep.ON && state.pictures != null) SwitchRow(
        label = "Match background colours",
        value = null,
        state = ToggleableState(state.pictures),
        onChange = onPictures,
        modifier = Modifier.padding(bottom = 24.dp),
    )
    Fact(
        "Why",
        "To block or grey out the parts you choose, leave blocked pages with Home or Back, open Following for you " +
            "and show your time in each part. For greyscale, Dimmer can press Android's accessibility shortcut. " +
            "This uses Android's Accessibility permission.",
    )
    Fact(
        "Where it goes",
        "Nowhere. Dimmer has no internet access. It saves your settings and the time in each part, never " +
            "messages, names or anything you type.",
    )
    if (state.step == AccessStep.ASK) Paragraph(
        if (state.accessOn) "Dimmer is already on in Android's Accessibility settings, so it starts working when you agree."
        else "After you agree, you turn Dimmer on in Android's Accessibility settings.",
    )
}

@Composable
private fun PicturesFact() = Fact(
    "Pictures",
    "To match an app's background, Dimmer can take a picture of ${Words.pictured()}. On the phone it is reduced to the " +
        "background colours of the page and its bar, then thrown away. It is never saved or sent. Android calls this " +
        "taking screenshots.",
)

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
