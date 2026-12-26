package app.dimmer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dimmer.R

/** The whole palette. The only other colour on screen comes from the installed apps' own icons. */
@Immutable
data class DimmerColors(
    val background: Color,
    val surface: Color,
    /** Sheets and dialogs. In dark they need to stand apart from a black page. */
    val raised: Color,
    val text: Color,
    val secondaryText: Color,
    val outline: Color,
)

val LightColors = DimmerColors(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF1F1F1),
    raised = Color(0xFFFFFFFF),
    text = Color(0xFF000000),
    secondaryText = Color(0xFF5C5C5C),
    outline = Color(0xFF808080),
)

val DarkColors = DimmerColors(
    background = Color(0xFF000000),
    surface = Color(0xFF1A1A1A),
    raised = Color(0xFF1A1A1A),
    text = Color(0xFFF2F2F2),
    secondaryText = Color(0xFFA8A8A8),
    outline = Color(0xFF7A7A7A),
)

/** A variable font: without the axis set, every weight would draw as regular. */
private fun googleSansFlex(weight: Int) = Font(
    resId = R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private val GoogleSansFlex = FontFamily(googleSansFlex(400), googleSansFlex(500))

object DimmerType {
    val title = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 36.sp,
        lineBreak = LineBreak.Heading,
    )
    val body = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp,
    )
    val bodyMedium = body.copy(fontWeight = FontWeight.Medium)
    val secondary = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp,
    )
    val secondaryMedium = secondary.copy(fontWeight = FontWeight.Medium)
}

object DimmerSize {
    /** Left and right edge of everything that isn't full width. */
    val margin = 24.dp
    val oneLineRow = 56.dp
    val twoLineRow = 72.dp
    val touch = 48.dp
    /** Lines stop growing here, on tablets and unfolded phones. */
    val maxWidth = 640.dp
}

/** Milliseconds. Compose shortens or skips it when the phone's animations are turned down. */
const val MOTION = 200

private val LocalColors = staticCompositionLocalOf { LightColors }

object Dimmer {
    val colors: DimmerColors @Composable get() = LocalColors.current
}

@Composable
fun DimmerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // Material's own parts (sheets, dialogs, checkboxes) read these, so none of its default purple shows.
    val scheme = base.copy(
        primary = c.text, onPrimary = c.background,
        primaryContainer = c.surface, onPrimaryContainer = c.text,
        secondary = c.text, onSecondary = c.background,
        secondaryContainer = c.surface, onSecondaryContainer = c.text,
        tertiary = c.text, onTertiary = c.background,
        background = c.background, onBackground = c.text,
        surface = c.background, onSurface = c.text,
        surfaceVariant = c.surface, onSurfaceVariant = c.secondaryText,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.background, surfaceContainerLow = c.raised, surfaceContainer = c.raised,
        surfaceContainerHigh = c.raised, surfaceContainerHighest = c.surface,
        outline = c.outline, outlineVariant = c.outline,
        inverseSurface = c.text, inverseOnSurface = c.background,
    )
    val type = Typography().run {
        copy(
            headlineSmall = DimmerType.title, titleLarge = DimmerType.title,
            bodyLarge = DimmerType.body, bodyMedium = DimmerType.secondary, labelLarge = DimmerType.secondaryMedium,
            // The time picker's.
            displayLarge = displayLarge.copy(fontFamily = GoogleSansFlex), displayMedium = displayMedium.copy(fontFamily = GoogleSansFlex),
            titleMedium = titleMedium.copy(fontFamily = GoogleSansFlex), bodySmall = bodySmall.copy(fontFamily = GoogleSansFlex),
        )
    }
    MaterialTheme(colorScheme = scheme, typography = type) {
        CompositionLocalProvider(LocalColors provides c, content = content)
    }
}
