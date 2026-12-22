package audio.tembra.perf.journeys

import android.graphics.Point
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import audio.tembra.perf.journeys.Anchors.anchor
import audio.tembra.perf.journeys.Anchors.anchorAtRest
import audio.tembra.perf.journeys.Anchors.labelOf
import audio.tembra.perf.journeys.Anchors.showProjectCard
import audio.tembra.perf.journeys.Anchors.tapAtRest
import audio.tembra.perf.journeys.Anchors.tapFor
import audio.tembra.perf.journeys.Anchors.tapIfPresent

/**
 * The pads journey (feature 014, contracts/perf-instrumentation.md "Journey `pads`", the same steps on both
 * platforms), in two phases that the benchmark class measures as two tests.
 *
 * [run], the phase `pads`, from the Timeline every journey starts on: (1) Projects, the demo, Pads, whose empty state
 * shows; (2) "Add drum track" (`pads.open`); (3) eight of the kick's steps, stopped, so each is heard
 * (`pads.stepToggle`); (4) the closed hat's pad (`engine.padToSound`) and its row painted from the first step to the
 * last (`pads.stepPaint`); (5) Play and eight passes of the repeat (`pads.stepFrame`); (6) four hits added and removed
 * while it plays (`engine.editToSound`); (7) each of the four kits (`pads.kitChange`); (8) Level, three hits changed,
 * Steps; (9) Swing to 50 % and back to 0, through the overflow on a phone; (10) "2 bars" and the two bar chips;
 * (11) a beat from Beats; (12) Loop off and on; (13) the Timeline while it plays (`timeline.patternClipDraw`), the
 * pattern clip's handle two bars shorter and back, the clip duplicated, the copy opened with a double tap
 * (`pads.open`); (14) pause, undo until the demo is as it was, the Timeline again. Where the device shows the grid form
 * (a tablet, a desktop window), the pass ends with one turn of the device and back (`pads.formChange`); a phone held
 * upright shows the focus form and keeps its orientation.
 *
 * [runLoad], the phase `pads-load`: the load project (`PadsLoadProject`: feature 013's with four full drum tracks),
 * Pads on the first drum track, Play, and for thirty seconds the kick's row painted on and off every two seconds;
 * pause. [reopenDemo] then undoes those strokes and opens the demo again, outside the measured section.
 */
class PadsJourney {
    /** Whether the demo is known to stand as [runSteps] needs it: after a pass of this instance that ended well. */
    private var demoReady = false

    fun run(device: UiDevice) {
        withShortIdleWaits {
            if (!demoReady) prepareDemo(device)
            demoReady = false
            try {
                runSteps(device)
            } catch (failure: Throwable) {
                Log.w(Anchors.LOG_TAG, "pads journey: the pass failed (${failure.message}); undoing what it did")
                quietly { leave(device) }
                throw failure
            }
            demoReady = true
        }
    }

    fun runLoad(device: UiDevice) {
        withShortIdleWaits {
            try {
                runLoadSteps(device)
            } catch (failure: Throwable) {
                Log.w(Anchors.LOG_TAG, "pads journey: the load pass failed (${failure.message}); leaving through the demo")
                quietly { reopenDemo(device) }
                throw failure
            }
        }
    }

    /**
     * Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after an
     * install imports eight loops before it shows) and returns to the Timeline. Not part of a measurement. A
     * measurement build that shows no card has not read the launch's extra and fails here; a build without the
     * developer control (the release baseline, which builds no load project) answers false and the phase is skipped.
     */
    fun awaitLoadProject(device: UiDevice): Boolean = withShortIdleWaits {
        backToTimeline(device)
        device.tapFor(Anchors.NAV_PROJECTS, By.res(Anchors.PROJECTS_ROOT))
        val found = findCard(device, LOAD_CARD)
        if (!found && device.hasObject(By.res(Anchors.DEVTOOLS_WRITE_HEALTH))) {
            throw AssertionError("the load project's card '$LOAD_CARD' did not appear within $LOAD_CARD_TIMEOUT_MS ms: this measurement build did not build the project from the extra tembra.pads.load=1")
        }
        device.tapFor(Anchors.NAV_TIMELINE, By.res(Anchors.TIMELINE_ROOT))
        found
    }

    /**
     * After the load phase's section: its strokes undone (the history began when the load project opened), stopped, and
     * the demo the open project again, as the journeys that follow expect.
     */
    fun reopenDemo(device: UiDevice): Unit = withShortIdleWaits {
        backToTimeline(device)
        pauseIfPlaying(device)
        undoAll(device, Anchors.TIMELINE_UNDO)
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
    }

    // --- The phases ---------------------------------------------------------------------------------------------------

    private fun runSteps(device: UiDevice) {
        // 1. Projects, the demo, Pads: no drum track yet.
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
        device.tapFor(Anchors.NAV_PADS, By.res(Anchors.PADS_ROOT))
        device.anchor(Anchors.PADS_ADD_DRUM_TRACK)
        // 2. "Add drum track": the sequencer opens on its pattern.
        device.tapFor(Anchors.PADS_ADD_DRUM_TRACK, By.res(Anchors.PADS_STEPS))
        val grid = device.hasObject(By.res(FORM_GRID))
        // 3. Eight of the kick's steps, stopped.
        showSound(device, KICK, grid)
        for (step in KICK_STEPS) device.tapAtRest(Anchors.padsStep(KICK, step))
        // 4. The closed hat's pad, then its row painted in one stroke from the first step to the last.
        device.tapAtRest(Anchors.padsSound(CLOSED_HAT))
        showSound(device, CLOSED_HAT, grid)
        paintRow(device, CLOSED_HAT)
        // 5. Play, and eight passes of the one-bar repeat.
        turnPlay(device, playing = true)
        SystemClock.sleep(PASSES * barMillis(device))
        // 6. While it plays: four hits added and removed again.
        repeat(2) { for (step in EDIT_STEPS) device.tapAtRest(Anchors.padsStep(KICK.takeIf { grid } ?: CLOSED_HAT, step)) }
        // 7. Each of the four kits, the first one last.
        for (kit in KITS) {
            device.tapFor(Anchors.PADS_KIT, By.res(Anchors.padsKitEntry(kit)))
            device.tapFor(Anchors.padsKitEntry(kit), By.res(Anchors.padsKitEntry(kit)), gone = true)
        }
        // 8. Level: three hits change level; Steps again.
        device.tapAtRest(Anchors.PADS_MODE_LEVEL)
        for (step in LEVEL_STEPS) device.tapAtRest(Anchors.padsStep(CLOSED_HAT, step))
        device.tapAtRest(Anchors.PADS_MODE_STEPS)
        // 9. Swing 50 % and back to 0.
        withControl(device, SWING_ID, Anchors.PADS_SWING) { swing50AndBack(device) }
        // 10. "2 bars", then the second bar's chip and the first's.
        withControl(device, LENGTH_ID, Anchors.PADS_LENGTH) {
            device.tapFor(Anchors.PADS_LENGTH, By.res(Anchors.padsLengthEntry(2)))
            device.tapFor(Anchors.padsLengthEntry(2), By.res(Anchors.padsLengthEntry(2)), gone = true)
        }
        device.tapAtRest(Anchors.padsBar(1))
        device.tapAtRest(Anchors.padsBar(0))
        // 11. A beat.
        withControl(device, BEATS_ID, Anchors.PADS_BEATS) {
            device.tapFor(Anchors.PADS_BEATS, By.res(Anchors.padsBeat(BEAT)))
            device.tapFor(Anchors.padsBeat(BEAT), By.res(Anchors.padsBeat(BEAT)), gone = true)
        }
        // 12. Loop off and on: the switch stands in the row of every window.
        repeat(2) { device.tapAtRest(Anchors.PADS_LOOP) }
        // 13. The Timeline while it plays; the clip's handle; a copy, opened with a double tap.
        device.tapFor(Anchors.NAV_TIMELINE, By.res(Anchors.TIMELINE_ROOT))
        onTimeline(device)
        // 14. Pause; where the grid form shows, one turn across the forms and back; undo everything; the Timeline.
        pauseIfPlaying(device)
        if (grid) turnAcrossTheForms(device)
        undoAll(device, Anchors.PADS_UNDO)
        backToTimeline(device)
    }

    private fun runLoadSteps(device: UiDevice) {
        openFromLibrary(device, LOAD_CARD)
        device.tapFor(Anchors.NAV_PADS, By.res(Anchors.PADS_STEPS))
        val grid = device.hasObject(By.res(FORM_GRID))
        showSound(device, KICK, grid)
        device.tapIfPresent(Anchors.TRANSPORT_SKIP_START)
        turnPlay(device, playing = true)
        val until = SystemClock.uptimeMillis() + LOAD_MILLIS
        while (SystemClock.uptimeMillis() < until) {
            val stroke = SystemClock.uptimeMillis()
            paintRow(device, KICK)
            SystemClock.sleep((LOAD_STROKE_MILLIS - (SystemClock.uptimeMillis() - stroke)).coerceAtLeast(0L))
        }
        device.waitForIdle()
        pauseIfPlaying(device)
    }

    // --- Before a first pass, after a failed one -----------------------------------------------------------------------

    /**
     * The demo as [runSteps] needs it: the Timeline in front, the demo open and stopped, and no drum track on it. A drum
     * track that a pass cut short left behind (a killed instrumentation, a profile collection stopped half-way: the
     * undo of a failed pass cannot run then) is removed from the Timeline through its menu's "Delete", as a user would,
     * the same repair the iOS journey makes; [runSteps] then opens the demo from its card again, which starts the undo
     * history anew. Pads must then show its empty state.
     */
    private fun prepareDemo(device: UiDevice) {
        backToTimeline(device)
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
        pauseIfPlaying(device)
        removeDrumTracks(device)
        device.tapFor(Anchors.NAV_PADS, By.res(Anchors.PADS_ROOT))
        check(device.wait(Until.hasObject(By.res(Anchors.PADS_ADD_DRUM_TRACK)), CARD_TIMEOUT_MS)) {
            "Pads does not show its empty state on the demo after its drum tracks were removed"
        }
        backToTimeline(device)
    }

    /**
     * Every drum track of the open project removed through its header's menu and the dialog's confirmation; the drum
     * tracks are the ones whose header carries a Pads button. A drum track is added at the end of the list, which on a
     * phone lies below the screen: the list is swiped to its end first, from its middle upwards (a lane takes horizontal
     * drags only, a clip moves only after a long press; the overview strip, whose vertical drag zooms, is never
     * touched), and only a header that lies on screen above the strip is used. With none this is a look at the headers.
     */
    private fun removeDrumTracks(device: UiDevice) {
        repeat(MAX_DRUM_TRACKS) {
            if (!device.hasObject(By.res(Anchors.TIMELINE_TRACKS))) return
            repeat(LIST_SWIPES) { swipeTrackListUp(device) }
            val index = (0 until MAX_TRACKS).firstOrNull { onScreenInTrackList(device, Anchors.timelinePadsButton(it)) } ?: return
            Log.w(Anchors.LOG_TAG, "pads journey: removing the drum track an earlier pass left at $index")
            device.tapFor("$TRACK_MENU_PREFIX$index", By.res(TRACK_MENU_DELETE))
            device.tapFor(TRACK_MENU_DELETE, By.res(DELETE_CONFIRM))
            device.tapFor(DELETE_CONFIRM, By.res(DELETE_CONFIRM), gone = true)
        }
    }

    /** After a pass that failed: stopped, every step it made undone (its history began when it opened the demo). */
    private fun leave(device: UiDevice) {
        backToTimeline(device)
        pauseIfPlaying(device)
        undoAll(device, Anchors.TIMELINE_UNDO)
        device.tapIfPresent(Anchors.TRANSPORT_SKIP_START)
    }

    /**
     * The Timeline in front and nothing over it: an open menu, sheet or picker is left with Back, another destination
     * through the navigation's Timeline item.
     */
    private fun backToTimeline(device: UiDevice) {
        repeat(MAX_BACKS) {
            when {
                device.hasObject(By.res(POPUP)) -> device.pressBack()
                device.hasObject(By.res(Anchors.TIMELINE_ROOT)) -> return
                device.hasObject(By.res(Anchors.NAV_TIMELINE)) -> device.tapAtRest(Anchors.NAV_TIMELINE)
                else -> device.pressBack()
            }
            device.settle()
        }
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    /**
     * The anchor [tag] on screen in the Timeline's track list, above the overview strip: the list is swiped up until it
     * is. The drum track a pass adds is the list's last, below the screen on a phone.
     */
    private fun revealInTrackList(device: UiDevice, tag: String) {
        repeat(LIST_SWIPES) {
            if (onScreenInTrackList(device, tag)) return
            swipeTrackListUp(device)
        }
    }

    /** Whether [tag] lies whole in the track list's part of the screen, above the overview strip that covers its end. */
    private fun onScreenInTrackList(device: UiDevice, tag: String): Boolean {
        val list = device.findObject(By.res(Anchors.TIMELINE_TRACKS))?.visibleBounds ?: return false
        val bottom = minOf(list.bottom, device.findObject(By.res(Anchors.TIMELINE_OVERVIEW))?.visibleBounds?.top ?: list.bottom)
        val bounds = device.findObject(By.res(tag))?.visibleBounds ?: return false
        return !bounds.isEmpty && bounds.top >= list.top && bounds.bottom <= bottom
    }

    /**
     * One swipe up through the middle of the track list: a lane takes horizontal drags only and a clip moves only after
     * a long press, so the list scrolls; the overview strip, whose vertical drag zooms, is never touched.
     */
    private fun swipeTrackListUp(device: UiDevice) {
        val list = device.findObject(By.res(Anchors.TIMELINE_TRACKS))?.visibleBounds ?: return
        device.swipe(list.centerX(), list.centerY(), list.centerX(), list.top + list.height() / 8, LIST_SWIPE_STEPS)
        device.settle()
    }

    // --- Steps --------------------------------------------------------------------------------------------------------

    /** Projects, the card [card], the Timeline with its overviews built. An open starts the project's undo history anew. */
    private fun openFromLibrary(device: UiDevice, card: String) {
        device.tapFor(Anchors.NAV_PROJECTS, By.res(Anchors.PROJECTS_ROOT))
        device.showProjectCard(card)
        device.tapFor(card, By.res(Anchors.PROJECTS_ROOT), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
        check(device.wait(Until.hasObject(By.res(Anchors.TIMELINE_READY_MARKER)), READY_TIMEOUT_MS)) {
            "the timeline's overviews were not ready within $READY_TIMEOUT_MS ms"
        }
    }

    /**
     * The steps of [sound] on show: the grid form shows every sound's row; the focus form shows the selected sound's, so
     * its pad is tapped unless its steps already show (a tap on a pad also plays it).
     */
    private fun showSound(device: UiDevice, sound: String, grid: Boolean) {
        if (grid || device.hasObject(By.res(Anchors.padsStep(sound, 0)))) return
        device.tapFor(Anchors.padsSound(sound), By.res(Anchors.padsStep(sound, 0)))
    }

    /**
     * One stroke through the centre of each of [sound]'s steps of the bar on show, in order: a paint (spec FR-038) that
     * turns every step it crosses to what the first one became, whatever the form lays the steps out as (one line, two
     * or four rows). The finger rests at the last step before it lifts, so nothing flings.
     */
    private fun paintRow(device: UiDevice, sound: String) {
        val centres = (0 until STEPS_PER_BAR).map { step ->
            val bounds = device.anchor(Anchors.padsStep(sound, step)).visibleBounds
            Point(bounds.centerX(), bounds.centerY())
        }
        device.swipe((centres + centres.last()).toTypedArray(), PAINT_SEGMENT_STEPS)
        device.waitForIdle()
    }

    /**
     * The control [tag]: in the controls row where the window has the room for it, or in the sheet its overflow entry
     * (`pads.overflow.<id>`) opens, which is closed again after [use].
     */
    private fun withControl(device: UiDevice, id: String, tag: String, use: () -> Unit) {
        if (device.wait(Until.hasObject(By.res(CONTROL_PREFIX + id)), SHORT_WAIT_MS)) {
            use()
            return
        }
        device.tapFor(Anchors.PADS_OVERFLOW, By.res(OVERFLOW_ENTRY_PREFIX + id))
        device.tapFor(OVERFLOW_ENTRY_PREFIX + id, By.res(tag))
        use()
        closeOverflowSheet(device)
    }

    /**
     * The overflow sheet closed with Back, pressed again while the sheet still stands: a menu that [withControl]'s use
     * closed keeps its pop-up window a moment after its entries leave the tree, and a Back in that moment closes the
     * pop-up, not the sheet (the Pixel 6 Pro's round of 2026-12-22: the beats menu's window went 50 ms after the Back,
     * the sheet stayed and hid `pads.loop`). Back is pressed only while the sheet stands, so it never leaves Pads.
     */
    private fun closeOverflowSheet(device: UiDevice) {
        repeat(SHEET_BACKS) {
            device.pressBack()
            if (device.wait(Until.gone(By.res(OVERFLOW_SHEET)), SHEET_TIMEOUT_MS)) return
        }
        throw AssertionError("the overflow sheet '$OVERFLOW_SHEET' still stood after $SHEET_BACKS presses of Back")
    }

    /**
     * The swing's stepper dragged 50 % to the right (2 dp a percent) and back again, each a one-second drag that rests
     * before it lifts: two undo steps.
     */
    private fun swing50AndBack(device: UiDevice) {
        val field = device.anchorAtRest(Anchors.PADS_SWING).visibleBounds
        val reach = device.px(SWING_DRAG_DP)
        val y = field.centerY()
        val from = field.centerX() - reach / 2
        val to = from + reach
        device.swipe(arrayOf(Point(from, y), Point(to, y), Point(to, y)), DRAG_STEPS / 2)
        device.settle()
        device.swipe(arrayOf(Point(to, y), Point(from, y), Point(from, y)), DRAG_STEPS / 2)
        device.settle()
    }

    /**
     * Step 13 on the Timeline, the project still playing: the first pattern clip selected, its handle dragged two bars
     * to the left and back (the bar's width read from the clip's own: its description names its length in bars), the
     * clip duplicated through the overflow, and the copy, or the first clip where the copy lies off screen, opened with
     * a double tap, which shows Pads again.
     */
    private fun onTimeline(device: UiDevice) {
        revealInTrackList(device, Anchors.TIMELINE_PATTERN_CLIP_FIRST)
        val clip = device.anchorAtRest(Anchors.TIMELINE_PATTERN_CLIP_FIRST)
        val bars = BARS_IN_DESCRIPTION.find(clip.contentDescription.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        clip.click()
        device.waitForIdle()
        val handle = device.wait(Until.findObject(By.res(Anchors.TIMELINE_PATTERN_HANDLE)), SHORT_WAIT_MS)
        if (handle != null && bars != null && bars > 2) {
            val barWidth = clip.visibleBounds.width() / bars
            val start = handle.visibleBounds
            val x = start.centerX()
            val y = start.centerY()
            device.swipe(arrayOf(Point(x, y), Point(x - 2 * barWidth, y), Point(x - 2 * barWidth, y)), DRAG_STEPS / 2)
            device.settle()
            val back = device.anchorAtRest(Anchors.TIMELINE_PATTERN_HANDLE).visibleBounds
            device.swipe(arrayOf(Point(back.centerX(), y), Point(back.centerX() + 2 * barWidth, y), Point(back.centerX() + 2 * barWidth, y)), DRAG_STEPS / 2)
            device.settle()
        } else {
            Log.w(Anchors.LOG_TAG, "pads journey: the pattern clip's handle is not on show (bars=$bars): its drag is left out of this pass")
        }
        device.tapFor(Anchors.TIMELINE_OVERFLOW_BUTTON, By.res(Anchors.TIMELINE_OVERFLOW_DUPLICATE))
        device.tapFor(Anchors.TIMELINE_OVERFLOW_DUPLICATE, By.res(Anchors.TIMELINE_OVERFLOW_DUPLICATE), gone = true)
        val copy = device.wait(Until.findObject(By.res(Anchors.timelinePatternClip(1))), SHORT_WAIT_MS)
            ?: device.anchorAtRest(Anchors.TIMELINE_PATTERN_CLIP_FIRST).also {
                Log.w(Anchors.LOG_TAG, "pads journey: the copy lies off screen; the first clip is opened instead")
            }
        val at = copy.visibleBounds
        doubleTap(at.centerX().toFloat(), at.centerY().toFloat())
        device.anchor(Anchors.PADS_STEPS)
    }

    /** The device turned once and back: the grid form gives way to the form the other orientation shows, then returns. */
    private fun turnAcrossTheForms(device: UiDevice) {
        val natural = device.isNaturalOrientation
        try {
            if (natural) device.setOrientationLeft() else device.setOrientationNatural()
            device.settle()
            device.anchor(Anchors.PADS_ROOT)
        } finally {
            if (natural) device.setOrientationNatural() else device.setOrientationLeft()
            device.unfreezeRotation()
            device.settle()
        }
    }

    /** Undo on [undoTag]'s toolbar until the button disables. */
    private fun undoAll(device: UiDevice, undoTag: String) {
        repeat(MAX_UNDO_STEPS) {
            var undo: UiObject2 = device.findObject(By.res(undoTag)) ?: return
            if (!undo.isEnabled) {
                // Looked at once more after a rest, so that a button read between a step and its frame does not end the loop early.
                SystemClock.sleep(SETTLE_MS)
                undo = device.findObject(By.res(undoTag)) ?: return
                if (!undo.isEnabled) return
            }
            undo.click()
            SystemClock.sleep(UNDO_GAP_MS)
        }
    }

    private fun pauseIfPlaying(device: UiDevice) {
        device.anchorAtRest(Anchors.TRANSPORT_PLAY)
        if (device.hasObject(By.res(PAUSE_GLYPH))) turnPlay(device, playing = false)
    }

    /** A tap on the play button and the wait for its glyph to say what the tap was for (see `EffectsJourney.turnPlay`). */
    private fun turnPlay(device: UiDevice, playing: Boolean) {
        device.tapFor(Anchors.TRANSPORT_PLAY, By.res(PAUSE_GLYPH), gone = !playing)
    }

    /** One bar at the tempo the toolbar shows (`pads.toolbar.tempo`, "124 BPM"), in 4/4; the demo's 124 when unread. */
    private fun barMillis(device: UiDevice): Long {
        val text = device.labelOf(Anchors.PADS_TEMPO)
        val bpm = text?.let { NUMBER.find(it)?.value?.toIntOrNull() }?.takeIf { it in MIN_BPM..MAX_BPM } ?: DEMO_BPM
        return BEATS_PER_BAR * MILLIS_PER_MINUTE / bpm
    }

    /** Waits for the card [card], scrolling the library to it when it is off screen; false when there is none. */
    private fun findCard(device: UiDevice, card: String): Boolean {
        val target = By.res(card)
        val deadline = System.currentTimeMillis() + LOAD_CARD_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (device.wait(Until.hasObject(target), SHORT_WAIT_MS)) return true
            val grid = device.findObject(By.res(Anchors.PROJECTS_GRID)) ?: continue
            if (grid.scrollUntil(Direction.DOWN, Until.findObject(target)) != null) return true
            if (grid.scrollUntil(Direction.UP, Until.findObject(target)) != null) return true
        }
        return false
    }

    /** Two taps within Compose's double-tap timeout, injected directly (two `UiObject2.click` calls come too far apart). */
    private fun doubleTap(x: Float, y: Float) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        repeat(2) { tap ->
            if (tap > 0) SystemClock.sleep(DOUBLE_TAP_GAP_MS)
            val down = SystemClock.uptimeMillis()
            inject(automation, down, down, MotionEvent.ACTION_DOWN, x, y)
            inject(automation, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y)
        }
    }

    private fun inject(automation: android.app.UiAutomation, down: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            check(automation.injectInputEvent(event, true)) { "the touch event was not injected" }
        } finally {
            event.recycle()
        }
    }

    private fun UiDevice.settle() {
        waitForIdle()
        SystemClock.sleep(SETTLE_MS)
    }

    private fun UiDevice.px(dp: Float): Int =
        (dp * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density).toInt()

    /** A way out after a failure must not hide the failure: whatever it throws is dropped, the pass's own error is rethrown. */
    private inline fun quietly(leave: () -> Unit) {
        try {
            leave()
        } catch (_: Throwable) {
            // The next pass prepares for itself.
        }
    }

    private companion object {
        const val READY_TIMEOUT_MS = 10_000L
        const val CARD_TIMEOUT_MS = 3_000L
        const val SHORT_WAIT_MS = 500L
        const val SHEET_TIMEOUT_MS = 2_000L
        /** Presses of Back that [closeOverflowSheet] makes at most: one, and two more when one was spent on a closing menu. */
        const val SHEET_BACKS = 3
        /** The first launch with the extra imports eight loops before the card shows. */
        const val LOAD_CARD_TIMEOUT_MS = 30_000L
        const val LOAD_MILLIS = 30_000L
        /** A stroke on the kick's row every two seconds: on, off, on… */
        const val LOAD_STROKE_MILLIS = 2_000L

        /** `PadsLoadProject.ID`'s card. */
        const val LOAD_CARD = "projects.card.padsLoad"

        const val KICK = "kick"
        const val CLOSED_HAT = "closedHat"
        val KICK_STEPS = listOf(0, 2, 4, 6, 8, 10, 12, 14)
        /** The hits added and removed while it plays: off-beats of the kick in the grid form, of the full hat row otherwise. */
        val EDIT_STEPS = listOf(1, 5, 9, 13)
        val LEVEL_STEPS = listOf(0, 4, 8)
        /** Each kit once, the one the drum track starts with last, so the pass leaves the kit as it found it. */
        val KITS = listOf("vintage", "electro", "lofi", "studio")
        const val BEAT = 0
        const val STEPS_PER_BAR = 16
        const val PASSES = 8

        const val SWING_ID = "swing"
        const val LENGTH_ID = "length"
        const val BEATS_ID = "beats"
        /** 2 dp a percent (`SwingStepper`): 50 %. */
        const val SWING_DRAG_DP = 100f

        /** Each segment of a paint: ten move events, 5 ms apart, through each step. */
        const val PAINT_SEGMENT_STEPS = 10
        /** Move events of a one-second drag, 5 ms apart. */
        const val DRAG_STEPS = 200
        const val SETTLE_MS = 300L
        const val MAX_UNDO_STEPS = 80
        const val UNDO_GAP_MS = 150L
        const val MAX_BACKS = 6
        const val DOUBLE_TAP_GAP_MS = 50L

        const val DEMO_BPM = 124
        const val MIN_BPM = 20
        const val MAX_BPM = 400
        const val BEATS_PER_BAR = 4L
        const val MILLIS_PER_MINUTE = 60_000L
        val NUMBER = Regex("""\d+""")
        val BARS_IN_DESCRIPTION = Regex("""(\d+) bars""")

        /** The grid form's root (`PadsTestTags.FORM_GRID`). */
        const val FORM_GRID = "pads.form.grid"
        /** A control's place in the controls row (`PadsTestTags.control`) and its overflow entry (`PadsTestTags.overflowEntry`). */
        const val CONTROL_PREFIX = "pads.control."
        const val OVERFLOW_ENTRY_PREFIX = "pads.overflow."
        const val OVERFLOW_SHEET = "pads.overflowSheet"

        /** A track header's menu button (`TimelineTestTags.trackMenu`), its "Delete" and the dialog's confirmation. */
        const val TRACK_MENU_PREFIX = "timeline.track.menu."
        const val TRACK_MENU_DELETE = "timeline.track.menu.delete"
        const val DELETE_CONFIRM = "dialog.deleteTrack.confirm"
        const val MAX_TRACKS = 12
        const val LIST_SWIPES = 3
        const val LIST_SWIPE_STEPS = 10
        const val MAX_DRUM_TRACKS = 4
        const val PAUSE_GLYPH = "${Anchors.TRANSPORT_PLAY}.icon.PauseFilled"

        /** A row of an open menu, picker or sheet on Pads or the Timeline. */
        val POPUP: java.util.regex.Pattern = java.util.regex.Pattern.compile(
            """pads\.(overflow|overflowSheet|kitMenu|lengthMenu|beatsMenu|pickerMenu|soundSheet)(\..+)?|timeline\.toolbar\.overflow\.(editPattern|duplicate|mixer|monitor)""",
        )
    }
}
