package audio.tembra.perf.journeys

import android.graphics.Point
import android.graphics.Rect
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import audio.tembra.perf.journeys.Anchors.anchor
import audio.tembra.perf.journeys.Anchors.tap
import audio.tembra.perf.journeys.Anchors.tapProjectCard

/**
 * The effects journey (feature 013, contracts/perf-instrumentation.md "Journey `effects`", the same steps on both
 * platforms), in two phases that the benchmark class measures as two tests.
 *
 * [run], the phase `effects`: open Projects, open the demo from its card, play; the first track's "…" → "Effects"
 * (`timeline.rackOpen`); add a Distortion (`timeline.effectAdd`), turn its Drive knob up by 60 dp and back over a
 * second each way (`timeline.knobDrag`, `engine.settingApply`), tap Clip, then Tube (`timeline.curveGlide`); add a
 * Parametric EQ and drag its third node round a loop for two seconds (`timeline.curveDrag`); add a Compressor and drag
 * its threshold handle left and back; add a Reverb and drag the ring's end out and back; add a Delay and drag its
 * first echo across three note values and back; move the Delay up and down again (`timeline.cardMove`); switch each
 * effect off and on, then the rack; Back; open the mixer, tap "FX" on the master strip (`timeline.masterRackOpen`),
 * add a Compressor, Back, close the mixer; undo until nothing is left (the document is the same across iterations);
 * pause; skip to start.
 *
 * [runLoad], the phase `effects-load`: open the load project (eight tracks, 26 effects; built by the launch that
 * carried the extra `tembra.effects.load=1`) from its card, play, open the first track's effects, open its equaliser
 * and drag the second node out and back for thirty seconds, pause. The drags return the node to where it stood, so
 * the document holds the same values after every iteration; [reopenDemo] then puts the demo back as the open
 * project, outside the phase's trace.
 *
 * On a compact window one card is open at a time, so each added card is the open one; the journey waits for the
 * card's plot before it touches the card. The rack stands in a screen that scrolls (the track settings, the master's
 * screen; the track list around the inline row on an expanded window), and UiAutomator finds no node that is out of
 * sight, so every control of a rack is reached through [reach], which scrolls its host until the control shows. The
 * playhead and, with a compressor open, its meter keep the UI from reading idle, hence the short idle waits.
 */
class EffectsJourney {
    fun run(device: UiDevice) {
        withShortIdleWaits { runSteps(device) }
    }

    fun runLoad(device: UiDevice) {
        withShortIdleWaits { runLoadSteps(device) }
    }

    /**
     * Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after an
     * install imports its eight loops) and returns to the Timeline, where every journey starts. Not part of a
     * measurement: the benchmark calls it before each iteration of the load phase. A measurement build that shows no
     * card has not read the launch's extra and fails here; a build without the developer control (the release
     * baseline, which builds no load project) answers false and the phase is skipped.
     */
    fun awaitLoadProject(device: UiDevice): Boolean = withShortIdleWaits {
        device.tap(Anchors.NAV_PROJECTS)
        device.anchor(Anchors.PROJECTS_ROOT)
        val found = findLoadCard(device)
        if (!found && device.hasObject(By.res(Anchors.DEVTOOLS_WRITE_HEALTH))) {
            throw AssertionError("the load project's card '${Anchors.PROJECTS_CARD_EFFECTS_LOAD}' did not appear within $LOAD_CARD_TIMEOUT_MS ms: this measurement build did not build the project from the extra tembra.effects.load=1")
        }
        device.tap(Anchors.NAV_TIMELINE)
        device.anchor(Anchors.TIMELINE_ROOT)
        found
    }

    /**
     * The demo as the open project again, as every journey before this one left it: the app reopens the last project
     * at launch, and the journeys after this one start on the demo. Called after the load phase's trace section.
     */
    fun reopenDemo(device: UiDevice): Unit = withShortIdleWaits {
        if (device.hasObject(By.res(Anchors.EFFECTS_SECTION))) {
            device.reach(Anchors.TIMELINE_SETTINGS_CLOSE, below = false).click()
            device.waitForIdle()
        }
        device.anchor(Anchors.TIMELINE_ROOT)
        device.tap(Anchors.NAV_PROJECTS)
        device.anchor(Anchors.PROJECTS_ROOT)
        device.tapProjectCard(Anchors.PROJECTS_CARD_DEMO)
        device.anchor(Anchors.TIMELINE_ROOT)
        device.wait(Until.hasObject(By.res(Anchors.TIMELINE_READY_MARKER)), READY_TIMEOUT_MS)
    }

    private fun runSteps(device: UiDevice) {
        // 1. Projects, the demo, play.
        openProject(device, Anchors.PROJECTS_CARD_DEMO)
        // 2. The first track's "…" → "Effects".
        openTrackEffects(device)
        // The cards are addressed by place from 0: an effect an earlier, broken run left behind would shift them all.
        check(!device.hasObject(By.res(Anchors.effectsCard(0)))) {
            "the demo's first track already holds effects: the journey needs the demo as a fresh install leaves it"
        }

        // 3. A Distortion: Drive up and back, Clip, then Tube.
        addEffect(device, DISTORTION, place = 0)
        // Both turns start on the knob, which stays where it is: a drag begun where the first one ended would start
        // above the dial, on the chips, and scroll the screen (seen on the iOS simulator, 2026-11-23).
        val knob = device.reach(Anchors.effectsKnob(0, DRIVE)).visibleBounds
        val turn = device.px(KNOB_TURN_DP)
        device.swipe(knob.centerX(), knob.centerY(), knob.centerX(), knob.centerY() - turn, DRAG_STEPS)
        device.waitForIdle()
        device.swipe(knob.centerX(), knob.centerY(), knob.centerX(), knob.centerY() + turn, DRAG_STEPS)
        device.waitForIdle()
        device.tapInRack(Anchors.effectsChip(0, CLIP))
        device.tapInRack(Anchors.effectsChip(0, TUBE))

        // 4. A Parametric EQ: its third node round a loop for two seconds, one gesture that ends where it began.
        addEffect(device, EQ, place = 1)
        val node = device.reach(Anchors.effectsHandle(1, THIRD_NODE)).visibleBounds
        val side = device.px(LOOP_SIDE_DP)
        val x = node.centerX()
        val y = node.centerY()
        device.swipe(arrayOf(Point(x, y), Point(x + side, y), Point(x + side, y - side), Point(x, y - side), Point(x, y)), DRAG_STEPS / 2)
        device.waitForIdle()

        // 5. A Compressor: its threshold handle left and back.
        addEffect(device, COMPRESSOR, place = 2)
        dragHandleAndBack(device, place = 2, handle = THRESHOLD, share = -THRESHOLD_SHARE)

        // 6. A Reverb: the ring's end out and back.
        addEffect(device, REVERB, place = 3)
        dragHandleAndBack(device, place = 3, handle = DECAY, share = DECAY_SHARE)

        // 7. A Delay: its first echo across three note values and back; then the Delay up and down again.
        addEffect(device, DELAY, place = 4)
        dragHandleAndBack(device, place = 4, handle = TIME, share = -THREE_NOTES_SHARE)
        device.tapInRack(Anchors.effectsCardMenu(4))
        device.tap(Anchors.effectsCardMenuEntry(4, MOVE_UP))
        device.settle()
        device.tapInRack(Anchors.effectsCardMenu(3))
        device.tap(Anchors.effectsCardMenuEntry(3, MOVE_DOWN))
        device.settle()

        // 8. Each effect off and on; the rack off and on.
        for (place in 0 until TRACK_EFFECTS) {
            device.tapInRack(Anchors.effectsCardOn(place), below = false)
            device.tapInRack(Anchors.effectsCardOn(place), below = false)
        }
        device.tapInRack(Anchors.EFFECTS_RACK_ON, below = false)
        device.tapInRack(Anchors.EFFECTS_RACK_ON, below = false)

        // 9. Back; the mixer; "FX" on the master strip; a Compressor; Back; the mixer closed.
        device.tapInRack(Anchors.TIMELINE_SETTINGS_CLOSE, below = false)
        device.anchor(Anchors.TIMELINE_ROOT)
        toggleMixer(device)
        device.anchor(Anchors.MIXER_SHEET)
        // The master strip's "FX" button stands in the toggles' row: a tap on the handle raises a sheet that does not
        // show it yet, and the sheet goes back to that height before it closes, as in the mixer's journey.
        val raised = !device.wait(Until.hasObject(By.res(Anchors.MIXER_MASTER_FX)), SHORT_WAIT_MS)
        if (raised) {
            device.tap(Anchors.MIXER_HANDLE)
            device.waitForIdle()
        }
        device.tap(Anchors.MIXER_MASTER_FX)
        device.anchor(Anchors.MASTER_EFFECTS_ROOT)
        device.anchor(Anchors.EFFECTS_SECTION)
        addEffect(device, COMPRESSOR, place = 0)
        device.tap(Anchors.MASTER_EFFECTS_CLOSE)
        device.anchor(Anchors.TIMELINE_ROOT)
        if (device.wait(Until.hasObject(By.res(Anchors.MIXER_SHEET)), SHORT_WAIT_MS)) {
            if (raised && device.hasObject(By.res(Anchors.MIXER_HANDLE))) {
                device.tap(Anchors.MIXER_HANDLE)
                device.waitForIdle()
            }
            toggleMixer(device)
            check(device.wait(Until.gone(By.res(Anchors.MIXER_SHEET)), CLOSE_TIMEOUT_MS)) { "the mixer sheet did not close" }
        }

        // 10. Undo until nothing is left; pause; skip to start.
        undoAll(device)
        device.tap(Anchors.TRANSPORT_PLAY)
        device.tap(Anchors.TRANSPORT_SKIP_START)
    }

    private fun runLoadSteps(device: UiDevice) {
        openProject(device, Anchors.PROJECTS_CARD_EFFECTS_LOAD)
        openTrackEffects(device)
        // The first track's rack is an equaliser, a compressor and a reverb; a compact window shows them collapsed.
        if (!device.wait(Until.hasObject(By.res(Anchors.effectsPlot(0))), SHORT_WAIT_MS)) {
            device.tapInRack(Anchors.effectsCardHeader(0))
        }
        device.reach(Anchors.effectsPlot(0), timeoutMs = CARD_TIMEOUT_MS)
        device.waitForIdle()
        // The loops are 31 s long: from the start again, so that all eight sound for the whole of the drag.
        device.tap(Anchors.TRANSPORT_SKIP_START)
        val tag = Anchors.effectsHandle(0, SECOND_NODE)
        val reachX = (device.reach(Anchors.effectsPlot(0)).visibleBounds.width() * LOAD_SHARE).toInt()
        val until = System.currentTimeMillis() + LOAD_DRAG_MILLIS
        while (System.currentTimeMillis() < until) {
            // The node is found again each time: it ends a pair of drags where it began, give or take what its limit held.
            val node = device.reach(tag).visibleBounds
            device.swipe(node.centerX(), node.centerY(), node.centerX() + reachX, node.centerY(), DRAG_STEPS / 2)
            device.swipe(node.centerX() + reachX, node.centerY(), node.centerX(), node.centerY(), DRAG_STEPS / 2)
        }
        device.waitForIdle()
        device.tap(Anchors.TRANSPORT_PLAY)
    }

    /** Projects, the card [card], the Timeline with its overviews built, then play from the start. */
    private fun openProject(device: UiDevice, card: String) {
        device.tap(Anchors.NAV_PROJECTS)
        device.anchor(Anchors.PROJECTS_ROOT)
        device.tapProjectCard(card)
        device.anchor(Anchors.TIMELINE_ROOT)
        check(device.wait(Until.hasObject(By.res(Anchors.TIMELINE_READY_MARKER)), READY_TIMEOUT_MS)) {
            "the timeline's overviews were not ready within $READY_TIMEOUT_MS ms"
        }
        // From the start: the playhead stays where the last iteration paused, and a start in the project's last seconds is refused.
        device.tap(Anchors.TRANSPORT_SKIP_START)
        device.tap(Anchors.TRANSPORT_PLAY)
    }

    /** The first track's menu → "Effects": the track's settings at their rack, a screen or the inline row. */
    private fun openTrackEffects(device: UiDevice) {
        device.tap(Anchors.TIMELINE_TRACK_MENU_FIRST)
        device.tap(Anchors.TIMELINE_TRACK_EFFECTS)
        device.anchor(Anchors.EFFECTS_SECTION)
        device.waitForIdle()
    }

    /** "Add effect" → [type]; then the new card's plot at [place], which its host brings into view once the card has grown. */
    private fun addEffect(device: UiDevice, type: String, place: Int) {
        device.tapInRack(Anchors.EFFECTS_ADD)
        device.tap(Anchors.effectsPicker(type))
        device.reach(Anchors.effectsPlot(place), timeoutMs = CARD_TIMEOUT_MS)
        device.settle()
    }

    /**
     * Drags the handle [handle] of the card at [place] sideways by [share] of its plot's width (negative to the left)
     * over half a second, then back to where it stood over another: two gestures, so two undo steps.
     */
    private fun dragHandleAndBack(device: UiDevice, place: Int, handle: String, share: Float) {
        val distance = (device.reach(Anchors.effectsPlot(place)).visibleBounds.width() * share).toInt()
        val tag = Anchors.effectsHandle(place, handle)
        val at = device.reach(tag).visibleBounds
        device.swipe(at.centerX(), at.centerY(), at.centerX() + distance, at.centerY(), DRAG_STEPS / 2)
        device.waitForIdle()
        // Found again for the way back: a handle that rides its curve (the compressor's threshold on the knee) has
        // moved up or down as well, farther than its 44 dp box reaches (seen on the iOS simulator, 2026-11-23).
        val moved = device.reach(tag).visibleBounds
        device.swipe(moved.centerX(), moved.centerY(), at.centerX(), moved.centerY(), DRAG_STEPS / 2)
        device.waitForIdle()
    }

    /** The Mixer control sits in the toolbar on a wide bar and in the overflow menu on a compact one. */
    private fun toggleMixer(device: UiDevice) {
        if (device.hasObject(By.res(Anchors.TIMELINE_MIXER))) {
            device.tap(Anchors.TIMELINE_MIXER)
        } else {
            device.tap(Anchors.TIMELINE_OVERFLOW_BUTTON)
            device.tap(Anchors.TIMELINE_OVERFLOW_MIXER)
        }
    }

    /**
     * Undo on the Timeline's toolbar until the button disables: six adds, the knob's two turns, two chips, the node's
     * loop, three handles there and back, two moves and twelve switches are thirty-one steps.
     */
    private fun undoAll(device: UiDevice) {
        repeat(MAX_UNDO_STEPS) {
            val undo: UiObject2 = device.findObject(By.res(Anchors.TIMELINE_UNDO)) ?: return
            if (!undo.isEnabled) return
            undo.click()
            device.waitForIdle()
        }
    }

    /** Waits for the load project's card, scrolling the library to it when it is off screen; false when there is none. */
    private fun findLoadCard(device: UiDevice): Boolean {
        val card = By.res(Anchors.PROJECTS_CARD_EFFECTS_LOAD)
        val deadline = System.currentTimeMillis() + LOAD_CARD_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (device.wait(Until.hasObject(card), SHORT_WAIT_MS)) return true
            val grid = device.findObject(By.res(Anchors.PROJECTS_GRID)) ?: continue
            if (grid.scrollUntil(Direction.DOWN, Until.findObject(card)) != null) return true
            if (grid.scrollUntil(Direction.UP, Until.findObject(card)) != null) return true
        }
        return false
    }

    /** [reach], then a tap: for every control that stands in a rack's scrolling host. */
    private fun UiDevice.tapInRack(tag: String, below: Boolean = true) {
        reach(tag, below).click()
        waitForIdle()
    }

    /**
     * The anchor [tag], with its host scrolled until it shows: waits [timeoutMs] for it where it may still be on its way
     * (a card that is growing in), then swipes the host, first towards its end when the control is expected [below]
     * what shows and towards its start otherwise, then all the way back the other way. Fails the journey loudly when
     * the control never shows.
     */
    private fun UiDevice.reach(tag: String, below: Boolean = true, timeoutMs: Long = SHORT_WAIT_MS): UiObject2 {
        val target = By.res(tag)
        wait(Until.findObject(target), timeoutMs)?.let { return it }
        for ((towardsEnd, swipes) in listOf(below to MAX_SCROLLS, !below to MAX_SCROLLS * 2)) {
            repeat(swipes) {
                scrollHost(towardsEnd)
                findObject(target)?.let { return it }
            }
        }
        throw AssertionError("perf anchor '$tag' not found in its rack's host after scrolling it both ways")
    }

    /**
     * One drag over a third of the host's height along its page margin, where no knob, handle or slider takes the
     * drag: upward to show what lies below ([towardsEnd]), downward to show what lies above. The gesture's last
     * segment stays in place, so the finger lifts at rest and nothing flings on; the host then comes to rest before
     * anything is looked for (on the iOS simulator a button read while the screen was still settling was tapped 29 pt
     * off, 2026-11-23).
     */
    private fun UiDevice.scrollHost(towardsEnd: Boolean) {
        val host = rackHost()
        val x = host.left + px(MARGIN_DP)
        val reach = host.height() / 6
        val from = host.centerY() + if (towardsEnd) reach else -reach
        val to = host.centerY() - if (towardsEnd) reach else -reach
        swipe(arrayOf(Point(x, from), Point(x, to), Point(x, to)), SCROLL_STEPS)
        settle()
    }

    /** The time a card takes to grow, close or travel and its host to scroll to it, before bounds are read. */
    private fun UiDevice.settle() {
        waitForIdle()
        SystemClock.sleep(SETTLE_MS)
    }

    /** What scrolls the rack on show: the master's screen, the track settings screen, or the Timeline around the inline row. */
    private fun UiDevice.rackHost(): Rect {
        val host = findObject(By.res(Anchors.MASTER_EFFECTS_ROOT))
            ?: findObject(By.res(Anchors.TRACK_SETTINGS_ROOT))
            ?: findObject(By.res(Anchors.TIMELINE_TRACKS))
            ?: anchor(Anchors.TIMELINE_ROOT)
        return host.visibleBounds
    }

    private fun UiDevice.px(dp: Float): Int =
        (dp * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density).toInt()

    private companion object {
        const val READY_TIMEOUT_MS = 10_000L
        const val CLOSE_TIMEOUT_MS = 5_000L
        const val CARD_TIMEOUT_MS = 3_000L
        const val SHORT_WAIT_MS = 500L
        /** The first launch with the extra imports eight loops before the card shows. */
        const val LOAD_CARD_TIMEOUT_MS = 30_000L
        const val LOAD_DRAG_MILLIS = 30_000L

        /** Move events of a one-second drag, 5 ms apart. */
        const val DRAG_STEPS = 200
        /** Each segment of a scroll of the host: 200 ms on the way, 200 ms at rest before the finger lifts. */
        const val SCROLL_STEPS = 40
        const val SETTLE_MS = 300L
        const val MAX_SCROLLS = 6
        const val MAX_UNDO_STEPS = 60
        const val KNOB_TURN_DP = 60f
        const val LOOP_SIDE_DP = 24f
        /** Inside the screens' 16 dp page margin. */
        const val MARGIN_DP = 8f

        /** A fifth of the plot's width: the threshold from −18 dB to about −30 dB. */
        const val THRESHOLD_SHARE = 0.2f
        /** The ring's end from 1.8 s to about 3.5 s. */
        const val DECAY_SHARE = 0.15f
        /** From the quarter note past the dotted eighth and the quarter triplet to the eighth, in a project in 4/4. */
        const val THREE_NOTES_SHARE = 0.11f
        const val LOAD_SHARE = 0.1f

        /** The five effects a track's rack holds after step 7. */
        const val TRACK_EFFECTS = 5

        // Wire names of the effect types, the handles and settings of contracts/effect-dsp.md, a card menu's rows.
        const val DISTORTION = "distortion"
        const val EQ = "eq"
        const val COMPRESSOR = "compressor"
        const val REVERB = "reverb"
        const val DELAY = "delay"
        const val DRIVE = "drive"
        const val CLIP = "clip"
        const val TUBE = "tube"
        const val THIRD_NODE = "band3"
        const val SECOND_NODE = "band2"
        const val THRESHOLD = "threshold"
        const val DECAY = "decay"
        const val TIME = "time"
        const val MOVE_UP = "moveUp"
        const val MOVE_DOWN = "moveDown"
    }
}
