package audio.tembra.core.curve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/**
 * The limits a caller states for a point or a handle: inside a rectangle, along one axis, between two neighbours,
 * snapping to given values, and their combination in the order given (spec FR-040 i; contracts/curve-toolkit.md §A).
 */
class HandleLimitTest {

    private val limited = FloatArray(2)

    private fun assertLimited(expectedX: Float, expectedY: Float, limit: HandleLimit, x: Float, y: Float) {
        limit.apply(x, y, limited)
        assertEquals(expectedX, limited[0], "x of ($x, $y) under $limit")
        assertEquals(expectedY, limited[1], "y of ($x, $y) under $limit")
    }

    @Test
    fun noLimitLeavesThePositionAlone() {
        assertLimited(-7f, 12.5f, HandleLimit.None, -7f, 12.5f)
    }

    @Test
    fun aBoxKeepsThePositionInsideItsRectangle() {
        val box = HandleLimit.box(left = 0f, top = 0.25f, right = 1f, bottom = 0.75f)

        assertLimited(0.5f, 0.5f, box, 0.5f, 0.5f)
        assertLimited(0f, 0.25f, box, -2f, -2f)
        assertLimited(1f, 0.75f, box, 2f, 2f)
        assertLimited(0.3f, 0.75f, box, 0.3f, 9f)
        assertLimited(1f, 0.4f, box, 1.01f, 0.4f)
    }

    @Test
    fun anAxisLetsThePositionMoveAlongOneLineOnly() {
        val horizontal = HandleLimit.axis(horizontal = true, at = 0.5f)
        val vertical = HandleLimit.axis(horizontal = false, at = 1f)

        assertLimited(0.2f, 0.5f, horizontal, 0.2f, 0.9f)
        assertLimited(-3f, 0.5f, horizontal, -3f, -4f)
        assertLimited(1f, 0.9f, vertical, 0.2f, 0.9f)
        assertLimited(1f, -4f, vertical, -3f, -4f)
    }

    @Test
    fun betweenKeepsTheLeftToRightOrder() {
        val between = HandleLimit.between(minX = 0.25f, maxX = 0.5f)

        assertLimited(0.3f, 7f, between, 0.3f, 7f)
        assertLimited(0.25f, 7f, between, 0f, 7f)
        assertLimited(0.5f, -7f, between, 0.9f, -7f)
    }

    @Test
    fun snapTakesTheNearestOfTheGivenValuesAlongItsAxis() {
        val values = floatArrayOf(0f, 0.25f, 0.5f, 1f)
        val horizontal = HandleLimit.snap(values, horizontal = true)
        val vertical = HandleLimit.snap(values, horizontal = false)

        assertLimited(0.25f, 0.33f, horizontal, 0.3f, 0.33f)
        assertLimited(0.5f, 0.33f, horizontal, 0.74f, 0.33f)
        assertLimited(1f, 0.33f, horizontal, 0.76f, 0.33f)
        assertLimited(0f, 0.33f, horizontal, -5f, 0.33f)
        assertLimited(1f, 0.33f, horizontal, 5f, 0.33f)
        assertLimited(0.3f, 0.25f, vertical, 0.3f, 0.33f)
        assertLimited(0.125f, 0f, vertical, 0.125f, 0.125f)
    }

    @Test
    fun snapKeepsItsOwnCopyOfTheValues() {
        val values = floatArrayOf(0f, 1f)
        val snap = HandleLimit.snap(values, horizontal = true)

        values[1] = 100f

        assertLimited(1f, 0f, snap, 0.9f, 0f)
    }

    @Test
    fun limitsCombineInTheOrderGiven() {
        val box = HandleLimit.box(left = 0f, top = 0f, right = 1f, bottom = 1f)
        val snap = HandleLimit.snap(floatArrayOf(0.25f, 1.5f), horizontal = true)

        assertLimited(1.5f, 0.5f, box.then(snap), 0.9f, 0.5f)
        assertLimited(1f, 0.5f, snap.then(box), 0.9f, 0.5f)

        val node = HandleLimit.between(0.2f, 0.6f)
            .then(HandleLimit.axis(horizontal = true, at = 0.5f))
            .then(HandleLimit.snap(floatArrayOf(0.1f, 0.35f, 0.5f, 0.75f), horizontal = true))
        assertLimited(0.1f, 0.5f, node, 0f, 0.9f)
        assertLimited(0.35f, 0.5f, node, 0.4f, 0.9f)
        assertLimited(0.5f, 0.5f, node, 2f, -0.9f)
        assertLimited(-1f, 2f, HandleLimit.None.then(HandleLimit.None), -1f, 2f)
    }

    @Test
    fun theLimitedPositionIsWrittenAtTheOffsetAndReadAsAValue() {
        val box = HandleLimit.box(left = 0f, top = 0f, right = 1f, bottom = 1f)
        val points = FloatArray(6) { -1f }

        box.apply(3f, 0.5f, points, offset = 4)

        assertEquals(listOf(-1f, -1f, -1f, -1f, 1f, 0.5f), points.toList())
        assertEquals(CurvePoint(1f, 0.5f), box.apply(3f, 0.5f))
    }

    @Test
    fun limitsAreEqualByWhatTheyState() {
        val first = HandleLimit.box(0f, 0f, 1f, 1f).then(HandleLimit.snap(floatArrayOf(0.5f), horizontal = false))
        val second = HandleLimit.box(0f, 0f, 1f, 1f).then(HandleLimit.snap(floatArrayOf(0.5f), horizontal = false))

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertNotEquals(first, HandleLimit.box(0f, 0f, 1f, 1f).then(HandleLimit.snap(floatArrayOf(0.5f), horizontal = true)))
        assertNotEquals(first, HandleLimit.snap(floatArrayOf(0.5f), horizontal = false).then(HandleLimit.box(0f, 0f, 1f, 1f)))
        assertNotEquals(HandleLimit.axis(horizontal = true, at = 0f), HandleLimit.axis(horizontal = false, at = 0f))
        assertEquals(HandleLimit.None, HandleLimit.None.then(HandleLimit.None))
        assertEquals("HandleLimit(none)", HandleLimit.None.toString())
        assertEquals(
            "HandleLimit(box 0.0,0.0 1.0,1.0; snap y [0.5])",
            first.toString(),
        )
    }

    @Test
    fun aLimitThatCannotBeMetIsRefused() {
        assertFailsWith<IllegalArgumentException> { HandleLimit.box(left = 1f, top = 0f, right = 0f, bottom = 1f) }
        assertFailsWith<IllegalArgumentException> { HandleLimit.box(left = 0f, top = 1f, right = 1f, bottom = 0f) }
        assertFailsWith<IllegalArgumentException> { HandleLimit.between(minX = 1f, maxX = 0f) }
        assertFailsWith<IllegalArgumentException> { HandleLimit.snap(FloatArray(0), horizontal = true) }
    }
}
