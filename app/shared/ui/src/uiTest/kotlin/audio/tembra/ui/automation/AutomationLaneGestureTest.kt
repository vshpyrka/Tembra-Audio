package audio.tembra.ui.automation

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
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
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay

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
 *
 * With a finger on a phone (User Story 3; spec FR-021, FR-022, SC-002; T076): a touch held still on an unselected
 * point for the long-press time selects it and the same touch's drag then moves it; a value let go within 2 % of the
 * travel of the default rests on it with one light tick, read through a recording `HapticFeedback`, for the settings
 * whose scale settles and for no other; and a thousand scripted scrolls, flings, stopped flings and pinches over the
 * lane call no command and scroll and zoom the row exactly as they do with the lane closed. For the last the row can
 * stand in a stand-in of the track list, a `scrollable` whose fling coasts for a while, so that a touch can come down
 * on a list that still moves. A case that depends on the long-press time or on the list's coasting stops the test's
 * clock once its content is set and advances it itself.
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

    /** Whether the row's lane is open; a closed row carries the timeline's own gestures alone. */
    private val open = mutableStateOf(true)

    /** The content's density and the view it shows, set as the content is composed; the view never changes during a test. */
    private var pixelDensity: Density = Density(1f)
    private var viewport = viewportAt(1.0)

    /** The platform's long-press time, as the content reads it. */
    private var longPress = 0L

    private val added = mutableListOf<Pair<AutomationTarget, Beats>>()
    private val selected = mutableListOf<Triple<AutomationTarget, Int, Int>>()
    private val moves = mutableListOf<Move>()
    private var cleared = 0
    private var settled = 0

    /** What the lane asked its row to scroll by, and what the timeline's own gestures scrolled by and zoomed by, around which place. */
    private val edgeScrolls = mutableListOf<Double>()
    private val timelineScrolls = mutableListOf<Double>()
    private val zooms = mutableListOf<Pair<Double, Double>>()

    /** The haptics the lane asked for, and the moves, the ticks and the settles in the order they came. */
    private val ticks = mutableListOf<HapticFeedbackType>()
    private val order = mutableListOf<String>()
    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            ticks += hapticFeedbackType
            order += "tick"
        }
    }

    /** What the track list's stand-in scrolled by, and how many of its flings a touch stopped. */
    private val listScrolls = mutableListOf<Float>()
    private var stoppedFlings = 0

    /**
     * The track list's stand-in around the row: it takes every scroll it is offered, and after a fling it keeps
     * moving for [COAST_MS] without a delta, as a list coasts, until that time is over or a touch stops it.
     */
    private val list = ScrollableState { delta ->
        listScrolls += delta
        delta
    }
    private val coast = object : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            if (abs(initialVelocity) < MOVING) return 0f
            try {
                delay(COAST_MS)
            } catch (stopped: CancellationException) {
                stoppedFlings++
                throw stopped
            }
            return 0f
        }
    }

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
            order += "move"
            val curve = checkNotNull(lane.value.curve)
            lane.value = lane.value.copy(curve = curve.copy(points = curve.points.toMutableList().also { all -> points.forEachIndexed { index, point -> all[first + index] = point } }.toPersistentList()))
        },
        onSettle = {
            settled++
            order += "settle"
        },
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

    private fun panLane(curve: AutomationCurve): LaneUi {
        val pan = AutomationTarget.TrackPan(track)
        return LaneUi(
            owner = RackTarget.Track(track),
            target = pan,
            title = AutomationCopy.pan,
            ownerName = "Track 1",
            curve = curve,
            scale = PanScale,
            plain = 0f,
            on = true,
            selection = PointSelection(pan, 0),
        )
    }

    /** A lane on the knob [id] of an effect of [type] on the track, with the knob's own scale and its first point selected. */
    private fun knobLane(type: EffectType, id: String, curve: AutomationCurve): LaneUi {
        val setting = EffectSettings.settingsOf(type).first { it.id == id }
        val knob = AutomationTarget.EffectKnob(RackTarget.Track(track), EffectId("e1"), SettingKey(id, setting.band))
        return LaneUi(
            owner = RackTarget.Track(track),
            target = knob,
            title = setting.name,
            ownerName = "Track 1",
            curve = curve,
            scale = EffectSettingScale.of(setting),
            plain = setting.default,
            on = true,
            selection = PointSelection(knob, 0),
        )
    }

    /** The view at rest at the start, the lead-in showing, at [pixels] to a dp. */
    private fun viewportAt(pixels: Double): TimelineViewport = TimelineViewport(
        pixelsPerBeat = DP_PER_BEAT,
        scrollBeats = Beats.Zero,
        widthPx = WIDTH.value * pixels,
        densityScale = pixels,
        projectLengthBeats = Beats(64.0),
        leadInPx = LEAD_IN.value * pixels,
    ).scrollToStart()

    /** The row with [shown] in its lane; [inList] puts the row in the track list's stand-in, as the list scrolls its rows. */
    private fun ComposeUiTest.setLane(shown: LaneUi = lane.value, inList: Boolean = false) {
        lane.value = shown
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    val density = LocalDensity.current
                    val view = remember(density) { viewportAt(density.density.toDouble()) }
                    pixelDensity = density
                    viewport = view
                    longPress = LocalViewConfiguration.current.longPressTimeoutMillis
                    val row = Modifier.size(WIDTH, HEIGHT).testTag(ROW_TAG)
                    Box(
                        (if (inList) row.scrollable(list, Orientation.Vertical, flingBehavior = coast) else row)
                            .viewportGestures(dragScrolls = true, onZoomAround = { x, factor -> zooms += x to factor }, onScrollBy = { timelineScrolls += it }),
                    ) {
                        if (open.value) {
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
            }
        }
        waitForIdle()
    }

    /** Shows [shown] in the content that is set. */
    private fun ComposeUiTest.show(shown: LaneUi) {
        runOnUiThread { lane.value = shown }
        compose()
    }

    /** Lets a change of the content be composed; its frames are given by hand, for a test whose clock stands still. */
    private fun ComposeUiTest.compose() {
        waitForIdle()
        repeat(2) { mainClock.advanceTimeByFrame() }
        waitForIdle()
    }

    private fun px(dp: Dp): Float = with(pixelDensity) { dp.toPx() }

    private fun ComposeUiTest.laneHeight(): Float = onNodeWithTag(TAG).fetchSemanticsNode().size.height.toFloat()

    private fun ComposeUiTest.laneWidth(): Float = onNodeWithTag(TAG).fetchSemanticsNode().size.width.toFloat()

    /** Where [beats] stands across the lane, in its pixels, and the beat under a pixel. */
    private fun xOf(beats: Double): Float = viewport.xOf(Beats(beats)).toFloat()

    private fun beatsAt(x: Float): Double = viewport.beatsAt(x.toDouble()).value

    /** The row of the lane's pixels at the fader's [db]: the travel lies 12 dp inside the lane's top and foot. */
    private fun ComposeUiTest.rowOf(db: Float): Float = rowOf(VolumeScale, db)

    /** The row of the lane's pixels at [value] on [scale]. */
    private fun ComposeUiTest.rowOf(scale: SettingScale, value: Float): Float {
        val foot = laneHeight() - px(INSET)
        return foot - scale.travelOf(value) * (foot - px(INSET))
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

    /** A finger comes down at [at] and stays there for the long-press time and a little more. */
    private fun ComposeUiTest.hold(at: Offset) {
        onNodeWithTag(TAG).performTouchInput { down(at) }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        waitForIdle()
    }

    /** The finger that is down goes to each of [through] in turn and lifts. */
    private fun ComposeUiTest.dragOnAndLift(through: List<Offset>) {
        onNodeWithTag(TAG).performTouchInput {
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
        // Selected, it is dragged from there too: to 36 dp from the lane's top, clear of 0 dB, where a release would rest.
        drag(before, listOf(before + Offset(0f, -px(48.dp))))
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
        // The dragged point lies at −6 dB: along 0 dB, the fader's default, each release would rest on it with a move of its own.
        setLane(volumeLane(curveOf(4.0 to -12f, 10.0 to -6f), selection = 1))
        val from = Offset(xOf(10.0), rowOf(-6f))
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

    // ---- The held touch (spec FR-022) ----

    /**
     * Spec FR-022 (contracts/automation-ui.md §4, "held still"): a touch held still on an unselected point for the
     * long-press time selects it, and the same touch's drag then moves it as a selected point's drag does: every move is
     * one report with the point under the finger, the lift closes one step, and the timeline under it does not scroll.
     */
    @Test
    fun aTouchHeldStillOnAnUnselectedPointSelectsItAndItsDragThenMovesIt() = runComposeUiTest {
        // The second point is the selected one; the first, at beat 4 and −12 dB, is touched 6 dp beside its place.
        setLane(volumeLane(fade, selection = 1))
        mainClock.autoAdvance = false
        val on = Offset(xOf(4.0) + px(6.dp), rowOf(-12f) + px(4.dp))
        onNodeWithTag(TAG).performTouchInput { down(on) }
        mainClock.advanceTimeBy(longPress / 2)
        waitForIdle()
        assertEquals(emptyList(), selected, "half the long-press time into a touch on an unselected point")

        mainClock.advanceTimeBy(longPress / 2 + HOLD_SLACK_MS)
        waitForIdle()
        assertEquals(listOf(Triple<AutomationTarget, Int, Int>(volume, 0, 1)), selected, "a touch held still on the first point")
        assertNothingChanged("the hold itself")

        // Up, right and up, then left and far down: the lift is far from 0 dB, where the value would rest.
        val through = listOf(on + Offset(0f, -px(24.dp)), on + Offset(px(30.dp), -px(40.dp)), on + Offset(-px(20.dp), px(30.dp)))
        dragOnAndLift(through)
        assertEquals(through.size, moves.size, "one report for every move after the hold")
        for ((index, move) in moves.withIndex()) {
            assertEquals(volume, move.target)
            assertEquals(0, move.first, "the held point is the one that moves")
            assertEquals(1, move.points.size, "the point that was selected before the hold moves with the held one")
            assertUnder(through[index], move.points[0], "move $index after the hold puts the point under the finger")
        }
        assertEquals(1, settled, "the lift closes the step once")
        assertEquals(1, selected.size, "the drag selected again")
        assertEquals(emptyList(), added)
        assertEquals(0, cleared)
        assertEquals(emptyList(), timelineScrolls, "the timeline scrolled under a drag the lane owns")
        assertEquals(emptyList(), edgeScrolls)
        assertEquals(emptyList(), ticks, "a value let go far from its default ticked")
        assertEquals(fade.points[1], lane.value.curve?.points?.get(1), "the point that was selected before the hold moved")
    }

    /**
     * Spec FR-022 (feature 009 FR-031, "a lifted long press only selects"): a held touch that lifts where it came down,
     * or after a tremble shorter than the touch slop, has selected the point and moved nothing.
     */
    @Test
    fun aHeldTouchThatLiftsWithoutMovingHasSelectedThePointAndMovedNothing() = runComposeUiTest {
        setLane(volumeLane(fade))
        mainClock.autoAdvance = false
        val first = Offset(xOf(4.0), rowOf(-12f))
        hold(first)
        dragOnAndLift(emptyList())
        assertEquals(listOf(Triple<AutomationTarget, Int, Int>(volume, 0, 1)), selected, "a touch held on the first point and lifted")
        assertNothingChanged("a held touch that lifted")

        // The second point, touched 10 dp beside its place; the finger trembles by 2 dp before it lifts.
        val second = Offset(xOf(10.0) + px(10.dp), rowOf(0f))
        hold(second)
        dragOnAndLift(listOf(second + Offset(px(2.dp), -px(2.dp))))
        assertEquals(Triple<AutomationTarget, Int, Int>(volume, 1, 1), selected.last(), "a touch held beside the second point")
        assertEquals(2, selected.size)
        assertNothingChanged("a held touch that trembled and lifted")
        assertEquals(0, cleared)
        assertEquals(emptyList(), timelineScrolls, "the timeline scrolled under a held touch")
        assertEquals(fade, lane.value.curve)
    }

    /**
     * Spec FR-021, FR-022: a touch on an unselected point that moves past the touch slop before the long-press time is
     * the timeline's drag as it always was, however long the finger then stays down.
     */
    @Test
    fun aTouchOnAnUnselectedPointThatMovesBeforeTheLongPressTimeIsTheTimelines() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1))
        mainClock.autoAdvance = false
        val on = Offset(xOf(4.0), rowOf(-12f))
        // Along the lane, half way into the time: the timeline scrolls, and scrolls on when the time has passed.
        onNodeWithTag(TAG).performTouchInput { down(on) }
        mainClock.advanceTimeBy(longPress / 2)
        onNodeWithTag(TAG).performTouchInput {
            moveTo(on + Offset(-px(30.dp), 0f))
            moveTo(on + Offset(-px(45.dp), 0f))
        }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        dragOnAndLift(listOf(on + Offset(-px(60.dp), 0f)))
        assertTrue(timelineScrolls.sum() > 0.0, "a drag from an unselected point did not scroll the timeline: $timelineScrolls")
        assertNothingChanged("a drag that began before the long-press time")
        assertEquals(emptyList(), selected, "a drag that began before the long-press time selected")

        // Up and down, which nothing in this row scrolls: the time passes under a finger that has moved, and selects nothing.
        onNodeWithTag(TAG).performTouchInput {
            down(on)
            moveTo(on + Offset(0f, px(30.dp)))
        }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        dragOnAndLift(listOf(on + Offset(0f, px(50.dp))))
        assertNothingChanged("a touch that moved and then stayed down")
        assertEquals(emptyList(), selected, "a touch that moved and then stayed down selected")
        assertEquals(0, cleared)
        assertEquals(PointSelection(volume, 1), lane.value.selection)
    }

    /**
     * Contracts/automation-ui.md §4 (feature 010 FR-018): while a take or a count-in runs, and while the pass that is
     * being recorded has written the lane's setting, a held touch selects and moves nothing and its drag is the timeline's.
     */
    @Test
    fun aHeldTouchDoesNothingWhileATakeRunsOrThePassHasWrittenTheLane() = runComposeUiTest {
        val states = listOf(
            "a lane under a running take" to volumeLane(fade).copy(locked = true),
            "a lane the pass has written" to volumeLane(fade).copy(written = true),
        )
        setLane(states[0].second)
        mainClock.autoAdvance = false
        val on = Offset(xOf(4.0), rowOf(-12f))
        for ((what, shown) in states) {
            show(shown)
            timelineScrolls.clear()
            hold(on)
            dragOnAndLift(listOf(on + Offset(-px(30.dp), 0f), on + Offset(-px(60.dp), 0f)))
            assertNothingChanged("a touch held on a point of $what")
            assertEquals(emptyList(), selected, "a touch held on a point of $what selected")
            assertEquals(0, cleared, "a touch held on a point of $what cleared the selection")
            assertTrue(timelineScrolls.sum() > 0.0, "the timeline does not scroll under a held touch on $what: $timelineScrolls")
        }
        assertEquals(fade, lane.value.curve)
    }

    // ---- The rest on the default (spec FR-022) ----

    /** The height of the lane's travel, in pixels. */
    private fun ComposeUiTest.travelHeight(): Float = laneHeight() - 2 * px(INSET)

    /**
     * Drags the selected first point of the lane on show 30 dp along the lane and to [off] of the travel above the row
     * of its scale's default (under it when negative), and lets it go there; the place where the finger lifted.
     */
    private fun ComposeUiTest.letGoBesideTheDefault(off: Float): Offset {
        val shown = lane.value
        val point = checkNotNull(shown.curve).points[0]
        val x = xOf(point.beats.value)
        val to = Offset(x + px(30.dp), rowOf(shown.scale, shown.scale.default) - off * travelHeight())
        drag(Offset(x, rowOf(shown.scale, point.value)), listOf(to))
        return to
    }

    private fun forgetReports() {
        moves.clear()
        order.clear()
        ticks.clear()
        settled = 0
    }

    /**
     * The selected first point of [shown] rests on its scale's default when it is let go within 2 % of the travel of
     * it, to either side: one more report with exactly the default at the place the finger left, then one light tick,
     * then the step closes. Let go further away it stays where the finger left it, and nothing ticks.
     */
    private fun ComposeUiTest.assertRestsOnTheDefault(shown: LaneUi, what: String) {
        val scale = shown.scale
        assertTrue(scale.settlesOnDefault, "$what does not settle on its default: the test's own premise")
        setLane(shown)
        for (off in listOf(0.01f, -0.01f)) {
            forgetReports()
            val finger = letGoBesideTheDefault(off)
            val where = "$what let go at $off of the travel from its default"
            assertEquals(2, moves.size, "$where: the finger's move, then the rest")
            val rest = moves[1]
            assertEquals(shown.target, rest.target)
            assertEquals(0, rest.first)
            assertEquals(1, rest.points.size)
            assertEquals(scale.default, rest.points[0].value, "$where does not rest on the default itself")
            assertEquals(moves[0].points[0].beats, rest.points[0].beats, "$where: the rest moved the point along the lane")
            assertBeats(beatsAt(finger.x), rest.points[0].beats, "$where: the point's place")
            assertEquals(listOf(HapticFeedbackType.SegmentFrequentTick), ticks, "$where: one light tick")
            assertEquals(listOf("move", "move", "tick", "settle"), order, "$where: the rest, then the tick, then the step closes")
        }
        forgetReports()
        letGoBesideTheDefault(0.04f)
        assertEquals(1, moves.size, "$what let go 4 % of the travel from its default rested")
        assertTrue(moves[0].points[0].value != scale.default, "$what let go 4 % of the travel from its default lies on the default")
        assertEquals(emptyList(), ticks, "$what let go 4 % of the travel from its default ticked")
        assertEquals(listOf("move", "settle"), order)
    }

    /** Spec FR-022: a volume let go within 2 % of the fader's travel of 0 dB rests on 0 dB, with one light tick. */
    @Test
    fun aVolumeLetGoWithinTwoPerCentOfItsDefaultRestsOnItWithOneLightTick() = runComposeUiTest {
        assertRestsOnTheDefault(volumeLane(fade, selection = 0), "a volume")
    }

    /** Spec FR-022 (feature 012 FR-008): a pan let go within 2 % of the travel of the centre rests on the centre. */
    @Test
    fun aPanLetGoWithinTwoPerCentOfItsCentreRestsOnItWithOneLightTick() = runComposeUiTest {
        assertRestsOnTheDefault(panLane(curveOf(4.0 to -50f, 12.0 to 30f)), "a pan")
    }

    /** Spec FR-022: an equaliser band's gain let go within 2 % of the travel of 0 dB rests on 0 dB. */
    @Test
    fun anEqualiserBandsGainLetGoWithinTwoPerCentOfItsDefaultRestsOnItWithOneLightTick() = runComposeUiTest {
        assertRestsOnTheDefault(knobLane(EffectType.ParametricEq, "gain", curveOf(4.0 to -9f, 12.0 to 6f)), "an equaliser band's gain")
    }

    /** Spec FR-022: no other setting rests: a value let go on its default's row, or 1 % of the travel from it, stays where the finger left it and nothing ticks. */
    @Test
    fun aSettingWhoseScaleDoesNotSettleRestsNowhereAndNeverTicks() = runComposeUiTest {
        val lanes = listOf(
            "a reverb's Mix" to knobLane(EffectType.Reverb, "mix", curveOf(4.0 to 0.8f, 12.0 to 0.5f)),
            "an equaliser band's frequency" to knobLane(EffectType.ParametricEq, "frequency", curveOf(4.0 to 200f, 12.0 to 5000f)),
        )
        setLane(lanes[0].second)
        for ((what, shown) in lanes) {
            assertFalse(shown.scale.settlesOnDefault, "$what settles on its default: the test's own premise")
            show(shown)
            for (off in listOf(0.01f, -0.01f, 0f)) {
                forgetReports()
                letGoBesideTheDefault(off)
                assertEquals(1, moves.size, "$what let go at $off of the travel from its default rested")
                assertEquals(emptyList(), ticks, "$what let go at $off of the travel from its default ticked")
                assertEquals(listOf("move", "settle"), order)
            }
        }
    }

    /** Spec FR-022, FR-028: several selected points move as one and keep their shape, so they rest nowhere. */
    @Test
    fun aSelectionOfSeveralPointsLetGoByTheDefaultDoesNotRest() = runComposeUiTest {
        setLane(volumeLane(fade).copy(selection = PointSelection(volume, 0, 2)))
        // Held by its first point, which is let go 1 % of the travel above 0 dB.
        letGoBesideTheDefault(0.01f)
        assertEquals(1, moves.size, "a run of two points rested")
        assertEquals(2, moves[0].points.size)
        assertEquals(emptyList(), ticks, "a run of two points ticked")
        assertEquals(1, settled)
    }

    // ---- Scrolls, flings and pinches over the lane (spec FR-021, SC-002) ----

    /**
     * Spec FR-021, "a touch that stops a fling adds nothing": a touch that comes down while the track list still moves
     * is the list's, which it stops, and the lane reports nothing at all for it, on the line, on an unselected point
     * and on the bare lane: no point is added, none is selected, the selection is not cleared. The list takes such a
     * touch before the lane has it; on a list at rest the same touch is a tap.
     */
    @Test
    fun aTouchThatStopsTheListsFlingAddsSelectsAndClearsNothing() = runComposeUiTest {
        setLane(volumeLane(fade, selection = 1), inList = true)
        mainClock.autoAdvance = false
        val bare = Offset(xOf(7.0), laneHeight() - px(8.dp))
        val onTheLine = Offset(xOf(7.0), (rowOf(-12f) + rowOf(0f)) / 2)
        val places = listOf("the line" to onTheLine, "an unselected point" to Offset(xOf(4.0), rowOf(-12f)), "the bare lane" to bare)
        for ((index, place) in places.withIndex()) {
            val (what, at) = place
            // A fling of the list, up from the lane's foot; then, while the list coasts, the touch.
            onNodeWithTag(TAG).performTouchInput {
                down(bare)
                for (step in 1..FLING_MOVES) moveTo(bare + Offset(0f, -px(FLING_STEP) * step))
                up()
            }
            mainClock.advanceTimeBy(STOP_AFTER_MS)
            assertTrue(list.isScrollInProgress, "the list's stand-in does not move after a fling: the test's own premise")
            onNodeWithTag(TAG).performTouchInput {
                down(at)
                advanceEventTime()
                up()
            }
            mainClock.advanceTimeBy(REST_MS)
            waitForIdle()
            assertEquals(index + 1, stoppedFlings, "the touch on $what did not stop the list's fling: the test's own premise")
            assertNothingChanged("a touch on $what that stopped a fling")
            assertEquals(emptyList(), selected, "a touch on $what that stopped a fling selected")
            assertEquals(0, cleared, "a touch on $what that stopped a fling cleared the selection")
        }
        assertEquals(PointSelection(volume, 1), lane.value.selection)
        assertEquals(emptyList(), timelineScrolls, "a fling of the list scrolled the timeline")

        // With the list at rest the lane answers again: the same touch on the line is a tap, and adds.
        onNodeWithTag(TAG).performTouchInput { click(onTheLine) }
        waitForIdle()
        assertEquals(1, added.size, "a tap on the line with the list at rest")
    }

    private enum class Kind { SCROLL, FLING, STOPPED_FLING, PINCH }

    private enum class Start(val words: String) { BARE("the bare lane"), LINE("the line"), POINT("an unselected point") }

    /** One gesture of the script: the places its finger goes through, and for a pinch those of the second finger beside it. */
    private class Scripted(val kind: Kind, val start: Start, val path: List<Offset>, val second: List<Offset> = emptyList())

    /**
     * The gestures of [seed], [GESTURES] of them, over [curve] in the lane on show; the kind and the start of each
     * are drawn from the seed. A scroll is a drag in any direction that is let go at rest. A fling is let go moving,
     * along the timeline or along the track list. A stopped fling is a fling of the list and a touch that comes down
     * at the fling's own start while the list still moves, and lifts. A pinch is two fingers on one row each, the
     * second closing in on the first or running ahead of it. Every finger stays inside the row, and a single
     * finger's first move is longer than the touch slop of either platform.
     */
    private fun ComposeUiTest.script(seed: Int, curve: AutomationCurve): List<Scripted> {
        val random = Random(seed)
        val width = laneWidth()
        val height = laneHeight()
        val margin = px(4.dp)
        val foot = height - px(INSET)
        val stride = px(FLING_STEP)

        fun row(db: Float): Float = foot - VolumeScale.travelOf(db) * (foot - px(INSET))

        /** A place between [atLeast] and [atMost] pixels from [from], inside the row. */
        fun beside(from: Offset, atLeast: Float, atMost: Float): Offset {
            while (true) {
                val by = Offset((random.nextFloat() * 2f - 1f) * atMost, (random.nextFloat() * 2f - 1f) * atMost)
                val to = from + by
                if (by.getDistance() in atLeast..atMost && to.x in margin..width - margin && to.y in margin..height - margin) return to
            }
        }

        return List(GESTURES) {
            val start = Start.entries[random.nextInt(Start.entries.size)]
            val from = when (start) {
                // Under every point and further from the line than a touch reaches: the curve keeps to the lane's upper half.
                Start.BARE -> Offset(margin + random.nextFloat() * (width - 2 * margin), height - px(8.dp) - random.nextFloat() * px(30.dp))
                // On the line where it runs on beyond the last point, further from every point than a touch reaches:
                // the touch is the line's and no point's.
                Start.LINE -> {
                    val clear = xOf(curve.points.last().beats.value) + px(LINE_CLEAR)
                    val x = clear + random.nextFloat() * (width - margin - clear)
                    Offset(x, row(curve.valueAt(Beats(beatsAt(x)), VolumeScale)))
                }
                Start.POINT -> {
                    val point = curve.points[random.nextInt(curve.points.size)]
                    Offset(xOf(point.beats.value) + (random.nextFloat() - 0.5f) * px(12.dp), row(point.value) + (random.nextFloat() - 0.5f) * px(12.dp))
                }
            }
            // Towards the side of the row that has the more room.
            val along = if (from.x < width / 2) 1f else -1f
            val across = if (from.y < height / 2) 1f else -1f
            when (val kind = Kind.entries[random.nextInt(Kind.entries.size)]) {
                Kind.SCROLL -> {
                    val first = beside(from, px(FIRST_MOVE), px(FIRST_MOVE) * 2)
                    val second = beside(first, px(8.dp), px(30.dp))
                    Scripted(kind, start, listOf(from, first, second, beside(second, px(8.dp), px(30.dp))))
                }
                Kind.FLING -> {
                    val step = if (random.nextBoolean()) Offset(along * stride, 0f) else Offset(0f, across * stride)
                    Scripted(kind, start, List(FLING_MOVES + 1) { from + step * it.toFloat() })
                }
                Kind.STOPPED_FLING -> Scripted(kind, start, List(FLING_MOVES + 1) { from + Offset(0f, across * stride) * it.toFloat() })
                Kind.PINCH -> {
                    // The first finger creeps along its row; the second closes in on it from 140 dp away, or runs ahead of it from 50 dp.
                    val closing = random.nextBoolean()
                    val gap = px(if (closing) 140.dp else 50.dp)
                    val pace = px(if (closing) (-36).dp else 30.dp)
                    val other = Offset(from.x + along * gap, (from.y + (random.nextFloat() - 0.5f) * px(40.dp)).coerceIn(margin, height - margin))
                    Scripted(
                        kind = kind,
                        start = start,
                        path = List(PINCH_MOVES + 1) { Offset(from.x + along * px(6.dp) * it, from.y) },
                        second = List(PINCH_MOVES + 1) { Offset(other.x + along * pace * it, other.y) },
                    )
                }
            }
        }
    }

    /** One gesture of the script, and after it the time in which the list comes to rest before the next begins. */
    private fun TouchInjectionScope.inject(gesture: Scripted) {
        if (gesture.kind == Kind.PINCH) {
            down(0, gesture.path[0])
            down(1, gesture.second[0])
            for (step in 1 until gesture.path.size) {
                updatePointerTo(0, gesture.path[step])
                updatePointerTo(1, gesture.second[step])
                move()
            }
            up(0)
            up(1)
        } else {
            down(gesture.path[0])
            for (step in 1 until gesture.path.size) moveTo(gesture.path[step])
            // A scroll's finger rests before it lifts; a fling's lifts while it moves.
            if (gesture.kind == Kind.SCROLL) advanceEventTime(STILL_MS)
            up()
            if (gesture.kind == Kind.STOPPED_FLING) {
                advanceEventTime(STOP_AFTER_MS)
                down(gesture.path[0])
                advanceEventTime()
                up()
            }
        }
        advanceEventTime(REST_MS)
    }

    /**
     * Plays [script] on the row, [BATCH] gestures to one injection, so that the events follow each other as fast as the
     * input can take them, and holds after each batch that none of its gestures called a command or ticked.
     */
    private fun ComposeUiTest.play(script: List<Scripted>, where: String) {
        for (from in script.indices step BATCH) {
            val end = min(from + BATCH, script.size)
            onNodeWithTag(ROW_TAG).performTouchInput { for (index in from until end) inject(script[index]) }
            // The rest after the batch's last gesture, which no later event of the injection brings.
            mainClock.advanceTimeBy(REST_MS)
            assertTrue(
                added.isEmpty() && selected.isEmpty() && moves.isEmpty() && cleared == 0 && settled == 0 && ticks.isEmpty(),
                "seed $SEED, gestures $from to ${end - 1} $where: added ${added.size}, selected ${selected.size}, moved ${moves.size}, cleared $cleared, settled $settled, ticked ${ticks.size}",
            )
        }
    }

    /** [open] and [closed] are the same reports in the same order. */
    private fun <T> assertSameReports(closed: List<T>, open: List<T>, what: String) {
        val differs = (0 until min(closed.size, open.size)).firstOrNull { closed[it] != open[it] }
        val first = differs?.let { "; the first that differs is number $it: ${open[it]}, on the closed row ${closed[it]}" } ?: ""
        assertTrue(
            differs == null && closed.size == open.size,
            "seed $SEED: $what is not as on a closed row: ${open.size} reports over the open lane, ${closed.size} on the closed row$first",
        )
    }

    /**
     * Spec SC-002 (FR-021): a thousand scripted scrolls, flings, stopped flings and pinches that start on the bare lane,
     * on the line and on unselected points of a curve of twenty points call no command (nothing is added, selected,
     * cleared, moved or settled, a stopped fling's touch included) and leave the timeline's scroll and zoom and the
     * track list's scroll exactly as the same gestures leave them on the same row with its lane closed. The gestures
     * are drawn from [SEED], which every failure names.
     */
    @Test
    fun aThousandScrollsFlingsStoppedFlingsAndPinchesOverALaneChangeNothing() = runComposeUiTest {
        // Twenty points 7 dp apart between −12 dB and +6 dB, in the lane's upper half and its first half, none of them
        // selected; beyond the last the line runs on to the lane's end, where a touch on it is in reach of no point.
        val crowded = curveOf(*Array(20) { index -> 0.5 + index * 0.35 to -12f + index * 7 % 19 })
        setLane(volumeLane(crowded), inList = true)
        mainClock.autoAdvance = false
        val script = script(SEED, crowded)
        assertEquals(
            Kind.entries.size * Start.entries.size,
            script.map { it.kind to it.start }.distinct().size,
            "seed $SEED leaves a kind of gesture or a start out",
        )
        val stopping = script.count { it.kind == Kind.STOPPED_FLING }

        play(script, "over the open lane")
        assertEquals(volumeLane(crowded), lane.value, "seed $SEED: the lane is not as it was")
        assertEquals(stopping, stoppedFlings, "seed $SEED: the touches that stopped a fling of the list's stand-in over the open lane: the test's own premise")
        val scrolled = timelineScrolls.toList()
        val zoomed = zooms.toList()
        val listScrolled = listScrolls.toList()
        assertTrue(
            scrolled.isNotEmpty() && zoomed.isNotEmpty() && listScrolled.isNotEmpty(),
            "seed $SEED: the script scrolled the timeline ${scrolled.size} times, zoomed it ${zoomed.size} times and scrolled the list ${listScrolled.size} times",
        )

        // The same gestures on the same row with its lane closed.
        timelineScrolls.clear()
        zooms.clear()
        listScrolls.clear()
        stoppedFlings = 0
        runOnUiThread { open.value = false }
        compose()
        onNodeWithTag(TAG).assertDoesNotExist()
        play(script, "on the closed row")
        assertEquals(stopping, stoppedFlings, "seed $SEED: the touches that stopped a fling of the list's stand-in on the closed row: the test's own premise")
        assertSameReports(timelineScrolls, scrolled, "the timeline's scroll")
        assertSameReports(zooms, zoomed, "the timeline's zoom")
        assertSameReports(listScrolls, listScrolled, "the track list's scroll")
    }

    private companion object {
        const val ROW = 0
        val TAG = AutomationTestTags.lane(ROW)

        /** The row the lane lies in, which stays when its lane is closed. */
        const val ROW_TAG = "test.row"
        val WIDTH = 320.dp
        val HEIGHT = 168.dp
        val INSET = 12.dp
        val LEAD_IN = 24.dp

        /** The zoom at a density of one: 20 dp to a beat. */
        const val DP_PER_BEAT = 20.0

        /** What a place may differ by: an injected touch may reach the lane a part of a pixel off. */
        const val A_PIXEL = 1.0

        /** What a held touch stays down beyond the long-press time. */
        const val HOLD_SLACK_MS = 100L

        /** The seed of the scripted gestures, their number, and how many go into one injection. */
        const val SEED = 15_002
        const val GESTURES = 1000
        const val BATCH = 100

        /** A fling's moves and a pinch's, one event period apart; a fling's are 24 dp long each. */
        const val FLING_MOVES = 3
        const val PINCH_MOVES = 3
        val FLING_STEP = 24.dp

        /** How far beyond the curve's last point a start on the line lies at the least: more than a touch reaches (22 dp). */
        val LINE_CLEAR = 28.dp

        /** The least a scroll's first move is long: more than the touch slop of either platform. */
        val FIRST_MOVE = 24.dp

        /** A list let go slower than this, in pixels a second, does not coast. */
        const val MOVING = 50f

        /**
         * How long the list's stand-in coasts after a fling, how long into that a touch comes down to stop it, how long a
         * scroll's finger rests before it lifts, and the time after a gesture in which the list has come to rest.
         */
        const val COAST_MS = 400L
        const val STOP_AFTER_MS = 32L
        const val STILL_MS = 100L
        const val REST_MS = 600L
    }
}
