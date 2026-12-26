package app.dimmer.ui.parts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dimmer.ui.state.AppFace
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.MOTION

/** The app's real icon. It fades to grey when greyscale is turned on for that app. */
@Composable
fun AppIcon(face: AppFace, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val saturation by animateFloatAsState(if (face.grey) 0f else 1f, tween(MOTION), label = "saturation")
    if (face.icon != null) {
        Image(
            bitmap = face.icon,
            contentDescription = null, // The name is always beside it.
            modifier = modifier.size(size),
            colorFilter = if (saturation == 1f) null
            else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) }),
        )
    } else {
        // The app is no longer on the phone.
        Box(
            modifier.size(size).clip(CircleShape).background(Dimmer.colors.surface).clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            val fixed = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(face.name.take(1), style = DimmerType.bodyMedium.copy(fontSize = fixed), color = Dimmer.colors.secondaryText)
        }
    }
}

/** Up to four apps in one circle, like a folder on the home screen. Stands for all of them. */
@Composable
fun AppFolder(faces: List<AppFace>, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val small = size * 0.32f
    val gap = size * 0.06f
    Box(
        modifier.size(size).clip(CircleShape).background(Dimmer.colors.surface).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            faces.take(4).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    pair.forEach {
                        // A letter would be too small to read here.
                        if (it.icon != null) AppIcon(it, size = small)
                        else Box(Modifier.size(small).clip(CircleShape).background(Dimmer.colors.outline))
                    }
                }
            }
        }
    }
}

@Composable
fun AppHeader(title: String, icon: @Composable () -> Unit) = FlowRow(
    Modifier.padding(horizontal = DimmerSize.margin).padding(top = 8.dp, bottom = SpaceUnderTitle),
    // The name goes under the icon rather than breaking in the middle of a word.
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    icon()
    Text(title, style = DimmerType.title, color = Dimmer.colors.text, modifier = Modifier.semantics { heading() })
}
