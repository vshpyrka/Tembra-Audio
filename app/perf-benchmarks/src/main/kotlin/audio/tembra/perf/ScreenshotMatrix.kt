package audio.tembra.perf

import android.app.Instrumentation
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import audio.tembra.perf.journeys.Anchors
import audio.tembra.perf.journeys.Anchors.anchor
import audio.tembra.perf.journeys.Anchors.anchorAtRest
import audio.tembra.perf.journeys.Anchors.showProjectCard
import audio.tembra.perf.journeys.Anchors.tapAtRest
import audio.tembra.perf.journeys.Anchors.tapFor
import audio.tembra.perf.journeys.withShortIdleWaits
import java.io.File
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The effects screenshot set of spec FR-070 on Android (feature 013, T146), the counterpart of the iOS
 * `ScreenshotMatrix.testEffectsStates`: drives the installed app through the perf anchors and saves one PNG per state
 * with `UiDevice.takeScreenshot`. Not a performance test and not a journey: no Macrobenchmark rule, no trace.
 *
 * **Runs only when asked for.** Every test of this module is run by the baseline-profile generation, and a perf round
 * runs its journeys' classes: this class skips itself unless the instrumentation argument `tembra.screenshots` names
 * the files' prefix (the window it is run in: `360dp`, `closed`, `open`, `window`, `1280dp`):
 *
 * ```
 * adb -s <serial> shell am instrument -w -e class audio.tembra.perf.ScreenshotMatrix \
 *     -e tembra.screenshots <prefix> audio.tembra.perf/androidx.test.runner.AndroidJUnitRunner
 * ```
 *
 * `-e tembra.screenshots.states effects-eq,mixer-fx` takes the named states only; on a desktop
 * `-e tembra.screenshots.window 480,300,2400,1500` gives the app's free-form window those bounds (pixels) for the run
 * and puts the window back as it was met. The files are
 * `files/screenshots/<prefix>-<state>.png` in this test package's own storage, which any user of the device has and
 * `run-as` reads: `adb -s <serial> exec-out run-as audio.tembra.perf cat files/screenshots/<prefix>-<state>.png`.
 *
 * **The states** (the names of the iOS set): `effects-picker` (the "Add effect" list on an empty rack),
 * `effects-distortion`, `effects-eq`, `effects-compressor`, `effects-reverb`, `effects-delay` (each card open, just
 * added to the first track's rack, its header at the top of what the rack's host shows), `effects-rack` (the rack of
 * five from its header down: one card open on a compact window, all five on a wide one), `effects-inline` (the inline
 * row under its track, where the window shows the settings so), `effects-landscape` (a phone held sideways: the first
 * card with its plot beside its knobs; on a wider device only when named in the states), `mixer-fx` (the mixer with
 * the master strip's "FX"), `effects-master` (the master's screen with a compressor), `effects-largest-font` (an
 * equaliser at `font_scale 2.0`) and `curve-gallery` (the developer view; a release build ignores the launch's extra
 * and the state is left out, with a line in the run's output). A card that is taller than what its host shows (a
 * short window, the largest font) gets a second picture, `<state>-end`, scrolled to the card's last row.
 *
 * **The Pads set** (feature 014, T146; contracts/pads-ui.md §11) is taken instead of the effects set when the states name
 * it: `-e tembra.screenshots.states pads` for all fourteen, or any of `padsEmpty`, `padsFocus`, `padsFocusLandscape`,
 * `padsFocusLevel`, `padsGrid`, `padsFocusTablet`, `padsTwoBars`, `padsKitPicker`, `padsBeats`, `padsThreeFour`,
 * `padsSevenEight`, `timelineDrumCompact`, `timelineDrumExpanded` and `padsLargestFont` (the prefix still names the
 * window). A state the window cannot show (the grid form on a phone, the sideways phone on a tablet) is left out with
 * the window it needs. The demo must hold no drum track (`-e tembra.screenshots.clear 1` lets the run remove one); the
 * drum track the set adds is removed through its menu again and the project's signature put back at 4/4.
 *
 * **Leaves things as it found them.** Before the first capture the demo is opened and stopped at the start, as the
 * effects journey's `prepareDemo` does, and its first track's rack and the master's must be empty: the captures start
 * from empty racks and remove what they add, so effects that are there already are someone's work on this device (or
 * what a run that died left), and the run stops with a message instead of removing them. `-e tembra.screenshots.clear
 * 1` lets it remove them through their cards' menus; `-e tembra.screenshots.states effects-as-found` instead takes
 * the device as it is and changes no rack: the first track's rack as it stands (`effects-as-found`, and
 * `effects-as-found-inline` where the settings are the inline row) and `mixer-fx`. Every effect the captures add is
 * removed again, also after a state that failed.
 *
 * **The check of an installed build** (T166). `-e tembra.screenshots.states effects-playing` opens the first track's
 * effects, adds a reverb, plays the demo through it for three seconds, takes the picture while it plays, pauses and
 * removes the reverb; a rack that holds effects already is played through as it is. It sounds unless the device's
 * music stream is silent. The font scale, the rotation and the status bar's demo mode are put back in `finally` blocks. A
 * state that fails does not end the run: the other phases still capture, and the test fails at its end with every
 * failure's message.
 *
 * The helpers that open a rack, add and remove an effect and scroll a rack's host are the effects journey's own
 * (`journeys/EffectsJourney.kt`, where they are private), copied so that the journey a round measures stays untouched.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotMatrix {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val arguments: Bundle = InstrumentationRegistry.getArguments()
    private val prefix: String = arguments.getString(PREFIX_ARGUMENT).orEmpty().trim()
    private val wanted: Set<String> =
        arguments.getString(STATES_ARGUMENT).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    private val directory = File(instrumentation.context.filesDir, DIRECTORY)

    /** The Pads set (feature 014, T146) instead of the effects set: `pads` among the states, or one of its states. */
    private val padsAsked: Boolean = PADS_SET in wanted || wanted.any { it in PADS_STATES }

    /** Whether the run may remove effects it meets on the demo's first track and on the master before it starts. */
    private val mayClear: Boolean = arguments.getString(CLEAR_ARGUMENT).orEmpty().trim() == "1"

    /** The bounds asked for the app's free-form window, and the bounds its task had when the run met it. */
    private val windowAsked: List<Int>? =
        arguments.getString(WINDOW_ARGUMENT)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 4 }
    private var windowFound: List<Int>? = null

    /** The states written, the states left out with the reason, and the failures, for the run's last lines. */
    private val taken = mutableListOf<String>()
    private val leftOut = mutableListOf<String>()
    private val failures = mutableListOf<String>()

    @Before
    fun onlyWhenAskedFor() {
        assumeTrue("the screenshot matrix runs only with -e $PREFIX_ARGUMENT <prefix>", prefix.isNotEmpty())
    }

    @Test
    fun capture() = withShortIdleWaits {
        check(directory.isDirectory || directory.mkdirs()) { "no directory ${directory.absolutePath}" }
        directory.listFiles { file -> file.name.startsWith("$prefix-") }?.forEach { it.delete() }
        val demoAllowed = shell("settings get global sysui_demo_allowed").trim()
        try {
            enterDemoMode()
            launch()
            if (padsAsked) {
                // Fatal when it fails: nothing can be captured on a demo that cannot be opened, or that holds drum
                // tracks the run may not remove.
                openDemoStopped()
                emptyOfDrumTracks(clear = mayClear)
                phase("Pads") { padsStates() }
                phase("Pads at the largest font") { padsLargestFont() }
                // What the demo holds now is what a phase that failed left of its own additions.
                phase("the demo as it was found") { leavePadsDemo() }
                padsLeftOut()
            } else if (AS_FOUND in wanted || PLAYING in wanted) {
                // Fatal when it fails: nothing can be captured on a demo that cannot be opened.
                openDemoStopped()
                if (AS_FOUND in wanted) phase("the racks as found") { asFound() }
                if (PLAYING in wanted) phase("the demo playing through a reverb") { playing() }
            } else {
                // Fatal when it fails: nothing can be captured on a demo that cannot be opened, or whose racks hold
                // effects the run may not remove.
                prepareDemo(clear = mayClear)
                phase("the first track's rack") { trackStates() }
                phase("the master's rack") { masterStates() }
                phase("the largest font") { largestFont() }
                // What is on the two racks now is what a phase that failed left of its own additions.
                phase("the demo as it was found") { prepareDemo(clear = true) }
                phase("the curve gallery") { curveGallery() }
            }
        } finally {
            restoreWindow()
            leaveDemoMode(demoAllowed)
            report()
        }
        check(failures.isEmpty()) { "ScreenshotMatrix '$prefix': ${failures.joinToString(separator = "\n")}" }
    }

    // --- The states ---------------------------------------------------------------------------------------------------

    /**
     * The picker, the five cards, the rack, the inline row and the sideways window, on the demo's first track. A wide
     * window keeps every card open, so each card's picture also shows the cards added before it.
     */
    private fun trackStates() {
        val states = TYPES.map { "effects-$it" } + listOf(PICKER, RACK, INLINE, LANDSCAPE)
        if (states.none(::want)) return
        openTrackEffects()
        TYPES.forEachIndexed { place, type ->
            device.reach(Anchors.EFFECTS_ADD)
            device.tapFor(Anchors.EFFECTS_ADD, By.res(Anchors.effectsPicker(type)))
            if (place == 0) shot(PICKER)
            device.tapFor(Anchors.effectsPicker(type), By.res(Anchors.effectsPicker(type)), gone = true)
            device.reach(Anchors.effectsPlot(place), timeoutMs = CARD_TIMEOUT_MS)
            device.settle()
            shotCard("effects-$type", place)
        }
        device.bringToTop(Anchors.EFFECTS_SECTION)
        shot(RACK)
        if (want(INLINE)) {
            if (device.hasObject(By.res(Anchors.TRACK_SETTINGS_INLINE))) {
                // The row from its top, under its track: its collapse control stands in the row's first line.
                device.bringToTop(Anchors.TIMELINE_SETTINGS_CLOSE)
                device.scrollBy(-device.px(LANE_PEEK_DP))
                shot(INLINE)
            } else {
                leftOut += "$INLINE (this window shows a track's settings as a screen)"
            }
        }
        if (wantsLandscape()) sideways() else if (wanted.isEmpty()) leftOut += "$LANDSCAPE (not a phone's window: name the state to take it)"
        removeEveryEffect()
        closeTrackEffects()
    }

    /**
     * The window turned sideways and back. The activity turns in place, so the rack stays open; a short window shows
     * one card at a time with its plot beside its knobs: the first card, as in the iOS set.
     */
    private fun sideways() {
        val auto = shell("settings get system accelerometer_rotation").trim()
        val user = shell("settings get system user_rotation").trim()
        try {
            device.setOrientationLandscape()
            awaitRelayout()
            device.reach(Anchors.effectsCardHeader(0), below = false)
            device.bringToTop(Anchors.effectsCardHeader(0))
            if (!device.wait(Until.hasObject(By.res(Anchors.effectsPlot(0))), SHORT_WAIT_MS)) {
                device.tapFor(Anchors.effectsCardHeader(0), By.res(Anchors.effectsPlot(0)))
                device.settle()
            }
            shotCard(LANDSCAPE, place = 0, always = true)
        } finally {
            device.setOrientationNatural()
            if (auto == "1") device.unfreezeRotation() else if ((user.toIntOrNull() ?: 0) != 0) shell("wm user-rotation lock $user")
            awaitRelayout()
        }
    }

    /**
     * The device's own state, for a demo whose racks hold someone's effects: the first track's rack as it stands from
     * its header (`effects-as-found`), the inline row from its top where the window shows the settings so
     * (`effects-as-found-inline`), and the mixer with the master strip's "FX" (`mixer-fx`). Nothing is added, removed,
     * opened or closed on a rack; a card is shown open or collapsed as it was left.
     */
    private fun asFound() {
        openTrackEffects()
        device.bringToTop(Anchors.EFFECTS_SECTION)
        shot(AS_FOUND, always = true)
        if (device.hasObject(By.res(Anchors.TRACK_SETTINGS_INLINE))) {
            device.bringToTop(Anchors.TIMELINE_SETTINGS_CLOSE)
            device.scrollBy(-device.px(LANE_PEEK_DP))
            shot("$AS_FOUND-inline", always = true)
        }
        closeTrackEffects()
        toggleMixer(open = true)
        device.anchorAtRest(Anchors.MIXER_MASTER_FX)
        shot(MIXER_FX, always = true)
        closeMixerIfOpen()
    }

    /**
     * The check of an installed build on a device (T166): the first track's effects opened, a reverb added, the demo
     * played through it for [PLAY_MILLIS] and pictured while it plays (`effects-playing`), then paused, put back at
     * its start and the reverb removed. A rack that holds effects already is someone's: nothing is added to it or
     * removed from it, and the demo plays through what is there. The check fails when the transport is not playing at
     * the end of the time. Sounds unless the device's music stream is silent (the run conditions make it so).
     */
    private fun playing() {
        openTrackEffects()
        device.bringToTop(Anchors.EFFECTS_SECTION)
        val found = device.wait(Until.hasObject(By.res(Anchors.effectsCard(0))), SHORT_WAIT_MS)
        if (found) leftOut += "a reverb of the run's own (the first track's rack holds effects already: played through as found)" else addEffect(REVERB, place = 0)
        // The first failure is the one reported: what fails while things are put back is kept under it.
        var failure: Throwable? = null
        try {
            pressPlay()
            SystemClock.sleep(PLAY_MILLIS)
            check(device.hasObject(By.res(PAUSE_GLYPH))) { "the transport was not playing $PLAY_MILLIS ms after Play" }
            shot(PLAYING, always = true)
        } catch (first: Throwable) {
            failure = first
        }
        try {
            if (device.hasObject(By.res(PAUSE_GLYPH))) device.tapFor(Anchors.TRANSPORT_PLAY, By.res(PAUSE_GLYPH), gone = true)
            device.tapAtRest(Anchors.TRANSPORT_SKIP_START)
            if (!found) removeEveryEffect()
            closeTrackEffects()
        } catch (again: Throwable) {
            failure?.addSuppressed(again) ?: run { failure = again }
        }
        failure?.let { throw it }
    }

    /**
     * One tap on Play, until the transport plays. The first Play of a fresh install asks whether the app may send
     * notifications (Android 13 and later), in a system dialog that covers the app and its transport: it is answered
     * with "Allow", as the pipeline's rounds grant the permission at their install. A device that was asked before
     * shows no dialog, and its answer stands. The tap is not made twice: a second one would pause again.
     */
    private fun pressPlay() {
        device.tapAtRest(Anchors.TRANSPORT_PLAY)
        val playing = By.res(PAUSE_GLYPH)
        val asked = By.res(ALLOW_NOTIFICATIONS)
        val until = SystemClock.uptimeMillis() + PLAY_TIMEOUT_MS
        while (!device.hasObject(playing) && SystemClock.uptimeMillis() < until) {
            device.findObject(asked)?.let { allow ->
                Log.i(Anchors.LOG_TAG, "screenshot matrix: the system asks about notifications at the first Play: allowed")
                allow.click()
            }
            SystemClock.sleep(SHORT_WAIT_MS)
        }
        check(device.hasObject(playing)) { "the transport did not play within $PLAY_TIMEOUT_MS ms of a tap on Play" }
    }

    /** The mixer with the master strip's "FX", then the master's screen with a compressor, which is removed again. */
    private fun masterStates() {
        if (!want(MIXER_FX) && !want(MASTER)) return
        toggleMixer(open = true)
        device.anchorAtRest(Anchors.MIXER_MASTER_FX)
        shot(MIXER_FX)
        if (want(MASTER)) {
            openMasterEffects()
            addEffect(COMPRESSOR, place = 0)
            device.bringToTop(Anchors.EFFECTS_SECTION)
            shot(MASTER)
            removeEveryEffect()
            closeMasterEffects()
        }
        closeMixerIfOpen()
    }

    /**
     * An equaliser, the card with the most text, at the largest font size a user can set. The activity is created
     * anew for a font scale, so the way to the rack starts over at the Timeline, and again once the scale is put back.
     */
    private fun largestFont() {
        if (!want(LARGEST_FONT)) return
        val before = shell("settings get system font_scale").trim().toFloatOrNull() ?: 1f
        shell("settings put --user current system font_scale $LARGEST_FONT_SCALE")
        try {
            awaitRelayout()
            backToTimeline()
            openTrackEffects()
            addEffect(EQ, place = 0)
            shotCard(LARGEST_FONT, place = 0)
            removeEveryEffect()
            closeTrackEffects()
        } finally {
            shell("settings put --user current system font_scale $before")
            awaitRelayout()
        }
    }

    /**
     * The curve toolkit's gallery: a launch of its own with the developer view's extra, which a debug build reads when
     * the activity is created. Then the app as a user starts it, whether the gallery showed or not.
     */
    private fun curveGallery() {
        if (!want(GALLERY)) return
        try {
            shell("am force-stop --user current ${PerfMetrics.PACKAGE}")
            shell("am start --user current -W -n ${PerfMetrics.PACKAGE}/$ACTIVITY --es $DEVELOPER_VIEW_EXTRA $GALLERY")
            placeWindow()
            // The gallery, or the Timeline of a build that does not read the extra.
            val started = device.wait(Until.hasObject(By.res(Pattern.compile("${Pattern.quote(GALLERY_ROOT)}|${Pattern.quote(Anchors.START_ROOT)}"))), LAUNCH_TIMEOUT_MS)
            if (started && device.hasObject(By.res(GALLERY_ROOT))) {
                device.settle()
                shot(GALLERY)
            } else {
                leftOut += "$GALLERY (this build shows no developer view: a debug build has it)"
            }
        } finally {
            launch()
        }
    }

    // --- Pads (feature 014, T146; contracts/pads-ui.md §11) ---------------------------------------------------------------

    /**
     * The Pads set on the demo, in an order that never shortens a pattern (a shorter pattern may ask before it drops
     * hits): Pads without a drum track (`padsEmpty`), a drum track added; Beats with its menu open (`padsBeats`) and
     * its first beat chosen, which fills the pattern the later pictures show; the form the window shows (`padsFocus` on
     * a phone, `padsFocusTablet` on a tablet held upright, `padsGrid` where the grid form shows) and, in the focus form,
     * Level (`padsFocusLevel`); the kit picker (`padsKitPicker`); the project at 3/4 and 7/8 (`padsThreeFour`,
     * `padsSevenEight`) and back at 4/4; "2 bars" with its chips (`padsTwoBars`); a phone turned sideways
     * (`padsFocusLandscape`); then the Timeline with the pattern clip selected and its handle on show, at compact or at
     * expanded width (`timelineDrumCompact`, `timelineDrumExpanded`). What the window does not show is left out with a
     * line in the run's output ([padsLeftOut]); [leavePadsDemo] removes the drum track and puts the signature back.
     */
    private fun padsStates() {
        device.tapFor(Anchors.NAV_PADS, By.res(Anchors.PADS_ROOT))
        device.anchorAtRest(Anchors.PADS_ADD_DRUM_TRACK)
        shot(PADS_EMPTY)
        device.tapFor(Anchors.PADS_ADD_DRUM_TRACK, By.res(Anchors.PADS_STEPS))
        withPadsControl(BEATS_ID, Anchors.PADS_BEATS) {
            device.tapFor(Anchors.PADS_BEATS, By.res(Anchors.padsBeat(0)))
            shot(PADS_BEATS)
            device.tapFor(Anchors.padsBeat(0), By.res(Anchors.padsBeat(0)), gone = true)
        }
        device.anchorAtRest(Anchors.PADS_STEPS)
        val grid = device.hasObject(By.res(FORM_GRID))
        shot(
            when {
                grid -> PADS_GRID
                isPhone() -> PADS_FOCUS
                else -> PADS_FOCUS_TABLET
            },
        )
        if (!grid && isPhone() && want(PADS_FOCUS_LEVEL)) {
            device.tapAtRest(Anchors.PADS_MODE_LEVEL)
            shot(PADS_FOCUS_LEVEL)
            device.tapAtRest(Anchors.PADS_MODE_STEPS)
        }
        if (want(PADS_KIT_PICKER)) {
            device.tapFor(Anchors.PADS_KIT, By.res(Anchors.padsKitEntry(FIRST_KIT)))
            shot(PADS_KIT_PICKER)
            device.pressBack()
            check(device.wait(Until.gone(By.res(Anchors.padsKitEntry(FIRST_KIT))), SHEET_TIMEOUT_MS)) { "the kit picker did not close with Back" }
        }
        if (want(PADS_THREE_FOUR) || want(PADS_SEVEN_EIGHT)) {
            projectSignature(THREE_FOUR)
            shot(PADS_THREE_FOUR)
            projectSignature(SEVEN_EIGHT)
            shot(PADS_SEVEN_EIGHT)
            projectSignature(FOUR_FOUR)
        }
        withPadsControl(LENGTH_ID, Anchors.PADS_LENGTH) {
            device.tapFor(Anchors.PADS_LENGTH, By.res(Anchors.padsLengthEntry(2)))
            device.tapFor(Anchors.padsLengthEntry(2), By.res(Anchors.padsLengthEntry(2)), gone = true)
        }
        device.anchorAtRest(Anchors.padsBar(1))
        shot(PADS_TWO_BARS)
        if (isPhone() && want(PADS_FOCUS_LANDSCAPE)) padsSideways()
        device.tapFor(Anchors.NAV_TIMELINE, By.res(Anchors.TIMELINE_ROOT))
        revealInTrackList(Anchors.TIMELINE_PATTERN_CLIP_FIRST)
        device.anchorAtRest(Anchors.TIMELINE_PATTERN_CLIP_FIRST).click()
        device.anchorAtRest(Anchors.TIMELINE_PATTERN_HANDLE)
        val width = device.anchor(Anchors.TIMELINE_ROOT).visibleBounds.width() / instrumentation.context.resources.displayMetrics.density
        when {
            width < COMPACT_BELOW_DP -> shot(TIMELINE_DRUM_COMPACT)
            width >= EXPANDED_FROM_DP -> shot(TIMELINE_DRUM_EXPANDED)
            else -> leftOut += "$TIMELINE_DRUM_COMPACT and $TIMELINE_DRUM_EXPANDED (a medium window, ${width.toInt()} dp)"
        }
    }

    /** The phone turned sideways with the focus form on show, and back. */
    private fun padsSideways() {
        val auto = shell("settings get system accelerometer_rotation").trim()
        val user = shell("settings get system user_rotation").trim()
        try {
            device.setOrientationLandscape()
            awaitRelayout()
            device.anchorAtRest(Anchors.PADS_STEPS)
            shot(PADS_FOCUS_LANDSCAPE, always = true)
        } finally {
            device.setOrientationNatural()
            if (auto == "1") device.unfreezeRotation() else if ((user.toIntOrNull() ?: 0) != 0) shell("wm user-rotation lock $user")
            awaitRelayout()
        }
    }

    /** The focus form, or the grid, at the largest font size a user can set; the activity is created anew for it. */
    private fun padsLargestFont() {
        if (!want(PADS_LARGEST_FONT)) return
        val before = shell("settings get system font_scale").trim().toFloatOrNull() ?: 1f
        shell("settings put --user current system font_scale $LARGEST_FONT_SCALE")
        try {
            awaitRelayout()
            device.tapFor(Anchors.NAV_PADS, By.res(Anchors.PADS_STEPS))
            device.anchorAtRest(Anchors.PADS_STEPS)
            shot(PADS_LARGEST_FONT)
        } finally {
            shell("settings put --user current system font_scale $before")
            awaitRelayout()
        }
    }

    /** The Pads states asked for and not taken, each with the window it needs, for the run's last lines. */
    private fun padsLeftOut() {
        val needs = mapOf(
            PADS_FOCUS to "a phone's window", PADS_FOCUS_LEVEL to "a phone's window", PADS_FOCUS_LANDSCAPE to "a phone",
            PADS_FOCUS_TABLET to "a tablet held upright", PADS_GRID to "a window with the grid form",
            TIMELINE_DRUM_COMPACT to "a compact window, under 600 dp",
            TIMELINE_DRUM_EXPANDED to "an expanded window, 840 dp or more",
        )
        for (state in PADS_STATES) {
            if (want(state) && state !in taken && leftOut.none { it.startsWith(state) }) leftOut += "$state (${needs[state] ?: "see the failures"})"
        }
    }

    /**
     * The project's time signature through the transport's metronome button: the sheet's signature menu, the entry
     * [id] (`3-4`), the sheet closed with Back. An undoable edit of the project, put back by [leavePadsDemo].
     */
    private fun projectSignature(id: String) {
        device.tapFor(Anchors.TRANSPORT_METRONOME, By.res(METRONOME_SIGNATURE))
        device.tapFor(METRONOME_SIGNATURE, By.res("$METRONOME_SIGNATURE.$id"))
        device.tapFor("$METRONOME_SIGNATURE.$id", By.res("$METRONOME_SIGNATURE.$id"), gone = true)
        device.pressBack()
        check(device.wait(Until.gone(By.res(METRONOME_SIGNATURE)), SHEET_TIMEOUT_MS)) { "the metronome settings sheet did not close with Back" }
        device.settle()
    }

    /**
     * The control [tag]: in Pads' controls row where the window has the room for it, or in the sheet its overflow
     * entry opens, which Back closes after [use] (the pads journey's `withControl`).
     */
    private fun withPadsControl(id: String, tag: String, use: () -> Unit) {
        if (device.hasObject(By.res("$PADS_CONTROL_PREFIX$id"))) {
            use()
            return
        }
        device.tapFor(Anchors.PADS_OVERFLOW, By.res("$PADS_OVERFLOW_PREFIX$id"))
        device.tapFor("$PADS_OVERFLOW_PREFIX$id", By.res(tag))
        use()
        if (device.hasObject(By.res(PADS_OVERFLOW_SHEET))) {
            device.pressBack()
            check(device.wait(Until.gone(By.res(PADS_OVERFLOW_SHEET)), SHEET_TIMEOUT_MS)) { "the control's sheet did not close with Back" }
        }
    }

    /**
     * The demo without a drum track, as the Pads set starts. A drum track that is there is someone's work on this
     * device (or what a run that died left): removed when the run may [clear] it, and otherwise the run stops with the
     * way to let it.
     */
    private fun emptyOfDrumTracks(clear: Boolean) {
        if (!hasDrumTrack()) return
        if (!clear) {
            error(
                "the demo has a drum track already. The Pads set starts from none and would remove it: remove it by hand, " +
                    "or pass -e $CLEAR_ARGUMENT 1 when it is what an earlier run left",
            )
        }
        removeDrumTracks()
    }

    /** The demo as the Pads set found it: every drum track removed through its menu, the signature at 4/4. */
    private fun leavePadsDemo() {
        backToTimeline()
        removeDrumTracks()
        projectSignature(FOUR_FOUR)
    }

    private fun hasDrumTrack(): Boolean {
        repeat(MAX_SCROLLS) { swipeTrackListUp() }
        return (0 until MAX_TRACKS).any { device.hasObject(By.res(Anchors.timelinePadsButton(it))) }
    }

    /** Every drum track removed through its header's menu and the dialog (the pads journey's `removeDrumTracks`). */
    private fun removeDrumTracks() {
        repeat(MAX_DRUM_TRACKS) {
            repeat(MAX_SCROLLS) { swipeTrackListUp() }
            val index = (0 until MAX_TRACKS).firstOrNull { onScreenInTrackList(Anchors.timelinePadsButton(it)) } ?: return
            device.tapFor("$TRACK_MENU_PREFIX$index", By.res(TRACK_MENU_DELETE))
            device.tapFor(TRACK_MENU_DELETE, By.res(DELETE_CONFIRM))
            device.tapFor(DELETE_CONFIRM, By.res(DELETE_CONFIRM), gone = true)
        }
    }

    /** The anchor [tag] on screen in the track list, above the overview strip: the list swiped up until it is. */
    private fun revealInTrackList(tag: String) {
        repeat(MAX_SCROLLS) {
            if (onScreenInTrackList(tag)) return
            swipeTrackListUp()
        }
    }

    private fun onScreenInTrackList(tag: String): Boolean {
        val list = device.findObject(By.res(Anchors.TIMELINE_TRACKS))?.visibleBounds ?: return false
        val bottom = min(list.bottom, device.findObject(By.res(Anchors.TIMELINE_OVERVIEW))?.visibleBounds?.top ?: list.bottom)
        val bounds = device.findObject(By.res(tag))?.visibleBounds ?: return false
        return !bounds.isEmpty && bounds.top >= list.top && bounds.bottom <= bottom
    }

    /** One swipe up through the middle of the track list (a lane takes horizontal drags only; the strip is not touched). */
    private fun swipeTrackListUp() {
        val list = device.findObject(By.res(Anchors.TIMELINE_TRACKS))?.visibleBounds ?: return
        device.swipe(list.centerX(), list.centerY(), list.centerX(), list.top + list.height() / 8, LIST_SWIPE_STEPS)
        device.settle()
    }

    // --- Capturing ----------------------------------------------------------------------------------------------------

    private fun want(state: String): Boolean = wanted.isEmpty() || state in wanted || (PADS_SET in wanted && state in PADS_STATES)

    /** A phone turns sideways in every full run; a wider device only when the state is named. */
    private fun wantsLandscape(): Boolean = if (wanted.isEmpty()) isPhone() else LANDSCAPE in wanted

    private fun isPhone(): Boolean {
        val density = instrumentation.context.resources.displayMetrics.density
        return min(device.displayWidth, device.displayHeight) / density < PHONE_MAX_DP
    }

    /**
     * One PNG of the whole display once the UI has come to rest; [always] for a state whose phase has asked already.
     * False when the state is not among those asked for.
     */
    private fun shot(state: String, always: Boolean = false): Boolean {
        if (!always && !want(state)) return false
        device.waitForIdle()
        SystemClock.sleep(SHOT_REST_MS)
        val file = File(directory, "$prefix-$state.png")
        check(device.takeScreenshot(file)) { "the screenshot '$state' was not written to ${file.absolutePath}" }
        taken += state
        Log.i(Anchors.LOG_TAG, "screenshot ${file.absolutePath}")
        return true
    }

    /**
     * The picture of the open card at [place], its header at the top of what the host shows; and, where the card is
     * taller than that (a short window, the largest font), a second one, `<state>-end`, scrolled to the card's last
     * row, so that the set shows every control of the card.
     */
    private fun shotCard(state: String, place: Int, always: Boolean = false) {
        device.bringToTop(Anchors.effectsCardHeader(place))
        if (!shot(state, always)) return
        val card = By.res(Anchors.effectsCard(place))
        val edge = device.rackViewport().bottom
        fun bottom(): Int? = device.findObject(card)?.visibleBounds?.bottom
        // What the card shows of itself, to tell a scroll that moved it from one that met the host's end.
        fun onShow(): List<Rect> = device.findObject(card)?.findObjects(By.pkg(PerfMetrics.PACKAGE))?.map { it.visibleBounds }.orEmpty()
        // UiAutomator reports the part of a card on show, so a card that reaches the lower edge of what the host shows
        // is either cut by it or ends there. A short scroll tells: a card that then ends above the edge was whole (in a
        // short window a card is as tall as what its host shows, and the placing lets a pixel or two lie under the edge).
        if ((bottom() ?: return) < edge - 1) return
        var seen = onShow()
        device.scrollBy(device.px(PROBE_DP))
        if ((bottom() ?: return) < edge - 1) return
        repeat(MAX_SCROLLS) {
            val now = onShow()
            if (now == seen) return
            seen = now
            device.scrollBy(device.rackViewport().height() / 3)
            val below = bottom()
            if (below == null || below < edge - 1) {
                shot("$state-end", always = true)
                return
            }
        }
        shot("$state-end", always = true)
    }

    /** Runs [steps]; a failure is kept for the run's end and the Timeline brought back for the next phase. */
    private inline fun phase(name: String, steps: () -> Unit) {
        try {
            steps()
        } catch (failure: Throwable) {
            Log.w(Anchors.LOG_TAG, "screenshot matrix: $name failed", failure)
            failures += "$name: ${failure.message}"
            try {
                backToTimeline()
            } catch (again: Throwable) {
                failures += "$name, back to the Timeline: ${again.message}"
            }
        }
    }

    /** The run's last lines in `am instrument`'s output: where the files are, which states, which were left out. */
    private fun report() {
        val lines = buildString {
            append("\nScreenshotMatrix '$prefix': ${taken.size} screenshot(s) in ${directory.absolutePath}: ${taken.joinToString()}")
            if (leftOut.isNotEmpty()) append("\nScreenshotMatrix '$prefix': left out: ${leftOut.joinToString()}")
            if (failures.isNotEmpty()) append("\nScreenshotMatrix '$prefix': failed: ${failures.joinToString(separator = "; ")}")
            append('\n')
        }
        instrumentation.sendStatus(0, Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, lines) })
    }

    // --- The device ---------------------------------------------------------------------------------------------------

    private fun shell(command: String): String = device.executeShellCommand(command)

    /** The app started afresh, as a user starts it: awake, unlocked, the Timeline in front. */
    private fun launch() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        shell("am force-stop --user current ${PerfMetrics.PACKAGE}")
        shell("am start --user current -W -n ${PerfMetrics.PACKAGE}/$ACTIVITY")
        placeWindow()
        device.anchor(Anchors.START_ROOT, LAUNCH_TIMEOUT_MS)
        device.settle()
    }

    /**
     * On a desktop, the app's free-form window at the bounds the run was asked for (`-e tembra.screenshots.window
     * left,top,right,bottom`, in pixels); nothing without the argument. A launch after a force stop opens a new task
     * at the bounds the system remembers, so every launch places its window again; the bounds the first task was
     * met with are kept for [restoreWindow].
     */
    private fun placeWindow() {
        val asked = windowAsked ?: return
        val (task, bounds) = appTask() ?: return
        if (windowFound == null) windowFound = bounds
        shell("am task resize $task ${asked.joinToString(separator = " ")}")
        SystemClock.sleep(RELAYOUT_MS)
        device.waitForIdle()
    }

    private fun restoreWindow() {
        val found = windowFound ?: return
        val (task, _) = appTask() ?: return
        shell("am task resize $task ${found.joinToString(separator = " ")}")
    }

    /** The app's task and its bounds, from `am stack list`: `taskId=<id>: com.tembraaudio/… bounds=[l,t][r,b]`. */
    private fun appTask(): Pair<String, List<Int>>? {
        val line = TASK_LINE.find(shell("am stack list")) ?: return null
        return line.groupValues[1] to line.groupValues.drop(2).map { it.toInt() }
    }

    /** The status bar as the earlier sets show it: noon, a full battery, no notification icons. */
    private fun enterDemoMode() {
        shell("settings put global sysui_demo_allowed 1")
        shell("am broadcast -a $DEMO_ACTION -e command enter")
        shell("am broadcast -a $DEMO_ACTION -e command clock -e hhmm 1200")
        shell("am broadcast -a $DEMO_ACTION -e command battery -e level 100 -e plugged false")
        shell("am broadcast -a $DEMO_ACTION -e command notifications -e visible false")
    }

    private fun leaveDemoMode(allowedBefore: String) {
        shell("am broadcast -a $DEMO_ACTION -e command exit")
        if (allowedBefore.toIntOrNull() == null) shell("settings delete global sysui_demo_allowed") else shell("settings put global sysui_demo_allowed $allowedBefore")
    }

    /**
     * A turned window or a new font scale: the time the system and the app take to lay the window out again. Called
     * from `finally` blocks too, so it waits for the navigation and never throws. The status bar is built anew for a
     * font scale and forgets its demo mode (the fold emulator, 2026-11-30), so the mode is entered again.
     */
    private fun awaitRelayout() {
        SystemClock.sleep(RELAYOUT_MS)
        device.waitForIdle()
        if (!device.wait(Until.hasObject(By.res(Anchors.NAV_TIMELINE)), LAUNCH_TIMEOUT_MS)) {
            Log.w(Anchors.LOG_TAG, "screenshot matrix: no navigation within $LAUNCH_TIMEOUT_MS ms of a new window size or font scale")
        }
        enterDemoMode()
        device.settle()
    }

    // --- The demo, before and after (EffectsJourney.prepareDemo) ---------------------------------------------------------

    /**
     * The Timeline in front, the demo open and stopped at the start, no effect on its first track and none on the
     * master: what the captures start from and what they leave. With empty racks this changes nothing; effects that
     * are there are removed when the run may [clear] them, and end the run when it may not ([emptyRack]).
     */
    private fun prepareDemo(clear: Boolean) {
        openDemoStopped()
        openTrackEffects()
        emptyRack("the demo's first track", clear)
        closeTrackEffects()
        toggleMixer(open = true)
        openMasterEffects()
        emptyRack("the master", clear)
        closeMasterEffects()
        closeMixerIfOpen()
    }

    /** The Timeline in front with the demo open, stopped at its start. */
    private fun openDemoStopped() {
        backToTimeline()
        openFromLibrary(Anchors.PROJECTS_CARD_DEMO)
        device.anchorAtRest(Anchors.TRANSPORT_PLAY)
        if (device.hasObject(By.res(PAUSE_GLYPH))) device.tapFor(Anchors.TRANSPORT_PLAY, By.res(PAUSE_GLYPH), gone = true)
        device.tapAtRest(Anchors.TRANSPORT_SKIP_START)
    }

    /**
     * The rack on show without an effect. An empty rack is left alone. One that holds effects is emptied when the run
     * may [clear] it; when it may not, they are someone's work on this device, and the run goes back to the Timeline
     * and stops with the way to let it remove them.
     */
    private fun emptyRack(owner: String, clear: Boolean) {
        device.bringToTop(Anchors.EFFECTS_SECTION)
        if (!device.wait(Until.hasObject(By.res(Anchors.effectsCard(0))), SHORT_WAIT_MS)) return
        if (!clear) {
            backToTimeline()
            error(
                "$owner has effects already. The captures start from empty racks and would remove them: remove them by " +
                    "hand, or pass -e $CLEAR_ARGUMENT 1 when they are what an earlier run left",
            )
        }
        removeEveryEffect()
    }

    /** The Timeline in front and nothing over it: menus and nested screens left with Back, the inline row and the mixer closed. */
    private fun backToTimeline() {
        repeat(MAX_BACKS) {
            val covered = device.hasObject(By.res(POPUP_ROW)) || device.hasObject(By.res(Anchors.MASTER_EFFECTS_ROOT)) ||
                device.hasObject(By.res(Anchors.TRACK_SETTINGS_ROOT))
            when {
                covered -> device.pressBack()
                device.hasObject(By.res(Anchors.TIMELINE_ROOT)) -> {
                    if (device.hasObject(By.res(Anchors.TRACK_SETTINGS_INLINE))) closeTrackEffects()
                    closeMixerIfOpen()
                    return
                }
                device.hasObject(By.res(Anchors.NAV_TIMELINE)) -> device.tapAtRest(Anchors.NAV_TIMELINE)
                else -> device.pressBack()
            }
            device.settle()
        }
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    private fun openFromLibrary(card: String) {
        device.tapFor(Anchors.NAV_PROJECTS, By.res(Anchors.PROJECTS_ROOT))
        device.showProjectCard(card)
        device.tapFor(card, By.res(Anchors.PROJECTS_ROOT), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
        check(device.wait(Until.hasObject(By.res(Anchors.TIMELINE_READY_MARKER)), READY_TIMEOUT_MS)) {
            "the timeline's overviews were not ready within $READY_TIMEOUT_MS ms"
        }
    }

    // --- A rack (EffectsJourney's steps) ----------------------------------------------------------------------------------

    /** The first track's menu → "Effects": the track's settings at their rack, a screen or the inline row. */
    private fun openTrackEffects() {
        device.tapFor(Anchors.TIMELINE_TRACK_MENU_FIRST, By.res(Anchors.TIMELINE_TRACK_EFFECTS))
        device.tapFor(Anchors.TIMELINE_TRACK_EFFECTS, By.res(Anchors.EFFECTS_SECTION))
        device.settle()
    }

    private fun closeTrackEffects() {
        device.reach(Anchors.TIMELINE_SETTINGS_CLOSE, below = false)
        device.tapFor(Anchors.TIMELINE_SETTINGS_CLOSE, By.res(Anchors.EFFECTS_SECTION), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    private fun openMasterEffects() {
        device.tapFor(Anchors.MIXER_MASTER_FX, By.res(Anchors.MASTER_EFFECTS_ROOT))
        device.anchor(Anchors.EFFECTS_SECTION)
        device.settle()
    }

    private fun closeMasterEffects() {
        device.tapFor(Anchors.MASTER_EFFECTS_CLOSE, By.res(Anchors.MASTER_EFFECTS_ROOT), gone = true)
        device.anchor(Anchors.TIMELINE_ROOT)
    }

    /** "Add effect" → [type]; then the new card's plot at [place], which its host brings into view once the card has grown. */
    private fun addEffect(type: String, place: Int) {
        device.reach(Anchors.EFFECTS_ADD)
        device.tapFor(Anchors.EFFECTS_ADD, By.res(Anchors.effectsPicker(type)))
        device.tapFor(Anchors.effectsPicker(type), By.res(Anchors.effectsPicker(type)), gone = true)
        device.reach(Anchors.effectsPlot(place), timeoutMs = CARD_TIMEOUT_MS)
        device.settle()
    }

    /**
     * Every effect of the rack on show, removed through its card's menu; the next card takes the first place. The
     * rack is looked at from its header: a card above or below what the host shows has no node to find.
     */
    private fun removeEveryEffect() {
        // The first card's row well inside what the host shows: a menu button that peeks out at an edge is found and
        // its tap is not (the inline row on a desktop window, 2026-11-30: the tap went to the overview strip under it).
        device.bringToTop(Anchors.EFFECTS_SECTION)
        repeat(MAX_EFFECTS) { removed ->
            if (!device.hasObject(By.res(Anchors.effectsCard(0)))) device.bringToTop(Anchors.EFFECTS_SECTION)
            if (!device.wait(Until.hasObject(By.res(Anchors.effectsCard(0))), SHORT_WAIT_MS)) {
                if (removed > 0) Log.i(Anchors.LOG_TAG, "screenshot matrix: removed $removed effect(s) from this rack")
                return
            }
            device.reach(Anchors.effectsCardMenu(0), below = false)
            device.tapFor(Anchors.effectsCardMenu(0), By.res(Anchors.effectsCardMenuEntry(0, REMOVE)))
            device.tapFor(Anchors.effectsCardMenuEntry(0, REMOVE), By.res(Anchors.effectsCardMenuEntry(0, REMOVE)), gone = true)
            device.settle()
        }
    }

    /** The Mixer control, in the toolbar on a wide bar and in the overflow menu on a compact one, until the sheet is [open] or gone. */
    private fun toggleMixer(open: Boolean) {
        val sheet = By.res(Anchors.MIXER_SHEET)
        if (device.hasObject(By.res(Anchors.TIMELINE_MIXER))) {
            device.tapFor(Anchors.TIMELINE_MIXER, sheet, gone = !open)
        } else {
            device.tapFor(Anchors.TIMELINE_OVERFLOW_BUTTON, By.res(Anchors.TIMELINE_OVERFLOW_MIXER))
            device.tapFor(Anchors.TIMELINE_OVERFLOW_MIXER, sheet, gone = !open)
        }
    }

    private fun closeMixerIfOpen() {
        if (device.wait(Until.hasObject(By.res(Anchors.MIXER_SHEET)), SHORT_WAIT_MS)) toggleMixer(open = false)
    }

    // --- Reaching and placing a control (EffectsJourney's `reach`, and a scroll by a measured distance) -----------------

    /**
     * The anchor [tag], with its host scrolled until it shows: first towards the host's end when the control is
     * expected [below] what shows and towards its start otherwise, then all the way back the other way.
     */
    private fun UiDevice.reach(tag: String, below: Boolean = true, timeoutMs: Long = SHORT_WAIT_MS): UiObject2 {
        val target = By.res(tag)
        wait(Until.findObject(target), timeoutMs)?.let { return clearOfEdges(target) ?: it }
        for ((towardsEnd, swipes) in listOf(below to MAX_SCROLLS, !below to MAX_SCROLLS * 2)) {
            repeat(swipes) {
                val page = rackHost().height() / 3
                scrollBy(if (towardsEnd) page else -page)
                findObject(target)?.let { return clearOfEdges(target) ?: it }
            }
        }
        throw AssertionError("perf anchor '$tag' not found in its rack's host after scrolling it both ways")
    }

    /**
     * A control found at an edge of what the host shows may show a sliver of itself, which has a node and takes no
     * tap: one short scroll moves it in. Controls outside the scrolling part (a screen's title row) are left alone.
     */
    private fun UiDevice.clearOfEdges(target: BySelector): UiObject2? {
        val bounds = findObject(target)?.visibleBounds ?: return null
        val viewport = rackViewport()
        val step = px(CUT_STEP_DP)
        val inside = bounds.top >= viewport.top - 1 && bounds.bottom <= viewport.bottom + 1
        when {
            !inside || bounds.height() >= step -> Unit
            bounds.bottom >= viewport.bottom - 1 -> scrollBy(step)
            bounds.top <= viewport.top + 1 -> scrollBy(-step)
        }
        return findObject(target)
    }

    /**
     * Scrolls the rack's host until the control [tag] stands at the top of what the host shows, whole, as far as the
     * host goes: a card's picture then starts at its header, and in a short window, where a card is as tall as what
     * its host shows, the card stands in it whole. UiAutomator reports the part of a control on show, so one that
     * touches the top edge may be cut by it: its whole height is learned while it stands clear of the edge (it is
     * first moved down into the open when it has not been seen so), and at the edge it counts as placed when it shows
     * that height. A scroll that moves nothing has met the host's end, and the control stays where it stands.
     */
    private fun UiDevice.bringToTop(tag: String) {
        var whole = 0
        var before: Rect? = null
        repeat(PLACE_TRIES) {
            val bounds = (findObject(By.res(tag)) ?: reach(tag, below = false)).visibleBounds
            if (bounds == before) return
            before = bounds
            val edge = rackViewport().top
            if (bounds.top > edge + 1) {
                whole = max(whole, bounds.height())
                val distance = bounds.top - edge
                if (distance <= px(PLACE_TOLERANCE_DP)) return
                scrollBy(distance)
            } else {
                if (whole > 0 && bounds.height() >= whole - 1) return
                scrollBy(if (whole > 0) bounds.height() - whole else -px(CUT_STEP_DP))
            }
        }
    }

    /**
     * Moves the host's content up by [distance] pixels (down for a negative one) with drags along its page margin,
     * where no knob, handle or slider takes them, of at most a third of the host's height each. A drag is longer than
     * the distance by the touch slop, which the scroll does not follow, and its last segment stays in place, so the
     * finger lifts at rest and nothing flings on.
     */
    private fun UiDevice.scrollBy(distance: Int) {
        val host = rackHost()
        val x = host.left + px(MARGIN_DP)
        val slop = ViewConfiguration.get(instrumentation.context).scaledTouchSlop
        val most = host.height() / 3
        var left = distance
        while (left != 0) {
            val step = left.coerceIn(-most, most)
            val travel = if (step > 0) step + slop else step - slop
            val from = host.centerY() + travel / 2
            swipe(arrayOf(Point(x, from), Point(x, from - travel), Point(x, from - travel)), SCROLL_STEPS)
            settle()
            left -= step
        }
    }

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

    /**
     * The part of the host its content scrolls in and shows: the screens' form under their title row, the Timeline's
     * track list, down to the overview strip or the transport bar where one of them lies over the list's end.
     */
    private fun UiDevice.rackViewport(): Rect {
        val screen = findObject(By.res(Anchors.MASTER_EFFECTS_ROOT)) ?: findObject(By.res(Anchors.TRACK_SETTINGS_ROOT))
        val scrolling = screen?.findObject(By.scrollable(true)) ?: screen ?: findObject(By.res(Anchors.TIMELINE_TRACKS))
        val viewport = Rect((scrolling ?: anchor(Anchors.TIMELINE_ROOT)).visibleBounds)
        for (bar in listOf(Anchors.TIMELINE_OVERVIEW, TRANSPORT_BAR)) {
            val top = findObject(By.res(bar))?.visibleBounds?.top ?: continue
            if (top > viewport.top && top < viewport.bottom) viewport.bottom = top
        }
        return viewport
    }

    private fun UiDevice.px(dp: Float): Int = (dp * instrumentation.context.resources.displayMetrics.density).toInt()

    private companion object {
        /** The instrumentation argument that asks for the captures and names their prefix; without it the class is skipped. */
        const val PREFIX_ARGUMENT = "tembra.screenshots"

        /** Optional: the states to take, comma separated; every state of the window when absent. */
        const val STATES_ARGUMENT = "tembra.screenshots.states"

        /** Optional, for a desktop: the bounds in pixels to give the app's free-form window, `left,top,right,bottom`. */
        const val WINDOW_ARGUMENT = "tembra.screenshots.window"

        /** Optional: `1` lets the run remove the effects it meets on the demo's first track and on the master. */
        const val CLEAR_ARGUMENT = "tembra.screenshots.clear"

        /** The app's line in `am stack list`. */
        val TASK_LINE = Regex("""taskId=(\d+): ${Regex.escape(PerfMetrics.PACKAGE)}/\S+ bounds=\[(\d+),(\d+)]\[(\d+),(\d+)]""")

        /** Under the test package's `files/`. */
        const val DIRECTORY = "screenshots"

        const val ACTIVITY = "audio.tembra.android.MainActivity"
        const val DEVELOPER_VIEW_EXTRA = "tembra.developer.view"
        const val DEMO_ACTION = "com.android.systemui.demo"

        /** `CurveGalleryTestTags.ROOT`. */
        const val GALLERY_ROOT = "devtools.curveGallery"

        /** The transport bar's own tag (`TransportTestTags`), under the track list and the nested screens. */
        const val TRANSPORT_BAR = "transport.bar"

        const val PICKER = "effects-picker"
        const val RACK = "effects-rack"
        const val INLINE = "effects-inline"
        const val LANDSCAPE = "effects-landscape"
        const val MIXER_FX = "mixer-fx"
        const val MASTER = "effects-master"
        const val LARGEST_FONT = "effects-largest-font"

        /** Taken only when named among the states, and then alone: the racks as the device holds them ([asFound]). */
        const val AS_FOUND = "effects-as-found"

        /** Taken only when named among the states: the demo playing through a reverb on its first track ([playing]). */
        const val PLAYING = "effects-playing"

        /** How long the demo plays before its picture is taken and it is paused. */
        const val PLAY_MILLIS = 3_000L
        const val PLAY_TIMEOUT_MS = 10_000L

        /** "Allow" in the system's permission dialog (the permission controller's own id). */
        const val ALLOW_NOTIFICATIONS = "com.android.permissioncontroller:id/permission_allow_button"

        /** Also the developer view's launch argument. */
        const val GALLERY = "curve-gallery"

        // Wire names of the effect types, in the order the cards are added; a card menu's row.
        const val EQ = "eq"
        const val COMPRESSOR = "compressor"
        const val REVERB = "reverb"
        val TYPES = listOf("distortion", EQ, COMPRESSOR, REVERB, "delay")
        const val REMOVE = "remove"

        /** Feature 014's set (contracts/pads-ui.md §11), asked for as `-e tembra.screenshots.states pads` or by name. */
        const val PADS_SET = "pads"
        const val PADS_EMPTY = "padsEmpty"
        const val PADS_FOCUS = "padsFocus"
        const val PADS_FOCUS_LANDSCAPE = "padsFocusLandscape"
        const val PADS_FOCUS_LEVEL = "padsFocusLevel"
        const val PADS_GRID = "padsGrid"
        const val PADS_FOCUS_TABLET = "padsFocusTablet"
        const val PADS_TWO_BARS = "padsTwoBars"
        const val PADS_KIT_PICKER = "padsKitPicker"
        const val PADS_BEATS = "padsBeats"
        const val PADS_THREE_FOUR = "padsThreeFour"
        const val PADS_SEVEN_EIGHT = "padsSevenEight"
        const val TIMELINE_DRUM_COMPACT = "timelineDrumCompact"
        const val TIMELINE_DRUM_EXPANDED = "timelineDrumExpanded"
        const val PADS_LARGEST_FONT = "padsLargestFont"
        val PADS_STATES = setOf(
            PADS_EMPTY, PADS_FOCUS, PADS_FOCUS_LANDSCAPE, PADS_FOCUS_LEVEL, PADS_GRID, PADS_FOCUS_TABLET, PADS_TWO_BARS,
            PADS_KIT_PICKER, PADS_BEATS, PADS_THREE_FOUR, PADS_SEVEN_EIGHT, TIMELINE_DRUM_COMPACT, TIMELINE_DRUM_EXPANDED,
            PADS_LARGEST_FONT,
        )

        /** Pads' tags the journeys' anchors do not name (`PadsTestTags`). */
        const val FORM_GRID = "pads.form.grid"
        const val PADS_CONTROL_PREFIX = "pads.control."
        const val PADS_OVERFLOW_PREFIX = "pads.overflow."
        const val PADS_OVERFLOW_SHEET = "pads.overflowSheet"
        const val BEATS_ID = "beats"
        const val LENGTH_ID = "length"
        const val FIRST_KIT = "studio"

        /** The metronome sheet's signature menu (`TimelineTestTags.METRONOME_SHEET_SIGNATURE`) and three of its entries. */
        const val METRONOME_SIGNATURE = "timeline.metronomeSheet.signature"
        const val THREE_FOUR = "3-4"
        const val SEVEN_EIGHT = "7-8"
        const val FOUR_FOUR = "4-4"

        /** A track header's menu button, its "Delete" and the dialog's confirmation. */
        const val TRACK_MENU_PREFIX = "timeline.track.menu."
        const val TRACK_MENU_DELETE = "timeline.track.menu.delete"
        const val DELETE_CONFIRM = "dialog.deleteTrack.confirm"
        const val MAX_TRACKS = 12
        const val MAX_DRUM_TRACKS = 4
        const val LIST_SWIPE_STEPS = 10
        const val SHEET_TIMEOUT_MS = 2_000L

        /** The window size classes' bounds (width): compact under 600 dp, expanded from 840 dp. */
        const val COMPACT_BELOW_DP = 600f
        const val EXPANDED_FROM_DP = 840f

        /** The largest size the system's font setting offers. */
        const val LARGEST_FONT_SCALE = 2.0f

        /** A window whose shorter side is under 600 dp is a phone's. */
        const val PHONE_MAX_DP = 600f

        /** A debug build on an emulator takes its time to start. */
        const val LAUNCH_TIMEOUT_MS = 60_000L
        const val READY_TIMEOUT_MS = 20_000L
        const val CARD_TIMEOUT_MS = 3_000L
        const val SHORT_WAIT_MS = 500L
        const val SETTLE_MS = 300L
        const val RELAYOUT_MS = 2_000L

        /** After the UI reads idle: a ripple fades and a scrollbar hides before the picture is taken. */
        const val SHOT_REST_MS = 1_200L

        /** Each segment of a scroll of the host: 200 ms on the way, 200 ms at rest before the finger lifts. */
        const val SCROLL_STEPS = 40
        const val MAX_SCROLLS = 6
        const val MAX_BACKS = 6

        /** A rack holds eight effects. */
        const val MAX_EFFECTS = 8

        /** Inside the screens' 16 dp page margin. */
        const val MARGIN_DP = 8f

        /** How far a control that touches the top edge is moved down to be seen whole: more than a card's header row. */
        const val CUT_STEP_DP = 72f

        /** How far under the top edge a placed control may stand. */
        const val PLACE_TOLERANCE_DP = 2f
        const val PLACE_TRIES = 6

        /** The scroll that tells a card cut by the lower edge from one that ends at it: more than the placing's tolerance. */
        const val PROBE_DP = 12f

        /** How much of the track above the inline row its picture shows. */
        const val LANE_PEEK_DP = 96f

        /** The play button's glyph while the project plays (`PlayPauseButton`: `<tag>.icon.<glyph>`). */
        const val PAUSE_GLYPH = "${Anchors.TRANSPORT_PLAY}.icon.PauseFilled"

        /** A row of an open menu or picker: a track's menu, the effect picker, a card's menu or its presets list. */
        val POPUP_ROW: Pattern = Pattern.compile("""timeline\.track\.menu\.[a-zA-Z]+|effects\.picker\.[a-z]+|effects\.card\.menu\.\d+\.[a-zA-Z]+|effects\.card\.presets\.\d+\.\d+""")
    }
}
