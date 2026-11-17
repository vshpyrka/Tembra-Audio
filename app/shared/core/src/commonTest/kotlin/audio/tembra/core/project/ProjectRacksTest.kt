package audio.tembra.core.project

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The racks' derived values (feature 013, contracts/effects-session.md "Counts"; data-model.md §1): what the track
 * menu, the master strip's button and the overload watch read from a project.
 */
class ProjectRacksTest {

    private val first = RackTarget.Track(trackId(1))
    private val second = RackTarget.Track(trackId(2))

    private fun effect(n: Int, on: Boolean = true): Effect = Effect(EffectId("effect-$n"), on, if (n % 2 == 0) ReverbSettings() else CompressorSettings())

    private val trackRack = EffectRack(chain = persistentListOf(effect(1), effect(2, on = false), effect(3)))
    private val masterRack = EffectRack(chain = persistentListOf(Effect(EffectId("effect-9"), settings = DelaySettings())))
    private val base: Project = project(track(1), track(2))
    private val project: Project = base.copy(tracks = base.tracks.replacingAt(0, base.tracks[0].copy(effects = trackRack)), masterEffects = masterRack)

    @Test
    fun rackIsTheTracksOrTheMasters() {
        assertEquals(trackRack, project.rack(first))
        assertEquals(EffectRack.Empty, project.rack(second))
        assertEquals(masterRack, project.rack(RackTarget.Master))
        assertNull(project.rack(RackTarget.Track(TrackId("x"))))
    }

    @Test
    fun effectCountIsTheLengthOfTheChain() {
        assertEquals(3, project.effectCount(first))
        assertEquals(0, project.effectCount(second))
        assertEquals(1, project.effectCount(RackTarget.Master))
        assertEquals(0, project.effectCount(RackTarget.Track(TrackId("x"))))
        // The count does not follow the switches.
        assertEquals(3, project.copy(tracks = project.tracks.replacingAt(0, project.tracks[0].copy(effects = trackRack.copy(on = false)))).effectCount(first))
    }

    @Test
    fun effectsSoundingCountsTheEffectsThatAreOnWhileTheRackIsOn() {
        assertEquals(2, project.effectsSounding(first))
        assertEquals(0, project.effectsSounding(second))
        assertEquals(1, project.effectsSounding(RackTarget.Master))
        assertEquals(0, project.effectsSounding(RackTarget.Track(TrackId("x"))))
        assertEquals(0, project.copy(masterEffects = masterRack.copy(on = false)).effectsSounding(RackTarget.Master))
    }

    @Test
    fun anyEffectSoundingLooksAtEveryRack() {
        assertTrue(project.anyEffectSounding)
        assertFalse(base.anyEffectSounding)
        assertTrue(base.copy(masterEffects = masterRack).anyEffectSounding)
        assertTrue(project.copy(masterEffects = EffectRack.Empty).anyEffectSounding)
        assertFalse(base.copy(masterEffects = masterRack.copy(on = false)).anyEffectSounding)
        val silent = EffectRack(chain = persistentListOf(effect(1, on = false)))
        assertFalse(base.copy(tracks = base.tracks.replacingAt(1, base.tracks[1].copy(effects = silent))).anyEffectSounding)
    }

    @Test
    fun rackTargetsAreTheTracksInOrderThenTheMaster() {
        assertEquals(listOf(first, second, RackTarget.Master), project.rackTargets)
        assertEquals(listOf<RackTarget>(RackTarget.Master), ProjectFixtures.empty.rackTargets)
    }
}
