package audio.tembra.engine

import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The output callback thread's performance hint (`engine/src/platform/android/callback_hint.h`; feature 013's SC-005 on
 * the Pixel 6 Pro): where the system has hint sessions, the open transport's callback thread gets one of this process
 * with a target well under a display frame, and loses it when the transport closes. Read from `dumpsys
 * performance_hint`, which the instrumentation may run. Skipped where the system offers no sessions (before Android 13,
 * or a power service without them); the engine does nothing there.
 */
class OutputCallbackHintTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val engine = NativeAudioEngine(instrumentation.targetContext)

    @AfterTest
    fun tearDown() {
        runBlocking { engine.closeTransport() }
    }

    @Test
    fun theOpenOutputsCallbackThreadHasAHintSessionAndLosesItWithTheOutput() = runBlocking {
        assumeTrue("this system offers no hint sessions", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SUPPORTED in dump())
        assertNull(audioSession(), "a hint session of an audio thread before any output was open")
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        // The reporter thread opens the session at its first turn after the callback has run: a fraction of a second.
        val target = assertNotNull(await { audioSession() }, "no hint session for the callback's thread with the transport open")
        assertTrue(target in MIN_TARGET_NANOS until FRAME_NANOS, "the session's target is $target ns")
        engine.closeTransport()
        assertNotNull(await { if (audioSession() == null) Unit else null }, "the hint session outlived the output")
        Unit
    }

    /** The target of this process's session that is shorter than a display frame (a renderer's own session is a frame long), or null. */
    private fun audioSession(): Long? {
        val pid = Process.myPid()
        return dump().split(SESSION).drop(1)
            .filter { block -> PID.find(block)?.groupValues?.get(1)?.toInt() == pid }
            .mapNotNull { block -> TARGET.find(block)?.groupValues?.get(1)?.toLong() }
            .firstOrNull { it < FRAME_NANOS }
    }

    private fun <T : Any> await(what: () -> T?): T? {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            what()?.let { return it }
            SystemClock.sleep(POLL_MS)
        }
        return what()
    }

    private fun dump(): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("dumpsys performance_hint")).use { it.reader().readText() }

    private companion object {
        const val SUPPORTED = "Hint Session Support: true"
        const val SESSION = "Session:"
        val PID = Regex("""PID: (\d+)""")
        val TARGET = Regex("""TargetDurationNanos: (\d+)""")

        /** Under the shortest display frame the devices have (120 Hz); a low-latency burst is two to four milliseconds. */
        const val FRAME_NANOS = 8_000_000L
        const val MIN_TARGET_NANOS = 100_000L
        const val TIMEOUT_MS = 3_000L
        const val POLL_MS = 100L
    }
}
