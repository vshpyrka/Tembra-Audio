package audio.tembra.core.curve

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The point of a curve nearest to a position, with its segment, fraction and distance, for touches
 * (spec FR-040 f, FR-041; contracts/curve-toolkit.md §A, Figures).
 */
class CurveNearestTest {

    private val nearest = CurveNearest()
    private val point = FloatArray(2)

    /** The distance from ([x], [y]) to the nearest of the curve's points at 10 000 fractions of every segment. */
    private fun bruteForceDistance(samples: FloatArray, x: Float, y: Float): Float {
        var best = Float.POSITIVE_INFINITY
        var index = 0
        while (index < samples.size) {
            val dx = samples[index] - x
            val dy = samples[index + 1] - y
            best = minOf(best, dx * dx + dy * dy)
            index += 2
        }
        return sqrt(best)
    }

    /**
     * What [nearest] reports is one point of [curve]: the one at its segment and fraction, at its distance.
     * [rounding] is what a `Float` of the size of the numbers involved cannot tell apart.
     */
    private fun assertReportsOnePoint(curve: Curve, x: Float, y: Float, rounding: Float = 1e-6f) {
        assertTrue(nearest.segment in 0 until curve.segmentCount, "segment ${nearest.segment} of $curve")
        assertTrue(nearest.t in 0f..1f, "fraction ${nearest.t}")
        curve.pointAt(nearest.segment, nearest.t, point)
        assertEquals(point[0], nearest.x, rounding)
        assertEquals(point[1], nearest.y, rounding)
        assertEquals(hypot(x - nearest.x, y - nearest.y), nearest.distance, rounding)
    }

    @Test
    fun theNearestPointIsWithinAThousandthOfTheBruteForceNearest() {
        val random = Random(4242)
        val curves = CurveFixtures.all() + List(3) { CurveFixtures.random(random, segments = 4) }
        val samples = curves.map { CurveFixtures.sampled(it, perSegment = 10_000) }
        repeat(500) { index ->
            val curve = curves[index % curves.size]
            val x = -0.25f + 1.5f * random.nextFloat()
            val y = -0.25f + 1.5f * random.nextFloat()

            curve.nearest(x, y, nearest)

            val bruteForce = bruteForceDistance(samples[index % curves.size], x, y)
            val tolerance = 1e-3f * CurveFixtures.sizeOf(curve)
            assertTrue(
                abs(nearest.distance - bruteForce) <= tolerance,
                "($x, $y) is ${nearest.distance} from $curve, by brute force $bruteForce",
            )
            assertReportsOnePoint(curve, x, y)
        }
    }

    @Test
    fun theNearestPointsOfKnownPositions() {
        val cases = listOf(
            Case(CurveFixtures.cubic(), 0.5f, 0.5f, 0, 0.40776005f, 0.39662245f, 0.31525598f, 0.2117009f),
            Case(CurveFixtures.cubic(), 0.2f, 0.9f, 0, 0.26465996f, 0.2417596f, 0.36133357f, 0.5402827f),
            Case(CurveFixtures.cubic(), 0.9f, -0.2f, 0, 0.7672427f, 0.791105f, 0.14499856f, 0.36177635f),
            Case(CurveFixtures.loop(), 0.5f, 0.9f, 0, 0.5f, 0.5f, 0.75f, 0.15f),
            Case(CurveFixtures.loop(), 1.1f, 0.5f, 0, 0.9326471f, 0.79132474f, 0.18844949f, 0.43857056f),
            Case(CurveFixtures.loop(), 0.3f, 0.45f, 0, 0.15148349f, 0.3844279f, 0.38560872f, 0.10618054f),
            Case(CurveFixtures.mixed(), 0.1f, 0.1f, 0, 0f, 0f, 0.2f, 0.14142136f),
            Case(CurveFixtures.mixed(), 0.5f, 0.5f, 1, 0.51615603f, 0.38793373f, 0.43789056f, 0.12812662f),
            Case(CurveFixtures.mixed(), 0.9f, 0.9f, 2, 0.5882669f, 0.83530675f, 0.62525654f, 0.2822573f),
            Case(CurveFixtures.mixed(), 0.25f, 0.75f, 1, 0.13294992f, 0.24241883f, 0.6362756f, 0.11397683f),
            Case(CurveFixtures.quad(), 0.5f, 0.9f, 0, 0.5f, 0.5f, 0.5f, 0.4f),
        )
        for (case in cases) {
            case.curve.nearest(case.x, case.y, nearest)

            val about = "(${case.x}, ${case.y}) to ${case.curve}"
            assertEquals(case.segment, nearest.segment, about)
            assertEquals(case.t, nearest.t, 2e-3f, about)
            assertEquals(case.nearestX, nearest.x, 1e-3f, about)
            assertEquals(case.nearestY, nearest.y, 1e-3f, about)
            assertEquals(case.distance, nearest.distance, 1e-4f, about)
        }
    }

    @Test
    fun theNearestPointOfAStraightSegmentIsExact() {
        val line = CurveFixtures.line()

        line.nearest(0.5f, 0.5f, nearest)
        assertEquals(0, nearest.segment)
        assertEquals(0.6f, nearest.t, 1e-6f)
        assertEquals(0.6f, nearest.x, 1e-6f)
        assertEquals(0.3f, nearest.y, 1e-6f)
        assertEquals(0.2236068f, nearest.distance, 1e-6f)

        line.nearest(2f, 1f, nearest)
        assertEquals(1f, nearest.t)
        assertEquals(1f, nearest.x)
        assertEquals(0.5f, nearest.y)
        assertEquals(1.118034f, nearest.distance, 1e-6f)

        line.nearest(-1f, 0f, nearest)
        assertEquals(0f, nearest.t)
        assertEquals(0f, nearest.x)
        assertEquals(0f, nearest.y)
        assertEquals(1f, nearest.distance, 1e-6f)
    }

    @Test
    fun aPositionOnTheCurveIsItsOwnNearestPoint() {
        for (curve in CurveFixtures.all()) {
            val size = CurveFixtures.sizeOf(curve)
            for (segment in 0 until curve.segmentCount) {
                for (step in 0..20) {
                    curve.pointAt(segment, step / 20f, point)

                    curve.nearest(point[0], point[1], nearest)

                    assertTrue(nearest.distance <= 1e-4f * size, "${nearest.distance} at ${step / 20f} of segment $segment of $curve")
                    assertReportsOnePoint(curve, point[0], point[1])
                }
            }
        }
    }

    @Test
    fun aPositionFarAwayStillFindsTheNearestPoint() {
        val curves = CurveFixtures.all()
        val samples = curves.map { CurveFixtures.sampled(it, perSegment = 10_000) }
        val positions = listOf(100f to -50f, -40f to 0.5f, 0.5f to 75f, -30f to -30f)
        for ((index, curve) in curves.withIndex()) {
            for ((x, y) in positions) {
                curve.nearest(x, y, nearest)

                assertEquals(bruteForceDistance(samples[index], x, y), nearest.distance, 1e-3f, "($x, $y) to $curve")
                assertReportsOnePoint(curve, x, y, rounding = 1e-4f)
            }
        }
    }

    @Test
    fun aCurveAtTheSizeOfAPlotIsHeldToTheSameShareOfItsSize() {
        val random = Random(77)
        val curve = CurveFixtures.scaled(CurveFixtures.mixed(), 400f)
        val samples = CurveFixtures.sampled(curve, perSegment = 10_000)
        repeat(50) {
            val x = -100f + 600f * random.nextFloat()
            val y = -100f + 600f * random.nextFloat()

            curve.nearest(x, y, nearest)

            assertEquals(bruteForceDistance(samples, x, y), nearest.distance, 0.4f, "($x, $y)")
            assertReportsOnePoint(curve, x, y, rounding = 1e-3f)
        }
    }

    @Test
    fun aCurveWithoutSegmentsHasItsPointOrNothing() {
        CurveFixtures.build { moveTo(2f, 3f) }.nearest(2f, 5f, nearest)
        assertEquals(-1, nearest.segment)
        assertEquals(0f, nearest.t)
        assertEquals(2f, nearest.x)
        assertEquals(3f, nearest.y)
        assertEquals(2f, nearest.distance)

        MutableCurve().toCurve().nearest(2f, 5f, nearest)
        assertEquals(-1, nearest.segment)
        assertTrue(nearest.x.isNaN())
        assertTrue(nearest.y.isNaN())
        assertEquals(Float.POSITIVE_INFINITY, nearest.distance)
    }

    @Test
    fun aNewResultHasFoundNothing() {
        val fresh = CurveNearest()

        assertEquals(-1, fresh.segment)
        assertEquals(0f, fresh.t)
        assertTrue(fresh.x.isNaN())
        assertTrue(fresh.y.isNaN())
        assertEquals(Float.POSITIVE_INFINITY, fresh.distance)
    }

    private class Case(
        val curve: Curve,
        val x: Float,
        val y: Float,
        val segment: Int,
        val t: Float,
        val nearestX: Float,
        val nearestY: Float,
        val distance: Float,
    )
}
