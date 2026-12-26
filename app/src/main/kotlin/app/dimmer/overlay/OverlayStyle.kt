package app.dimmer.overlay

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dimmer.R
import app.dimmer.core.model.ThemeMode

/** Colours, sizes and font of the overlays, from section 3 of the design plan. */
internal data class OverlayColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondaryText: Color,
    val outline: Color,
)

private val Light = OverlayColors(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF1F1F1),
    text = Color(0xFF000000),
    secondaryText = Color(0xFF5C5C5C),
    outline = Color(0xFF808080),
)

private val Dark = OverlayColors(
    background = Color(0xFF000000),
    surface = Color(0xFF1A1A1A),
    text = Color(0xFFF2F2F2),
    secondaryText = Color(0xFFA8A8A8),
    outline = Color(0xFF7A7A7A),
)

/**
 * The light or dark choice made in Dimmer. Share one between the overlays and set [mode] whenever
 * the settings change: what is on screen follows at once. Main thread only.
 */
class OverlayTheme {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
}

@Composable
@ReadOnlyComposable
internal fun OverlayTheme.colors(): OverlayColors = when (mode) {
    ThemeMode.LIGHT -> Light
    ThemeMode.DARK -> Dark
    ThemeMode.SYSTEM -> if (isSystemInDarkTheme()) Dark else Light
}

/** A variable font: without the axis set, every weight would draw as regular. */
private fun googleSansFlex(weight: Int) = Font(
    resId = R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private val GoogleSansFlex = FontFamily(googleSansFlex(400), googleSansFlex(500))

internal object OverlayType {
    val title = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 1.25.em,
    )
    val countdown = TextStyle(
        fontFamily = GoogleSansFlex,
        fontWeight = FontWeight.Normal,
        fontSize = 96.sp,
        lineHeight = 1.1.em,
        // Digits of equal width, so the number doesn't jitter. They sit loose at this size.
        fontFeatureSettings = "tnum",
        letterSpacing = (-0.03).em,
    )
    val secondary = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 1.4.em,
    )
    val label = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 1.5.em,
    )
}

internal object OverlaySize {
    val margin = 24.dp
    val step = 8.dp
    val buttonHeight = 56.dp
    val buttonsMaxWidth = 320.dp
    val buttonsMaxWidthInRow = 600.dp
    val outline = 1.dp
    /** Below this window height the two buttons sit side by side so both stay on screen. */
    val shortWindow = 480.dp
    /** How far the countdown may shrink when there is little height, so the buttons stay on screen. */
    val countdownMin = 28.sp
    /** A cover smaller than this has no room for its text. */
    val coverTextMinHeight = 48.dp
    val coverTextMinWidth = 120.dp
    /** Room for the text above the button. With less, they share a row. */
    val coverStackedMinHeight = 136.dp
    val coverRowMinWidth = 280.dp
    /** Keeps the notice clear of the bottom tabs of the app underneath. */
    val noticeBottom = 96.dp
    val noticeMaxWidth = 480.dp
}
