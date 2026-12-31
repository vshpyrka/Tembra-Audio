package audio.tembra.android

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import audio.tembra.android.desktop.DesktopApp
import audio.tembra.android.desktop.DesktopWindow
import audio.tembra.ui.perf.PerfAnchors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/**
 * Fifty window changes while the music plays (feature 011, spec FR-006, SC-002; contracts/window-behaviour.md): in a
 * free-form window, resizes across the 600 and 840 dp classes, maximise and restore, full screen and back. The engine's
 * xrun and starvation counters do not move, the metronome's click count matches the elapsed time within one click, and
 * a playing project's playhead keeps advancing without a restart. Runs on the desktop emulators and a tablet in desktop
 * mode; skips elsewhere.
 */
class WindowResizeAudioTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun openTheAppInAWindow() {
        DesktopWindow.assumeFreeform()
        DesktopApp.grantNotifications()
        DesktopWindow.launchFreeform()
        DesktopWindow.resizeTaskDp(1000, 700)
    }

    /** The anchor whose button stops what the test started (the same button starts and stops). */
    private var stopWith: String? = null

    /**
     * Stops what is still running: the button toggles, and the demo stops by itself at its end (31 s), which fifty changes
     * can outlast; a tap then would start it again for the next test.
     */
    @After
    fun stopTheMusic() {
        val running = when (stopWith) {
            PerfAnchors.METRONOME_START_STOP -> DesktopApp.tick().running
            PerfAnchors.TRANSPORT_PLAY -> DesktopApp.transport().playing
            else -> false
        }
        if (running) stopWith?.let(DesktopApp::tap)
    }

    @Test
    fun theMetronomeKeepsTimeThroughFiftyWindowChanges() {
        DesktopApp.tap(PerfAnchors.NAV_METRONOME)
        DesktopApp.tap(PerfAnchors.METRONOME_START_STOP)
        stopWith = PerfAnchors.METRONOME_START_STOP
        DesktopApp.waitUntil("the metronome to run") { DesktopApp.tick().running && DesktopApp.tick().tickIndex > 1 }
        val startTick = DesktopApp.tick()
        val startHealth = DesktopApp.health()
        val started = SystemClock.elapsedRealtimeNanos()

        for (step in 1..CHANGES) changeWindow(step)

        val endTick = DesktopApp.tick()
        val elapsed = SystemClock.elapsedRealtimeNanos() - started
        val endHealth = DesktopApp.health()
        assertTrue("the metronome stopped during the window changes", endTick.running)
        assertEquals("xruns during the window changes", startHealth.xruns, endHealth.xruns)
        assertEquals("starvation during the window changes", startHealth.starvation, endHealth.starvation)
        val expected = elapsed.toDouble() / startTick.beatPeriodNanos
        val counted = (endTick.tickIndex - startTick.tickIndex).toDouble()
        assertTrue("counted $counted clicks in ${elapsed / 1_000_000} ms, expected $expected ± 1", abs(counted - expected) <= 1.0)
    }

    @Test
    fun aPlayingProjectKeepsGoingThroughFiftyWindowChanges() {
        DesktopApp.tap(PerfAnchors.NAV_TIMELINE)
        DesktopApp.find(PerfAnchors.TIMELINE_CLIP_FIRST)
        stopWith = PerfAnchors.TRANSPORT_PLAY
        // The demo is 31 s long and stops at its end, and fifty changes take longer on a tablet (Pixel Tablet, about 0.9 s
        // each): they run in passes, each played from the start and left well before the end.
        var step = 1
        while (step <= CHANGES) step = changeWindowsWhileThePassPlays(from = step)
    }

    /** Plays from the start and changes the window from change [from] on, until the pass is over; returns the next change. */
    private fun changeWindowsWhileThePassPlays(from: Int): Int {
        // From the start: the session keeps the playhead where an earlier pass or test left it, and a start in the demo's
        // last seconds is refused ("Could not start playback").
        DesktopApp.tap(PerfAnchors.TRANSPORT_SKIP_START)
        DesktopApp.tap(PerfAnchors.TRANSPORT_PLAY)
        DesktopApp.waitUntil("the transport to play") { DesktopApp.transport().let { it.playing && it.audiblePositionSeconds > 0.2 } }
        val startHealth = DesktopApp.health()
        val startSeconds = DesktopApp.transport().audiblePositionSeconds
        val started = SystemClock.elapsedRealtimeNanos()

        var last = startSeconds
        var step = from
        val fullScreen = DesktopApp.graph.windowControls.isFullScreen
        while (step <= CHANGES && (last < PASS_SECONDS || fullScreen.value)) {
            changeWindow(step)
            val now = DesktopApp.transport()
            assertTrue("the transport stopped at change $step, after $last s", now.playing)
            assertTrue("the playhead went back at change $step (${now.audiblePositionSeconds} < $last)", now.audiblePositionSeconds >= last)
            last = now.audiblePositionSeconds
            step++
        }

        val elapsedSeconds = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
        val advanced = DesktopApp.transport().audiblePositionSeconds - startSeconds
        val endHealth = DesktopApp.health()
        assertEquals("xruns during the window changes", startHealth.xruns, endHealth.xruns)
        assertEquals("starvation during the window changes", startHealth.starvation, endHealth.starvation)
        assertTrue("the playhead advanced $advanced s in $elapsedSeconds s", abs(advanced - elapsedSeconds) < 0.25)
        // The last change may have left the transport bar under the taskbar: back to the window the test opened with.
        DesktopWindow.resizeTaskDp(1000, 700)
        DesktopApp.tap(PerfAnchors.TRANSPORT_PLAY)
        DesktopApp.waitUntil("the transport to stop") { !DesktopApp.transport().playing }
        return step
    }

    /**
     * One of the fifty changes: resizes across 600 and 840 dp in both directions, maximise (the whole display) and restore,
     * and full screen and back through the app's window controls.
     */
    private fun changeWindow(step: Int) {
        val controls = DesktopApp.graph.windowControls
        when (step % 10) {
            3 -> {
                val (displayWidth, displayHeight) = DesktopWindow.displaySizePx()
                DesktopWindow.resizeTask(0, 0, displayWidth, displayHeight)
            }
            7 -> {
                instrumentation.runOnMainSync { controls.enterFullScreen() }
                DesktopApp.waitUntil("full screen") { controls.isFullScreen.value }
            }
            8 -> {
                instrumentation.runOnMainSync { controls.exitFullScreen() }
                DesktopApp.waitUntil("full screen to end") { !controls.isFullScreen.value }
            }
            else -> {
                val (width, height) = SIZES[step % SIZES.size]
                DesktopWindow.resizeTaskDp(width, height)
            }
        }
        SystemClock.sleep(150)
    }

    private companion object {
        const val CHANGES = 50

        /** A pass begins no change after this much of the demo's 31 s, unless it has a full screen to leave first. */
        const val PASS_SECONDS = 20.0
        val SIZES = listOf(500 to 700, 700 to 600, 900 to 650, 1300 to 800, 640 to 520, 860 to 700)
    }
}
