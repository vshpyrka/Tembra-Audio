package audio.tembra.data.projects

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.EditHistory
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.rack
import audio.tembra.core.project.rackTargets
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Automation edits are undone exactly and saved whole (feature 015, SC-008; contracts/document-and-session.md §10):
 * 200 random edits (points added, moved and removed, bends, recorded passes, switches, clears, effects moved and
 * removed) leave a project that reads back equal from its document, and their undos return the first document byte
 * for byte.
 */
class AutomationRandomEditsTest {

    private val codec = ProjectDocumentCodec()

    private fun text(project: Project): String = codec.encode(ProjectDocument(project = project))

    /** Every setting of [project] that can follow a curve. */
    private fun settings(project: Project): List<AutomationTarget> {
        val own = project.tracks.flatMap { listOf(AutomationTarget.TrackVolume(it.id), AutomationTarget.TrackPan(it.id)) } + AutomationTarget.MasterVolume
        val knobs = project.rackTargets.flatMap { rack ->
            project.rack(rack)?.chain.orEmpty().flatMap { effect ->
                effect.type?.let { type -> EffectSettings.settingsOf(type).map { AutomationTarget.EffectKnob(rack, effect.id, SettingKey.of(it)) } }.orEmpty()
            }
        }
        return own + knobs
    }

    private fun randomBend(random: Random): Bend? = if (random.nextInt(3) == 0) null else Bend(random.nextInt(0, 9) / 8f, random.nextInt(0, 9) / 8f)

    /** One random edit of [project]; some are refused, which the test counts and passes over. */
    private fun randomEdit(project: Project, random: Random): ProjectEdit {
        val all = settings(project)
        val automated = project.automatedTargets
        val target = if (automated.isNotEmpty() && random.nextInt(3) != 0) automated[random.nextInt(automated.size)] else all[random.nextInt(all.size)]
        val scale = checkNotNull(project.scale(target))
        val curve: AutomationCurve? = project.automation(target)
        val at = Beats(random.nextInt(0, 64) / 4.0)
        fun value(): Float = scale.valueAt(random.nextInt(0, 17) / 16f)
        return when (random.nextInt(12)) {
            0, 1, 2 -> AddAutomationPoint(target, at)
            3, 4 -> if (curve == null) {
                AddAutomationPoint(target, at)
            } else {
                // One point moved between its neighbours, with a new value and now and then a bend.
                val index = random.nextInt(curve.points.size)
                val low = curve.points.getOrNull(index - 1)?.beats?.value ?: 0.0
                val high = curve.points.getOrNull(index + 1)?.beats?.value ?: (low + 8.0)
                val place = low + (high - low) * random.nextInt(0, 5) / 4.0
                MoveAutomationPoints(target, index, persistentListOf(AutomationPoint(Beats(place), value(), randomBend(random))))
            }
            5 -> if (curve == null) AddAutomationPoint(target, at) else RemoveAutomationPoints(target, random.nextInt(curve.points.size), 1, at)
            6 -> if (curve == null || curve.points.size < 2) AddAutomationPoint(target, at) else SetAutomationBend(target, random.nextInt(curve.points.size - 1), randomBend(random))
            7 -> if (curve == null) AddAutomationPoint(target, at) else SetAutomationOn(target, !curve.on, at)
            8 -> if (curve == null) AddAutomationPoint(target, at) else ClearAutomation(target, at)
            9, 10 -> {
                // A pass: two stretches on this setting and one on another.
                val other = all[random.nextInt(all.size)]
                val otherScale = checkNotNull(project.scale(other))
                fun stretch(to: AutomationTarget, from: Double, values: List<Float>): AutomationWrite =
                    AutomationWrite(to, Beats(from), Beats(from + values.size - 1), values.mapIndexed { step, v -> AutomationPoint(Beats(from + step), v) }.toPersistentList())
                val first = random.nextInt(0, 32).toDouble()
                RecordAutomation(
                    persistentListOf(
                        stretch(target, first, List(random.nextInt(1, 6)) { value() }),
                        stretch(other, first + 2, List(random.nextInt(1, 4)) { otherScale.valueAt(random.nextFloat()) }),
                        stretch(target, first + random.nextInt(0, 8), List(random.nextInt(1, 6)) { value() }),
                    ),
                )
            }
            else -> {
                // An effect moved, and now and then removed, as long as a rack with more than one is left.
                val racks = project.rackTargets.filter { (project.rack(it)?.chain?.size ?: 0) > 1 }
                if (racks.isEmpty()) return AddAutomationPoint(target, at)
                val rack: RackTarget = racks[random.nextInt(racks.size)]
                val chain = checkNotNull(project.rack(rack)).chain
                val effect = chain[random.nextInt(chain.size)]
                if (random.nextInt(8) == 0) RemoveEffect(rack, effect.id) else MoveEffect(rack, effect.id, if (random.nextBoolean()) MoveDirection.Up else MoveDirection.Down)
            }
        }
    }

    @Test
    fun twoHundredRandomAutomationEditsAndTheirUndosReturnTheFirstDocumentExactly() {
        val random = Random(8)
        val first = AutomationProjectFixture.build()
        val firstText = text(first)
        var history = EditHistory.start(first, capacity = 400)
        val kinds = HashMap<String, Int>()
        var refused = 0
        var tries = 0
        while (history.past.size < 200) {
            check(++tries < 4_000) { "the random edits stopped applying: ${history.past.size} steps after $tries tries" }
            val edit = randomEdit(history.present, random)
            when (val result = ProjectEditor.apply(history.present, edit)) {
                is EditResult.Rejected -> refused++
                is EditResult.Applied -> if (result.project != history.present) {
                    history = history.push(result.project)
                    kinds[edit::class.simpleName.orEmpty()] = (kinds[edit::class.simpleName.orEmpty()] ?: 0) + 1
                    // Every step leaves a document that reads back to the same project.
                    val saved = text(result.project)
                    assertEquals(result.project, assertIs<DecodeResult.Decoded>(codec.decode(saved), "step ${history.past.size}: $edit").document.project, "step ${history.past.size}: $edit")
                }
            }
        }
        for (kind in listOf("AddAutomationPoint", "MoveAutomationPoints", "RemoveAutomationPoints", "SetAutomationBend", "SetAutomationOn", "ClearAutomation", "RecordAutomation", "MoveEffect", "RemoveEffect")) {
            assertTrue((kinds[kind] ?: 0) > 0, "no $kind among the 200 steps: $kinds")
        }
        assertTrue(refused < tries / 2, "$refused of $tries edits were refused: the test edits too little")

        val edited = history.present
        val reopened = assertIs<DecodeResult.Decoded>(codec.decode(text(edited))).document.project
        assertEquals(edited, reopened)
        assertEquals(text(edited), text(reopened))

        repeat(200) { history = history.undo() }
        assertEquals(first, history.present)
        assertEquals(firstText, text(history.present))
        repeat(200) { history = history.redo() }
        assertEquals(edited, history.present)
    }
}
