package audio.tembra.core.curve

import audio.tembra.core.automation.AutomationFixtures
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The bend of one stretch between two points (feature 015, spec FR-019, FR-027, FR-034;
 * contracts/curve-toolkit-additions.md §1, contracts/automation-sound-and-timing.md §1 and §3): one quadratic segment
 * given by its control point in the stretch's own unit square. Held to the toolkit's own evaluation of the same
 * segment and to the oracle's fixtures, to the toolkit's figure of a ten-thousandth.
 */
class BendTest {

    /** The eleven bends of the fixtures: the corners, the edges' middles, the handle's two ends, straight. */
    private val bends: List<Bend> = AutomationFixtures.heights.map { Bend(it.x, it.y) }

    private fun randomBends(seed: Int, count: Int): List<Bend> {
        val random = Random(seed)
        return List(count) { Bend(random.nextFloat(), random.nextFloat()) }
    }

    /** The same segment as the toolkit holds it: from the origin to (1, 1) with its handle at the bend. */
    private fun segment(bend: Bend): Curve = CurveFixtures.build {
        moveTo(0f, 0f)
        quadTo(bend.x, bend.y, 1f, 1f)
    }

    private fun assertNear(expected: Float, actual: Float, message: String) {
        assertTrue(abs(expected - actual) <= TOLERANCE, "$message: expected $expected, was $actual")
    }

    // --- The type -----------------------------------------------------------------------------------------------------

    @Test
    fun aBendLiesInItsUnitSquare() {
        for ((x, y) in listOf(-0.01f to 0.5f, 1.01f to 0.5f, 0.5f to -0.01f, 0.5f to 1.01f, Float.NaN to 0.5f, 0.5f to Float.NaN)) {
            assertFailsWith<IllegalArgumentException>("$x, $y") { Bend(x, y) }
        }
        Bend(0f, 0f)
        Bend(1f, 1f)
    }

    @Test
    fun straightIsTheMiddleOfTheSquare() {
        assertEquals(Bend(0.5f, 0.5f), Bend.Straight)
        for (step in 0..PLACES) {
            val p = step / PLACES.toFloat()
            assertNear(p, Bend.Straight.at(p), "at $p")
        }
    }

    @Test
    fun thereAreElevenFixtureBendsAndStraightIsOne() {
        assertEquals(11, bends.toSet().size)
        assertTrue(Bend.Straight in bends)
    }

    // --- at -----------------------------------------------------------------------------------------------------------

    @Test
    fun aStretchStartsAtZeroEndsAtOneAndNeverFalls() {
        for (bend in bends + randomBends(seed = 3, count = 1000)) {
            assertEquals(0f, bend.at(0f), "$bend")
            assertEquals(1f, bend.at(1f), "$bend")
            var last = 0f
            for (step in 1..PLACES) {
                val height = bend.at(step / PLACES.toFloat())
                assertTrue(height >= last - ROUNDING, "$bend falls at step $step: $last, then $height")
                assertTrue(height in 0f..1f, "$bend leaves its range at step $step: $height")
                last = height
            }
        }
    }

    @Test
    fun aPlaceOutsideTheStretchIsHeldAtItsNearerEnd() {
        for (bend in bends) {
            assertEquals(0f, bend.at(-0.5f))
            assertEquals(1f, bend.at(1.5f))
        }
    }

    @Test
    fun atIsTheToolkitsHeightOfTheSameSegment() {
        for (bend in bends) {
            val curve = segment(bend)
            for (step in 0..PLACES) {
                val p = step / PLACES.toFloat()
                assertNear(curve.yAt(p), bend.at(p), "$bend at $p")
            }
        }
    }

    @Test
    fun atIsTheOraclesHeight() {
        for (row in AutomationFixtures.heights) {
            val bend = Bend(row.x, row.y)
            assertEquals(PLACES + 1, row.at.size)
            for (step in 0..PLACES) {
                assertNear(row.at[step].toFloat(), bend.at(step / PLACES.toFloat()), "$bend at step $step")
            }
        }
    }

    // --- split --------------------------------------------------------------------------------------------------------

    @Test
    fun aSplitsTwoPartsAreTheToolkitsTwoParts() {
        val left = MutableCurve()
        val right = MutableCurve()
        for (bend in bends) {
            val curve = segment(bend)
            for (step in 1 until PLACES) {
                val p = step / PLACES.toFloat()
                val height = bend.at(p)
                val (first, second) = bend.split(p)
                curve.slice(0f, p, left)
                curve.slice(p, 1f, right)
                val leftPart = left.toCurve()
                val rightPart = right.toCurve()
                for (inner in 0..PLACES) {
                    val q = inner / PLACES.toFloat()
                    assertNear(leftPart.yAt(q * p), height * first.at(q), "$bend cut at $p, left part at $q")
                    assertNear(rightPart.yAt(p + q * (1f - p)), height + (1f - height) * second.at(q), "$bend cut at $p, right part at $q")
                }
            }
        }
    }

    @Test
    fun aSplitsTwoPartsGiveTheWholesValueAtEveryPlace() {
        for (bend in bends + randomBends(seed = 5, count = 200)) {
            for (cut in 1..9) {
                val p = cut / 10f
                val height = bend.at(p)
                val (first, second) = bend.split(p)
                for (step in 0..PLACES) {
                    val place = step / PLACES.toFloat()
                    val parts = if (place <= p) height * first.at(place / p) else height + (1f - height) * second.at((place - p) / (1f - p))
                    assertNear(bend.at(place), parts, "$bend cut at $p, at $place")
                }
            }
        }
    }

    @Test
    fun aSplitIsTheOracles() {
        for (row in AutomationFixtures.splits) {
            val bend = Bend(row.x, row.y)
            val (first, second) = bend.split(row.at)
            assertNear(row.height.toFloat(), bend.at(row.at), "$bend at ${row.at}")
            assertNear(row.leftX.toFloat(), first.x, "$bend cut at ${row.at}, left x")
            assertNear(row.leftY.toFloat(), first.y, "$bend cut at ${row.at}, left y")
            assertNear(row.rightX.toFloat(), second.x, "$bend cut at ${row.at}, right x")
            assertNear(row.rightY.toFloat(), second.y, "$bend cut at ${row.at}, right y")
        }
    }

    @Test
    fun aPartWithoutLengthOrWithoutHeightIsStraight() {
        for (bend in bends) {
            assertEquals(Bend.Straight, bend.split(0f).first, "$bend cut at its start")
            assertEquals(Bend.Straight, bend.split(1f).second, "$bend cut at its end")
            // The other part is then the whole stretch.
            for (step in 0..PLACES) {
                val p = step / PLACES.toFloat()
                assertNear(bend.at(p), bend.split(0f).second.at(p), "$bend cut at its start, at $p")
                assertNear(bend.at(p), bend.split(1f).first.at(p), "$bend cut at its end, at $p")
            }
        }
    }

    @Test
    fun theFormThatFillsAPairGivesTheSameTwoBends() {
        val pair = BendPair()
        for (bend in bends + randomBends(seed = 7, count = 50)) {
            for (cut in 0..10) {
                val p = cut / 10f
                val (first, second) = bend.split(p)
                bend.split(p, pair)
                assertEquals(first, Bend(pair.leftX, pair.leftY), "$bend cut at $p")
                assertEquals(second, Bend(pair.rightX, pair.rightY), "$bend cut at $p")
                assertEquals(first, pair.left)
                assertEquals(second, pair.right)
            }
        }
    }

    // --- The handle ---------------------------------------------------------------------------------------------------

    @Test
    fun theHandleStandsOnTheCurveAtTheMiddle() {
        assertEquals(0.5f, Bend.Straight.handle)
        assertNear(0.25f, Bend(0.5f, 0f).handle, "a slow start")
        assertNear(0.75f, Bend(0.5f, 1f).handle, "a fast start")
        for (bend in bends) assertEquals(bend.at(0.5f), bend.handle, "$bend")
    }

    @Test
    fun mouldedKeepsXAndReachesItsHeightWhereItCan() {
        for (bend in bends) {
            val lowest = bend.copy(y = 0f).handle
            val highest = bend.copy(y = 1f).handle
            for (step in 1..7) {
                val height = lowest + (highest - lowest) * step / 8f
                val moulded = bend.moulded(height)
                assertEquals(bend.x, moulded.x, "$bend to $height")
                assertNear(height, moulded.handle, "$bend to $height")
            }
        }
    }

    /** Skill review of Phase 2, finding 17: a height that is no number is no height to reach. */
    @Test
    fun mouldedToNoNumberIsTheBendItself() {
        for (bend in bends) assertEquals(bend, bend.moulded(Float.NaN))
    }

    @Test
    fun mouldedStopsAtTheSquareWhereItCannot() {
        for (bend in bends) {
            assertEquals(Bend(bend.x, 0f), bend.moulded(0f))
            assertEquals(Bend(bend.x, 1f), bend.moulded(1f))
            assertEquals(Bend(bend.x, 0f), bend.moulded(-3f))
            assertEquals(Bend(bend.x, 1f), bend.moulded(3f))
        }
        // A stretch that was never split: the handle travels from a quarter to three quarters of the height.
        assertNear(0.25f, Bend.Straight.moulded(0.1f).handle, "the lowest")
        assertNear(0.75f, Bend.Straight.moulded(0.9f).handle, "the highest")
    }

    @Test
    fun mouldedIsTheOracles() {
        for (row in AutomationFixtures.moulds) {
            val bend = Bend(row.x, row.y)
            val moulded = bend.moulded(row.height)
            assertEquals(row.x, moulded.x)
            assertNear(row.mouldedY.toFloat(), moulded.y, "$bend to ${row.height}")
            assertNear(row.handle.toFloat(), moulded.handle, "$bend to ${row.height}, its handle")
        }
    }

    // --- bendTo -------------------------------------------------------------------------------------------------------

    @Test
    fun bendToAppendsTheStretchAsOneQuadraticSegment() {
        val curve = MutableCurve()
        curve.moveTo(2f, 10f)
        curve.bendTo(6f, 30f, Bend(0.25f, 1f))
        assertEquals(1, curve.segmentCount)
        assertEquals(SegmentKind.Quad, curve.kind(0))
        assertEquals(3f, curve.x(1))
        assertEquals(30f, curve.y(1))
        assertEquals(6f, curve.x(2))
        assertEquals(30f, curve.y(2))
        // A stretch that falls has its handle between its ends too.
        curve.bendTo(8f, 20f, Bend(0.5f, 0f))
        assertEquals(2, curve.segmentCount)
        assertEquals(7f, curve.x(3))
        assertEquals(30f, curve.y(3))
    }

    @Test
    fun aStraightBendsHandleLiesHalfWayBetweenTheEnds() {
        val curve = MutableCurve()
        curve.moveTo(0f, 0f)
        curve.bendTo(4f, 2f, Bend.Straight)
        assertEquals(SegmentKind.Quad, curve.kind(0))
        assertEquals(2f, curve.x(1))
        assertEquals(1f, curve.y(1))
    }

    @Test
    fun bendToNeedsAStartPoint() {
        assertFailsWith<IllegalStateException> { MutableCurve().bendTo(1f, 1f, Bend.Straight) }
    }

    @Test
    fun bendToThenFlattenIsAt() {
        val flat = MutableCurve()
        for (bend in bends) {
            // A lane's plane: beats along, a travel of 0…1 up, here from beat 4 to beat 12 and from 0.2 to 0.9.
            val curve = MutableCurve()
            curve.moveTo(4f, 0.2f)
            curve.bendTo(12f, 0.9f, bend)
            curve.toCurve().flatten(FLATTEN, flat)
            val pieces = flat.toCurve()
            for (step in 0..PLACES) {
                val p = step / PLACES.toFloat()
                val expected = 0.2f + 0.7f * bend.at(p)
                assertTrue(abs(expected - pieces.yAt(4f + 8f * p)) <= TOLERANCE + FLATTEN, "$bend at $p")
            }
        }
    }

    private companion object {
        /** The toolkit's figure. */
        const val TOLERANCE = 1e-4f

        /** What two evaluations in 32-bit arithmetic may differ by where the curve is level. */
        const val ROUNDING = 1e-6f
        const val FLATTEN = 1e-4f
        const val PLACES = 32
    }
}
