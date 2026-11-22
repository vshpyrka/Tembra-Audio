package audio.tembra.ui.effects

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.v2.runComposeUiTest
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotAxis
import kotlin.math.abs
import kotlin.test.Test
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
        for (hz in listOf(100f, 1200f, 5000f, 15_000f)) assertCurveAt(across(hz), up(presence, hz), image, "the curve at $hz Hz")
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
        for (hz in listOf(150f, 400f, 3000f)) assertCurveAt(across(hz), up(cut, hz), image, "the cut's curve at $hz Hz")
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
}
