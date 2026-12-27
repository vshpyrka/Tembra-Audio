package audio.tembra.ui.effects

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.Project
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.effectsSounding
import audio.tembra.core.project.rack
import audio.tembra.core.project.rackTargets
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.timeline.TimelineViewModel
import audio.tembra.ui.tracksettings.TrackSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import audio.tembra.ui.automation.AutomationViewStore

/**
 * SC-012 (feature 013, T120): a rack on the settings screen and in the inline form, and the master's on its screen,
 * never disagree with the project in 200 randomised edits. The edits are the seven of the racks, made through the
 * state holders' own intents on a rack picked at random, mixed with track adds, deletes and moves and with undo and
 * redo; after each one every track's rack in both forms and the master's rack are compared with the project's own
 * racks and counts. Seeded, so a failure names a step that fails again.
 *
 * The Timeline's readings of the same racks (the count in a track's menu entry, the master strip's "FX" button) join
 * the comparison in [assertTheTimelineAgrees].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RackAgreementTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher)
    private val session = bed.session
    private val store = RackViewStore()

    /** The two forms of the track settings (spec FR-002), each with its own ViewModel over the one store, as in the app. */
    private lateinit var screen: TrackSettingsViewModel
    private lateinit var inline: TrackSettingsViewModel
    private lateinit var master: MasterEffectsViewModel

    /** The Timeline over the same session: its headers, its mixer strips and the master strip's "FX" button read the same racks. */
    private lateinit var timeline: TimelineViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        screen = TrackSettingsViewModel(session, store, FakeMetronomePreferences(), PadsViewStore(), AutomationViewStore())
        inline = TrackSettingsViewModel(session, store, FakeMetronomePreferences(), PadsViewStore(), AutomationViewStore())
        master = MasterEffectsViewModel(session, store, FakeMetronomePreferences(), AutomationViewStore())
        timeline = TimelineViewModel(session, FakeAudioFilePicker(), FakeMetronomePreferences(), FakeTimelinePreferences(), FakeWindowControls(), FakeWindowCapabilities(), store, PadsViewStore(), AutomationViewStore())
    }

    @AfterTest
    fun tearDown() {
        bed.close()
        Dispatchers.resetMain()
    }

    private fun project(): Project = assertNotNull(session.state.value.project)

    @Test
    fun twoHundredRandomEditsNeverLeaveARackOnShowAtOddsWithTheProject() = runTest(dispatcher) {
        bed.open(this)
        val random = Random(SEED)
        val made = mutableSetOf<Step>()
        var fullest = 0

        repeat(STEPS) { number ->
            val step = WEIGHTED.random(random)
            val target = project().rackTargets.random(random)
            make(step, target, random)
            runCurrent()
            made += step
            fullest = maxOf(fullest, project().rackTargets.maxOf { project().effectCount(it) })

            val context = "after step ${number + 1} of $STEPS ($step, $target, seed $SEED)"
            assertTheTrackSettingsAgree(project(), context)
            assertTheMasterAgrees(project(), context)
            assertTheTimelineAgrees(project(), context)
        }

        assertEquals(Step.entries.toSet(), made, "every kind of step was made")
        assertTrue(fullest >= 3, "racks grew: the fullest held $fullest")
    }

    // --- The steps ---------------------------------------------------------------------------------------------------

    private enum class Step { Add, Remove, Move, Switch, RackSwitch, Choose, Preset, Reset, Adjust, AddTrack, DeleteTrack, MoveTrack, Undo, Redo }

    /** The intents of the rack of [target], through a form picked at random for a track and through the master's screen. */
    private fun callbacks(target: RackTarget, random: Random): RackCallbacks = when (target) {
        is RackTarget.Track -> listOf(screen, inline).random(random).also { it.open(target.id) }.rackCallbacks
        RackTarget.Master -> master.rackCallbacks
    }

    private fun make(step: Step, target: RackTarget, random: Random) {
        val rack = callbacks(target, random)
        val effect = assertNotNull(project().rack(target)).chain.randomOrNull(random)
        val track = project().tracks.random(random).id
        val direction = MoveDirection.entries.random(random)
        when (step) {
            Step.Add -> rack.onAdd(EffectType.entries.random(random))
            Step.Remove -> effect?.let { rack.onRemove(it.id) }
            Step.Move -> effect?.let { rack.onMove(it.id, direction) }
            Step.Switch -> effect?.let { rack.onEffectOn(it.id, random.nextBoolean()) }
            Step.RackSwitch -> rack.onRackOn(random.nextBoolean())
            Step.Choose -> effect?.let { rack.onChoose(it.id, changed(it, random)) }
            Step.Preset -> effect?.let { chosen -> chosen.type?.let { type -> rack.onPreset(chosen.id, EffectPresets.of(type).random(random).name) } }
            Step.Reset -> effect?.let { rack.onReset(it.id) }
            Step.Adjust -> effect?.let {
                rack.onHeld(true)
                repeat(1 + random.nextInt(3)) { _ -> rack.onAdjust(it.id, changed(it, random)) }
                rack.onSettled()
                rack.onHeld(false)
            }
            Step.AddTrack -> session.edit(AddTrack())
            // The last track stays, so that there is always a track's rack to compare.
            Step.DeleteTrack -> if (project().tracks.size > 1) session.edit(DeleteTrack(track))
            Step.MoveTrack -> session.edit(MoveTrack(track, direction))
            Step.Undo -> rack.onUndo()
            Step.Redo -> rack.onRedo()
        }
    }

    /** Settings of [effect]'s own type with one value somewhere else in its range. */
    private fun changed(effect: Effect, random: Random): EffectSettings {
        val turn = random.nextFloat()
        return when (effect.type) {
            EffectType.Distortion -> DistortionSettings(character = DistortionCharacter.entries.random(random), drive = turn)
            EffectType.ParametricEq -> EqSettings.Default.withBand(random.nextInt(EqSettings.BANDS)) { it.copy(on = random.nextBoolean(), gainDb = -18f + 36f * turn) }
            EffectType.Compressor -> CompressorSettings(thresholdDb = -60f * turn)
            EffectType.Reverb -> ReverbSettings(mix = turn)
            EffectType.Delay -> DelaySettings(pingPong = random.nextBoolean(), feedback = 0.95f * turn)
            null -> effect.settings
        }
    }

    // --- The comparisons ---------------------------------------------------------------------------------------------

    private fun TestScope.assertTheTrackSettingsAgree(project: Project, context: String) {
        for (track in project.tracks) {
            val target = RackTarget.Track(track.id)
            val shown = listOf(screen, inline).map { form ->
                form.open(track.id)
                runCurrent()
                val state = form.uiState.value
                assertEquals(track.id, state.trackId, context)
                assertEquals(session.state.value.canUndo, state.canUndo, context)
                assertEquals(session.state.value.canRedo, state.canRedo, context)
                assertNotNull(state.rack, context).also { assertAgrees(it, target, project, context) }
            }
            assertEquals("Effects", shown[0].title, context)
            assertEquals(track.name, shown[0].owner, context)
            assertEquals(shown[0].effects.map { it.open }, shown[1].effects.map { it.open }, "the two forms show the same cards open, $context")
            assertEquals(shown[0].effects.map { it.selectedBand }, shown[1].effects.map { it.selectedBand }, context)
        }
    }

    private fun TestScope.assertTheMasterAgrees(project: Project, context: String) {
        runCurrent()
        val state = master.uiState.value
        assertAgrees(state.rack, RackTarget.Master, project, context)
        assertEquals("Master", state.rack.title, context)
        assertEquals("Master", state.rack.owner, context)
        assertEquals(session.state.value.canUndo, state.canUndo, context)
        assertEquals(session.state.value.canRedo, state.canRedo, context)
    }

    /**
     * The Timeline's readings of the racks (T120, SC-012), compared with [project] after every step: for every track
     * the count its header and its mixer strip carry and the words of the menu's entry that reads it, and for the master
     * what the strip's "FX" button shows, the count and whether anything sounds.
     */
    private fun TestScope.assertTheTimelineAgrees(project: Project, context: String) {
        runCurrent()
        val state = timeline.uiState.value
        assertEquals(project.tracks.map { it.id }, state.tracks.map { it.id }, context)
        assertEquals(project.tracks.map { it.id }, state.mixer.strips.map { it.id }, context)
        for ((index, track) in project.tracks.withIndex()) {
            val count = project.effectCount(RackTarget.Track(track.id))
            assertEquals(count, state.tracks[index].effectCount, "the header of ${track.name}, $context")
            assertEquals(count, state.mixer.strips[index].effectCount, "the strip of ${track.name}, $context")
            assertEquals(if (count == 0) "Effects" else "Effects · $count", EffectsCopy.trackMenuEffects(state.tracks[index].effectCount), context)
        }
        assertEquals(project.effectCount(RackTarget.Master), state.mixer.master.effects, context)
        assertEquals(project.effectsSounding(RackTarget.Master) > 0, state.mixer.master.effectsSounding, context)
    }

    /** [ui] is the rack of [target] in [project]: the same effects in the same order with the same switches, settings, captions and counts. */
    private fun assertAgrees(ui: RackUi, target: RackTarget, project: Project, context: String) {
        val rack = assertNotNull(project.rack(target), context)
        val chain = rack.chain
        assertEquals(target, ui.target, context)
        assertEquals(rack.on, ui.on, context)
        assertEquals(chain.map { it.id }, ui.effects.map { it.id }, context)
        assertEquals(chain.map { it.type }, ui.effects.map { it.type }, context)
        assertEquals(chain.map { it.on }, ui.effects.map { it.on }, context)
        assertEquals(chain.map { it.settings }, ui.effects.map { it.settings }, context)
        assertEquals(chain.map { rack.on && it.on }, ui.effects.map { it.sounds }, context)
        assertEquals(chain.map { EffectsCopy.name(it.type) }, ui.effects.map { it.name }, context)
        assertEquals(chain.map { EffectPresets.nameOf(it.settings) ?: "Custom" }, ui.effects.map { it.caption }, context)
        assertEquals(chain.indices.toList(), ui.effects.map { it.index }, context)
        assertEquals(chain.indices.map { it == 0 }, ui.effects.map { it.isFirst }, context)
        assertEquals(chain.indices.map { it == chain.lastIndex }, ui.effects.map { it.isLast }, context)
        assertEquals(project.effectCount(target), ui.effects.size, context)
        assertEquals(project.effectsSounding(target), ui.effects.count { it.sounds }, context)
        assertEquals(chain.size < EffectRack.MAX, ui.canAdd, context)
        assertEquals(project.tempo, ui.tempo, context)
        assertEquals(project.timeSignature, ui.signature, context)
    }

    private companion object {
        const val STEPS = 200
        const val SEED = 20261111

        /** Each kind of step as often as it should be drawn: adding and changing more often than removing, so racks fill. */
        val WEIGHTED: List<Step> = buildList {
            repeat(5) { add(Step.Add) }
            repeat(2) { add(Step.Remove) }
            repeat(2) { add(Step.Move) }
            repeat(2) { add(Step.Switch) }
            add(Step.RackSwitch)
            repeat(2) { add(Step.Choose) }
            add(Step.Preset)
            add(Step.Reset)
            repeat(3) { add(Step.Adjust) }
            add(Step.AddTrack)
            add(Step.DeleteTrack)
            add(Step.MoveTrack)
            repeat(3) { add(Step.Undo) }
            repeat(2) { add(Step.Redo) }
        }
    }
}
