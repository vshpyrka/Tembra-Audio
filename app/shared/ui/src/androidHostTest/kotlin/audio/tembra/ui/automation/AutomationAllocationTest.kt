package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.drums.RepeatSpan
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Project
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.SetGain
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.handleWay
import audio.tembra.ui.session.ArmedSettings
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationRecorder
import audio.tembra.ui.session.AutomationTelemetry
import java.lang.reflect.Method
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * A lane frame and a drag frame allocate nothing (feature 015, contracts/automation-ui.md §3,
 * contracts/curve-toolkit-additions.md §4 "No allocation per frame"; spec FR-015, SC-006): what a lane's draw block
 * works out before it draws, [LaneFrame.write], run 10 000 times with a view that scrolls from call to call (a lane
 * frame while the timeline moves), with a point that moves from call to call (a drag frame), and with nothing changed
 * (a frame of a lane at rest), leaves the thread's allocated bytes where they were. The curve is the load project's
 * longest, 400 points (SC-006), half of its stretches bent.
 *
 * Two more frames are measured since Phase 4 (contracts/automation-ui.md §10, contracts/document-and-session.md §6; spec
 * FR-035, FR-040; the Phase 4 review's 3.1 and 5.3): what a control that follows a curve reads in its draw phase
 * ([AutomationTelemetry.valueOf]), and what a lane reads and works out of a stretch that is being written while its hand
 * rests ([AutomationRecorder.writing], [LaneFrame.writeStretch]). A hand's move is not such a frame: it makes the
 * project on show again, as any edit does, and the readers look once at the new one.
 *
 * The drawing itself needs a canvas and is not measured here; it is `CurvePath.writeTo`, which `CurveAllocationTest`'s
 * toolkit already answers for, two `drawPath` calls and one call for the points. Two cases hold what is measured to
 * what a lane shows, so that the figures are a real frame's.
 *
 * The measuring is `CurveAllocationTest`'s: the JVM host only, `com.sun.management.ThreadMXBean` reached by name,
 * [WARM_UP] calls first (the frame's curves and places grow to their size on the first frames), the least of [ROUNDS]
 * measurements. Everything a frame is given is built before anything is measured.
 */
class AutomationAllocationTest {

    private val threads: Any = checkNotNull(
        Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null),
    ) { "This JVM has no thread management bean" }
    private val allocatedBytesOfThisThread: Method =
        Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes")

    /** What two readings of the meter with nothing between them differ by: the meter's own boxed result. */
    private val meterCost: Long = run {
        repeat(WARM_UP) { allocatedBytes() }
        var least = Long.MAX_VALUE
        repeat(ROUNDS) {
            val before = allocatedBytes()
            least = minOf(least, allocatedBytes() - before)
        }
        least
    }

    /** A point on every beat, its volume swinging between the fader's lowest figure and its top, every second stretch bent. */
    private val volume = curveOf(POINTS) { index -> AutomationPoint(Beats(index.toDouble()), volumeAt(index), if (index % 2 == 0 && index < POINTS - 1) Bend(0.25f, 0.8f) else null) }

    /** The same curve with one point of the view in each of [VARIANTS] other places: what a drag shows frame after frame. */
    private val dragged = Array(VARIANTS) { variant ->
        curveOf(POINTS) { index ->
            val point = volume.points[index]
            if (index == DRAGGED) point.copy(beats = Beats(DRAGGED - 0.4 + 0.8 * variant / VARIANTS), value = -40f + 46f * variant / VARIANTS) else point
        }
    }

    /** A view of sixteen bars at a phone's width, a whole beat further on in each: the same number of points in view. */
    private val scrolled = Array(VARIANTS) { variant -> viewport(scrollBeats = 40.25 + variant) }

    private val frame = LaneFrame().apply { measure(WIDTH, HEIGHT, INSET, REACH) }
    private var kept: Any? = null

    /** What the measured readings came to: read, so that no reading is optimised away. */
    private var read = 0f

    /** How many of the measured frames were written and not passed over as unchanged. */
    private var written = 0

    /** The sum of what the slider's handle was told: a field, so that the calls are not worked out of the measurement. */
    private var way = 0f

    @Test
    fun theMeterSeesACallThatAllocates() {
        val allocated = allocatedBy { kept = FloatArray(1 + it % 2) }

        assertTrue(allocated >= CALLS * SMALLEST_OBJECT, "an array per call came to $allocated bytes in $CALLS calls")
    }

    @Test
    fun aLaneFrameAllocatesNothing() {
        written = 0
        assertAllocatesNothing("a frame of a lane whose view scrolls") { if (frame.write(volume, 0f, VolumeScale, scrolled[it % VARIANTS])) written++ }
        assertEquals(FRAMES, written, "every frame of a view that scrolls is written")

        frame.write(volume, 0f, VolumeScale, scrolled[0])
        written = 0
        assertAllocatesNothing("a frame of a lane at rest") { if (frame.write(volume, 0f, VolumeScale, scrolled[0])) written++ }
        assertEquals(0, written, "a lane at rest is written again")
    }

    @Test
    fun aDragFrameAllocatesNothing() {
        val view = scrolled[0]
        written = 0
        assertAllocatesNothing("a frame of a lane whose point is dragged") { if (frame.write(dragged[it % VARIANTS], 0f, VolumeScale, view)) written++ }
        assertEquals(FRAMES, written, "every frame of a drag is written")
    }

    @Test
    fun aFrameOfASettingWithoutACurveAllocatesNothing() {
        val view = scrolled[0]
        written = 0
        assertAllocatesNothing("a frame of a lane without a curve") { if (frame.write(null, (it % 100) - 50f, PanScale, view)) written++ }
        assertEquals(FRAMES, written, "every frame of a setting whose value moves is written")
    }

    /** A fader, a knob or a readout that follows a curve reads its value once a frame, in the draw phase, while the project plays. */
    @Test
    fun aFrameOfAControlThatFollowsACurveAllocatesNothing() {
        val project = AutomationProjects.mix().withAutomation(AutomationProjects.drumsVolume, volume)
        val telemetry = AutomationTelemetry(project = { project }, place = { frameNanos -> (frameNanos % POINTS) + 0.37 })
        val live = checkNotNull(telemetry.valueOf(AutomationProjects.drumsVolume)) { "the drums' volume follows its curve" }

        read = 0f
        assertAllocatesNothing("a frame of a control that follows a curve") { read += live.read(it.toLong()) }
        assertTrue(read != 0f, "the control read nothing of its curve")
    }

    /**
     * Spec FR-040: the handle of a slider that follows a curve is moved in its layer at every frame, by plain numbers.
     * The slider's range is read once, in composition: its ends come out of it boxed.
     */
    @Test
    fun aFrameOfASlidersHandleAllocatesNothing() {
        way = 0f
        assertAllocatesNothing("a frame of a slider's handle that follows a curve") {
            way += handleWay(stands = (it % 80) - 66f, composed = 0f, lowest = -60f, highest = 6f, room = 240f)
        }
        assertTrue(way.isFinite(), "the handle's way is no number")
    }

    /**
     * A pass is open: a hand rests on the armed fader it has moved, and playback goes on. Each frame the lane asks how
     * far the stretch has come and works out its part in view, and a control beside it that follows its own curve
     * reads the project with the pass laid over it.
     */
    @Test
    fun aFrameOfAStretchThatIsBeingWrittenAllocatesNothing() {
        val document = AutomationProjects.mix().withAutomation(AutomationProjects.bassVolume, volume)
        val host = PlayingHost(document)
        val recorder = AutomationRecorder(scope = CoroutineScope(StandardTestDispatcher()), armed = host, host = host, clock = TimeSource.Monotonic)
        try {
            host.frames = STRETCH_FROM_FRAMES
            recorder.grip(AutomationProjects.drumsVolume)
            repeat(MOVES) { move ->
                host.frames = STRETCH_FROM_FRAMES + move * FRAMES_A_MOVE
                assertEquals(null, recorder.take(SetGain(AutomationProjects.drums, GainDb(-30f + 30f * move / MOVES))), "the move was not written")
            }
            val source = recorder.writing(AutomationProjects.drumsVolume)
            val telemetry = AutomationTelemetry(project = { recorder.shown(document) }, place = { frameNanos -> (frameNanos % POINTS) + 0.37 })
            val beside = checkNotNull(telemetry.valueOf(AutomationProjects.bassVolume)) { "the bass's volume follows its curve" }
            val view = scrolled[0]
            val moved = STRETCH_FROM_FRAMES + MOVES * FRAMES_A_MOVE

            read = 0f
            var most = 0
            assertAllocatesNothing("a frame of a stretch that is being written") {
                // Playback goes on under the resting hand, and comes round so that the stretch's end stays in view.
                host.frames = moved + (it % RESTING_FRAMES) * FRAMES_A_FRAME
                val count = source.count(it.toLong())
                frame.writeStretch(source, count, view)
                most = maxOf(most, count)
                read += beside.read(it.toLong())
            }
            assertTrue(most > MOVES, "the stretch held $most samples after $MOVES moves: the place being rendered is not its last")
            assertTrue(frame.stretchTo > frame.stretchFrom, "no stretch was worked out: ${frame.stretchFrom} to ${frame.stretchTo}")
            assertTrue(read != 0f, "the control beside read nothing of its curve")
        } finally {
            recorder.forget()
        }
    }

    /** What is measured is the lane's line: the part in view runs through the curve's own values, edge to edge. */
    @Test
    fun theFrameMeasuredHoldsTheCurveThroughItsValues() {
        val view = scrolled[3]
        assertTrue(frame.write(dragged[5], 0f, VolumeScale, view))
        val line = frame.curve.toCurve()
        assertNear(0f, line.x(0), "the line starts at the lane's leading edge")
        assertNear(WIDTH, line.x(line.pointCount - 1), "the line ends at the lane's trailing edge")
        for (step in 0..200) {
            val x = WIDTH * step / 200f
            val beats = view.beatsAt(x.toDouble())
            val expected = frame.rowOf(VolumeScale.travelOf(dragged[5].valueAt(beats, VolumeScale)))
            val row = frame.flipped(line.yAt(x))
            assertNear(expected, row, "the line at $x px (beat ${beats.value}) against the curve's value there")
        }
    }

    /** The points in view are the curve's, where the view shows them, and the travel keeps its inset. */
    @Test
    fun theFrameMeasuredHoldsThePointsInViewAndTheInset() {
        val view = scrolled[0]
        frame.write(volume, 0f, VolumeScale, view)
        // 16 bars of four beats at 1080 px: 16.875 px a beat; the reach adds the points just beyond each edge.
        val first = volume.points.indexOfFirst { view.xOf(it.beats) >= -REACH }
        val last = volume.points.indexOfLast { view.xOf(it.beats) <= WIDTH + REACH }
        assertEquals(first, frame.firstPoint, "the first point in view")
        assertEquals(last - first + 1, frame.pointCount, "the points in view")
        for (index in 0 until frame.pointCount) {
            val point = volume.points[first + index]
            assertNear(view.xOf(point.beats).toFloat(), frame.pointX(index), "point ${first + index} across the lane")
            assertNear(frame.rowOf(VolumeScale.travelOf(point.value)), frame.pointY(index), "point ${first + index} up the lane")
        }
        for (scale in listOf<SettingScale>(VolumeScale, PanScale)) {
            assertNear(INSET, frame.rowOf(scale.travelOf(scale.range.endInclusive)), "the highest value of $scale lies the inset under the lane's top")
            assertNear(HEIGHT - INSET, frame.rowOf(scale.travelOf(scale.range.start)), "the lowest value of $scale lies the inset above the lane's foot")
        }
    }

    /** [actual] is within half a pixel of [expected]. */
    private fun assertNear(expected: Float, actual: Float, what: String) {
        assertTrue(abs(actual - expected) <= HALF_A_PIXEL, "$what: $actual, expected $expected")
    }

    private fun curveOf(count: Int, point: (Int) -> AutomationPoint): AutomationCurve = AutomationCurve(on = true, points = List(count, point).toPersistentList())

    /** From the fader's lowest figure to its top; never silence, whose travel the taper does not give back (its last 2 % are silent). */
    private fun volumeAt(index: Int): Float = when (index % 8) {
        0 -> -60f
        4 -> 6f
        else -> -48f + 6f * (index % 8)
    }

    private fun viewport(scrollBeats: Double): TimelineViewport =
        TimelineViewport(pixelsPerBeat = WIDTH / (VISIBLE_BEATS * DENSITY), scrollBeats = Beats(scrollBeats), widthPx = WIDTH.toDouble(), densityScale = DENSITY, projectLengthBeats = Beats(POINTS.toDouble()))

    private fun allocatedBytes(): Long = allocatedBytesOfThisThread.invoke(threads) as Long

    /**
     * The session as the recorder sees it while [document] plays and everything is armed: the transport reads the
     * block that begins at [frames], and nothing the recorder sends or says goes anywhere.
     */
    private class PlayingHost(override val document: Project) : AutomationRecorder.Host, ArmedSettings {
        var frames = 0L

        override val writable: Boolean get() = true

        override fun readTransport(into: TransportSnapshot) {
            into.playing = true
            into.sampleRate = RATE
            into.positionFrames = frames
            into.audiblePositionSeconds = frames.toDouble() / RATE
            into.latencyNanos = 0L
        }

        override fun repeatSpan(beats: Double): RepeatSpan? = null
        override fun sendValue(shown: Project, target: AutomationTarget) = Unit
        override fun sendCurve(shown: Project, target: AutomationTarget) = Unit
        override fun commit(pass: RecordAutomation): EditRejection? = null
        override fun recorded(targets: ImmutableList<AutomationTarget>, from: Beats, to: Beats) = Unit
        override fun curveFull(target: AutomationTarget) = Unit
        override fun passChanged() = Unit
        override fun isArmed(target: AutomationTarget): Boolean = true
        override fun disarm(targets: Collection<AutomationTarget>) = Unit
        override fun disarmAll() = Unit
    }

    /** The bytes [CALLS] calls of [call] allocate on this thread, once it is warm, without the meter's own. */
    private inline fun allocatedBy(call: (Int) -> Unit): Long {
        for (index in 0 until WARM_UP) call(index)
        var least = Long.MAX_VALUE
        for (round in 0 until ROUNDS) {
            val before = allocatedBytes()
            for (index in 0 until CALLS) call(index)
            least = minOf(least, allocatedBytes() - before)
        }
        return least - meterCost
    }

    private inline fun assertAllocatesNothing(what: String, call: (Int) -> Unit) {
        val allocated = allocatedBy(call)
        assertTrue(allocated <= METER_SLACK, "$what allocated $allocated bytes in $CALLS calls")
    }

    private companion object {
        const val CALLS = 10_000
        const val WARM_UP = 20_000
        const val ROUNDS = 5

        /** Every call a measurement makes, the warm-up's among them. */
        const val FRAMES = WARM_UP + ROUNDS * CALLS

        /** The least an object takes on the JVM, in bytes: what one allocation per call would add to every call. */
        const val SMALLEST_OBJECT = 16L

        /** The bytes a measurement may differ by on account of the meter itself: one small object in ten thousand calls. */
        const val METER_SLACK = 64L

        /** The load project's longest curve (spec SC-006), and the point of it a drag moves, which is in every view here. */
        const val POINTS = 400
        const val DRAGGED = 70
        const val VARIANTS = 16

        /** A lane of 411 by 168 dp at a density of 2.625, with its inset of 12 dp and a touch's reach of 22 dp. */
        const val DENSITY = 2.625
        const val WIDTH = 1080f
        const val HEIGHT = 441f
        const val INSET = 31.5f
        const val REACH = 57.75f
        const val VISIBLE_BEATS = 64.0

        const val HALF_A_PIXEL = 0.5f

        /** The scripted engine: 48 kHz, and the mix plays at 120, so a beat is 24 000 frames. */
        const val RATE = 48_000

        /** The stretch begins at beat 44, in the first of the scrolled views, and its hand moves 600 times in ten beats. */
        const val STRETCH_FROM_FRAMES = 44L * 24_000L
        const val MOVES = 600
        const val FRAMES_A_MOVE = 400L

        /** A frame at 60 Hz in frames of sound, and the frames a hand rests before the measurement comes round: eight seconds. */
        const val FRAMES_A_FRAME = 800L
        const val RESTING_FRAMES = 480
    }
}
