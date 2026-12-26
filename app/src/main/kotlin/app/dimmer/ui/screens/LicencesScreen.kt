package app.dimmer.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dimmer.ui.parts.Heading
import app.dimmer.ui.parts.Page
import app.dimmer.ui.parts.Paragraph
import app.dimmer.ui.state.Licence

@Composable
fun LicencesScreen(licences: List<Licence>, onBack: () -> Unit) = Page(title = "Licences", onBack = onBack) {
    licences.forEachIndexed { i, licence ->
        Heading(licence.covers, Modifier.padding(top = if (i == 0) 0.dp else 32.dp))
        licence.paragraphs.forEach { Paragraph(it, Modifier.padding(top = 8.dp)) }
    }
}
