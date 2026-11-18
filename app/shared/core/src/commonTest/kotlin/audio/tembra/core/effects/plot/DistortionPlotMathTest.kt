package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the distortion's plot draws (feature 013, spec FR-022, FR-037, SC-003; contracts/effect-dsp.md "Distortion":
 * Curve, Handle): the sound going out against the sound coming in as exact segments, per side a line, one quadratic
 * knee and a flat top, with the dashed diagonal behind it and a mark at the centre.
 */
class DistortionPlotMathTest {

    private val frame = PlotFrame()

    private fun drawn(settings: DistortionSettings): Curve {
        DistortionPlot.fill(settings, frame)
        return frame.curves[0].toCurve()
    }

    private fun assertOnTheDiagonal(curve: Curve, what: String) {
        for (point in 0 until curve.pointCount) assertEquals(curve.x(point), curve.y(point), 1e-6f, "$what: point $point")
        assertEquals(0f, curve.x(0), what)
        assertEquals(1f, curve.x(curve.pointCount - 1), what)
    }

    @Test
    fun eachSideIsALineOneQuadraticKneeAndAFlatTop() {
        val curve = drawn(DistortionSettings(character = DistortionCharacter.Tube, drive = 0.1f, mix = 1f))

        assertEquals(
            listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line, SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line),
            PlotFixtures.kindsOf(curve),
        )
        val joins = PlotFixtures.joinsOf(curve)
        assertEquals(0f to joins[0].second, joins[0])
        assertEquals(0.5f to 0.5f, joins[3])
        assertEquals(1f, joins[6].first)
        // At Mix 100 % the tops are flat.
        assertEquals(joins[0].second, joins[1].second, 1e-6f)
        assertEquals(joins[5].second, joins[6].second, 1e-6f)
        // Tube is lopsided: the upper top lies nearer the middle than the lower one.
        assertTrue(joins[6].second - 0.5f < 0.5f - joins[0].second - 0.02f)
    }

    @Test
    fun tapeIsEvenAboutTheCentre() {
        val curve = drawn(DistortionSettings(character = DistortionCharacter.Tape, drive = 0.1f, mix = 1f))

        val joins = PlotFixtures.joinsOf(curve)
        assertEquals(7, joins.size)
        for (index in joins.indices) {
            val mirror = joins[joins.lastIndex - index]
            assertEquals(1f - mirror.first, joins[index].first, 1e-6f, "x of join $index")
            assertEquals(1f - mirror.second, joins[index].second, 1e-6f, "y of join $index")
        }
    }

    @Test
    fun clipIsTwoLinesPerSideWithSharpCorners() {
        val curve = drawn(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.5f, mix = 1f))

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Line, SegmentKind.Line, SegmentKind.Line), PlotFixtures.kindsOf(curve))
        val joins = PlotFixtures.joinsOf(curve)
        assertEquals(joins[0].second, joins[1].second, 1e-6f)
        assertEquals(0.5f to 0.5f, joins[2])
        assertEquals(joins[3].second, joins[4].second, 1e-6f)
    }

    @Test
    fun aKneeThatBeginsAtTheCentreHasNoLineBeforeIt() {
        // The default: Tube at 35 %, whose upper softness is 1, so the upper knee starts at the centre.
        val curve = drawn(DistortionSettings())

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line), PlotFixtures.kindsOf(curve))
        assertEquals(0.5f to 0.5f, PlotFixtures.joinsOf(curve)[3])
    }

    @Test
    fun aKneeThatLeavesThePlotIsCutAtItsEdge() {
        val curve = drawn(DistortionSettings(character = DistortionCharacter.Tape, drive = 0.05f, mix = 1f))

        assertEquals(listOf(SegmentKind.Quad, SegmentKind.Line, SegmentKind.Line, SegmentKind.Quad), PlotFixtures.kindsOf(curve))
        assertEquals(0f, curve.x(0))
        assertEquals(1f, curve.x(curve.pointCount - 1))
    }

    @Test
    fun theCurveIsTheOraclesForARampOfFortyOneInputs() {
        var worst = 0.0
        for (case in EffectFixtures.distortionCases) {
            val curve = drawn(PlotFixtures.distortion(case.values))
            assertTrue(curve.isLeftToRight, case.name)
            assertEquals(0f, curve.x(0), case.name)
            assertEquals(1f, curve.x(curve.pointCount - 1), case.name)
            for ((index, input) in EffectFixtures.distortionRampIn.withIndex()) {
                val out = PlotAxis.sampleAt(curve.yAt(PlotAxis.sample(input.toFloat())))

                val off = abs(out - case.output[index])
                worst = max(worst, off)
                assertTrue(off <= RAMP_TOLERANCE, "${case.name} at $input: ${case.output[index]} expected, drawn at $out")
            }
        }
        assertTrue(worst < 1e-5, "worst deviation $worst")
    }

    @Test
    fun theCurveIsTheShapersAtEverySetting() {
        val random = Random(13)
        repeat(300) {
            val settings = DistortionSettings(
                character = DistortionCharacter.entries[random.nextInt(3)],
                drive = random.nextFloat(),
                mix = random.nextFloat(),
            )
            val curve = drawn(settings)
            assertTrue(curve.isLeftToRight, "$settings")
            for (step in 0..50) {
                val x = step / 50f
                val expected = PlotAxis.sample(
                    Saturator.curve(PlotAxis.sampleAt(x).toDouble(), settings.character, settings.drive.toDouble(), settings.mix.toDouble()).toFloat(),
                )
                assertEquals(expected, curve.yAt(x), 2e-5f, "$settings at $x")
                assertEquals(expected, DistortionPlot.heightAt(settings, x), 1e-6f, "$settings at $x")
            }
        }
    }

    @Test
    fun atDriveZeroOrMixZeroTheCurveLiesOnTheDiagonal() {
        for (character in DistortionCharacter.entries) {
            assertOnTheDiagonal(drawn(DistortionSettings(character = character, drive = 0f, mix = 1f)), "$character at Drive 0")
            assertOnTheDiagonal(drawn(DistortionSettings(character = character, drive = 0.8f, mix = 0f)), "$character at Mix 0")
        }
    }

    @Test
    fun theDashedDiagonalLiesBehindTheCurve() {
        drawn(DistortionSettings())

        assertEquals(2, frame.curveCount)
        val reference = frame.curves[1].toCurve()
        assertEquals(listOf(SegmentKind.Line), PlotFixtures.kindsOf(reference))
        assertEquals(listOf(0f to 0f, 1f to 1f), PlotFixtures.joinsOf(reference))
    }

    @Test
    fun theHandleSitsOnTheCurvesUpperShoulderAndTheCentreIsMarked() {
        for (case in EffectFixtures.distortionCases) {
            val curve = drawn(PlotFixtures.distortion(case.values))

            assertEquals(2, frame.pointCount, case.name)
            assertEquals(1, frame.handleCount, case.name)
            assertEquals(PlotAxis.sample(0.7f), frame.pointX(0), 1e-6f, case.name)
            assertEquals(curve.yAt(frame.pointX(0)), frame.pointY(0), 2e-5f, case.name)
            assertEquals(0.5f, frame.pointX(1), case.name)
            assertEquals(0.5f, frame.pointY(1), case.name)
        }
        assertEquals(0.7f, DistortionPlot.HANDLE_INPUT)
    }

    @Test
    fun thePlotHasNoBarsMarkersOrGrid() {
        drawn(DistortionSettings())

        assertEquals(0, frame.barCount)
        assertEquals(0, frame.markerCount)
        assertEquals(0, frame.gridXCount)
        assertEquals(0, frame.gridYCount)
        assertEquals(0f, frame.baseline)
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": the output for a ramp of 41 inputs within 10⁻⁴. */
        const val RAMP_TOLERANCE = 1e-4
    }
}
