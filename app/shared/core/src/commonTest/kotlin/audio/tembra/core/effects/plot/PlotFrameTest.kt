package audio.tembra.core.effects.plot

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * The picture a plot builder fills and a plot draws (feature 013; data-model.md §1, `core.effects.plot`): one mutable
 * frame per plot, filled in place, with arrays of a fixed size so that two frames can be blended number by number.
 */
class PlotFrameTest {

    private fun assertSamePicture(expected: PlotFrame, actual: PlotFrame) {
        assertEquals(expected.curveCount, actual.curveCount)
        for (index in expected.curves.indices) assertEquals(expected.curves[index].toCurve(), actual.curves[index].toCurve(), "curve $index")
        assertEquals(expected.pointCount, actual.pointCount)
        assertEquals(expected.handleCount, actual.handleCount)
        assertContentEquals(expected.points, actual.points)
        assertEquals(expected.barCount, actual.barCount)
        assertContentEquals(expected.bars, actual.bars)
        assertEquals(expected.markerCount, actual.markerCount)
        assertContentEquals(expected.markers, actual.markers)
        assertEquals(expected.gridXCount, actual.gridXCount)
        assertContentEquals(expected.gridX, actual.gridX)
        assertEquals(expected.gridYCount, actual.gridYCount)
        assertContentEquals(expected.gridY, actual.gridY)
        assertEquals(expected.baseline, actual.baseline)
    }

    @Test
    fun aNewFrameIsEmpty() {
        val frame = PlotFrame()

        assertEquals(PlotFrame.MAX_CURVES, frame.curves.size)
        assertEquals(0, frame.curveCount)
        assertEquals(0, frame.curves[0].pointCount)
        assertEquals(0, frame.pointCount)
        assertEquals(0, frame.handleCount)
        assertEquals(0, frame.barCount)
        assertEquals(0, frame.markerCount)
        assertEquals(0, frame.gridXCount)
        assertEquals(0, frame.gridYCount)
        assertEquals(0f, frame.baseline)
    }

    @Test
    fun theArraysHaveTheSameSizesInEveryFrame() {
        val frame = PlotFrame()
        val sizes = listOf(frame.points.size, frame.bars.size, frame.markers.size, frame.gridX.size, frame.gridY.size)

        EqPlot.fill(EqSettings.Default, frame)
        DelayPlot.fill(DelaySettings(pingPong = true), Tempo.Default, TimeSignature.FourFour, frame)

        assertEquals(sizes, listOf(frame.points.size, frame.bars.size, frame.markers.size, frame.gridX.size, frame.gridY.size))
        assertEquals(2 * PlotFrame.MAX_POINTS, frame.points.size)
        assertEquals(3 * PlotFrame.MAX_BARS, frame.bars.size)
        assertEquals(7, PlotFrame.MAX_BARS)
        assertEquals(2, PlotFrame.MAX_CURVES)
    }

    @Test
    fun resetEmptiesTheFrame() {
        val frame = PlotFrame()
        DelayPlot.fill(DelaySettings(pingPong = true), Tempo.Default, TimeSignature.FourFour, frame)

        frame.reset()

        assertSamePicture(PlotFrame(), frame)
    }

    @Test
    fun setMakesAFrameTheCopyOfAnother() {
        val delay = PlotFrame()
        DelayPlot.fill(DelaySettings(pingPong = true), Tempo.Default, TimeSignature.FourFour, delay)
        val copy = PlotFrame()
        ReverbPlot.fill(ReverbSettings(), copy)

        copy.set(delay)

        assertSamePicture(delay, copy)

        // The copy is its own: refilling the source leaves it as it was.
        val kept = PlotFrame().also { it.set(copy) }
        CompressorPlot.fill(CompressorSettings(), delay)
        assertSamePicture(kept, copy)
    }

    @Test
    fun aPointAndABarAreReadByTheirIndex() {
        val frame = PlotFrame()
        ReverbPlot.fill(ReverbSettings(mix = 0.25f), frame)

        assertEquals(frame.points[4], frame.pointX(2))
        assertEquals(frame.points[5], frame.pointY(2))
        assertEquals(frame.bars[0], frame.barX(0))
        assertEquals(frame.bars[1], frame.barBase(0))
        assertEquals(frame.bars[2], frame.barTip(0))
    }
}
