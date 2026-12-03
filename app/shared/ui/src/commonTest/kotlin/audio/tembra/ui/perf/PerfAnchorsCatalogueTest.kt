package audio.tembra.ui.perf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The anchor list is complete, unique and made of stable dotted identifiers. */
class PerfAnchorsCatalogueTest {

    @Test
    fun anchorsAreUniqueAndWellFormed() {
        assertEquals(PerfAnchors.all.size, PerfAnchors.all.toSet().size)
        for (anchor in PerfAnchors.all) {
            assertTrue(Regex("[a-z][A-Za-z0-9]*(\\.[a-z0-9][A-Za-z0-9]*)+").matches(anchor), anchor)
        }
    }

    @Test
    fun everyJourneyControlHasAnAnchor() {
        // 36 shared, 11 from feature 010 (recording), 2 from feature 011 (windowing), 18 from feature 012 (the mixer and
        // the stress project's card), the library's grid (2026-11-13) and 23 from feature 013 (the effects). Feature 013's
        // contract counts "67 → 90": it was written before the grid's anchor made the base 68. The presets list of a card's
        // menu (T137, contracts/effects-ui.md "EffectCardMenu", amended 2026-11-16) is the twenty-fourth of feature 013.
        // The metronome sheet's switch (2026-12-03) is the ninety-third.
        assertEquals(93, PerfAnchors.all.size)
    }

    @Test
    fun theEffectsControlsAreAnchors() {
        // Feature 013 (contracts/perf-instrumentation.md "Anchors"): ten fixed names and thirteen indexed families, the
        // families listed in `all` by their first instance; and the presets list's rows (T137), the fourteenth family.
        val fixed = listOf(
            PerfAnchors.TIMELINE_TRACK_EFFECTS to "timeline.track.menu.effects",
            PerfAnchors.MIXER_MASTER_FX to "mixer.master.fx",
            PerfAnchors.EFFECTS_SECTION to "effects.section",
            PerfAnchors.EFFECTS_RACK_ON to "effects.rack.on",
            PerfAnchors.EFFECTS_UNDO to "effects.undo",
            PerfAnchors.EFFECTS_REDO to "effects.redo",
            PerfAnchors.EFFECTS_ADD to "effects.add",
            PerfAnchors.MASTER_EFFECTS_ROOT to "screen.masterEffects",
            PerfAnchors.MASTER_EFFECTS_CLOSE to "masterEffects.close",
            PerfAnchors.PROJECTS_CARD_EFFECTS_LOAD to "projects.card.effectsLoad",
        )
        val indexed = listOf(
            PerfAnchors.effectsPicker("distortion") to "effects.picker.distortion",
            PerfAnchors.effectsCard(0) to "effects.card.0",
            PerfAnchors.effectsCardHeader(0) to "effects.card.header.0",
            PerfAnchors.effectsCardOn(0) to "effects.card.on.0",
            PerfAnchors.effectsCardMenu(0) to "effects.card.menu.0",
            PerfAnchors.effectsCardMenuEntry(0, "remove") to "effects.card.menu.0.remove",
            PerfAnchors.effectsCardPreset(0, 0) to "effects.card.presets.0.0",
            PerfAnchors.effectsPlot(0) to "effects.plot.0",
            PerfAnchors.effectsHandle(0, "drive") to "effects.handle.0.drive",
            PerfAnchors.effectsKnob(0, "drive") to "effects.knob.0.drive",
            PerfAnchors.effectsChip(0, "clip") to "effects.chip.0.clip",
            PerfAnchors.effectsBand(0, 0) to "effects.band.0.0",
            PerfAnchors.effectsBandOn(0, 0) to "effects.band.on.0.0",
            PerfAnchors.effectsReduction(0) to "effects.reduction.0",
        )
        assertEquals(24, fixed.size + indexed.size)
        for ((anchor, name) in fixed + indexed) {
            assertEquals(name, anchor)
            assertTrue(anchor in PerfAnchors.all, "$name is missing from PerfAnchors.all")
        }
        // The place, the band and the names reach the tag as they are given.
        assertEquals("effects.card.menu.4.moveUp", PerfAnchors.effectsCardMenuEntry(4, "moveUp"))
        assertEquals("effects.card.presets.4.2", PerfAnchors.effectsCardPreset(4, 2))
        assertEquals("effects.handle.2.threshold", PerfAnchors.effectsHandle(2, "threshold"))
        assertEquals("effects.knob.3.preDelay", PerfAnchors.effectsKnob(3, "preDelay"))
        assertEquals("effects.chip.4.pingPong", PerfAnchors.effectsChip(4, "pingPong"))
        assertEquals("effects.band.1.2", PerfAnchors.effectsBand(1, 2))
        assertEquals("effects.band.on.1.3", PerfAnchors.effectsBandOn(1, 3))
        assertEquals("effects.picker.eq", PerfAnchors.effectsPicker("eq"))
    }

    @Test
    fun theWindowingJourneysControlsAreAnchors() {
        // Feature 011 (contracts/perf-instrumentation.md): the right-clicked clip's menu and the shortcut sheet.
        assertEquals("timeline.clip.first.menu", PerfAnchors.TIMELINE_CLIP_MENU_FIRST)
        assertEquals("shortcuts.sheet", PerfAnchors.SHORTCUT_SHEET)
        assertTrue(PerfAnchors.TIMELINE_CLIP_MENU_FIRST in PerfAnchors.all && PerfAnchors.SHORTCUT_SHEET in PerfAnchors.all)
    }
}
