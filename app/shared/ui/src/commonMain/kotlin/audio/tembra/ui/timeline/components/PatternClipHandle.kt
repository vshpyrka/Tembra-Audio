package audio.tembra.ui.timeline.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.designsystem.PointerShapes
import audio.tembra.ui.designsystem.dragByPointer
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineTestTags
import kotlin.math.roundToInt

/**
 * The handle at the selected pattern clip's end (feature 014, spec FR-020; contracts/pads-ui.md §10): a bar 4 dp wide
 * down the clip's edge in a 44 dp wide area, centred on [endBeats], which the caller moves with the drag. A horizontal
 * drag past the slop reports the end the pointer asks for, in beats, at every move ([onDrag]); the caller snaps it and
 * applies it on release ([onDragEnd]). A drag that ends any other way is [onDragCancel].
 *
 * The handle owns its gesture from the press on: the lane neither scrolls under the drag nor takes its press for a
 * tap. Only a pointer within 24 dp of the lane's edge scrolls the view on, through [onScrollBy], and the end asked for
 * grows by what the view has scrolled, so it stays under the pointer. A vertical drag is left to the track list.
 */
@Composable
internal fun PatternClipHandle(
    clipId: ClipId,
    endBeats: Beats,
    viewport: TimelineViewport,
    height: Dp,
    onDragStart: (ClipId) -> Unit,
    onDrag: (ClipId, Beats) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onScrollBy: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = TembraTheme.colors
    val rest = TembraTheme.daw.selectionOutline
    val density = LocalDensity.current
    val halfPx = with(density) { (HandleWidth / 2).toPx() }
    val edgePx = with(density) { EDGE_DP.dp.toPx() }
    val currentViewport by rememberUpdatedState(viewport)
    val currentEnd by rememberUpdatedState(endBeats)
    val scrollBy by rememberUpdatedState(onScrollBy)
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .offset { IntOffset((viewport.xOf(endBeats) - halfPx).roundToInt(), 0) }
            .width(HandleWidth)
            .height(height)
            .testTag(TimelineTestTags.PATTERN_HANDLE)
            .hoverable(interaction)
            .pointerHoverIcon(PointerShapes.resizeHorizontal)
            .pointerInput(clipId, halfPx, edgePx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // The press is the handle's: the lane below does not take it for a tap that clears the selection.
                    down.consume()
                    val endAtPress = currentEnd
                    val scrollAtPress = currentViewport.scrollBeats
                    val pressX = currentViewport.xOf(endAtPress).toFloat() - halfPx + down.position.x
                    var total = 0f
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                        total = change.position.x - down.position.x
                    } ?: return@awaitEachGesture
                    fun report() {
                        val port = currentViewport
                        drag(clipId, Beats(endAtPress.value + total / port.devicePixelsPerBeat + (port.scrollBeats.value - scrollAtPress.value)))
                    }
                    start(clipId)
                    dragging = true
                    var settled = false
                    try {
                        report()
                        val completed = dragByPointer(slop.id) { change ->
                            total += change.positionChange().x
                            change.consume()
                            report()
                            // The view follows the drag only past an edge (spec FR-020).
                            val laneX = pressX + total
                            if (laneX < edgePx) scrollBy(-EDGE_SCROLL_PX) else if (laneX > currentViewport.widthPx - edgePx) scrollBy(EDGE_SCROLL_PX)
                        }
                        settled = true
                        if (completed) end() else cancel()
                    } finally {
                        dragging = false
                        if (!settled) cancel()
                    }
                }
            }
            .drawBehind {
                val bar = BarWidth.toPx()
                val top = CLIP_INSET
                drawRoundRect(
                    color = if (hovered || dragging) colors.onSurface else rest,
                    topLeft = Offset((size.width - bar) / 2, top),
                    size = Size(bar, size.height - top * 2),
                    cornerRadius = CornerRadius(bar / 2),
                )
            },
    )
}

/** The area a finger takes the handle by (spec FR-020), and the bar drawn in its middle. */
private val HandleWidth = 44.dp
private val BarWidth = 4.dp
