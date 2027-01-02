package audio.tembra.ui.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.ui.theme.TembraTheme

/** The measures of Material 3 Expressive's XS slider, which Material's Compose library offers no preset for. */
internal object ExpressiveSliderDefaults {
    val TrackHeight: Dp = 16.dp
    val TrackCorner: Dp = 8.dp
    val TrackInsideCorner: Dp = 2.dp
    val ThumbGap: Dp = 6.dp
    val ThumbSize: DpSize = DpSize(4.dp, 44.dp)
}

/** The theme's `secondaryContainer` is a strong magenta, so the unfilled part keeps the design system's grey. */
@Composable
private fun expressiveSliderColors(unfilled: Color = TembraTheme.colors.surfaceContainerHighest): SliderColors = SliderDefaults.colors(
    thumbColor = TembraTheme.colors.primary,
    activeTrackColor = TembraTheme.colors.primary,
    inactiveTrackColor = unfilled,
)

/**
 * Material 3 Expressive's handle: an upright `primary` bar that narrows while it is pressed or dragged. The state layer
 * and the focus ring are the design system's, drawn in the gap Material leaves between the handle and the track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpressiveSliderThumb(interactionSource: MutableInteractionSource, modifier: Modifier = Modifier) {
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val dragged by interactionSource.collectIsDraggedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val layer = hovered || pressed || dragged || focused
    val color = TembraTheme.colors.primary
    val ring = TembraTheme.spacing.focusRingWidth
    Box(
        modifier.drawBehind {
            val gap = ExpressiveSliderDefaults.ThumbGap.toPx()
            if (layer) {
                drawRoundRect(
                    color = color.copy(alpha = TembraSliderDefaults.THUMB_HALO_ALPHA),
                    topLeft = Offset(-gap, 0f),
                    size = Size(size.width + 2 * gap, size.height),
                    cornerRadius = CornerRadius(size.width / 2 + gap),
                )
            }
            if (focused) {
                val stroke = ring.toPx()
                val out = stroke * 1.5f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(-out, -out),
                    size = Size(size.width + 2 * out, size.height + 2 * out),
                    cornerRadius = CornerRadius(size.width / 2 + out),
                    style = Stroke(width = stroke),
                )
            }
        },
    ) {
        SliderDefaults.Thumb(
            interactionSource = interactionSource,
            colors = expressiveSliderColors(),
            thumbSize = ExpressiveSliderDefaults.ThumbSize,
        )
    }
}

/**
 * Material 3 Expressive's track, filled from its start to the handle. [endStop] draws the dot that marks where the grey
 * part ends, which the design asks for unless the slider's ends are labelled. No step is marked: the app's sliders have
 * up to 199 of them. [unfilled] is the grey part's colour, for a slider on a surface that the usual grey fades into.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpressiveSliderTrack(
    state: SliderState,
    modifier: Modifier = Modifier,
    endStop: Boolean = true,
    unfilled: Color = TembraTheme.colors.surfaceContainerHighest,
) {
    val colors = expressiveSliderColors(unfilled)
    val dot = colors.activeTrackColor
    SliderDefaults.Track(
        sliderState = state,
        trackCornerSize = ExpressiveSliderDefaults.TrackCorner,
        modifier = modifier.height(ExpressiveSliderDefaults.TrackHeight),
        colors = colors,
        drawStopIndicator = if (endStop) {
            { offset -> drawCircle(dot, radius = SliderDefaults.TrackStopIndicatorSize.toPx() / 2, center = offset) }
        } else {
            null
        },
        drawTick = { _, _ -> },
        thumbTrackGapSize = ExpressiveSliderDefaults.ThumbGap,
        trackInsideCornerSize = ExpressiveSliderDefaults.TrackInsideCorner,
    )
}

/** [ExpressiveSliderTrack] for a value whose rest is the middle of its range: filled from the middle to the handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpressiveCenteredSliderTrack(state: SliderState, modifier: Modifier = Modifier) {
    SliderDefaults.CenteredTrack(
        sliderState = state,
        modifier = modifier.height(ExpressiveSliderDefaults.TrackHeight),
        colors = expressiveSliderColors(),
        drawTick = { _, _ -> },
        thumbTrackGapSize = ExpressiveSliderDefaults.ThumbGap,
        trackInsideCornerSize = ExpressiveSliderDefaults.TrackInsideCorner,
        trackCornerSize = ExpressiveSliderDefaults.TrackCorner,
    )
}
