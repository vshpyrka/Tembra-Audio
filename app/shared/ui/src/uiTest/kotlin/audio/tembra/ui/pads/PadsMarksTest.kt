package audio.tembra.ui.pads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.Swing
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.isCloserTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the sequencer marks while the project plays (feature 014, T049; contracts/pads-ui.md §6.1; spec FR-043): the
 * sounding step's outline, a hit's pulse, a sound pad's pulse and the overview's mark, each drawn from the transport's
 * position under a stopped clock. The position is the test's own ([seconds]); a frame is then one advance of the
 * clock, and a step lasts an eighth of a second.
 *
 * Across a wrap of the repeat (T087; spec FR-054; contracts/engine-c-abi-v12.md rule 17) the audible position goes
 * from a span's end to its start, and the marks go with it in both forms: the focus form's field of four steps to a
 * line with the overview, and the grid form's rows of a whole bar.
 */
@OptIn(ExperimentalTestApi::class)
class PadsMarksTest {

    private var seconds = 0.0
    private val telemetry = PadsFixtures.playingAt { seconds }
    private val presses = mutableListOf<DrumSound>()
    private lateinit var rows: CountingRows

    private var playhead = Color.Unspecified
    private var hit = Color.Unspecified
    private var pulse = Color.Unspecified
    private var padRest = Color.Unspecified
    private var padActive = Color.Unspecified

    private fun ComposeUiTest.setMarked(content: @androidx.compose.runtime.Composable () -> Unit) {
        // Stopped before composing: the test clock cancels the frame tick, an animation without end, while it advances by itself.
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                playhead = TembraTheme.daw.playhead
                hit = TembraTheme.daw.winePadActive
                pulse = TembraTheme.daw.roseLight
                padRest = TembraTheme.daw.winePad
                padActive = TembraTheme.daw.winePadActive
                Box(Modifier.fillMaxSize().background(TembraTheme.daw.canvasLevel0)) { content() }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * The Kick's steps of bar [bar] of [pattern] over a clip from [startBeats] of [clipBars] bars: four to a line as
     * the focus form lays them out, or with [gridForm] the whole bar in one row as the grid form does.
     */
    private fun ComposeUiTest.setField(
        pattern: Pattern,
        bar: Int = 0,
        startBeats: Double = 0.0,
        muted: Set<DrumSound> = emptySet(),
        clipBars: Int = pattern.bars,
        gridForm: Boolean = false,
    ) {
        rows = CountingRows(PadsFixtures.sounds(muted).filter { it.sound == DrumSound.Kick }.toImmutableList())
        setMarked {
            StepField(
                steps = BarSteps.of(pattern, bar, PadsFixtures.grid),
                rows = rows,
                grid = PadsFixtures.grid,
                columns = if (gridForm) PadsFixtures.grid.stepsPerBar else 4,
                bar = bar,
                bars = pattern.bars,
                timing = PadsFixtures.timing(pattern, startBeats, clipBars = clipBars, swing = swing),
                playing = true,
                telemetry = telemetry,
                callbacks = PadsCallbacks(),
                modifier = if (gridForm) Modifier.size(736.dp, 56.dp) else Modifier.size(320.dp, 220.dp),
                numbered = !gridForm,
                paintAnyDirection = !gridForm,
                beatsApart = gridForm,
            )
        }
    }

    /** A frame drawn with the transport at [at] seconds into step [step] of the project's first bar. */
    private fun ComposeUiTest.frameAt(step: Int, at: Double = 0.03) {
        seconds = step * PadsFixtures.STEP_SECONDS + at
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
    }

    private fun kick(step: Int) = PadsTestTags.step(DrumSound.Kick, step)

    /** True when [step] carries the sounding step's outline ([outlinedIn]). */
    private fun ComposeUiTest.outlined(step: Int): Boolean = outlinedIn(onRoot().captureToImage(), kick(step), playhead, with(density) { 1.dp.toPx() })

    /** The colour of the lower part of [step], which a hit of any level fills. */
    private fun ComposeUiTest.fill(step: Int): Color = colorIn(onRoot().captureToImage(), kick(step), fx = 0.5f, fy = 0.82f)

    // --- The swing (T098; spec FR-050) ----------------------------------------------------------------------------------

    /** The track's swing, which the field's timing is made with: a state, so a test changes it under the same field. */
    private var swing by mutableStateOf(Swing.None)

    @Test
    fun withFullSwingTheMarkFollowsTheSoundAndTheStepsAreDrawnWhereTheyWere() = runComposeUiTest {
        setField(PadsFixtures.pattern(1, 2))
        val straight = (0..3).map { boundsOf(kick(it)) }
        frameAt(1, at = 0.02)
        assertTrue(outlined(1), "without swing the bar's second step sounds from its own start")
        // At 100 % a bar's every second step sounds a third of a step late: 41.7 ms at this tempo.
        swing = Swing(100)
        frameAt(1, at = 0.02)
        assertTrue(outlined(0), "the first step no longer sounds although the second has not begun")
        assertFalse(outlined(1), "the mark went to the second step before its sound")
        assertTrue(fill(1).distanceTo(hit) < 0.06f, "the second step's hit pulses before it sounds")
        frameAt(1, at = 0.048)
        assertTrue(outlined(1), "the mark did not follow the delayed sound")
        assertTrue(fill(1).isCloserTo(pulse, hit), "the delayed hit does not pulse when it sounds")
        // The steps that are not delayed keep their time.
        frameAt(2, at = 0.006)
        assertTrue(outlined(2), "the third step moved")
        assertTrue(fill(2).isCloserTo(pulse, hit))
        // And nothing of the drawing moved: the swing is heard and marked, not drawn (FR-050).
        assertEquals(straight, (0..3).map { boundsOf(kick(it)) })
        frameAt(5)
        assertTrue(fill(1).distanceTo(hit) < 0.06f && fill(2).distanceTo(hit) < 0.06f, "a hit is not drawn in its step")
    }

    // --- The step field ------------------------------------------------------------------------------------------------

    @Test
    fun theSoundingStepIsOutlinedWhereTheTransportIs() = runComposeUiTest {
        setField(Pattern.empty())
        frameAt(4)
        assertTrue(outlined(4), "step 5 sounds and is not outlined")
        assertFalse(outlined(3) || outlined(5), "a step beside the sounding one is outlined")
        frameAt(9)
        assertTrue(outlined(9), "the outline did not follow the transport")
        assertFalse(outlined(4), "the outline stayed on a step that sounded before")
    }

    @Test
    fun aHitPulsesFor120msFromItsStepsStartAndAnEmptyStepNever() = runComposeUiTest {
        setField(PadsFixtures.pattern(4))
        frameAt(4, at = 0.006)
        assertTrue(fill(4).isCloserTo(pulse, hit), "the hit does not pulse at its step's start")
        frameAt(4, at = 0.122)
        assertTrue(fill(4).distanceTo(hit) < 0.06f, "the pulse outlasts its 120 ms")
        frameAt(5, at = 0.006)
        assertTrue(fill(5).distanceTo(pulse) > 0.3f && fill(5).distanceTo(hit) > 0.3f, "an empty step pulses")
        assertTrue(fill(4).distanceTo(hit) < 0.06f, "a hit pulses on another step's time")
    }

    @Test
    fun aMutedSoundsHitDoesNotPulse() = runComposeUiTest {
        setField(PadsFixtures.pattern(4), muted = setOf(DrumSound.Kick))
        frameAt(4, at = 0.006)
        assertTrue(outlined(4), "a muted sound's step still shows where the transport is")
        assertTrue(fill(4).distanceTo(hit) < 0.06f, "a hit that is not heard pulses")
    }

    @Test
    fun nothingIsMarkedOutsideTheClipOrInABarThatIsNotOnShow() = runComposeUiTest {
        // One bar from the project's start: beat 5 lies after the clip.
        setField(PadsFixtures.pattern(0))
        frameAt(18)
        val field = boundsOf(PadsTestTags.STEPS)
        assertEquals(0, onRoot().captureToImage().columnsOf(playhead, field).size, "a step is marked after the clip's end")
        frameAt(2)
        assertTrue(onRoot().captureToImage().columnsOf(playhead, field).isNotEmpty(), "inside the clip nothing is marked")
    }

    @Test
    fun theBarOnShowIsNotMarkedWhileAnotherBarSounds() = runComposeUiTest {
        setField(PadsFixtures.pattern(0, bars = 2), bar = 0)
        frameAt(16 + 3) // the fourth step of the second bar
        assertEquals(0, onRoot().captureToImage().columnsOf(playhead, boundsOf(PadsTestTags.STEPS)).size)
    }

    @Test
    fun aClipThatStartsLaterIsMarkedFromItsOwnStart() = runComposeUiTest {
        setField(PadsFixtures.pattern(0), startBeats = 4.0)
        frameAt(2)
        assertEquals(0, onRoot().captureToImage().columnsOf(playhead, boundsOf(PadsTestTags.STEPS)).size, "a step is marked before the clip's start")
        frameAt(16 + 6)
        assertTrue(outlined(6), "the clip's seventh step sounds in the project's second bar")
    }

    @Test
    fun aPlayingFrameDrawsAndDoesNotRecompose() = runComposeUiTest {
        setField(PadsFixtures.pattern(0, 4, 8, 12))
        frameAt(0)
        val walked = rows.walks
        val read = telemetry.reads
        assertTrue(walked > 0 && read > 0)
        repeat(48) { frame ->
            seconds = frame * PadsFixtures.STEP_SECONDS / 3
            mainClock.advanceTimeByFrame()
        }
        assertTrue(telemetry.reads >= read + 48, "the field did not read the transport once a frame: ${telemetry.reads - read} reads in 48 frames")
        assertEquals(walked, rows.walks, "the field composed again while only the position changed")
    }

    // --- A sound pad ---------------------------------------------------------------------------------------------------

    private fun ComposeUiTest.setPad(pattern: Pattern, playing: Boolean, muted: Boolean = false, clipBars: Int = pattern.bars) {
        val sound = PadsFixtures.sounds(if (muted) setOf(DrumSound.Kick) else emptySet()).first { it.sound == DrumSound.Kick }
        setMarked {
            SoundPad(
                sound = sound,
                selected = false,
                timing = PadsFixtures.timing(pattern, clipBars = clipBars),
                playing = playing,
                telemetry = telemetry,
                onPress = { presses += it },
                modifier = Modifier.size(96.dp, 72.dp),
            )
        }
    }

    /** The pad's own colour, beside its glyph and its name. */
    private fun ComposeUiTest.pad(): Color = colorIn(onRoot().captureToImage(), PadsTestTags.sound(DrumSound.Kick), fx = 0.12f, fy = 0.2f)

    @Test
    fun aSoundPadPulsesOnItsSoundsHitsAndRestsBetweenThem() = runComposeUiTest {
        setPad(PadsFixtures.pattern(4), playing = true)
        frameAt(3, at = 0.006)
        assertTrue(pad().distanceTo(padRest) < 0.05f, "the pad pulses on a step without its sound")
        frameAt(4, at = 0.006)
        assertTrue(pad().isCloserTo(padActive, padRest), "the pad does not pulse when its sound plays")
        frameAt(4, at = 0.122)
        assertTrue(pad().distanceTo(padRest) < 0.05f, "the pad's pulse outlasts its 120 ms")
    }

    @Test
    fun aMutedSoundsPadDoesNotPulse() = runComposeUiTest {
        setPad(PadsFixtures.pattern(4), playing = true, muted = true)
        frameAt(3, at = 0.006)
        val resting = pad()
        frameAt(4, at = 0.006)
        assertTrue(pad().distanceTo(resting) < 0.02f, "a pad whose sound is not heard pulses")
    }

    @Test
    fun aPressedPadPlaysAtThePressAndPulses() = runComposeUiTest {
        setPad(Pattern.empty(), playing = false)
        assertTrue(pad().distanceTo(padRest) < 0.05f)
        onNodeWithTag(PadsTestTags.sound(DrumSound.Kick)).performTouchInput { down(center) }
        assertEquals(listOf(DrumSound.Kick), presses, "the pad waits for the finger to lift")
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(pad().isCloserTo(padActive, padRest), "the pressed pad does not pulse")
        onNodeWithTag(PadsTestTags.sound(DrumSound.Kick)).performTouchInput { up() }
        mainClock.advanceTimeBy(400)
        assertEquals(listOf(DrumSound.Kick), presses, "the lift played the sound again")
        assertTrue(pad().distanceTo(padRest) < 0.05f, "the pulse did not end")
    }

    // --- The overview --------------------------------------------------------------------------------------------------

    private fun ComposeUiTest.setOverview(pattern: Pattern, bar: Int = 0, clipBars: Int = pattern.bars) {
        setMarked {
            PatternOverview(
                steps = BarSteps.of(pattern, bar, PadsFixtures.grid),
                selected = DrumSound.Kick,
                grid = PadsFixtures.grid,
                bar = bar,
                timing = PadsFixtures.timing(pattern, clipBars = clipBars),
                playing = true,
                telemetry = telemetry,
                modifier = Modifier.size(328.dp, 64.dp),
            )
        }
    }

    /** Where the overview's mark is, as a share of its width; null without a mark. */
    private fun ComposeUiTest.markAt(): Float? {
        val bounds = boundsOf(PadsTestTags.OVERVIEW)
        val columns = onRoot().captureToImage().columnsOf(playhead, bounds)
        return if (columns.isEmpty()) null else (columns.average().toFloat() - bounds.left) / bounds.width
    }

    @Test
    fun theOverviewMarksTheSoundingStepsColumn() = runComposeUiTest {
        setOverview(PadsFixtures.pattern(0, 4, 8, 12))
        for (step in listOf(4, 12, 1)) {
            frameAt(step)
            val at = markAt()
            assertTrue(at != null, "no mark while step ${step + 1} sounds")
            assertTrue(abs(at - (step + 0.5f) / 16) < 0.5f / 16, "the mark is not over step ${step + 1}: $at")
        }
    }

    @Test
    fun theOverviewMarksNothingAfterTheClipOrInAnotherBar() = runComposeUiTest {
        setOverview(PadsFixtures.pattern(0, bars = 2), bar = 0)
        frameAt(16 + 5)
        assertEquals(null, markAt(), "the overview of bar 1 is marked while bar 2 sounds")
        frameAt(40)
        assertEquals(null, markAt(), "the overview is marked after the clip's end")
    }

    // --- Across a wrap of the repeat -----------------------------------------------------------------------------------
    //
    // One bar of pattern in a clip of four bars, with the repeat on the clip's third bar: the project's steps 32 to 47.
    // The audible position reaches the span's last step and goes on from its first, as the engine reports it (rule 17).

    private val spanStart = 32
    private val spanLast = 32 + 15

    private fun ComposeUiTest.assertTheFieldFollowsAWrap(gridForm: Boolean) {
        setField(PadsFixtures.pattern(0, 15), clipBars = 4, gridForm = gridForm)
        frameAt(spanLast, at = 0.006)
        assertTrue(outlined(15), "the span's last step sounds and is not outlined")
        assertTrue(fill(15).isCloserTo(pulse, hit), "the last step's hit does not pulse")
        val walked = rows.walks
        // The wrap: what sounds next is the span's first step again, not the clip's fourth bar.
        frameAt(spanStart, at = 0.006)
        assertTrue(outlined(0), "after the wrap the span's first step is not outlined")
        assertFalse(outlined(15), "the outline stayed on the span's last step")
        assertTrue(fill(0).isCloserTo(pulse, hit), "the first step's hit does not pulse on the new pass")
        assertTrue(fill(15).distanceTo(hit) < 0.06f, "the last step's hit pulses on after the wrap")
        frameAt(spanStart, at = 0.122)
        assertTrue(fill(0).distanceTo(hit) < 0.06f, "after a wrap the pulse outlasts its 120 ms")
        // The passes go on: the same a pass later.
        frameAt(spanStart + 7)
        assertTrue(outlined(7))
        frameAt(spanLast, at = 0.12)
        frameAt(spanStart, at = 0.006)
        assertTrue(outlined(0) && !outlined(15), "the second wrap is not followed")
        assertTrue(fill(0).isCloserTo(pulse, hit), "the first step's hit does not pulse on the third pass")
        assertEquals(walked, rows.walks, "the field composed again for a wrap")
    }

    @Test
    fun acrossAWrapTheFocusFormsFieldMarksTheSpansFirstStepAgain() = runComposeUiTest {
        assertTheFieldFollowsAWrap(gridForm = false)
    }

    @Test
    fun acrossAWrapTheGridFormsRowMarksTheSpansFirstStepAgain() = runComposeUiTest {
        assertTheFieldFollowsAWrap(gridForm = true)
    }

    @Test
    fun aWrapOfATwoBarPatternBringsTheMarkBackToTheBarOnShow() = runComposeUiTest {
        // Two bars of pattern, sounded once by the clip: the span is the whole clip, and the first bar is on show.
        setField(PadsFixtures.pattern(0, bars = 2), bar = 0)
        frameAt(16 + 15, at = 0.006)
        assertEquals(0, onRoot().captureToImage().columnsOf(playhead, boundsOf(PadsTestTags.STEPS)).size, "the second bar sounds: nothing of the first is marked")
        frameAt(0, at = 0.006)
        assertTrue(outlined(0), "the wrap came back to the bar on show and its first step is not outlined")
        assertTrue(fill(0).isCloserTo(pulse, hit), "its hit does not pulse")
    }

    @Test
    fun aSoundPadPulsesOnTheFirstStepOfEveryPass() = runComposeUiTest {
        setPad(PadsFixtures.pattern(0), playing = true, clipBars = 4)
        frameAt(spanLast, at = 0.03)
        assertTrue(pad().distanceTo(padRest) < 0.05f, "the pad pulses on the span's last step, which has no hit")
        frameAt(spanStart, at = 0.006)
        assertTrue(pad().isCloserTo(padActive, padRest), "the pad does not pulse when the wrap sounds its hit")
        frameAt(spanStart, at = 0.122)
        assertTrue(pad().distanceTo(padRest) < 0.05f, "after a wrap the pad's pulse outlasts its 120 ms")
        frameAt(spanLast, at = 0.03)
        frameAt(spanStart, at = 0.006)
        assertTrue(pad().isCloserTo(padActive, padRest), "the pad does not pulse on the next pass")
    }

    @Test
    fun theOverviewsMarkGoesFromTheLastColumnToTheFirstAcrossAWrap() = runComposeUiTest {
        setOverview(PadsFixtures.pattern(0, 4, 8, 12), clipBars = 4)
        frameAt(spanLast)
        val last = markAt()
        assertTrue(last != null && abs(last - 15.5f / 16) < 0.5f / 16, "the mark is not over the span's last step: $last")
        frameAt(spanStart)
        val first = markAt()
        assertTrue(first != null && abs(first - 0.5f / 16) < 0.5f / 16, "after the wrap the mark is not over the span's first step: $first")
    }
}
