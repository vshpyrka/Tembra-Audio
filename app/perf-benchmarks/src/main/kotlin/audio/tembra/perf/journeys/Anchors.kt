package audio.tembra.perf.journeys

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/**
 * The perf anchors as UiAutomator sees them: every `testTag` of `audio.tembra.ui.perf.PerfAnchors` is a view
 * resource id (the app root sets `testTagsAsResourceId`), so `By.res(tag)` finds it. The values mirror
 * `PerfAnchors` exactly; a tag that changes there changes here.
 */
object Anchors {
    const val START_ROOT = "screen.timeline"
    const val NAV_TUNER = "nav.item.tuner"
    const val NAV_METRONOME = "nav.item.metronome"
    const val TUNER_ROOT = "screen.tuner"
    const val TUNER_MODE_AUTO_LISTEN = "tuner.mode.autoListen"
    const val TUNER_MODE_BY_EAR = "tuner.mode.byEar"
    const val TUNER_NOTE_READOUT = "tuner.meter"
    const val METRONOME_ROOT = "screen.metronome"
    const val METRONOME_START_STOP = "metronome.play"
    const val METRONOME_TEMPO_UP = "metronome.dial.up"
    const val METRONOME_TEMPO_DOWN = "metronome.dial.down"
    const val METRONOME_TEMPO_READOUT = "metronome.tempoReadout"
    const val DEVTOOLS_WRITE_HEALTH = "devtools.writeHealth"

    // Feature 009 (contracts/perf-instrumentation.md).
    const val NAV_PROJECTS = "nav.item.projects"
    const val PROJECTS_ROOT = "screen.projects"
    const val PROJECTS_SEARCH = "projects.search"
    const val PROJECTS_CARD_DEMO = "projects.card.demo"
    const val NAV_TIMELINE = "nav.item.timeline"
    const val TIMELINE_ROOT = "screen.timeline"
    const val TIMELINE_ADD_TRACK = "timeline.toolbar.addTrack"
    const val TIMELINE_SPLIT = "timeline.toolbar.split"
    const val TIMELINE_UNDO = "timeline.toolbar.undo"
    const val TIMELINE_RULER = "timeline.ruler"
    const val TIMELINE_TRACKS = "timeline.tracks"
    const val TIMELINE_LANE_FIRST = "timeline.lane.0"
    const val TIMELINE_CLIP_FIRST = "timeline.clip.first"
    const val TIMELINE_TRACK_MENU_FIRST = "timeline.track.menu.0"
    const val TIMELINE_TRACK_SETTINGS = "timeline.track.menu.settings"
    const val TIMELINE_SETTINGS_CLOSE = "timeline.settings.close"
    const val TRANSPORT_PLAY = "transport.play"
    const val TRANSPORT_SKIP_START = "transport.skipStart"
    const val TRANSPORT_METRONOME = "transport.metronome"
    const val TRANSPORT_READOUT = "transport.readout"
    const val TIMELINE_METRONOME_SWITCH = "timeline.metronomeSheet.switch"
    const val DIALOG_STOP_AND_LEAVE_CONFIRM = "dialog.stopAndLeave.confirm"

    // Feature 009's design iteration D1 (T146): the phone bar's speaker button, its pop-up's slider, the overview strip
    // and its window.
    const val TRANSPORT_MASTER_BUTTON = "transport.master.button"
    const val TRANSPORT_MASTER = "transport.master"
    const val TIMELINE_OVERVIEW = "timeline.overview"
    const val TIMELINE_OVERVIEW_WINDOW = "timeline.overview.window"

    // Feature 009's step 8e (clips follow the project tempo): the toolbar's tempo pill (read as "Tempo <bpm> beats per
    // minute"), its dialog's steppers and Done button. The root sets `testTagsAsResourceId`, so every `testTag` is
    // reachable although `PerfAnchors` does not list these.
    const val TIMELINE_TEMPO = "timeline.toolbar.tempo"
    const val TIMELINE_TEMPO_UP = "timeline.tempo.up"
    const val TIMELINE_TEMPO_DOWN = "timeline.tempo.down"
    const val TIMELINE_TEMPO_DONE = "timeline.tempo.done"

    // Feature 010 (timeline recording, contracts/perf-instrumentation.md).
    const val TIMELINE_TRACK_ARM_FIRST = "timeline.track.arm.0"
    const val TIMELINE_TRACK_METER_FIRST = "timeline.track.meter.0"
    const val TIMELINE_TRACK_RECORD_FIRST = "timeline.track.record.0"
    const val TIMELINE_TRACK_CLIP_FIRST = "timeline.track.clip.0"
    const val TRANSPORT_RECORD = "transport.record"
    const val TIMELINE_MONITOR = "timeline.toolbar.monitor"
    const val TIMELINE_OVERFLOW_MONITOR = "timeline.toolbar.overflow.monitor"
    const val METRONOME_COUNT_IN = "metronome.sheet.countIn"
    const val TIMELINE_CLIP_TAKE = "timeline.clip.take"
    const val SNACKBAR_MICROPHONE_SETTINGS = "snackbar.microphone.settings"
    const val DIALOG_STOP_RECORDING_CONFIRM = "dialog.stopRecording.confirm"

    /** The arm toggle, the meter, Record and the clip of track [index] (the recording journey's new track is the last one). */
    fun trackArm(index: Int): String = "timeline.track.arm.$index"
    fun trackMeter(index: Int): String = "timeline.track.meter.$index"
    fun timelineLane(index: Int): String = "timeline.lane.$index"
    fun trackRecord(index: Int): String = "timeline.track.record.$index"
    // Feature 011 (contracts/perf-instrumentation.md, journey `windowing`): the first clip's menu and the shortcut sheet.
    const val TIMELINE_CLIP_MENU_FIRST = "timeline.clip.first.menu"
    const val SHORTCUT_SHEET = "shortcuts.sheet"

    // Feature 012 (contracts/perf-instrumentation.md, journey `mixer`): the Mixer button, the sheet, the first strip's
    // controls (strip i through the functions below), the master strip, the window button and the settings' pan slider.
    const val PROJECTS_CARD_STRESS = "projects.card.stressTracks"
    const val PROJECTS_GRID = "projects.grid"
    const val TIMELINE_OVERFLOW_BUTTON = "timeline.toolbar.overflow.button"
    const val TIMELINE_MIXER = "timeline.toolbar.mixer"
    const val TIMELINE_OVERFLOW_MIXER = "timeline.toolbar.overflow.mixer"
    const val MIXER_SHEET = "mixer.sheet"
    const val MIXER_HANDLE = "mixer.handle"
    const val MIXER_STRIPS = "mixer.strips"
    const val MIXER_STRIP_FADER_FIRST = "mixer.strip.fader.0"
    const val MIXER_STRIP_PAN_FIRST = "mixer.strip.pan.0"
    const val MIXER_STRIP_SOLO_FIRST = "mixer.strip.solo.0"
    const val MIXER_STRIP_MUTE_FIRST = "mixer.strip.mute.0"
    const val MIXER_STRIP_METER_FIRST = "mixer.strip.meter.0"
    const val MIXER_STRIP_CLIP_FIRST = "mixer.strip.clip.0"
    const val MIXER_STRIP_NAME_FIRST = "mixer.strip.name.0"
    const val MIXER_MASTER_FADER = "mixer.master.fader"
    const val MIXER_MASTER_METER = "mixer.master.meter"
    const val MIXER_MASTER_CLIP = "mixer.master.clip"
    const val MIXER_WINDOW_OPEN = "mixer.window.open"
    const val TRACK_SETTINGS_PAN = "trackSettings.pan"

    /** The fader, pan knob, Solo, Mute, meter, clip latch and name of strip [index]. */
    fun mixerFader(index: Int): String = "mixer.strip.fader.$index"
    fun mixerPan(index: Int): String = "mixer.strip.pan.$index"
    fun mixerSolo(index: Int): String = "mixer.strip.solo.$index"
    fun mixerMute(index: Int): String = "mixer.strip.mute.$index"
    fun mixerMeter(index: Int): String = "mixer.strip.meter.$index"
    fun mixerClip(index: Int): String = "mixer.strip.clip.$index"
    fun mixerName(index: Int): String = "mixer.strip.name.$index"

    // Feature 013 (contracts/perf-instrumentation.md "Anchors", journeys `effects` and `effects-load`): the track menu's
    // "Effects" entry, the master strip's "FX" button, a rack's section with its switch, Undo, Redo and "Add effect",
    // the master's screen and its back button, the load project's card, and the settings screen's root, where the
    // rack of a track is hosted on a compact window (`timeline.settings.inline` on an expanded one).
    const val TIMELINE_TRACK_EFFECTS = "timeline.track.menu.effects"
    const val MIXER_MASTER_FX = "mixer.master.fx"
    const val EFFECTS_SECTION = "effects.section"
    const val EFFECTS_RACK_ON = "effects.rack.on"
    const val EFFECTS_UNDO = "effects.undo"
    const val EFFECTS_REDO = "effects.redo"
    const val EFFECTS_ADD = "effects.add"
    const val MASTER_EFFECTS_ROOT = "screen.masterEffects"
    const val MASTER_EFFECTS_CLOSE = "masterEffects.close"
    const val PROJECTS_CARD_EFFECTS_LOAD = "projects.card.effectsLoad"
    const val TRACK_SETTINGS_ROOT = "screen.trackSettings"
    const val TRACK_SETTINGS_INLINE = "timeline.settings.inline"

    // A rack's cards and their controls are addressed by place: `index` is the card's place in its rack from 0, `band`
    // an equaliser's band from 0, `type` the effect type's wire name (`distortion`, `eq`, `compressor`, `reverb`,
    // `delay`), `entry` a card menu row's id (`presets`, `moveUp`, `moveDown`, `reset`, `remove`), and `handle`,
    // `setting` and `choice` the DSP contract's names in lower camel case.

    /** The picker's row of one effect type. */
    fun effectsPicker(type: String): String = "effects.picker.$type"
    fun effectsCard(index: Int): String = "effects.card.$index"

    /** The card's header row, which opens and collapses it. */
    fun effectsCardHeader(index: Int): String = "effects.card.header.$index"

    /** The effect's own switch. */
    fun effectsCardOn(index: Int): String = "effects.card.on.$index"

    /** The button that opens the card's menu; a row of the open menu is [effectsCardMenuEntry]. */
    fun effectsCardMenu(index: Int): String = "effects.card.menu.$index"
    fun effectsCardMenuEntry(index: Int, entry: String): String = "effects.card.menu.$index.$entry"

    /** A row of the list "Presets" opens in the card menu's place: the type's preset `preset`, from 0 ("Default"). */
    fun effectsCardPreset(index: Int, preset: Int): String = "effects.card.presets.$index.$preset"

    /** The card's plot: the journeys wait for it before they touch the card. */
    fun effectsPlot(index: Int): String = "effects.plot.$index"
    fun effectsHandle(index: Int, handle: String): String = "effects.handle.$index.$handle"
    fun effectsKnob(index: Int, setting: String): String = "effects.knob.$index.$setting"
    fun effectsChip(index: Int, choice: String): String = "effects.chip.$index.$choice"

    /** An equaliser band's row under the plot, and that band's switch. */
    fun effectsBand(index: Int, band: Int): String = "effects.band.$index.$band"
    fun effectsBandOn(index: Int, band: Int): String = "effects.band.on.$index.$band"

    /** A compressor's gain-reduction meter. */
    fun effectsReduction(index: Int): String = "effects.reduction.$index"

    // Feature 014 (contracts/perf-instrumentation.md "Anchors", journeys `pads` and `pads-load`): the Pads item and
    // screen, its empty states, toolbar and controls, and on Timeline the "+ Track" menu, a drum track's menu entries,
    // the first pattern clip with its handle and the overflow's entries for a pattern clip.
    const val NAV_PADS = "nav.item.pads"
    const val PADS_ROOT = "screen.pads"
    const val PADS_OPEN_PROJECTS = "pads.empty.openProjects"
    const val PADS_ADD_DRUM_TRACK = "pads.empty.addDrumTrack"
    const val PADS_ADD_PATTERN = "pads.empty.addPattern"
    const val PADS_PICKER = "pads.toolbar.picker"
    const val PADS_PICKER_ADD = "pads.picker.addPattern"
    const val PADS_PICKER_DUPLICATE = "pads.picker.duplicate"
    const val PADS_UNDO = "pads.toolbar.undo"
    const val PADS_REDO = "pads.toolbar.redo"
    const val PADS_TEMPO = "pads.toolbar.tempo"
    const val PADS_OVERFLOW = "pads.toolbar.overflow"
    const val PADS_KIT = "pads.kit"
    const val PADS_MODE_STEPS = "pads.mode.steps"
    const val PADS_MODE_LEVEL = "pads.mode.level"
    const val PADS_LOOP = "pads.loop"
    const val PADS_FOLLOW = "pads.follow"
    const val PADS_SWING = "pads.swing"
    const val PADS_LENGTH = "pads.length"
    const val PADS_BEATS = "pads.beats"
    const val PADS_CLEAR = "pads.clearPattern"
    const val PADS_PLACEMENT = "pads.placement"
    const val PADS_PLACEMENT_SHORTER = "pads.placement.shorter"
    const val PADS_PLACEMENT_LONGER = "pads.placement.longer"
    const val PADS_OVERVIEW = "pads.overview"
    const val PADS_STEPS = "pads.steps"
    const val TIMELINE_ADD_TRACK_AUDIO = "timeline.addTrack.audio"
    const val TIMELINE_ADD_TRACK_DRUM = "timeline.addTrack.drum"
    const val TIMELINE_TRACK_MENU_PADS = "timeline.track.menu.pads"
    const val TIMELINE_TRACK_MENU_ADD_PATTERN = "timeline.track.menu.addPattern"
    const val TIMELINE_PATTERN_CLIP_FIRST = "timeline.patternClip.first"
    const val TIMELINE_PATTERN_HANDLE = "timeline.patternClip.handle"
    const val TIMELINE_OVERFLOW_EDIT_PATTERN = "timeline.toolbar.overflow.editPattern"
    const val TIMELINE_OVERFLOW_DUPLICATE = "timeline.toolbar.overflow.duplicate"

    // Feature 014: the families by name or place (`sound` and `kit` are wire names, places count from 0, a pattern
    // clip's from 1: the first is TIMELINE_PATTERN_CLIP_FIRST).
    fun padsSound(sound: String): String = "pads.sound.$sound"
    fun padsSoundMute(sound: String): String = "pads.sound.mute.$sound"
    fun padsSoundSolo(sound: String): String = "pads.sound.solo.$sound"
    fun padsSoundLevel(sound: String): String = "pads.sound.level.$sound"
    fun padsSoundMenu(sound: String): String = "pads.sound.menu.$sound"
    fun padsSoundMenuEntry(sound: String, entry: String): String = "pads.sound.menu.$sound.$entry"
    fun padsStep(sound: String, step: Int): String = "pads.step.$sound.$step"
    fun padsStepMenuEntry(entry: String): String = "pads.step.menu.$entry"
    fun padsBar(bar: Int): String = "pads.bar.$bar"
    fun padsKitEntry(kit: String): String = "pads.kit.$kit"
    fun padsLengthEntry(bars: Int): String = "pads.length.$bars"
    fun padsBeat(index: Int): String = "pads.beats.$index"
    fun padsPickerEntry(index: Int): String = "pads.picker.$index"
    fun timelinePadsButton(track: Int): String = "timeline.track.pads.$track"
    fun timelinePatternClip(index: Int): String = "timeline.patternClip.$index"
    fun timelinePatternMenuEntry(entry: String): String = "timeline.patternClip.menu.$entry"

    // Feature 015 (automation, contracts/automation-ui.md §13, journey `automation`): the track menu's entry and the
    // overflow's entry for the master, the Master row's lane, the point bar's buttons and the notices' actions.
    const val TIMELINE_TRACK_MENU_AUTOMATION = "timeline.track.menu.automation"
    const val TIMELINE_OVERFLOW_MASTER_AUTOMATION = "timeline.toolbar.overflow.masterAutomation"
    const val AUTOMATION_LANE_MASTER = "automation.lane.master"
    const val AUTOMATION_BAR_LOWER = "automation.bar.lower"
    const val AUTOMATION_BAR_RAISE = "automation.bar.raise"
    const val AUTOMATION_BAR_EARLIER = "automation.bar.earlier"
    const val AUTOMATION_BAR_LATER = "automation.bar.later"
    const val AUTOMATION_BAR_DELETE = "automation.bar.delete"
    const val AUTOMATION_NOTICE_SHOW = "automation.notice.show"
    const val AUTOMATION_NOTICE_TURN_ON = "automation.notice.turnOn"
    const val AUTOMATION_NOTICE_UNDO = "automation.notice.undo"

    // Feature 015: the families by row, place or name (rows and places count from 0; a list's row is `volume`, `pan`
    // or `effect.<n>.<setting>`; the menus' rows are `selectAll`, `clear`, `addPoint` and `show`, `record`, `switch`,
    // `clear`).
    fun automationLane(row: Int): String = "automation.lane.$row"
    fun automationSetting(row: Int): String = "automation.lane.$row.setting"
    fun automationSwitch(row: Int): String = "automation.lane.$row.switch"
    fun automationRecord(row: Int): String = "automation.lane.$row.record"
    fun automationMenu(row: Int): String = "automation.lane.$row.menu"
    fun automationClose(row: Int): String = "automation.lane.$row.close"
    fun automationLaneMenuEntry(entry: String): String = "automation.lane.menu.$entry"
    fun automationListEntry(key: String): String = "automation.list.$key"
    fun automationListEffect(index: Int): String = "automation.list.effect.$index"
    fun automationPoint(row: Int, index: Int): String = "automation.lane.$row.point.$index"
    fun automationBend(row: Int, index: Int): String = "automation.lane.$row.bend.$index"
    fun automationControlMenuEntry(entry: String): String = "automation.control.menu.$entry"

    /**
     * A 1 dp marker node the Timeline shows once every visible overview is built (the `stateDescription` "ready" the
     * contract names is not reachable through UiAutomator's selectors; XCUITest reads it as the root's `value`).
     */
    const val TIMELINE_READY_MARKER = "screen.timeline.ready"

    /** Default wait for an anchor to appear, generous for a cold process on a cool phone. */
    const val TIMEOUT_MS = 10_000L

    fun selector(tag: String): BySelector = By.res(tag)

    /** Wait for the anchor, failing the journey loudly when it never appears (spec US1 scenario 4). */
    fun UiDevice.anchor(tag: String, timeoutMs: Long = TIMEOUT_MS): UiObject2 =
        wait(Until.findObject(selector(tag)), timeoutMs)
            ?: throw AssertionError("perf anchor '$tag' not found within $timeoutMs ms")

    fun UiDevice.tap(tag: String) {
        anchor(tag).click()
        waitForIdle()
    }

    /**
     * What the node tagged [tag] is read as: its own description or text or, where the accessibility tree splits one
     * Compose node in parts, the first description under it (the tempo pills on the Pixel 6 Pro's Android 17, 2026-12-22:
     * the tag on one node, "Tempo 124 beats per minute" on a child, the click on another); null without such a node.
     */
    fun UiDevice.labelOf(tag: String): String? {
        val node = findObject(selector(tag)) ?: return null
        return try {
            node.contentDescription?.takeIf { it.isNotEmpty() }
                ?: node.text?.takeIf { it.isNotEmpty() }
                ?: node.findObject(By.desc(ANY_LABEL))?.contentDescription
        } catch (_: StaleObjectException) {
            null
        }
    }

    private val ANY_LABEL: Pattern = Pattern.compile(".+")

    /**
     * Taps the Projects card [tag], scrolling the grid to it first when it is off screen. The grid composes only the
     * cards on screen, so a card below them has no node to find: since feature 012 the stress project, edited last,
     * sorts above the demo, and a phone in landscape shows one card (the windowing journey's failure of 2026-11-13).
     * The cards arrive after the grid (the library loads asynchronously), hence the wait for the first one. A card the
     * grid does not hold fails in [tap], as before.
     */
    fun UiDevice.tapProjectCard(tag: String) {
        showProjectCard(tag)
        tap(tag)
    }

    /** The scrolling half of [tapProjectCard]: the library's grid moved until the card [tag] is on screen, where it holds one. */
    fun UiDevice.showProjectCard(tag: String) {
        val card = selector(tag)
        anchor(PROJECTS_GRID)
        wait(Until.hasObject(By.res(ANY_PROJECT_CARD)), TIMEOUT_MS)
        if (!hasObject(card)) {
            val grid = anchor(PROJECTS_GRID)
            grid.scrollUntil(Direction.DOWN, Until.findObject(card)) ?: grid.scrollUntil(Direction.UP, Until.findObject(card))
            waitForIdle()
        }
    }

    /** A card's own tag, `projects.card.<id>`, not its children's (`.open`, `.menu`, `.overview`). */
    private val ANY_PROJECT_CARD: Pattern = Pattern.compile("""projects\.card\.[^.]+""")

    /** Tap an anchor the build may not have (devtools in the release baseline); a short wait, never a failure. */
    fun UiDevice.tapIfPresent(tag: String, timeoutMs: Long = 2_000L) {
        val target = wait(Until.findObject(selector(tag)), timeoutMs) ?: return
        target.click()
        waitForIdle()
    }

    // Taps that follow an animation (feature 013's effects journey; the Pixel 6 Pro, 2026-11-26). The mixer sheet
    // slides up over 300 ms, and UiAutomator reports the master strip's "FX" button from the slide's first frame:
    // present, enabled, clickable, 245 px below where it comes to rest. A tap in those 300 ms does not reach the button
    // and changes nothing else: four taps of four were lost up to 265 ms after the Mixer button's click, each aimed
    // inside the button's resting bounds, and ten of ten landed from 306 ms on (the round of 2026-11-25 lost one in
    // three passes that way). It is what Compose's `anchoredDraggable` does by default: while its animation runs it
    // starts a drag on any touch (`startDragImmediately`), so that a moving sheet can be caught, and the press never
    // becomes a click. A finger waits for the thing to stand still; so do these.

    /** How long an anchor's bounds must stay the same to count as at rest: half of the app's 300 ms motion, whose last pixel takes its last 40 ms. */
    const val STILL_MS = 150L
    private const val STILL_POLL_MS = 30L

    /** How long a tap's result may take before the tap counts as not having landed. */
    const val RESULT_MS = 3_000L

    /** The journeys' own lines in the device log (`adb logcat -s TembraJourney`): a second tap, what a journey found left behind. */
    const val LOG_TAG = "TembraJourney"

    /**
     * The anchor [tag] once it stands still: found, enabled, and its bounds unchanged over [STILL_MS]. Fails the
     * journey loudly when it never appears or never rests within [timeoutMs].
     */
    fun UiDevice.anchorAtRest(tag: String, timeoutMs: Long = TIMEOUT_MS): UiObject2 {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last: Rect? = null
        var since = 0L
        while (SystemClock.uptimeMillis() < deadline) {
            val found = findObject(selector(tag))
            val bounds = try {
                found?.takeIf { it.isEnabled }?.visibleBounds?.takeUnless { it.isEmpty }
            } catch (_: StaleObjectException) {
                null
            }
            val now = SystemClock.uptimeMillis()
            when {
                found == null || bounds == null -> last = null
                bounds != last -> {
                    last = bounds
                    since = now
                }
                now - since >= STILL_MS -> return found
            }
            SystemClock.sleep(STILL_POLL_MS)
        }
        throw AssertionError("perf anchor '$tag' not found at rest within $timeoutMs ms")
    }

    /** The play button's glyph while the project plays (`PlayPauseButton`: `<tag>.icon.<glyph>`, `TembraIcon.PauseFilled`). */
    const val TRANSPORT_PAUSE_GLYPH = "$TRANSPORT_PLAY.icon.PauseFilled"

    /**
     * Pauses when the project is still playing. Playback stops by itself at the end of the last clip and returns to
     * where the run began, so a journey that plays for a while cannot tap Play to pause: after the stop that tap
     * would start the project again.
     */
    fun UiDevice.pauseIfPlaying() {
        if (hasObject(selector(TRANSPORT_PAUSE_GLYPH))) tap(TRANSPORT_PLAY)
    }

    /** A tap on the anchor once it stands still. */
    fun UiDevice.tapAtRest(tag: String) {
        anchorAtRest(tag).click()
        waitForIdle()
    }

    /**
     * Taps [tag] once it stands still and waits for what the tap is for: [result] on show, or with [gone] no longer on
     * show. The wait for rest is what makes the tap land. The second tap is for a first one that demonstrably did not:
     * after [RESULT_MS] the result has not come and the control still stands there, enabled, as before the tap; it is
     * made once, written to the log, and the journey fails loudly when the result does not follow it either. One case
     * of it is known (the Pixel 6 Pro, 2026-11-26): a run killed in the middle of a drag leaves its injected finger
     * down, and the input dispatcher refuses the next run's first touch ("Inconsistent event … Invalid DOWN event -
     * pointers already down for device DeviceId(-1)"), which clears it; four first taps of four were lost so, and
     * each second one landed.
     */
    fun UiDevice.tapFor(tag: String, result: BySelector, gone: Boolean = false, timeoutMs: Long = TIMEOUT_MS) {
        fun arrived(within: Long): Boolean = wait(if (gone) Until.gone(result) else Until.hasObject(result), within)
        anchorAtRest(tag).click()
        if (arrived(RESULT_MS)) return
        if (hasObject(selector(tag))) {
            Log.w(LOG_TAG, "a tap on '$tag' at rest did not land within $RESULT_MS ms: tapping once more")
            anchorAtRest(tag).click()
            if (arrived(timeoutMs)) return
        }
        throw AssertionError("tapping perf anchor '$tag' did not ${if (gone) "dismiss" else "bring"} $result within ${RESULT_MS + timeoutMs} ms")
    }

    /**
     * Turns the metronome click on or off (the transport button opens the metronome settings sheet, where the click's
     * switch is): tap `transport.metronome`, wait for the sheet's switch, turn it, close the sheet with Back.
     */
    fun UiDevice.toggleMetronomeClick() {
        tapFor(TRANSPORT_METRONOME, selector(TIMELINE_METRONOME_SWITCH))
        tapToTurn(TIMELINE_METRONOME_SWITCH) { it.isChecked }
        pressBack()
        check(wait(Until.gone(selector(TIMELINE_METRONOME_SWITCH)), TIMEOUT_MS)) { "the metronome settings sheet did not close" }
    }

    /**
     * Taps the switch or chip [tag] once it stands still and waits for its own state to turn ([state] reads it: checked,
     * selected). One more tap only when the state still reads as before the first, which then did not land.
     */
    fun UiDevice.tapToTurn(tag: String, state: (UiObject2) -> Boolean) {
        val before = state(anchorAtRest(tag))
        repeat(2) { attempt ->
            if (attempt > 0) Log.w(LOG_TAG, "a tap on '$tag' at rest did not turn it within $RESULT_MS ms: tapping once more")
            anchorAtRest(tag).click()
            val deadline = SystemClock.uptimeMillis() + RESULT_MS
            while (SystemClock.uptimeMillis() < deadline) {
                val now = try {
                    findObject(selector(tag))?.let(state)
                } catch (_: StaleObjectException) {
                    null
                }
                if (now != null && now != before) return
                SystemClock.sleep(STILL_POLL_MS)
            }
        }
        throw AssertionError("tapping perf anchor '$tag' twice did not turn it")
    }
}
