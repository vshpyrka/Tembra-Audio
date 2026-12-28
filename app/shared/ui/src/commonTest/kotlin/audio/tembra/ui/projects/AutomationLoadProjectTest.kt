package audio.tembra.ui.projects

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.followed
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.lengthBeats
import audio.tembra.core.project.rack
import audio.tembra.core.project.rackTargets
import audio.tembra.data.projects.DecodeResult
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.ProjectDocumentCodec
import audio.tembra.data.projects.ProjectValidator
import audio.tembra.ui.session.AutomationMapper
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The load project of feature 015 (spec SC-007; contracts/perf-instrumentation.md "The load project"): feature 013's
 * load project, unchanged, with a curve of 64 points on the volume, the pan and two effect settings of every one of
 * its eight tracks and on the master volume, 33 curves that all play; the eighth track's volume curve holds 400
 * points. Every curve alternates ramps, sudden changes and bends from the project's start to its end, so no setting
 * rests anywhere. Built through the editor, accepted by the validator and written at version 3.
 */
class AutomationLoadProjectTest {

    private companion object {
        /** The demo's loops are 31 s at 48 kHz. */
        const val LOOP_FRAMES = 31L * 48_000

        /** The least a stretch moves its control: a tenth of the travel. */
        const val MOVE = 0.1f

        /** The least a bent stretch stands off the straight line half way along: a hundredth of the travel. */
        const val BENT = 0.01f
    }

    /** The import of the demo's loop [loop] (0…3) as the repository answers it. */
    private fun accepted(loop: Int): ImportResult.Accepted {
        val fileName = DemoProject.LOOPS[loop].fileName
        val id = AudioAssetId("abcd"[loop].toString().repeat(64))
        val asset = AudioAsset(fileName, AudioFormat.Wav, channels = 1, sampleRate = 48_000, frames = LOOP_FRAMES, byteSize = 96_044)
        return ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/$fileName", "/fake/cache/$fileName.peaks")
    }

    private val loops = List(EffectsLoadProject.TRACKS) { accepted(it % DemoProject.LOOPS.size) }

    private suspend fun empty(): Project = FakeProjectRepository().create(AutomationLoadProject.NAME, AutomationLoadProject.ID)

    private suspend fun built(): Project = assertNotNull(AutomationLoadProject.build(empty(), loops), "the editor refused a step")

    /** The setting whose curve holds the many points: the eighth track's volume. */
    private fun many(project: Project): AutomationTarget = AutomationTarget.TrackVolume(project.tracks[7].id)

    @Test
    fun theEffectsLoadProjectIsKeptWholeAndOnlyCurvesAreAdded() = runTest {
        val empty = empty()
        val effects = assertNotNull(EffectsLoadProject.build(empty, loops))
        val project = assertNotNull(AutomationLoadProject.build(empty, loops))
        assertEquals(emptyList(), effects.automatedTargets, "feature 013's own project holds no curve")
        assertEquals(8, project.tracks.size)
        // Each build draws its own ids; what the tracks hold is compared.
        assertEquals(effects.tracks.map { it.name }, project.tracks.map { it.name }, "the eight tracks, in their order")
        for ((built, kept) in project.tracks.zip(effects.tracks)) {
            assertEquals(kept.clips.map { it.assetId to it.startBeats }, built.clips.map { it.assetId to it.startBeats }, "the clips of ${kept.name}")
            assertEquals(kept.effects.chain.map { it.type to it.settings }, built.effects.chain.map { it.type to it.settings }, "the rack of ${kept.name}")
            assertEquals(kept.gainDb to kept.pan, built.gainDb to built.pan, "the fader and the pan of ${kept.name} keep their stored values")
        }
        assertEquals(effects.masterEffects.chain.map { it.type to it.settings }, project.masterEffects.chain.map { it.type to it.settings })
        assertEquals(effects.masterVolume, project.masterVolume)
        assertEquals(26, project.rackTargets.sumOf { project.effectCount(it) })
        assertEquals(effects.lengthBeats, project.lengthBeats, "a curve adds no length")
    }

    @Test
    fun everyTrackHasACurveOnItsVolumeItsPanAndTwoEffectSettingsAndTheMasterOnItsVolume() = runTest {
        val project = built()
        assertEquals(33, AutomationLoadProject.CURVES)
        assertEquals(AutomationLoadProject.CURVES, project.automatedTargets.size)
        project.tracks.forEachIndexed { index, track ->
            val rack = RackTarget.Track(track.id)
            val curves = project.automated(rack)
            assertEquals(4, curves.size, "the curves of track ${index + 1}")
            assertEquals<AutomationTarget>(AutomationTarget.TrackVolume(track.id), curves[0])
            assertEquals<AutomationTarget>(AutomationTarget.TrackPan(track.id), curves[1])
            // The equaliser's second band is swept, and the mix of the track's third effect moves.
            val equaliser = track.effects.chain.first()
            val third = track.effects.chain.last()
            assertEquals(EffectType.ParametricEq, equaliser.type)
            assertEquals(EffectsLoadProject.effectsOfTrack(index + 1).last(), third.type)
            assertEquals<AutomationTarget>(AutomationTarget.EffectKnob(rack, equaliser.id, SettingKey("frequency", band = 1)), curves[2])
            assertEquals<AutomationTarget>(AutomationTarget.EffectKnob(rack, third.id, SettingKey("mix")), curves[3])
        }
        assertEquals(listOf<AutomationTarget>(AutomationTarget.MasterVolume), project.automated(RackTarget.Master), "the master's rack carries no curve")
    }

    @Test
    fun everyCurveIsOnAndPlaysSoTheEngineIsGivenAllThirtyThree() = runTest {
        val project = built()
        for (target in project.automatedTargets) {
            val curve = assertNotNull(project.automation(target), "$target")
            assertTrue(curve.on, "$target is on")
            assertEquals(curve, project.followed(target), "$target is a setting its effect uses, so its curve plays")
        }
        // As the session hands them over once every effect has its handle.
        val handles = project.rackTargets.flatMap { project.rack(it)?.chain.orEmpty() }.mapIndexed { index, effect -> effect.id to index + 1 }.toMap()
        val playing = AutomationMapper().playing(project, handles)
        assertEquals(33, playing.size)
        assertEquals(32 * 64 + 400, playing.sumOf { it.points.count })
    }

    @Test
    fun everyCurveHoldsSixtyFourPointsAndTheEighthTracksVolumeFourHundred() = runTest {
        val project = built()
        assertEquals(64, AutomationLoadProject.POINTS)
        assertEquals(400, AutomationLoadProject.MANY_POINTS)
        val many = many(project)
        assertTrue(many in project.automatedTargets)
        for (target in project.automatedTargets) {
            val points = assertNotNull(project.automation(target)).points
            assertEquals(if (target == many) 400 else 64, points.size, "$target")
        }
    }

    @Test
    fun everyCurveAlternatesRampsSuddenChangesAndBendsFromTheStartToTheEnd() = runTest {
        val project = built()
        val end = project.lengthBeats
        assertTrue(end.value > 0.0)
        for (target in project.automatedTargets) {
            val scale = assertNotNull(project.scale(target), "$target")
            val curve = assertNotNull(project.automation(target), "$target")
            val points = curve.points
            assertTrue(curve.holds(scale), "$target keeps the rules of a document's curve")
            assertEquals(0.0, points.first().beats.value, "$target begins where the project does")
            assertEquals(end.value, points.last().beats.value, "$target ends where the project does")
            for (index in 0 until points.lastIndex) {
                val here = points[index]
                val next = points[index + 1]
                val stretch = "$target, the stretch after point $index"
                val moved = abs(scale.travelOf(next.value) - scale.travelOf(here.value))
                assertTrue(moved >= MOVE, "$stretch moves the control by $moved of its travel")
                when (index % 3) {
                    0 -> {
                        assertTrue(next.beats > here.beats, "$stretch is a ramp: it has a length")
                        assertNull(here.bend, "$stretch is a ramp: a straight line")
                    }
                    1 -> assertEquals(here.beats.value, next.beats.value, "$stretch is a sudden change: two points at one place")
                    else -> {
                        assertTrue(next.beats > here.beats, "$stretch is a bend: it has a length")
                        assertNotNull(here.bend, "$stretch is a bend: a curved line")
                        // Half way along a bent stretch the control is not where the straight line would have it.
                        val middle = Beats((here.beats.value + next.beats.value) / 2)
                        val straight = (scale.travelOf(here.value) + scale.travelOf(next.value)) / 2
                        assertTrue(abs(scale.travelOf(curve.valueAt(middle, scale)) - straight) > BENT, "$stretch leaves the straight line")
                    }
                }
            }
        }
    }

    @Test
    fun theCurvesTakeTurnsAtTheLevelsSoTheMixDoesNotSwingAsOne() = runTest {
        val project = built()
        val starts = project.automatedTargets.map { target ->
            val scale = assertNotNull(project.scale(target))
            scale.travelOf(assertNotNull(project.automation(target)).points.first().value)
        }
        for (index in 0 until starts.size - 2) {
            val three = starts.subList(index, index + 3)
            assertTrue(abs(three[0] - three[1]) >= MOVE && abs(three[1] - three[2]) >= MOVE && abs(three[0] - three[2]) >= MOVE, "curves $index to ${index + 2} begin at $three")
        }
    }

    @Test
    fun theDocumentIsOneTheAppAcceptsAndIsWrittenAtVersionThree() = runTest {
        val empty = empty()
        val effects = assertNotNull(EffectsLoadProject.build(empty, loops))
        val project = assertNotNull(AutomationLoadProject.build(empty, loops))
        assertEquals(emptyList(), ProjectValidator.validate(project))
        assertEquals(1, ProjectDocument.versionOf(effects), "feature 013's own project needs no newer version")
        assertEquals(3, ProjectDocument.versionOf(project))
        val codec = ProjectDocumentCodec()
        val written = codec.encode(ProjectDocument(project = project))
        assertTrue(written.startsWith("{\n  \"formatVersion\": 3,\n"), written.take(40))
        val read = assertIs<DecodeResult.Decoded>(codec.decode(written)).document.project
        assertEquals(
            project.automatedTargets.map { it to project.automation(it) },
            read.automatedTargets.map { it to read.automation(it) },
            "every curve is read back as it was written",
        )
    }
}
