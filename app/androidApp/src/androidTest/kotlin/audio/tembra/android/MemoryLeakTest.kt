package audio.tembra.android

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import audio.tembra.android.desktop.DesktopApp
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.platform.PlaybackNotification
import leakcanary.AppWatcher
import leakcanary.LeakAssertions
import leakcanary.NoLeakAssertionFailedError
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Leaks in the Android shell, found with LeakCanary (debug builds, app/README.md § Memory leaks). The application graph's
 * hosts hold the main window's activity from its `onCreate` to its `onDestroy`, the mixer has a window of its own that
 * opens and closes, and the playback service is bound and stopped: each of those must leave nothing behind once it is
 * gone.
 *
 * Each test opens and closes inside a helper, so no reference in the test's own frame keeps an object alive, and watches
 * the destroyed activities and services itself: LeakCanary watches activities on its own, but its service hook relies on
 * hidden APIs that a newer Android may refuse. [LeakAssertions.assertNoLeaks] then forces garbage collections, waits for
 * the watch delay and, when a watched object is still reachable, dumps the heap and fails with the leak trace.
 */
class MemoryLeakTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val graph: AndroidAppGraph get() = (context.applicationContext as TembraApplication).appGraph

    /** The other tests are only as good as the detection: an object held by a static field must be reported. */
    @Test
    fun leakDetectionReportsAnObjectThatIsStillHeld() {
        assertTrue("LeakCanary's watcher is not installed in the debug build", AppWatcher.isInstalled)
        held = RetainedOnPurpose()
        AppWatcher.objectWatcher.expectWeaklyReachable(checkNotNull(held), "held on purpose by MemoryLeakTest")
        try {
            LeakAssertions.assertNoLeaks()
            fail("an object held by a static field was not reported")
        } catch (expected: NoLeakAssertionFailedError) {
            assertTrue("the report does not name the held object", expected.message.orEmpty().contains(RetainedOnPurpose::class.java.simpleName))
        } finally {
            held = null
            AppWatcher.objectWatcher.clearWatchedObjects()
        }
    }

    /** The graph's hosts let go of the main window when it is recreated and when it closes. */
    @Test
    fun aRecreatedAndClosedMainWindowIsCollected() {
        recreateAndCloseTheMainWindow()
        LeakAssertions.assertNoLeaks()
    }

    /** The mixer's own window (feature 012, FR-021a) is collected once it closes, and so is the main window behind it. */
    @Test
    fun aClosedMixerWindowIsCollected() {
        openAndCloseTheMixerWindow()
        LeakAssertions.assertNoLeaks()
    }

    /**
     * Pads opened and left (feature 014): the sequencer's screen, its view model and what it hands the session (the
     * position mirror, the message and overload collectors, the view state's saver) let go of the window once Pads is
     * left for Timeline and the window closes.
     */
    @Test
    fun padsOpenedAndLeftIsCollected() {
        openAndLeavePads()
        LeakAssertions.assertNoLeaks()
    }

    /**
     * A lane opened and closed (feature 015): the lane, its header and what they hand the application's objects (the
     * automation store's state, the readers of the curves' values, the controller's commands) let go of the window
     * once the lane is closed and the window goes. The store itself lives as long as the application and is no leak.
     */
    @Test
    fun aLaneOpenedAndClosedIsCollected() {
        openAndCloseALane()
        LeakAssertions.assertNoLeaks()
    }

    /**
     * A track's settings left through "Show automation" (feature 015, spec FR-010): the screen that steps back for the
     * Timeline, or in a wide window the row's own form that closes, and the control's menu that asked for it are let
     * go with the window; the request itself is taken by the Timeline and leaves nothing behind in the store.
     */
    @Test
    fun aNestedScreenLeftThroughShowAutomationIsCollected() {
        leaveTheTrackSettingsThroughShowAutomation()
        LeakAssertions.assertNoLeaks()
    }

    /** The playback service is collected once it stops, even after something bound it. */
    @Test
    fun aStoppedPlaybackServiceIsCollected() {
        bindAndStopThePlaybackService()
        LeakAssertions.assertNoLeaks()
    }

    private fun recreateAndCloseTheMainWindow() {
        grantMicrophone()
        val first = launchMainWindow()
        // Every primary destination composes in the window before it goes, so whatever a screen hands the application's
        // objects (the tuner's microphone capture, the metronome, the sequencer, the library, the timeline) belongs to the window let go.
        for ((item, root) in DESTINATIONS) {
            DesktopApp.tap(item)
            DesktopApp.find(root)
        }
        instrumentation.runOnMainSync { first.recreate() }
        awaitDestroyed(first, "the recreated main window")
        val second = awaitResumed(MainActivity::class.java) { it !== first }
        close(second, "the main window")
    }

    private fun openAndLeavePads() {
        val main = launchMainWindow()
        DesktopApp.tap(PerfAnchors.NAV_PADS)
        DesktopApp.find(PerfAnchors.PADS_ROOT)
        // A moment of the sequencer on show: its collectors run and its first frames are drawn.
        SystemClock.sleep(1_000)
        DesktopApp.tap(PerfAnchors.NAV_TIMELINE)
        DesktopApp.find(PerfAnchors.TIMELINE_ROOT)
        close(main, "the main window")
    }

    private fun openAndCloseALane() {
        val main = launchMainWindow()
        DesktopApp.tap(PerfAnchors.TIMELINE_TRACK_MENU_FIRST)
        DesktopApp.tap(PerfAnchors.TIMELINE_TRACK_MENU_AUTOMATION)
        DesktopApp.find(PerfAnchors.automationLane(0))
        // A moment of the lane on show: its row grows and its first frames are drawn.
        SystemClock.sleep(1_000)
        DesktopApp.tap(PerfAnchors.automationClose(0))
        // The row closes over its lane, which leaves when the row has shrunk.
        waitUntil("the lane to go") { !DesktopApp.device.hasObject(By.res(PerfAnchors.automationLane(0))) }
        close(main, "the main window")
    }

    private fun leaveTheTrackSettingsThroughShowAutomation() {
        val main = launchMainWindow()
        DesktopApp.tap(PerfAnchors.TIMELINE_TRACK_MENU_FIRST)
        DesktopApp.tap(PerfAnchors.TIMELINE_TRACK_SETTINGS)
        val pan = DesktopApp.find(PerfAnchors.TRACK_SETTINGS_PAN)
        // A moment of the settings on show, then a touch held still on the pan control, which opens its menu.
        SystemClock.sleep(1_000)
        pan.click(HELD_TOUCH_MS)
        DesktopApp.tap(PerfAnchors.automationControlMenuEntry("show"))
        DesktopApp.find(PerfAnchors.automationLane(0))
        SystemClock.sleep(1_000)
        // The store outlives the window: the lane is closed again, so the next test finds the row as this one did.
        DesktopApp.tap(PerfAnchors.automationClose(0))
        waitUntil("the lane to go") { !DesktopApp.device.hasObject(By.res(PerfAnchors.automationLane(0))) }
        close(main, "the main window")
    }

    private fun openAndCloseTheMixerWindow() {
        val main = launchMainWindow()
        val capabilities = graph.androidWindowCapabilities
        instrumentation.runOnMainSync {
            // Where the device has free-form windows the app opens it itself; elsewhere it is started directly, which
            // gives a phone the same window in a task of its own.
            if (capabilities.multipleWindows) {
                capabilities.openMixerWindow()
            } else {
                context.startActivity(Intent(context, MixerWindowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val mixer = awaitResumed(MixerWindowActivity::class.java) { true }
        waitUntil("the mixer window to report itself open") { capabilities.mixerWindowOpen.value }
        // A moment of the console drawing its strips and meters.
        SystemClock.sleep(1_000)
        instrumentation.runOnMainSync { capabilities.closeMixerWindow() }
        awaitDestroyed(mixer, "the closed mixer window")
        waitUntil("the mixer window to report itself closed") { !capabilities.mixerWindowOpen.value }
        close(main, "the main window")
    }

    private fun bindAndStopThePlaybackService() {
        val host = AndroidBackgroundPlaybackHost(context)
        assertTrue("the playback service did not start", host.keepAlive(PlaybackNotification("Playing", "Leak test")))
        val intent = Intent(context, PlaybackForegroundService::class.java)
        val connected = CountDownLatch(1)
        var bound: PlaybackForegroundService? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                bound = (binder as PlaybackServiceBinder).service
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        // No BIND_AUTO_CREATE: the binding connects to the service keepAlive started.
        context.bindService(intent, connection, 0)
        assertTrue("the playback service did not connect within 5 s", connected.await(5, TimeUnit.SECONDS))
        val service = checkNotNull(bound)
        bound = null
        context.unbindService(connection)
        host.release()
        waitUntil("the playback service to stop") { !isRunning(intent) }
        AppWatcher.objectWatcher.expectWeaklyReachable(service, "PlaybackForegroundService received Service#onDestroy()")
    }

    /** Opens the main window (or brings the running one forward) and waits for the project the app opens at launch. */
    private fun launchMainWindow(): MainActivity {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val activity = awaitResumed(MainActivity::class.java) { true }
        waitUntil("the app to open its project", PROJECT_TIMEOUT_MS) { graph.projectSession.state.value.project != null }
        return activity
    }

    /**
     * Auto Listen captures the microphone once it is allowed; without the grant the tuner would wait on the system's
     * prompt. ColorOS refuses the runner's grant (the OPPO CPH2239): the tuner then shows its permission state instead.
     */
    private fun grantMicrophone() {
        try {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        } catch (refused: SecurityException) {
            Log.w(TAG, "the microphone grant was refused; the tuner shows its permission state", refused)
        }
    }

    private fun close(activity: Activity, what: String) {
        instrumentation.runOnMainSync { activity.finish() }
        awaitDestroyed(activity, what)
    }

    /** Waits for [activity]'s `onDestroy`, then has LeakCanary expect it to be collected. */
    private fun awaitDestroyed(activity: Activity, what: String) {
        waitUntil("$what to be destroyed") {
            var destroyed = false
            instrumentation.runOnMainSync { destroyed = activity.isDestroyed }
            destroyed
        }
        AppWatcher.objectWatcher.expectWeaklyReachable(activity, "$what received Activity#onDestroy()")
    }

    private fun <T : Activity> awaitResumed(type: Class<T>, accept: (T) -> Boolean): T {
        var found: T? = null
        waitUntil("a resumed ${type.simpleName}") {
            instrumentation.runOnMainSync {
                found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance(type).firstOrNull(accept)
            }
            found != null
        }
        return checkNotNull(found)
    }

    /**
     * A binding without `BIND_AUTO_CREATE` connects only to a service that already exists, so no connection within
     * 200 ms means the service has been destroyed (as in [AndroidBackgroundPlaybackHostTest]).
     */
    private fun isRunning(intent: Intent): Boolean {
        val connected = CountDownLatch(1)
        val probe = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = connected.countDown()
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        context.bindService(intent, probe, 0)
        val running = connected.await(200, TimeUnit.MILLISECONDS)
        context.unbindService(probe)
        return running
    }

    private fun waitUntil(what: String, timeoutMs: Long = TIMEOUT_MS, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        assertTrue("timed out after $timeoutMs ms waiting for $what", condition())
    }

    /** What [leakDetectionReportsAnObjectThatIsStillHeld] keeps reachable; named so the report can be checked. */
    private class RetainedOnPurpose

    private companion object {
        const val TAG = "MemoryLeakTest"
        const val TIMEOUT_MS = 10_000L

        /** A touch held on a control for longer than any device's long-press time: the control's menu opens under it. */
        const val HELD_TOUCH_MS = 1_200L

        /** Each primary destination's navigation item and the root it shows, ending on the Timeline the app starts on. */
        val DESTINATIONS = listOf(
            PerfAnchors.NAV_TUNER to PerfAnchors.TUNER_ROOT,
            PerfAnchors.NAV_METRONOME to PerfAnchors.METRONOME_ROOT,
            PerfAnchors.NAV_PADS to PerfAnchors.PADS_ROOT,
            PerfAnchors.NAV_PROJECTS to PerfAnchors.PROJECTS_ROOT,
            PerfAnchors.NAV_TIMELINE to PerfAnchors.TIMELINE_ROOT,
        )

        /** The first launch installs the demo project, which copies its audio before the project opens. */
        const val PROJECT_TIMEOUT_MS = 30_000L

        /** A static field: a garbage-collection root for as long as the test class is loaded. */
        var held: RetainedOnPurpose? = null
    }
}
