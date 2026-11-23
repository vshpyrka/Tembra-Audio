package audio.tembra.ui.effects

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.core.effects.plot.ReverbPlot
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The reverb's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Reverb"; T087, T096; spec
 * FR-032, FR-066, FR-067): level against time, the plain sound as a bar at the left edge, the pre-delay as a dashed
 * marker with its time under it, the ring as a lavender curve falling from the marker and the highs' as a fainter one
 * that ends sooner, following the settings; its description in words; the same curve in the miniature. Semantics before
 * pixels; the pixels are read where the plot mathematics puts the picture.
 *
 * The settings here are wide ones, so that every part stands clear of the others: a ring of 4 s after 100 ms, at 80 %.
 */
@OptIn(ExperimentalTestApi::class)
class ReverbPlotTest : PlotTest(Wide, EffectsCopy.reverb) {

    /** Where the time [seconds] lies across the plot. */
    private fun across(seconds: Float): Float = PlotAxis.time(seconds)

    /** The ring's level [seconds] after it began. */
    private fun ring(settings: ReverbSettings, seconds: Float): Float = settings.mix * 10f.pow(-3f * seconds / settings.decaySeconds)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        show(ReverbSettings())
        setPlot()
        plot().assertContentDescriptionEquals("Reverb: decay 1.8 s, pre-delay 20 ms, damping 40 %, mix 25 %")
        runOnUiThread { show(Wide) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Reverb: decay 4 s, pre-delay 100 ms, damping 80 %, mix 80 %")
    }

    /** Spec FR-032: the plain sound's bar, the gap closed by the labelled marker, the ring falling from it to silence. */
    @Test
    fun drawsThePlainSoundThePreDelaysMarkerAndTheRingFallingFromIt() = runComposeUiTest {
        setPlot()
        val image = picture()
        // The plain sound: a bar at the left edge as high as what Mix leaves of it.
        assertReferenceAt(0f, 0.1f, image, "the plain sound's bar")
        assertNoReferenceAt(0f, 0.4f, image, "above the plain sound's bar")
        // The ring, a tenth, three tenths and six tenths of its way down.
        for (part in listOf(0.1f, 0.3f, 0.6f)) {
            val seconds = Wide.decaySeconds * part
            val x = across(0.1f + seconds)
            assertTrue(abs(curveHeight(Wide, x) - ring(Wide, seconds)) < 0.01f, "the plot mathematics puts the ring at ${curveHeight(Wide, x)}, not ${ring(Wide, seconds)}")
            assertCurveAt(x, ring(Wide, seconds), image, "the ring after $seconds s")
        }
        assertNoCurveAt(across(0.05f), 0.5f, image, "in the gap before the ring")
        assertNoCurveAt(across(6f), 0f, image, "after the ring has ended")
        // The marker: dashed, over the plot's height, with its time written under it.
        val marker = across(0.1f)
        val alongTheMarker = (0 until 60).map { 0.1f + it * 0.01f }.map { isDashAt(marker, it, image) }
        assertTrue(alongTheMarker.any { it }, "no marker at the pre-delay")
        assertTrue(alongTheMarker.any { !it }, "the marker is not dashed")
        assertTrue(isLabelledUnder(marker, image), "the marker's time is not written under it")
        assertTrue(!isLabelledUnder(across(3f), image), "something is written under the plot away from the marker")
    }

    /** Spec FR-032: a second, fainter curve for the high pitches ends sooner as Damping grows and lies on the first at 0 %. */
    @Test
    fun theHighsCurveEndsSoonerWithDampingAndLiesOnTheRingWithout() = runComposeUiTest {
        setPlot()
        // A tenth of the highs' own way down: 0.128 s after the ring began, where the ring itself is still far above.
        val x = across(0.1f + 0.128f)
        val highs = curveHeight(Wide, x, curve = 1)
        assertTrue(abs(highs - ring(Wide, 0.4f)) < 0.01f, "the plot mathematics puts the highs at $highs")
        assertTrue(curveHeight(Wide, x) - highs > 0.15f, "the ring is not clear of the highs' curve at $x")
        var image = picture()
        assertReferenceAt(x, highs, image, "the highs' curve")
        assertNoCurveAt(x, highs, image, "the ring where the highs' curve runs")
        runOnUiThread { show(Wide.copy(damping = 0f)) }
        waitForIdle()
        image = picture()
        assertNoReferenceAt(x, highs, image, "the highs' curve at Damping 0 %")
        assertCurveAt(x, curveHeight(Wide, x), image, "the ring at Damping 0 %")
    }

    @Test
    fun thePictureFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val short = ReverbSettings(decaySeconds = 1f, preDelayMs = 200f, damping = 0f, mix = 0.5f)
        runOnUiThread { show(short) }
        waitForIdle()
        val image = picture()
        assertReferenceAt(0f, 0.4f, image, "the plain sound's bar at Mix 50 %")
        for (part in listOf(0.1f, 0.3f)) {
            val seconds = short.decaySeconds * part
            assertCurveAt(across(0.2f + seconds), ring(short, seconds), image, "the shorter ring after $seconds s")
        }
        assertNoCurveAt(across(0.1f + 0.4f), ring(Wide, 0.4f), image, "the old ring")
        assertTrue(isLabelledUnder(across(0.2f), image), "the marker's time did not move with the marker")
    }

    private fun reverb(settings: EffectSettings): ReverbSettings = settings as ReverbSettings

    /** Spec FR-032: the ring's end sets Decay when dragged sideways, the marker Pre-delay, the ring's start Mix up and down; each nothing else. */
    @Test
    fun eachHandleSetsItsOwnSetting() = runComposeUiTest {
        setPlot()
        // The ring's end, on the baseline at 4.1 s: a fifth of the plot to the right the ring ends that much later.
        val end = across(4.1f) + 0.2f
        dragHandle(ReverbPlot.DECAY, 0.2f, 0.3f, held = true)
        val longer = reverb(adjusted.last())
        assertNear(PlotAxis.timeAt(end) - 0.1f, longer.decaySeconds, 0.15f, "Decay with the ring's end a fifth of the plot later")
        assertEquals(Wide.copy(decaySeconds = longer.decaySeconds), longer, "the drag changed more than Decay")
        assertEquals(0, settled, "the drag settled while the finger was down")
        assertEquals(listOf(true), heldCalls)
        letGo(ReverbPlot.DECAY)
        assertEquals(1, settled)
        assertEquals(listOf(true, false), heldCalls)
        // The marker at 100 ms, by its handle: at the foot of its line while the ring starts as high as 80 %.
        dragHandle(ReverbPlot.PRE_DELAY, 0.03f, -0.3f)
        val later = reverb(adjusted.last())
        assertNear(PlotAxis.timeAt(across(0.1f) + 0.03f) * 1000f, later.preDelayMs, 8f, "Pre-delay with the marker further right")
        assertEquals(longer.copy(preDelayMs = later.preDelayMs), later, "the drag changed more than Pre-delay")
        // The ring's start, on the marker at the height Mix sets.
        dragHandle(ReverbPlot.MIX, 0.2f, -0.3f)
        val drier = reverb(adjusted.last())
        assertNear(0.5f, drier.mix, 0.02f, "Mix with the ring's start three tenths of the plot lower")
        assertEquals(later.copy(mix = drier.mix), drier, "the drag changed more than Mix")
        assertEquals(3, settled, "each drag settles once")
    }

    /**
     * The marker's handle and the ring's start share the marker's line. At every Mix, in a plot [height] tall, the two
     * stand on that line far enough apart that neither's centre lies in the other's touch box, and a finger that comes
     * down on the centre of either drags that one and changes its setting alone.
     */
    private fun ComposeUiTest.assertTheMarkersHandleAndTheRingsStartAreEachTakenHoldOf(height: Dp?) {
        show(Wide.copy(mix = 0.25f))
        setPlot(reduceMotion = true, height = height)
        for (mix in listOf(0f, 0.25f, 0.5f, 0.6f, 0.85f, 1f)) {
            val from = Wide.copy(mix = mix)
            runOnUiThread { show(from) }
            waitForIdle()
            val marker = handle(ReverbPlot.PRE_DELAY).getUnclippedBoundsInRoot()
            val start = handle(ReverbPlot.MIX).getUnclippedBoundsInRoot()
            assertTrue(abs((marker.left - start.left).value) <= 1f, "at Mix $mix the two handles do not stand on the marker's line: $marker and $start")
            val apart = abs((marker.top - start.top).value)
            assertTrue(apart >= 22f + 1f, "at Mix $mix the two handles' centres are $apart dp apart: one lies in the other's 44 dp box")
            adjusted.clear()
            dragHandle(ReverbPlot.PRE_DELAY, 0.03f, 0f)
            val later = reverb(adjusted.last())
            assertTrue(later.preDelayMs > from.preDelayMs + 10f, "at Mix $mix a drag from the marker's handle left Pre-delay at ${later.preDelayMs} ms")
            assertEquals(from.copy(preDelayMs = later.preDelayMs), later, "at Mix $mix a drag from the marker's handle changed more than Pre-delay")
            runOnUiThread { show(from) }
            waitForIdle()
            adjusted.clear()
            // Towards the middle of the plot, a tenth of its height.
            val way = if (mix > 0.5f) -0.1f else 0.1f
            dragHandle(ReverbPlot.MIX, 0f, way)
            val moved = reverb(adjusted.last())
            assertNear(mix + way, moved.mix, 0.03f, "at Mix $mix, Mix after a drag from the ring's start")
            assertEquals(from.copy(mix = moved.mix), moved, "at Mix $mix a drag from the ring's start changed more than Mix")
        }
    }

    /** Found by T096: above about 83 % Mix the ring's start lay over the marker's handle at the plot's top and took its touch; at 100 % nothing of it was left. */
    @Test
    fun atEveryMixTheMarkersHandleAndTheRingsStartAreEachTakenHoldOf() = runComposeUiTest {
        assertTheMarkersHandleAndTheRingsStartAreEachTakenHoldOf(height = null)
    }

    /** The same in the least plot a card gives, 120 dp, where the unit square is 80 dp tall. */
    @Test
    fun inTheLeastPlotTheMarkersHandleAndTheRingsStartAreEachTakenHoldOf() = runComposeUiTest {
        assertTheMarkersHandleAndTheRingsStartAreEachTakenHoldOf(height = PlotDefaults.MinHeight)
    }

    /**
     * Spec SC-010, FR-046: a held handle's readout stands by it inside the plot and over neither of the other two, at
     * the default and at the largest font size: with the wide ring, whose marker's handle stands at the foot of its
     * line, with the default one, and with a short ring after a long pre-delay, whose three handles crowd the plot's left.
     */
    @Test
    fun aHeldHandlesReadoutCoversNoOtherHandleAtEitherFontSize() = runComposeUiTest {
        setPlot(reduceMotion = true)
        val handles = listOf(ReverbPlot.DECAY, ReverbPlot.PRE_DELAY, ReverbPlot.MIX)
        val crowded = ReverbSettings(decaySeconds = 0.3f, preDelayMs = 150f, damping = 0.4f, mix = 0.4f)
        for ((name, settings) in listOf("the wide ring" to Wide, "the default ring" to ReverbSettings(), "the crowded ring" to crowded)) {
            for (scale in listOf(1f, 2f)) {
                runOnUiThread {
                    fontScale.floatValue = scale
                    show(settings)
                }
                waitForIdle()
                for (id in handles) assertHeldReadoutKeepsClearOf(id, handles - id, "$name at $scale times the font size")
            }
        }
        assertEquals(emptyList(), adjusted, "a press on a handle changed the settings")
    }

    /** Spec FR-020: a drag that starts on the empty part of the plot scrolls the rack and changes nothing. */
    @Test
    fun aDragBesideTheHandlesScrollsTheRackAndChangesNothing() = runComposeUiTest {
        setPlot()
        dragEmptyPlot(0.8f, 0.5f)
        assertTrue(scroll.value > 0, "a drag on the empty plot did not scroll the rack")
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
        val scrolled = scroll.value
        dragHandle(ReverbPlot.MIX, 0f, -0.3f)
        assertEquals(scrolled, scroll.value, "the rack scrolled under a held handle")
    }

    /** Spec FR-020: a double tap on a handle returns its setting to its default. */
    @Test
    fun aDoubleTapReturnsAHandlesSettingToItsDefault() = runComposeUiTest {
        setPlot()
        handle(ReverbPlot.DECAY).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(Wide.copy(decaySeconds = 1.8f)), chosen)
        handle(ReverbPlot.MIX).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(Wide.copy(decaySeconds = 1.8f, mix = 0.25f), chosen.last())
        handle(ReverbPlot.PRE_DELAY).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(Wide.copy(decaySeconds = 1.8f, mix = 0.25f, preDelayMs = 20f), chosen.last())
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
    }

    /** Spec FR-046, FR-066: a held or focused handle shows its value beside it; each is named by its owner, its effect and its setting. */
    @Test
    fun theHandlesAreNamedAndShowTheirValues() = runComposeUiTest {
        setPlot()
        handle(ReverbPlot.DECAY)
            .assertContentDescriptionEquals("Track 1, Reverb, Decay")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "4 s"))
        handle(ReverbPlot.PRE_DELAY)
            .assertContentDescriptionEquals("Track 1, Reverb, Pre-delay")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 ms"))
        handle(ReverbPlot.MIX)
            .assertContentDescriptionEquals("Track 1, Reverb, Mix")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "80 %"))
        readoutOf(ReverbPlot.DECAY).assertDoesNotExist()
        handle(ReverbPlot.DECAY).performTouchInput { down(center) }
        waitForIdle()
        readoutOf(ReverbPlot.DECAY).assertTextEquals("4 s")
        handle(ReverbPlot.DECAY).performTouchInput { up() }
        waitForIdle()
        readoutOf(ReverbPlot.DECAY).assertDoesNotExist()
        handle(ReverbPlot.MIX).requestFocus()
        waitForIdle()
        readoutOf(ReverbPlot.MIX).assertTextEquals("80 %")
    }

    /** Spec FR-019, FR-065: the times step by a hundredth of their travel and page by a tenth; Mix by one per cent and ten. */
    @Test
    fun theKeysStepAndPageTheHandles() = runComposeUiTest {
        setPlot()
        handle(ReverbPlot.DECAY).requestFocus()
        handle(ReverbPlot.DECAY).performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(ReverbSettings.Decay.step(4f, 1), reverb(adjusted.last()).decaySeconds, "Decay after Right")
        assertTrue(reverb(adjusted.last()).decaySeconds > 4f)
        handle(ReverbPlot.MIX).requestFocus()
        handle(ReverbPlot.MIX).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.81f, reverb(adjusted.last()).mix, 1e-4f, "Mix after Up")
        handle(ReverbPlot.MIX).performKeyInput { pressKey(Key.PageDown) }
        assertNear(0.71f, reverb(adjusted.last()).mix, 1e-4f, "Mix after Page Down")
        assertEquals(3, stepSettled)
        assertEquals(0, settled)
    }

    /** Spec FR-044, FR-061: a preset glides; with the clock frozen the frame in the middle lies between the two rings. */
    @Test
    fun aPresetShowsAMiddleFrameBetweenTheTwoRings() = runComposeUiTest {
        val plate = EffectPresets.of(EffectType.Reverb).first { it.name == "Plate" }.settings
        setPlot()
        assertGlidesTo(plate, across(0.5f))
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionAJumpIsShownAtOnce() = runComposeUiTest {
        setPlot(reduceMotion = true)
        assertShowsAtOnce(ReverbSettings(), across(0.5f))
    }

    /** Spec FR-043: while a knob of the card is held the curve follows it in the same frame. */
    @Test
    fun whileAControlOfTheCardIsHeldThePlotFollowsAtOnce() = runComposeUiTest {
        setPlot()
        cardHeld = true
        assertShowsAtOnce(ReverbSettings(), across(0.5f))
    }

    /** Spec FR-045: an opening card draws its ring in from none. */
    @Test
    fun anOpeningCardDrawsItsRingInFromNone() = runComposeUiTest {
        assertDrawsIn(across(0.5f))
    }

    /** Spec FR-046: under a hovering pointer the plot shows the time and the level at the pointer. */
    @Test
    fun underAHoveringPointerThePlotShowsTheValuesThere() = runComposeUiTest {
        setPlot()
        val place = placeOf(0.5f, 0.5f)
        plot().performMouseInput { moveTo(place) }
        waitForIdle()
        hoverReadout().assertTextEquals("3 s · 50 %")
        plot().performMouseInput { exit() }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        val image = miniature()
        for (part in listOf(0.1f, 0.3f)) {
            val seconds = Wide.decaySeconds * part
            assertTrue(isMiniatureCurveAt(across(0.1f + seconds), ring(Wide, seconds), image), "no ring in the miniature after $seconds s")
        }
        assertTrue(!isMiniatureCurveAt(across(0.05f), 0.5f, image), "the miniature draws a ring before the pre-delay")
    }

    private companion object {
        val Wide = ReverbSettings(decaySeconds = 4f, preDelayMs = 100f, damping = 0.8f, mix = 0.8f)
    }
}
