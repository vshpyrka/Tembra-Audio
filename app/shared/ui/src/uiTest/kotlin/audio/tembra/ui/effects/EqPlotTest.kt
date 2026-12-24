package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.designsystem.luminance
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The equaliser's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Parametric EQ"; T087,
 * T096; spec FR-025, FR-066, FR-067): the level change against pitch as one lavender curve with the area to the 0 dB
 * line tinted, on a grid with its five pitch labels, following the settings; its description in words; the same curve
 * in the miniature. Semantics before pixels; the pixels are read where the plot mathematics puts the curve.
 */
@OptIn(ExperimentalTestApi::class)
class EqPlotTest : PlotTest(EqSettings.Default, EffectsCopy.parametricEq) {

    private val presence = EqSettings.Default.withBand(2) { it.copy(gainDb = 12f) }

    /** Where [hz] lies across the plot, and where the level of [settings] there lies up it. */
    private fun across(hz: Float): Float = PlotAxis.frequency(hz)

    private fun up(settings: EqSettings, hz: Float): Float = PlotAxis.decibel(EqPlot.levelDb(settings, hz), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        setPlot()
        plot().assertContentDescriptionEquals("Parametric EQ: band 1 low shelf 100 Hz 0 dB, band 2 bell 400 Hz 0 dB, band 3 bell 2.5 kHz 0 dB, band 4 high shelf 8 kHz 0 dB")
        runOnUiThread { show(EqSettings.Default.withBand(0) { it.copy(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24) }.withBand(3) { it.copy(on = false) }) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Parametric EQ: band 1 low cut 80 Hz 24 dB per octave, band 2 bell 400 Hz 0 dB, band 3 bell 2.5 kHz 0 dB, band 4 off")
    }

    /** Spec FR-024, FR-025: a new equaliser is flat, its curve on the 0 dB line across the whole plot. */
    @Test
    fun aFlatEqualiserDrawsItsCurveOnTheZeroLine() = runComposeUiTest {
        setPlot()
        val image = picture()
        for (hz in listOf(30f, 200f, 1000f, 5000f, 15_000f)) assertCurveAt(across(hz), 0.5f, image, "the flat curve at $hz Hz")
        assertNoCurveAt(across(1000f), 0.75f, image, "above the flat curve")
        assertNoCurveAt(across(1000f), 0.25f, image, "below the flat curve")
    }

    /** Spec FR-025: the combined effect of the bands as one curve, the area between it and the 0 dB line tinted. */
    @Test
    fun aRaisedBandLiftsTheCurveAndTintsTheAreaUnderIt() = runComposeUiTest {
        setPlot()
        assertTrue(colorAt(across(2500f), 0.7f, picture()).curve() < BARE, "a flat equaliser has a tinted area")
        runOnUiThread { show(presence) }
        waitForIdle()
        val image = picture()
        // +12 dB at the band's own frequency: two thirds of the way from the 0 dB line to the top.
        assertTrue(abs(up(presence, 2500f) - 30f / 36f) < 0.002f, "the plot mathematics puts +12 dB at ${up(presence, 2500f)}")
        for (hz in listOf(60f, 1200f, 5000f, 15_000f)) assertCurveAt(across(hz), up(presence, hz), image, "the curve at $hz Hz")
        assertNoCurveAt(across(2500f), 0.5f, image, "the 0 dB line under the raised band")
        // The area: the curve's colour at the faint grid tint's opacity, between the 0 dB line and the curve only.
        val tinted = colorAt(across(2500f), 0.7f, image).curve()
        assertTrue(tinted > 0.08f && tinted < 0.2f, "the area under the curve is not tinted as the grid is: $tinted")
        assertTrue(colorAt(across(2500f), 0.95f, image).curve() < BARE, "the tint goes on above the curve")
        assertTrue(colorAt(across(2500f), 0.3f, image).curve() < BARE, "the tint goes on below the 0 dB line")
    }

    /** Spec FR-025: lines at 0, ±6 and ±12 dB, the 0 dB line the stronger, and labels at 20 Hz, 100 Hz, 1 kHz, 10 kHz and 20 kHz. */
    @Test
    fun drawsItsGridAndLabelsEveryPitchLine() = runComposeUiTest {
        // A raised shelf takes the curve off the 0 dB line at the left, where that line is then seen.
        show(presence.withBand(0) { it.copy(gainDb = 9f) })
        setPlot()
        val image = picture()
        // Between two upright lines, above every line and the curve: the plot's bare ground.
        assertTrue(colorAt(across(300f), 0.9f, image).grid() < BARE, "a line where the grid has none")
        for (db in listOf(-12f, -6f, 6f, 12f)) {
            val line = colorAt(across(300f), PlotAxis.decibel(db, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB), image).grid()
            assertTrue(line > LINE, "no line at $db dB: $line")
        }
        val zero = colorAt(across(40f), 0.5f, image).grid()
        val faint = colorAt(across(40f), PlotAxis.decibel(-6f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB), image).grid()
        assertTrue(zero > faint + 0.03f, "the 0 dB line is not the stronger: $zero against $faint")
        for (hz in listOf(100f, 1000f, 10_000f)) {
            val line = colorAt(across(hz), 0.9f, image).grid()
            assertTrue(line > LINE, "no line at $hz Hz: $line")
        }
        for (hz in listOf(20f, 100f, 1000f, 10_000f, 20_000f)) assertTrue(isLabelledUnder(across(hz), image), "no label under the line at $hz Hz")
        assertTrue(!isLabelledUnder(across(300f), image), "something is written between the lines' labels")
    }

    @Test
    fun aCutFallsOutOfThePlotAndABandThatIsOffChangesNothing() = runComposeUiTest {
        val cut = EqSettings.Default.withBand(0) { it.copy(type = EqBandType.LowCut, frequencyHz = 200f, slope = EqSlope.Db24) }
        show(cut)
        setPlot()
        var image = picture()
        for (hz in listOf(150f, 700f, 4500f)) assertCurveAt(across(hz), up(cut, hz), image, "the cut's curve at $hz Hz")
        // Far below the cut's frequency the level is under the plot: nothing is drawn below the square.
        assertTrue(up(cut, 40f) < -0.2f, "the cut is still inside the plot at 40 Hz")
        assertNoCurveAt(across(40f), 0.5f, image, "the 0 dB line under the cut")
        assertNoCurveAt(across(40f), -0.08f, image, "under the square")
        runOnUiThread { show(cut.withBand(0) { it.copy(on = false) }) }
        waitForIdle()
        image = picture()
        assertCurveAt(across(40f), 0.5f, image, "with the cut switched off the curve is flat")
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        show(presence)
        setMiniature()
        val image = miniature()
        for (hz in listOf(100f, 2500f, 15_000f)) assertTrue(isMiniatureCurveAt(across(hz), up(presence, hz), image), "no curve in the miniature at $hz Hz")
        assertTrue(!isMiniatureCurveAt(across(2500f), 0.5f, image), "the miniature's curve is flat")
    }

    private fun band(settings: EffectSettings, index: Int): EqBand = (settings as EqSettings).bands[index]

    /** Selects the band at [index] as its row would, before the plot is set. */
    private fun select(index: Int) {
        effect.value = effect.value.copy(selectedBand = index)
    }

    /** How bright the inside of the node [id] is drawn: beside its number and within its rim, to the left and to the right. */
    private fun ComposeUiTest.centreOf(id: String): Float {
        val image = handle(id).captureToImage().toPixelMap()
        val beside = dp(4.5.dp).roundToInt()
        return (image[image.width / 2 - beside, image.height / 2].luminance() + image[image.width / 2 + beside, image.height / 2].luminance()) / 2f
    }

    /** Spec FR-027: dragging a node sets its band's frequency (sideways) and gain (up and down) together, and nothing else. */
    @Test
    fun draggingANodeSetsItsBandsFrequencyAndGainTogether() = runComposeUiTest {
        show(presence)
        setPlot()
        dragHandle(BAND_3, 0.1f, -0.25f, held = true)
        val moved = adjusted.last() as EqSettings
        // A tenth of the plot to the right is three tenths of a decade; a quarter down is 9 dB.
        assertNear(2500f * 10f.pow(0.3f), moved.bands[2].frequencyHz, 150f, "band 3's frequency")
        assertNear(3f, moved.bands[2].gainDb, 0.4f, "band 3's gain")
        assertEquals(presence.withBand(2) { moved.bands[2] }, moved, "the drag changed more than band 3's frequency and gain")
        assertEquals(presence.bands[2].copy(frequencyHz = moved.bands[2].frequencyHz, gainDb = moved.bands[2].gainDb), moved.bands[2])
        assertEquals(0, settled, "the drag settled while the finger was down")
        assertEquals(listOf(true), heldCalls)
        letGo(BAND_3)
        assertEquals(1, settled, "one drag settles once")
        assertEquals(listOf(true, false), heldCalls)
        // The node stays inside the plot however far the finger goes.
        dragHandle(BAND_3, 0.6f, -0.9f)
        val held = adjusted.last() as EqSettings
        assertNear(20_000f, held.bands[2].frequencyHz, 1f, "band 3's frequency at the plot's right edge")
        assertNear(-18f, held.bands[2].gainDb, 1e-3f, "band 3's gain at the plot's bottom edge")
    }

    /** Spec FR-025: the node of a type without a gain stays on the 0 dB line and sets the frequency alone. */
    @Test
    fun theNodeOfACutMovesAlongTheZeroLineOnly() = runComposeUiTest {
        val cut = EqSettings.Default.withBand(0) { it.copy(type = EqBandType.LowCut, gainDb = 4f) }
        show(cut)
        setPlot()
        dragHandle(BAND_1, 0.1f, 0.3f)
        val moved = adjusted.last() as EqSettings
        assertNear(100f * 10f.pow(0.3f), moved.bands[0].frequencyHz, 8f, "the cut's frequency")
        assertEquals(4f, moved.bands[0].gainDb, "a cut keeps the gain it holds")
        val node = handle(BAND_1).getBoundsInRoot()
        val plot = plot().getBoundsInRoot()
        val zeroLine = plot.top + SPACING.md + (plot.bottom - plot.top - SPACING.md - SPACING.lg) / 2
        assertTrue(abs(((node.top + node.bottom) / 2 - zeroLine).value) <= 1f, "the cut's node left the 0 dB line")
    }

    /** Spec FR-026: one band is selected by a tap on its node, and the selected band's node shows its readout beside it. */
    @Test
    fun aTapOnANodeSelectsItsBandWhichThenShowsItsReadout() = runComposeUiTest {
        show(presence)
        setPlot()
        readoutOf(BAND_3).assertDoesNotExist()
        handle(BAND_3).performTouchInput { down(center) }
        waitForIdle()
        assertEquals(listOf(2), selected, "a press on band 3's node")
        readoutOf(BAND_3).assertTextEquals("2.5 kHz · +12.0dB")
        handle(BAND_3).performTouchInput { up() }
        waitForIdle()
        // Let go, the node of the selected band keeps its readout.
        readoutOf(BAND_3).assertTextEquals("2.5 kHz · +12.0dB")
        assertEquals(emptyList(), adjusted, "a tap changed the settings")
        handle(BAND_2).performTouchInput {
            down(center)
            up()
        }
        waitForIdle()
        assertEquals(listOf(2, 1), selected, "a quick tap on band 2's node")
        readoutOf(BAND_2).assertTextEquals("400 Hz · +0.0dB")
        readoutOf(BAND_3).assertDoesNotExist()
        // The readout follows the band's values.
        runOnUiThread { show(presence.withBand(1) { it.copy(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24) }) }
        waitForIdle()
        readoutOf(BAND_2).assertTextEquals("80 Hz · 24 dB/oct")
    }

    /**
     * Spec SC-010, FR-026, FR-046: the selected band's readout, and a held node's, stands by its node inside the plot
     * and over no other band's node, whichever band it is, at the default and at the largest font size, at 360 dp. (On
     * the screenshots of 2026-11-23 it stood beside node 1 and covered node 2, and at the largest font nodes 2 and 3.)
     * A flat equaliser, its four nodes level, at both sizes; then one whose nodes stand at every height.
     */
    @Test
    fun aBandsReadoutCoversNoOtherNodeAtEitherFontSize() = runComposeUiTest {
        setPlot(reduceMotion = true)
        val nodes = (0 until EqSettings.BANDS).map(EqPlot::nodeId)
        // Close together on the left at three heights, and one in the plot's top right corner.
        val scattered = EqSettings.Default
            .withBand(0) { it.copy(gainDb = 15f) }
            .withBand(1) { it.copy(frequencyHz = 160f, gainDb = -15f) }
            .withBand(2) { it.copy(frequencyHz = 300f, gainDb = 4f) }
            .withBand(3) { it.copy(frequencyHz = 16_000f, gainDb = 18f) }
        for ((settings, scale, name) in listOf(Triple(EqSettings.Default, 1f, "the flat"), Triple(EqSettings.Default, 2f, "the flat"), Triple(scattered, 1f, "the scattered"))) {
            runOnUiThread {
                fontScale.floatValue = scale
                show(settings)
            }
            for (band in nodes.indices) {
                val what = "band ${band + 1} of $name equaliser at $scale times the font size"
                runOnUiThread { effect.value = effect.value.copy(selectedBand = band) }
                waitForIdle()
                assertReadoutKeepsClearOf(nodes[band], nodes - nodes[band], "$what, selected")
                assertHeldReadoutKeepsClearOf(nodes[band], nodes - nodes[band], what)
            }
        }
        assertEquals(emptyList(), adjusted, "a press on a node changed the settings")
    }

    /** The node beside the selected band's is not under its readout: it takes a drag of its own, and its band alone changes. */
    @Test
    fun theNodeBesideTheSelectedBandsStillTakesADrag() = runComposeUiTest {
        setPlot(reduceMotion = true)
        for (scale in listOf(1f, 2f)) {
            runOnUiThread {
                fontScale.floatValue = scale
                show(EqSettings.Default)
                effect.value = effect.value.copy(selectedBand = 0)
            }
            waitForIdle()
            readoutOf(BAND_1).assertTextEquals("100 Hz · +0.0dB")
            adjusted.clear()
            selected.clear()
            dragHandle(BAND_2, 0.1f, 0.2f)
            assertEquals(listOf(1), selected, "at $scale times the font size the press on node 2 selected $selected")
            val moved = adjusted.last()
            assertNear(7.2f, band(moved, 1).gainDb, 0.6f, "band 2's gain a fifth of the plot higher, at $scale times the font size")
            assertTrue(band(moved, 1).frequencyHz > 600f, "band 2's frequency a tenth of the plot on: ${band(moved, 1).frequencyHz} Hz")
            assertEquals(EqSettings.Default.withBand(1) { band(moved, 1) }, moved, "the drag on node 2 changed another band")
        }
    }

    /** Spec FR-025: each band has a numbered node, and the node of a band that is off is hollow. */
    @Test
    fun theNodeOfABandThatIsOffIsHollow() = runComposeUiTest {
        // Both off the curve, which would run through a hollow node on it: band 2 is off and band 3 lifts the curve elsewhere.
        show(presence.withBand(1) { it.copy(on = false, gainDb = -9f) })
        setPlot()
        val on = centreOf(BAND_3)
        val off = centreOf(BAND_2)
        assertTrue(on > 0.45f, "the centre of a band's node is not filled: $on")
        assertTrue(off < on - 0.25f, "the node of a band that is off is as filled as one that is on: $off against $on")
        runOnUiThread { show(presence.withBand(1) { it.copy(on = true, gainDb = -9f) }) }
        waitForIdle()
        assertTrue(centreOf(BAND_2) > 0.45f, "a band switched on again keeps its hollow node")
    }

    /** Spec FR-027: the wheel over a node sets its band's width, a twelfth of the travel a notch, and makes the band the selected one. */
    @Test
    fun theWheelOverANodeSetsItsBandsWidth() = runComposeUiTest {
        show(presence)
        select(2)
        setPlot()
        handle(BAND_3).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        val width = EqSettings.width(2)
        val narrower = width.valueOf(width.travelOf(1f) + 1f / 12f)
        assertNear(narrower, band(adjusted.last(), 2).width, 1e-3f, "band 3's width a notch away from the user")
        assertEquals(presence.withBand(2) { it.copy(width = band(adjusted.last(), 2).width) }, adjusted.last(), "the notch changed more than the width")
        assertEquals(1, stepSettled, "a notch ends as a step")
        assertEquals(0, settled)
        assertEquals(0, scroll.value, "the wheel over a node scrolled the rack")
        handle(BAND_3).performMouseInput { scroll(1f) }
        waitForIdle()
        assertNear(1f, band(adjusted.last(), 2).width, 1e-3f, "band 3's width a notch back")
        // Over another band's node the wheel is that band's, which becomes the selected one.
        handle(BAND_2).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertNear(narrower, band(adjusted.last(), 1).width, 1e-3f, "band 2's width")
        assertEquals(listOf(1), selected)
        // A shelf has neither a width nor a slope: the notch is its handle's own step, half a decibel.
        handle(BAND_1).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(0.5f, band(adjusted.last(), 0).gainDb, "the shelf's gain a notch up")
        assertEquals(1f, band(adjusted.last(), 0).width, "a shelf's width was changed")
    }

    /** Spec FR-027: a two-finger pinch on the plot sets the selected band's width, as one undo step, and never scrolls the rack. */
    @Test
    fun aPinchSetsTheSelectedBandsWidth() = runComposeUiTest {
        show(presence)
        select(2)
        setPlot()
        val left = placeOf(0.4f, 0.15f)
        val right = placeOf(0.6f, 0.15f)
        val farLeft = placeOf(0.3f, 0.15f)
        val farRight = placeOf(0.7f, 0.15f)
        // The fingers twice as far apart: the bell twice as wide, which is half the figure.
        plot().performTouchInput { pinch(left, farLeft, right, farRight) }
        waitForIdle()
        assertNear(0.5f, band(adjusted.last(), 2).width, 0.03f, "band 3's width after the fingers went twice as far apart")
        assertEquals(presence.withBand(2) { it.copy(width = band(adjusted.last(), 2).width) }, adjusted.last(), "the pinch changed more than the width")
        assertEquals(1, settled, "one pinch is one undo step")
        assertEquals(listOf(true, false), heldCalls, "the card was not told of the pinch")
        assertEquals(0, scroll.value, "a pinch scrolled the rack")
        plot().performTouchInput { pinch(farLeft, left, farRight, right) }
        waitForIdle()
        assertNear(1f, band(adjusted.last(), 2).width, 0.06f, "band 3's width after the fingers came back")
        assertEquals(2, settled)
    }

    @Test
    fun withoutASelectedBandAPinchChangesNothing() = runComposeUiTest {
        show(presence)
        setPlot()
        val left = placeOf(0.4f, 0.15f)
        val right = placeOf(0.6f, 0.15f)
        val farLeft = placeOf(0.3f, 0.15f)
        val farRight = placeOf(0.7f, 0.15f)
        plot().performTouchInput { pinch(left, farLeft, right, farRight) }
        waitForIdle()
        assertEquals(emptyList(), adjusted)
        assertEquals(emptyList(), chosen)
        assertEquals(0, settled)
        assertEquals(emptyList(), heldCalls)
    }

    /** Spec FR-027: on a selected cut the wheel and the pinch toggle its slope. */
    @Test
    fun aPinchOrTheWheelOnASelectedCutTogglesItsSlope() = runComposeUiTest {
        val cut = presence.withBand(0) { it.copy(type = EqBandType.LowCut) }
        show(cut)
        select(0)
        setPlot()
        handle(BAND_1).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(cut.withBand(0) { it.copy(slope = EqSlope.Db24) }), chosen, "a notch over the cut's node")
        handle(BAND_1).performMouseInput { scroll(-1f) }
        waitForIdle()
        assertEquals(EqSlope.Db12, band(chosen.last(), 0).slope, "a second notch")
        assertEquals(emptyList(), adjusted, "a slope is a choice, not an adjustment")
        val left = placeOf(0.4f, 0.15f)
        val right = placeOf(0.6f, 0.15f)
        val farLeft = placeOf(0.3f, 0.15f)
        val farRight = placeOf(0.7f, 0.15f)
        plot().performTouchInput { pinch(left, farLeft, right, farRight) }
        waitForIdle()
        assertEquals(3, chosen.size, "one pinch toggles the slope once: $chosen")
        assertEquals(EqSlope.Db24, band(chosen.last(), 0).slope, "the slope after the pinch")
        assertEquals(0, settled, "a choice is an undo step by itself")
        assertEquals(0, scroll.value)
    }

    /** Spec FR-027: a double tap on a node returns its gain to 0 dB and keeps its frequency. */
    @Test
    fun aDoubleTapOnANodeReturnsItsGainToZero() = runComposeUiTest {
        val moved = presence.withBand(2) { it.copy(frequencyHz = 3200f) }
        show(moved)
        setPlot()
        handle(BAND_3).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(moved.withBand(2) { it.copy(gainDb = 0f) }), chosen)
        assertEquals(listOf<Set<SettingKey>>(setOf(SettingKey.of(EqSettings.gain(2)))), homed, "the double tap names the gain it moved, and not the frequency it keeps")
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
    }

    /**
     * Feature 015 (spec FR-041; contracts/document-and-session.md §5 rule 7): a node that its gain's curve holds away
     * from 0 dB is taken from where it is seen, so a double tap names the gain as moved also where the stored gain is
     * 0 dB already and the settings it reports are the stored ones.
     */
    @Test
    fun aDoubleTapOnANodeItsCurveHoldsNamesTheGainAlsoWhereTheStoredGainIsZero() = runComposeUiTest {
        val stored = presence.withBand(2) { it.copy(gainDb = 0f) }
        effect.value = effect.value.copy(settings = stored, followed = stored.withBand(2) { it.copy(gainDb = 9f) })
        setPlot()
        handle(BAND_3).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(stored), chosen, "the node's home is 0 dB, which the effect holds already")
        assertEquals(listOf<Set<SettingKey>>(setOf(SettingKey.of(EqSettings.gain(2)))), homed)
        assertEquals(emptyList(), adjusted)
    }

    /**
     * Feature 015 (spec FR-041; contracts/document-and-session.md §5 rule 7): a node is taken with its gain as the
     * gain's curve shows it, and a step to the side names the frequency alone, so the gain keeps its automation.
     */
    @Test
    fun aStepToTheSideOnANodeItsGainsCurveHoldsNamesTheFrequencyAlone() = runComposeUiTest {
        val stored = presence.withBand(2) { it.copy(gainDb = 0f) }
        effect.value = effect.value.copy(settings = stored, followed = stored.withBand(2) { it.copy(gainDb = 9f) })
        // The rack does not answer: the node stays where its curve shows it.
        echo = false
        setPlot()
        handle(BAND_3).requestFocus()
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionRight) }
        assertNear(2500f * 2f.pow(1f / 12f), band(adjusted.single(), 2).frequencyHz, 1f, "a semitone up")
        assertEquals(9f, band(adjusted.single(), 2).gainDb, "the node was not taken with the gain its curve shows")
        assertEquals(listOf<Set<SettingKey>>(setOf(SettingKey.of(EqSettings.frequency(2)))), handled)
    }

    /**
     * And a step that takes the gain from where its curve shows it onto the gain the effect holds already names the
     * gain: the settings reported are the stored ones, and the gain is handed over all the same.
     */
    @Test
    fun aStepOfANodesGainOntoTheStoredGainNamesTheGain() = runComposeUiTest {
        val stored = presence.withBand(2) { it.copy(gainDb = 8.5f) }
        effect.value = effect.value.copy(settings = stored, followed = stored.withBand(2) { it.copy(gainDb = 9f) })
        echo = false
        setPlot()
        handle(BAND_3).requestFocus()
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals(listOf<EffectSettings>(stored), adjusted, "half a decibel down from the gain on show is the stored gain")
        assertEquals(listOf<Set<SettingKey>>(setOf(SettingKey.of(EqSettings.gain(2)))), handled)
    }

    /** Spec FR-019, FR-065: Left and Right move a node by a semitone, Up and Down by half a decibel, the pages by 6 dB, Home to 0 dB. */
    @Test
    fun theKeysStepPageAndReturnANode() = runComposeUiTest {
        show(presence)
        setPlot()
        handle(BAND_3).requestFocus()
        handle(BAND_3).assertIsFocused()
        readoutOf(BAND_3).assertTextEquals("2.5 kHz · +12.0dB")
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionRight) }
        assertNear(2500f * 2f.pow(1f / 12f), band(adjusted.last(), 2).frequencyHz, 1f, "a semitone up")
        assertEquals(12f, band(adjusted.last(), 2).gainDb)
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionLeft) }
        assertNear(2500f, band(adjusted.last(), 2).frequencyHz, 1f, "a semitone back")
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals(11.5f, band(adjusted.last(), 2).gainDb, "half a decibel down")
        handle(BAND_3).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(12f, band(adjusted.last(), 2).gainDb, "half a decibel up")
        handle(BAND_3).performKeyInput { pressKey(Key.PageDown) }
        assertEquals(6f, band(adjusted.last(), 2).gainDb, "a page down")
        assertEquals(5, stepSettled, "every key ends as a step")
        handle(BAND_3).performKeyInput { pressKey(Key.MoveHome) }
        waitForIdle()
        assertEquals(0f, band(chosen.single(), 2).gainDb, "Home returns the gain to 0 dB")
        assertEquals(0, settled)
        assertEquals(5, stepSettled)
    }

    /** Spec FR-066: a node is called by its band, exposes its frequency as its progress and its gain through two named actions. */
    @Test
    fun aNodeIsNamedByItsBandAndOffersItsGainAsTwoActions() = runComposeUiTest {
        show(presence.withBand(0) { it.copy(type = EqBandType.LowCut) })
        setPlot()
        handle(BAND_3)
            .assertContentDescriptionEquals("Track 1, Parametric EQ, band 3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2.5 kHz, +12 dB"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val node = handle(BAND_3).fetchSemanticsNode()
        assertNear(across(2500f), node.config[SemanticsProperties.ProgressBarRangeInfo].current, 0.002f, "the node's frequency as its progress")
        val actions = node.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Raise gain", "Lower gain"), actions.map { it.label })
        runOnUiThread { actions.first().action() }
        waitForIdle()
        assertEquals(12.5f, band(adjusted.last(), 2).gainDb, "the action raises the gain by a step")
        assertEquals(1, stepSettled)
        // A cut has no gain to raise.
        handle(BAND_1)
            .assertContentDescriptionEquals("Track 1, Parametric EQ, band 1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 Hz, 12 dB per octave"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        for (id in listOf(BAND_1, BAND_2, BAND_3, BAND_4)) handle(id).assertHeightIsEqualTo(44.dp).assertWidthIsEqualTo(44.dp)
    }

    /** Spec FR-044: a jump of the settings (a type chip, a preset, undo) glides from the shape on screen. */
    @Test
    fun aJumpOfTheSettingsGlides() = runComposeUiTest {
        setPlot()
        assertGlidesTo(presence, across(GLIDE_HZ))
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionAJumpIsShownAtOnce() = runComposeUiTest {
        setPlot(reduceMotion = true)
        assertShowsAtOnce(presence, across(GLIDE_HZ))
    }

    /** Spec FR-043: while a knob of the card is held the curve follows it in the same frame. */
    @Test
    fun whileAControlOfTheCardIsHeldThePlotFollowsAtOnce() = runComposeUiTest {
        setPlot()
        cardHeld = true
        assertShowsAtOnce(presence, across(GLIDE_HZ))
    }

    /** Spec FR-045: an opening card draws its curve in from the flat line. */
    @Test
    fun anOpeningCardDrawsItsCurveInFromTheFlatLine() = runComposeUiTest {
        show(presence)
        assertDrawsIn(across(GLIDE_HZ))
    }

    /** Spec FR-046: under a hovering pointer the plot shows the pitch and the level change at the pointer. */
    @Test
    fun underAHoveringPointerThePlotShowsTheValuesThere() = runComposeUiTest {
        show(presence)
        setPlot()
        val below = placeOf(across(3200f), 0.25f)
        val onANode = placeOf(across(2500f), 30f / 36f)
        plot().performMouseInput { moveTo(below) }
        waitForIdle()
        hoverReadout().assertTextEquals("3.2 kHz · −9.0dB")
        plot().performMouseInput { moveTo(onANode) }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
        plot().performMouseInput { exit() }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
    }

    // --- The playing sound's spectrum behind the curve (the owner's session of 2026-11-24; spec FR-073, FR-076; T179) ----

    // Written by the test and read where the plot reads the session, on the main thread.
    @Volatile
    private var entering: (band: Int) -> Float = { SpectrumTelemetry.FLOOR_DB }

    @Volatile
    private var holdsBands = true
    private val spectrum = ScriptedSpectrumTelemetry { slot, into ->
        val held = slot == SLOT && holdsBands
        if (held) {
            for (band in into.indices) into[band] = entering(band)
        }
        held
    }

    /** A bell of +12 dB at 1 kHz, and the same band cutting as much. */
    private val boost = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 1000f, gainDb = 12f) }
    private val cut = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 1000f, gainDb = -12f) }

    /** The band that holds [hz], and the middle of a band on the pitch axis in Hz. */
    private fun bandOf(hz: Float): Int = (across(hz) * SpectrumTelemetry.BANDS).toInt()

    private fun centreOf(band: Int): Float = SpectrumTelemetry.bandCentreHz(band)

    /** Where a level stands on the spectrum's own scale: −84 dB at the plot's bottom edge, 0 dB at its top. */
    private fun heightOf(db: Float): Float = (db + 84f) / 84f

    /** What the display's tilt adds at [hz]: 4.5 dB for every octave above 1 kHz. */
    private fun tilt(hz: Float): Float = 4.5f * log2(hz / 1000f)

    /** The plot of a card that watches the session's bands in [SLOT], under a frozen clock, drawn in and at rest. */
    private fun ComposeUiTest.setWatchedPlot(reduceMotion: Boolean = false) {
        effect.value = effect.value.copy(watchSlot = SLOT)
        mainClock.autoAdvance = false
        setPlot(reduceMotion = reduceMotion, spectrum = spectrum)
        settle()
    }

    /**
     * Lets a glide and the shape's fall run on by [millis], the plot drawn a few times on the way and at the end: taking
     * the picture is what draws it on a device, where a step of the clock draws nothing.
     */
    private fun ComposeUiTest.settle(millis: Long = DURATION_MILLIS * 2) {
        repeat(4) {
            mainClock.advanceTimeBy(millis / 4)
            picture()
        }
    }

    private fun ComposeUiTest.frames(count: Int = 2) {
        repeat(count) { mainClock.advanceTimeByFrame() }
    }

    /**
     * The plot as it is now without its spectrum: the session holds no bands for two frames, and holds them again
     * afterwards. The shape then starts from nothing, so this is taken before the sound is followed.
     */
    private fun ComposeUiTest.bare(): PixelMap {
        holdsBands = false
        frames()
        val image = picture()
        holdsBands = true
        return image
    }

    private fun differ(one: Color, other: Color): Boolean =
        abs(one.red - other.red) > SEEN || abs(one.green - other.green) > SEEN || abs(one.blue - other.blue) > SEEN

    /**
     * The height of the spectrum's top in the pixel column of the unit position [x]: the highest row of the unit square
     * in which [image] is not the [bare] plot. Not a number where the spectrum changed nothing.
     */
    private fun ComposeUiTest.spectrumTop(x: Float, image: PixelMap, bare: PixelMap): Float {
        val column = pixelOf(x, 0f, image).x.toInt().coerceIn(0, image.width - 1)
        val top = pixelOf(x, 1f, image).y
        val bottom = pixelOf(x, 0f, image).y
        for (row in top.toInt()..bottom.toInt()) {
            if (differ(image[column, row], bare[column, row])) return (bottom - row) / (bottom - top)
        }
        return Float.NaN
    }

    /** Whether the spectrum changed any pixel of the plot. */
    private fun isSpectrumAnywhere(image: PixelMap, bare: PixelMap): Boolean {
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (differ(image[x, y], bare[x, y])) return true
            }
        }
        return false
    }

    /** Spec FR-073: the spectrum of the sound stands on the plot's own pitch axis: a tone at 1 kHz is a peak at 1 kHz. */
    @Test
    fun aToneAtOneKilohertzIsAPeakAtOneKilohertzOnThePlotsPitchAxis() = runComposeUiTest {
        val band = bandOf(1000f)
        entering = { if (it == band) -30f else -76f }
        setWatchedPlot()
        val bare = bare()
        frames()
        val image = picture()

        assertNear(heightOf(-30f + tilt(centreOf(band))), spectrumTop(across(centreOf(band)), image, bare), SPECTRUM_TOLERANCE, "the tone's peak")
        // The highest column of the whole shape is the tone's.
        var highest = 0f
        var highestAt = Float.NaN
        for (step in 0..400) {
            val top = spectrumTop(step / 400f, image, bare)
            if (!top.isNaN() && top > highest) {
                highest = top
                highestAt = step / 400f
            }
        }
        assertTrue(abs(highestAt - across(1000f)) <= 1f / SpectrumTelemetry.BANDS, "the shape is highest at $highestAt, not at 1 kHz (${across(1000f)})")
        // Three bands to either side the shape is back at the level of the quiet bands.
        for (away in listOf(-3, 3)) {
            val hz = centreOf(band + away)
            assertNear(heightOf(-76f + tilt(hz)), spectrumTop(across(hz), image, bare), SPECTRUM_TOLERANCE, "the shape at $hz Hz")
        }
    }

    /**
     * Spec FR-073: the sound is shown as it leaves the equaliser. A boost of 12 dB lifts the shape where it acts by
     * 12 dB of the spectrum's own scale, a seventh of the plot's height, and a cut lowers it by as much.
     */
    @Test
    fun aBoostLiftsTheShapeWhereItActsAndACutLowersIt() = runComposeUiTest {
        entering = { -44f }
        val x = across(1000f)
        setWatchedPlot()
        var bare = bare()
        frames()
        val flat = spectrumTop(x, picture(), bare)
        assertNear(heightOf(-44f), flat, SPECTRUM_TOLERANCE, "the shape at 1 kHz through a flat equaliser")

        runOnUiThread { show(boost) }
        settle()
        bare = bare()
        frames()
        var image = picture()
        assertNear(flat + 12f / 84f, spectrumTop(x, image, bare), SPECTRUM_TOLERANCE, "the shape under a boost of 12 dB")
        // Three octaves below the band nothing changed.
        assertNear(heightOf(-44f + tilt(125f)), spectrumTop(across(125f), image, bare), SPECTRUM_TOLERANCE, "the shape at 125 Hz beside the boost")

        runOnUiThread { show(cut) }
        settle()
        bare = bare()
        frames()
        image = picture()
        assertNear(flat - 12f / 84f, spectrumTop(x, image, bare), SPECTRUM_TOLERANCE, "the shape under a cut of 12 dB")
    }

    /** Spec FR-073, contracts/effects-ui.md: the display's tilt, 4.5 dB an octave about 1 kHz, so that music reads level. */
    @Test
    fun theShapeIsTiltedFourAndAHalfDecibelsAnOctaveAboutOneKilohertz() = runComposeUiTest {
        entering = { -30f }
        setWatchedPlot()
        val bare = bare()
        frames()
        val image = picture()

        val middle = spectrumTop(across(1000f), image, bare)
        assertNear(heightOf(-30f), middle, SPECTRUM_TOLERANCE, "a level at 1 kHz stands where the scale puts it")
        assertNear(middle + 9f / 84f, spectrumTop(across(4000f), image, bare), SPECTRUM_TOLERANCE, "two octaves above 1 kHz")
        assertNear(middle - 9f / 84f, spectrumTop(across(250f), image, bare), SPECTRUM_TOLERANCE, "two octaves below 1 kHz")
    }

    /** Spec FR-073: the shape rises with the sound at once and falls back smoothly, 18 dB a second. */
    @Test
    fun theShapeRisesWithTheSoundAtOnceAndFallsBackEighteenDecibelsASecond() = runComposeUiTest {
        entering = { -40f }
        val x = across(1000f)
        setWatchedPlot()
        val bare = bare()
        frames()
        assertNear(heightOf(-40f), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "the shape at rest")

        entering = { -10f }
        mainClock.advanceTimeByFrame()
        assertNear(heightOf(-10f), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "the shape one frame after the sound grew louder")

        val loud = mainClock.currentTime
        entering = { -70f }
        settle(1000)
        var fallen = 18f * (mainClock.currentTime - loud) / 1000f
        assertTrue(fallen in 17.5f..19.5f, "the clock went on by ${mainClock.currentTime - loud} ms")
        assertNear(heightOf(-10f - fallen), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "the shape a second after the sound grew quieter")
        settle(1000)
        fallen = 18f * (mainClock.currentTime - loud) / 1000f
        assertNear(heightOf(-10f - fallen), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "the shape two seconds after")
        // The fall ends at the sound's own level.
        settle(2000)
        assertNear(heightOf(-70f), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "the shape when it has come down")
    }

    /** Spec FR-073: when the sound stops the shape sinks away, within the time its whole scale takes at 18 dB a second, and then nothing is drawn. */
    @Test
    fun whenTheSoundStopsTheShapeSinksAwayAndThenNothingIsDrawn() = runComposeUiTest {
        // Full scale in every band: at 4 kHz the shape stands at the plot's top edge.
        entering = { 0f }
        setWatchedPlot()
        val bare = bare()
        frames()
        assertNear(1f, spectrumTop(across(4000f), picture(), bare), SPECTRUM_TOLERANCE, "a full-scale band")

        // The equaliser's sound stops: the session still holds bands, every one at the floor.
        val stopped = mainClock.currentTime
        entering = { SpectrumTelemetry.FLOOR_DB }
        settle(2000)
        val sinking = spectrumTop(across(4000f), picture(), bare)
        assertTrue(sinking > 0.4f && sinking < 0.75f, "two seconds after the sound stopped the shape at 4 kHz stands at $sinking: it sinks, it does not vanish or stay")
        // 84 dB at 18 dB a second, and two frames for the last step.
        val gone = stopped + ceil(84_000.0 / 18.0).toLong() + 2 * FRAME_MILLIS
        mainClock.advanceTimeBy(gone - mainClock.currentTime)
        assertTrue(mainClock.currentTime - stopped < 4750, "the clock went on by ${mainClock.currentTime - stopped} ms")
        assertTrue(!isSpectrumAnywhere(picture(), bare), "the shape is still drawn 84 / 18 seconds after the sound stopped")
        // The sound returns: the shape is back with the next frame.
        entering = { -30f }
        mainClock.advanceTimeByFrame()
        assertNear(heightOf(-30f), spectrumTop(across(1000f), picture(), bare), SPECTRUM_TOLERANCE, "the shape when the sound returned")
    }

    /** Spec FR-076: without a slot nothing is read or drawn; while the session holds no bands nothing is drawn. */
    @Test
    fun withoutASlotNothingIsReadAndWithoutBandsNothingIsDrawn() = runComposeUiTest {
        entering = { -20f }
        mainClock.autoAdvance = false
        setPlot(spectrum = spectrum)
        settle()
        val plain = picture()
        assertEquals(0, spectrum.reads, "a card without a slot read the spectrum")

        // With a slot the shape is there, read from the card's own slot.
        runOnUiThread { effect.value = effect.value.copy(watchSlot = SLOT) }
        frames()
        assertTrue(isSpectrumAnywhere(picture(), plain), "a card with a slot and bands shows no spectrum")
        assertEquals(SLOT, spectrum.lastSlot)
        // The session holds no bands (the transport closed, or the first reading still on its way): nothing, at once.
        holdsBands = false
        frames()
        assertTrue(!isSpectrumAnywhere(picture(), plain), "a spectrum is drawn while the session holds no bands")
        holdsBands = true
        frames()
        assertTrue(isSpectrumAnywhere(picture(), plain))
        // The effect is switched off, or its rack is: its plot has no slot and reads nothing more.
        runOnUiThread { effect.value = effect.value.copy(sounds = false) }
        frames()
        assertTrue(!isSpectrumAnywhere(picture(), plain), "a spectrum is drawn for an effect that does not sound")
        var reads = spectrum.reads
        settle(200)
        assertEquals(reads, spectrum.reads, "an effect that does not sound read the spectrum")
        // A ninth watcher has no slot.
        runOnUiThread { effect.value = effect.value.copy(sounds = true, watchSlot = EffectUi.NO_WATCH) }
        frames()
        reads = spectrum.reads
        settle(200)
        assertTrue(!isSpectrumAnywhere(picture(), plain), "a spectrum is drawn for a card without a slot")
        assertEquals(reads, spectrum.reads, "a card without a slot read the spectrum")
    }

    /** Spec FR-074: a spectrum is the equaliser's alone. A compressor's card holds a slot too and never reads the bands. */
    @Test
    fun aCompressorsCardNeverReadsTheSpectrum() = runComposeUiTest {
        entering = { -20f }
        effect.value = effect.value.copy(
            type = EffectType.Compressor, name = EffectsCopy.compressor, settings = EffectSettings.defaultOf(EffectType.Compressor), watchSlot = SLOT,
        )
        mainClock.autoAdvance = false
        setPlot(spectrum = spectrum)
        settle()
        settle(500)

        assertEquals(0, spectrum.reads, "a compressor's plot read the spectrum")
    }

    /**
     * Spec FR-073: the shape lies behind the curve. Where the curve crosses it the curve's own pixels are what they are
     * without it, and so are the nodes'; beside the curve, above and below, the shape is there; under the unit square,
     * where the labels stand, there is none of it. (The fill is the curve's own tint, so a pixel the stroke covers whole
     * could not tell which of the two lies on top: that the curve does is the plot's structure, the shape's layer under
     * the picture's.)
     */
    @Test
    fun theCurveAndItsNodesAreUnchangedWhereTheShapeLiesBehindThem() = runComposeUiTest {
        // At −10 dB the shape stands well above the flat curve from 40 Hz up.
        entering = { -10f }
        setWatchedPlot()
        val bare = bare()
        frames()
        val image = picture()
        val beside = dp(4.dp).roundToInt()
        for (hz in listOf(60f, 200f, 1000f, 5000f, 15_000f)) {
            val at = pixelOf(across(hz), 0.5f, image)
            val column = at.x.toInt()
            var solid = 0
            for (row in at.y.toInt() - probe()..at.y.toInt() + probe()) {
                if (bare[column, row].curve() < SOLID) continue
                solid++
                assertEquals(bare[column, row], image[column, row], "the curve's pixel at $hz Hz, row $row, with the shape behind it")
            }
            assertTrue(solid > 0, "no pixel of the curve's stroke at $hz Hz")
            assertTrue(differ(image[column, at.y.toInt() - beside], bare[column, at.y.toInt() - beside]), "no shape just above the curve at $hz Hz")
            assertTrue(differ(image[column, at.y.toInt() + beside], bare[column, at.y.toInt() + beside]), "no shape just below the curve at $hz Hz")
        }
        // A node, inside its rim.
        val inside = dp(5.dp).roundToInt()
        for (band in EqSettings.Default.bands) {
            val at = pixelOf(across(band.frequencyHz), 0.5f, image)
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val x = at.x.toInt() + dx
                    val y = at.y.toInt() + dy - inside
                    assertEquals(bare[x, y], image[x, y], "the node at ${band.frequencyHz} Hz with the shape behind it")
                }
            }
        }
        // Under the unit square, where the labels stand, the plot is what it was.
        val under = pixelOf(0f, 0f, image).y.toInt() + 2
        for (y in under until image.height) {
            for (x in 0 until image.width) {
                assertEquals(bare[x, y], image[x, y], "the shape reaches under the unit square at ($x, $y)")
            }
        }
    }

    /** Spec FR-073: the curve's change is read from the curve on screen, so the shape follows it through a glide. */
    @Test
    fun inTheMiddleOfAGlideTheShapeIsLiftedByTheCurveOnScreen() = runComposeUiTest {
        entering = { -60f }
        val x = across(1000f)
        setWatchedPlot()
        // Under the 0 dB line there is nothing of the curve's colour in this column but the shape: its top is read from the picture alone.
        fun top(image: PixelMap): Float {
            val column = pixelOf(x, 0f, image).x.toInt()
            val bottom = pixelOf(x, 0f, image).y
            for (row in pixelOf(x, 0.47f, image).y.toInt()..bottom.toInt()) {
                if (image[column, row].curve() > SEEN) return (bottom - row) / (bottom - pixelOf(x, 1f, image).y)
            }
            return Float.NaN
        }
        assertNear(heightOf(-60f), top(picture()), SPECTRUM_TOLERANCE, "the shape through the flat equaliser")

        runOnUiThread { show(boost) }
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val image = picture()
        // What the curve on screen adds at 1 kHz, from where it is drawn in this very picture.
        val drawn = PlotAxis.decibelAt(drawnHeight(x, image), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        assertTrue(drawn > 2f && drawn < 10f, "half way through the glide the curve at 1 kHz stands at $drawn dB")
        assertNear(heightOf(-60f + drawn), top(image), SPECTRUM_TOLERANCE, "the shape half way through the glide")

        settle()
        assertNear(heightOf(-48f), top(picture()), SPECTRUM_TOLERANCE, "the shape after the glide")
    }

    /** Spec FR-076, FR-048: the shape is information and keeps moving under reduce motion, with the same rise and fall. */
    @Test
    fun underReduceMotionTheShapeStillFollowsTheSound() = runComposeUiTest {
        entering = { -40f }
        val x = across(1000f)
        setWatchedPlot(reduceMotion = true)
        val bare = bare()
        frames()
        entering = { -10f }
        mainClock.advanceTimeByFrame()
        assertNear(heightOf(-10f), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "under reduce motion the shape did not rise with the sound")

        val loud = mainClock.currentTime
        entering = { -70f }
        settle(1000)
        val fallen = 18f * (mainClock.currentTime - loud) / 1000f
        assertNear(heightOf(-10f - fallen), spectrumTop(x, picture(), bare), SPECTRUM_TOLERANCE, "under reduce motion the shape did not fall back smoothly")
    }

    /** Spec FR-017, FR-076: a collapsed card holds no plot; its miniature is the curve alone and the bands are never read for it. */
    @Test
    fun aCollapsedCardsMiniatureNeverShowsTheSpectrum() = runComposeUiTest {
        entering = { -10f }
        // A collapsed card holds no slot; even one that did would have nothing to read it with.
        effect.value = effect.value.copy(open = false, watchSlot = SLOT)
        mainClock.autoAdvance = false
        setContent {
            Themed(reduceMotion = false) {
                Box(Modifier.width(WIDTH)) {
                    EffectCard(
                        effect = effect.value,
                        index = INDEX,
                        callbacks = callbacks,
                        telemetry = RackFixtures.NoTelemetry,
                        spectrum = spectrum,
                        layout = RackLayout(columns = 1, singleOpen = true, plotBeside = false),
                        tempo = Tempo.Default,
                        signature = TimeSignature.Default,
                        owner = OWNER,
                    )
                }
            }
        }
        repeat(4) { mainClock.advanceTimeBy(DURATION_MILLIS / 2) }
        val before = onNodeWithTag(EffectsTestTags.cardPicture(INDEX), useUnmergedTree = true).captureToImage().toPixelMap()
        repeat(4) { mainClock.advanceTimeBy(DURATION_MILLIS / 2) }
        val after = onNodeWithTag(EffectsTestTags.cardPicture(INDEX), useUnmergedTree = true).captureToImage().toPixelMap()

        plot().assertDoesNotExist()
        assertEquals(0, spectrum.reads, "a collapsed card read the spectrum")
        assertTrue(!isSpectrumAnywhere(after, before), "the miniature changed with the sound")
        // The miniature is the flat curve and nothing under it.
        val under = miniaturePixelOf(0.5f, 0.2f, after)
        assertTrue(after[under.x.toInt(), under.y.toInt()].curve() < BARE, "something is drawn under the miniature's curve")
    }

    private companion object {
        val BAND_1 = EqPlot.nodeId(0)
        val BAND_2 = EqPlot.nodeId(1)
        val BAND_3 = EqPlot.nodeId(2)
        val BAND_4 = EqPlot.nodeId(3)

        /** A pitch on the raised band's flank, clear of every node: where a glide of the curve is read. */
        const val GLIDE_HZ = 1800f

        /** The reading slot of the card whose spectrum is tested. */
        const val SLOT = 3

        /** How far a height of the shape read from the picture may be from the level's own, in the unit square: 1.7 dB of the spectrum's 84. */
        const val SPECTRUM_TOLERANCE = 0.02f

        /** Two pictures differ in a pixel when a channel differs by more than this: a third of the shape's fill at its faintest. */
        const val SEEN = 0.03f

        /** As much of the curve's colour as only a pixel has that the stroke covers whole. */
        const val SOLID = 0.995f

        /** A frame of the test clock. */
        const val FRAME_MILLIS = 16L
    }
}
