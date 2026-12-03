package audio.tembra.perf.journeys

import android.graphics.Point
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import audio.tembra.perf.journeys.Anchors.anchor
import audio.tembra.perf.journeys.Anchors.anchorAtRest
import audio.tembra.perf.journeys.Anchors.showProjectCard
import audio.tembra.perf.journeys.Anchors.tap
import audio.tembra.perf.journeys.Anchors.tapAtRest
import audio.tembra.perf.journeys.Anchors.tapFor
import audio.tembra.perf.journeys.Anchors.tapIfPresent
import audio.tembra.perf.journeys.Anchors.tapToTurn
import java.util.regex.Pattern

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
 * carried the extra `tembra.effects.load=1`) from its card, play, open the first track's effects, open its equaliser,
 * pause, skip to the start and play again (the loops are 31 s long, and a seek while playing would be counted as
 * starvation), drag the second node out and back for thirty seconds, pause. The drags return the node to where it
 * stood, so the document holds the same values after every iteration; [reopenDemo] then puts the demo back as the
 * open project, outside the phase's trace.
 *
 * **Repeatable.** A pass that dies half-way leaves effects on the demo, and the pipeline's retry does not reinstall
 * (the round of 2026-11-25 failed its second attempt on exactly that). So each phase first puts things as it needs
 * them ([prepareDemo], [prepareLoad]): once per journey instance, which in a round is the unmeasured warm-up pass,
 * and again after a pass that failed; and a pass that fails leaves through [leaveDemo] or [leaveLoad] before it
 * rethrows, so the next one starts where a good one ends.
 *
 * **Taps wait for rest.** On a compact window one card is open at a time, so each added card is the open one; the
 * journey waits for the card's plot before it touches the card. The rack stands in a screen that scrolls (the track
 * settings, the master's screen; the track list around the inline row on an expanded window), and UiAutomator finds
 * no node that is out of sight, so every control of a rack is reached through [reach], which scrolls its host until
 * the control shows. Every tap that follows something moving (a sheet, a menu, a screen, a card, a scroll) waits for
 * its control to stand still and, where the tap has a visible result, checks it (`Anchors.tapFor`, `tapToTurn`): see
 * the note in `Anchors` on what the Pixel 6 Pro showed. The playhead and, with a compressor open, its meter keep the
 * UI from reading idle, hence the short idle waits.
 */
class EffectsJourney {
    /** Whether the demo is known to stand as [runSteps] needs it: after a pass of this instance that ended well. */
    private var demoReady = false

    /** The same for the load project and [runLoadSteps]. */
    private var loadReady = false

    fun run(device: UiDevice) {
        withShortIdleWaits {
            if (!demoReady) prepareDemo(device)
            demoReady = false
            try {
                runSteps(device)
            } catch (failure: Throwable) {
                Log.w(Anchors.LOG_TAG, "effects journey: the pass failed (${failure.message}); leaving the demo as a pass finds it")
                quietly { leaveDemo(device) }
                throw failure
            }
            demoReady = true
        }
    }

    fun runLoad(device: UiDevice) {
        withShortIdleWaits {
            if (!loadReady) prepareLoad(device)
            loadReady = false
            try {
                runLoadSteps(device)
            } catch (failure: Throwable) {
                Log.w(Anchors.LOG_TAG, "effects journey: the load pass failed (${failure.message}); leaving through the demo")
                quietly { leaveLoad(device) }
                throw failure
            }
            loadReady = true
        }
    }

    /**
     * Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after an
     * install imports its eight loops) and returns to the Timeline, where every journey starts. Not part of a
     * measurement: the benchmark calls it before each iteration of the load phase. A measurement build that shows no
     * card has not read the launch's extra and fails here; a build without the developer control (the release
     * baseline, which builds no load project) answers false and the phase is skipped.
     */
    fun awaitLoadProject(device: UiDevice): Boolean = withShortIdleWaits {
        backToTimeline(device)
        openLibrary(device)
        val found = findLoadCard(device)
        if (!found && device.hasObject(By.res(Anchors.DEVTOOLS_WRITE_HEALTH))) {
            throw AssertionError("the load project's card '${Anchors.PROJECTS_CARD_EFFECTS_LOAD}' did not appear within $LOAD_CARD_TIMEOUT_MS ms: this measurement build did not build the project from the extra tembra.effects.load=1")
        }
        device.tapFor(Anchors.NAV_TIMELINE, By.res(Anchors.TIMELINE_ROOT))
        found
    }

    /**
     * The demo as the open project again, as every journey before this one left it: the app reopens the last project
     * at launch, and the journeys after this one start on the demo. Called after the load phase's trace section.
     */
    fun reopenDemo(device: UiDevice): Unit = withShortIdleWaits {
        backToTimeline(device)
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
    }

    // --- The phases ---------------------------------------------------------------------------------------------------

    private fun runSteps(device: UiDevice) {
        // 1. Projects, the demo, play.
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
        playFromStart(device)
        // 2. The first track's "…" → "Effects".
        openTrackEffects(device)

        // 3. A Distortion: Drive up and back, Clip, then Tube. Both turns start on the knob, which stays where it is: a
        // drag begun where the first one ended would start above the dial, on the chips, and scroll the screen (seen
        // on the iOS simulator, 2026-11-23).
        addEffect(device, DISTORTION, place = 0)
        val knob = device.atRest(Anchors.effectsKnob(0, DRIVE)).visibleBounds
        val turn = device.px(KNOB_TURN_DP)
        device.swipe(knob.centerX(), knob.centerY(), knob.centerX(), knob.centerY() - turn, DRAG_STEPS)
        device.waitForIdle()
        device.swipe(knob.centerX(), knob.centerY(), knob.centerX(), knob.centerY() + turn, DRAG_STEPS)
        device.waitForIdle()
        device.reach(Anchors.effectsChip(0, CLIP))
        device.tapToTurn(Anchors.effectsChip(0, CLIP)) { it.isSelected }
        device.tapToTurn(Anchors.effectsChip(0, TUBE)) { it.isSelected }

        keepPlaying(device)
        // 4. A Parametric EQ: its third node round a loop for two seconds, one gesture that ends where it began.
        addEffect(device, EQ, place = 1)
        val node = device.atRest(Anchors.effectsHandle(1, THIRD_NODE)).visibleBounds
        val side = device.px(LOOP_SIDE_DP)
        val x = node.centerX()
        val y = node.centerY()
        device.swipe(arrayOf(Point(x, y), Point(x + side, y), Point(x + side, y - side), Point(x, y - side), Point(x, y)), DRAG_STEPS / 2)
        device.waitForIdle()

        // 5. A Compressor: its threshold handle left and back.
        addEffect(device, COMPRESSOR, place = 2)
        dragHandleAndBack(device, place = 2, handle = THRESHOLD, share = -THRESHOLD_SHARE)

        keepPlaying(device)
        // 6. A Reverb: the ring's end out and back.
        addEffect(device, REVERB, place = 3)
        dragHandleAndBack(device, place = 3, handle = DECAY, share = DECAY_SHARE)

        // 7. A Delay: its first echo across three note values and back; then the Delay up and down again.
        addEffect(device, DELAY, place = 4)
        dragHandleAndBack(device, place = 4, handle = TIME, share = -THREE_NOTES_SHARE)
        chooseInCardMenu(device, place = 4, entry = MOVE_UP)
        chooseInCardMenu(device, place = 3, entry = MOVE_DOWN)

        keepPlaying(device)
        // 8. Each effect off and on; the rack off and on.
        for (place in 0 until TRACK_EFFECTS) {
            device.reach(Anchors.effectsCardOn(place), below = false)
            device.tapToTurn(Anchors.effectsCardOn(place)) { it.isChecked }
            device.tapToTurn(Anchors.effectsCardOn(place)) { it.isChecked }
        }
        device.reach(Anchors.EFFECTS_RACK_ON, below = false)
        device.tapToTurn(Anchors.EFFECTS_RACK_ON) { it.isChecked }
        device.tapToTurn(Anchors.EFFECTS_RACK_ON) { it.isChecked }

        // 9. Back; the mixer; "FX" on the master strip; a Compressor; Back; the mixer closed. The "FX" button stands
        // in the toggles' row, which every form of the sheet shows, the half sheet a phone opens included: the sheet's
        // height is left alone (the mixer's journey raises it for the pan knob only).
        closeTrackEffects(device)
        toggleMixer(device, open = true)
        openMasterEffects(device)
        addEffect(device, COMPRESSOR, place = 0)
        closeMasterEffects(device)
        closeMixerIfOpen(device)

        // 10. Undo until nothing is left; pause; skip to start.
        undoAll(device)
        pauseIfPlaying(device)
        device.tap(Anchors.TRANSPORT_SKIP_START)
    }

    private fun runLoadSteps(device: UiDevice) {
        openFromLibrary(device, Anchors.PROJECTS_CARD_EFFECTS_LOAD)
        playFromStart(device)
        openTrackEffects(device)
        // The first track's rack is an equaliser, a compressor and a reverb; a compact window shows them collapsed.
        openFirstCard(device)
        // The loops are 31 s long: from the start again, so that all eight sound for the whole of the drag. Paused for
        // it: a seek while the project plays leaves every clip dry for the callbacks its reader needs to arrive at the
        // new place (feature 009's seek), and the starvation counter, which this phase exists to read at zero (SC-005),
        // counts each of them: 8 to 48 a pass on the Pixel 6 Pro (2026-11-29), all within a second of that seek and
        // none in the thirty seconds after it. A seek while stopped is primed before Play is answered. The plot is
        // measured and the node brought on show before that Play, so the drag begins with the sound.
        turnPlay(device, playing = false)
        device.tap(Anchors.TRANSPORT_SKIP_START)
        val tag = Anchors.effectsHandle(0, SECOND_NODE)
        val reachX = (device.atRest(Anchors.effectsPlot(0)).visibleBounds.width() * LOAD_SHARE).toInt()
        device.reach(tag)
        turnPlay(device, playing = true)
        val until = System.currentTimeMillis() + LOAD_DRAG_MILLIS
        while (System.currentTimeMillis() < until) {
            // The node is found again each time: it ends a pair of drags where it began, give or take what its limit held.
            val node = device.reach(tag).visibleBounds
            device.swipe(node.centerX(), node.centerY(), node.centerX() + reachX, node.centerY(), DRAG_STEPS / 2)
            device.swipe(node.centerX() + reachX, node.centerY(), node.centerX(), node.centerY(), DRAG_STEPS / 2)
        }
        device.waitForIdle()
        pauseIfPlaying(device)
    }

    // --- Before a first pass, after a failed one -----------------------------------------------------------------------

    /**
     * The demo as [runSteps] needs it, whatever an earlier pass left behind: the Timeline in front, the demo open and
     * stopped, no effect on its first track and none on the master. Each effect found is removed through its card's
     * menu, as a user would. The steps then open the demo from its card again, and an open starts the undo history
     * anew, so these removals are not among what the pass undoes at its end. With nothing left behind this is ten
     * taps that change nothing.
     */
    private fun prepareDemo(device: UiDevice) {
        backToTimeline(device)
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
        pauseIfPlaying(device)
        openTrackEffects(device)
        removeEveryEffect(device)
        closeTrackEffects(device)
        toggleMixer(device, open = true)
        openMasterEffects(device)
        removeEveryEffect(device)
        closeMasterEffects(device)
        closeMixerIfOpen(device)
    }

    /**
     * After a pass of [runSteps] that failed: the Timeline in front, every step the pass made undone (its history
     * began when it opened the demo), stopped at the start. What this cannot do, [prepareDemo] does before the next pass.
     */
    private fun leaveDemo(device: UiDevice) {
        backToTimeline(device)
        undoAll(device)
        pauseIfPlaying(device)
        device.tapIfPresent(Anchors.TRANSPORT_SKIP_START)
    }

    /**
     * The load project as [runLoadSteps] needs it: the Timeline in front and stopped, and the first track's equaliser
     * at the preset the seeder gave it (`EffectsLoadProject`: the type's first after "Default"), which puts back a node
     * that a drag cut short left off its place.
     */
    private fun prepareLoad(device: UiDevice) {
        backToTimeline(device)
        openFromLibrary(device, Anchors.PROJECTS_CARD_EFFECTS_LOAD)
        pauseIfPlaying(device)
        openTrackEffects(device)
        device.reach(Anchors.effectsCardMenu(0), below = false)
        device.tapFor(Anchors.effectsCardMenu(0), By.res(Anchors.effectsCardMenuEntry(0, PRESETS)))
        device.tapFor(Anchors.effectsCardMenuEntry(0, PRESETS), By.res(Anchors.effectsCardPreset(0, LOAD_PRESET)))
        device.tapFor(Anchors.effectsCardPreset(0, LOAD_PRESET), By.res(Anchors.effectsCardPreset(0, LOAD_PRESET)), gone = true)
        device.settle()
        closeTrackEffects(device)
    }

    /** After a pass of [runLoadSteps] that failed: its drags undone, stopped, and the demo the open project again. */
    private fun leaveLoad(device: UiDevice) {
        backToTimeline(device)
        undoAll(device)
        pauseIfPlaying(device)
        openFromLibrary(device, Anchors.PROJECTS_CARD_DEMO)
    }

    /**
     * The Timeline in front and nothing over it, from wherever a pass stopped: an open menu or picker and a nested
     * screen (the track settings, the master's effects) are left with Back, another destination through the
     * navigation's Timeline item; then the inline settings row and the mixer sheet are closed.
     */
    private fun backToTimeline(device: UiDevice) {
        repeat(MAX_BACKS) {
            val covered = device.hasObject(By.res(POPUP_ROW)) || device.hasObject(By.res(Anchors.MASTER_EFFECTS_ROOT)) ||
                device.hasObject(By.res(Anchors.TRACK_SETTINGS_ROOT))
            when {
                covered -> device.pressBack()
                device.hasObject(By.res(Anchors.TIMELINE_ROOT)) -> {
                    if (device.hasObject(By.res(Anchors.TRACK_SETTINGS_INLINE))) closeTrackEffects(device)
                    closeMixerIfOpen(device)
                    return
                }
                device.hasObject(By.res(Anchors.NAV_TIMELINE)) -> device.tapAtRest(Anchors.NAV_TIMELINE)
                else -> device.pressBack()
            }
            device.settle()
        }
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    /** Every effect of the rack on show, removed through its card's menu; the next card takes the first place. */
    private fun removeEveryEffect(device: UiDevice) {
        repeat(MAX_EFFECTS) { removed ->
            if (!device.wait(Until.hasObject(By.res(Anchors.effectsCard(0))), SHORT_WAIT_MS)) {
                if (removed > 0) Log.i(Anchors.LOG_TAG, "effects journey: removed $removed effect(s) an earlier pass left on this rack")
                return
            }
            chooseInCardMenu(device, place = 0, entry = REMOVE, below = false)
        }
    }

    /**
     * Playback stops by itself at the end of the demo's last clip and returns to where the run began, and these steps
     * outlast the demo's 31 s: where the transport is on show and idle, Play starts the demo again from the start, so the
     * edits that follow still sound.
     */
    private fun keepPlaying(device: UiDevice) {
        if (device.hasObject(By.res(Anchors.TRANSPORT_PLAY)) && !device.hasObject(By.res(PAUSE_GLYPH))) turnPlay(device, playing = true)
    }

    private fun pauseIfPlaying(device: UiDevice) {
        device.anchorAtRest(Anchors.TRANSPORT_PLAY)
        if (device.hasObject(By.res(PAUSE_GLYPH))) turnPlay(device, playing = false)
    }

    /**
     * A tap on the play button and the wait for its glyph to say what the tap was for: the pause glyph on show while
     * the project plays, gone when it does not. The glyph, because the button's name ("Play", "Pause") is not on the
     * tagged node: UiAutomator reads an empty description there and the name on a child without a tag (the Pixel 6
     * Pro, 2026-11-30; a screen reader puts the two together), so a check of the tagged node's description never saw
     * the project play.
     */
    private fun turnPlay(device: UiDevice, playing: Boolean) {
        device.tapFor(Anchors.TRANSPORT_PLAY, By.res(PAUSE_GLYPH), gone = !playing)
    }

    // --- Steps --------------------------------------------------------------------------------------------------------

    /** Projects, the card [card], the Timeline with its overviews built. An open starts the project's undo history anew. */
    private fun openFromLibrary(device: UiDevice, card: String) {
        openLibrary(device)
        device.showProjectCard(card)
        device.tapFor(card, By.res(Anchors.PROJECTS_ROOT), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
        check(device.wait(Until.hasObject(By.res(Anchors.TIMELINE_READY_MARKER)), READY_TIMEOUT_MS)) {
            "the timeline's overviews were not ready within $READY_TIMEOUT_MS ms"
        }
    }

    /**
     * The navigation's Projects item → the library, confirmed, with one more tap when the library has not come. As a
     * rule this is a run's first touch, the one the input dispatcher refuses after a run that was killed with its
     * finger down (see `Anchors.tapFor`): a retry of the pipeline starts here.
     */
    private fun openLibrary(device: UiDevice) {
        device.tapFor(Anchors.NAV_PROJECTS, By.res(Anchors.PROJECTS_ROOT))
    }

    /** From the start: the playhead stays where the last iteration paused, and a start in the project's last seconds is refused. */
    private fun playFromStart(device: UiDevice) {
        device.tapAtRest(Anchors.TRANSPORT_SKIP_START)
        device.tap(Anchors.TRANSPORT_PLAY)
    }

    /** The first track's menu → "Effects": the track's settings at their rack, a screen or the inline row. */
    private fun openTrackEffects(device: UiDevice) {
        device.tapFor(Anchors.TIMELINE_TRACK_MENU_FIRST, By.res(Anchors.TIMELINE_TRACK_EFFECTS))
        device.tapFor(Anchors.TIMELINE_TRACK_EFFECTS, By.res(Anchors.EFFECTS_SECTION))
        device.settle()
    }

    /** Back from a track's rack: the settings screen's back button, or the inline row's collapse control, which scrolls with the row. */
    private fun closeTrackEffects(device: UiDevice) {
        device.reach(Anchors.TIMELINE_SETTINGS_CLOSE, below = false)
        device.tapFor(Anchors.TIMELINE_SETTINGS_CLOSE, By.res(Anchors.EFFECTS_SECTION), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    /**
     * "FX" on the master strip → the master's screen. The sheet has just slid up, or the Timeline has just come back
     * from a nested screen: the button is tapped once it stands still.
     */
    private fun openMasterEffects(device: UiDevice) {
        device.tapFor(Anchors.MIXER_MASTER_FX, By.res(Anchors.MASTER_EFFECTS_ROOT))
        device.anchor(Anchors.EFFECTS_SECTION)
        device.settle()
    }

    private fun closeMasterEffects(device: UiDevice) {
        device.tapFor(Anchors.MASTER_EFFECTS_CLOSE, By.res(Anchors.MASTER_EFFECTS_ROOT), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    /** "Add effect" → [type]; then the new card's plot at [place], which its host brings into view once the card has grown. */
    private fun addEffect(device: UiDevice, type: String, place: Int) {
        device.reach(Anchors.EFFECTS_ADD)
        device.tapFor(Anchors.EFFECTS_ADD, By.res(Anchors.effectsPicker(type)))
        device.tapFor(Anchors.effectsPicker(type), By.res(Anchors.effectsPicker(type)), gone = true)
        device.reach(Anchors.effectsPlot(place), timeoutMs = CARD_TIMEOUT_MS)
        device.settle()
    }

    /** The card's menu button at [place], then the row [entry] of the menu it opens; the rack then moves or closes a card. */
    private fun chooseInCardMenu(device: UiDevice, place: Int, entry: String, below: Boolean = true) {
        device.reach(Anchors.effectsCardMenu(place), below)
        device.tapFor(Anchors.effectsCardMenu(place), By.res(Anchors.effectsCardMenuEntry(place, entry)))
        device.tapFor(Anchors.effectsCardMenuEntry(place, entry), By.res(Anchors.effectsCardMenuEntry(place, entry)), gone = true)
        device.settle()
    }

    /** The first card open: a tap on its header where no plot shows yet. */
    private fun openFirstCard(device: UiDevice) {
        if (!device.wait(Until.hasObject(By.res(Anchors.effectsPlot(0))), SHORT_WAIT_MS)) {
            device.reach(Anchors.effectsCardHeader(0), below = false)
            device.tapFor(Anchors.effectsCardHeader(0), By.res(Anchors.effectsPlot(0)))
        }
        device.reach(Anchors.effectsPlot(0), timeoutMs = CARD_TIMEOUT_MS)
        device.settle()
    }

    /**
     * Drags the handle [handle] of the card at [place] sideways by [share] of its plot's width (negative to the left)
     * over half a second, then back to where it stood over another: two gestures, so two undo steps. The handle is
     * found again for the way back: one that rides its curve (the compressor's threshold on the knee) has moved up or
     * down as well, farther than its 44 dp box reaches (seen on the iOS simulator, 2026-11-23).
     */
    private fun dragHandleAndBack(device: UiDevice, place: Int, handle: String, share: Float) {
        val distance = (device.atRest(Anchors.effectsPlot(place)).visibleBounds.width() * share).toInt()
        val tag = Anchors.effectsHandle(place, handle)
        val at = device.atRest(tag).visibleBounds
        device.swipe(at.centerX(), at.centerY(), at.centerX() + distance, at.centerY(), DRAG_STEPS / 2)
        device.waitForIdle()
        val moved = device.atRest(tag).visibleBounds
        device.swipe(moved.centerX(), moved.centerY(), at.centerX(), moved.centerY(), DRAG_STEPS / 2)
        device.waitForIdle()
    }

    /**
     * The Mixer control, in the toolbar on a wide bar and in the overflow menu on a compact one, tapped at rest (the
     * Timeline may just have come back from a nested screen) until the sheet is [open] or gone.
     */
    private fun toggleMixer(device: UiDevice, open: Boolean) {
        val sheet = By.res(Anchors.MIXER_SHEET)
        if (device.hasObject(By.res(Anchors.TIMELINE_MIXER))) {
            device.tapFor(Anchors.TIMELINE_MIXER, sheet, gone = !open)
        } else {
            device.tapFor(Anchors.TIMELINE_OVERFLOW_BUTTON, By.res(Anchors.TIMELINE_OVERFLOW_MIXER))
            device.tapFor(Anchors.TIMELINE_OVERFLOW_MIXER, sheet, gone = !open)
        }
    }

    private fun closeMixerIfOpen(device: UiDevice) {
        if (device.wait(Until.hasObject(By.res(Anchors.MIXER_SHEET)), SHORT_WAIT_MS)) toggleMixer(device, open = false)
    }

    /**
     * Undo on the Timeline's toolbar until the button disables: six adds, the knob's two turns, two chips, the node's
     * loop, three handles there and back, two moves and twelve switches are thirty-one steps.
     */
    private fun undoAll(device: UiDevice) {
        repeat(MAX_UNDO_STEPS) {
            var undo: UiObject2 = device.findObject(By.res(Anchors.TIMELINE_UNDO)) ?: return
            if (!undo.isEnabled) {
                // Looked at once more after a rest, so that a button read between a step and its frame does not end the loop early.
                SystemClock.sleep(SETTLE_MS)
                undo = device.findObject(By.res(Anchors.TIMELINE_UNDO)) ?: return
                if (!undo.isEnabled) return
            }
            undo.click()
            // The button stays where it is; a step is applied before the next frame, so a short pause does where an
            // idle wait would spend its whole half second on a screen that plays.
            SystemClock.sleep(UNDO_GAP_MS)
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

    // --- Reaching a control -------------------------------------------------------------------------------------------

    /** [reach], then the control once it stands still: what a drag reads its start from. */
    private fun UiDevice.atRest(tag: String, below: Boolean = true): UiObject2 {
        reach(tag, below)
        return anchorAtRest(tag)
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
        const val UNDO_GAP_MS = 150L
        const val MAX_BACKS = 6
        /** A rack holds eight effects. */
        const val MAX_EFFECTS = 8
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
        /** The preset `EffectsLoadProject` gives its equalisers: the type's first after "Default". */
        const val LOAD_PRESET = 1
        /** The play button's glyph while the project plays (`PlayPauseButton`: `<tag>.icon.<glyph>`, `TembraIcon.PauseFilled`). */
        const val PAUSE_GLYPH = "${Anchors.TRANSPORT_PLAY}.icon.PauseFilled"

        /** A row of an open menu or picker: a track's menu, the effect picker, a card's menu or its presets list. */
        val POPUP_ROW: Pattern = Pattern.compile("""timeline\.track\.menu\.[a-zA-Z]+|effects\.picker\.[a-z]+|effects\.card\.menu\.\d+\.[a-zA-Z]+|effects\.card\.presets\.\d+\.\d+""")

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
        const val PRESETS = "presets"
        const val MOVE_UP = "moveUp"
        const val MOVE_DOWN = "moveDown"
        const val REMOVE = "remove"
    }
}
