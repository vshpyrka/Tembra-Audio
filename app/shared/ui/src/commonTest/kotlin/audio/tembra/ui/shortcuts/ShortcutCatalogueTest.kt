package audio.tembra.ui.shortcuts

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The single source of every shortcut (feature 011, spec FR-017 to FR-023, FR-018a; contracts/keyboard-shortcuts.md):
 * no chord is listed twice where it could fire (Everywhere plus any one destination), every entry has a label, and
 * every action is in the catalogue and has a target in the dispatcher. No chord can use Alt or Meta (both platforms
 * reserve them): [KeyChord] has no flag for either, and Command on iPad is the primary modifier.
 */
class ShortcutCatalogueTest {

    private val all = ShortcutCatalogue.all

    @Test
    fun noChordIsListedTwiceWhereItCouldFire() {
        for (scope in ShortcutScope.entries.filter { it != ShortcutScope.Everywhere }) {
            val reachable = all.filter { it.scope == ShortcutScope.Everywhere || it.scope == scope }
            val chords = reachable.flatMap { shortcut -> shortcut.chords.map { it to shortcut.action } }
            val duplicates = chords.groupBy { it.first }.filterValues { it.size > 1 }
            assertTrue(duplicates.isEmpty(), "$scope: chords listed twice: ${duplicates.keys}")
        }
    }

    @Test
    fun everyEntryHasALabelAndAChord() {
        for (shortcut in all) {
            assertTrue(shortcut.label.isNotBlank(), "${shortcut.action} has no label")
            assertTrue(shortcut.chords.isNotEmpty(), "${shortcut.action} has no chord")
        }
    }

    @Test
    fun everyActionIsInTheCatalogueOnce() {
        val listed = all.map { it.action }
        assertEquals(listed.toSet().size, listed.size, "an action is listed twice: $listed")
        assertEquals(ShortcutAction.entries.toSet(), listed.toSet(), "actions without a shortcut: ${ShortcutAction.entries - listed.toSet()}")
    }

    @Test
    fun everyActionReachesItsScopesTarget() {
        val reached = mutableListOf<ShortcutAction>()
        val targets = RecordingTargets { reached += it }
        for (action in ShortcutAction.entries) ShortcutDispatcher.dispatch(action, targets.all)
        assertEquals(ShortcutAction.entries.toList(), reached)
    }

    /** Feature 013 (spec FR-057; T120): "E" on the Timeline opens the selected track's effects: one entry, which reaches the Timeline's target. */
    @Test
    fun eIsTheTimelinesTrackEffects() {
        val entry = all.single { it.action == ShortcutAction.TrackEffects }
        assertEquals(ShortcutScope.Timeline, entry.scope)
        assertEquals(listOf(KeyChord(ChordKey.Character('e'))), entry.chords)
        assertEquals("Open effects", entry.label)
        val platform = ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)
        val e = KeyInput(key = Key.E, codePoint = 'e'.code, ctrl = false, meta = false, shift = false, alt = false, down = true)
        assertEquals(ShortcutAction.TrackEffects, ShortcutCatalogue.match(e, ShortcutScope.Timeline, platform))
        val reached = mutableListOf<ShortcutAction>()
        assertTrue(ShortcutDispatcher.dispatch(ShortcutAction.TrackEffects, RecordingTargets { reached += it }.all))
        assertEquals(listOf(ShortcutAction.TrackEffects), reached)
    }

    /**
     * Feature 013 (spec FR-065; T120): the keys of a focused knob or curve handle are the seven entries of the `Effects`
     * scope, listed after the mixer's, each once, none on a chord of `Everywhere`, and each reaches the `effects` target.
     */
    @Test
    fun theEffectsScopeListsTheSevenKeysOfAFocusedControl() {
        val effects = all.filter { it.scope == ShortcutScope.Effects }
        val seven = listOf(
            ShortcutAction.EffectStepUp to Key.DirectionUp, ShortcutAction.EffectStepDown to Key.DirectionDown,
            ShortcutAction.EffectStepLeft to Key.DirectionLeft, ShortcutAction.EffectStepRight to Key.DirectionRight,
            ShortcutAction.EffectPageUp to Key.PageUp, ShortcutAction.EffectPageDown to Key.PageDown,
            ShortcutAction.EffectHome to Key.MoveHome,
        )
        assertEquals(seven.map { (action, key) -> action to listOf(KeyChord(ChordKey.Named(key))) }, effects.map { it.action to it.chords })
        assertEquals(ShortcutScope.Mixer.ordinal + 1, ShortcutScope.Effects.ordinal, "the sheet lists the effects' keys after the mixer's")
        val everywhere = all.filter { it.scope == ShortcutScope.Everywhere }.flatMap { it.chords }.toSet()
        assertTrue(effects.flatMap { it.chords }.none { it in everywhere }, "a key of a focused control is a chord of Everywhere")
        val reached = mutableListOf<ShortcutAction>()
        val targets = ShortcutTargets(effects = RecordingTargets { reached += it }.all.effects)
        for ((action, _) in seven) assertTrue(ShortcutDispatcher.dispatch(action, targets), "$action reached no target")
        assertEquals(seven.map { it.first }, reached)
        // With no control focused, no key of the scope acts.
        for ((action, _) in seven) assertTrue(!ShortcutDispatcher.dispatch(action, ShortcutTargets()), "$action acted without a target")
    }

    @Test
    fun theDestinationChordsArePrimaryOneToSixAndTheSheetIsPrimarySlash() {
        val open = all.filter { it.scope == ShortcutScope.Everywhere }.associate { it.action to it.chords.first() }
        // Feature 014: Pads is the fourth destination and takes 4; Projects and Profile move to 5 and 6.
        val digits = listOf(
            ShortcutAction.OpenTimeline, ShortcutAction.OpenTuner, ShortcutAction.OpenMetronome, ShortcutAction.OpenPads,
            ShortcutAction.OpenProjects, ShortcutAction.OpenProfile,
        )
        digits.forEachIndexed { index, action ->
            assertEquals(KeyChord(ChordKey.Character('1' + index), primary = true), open.getValue(action), "$action")
        }
        assertEquals(KeyChord(ChordKey.Character('/'), primary = true), open.getValue(ShortcutAction.ShowShortcuts))
        // Escape, and ⌘. for the iPad's menu bar, where UIKit keeps Escape from the app.
        assertEquals(
            listOf(KeyChord(ChordKey.Named(Key.Escape)), KeyChord(ChordKey.Character('.'), primary = true)),
            all.single { it.action == ShortcutAction.CloseOverlay }.chords,
        )
    }

    /**
     * Feature 014 (spec FR-066; contracts/pads-ui.md §8; T125): the drum sequencer's scope, titled "Pads" and listed after
     * the Metronome's as the navigation orders them, holds the step field's keys and the screen's L, M and O, each once,
     * none on a chord of `Everywhere`; each reaches the `pads` target, and none acts without one.
     */
    @Test
    fun thePadsScopeListsTheStepFieldsKeysAndLoopMuteAndSolo() {
        assertEquals("Pads", ShortcutCopy.scopeTitle(ShortcutScope.Pads))
        assertEquals(ShortcutScope.Metronome.ordinal + 1, ShortcutScope.Pads.ordinal, "the sheet lists Pads after the Metronome")
        fun named(key: Key, other: Key? = null) = listOfNotNull(key, other).map { KeyChord(ChordKey.Named(it)) }
        fun char(c: Char) = listOf(KeyChord(ChordKey.Character(c)))
        val keys = listOf(
            ShortcutAction.PadsCursorLeft to named(Key.DirectionLeft),
            ShortcutAction.PadsCursorRight to named(Key.DirectionRight),
            ShortcutAction.PadsSoundUp to named(Key.DirectionUp),
            ShortcutAction.PadsSoundDown to named(Key.DirectionDown),
            ShortcutAction.PadsCursorFirst to named(Key.MoveHome),
            ShortcutAction.PadsCursorLast to named(Key.MoveEnd),
            ShortcutAction.PadsTapStep to named(Key.Enter, Key.NumPadEnter),
            ShortcutAction.PadsSoft to char('1'),
            ShortcutAction.PadsNormal to char('2'),
            ShortcutAction.PadsAccent to char('3'),
            ShortcutAction.PadsRemoveHit to named(Key.Delete, Key.Backspace),
            ShortcutAction.PadsBarBack to named(Key.PageUp),
            ShortcutAction.PadsBarForward to named(Key.PageDown),
            ShortcutAction.PadsLoop to char('l'),
            ShortcutAction.PadsMute to char('m'),
            ShortcutAction.PadsSolo to char('o'),
        )
        assertEquals(keys, all.filter { it.scope == ShortcutScope.Pads }.map { it.action to it.chords })
        val everywhere = all.filter { it.scope == ShortcutScope.Everywhere }.flatMap { it.chords }.toSet()
        assertTrue(keys.flatMap { it.second }.none { it in everywhere }, "a key of Pads is a chord of Everywhere")
        val reached = mutableListOf<ShortcutAction>()
        val targets = ShortcutTargets(pads = RecordingTargets { reached += it }.all.pads)
        for ((action, _) in keys) assertTrue(ShortcutDispatcher.dispatch(action, targets), "$action reached no target")
        assertEquals(keys.map { it.first }, reached)
        for ((action, _) in keys) assertTrue(!ShortcutDispatcher.dispatch(action, ShortcutTargets()), "$action acted without a target")
    }

    /**
     * Feature 014 (spec FR-018, FR-020, FR-023; T125): the selected pattern clip's keys are the Timeline's, named as its
     * menu names them: Enter "Edit pattern", "]" "Longer by one bar", "[" "Shorter by one bar" and the primary modifier
     * with D "Duplicate", which the iPad's menu bar serves; each reaches the Timeline's target.
     */
    @Test
    fun theTimelineListsThePatternClipsKeys() {
        val expected = listOf(
            Triple(ShortcutAction.TimelineEditPattern, "Edit pattern", listOf(KeyChord(ChordKey.Named(Key.Enter)), KeyChord(ChordKey.Named(Key.NumPadEnter)))),
            Triple(ShortcutAction.TimelinePatternLonger, "Longer by one bar", listOf(KeyChord(ChordKey.Character(']')))),
            Triple(ShortcutAction.TimelinePatternShorter, "Shorter by one bar", listOf(KeyChord(ChordKey.Character('[')))),
            Triple(ShortcutAction.TimelineDuplicate, "Duplicate", listOf(KeyChord(ChordKey.Character('d'), primary = true))),
        )
        for ((action, label, chords) in expected) {
            val entry = all.single { it.action == action }
            assertEquals(ShortcutScope.Timeline, entry.scope, "$action")
            assertEquals(label, entry.label)
            assertEquals(chords, entry.chords, "$action")
        }
        assertEquals(KeyChord(ChordKey.Character('d'), primary = true), all.single { it.action == ShortcutAction.TimelineDuplicate }.menuChord)
        val reached = mutableListOf<ShortcutAction>()
        for ((action, _, _) in expected) assertTrue(ShortcutDispatcher.dispatch(action, RecordingTargets { reached += it }.all))
        assertEquals(expected.map { it.first }, reached)
        val platform = ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)
        val bracket = KeyInput(key = Key.RightBracket, codePoint = 0, ctrl = false, meta = false, shift = false, alt = false, down = true)
        assertEquals(ShortcutAction.TimelinePatternLonger, ShortcutCatalogue.match(bracket, ShortcutScope.Timeline, platform), "a bracket whose key reports no character")
    }

    @Test
    fun theIpadMenuServesEachEntrysFirstCommandChordAndComposeTheRest() {
        // A menu item has one key equivalent: Redo's ⇧⌘Z is the menu's, its ⌘Y stays with Compose; plain keys are Compose's.
        val ipad = ShortcutPlatform(PrimaryModifier.Meta, menuServesPrimaryChords = true)
        fun key(key: Key, char: Char, meta: Boolean = false, shift: Boolean = false) =
            KeyInput(key = key, codePoint = char.code, ctrl = false, meta = meta, shift = shift, alt = false, down = true)
        assertEquals(null, ShortcutCatalogue.match(key(Key.Z, 'z', meta = true, shift = true), ShortcutScope.Timeline, ipad))
        assertEquals(null, ShortcutCatalogue.match(key(Key.Z, 'z', meta = true), ShortcutScope.Timeline, ipad))
        assertEquals(ShortcutAction.TimelineRedo, ShortcutCatalogue.match(key(Key.Y, 'y', meta = true), ShortcutScope.Timeline, ipad))
        assertEquals(ShortcutAction.TimelineSplit, ShortcutCatalogue.match(key(Key.S, 's'), ShortcutScope.Timeline, ipad))
        val menu = all.mapNotNull { shortcut -> shortcut.menuChord?.let { shortcut.action to it } }
        assertTrue(menu.all { (_, chord) -> chord.primary }, "a menu chord without Command")
        assertEquals(all.count { shortcut -> shortcut.chords.any { it.primary } }, menu.size)
    }

    /** Profile is hidden in every build (the owner's decision of 2026-12-27), so nothing lists its chord. */
    @Test
    fun withTheDrumSequencerShownEveryEntryButOpenProfileIsListed() {
        assertEquals(all.filter { it.action != ShortcutAction.OpenProfile }, ShortcutCatalogue.shown(drumSequencer = true))
    }

    /**
     * The drum sequencer hidden (release builds, the owner's decision of 2026-12-25): no key leads into Pads and the
     * sheet, the iPad's menu bar and Android's Meta+/ list nothing of it; the pattern clip keys that edit the Timeline
     * (longer, shorter, duplicate) stay, and the digits keep their places.
     */
    @Test
    fun withTheDrumSequencerHiddenNoEntryLeadsIntoIt() {
        val shown = ShortcutCatalogue.shown(drumSequencer = false)
        val padsOwn = all.filter { it.scope == ShortcutScope.Pads }.map { it.action }
        assertTrue(padsOwn.isNotEmpty())
        assertEquals((padsOwn + ShortcutAction.OpenPads + ShortcutAction.TimelineEditPattern + ShortcutAction.OpenProfile).toSet(), (all - shown.toSet()).map { it.action }.toSet())
        assertEquals(all.filter { it in shown }, shown, "the order is the catalogue's")
        val digits = shown.filter { it.scope == ShortcutScope.Everywhere }.associate { it.action to it.chords.first() }
        assertEquals(KeyChord(ChordKey.Character('5'), primary = true, shift = false), digits[ShortcutAction.OpenProjects])
    }
}
