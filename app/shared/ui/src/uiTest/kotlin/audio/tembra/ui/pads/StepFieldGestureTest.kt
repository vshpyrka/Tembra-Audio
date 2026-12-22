package audio.tembra.ui.pads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.ui.designsystem.MenuLimitsProbe
import audio.tembra.ui.designsystem.assertMenuAtPointer
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.onScreen
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toImmutableList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a pointer does on the step field in its two modes (feature 014, T048, T098; contracts/pads-ui.md §6.2; spec
 * FR-037 to FR-040): the field alone, rendered from a pattern the test holds, with callbacks that record what was asked and,
 * unless [answers] is off, change the pattern as the session would.
 */
@OptIn(ExperimentalTestApi::class)
class StepFieldGestureTest {

    private data class Painted(val sound: DrumSound, val step: Int, val level: HitLevel?, val audition: Boolean)

    private var pattern by mutableStateOf(Pattern.empty())
    private var mode by mutableStateOf(PadsMode.Steps)
    private var bar by mutableStateOf(0)
    private var editable by mutableStateOf(true)
    private val probe = MenuLimitsProbe()

    /** False for a session that refuses: the pattern stays as it is whatever is asked. */
    private var answers = true
    private val taps = mutableListOf<Pair<DrumSound, Int>>()
    private val painted = mutableListOf<Painted>()
    private val levels = mutableListOf<Triple<DrumSound, Int, HitLevel?>>()
    private var paintStarts = 0
    private var paintEnds = 0
    private var hit = Color.Unspecified

    private fun set(sound: DrumSound, step: Int, level: HitLevel?) {
        if (!answers) return
        val address = StepAddress(sound, 0, step)
        pattern = if (level != null) pattern.with(address, level) else pattern.without(address)
    }

    private val callbacks = PadsCallbacks(
        onStepTap = { sound, step ->
            taps += sound to step
            // What the view model does for a tap in the mode.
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
        onStepLevel = { sound, step, level -> levels += Triple(sound, step, level) },
    )

    /** The field over [rows] with four steps to a line, at the window's top left so that no device's window cuts it. */
    private fun ComposeUiTest.setField(rows: List<DrumSound> = listOf(DrumSound.Kick), editable: Boolean = true, height: Dp = 220.dp) {
        this@StepFieldGestureTest.editable = editable
        setContent {
            TembraTheme {
                hit = TembraTheme.daw.winePadActive
                val shown = remember(rows) { PadsFixtures.sounds().filter { it.sound in rows }.toImmutableList() }
                Box(Modifier.fillMaxSize().background(TembraTheme.daw.canvasLevel0).testTag(WINDOW)) {
                    probe.Menu()
                    StepField(
                        steps = BarSteps.of(pattern, bar, PadsFixtures.grid),
                        rows = shown,
                        grid = PadsFixtures.grid,
                        columns = 4,
                        bar = bar,
                        bars = pattern.bars,
                        timing = PadsFixtures.timing(pattern),
                        playing = false,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        callbacks = callbacks,
                        modifier = Modifier.size(320.dp, height),
                        editable = this@StepFieldGestureTest.editable,
                        mode = mode,
                    )
                }
            }
        }
    }

    private fun kick(step: Int) = PadsTestTags.step(DrumSound.Kick, step)

    /** True when [step] is drawn with a hit: the hit's colour in the lower part of the step, which every level fills. */
    private fun ComposeUiTest.drawsHit(step: Int): Boolean = colorIn(onRoot().captureToImage(), kick(step), fx = 0.5f, fy = 0.82f).distanceTo(hit) < 0.1f

    // --- A tap ---------------------------------------------------------------------------------------------------------

    @Test
    fun aTapOnAnEmptyStepAsksForItOnceAndShowsTheHitInItsOwnFrame() = runComposeUiTest {
        answers = false // the hit on screen is then the field's own, drawn before any state came back
        setField()
        mainClock.autoAdvance = false
        assertFalse(drawsHit(5))
        onNodeWithTag(kick(5)).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(DrumSound.Kick to 5), taps, "one tap is one request: the step has no pointer input of its own")
        assertTrue(painted.isEmpty() && paintStarts == 0 && paintEnds == 0, "a tap is not a paint")
        assertTrue(drawsHit(5), "the hit is not drawn in the frame after the tap")
        assertFalse(drawsHit(4) || drawsHit(6), "a neighbouring step changed")
    }

    @Test
    fun whatTheSessionDoesNotAnswerIsShownNoLonger() = runComposeUiTest {
        answers = false
        setField()
        mainClock.autoAdvance = false
        onNodeWithTag(kick(5)).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertTrue(drawsHit(5))
        mainClock.advanceTimeBy(700)
        mainClock.autoAdvance = true
        waitUntil("the refused hit to leave the step", 5_000) { !drawsHit(5) }
    }

    @Test
    fun aTapOnAHitAsksToRemoveItAndTheStepIsEmptyAtOnce() = runComposeUiTest {
        pattern = PadsFixtures.pattern(0, 5)
        answers = false
        setField()
        mainClock.autoAdvance = false
        assertTrue(drawsHit(5))
        onNodeWithTag(kick(5)).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(DrumSound.Kick to 5), taps)
        assertFalse(drawsHit(5), "the hit is still drawn in the frame after the tap")
        assertTrue(drawsHit(0), "another hit left with it")
    }

    @Test
    fun twoFingersOnTwoStepsBothAct() = runComposeUiTest {
        setField()
        val first = stepCentre(2)
        val second = stepCentre(9)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(0, first)
            down(1, second)
            up(0)
            up(1)
        }
        assertEquals(listOf(DrumSound.Kick to 2, DrumSound.Kick to 9), taps)
        assertEquals(setOf(2, 9), pattern.hits.keys.map { it.step }.toSet())
    }

    @Test
    fun aFieldThatIsNotEditableTakesNoTap() = runComposeUiTest {
        setField(editable = false)
        onNodeWithTag(kick(5)).performTouchInput { click() }
        assertTrue(taps.isEmpty() && painted.isEmpty())
        onNodeWithTag(kick(5)).assertIsNotEnabled()
    }

    // --- A paint -------------------------------------------------------------------------------------------------------

    @Test
    fun aDragFromAnEmptyStepPaintsNormalHitsAlongTheRowAsOneGroup() = runComposeUiTest {
        pattern = PadsFixtures.pattern(2)
        setField()
        val centres = (0..3).map { stepCentre(it) }
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centres[0])
            for (step in 1..3) moveTo(centres[step])
            up()
        }
        assertEquals(1, paintStarts)
        assertEquals(1, paintEnds)
        assertTrue(taps.isEmpty(), "a paint is not a tap")
        // Step 2 held a hit already, so the paint, which adds, passes over it; only the first added step is heard.
        assertEquals(
            listOf(Painted(DrumSound.Kick, 0, HitLevel.Normal, true), Painted(DrumSound.Kick, 1, HitLevel.Normal, false), Painted(DrumSound.Kick, 3, HitLevel.Normal, false)),
            painted,
        )
        assertEquals(setOf(0, 1, 2, 3), pattern.hits.keys.map { it.step }.toSet())
    }

    @Test
    fun aDragFromAHitRemovesHitsAndPassesOverEmptySteps() = runComposeUiTest {
        pattern = PadsFixtures.pattern(4, 5, 7)
        setField()
        val centres = (4..7).map { stepCentre(it) }
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centres[0])
            for (index in 1..3) moveTo(centres[index])
            up()
        }
        assertEquals(listOf(Painted(DrumSound.Kick, 4, null, false), Painted(DrumSound.Kick, 5, null, false), Painted(DrumSound.Kick, 7, null, false)), painted)
        assertTrue(pattern.hits.isEmpty())
        assertEquals(1 to 1, paintStarts to paintEnds)
    }

    @Test
    fun aFastDragAlongALineReachesTheStepsItPassedOver() = runComposeUiTest {
        setField()
        val from = stepCentre(8)
        val to = stepCentre(11)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(from)
            moveTo(to)
            up()
        }
        assertEquals(listOf(8, 9, 10, 11), painted.map { it.step })
    }

    @Test
    fun aPaintNeverChangesAnotherRow() = runComposeUiTest {
        pattern = PadsFixtures.pattern(1, sound = DrumSound.Snare)
        setField(rows = listOf(DrumSound.Kick, DrumSound.Snare), height = 300.dp)
        val from = stepCentre(0)
        val across = stepCentre(1, DrumSound.Snare)
        val further = stepCentre(2, DrumSound.Snare)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(from)
            moveTo(across)
            moveTo(further)
            up()
        }
        assertTrue(painted.isNotEmpty() && painted.all { it.sound == DrumSound.Kick }, "the paint left its row: $painted")
        assertEquals(mapOf(StepAddress(DrumSound.Snare, 0, 1) to HitLevel.Normal), pattern.hits.filterKeys { it.sound == DrumSound.Snare })
    }

    @Test
    fun twoPaintsUnderWayAreOneGroupAndATapMeanwhileJoinsIt() = runComposeUiTest {
        setField()
        val first = listOf(stepCentre(0), stepCentre(1))
        val second = listOf(stepCentre(8), stepCentre(9))
        val tapped = stepCentre(14)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(0, first[0])
            moveTo(0, first[1])
            down(1, second[0])
            moveTo(1, second[1])
            down(2, tapped)
            up(2)
            up(0)
        }
        assertEquals(1, paintStarts, "the second paint opened a group of its own")
        assertEquals(0, paintEnds, "the group ended while a finger still painted")
        assertTrue(taps.isEmpty(), "the tap made during a paint must be a step of that paint (one undo step)")
        assertEquals(Painted(DrumSound.Kick, 14, HitLevel.Normal, true), painted.last())
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput { up(1) }
        assertEquals(1 to 1, paintStarts to paintEnds)
        assertEquals(setOf(0, 1, 8, 9, 14), pattern.hits.keys.map { it.step }.toSet())
    }

    @Test
    fun aPaintTheSystemTakesAwayEndsAsALiftDoesAndKeepsWhatItChanged() = runComposeUiTest {
        if (!testInputCancelsPointers) return@runComposeUiTest // held by StepFieldGesturesTest on this lane
        setField()
        val centres = listOf(stepCentre(4), stepCentre(5))
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centres[0])
            moveTo(centres[1])
            cancel()
        }
        assertEquals(1 to 1, paintStarts to paintEnds)
        assertEquals(setOf(4, 5), pattern.hits.keys.map { it.step }.toSet())
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aPressTheSystemTakesAwayIsNotATap() = runComposeUiTest {
        if (!testInputCancelsPointers) return@runComposeUiTest // held by StepFieldGesturesTest on this lane
        setField()
        val centre = stepCentre(4)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centre)
            cancel()
        }
        assertTrue(taps.isEmpty() && painted.isEmpty() && pattern.hits.isEmpty())
    }

    @Test
    fun aMousePaintsFromItsFirstMoveAndClicksAsATap() = runComposeUiTest {
        setField()
        val centres = (0..2).map { stepCentre(it) }
        val clicked = stepCentre(12)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(centres[0])
            press()
            moveTo(centres[1])
            moveTo(centres[2])
            release()
            moveTo(clicked)
            press()
            release()
        }
        assertEquals(listOf(0, 1, 2), painted.map { it.step })
        assertEquals(1 to 1, paintStarts to paintEnds)
        assertEquals(listOf(DrumSound.Kick to 12), taps)
    }

    // --- Size and semantics --------------------------------------------------------------------------------------------

    @Test
    fun everyStepIsAtLeast44dpAndIsASwitchNamedByItsSoundAndNumber() = runComposeUiTest {
        pattern = PadsFixtures.pattern(4)
        setField()
        for (step in 0 until 16) {
            onNodeWithTag(kick(step)).assertExists().assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
                .assertContentDescriptionEquals("Kick, step ${step + 1} of 16")
        }
        onNodeWithTag(kick(4))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on, Normal"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        onNodeWithTag(kick(5))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "off"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
    }

    @Test
    fun aStepsActionsReachTheSameIntentsWithoutAPointer() = runComposeUiTest {
        setField()
        onNodeWithTag(kick(6)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DrumSound.Kick to 6), taps)
        val actions = onNodeWithTag(kick(7)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Soft", "Normal", "Accent", "Remove"), actions.map { it.label })
        runOnIdle { actions.forEach { assertTrue(it.action(), "the action ${it.label} was not handled") } }
        assertEquals(
            listOf<Triple<DrumSound, Int, HitLevel?>>(
                Triple(DrumSound.Kick, 7, HitLevel.Soft),
                Triple(DrumSound.Kick, 7, HitLevel.Normal),
                Triple(DrumSound.Kick, 7, HitLevel.Accent),
                Triple(DrumSound.Kick, 7, null),
            ),
            levels,
        )
    }

    @Test
    fun theFirstStepOfEveryBeatIsNumbered() = runComposeUiTest {
        setField()
        val pixels = onRoot().captureToImage().toPixelMap()
        val inset = with(density) { 6.dp.roundToPx() }
        val reach = with(density) { 12.dp.roundToPx() }

        /** How far the pixels where a step's number is drawn are from the step's ground: 0 without a number. */
        fun inked(step: Int): Float {
            val bounds = boundsOf(kick(step))
            val ground = pixels[bounds.center.x.roundToInt(), bounds.center.y.roundToInt()]
            var most = 0f
            for (y in 0..reach) {
                for (x in 0..reach) {
                    most = maxOf(most, pixels[bounds.left.roundToInt() + inset + x, bounds.top.roundToInt() + inset + y].distanceTo(ground))
                }
            }
            return most
        }
        for (step in 0 until 16) {
            if (step % 4 == 0) assertTrue(inked(step) > 0.15f, "step ${step + 1} begins a beat and has no number") else assertTrue(inked(step) < 0.03f, "step ${step + 1} is numbered")
        }
    }

    // --- The Level mode and the level menu (contracts/pads-ui.md §6.2; spec FR-039, FR-040) ----------------------------

    /** How much of [step] a hit fills, from its foot: 0 for none, then the level's code (Soft 1, Normal 2, Accent 3). */
    private fun ComposeUiTest.filledThirds(step: Int): Int {
        val image = onRoot().captureToImage()
        // The middle of each third of the step, from the foot up; the Accent's mark lies in the top third's upper edge.
        return listOf(0.84f, 0.5f, 0.2f).count { fy -> colorIn(image, kick(step), fx = 0.2f, fy = fy).distanceTo(hit) < 0.1f }
    }

    @Test
    fun theThreeLevelsAreDrawnAsAThirdTwoThirdsAndTheWholeStep() = runComposeUiTest {
        pattern = Pattern.empty()
            .with(StepAddress(DrumSound.Kick, 0, 1), HitLevel.Soft)
            .with(StepAddress(DrumSound.Kick, 0, 2), HitLevel.Normal)
            .with(StepAddress(DrumSound.Kick, 0, 3), HitLevel.Accent)
        setField()
        assertEquals(listOf(0, 1, 2, 3), (0..3).map { filledThirds(it) }, "an empty step, Soft, Normal and Accent")
        // The Accent alone carries its mark: not the hit's colour, at the step's top, in the middle.
        val image = onRoot().captureToImage()
        val markY = 8.5f * density.density
        assertTrue(colorIn(image, kick(3), fx = 0.5f, fy = 0f, dy = markY, radius = 0).distanceTo(hit) > 0.1f, "the Accent has no mark of its own")
        assertTrue(colorIn(image, kick(3), fx = 0.2f, fy = 0f, dy = markY, radius = 0).distanceTo(hit) < 0.1f, "the mark is as wide as the step")
    }

    @Test
    fun inTheLevelModeATapOnAHitStepsItsLevelAndDrawsItInTheSameFrame() = runComposeUiTest {
        pattern = PadsFixtures.pattern(5)
        mode = PadsMode.Level
        answers = false // the level on screen is then the field's own, drawn before any state came back
        setField()
        mainClock.autoAdvance = false
        assertEquals(2, filledThirds(5))
        onNodeWithTag(kick(5)).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(DrumSound.Kick to 5), taps, "one tap is one request")
        assertEquals(3, filledThirds(5), "the Accent is not drawn in the frame after the tap")
        assertTrue(painted.isEmpty() && paintStarts == 0)
    }

    @Test
    fun inTheLevelModeTheLevelsGoRoundAsTheSessionAnswers() = runComposeUiTest {
        pattern = PadsFixtures.pattern(5)
        mode = PadsMode.Level
        setField()
        for (expected in listOf(HitLevel.Accent, HitLevel.Soft, HitLevel.Normal)) {
            onNodeWithTag(kick(5)).performTouchInput { click() }
            waitForIdle()
            assertEquals(expected, pattern[StepAddress(DrumSound.Kick, 0, 5)])
            assertEquals(expected.code, filledThirds(5))
        }
        onNodeWithTag(kick(5)).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on, Normal"))
    }

    @Test
    fun inTheLevelModeATapOnAnEmptyStepAndADragChangeNothing() = runComposeUiTest {
        pattern = PadsFixtures.pattern(1)
        mode = PadsMode.Level
        setField()
        onNodeWithTag(kick(6)).performTouchInput { click() }
        val centres = (0..3).map { stepCentre(it) }
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centres[0])
            for (step in 1..3) moveTo(centres[step])
            up()
        }
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(centres[1])
            press()
            moveTo(centres[3])
            release()
        }
        waitForIdle()
        assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0 && paintEnds == 0 && levels.isEmpty())
        assertEquals(mapOf(StepAddress(DrumSound.Kick, 0, 1) to HitLevel.Normal), pattern.hits)
        assertEquals(listOf(0, 2, 0, 0), (0..3).map { filledThirds(it) })
    }

    private val levelMenu = "pads.step.menu"

    /**
     * The level menu with a corner at [local], a place inside the node tagged [item], within 2 dp, and inside [limits],
     * where a list may lie in the window ([MenuLimitsProbe]): the rule of a menu opened at a pointer (feature 011, spec
     * FR-012). A pointer nearer the window's top than a list may come (Material's margin on a phone's window) has the
     * list resting against that limit.
     */
    private fun ComposeUiTest.assertLevelMenuAt(item: String, local: Offset, limits: Rect, where: String) {
        waitForIdle()
        val pointer = onNodeWithTag(item).fetchSemanticsNode().positionOnScreen + local
        val list = onNodeWithTag(levelMenu).fetchSemanticsNode().onScreen()
        assertMenuAtPointer(list, pointer, limits, MENU_TOLERANCE * density.density, where)
    }

    private fun ComposeUiTest.assertLevelMenu(current: HitLevel) {
        onNodeWithTag(levelMenu).assertExists()
        for ((entry, level, text) in listOf(Triple("soft", HitLevel.Soft, "Soft"), Triple("normal", HitLevel.Normal, "Normal"), Triple("accent", HitLevel.Accent, "Accent"))) {
            val row = onNodeWithTag(PadsTestTags.stepMenuEntry(entry)).assertTextEquals(text)
            if (level == current) row.assertIsSelected() else row.assertIsNotSelected()
        }
        onNodeWithTag(PadsTestTags.stepMenuEntry("remove")).assertTextEquals("Remove")
    }

    @Test
    fun aLongPressOnAHitOpensTheLevelMenuAtTheStepInBothModes() = runComposeUiTest {
        pattern = PadsFixtures.pattern(5, level = HitLevel.Soft)
        setField()
        val limits = probe.measure(this, WINDOW)
        for (inMode in PadsMode.entries) {
            mode = inMode
            waitForIdle()
            val step = boundsOf(kick(5))
            onNodeWithTag(kick(5)).performTouchInput { longClick() }
            waitForIdle()
            assertLevelMenu(current = HitLevel.Soft)
            // At the step: a corner of the list lies where the finger is, the step's middle.
            assertLevelMenuAt(kick(5), Offset(step.width / 2, step.height / 2), limits, "after a long press in $inMode")
            assertTrue(taps.isEmpty() && painted.isEmpty() && paintStarts == 0, "the long press was read as a tap or a paint in $inMode")
            onNodeWithTag(PadsTestTags.stepMenuEntry("accent")).performClick()
            waitForIdle()
            onNodeWithTag(levelMenu).assertDoesNotExist()
            assertEquals(Triple<DrumSound, Int, HitLevel?>(DrumSound.Kick, 5, HitLevel.Accent), levels.last(), "in $inMode")
            // Back to Soft for the other mode.
            pattern = PadsFixtures.pattern(5, level = HitLevel.Soft)
        }
        assertEquals(2, levels.size)
    }

    @Test
    fun theLevelMenusRemoveAsksForNoHitAndAMenuWhoseHitGoesClosesWithNothingChosen() = runComposeUiTest {
        pattern = PadsFixtures.pattern(5)
        setField()
        onNodeWithTag(kick(5)).performTouchInput { longClick() }
        waitForIdle()
        onNodeWithTag(PadsTestTags.stepMenuEntry("remove")).performClick()
        waitForIdle()
        assertEquals(listOf(Triple<DrumSound, Int, HitLevel?>(DrumSound.Kick, 5, null)), levels)
        onNodeWithTag(levelMenu).assertDoesNotExist()
        // Opened again on another hit, which then goes (an undo, say): the menu goes with it and nothing was chosen.
        // Closing it by a tap outside or by Escape is the design system's menu's own (TembraMenuTest, OverlayEscapeTest).
        pattern = PadsFixtures.pattern(9)
        waitForIdle()
        onNodeWithTag(kick(9)).performTouchInput { longClick() }
        waitForIdle()
        assertLevelMenu(current = HitLevel.Normal)
        pattern = PadsFixtures.pattern()
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        assertEquals(1, levels.size, "a menu that closed chose a level")
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aLevelMenuThatLostItsLeaveToEditOrItsBarDoesNotComeBackWithThem() = runComposeUiTest {
        pattern = PadsFixtures.pattern(5, bars = 2)
        setField()
        onNodeWithTag(kick(5)).performTouchInput { longClick() }
        waitForIdle()
        assertLevelMenu(current = HitLevel.Normal)
        editable = false
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        editable = true
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        onNodeWithTag(kick(5)).performTouchInput { longClick() }
        waitForIdle()
        assertLevelMenu(current = HitLevel.Normal)
        bar = 1
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        bar = 0
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        assertTrue(levels.isEmpty() && taps.isEmpty(), "a menu that closed chose something")
    }

    @Test
    fun aBarThatComesOnShowUnderAPressedFingerLeavesTheTapToItsLift() = runComposeUiTest {
        pattern = Pattern.empty(bars = 2)
        setField()
        val centre = stepCentre(1)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput { down(centre) }
        waitForIdle()
        // Another bar comes on show while the finger rests (a bar chip under another finger, Follow). The field's
        // handling of the pointer begins again with the bar, and what it knew of the press is the gestures' to keep:
        // the lift is still the tap it would have been.
        bar = 1
        waitForIdle()
        assertTrue(taps.isEmpty(), "the bar's turn was read as the finger's lift")
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf(DrumSound.Kick to 1), taps, "the bar's turn took the press from its lift")
        assertEquals(0, paintStarts)
    }

    @Test
    fun aLongPressOnAnEmptyStepOpensNoMenuAndStaysATap() = runComposeUiTest {
        setField()
        onNodeWithTag(kick(5)).performTouchInput { longClick() }
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        assertEquals(listOf(DrumSound.Kick to 5), taps, "the lift after a long press on an empty step")
    }

    @Test
    fun aSecondaryClickOnAHitOpensTheLevelMenuAtThePointerAndOnAnEmptyStepNothing() = runComposeUiTest {
        pattern = PadsFixtures.pattern(2, level = HitLevel.Accent)
        setField()
        val limits = probe.measure(this, WINDOW)
        for (inMode in PadsMode.entries) {
            mode = inMode
            waitForIdle()
            val at = stepCentre(2) + Offset(-6f, 4f)
            onNodeWithTag(PadsTestTags.STEPS).performMouseInput { rightClick(at) }
            waitForIdle()
            assertLevelMenu(current = HitLevel.Accent)
            assertLevelMenuAt(PadsTestTags.STEPS, at, limits, "after a secondary click in $inMode")
            onNodeWithTag(PadsTestTags.stepMenuEntry("soft")).performClick()
            waitForIdle()
            assertEquals(Triple<DrumSound, Int, HitLevel?>(DrumSound.Kick, 2, HitLevel.Soft), levels.last())
            pattern = PadsFixtures.pattern(2, level = HitLevel.Accent)
        }
        // An empty step, and a field that takes no edit.
        val empty = stepCentre(7)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput { rightClick(empty) }
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        assertTrue(taps.isEmpty() && painted.isEmpty(), "a secondary click acted as a primary one")
        assertEquals(2, levels.size)
    }

    @Test
    fun aFieldThatTakesNoEditOpensNoLevelMenu() = runComposeUiTest {
        pattern = PadsFixtures.pattern(2)
        setField(editable = false)
        val at = stepCentre(2)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput { rightClick(at) }
        onNodeWithTag(kick(2)).performTouchInput { longClick() }
        waitForIdle()
        onNodeWithTag(levelMenu).assertDoesNotExist()
        assertTrue(taps.isEmpty() && levels.isEmpty())
    }

    private companion object {
        const val WINDOW = "test.window"

        /** How near the pointer a corner of the list is held, in dp: the rule's own tolerance in the Effects tests. */
        const val MENU_TOLERANCE = 2f
    }
}
