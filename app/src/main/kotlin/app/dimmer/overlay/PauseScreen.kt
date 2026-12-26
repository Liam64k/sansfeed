package app.dimmer.overlay

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dimmer.core.engine.Action
import app.dimmer.ui.state.Words
import kotlinx.coroutines.delay

@Composable
internal fun PauseScreen(
    request: Action.ShowPause,
    countdown: Countdown,
    onOpen: () -> Unit,
    onLeave: () -> Unit,
    colors: OverlayColors,
) {
    val view = LocalView.current
    val name = OverlayText.name(request.target)
    var secondsLeft by remember(countdown) {
        mutableIntStateOf(countdown.secondsLeft(SystemClock.elapsedRealtime()))
    }
    LaunchedEffect(countdown) {
        while (secondsLeft > 0) {
            delay(countdown.millisToNextChange(SystemClock.elapsedRealtime()))
            secondsLeft = countdown.secondsLeft(SystemClock.elapsedRealtime())
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // Otherwise a wait longer than the screen timeout can never be finished.
            .then(if (secondsLeft > 0) Modifier.keepScreenOn() else Modifier)
            .semantics { paneTitle = name },
        contentAlignment = Alignment.Center,
    ) {
        val short = maxHeight < OverlaySize.shortWindow && maxWidth > maxHeight
        Column(
            modifier = Modifier
                .padding(horizontal = OverlaySize.margin, vertical = OverlaySize.step * 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                text = name,
                style = OverlayType.title.copy(color = colors.text, textAlign = TextAlign.Center),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            OverlayText.detail(request)?.let { detail ->
                BasicText(
                    text = detail,
                    style = OverlayType.secondary.copy(color = colors.secondaryText, textAlign = TextAlign.Center),
                    modifier = Modifier.padding(top = OverlaySize.step),
                )
            }
            Spacer(Modifier.height(OverlaySize.step))
            BasicText(
                text = secondsLeft.toString(),
                style = OverlayType.countdown.copy(color = colors.text),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = OverlaySize.countdownMin,
                    maxFontSize = OverlayType.countdown.fontSize,
                    stepSize = 2.sp,
                ),
                // Weighted, so it gets the height that the name and the buttons leave over.
                modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {
                    if (secondsLeft > 0) {
                        contentDescription = OverlayText.wait(request.waitSeconds)
                        onClick(OverlayText.HEAR_TIME_LEFT) {
                            @Suppress("DEPRECATION") // An answer to a request, not a change on screen.
                            view.announceForAccessibility(OverlayText.timeLeft(secondsLeft))
                            true
                        }
                    } else {
                        // One change, on what has just become a live region: TalkBack says it once.
                        contentDescription = OverlayText.waitOver(name)
                        liveRegion = LiveRegionMode.Polite
                    }
                },
            )
            Spacer(Modifier.height(if (short) OverlaySize.step * 2 else OverlaySize.step * 5))

            val open = "Open for ${Words.minutes(request.unlockMinutes)}"
            if (short) {
                Row(
                    modifier = Modifier
                        .widthIn(max = OverlaySize.buttonsMaxWidthInRow)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(OverlaySize.step * 2),
                ) {
                    OpenButton(open, enabled = secondsLeft == 0, colors, onOpen, Modifier.weight(1f).fillMaxHeight())
                    OutlineButton(OverlayText.NOT_NOW, colors, onLeave, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(
                    modifier = Modifier.widthIn(max = OverlaySize.buttonsMaxWidth),
                    verticalArrangement = Arrangement.spacedBy(OverlaySize.step),
                ) {
                    OpenButton(open, enabled = secondsLeft == 0, colors, onOpen, Modifier.fillMaxWidth())
                    OutlineButton(OverlayText.NOT_NOW, colors, onLeave, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Always takes up its place, so nothing moves when it becomes available. */
@Composable
private fun OpenButton(
    label: String,
    enabled: Boolean,
    colors: OverlayColors,
    onClick: () -> Unit,
    modifier: Modifier,
) = OverlayButton(
    label = label,
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.background(if (enabled) colors.text else colors.surface, ButtonShape),
    textColor = if (enabled) colors.background else colors.secondaryText,
)

@Composable
internal fun OutlineButton(
    label: String,
    colors: OverlayColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = OverlayButton(
    label = label,
    onClick = onClick,
    enabled = true,
    modifier = modifier.border(OverlaySize.outline, colors.outline, ButtonShape),
    textColor = colors.text,
)

private val ButtonShape = RoundedCornerShape(28.dp)

@Composable
private fun OverlayButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    textColor: Color,
    modifier: Modifier,
) {
    Box(
        modifier = modifier
            .clip(ButtonShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = OverlaySize.buttonHeight)
            .padding(horizontal = OverlaySize.step * 2, vertical = OverlaySize.step),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = label, style = OverlayType.label.copy(color = textColor, textAlign = TextAlign.Center))
    }
}
