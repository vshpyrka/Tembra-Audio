package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.PlayheadMask
import audio.tembra.ui.timeline.components.PlayheadOverlay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The playhead overlay reads the scripted telemetry in draw under a frozen clock (T079; research R7). Across a wrap of
 * Pads' repeat (feature 014, T087; spec FR-054) the position it reads goes from a span's end to its start, and the
 * line with it: one line, never beyond the span.
 */
@OptIn(ExperimentalTestApi::class)
class PlayheadOverlayTest {

    private var densityScale = 1f
    private var playhead: Color = Color.Unspecified
    private var background: Color = Color.Unspecified
    private lateinit var viewport: TimelineViewport

    private fun ComposeUiTest.setOverlay(playing: Boolean, positionBeats: Beats, telemetry: ScriptedTransportTelemetry, mask: PlayheadMask? = null) {
        // Paused before composing: the test clock cancels infinite animations (the frame tick) while it auto-advances.
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                playhead = TembraTheme.daw.playhead
                background = TembraTheme.colors.background
                val widthPx = 400.0 * densityScale
                // Ten beats across 400 dp: one beat is 40 dp.
                viewport = TimelineViewport(pixelsPerBeat = 40.0, scrollBeats = Beats.Zero, widthPx = widthPx, densityScale = densityScale.toDouble())
                var position by remember { mutableStateOf(positionBeats) }
                PlayheadOverlay(viewport = viewport, signature = TimeSignature.FourFour, playing = playing, positionBeats = position, telemetry = telemetry, modifier = Modifier.size(400.dp, 100.dp), mask = mask)
            }
        }
        mainClock.autoAdvance = false
    }

    /** The columns in the playhead colour, from the left (the stroke spans several pixels at device densities). */
    private fun ComposeUiTest.playheadColumns(): List<Int> {
        val image = onRoot().captureToImage() // the overlay fills the test's box; the tagged node is the narrow accessible line
        // One copy of the pixels for all columns: a copy per column took 4 s a frame on a slow phone (Redmi Note 5).
        val pixels = image.toPixelMap()
        return (0 until pixels.width).filter { x -> pixels[x, pixels.height / 2].distanceTo(playhead) < 0.15f }
    }

    /** The centre of the columns in the playhead colour, or null without one. */
    private fun ComposeUiTest.playheadX(): Int? {
        val columns = playheadColumns()
        return if (columns.isEmpty()) null else (columns.sum().toDouble() / columns.size).roundToInt()
    }

    @Test
    fun stoppedItDrawsAtThePositionAndDescribesIt() = runComposeUiTest {
        setOverlay(playing = false, positionBeats = Beats(5.0), telemetry = ScriptedTransportTelemetry.stopped(0.0))
        onNodeWithTag(TimelineTestTags.PLAYHEAD).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2.2"))
        val x = playheadX()
        assertTrue(x != null, "no playhead line found")
        assertTrue(abs(viewport.xOf(Beats(5.0)).toInt() - x) <= 1, "the stopped playhead is not at beat 5 (within a pixel): $x")
    }

    @Test
    fun playingItReadsTheTelemetryEveryFrameAndMoves() = runComposeUiTest {
        // Two beats per second: after one second of frames the line has moved 80 dp.
        val telemetry = ScriptedTransportTelemetry.playing(startSeconds = 0.0, beatsPerSecond = 2.0)
        setOverlay(playing = true, positionBeats = Beats.Zero, telemetry = telemetry)
        mainClock.advanceTimeByFrame()
        val first = playheadX()
        val readsBefore = telemetry.reads
        assertTrue(readsBefore > 0, "the overlay never read the telemetry")
        mainClock.advanceTimeBy(1_000)
        val later = playheadX()
        assertTrue(telemetry.reads > readsBefore, "the overlay stopped reading the telemetry")
        assertTrue(first != null && later != null, "no playhead line while playing")
        assertTrue(later > first + (40 * densityScale).toInt(), "the playhead did not move: $first → $later")
    }

    @Test
    fun acrossAWrapOfTheRepeatTheLineGoesBackToTheSpansStart() = runComposeUiTest {
        // The repeat holds beats 4 to 8. Two beats a second, so a frame moves the position by a thirtieth of a beat.
        var beats = 7.5
        val telemetry = ScriptedTransportTelemetry {
            TransportSnapshot().apply {
                playing = true
                positionBeats = beats
                audiblePositionSeconds = beats / 2.0
                sampleRate = 48000
            }
        }
        setOverlay(playing = true, positionBeats = Beats(4.0), telemetry = telemetry)
        val end = viewport.xOf(Beats(8.0))
        var last = Int.MIN_VALUE
        // The last half beat of the span, frame by frame: the line moves on and stays before the span's end.
        while (beats < 8.0 - 1.0 / 30) {
            mainClock.advanceTimeByFrame()
            val x = playheadX()
            assertTrue(x != null && abs(viewport.xOf(Beats(beats)).toInt() - x) <= 1, "the line is not at beat $beats: $x")
            assertTrue(x >= last && x <= end + 1, "the line went back or beyond the span's end at beat $beats: $last → $x (end $end)")
            last = x
            beats += 1.0 / 30
        }
        // The wrap: the next frame reads a position just after the span's start.
        beats = 4.0 + 1.0 / 60
        mainClock.advanceTimeByFrame()
        val wrapped = playheadX()
        assertTrue(wrapped != null && abs(viewport.xOf(Beats(beats)).toInt() - wrapped) <= 1, "after the wrap the line is not at the span's start: $wrapped")
        assertTrue(playheadColumns().let { it.last() - it.first() } <= (3 * densityScale).toInt(), "more than one line is drawn after the wrap: ${playheadColumns()}")
        beats += 1.0 / 30
        mainClock.advanceTimeByFrame()
        val next = playheadX()
        assertTrue(next != null && next >= wrapped, "the line does not go on from the span's start: $wrapped → $next")
    }

    @Test
    fun theLineLeavesOutTheExpandedTracksSettings() = runComposeUiTest {
        // The expanded layout's inline track settings span the lanes; the playhead used to run through the name field
        // and the gain slider (feature 011, the desktop walk of 2026-11-04).
        val mask = PlayheadMask()
        setOverlay(playing = false, positionBeats = Beats(5.0), telemetry = ScriptedTransportTelemetry.stopped(0.0), mask = mask)
        mask.hole = Rect(0f, 30f * densityScale, 400f * densityScale, 70f * densityScale)
        mainClock.advanceTimeByFrame()
        val image = onRoot().captureToImage()
        val x = viewport.xOf(Beats(5.0)).roundToInt()
        fun lineAt(yDp: Int) = (x - 2..x + 2).any { column ->
            image.averageColorAt(column.coerceIn(0, image.width - 1), (yDp * densityScale).toInt(), radius = 0).distanceTo(playhead) < 0.15f
        }
        assertTrue(lineAt(10) && lineAt(90), "the line above and below the settings")
        assertFalse(lineAt(50), "the line crosses the expanded track's settings")
    }
}
