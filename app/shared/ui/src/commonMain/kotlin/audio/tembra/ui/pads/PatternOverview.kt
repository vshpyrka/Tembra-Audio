package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.StepGrid
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * The overview of the focus form (feature 014, contracts/pads-ui.md §5, §6.1; spec FR-032, FR-043): a small picture of
 * all eight sounds' steps in bar [bar], so that the kick, the snare and the hats can be seen against each other while
 * one sound is edited. The [selected] sound's row lies on a lighter band; a hit is drawn by its level as a step draws
 * it; while the project plays, the sounding step's column is outlined in the playhead's colour, read from [telemetry]
 * in the draw phase. A picture and not a control: one image for assistive technology, "Overview of bar 1".
 */
@Composable
internal fun PatternOverview(
    steps: BarSteps,
    selected: DrumSound,
    grid: StepGrid,
    bar: Int,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    modifier: Modifier = Modifier,
) {
    val daw = TembraTheme.daw
    val tick = rememberFrameTick(active = playing)
    val snapshot = remember { TransportSnapshot() }
    val description = PadsCopy.overviewOfBar(bar + 1)
    Box(
        modifier = modifier
            .clearAndSetSemantics {
                testTag = PadsTestTags.OVERVIEW
                role = Role.Image
                contentDescription = description
            }
            .drawWithCache {
                val inset = Inset.toPx()
                val geometry = StepFieldGeometry(
                    rows = DrumSound.entries.size,
                    stepsPerBar = grid.stepsPerBar,
                    stepsPerBeat = grid.stepsPerBeat,
                    columns = grid.stepsPerBar,
                    width = (size.width - 2 * inset).coerceAtLeast(0f),
                    height = (size.height - 2 * inset).coerceAtLeast(0f),
                    gap = StepGap.toPx(),
                    beatGap = BeatGap.toPx(),
                    lineGap = LineGap.toPx(),
                )
                val radius = CornerRadius(Radius.toPx())
                val stepRadius = CornerRadius(StepRadius.toPx())
                val border = Stroke(Border.toPx())
                val mark = Stroke(Mark.toPx())
                val rest = RestHeight.toPx().coerceAtMost(geometry.stepHeight)
                onDrawBehind {
                    drawRoundRect(color = daw.surfaceLevel1, cornerRadius = radius)
                    drawRoundRect(
                        color = daw.surfaceLevel2Border,
                        topLeft = Offset(border.width / 2, border.width / 2),
                        size = Size(size.width - border.width, size.height - border.width),
                        cornerRadius = radius,
                        style = border,
                    )
                    // The selected sound's row: a band behind it from edge to edge.
                    val band = geometry.top(selected.ordinal, 0)
                    drawRect(
                        color = daw.surfaceLevel2,
                        topLeft = Offset(border.width, inset + band - geometry.lineGap / 2),
                        size = Size(size.width - 2 * border.width, geometry.stepHeight + geometry.lineGap),
                    )
                    for (sound in DrumSound.entries) {
                        for (step in 0 until grid.stepsPerBar) {
                            val left = inset + geometry.left(step)
                            val top = inset + geometry.top(sound.ordinal, step)
                            val code = steps.code(sound, step)
                            if (code == 0) {
                                drawRoundRect(daw.surfaceLevel3, Offset(left, top + (geometry.stepHeight - rest) / 2), Size(geometry.stepWidth, rest), stepRadius)
                            } else {
                                val height = geometry.stepHeight * code / HitLevel.Accent.code
                                drawRoundRect(daw.winePadActive, Offset(left, top + geometry.stepHeight - height), Size(geometry.stepWidth, height), stepRadius)
                            }
                        }
                    }
                    // No section of its own: `pads.step.frame` is the step field's, once a frame.
                    if (playing) {
                        telemetry.read(tick.longValue, snapshot)
                        if (snapshot.playing) {
                            val sounding = timing.stepAt(timing.audibleBeats(snapshot))
                            if (!sounding.isNone && sounding.bar == bar && sounding.step < grid.stepsPerBar) {
                                drawRoundRect(
                                    color = daw.playhead,
                                    topLeft = Offset(inset + geometry.left(sounding.step) - mark.width / 2, inset - mark.width / 2),
                                    size = Size(geometry.stepWidth + mark.width, geometry.height + mark.width),
                                    cornerRadius = stepRadius,
                                    style = mark,
                                )
                            }
                        }
                    }
                }
            },
    )
}

private val Inset = 6.dp
private val StepGap = 1.dp
private val BeatGap = 4.dp
private val LineGap = 2.dp
private val Radius = 8.dp
private val StepRadius = 1.dp
private val Border = 1.dp
private val Mark = 1.5.dp

/** An empty step's dash. */
private val RestHeight = 2.dp
