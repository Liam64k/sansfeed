package app.dimmer.ui.parts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.MOTION
import app.dimmer.ui.theme.Symbols

/** Under the large title. The bar shows its copy as soon as the words themselves are gone. */
val SpaceUnderTitle = 24.dp

/** Below this height the bottom buttons scroll with the page, so they never fill a landscape screen. */
private val ShortWindow = 480.dp

/**
 * Every screen. The large title scrolls away and its small copy appears in the bar. Content runs under the
 * phone's own navigation bar.
 */
@Composable
fun Page(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    header: @Composable (() -> Unit)? = null,
    action: @Composable (() -> Unit)? = null,
    bottom: @Composable (ColumnScope.() -> Unit)? = null,
    /** Lets a short page rest on its buttons instead of hanging from the top. */
    anchorBottom: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    var headerHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val spaceUnder = with(LocalDensity.current) { SpaceUnderTitle.roundToPx() }
    val barTitle by animateFloatAsState(
        targetValue = if (scroll.value >= headerHeight - spaceUnder) 1f else 0f,
        animationSpec = tween(MOTION),
        label = "bar title",
    )

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Dimmer.colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .semantics { paneTitle = title },
        contentAlignment = Alignment.TopCenter,
    ) {
        val pinned = bottom != null && maxHeight >= ShortWindow
        Column(Modifier.widthIn(max = DimmerSize.maxWidth).fillMaxSize()) {
            if (onBack != null || action != null) {
                // With nothing on its left, the large title shares the line with the action and stays there.
                if (onBack == null) Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PageTitle(title, Modifier.weight(1f), PaddingValues(0.dp))
                    action?.invoke()
                } else Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BarButton(Symbols.Back, "Back", onBack)
                    Text(
                        text = title,
                        style = DimmerType.bodyMedium,
                        color = Dimmer.colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                            .graphicsLayer { alpha = barTitle }
                            // The large title already says this.
                            .clearAndSetSemantics { },
                    )
                    action?.invoke()
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        .heightIn(min = if (anchorBottom) maxHeight else 0.dp),
                    verticalArrangement = if (anchorBottom) Arrangement.Bottom else Arrangement.Top,
                ) {
                    Box(Modifier.onSizeChanged { headerHeight = it.height }) {
                        if (header != null) header() else if (onBack != null) PageTitle(title)
                    }
                    content()
                    if (bottom != null && !pinned) BottomButtons(bottom)
                    Spacer(Modifier.heightIn(min = 24.dp))
                    if (!pinned) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                }
            }
            if (bottom != null && pinned) {
                BottomButtons(bottom)
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

@Composable
private fun BottomButtons(buttons: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = DimmerSize.margin, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    content = buttons,
)

@Composable
fun PageTitle(
    title: String,
    modifier: Modifier = Modifier,
    around: PaddingValues = PaddingValues(top = 8.dp, bottom = SpaceUnderTitle),
) = Text(
    text = title,
    style = DimmerType.title,
    color = Dimmer.colors.text,
    modifier = modifier
        .fillMaxWidth()
        .padding(horizontal = DimmerSize.margin)
        .padding(around)
        .semantics { heading() },
)

@Composable
fun BarButton(symbol: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(DimmerSize.touch)) {
        Icon(symbol, contentDescription = label, tint = Dimmer.colors.text)
    }
}
