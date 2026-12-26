package app.dimmer.inspector

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dimmer.R
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InspectorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Inspector { File(applicationContext.noBackupFilesDir, CAPTURE_DIRECTORY) } }
    }
}

@Composable
private fun Inspector(directory: () -> File) {
    val dark = isSystemInDarkTheme()
    val background = if (dark) Color.Black else Color.White
    val primary = if (dark) Color(0xFFF2F2F2) else Color.Black
    val secondary = if (dark) Color(0xFFA8A8A8) else Color(0xFF5C5C5C)
    val outline = if (dark) Color(0xFF7A7A7A) else Color(0xFF808080)
    val font = remember { FontFamily(Font(R.font.google_sans_flex)) }
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM) }
    val enabled by InspectorState.enabled
    var times by remember { mutableStateOf(emptyList<Long>()) }
    var message by remember { mutableStateOf("Loading…") }
    LaunchedEffect(InspectorState.revision.value) {
        val result = withContext(Dispatchers.IO) { runCatching { captureTimes(directory()) } }
        times = result.getOrDefault(emptyList())
        message = if (result.isFailure) "Could not read captures" else "No saved captures"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(background).safeDrawingPadding(),
        contentPadding = PaddingValues(24.dp),
    ) {
        item {
            Text("Screen inspector", color = primary, fontFamily = font,
                fontSize = 28.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .toggleable(enabled, role = Role.Switch) { checked ->
                        InspectorState.enabled.value = checked
                        if (!checked) InspectorState.active?.clear()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Show detected section", modifier = Modifier.weight(1f),
                    color = primary, fontFamily = font, fontSize = 16.sp)
                Switch(
                    checked = enabled,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = background,
                        checkedTrackColor = primary,
                        uncheckedThumbColor = outline,
                        uncheckedTrackColor = background,
                        uncheckedBorderColor = outline,
                    ),
                )
            }
            Text(
                "With access on, open an app Dimmer controls. Tap the readout to save its layout without text. The latest 200 layouts stay on this device.",
                color = secondary, fontFamily = font, fontSize = 14.sp,
            )
            Spacer(Modifier.height(32.dp))
            Text("Saved captures", color = primary, fontFamily = font,
                fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            if (times.isEmpty()) Text(message, color = secondary, fontFamily = font, fontSize = 14.sp)
        }
        items(times, key = { it }) { time ->
            Column(Modifier.heightIn(min = 72.dp), verticalArrangement = Arrangement.Center) {
                Text(dates.format(Date(time)), color = primary, fontFamily = font, fontSize = 16.sp)
                Text("$time.json", color = secondary, fontFamily = font, fontSize = 14.sp)
            }
        }
    }
}
