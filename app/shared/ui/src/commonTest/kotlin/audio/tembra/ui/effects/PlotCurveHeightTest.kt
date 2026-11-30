package audio.tembra.ui.effects

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.core.effects.plot.PlotFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The height of a scratch curve at a position, and at a rising row of positions in one walk (feature 013, spec FR-030,
 * FR-073): what the marker on a compressor's curve and the spectrum behind an equaliser's read from the curve on
 * screen each frame. The row reads what the single position reads, number for number, and both read what the toolkit's
 * finished curve reads.
 */
class PlotCurveHeightTest {

    /** Ninety-six positions from edge to edge, as an equaliser's spectrum reads them, and one beyond each edge. */
    private val positions = FloatArray(98) { (it - 0.5f) / 96f }
    private val heights = FloatArray(positions.size)

    private fun assertRowReadsWhatEachPositionReads(curve: MutableCurve, what: String) {
        curve.heightsAt(positions, positions.size, heights)
        val finished = curve.toCurve()
        for (index in positions.indices) {
            assertEquals(curve.heightAt(positions[index]), heights[index], "$what: position ${positions[index]}")
            assertEquals(finished.yAt(positions[index]), heights[index], 1e-4f, "$what against the finished curve: position ${positions[index]}")
        }
    }

    @Test
    fun aRowOfPositionsReadsAnEqualisersCurveAsEachPositionAloneDoes() {
        val frame = PlotFrame()
        EqPlot.fill(EqSettings.Default, frame)
        assertRowReadsWhatEachPositionReads(frame.curves[0], "a flat equaliser")

        val shaped = EqSettings.Default
            .withBand(0) { it.copy(type = EqBandType.LowCut, frequencyHz = 90f) }
            .withBand(1) { it.copy(frequencyHz = 1000f, gainDb = 12f, width = 8f) }
            .withBand(2) { it.copy(type = EqBandType.Notch, frequencyHz = 3000f) }
            .withBand(3) { it.copy(gainDb = -9f) }
        EqPlot.fill(shaped, frame)
        assertRowReadsWhatEachPositionReads(frame.curves[0], "four bands")
        // The boost is read where it stands: the level the four bands give at 1 kHz, near +12 dB.
        frame.curves[0].heightsAt(floatArrayOf(PlotAxis.frequency(1000f)), 1, heights)
        val level = EqPlot.levelDb(shaped, 1000f)
        assertTrue(level > 11f && level < 12f, "the four bands give $level dB at 1 kHz")
        assertEquals(PlotAxis.decibel(level, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB), heights[0], 0.005f, "the curve at 1 kHz")
    }

    @Test
    fun aRowReadsACurveOfLinesAndBendsToo() {
        val curve = MutableCurve()
        curve.moveTo(0.1f, 0.2f)
        curve.lineTo(0.3f, 0.6f)
        curve.quadTo(0.4f, 0.9f, 0.5f, 0.6f)
        curve.cubicTo(0.6f, 0.3f, 0.7f, 0.3f, 0.9f, 0.8f)

        assertRowReadsWhatEachPositionReads(curve, "a line, a quadratic and a cubic segment")
        // Beyond its ends a curve has the height of the end.
        curve.heightsAt(floatArrayOf(0f, 0.05f, 0.95f, 1f), 4, heights)
        assertEquals(listOf(0.2f, 0.2f, 0.8f, 0.8f), heights.take(4))
    }

    @Test
    fun aCurveOfOnePointHasItsHeightEverywhereAndAnEmptyOneNone() {
        val curve = MutableCurve()
        curve.heightsAt(positions, positions.size, heights)
        assertTrue(heights.all { it.isNaN() }, "an empty curve has a height")

        curve.moveTo(0.4f, 0.7f)
        curve.heightsAt(positions, positions.size, heights)
        assertTrue(heights.all { it == 0.7f })
    }

    @Test
    fun onlyTheAskedPositionsAreWritten() {
        val curve = MutableCurve()
        curve.moveTo(0f, 0.25f)
        curve.lineTo(1f, 0.75f)
        heights.fill(-1f)

        curve.heightsAt(positions, 3, heights)

        assertTrue(heights.drop(3).all { it == -1f })
        assertEquals(0.25f, heights[0])
    }
}
