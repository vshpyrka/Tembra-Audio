package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.pads.testInputCancelsPointers
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.EDGE_SCROLL_PX
import audio.tembra.ui.timeline.components.viewportGestures
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toPersistentList

/**
 * A lane's gestures by touch (feature 015, contracts/automation-ui.md §4, the touch column for User Story 1; spec
 * FR-019 to FR-023; T048): a tap on the line adds a point at that place, a tap within reach of a point selects the
 * nearest and adds nothing, a tap elsewhere clears the selection; only a drag that starts within reach of a selected
 * point moves anything, on every move and under the finger, and ends with one `settle`; every other drag is left to the
 * timeline; a running take locks all of it.
 *
 * The lane is stateless, so the test is the plain UI's: a 320 by 168 dp lane on a track's volume, laid inside a box
 * that carries the timeline's own `viewportGestures`, as a row does, so that "left to the timeline" is seen as that
 * box scrolling. The callbacks are recorded and answered as the controller answers them (a selection is shown, a move
 * puts the points where they are wanted). The view rests at the start with a lead-in of 24 dp and 20 dp to a beat:
 * beat `b` stands 24 + 20·b dp from the lane's leading edge; the fader's throw puts 0 dB at 55.2 dp from the lane's
 * top, −12 dB at 84 dp, the top (+6 dB) at 12 dp and silence at 156 dp. Every drag's first move is longer than the
 * touch slop of either platform (8 dp on Android, 18 dp on iOS), so that each move of a drag is one report.
 */
@OptIn(ExperimentalTestApi::class)
class AutomationLaneGestureTest {

    private data class Move(val target: AutomationTarget, val first: Int, val points: List<AutomationPoint>)

    private val track = TrackId("t1")
    private val volume = AutomationTarget.TrackVolume(track)

    /** −12 dB at beat 4 (104 dp across the lane) rising to 0 dB at beat 10 (224 dp). */
    private val fade = curveOf(4.0 to -12f, 10.0 to 0f)

    /** Two points half a beat apart, 10 dp: closer together than a finger. */
    private val close = curveOf(8.0 to -12f, 8.5 to -12f)

    private val lane = mutableStateOf(volumeLane(fade))

    /** The content's density and the view it shows, set as the content is composed; the view never changes during a test. */
    private var pixelDensity: Density = Density(1f)
    private var viewport = viewportAt(1.0)

    private val added = mutableListOf<Pair<AutomationTarget, Beats>>()
    private val selected = mutableListOf<Triple<AutomationTarget, Int, Int>>()
    private val moves = mutableListOf<Move>()
    private var cleared = 0
    private var settled = 0

    /** What the lane asked its row to scroll by, and what the timeline's own gestures scrolled by. */
    private val edgeScrolls = mutableListOf<Double>()
    private val timelineScrolls = mutableListOf<Double>()

    private val callbacks = AutomationCallbacks.None.copy(
        onAddPoint = { target, beats -> added += target to beats },
        onSelect = { target, first, count ->
            selected += Triple(target, first, count)
            lane.value = lane.value.copy(selection = PointSelection(target, first, count))
        },
        onClearSelection = {
            cleared++
            lane.value = lane.value.copy(selection = null)
        },
        onMovePoints = { target, first, points ->
            moves += Move(target, first, points)
            val curve = checkNotNull(lane.value.curve)
            lane.value = lane.value.copy(curve = curve.copy(points = curve.points.toMutableList().also { all -> points.forEachIndexed { index, point -> all[first + index] = point } }.toPersistentList()))
        },
        onSettle = { settled++ },
    )

    private fun curveOf(vararg points: Pair<Double, Float>): AutomationCurve =
        AutomationCurve(on = true, points = points.map { (beats, value) -> AutomationPoint(Beats(beats), value) }.toPersistentList())

    private fun volumeLane(curve: AutomationCurve?, selection: Int? = null) = LaneUi(
        owner = RackTarget.Track(track),
        target = volume,
        title = AutomationCopy.volume,
        ownerName = "Track 1",
        curve = curve,
        scale = VolumeScale,
        plain = -12f,
        on = curve != null,
        selection = selection?.let { PointSelection(volume, it) },
    )

    /** The view at rest at the start, the lead-in showing, at [pixels] to a dp. */
    private fun viewportAt(pixels: Double): TimelineViewport = TimelineViewport(
        pixelsPerBeat = DP_PER_BEAT,
        scrollBeats = Beats.Zero,
        widthPx = WIDTH.value * pixels,
        densityScale = pixels,
        projectLengthBeats = Beats(64.0),
        leadInPx = LEAD_IN.value * pixels,
    ).scrollToStart()

    private fun ComposeUiTest.setLane(shown: LaneUi = lane.value) {
        lane.value = shown
        setContent {
            TembraTheme {
                val density = LocalDensity.current
                val view = remember(density) { viewportAt(density.density.toDouble()) }
                pixelDensity = density
                viewport = view
                Box(Modifier.size(WIDTH, HEIGHT).viewportGestures(dragScrolls = true, onZoomAround = { _, _ -> }, onScrollBy = { timelineScrolls += it })) {
                    AutomationLane(
                        lane = lane.value,
                        row = ROW,
                        viewport = view,
                        grid = GridSize.Off,
                        signature = TimeSignature.Default,
                        live = null,
                        writing = null,
                        callbacks = callbacks,
                        modifier = Modifier.fillMaxSize(),
                        onScrollBy = { edgeScrolls += it },
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun px(dp: Dp): Float = with(pixelDensity) { dp.toPx() }

    private fun ComposeUiTest.laneHeight(): Float = onNodeWithTag(TAG).fetchSemanticsNode().size.height.toFloat()

    private fun ComposeUiTest.laneWidth(): Float = onNodeWithTag(TAG).fetchSemanticsNode().size.width.toFloat()

    /** Where [beats] stands across the lane, in its pixels, and the beat under a pixel. */
    private fun xOf(beats: Double): Float = viewport.xOf(Beats(beats)).toFloat()

    private fun beatsAt(x: Float): Double = viewport.beatsAt(x.toDouble()).value

    /** The row of the lane's pixels at the fader's [db]: the travel lies 12 dp inside the lane's top and foot. */
    private fun ComposeUiTest.rowOf(db: Float): Float {
        val foot = laneHeight() - px(INSET)
        return foot - VolumeScale.travelOf(db) * (foot - px(INSET))
    }

    private fun ComposeUiTest.tap(x: Float, y: Float) {
        onNodeWithTag(TAG).performTouchInput { click(Offset(x, y)) }
        waitForIdle()
    }

    /** One finger down at [from], moved to each of [through] in turn, and lifted. */
    private fun ComposeUiTest.drag(from: Offset, through: List<Offset>) {
        onNodeWithTag(TAG).performTouchInput {
            down(from)
            for (place in through) moveTo(place)
            up()
        }
        waitForIdle()
    }

    private fun assertNothingChanged(what: String) {
        assertEquals(emptyList(), added, "$what added a point")
        assertEquals(emptyList(), moves, "$what moved a point")
        assertEquals(0, settled, "$what closed a step")
    }

    /** [actual] is the beat [expected] to within a pixel of the view. */
    private fun assertBeats(expected: Double, actual: Beats, what: String) {
        assertTrue(abs(actual.value - expected) * viewport.devicePixelsPerBeat <= A_PIXEL, "$what: at beat ${actual.value}, expected $expected")
    }

    /** The point a move asks for stands under [finger], in time and in value, to within a pixel. */
    private fun ComposeUiTest.assertUnder(finger: Offset, point: AutomationPoint, what: String) {
        assertBeats(beatsAt(finger.x), point.beats, "$what in time")
        assertTrue(abs(rowOf(point.value) - finger.y) <= A_PIXEL, "$what in value: ${point.value} dB at row ${rowOf(point.value)}, the finger at ${finger.y}")
    }

    /** Spec FR-019: a tap on the line, away from a point, adds a point at the tapped place in time; the controller places and selects it. */
    @Test
    fun aTapOnTheLineAddsAPointAtThatPlace() = runComposeUiTest {
        setLane()
        // Beat 7 is half way up the fade: the line passes half way between 84 and 55.2 dp there.
        val x = xOf(7.0)
        val onTheLine = (rowOf(-12f) + rowOf(0f)) / 2
        tap(x, onTheLine)
        assertEquals(1, added.size, "a tap on the line")
        assertEquals(volume, added[0].first)
        assertBeats(7.0, added[0].second, "the point is added under the touch, unsnapped")
        assertEquals(emptyList(), selected, "the lane selects nothing itself: the controller selects what it adds")
        assertEquals(0, cleared)

        // Within 22 dp of the line, here 18 dp under it where it lies flat before its first point.
        added.clear()
        tap(xOf(1.0), rowOf(-12f) + px(18.dp))
        assertEquals(1, added.size, "a tap 18 dp from the line")
        assertBeats(1.0, added[0].second, "the place of a tap beside the line")
        // And after the last point, where the line is flat again.
        added.clear()
        tap(xOf(13.0), rowOf(0f) - px(18.dp))
        assertEquals(1, added.size, "a tap by the line after its last point")
        assertBeats(13.0, added[0].second, "the place of a tap after the last point")
    }

    /** Spec FR-020: a tap anywhere else adds nothing and clears the selection. */
    @Test
    fun aTapAwayFromTheLineAndThePointsClearsTheSelection() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        // 26 dp under the flat line before the first point: beyond a touch's reach of 22 dp.
        tap(xOf(1.0), rowOf(-12f) + px(26.dp))
        assertEquals(1, cleared, "a tap 26 dp from the line")
        assertEquals(null, lane.value.selection)
        assertNothingChanged("a tap elsewhere")
        assertEquals(emptyList(), selected)
        // Far from everything, at the lane's foot.
        tap(xOf(7.0), laneHeight() - px(6.dp))
        assertEquals(2, cleared, "a tap at the lane's foot")
        assertNothingChanged("a tap at the lane's foot")
    }

    /** Spec FR-020: a tap within reach of a point selects it and adds nothing; a point is found before the line it lies on. */
    @Test
    fun aTapWithinReachOfAPointSelectsItAndAddsNothing() = runComposeUiTest {
        setLane()
        // On the point itself, which is on the line too.
        tap(xOf(10.0), rowOf(0f))
        assertEquals(listOf(Triple<AutomationTarget, Int, Int>(volume, 1, 1)), selected, "a tap on the second point")
        // 18 dp from the first point, along the line: within reach of the point, and of the line.
        tap(xOf(4.0) - px(18.dp), rowOf(-12f))
        assertEquals(Triple<AutomationTarget, Int, Int>(volume, 0, 1), selected.last(), "a tap 18 dp from the first point")
        assertEquals(2, selected.size)
        // 26 dp from it along the line: beyond the point's reach, so it is the line's.
        tap(xOf(4.0) - px(26.dp), rowOf(-12f))
        assertEquals(2, selected.size, "a tap 26 dp from the point selects nothing")
        assertEquals(1, added.size, "a tap on the line 26 dp from the point adds")
        assertEquals(0, cleared)
        assertEquals(emptyList(), moves)
    }

    /** Spec FR-020: where two points are within reach the nearer is taken, selected or not, also of points closer together than a finger. */
    @Test
    fun aTapTakesTheNearestPointSelectedOrNot() = runComposeUiTest {
        setLane(volumeLane(close))
        val row = rowOf(-12f)
        // The points stand 10 dp apart; 3 dp from the second is 7 dp from the first.
        tap(xOf(8.5) - px(3.dp), row)
        assertEquals(Triple<AutomationTarget, Int, Int>(volume, 1, 1), selected.last(), "the second point is the nearer")
        tap(xOf(8.0) + px(3.dp), row)
        assertEquals(Triple<AutomationTarget, Int, Int>(volume, 0, 1), selected.last(), "the first point is the nearer")
        // The first point is selected now: a tap nearer to the second takes the second all the same.
        assertEquals(PointSelection(volume, 0), lane.value.selection)
        tap(xOf(8.5) - px(3.dp), row + px(6.dp))
        assertEquals(Triple<AutomationTarget, Int, Int>(volume, 1, 1), selected.last(), "the nearer point is taken though another is selected")
        assertNothingChanged("three taps on points")
        assertEquals(0, cleared)
    }

    /**
     * Spec FR-021 to FR-023: a drag that starts within reach of the selected point is the lane's. Every move reports the
     * point where the finger is, in time and in value, made from the curve as it was at the touch; nothing is eased; the
     * release closes one step; and the timeline under the lane does not scroll.
     */
    @Test
    fun aDragFromTheSelectedPointMovesItOnEveryMoveAndSettlesOnce() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        // Down 10 dp from the point, then four moves: up, right and up, left, far down.
        val from = Offset(xOf(10.0) + px(10.dp), rowOf(0f) + px(4.dp))
        val through = listOf(
            from + Offset(0f, -px(24.dp)),
            from + Offset(px(30.dp), -px(30.dp)),
            from + Offset(-px(40.dp), -px(10.dp)),
            from + Offset(px(12.dp), px(60.dp)),
        )
        drag(from, through)

        assertEquals(through.size, moves.size, "one report for every move")
        for ((index, move) in moves.withIndex()) {
            val finger = through[index]
            assertEquals(volume, move.target)
            assertEquals(1, move.first, "the selected point is the one that moves")
            assertEquals(1, move.points.size)
            assertUnder(finger, move.points[0], "move $index puts the point under the finger")
        }
        assertEquals(emptyList(), edgeScrolls, "a drag in the open lane scrolled the view")
        assertEquals(1, settled, "the release closes the step once")
        assertEquals(emptyList(), added)
        assertEquals(emptyList(), selected)
        assertEquals(0, cleared)
        assertEquals(emptyList(), timelineScrolls, "the timeline scrolled under a drag the lane owns")
        // The first point, which was not selected, is as it was.
        assertEquals(fade.points[0], lane.value.curve?.points?.get(0))
    }

    /** Spec FR-021, FR-022: a drag that starts within reach of a selected point moves the selection, also where an unselected point is nearer. */
    @Test
    fun aDragFromTheSelectedPointMovesItWhereAnUnselectedPointIsNearer() = runComposeUiTest {
        setLane(volumeLane(close, selection = 0))
        // 8 dp from the selected first point and 2 dp from the second.
        val from = Offset(xOf(8.0) + px(8.dp), rowOf(-12f))
        drag(from, listOf(from + Offset(0f, -px(30.dp)), from + Offset(0f, -px(40.dp))))
        assertEquals(2, moves.size)
        assertTrue(moves.all { it.first == 0 && it.points.size == 1 }, "the selected point moves, not the nearer one: $moves")
        assertEquals(1, settled)
        assertEquals(emptyList(), selected)
    }

    /** Spec FR-021: a one-finger drag that starts on an unselected point, on the line or elsewhere scrolls the timeline, and a tap is not made of it. */
    @Test
    fun aDragThatStartsAnywhereElseIsLeftToTheTimeline() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        val starts = listOf(
            "an unselected point" to Offset(xOf(4.0), rowOf(-12f)),
            "the line" to Offset(xOf(7.0), (rowOf(-12f) + rowOf(0f)) / 2),
            "the empty lane" to Offset(xOf(7.0), laneHeight() - px(8.dp)),
        )
        for ((what, from) in starts) {
            timelineScrolls.clear()
            drag(from, listOf(from + Offset(-px(30.dp), 0f), from + Offset(-px(60.dp), 0f)))
            assertTrue(timelineScrolls.sum() > 0.0, "a drag from $what did not scroll the timeline: $timelineScrolls")
            assertNothingChanged("a drag from $what")
            assertEquals(emptyList(), selected, "a drag from $what selected")
            assertEquals(0, cleared, "a drag from $what cleared the selection")
        }
        assertEquals(emptyList(), edgeScrolls)
    }

    /** Spec FR-013, FR-022: up and down a point reaches the scale's highest and lowest values while the finger is still inside the lane. */
    @Test
    fun aPointDraggedToTheTopOrTheFootReachesTheScalesEnds() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 0))
        val from = Offset(xOf(4.0), rowOf(-12f))
        // 4 dp inside the lane's top: above the highest value's row, which lies 12 dp inside.
        drag(from, listOf(Offset(from.x, px(40.dp)), Offset(from.x, px(4.dp))))
        assertEquals(VolumeScale.range.endInclusive, moves.last().points[0].value, "the top of the fader, +6 dB")
        // The point is at the top now; from there to 4 dp inside the lane's foot.
        assertEquals(PointSelection(volume, 0), lane.value.selection)
        moves.clear()
        val top = Offset(from.x, rowOf(VolumeScale.range.endInclusive))
        drag(top, listOf(Offset(top.x, px(60.dp)), Offset(top.x, laneHeight() - px(4.dp))))
        assertEquals(VolumeScale.range.start, moves.last().points[0].value, "the foot of the fader, silence")
        assertEquals(2, settled)
        // Sideways the place is the finger's, as far as the finger goes; holding it between its neighbours is the controller's.
        for (move in moves) assertBeats(4.0, move.points[0].beats, "a drag straight up and down keeps the place")
    }

    /** Spec FR-019, FR-020 (the lead-in of feature 009): a point at 0:00 is touched from within the empty timeline before it, and a point added there goes to the start. */
    @Test
    fun aPointAtTheStartIsTouchedWithinTheLeadIn() = runComposeUiTest {
        setLane(volumeLane(curveOf(0.0 to -12f, 10.0 to 0f)))
        // The point stands at the end of the lead-in, 24 dp in; 16 dp to its left is before the project's start.
        val before = Offset(px(LEAD_IN) - px(16.dp), rowOf(-12f))
        assertTrue(beatsAt(before.x) < 0.0, "the touch is not inside the lead-in")
        tap(before.x, before.y)
        assertEquals(listOf(Triple<AutomationTarget, Int, Int>(volume, 0, 1)), selected, "a tap inside the lead-in by the point at 0:00")
        // Selected, it is dragged from there too.
        drag(before, listOf(before + Offset(0f, -px(30.dp))))
        assertEquals(1, moves.size)
        assertEquals(0, moves[0].first)
        assertEquals(1, settled)
    }

    @Test
    fun aTapOnTheLineInsideTheLeadInAddsAtTheStart() = runComposeUiTest {
        setLane()
        // The line is flat before its first point at beat 4; 8 dp into the lane is before 0:00 and far from that point.
        tap(px(8.dp), rowOf(-12f))
        assertEquals(listOf<Pair<AutomationTarget, Beats>>(volume to Beats.Zero), added, "a point cannot be added before the project's start")
    }

    /** Contracts/automation-ui.md §4: near the lane's leading or trailing edge a point's drag scrolls the timeline as a clip's drag does. */
    @Test
    fun aDragNearAnEdgeScrollsTheTimelineAsAClipsDragDoes() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        val from = Offset(xOf(10.0), rowOf(0f))
        val width = laneWidth()
        // A move in the open lane, then two within 24 dp of the trailing edge.
        drag(from, listOf(from + Offset(px(40.dp), 0f), Offset(width - px(20.dp), from.y), Offset(width - px(6.dp), from.y)))
        assertEquals(listOf(EDGE_SCROLL_PX, EDGE_SCROLL_PX), edgeScrolls, "each move by the trailing edge scrolls on")
        assertEquals(3, moves.size, "the point still follows the finger by the edge")
        assertUnder(Offset(width - px(6.dp), from.y), moves.last().points[0], "the point by the trailing edge")
        // And by the leading edge, back the other way: the point stands where the finger left it.
        edgeScrolls.clear()
        assertEquals(PointSelection(volume, 1), lane.value.selection)
        val there = Offset(xOf(checkNotNull(lane.value.curve).points[1].beats.value), from.y)
        drag(there, listOf(there + Offset(-px(40.dp), 0f), Offset(px(18.dp), from.y)))
        assertEquals(listOf(-EDGE_SCROLL_PX), edgeScrolls, "a move by the leading edge scrolls back")
        assertEquals(2, settled)
        assertEquals(emptyList(), timelineScrolls, "the timeline's own drag ran under the lane's")
    }

    /** Spec FR-014, FR-019: a setting without a curve is a level line, and a tap on it adds its first point. */
    @Test
    fun aLaneWithoutACurveTakesATapOnItsLine() = runComposeUiTest {
        setLane(volumeLane(curve = null))
        // The setting stands at −12 dB.
        tap(xOf(6.0), rowOf(-12f) - px(10.dp))
        assertEquals(1, added.size, "a tap on the dashed line")
        assertBeats(6.0, added[0].second, "the first point's place")
        tap(xOf(6.0), rowOf(-12f) + px(40.dp))
        assertEquals(1, added.size, "a tap away from the dashed line added")
        assertEquals(1, cleared)
        // Nothing can be dragged: there is no point.
        val from = Offset(xOf(6.0), rowOf(-12f))
        drag(from, listOf(from + Offset(-px(30.dp), 0f), from + Offset(-px(60.dp), 0f)))
        assertEquals(emptyList(), moves)
        assertTrue(timelineScrolls.sum() > 0.0, "a drag on the dashed line is the timeline's")
    }

    /** Contracts/automation-ui.md §4 (feature 010 FR-018): while a take or a count-in runs nothing is added, selected or moved, and the timeline's gestures stay. */
    @Test
    fun whileATakeRunsNothingIsAddedSelectedOrMoved() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1).copy(locked = true))
        tap(xOf(7.0), (rowOf(-12f) + rowOf(0f)) / 2)
        tap(xOf(4.0), rowOf(-12f))
        tap(xOf(7.0), laneHeight() - px(8.dp))
        val from = Offset(xOf(10.0), rowOf(0f))
        drag(from, listOf(from + Offset(-px(30.dp), 0f), from + Offset(-px(60.dp), 0f)))
        assertNothingChanged("a locked lane")
        assertEquals(emptyList(), selected, "a locked lane selected")
        assertEquals(0, cleared, "a locked lane cleared the selection")
        assertEquals(PointSelection(volume, 1), lane.value.selection)
        assertTrue(timelineScrolls.sum() > 0.0, "the timeline does not scroll under a locked lane: $timelineScrolls")
    }

    /**
     * Contracts/automation-ui.md §4, "two fingers are left to the timeline" (spec SC-002): two fingers that come down and
     * lift again without moving are no tap, whichever of them lifts first, on the line, on a point and on the empty lane.
     */
    @Test
    fun twoFingersDownAndUpWithoutMovingAreNoTap() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        val places = listOf(
            "the line" to Offset(xOf(7.0), (rowOf(-12f) + rowOf(0f)) / 2),
            "an unselected point" to Offset(xOf(4.0), rowOf(-12f)),
            "the selected point" to Offset(xOf(10.0), rowOf(0f)),
            "the empty lane" to Offset(xOf(7.0), laneHeight() - px(8.dp)),
        )
        for ((what, at) in places) {
            for (firstUp in listOf(1, 0)) {
                onNodeWithTag(TAG).performTouchInput {
                    down(0, at)
                    down(1, at + Offset(px(40.dp), 0f))
                    up(firstUp)
                    up(1 - firstUp)
                }
                waitForIdle()
                val name = "two fingers on $what, finger $firstUp lifted first,"
                assertNothingChanged(name)
                assertEquals(emptyList(), selected, "$name selected")
                assertEquals(0, cleared, "$name cleared the selection")
            }
        }
        assertEquals(PointSelection(volume, 1), lane.value.selection)
    }

    /**
     * Contracts/automation-ui.md §4: a second finger that comes down while the first holds a selected point, before the
     * first has moved, makes the gesture the timeline's: the point does not move and nothing is tapped, whether the two
     * then part as a pinch does or only lift.
     */
    @Test
    fun aSecondFingerOnAHeldPointMovesNothingAndIsNoTap() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        val on = Offset(xOf(10.0), rowOf(0f))
        val beside = on + Offset(-px(60.dp), px(20.dp))
        onNodeWithTag(TAG).performTouchInput {
            down(0, on)
            down(1, beside)
            moveTo(0, on + Offset(px(30.dp), 0f))
            moveTo(1, beside + Offset(-px(30.dp), 0f))
            up(0)
            up(1)
        }
        waitForIdle()
        assertNothingChanged("a pinch that began on the selected point")
        assertEquals(emptyList(), selected)
        assertEquals(0, cleared)
        assertEquals(fade, lane.value.curve)
    }

    /**
     * The drag's own end (spec FR-023): a gesture that is taken away from the finger closes the step exactly once, with
     * the moves made so far, as a release does. The iOS lane's test input sends nothing for a cancelled pointer, so
     * this is held on the device lane.
     */
    @Test
    fun aDragThatIsCancelledSettlesOnceWithItsMovesSoFar() = runComposeUiTest {
        if (!testInputCancelsPointers) return@runComposeUiTest
        setLane(volumeLane(fade, selection = 1))
        val from = Offset(xOf(10.0), rowOf(0f))
        onNodeWithTag(TAG).performTouchInput {
            down(from)
            moveTo(from + Offset(0f, px(24.dp)))
            moveTo(from + Offset(px(20.dp), px(30.dp)))
            cancel()
        }
        waitForIdle()
        assertEquals(2, moves.size, "the moves before the gesture was taken away")
        assertEquals(1, settled, "a cancelled drag closes its step once")
        assertEquals(emptyList(), added)
        assertEquals(emptyList(), selected)
        assertEquals(0, cleared)
    }

    private companion object {
        const val ROW = 0
        val TAG = AutomationTestTags.lane(ROW)
        val WIDTH = 320.dp
        val HEIGHT = 168.dp
        val INSET = 12.dp
        val LEAD_IN = 24.dp

        /** The zoom at a density of one: 20 dp to a beat. */
        const val DP_PER_BEAT = 20.0

        /** What a place may differ by: an injected touch may reach the lane a part of a pixel off. */
        const val A_PIXEL = 1.0
    }
}
