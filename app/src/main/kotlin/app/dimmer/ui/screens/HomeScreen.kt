package app.dimmer.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.parts.AppFolder
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.BarButton
import app.dimmer.ui.parts.FilledButton
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.parts.RowFrame
import app.dimmer.ui.parts.RowText
import app.dimmer.ui.state.HomeNotice
import app.dimmer.ui.state.HomeState
import app.dimmer.ui.state.Words
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.Symbols

@Composable
fun HomeScreen(
    state: HomeState,
    onOpenAll: () -> Unit,
    onOpenApp: (SocialApp) -> Unit,
    onAdd: () -> Unit,
    onAdvanced: () -> Unit,
    onSettings: () -> Unit,
    onAccess: () -> Unit,
    onResume: () -> Unit,
) = Page(
    title = "Dimmer",
    action = { BarButton(Symbols.Settings, "Settings", onSettings) },
) {
    when (state.notice) {
        HomeNotice.ACCESS_OFF -> Notice(
            "Access is off", "Nothing is blocked until you turn it on.", "Turn on", onAccess,
        )
        HomeNotice.ACCESS_STUCK -> Notice(
            "Dimmer isn't running", "Nothing is blocked until you turn its access off and on again.", "Show how", onAccess,
        )
        HomeNotice.PAUSED -> Notice("Dimmer is paused", "Every app works as normal.", "Resume", onResume)
        HomeNotice.ASK_PICTURES -> Notice("Match each app's background", "Dimmer needs your agreement to take pictures of the screen.", "Review", onAccess)
        null -> {}
    }
    if (state.apps.isEmpty()) {
        Text(
            if (state.canAdd) "No apps added." else "No supported apps installed.",
            style = DimmerType.body,
            color = Dimmer.colors.text,
            modifier = Modifier.padding(horizontal = DimmerSize.margin),
        )
        Paragraph(if (state.canAdd) "Add the apps you want to change." else Words.WORKS_WITH)
        if (state.canAdd) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.padding(horizontal = DimmerSize.margin)) { FilledButton("Add apps", onAdd, minHeight = DimmerSize.touch) }
        }
        return@Page
    }
    if (state.allApps != null) {
        RowFrame(twoLines = true, modifier = Modifier.clickable(role = Role.Button, onClick = onOpenAll)) {
            AppFolder(state.apps.map { it.face })
            RowText("All apps", state.allApps, null)
        }
        Spacer(Modifier.height(16.dp))
    }
    state.apps.forEach { line ->
        RowFrame(
            twoLines = true,
            modifier = Modifier.clickable(role = Role.Button) { onOpenApp(line.face.app) },
        ) {
            AppIcon(line.face)
            RowText(line.face.name, line.summary, null)
        }
    }
    Spacer(Modifier.height(16.dp))
    if (state.canAdd) SymbolRow(Symbols.Add, "Add app", onAdd)
    SymbolRow(Symbols.Tune, "Advanced", onAdvanced)
}

@Composable
private fun SymbolRow(symbol: ImageVector, label: String, onClick: () -> Unit) =
    RowFrame(twoLines = false, modifier = Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(symbol, contentDescription = null, tint = Dimmer.colors.text)
        }
        RowText(label, null, null)
    }

@Composable
private fun Notice(title: String, text: String, button: String, onClick: () -> Unit) =
    Column(Modifier.padding(horizontal = DimmerSize.margin).padding(bottom = 32.dp)) {
        Text(title, style = DimmerType.bodyMedium, color = Dimmer.colors.text)
        Text(text, style = DimmerType.secondary, color = Dimmer.colors.secondaryText)
        Spacer(Modifier.height(16.dp))
        FilledButton(button, onClick, minHeight = DimmerSize.touch)
    }
