package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.curve.MutableCurve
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

    // --- The part of the curve the wave reaches (contracts/effect-dsp.md "Live"; spec FR-075; T181) ---------------------

    @Test
    fun theWaveReachesFromTheCentreOutwardToItsPeakOnBothSides() {
        // A peak at full scale swings over the whole plot, one of −6.02 dB over half of it, one of −20 dB over a tenth.
        assertEquals(0f, DistortionPlot.reachStart(0f))
        assertEquals(1f, DistortionPlot.reachEnd(0f))
        assertEquals(0.25f, DistortionPlot.reachStart(-6.0206f), 1e-5f)
        assertEquals(0.75f, DistortionPlot.reachEnd(-6.0206f), 1e-5f)
        assertEquals(0.45f, DistortionPlot.reachStart(-20f), 1e-6f)
        assertEquals(0.55f, DistortionPlot.reachEnd(-20f), 1e-6f)
        // x = (∓p + 1) / 2: the two ends lie as far from the centre mark as each other, and as far as the peak's sample.
        for (db in listOf(-60f, -33f, -12f, -3f, 0f)) {
            val start = DistortionPlot.reachStart(db)
            val end = DistortionPlot.reachEnd(db)
            assertEquals(1f, start + end, 1e-6f, "at $db dB")
            assertEquals(-PlotAxis.sampleAt(start), PlotAxis.sampleAt(end), 1e-6f, "at $db dB")
            assertTrue(start <= 0.5f && end >= 0.5f, "at $db dB")
        }
        assertTrue(DistortionPlot.reachEnd(-12f) < DistortionPlot.reachEnd(-3f), "a louder sound reaches further")
    }

    @Test
    fun aPeakAboveFullScaleReachesThePlotsEdgesAndNoPeakReachesNothing() {
        assertEquals(0f, DistortionPlot.reachStart(6f))
        assertEquals(1f, DistortionPlot.reachEnd(6f))
        for (none in listOf(Float.NaN, Float.NEGATIVE_INFINITY)) {
            assertEquals(0.5f, DistortionPlot.reachStart(none), "$none")
            assertEquals(0.5f, DistortionPlot.reachEnd(none), "$none")
        }
    }

    /** The lit part is the curve between the two ends: cut out of the drawn curve it is the curve there, and nothing else. */
    @Test
    fun thePartTheWaveReachesIsTheCurveBetweenItsTwoEnds() {
        val part = MutableCurve()
        for (case in EffectFixtures.distortionCases) {
            val settings = PlotFixtures.distortion(case.values)
            val curve = drawn(settings)
            for (db in listOf(-30f, -12f, -3f, 0f)) {
                val start = DistortionPlot.reachStart(db)
                val end = DistortionPlot.reachEnd(db)

                curve.slice(start, end, part)

                val lit = part.toCurve()
                assertEquals(start, lit.x(0), 1e-5f, "${case.name} at $db dB")
                assertEquals(end, lit.x(lit.pointCount - 1), 1e-5f, "${case.name} at $db dB")
                for (step in 0..20) {
                    val x = start + (end - start) * step / 20f
                    assertEquals(DistortionPlot.heightAt(settings, x), lit.yAt(x), 5e-5f, "${case.name} at $db dB, at $x")
                }
            }
        }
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
        // The handle stays at its input; how far up or down the finger has gone is the drag's to read, beyond the plot too.
        assertEquals(CurvePoint(0.85f, 0.4f), drive.limit.apply(0.2f, 0.4f))
        assertEquals(CurvePoint(0.85f, 1.6f), drive.limit.apply(0.99f, 1.6f))
        assertEquals(CurvePoint(0.85f, -0.3f), drive.limit.apply(0.85f, -0.3f))
        assertSame(handles, DistortionPlot.handles(DistortionSettings(drive = 0.9f)))
    }

    // The drag (the owner's session of 2026-11-24, T182): the finger's travel up and down sets Drive over its whole
    // range, the plot's height being the whole range, from the Drive held when the handle was taken.

    /** Where the handle of [settings] stands on its curve: the height a drag sets out from. */
    private fun shoulder(settings: DistortionSettings): Float = DistortionPlot.heightAt(settings, 0.85f)

    @Test
    fun aDragOverThePlotsHeightCoversDrivesWholeRange() {
        for (character in DistortionCharacter.entries) {
            for (mix in listOf(1f, 0.5f)) {
                val pressed = DistortionSettings(character = character, drive = 0f, toneHz = 5000f, mix = mix, outputDb = -2f)
                val from = shoulder(pressed)

                // Down the plot is more Drive, which flattens the shoulder.
                val full = DistortionPlot.drag(pressed, drive, pressed.drive, from, from - 1f)
                assertEquals(1f, full.drive, "$character at Mix $mix: the plot's whole height down")
                assertEquals(pressed.copy(drive = 1f), full, "only Drive changes")
                for (travel in listOf(0.1f, 0.35f, 0.52f, 0.6f, 0.75f, 0.9f)) {
                    assertEquals(travel, DistortionPlot.drag(pressed, drive, pressed.drive, from, from - travel).drive, 1e-6f, "$character at Mix $mix, $travel of the height down")
                }
            }
        }
    }

    /**
     * Until 2026-11-24 the drag read Drive from the height of the curve's shoulder under the finger, which stops falling
     * at Drive 52 % (Tube), 60 % (Tape) and 40 % (Clip): the handle could set no more. The travel has no such stop.
     */
    @Test
    fun aDragReachesTheDrivesAtWhichTheShoulderNoLongerFalls() {
        for (character in DistortionCharacter.entries) {
            val pressed = DistortionSettings(character = character, drive = 0.2f)
            val from = shoulder(pressed)

            val after = DistortionPlot.drag(pressed, drive, pressed.drive, from, from - 0.7f)

            assertEquals(0.9f, after.drive, 1e-6f, "$character")
            assertEquals(shoulder(pressed.copy(drive = 1f)), shoulder(after), 1e-6f, "$character: the shoulder is as low as it goes")
        }
    }

    @Test
    fun aDragBackReturnsExactlyToTheDriveTheHandleWasTakenAt() {
        for (pressedDrive in listOf(0f, 0.137f, 0.35f, 0.8f, 1f)) {
            val pressed = DistortionSettings(drive = pressedDrive)
            val from = shoulder(pressed)
            var latest = pressed
            // Down, further down, past the end of the range and back up to where the finger came down.
            for (y in listOf(from - 0.2f, from - 0.55f, from - 1.4f, from - 0.3f, from + 0.05f, from)) {
                latest = DistortionPlot.drag(latest, drive, pressed.drive, from, y)
            }

            assertEquals(pressedDrive, latest.drive, "from $pressedDrive")
        }
    }

    @Test
    fun aDragIsHeldAtBothEndsOfTheRangeAndComesBackFromThereWithTheFinger() {
        val pressed = DistortionSettings(drive = 0.4f)
        val from = shoulder(pressed)

        assertEquals(0f, DistortionPlot.drag(pressed, drive, pressed.drive, from, from + 0.4f).drive, 1e-6f, "up by all the Drive there is")
        assertEquals(0f, DistortionPlot.drag(pressed, drive, pressed.drive, from, from + 0.9f).drive, "further up")
        assertEquals(1f, DistortionPlot.drag(pressed, drive, pressed.drive, from, from - 0.6f).drive, 1e-6f, "down to the full Drive")
        assertEquals(1f, DistortionPlot.drag(pressed, drive, pressed.drive, from, from - 2f).drive, "further down")
        // The travel is counted from the press, not from the end it was held at: the finger has to come back first.
        val held = DistortionPlot.drag(pressed, drive, pressed.drive, from, from - 2f)
        assertEquals(1f, DistortionPlot.drag(held, drive, pressed.drive, from, from - 0.8f).drive)
        assertEquals(0.9f, DistortionPlot.drag(held, drive, pressed.drive, from, from - 0.5f).drive, 1e-6f)
    }

    @Test
    fun theHandleIsOnTheCurveAtEveryStepOfADrag() {
        for (character in DistortionCharacter.entries) {
            val pressed = DistortionSettings(character = character, drive = 0f)
            val from = shoulder(pressed)
            for (step in 0..20) {
                val after = DistortionPlot.drag(pressed, drive, pressed.drive, from, from - step / 20f)
                val curve = drawn(after)

                assertEquals(step / 20f, after.drive, 1e-6f, "$character")
                assertEquals(PlotAxis.sample(0.7f), frame.pointX(0), 1e-6f, "$character at Drive ${after.drive}")
                assertEquals(curve.yAt(frame.pointX(0)), frame.pointY(0), 2e-5f, "$character at Drive ${after.drive}")
            }
        }
    }

    /** What else changed while the handle was held (a knob under another finger) is kept: the drag sets Drive alone. */
    @Test
    fun aDragKeepsWhatElseTheSettingsHoldNow() {
        val pressed = DistortionSettings(drive = 0.3f, mix = 1f)
        val from = shoulder(pressed)
        val latest = pressed.copy(drive = 0.42f, mix = 0.6f, toneHz = 3000f)

        val after = DistortionPlot.drag(latest, drive, pressed.drive, from, from - 0.2f)

        assertEquals(0.5f, after.drive, 1e-6f, "from the Drive at the press, not from the latest")
        assertEquals(latest.copy(drive = after.drive), after, "only Drive changes")
    }

    @Test
    fun aDragThatLeavesTheHandleWhereItIsKeepsTheSettings() {
        for (settings in listOf(DistortionSettings(drive = 0.2f), DistortionSettings(drive = 0.8f), DistortionSettings(character = DistortionCharacter.Clip, drive = 1f))) {
            val y = shoulder(settings)

            assertSame(settings, DistortionPlot.drag(settings, drive, settings.drive, y, y), "$settings")
        }
        // Held at an end of the range, a finger that goes on changes nothing more.
        val full = DistortionSettings(drive = 1f)
        assertSame(full, DistortionPlot.drag(full, drive, 0.5f, 0.6f, -0.3f))
    }

    /** At Mix 0 the curve is the diagonal at every Drive and the handle does not move; the drag sets Drive all the same, as the knob does. */
    @Test
    fun atMixZeroTheCurveDoesNotMoveWithDriveAndADragStillSetsIt() {
        val settings = DistortionSettings(drive = 0.5f, mix = 0f)
        val from = shoulder(settings)

        val after = DistortionPlot.drag(settings, drive, settings.drive, from, from - 0.25f)

        assertEquals(0.75f, after.drive, 1e-6f)
        assertEquals(settings.copy(drive = after.drive), after, "only Drive changes")
        assertEquals(from, shoulder(after), "the handle stays on the diagonal")
    }

    @Test
    fun aDragWithoutAHeightOrFromAPressWithoutOneChangesNothing() {
        val settings = DistortionSettings(drive = 0.5f)

        assertSame(settings, DistortionPlot.drag(settings, drive, 0.5f, 0.6f, Float.NaN))
        assertSame(settings, DistortionPlot.drag(settings, drive, 0.5f, Float.NaN, 0.4f))
        // A Drive that is not a number, which a document may hold, is taken at its default.
        assertEquals(0.45f, DistortionPlot.drag(settings, drive, Float.NaN, 0.6f, 0.5f).drive, 1e-6f)
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val settings = DistortionSettings()
        val other = CompressorPlot.handles(CompressorSettings()).first()

        assertSame(settings, DistortionPlot.drag(settings, other, settings.drive, 0.5f, 0.2f))
        assertSame(settings, DistortionPlot.step(settings, other, 1, 1))
        assertSame(settings, DistortionPlot.page(settings, other, 1, 1))
        assertEquals("", DistortionPlot.readout(settings, other))
    }

    @Test
    fun theLimitLeavesTheHeightsTheDragReads() {
        val settings = DistortionSettings(drive = 0.3f, mix = 0.8f)
        for (x in listOf(-0.4f, 0.2f, 0.85f, 1.3f)) {
            for (y in listOf(-0.3f, 0.1f, 0.62f, 0.8f, 1.4f)) {
                val held = drive.limit.apply(x, y)
                assertEquals(y, held.y, "at $x, $y")
                assertEquals(DistortionPlot.drag(settings, drive, settings.drive, 0.62f, held.y), DistortionPlot.drag(settings, drive, settings.drive, 0.62f, y), "at $x, $y")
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
