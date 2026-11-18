package audio.tembra.ui.session

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.engine.FakeAudioEngine
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The engine in step with the racks (feature 013, task T037): every row of the table of contracts/effects-session.md
 * "The engine in step" as the exact list of the fake engine's calls. Handles are handed out 1, 2, 3 … in the order of
 * the creates. The edits go through `ProjectEditor`, so the sync sees the documents the session would hand it.
 */
class EffectsEngineSyncTest {

    private val engine = FakeAudioEngine()

    /** Each effect the sync announced before destroying it, with the number of engine calls made by then. */
    private val announced = mutableListOf<Pair<EffectId, Int>>()
    private val sync = EffectsEngineSync(engine) { id -> announced += id to engine.calls.size }

    private val drums = TrackId("drums")
    private val bass = TrackId("bass")
    private val keys = TrackId("keys")
    private val compressor = Effect(EffectId("compressor"), settings = CompressorSettings())
    private val delay = Effect(EffectId("delay"), on = false, settings = DelaySettings())
    private val equaliser = Effect(EffectId("equaliser"), settings = EqSettings.Default)
    private val reverb = Effect(EffectId("reverb"), settings = ReverbSettings())
    private val limiter = Effect(EffectId("limiter"), settings = UnknownEffectSettings("limiter", JsonObject(mapOf("type" to JsonPrimitive("limiter")))))

    /** Drums: a compressor and a delay that is off. Bass: a rack that is off, with an equaliser. Keys: no effect. Master: a reverb. */
    private val mix = project(
        track(drums, EffectRack(chain = persistentListOf(compressor, delay))),
        track(bass, EffectRack(on = false, chain = persistentListOf(equaliser))),
        track(keys),
        master = EffectRack(chain = persistentListOf(reverb)),
    )

    private var project = mix

    private fun project(vararg tracks: Track, master: EffectRack = EffectRack.Empty, signature: TimeSignature = TimeSignature.FourFour) = Project(
        id = ProjectId("project"),
        name = "Racks",
        tempo = Tempo(120),
        timeSignature = signature,
        assets = persistentMapOf(),
        tracks = persistentListOf(*tracks),
        masterEffects = master,
    )

    private fun track(id: TrackId, effects: EffectRack = EffectRack.Empty) = Track(id = id, name = id.value, colorIndex = 0, effects = effects)

    /** Binds [to] as a transport that just opened does and returns the calls it made. */
    private fun bind(to: Project = mix): List<String> = calls {
        project = to
        sync.bind(to)
    }

    private fun calls(action: () -> Unit): List<String> {
        val from = engine.calls.size
        action()
        return engine.calls.drop(from)
    }

    private fun edited(edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(project, edit)).project

    /** One settled edit as the session hands it to the sync: the fast path, and the racks after an arrangement where [arranges]. */
    private fun edit(edit: ProjectEdit, arranges: Boolean = false): List<String> = calls {
        val before = project
        project = edited(edit)
        sync.apply(before, project, edit)
        if (arranges) sync.afterArrangement(project)
    }

    /** Undo or redo to [to]. */
    private fun restore(to: Project): List<String> = calls {
        val before = project
        project = to
        sync.restore(before, to)
    }

    private fun assertInStep() = assertEquals(emptyList(), engine.refusedEffectCalls, "the engine refused a call")

    // --- A transport is bound ------------------------------------------------------------------------------------------

    @Test
    fun aBindCreatesEveryEffectThenSetsTheRacksAndTheirSwitches() {
        val off = mix.copy(tracks = mix.tracks.replacingAt(2, track(keys, EffectRack(on = false))))
        assertEquals(
            listOf(
                "createEffect(3)=1", "createEffect(5)=2", "setEffectOn(2,false)", "createEffect(2)=3", "createEffect(4)=4",
                "setRackOn(0,true)", "setRack(0,[1,2])", "setRackOn(1,false)", "setRack(1,[3])", "setRackOn(2,false)", "setRackOn(64,true)", "setRack(64,[4])",
            ),
            bind(off),
        )
        assertEquals(mapOf(compressor.id to 1, delay.id to 2, equaliser.id to 3, reverb.id to 4), sync.handles)
        assertInStep()
    }

    @Test
    fun aBindCreatesEachEffectAtItsValues() {
        val squeezed = compressor.copy(settings = CompressorSettings(thresholdDb = -30f, ratio = 8f))
        bind(project(track(drums, EffectRack(chain = persistentListOf(squeezed, equaliser)))))
        assertEquals(listOf(-30f, 8f, 10f, 150f, 6f, 0f), engine.effects.getValue(1).values.take(6))
        assertEquals(EqSettings.Default.values(TimeSignature.FourFour).toList(), engine.effects.getValue(2).values.toList())
    }

    /** The final review of 2026-11-16: an effect that is off never sounds for the moment between its rack and its switch. */
    @Test
    fun anEffectThatIsOffIsSwitchedOffBeforeAnyRackNamesIt() {
        val calls = bind()
        assertTrue(calls.indexOf("setEffectOn(2,false)") < calls.indexOfFirst { it.startsWith("setRack(") }, calls.toString())
        assertFalse(engine.effects.getValue(2).on)
        assertTrue(engine.effects.getValue(1).on)
    }

    @Test
    fun aBindForgetsTheHandlesOfTheTransportBefore() = runTest {
        bind()
        engine.closeTransport()
        assertEquals(
            listOf(
                "createEffect(3)=5", "createEffect(5)=6", "setEffectOn(6,false)", "createEffect(2)=7", "createEffect(4)=8",
                "setRackOn(0,true)", "setRack(0,[5,6])", "setRackOn(1,false)", "setRack(1,[7])", "setRackOn(64,true)", "setRack(64,[8])",
            ),
            bind(),
        )
        assertEquals(mapOf(compressor.id to 5, delay.id to 6, equaliser.id to 7, reverb.id to 8), sync.handles)
        assertInStep()
    }

    @Test
    fun aProjectWithoutEffectsBindsWithoutACall() {
        assertEquals(emptyList(), bind(project(track(drums), track(bass))))
    }

    @Test
    fun nothingIsSentWhileNoTransportIsBound() {
        project = mix
        assertEquals(emptyList(), edit(AddEffect(RackTarget.Track(keys), EffectType.Reverb)))
        assertEquals(emptyList(), edit(MoveTrack(drums, MoveDirection.Down), arranges = true))
        assertEquals(emptyList(), restore(mix))
        bind()
        sync.unbind()
        assertEquals(emptyMap(), sync.handles)
        assertEquals(emptyList(), edit(SetEffectOn(RackTarget.Track(drums), compressor.id, false)))
        assertEquals(emptyList(), edit(RemoveEffect(RackTarget.Master, reverb.id)))
    }

    // --- The seven edits -----------------------------------------------------------------------------------------------

    @Test
    fun addingAnEffectCreatesItAndSetsItsRack() {
        bind(project(track(drums), track(bass)))
        assertEquals(listOf("createEffect(3)=1", "setRack(1,[1])"), edit(AddEffect(RackTarget.Track(bass), EffectType.Compressor)))
        assertEquals(listOf("createEffect(5)=2", "setRack(1,[1,2])"), edit(AddEffect(RackTarget.Track(bass), EffectType.Delay)))
        assertEquals(listOf("createEffect(1)=3", "setRack(64,[3])"), edit(AddEffect(RackTarget.Master, EffectType.Distortion)))
        assertEquals(DistortionSettings().values(TimeSignature.FourFour).toList(), engine.effects.getValue(3).values.take(5))
        assertInStep()
    }

    /** A rack switched off while it was empty is off in the engine before its first effect arrives. */
    @Test
    fun theFirstEffectOfARackThatIsOffNeverSounds() {
        bind(project(track(drums, EffectRack(on = false))))
        assertEquals(listOf("createEffect(4)=1", "setRack(0,[1])"), edit(AddEffect(RackTarget.Track(drums), EffectType.Reverb)))
        assertFalse(engine.rackOn[0])
    }

    @Test
    fun removingAnEffectTakesItOutOfItsRackThenDestroysIt() {
        bind()
        assertEquals(listOf("setRack(0,[2])", "destroyEffect(1)"), edit(RemoveEffect(RackTarget.Track(drums), compressor.id)))
        assertEquals(listOf("setRack(64,[])", "destroyEffect(4)"), edit(RemoveEffect(RackTarget.Master, reverb.id)))
        assertEquals(mapOf(delay.id to 2, equaliser.id to 3), sync.handles)
        assertInStep()
    }

    /** The session clears a watched effect's slot on this word, before the engine lets the effect go. */
    @Test
    fun anEffectIsAnnouncedBeforeItIsDestroyed() {
        bind()
        val before = engine.calls.size
        edit(RemoveEffect(RackTarget.Track(drums), compressor.id))
        assertEquals(listOf(compressor.id to before + 1), announced, "after the rack let go of it, before the destroy")
    }

    @Test
    fun movingAnEffectSetsTheRackInItsNewOrder() {
        bind()
        assertEquals(listOf("setRack(0,[2,1])"), edit(MoveEffect(RackTarget.Track(drums), delay.id, MoveDirection.Up)))
        assertEquals(listOf("setRack(0,[1,2])"), edit(MoveEffect(RackTarget.Track(drums), delay.id, MoveDirection.Down)))
        assertInStep()
    }

    @Test
    fun theSwitchesAreOneCallEach() {
        bind()
        assertEquals(listOf("setEffectOn(1,false)"), edit(SetEffectOn(RackTarget.Track(drums), compressor.id, false)))
        assertEquals(listOf("setEffectOn(2,true)"), edit(SetEffectOn(RackTarget.Track(drums), delay.id, true)))
        assertEquals(listOf("setRackOn(0,false)"), edit(SetRackOn(RackTarget.Track(drums), false)))
        assertEquals(listOf("setRackOn(1,true)"), edit(SetRackOn(RackTarget.Track(bass), true)))
        assertEquals(listOf("setRackOn(64,false)"), edit(SetRackOn(RackTarget.Master, false)))
        assertEquals(listOf("setRackOn(2,false)"), edit(SetRackOn(RackTarget.Track(keys), false)), "an empty rack's switch travels too")
        assertEquals(emptyList(), edit(SetEffectOn(RackTarget.Track(drums), compressor.id, false)), "a switch the engine already holds")
        assertInStep()
    }

    /** One knob: a drag sends one value per step, and a step that changes nothing sends nothing. */
    @Test
    fun oneKnobIsOneSettingPerStep() {
        bind()
        val target = RackTarget.Track(drums)
        assertEquals(listOf("setEffectParam(1,0,-24.0)"), edit(AdjustEffect(target, compressor.id, CompressorSettings(thresholdDb = -24f))))
        assertEquals(listOf("setEffectParam(1,0,-25.0)"), edit(AdjustEffect(target, compressor.id, CompressorSettings(thresholdDb = -25f))))
        assertEquals(emptyList(), edit(AdjustEffect(target, compressor.id, CompressorSettings(thresholdDb = -25f))))
        assertEquals(listOf("setEffectParam(1,1,8.0)"), edit(AdjustEffect(target, compressor.id, CompressorSettings(thresholdDb = -25f, ratio = 8f))))
        assertEquals(listOf("setEffectParam(4,3,0.5)"), edit(AdjustEffect(RackTarget.Master, reverb.id, ReverbSettings(mix = 0.5f))))
        assertInStep()
    }

    /** A node of the equaliser's curve moves a frequency and a gain: settings 2 and 3 of its band's six. */
    @Test
    fun anEqualiserNodeIsTwoSettings() {
        bind()
        val moved = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 500f, gainDb = 3f) }
        assertEquals(listOf("setEffectParam(3,8,500.0)", "setEffectParam(3,9,3.0)"), edit(AdjustEffect(RackTarget.Track(bass), equaliser.id, moved)))
        assertInStep()
    }

    /** More than four values at once (a preset, a reset) travel as one block, so the callback takes all of them or none. */
    @Test
    fun aPresetIsOneBlock() {
        bind()
        val target = RackTarget.Track(drums)
        val glue = EffectPresets.of(EffectType.Compressor).first { it.name == "Gentle Glue" }.settings
        assertEquals(listOf("setEffectParams(1,n=6)"), edit(SetEffectSettings(target, compressor.id, glue)))
        assertEquals(listOf(-20f, 2f, 30f, 250f, 12f, 2f), engine.effects.getValue(1).values.take(6))
        val vocal = EffectPresets.of(EffectType.ParametricEq).first { it.name == "Vocal Presence" }.settings
        assertEquals(listOf("setEffectParams(3,n=24)"), edit(SetEffectSettings(RackTarget.Track(bass), equaliser.id, vocal)))
        // Four values that differ are still four single settings.
        val four = CompressorSettings(thresholdDb = -20f, ratio = 3f, attackMs = 20f, releaseMs = 200f, kneeDb = 10f, makeupDb = 2f)
        assertEquals(
            listOf("setEffectParam(1,1,3.0)", "setEffectParam(1,2,20.0)", "setEffectParam(1,3,200.0)", "setEffectParam(1,4,10.0)"),
            edit(SetEffectSettings(target, compressor.id, four)),
        )
        assertEquals(listOf("setEffectParams(1,n=6)"), edit(SetEffectSettings(target, compressor.id, CompressorSettings())), "a reset")
        assertInStep()
    }

    // --- The arrangement moved track indices ---------------------------------------------------------------------------

    /** A handle sits in one rack only, so a rack whose effects another index takes lets go of them first. */
    @Test
    fun aTrackMoveSetsTheRacksAndSwitchesOfTheTargetsWhoseIndexChanged() {
        bind()
        assertEquals(
            listOf("setRack(0,[])", "setRack(1,[])", "setRackOn(0,false)", "setRack(0,[3])", "setRackOn(1,true)", "setRack(1,[1,2])"),
            edit(MoveTrack(drums, MoveDirection.Down), arranges = true),
        )
        assertEquals(listOf(3), engine.racks[0].toList())
        assertEquals(listOf(1, 2), engine.racks[1].toList())
        assertEquals(listOf(4), engine.racks[64].toList(), "the master's rack is not touched")
        assertEquals(emptyList(), edit(MoveTrack(keys, MoveDirection.Up), arranges = true).filter { "(0," in it }, "the first track kept its index")
        assertInStep()
    }

    @Test
    fun aDeletedTrackTakesItsEffectsWithItAndTheRacksBelowMoveUp() {
        bind()
        assertEquals(
            listOf("setRack(1,[])", "setRackOn(0,false)", "setRack(0,[3])", "setRackOn(1,true)", "destroyEffect(1)", "destroyEffect(2)"),
            edit(DeleteTrack(drums), arranges = true),
        )
        assertEquals(listOf(compressor.id, delay.id), announced.map { it.first })
        assertEquals(mapOf(equaliser.id to 3, reverb.id to 4), sync.handles)
        assertInStep()
    }

    @Test
    fun anArrangementThatMovesNoRackSendsNothing() {
        bind()
        assertEquals(emptyList(), edit(AddTrack(TrackId("lead")), arranges = true))
        assertEquals(emptyList(), edit(RenameTrack(drums, "Kit"), arranges = true))
        assertEquals(emptyList(), calls { sync.afterArrangement(project) })
    }

    // --- Undo and redo -------------------------------------------------------------------------------------------------

    @Test
    fun restoreRecreatesAnEffectThatCameBack() {
        bind()
        edit(RemoveEffect(RackTarget.Track(drums), compressor.id))
        assertEquals(listOf("createEffect(3)=5", "setRack(0,[5,2])"), restore(mix))
        val withoutDelay = edited(RemoveEffect(RackTarget.Track(drums), delay.id))
        assertEquals(listOf("setRack(0,[5])", "destroyEffect(2)"), restore(withoutDelay), "a redone remove")
        assertEquals(listOf("createEffect(5)=6", "setEffectOn(6,false)", "setRack(0,[5,6])"), restore(mix), "an effect that is off comes back off")
        assertInStep()
    }

    @Test
    fun restoreSendsTheDifferenceOnly() {
        bind()
        val target = RackTarget.Track(drums)
        edit(AdjustEffect(target, compressor.id, CompressorSettings(thresholdDb = -30f)))
        assertEquals(listOf("setEffectParam(1,0,-18.0)"), restore(mix), "a setting undone")
        edit(SetEffectOn(target, compressor.id, false))
        assertEquals(listOf("setEffectOn(1,true)"), restore(mix), "a switch undone")
        edit(SetRackOn(RackTarget.Master, false))
        assertEquals(listOf("setRackOn(64,true)"), restore(mix), "the rack's switch undone")
        edit(MoveEffect(target, delay.id, MoveDirection.Up))
        assertEquals(listOf("setRack(0,[1,2])"), restore(mix), "a move undone")
        edit(AddEffect(RackTarget.Track(keys), EffectType.Distortion))
        assertEquals(listOf("setRack(2,[])", "destroyEffect(5)"), restore(mix), "an add undone")
        edit(RenameTrack(drums, "Kit"))
        assertEquals(emptyList(), restore(mix), "a step that touched no rack")
        assertEquals(emptyList(), restore(mix), "equal documents")
        assertInStep()
    }

    @Test
    fun restoreBringsADeletedTrackBackWithItsRack() {
        bind()
        edit(DeleteTrack(drums), arranges = true)
        assertEquals(
            listOf(
                "createEffect(3)=5", "createEffect(5)=6", "setEffectOn(6,false)",
                "setRack(0,[])", "setRackOn(0,true)", "setRack(0,[5,6])", "setRackOn(1,false)", "setRack(1,[3])",
            ),
            restore(mix),
        )
        assertInStep()
    }

    // --- Delays in time ------------------------------------------------------------------------------------------------

    /** The engine takes a note value in beats and follows the tempo itself: only another beat unit changes what it holds. */
    @Test
    fun aChangedBeatUnitResendsTheBeatsOfEveryDelayInTime() {
        val inTime = Effect(EffectId("in-time"), settings = DelaySettings())
        val free = Effect(EffectId("free"), settings = DelaySettings(sync = false))
        val dotted = Effect(EffectId("dotted"), settings = DelaySettings(note = NoteValue.DottedEighth))
        val fourFour = project(track(drums, EffectRack(chain = persistentListOf(inTime, free, compressor))), master = EffectRack(chain = persistentListOf(dotted)))
        bind(fourFour)
        assertEquals(1f, engine.effects.getValue(1).values[2], "a quarter note is one beat in 4/4")
        assertEquals(listOf("setEffectParam(1,2,2.0)", "setEffectParam(4,2,1.5)"), edit(SetTimeSignature(TimeSignature.SixEight)))
        assertEquals(emptyList(), edit(SetTimeSignature(TimeSignature.SevenEight)), "the same beat unit")
        assertEquals(emptyList(), edit(SetTempo(Tempo(90))), "the engine follows the tempo itself")
        // The free delay's note travels when it is switched in time, in the beats of the signature by then.
        val synced = (free.settings as DelaySettings).withSync(true, project.tempo, project.timeSignature)
        val beats = synced.values(project.timeSignature)[2]
        assertEquals(listOf("setEffectParam(2,0,1.0)", "setEffectParam(2,2,$beats)"), edit(SetEffectSettings(RackTarget.Track(drums), free.id, synced)))
        assertEquals(listOf("setEffectParam(1,2,1.0)", "setEffectParam(2,2,${synced.values(TimeSignature.FourFour)[2]})", "setEffectParam(4,2,0.75)"), restore(project.copy(timeSignature = TimeSignature.FourFour)), "the signature undone")
        assertInStep()
    }

    // --- An effect the engine does not hold -----------------------------------------------------------------------------

    /** Spec FR-038: the sound passes an effect of a type this version does not know. */
    @Test
    fun anEffectOfAnUnknownTypeIsNeverCreatedAndIsLeftOutOfEveryRack() {
        val calls = bind(project(track(drums, EffectRack(chain = persistentListOf(limiter, compressor))), track(bass, EffectRack(chain = persistentListOf(limiter.copy(id = EffectId("other")))))))
        assertEquals(listOf("createEffect(3)=1", "setRackOn(0,true)", "setRack(0,[1])"), calls)
        assertEquals(mapOf(compressor.id to 1), sync.handles)
        assertEquals(emptyList(), edit(MoveEffect(RackTarget.Track(drums), compressor.id, MoveDirection.Up)), "the order of the effects the engine holds did not change")
        assertEquals(listOf("createEffect(4)=2", "setRack(0,[1,2])"), edit(AddEffect(RackTarget.Track(drums), EffectType.Reverb)))
        assertEquals(emptyList(), edit(RemoveEffect(RackTarget.Track(drums), limiter.id)))
        assertEquals(emptyList(), restore(project.copy(tracks = project.tracks.replacingAt(1, track(bass)))))
        assertInStep()
    }

    @Test
    fun aRefusedCreateLeavesTheEffectOutOfItsRackAndALaterBindTriesAgain() = runTest {
        val both = project(track(drums, EffectRack(chain = persistentListOf(compressor, delay.copy(on = true)))))
        engine.failNextEffectCreate = true
        assertEquals(listOf("createEffect(3)=0", "createEffect(5)=1", "setRackOn(0,true)", "setRack(0,[1])"), bind(both))
        assertEquals(mapOf(delay.id to 1), sync.handles)
        assertEquals(emptyList(), edit(AdjustEffect(RackTarget.Track(drums), compressor.id, CompressorSettings(ratio = 2f))), "no handle, no call")
        assertEquals(emptyList(), edit(SetEffectOn(RackTarget.Track(drums), compressor.id, false)))
        assertEquals(listOf("createEffect(3)=0"), engine.refusedEffectCalls, "only the scripted refusal")
        engine.closeTransport()
        assertEquals(listOf("createEffect(3)=2", "setEffectOn(2,false)", "createEffect(5)=3", "setRackOn(0,true)", "setRack(0,[2,3])"), bind(project))
        assertEquals(listOf(2f), engine.effects.getValue(2).values.slice(1..1), "at the settings the document holds by then")
    }
}
