package audio.tembra.ui.testing

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What a test's body leaves unfinished is finished on the UI thread ([runComposeUiTest], [leaveOnTheUiThread]), never on
 * the instrumentation thread that runs the test (2026-11-25).
 *
 * The body ends as `CurveHandleTest`'s do after a finger's last move: a box has moved, so the next frame owes the screen
 * its place, and the recomposer has asked the test clock for that frame. The UI thread is then kept busy past the end
 * of the body, so the frame cannot be its own. Compose's teardown used to run that frame, and the layout pass after it,
 * on the instrumentation thread; on the Pixel Tablet a frame of the UI thread met such a pass and the process ended
 * with "performMeasureAndLayout called during measure layout".
 */
@OptIn(ExperimentalTestApi::class)
class UiTestEndsOnTheUiThreadTest {

    private val moved = mutableIntStateOf(0)
    private val placements = AtomicInteger()
    private val placedOffTheUiThread = CopyOnWriteArrayList<String>()

    @Test
    fun whatTheBodyLeavesUnfinishedIsLaidOutOnTheUiThread() {
        runComposeUiTest {
            setContent {
                // Read while composing too, as a handle's readout is: a move leaves the recomposer owing a frame.
                val shown = moved.intValue
                Box(
                    Modifier.testTag("box.$shown").size(40.dp).offset {
                        placements.incrementAndGet()
                        if (Looper.myLooper() !== Looper.getMainLooper()) placedOffTheUiThread += Thread.currentThread().name
                        IntOffset(moved.intValue, 0)
                    },
                )
            }
            assertTrue(placements.get() > 0, "the box was never placed")
            runOnUiThread {
                // What the last event of a gesture does on the UI thread: the box moves, its place is owed to the screen,
                moved.intValue = 24
                Snapshot.sendApplyNotifications()
                // and the recomposer hears of it and asks the clock for a frame.
                mainClock.advanceTimeBy(0)
                keepTheUiThreadBusy()
            }
        }
        assertEquals(emptyList(), placedOffTheUiThread.toList(), "the box was placed on a thread that is not the UI thread")
    }

    /**
     * Occupies the UI thread for [BUSY_MILLIS] from the end of the task that calls this: ahead of everything queued and
     * of the frame's own message, as a UI thread under load is.
     */
    private fun keepTheUiThreadBusy() {
        val handler = Handler(Looper.getMainLooper())
        val busy = Message.obtain(handler) { SystemClock.sleep(BUSY_MILLIS) }
        busy.isAsynchronous = true
        handler.sendMessageAtFrontOfQueue(busy)
    }

    private companion object {
        /** Long enough for the teardown to reach the frame it was left (a few milliseconds), short enough to wait out. */
        const val BUSY_MILLIS = 400L
    }
}
