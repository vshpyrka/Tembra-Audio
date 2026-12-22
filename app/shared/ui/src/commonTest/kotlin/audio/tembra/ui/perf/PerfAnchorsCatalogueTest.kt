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
        // The metronome sheet's switch (2026-12-03) is the ninety-third. Feature 014 (the drum sequencer) adds 34 fixed
        // names and 16 families, feature 015 (automation) 11 fixed names and 12 families.
        assertEquals(166, PerfAnchors.all.size)
    }

    @Test
    fun theAutomationControlsAreAnchors() {
        // Feature 015 (contracts/automation-ui.md §13): 11 fixed names and 12 families, the families listed in `all` by
        // their first instance.
        val fixed = listOf(
            PerfAnchors.TIMELINE_TRACK_MENU_AUTOMATION to "timeline.track.menu.automation",
            PerfAnchors.TIMELINE_OVERFLOW_MASTER_AUTOMATION to "timeline.toolbar.overflow.masterAutomation",
            PerfAnchors.AUTOMATION_LANE_MASTER to "automation.lane.master",
            PerfAnchors.AUTOMATION_BAR_LOWER to "automation.bar.lower",
            PerfAnchors.AUTOMATION_BAR_RAISE to "automation.bar.raise",
            PerfAnchors.AUTOMATION_BAR_EARLIER to "automation.bar.earlier",
            PerfAnchors.AUTOMATION_BAR_LATER to "automation.bar.later",
            PerfAnchors.AUTOMATION_BAR_DELETE to "automation.bar.delete",
            PerfAnchors.AUTOMATION_NOTICE_SHOW to "automation.notice.show",
            PerfAnchors.AUTOMATION_NOTICE_TURN_ON to "automation.notice.turnOn",
            PerfAnchors.AUTOMATION_NOTICE_UNDO to "automation.notice.undo",
        )
        val indexed = listOf(
            PerfAnchors.automationLane(0) to "automation.lane.0",
            PerfAnchors.automationSetting(0) to "automation.lane.0.setting",
            PerfAnchors.automationSwitch(0) to "automation.lane.0.switch",
            PerfAnchors.automationRecord(0) to "automation.lane.0.record",
            PerfAnchors.automationMenu(0) to "automation.lane.0.menu",
            PerfAnchors.automationClose(0) to "automation.lane.0.close",
            PerfAnchors.automationLaneMenuEntry("selectAll") to "automation.lane.menu.selectAll",
            PerfAnchors.automationListEntry("volume") to "automation.list.volume",
            PerfAnchors.automationListEffect(0) to "automation.list.effect.0",
            PerfAnchors.automationPoint(0, 0) to "automation.lane.0.point.0",
            PerfAnchors.automationBend(0, 0) to "automation.lane.0.bend.0",
            PerfAnchors.automationControlMenuEntry("show") to "automation.control.menu.show",
        )
        assertEquals(11, fixed.size)
        assertEquals(12, indexed.size)
        for ((anchor, name) in fixed + indexed) {
            assertEquals(name, anchor)
            assertTrue(anchor in PerfAnchors.all, "$name is missing from PerfAnchors.all")
        }
        // The row, the place and the names reach the tag as they are given.
        assertEquals("automation.lane.3", PerfAnchors.automationLane(3))
        assertEquals("automation.lane.3.close", PerfAnchors.automationClose(3))
        assertEquals("automation.lane.menu.clear", PerfAnchors.automationLaneMenuEntry("clear"))
        assertEquals("automation.lane.menu.addPoint", PerfAnchors.automationLaneMenuEntry("addPoint"))
        assertEquals("automation.list.effect.0.mix", PerfAnchors.automationListEntry("effect.0.mix"))
        assertEquals("automation.list.effect.2", PerfAnchors.automationListEffect(2))
        assertEquals("automation.lane.0.point.2", PerfAnchors.automationPoint(0, 2))
        assertEquals("automation.lane.0.bend.1", PerfAnchors.automationBend(0, 1))
        assertEquals("automation.control.menu.record", PerfAnchors.automationControlMenuEntry("record"))
        assertEquals("automation.control.menu.switch", PerfAnchors.automationControlMenuEntry("switch"))
        assertEquals("automation.control.menu.clear", PerfAnchors.automationControlMenuEntry("clear"))
    }

    @Test
    fun theDrumSequencerControlsAreAnchors() {
        // Feature 014 (contracts/perf-instrumentation.md "Anchors"): 34 fixed names and 16 families, the families listed
        // in `all` by their first instance.
        val fixed = listOf(
            PerfAnchors.NAV_PADS to "nav.item.pads",
            PerfAnchors.PADS_ROOT to "screen.pads",
            PerfAnchors.PADS_OPEN_PROJECTS to "pads.empty.openProjects",
            PerfAnchors.PADS_ADD_DRUM_TRACK to "pads.empty.addDrumTrack",
            PerfAnchors.PADS_ADD_PATTERN to "pads.empty.addPattern",
            PerfAnchors.PADS_PICKER to "pads.toolbar.picker",
            PerfAnchors.PADS_PICKER_ADD to "pads.picker.addPattern",
            PerfAnchors.PADS_PICKER_DUPLICATE to "pads.picker.duplicate",
            PerfAnchors.PADS_UNDO to "pads.toolbar.undo",
            PerfAnchors.PADS_REDO to "pads.toolbar.redo",
            PerfAnchors.PADS_TEMPO to "pads.toolbar.tempo",
            PerfAnchors.PADS_OVERFLOW to "pads.toolbar.overflow",
            PerfAnchors.PADS_KIT to "pads.kit",
            PerfAnchors.PADS_MODE_STEPS to "pads.mode.steps",
            PerfAnchors.PADS_MODE_LEVEL to "pads.mode.level",
            PerfAnchors.PADS_LOOP to "pads.loop",
            PerfAnchors.PADS_FOLLOW to "pads.follow",
            PerfAnchors.PADS_SWING to "pads.swing",
            PerfAnchors.PADS_LENGTH to "pads.length",
            PerfAnchors.PADS_BEATS to "pads.beats",
            PerfAnchors.PADS_CLEAR to "pads.clearPattern",
            PerfAnchors.PADS_PLACEMENT to "pads.placement",
            PerfAnchors.PADS_PLACEMENT_SHORTER to "pads.placement.shorter",
            PerfAnchors.PADS_PLACEMENT_LONGER to "pads.placement.longer",
            PerfAnchors.PADS_OVERVIEW to "pads.overview",
            PerfAnchors.PADS_STEPS to "pads.steps",
            PerfAnchors.TIMELINE_ADD_TRACK_AUDIO to "timeline.addTrack.audio",
            PerfAnchors.TIMELINE_ADD_TRACK_DRUM to "timeline.addTrack.drum",
            PerfAnchors.TIMELINE_TRACK_MENU_PADS to "timeline.track.menu.pads",
            PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN to "timeline.track.menu.addPattern",
            PerfAnchors.TIMELINE_PATTERN_CLIP_FIRST to "timeline.patternClip.first",
            PerfAnchors.TIMELINE_PATTERN_HANDLE to "timeline.patternClip.handle",
            PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN to "timeline.toolbar.overflow.editPattern",
            PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE to "timeline.toolbar.overflow.duplicate",
        )
        val indexed = listOf(
            PerfAnchors.padsSound("kick") to "pads.sound.kick",
            PerfAnchors.padsSoundMute("kick") to "pads.sound.mute.kick",
            PerfAnchors.padsSoundSolo("kick") to "pads.sound.solo.kick",
            PerfAnchors.padsSoundLevel("kick") to "pads.sound.level.kick",
            PerfAnchors.padsSoundMenu("kick") to "pads.sound.menu.kick",
            PerfAnchors.padsSoundMenuEntry("kick", "clear") to "pads.sound.menu.kick.clear",
            PerfAnchors.padsStep("kick", 0) to "pads.step.kick.0",
            PerfAnchors.padsStepMenuEntry("remove") to "pads.step.menu.remove",
            PerfAnchors.padsBar(0) to "pads.bar.0",
            PerfAnchors.padsKitEntry("studio") to "pads.kit.studio",
            PerfAnchors.padsLengthEntry(1) to "pads.length.1",
            PerfAnchors.padsBeat(0) to "pads.beats.0",
            PerfAnchors.padsPickerEntry(0) to "pads.picker.0",
            PerfAnchors.timelinePadsButton(0) to "timeline.track.pads.0",
            PerfAnchors.timelinePatternClip(0) to "timeline.patternClip.0",
            PerfAnchors.timelinePatternMenuEntry("edit") to "timeline.patternClip.menu.edit",
        )
        assertEquals(34, fixed.size)
        assertEquals(16, indexed.size)
        for ((anchor, name) in fixed + indexed) {
            assertEquals(name, anchor)
            assertTrue(anchor in PerfAnchors.all, "$name is missing from PerfAnchors.all")
        }
        // The sound, the place and the names reach the tag as they are given.
        assertEquals("pads.step.closedHat.15", PerfAnchors.padsStep("closedHat", 15))
        assertEquals("pads.sound.menu.snare.fill4", PerfAnchors.padsSoundMenuEntry("snare", "fill4"))
        assertEquals("pads.step.menu.accent", PerfAnchors.padsStepMenuEntry("accent"))
        assertEquals("pads.kit.lofi", PerfAnchors.padsKitEntry("lofi"))
        assertEquals("pads.length.4", PerfAnchors.padsLengthEntry(4))
        assertEquals("timeline.track.pads.3", PerfAnchors.timelinePadsButton(3))
        assertEquals("timeline.patternClip.menu.split", PerfAnchors.timelinePatternMenuEntry("split"))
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
