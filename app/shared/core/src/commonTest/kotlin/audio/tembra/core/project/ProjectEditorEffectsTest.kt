package audio.tembra.core.project

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The seven rack edits (feature 013, spec FR-009, FR-012 to FR-014, FR-038, FR-062; contracts/effects-session.md
 * "Document and core"): what each applies, every rejection, and that any run of them undoes to the first document.
 */
class ProjectEditorEffectsTest {

    private val project: Project = project(track(1, clip(1, 0.0)), track(2))
    private val first = RackTarget.Track(trackId(1))
    private val second = RackTarget.Track(trackId(2))
    private val nowhere = RackTarget.Track(TrackId("x"))
    private val targets = listOf(first, second, RackTarget.Master)

    private fun id(n: Int): EffectId = EffectId("effect-$n")

    private fun applied(result: EditResult): Project = assertIs<EditResult.Applied>(result).project

    private fun rejected(result: EditResult): EditRejection = assertIs<EditResult.Rejected>(result).reason

    private fun Project.with(vararg edits: ProjectEdit): Project = edits.fold(this) { current, edit -> applied(ProjectEditor.apply(current, edit)) }

    private fun Project.chain(target: RackTarget): List<Effect> = assertIs<EffectRack>(rack(target)).chain

    private val limiter = Effect(id(9), settings = UnknownEffectSettings("limiter", JsonObject(mapOf("id" to JsonPrimitive("effect-9"), "type" to JsonPrimitive("limiter")))))

    /** [project] with an effect of an unknown type between a compressor and a reverb on the first track. */
    private val withUnknown: Project = project.copy(
        tracks = project.tracks.replacingAt(
            0,
            project.tracks[0].copy(effects = EffectRack(chain = persistentListOf(Effect(id(1), settings = CompressorSettings()), limiter, Effect(id(3), settings = ReverbSettings())))),
        ),
    )

    // --- Starting point ----------------------------------------------------------------------------------------------

    @Test
    fun aNewTrackAndANewProjectsMasterStartWithAnEmptyRack() {
        assertEquals(EffectRack.Empty, Track.new(TrackId("n"), "Track 1", 0).effects)
        assertEquals(EffectRack.Empty, Project.new(ProjectId("p"), "Song").masterEffects)
        assertEquals(EffectRack.Empty, applied(ProjectEditor.apply(project, AddTrack(TrackId("n")))).tracks.last().effects)
        for (target in targets) assertEquals(EffectRack.Empty, project.rack(target))
    }

    // --- AddEffect ---------------------------------------------------------------------------------------------------

    @Test
    fun addEffectAppendsAnEffectOfTheTypeAtItsDefaultsSwitchedOn() {
        for (target in targets) {
            var current = project
            for ((n, type) in EffectType.entries.withIndex()) {
                current = applied(ProjectEditor.apply(current, AddEffect(target, type, id(n))))
                assertEquals(Effect(id = id(n), on = true, settings = EffectSettings.defaultOf(type)), current.chain(target).last())
            }
            assertEquals(EffectType.entries.toList(), current.chain(target).map { it.type })
            assertEquals((0 until 5).map { id(it) }, current.chain(target).map { it.id })
            assertTrue(assertIs<EffectRack>(current.rack(target)).on)
            // Nothing else changed: every other rack is empty and the rest of the document is as it was.
            for (other in targets - target) assertEquals(EffectRack.Empty, current.rack(other))
            assertEquals(project, current.withoutRacks())
        }
    }

    @Test
    fun addEffectTakesAFreshIdByDefault() {
        val one = AddEffect(first, EffectType.Reverb)
        val two = AddEffect(first, EffectType.Reverb)
        assertNotEquals(one.id, two.id)
        val next = project.with(one, two)
        assertEquals(listOf(one.id, two.id), next.chain(first).map { it.id })
    }

    @Test
    fun aTypeMayAppearInARackMoreThanOnce() {
        val next = project.with(AddEffect(first, EffectType.Delay, id(1)), AddEffect(first, EffectType.Delay, id(2)))
        assertEquals(listOf(EffectType.Delay, EffectType.Delay), next.chain(first).map { it.type })
    }

    @Test
    fun theNinthEffectIsRejectedAsRackFull() {
        for (target in targets) {
            val full = project.with(*Array(EffectRack.MAX) { AddEffect(target, EffectType.entries[it % 5], id(it)) })
            assertEquals(8, full.chain(target).size)
            assertEquals(EditRejection.RackFull, rejected(ProjectEditor.apply(full, AddEffect(target, EffectType.Reverb, id(8)))))
            // The limit is each rack's own: the others still take effects.
            for (other in targets - target) assertEquals(1, full.with(AddEffect(other, EffectType.Reverb, id(8))).chain(other).size)
            // Removing one makes room again.
            assertEquals(8, full.with(RemoveEffect(target, id(0)), AddEffect(target, EffectType.Reverb, id(8))).chain(target).size)
        }
    }

    @Test
    fun addingToATrackTheProjectDoesNotHoldIsRejected() {
        assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(project, AddEffect(nowhere, EffectType.Reverb, id(1)))))
    }

    // --- RemoveEffect ------------------------------------------------------------------------------------------------

    @Test
    fun removeEffectTakesItOutAndKeepsTheOrderOfTheOthers() {
        for (target in targets) {
            val three = project.with(AddEffect(target, EffectType.Distortion, id(1)), AddEffect(target, EffectType.Compressor, id(2)), AddEffect(target, EffectType.Reverb, id(3)))
            assertEquals(listOf(id(1), id(3)), three.with(RemoveEffect(target, id(2))).chain(target).map { it.id })
            assertEquals(listOf(id(2), id(3)), three.with(RemoveEffect(target, id(1))).chain(target).map { it.id })
            assertEquals(project, three.with(RemoveEffect(target, id(1)), RemoveEffect(target, id(2)), RemoveEffect(target, id(3))))
        }
    }

    @Test
    fun removingAnEffectTheRackDoesNotHoldIsRejected() {
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)))
        assertEquals(EditRejection.UnknownEffect(id(7)), rejected(ProjectEditor.apply(one, RemoveEffect(first, id(7)))))
        // An effect belongs to its own rack: another target does not know it.
        assertEquals(EditRejection.UnknownEffect(id(1)), rejected(ProjectEditor.apply(one, RemoveEffect(second, id(1)))))
        assertEquals(EditRejection.UnknownEffect(id(1)), rejected(ProjectEditor.apply(one, RemoveEffect(RackTarget.Master, id(1)))))
        assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(one, RemoveEffect(nowhere, id(1)))))
    }

    // --- MoveEffect --------------------------------------------------------------------------------------------------

    @Test
    fun moveEffectSwapsItWithItsNeighbour() {
        for (target in targets) {
            val three = project.with(AddEffect(target, EffectType.Distortion, id(1)), AddEffect(target, EffectType.Compressor, id(2)), AddEffect(target, EffectType.Reverb, id(3)))
            assertEquals(listOf(id(2), id(1), id(3)), three.with(MoveEffect(target, id(1), MoveDirection.Down)).chain(target).map { it.id })
            assertEquals(listOf(id(1), id(3), id(2)), three.with(MoveEffect(target, id(3), MoveDirection.Up)).chain(target).map { it.id })
            assertEquals(listOf(id(2), id(1), id(3)), three.with(MoveEffect(target, id(2), MoveDirection.Up)).chain(target).map { it.id })
            // A move keeps each effect as it is and is undone by the opposite move.
            val moved = three.with(MoveEffect(target, id(2), MoveDirection.Down))
            assertEquals(three.chain(target).toSet(), moved.chain(target).toSet())
            assertEquals(three, moved.with(MoveEffect(target, id(2), MoveDirection.Up)))
        }
    }

    @Test
    fun movingPastAnEndOfTheRackIsRejected() {
        val two = project.with(AddEffect(first, EffectType.Distortion, id(1)), AddEffect(first, EffectType.Reverb, id(2)))
        assertEquals(EditRejection.EffectAtEnd, rejected(ProjectEditor.apply(two, MoveEffect(first, id(1), MoveDirection.Up))))
        assertEquals(EditRejection.EffectAtEnd, rejected(ProjectEditor.apply(two, MoveEffect(first, id(2), MoveDirection.Down))))
        val alone = project.with(AddEffect(RackTarget.Master, EffectType.Compressor, id(1)))
        assertEquals(EditRejection.EffectAtEnd, rejected(ProjectEditor.apply(alone, MoveEffect(RackTarget.Master, id(1), MoveDirection.Up))))
        assertEquals(EditRejection.EffectAtEnd, rejected(ProjectEditor.apply(alone, MoveEffect(RackTarget.Master, id(1), MoveDirection.Down))))
    }

    @Test
    fun movingAnEffectTheRackDoesNotHoldIsRejected() {
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)))
        assertEquals(EditRejection.UnknownEffect(id(7)), rejected(ProjectEditor.apply(one, MoveEffect(first, id(7), MoveDirection.Up))))
        assertEquals(EditRejection.UnknownEffect(id(1)), rejected(ProjectEditor.apply(one, MoveEffect(RackTarget.Master, id(1), MoveDirection.Up))))
        assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(one, MoveEffect(nowhere, id(1), MoveDirection.Up))))
    }

    // --- SetEffectOn and SetRackOn -----------------------------------------------------------------------------------

    @Test
    fun setEffectOnSwitchesOneEffectAndKeepsItsSettings() {
        for (target in targets) {
            val settings = CompressorSettings(thresholdDb = -30f, ratio = 8f)
            val two = project.with(AddEffect(target, EffectType.Compressor, id(1)), AddEffect(target, EffectType.Reverb, id(2)), SetEffectSettings(target, id(1), settings))
            val off = two.with(SetEffectOn(target, id(1), false))
            assertEquals(listOf(Effect(id(1), on = false, settings = settings), Effect(id(2), on = true, settings = ReverbSettings())), off.chain(target))
            assertTrue(assertIs<EffectRack>(off.rack(target)).on)
            assertEquals(two, off.with(SetEffectOn(target, id(1), true)))
        }
    }

    @Test
    fun switchingAnEffectTheRackDoesNotHoldIsRejected() {
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)))
        assertEquals(EditRejection.UnknownEffect(id(7)), rejected(ProjectEditor.apply(one, SetEffectOn(first, id(7), false))))
        assertEquals(EditRejection.UnknownEffect(id(1)), rejected(ProjectEditor.apply(one, SetEffectOn(second, id(1), false))))
        assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(one, SetEffectOn(nowhere, id(1), false))))
    }

    @Test
    fun setRackOnSwitchesTheRackAndLeavesEveryEffectsOwnSwitch() {
        for (target in targets) {
            val two = project.with(AddEffect(target, EffectType.Compressor, id(1)), AddEffect(target, EffectType.Reverb, id(2)), SetEffectOn(target, id(2), false))
            val off = two.with(SetRackOn(target, false))
            assertFalse(assertIs<EffectRack>(off.rack(target)).on)
            assertEquals(listOf(true, false), off.chain(target).map { it.on })
            assertEquals(0, off.effectsSounding(target))
            // Switching it on restores exactly the effects that were on (spec FR-013).
            assertEquals(two, off.with(SetRackOn(target, true)))
            for (other in targets - target) assertEquals(EffectRack.Empty, off.rack(other))
        }
        // An empty rack has a switch too.
        assertEquals(EffectRack(on = false), project.with(SetRackOn(RackTarget.Master, false)).masterEffects)
    }

    @Test
    fun switchingTheRackOfATrackTheProjectDoesNotHoldIsRejected() {
        assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(project, SetRackOn(nowhere, false))))
    }

    // --- SetEffectSettings and AdjustEffect --------------------------------------------------------------------------

    private fun settingsEdits(target: RackTarget, id: EffectId, settings: EffectSettings): List<ProjectEdit> =
        listOf(SetEffectSettings(target, id, settings), AdjustEffect(target, id, settings))

    @Test
    fun bothSettingsEditsReplaceTheSettingsAndKeepTheSwitch() {
        for (target in targets) {
            val two = project.with(AddEffect(target, EffectType.Distortion, id(1)), AddEffect(target, EffectType.Delay, id(2)), SetEffectOn(target, id(2), false))
            val crunch = DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f, toneHz = 9000f, outputDb = -3f)
            val dotted = DelaySettings(note = NoteValue.DottedEighth, feedback = 0.4f)
            for (edit in settingsEdits(target, id(1), crunch)) {
                assertEquals(listOf(Effect(id(1), settings = crunch), Effect(id(2), on = false, settings = DelaySettings())), two.with(edit).chain(target))
            }
            for (edit in settingsEdits(target, id(2), dotted)) {
                assertEquals(Effect(id(2), on = false, settings = dotted), two.with(edit).chain(target)[1])
            }
        }
    }

    @Test
    fun aPresetAndAResetAreOneSettingsEditEach() {
        // Choosing a preset sets every setting in one edit and keeps the switch; "Default" equals a reset (spec FR-062).
        val plate = EffectPresets.of(EffectType.Reverb).first { it.name == "Plate" }.settings
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)), SetEffectOn(first, id(1), false))
        val chosen = one.with(SetEffectSettings(first, id(1), plate))
        assertEquals(Effect(id(1), on = false, settings = plate), chosen.chain(first).single())
        assertEquals("Plate", EffectPresets.nameOf(chosen.chain(first).single().settings))
        assertEquals(one, chosen.with(SetEffectSettings(first, id(1), EffectSettings.defaultOf(EffectType.Reverb))))
    }

    @Test
    fun settingsOfAnotherTypeAreRejected() {
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)))
        for (type in EffectType.entries - EffectType.Reverb) {
            for (edit in settingsEdits(first, id(1), EffectSettings.defaultOf(type))) {
                assertEquals(EditRejection.EffectTypeMismatch, rejected(ProjectEditor.apply(one, edit)), type.wire)
            }
        }
        for (edit in settingsEdits(first, id(1), limiter.settings)) assertEquals(EditRejection.EffectTypeMismatch, rejected(ProjectEditor.apply(one, edit)))
    }

    @Test
    fun aValueOutsideItsRangeIsRejected() {
        val all = project.with(*Array(5) { AddEffect(first, EffectType.entries[it], id(it)) })
        val threeBands = EqSettings(EqSettings.Default.bands.removingAt(3))
        val fiveBands = EqSettings(EqSettings.Default.bands.adding(EqBand(type = EqBandType.Bell, frequencyHz = 1000f)))
        val bad: List<Pair<Int, EffectSettings>> = listOf(
            0 to DistortionSettings(drive = 1.2f),
            0 to DistortionSettings(toneHz = Float.NaN),
            1 to EqSettings().withBand(2) { it.copy(gainDb = 24f) },
            1 to threeBands,
            1 to fiveBands,
            2 to CompressorSettings(ratio = 0.5f),
            2 to CompressorSettings(thresholdDb = 1f),
            3 to ReverbSettings(decaySeconds = 30f),
            4 to DelaySettings(feedback = 1f),
            4 to DelaySettings(timeMs = 0f),
        )
        for ((n, settings) in bad) {
            for (edit in settingsEdits(first, id(n), settings)) {
                assertEquals(EditRejection.EffectSettingOutOfRange, rejected(ProjectEditor.apply(all, edit)), "$settings")
            }
        }
        // The ends of the ranges are inside them.
        val edge = CompressorSettings(thresholdDb = -60f, ratio = 20f, attackMs = 0.1f, releaseMs = 2000f, kneeDb = 0f, makeupDb = 24f)
        assertEquals(edge, all.with(AdjustEffect(first, id(2), edge)).chain(first)[2].settings)
    }

    @Test
    fun settingAnEffectTheRackDoesNotHoldIsRejected() {
        val one = project.with(AddEffect(first, EffectType.Reverb, id(1)))
        for (edit in settingsEdits(first, id(7), ReverbSettings())) assertEquals(EditRejection.UnknownEffect(id(7)), rejected(ProjectEditor.apply(one, edit)))
        for (edit in settingsEdits(RackTarget.Master, id(1), ReverbSettings())) assertEquals(EditRejection.UnknownEffect(id(1)), rejected(ProjectEditor.apply(one, edit)))
        for (edit in settingsEdits(nowhere, id(1), ReverbSettings())) assertEquals(EditRejection.UnknownTrack(TrackId("x")), rejected(ProjectEditor.apply(one, edit)))
    }

    // --- An effect of an unknown type (spec FR-038) ------------------------------------------------------------------

    @Test
    fun anUnknownEffectMayBeMoved() {
        assertEquals(listOf(id(9), id(1), id(3)), withUnknown.with(MoveEffect(first, id(9), MoveDirection.Up)).chain(first).map { it.id })
        assertEquals(listOf(id(1), id(3), id(9)), withUnknown.with(MoveEffect(first, id(9), MoveDirection.Down)).chain(first).map { it.id })
        assertEquals(limiter, withUnknown.with(MoveEffect(first, id(9), MoveDirection.Down)).chain(first).last())
    }

    @Test
    fun anUnknownEffectMayBeRemoved() {
        assertEquals(listOf(id(1), id(3)), withUnknown.with(RemoveEffect(first, id(9))).chain(first).map { it.id })
    }

    @Test
    fun anUnknownEffectAcceptsNothingElse() {
        assertEquals(EditRejection.EffectTypeMismatch, rejected(ProjectEditor.apply(withUnknown, SetEffectOn(first, id(9), false))))
        assertEquals(EditRejection.EffectTypeMismatch, rejected(ProjectEditor.apply(withUnknown, SetEffectOn(first, id(9), true))))
        val candidates = EffectType.entries.map { EffectSettings.defaultOf(it) } + limiter.settings + UnknownEffectSettings("limiter", JsonObject(emptyMap()))
        for (settings in candidates) {
            for (edit in settingsEdits(first, id(9), settings)) assertEquals(EditRejection.EffectTypeMismatch, rejected(ProjectEditor.apply(withUnknown, edit)))
        }
        // The effects around it stay fully editable, and it counts towards the rack's eight.
        assertFalse(withUnknown.with(SetEffectOn(first, id(1), false)).chain(first)[0].on)
        val full = withUnknown.with(*Array(5) { AddEffect(first, EffectType.Delay, id(20 + it)) })
        assertEquals(EditRejection.RackFull, rejected(ProjectEditor.apply(full, AddEffect(first, EffectType.Delay, id(30)))))
    }

    // --- Purity and undo (spec FR-014; SC-007) -----------------------------------------------------------------------

    @Test
    fun aRackEditTouchesNothingButItsRack() {
        val edits = listOf(
            AddEffect(first, EffectType.Compressor, id(1)),
            AdjustEffect(first, id(1), CompressorSettings(ratio = 6f)),
            SetEffectOn(first, id(1), false),
            SetRackOn(first, false),
            AddEffect(first, EffectType.Reverb, id(2)),
            MoveEffect(first, id(2), MoveDirection.Up),
            RemoveEffect(first, id(1)),
        )
        var current = project
        for (edit in edits) {
            current = current.with(edit)
            assertEquals(project, current.withoutRacks(), "$edit")
            assertEquals(project.tracks[1], current.tracks[1], "$edit")
            assertEquals(EffectRack.Empty, current.masterEffects, "$edit")
        }
        assertEquals(EffectRack(on = false, chain = persistentListOf(Effect(id(2), settings = ReverbSettings()))), current.rack(first))
    }

    @Test
    fun applyingAnEditIsPure() {
        val edit = AddEffect(first, EffectType.Delay, id(1))
        assertEquals(ProjectEditor.apply(project, edit), ProjectEditor.apply(project, edit))
        assertEquals(EffectRack.Empty, project.rack(first))
    }

    @Test
    fun twoHundredRandomEditsUndoToTheFirstDocumentExactly() {
        val random = Random(13)
        var history = EditHistory.start(withUnknown, capacity = EDITS)
        var counter = 100
        var rejections = 0
        while (history.past.size < EDITS) {
            val present = history.present
            val target = targets.random(random)
            val existing = present.chain(target).randomOrNull(random)
            val edit = if (existing == null) {
                AddEffect(target, EffectType.entries.random(random), id(counter++))
            } else {
                when (random.nextInt(7)) {
                    0 -> AddEffect(target, EffectType.entries.random(random), id(counter++))
                    1 -> RemoveEffect(target, existing.id)
                    2 -> MoveEffect(target, existing.id, MoveDirection.entries.random(random))
                    3 -> SetEffectOn(target, existing.id, random.nextBoolean())
                    4 -> SetRackOn(target, random.nextBoolean())
                    5 -> SetEffectSettings(target, existing.id, EffectPresets.of(existing.type ?: EffectType.Reverb).random(random).settings)
                    else -> AdjustEffect(target, existing.id, randomSettings(existing.type ?: EffectType.Reverb, random))
                }
            }
            when (val result = ProjectEditor.apply(present, edit)) {
                is EditResult.Applied -> history = history.push(result.project)
                is EditResult.Rejected -> rejections++
            }
        }
        val last = history.present
        assertNotEquals(withUnknown, last)
        assertTrue(rejections > 0, "the run never met a full rack, an end or the unknown effect")
        assertTrue(history.snapshots.all { snapshot -> targets.all { snapshot.chain(it).size <= EffectRack.MAX } })
        repeat(EDITS) { history = history.undo() }
        assertEquals(withUnknown, history.present)
        assertFalse(history.canUndo)
        repeat(EDITS) { history = history.redo() }
        assertEquals(last, history.present)
    }

    private fun randomSettings(type: EffectType, random: Random): EffectSettings {
        var settings = EffectSettings.defaultOf(type)
        for (setting in EffectSettings.settingsOf(type)) settings = setting.withValue(settings, setting.valueOf(random.nextFloat()))
        return settings
    }

    /** This project with every rack emptied and switched on: what a rack edit must leave equal to the start. */
    private fun Project.withoutRacks(): Project =
        copy(masterEffects = EffectRack.Empty, tracks = tracks.map { it.copy(effects = EffectRack.Empty) }.toPersistentList())

    private companion object {
        const val EDITS = 200
    }
}
