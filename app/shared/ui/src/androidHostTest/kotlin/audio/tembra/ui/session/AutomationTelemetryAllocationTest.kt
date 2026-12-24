package audio.tembra.ui.session

import audio.tembra.core.project.Project
import java.lang.reflect.Method
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * No read of a live value or of an effect's live settings allocates (feature 015, T023; research R19: they are read in
 * draw lambdas, once a frame for every control on show): 10 000 reads of each, at a place that moves, leave the
 * thread's allocated bytes where they were.
 *
 * Runs on the JVM host only, where `com.sun.management.ThreadMXBean` counts the bytes a thread has allocated; the
 * Android class path this lane compiles against does not carry that interface, so it is reached by name, as
 * `CurveAllocationTest` does. Each read is made [WARM_UP] times first and the least of [ROUNDS] measurements counts.
 *
 * The lane runs with `-XX:-EliminateAllocations` (the module's build file): the JVM's optimising compiler otherwise
 * removes an allocation that does not leave its method, and a read that allocates on every frame on Android, whose
 * runtime does not, reads zero here. That is how a knob's travel came to be read through
 * `ClosedFloatingPointRange<Float>`, whose ends come boxed, without this test seeing it (found on 2026-12-24, when
 * the compiler was late for once).
 */
class AutomationTelemetryAllocationTest {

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

    private val project: Project = AutomationProjects.automated()
    private var place = 0.0
    private val telemetry = AutomationTelemetry(project = { project }) { place }

    private fun allocatedBytes(): Long = allocatedBytesOfThisThread.invoke(threads) as Long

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

    /** One setting of each kind of scale: a track's volume and its pan, the master volume and an effect's knob. */
    @Test
    fun readingALiveValueAllocatesNothing() {
        val volume = assertNotNull(telemetry.valueOf(AutomationProjects.drumsVolume))
        val pan = assertNotNull(telemetry.valueOf(AutomationProjects.drumsPan))
        val master = assertNotNull(telemetry.valueOf(AutomationProjects.master))
        val drive = assertNotNull(telemetry.valueOf(AutomationProjects.drive))
        var sum = 0f
        val bytes = allocatedBy { call ->
            place = (call % 160) / 10.0
            sum += volume.read(call.toLong()) + pan.read(call.toLong()) + master.read(call.toLong()) + drive.read(call.toLong())
        }
        assertTrue(bytes <= METER_SLACK, "$CALLS reads of four live values allocated $bytes bytes (sum $sum)")
    }

    @Test
    fun readingAnEffectsLiveSettingsAllocatesNothing() {
        val distortion = assertNotNull(telemetry.settingsOf(AutomationProjects.drumsRack, AutomationProjects.distortion))
        val equaliser = assertNotNull(telemetry.settingsOf(AutomationProjects.drumsRack, AutomationProjects.equaliser))
        val five = FloatArray(5)
        val bands = FloatArray(24)
        val bytes = allocatedBy { call ->
            place = (call % 160) / 10.0
            distortion.read(call.toLong(), five)
            equaliser.read(call.toLong(), bands)
        }
        assertTrue(bytes <= METER_SLACK, "$CALLS reads of two effects' live settings allocated $bytes bytes (${five[1]}, ${bands[9]})")
    }

    /** The meter itself: a reader made for every read is seen, so a zero above is a real one. */
    @Test
    fun theMeterSeesAReaderMadeForEveryRead() {
        var sum = 0f
        val bytes = allocatedBy { call ->
            place = (call % 160) / 10.0
            sum += assertNotNull(telemetry.valueOf(AutomationProjects.drumsVolume)).read(call.toLong())
        }
        assertTrue(bytes >= CALLS * SMALLEST_OBJECT, "a reader per call came to $bytes bytes in $CALLS calls (sum $sum)")
    }

    private companion object {
        const val WARM_UP = 20_000
        const val ROUNDS = 5
        const val CALLS = 10_000

        /** The bytes a measurement may differ by on account of the meter itself, whose boxed result the compiler may or may not keep. */
        const val METER_SLACK = 64L

        /** The least an object takes on the JVM, in bytes. */
        const val SMALLEST_OBJECT = 16L
    }
}
