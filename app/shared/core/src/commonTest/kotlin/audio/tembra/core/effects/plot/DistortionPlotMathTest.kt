package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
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

    // --- The handle (contracts/effect-dsp.md "Handle"; spec FR-019, FR-022, FR-046, FR-066) ----------------------------

    private val drive: PlotHandle get() = DistortionPlot.handles(DistortionSettings()).single()

    @Test
    fun theOneHandleSetsDriveUpAndDownAtSevenTenthsOfTheInput() {
        val handles = DistortionPlot.handles(DistortionSettings())

        assertEquals(listOf("drive"), handles.map { it.id })
        assertEquals(DistortionPlot.DRIVE, drive.id)
        assertEquals(null, drive.horizontal)
        assertSame(DistortionSettings.Drive, drive.vertical)
        assertEquals(CurvePoint(0.85f, 0.4f), drive.limit.apply(0.2f, 0.4f))
        assertEquals(CurvePoint(0.85f, 1f), drive.limit.apply(0.99f, 1.6f))
        assertEquals(CurvePoint(0.85f, 0f), drive.limit.apply(0.85f, -0.3f))
        assertSame(handles, DistortionPlot.handles(DistortionSettings(drive = 0.9f)))
    }

    @Test
    fun aDragSetsTheDriveWhoseCurvePassesUnderThePointer() {
        for (character in DistortionCharacter.entries) {
            for (mix in listOf(1f, 0.5f)) {
                for (wanted in listOf(0.03f, 0.1f, 0.2f, 0.3f)) {
                    val y = DistortionPlot.heightAt(DistortionSettings(character = character, drive = wanted, mix = mix), 0.85f)
                    val before = DistortionSettings(character = character, drive = 0.6f, toneHz = 5000f, mix = mix, outputDb = -2f)

                    val after = DistortionPlot.drag(before, drive, 0.1f, y)

                    assertEquals(wanted, after.drive, 1e-3f, "$character at Mix $mix")
                    assertEquals(before.copy(drive = after.drive), after, "only Drive changes")
                    assertEquals(y, DistortionPlot.heightAt(after, 0.85f), 1e-5f, "the handle is under the pointer")
                }
            }
        }
    }

    @Test
    fun aDragToTheDiagonalOrAboveSetsDriveToZero() {
        val before = DistortionSettings(drive = 0.4f)

        assertEquals(0f, DistortionPlot.drag(before, drive, 0.85f, 0.85f).drive)
        assertEquals(0f, DistortionPlot.drag(before, drive, 0.85f, 1.3f).drive)
    }

    /**
     * The shoulder stops falling where the fixed point's sample has reached the ceiling (Drive 52 % for Tube, 60 % for
     * Tape, 40 % for Clip): from there the handle's height tells no Drive apart, and a drag below it stays at the
     * first Drive that reaches the lowest height.
     */
    @Test
    fun aDragBelowTheLowestTheCurveGoesStopsWhereTheShoulderStopsFalling() {
        val expected = mapOf(DistortionCharacter.Tube to 0.519f, DistortionCharacter.Tape to 0.602f, DistortionCharacter.Clip to 0.401f)
        for ((character, stop) in expected) {
            val before = DistortionSettings(character = character, drive = 0.2f)
            val lowest = DistortionPlot.heightAt(before.copy(drive = 1f), 0.85f)

            val after = DistortionPlot.drag(before, drive, 0.85f, 0.1f)

            assertEquals(stop, after.drive, 2e-3f, "$character")
            assertEquals(lowest, DistortionPlot.heightAt(after, 0.85f), 1e-6f, "$character")
            assertEquals(after, DistortionPlot.drag(before, drive, 0.85f, lowest), "$character: at the lowest height itself")
        }
    }

    @Test
    fun aDragThatLeavesTheHandleWhereItIsKeepsTheSettings() {
        for (settings in listOf(DistortionSettings(drive = 0.2f), DistortionSettings(drive = 0.8f), DistortionSettings(character = DistortionCharacter.Clip, drive = 1f))) {
            val y = DistortionPlot.heightAt(settings, 0.85f)

            assertSame(settings, DistortionPlot.drag(settings, drive, 0.85f, y), "$settings")
            // A Drive past the point where the shoulder stops falling is not pulled back by a press below the handle.
            if (settings.drive > 0.7f) assertSame(settings, DistortionPlot.drag(settings, drive, 0.85f, y - 0.2f), "$settings")
        }
    }

    @Test
    fun atMixZeroTheCurveDoesNotMoveWithDriveAndADragChangesNothing() {
        val settings = DistortionSettings(drive = 0.5f, mix = 0f)

        assertSame(settings, DistortionPlot.drag(settings, drive, 0.85f, 0.4f))
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val settings = DistortionSettings()
        val other = CompressorPlot.handles(CompressorSettings()).first()

        assertSame(settings, DistortionPlot.drag(settings, other, 0.5f, 0.5f))
        assertSame(settings, DistortionPlot.step(settings, other, 1, 1))
        assertSame(settings, DistortionPlot.page(settings, other, 1, 1))
        assertEquals("", DistortionPlot.readout(settings, other))
    }

    @Test
    fun theLimitHoldsAPositionAsTheDragReadsIt() {
        val settings = DistortionSettings(drive = 0.3f, mix = 0.8f)
        for (x in listOf(-0.4f, 0.2f, 0.85f, 1.3f)) {
            for (y in listOf(-0.3f, 0.1f, 0.62f, 0.8f, 1.4f)) {
                val held = drive.limit.apply(x, y)
                assertEquals(DistortionPlot.drag(settings, drive, held.x, held.y), DistortionPlot.drag(settings, drive, x, y), "at $x, $y")
            }
        }
    }

    @Test
    fun aStepMovesTheHandleUpOrDownByOnePerCentOfDrive() {
        val settings = DistortionSettings(drive = 0.35f)

        // The curve's shoulder falls as Drive rises: a step up is one per cent less Drive.
        assertEquals(0.34f, DistortionPlot.step(settings, drive, 0, 1).drive, 1e-6f)
        assertEquals(0.36f, DistortionPlot.step(settings, drive, 0, -1).drive, 1e-6f)
        assertEquals(0.32f, DistortionPlot.step(settings, drive, 0, 3).drive, 1e-6f)
        val stepped = DistortionPlot.step(settings, drive, 0, 1)
        assertEquals(settings.copy(drive = stepped.drive), stepped, "only Drive changes")
        assertEquals(settings, DistortionPlot.step(settings, drive, 1, 0), "the handle does not move sideways")
        assertEquals(0f, DistortionPlot.step(DistortionSettings(drive = 0.005f), drive, 0, 1).drive)
        assertEquals(1f, DistortionPlot.step(DistortionSettings(drive = 0.995f), drive, 0, -1).drive)
    }

    @Test
    fun aPageMovesTheHandleByTenPerCentOfDrive() {
        val settings = DistortionSettings(drive = 0.35f)

        assertEquals(0.25f, DistortionPlot.page(settings, drive, 0, 1).drive, 1e-6f)
        assertEquals(0.45f, DistortionPlot.page(settings, drive, 0, -1).drive, 1e-6f)
        assertEquals(settings, DistortionPlot.page(settings, drive, -1, 0))
    }

    @Test
    fun thePlotIsDescribedByWhatItsCurveShows() {
        assertEquals("Distortion: Tube, drive 35 %, mix 100 %", DistortionPlot.describe(DistortionSettings()))
        assertEquals(
            "Distortion: Clip, drive 75 %, mix 80 %",
            DistortionPlot.describe(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f, mix = 0.8f)),
        )
        assertEquals("Distortion: Tape, drive 20 %, mix 100 %", DistortionPlot.describe(DistortionSettings(character = DistortionCharacter.Tape, drive = 0.2f)))
    }

    @Test
    fun theHandleReadsDriveAndThePointerTheLevelInAndOut() {
        assertEquals("35 %", DistortionPlot.readout(DistortionSettings(), drive))
        assertEquals("35 %", DistortionPlot.words(DistortionSettings(), drive))
        assertEquals("In 70 % · Out 24 %", DistortionPlot.hover(0.85f, 0.62f))
        assertEquals("In −50 % · Out −40 %", DistortionPlot.hover(0.25f, 0.3f))
        assertEquals("In 0 % · Out 0 %", DistortionPlot.hover(0.5f, 0.5f))
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": the output for a ramp of 41 inputs within 10⁻⁴. */
        const val RAMP_TOLERANCE = 1e-4
    }
}
