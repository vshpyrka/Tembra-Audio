package audio.tembra.ui.shortcuts

import androidx.compose.ui.input.key.Key
import audio.tembra.ui.profile.ProfileShown
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * The single source of every shortcut (feature 011, spec FR-017 to FR-023, FR-018a; contracts/keyboard-shortcuts.md):
 * the shell's and the destinations' key handlers, the shortcut sheet, Android's system list and the iPad's menu bar all
 * read it. Chords written with Ctrl are Command on iPad. The Timeline's entries are feature 009's keys (FR-057).
 */
object ShortcutCatalogue {
    private fun char(c: Char, primary: Boolean = false, shift: Boolean = false) = KeyChord(ChordKey.Character(c), primary, shift)
    private fun named(key: Key, primary: Boolean = false, shift: Boolean = false) = KeyChord(ChordKey.Named(key), primary, shift)
    private fun entry(scope: ShortcutScope, action: ShortcutAction, label: String, vararg chords: KeyChord) = Shortcut(chords.toList(), scope, action, label)

    val all: ImmutableList<Shortcut> = persistentListOf(
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenTimeline, ShortcutCopy.openTimeline, char('1', primary = true)),
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenTuner, ShortcutCopy.openTuner, char('2', primary = true)),
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenMetronome, ShortcutCopy.openMetronome, char('3', primary = true)),
        // The digits follow the navigation's order: Pads took 4 with feature 014, and Projects and Profile moved up.
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenPads, ShortcutCopy.openPads, char('4', primary = true)),
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenProjects, ShortcutCopy.openProjects, char('5', primary = true)),
        entry(ShortcutScope.Everywhere, ShortcutAction.OpenProfile, ShortcutCopy.openProfile, char('6', primary = true)),
        entry(ShortcutScope.Everywhere, ShortcutAction.ShowShortcuts, ShortcutCopy.showShortcuts, char('/', primary = true)),
        // Escape, and Apple's cancel chord: on iPad UIKit keeps Escape from the app, so the menu bar serves ⌘. (research R6).
        entry(ShortcutScope.Everywhere, ShortcutAction.CloseOverlay, ShortcutCopy.closeOverlay, named(Key.Escape), char('.', primary = true)),

        entry(ShortcutScope.Timeline, ShortcutAction.TimelinePlayPause, ShortcutCopy.playPause, named(Key.Spacebar)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineSkipToStart, ShortcutCopy.skipToStart, named(Key.MoveHome)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineStepBack, ShortcutCopy.stepBack, named(Key.DirectionLeft)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineStepForward, ShortcutCopy.stepForward, named(Key.DirectionRight)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineBarBack, ShortcutCopy.barBack, named(Key.DirectionLeft, shift = true)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineBarForward, ShortcutCopy.barForward, named(Key.DirectionRight, shift = true)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineSplit, ShortcutCopy.split, char('s')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineDeleteClip, ShortcutCopy.deleteClip, named(Key.Delete), named(Key.Backspace)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineUndo, ShortcutCopy.undo, char('z', primary = true)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineRedo, ShortcutCopy.redo, char('z', primary = true, shift = true), char('y', primary = true)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineZoomIn, ShortcutCopy.zoomIn, char('+'), char('=')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineZoomOut, ShortcutCopy.zoomOut, char('-')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineMute, ShortcutCopy.mute, char('m')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineSolo, ShortcutCopy.solo, char('o')),
        // Feature 010 (FR-028): Escape during a count-in is the timeline's own, beside the clip drag's (TimelineKeyHandling).
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineArm, ShortcutCopy.arm, char('a')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineRecord, ShortcutCopy.record, char('r')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineMonitor, ShortcutCopy.monitor, char('i')),
        // Feature 012 (FR-017, FR-029): the mixer sheet.
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineMixer, ShortcutCopy.mixer, char('x')),
        // Feature 013 (FR-057): the selected track's settings with its rack in view.
        entry(ShortcutScope.Timeline, ShortcutAction.TrackEffects, ShortcutCopy.trackEffects, char('e')),
        // Feature 014 (FR-018, FR-020, FR-023): the selected pattern clip's keys, named as its menu names them. Each
        // declines without a selected pattern clip, or while a count-in or a take runs, so the key goes on.
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineEditPattern, ShortcutCopy.editPattern, named(Key.Enter), named(Key.NumPadEnter)),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelinePatternLonger, ShortcutCopy.patternLonger, char(']')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelinePatternShorter, ShortcutCopy.patternShorter, char('[')),
        entry(ShortcutScope.Timeline, ShortcutAction.TimelineDuplicate, ShortcutCopy.duplicate, char('d', primary = true)),

        // Feature 012 (FR-028): a focused strip's keys. The fader and the knob answer their own keys first; the strip
        // serves the rest for its track, so a key on Solo or the name still reaches the fader.
        entry(ShortcutScope.Mixer, ShortcutAction.MixerFaderUp, ShortcutCopy.mixerFaderUp, named(Key.DirectionUp)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerFaderDown, ShortcutCopy.mixerFaderDown, named(Key.DirectionDown)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerKnobRight, ShortcutCopy.mixerKnobRight, named(Key.DirectionRight)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerKnobLeft, ShortcutCopy.mixerKnobLeft, named(Key.DirectionLeft)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerPageUp, ShortcutCopy.mixerPageUp, named(Key.PageUp)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerPageDown, ShortcutCopy.mixerPageDown, named(Key.PageDown)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerHome, ShortcutCopy.mixerHome, named(Key.MoveHome)),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerMute, ShortcutCopy.mixerMute, char('m')),
        entry(ShortcutScope.Mixer, ShortcutAction.MixerSolo, ShortcutCopy.mixerSolo, char('o')),

        // Feature 013 (FR-065): the keys of a focused knob or curve handle. The control resolves its own keys here and is
        // their target itself, so these entries are exactly the keys it answers.
        entry(ShortcutScope.Effects, ShortcutAction.EffectStepUp, ShortcutCopy.effectStepUp, named(Key.DirectionUp)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectStepDown, ShortcutCopy.effectStepDown, named(Key.DirectionDown)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectStepLeft, ShortcutCopy.effectStepLeft, named(Key.DirectionLeft)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectStepRight, ShortcutCopy.effectStepRight, named(Key.DirectionRight)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectPageUp, ShortcutCopy.effectPageUp, named(Key.PageUp)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectPageDown, ShortcutCopy.effectPageDown, named(Key.PageDown)),
        entry(ShortcutScope.Effects, ShortcutAction.EffectHome, ShortcutCopy.effectHome, named(Key.MoveHome)),

        entry(ShortcutScope.Tuner, ShortcutAction.TunerAutoListen, ShortcutCopy.autoListen, char('a')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerByEar, ShortcutCopy.byEar, char('e')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString1, ShortcutCopy.playString(1), char('1')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString2, ShortcutCopy.playString(2), char('2')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString3, ShortcutCopy.playString(3), char('3')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString4, ShortcutCopy.playString(4), char('4')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString5, ShortcutCopy.playString(5), char('5')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString6, ShortcutCopy.playString(6), char('6')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerPlayString7, ShortcutCopy.playString(7), char('7')),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerStopTone, ShortcutCopy.stopTone, named(Key.Spacebar)),
        entry(ShortcutScope.Tuner, ShortcutAction.TunerToggleLoop, ShortcutCopy.toggleLoop, char('l')),

        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeStartStop, ShortcutCopy.startStop, named(Key.Spacebar)),
        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeTempoUp, ShortcutCopy.tempoUp, named(Key.DirectionUp)),
        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeTempoDown, ShortcutCopy.tempoDown, named(Key.DirectionDown)),
        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeTempoUpTen, ShortcutCopy.tempoUpTen, named(Key.DirectionUp, shift = true)),
        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeTempoDownTen, ShortcutCopy.tempoDownTen, named(Key.DirectionDown, shift = true)),
        entry(ShortcutScope.Metronome, ShortcutAction.MetronomeTapTempo, ShortcutCopy.tapTempo, char('t')),

        // Feature 014 (FR-066; contracts/pads-ui.md §8): the step field's keys while it has focus, on the selected sound
        // and the cursor's step, and the screen's L, M and O wherever the focus is on Pads. Space, undo and redo are the
        // Timeline's entries, which Pads serves as well.
        entry(ShortcutScope.Pads, ShortcutAction.PadsCursorLeft, ShortcutCopy.padsCursorLeft, named(Key.DirectionLeft)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsCursorRight, ShortcutCopy.padsCursorRight, named(Key.DirectionRight)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsSoundUp, ShortcutCopy.padsSoundUp, named(Key.DirectionUp)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsSoundDown, ShortcutCopy.padsSoundDown, named(Key.DirectionDown)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsCursorFirst, ShortcutCopy.padsCursorFirst, named(Key.MoveHome)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsCursorLast, ShortcutCopy.padsCursorLast, named(Key.MoveEnd)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsTapStep, ShortcutCopy.padsTapStep, named(Key.Enter), named(Key.NumPadEnter)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsSoft, ShortcutCopy.padsSoft, char('1')),
        entry(ShortcutScope.Pads, ShortcutAction.PadsNormal, ShortcutCopy.padsNormal, char('2')),
        entry(ShortcutScope.Pads, ShortcutAction.PadsAccent, ShortcutCopy.padsAccent, char('3')),
        entry(ShortcutScope.Pads, ShortcutAction.PadsRemoveHit, ShortcutCopy.padsRemoveHit, named(Key.Delete), named(Key.Backspace)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsBarBack, ShortcutCopy.padsBarBack, named(Key.PageUp)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsBarForward, ShortcutCopy.padsBarForward, named(Key.PageDown)),
        entry(ShortcutScope.Pads, ShortcutAction.PadsLoop, ShortcutCopy.padsLoop, char('l')),
        entry(ShortcutScope.Pads, ShortcutAction.PadsMute, ShortcutCopy.padsMute, char('m')),
        entry(ShortcutScope.Pads, ShortcutAction.PadsSolo, ShortcutCopy.padsSolo, char('o')),

        entry(ShortcutScope.Projects, ShortcutAction.ProjectsFocusSearch, ShortcutCopy.focusSearch, char('f', primary = true)),
        entry(ShortcutScope.Projects, ShortcutAction.ProjectsNewProject, ShortcutCopy.newProject, char('n', primary = true)),
    )

    /**
     * The entries this build lists, in the catalogue's order: all but those that lead into a hidden destination. With the
     * drum sequencer hidden (release builds, the owner's decision of 2026-12-25) those are "Open Pads", "Edit pattern" and
     * the Pads group; the pattern clip keys that edit the Timeline stay. With Profile hidden ([ProfileShown]) it is "Open
     * Profile". The digits keep their places.
     */
    fun shown(drumSequencer: Boolean): ImmutableList<Shortcut> = all.filter { shortcut ->
        (drumSequencer || (shortcut.scope != ShortcutScope.Pads && shortcut.action !in IntoTheSequencer)) &&
            (ProfileShown || shortcut.action != ShortcutAction.OpenProfile)
    }.toImmutableList()

    private val IntoTheSequencer = setOf(ShortcutAction.OpenPads, ShortcutAction.TimelineEditPattern)

    /**
     * The action [input] stands for in [scope] (not Everywhere's), or null. Where a menu serves the primary chords
     * ([ShortcutPlatform.menuServesPrimaryChords]), each entry's [Shortcut.menuChord] is left to it, so none fires twice.
     */
    fun match(input: KeyInput, scope: ShortcutScope, platform: ShortcutPlatform): ShortcutAction? =
        all.firstOrNull { shortcut ->
            shortcut.scope == scope && shortcut.chords.any { chord ->
                chord.matches(input, platform.primary) && !(platform.menuServesPrimaryChords && chord == shortcut.menuChord)
            }
        }?.action
}
