package audio.tembra.engine.perf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The catalogue (`app/shared/engine/perf-catalogue.txt`) is the single source of signpost names (spec FR-012):
 * every [PerfSection] and [PerfCounter] entry has exactly one line, names are unique and of the form
 * `<family>.<camelCase>` with the family matching the entry's [PerfFamily] (`counter` for counters), and outside a
 * measurement build every generated `signpostName()` is `""` (FR-014). The Gradle task `generatePerfBuild` writes
 * [PerfCatalogueExpectation] from the same file for this test run; `generateTraceNames` keeps the C header in step.
 */
class PerfSectionCatalogueTest {

    private val lines = PerfCatalogueExpectation.LINES.map { line ->
        val fields = line.split(' ')
        assertEquals(3, fields.size, "catalogue line '$line' must be <ENUM_NAME> <family> <signpost.name>")
        Triple(fields[0], fields[1], fields[2])
    }

    @Test
    fun everySectionHasExactlyOneLineWithItsFamily() {
        for (section in PerfSection.entries) {
            val matching = lines.filter { it.first == section.name }
            assertEquals(1, matching.size, "${section.name} must have exactly one catalogue line")
            val (_, family, name) = matching.single()
            assertEquals(familyKeyword(section.family), family, "${section.name} family")
            assertTrue(name.startsWith("$family."), "${section.name}: '$name' must start with '$family.'")
            assertTrue(Regex("[a-z]+\\.[a-z][A-Za-z0-9]*").matches(name), "${section.name}: '$name' is not <family>.<camelCase>")
        }
    }

    @Test
    fun everyCounterHasExactlyOneLineInTheCounterFamily() {
        for (counter in PerfCounter.entries) {
            val matching = lines.filter { it.first == counter.name }
            assertEquals(1, matching.size, "${counter.name} must have exactly one catalogue line")
            val (_, family, name) = matching.single()
            assertEquals("counter", family)
            assertTrue(name.startsWith("audio."), "${counter.name}: '$name' must start with 'audio.'")
        }
    }

    @Test
    fun catalogueHasNoStrayLinesAndUniqueNames() {
        val known = PerfSection.entries.map { it.name } + PerfCounter.entries.map { it.name }
        assertEquals(known.sorted(), lines.map { it.first }.sorted(), "every catalogue line names an enum entry")
        val names = lines.map { it.third }
        assertEquals(names.size, names.toSet().size, "signpost names are unique")
    }

    @Test
    fun signpostNamesFollowTheBuild() {
        for (section in PerfSection.entries) {
            val expected = if (PerfBuild.PERF_ENABLED) lines.single { it.first == section.name }.third else ""
            assertEquals(expected, section.signpostName(), section.name)
        }
        for (counter in PerfCounter.entries) {
            val expected = if (PerfBuild.PERF_ENABLED) lines.single { it.first == counter.name }.third else ""
            assertEquals(expected, counter.signpostName(), counter.name)
        }
    }

    /** Feature 010 (contracts/perf-instrumentation.md): the seven sections and four counters of recording. */
    @Test
    fun theRecordingSectionsAndCountersAreCatalogued() {
        val expected = mapOf(
            "TIMELINE_ARM" to "timeline.arm", "TRANSPORT_RECORD_START" to "transport.recordStart", "TRANSPORT_COUNT_IN" to "transport.countIn",
            "TIMELINE_TAKE_FRAME" to "timeline.takeFrame", "TRANSPORT_RECORD_STOP" to "transport.recordStop",
            "TIMELINE_MONITOR_TOGGLE" to "timeline.monitorToggle", "ENGINE_TAKE_ALIGNMENT" to "engine.takeAlignment",
            "AUDIO_INPUT_OVERRUNS" to "audio.inputOverruns", "AUDIO_RECORD_BACKLOG" to "audio.recordBacklog",
            "AUDIO_TAKE_ALIGNMENT_MS" to "audio.takeAlignmentMs", "AUDIO_MONITOR_DELAY_MS" to "audio.monitorDelayMs",
        )
        for ((entry, name) in expected) {
            assertEquals(name, lines.single { it.first == entry }.third, entry)
        }
        // 20 sections before feature 010, its 7, feature 011's 3, feature 012's 7, feature 013's 9 and the clip tempo's
        // 1 (ENGINE_STRETCH); 9 counters before feature 010, its 4, feature 012's 2 and feature 013's 2.
        // Feature 014 adds 10 sections and 3 counters, feature 015 (automation) 8 sections and 2 counters (the tests
        // below).
        assertEquals(65, PerfSection.entries.size)
        assertEquals(22, PerfCounter.entries.size)
        assertEquals(87, lines.size)
    }

    /** Feature 013 (contracts/perf-instrumentation.md "Catalogue"): the nine sections and two counters of the effects. */
    @Test
    fun theEffectsSectionsAndCountersAreCatalogued() {
        val expected = mapOf(
            "TIMELINE_RACK_OPEN" to "timeline.rackOpen", "TIMELINE_MASTER_RACK_OPEN" to "timeline.masterRackOpen",
            "TIMELINE_EFFECT_ADD" to "timeline.effectAdd", "TIMELINE_CURVE_DRAG" to "timeline.curveDrag",
            "TIMELINE_KNOB_DRAG" to "timeline.knobDrag", "TIMELINE_CURVE_GLIDE" to "timeline.curveGlide",
            "TIMELINE_CARD_MOVE" to "timeline.cardMove", "ENGINE_SETTING_APPLY" to "engine.settingApply",
            "ENGINE_RACK_PROCESS" to "engine.rackProcess",
            "AUDIO_BROKEN_OUTPUT" to "audio.brokenOutput", "AUDIO_OVERLOAD_NOTICES" to "audio.overloadNotices",
        )
        for ((entry, name) in expected) {
            assertEquals(name, lines.single { it.first == entry }.third, entry)
        }
        val entries = PerfSection.entries.map { it.name } + PerfCounter.entries.map { it.name }
        assertTrue(entries.containsAll(expected.keys), "every effects line names an enum entry")
    }

    /** Feature 014 (contracts/perf-instrumentation.md "Catalogue"): the ten sections and three counters of the drum sequencer. */
    @Test
    fun theDrumSequencerSectionsAndCountersAreCatalogued() {
        val expected = mapOf(
            "PADS_OPEN" to "pads.open", "PADS_STEP_TOGGLE" to "pads.stepToggle", "PADS_STEP_PAINT" to "pads.stepPaint",
            "PADS_STEP_FRAME" to "pads.stepFrame", "PADS_FORM_CHANGE" to "pads.formChange", "PADS_KIT_CHANGE" to "pads.kitChange",
            "TIMELINE_PATTERN_CLIP_DRAW" to "timeline.patternClipDraw", "ENGINE_PAD_TO_SOUND" to "engine.padToSound",
            "ENGINE_EDIT_TO_SOUND" to "engine.editToSound", "ENGINE_PATTERN_RENDER" to "engine.patternRender",
            "AUDIO_LATE_HITS" to "audio.lateHits", "AUDIO_INEXACT_PASSAGES" to "audio.inexactPassages", "AUDIO_DRUM_VOICES" to "audio.drumVoices",
        )
        for ((entry, name) in expected) {
            assertEquals(name, lines.single { it.first == entry }.third, entry)
        }
        val entries = PerfSection.entries.map { it.name } + PerfCounter.entries.map { it.name }
        assertTrue(entries.containsAll(expected.keys), "every drum sequencer line names an enum entry")
        assertEquals(6, PerfSection.entries.count { it.family == PerfFamily.PADS })
    }

    /** Feature 015 (contracts/perf-instrumentation.md "Catalogue"): the eight sections and two counters of automation. */
    @Test
    fun theAutomationSectionsAndCountersAreCatalogued() {
        val expected = mapOf(
            "AUTOMATION_LANE_OPEN" to "automation.laneOpen", "AUTOMATION_POINT_ADD" to "automation.pointAdd",
            "AUTOMATION_POINT_DRAG" to "automation.pointDrag", "AUTOMATION_LANE_FRAME" to "automation.laneFrame",
            "AUTOMATION_WRITE_FRAME" to "automation.writeFrame", "AUTOMATION_PASS_END" to "automation.passEnd",
            "AUTOMATION_EDIT_TO_SOUND" to "automation.editToSound", "ENGINE_AUTOMATION_RENDER" to "engine.automationRender",
            "AUDIO_AUTOMATION_LATE" to "audio.automationLate", "AUDIO_AUTOMATION_CURVES_MAX" to "audio.automationCurvesMax",
        )
        for ((entry, name) in expected) {
            assertEquals(name, lines.single { it.first == entry }.third, entry)
        }
        val entries = PerfSection.entries.map { it.name } + PerfCounter.entries.map { it.name }
        assertTrue(entries.containsAll(expected.keys), "every automation line names an enum entry")
        assertEquals(7, PerfSection.entries.count { it.family == PerfFamily.AUTOMATION })
        assertEquals(PerfFamily.ENGINE, PerfSection.ENGINE_AUTOMATION_RENDER.family)
    }

    /** Exhaustive by construction: a new family must choose its catalogue keyword here. */
    private fun familyKeyword(family: PerfFamily): String = when (family) {
        PerfFamily.TUNER -> "tuner"
        PerfFamily.METRONOME -> "metronome"
        PerfFamily.TIMELINE -> "timeline"
        PerfFamily.TRANSPORT -> "transport"
        PerfFamily.ENGINE -> "engine"
        PerfFamily.SHELL -> "shell"
        PerfFamily.PADS -> "pads"
        PerfFamily.AUTOMATION -> "automation"
    }
}
