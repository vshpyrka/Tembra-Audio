package audio.tembra.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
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
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.ui.testing.runComposeUiTest
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.Volatile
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
        handle(DistortionPlot.DRIVE).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(standing - 0.2f) }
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

    /**
     * Feature 015 (spec FR-041; contracts/automation-ui.md §10; the Phase 6 review's R3): a hand takes the handle from
     * where it is seen. While Drive follows a curve the card shows the curve's value at the playhead, and a drag sets
     * out from that value, not from the stored one the curve plays over. What the drag asks for is still built on the
     * stored settings: another setting's value at the playhead is not written into the document with it.
     */
    @Test
    fun aDragOfAHandleThatFollowsACurveSetsOutFromTheValueOnShow() = runComposeUiTest {
        val stored = DistortionSettings(drive = 0.1f)
        effect.value = effect.value.copy(settings = stored, followed = stored.copy(drive = 0.6f, toneHz = 1_400f))
        // A pass takes the moves: the rack's document stays as it is.
        echo = false
        setPlot(reduceMotion = true)
        dragHandle(DistortionPlot.DRIVE, 0f, 0.1f, held = true)
        val raised = adjusted.last() as DistortionSettings
        assertNear(0.5f, raised.drive, 0.01f, "Drive a tenth of the plot above the 60 % on show")
        assertEquals(stored.copy(drive = raised.drive), raised, "the drag wrote more than Drive, or a value the card only shows")
        letGo(DistortionPlot.DRIVE)
        // The keys step from the value on show as well, as a knob's do.
        adjusted.clear()
        effect.value = effect.value.copy(followed = stored.copy(drive = 0.8f, toneHz = 1_400f))
        waitForIdle()
        handle(DistortionPlot.DRIVE).requestFocus()
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.DirectionDown) }
        val stepped = adjusted.last() as DistortionSettings
        assertNear(0.81f, stepped.drive, 1e-4f, "Drive a step above the 80 % on show")
        assertEquals(stored.copy(drive = stepped.drive), stepped, "the step wrote more than Drive")
    }

    /**
     * Feature 015 (spec FR-032; the Phase 6 review's R4): while a pass writes the keys' steps the document stays and the
     * card shows the pass's working curve. Each step adds to the one before, whether the picture has followed the last
     * one yet or not.
     */
    @Test
    fun theStepsAPassWritesAddUpThoughTheDocumentStays() = runComposeUiTest {
        val stored = DistortionSettings()
        echo = false
        setPlot(reduceMotion = true)
        handle(DistortionPlot.DRIVE).requestFocus()
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.34f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after the first step")
        // The pass shows what it wrote: another picture over the same stored settings.
        effect.value = effect.value.copy(followed = stored.copy(drive = 0.34f))
        waitForIdle()
        handle(DistortionPlot.DRIVE).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.33f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after a second step, the picture having followed the first")
        // Two more before the picture follows.
        handle(DistortionPlot.DRIVE).performKeyInput {
            pressKey(Key.DirectionUp)
            pressKey(Key.DirectionUp)
        }
        assertNear(0.31f, (adjusted.last() as DistortionSettings).drive, 1e-4f, "Drive after four steps")
        assertEquals(stored.copy(drive = (adjusted.last() as DistortionSettings).drive), adjusted.last(), "the steps changed more than Drive")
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

    // --- The part of the curve the wave reaches (the owner's session of 2026-11-24; spec FR-075, FR-076; T181) -----------

    // Written by the test and read where the plot reads the engine, on the main thread.
    @Volatile
    private var inputDb = HALF_SCALE_DB

    @Volatile
    private var engineSounds = true
    private val readings = ScriptedEffectTelemetry { _, into ->
        if (engineSounds) {
            into.inputDb[SLOT] = inputDb
            into.activeMask = 1 shl SLOT
        }
    }

    /** The plot of a card that watches the engine's readings in [SLOT], under a frozen clock, drawn in and at rest. */
    private fun ComposeUiTest.setWatchedPlot(reduceMotion: Boolean = false) {
        effect.value = effect.value.copy(watchSlot = SLOT)
        mainClock.autoAdvance = false
        setPlot(reduceMotion = reduceMotion, telemetry = readings)
        settle()
    }

    /**
     * Lets a glide and the reach's fall run on by [millis], the plot drawn a few times on the way and at the end: taking
     * the picture is what draws it on a device, where a step of the clock draws nothing.
     */
    private fun ComposeUiTest.settle(millis: Long = DURATION_MILLIS * 2) {
        repeat(4) {
            mainClock.advanceTimeBy(millis / 4)
            picture()
        }
    }

    /** How much of a pixel the lit stroke's colour covers: the theme's `onSurface`, bright in every channel, where the curve's stand-in is pure green. */
    private fun Color.lit(): Float = minOf(red, green, blue)

    /** Whether the curve of the settings on show is lit where it passes the horizontal position [x]. */
    private fun ComposeUiTest.isLitAt(x: Float, image: PixelMap): Boolean =
        image.most(pixelOf(x, height(shown as DistortionSettings, x), image), probe()) { it.lit() } >= STROKE

    /** Whether anything is lit in the unit square, the handle's own bright centre left out. */
    private fun ComposeUiTest.isLitAnywhere(image: PixelMap): Boolean {
        val from = pixelOf(0f, 1f, image)
        val to = pixelOf(1f, 0f, image)
        val handleFrom = pixelOf(HANDLE_X, 0f, image).x - dp(HANDLE_REACH)
        val handleTo = pixelOf(HANDLE_X, 0f, image).x + dp(HANDLE_REACH)
        for (y in from.y.toInt()..to.y.toInt()) {
            for (x in from.x.toInt()..to.x.toInt()) {
                if (x >= handleFrom && x <= handleTo) continue
                if (image[x, y].lit() >= STROKE) return true
            }
        }
        return false
    }

    /** Spec FR-075: the curve is lit from the centre mark outward on both sides to the sound's peak, and no further. */
    @Test
    fun theCurveIsLitFromTheCentreOutwardToTheSoundsPeak() = runComposeUiTest {
        setWatchedPlot()
        // A peak of half the full swing reaches from a quarter to three quarters of the way across.
        var image = picture()
        for (x in listOf(0.28f, 0.4f, 0.5f, 0.6f, 0.72f)) assertTrue(isLitAt(x, image), "the curve is not lit at $x for a peak of half the swing")
        for (x in listOf(0.1f, 0.2f, 0.95f)) {
            assertTrue(!isLitAt(x, image), "the curve is lit at $x, beyond a peak of half the swing")
            assertCurveAt(x, height(DistortionSettings(), x), image, "the curve beyond the peak")
        }
        // Louder: the lit part reaches further at once.
        inputDb = -3f
        repeat(2) { mainClock.advanceTimeByFrame() }
        image = picture()
        for (x in listOf(0.18f, 0.3f, 0.7f)) assertTrue(isLitAt(x, image), "the curve is not lit at $x two frames after a peak of −3 dB")
        assertTrue(!isLitAt(0.1f, image), "the curve is lit at 0.1, beyond a peak of −3 dB")
        // The settings change under the sound: the lit part is the new curve's.
        runOnUiThread { show(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f)) }
        settle()
        image = picture()
        for (x in listOf(0.2f, 0.4f, 0.6f, 0.75f)) assertTrue(isLitAt(x, image), "the new curve is not lit at $x")
        assertNoCurveAt(0.6f, height(DistortionSettings(), 0.6f), image, "the old curve after the change")
    }

    /** Spec FR-075, FR-076: the lit part rises with the sound at once and falls back about 20 dB a second, so it does not flicker; it sinks away when the sound stops. */
    @Test
    fun theLitPartFallsBackSmoothlyWhenTheSoundGrowsQuieterOrStops() = runComposeUiTest {
        setWatchedPlot()
        // The sound stops while the effect still sounds: after a tenth of a second the peak has fallen by 2 dB of its 6.
        inputDb = -120f
        settle(100)
        var image = picture()
        assertTrue(isLitAt(0.35f, image), "a tenth of a second after the sound stopped the curve is no longer lit at 0.35")
        assertTrue(isLitAt(0.65f, image), "a tenth of a second after the sound stopped the curve is no longer lit at 0.65")
        // After a second it has fallen by 22 dB: a twentieth of the swing is left around the centre.
        settle(1000)
        image = picture()
        for (x in listOf(0.3f, 0.4f, 0.6f, 0.7f)) assertTrue(!isLitAt(x, image), "a second after the sound stopped the curve is still lit at $x")
        assertTrue(isLitAnywhere(image), "a second after the sound stopped nothing is lit: the part fell at once")
        // And after the three seconds the fall from full scale takes there is nothing lit.
        settle(2200)
        assertTrue(!isLitAnywhere(picture()), "the lit part did not sink away when the sound stopped")
        // The sound returns: lit at once.
        inputDb = HALF_SCALE_DB
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isLitAt(0.3f, picture()), "the curve is not lit two frames after the sound returned")
    }

    /** Spec FR-075, FR-076: nothing is lit without a slot, while the effect does not sound and while none passes from the start. */
    @Test
    fun nothingIsLitWithoutASlotOrSound() = runComposeUiTest {
        setWatchedPlot()
        assertTrue(isLitAnywhere(picture()), "nothing lit while the sound passes")
        // The engine reports the effect as not sounding (the transport closed): at once.
        engineSounds = false
        repeat(2) { mainClock.advanceTimeByFrame() }
        var image = picture()
        assertTrue(!isLitAnywhere(image), "the curve is lit for an effect the engine does not sound")
        for (x in listOf(0.3f, 0.5f, 0.7f)) assertCurveAt(x, height(DistortionSettings(), x), image, "the plain curve without sound")
        engineSounds = true
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isLitAnywhere(picture()))
        // The card's effect is switched off, or its rack is.
        runOnUiThread { effect.value = effect.value.copy(sounds = false) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(!isLitAnywhere(picture()), "the curve is lit for an effect that does not sound")
        // A ninth watcher has no slot.
        runOnUiThread { effect.value = effect.value.copy(sounds = true, watchSlot = EffectUi.NO_WATCH) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(!isLitAnywhere(picture()), "the curve is lit for a card without a slot")
        // With its slot back the card starts from the sound of that moment.
        inputDb = -120f
        runOnUiThread { effect.value = effect.value.copy(watchSlot = SLOT) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(!isLitAnywhere(picture()), "the curve is lit for silence")
    }

    /** Spec FR-076, FR-048: the lit part is information and keeps moving under reduce motion. */
    @Test
    fun underReduceMotionTheLitPartStillFollowsTheSound() = runComposeUiTest {
        setWatchedPlot(reduceMotion = true)
        assertTrue(isLitAt(0.3f, picture()), "the curve is not lit under reduce motion")
        inputDb = -20f
        settle(1000)
        val image = picture()
        assertTrue(!isLitAt(0.3f, image), "under reduce motion the lit part did not follow the sound down")
        assertTrue(isLitAt(0.5f, image), "under reduce motion the lit part left the centre")
    }

    /** Spec FR-075: the lit part is the curve on screen, also in the middle of a glide: no column shows both. */
    @Test
    fun inTheMiddleOfAGlideTheLitPartLiesOnTheCurveOnScreen() = runComposeUiTest {
        // A peak of −1 dB reaches past the handle, to where the two shapes lie far apart.
        inputDb = -1f
        setWatchedPlot()
        val x = 0.92f
        val from = height(DistortionSettings(), x)
        val to = height(Clipped, x)
        assertTrue(abs(to - from) > 0.12f, "the two shapes are too close at $x to tell a glide: $from and $to")
        runOnUiThread { show(Clipped) }
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val image = picture()
        val column = pixelOf(x, 0f, image).x.toInt()
        val top = pixelOf(x, 1f, image).y.toInt()
        val bottom = pixelOf(x, 0f, image).y.toInt()
        var rows = 0
        var sum = 0f
        for (row in top..bottom) {
            assertTrue(image[column, row].curve() < STROKE, "the unlit curve shows at $x beside the lit part, in row $row")
            if (image[column, row].lit() < STROKE) continue
            rows++
            sum += row + 0.5f
        }
        assertTrue(rows > 0, "nothing is lit at $x in the middle of the glide")
        val lit = (bottom - sum / rows) / (bottom - top)
        val margin = abs(to - from) * 0.2f
        assertTrue(lit > minOf(from, to) + margin && lit < maxOf(from, to) - margin, "half way through the glide the lit part at $x is at $lit, not between $from and $to")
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

        /** The slot of the engine's readings the card watches. */
        const val SLOT = 3

        /** A peak of half the wave's full swing, in dBFS. */
        const val HALF_SCALE_DB = -6.0206f

        /** How far to each side of the handle's place its bright centre may reach. */
        val HANDLE_REACH = 12.dp
    }
}
