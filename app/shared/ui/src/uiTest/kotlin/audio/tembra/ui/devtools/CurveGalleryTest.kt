package audio.tembra.ui.devtools

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.curve.Bend
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurveMorph
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.DelayPlot
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraSpacing
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The developer-only gallery of the curve toolkit (feature 013, contracts/curve-toolkit.md §C; T133; spec User Story 7,
 * FR-042): its panels on one scrolling screen. A free curve whose points and handles drag, with its bounding box, the
 * nearest point to a touch within a finger's width and its straight pieces at a slider's tolerance; the five effect
 * shapes, each following a plain slider; and the curve between a sharp corner and a rounded one at a slider's progress,
 * equal to each shape at its end. Feature 015 adds a fourth (T068, contracts/curve-toolkit-additions.md §2): a stroke
 * and the points kept of it at a slider's tolerance; and a fifth (contracts/curve-toolkit-additions.md §1; spec
 * FR-027): a stretch between two points with its bend handle, which bows it both ways, and the two parts a tap cuts it
 * into, laid over the whole.
 *
 * The free curve's numbers are read from the gallery's own state, which the test hands it; the pictures are read from
 * the plots' captures against opaque stand-ins for their tokens, as the effects' plots are tested: the curve's
 * `lavenderPrimary` is pure green, the reference lines' `outline` pure red, the straight pieces' `rose` pure blue and
 * the ground black. The gallery is a phone's width, 360 dp less the page margins.
 */
@OptIn(ExperimentalTestApi::class)
class CurveGalleryTest {

    private val free = FreeCurveState()
    private val thinning = ThinningState()
    private val bending = BendState()
    private val scroll = ScrollState(0)
    private var slopPx = 0f

    /** The theme with the stand-ins for the plots' tokens and a linear motion. */
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        TembraTheme {
            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(outline = REFERENCE)) {
                CompositionLocalProvider(
                    LocalDawColors provides GalleryColors,
                    LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing),
                ) {
                    slopPx = LocalViewConfiguration.current.touchSlop
                    content()
                }
            }
        }
    }

    /** The gallery over the test's own free curve, in a column that scrolls as the developer view's does. */
    private fun ComposeUiTest.setGallery() {
        setContent {
            Themed {
                Column(Modifier.width(WIDTH).verticalScroll(scroll).testTag(HOST)) {
                    CurveGallery(freeCurve = free, thinning = thinning, bend = bending)
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.dp(value: Dp): Float = with(density) { value.toPx() }

    private fun ComposeUiTest.freePlot(): SemanticsNodeInteraction = onNodeWithTag(CurveGalleryTestTags.FREE_PLOT)

    private fun ComposeUiTest.pointNode(point: Int): SemanticsNodeInteraction = onNodeWithTag(CurveGalleryTestTags.point(point))

    private fun ComposeUiTest.curveNow(): Curve = runOnIdle { free.curve() }

    /** Where the unit position ([x], [y]) of the free curve's plot lies in the plot's own pixels. */
    private fun placeOf(x: Float, y: Float): Offset = Offset(free.transform.pixelX(x), free.transform.pixelY(y))

    private fun squareWidth(): Float = free.transform.right - free.transform.left

    private fun squareHeight(): Float = free.transform.bottom - free.transform.top

    /**
     * Points along [curve] in the unit square, in the curve's order: [SAMPLES] steps of each segment, or fewer of each
     * where the curve has many segments, so that there are at least [SAMPLES] steps in all.
     */
    private fun pointsOf(curve: Curve, steps: Int = max(1, SAMPLES / max(1, curve.segmentCount))): List<Offset> {
        val points = mutableListOf<Offset>()
        for (segment in 0 until curve.segmentCount) {
            for (step in 0..steps) {
                val point = curve.pointAt(segment, step / steps.toFloat())
                points += Offset(point.x, point.y)
            }
        }
        return points
    }

    /** How far the pixel [at] is from the straight piece between the pixels [from] and [to]. */
    private fun distanceToPiece(at: Offset, from: Offset, to: Offset): Float {
        val along = to - from
        val length = along.getDistanceSquared()
        val share = if (length > 0f) (((at.x - from.x) * along.x + (at.y - from.y) * along.y) / length).coerceIn(0f, 1f) else 0f
        return (from + along * share - at).getDistance()
    }

    /** How far the pixel [at] of the free plot is from [curve]: from the chords between [SAMPLES] steps of each segment, which lie on it within a pixel. */
    private fun pixelDistance(curve: Curve, at: Offset): Float {
        val places = pointsOf(curve, SAMPLES).map { placeOf(it.x, it.y) }
        return (1 until places.size).minOf { distanceToPiece(at, places[it - 1], places[it]) }
    }

    /** The direction across [curve] at the fraction [t] of [segment], on the screen: a vector of one pixel. */
    private fun acrossAt(curve: Curve, segment: Int, t: Float): Offset {
        val along = FloatArray(2)
        curve.directionAt(segment, t, along)
        val x = along[0] * squareWidth()
        val y = -along[1] * squareHeight()
        val length = hypot(x, y)
        return Offset(-y / length, x / length)
    }

    /**
     * A finger comes down on the middle of the handle of [point], which is its point, and moves [x] to the right and
     * [y] upward: first as far as the touch slop along the way, which the handle does not count, then the way itself.
     */
    private fun ComposeUiTest.dragPoint(point: Int, x: Dp, y: Dp) {
        val across = dp(x)
        val down = -dp(y)
        val length = hypot(across, down)
        pointNode(point).performTouchInput {
            down(center)
            moveBy(Offset(across / length * slopPx, down / length * slopPx))
            moveBy(Offset(across, down))
            up()
        }
        waitForIdle()
    }

    /** A finger touches the free plot at the pixel [at] and lifts. */
    private fun ComposeUiTest.touchPlot(at: Offset) {
        freePlot().performTouchInput {
            down(at)
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.setSlider(tag: String, value: Float) {
        onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(value) }
        waitForIdle()
    }

    private fun assertNear(expected: Float, actual: Float, tolerance: Float, what: String) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected within $tolerance")
    }

    /** Every join of [curve] is smooth: the curve leaves it the way it arrived, its two handles mirror images through it. */
    private fun assertJoinsSmooth(curve: Curve, what: String) {
        val directions = FloatArray(4)
        for (join in 1 until curve.segmentCount) {
            curve.directionAt(join - 1, 1f, directions, 0)
            curve.directionAt(join, 0f, directions, 2)
            val turn = directions[0] * directions[2] + directions[1] * directions[3]
            assertTrue(turn > 0.9999f, "$what: the curve turns a corner at join $join ($turn)")
            val at = curve.startPoint(join)
            assertNear(2f * curve.x(at) - curve.x(at - 1), curve.x(at + 1), UNIT, "$what: the handles of join $join across")
            assertNear(2f * curve.y(at) - curve.y(at - 1), curve.y(at + 1), UNIT, "$what: the handles of join $join up")
        }
    }

    /** The handle of [point] is centred on the unit position ([x], [y]) of the free plot. */
    private fun ComposeUiTest.assertCentredOn(point: Int, x: Float, y: Float) {
        val plot = freePlot().getBoundsInRoot()
        val box = pointNode(point).getBoundsInRoot()
        val place = placeOf(x, y)
        val across = plot.left + with(density) { place.x.toDp() }
        val down = plot.top + with(density) { place.y.toDp() }
        assertTrue(abs(((box.left + box.right) / 2 - across).value) <= 1f, "the handle of point $point is not at $across across: $box")
        assertTrue(abs(((box.top + box.bottom) / 2 - down).value) <= 1f, "the handle of point $point is not at $down down: $box")
    }

    /** How much of a pixel the curve's colour covers, a reference line's, and a straight piece's. */
    private fun Color.curve(): Float = (green - max(red, blue)).coerceAtLeast(0f)

    private fun Color.reference(): Float = (red - max(green, blue)).coerceAtLeast(0f)

    private fun Color.piece(): Float = (blue - max(red, green)).coerceAtLeast(0f)

    /** The most [share] finds in a pixel within [reach] pixels of [at]; nothing beyond the image. */
    private fun PixelMap.most(at: Offset, reach: Int, share: (Color) -> Float): Float {
        var most = 0f
        val centreX = at.x.toInt()
        val centreY = at.y.toInt()
        for (y in (centreY - reach).coerceAtLeast(0)..(centreY + reach).coerceAtMost(height - 1)) {
            for (x in (centreX - reach).coerceAtLeast(0)..(centreX + reach).coerceAtMost(width - 1)) {
                most = max(most, share(this[x, y]))
            }
        }
        return most
    }

    /** How far from a place a stroke may be drawn and still pass it, in pixels: a dp and a half, at least two pixels. */
    private fun ComposeUiTest.probe(): Int = max(2, dp(PROBE).roundToInt())

    private fun ComposeUiTest.picture(tag: String): PixelMap = onNodeWithTag(tag).performScrollTo().captureToImage().toPixelMap()

    private fun ComposeUiTest.isCurveAt(at: Offset, image: PixelMap): Boolean = image.most(at, probe()) { it.curve() } >= STROKE

    private fun ComposeUiTest.assertCurveAt(at: Offset, image: PixelMap, what: String) {
        assertTrue(isCurveAt(at, image), "$what: no curve at pixel $at; the most there is ${image.most(at, probe()) { it.curve() }}")
    }

    private fun ComposeUiTest.assertNoCurveAt(at: Offset, image: PixelMap, what: String) {
        assertFalse(isCurveAt(at, image), "$what: the curve passes pixel $at")
    }

    /** Where the unit position ([x], [y]) lies in the capture of a plot whose unit square is [padding] in from its edges. */
    private fun pixelOf(x: Float, y: Float, image: PixelMap, left: Float, top: Float, right: Float, bottom: Float): Offset =
        Offset(left + x * (image.width - left - right), image.height - bottom - y * (image.height - top - bottom))

    /** Where a unit position lies in the capture of an effect's shape, whose unit square lies in its box as an effect's plot's does. */
    private fun ComposeUiTest.shapePixelOf(x: Float, y: Float, image: PixelMap): Offset =
        pixelOf(x, y, image, left = dp(SPACING.lg), top = dp(SPACING.md), right = dp(SPACING.lg), bottom = dp(SPACING.lg))

    /** Where a unit position lies in the capture of the glide's plot. */
    private fun ComposeUiTest.glidePixelOf(x: Float, y: Float, image: PixelMap): Offset =
        pixelOf(x, y, image, left = dp(SPACING.xl), top = dp(SPACING.xl), right = dp(SPACING.xl), bottom = dp(SPACING.xl))

    /** The height of the curve in the pixel column of [x] of the glide's plot, from the picture; not a number where there is none. */
    private fun ComposeUiTest.drawnGlideHeight(x: Float, image: PixelMap): Float {
        val column = glidePixelOf(x, 0f, image).x.toInt()
        val top = glidePixelOf(x, 1f, image).y
        val bottom = glidePixelOf(x, 0f, image).y
        var rows = 0
        var sum = 0f
        for (row in 0 until image.height) {
            if (image[column, row].curve() < STROKE) continue
            rows++
            sum += row + 0.5f
        }
        return if (rows == 0) Float.NaN else (bottom - sum / rows) / (bottom - top)
    }

    /** Spec FR-042, US7: one scrolling screen with the panels under their headings, reached as a developer view. */
    @Test
    fun theDeveloperViewShowsItsPanelsUnderTheirHeadings() = runComposeUiTest {
        setContent { TembraTheme { DeveloperViewScreen(DeveloperView.CurveGallery) } }
        assertEquals("devtools.curveGallery", CurveGalleryTestTags.ROOT)
        onNodeWithTag(CurveGalleryTestTags.ROOT).assertIsDisplayed()
        val headings = listOf(
            CurveGalleryCopy.freeHeading,
            CurveGalleryCopy.shapesHeading,
            CurveGalleryCopy.glideHeading,
            CurveGalleryCopy.thinningHeading,
            CurveGalleryCopy.bendHeading,
        )
        for (heading in headings) {
            onNodeWithText(heading).performScrollTo().assertIsDisplayed().assert(isHeading())
        }
        onNodeWithTag(CurveGalleryTestTags.FREE_PLOT).performScrollTo().assertIsDisplayed()
        for (type in EffectType.entries) onNodeWithTag(CurveGalleryTestTags.shape(type)).performScrollTo().assertIsDisplayed()
        onNodeWithTag(CurveGalleryTestTags.GLIDE_PLOT).performScrollTo().assertIsDisplayed()
        onNodeWithTag(CurveGalleryTestTags.THIN_PLOT).performScrollTo().assertIsDisplayed()
        onNodeWithTag(CurveGalleryTestTags.BEND_PLOT).performScrollTo().assertIsDisplayed()
    }

    /** Spec US7 scenario 1: a dragged point takes the curve with it, under the finger, and every join stays smooth. */
    @Test
    fun draggingAPointMovesTheCurveThroughItAndKeepsTheJoinsSmooth() = runComposeUiTest {
        setGallery()
        val before = curveNow()
        assertEquals(3, before.segmentCount, "the free curve has three segments")
        assertJoinsSmooth(before, "at first")
        val point = before.startPoint(1)
        dragPoint(point, 30.dp, 20.dp)
        val after = curveNow()
        val across = dp(30.dp) / squareWidth()
        val up = dp(20.dp) / squareHeight()
        assertNear(before.x(point) + across, after.x(point), UNIT, "the point, 30 dp to the right")
        assertNear(before.y(point) + up, after.y(point), UNIT, "the point, 20 dp upward")
        assertCentredOn(point, before.x(point) + across, before.y(point) + up)
        // The curve passes through it: the segment before it ends there and the one after it begins there.
        assertEquals(after.pointAt(0, 1f), after.pointAt(1, 0f))
        assertEquals(after.x(point), after.pointAt(1, 0f).x)
        assertEquals(after.y(point), after.pointAt(1, 0f).y)
        // Its two handles went with it, so the curve passes it the way it did.
        for (handle in listOf(point - 1, point + 1)) {
            assertNear(before.x(handle) + across, after.x(handle), UNIT, "the handle $handle beside the point, across")
            assertNear(before.y(handle) + up, after.y(handle), UNIT, "the handle $handle beside the point, up")
            assertCentredOn(handle, after.x(handle), after.y(handle))
        }
        assertJoinsSmooth(after, "after the drag")
        // The other points and their handles stay.
        for (other in (0 until before.pointCount).filter { it !in point - 1..point + 1 }) {
            assertEquals(before.x(other), after.x(other), "the point $other moved across")
            assertEquals(before.y(other), after.y(other), "the point $other moved up")
        }
        // The picture: the curve is drawn where the segment after the point runs now, and has left where it ran.
        val image = picture(CurveGalleryTestTags.FREE_PLOT)
        val now = after.pointAt(1, 0.5f)
        val then = before.pointAt(1, 0.5f)
        assertTrue(pixelDistance(after, placeOf(then.x, then.y)) > dp(6.dp), "the segment's old middle is too close to the new curve to tell them apart")
        assertCurveAt(placeOf(now.x, now.y), image, "the middle of the segment after the dragged point")
        assertNoCurveAt(placeOf(then.x, then.y), image, "the old middle of the segment after the dragged point")
    }

    /** Spec US7 scenario 1: a dragged handle changes the bend beside its point and nothing else. */
    @Test
    fun draggingAHandleChangesOnlyTheBendNearIt() = runComposeUiTest {
        setGallery()
        val before = curveNow()
        // The handle of the curve's first point: only the first segment bends.
        dragPoint(1, 24.dp, (-18).dp)
        val first = curveNow()
        assertNear(before.x(1) + dp(24.dp) / squareWidth(), first.x(1), UNIT, "the handle, 24 dp to the right")
        assertNear(before.y(1) - dp(18.dp) / squareHeight(), first.y(1), UNIT, "the handle, 18 dp downward")
        assertCentredOn(1, first.x(1), first.y(1))
        for (other in (0 until before.pointCount).filter { it != 1 }) {
            assertEquals(before.x(other), first.x(other), "the point $other moved across with the first point's handle")
            assertEquals(before.y(other), first.y(other), "the point $other moved up with the first point's handle")
        }
        assertTrue(first.pointAt(0, 0.4f) != before.pointAt(0, 0.4f), "the first segment did not bend")
        for (segment in 1 until before.segmentCount) {
            for (step in 0..4) assertEquals(before.pointAt(segment, step / 4f), first.pointAt(segment, step / 4f), "segment $segment changed")
        }
        // A handle of a join: the handle across the join mirrors it, so the join stays smooth; the far segment stays.
        val join = before.startPoint(1)
        dragPoint(join - 1, (-10).dp, 16.dp)
        val second = curveNow()
        assertNear(first.x(join - 1) - dp(10.dp) / squareWidth(), second.x(join - 1), UNIT, "the join's handle, 10 dp to the left")
        assertNear(first.y(join - 1) + dp(16.dp) / squareHeight(), second.y(join - 1), UNIT, "the join's handle, 16 dp upward")
        assertJoinsSmooth(second, "after a join's handle was dragged")
        for (anchor in 0 until before.pointCount step 3) {
            assertEquals(first.x(anchor), second.x(anchor), "the point $anchor moved across with a handle")
            assertEquals(first.y(anchor), second.y(anchor), "the point $anchor moved up with a handle")
        }
        assertTrue(second.pointAt(1, 0.4f) != first.pointAt(1, 0.4f), "the segment after the join did not bend with its mirrored handle")
        for (step in 0..4) assertEquals(first.pointAt(2, step / 4f), second.pointAt(2, step / 4f), "the far segment changed")
    }

    /** Spec US7 scenario 2: a touch within a finger's width (22 dp) marks the nearest point and shows its distance; a farther one marks nothing. */
    @Test
    fun aTouchWithinAFingersWidthMarksTheNearestPointWithItsDistanceAndAFartherOneMarksNothing() = runComposeUiTest {
        setGallery()
        assertEquals(22f, FreeCurveState.REACH_DP)
        val nearest = onNodeWithTag(CurveGalleryTestTags.FREE_NEAREST)
        nearest.assertTextEquals(CurveGalleryCopy.touchHint)
        val curve = curveNow()
        val on = curve.pointAt(1, 0.5f)
        val foot = placeOf(on.x, on.y)
        val across = acrossAt(curve, 1, 0.5f)

        touchPlot(foot + across * dp(12.dp))
        var distance = runOnIdle { free.distance }
        assertNear(12f, distance, 0.5f, "the distance of a touch 12 dp beside the curve")
        nearest.assertTextEquals(CurveGalleryCopy.nearest(distance))
        var mark = runOnIdle { free.mark }
        assertTrue((placeOf(mark.x, mark.y) - foot).getDistance() <= dp(1.dp), "the marked point $mark is not the curve's nearest, $on")

        // Just inside a finger's width, on the other side of the curve.
        touchPlot(foot - across * dp(21.dp))
        distance = runOnIdle { free.distance }
        assertNear(21f, distance, 0.5f, "the distance of a touch 21 dp beside the curve")
        nearest.assertTextEquals(CurveGalleryCopy.nearest(distance))
        mark = runOnIdle { free.mark }
        assertTrue((placeOf(mark.x, mark.y) - foot).getDistance() <= dp(1.5.dp), "the marked point $mark is not the curve's nearest, $on")

        // Just outside it, and far from it.
        for (away in listOf(23.5.dp, 40.dp)) {
            val touch = foot + across * dp(away)
            assertTrue(pixelDistance(curve, touch) > dp(22.5.dp), "a touch $away beside the curve's middle is nearer to another part of it")
            touchPlot(touch)
            assertTrue(runOnIdle { free.distance }.isNaN(), "a touch $away from the curve marked a point")
            nearest.assertTextEquals(CurveGalleryCopy.nothingNear)
        }
        assertEquals(curve, curveNow(), "a touch changed the curve")
    }

    /** Spec US7, independent test: the curve itself is dragged, and passes under the finger; the page does not scroll under it. */
    @Test
    fun aDragOnTheCurveMouldsItUnderTheFinger() = runComposeUiTest {
        setGallery()
        val before = curveNow()
        val on = before.pointAt(1, 0.5f)
        val from = placeOf(on.x, on.y)
        // The finger ends 20 dp to the left and 6 dp above where it took hold, whatever the touch slop is on the way.
        val to = from + Offset(-dp(20.dp), -dp(6.dp))
        freePlot().performTouchInput {
            down(from)
            moveBy(Offset(-slopPx, 0f))
            moveTo(to)
            up()
        }
        waitForIdle()
        val after = curveNow()
        assertTrue(pixelDistance(before, to) > dp(12.dp), "the finger did not leave the curve as it was")
        assertTrue(pixelDistance(after, to) <= dp(1.5.dp), "the curve does not pass under the finger: ${pixelDistance(after, to)} pixels away")
        assertNear(0f, runOnIdle { free.distance }, 0.5f, "the distance from the finger to the point of the curve it holds")
        for (anchor in 0 until before.pointCount step 3) {
            assertEquals(before.x(anchor), after.x(anchor), "the point $anchor moved across with the curve")
            assertEquals(before.y(anchor), after.y(anchor), "the point $anchor moved up with the curve")
        }
        assertJoinsSmooth(after, "after the curve was dragged")
        assertEquals(0, scroll.value, "the page scrolled under a finger that held the curve")
    }

    /** A drag that starts farther than a finger's width from the curve is the page's: it scrolls, and nothing is marked or moved. */
    @Test
    fun aDragBesideTheCurveScrollsThePage() = runComposeUiTest {
        setGallery()
        val before = curveNow()
        val from = placeOf(0.25f, 0.3f)
        assertTrue(pixelDistance(before, from) > dp(30.dp), "the place the drag starts at is near the curve")
        val way = slopPx + dp(30.dp)
        freePlot().performTouchInput {
            down(from)
            moveBy(Offset(0f, -way / 2))
            moveBy(Offset(0f, -way / 2))
            advanceEventTime(300)
            up()
        }
        waitForIdle()
        assertTrue(scroll.value > 0, "a drag beside the curve did not scroll the page")
        assertEquals(before, curveNow(), "a drag beside the curve changed it")
        assertTrue(runOnIdle { free.distance }.isNaN(), "a drag beside the curve marked a point")
    }

    /** Constitution IV: a focused handle moves its point with the keys alone: the arrows step it, Page Up pages it, Home returns it. */
    @Test
    fun aFocusedHandleMovesItsPointWithTheKeys() = runComposeUiTest {
        setGallery()
        val before = curveNow()
        val point = before.startPoint(2)
        pointNode(point).requestFocus()
        pointNode(point).assertIsFocused()
        pointNode(point).performKeyInput { pressKey(Key.DirectionRight) }
        pointNode(point).performKeyInput { pressKey(Key.DirectionUp) }
        var now = curveNow()
        assertNear(before.x(point) + FreeCurveState.STEP, now.x(point), UNIT / 10, "one step to the right")
        assertNear(before.y(point) + FreeCurveState.STEP, now.y(point), UNIT / 10, "one step upward")
        assertJoinsSmooth(now, "after two steps")
        // The point says where it stands, and so do the handles that went with it.
        for (moved in point - 1..point + 1) {
            pointNode(moved).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.position(now.x(moved), now.y(moved))))
        }
        pointNode(point).performKeyInput { pressKey(Key.PageUp) }
        now = curveNow()
        assertNear(before.y(point) + FreeCurveState.STEP + FreeCurveState.PAGE, now.y(point), UNIT / 10, "a page upward")
        pointNode(point).performKeyInput { pressKey(Key.MoveHome) }
        now = curveNow()
        assertEquals(before.x(point), now.x(point), "Home, across")
        assertEquals(before.y(point), now.y(point), "Home, up")
        assertJoinsSmooth(now, "after Home")
        pointNode(point).assertIsFocused()
    }

    /** Spec FR-042: the curve's straight pieces at the tolerance the slider sets: fewer and longer as it grows. */
    @Test
    fun theStraightPiecesFollowTheToleranceSlider() = runComposeUiTest {
        setGallery()
        val pieces = onNodeWithTag(CurveGalleryTestTags.FREE_PIECES)
        val curve = curveNow()

        setSlider(CurveGalleryTestTags.FREE_TOLERANCE, 0.25f)
        val fine = runOnIdle { free.pieceCount }
        assertEquals(0.25f, runOnIdle { free.tolerance })
        pieces.assertTextEquals(CurveGalleryCopy.pieces(fine))
        val finePicture = picture(CurveGalleryTestTags.FREE_PLOT)

        setSlider(CurveGalleryTestTags.FREE_TOLERANCE, 12f)
        val coarse = runOnIdle { free.pieceCount }
        pieces.assertTextEquals(CurveGalleryCopy.pieces(coarse))
        assertTrue(coarse >= curve.segmentCount, "fewer pieces ($coarse) than the curve has segments")
        assertTrue(coarse * 3 <= fine, "a tolerance 48 times as wide left $coarse of $fine pieces")
        assertEquals(curve, curveNow(), "the tolerance changed the curve")

        // The pieces' ends lie on the curve, and no piece leaves it by more than the tolerance.
        var widest = 0f
        var widestAt = Offset.Zero
        val ends = runOnIdle { (0..coarse).map { free.pieceEnd(it) } }
        val nodes = runOnIdle { (0 until free.pointCount).map { free.position(it) } }.map { placeOf(it.x, it.y) }
        for (index in ends.indices) {
            val end = placeOf(ends[index].x, ends[index].y)
            assertTrue(pixelDistance(curve, end) <= dp(1.dp), "the end $index of the pieces is off the curve")
            if (index == 0) continue
            val middle = (placeOf(ends[index - 1].x, ends[index - 1].y) + end) / 2f
            val away = pixelDistance(curve, middle)
            assertTrue(away <= dp(12.5.dp), "the piece $index leaves the curve by $away pixels")
            // A piece whose middle lies under a handle's node cannot be seen there.
            if (away > widest && nodes.none { (it - middle).getDistance() < dp(16.dp) }) {
                widest = away
                widestAt = middle
            }
        }
        // The picture: where the widest piece cuts the bend short its line is drawn, beside the curve; at the fine tolerance nothing was.
        assertTrue(widest > dp(4.dp), "no piece leaves the curve far enough to be seen beside it: $widest pixels")
        val coarsePicture = picture(CurveGalleryTestTags.FREE_PLOT)
        assertTrue(coarsePicture.most(widestAt, probe()) { it.piece() } >= THIN_STROKE, "no straight piece is drawn at $widestAt")
        assertTrue(finePicture.most(widestAt, probe()) { it.piece() } < THIN_STROKE, "a piece of the fine tolerance is drawn beside the curve at $widestAt")
    }

    /** Spec US7 scenario 3: the glide between a sharp corner and a rounded one equals each shape at its end and lies between them on the way. */
    @Test
    fun theGlideSliderEqualsEachShapeAtItsEndAndLiesBetweenThemOnTheWay() = runComposeUiTest {
        setGallery()
        val corner = GlideShapes.Corner
        val rounded = GlideShapes.Rounded
        assertEquals(2, corner.segmentCount, "the sharp corner is two straight segments")
        assertEquals(1, rounded.segmentCount, "the rounded corner is one segment")
        val tip = corner.yAt(TIP_X)
        val crown = rounded.yAt(TIP_X)
        assertTrue(tip - crown > 0.2f, "the two shapes are too close at their middle to tell them apart")
        val columns = listOf(0.2f, 0.35f, TIP_X, 0.65f, 0.8f)

        // At 0 the curve is the sharp corner.
        var image = picture(CurveGalleryTestTags.GLIDE_PLOT)
        for (x in columns) assertCurveAt(glidePixelOf(x, corner.yAt(x), image), image, "the sharp corner at $x, progress 0")
        assertNoCurveAt(glidePixelOf(TIP_X, crown, image), image, "the rounded corner's crown at progress 0")
        // Both shapes stay drawn behind it as dashed reference lines: a dash of the rounded one lies within a dash's length of its crown.
        assertTrue(
            image.most(glidePixelOf(TIP_X, crown, image), dp(5.dp).roundToInt()) { it.reference() } >= THIN_STROKE,
            "the rounded corner is not drawn behind the curve",
        )

        // At 1 it is the rounded one.
        setSlider(CurveGalleryTestTags.GLIDE_PROGRESS, 1f)
        image = picture(CurveGalleryTestTags.GLIDE_PLOT)
        for (x in columns) assertCurveAt(glidePixelOf(x, rounded.yAt(x), image), image, "the rounded corner at $x, progress 1")
        assertNoCurveAt(glidePixelOf(TIP_X, tip, image), image, "the sharp corner's tip at progress 1")

        // On the way it lies between the two, where the toolkit's own morph puts it, and moves without a jump.
        val morph = CurveMorph.prepare(corner, rounded)
        val between = MutableCurve()
        var last = tip
        for (progress in listOf(0.25f, 0.5f, 0.75f)) {
            setSlider(CurveGalleryTestTags.GLIDE_PROGRESS, progress)
            image = picture(CurveGalleryTestTags.GLIDE_PLOT)
            morph.at(progress, between)
            val expected = between.toCurve().yAt(TIP_X)
            val drawn = drawnGlideHeight(TIP_X, image)
            assertNear(expected, drawn, HEIGHT_TOLERANCE, "the curve's middle at progress $progress")
            assertTrue(drawn < last && drawn > crown, "at progress $progress the curve's middle is at $drawn, not between $last and $crown")
            assertTrue(last - drawn < (tip - crown) * 0.35f, "the curve's middle jumped from $last to $drawn at progress $progress")
            assertNoCurveAt(glidePixelOf(TIP_X, tip, image), image, "the sharp corner's tip at progress $progress")
            last = drawn
        }
        onNodeWithTag(CurveGalleryTestTags.GLIDE_PROGRESS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.percent(0.75f)))
    }

    /** Spec FR-042: each of the five effect shapes follows its slider, with no project and no sound behind it. */
    @Test
    fun theFiveEffectShapesFollowTheirSliders() = runComposeUiTest {
        setGallery()
        val cases = listOf(
            ShapeCase(EffectType.Distortion, 0.9f, DistortionPlot.describe(DistortionSettings()), DistortionPlot.describe(DistortionSettings(drive = 0.9f))) { value, frame ->
                DistortionPlot.fill(DistortionSettings(drive = value ?: DistortionSettings().drive), frame)
            },
            ShapeCase(EffectType.ParametricEq, 12f, EqPlot.describe(EqSettings.Default), EqPlot.describe(EqSettings.Default.withBand(1) { it.copy(gainDb = 12f) })) { value, frame ->
                EqPlot.fill(EqSettings.Default.withBand(1) { it.copy(gainDb = value ?: 0f) }, frame)
            },
            ShapeCase(EffectType.Compressor, -40f, CompressorPlot.describe(CompressorSettings()), CompressorPlot.describe(CompressorSettings(thresholdDb = -40f))) { value, frame ->
                CompressorPlot.fill(CompressorSettings(thresholdDb = value ?: CompressorSettings().thresholdDb), frame)
            },
            ShapeCase(EffectType.Reverb, 6f, ReverbPlot.describe(ReverbSettings()), ReverbPlot.describe(ReverbSettings(decaySeconds = 6f))) { value, frame ->
                ReverbPlot.fill(ReverbSettings(decaySeconds = value ?: ReverbSettings().decaySeconds), frame)
            },
            ShapeCase(EffectType.Delay, 0.8f, DelayPlot.describe(DelaySettings()), DelayPlot.describe(DelaySettings(feedback = 0.8f))) { value, frame ->
                DelayPlot.fill(DelaySettings(feedback = value ?: DelaySettings().feedback), Tempo.Default, TimeSignature.Default, frame)
            },
        )
        assertEquals(EffectType.entries, cases.map { it.type }, "one shape for each of the five effects")
        for (case in cases) {
            val tag = CurveGalleryTestTags.shape(case.type)
            val plain = PlotFrame().also { case.fill(null, it) }
            val moved = PlotFrame().also { case.fill(case.value, it) }
            onNodeWithTag(tag).performScrollTo().assertContentDescriptionEquals(case.described)
            val before = picture(tag)
            val probeAt = clearestPlace(moved, plain, before)
            val place = shapePixelOf(probeAt.x, probeAt.y, before)
            assertNoCurveAt(place, before, "${case.type} before its slider moved")

            setSlider(CurveGalleryTestTags.shapeSlider(case.type), case.value)
            onNodeWithTag(tag).assertContentDescriptionEquals(case.describedMoved)
            assertCurveAt(place, picture(tag), "${case.type} after its slider moved to ${case.value}")
        }
    }

    // --- Thinning (feature 015) ------------------------------------------------------------------------------------------

    private fun ComposeUiTest.thinPlot(): SemanticsNodeInteraction = onNodeWithTag(CurveGalleryTestTags.THIN_PLOT)

    /** Where the unit position ([x], [y]) of the thinning's plot lies in the plot's own pixels. */
    private fun thinPlaceOf(x: Float, y: Float): Offset = Offset(thinning.transform.pixelX(x), thinning.transform.pixelY(y))

    private fun ComposeUiTest.thinSample(index: Int): Offset = runOnIdle { thinPlaceOf(thinning.x(index), thinning.y(index)) }

    private fun ComposeUiTest.keptNow(): List<Int> = runOnIdle { (0 until thinning.count).filter { thinning.isKept(it) } }

    /** A finger drawn through [through], positions of the plot's unit square, in [STROKE_STEPS] moves from each to the next. */
    private fun ComposeUiTest.drawStroke(vararg through: Pair<Float, Float>) {
        val places = through.map { thinPlaceOf(it.first, it.second) }
        thinPlot().performTouchInput {
            down(places.first())
            for (leg in 1 until places.size) {
                val from = places[leg - 1]
                val to = places[leg]
                for (step in 1..STROKE_STEPS) moveTo(from + (to - from) * (step / STROKE_STEPS.toFloat()))
            }
            up()
        }
        waitForIdle()
    }

    /**
     * Feature 015 (contracts/curve-toolkit-additions.md §2; research R17): the panel's own stroke is thinned at the
     * recorder's tolerance, a wider tolerance keeps fewer points and leaves the stroke showing beside the kept line, and
     * none keeps them all; the count is written and said.
     */
    @Test
    fun theThinningFollowsTheToleranceSlider() = runComposeUiTest {
        setGallery()
        onNodeWithText(CurveGalleryCopy.thinningHeading).performScrollTo().assertIsDisplayed().assert(isHeading())
        thinPlot().performScrollTo().assertIsDisplayed().assertContentDescriptionEquals(CurveGalleryCopy.thinningPlot)
        val count = runOnIdle { thinning.count }
        assertEquals(ThinningState.SAMPLE_COUNT, count)
        assertEquals(ThinningState.DEFAULT_TOLERANCE, runOnIdle { thinning.tolerance })

        // At 0.9 % of the height: the sweep up in eight straight pieces, the level stretch and the drop in one each.
        val kept = keptNow()
        assertEquals(11, kept.size, "kept at the recorder's tolerance: $kept")
        assertEquals(0, kept.first())
        assertEquals(count - 1, kept.last())
        onNodeWithTag(CurveGalleryTestTags.THIN_KEPT).performScrollTo().assertTextEquals("Kept 11 of 161 points")
        thinPlot().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept 11 of 161 points"))
        var image = picture(CurveGalleryTestTags.THIN_PLOT)
        for (index in kept) assertCurveAt(thinSample(index), image, "the bead on the kept point $index")

        // At 10 %: the ends, the top of the sweep and the start of the drop.
        setSlider(CurveGalleryTestTags.THIN_TOLERANCE, 0.1f)
        val wide = keptNow()
        assertEquals(4, wide.size, "kept at a tenth of the height: $wide")
        onNodeWithTag(CurveGalleryTestTags.THIN_KEPT).assertTextEquals("Kept 4 of 161 points")
        onNodeWithTag(CurveGalleryTestTags.THIN_TOLERANCE)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "10.0 %"))
        // The kept line cuts the sweep's bend short: the dropped sample furthest from it shows in the stroke's own colour,
        // clear of the line, and no further from it than the tolerance.
        var furthest = 0
        var most = 0f
        runOnIdle {
            var from = 0
            for (index in 1 until count) {
                if (!thinning.isKept(index)) continue
                for (between in from + 1 until index) {
                    val share = (thinning.x(between) - thinning.x(from)) / (thinning.x(index) - thinning.x(from))
                    val away = abs(thinning.y(between) - (thinning.y(from) + (thinning.y(index) - thinning.y(from)) * share))
                    if (away > most) {
                        most = away
                        furthest = between
                    }
                }
                from = index
            }
        }
        assertTrue(most <= 0.1f, "a dropped sample lies $most from the kept line")
        val heightPx = thinning.transform.bottom - thinning.transform.top
        assertTrue(most * heightPx > dp(6.dp), "the stroke is ${most * heightPx} px from the kept line at its furthest")
        image = picture(CurveGalleryTestTags.THIN_PLOT)
        val beside = thinSample(furthest)
        assertTrue(image.most(beside, probe()) { it.reference() } >= THIN_STROKE, "the stroke is not drawn at its dropped sample $furthest")
        assertNoCurveAt(beside, image, "the dropped sample $furthest")
        for (index in wide) assertCurveAt(thinSample(index), image, "the bead on the kept point $index")

        // With no tolerance every sample is kept.
        setSlider(CurveGalleryTestTags.THIN_TOLERANCE, 0f)
        assertEquals(count, keptNow().size)
        onNodeWithTag(CurveGalleryTestTags.THIN_KEPT).assertTextEquals("Kept 161 of 161 points")
    }

    /**
     * Feature 015: a drag across the plot draws a new stroke from where the finger came down, thinned as it grows: a
     * straight one keeps its two ends and a zigzag its corners. A drag up or down is the page's.
     */
    @Test
    fun aDragAcrossTheThinningPlotDrawsAStrokeAndADragAlongItScrollsThePage() = runComposeUiTest {
        setGallery()
        thinPlot().performScrollTo()
        waitForIdle()

        drawStroke(0.1f to 0.2f, 0.9f to 0.8f)
        var count = runOnIdle { thinning.count }
        assertTrue(count in 4..STROKE_STEPS + 1, "the stroke has $count samples")
        runOnIdle {
            assertNear(0.1f, thinning.x(0), UNIT, "the stroke's first sample, across")
            assertNear(0.2f, thinning.y(0), UNIT, "the stroke's first sample, up")
            assertNear(0.9f, thinning.x(count - 1), UNIT, "the stroke's last sample, across")
            assertNear(0.8f, thinning.y(count - 1), UNIT, "the stroke's last sample, up")
            for (index in 1 until count) assertTrue(thinning.x(index) >= thinning.x(index - 1), "sample $index lies left of the one before it")
        }
        assertEquals(listOf(0, count - 1), keptNow(), "a straight stroke keeps its two ends")
        onNodeWithTag(CurveGalleryTestTags.THIN_KEPT).assertTextEquals(CurveGalleryCopy.keptPoints(2, count))

        // Flat enough that the finger passes the slop across before it does so up or down, whatever the plot's shape on
        // the screen: a steeper first leg is a drag down the page on an iPhone, where the plot is less than three
        // times as wide as it is high.
        drawStroke(0.1f to 0.4f, 0.3f to 0.6f, 0.5f to 0.4f, 0.7f to 0.6f, 0.9f to 0.4f)
        count = runOnIdle { thinning.count }
        assertTrue(count > STROKE_STEPS + 1, "the zigzag was not taken as a stroke: $count samples")
        val kept = keptNow()
        assertEquals(5, kept.size, "a zigzag keeps its ends and its three corners: $kept of $count")
        val corners = kept.map { index -> runOnIdle { thinning.y(index) } }
        for ((corner, height) in listOf(0.4f, 0.6f, 0.4f, 0.6f, 0.4f).withIndex()) assertNear(height, corners[corner], UNIT, "corner $corner")
        val image = picture(CurveGalleryTestTags.THIN_PLOT)
        for (index in kept) assertCurveAt(thinSample(index), image, "the bead on the corner $index")

        // A finger that goes down the plot is the page's: it scrolls and the stroke stays.
        val scrolled = scroll.value
        assertTrue(scrolled > 0, "the page is not scrolled to the thinning panel")
        val way = slopPx + dp(30.dp)
        thinPlot().performTouchInput {
            down(thinPlaceOf(0.5f, 0.9f))
            moveBy(Offset(0f, way / 2))
            moveBy(Offset(0f, way / 2))
            advanceEventTime(300)
            up()
        }
        waitForIdle()
        assertTrue(scroll.value < scrolled, "a drag down the thinning plot did not scroll the page")
        assertEquals(count, runOnIdle { thinning.count }, "a drag down the plot changed the stroke")
        assertEquals(kept, keptNow())
    }

    // --- Bend (feature 015) ----------------------------------------------------------------------------------------------

    private fun ComposeUiTest.bendPlot(): SemanticsNodeInteraction = onNodeWithTag(CurveGalleryTestTags.BEND_PLOT)

    private fun ComposeUiTest.bendHandle(): SemanticsNodeInteraction = onNodeWithTag(CurveGalleryTestTags.BEND_HANDLE)

    private fun ComposeUiTest.bendNow(): Bend = runOnIdle { bending.bend }

    /**
     * Where a stretch of the shape [shape] stands at the share [p] of its length, in the bend plot's own pixels: the
     * stretch runs from the lower left corner of the plot's unit square to its upper right one.
     */
    private fun bendPlaceOf(p: Float, shape: Bend): Offset = Offset(bending.transform.pixelX(p), bending.transform.pixelY(shape.at(p)))

    /** How far the stretch's second point stands above its first on the screen, in pixels. */
    private fun bendRise(): Float = bending.transform.bottom - bending.transform.top

    /**
     * A finger comes down on the middle of the bend handle and moves [upward] pixels up the plot, down it for a
     * negative way: first as far as the touch slop, which the handle does not count, then the way itself.
     */
    private fun ComposeUiTest.dragBendHandle(upward: Float) {
        val slop = if (upward < 0f) slopPx else -slopPx
        bendHandle().performTouchInput {
            down(center)
            moveBy(Offset(0f, slop))
            moveBy(Offset(0f, -upward))
            up()
        }
        waitForIdle()
    }

    /** The bend handle is centred on the middle of the stretch's length, on the stretch as [shape] bends it. */
    private fun ComposeUiTest.assertBendHandleOn(shape: Bend) {
        val plot = bendPlot().getBoundsInRoot()
        val box = bendHandle().getBoundsInRoot()
        val place = bendPlaceOf(0.5f, shape)
        val across = plot.left + with(density) { place.x.toDp() }
        val down = plot.top + with(density) { place.y.toDp() }
        assertTrue(abs(((box.left + box.right) / 2 - across).value) <= 1f, "the bend handle is not half way along the stretch, at $across: $box")
        assertTrue(abs(((box.top + box.bottom) / 2 - down).value) <= 1f, "the bend handle is not on the stretch, at $down down: $box")
    }

    /**
     * Feature 015 (contracts/curve-toolkit-additions.md §1; spec FR-027): the stretch is straight at first; its handle,
     * half way along it, bows it up and down under the finger (`Bend.moulded`) and never past the most a bend gives, a
     * quarter and three quarters of the stretch's height; a double tap makes it straight again, and so does Home; and
     * the page does not scroll under the handle.
     */
    @Test
    fun theBendHandleBowsTheStretchBothWaysAndADoubleTapMakesItStraight() = runComposeUiTest {
        setGallery()
        onNodeWithText(CurveGalleryCopy.bendHeading).performScrollTo().assertIsDisplayed().assert(isHeading())
        bendPlot().performScrollTo().assertIsDisplayed().assertContentDescriptionEquals(CurveGalleryCopy.bendPlot)
        waitForIdle()
        val scrolled = scroll.value
        assertEquals(Bend.Straight, bendNow(), "the stretch at first")
        assertTrue(bendRise() > dp(100.dp), "the case's own ground: the stretch is ${bendRise()} pixels high")
        assertBendHandleOn(Bend.Straight)
        var image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) assertCurveAt(bendPlaceOf(p, Bend.Straight), image, "the straight stretch at $p of its length")

        // Up by 20 dp: the handle goes with the finger, and the bend is the one whose handle stands there.
        dragBendHandle(dp(20.dp))
        val bowed = bendNow()
        val height = 0.5f + dp(20.dp) / bendRise()
        assertNear(height, bowed.handle, BEND_UNIT, "the handle's height after 20 dp upward")
        assertEquals(Bend.Straight.x, bowed.x, "the handle moved the bend along the stretch")
        assertNear(Bend.Straight.moulded(height).y, bowed.y, 2 * BEND_UNIT, "the bend that puts the handle there")
        assertBendHandleOn(bowed)
        bendHandle().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.percent(bowed.handle)))
        // The picture: the stretch is drawn where the bend puts it, and has left where it ran straight.
        image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) assertCurveAt(bendPlaceOf(p, bowed), image, "the bowed stretch at $p of its length")
        assertTrue((bendPlaceOf(0.3f, Bend.Straight) - bendPlaceOf(0.3f, bowed)).getDistance() > dp(8.dp), "the case's own ground: the bowed stretch is too close to the straight one to tell them apart")
        assertNoCurveAt(bendPlaceOf(0.3f, Bend.Straight), image, "where the stretch ran straight")
        assertEquals(scrolled, scroll.value, "the page scrolled under a finger that held the bend handle")

        // Down by more than the bend allows: the handle stops a quarter of the way up, the slowest start a bend gives.
        dragBendHandle(-dp(80.dp))
        assertEquals(0f, bendNow().y, "the bend at its lowest")
        assertNear(0.25f, bendNow().handle, 0.001f, "the handle's height at the lowest bend")
        assertBendHandleOn(bendNow())
        // And up by more than it allows: three quarters of the way up.
        dragBendHandle(dp(90.dp))
        assertEquals(1f, bendNow().y, "the bend at its highest")
        assertNear(0.75f, bendNow().handle, 0.001f, "the handle's height at the highest bend")
        assertBendHandleOn(bendNow())
        assertEquals(scrolled, scroll.value, "the page scrolled under a finger that held the bend handle")

        // A double tap on the handle: straight again.
        bendHandle().performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(Bend.Straight, bendNow(), "the stretch after a double tap on its handle")
        assertTrue(runOnIdle { bending.cut }.isNaN(), "a double tap on the handle cut the stretch")
        image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) assertCurveAt(bendPlaceOf(p, Bend.Straight), image, "the stretch made straight, at $p of its length")

        // The keys: Up and Down step the handle, Page Up and Page Down page it, Home makes the stretch straight.
        bendHandle().requestFocus()
        bendHandle().assertIsFocused()
        bendHandle().performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.5f + BendState.STEP, bendNow().handle, 0.001f, "one step upward")
        bendHandle().performKeyInput { pressKey(Key.PageDown) }
        assertNear(0.5f + BendState.STEP - BendState.PAGE, bendNow().handle, 0.001f, "a page downward")
        bendHandle().performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(Bend.Straight, bendNow(), "the stretch after Home")
        bendHandle().assertIsFocused()
    }

    /**
     * Feature 015 (contracts/curve-toolkit-additions.md §1; spec FR-019, FR-027): a tap on the plot cuts the stretch
     * where it is tapped (`Bend.split`), and the two parts, each a bend of its own, are drawn in two colours over the
     * whole, which shows beside them: they lie on it at every place. The handle still bows the whole and the parts
     * follow; a tap beside the stretch makes it whole again.
     */
    @Test
    fun aTapCutsTheStretchIntoTwoPartsThatLieOnTheWhole() = runComposeUiTest {
        setGallery()
        bendPlot().performScrollTo()
        waitForIdle()
        val cutLine = onNodeWithTag(CurveGalleryTestTags.BEND_CUT)
        cutLine.assertTextEquals(CurveGalleryCopy.bendWhole)
        bendPlot().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.bendWhole))
        assertTrue(runOnIdle { bending.cut }.isNaN(), "the stretch is cut before any tap")
        dragBendHandle(dp(20.dp))
        val bowed = bendNow()
        // Whole, the stretch is one line in the curve's colour, with nothing under it.
        var image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) {
            assertCurveAt(bendPlaceOf(p, bowed), image, "the whole stretch at $p of its length")
            assertTrue(image.most(bendPlaceOf(p, bowed), probe()) { it.reference() } < THIN_STROKE, "something lies under the whole stretch at $p of its length")
        }

        // A tap on the stretch, three tenths of the way along it.
        bendPlot().performTouchInput { click(bendPlaceOf(0.3f, bowed)) }
        waitForIdle()
        val cut = runOnIdle { bending.cut }
        assertNear(0.3f, cut, UNIT, "where the tap cut the stretch")
        assertEquals(bowed, bendNow(), "the cut changed the stretch's bend")
        val parts = bowed.split(cut)
        assertEquals(parts.first, runOnIdle { bending.left }, "the bend of the part before the cut")
        assertEquals(parts.second, runOnIdle { bending.right }, "the bend of the part after the cut")
        assertTrue(parts.first != bowed && parts.second != bowed, "the case's own ground: a part has the whole's bend")
        cutLine.assertTextEquals(CurveGalleryCopy.bendCut(cut))
        assertEquals("Cut at 30 % of its length: both parts keep the shape.", CurveGalleryCopy.bendCut(0.3f))
        bendPlot().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.bendCut(cut)))

        // The picture: before the cut the first part in the curve's colour, after it the second in the pieces', both
        // where the whole stretch runs, and the whole showing beside each of them.
        image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) {
            val place = bendPlaceOf(p, bowed)
            if (p < cut) {
                assertCurveAt(place, image, "the part before the cut, at $p of the stretch's length")
                assertTrue(image.most(place, probe()) { it.piece() } < THIN_STROKE, "the part after the cut is drawn before it, at $p of the stretch's length")
            } else {
                assertTrue(image.most(place, probe()) { it.piece() } >= STROKE, "the part after the cut does not lie on the whole at $p of the stretch's length")
                assertNoCurveAt(place, image, "the part before the cut, drawn after it at $p of the stretch's length")
            }
            assertTrue(image.most(place, probe()) { it.reference() } >= THIN_STROKE, "the whole stretch does not show beside its parts at $p of its length")
        }

        // The handle bows the whole, and the two parts follow it from the same cut.
        dragBendHandle(-dp(30.dp))
        val lower = bendNow()
        assertTrue(bowed.handle - lower.handle > 0.15f, "the handle did not bow the cut stretch: ${bowed.handle} to ${lower.handle}")
        assertEquals(cut, runOnIdle { bending.cut }, "the cut moved with the handle")
        assertEquals(lower.split(cut).first, runOnIdle { bending.left }, "the bend of the part before the cut, after the handle moved")
        assertEquals(lower.split(cut).second, runOnIdle { bending.right }, "the bend of the part after the cut, after the handle moved")
        image = picture(CurveGalleryTestTags.BEND_PLOT)
        assertCurveAt(bendPlaceOf(0.15f, lower), image, "the part before the cut, after the handle moved")
        assertTrue(image.most(bendPlaceOf(0.7f, lower), probe()) { it.piece() } >= STROKE, "the part after the cut does not lie on the whole after the handle moved")

        // A tap beside the stretch, in the room around its square: whole again.
        bendPlot().performTouchInput { click(Offset(bending.transform.left / 2, bending.transform.pixelY(0.5f))) }
        waitForIdle()
        assertTrue(runOnIdle { bending.cut }.isNaN(), "a tap beside the stretch did not make it whole")
        assertEquals(lower, bendNow(), "making the stretch whole changed its bend")
        cutLine.assertTextEquals(CurveGalleryCopy.bendWhole)
        image = picture(CurveGalleryTestTags.BEND_PLOT)
        for (p in PARTS_OF_A_STRETCH) {
            assertCurveAt(bendPlaceOf(p, lower), image, "the stretch made whole, at $p of its length")
            assertTrue(image.most(bendPlaceOf(p, lower), probe()) { it.piece() } < THIN_STROKE, "a part is still drawn on the whole stretch at $p of its length")
        }
    }

    /** Constitution IV: every handle and every slider has a name and says its value. */
    @Test
    fun everyHandleAndEverySliderIsNamedAndSaysItsValue() = runComposeUiTest {
        setGallery()
        val curve = curveNow()
        val names = (0 until curve.pointCount).map { CurveGalleryCopy.point(it) }
        assertEquals(names.size, names.distinct().size, "two handles share a name: $names")
        for (point in 0 until curve.pointCount) {
            pointNode(point)
                .performScrollTo()
                .assertContentDescriptionEquals(names[point])
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.position(curve.x(point), curve.y(point))))
        }
        val sliders = mapOf(
            CurveGalleryTestTags.FREE_TOLERANCE to (CurveGalleryCopy.tolerance to CurveGalleryCopy.dp(FreeCurveState.DEFAULT_TOLERANCE_DP)),
            CurveGalleryTestTags.shapeSlider(EffectType.Distortion) to ("Distortion, Drive" to "35 %"),
            CurveGalleryTestTags.shapeSlider(EffectType.ParametricEq) to ("Parametric EQ, Band 2 gain" to "+0.0dB"),
            CurveGalleryTestTags.shapeSlider(EffectType.Compressor) to ("Compressor, Threshold" to "−18.0dB"),
            CurveGalleryTestTags.shapeSlider(EffectType.Reverb) to ("Reverb, Decay" to "1.8 s"),
            CurveGalleryTestTags.shapeSlider(EffectType.Delay) to ("Delay, Feedback" to "35 %"),
            CurveGalleryTestTags.GLIDE_PROGRESS to (CurveGalleryCopy.progress to CurveGalleryCopy.percent(0f)),
            CurveGalleryTestTags.THIN_TOLERANCE to (CurveGalleryCopy.thinningTolerance to "0.9 %"),
        )
        for ((tag, words) in sliders) {
            onNodeWithTag(tag)
                .performScrollTo()
                .assertContentDescriptionEquals(words.first)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, words.second))
        }
        // The bend handle is named, and says how far up its stretch it stands.
        bendHandle()
            .performScrollTo()
            .assertContentDescriptionEquals(CurveGalleryCopy.bendHandle)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, CurveGalleryCopy.percent(0.5f)))
        // A slider's new value is said at once.
        setSlider(CurveGalleryTestTags.shapeSlider(EffectType.Compressor), -30f)
        onNodeWithTag(CurveGalleryTestTags.shapeSlider(EffectType.Compressor))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−30.0dB"))
    }

    /**
     * The place on [moved]'s main curve that lies farthest from [plain]'s and from every bar of either picture, in the
     * unit square: where a probe tells the two pictures apart. Fails where they are nowhere 8 dp apart.
     */
    private fun ComposeUiTest.clearestPlace(moved: PlotFrame, plain: PlotFrame, image: PixelMap): Offset {
        val bars = ((1 until moved.barCount).map { moved.barX(it) } + (1 until plain.barCount).map { plain.barX(it) }).map { shapePixelOf(it, 0f, image).x }
        val others = pointsOf(plain.curves[0].toCurve()).map { shapePixelOf(it.x, it.y, image) }
        var best = Offset.Zero
        var bestDistance = 0f
        for (point in pointsOf(moved.curves[0].toCurve())) {
            if (point.x < 0.03f || point.x > 0.97f || point.y < 0.03f || point.y > 0.97f) continue
            val at = shapePixelOf(point.x, point.y, image)
            if (bars.any { abs(it - at.x) < dp(6.dp) }) continue
            val distance = others.minOfOrNull { (it - at).getDistance() } ?: Float.MAX_VALUE
            if (distance > bestDistance) {
                bestDistance = distance
                best = point
            }
        }
        assertTrue(bestDistance > dp(8.dp), "the two pictures are nowhere far enough apart to tell: $bestDistance pixels")
        return best
    }

    /**
     * One effect's shape and its slider: the [value] the slider is moved to, what the plot says before and after, and
     * [fill], which draws the effect's picture with its slider at a value, or at its default for none.
     */
    private class ShapeCase(
        val type: EffectType,
        val value: Float,
        val described: String,
        val describedMoved: String,
        val fill: (value: Float?, into: PlotFrame) -> Unit,
    )

    private companion object {
        const val HOST = "host"

        /** A phone's page: 360 dp less the page margins. */
        val WIDTH = 328.dp

        /** The stand-ins for the plots' tokens. */
        val CURVE = Color(0xFF00FF00)
        val REFERENCE = Color(0xFFFF0000)
        val PIECE = Color(0xFF0000FF)
        val GROUND = Color(0xFF000000)
        val GalleryColors = DawColors.Default.copy(
            canvasLevel0 = GROUND,
            lavenderPrimary = CURVE,
            rose = PIECE,
            gridOverlayFaint = Color(0x1F0000FF),
            gridOverlay = Color(0x330000FF),
        )

        /** The share of a pixel the curve's two-dp stroke covers where it passes, and a one-dp line's wherever its pixels fall. */
        const val STROKE = 0.5f
        const val THIN_STROKE = 0.3f

        /** How far from a place a stroke may be drawn and still pass it. */
        val PROBE = 1.5.dp

        /** How close two positions of the unit square are when a drag of whole pixels put one on the other. */
        const val UNIT = 0.01f

        /** How far a height read from a picture may be from the mathematics' own, in the unit square. */
        const val HEIGHT_TOLERANCE = 0.04f

        /** The points of a segment a distance is measured from. */
        const val SAMPLES = 64

        /** The horizontal position of the sharp corner's tip. */
        const val TIP_X = 0.5f

        /** The moves of a finger from one place of a drawn stroke to the next. */
        const val STROKE_STEPS = 12

        /**
         * The shares of the bend plot's stretch a picture is read at: clear of its two points, of the handle half way
         * along it, which is 44 dp across, and of the cut a test makes three tenths of the way along.
         */
        val PARTS_OF_A_STRETCH = listOf(0.15f, 0.22f, 0.38f, 0.7f, 0.8f)

        /** How close two heights on the bend plot's stretch are when a drag of whole pixels put one on the other: the stretch is 144 dp high. */
        const val BEND_UNIT = 0.02f

        val SPACING = TembraSpacing()
    }
}
