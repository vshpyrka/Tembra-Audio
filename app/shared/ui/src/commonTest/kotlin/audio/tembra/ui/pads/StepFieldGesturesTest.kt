package audio.tembra.ui.pads

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.assertNull
import kotlinx.collections.immutable.toImmutableList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The step field's pointer rules without a screen (feature 014, T048, T098; contracts/pads-ui.md §6.2, §6.3; spec
 * FR-037 to FR-039, FR-042): presses, moves and lifts given to [StepFieldGestures] by hand over a field of two sounds,
 * sixteen steps to a line, each step 40 units wide and high with no gaps. They hold on every platform what a device's
 * test input cannot always send: a pointer the system takes away, a finger that stays inside the slop, a touch that
 * scrolls, a press that is held.
 */
class StepFieldGesturesTest {

    private data class Painted(val sound: DrumSound, val step: Int, val level: HitLevel?, val audition: Boolean)

    private val grid = StepGrid.of(TimeSignature.FourFour)
    private var pattern = Pattern.empty()
    private val taps = mutableListOf<Pair<DrumSound, Int>>()
    private val painted = mutableListOf<Painted>()
    private var paintStarts = 0
    private var paintEnds = 0
    private var ticks = 0

    private val state = StepFieldState().apply {
        geometry = StepFieldGeometry(rows = 2, stepsPerBar = 16, stepsPerBeat = 4, columns = 16, width = 16 * SIZE, height = 2 * SIZE, gap = 0f, beatGap = 0f, lineGap = 0f)
    }
    private val haptics = StepHaptics(
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                ticks++
            }
        },
    )
    private val gestures = StepFieldGestures(state, haptics).apply {
        rows = listOf(DrumSound.Kick, DrumSound.Snare).map { SoundUi(it, gainDb = 0f, muted = false, soloed = false, audible = true) }.toImmutableList()
        callbacks = PadsCallbacks(
            onStepTap = { sound, step ->
                taps += sound to step
                // What the view model does for a tap in the field's mode.
                val hit = pattern[StepAddress(sound, 0, step)]
                when (mode) {
                    PadsMode.Steps -> set(sound, step, if (hit == null) HitLevel.Normal else null)
                    PadsMode.Level -> if (hit != null) set(sound, step, hit.next())
                }
            },
            onPaintStart = { paintStarts++ },
            onPaint = { sound, step, level, audition ->
                painted += Painted(sound, step, level, audition)
                set(sound, step, level)
            },
            onPaintEnd = { paintEnds++ },
        )
        paintAnyDirection = false
    }

    /** False for a session that has not answered yet: the pattern stays as it is whatever is asked. */
    private var answers = true

    /** The session's answer: the pattern changes and the field is given its steps again, as a recomposition gives them. */
    private fun set(sound: DrumSound, step: Int, level: HitLevel?) {
        if (!answers) return
        val address = StepAddress(sound, 0, step)
        pattern = if (level != null) pattern.with(address, level) else pattern.without(address)
        show()
    }

    private fun show() {
        val steps = BarSteps.of(pattern, 0, grid)
        state.accept(steps)
        gestures.steps = steps
    }

    private fun x(step: Int) = step * SIZE + SIZE / 2
    private fun y(row: Int) = row * SIZE + SIZE / 2
    private fun hits(sound: DrumSound = DrumSound.Kick) = pattern.hits.keys.filter { it.sound == sound }.map { it.step }.toSet()

    @Test
    fun aPressAndALiftOnOneStepIsATapThatTicksOnceForATouch() {
        gestures.press(1, x(3), y(0), touch = true)
        assertTrue(taps.isEmpty(), "the tap acts on the lift, when it is known not to be a paint or a scroll")
        assertTrue(gestures.release(1, x(3), y(0), cancelled = false))
        assertEquals(listOf(DrumSound.Kick to 3), taps)
        assertEquals(1, ticks)
        gestures.press(1, x(3), y(0), touch = false)
        assertTrue(gestures.release(1, x(3), y(0), cancelled = false))
        assertEquals(setOf<Int>(), hits(), "the second tap removed the hit")
        assertEquals(1, ticks, "a mouse ticked")
    }

    @Test
    fun aFingerThatStaysInsideTheSlopStillTaps() {
        gestures.press(1, x(3), y(0), touch = true)
        assertFalse(gestures.move(1, x(3) + SLOP - 1, y(0), SLOP))
        assertTrue(gestures.release(1, x(3) + SLOP - 1, y(0), cancelled = false))
        assertEquals(listOf(DrumSound.Kick to 3), taps)
        assertEquals(0, paintStarts)
    }

    @Test
    fun aLiftOnAnotherStepThanThePressIsNothing() {
        gestures.press(1, x(3), y(0), touch = true)
        assertFalse(gestures.release(1, x(9), y(1), cancelled = false))
        assertTrue(taps.isEmpty() && painted.isEmpty())
    }

    @Test
    fun aPressTheSystemTakesAwayIsNotATap() {
        gestures.press(1, x(3), y(0), touch = true)
        assertFalse(gestures.release(1, x(3), y(0), cancelled = true))
        assertTrue(taps.isEmpty() && painted.isEmpty() && pattern.hits.isEmpty())
        assertEquals(0, ticks)
    }

    @Test
    fun aPaintTheSystemTakesAwayEndsAsALiftDoesAndKeepsWhatItChanged() {
        gestures.press(1, x(4), y(0), touch = true)
        assertTrue(gestures.move(1, x(5), y(0), SLOP))
        assertEquals(1 to 0, paintStarts to paintEnds)
        assertFalse(gestures.release(1, x(5), y(0), cancelled = true))
        assertEquals(1 to 1, paintStarts to paintEnds)
        assertEquals(setOf(4, 5), hits())
        assertTrue(taps.isEmpty())
    }

    @Test
    fun ofTwoPaintsTheGroupEndsWhenTheLastPointerIsGoneHoweverItGoes() {
        gestures.press(1, x(0), y(0), touch = true)
        gestures.move(1, x(1), y(0), SLOP)
        gestures.press(2, x(8), y(1), touch = true)
        gestures.move(2, x(9), y(1), SLOP)
        assertEquals(1, paintStarts, "the second paint opened a group of its own")
        gestures.release(1, x(1), y(0), cancelled = true)
        assertEquals(0, paintEnds, "the group ended while a finger still painted")
        gestures.release(2, x(9), y(1), cancelled = false)
        assertEquals(1, paintEnds)
        assertEquals(setOf(0, 1), hits(DrumSound.Kick))
        assertEquals(setOf(8, 9), hits(DrumSound.Snare))
    }

    @Test
    fun aTapMadeWhileAnotherFingerPaintsIsAStepOfThatPaint() {
        gestures.press(1, x(0), y(0), touch = true)
        gestures.move(1, x(1), y(0), SLOP)
        gestures.press(2, x(12), y(1), touch = true)
        assertTrue(gestures.release(2, x(12), y(1), cancelled = false))
        assertTrue(taps.isEmpty(), "the tap would be an undo step of its own")
        assertEquals(Painted(DrumSound.Snare, 12, HitLevel.Normal, true), painted.last())
        gestures.release(1, x(1), y(0), cancelled = false)
        assertEquals(1 to 1, paintStarts to paintEnds)
    }

    @Test
    fun aPaintAddsOnEmptyStepsOnlyAndIsHeardOnce() {
        pattern = Pattern.empty().with(StepAddress(DrumSound.Kick, 0, 2), HitLevel.Accent)
        show()
        gestures.press(1, x(0), y(0), touch = true)
        gestures.move(1, x(3), y(0), SLOP)
        gestures.release(1, x(3), y(0), cancelled = false)
        assertEquals(
            listOf(Painted(DrumSound.Kick, 0, HitLevel.Normal, true), Painted(DrumSound.Kick, 1, HitLevel.Normal, false), Painted(DrumSound.Kick, 3, HitLevel.Normal, false)),
            painted,
        )
        assertEquals(HitLevel.Accent, pattern[StepAddress(DrumSound.Kick, 0, 2)], "the paint changed a hit that was there")
        assertEquals(3, ticks, "one tick for each step the touch changed")
    }

    @Test
    fun aPaintFromAHitRemovesHitsAndIsNeverHeard() {
        pattern = listOf(4, 5, 7).fold(Pattern.empty()) { all, step -> all.with(StepAddress(DrumSound.Kick, 0, step), HitLevel.Normal) }
        show()
        gestures.press(1, x(4), y(0), touch = true)
        gestures.move(1, x(7), y(0), SLOP)
        gestures.release(1, x(7), y(0), cancelled = false)
        assertEquals(listOf(Painted(DrumSound.Kick, 4, null, false), Painted(DrumSound.Kick, 5, null, false), Painted(DrumSound.Kick, 7, null, false)), painted)
        assertTrue(pattern.hits.isEmpty())
    }

    @Test
    fun aPaintStaysInTheRowItBeganIn() {
        gestures.press(1, x(0), y(0), touch = true)
        gestures.move(1, x(1), y(0), SLOP)
        gestures.move(1, x(2), y(1), SLOP)
        gestures.release(1, x(2), y(1), cancelled = false)
        assertEquals(setOf(0, 1, 2), hits(DrumSound.Kick))
        assertEquals(setOf<Int>(), hits(DrumSound.Snare))
    }

    @Test
    fun aTouchThatMovesAcrossTheRowsFirstIsLeftToTheScroll() {
        gestures.press(1, x(3), y(0), touch = true)
        assertFalse(gestures.move(1, x(3) + 2, y(0) + 3 * SLOP, SLOP), "the field kept a move that scrolls the rows")
        assertFalse(gestures.move(1, x(6), y(0) + 3 * SLOP, SLOP), "once left to the scroll, the pointer paints no more")
        assertFalse(gestures.release(1, x(6), y(0), cancelled = false))
        assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0)
    }

    @Test
    fun whereEveryLineIsTheSameSoundATouchPaintsInAnyDirection() {
        gestures.paintAnyDirection = true
        gestures.press(1, x(3), y(0), touch = true)
        assertTrue(gestures.move(1, x(3) + 2, y(0) + 3 * SLOP, SLOP))
        assertEquals(1, paintStarts)
        gestures.release(1, x(3) + 2, y(0) + 3 * SLOP, cancelled = false)
        assertEquals(setOf(3), hits())
    }

    @Test
    fun aMousePaintsFromItsFirstMoveAndNeverTicks() {
        gestures.press(1, x(0), y(0), touch = false)
        assertTrue(gestures.move(1, x(0) + 1, y(0), SLOP))
        gestures.move(1, x(2), y(0), SLOP)
        gestures.release(1, x(2), y(0), cancelled = false)
        assertEquals(setOf(0, 1, 2), hits())
        assertEquals(0, ticks)
    }

    @Test
    fun aFieldThatIsNotEditableTakesNothing() {
        gestures.editable = false
        gestures.press(1, x(3), y(0), touch = true)
        assertFalse(gestures.move(1, x(5), y(0), SLOP))
        assertFalse(gestures.release(1, x(5), y(0), cancelled = false))
        assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0)
    }

    @Test
    fun aFieldThatLeavesTheScreenEndsThePaintUnderWay() {
        gestures.press(1, x(0), y(0), touch = true)
        gestures.move(1, x(1), y(0), SLOP)
        gestures.dispose()
        assertEquals(1 to 1, paintStarts to paintEnds)
        gestures.dispose()
        assertEquals(1, paintEnds, "the group was ended twice")
    }

    // --- The Level mode and the level menu (contracts/pads-ui.md §6.2; spec FR-039) ------------------------------------

    private fun hit(step: Int, level: HitLevel = HitLevel.Normal, sound: DrumSound = DrumSound.Kick) {
        pattern = pattern.with(StepAddress(sound, 0, step), level)
        show()
    }

    private fun tap(step: Int, touch: Boolean = true): Boolean {
        gestures.press(1, x(step), y(0), touch)
        return gestures.release(1, x(step), y(0), cancelled = false)
    }

    @Test
    fun inTheLevelModeATapOnAHitShowsItsNextLevelAtOnceAndAsksOnce() {
        hit(3)
        gestures.mode = PadsMode.Level
        answers = false
        assertTrue(tap(3))
        assertEquals(listOf(DrumSound.Kick to 3), taps)
        assertEquals(HitLevel.Accent.code, state.code(gestures.steps, DrumSound.Kick, 3), "the next level is not shown before the session answers")
        assertEquals(1, ticks)
        // With the session's answers the levels go round: Normal, Accent, Soft, Normal.
        answers = true
        state.forget()
        assertTrue(tap(3))
        assertEquals(HitLevel.Accent, pattern[StepAddress(DrumSound.Kick, 0, 3)])
        assertTrue(tap(3))
        assertEquals(HitLevel.Soft, pattern[StepAddress(DrumSound.Kick, 0, 3)])
        assertTrue(tap(3))
        assertEquals(HitLevel.Normal, pattern[StepAddress(DrumSound.Kick, 0, 3)])
        assertTrue(painted.isEmpty() && paintStarts == 0, "a tap in the Level mode painted")
    }

    @Test
    fun inTheLevelModeATapOnAnEmptyStepIsNothing() {
        hit(3)
        gestures.mode = PadsMode.Level
        assertFalse(tap(4))
        assertFalse(tap(4, touch = false))
        assertTrue(taps.isEmpty() && painted.isEmpty())
        assertEquals(0, ticks)
        assertEquals(0, state.code(gestures.steps, DrumSound.Kick, 4), "the empty step shows a hit")
    }

    @Test
    fun inTheLevelModeADragChangesNothingAndIsLeftToWhateverScrolls() {
        hit(3)
        gestures.mode = PadsMode.Level
        // Along the row from a hit, and from an empty step: no paint, and the move is not the field's.
        for (from in listOf(3, 6)) {
            gestures.press(1, x(from), y(0), touch = true)
            assertFalse(gestures.move(1, x(from + 2), y(0), SLOP), "a drag in the Level mode was kept by the field")
            assertFalse(gestures.release(1, x(from + 2), y(0), cancelled = false))
        }
        // Back on the step it pressed after leaving the slop: still no tap, the press was a drag.
        gestures.press(1, x(3), y(0), touch = true)
        gestures.move(1, x(3) + 2 * SLOP, y(0), SLOP)
        assertFalse(gestures.release(1, x(3), y(0), cancelled = false))
        // A mouse with the button down likewise.
        gestures.press(1, x(3), y(0), touch = false)
        assertFalse(gestures.move(1, x(5), y(0), SLOP))
        assertFalse(gestures.release(1, x(5), y(0), cancelled = false))
        assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0 && paintEnds == 0)
        assertEquals(HitLevel.Normal, pattern[StepAddress(DrumSound.Kick, 0, 3)])
        assertEquals(0, ticks)
    }

    @Test
    fun inTheLevelModeAMouseThatTremblesInsideTheSlopStillClicks() {
        hit(3)
        gestures.mode = PadsMode.Level
        gestures.press(1, x(3), y(0), touch = false)
        assertFalse(gestures.move(1, x(3) + 1, y(0), SLOP))
        assertTrue(gestures.release(1, x(3) + 1, y(0), cancelled = false))
        assertEquals(HitLevel.Accent, pattern[StepAddress(DrumSound.Kick, 0, 3)])
    }

    @Test
    fun aPressHeldOnAHitAsksForTheLevelMenuInBothModesAndIsThenNeitherATapNorAPaint() {
        for (mode in PadsMode.entries) {
            pattern = Pattern.empty()
            hit(3, HitLevel.Soft, DrumSound.Snare)
            taps.clear()
            gestures.mode = mode
            gestures.press(1, x(3) + 4, y(1) - 2, touch = true)
            assertEquals(StepMenuTarget(DrumSound.Snare, 3, x(3) + 4, y(1) - 2, touch = true), gestures.held(1), "in $mode")
            assertNull(gestures.held(1), "the menu is asked for once")
            assertFalse(gestures.move(1, x(6), y(1), SLOP), "the held press went on to paint in $mode")
            assertFalse(gestures.release(1, x(3), y(1), cancelled = false), "the held press ended as a tap in $mode")
            assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0)
            assertEquals(HitLevel.Soft, pattern[StepAddress(DrumSound.Snare, 0, 3)])
        }
        assertEquals(0, ticks, "opening the menu changes no step")
    }

    @Test
    fun aPressHeldAsksForNoMenuOnAnEmptyStepOnceItMovedOrWhenTheFieldTakesNoEdit() {
        hit(3)
        // An empty step: held as long as it may be, it stays a tap.
        gestures.press(1, x(5), y(0), touch = true)
        assertNull(gestures.held(1))
        assertTrue(gestures.release(1, x(5), y(0), cancelled = false))
        assertEquals(setOf(3, 5), hits())
        // A paint under way.
        gestures.press(1, x(3), y(0), touch = true)
        gestures.move(1, x(4), y(0), SLOP)
        assertNull(gestures.held(1))
        gestures.release(1, x(4), y(0), cancelled = false)
        // A touch that scrolls the rows.
        hit(8)
        gestures.press(1, x(8), y(0), touch = true)
        gestures.move(1, x(8), y(0) + 3 * SLOP, SLOP)
        assertNull(gestures.held(1))
        gestures.release(1, x(8), y(0) + 3 * SLOP, cancelled = false)
        // A pointer that is gone, and one that was never there.
        assertNull(gestures.held(1))
        assertNull(gestures.held(7))
        // A field that takes no edit.
        gestures.editable = false
        gestures.press(1, x(8), y(0), touch = true)
        assertNull(gestures.held(1))
    }

    @Test
    fun aSecondaryClickOnAHitAsksForTheLevelMenuAtThePointer() {
        hit(3, HitLevel.Accent)
        assertEquals(StepMenuTarget(DrumSound.Kick, 3, x(3) - 6, y(0) + 5, touch = false), gestures.secondary(x(3) - 6, y(0) + 5))
        assertNull(gestures.secondary(x(4), y(0)), "an empty step has no level to choose")
        assertNull(gestures.secondary(x(3), y(1)), "another sound's step at the same place in the bar")
        assertNull(gestures.secondary(-5f, y(0)), "outside the field")
        gestures.mode = PadsMode.Level
        assertEquals(DrumSound.Kick to 3, gestures.secondary(x(3), y(0))?.let { it.sound to it.step })
        gestures.editable = false
        assertNull(gestures.secondary(x(3), y(0)))
        assertTrue(taps.isEmpty() && painted.isEmpty())
        assertEquals(0, ticks)
    }

    @Test
    fun theOverlayOfAStepWhoseHitTheSessionAlreadyChangedCountsFromWhatIsShown() {
        // Two quick taps in the Level mode before any answer: the second counts on from the level the first showed.
        hit(3)
        gestures.mode = PadsMode.Level
        answers = false
        tap(3)
        tap(3)
        assertEquals(HitLevel.Soft.code, state.code(gestures.steps, DrumSound.Kick, 3))
        assertEquals(2, taps.size)
    }

    private companion object {
        const val SIZE = 40f
        const val SLOP = 8f
    }
}
