package audio.tembra.ui.effects

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.plot.CompressorPlot
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The compressor's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Compressor"; T087, T096;
 * spec FR-029, FR-030, FR-066, FR-067): the level going out against the level coming in as one lavender curve over the
 * dashed diagonal, following the settings; its two handles; the gain-reduction meter inside the plot at its right and
 * the marker on the curve at the level of the sound coming in (T097, T103); its description in words; the same curve in
 * the miniature. Semantics before pixels; the pixels are read where the plot mathematics puts the curve.
 */
@OptIn(ExperimentalTestApi::class)
class CompressorPlotTest : PlotTest(CompressorSettings(), EffectsCopy.compressor) {

    /** The compressor's unit square ends before its meter's column. */
    override val meterColumn: Dp get() = PlotDefaults.MeterWidth

    // Written by the test and read where the plot reads the engine, on the main thread.
    @Volatile
    private var inputDb = -12f

    @Volatile
    private var engineSounds = true
    private val readings = ScriptedEffectTelemetry { _, into ->
        if (engineSounds) {
            into.reductionDb[SLOT] = -6f
            into.inputDb[SLOT] = inputDb
            into.activeMask = 1 shl SLOT
        }
    }

    private fun height(settings: CompressorSettings, x: Float): Float = CompressorPlot.heightAt(settings, x)

    /** The plot of a card that watches the engine's readings in [SLOT], under a frozen clock, drawn in and at rest. */
    private fun ComposeUiTest.setWatchedPlot() {
        effect.value = effect.value.copy(watchSlot = SLOT)
        mainClock.autoAdvance = false
        setPlot(telemetry = readings)
        settle()
    }

    /**
     * Lets a glide and the readings' smoothing run out. The glide follows the clock; the marker's 30 ms smoothing counts
     * the time between its drawings, as on a screen that draws every frame, so the plot is drawn a few times a tenth of
     * a second apart: taking the picture is what draws it on a device, where a step of the clock draws nothing.
     */
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        repeat(4) {
            mainClock.advanceTimeBy(100)
            picture()
        }
    }

    /** Whether the marker of the sound coming in is drawn at the unit position ([x], [y]). */
    private fun ComposeUiTest.isMarkerAt(x: Float, y: Float, image: PixelMap): Boolean = image.most(pixelOf(x, y, image), probe()) { it.grid() } >= MARKER

    /** Whether a marker is drawn anywhere in the unit square. */
    private fun ComposeUiTest.isMarkerAnywhere(image: PixelMap): Boolean {
        val from = pixelOf(0f, 1f, image)
        val to = pixelOf(1f, 0f, image)
        for (y in from.y.toInt()..to.y.toInt()) {
            for (x in from.x.toInt()..to.x.toInt()) {
                if (image[x, y].grid() >= MARKER) return true
            }
        }
        return false
    }

    /** Spec FR-030: the card shows a gain-reduction meter; it stands inside the plot's box, at its right, as tall as the plot. */
    @Test
    fun theReductionMeterStandsInsideThePlotAtItsRight() = runComposeUiTest {
        setWatchedPlot()
        val meter = onNodeWithTag(EffectsTestTags.reduction(INDEX)).assertWidthIsEqualTo(PlotDefaults.MeterWidth).getBoundsInRoot()
        val plot = plot().getBoundsInRoot()
        assertEquals(plot.right, meter.right, "the meter's right edge")
        assertEquals(plot.top, meter.top, "the meter's top")
        assertEquals(plot.bottom, meter.bottom, "the meter's foot")
        onNodeWithTag(EffectsTestTags.reduction(INDEX))
            .assertContentDescriptionEquals("Gain reduction")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−6 dB"))
        // Without a slot the meter is there and at rest.
        runOnUiThread { effect.value = effect.value.copy(watchSlot = EffectUi.NO_WATCH) }
        settle()
        onNodeWithTag(EffectsTestTags.reduction(INDEX)).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 dB"))
    }

    /** Spec FR-030: on the curve, a marker at the level of the sound coming in, which moves with the sound. */
    @Test
    fun theMarkerSitsOnTheCurveAtTheLevelOfTheSoundComingIn() = runComposeUiTest {
        setWatchedPlot()
        val default = CompressorSettings()
        var image = picture()
        // −12 dB in is four fifths of the way across; the curve is there a quarter as steep as the diagonal.
        assertTrue(isMarkerAt(0.8f, height(default, 0.8f), image), "no marker on the curve at −12 dB")
        assertTrue(!isMarkerAt(0.5f, 0.5f, image), "a marker at −30 dB")
        inputDb = -30f
        settle()
        image = picture()
        assertTrue(isMarkerAt(0.5f, 0.5f, image), "the marker did not follow the sound to −30 dB")
        assertTrue(!isMarkerAt(0.8f, height(default, 0.8f), image), "the marker stayed at −12 dB")
        // The curve changes under the marker: it stays on the curve.
        runOnUiThread { show(default.copy(thresholdDb = -48f, ratio = 8f)) }
        settle()
        image = picture()
        assertTrue(isMarkerAt(0.5f, height(shown as CompressorSettings, 0.5f), image), "the marker left the curve when the settings changed")
        assertTrue(!isMarkerAt(0.5f, 0.5f, image), "the marker stayed where the old curve ran")
    }

    /** Spec FR-030: when no sound passes, or the effect does not sound, the marker disappears. */
    @Test
    fun theMarkerDisappearsWithoutSound() = runComposeUiTest {
        setWatchedPlot()
        assertTrue(isMarkerAnywhere(picture()), "no marker while the sound passes")
        // The engine reports the effect as not sounding.
        engineSounds = false
        settle()
        assertTrue(!isMarkerAnywhere(picture()), "a marker for an effect the engine does not sound")
        engineSounds = true
        settle()
        assertTrue(isMarkerAnywhere(picture()))
        // No sound passes: the level is under the plot's left edge.
        inputDb = -120f
        settle()
        assertTrue(!isMarkerAnywhere(picture()), "a marker for silence")
        inputDb = -12f
        settle()
        assertTrue(isMarkerAnywhere(picture()))
        // The card's effect is switched off, or its rack is.
        runOnUiThread { effect.value = effect.value.copy(sounds = false) }
        settle()
        assertTrue(!isMarkerAnywhere(picture()), "a marker for an effect that does not sound")
        runOnUiThread { effect.value = effect.value.copy(sounds = true, watchSlot = EffectUi.NO_WATCH) }
        settle()
        assertTrue(!isMarkerAnywhere(picture()), "a marker for a card without a slot")
    }

    /** Spec FR-048: the marker is information; under reduce motion it stands at the level of the frame. */
    @Test
    fun underReduceMotionTheMarkerStandsAtTheLevelOfTheFrame() = runComposeUiTest {
        effect.value = effect.value.copy(watchSlot = SLOT)
        mainClock.autoAdvance = false
        setPlot(reduceMotion = true, telemetry = readings)
        repeat(3) { mainClock.advanceTimeByFrame() }
        inputDb = -30f
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isMarkerAt(0.5f, 0.5f, picture()), "the marker two frames after the reading")
    }

    // --- The level coming in along the input axis (the owner's session of 2026-11-24; spec FR-074, FR-076; T180) ----------

    /** Lets [millis] pass, the plot drawn a few times on the way and at the end, as a screen draws it. */
    private fun ComposeUiTest.pass(millis: Long) {
        repeat(4) {
            mainClock.advanceTimeBy(millis / 4)
            picture()
        }
    }

    /** The rows of the plot's picture the input level's bar lies in: under the unit square's bottom edge, a label's gap away. */
    private fun ComposeUiTest.barRows(image: PixelMap): IntRange {
        val top = pixelOf(0f, 0f, image).y + dp(SPACING.xs)
        return (top.toInt() - 1)..(top + dp(PlotDefaults.BarWidth)).toInt() + 1
    }

    /** Whether the input level's bar, in the meter's colour, passes the level [inputDb] of the input axis. */
    private fun ComposeUiTest.isBarAt(inputDb: Float, image: PixelMap): Boolean {
        val column = pixelOf((inputDb + 60f) / 60f, 0f, image).x.toInt()
        return barRows(image).any { image[column, it].grid() >= MARKER }
    }

    /** Whether the held mark, in the bright colour of the mixer's hold marks, stands at the level [inputDb] of the input axis. */
    private fun ComposeUiTest.isMarkAt(inputDb: Float, image: PixelMap): Boolean {
        val column = pixelOf((inputDb + 60f) / 60f, 0f, image).x.toInt()
        val reach = probe()
        return barRows(image).any { row -> (column - reach..column + reach).any { image[it, row].isInk() } }
    }

    /** Whether anything is drawn under the unit square, along the input axis: the bar or the mark. */
    private fun ComposeUiTest.isAnythingAlongTheAxis(image: PixelMap): Boolean {
        val from = pixelOf(0f, 0f, image).x.toInt()
        val to = pixelOf(1f, 0f, image).x.toInt()
        return barRows(image).any { row -> (from..to).any { image[it, row].grid() >= MARKER || image[it, row].isInk() } }
    }

    /** Spec FR-074: along the input axis a bar runs from the left edge to the level of the sound coming in, and follows it. */
    @Test
    fun theInputLevelIsABarAlongTheInputAxisFromTheLeftEdgeToTheLevel() = runComposeUiTest {
        inputDb = -30f
        setWatchedPlot()
        for (level in listOf(-30f, -12f, -3f)) {
            inputDb = level
            settle()
            val image = picture()
            for (under in listOf(-58f, level - 15f, level - 2f)) assertTrue(isBarAt(under, image), "at $level dB in, no bar at $under dB")
            assertTrue(!isBarAt(level + 2f, image), "at $level dB in, the bar reaches $level + 2 dB")
            assertTrue(isMarkAt(level, image), "at $level dB in, no mark at the bar's end")
            // The marker on the curve stands over the bar's end (spec FR-030).
            val x = (level + 60f) / 60f
            assertTrue(isMarkerAt(x, height(shown as CompressorSettings, x), image), "at $level dB in, no marker on the curve over the bar's end")
        }
        // The sound grows quieter: the bar's end comes back with it.
        inputDb = -30f
        settle()
        val image = picture()
        assertTrue(isBarAt(-32f, image), "the bar does not reach −32 dB at −30 dB in")
        assertTrue(!isBarAt(-28f, image), "the bar stayed beyond −30 dB")
        // What the plot says is its settings: no reading is part of it.
        plot().assertContentDescriptionEquals("Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB")
    }

    /** Spec FR-074: a mark holds the highest level of the last two seconds, then falls back to the bar's end. */
    @Test
    fun theMarkHoldsTheHighestLevelForTwoSecondsThenFallsBack() = runComposeUiTest {
        inputDb = -12f
        setWatchedPlot()
        assertTrue(isMarkAt(-12f, picture()), "no mark at the level of a steady sound")
        // The clock steps by whole frames: what the mark is held to is counted from the time that has passed.
        val peakAt = mainClock.currentTime
        fun sincePeak(): Long = mainClock.currentTime - peakAt
        inputDb = -30f
        pass(1000)
        var image = picture()
        assertTrue(sincePeak() < 1500, "the clock ran on by ${sincePeak()} ms")
        assertTrue(isMarkAt(-12f, image), "a second after the peak the mark has left it")
        assertTrue(!isBarAt(-28f, image), "the bar did not follow the sound down")
        assertTrue(!isMarkAt(-30f, image), "a second mark stands at the bar's end")
        pass(800)
        assertTrue(sincePeak() < 2000, "the clock ran on by ${sincePeak()} ms")
        assertTrue(isMarkAt(-12f, picture()), "${sincePeak()} ms after the peak the mark has left it")
        // From two seconds on it falls 20 dB a second.
        pass(600)
        image = picture()
        val fallen = -12f - (sincePeak() - 2000) * 20f / 1000f
        assertTrue(fallen < -18f && fallen > -27f, "the clock ran on by ${sincePeak()} ms")
        assertTrue(!isMarkAt(-12f, image), "${sincePeak()} ms after the peak the mark still holds it")
        assertTrue(isMarkAt(fallen, image), "${sincePeak()} ms after the peak the mark is not at $fallen dB")
        pass(1200)
        image = picture()
        assertTrue(isMarkAt(-30f, image), "the mark did not fall back to the bar's end")
        assertTrue(!isMarkAt(fallen, image), "the mark stopped on its way down")
        // A louder sound takes the mark with it at once.
        inputDb = -6f
        settle()
        assertTrue(isMarkAt(-6f, picture()), "the mark did not rise with the sound")
    }

    /** Spec FR-074, FR-076: without a slot, while the effect does not sound and while no sound passes there is no bar and no mark. */
    @Test
    fun withoutASlotOrSoundNothingIsDrawnAlongTheInputAxis() = runComposeUiTest {
        setWatchedPlot()
        assertTrue(isAnythingAlongTheAxis(picture()), "no bar while the sound passes")
        // The engine reports the effect as not sounding.
        engineSounds = false
        settle()
        assertTrue(!isAnythingAlongTheAxis(picture()), "a bar or a mark for an effect the engine does not sound")
        engineSounds = true
        settle()
        assertTrue(isAnythingAlongTheAxis(picture()))
        // No sound passes: neither the bar nor the mark that held the last peak.
        inputDb = -120f
        settle()
        assertTrue(!isAnythingAlongTheAxis(picture()), "a bar or a mark for silence")
        inputDb = -12f
        settle()
        assertTrue(isAnythingAlongTheAxis(picture()))
        // The card's effect is switched off, or its rack is.
        runOnUiThread { effect.value = effect.value.copy(sounds = false) }
        settle()
        assertTrue(!isAnythingAlongTheAxis(picture()), "a bar or a mark for an effect that does not sound")
        runOnUiThread { effect.value = effect.value.copy(sounds = true, watchSlot = EffectUi.NO_WATCH) }
        settle()
        assertTrue(!isAnythingAlongTheAxis(picture()), "a bar or a mark for a card without a slot")
    }

    /** Spec FR-076, FR-048: the bar is information; under reduce motion it stands at the level of the frame. */
    @Test
    fun underReduceMotionTheBarStandsAtTheLevelOfTheFrame() = runComposeUiTest {
        effect.value = effect.value.copy(watchSlot = SLOT)
        mainClock.autoAdvance = false
        setPlot(reduceMotion = true, telemetry = readings)
        repeat(3) { mainClock.advanceTimeByFrame() }
        inputDb = -30f
        repeat(2) { mainClock.advanceTimeByFrame() }
        val image = picture()
        assertTrue(isBarAt(-32f, image), "no bar up to the level two frames after the reading")
        assertTrue(!isBarAt(-28f, image), "the bar beyond the level two frames after the reading")
        // The mark still holds the peak before it.
        assertTrue(isMarkAt(-12f, image), "under reduce motion the mark does not hold the peak")
    }

    /** Spec FR-076: the bar and the mark add no read of the engine: one a frame, with the marker and the meter. */
    @Test
    fun theInputLevelReadsTheEngineOncePerFrameWithTheMeter() = runComposeUiTest {
        setWatchedPlot()
        val frames = readings.frames
        repeat(10) {
            mainClock.advanceTimeByFrame()
            picture()
        }
        assertTrue(readings.frames - frames <= 10, "the engine was read for ${readings.frames - frames} frame times in ten frames")
    }

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        setPlot()
        plot().assertContentDescriptionEquals("Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB")
        runOnUiThread { show(CompressorSettings(thresholdDb = -24f, ratio = 2.5f, kneeDb = 0f, makeupDb = 5f)) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Compressor: threshold −24 dB, ratio 2.5 to 1, knee 0 dB, make-up 5 dB")
    }

    /** Spec FR-029: along the diagonal up to the threshold, flatter above it by the ratio, the diagonal dashed behind. */
    @Test
    fun drawsTheCurveOfItsSettingsOverTheDashedDiagonal() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        val image = picture()
        // Under the knee the curve is the diagonal itself; above the threshold it is a quarter as steep.
        for (x in listOf(0.1f, 0.3f, 0.5f)) assertCurveAt(x, x, image, "the default curve under the threshold")
        assertTrue(abs(height(default, 0.9f) - (0.7f + 0.2f / 4f)) < 0.002f, "the plot mathematics puts the curve at ${height(default, 0.9f)}")
        for (x in listOf(0.8f, 0.9f)) assertCurveAt(x, height(default, x), image, "the default curve above the threshold")
        assertNoCurveAt(0.9f, 0.9f, image, "on the diagonal above the threshold")
        val alongTheDiagonal = (0 until 50).map { 0.8f + it * 0.003f }.map { isDashAt(it, it, image) }
        assertTrue(alongTheDiagonal.any { it }, "no diagonal behind the curve")
        assertTrue(alongTheDiagonal.any { !it }, "the diagonal is not dashed")
    }

    @Test
    fun theCurveFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        val deeper = default.copy(thresholdDb = -36f, ratio = 8f)
        runOnUiThread { show(deeper) }
        waitForIdle()
        var image = picture()
        for (x in listOf(0.1f, 0.3f, 0.6f, 0.9f)) assertCurveAt(x, height(deeper, x), image, "at threshold −36 dB and 8:1")
        assertNoCurveAt(0.6f, height(default, 0.6f), image, "the default curve after the change")
        // The make-up lifts the whole curve, which is cut at the plot's top edge.
        val lifted = default.copy(makeupDb = 24f)
        runOnUiThread { show(lifted) }
        waitForIdle()
        image = picture()
        for (x in listOf(0.1f, 0.3f, 0.5f)) assertCurveAt(x, height(lifted, x), image, "with 24 dB of make-up")
        assertNoCurveAt(0.3f, 0.3f, image, "the unlifted curve")
        assertNoCurveAt(0.85f, 1.05f, image, "above the plot")
    }

    private fun compressor(settings: EffectSettings): CompressorSettings = settings as CompressorSettings

    /** Spec FR-029: a handle on the curve at the threshold sets Threshold when dragged sideways, and nothing else. */
    @Test
    fun draggingTheThresholdHandleSidewaysSetsThreshold() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        // A fifth of the plot to the left is 12 dB; how far up the finger wanders does not count.
        dragHandle(CompressorPlot.THRESHOLD, -0.2f, 0.2f, held = true)
        val lowered = compressor(adjusted.last())
        assertNear(-30f, lowered.thresholdDb, 0.5f, "Threshold a fifth of the plot to the left")
        assertEquals(default.copy(thresholdDb = lowered.thresholdDb), lowered, "the drag changed more than Threshold")
        assertEquals(0, settled, "the drag settled while the finger was down")
        assertEquals(listOf(true), heldCalls)
        letGo(CompressorPlot.THRESHOLD)
        assertEquals(1, settled, "one drag settles once")
        assertEquals(listOf(true, false), heldCalls)
        // The handle rides the curve: it stands where the new threshold is.
        val node = handle(CompressorPlot.THRESHOLD).getBoundsInRoot()
        val plot = plot().getBoundsInRoot()
        val expected = plot.left + SPACING.lg + (plot.right - plot.left - SPACING.lg * 2 - meterColumn) * ((lowered.thresholdDb + 60f) / 60f)
        assertTrue(abs(((node.left + node.right) / 2 - expected).value) <= 1f, "the threshold handle does not stand at the threshold")
    }

    /** Spec FR-029: a handle at the curve's right end sets Ratio when dragged up and down, and nothing else. */
    @Test
    fun draggingTheRatioHandleUpAndDownSetsRatio() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        // The right end leaves at −13.5 dB by default; a tenth of the plot higher it leaves at −7.5 dB, which 18 dB over the threshold reach at 12:7.
        dragHandle(CompressorPlot.RATIO, 0.1f, 0.1f)
        val gentler = compressor(adjusted.last())
        assertNear(18f / 10.5f, gentler.ratio, 0.08f, "Ratio with the curve's end a tenth of the plot higher")
        assertEquals(default.copy(ratio = gentler.ratio), gentler, "the drag changed more than Ratio")
        assertEquals(1, settled)
        dragHandle(CompressorPlot.RATIO, 0f, -0.9f)
        assertNear(20f, compressor(adjusted.last()).ratio, 1e-3f, "Ratio with the curve's end as low as it goes")
    }

    /** Spec FR-029: the ratio handle is offered while Threshold is at most −3 dB; nearer 0 dB the knob is the control. */
    @Test
    fun theRatioHandleIsAbsentAboveAThresholdOfMinusThreeDecibels() = runComposeUiTest {
        setPlot()
        handle(CompressorPlot.THRESHOLD).assertExists()
        handle(CompressorPlot.RATIO).assertExists()
        runOnUiThread { show(CompressorSettings(thresholdDb = -2.5f)) }
        waitForIdle()
        handle(CompressorPlot.THRESHOLD).assertExists()
        handle(CompressorPlot.RATIO).assertDoesNotExist()
        runOnUiThread { show(CompressorSettings(thresholdDb = -3f)) }
        waitForIdle()
        handle(CompressorPlot.RATIO).assertExists()
        // The threshold dragged to the right edge takes the ratio handle away under way and still settles once.
        dragHandle(CompressorPlot.THRESHOLD, 0.2f, 0f, held = true)
        assertNear(0f, compressor(adjusted.last()).thresholdDb, 1e-3f, "Threshold at the plot's right edge")
        handle(CompressorPlot.RATIO).assertDoesNotExist()
        letGo(CompressorPlot.THRESHOLD)
        assertEquals(1, settled)
        assertEquals(listOf(true, false), heldCalls)
    }

    /** Spec FR-020: a drag that starts on the empty part of the plot scrolls the rack and changes nothing. */
    @Test
    fun aDragBesideTheHandlesScrollsTheRackAndChangesNothing() = runComposeUiTest {
        setPlot()
        dragEmptyPlot(0.25f, 0.4f)
        assertTrue(scroll.value > 0, "a drag on the empty plot did not scroll the rack")
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
        val scrolled = scroll.value
        dragHandle(CompressorPlot.RATIO, 0f, 0.15f)
        assertEquals(scrolled, scroll.value, "the rack scrolled under a held handle")
    }

    /** Spec FR-020: a double tap on a handle returns its setting to its default. */
    @Test
    fun aDoubleTapReturnsAHandlesSettingToItsDefault() = runComposeUiTest {
        val set = CompressorSettings(thresholdDb = -30f, ratio = 8f, kneeDb = 12f)
        show(set)
        setPlot()
        handle(CompressorPlot.THRESHOLD).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(set.copy(thresholdDb = -18f)), chosen)
        handle(CompressorPlot.RATIO).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(set.copy(thresholdDb = -18f, ratio = 4f), chosen.last())
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
    }

    /** Spec FR-046, FR-066: a held or focused handle shows its value beside it; each is named by its owner, its effect and its setting. */
    @Test
    fun theHandlesAreNamedAndShowTheirValues() = runComposeUiTest {
        setPlot()
        handle(CompressorPlot.THRESHOLD)
            .assertContentDescriptionEquals("Track 1, Compressor, Threshold")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−18 dB"))
        handle(CompressorPlot.RATIO)
            .assertContentDescriptionEquals("Track 1, Compressor, Ratio")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "4 to 1"))
        assertNear(0.7f, handle(CompressorPlot.THRESHOLD).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, 0.002f, "the threshold as its handle's progress")
        readoutOf(CompressorPlot.THRESHOLD).assertDoesNotExist()
        handle(CompressorPlot.THRESHOLD).performTouchInput { down(center) }
        waitForIdle()
        readoutOf(CompressorPlot.THRESHOLD).assertTextEquals("−18.0dB")
        handle(CompressorPlot.THRESHOLD).performTouchInput { up() }
        waitForIdle()
        readoutOf(CompressorPlot.THRESHOLD).assertDoesNotExist()
        handle(CompressorPlot.RATIO).requestFocus()
        waitForIdle()
        readoutOf(CompressorPlot.RATIO).assertTextEquals("4:1")
    }

    /**
     * Spec SC-010, FR-046: a held handle's readout stands by it inside the plot and not over the other handle, at the
     * default and at the largest font size: at the default settings, at deeper ones, and with the threshold at −3 dB,
     * where the two handles stand almost on each other in the plot's top right corner. There the threshold's handle
     * lies over the ratio's middle, so each is marked by the keyboard focus, which shows its readout as a finger does.
     */
    @Test
    fun aHeldHandlesReadoutDoesNotCoverTheOtherHandleAtEitherFontSize() = runComposeUiTest {
        setPlot(reduceMotion = true)
        val handles = listOf(CompressorPlot.THRESHOLD, CompressorPlot.RATIO)
        val settings = listOf("the default" to CompressorSettings(), "a deeper" to Deeper)
        for (scale in listOf(1f, 2f)) {
            for ((name, set) in settings) {
                runOnUiThread {
                    fontScale.floatValue = scale
                    show(set)
                }
                waitForIdle()
                for (id in handles) assertHeldReadoutKeepsClearOf(id, handles - id, "$name compressor at $scale times the font size")
            }
            runOnUiThread { show(CompressorSettings(thresholdDb = -3f, ratio = 2f)) }
            waitForIdle()
            for (id in handles) assertFocusedReadoutKeepsClearOf(id, handles - id, "a threshold of −3 dB at $scale times the font size")
        }
        assertEquals(emptyList(), adjusted, "a press on a handle changed the settings")
    }

    /** Spec FR-019, FR-065: the threshold steps sideways by half a decibel and pages by six; the ratio steps up and down. */
    @Test
    fun theKeysStepPageAndReturnTheHandles() = runComposeUiTest {
        setPlot()
        handle(CompressorPlot.THRESHOLD).requestFocus()
        handle(CompressorPlot.THRESHOLD).performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(-17.5f, compressor(adjusted.last()).thresholdDb, "Threshold after Right")
        handle(CompressorPlot.THRESHOLD).performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals(-18f, compressor(adjusted.last()).thresholdDb, "Threshold after Left")
        handle(CompressorPlot.THRESHOLD).performKeyInput { pressKey(Key.PageUp) }
        assertEquals(-12f, compressor(adjusted.last()).thresholdDb, "Threshold after Page Up")
        handle(CompressorPlot.THRESHOLD).performKeyInput { pressKey(Key.MoveHome) }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(CompressorSettings()), chosen, "Home returns Threshold to its default")
        handle(CompressorPlot.RATIO).requestFocus()
        // The curve's end falls as the ratio rises: a step up is less ratio, a hundredth of its travel.
        handle(CompressorPlot.RATIO).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(CompressorSettings.Ratio.step(4f, -1), compressor(adjusted.last()).ratio, "Ratio after Up")
        assertTrue(compressor(adjusted.last()).ratio < 4f)
        assertEquals(4, stepSettled, "every step ends as a step")
        assertEquals(0, settled)
    }

    /** Spec FR-044: a jump of the settings (a preset, a reset, undo) glides from the shape on screen. */
    @Test
    fun aJumpOfTheSettingsGlides() = runComposeUiTest {
        setPlot()
        assertGlidesTo(Deeper, 0.85f)
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionAJumpIsShownAtOnce() = runComposeUiTest {
        setPlot(reduceMotion = true)
        assertShowsAtOnce(Deeper, 0.85f)
    }

    /** Spec FR-043: while a knob of the card is held the curve follows it in the same frame. */
    @Test
    fun whileAControlOfTheCardIsHeldThePlotFollowsAtOnce() = runComposeUiTest {
        setPlot()
        cardHeld = true
        assertShowsAtOnce(Deeper, 0.85f)
    }

    /** Spec FR-045: an opening card draws its curve in from the diagonal. */
    @Test
    fun anOpeningCardDrawsItsCurveInFromTheDiagonal() = runComposeUiTest {
        show(Deeper)
        assertDrawsIn(0.85f)
    }

    /** Spec FR-046: under a hovering pointer the plot shows the level in and the level out at the pointer. */
    @Test
    fun underAHoveringPointerThePlotShowsTheValuesThere() = runComposeUiTest {
        setPlot()
        val place = placeOf(0.4f, 0.75f)
        plot().performMouseInput { moveTo(place) }
        waitForIdle()
        hoverReadout().assertTextEquals("In −36.0dB · Out −15.0dB")
        plot().performMouseInput { exit() }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        val default = CompressorSettings()
        val image = miniature()
        for (x in listOf(0.1f, 0.4f, 0.95f)) assertTrue(isMiniatureCurveAt(x, height(default, x), image), "no curve in the miniature at $x")
        assertTrue(!isMiniatureCurveAt(0.95f, 0.95f, image), "the miniature's curve is the diagonal")
    }

    private companion object {
        /** A jump away from the default: a lower threshold and a steeper ratio. */
        val Deeper = CompressorSettings(thresholdDb = -36f, ratio = 8f)

        /** The slot of the engine's readings the card watches. */
        const val SLOT = 3

        /** The share of a pixel the marker's colour covers where the marker is drawn; a grid line's tint is far below it. */
        const val MARKER = 0.6f
    }
}
