package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.SegmentKind
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The shape of the live spectrum behind the equaliser's curve (feature 013, the owner's session of 2026-11-24; spec
 * FR-073, FR-076; contracts/effects-ui.md "The playing sound on the plots"): each band's level is the sound that enters
 * plus the curve's own change plus the display tilt, on a scale of its own from −84 dB at the bottom to 0 dB at the
 * top; it rises at once and falls 18 dB a second; silence shows nothing; and the shape is a curve through the bands
 * from edge to edge.
 */
class EqSpectrumShapeTest {

    /** The engine's ninety-six bands, 20 Hz to 20 kHz by equal ratios, at their centres. */
    private val centres = FloatArray(BANDS) { 20f * 1000f.pow((it + 0.5f) / BANDS) }
    private val shape = EqSpectrumShape(centres, FLOOR_DB)
    private val entering = FloatArray(BANDS) { FLOOR_DB }

    /** A flat equaliser: its curve on the 0 dB line. */
    private val flat = FloatArray(BANDS) { 0.5f }

    /** The band whose centre is nearest to 1 kHz, where the tilt is next to nothing. */
    private val middle = centres.indices.minBy { abs(centres[it] - 1000f) }

    private fun heightOf(db: Float): Float = PlotAxis.decibel(db, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)

    private fun advance(seconds: Double, curve: FloatArray = flat) {
        shape.advance(entering, curve, (seconds * 1e9).toLong())
    }

    @Test
    fun theScaleIsItsOwnFromMinusEightyFourAtTheBottomToZeroAtTheTop() {
        assertEquals(-84f, EqSpectrumShape.LOW_DB)
        assertEquals(0f, EqSpectrumShape.HIGH_DB)
        assertEquals(0f, EqSpectrumShape.height(-84f), TOLERANCE)
        assertEquals(0.5f, EqSpectrumShape.height(-42f), TOLERANCE)
        assertEquals(1f, EqSpectrumShape.height(0f), TOLERANCE)
    }

    @Test
    fun theTiltIsFourAndAHalfDecibelsAnOctaveAboutOneKilohertz() {
        assertEquals(0f, EqSpectrumShape.tiltDb(1000f), TOLERANCE)
        assertEquals(4.5f, EqSpectrumShape.tiltDb(2000f), TOLERANCE)
        assertEquals(-4.5f, EqSpectrumShape.tiltDb(500f), TOLERANCE)
        assertEquals(13.5f, EqSpectrumShape.tiltDb(8000f), TOLERANCE)
        assertEquals(-18f, EqSpectrumShape.tiltDb(62.5f), TOLERANCE)
    }

    @Test
    fun aBandStandsAtItsCentreOnThePlotsPitchAxis() {
        assertEquals(BANDS, shape.bandCount)
        for (band in 0 until BANDS) assertEquals(PlotAxis.frequency(centres[band]), shape.positions[band], TOLERANCE, "band $band")
        assertEquals(0.5f / BANDS, shape.positions[0], 1e-4f)
        assertEquals(1f - 0.5f / BANDS, shape.positions[BANDS - 1], 1e-4f)
    }

    @Test
    fun aLevelIsTheEnteringSoundPlusTheTilt() {
        entering.fill(-40f)
        advance(0.0)

        for (band in listOf(0, 20, middle, 70, BANDS - 1)) {
            assertEquals(-40f + EqSpectrumShape.tiltDb(centres[band]), shape.levelDb(band), TOLERANCE, "band $band")
        }
        assertTrue(shape.isVisible)
    }

    @Test
    fun theCurvesOwnChangeAtABandIsAddedToItsLevel() {
        entering.fill(-40f)
        val curve = flat.copyOf()
        curve[middle] = heightOf(12f)
        curve[middle + 8] = heightOf(-12f)
        advance(0.0, curve)

        assertEquals(-28f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE)
        assertEquals(-52f + EqSpectrumShape.tiltDb(centres[middle + 8]), shape.levelDb(middle + 8), TOLERANCE)
        assertEquals(-40f + EqSpectrumShape.tiltDb(centres[middle - 8]), shape.levelDb(middle - 8), TOLERANCE)
    }

    @Test
    fun aLevelIsHeldInsideTheScale() {
        entering.fill(0f)
        advance(0.0, FloatArray(BANDS) { heightOf(18f) })
        assertEquals(0f, shape.levelDb(BANDS - 1), "a boosted full-scale band stands at the top")

        shape.clear()
        entering.fill(-100f)
        advance(0.0)
        assertEquals(EqSpectrumShape.LOW_DB, shape.levelDb(0), "a band under the scale stands on the bottom edge")
    }

    @Test
    fun silenceShowsNothingWhateverTheCurveAndTheTiltAdd() {
        // The floor plus a full boost plus the tilt at 20 kHz would stand 43 dB above the floor, inside the scale.
        advance(0.0, FloatArray(BANDS) { heightOf(24f) })

        for (band in 0 until BANDS) assertEquals(EqSpectrumShape.LOW_DB, shape.levelDb(band), "band $band")
        assertFalse(shape.isVisible)
    }

    @Test
    fun aRiseShowsAtOnceAndAFallIsEighteenDecibelsASecond() {
        entering.fill(-60f)
        advance(10.0)
        entering[middle] = -10f
        advance(10.016)
        val peak = -10f + EqSpectrumShape.tiltDb(centres[middle])
        assertEquals(peak, shape.levelDb(middle), TOLERANCE, "a rise shows with the frame it comes in")

        entering[middle] = -60f
        advance(11.016)
        assertEquals(peak - 18f, shape.levelDb(middle), 0.01f, "a second after the fall began")
        advance(11.516)
        assertEquals(peak - 27f, shape.levelDb(middle), 0.01f, "half a second on")
        // The bands that did not move stayed where they were.
        assertEquals(-60f + EqSpectrumShape.tiltDb(centres[middle - 8]), shape.levelDb(middle - 8), TOLERANCE)
        advance(20.0)
        assertEquals(-60f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE, "the fall ends at the sound's own level")
    }

    @Test
    fun aRiseInTheMiddleOfAFallIsTakenAtOnce() {
        entering.fill(-20f)
        advance(0.0)
        entering.fill(-70f)
        advance(1.0)
        entering[middle] = -30f
        advance(1.016)

        assertEquals(-30f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE)
    }

    @Test
    fun afterTheSoundStopsTheShapeSinksAndIsGoneWithinTheTimeItsScaleTakesToFall() {
        entering.fill(0f)
        advance(0.0, FloatArray(BANDS) { heightOf(18f) })
        assertTrue(shape.isVisible)
        entering.fill(FLOOR_DB)

        advance(2.0)
        assertTrue(shape.isVisible, "two seconds after the sound stopped the shape is gone already")
        assertEquals(-36f, shape.levelDb(BANDS - 1), 0.01f, "the shape sinks, it does not vanish")
        advance(84.0 / 18.0 + 0.001)
        assertFalse(shape.isVisible, "the shape is still there after the 84 dB of its scale at 18 dB a second")
        for (band in 0 until BANDS) assertEquals(EqSpectrumShape.LOW_DB, shape.levelDb(band), "band $band")
    }

    @Test
    fun clearForgetsTheLevelsAndTheTime() {
        entering.fill(-10f)
        advance(0.0)
        shape.clear()
        assertFalse(shape.isVisible)
        assertEquals(EqSpectrumShape.LOW_DB, shape.levelDb(middle))

        // What comes after starts from nothing: no fall from the levels before, however much later.
        entering.fill(-50f)
        advance(0.5)
        assertEquals(-50f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE)
    }

    @Test
    fun aClockThatStepsBackCostsNoLevel() {
        entering.fill(-20f)
        advance(5.0)
        entering.fill(-60f)
        advance(4.0)

        assertEquals(-20f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE)
    }

    @Test
    fun aLevelThatIsNotANumberShowsNothingAndACurveWithoutAHeightChangesNothing() {
        entering.fill(-40f)
        entering[3] = Float.NaN
        val curve = flat.copyOf()
        curve[middle] = Float.NaN
        advance(0.0, curve)

        assertEquals(EqSpectrumShape.LOW_DB, shape.levelDb(3))
        assertEquals(-40f + EqSpectrumShape.tiltDb(centres[middle]), shape.levelDb(middle), TOLERANCE)
    }

    @Test
    fun theShapeIsASmoothLineThroughEveryBandFromTheLeftEdgeToTheRight() {
        for (band in 0 until BANDS) entering[band] = -70f + 30f * ((band * 37) % 11) / 10f
        advance(0.0)
        val line = MutableCurve()
        shape.writeTo(line)
        val curve = line.toCurve()

        assertEquals(BANDS + 1, curve.segmentCount)
        for (segment in 0 until curve.segmentCount) assertEquals(SegmentKind.Cubic, curve.kind(segment))
        assertTrue(curve.isLeftToRight)
        assertEquals(0f, curve.x(0))
        assertEquals(1f, curve.x(curve.pointCount - 1))
        for (band in 0 until BANDS) {
            assertEquals(EqSpectrumShape.height(shape.levelDb(band)), curve.yAt(shape.positions[band]), 1e-4f, "the line at band $band")
        }
        // The line reaches the edges at the height of the band beside each.
        assertEquals(EqSpectrumShape.height(shape.levelDb(0)), curve.y(0), TOLERANCE)
        assertEquals(EqSpectrumShape.height(shape.levelDb(BANDS - 1)), curve.y(curve.pointCount - 1), TOLERANCE)
        // Between two bands it stays between them: nothing swings past a level that was read.
        for (band in 0 until BANDS - 1) {
            val low = minOf(EqSpectrumShape.height(shape.levelDb(band)), EqSpectrumShape.height(shape.levelDb(band + 1)))
            val high = maxOf(EqSpectrumShape.height(shape.levelDb(band)), EqSpectrumShape.height(shape.levelDb(band + 1)))
            val between = curve.yAt((shape.positions[band] + shape.positions[band + 1]) / 2f)
            assertTrue(between >= low - 1e-4f && between <= high + 1e-4f, "between bands $band and ${band + 1}: $between outside $low…$high")
        }
    }

    @Test
    fun aShapeAtRestIsALineAlongTheBottomEdge() {
        val line = MutableCurve()
        shape.writeTo(line)

        for (point in 0 until line.pointCount) assertEquals(0f, line.y(point), "point $point")
    }

    private companion object {
        const val BANDS = 96
        const val FLOOR_DB = -120f
        const val TOLERANCE = 1e-4f
    }
}
