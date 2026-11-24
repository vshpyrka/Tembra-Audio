package audio.tembra.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.effects.plot.PlotAxis
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The distortion's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Distortion"; T087, T096;
 * spec FR-022, FR-066, FR-067): the sound going out against the sound coming in as one lavender curve over the dashed
 * diagonal with a mark at the centre, following the settings; its description in words; its size; the same curve in
 * the miniature. Semantics before pixels; the pixels are read where the plot mathematics puts the curve.
 */
@OptIn(ExperimentalTestApi::class)
class DistortionPlotTest : PlotTest(DistortionSettings(), EffectsCopy.distortion) {

    private fun height(settings: DistortionSettings, x: Float): Float = DistortionPlot.heightAt(settings, x)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        setPlot()
        plot().assertContentDescriptionEquals("Distortion: Tube, drive 35 %, mix 100 %")
        runOnUiThread { show(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.8f, mix = 0.5f)) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Distortion: Clip, drive 80 %, mix 50 %")
    }

    @Test
    fun isAsWideAsItIsGivenAndOneHundredAndSixtyDpTallWhereItsCardSetsNoHeight() = runComposeUiTest {
        setPlot()
        assertEquals(160.dp, PlotDefaults.Height)
        plot().assertWidthIsEqualTo(WIDTH).assertHeightIsEqualTo(PlotDefaults.Height)
    }

    @Test
    fun takesTheHeightItsCardGives() = runComposeUiTest {
        setPlot(height = PlotDefaults.MinHeight)
        assertEquals(120.dp, PlotDefaults.MinHeight)
        plot().assertWidthIsEqualTo(WIDTH).assertHeightIsEqualTo(PlotDefaults.MinHeight)
        val default = DistortionSettings()
        val image = picture()
        for (x in listOf(0.1f, 0.3f, 0.65f, 0.95f)) assertCurveAt(x, height(default, x), image, "at 120 dp")
    }

    /** Spec FR-022: the curve of the character, Drive and Mix, with the straight diagonal dashed behind it and a mark at the centre. */
    @Test
    fun drawsTheCurveOfItsSettingsOverTheDashedDiagonalWithAMarkAtTheCentre() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        val image = picture()
        for (x in listOf(0.05f, 0.2f, 0.4f, 0.65f, 0.95f)) assertCurveAt(x, height(default, x), image, "the default curve")
        // Away from the centre the curve has left the diagonal, which stays behind it, dashed.
        assertTrue(abs(height(default, 0.9f) - 0.9f) > 0.1f, "the default curve is still on the diagonal at 0.9")
        assertNoCurveAt(0.9f, 0.9f, image, "on the diagonal")
        val alongTheDiagonal = (0 until 60).map { 0.7f + it * 0.004f }.map { isDashAt(it, it, image) }
        assertTrue(alongTheDiagonal.any { it }, "no diagonal behind the curve")
        assertTrue(alongTheDiagonal.any { !it }, "the diagonal is not dashed")
        // The mark's arm beside the centre, where the curve has gone on.
        val arm = dp(PlotDefaults.MarkArm) * 0.75f / (image.width - 2 * dp(SPACING.lg))
        assertReferenceAt(0.5f + arm, 0.5f, image, "the centre mark's arm")
    }

    @Test
    fun theCurveFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        runOnUiThread { show(default.copy(drive = 0f)) }
        waitForIdle()
        var image = picture()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.9f)) assertCurveAt(x, x, image, "at Drive 0 the curve is the diagonal")
        assertNoCurveAt(0.9f, height(default, 0.9f), image, "the default curve after Drive 0")
        val clip = DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f)
        runOnUiThread { show(clip) }
        waitForIdle()
        image = picture()
        // Clip is straight with flat tops: the same height from the corner to the edge.
        assertEquals(height(clip, 0.7f), height(clip, 0.95f), "Clip's top is not flat")
        for (x in listOf(0.05f, 0.3f, 0.7f, 0.95f)) assertCurveAt(x, height(clip, x), image, "Clip at Drive 75 %")
        assertNoCurveAt(0.9f, 0.9f, image, "the diagonal after Clip")
    }

    /** The height at which the Drive handle's node stands in the plot's unit square. */
    private fun ComposeUiTest.handleHeight(): Float {
        val node = handle(DistortionPlot.DRIVE).getUnclippedBoundsInRoot()
        val plot = plot().getUnclippedBoundsInRoot()
        return 1f - (dp((node.top + node.bottom) / 2 - plot.top) - dp(SPACING.md)) / squareHeight()
    }

    private val drive: Float get() = (shown as DistortionSettings).drive

    /**
     * Spec FR-022 (T182): one handle on the curve's upper shoulder sets Drive when dragged up and down, and nothing
     * else, by how far the finger goes: the plot's height is Drive's whole range, and up the plot is less Drive.
     */
    @Test
    fun draggingTheHandleUpAndDownSetsDriveAndNothingElse() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        dragHandle(DistortionPlot.DRIVE, 0f, 0.1f, held = true)
        val raised = adjusted.last() as DistortionSettings
        assertNear(default.drive - 0.1f, raised.drive, 0.01f, "Drive with the finger a tenth of the plot higher")
        assertEquals(default.copy(drive = raised.drive), raised, "the drag changed more than Drive")
        assertNear(height(raised, HANDLE_X), handleHeight(), 0.02f, "the handle on the curve's shoulder")
        assertEquals(0, settled, "the drag settled while the finger was down")
        assertEquals(listOf(true), heldCalls, "the card was not told that a handle is held")
        letGo(DistortionPlot.DRIVE)
        assertEquals(1, settled, "one drag settles once")
        assertEquals(listOf(true, false), heldCalls)
        assertEquals(0, stepSettled)
        assertEquals(emptyList(), chosen)
        // The handle only moves up and down: a drag sideways changes nothing.
        val reports = adjusted.size
        dragHandle(DistortionPlot.DRIVE, 0.2f, 0f)
        assertEquals(reports, adjusted.size, "a drag sideways changed the settings: ${adjusted.last()}")
    }

    /**
     * The owner's session of 2026-11-24 (T182): the drag covers Drive's whole range. Until then it read Drive from the
     * height of the curve's shoulder, which stops falling at Drive 52 % (Tube): the handle could set no more. A finger
     * that goes down the plot's whole height takes Drive from nothing to full, the handle on the curve at every step,
     * and the same way back returns it.
     */
    @Test
    fun aDragOverThePlotsHeightTakesDriveFromNothingToFullAndBack() = runComposeUiTest {
        show(DistortionSettings(drive = 0f))
        setPlot(reduceMotion = true)
        val way = squareHeight()
        handle(DistortionPlot.DRIVE).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx))
        }
        waitForIdle()
        assertEquals(emptyList(), adjusted, "the touch slop is not counted")
        val steps = 10
        for (step in 1..steps) {
            handle(DistortionPlot.DRIVE).performTouchInput { moveBy(Offset(0f, way / steps)) }
            waitForIdle()
            assertNear(step.toFloat() / steps, drive, 0.01f, "Drive with the finger $step tenths of the plot down")
            assertNear(height(shown as DistortionSettings, HANDLE_X), handleHeight(), 0.02f, "the handle on the curve at Drive $drive")
        }
        assertNear(1f, drive, 0.002f, "Drive with the finger the plot's whole height down")
        // The shoulder stopped falling on the way: the handle rests while the finger and Drive go on.
        assertNear(height(DistortionSettings(drive = 0.6f), HANDLE_X), handleHeight(), 0.02f, "the handle at full Drive")
        handle(DistortionPlot.DRIVE).performTouchInput { moveBy(Offset(0f, -way)) }
        waitForIdle()
        assertNear(0f, drive, 0.002f, "Drive with the finger back where it came down")
        assertNear(height(DistortionSettings(drive = 0f), HANDLE_X), handleHeight(), 0.02f, "the handle back on the diagonal")
        assertEquals(0, settled, "the drag settled while the finger was down")
        letGo(DistortionPlot.DRIVE)
        assertEquals(1, settled, "one drag is one undo step")
        assertEquals(emptyList(), chosen)
    }

    /** The drag is held at the ends of Drive's range and counts the finger's way from where it came down. */
    @Test
    fun aDragPastAnEndOfTheRangeIsHeldThereAndComesBackWithTheFinger() = runComposeUiTest {
        show(DistortionSettings(drive = 0.2f))
        setPlot(reduceMotion = true)
        // Up by four tenths of the plot from a Drive of 20 %: held at nothing.
        dragHandle(DistortionPlot.DRIVE, 0f, 0.4f, held = true)
        assertEquals(0f, drive, "Drive with the finger further up than there is Drive")
        // A tenth back down the finger is still three tenths above where it came down: nothing yet.
        handle(DistortionPlot.DRIVE).performTouchInput { moveBy(Offset(0f, 0.1f * squareHeight())) }
        waitForIdle()
        assertEquals(0f, drive, "Drive before the finger is back where it came down")
        handle(DistortionPlot.DRIVE).performTouchInput { moveBy(Offset(0f, 0.4f * squareHeight())) }
        waitForIdle()
        assertNear(0.3f, drive, 0.01f, "Drive with the finger a tenth of the plot under where it came down")
        letGo(DistortionPlot.DRIVE)
        // A new drag sets out from the Drive it finds.
        dragHandle(DistortionPlot.DRIVE, 0f, -0.25f)
        assertNear(0.55f, drive, 0.02f, "Drive after a second drag a quarter of the plot down")
        assertEquals(2, settled)
    }

    /** Spec FR-066: a value set through the handle's semantics moves it by as much of the plot, which is as much of Drive's range. */
    @Test
    fun aValueSetByAScreenReaderMovesDriveByAsMuchOfItsRange() = runComposeUiTest {
        setPlot(reduceMotion = true)
        val standing = handle(DistortionPlot.DRIVE).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        handle(DistortionPlot.DRIVE).performSemanticsAction(SemanticsActions.SetProgress) { it(standing - 0.2f) }
        waitForIdle()
        assertNear(0.55f, drive, 0.005f, "Drive after the handle was set a fifth of the plot lower")
        assertEquals(1, settled, "a set value is a settled gesture")
    }

    /** Spec FR-020: a drag that starts on the empty part of the plot scrolls the rack and changes nothing; one on the handle never scrolls it. */
    @Test
    fun aDragBesideTheHandleScrollsTheRackAndADragOnItDoesNot() = runComposeUiTest {
        setPlot()
        dragEmptyPlot(0.2f, 0.5f)
        assertTrue(scroll.value > 0, "a drag on the empty plot did not scroll the rack")
        assertEquals(emptyList(), adjusted, "a drag beside the handle changed the settings")
        assertEquals(0, settled)
        assertEquals(emptyList(), heldCalls)
        val scrolled = scroll.value
        dragHandle(DistortionPlot.DRIVE, 0f, 0.2f)
        assertEquals(scrolled, scroll.value, "the rack scrolled under a held handle")
        assertTrue(adjusted.isNotEmpty(), "the drag on the handle changed nothing")
    }

    /** Spec FR-020: a double tap on a handle returns its settings to their defaults, as one step that glides. */
    @Test
    fun aDoubleTapReturnsDriveToItsDefault() = runComposeUiTest {
        val driven = DistortionSettings(character = DistortionCharacter.Tape, drive = 0.8f, mix = 0.6f)
        show(driven)
        setPlot()
        handle(DistortionPlot.DRIVE).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(driven.copy(drive = 0.35f)), chosen, "a double tap is one choice: Drive at its default, the rest kept")
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled, "a choice is an undo step by itself")
    }

    /** Spec FR-046: a handle that is pressed, dragged or focused shows its value beside it for as long. */
    @Test
    fun aPressedDraggedOrFocusedHandleShowsItsReadout() = runComposeUiTest {
        setPlot()
        readoutOf(DistortionPlot.DRIVE).assertDoesNotExist()
        handle(DistortionPlot.DRIVE).performTouchInput { down(center) }
        waitForIdle()
        readoutOf(DistortionPlot.DRIVE).assertTextEquals("35 %")
        handle(DistortionPlot.DRIVE).performTouchInput { up() }
        waitForIdle()
        readoutOf(DistortionPlot.DRIVE).assertDoesNotExist()
        dragHandle(DistortionPlot.DRIVE, 0f, -0.05f, held = true)
        readoutOf(DistortionPlot.DRIVE).assertTextEquals(DistortionSettings.Drive.format((shown as DistortionSettings).drive))
        letGo(DistortionPlot.DRIVE)
        readoutOf(DistortionPlot.DRIVE).assertDoesNotExist()
        handle(DistortionPlot.DRIVE).requestFocus()
        waitForIdle()
        readoutOf(DistortionPlot.DRIVE).assertTextEquals(DistortionSettings.Drive.format((shown as DistortionSettings).drive))
    }

    /** Spec FR-019, FR-065: the arrows step the handle along its direction, the pages page it, Home returns it; a run of steps is the rack's to close. */
    @Test
    fun theKeysStepPageAndReturnTheHandle() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        handle(DistortionPlot.DRIVE).requestFocus()
        handle(DistortionPlot.DRIVE).assertIsFocused()
        // The shoulder falls as Drive rises: a step up is one per cent less.
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.34f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after Up")
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.DirectionDown) }
        assertNear(0.35f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after Down")
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.PageDown) }
        assertNear(0.45f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after Page Down")
        assertEquals(3, stepSettled, "every key ends as a step")
        assertEquals(0, settled, "a key settled the gesture itself")
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.MoveHome) }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(default), chosen, "Home returns Drive to its default as a choice")
        assertEquals(3, stepSettled)
    }

    /** Spec FR-066: the handle is an adjustable control named by its owner, its effect and its setting, with its value as its state. */
    @Test
    fun theHandleIsNamedAndReadsItsValue() = runComposeUiTest {
        setPlot()
        handle(DistortionPlot.DRIVE)
            .assertContentDescriptionEquals("Track 1, Distortion, Drive")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 %"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        val progress = handle(DistortionPlot.DRIVE).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertNear(height(DistortionSettings(), HANDLE_X), progress.current, 0.005f, "the handle's height as its progress")
        handle(DistortionPlot.DRIVE).assertHeightIsEqualTo(44.dp).assertWidthIsEqualTo(44.dp)
    }

    /** Spec FR-044: a jump of the settings (a chip, a preset, a reset, undo) glides from the shape on screen. */
    @Test
    fun aJumpOfTheSettingsGlides() = runComposeUiTest {
        setPlot()
        assertGlidesTo(Clipped, 0.95f)
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionAJumpIsShownAtOnce() = runComposeUiTest {
        setPlot(reduceMotion = true)
        assertShowsAtOnce(Clipped, 0.95f)
    }

    /** Spec FR-043: while a knob of the card is held the curve follows it in the same frame. */
    @Test
    fun whileAControlOfTheCardIsHeldThePlotFollowsAtOnce() = runComposeUiTest {
        setPlot()
        cardHeld = true
        assertShowsAtOnce(Clipped, 0.95f)
        // Let go, the next change is a jump again.
        cardHeld = false
        assertGlidesTo(DistortionSettings(), 0.95f)
    }

    /** Spec FR-045: an opening card draws its curve in from the diagonal; not under reduce motion. */
    @Test
    fun anOpeningCardDrawsItsCurveInFromTheDiagonal() = runComposeUiTest {
        assertDrawsIn(0.95f)
    }

    @Test
    fun underReduceMotionAnOpeningCardShowsItsCurveAtOnce() = runComposeUiTest {
        mainClock.autoAdvance = false
        setPlot(reduceMotion = true)
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertNear(height(DistortionSettings(), 0.95f), drawnHeight(0.95f, picture()), HEIGHT_TOLERANCE, "the curve of a card opened under reduce motion")
    }

    /** Spec FR-046: under a hovering pointer the plot shows the level in and the level out at the pointer. */
    @Test
    fun underAHoveringPointerThePlotShowsTheValuesThere() = runComposeUiTest {
        setPlot()
        hoverReadout().assertDoesNotExist()
        val upperLeft = placeOf(0.25f, 0.75f)
        val onTheHandle = placeOf(HANDLE_X, height(DistortionSettings(), HANDLE_X))
        val lowerRight = placeOf(0.75f, 0.25f)
        plot().performMouseInput { moveTo(upperLeft) }
        waitForIdle()
        hoverReadout().assertTextEquals("In −50 % · Out 50 %")
        // Over a handle the handle names itself.
        plot().performMouseInput { moveTo(onTheHandle) }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
        plot().performMouseInput { moveTo(lowerRight) }
        waitForIdle()
        hoverReadout().assertTextEquals("In 50 % · Out −50 %")
        plot().performMouseInput { exit() }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
    }

    /** Spec FR-038: an effect this version does not know has no curve to show. */
    @Test
    fun anEffectOfATypeItDoesNotKnowHasNoPicture() = runComposeUiTest {
        effect.value = effect.value.copy(type = null, settings = UnknownEffectSettings("flanger", JsonObject(emptyMap())))
        setPlot()
        onNodeWithTag(PLOT).assertDoesNotExist()
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve, 72 by 24 dp. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        onNodeWithTag(MINIATURE).assertWidthIsEqualTo(72.dp).assertHeightIsEqualTo(24.dp)
        val default = DistortionSettings()
        var image = miniature()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.95f)) assertTrue(isMiniatureCurveAt(x, height(default, x), image), "no curve in the miniature at $x")
        runOnUiThread { show(default.copy(drive = 0f)) }
        waitForIdle()
        image = miniature()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.95f)) assertTrue(isMiniatureCurveAt(x, x, image), "the miniature did not follow Drive 0 at $x")
    }

    private companion object {
        /** Where the Drive handle stands across the plot: an input of 0.7. */
        val HANDLE_X = PlotAxis.sample(DistortionPlot.HANDLE_INPUT)

        /** A jump away from the default: Clip at a low Drive, whose curve runs close under the diagonal. */
        val Clipped = DistortionSettings(character = DistortionCharacter.Clip, drive = 0.05f)
    }
}
