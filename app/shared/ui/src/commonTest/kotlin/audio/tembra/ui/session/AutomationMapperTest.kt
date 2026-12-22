package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TravelLaw
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Project
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.rack
import audio.tembra.engine.AutomationAudio
import audio.tembra.engine.EngineCurve
import audio.tembra.engine.EngineCurveKind
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.ui.session.AutomationProjects.curve
import audio.tembra.ui.session.AutomationProjects.with
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Which curves the engine is given and how (feature 015, T023; contracts/document-and-session.md §5 rule 1): a curve
 * plays when it is on, its setting resolves, its effect has a handle and is using the setting, and no hand is writing
 * it; its address is the track's index, or 64 for the master, with the effect's handle and the parameter's index; its
 * points are in the unit of the setter it replaces, with the control's travel beside each value; and a curve that was
 * not touched keeps the points it was packed into.
 */
class AutomationMapperTest {
    private val mapper = AutomationMapper()
    private val project = AutomationProjects.automated()

    /** The handle the engine gave each effect: the numbers are the test's own. */
    private val handles = mapOf(
        AutomationProjects.distortion to 11,
        AutomationProjects.equaliser to 12,
        AutomationProjects.delay to 13,
        AutomationProjects.reverb to 14,
    )

    private fun playing(of: Project = project, held: Set<AutomationTarget> = emptySet(), with: Map<EffectId, Int> = handles): List<EngineCurve> =
        mapper.playing(of, with, held)

    private fun addresses(curves: List<EngineCurve>): List<String> =
        curves.map { "${it.target}:${it.kind.name.lowercase()}:${it.effect}:${it.param}" }

    private fun changedEffect(project: Project, rack: RackTarget, id: EffectId, change: (Effect) -> Effect): Project {
        val chain = checkNotNull(project.rack(rack)).chain
        val index = chain.indexOfFirst { it.id == id }
        val next = EffectRack(on = checkNotNull(project.rack(rack)).on, chain = chain.replacingAt(index, change(chain[index])))
        return when (rack) {
            RackTarget.Master -> project.copy(masterEffects = next)
            is RackTarget.Track -> {
                val at = project.tracks.indexOfFirst { it.id == rack.id }
                project.copy(tracks = project.tracks.replacingAt(at, project.tracks[at].copy(effects = next)))
            }
        }
    }

    // --- What plays ------------------------------------------------------------------------------------------------------

    @Test
    fun theCurvesThatAreOnPlayInTheProjectsOrderAtTheEnginesAddresses() {
        // The drums' volume and pan, the distortion's drive (parameter 1 of 5), the second band's gain (parameter
        // 6 + 3 of the equaliser), then the master's volume. The bass's volume is off.
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "0:effect:11:1", "0:effect:12:9", "64:volume:0:0"), addresses(playing()))
    }

    @Test
    fun aCurveThatIsOffPlaysNothingAndOneSwitchedOnDoes() {
        val on = project.withAutomation(AutomationProjects.bassVolume, checkNotNull(project.automation(AutomationProjects.bassVolume)).copy(on = true))
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "0:effect:11:1", "0:effect:12:9", "1:volume:0:0", "64:volume:0:0"), addresses(playing(on)))
        assertNull(mapper.curve(project, AutomationProjects.bassVolume, handles))
        assertNotNull(mapper.curve(on, AutomationProjects.bassVolume, handles))
    }

    @Test
    fun aSettingAHandIsWritingPlaysNoCurve() {
        val held = setOf<AutomationTarget>(AutomationProjects.drumsVolume, AutomationProjects.bandGain)
        assertEquals(listOf("0:pan:0:0", "0:effect:11:1", "64:volume:0:0"), addresses(playing(held = held)))
    }

    @Test
    fun anEffectWithoutAHandlePlaysNoCurve() {
        // The engine refused the distortion, or this version does not know the effect's type.
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "0:effect:12:9", "64:volume:0:0"), addresses(playing(with = handles - AutomationProjects.distortion)))
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "64:volume:0:0"), addresses(playing(with = emptyMap())))
        val unknown = changedEffect(project, AutomationProjects.drumsRack, AutomationProjects.distortion) {
            it.copy(settings = UnknownEffectSettings("limiter", JsonObject(mapOf("type" to JsonPrimitive("limiter")))))
        }
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "0:effect:12:9", "64:volume:0:0"), addresses(playing(unknown)))
    }

    @Test
    fun aSettingItsEffectIsNotUsingPlaysNoCurve() {
        // A band that is a cut has no gain; a delay in time does not read its free time (spec FR-050).
        val cut = changedEffect(project, AutomationProjects.drumsRack, AutomationProjects.equaliser) { effect ->
            val settings = effect.settings as EqSettings
            effect.copy(settings = settings.copy(bands = settings.bands.replacingAt(1, settings.bands[1].copy(type = EqBandType.LowCut))))
        }
        assertEquals(listOf("0:volume:0:0", "0:pan:0:0", "0:effect:11:1", "64:volume:0:0"), addresses(playing(cut)))

        val free = project.with(AutomationProjects.delayTime, 0.0 to 0.2f, 4.0 to 0.6f)
        assertTrue("1:effect:13:1" in addresses(playing(free)))
        val inTime = changedEffect(free, AutomationProjects.bassRack, AutomationProjects.delay) { it.copy(settings = (it.settings as DelaySettings).copy(sync = true)) }
        assertTrue("1:effect:13:1" !in addresses(playing(inTime)))
    }

    @Test
    fun aCurveBehindABandAnEffectOrARackThatIsOffStillPlays() {
        // Its controls keep moving, and the sound is right the moment the switch goes back on.
        val bandOff = changedEffect(project, AutomationProjects.drumsRack, AutomationProjects.equaliser) { effect ->
            val settings = effect.settings as EqSettings
            effect.copy(settings = settings.copy(bands = settings.bands.replacingAt(1, settings.bands[1].copy(on = false))))
        }
        val effectOff = changedEffect(bandOff, AutomationProjects.drumsRack, AutomationProjects.distortion) { it.copy(on = false) }
        val rackOff = effectOff.copy(tracks = effectOff.tracks.replacingAt(0, effectOff.tracks[0].copy(effects = effectOff.tracks[0].effects.copy(on = false), muted = true)))
        assertEquals(addresses(playing()), addresses(playing(rackOff)))
    }

    @Test
    fun aKeyTheEffectsTypeDoesNotHavePlaysNothing() {
        // A distortion has no "decay": such a curve is never in a document the editor made, and it is not the engine's.
        assertNull(mapper.curve(project, AutomationTarget.EffectKnob(AutomationProjects.drumsRack, AutomationProjects.distortion, SettingKey("decay")), handles))
        assertNull(mapper.curve(project, AutomationTarget.EffectKnob(AutomationProjects.drumsRack, EffectId("gone"), SettingKey("drive")), handles))
        assertNull(mapper.curve(project, AutomationTarget.TrackVolume(TrackId("gone")), handles))
    }

    // --- The addresses -------------------------------------------------------------------------------------------------

    @Test
    fun theTargetsFollowAMovedTrackAndTheMasterIs64() {
        val moved = project.copy(tracks = persistentListOf(project.tracks[1], project.tracks[2], project.tracks[0]))
        assertEquals(listOf("2:volume:0:0", "2:pan:0:0", "2:effect:11:1", "2:effect:12:9", "64:volume:0:0"), addresses(playing(moved)))
        val master = project.with(AutomationProjects.reverbMix, 0.0 to 0f, 4.0 to 1f)
        assertEquals("64:effect:14:3", addresses(playing(master)).last())
        assertEquals(AutomationAudio.MASTER_TARGET, playing().last().target)
    }

    @Test
    fun aTrackPastTheLastTheEngineHasPlaysNothing() {
        var crowded = project
        repeat(AutomationAudio.MASTER_TARGET - project.tracks.size + 1) { crowded = crowded.copy(tracks = crowded.tracks.adding(Track.new(TrackId("more-$it"), "More", 0))) }
        val last = crowded.tracks.last().id
        val atTheEnd = crowded.with(AutomationTarget.TrackVolume(last), 0.0 to 0.5f)
        assertEquals(65, atTheEnd.tracks.size)
        assertNull(mapper.curve(atTheEnd, AutomationTarget.TrackVolume(last), handles))
        assertEquals(addresses(playing()), addresses(playing(atTheEnd)))
    }

    @Test
    fun everyKnobOfEveryEffectIsTheParameterItsValueIsSentAs() {
        // The curve replaces `setEffectParam(handle, index, value)`: the index and the unit are those of the block of
        // values the effect is created with.
        val settings: List<EffectSettings> = listOf(DistortionSettings(), EqSettings.Default, CompressorSettings(), ReverbSettings(), DelaySettings(sync = false))
        assertEquals(EffectType.entries.toSet(), settings.map { it.type }.toSet())
        for (stored in settings) {
            val type = checkNotNull(stored.type)
            for (setting in EffectSettings.settingsOf(type)) {
                val target = AutomationTarget.EffectKnob(RackTarget.Master, EffectId("effect"), SettingKey.of(setting))
                val odd = setting.valueOf(0.37f)
                val values = setting.withValue(stored, odd).values(project.timeSignature)
                val param = assertNotNull(AutomationMapper.parameterOf(type, target), "$type ${setting.id}")
                assertEquals(setting.valueIn(setting.withValue(stored, odd)), values[param], "$type ${setting.id} (band ${setting.band}) is parameter $param")
                assertEquals(odd, AutomationMapper.engineValue(target, odd))
            }
        }
    }

    @Test
    fun everyKnobsCurveIsOneTheEngineTakes() = runTest {
        // The fake applies the engine's argument rules: a range above zero for a logarithmic law, a parameter below 24.
        val engine = FakeAudioEngine()
        engine.openTransport()
        val settings: List<EffectSettings> = listOf(DistortionSettings(), EqSettings.Default, CompressorSettings(), ReverbSettings(), DelaySettings(sync = false))
        var sent = 0
        for (stored in settings) {
            val effect = Effect(EffectId("effect"), settings = stored)
            var holder = project.copy(masterEffects = EffectRack(chain = persistentListOf(effect)))
            for (setting in EffectSettings.settingsOf(checkNotNull(stored.type))) {
                val target = AutomationTarget.EffectKnob(RackTarget.Master, effect.id, SettingKey.of(setting))
                holder = holder.with(target, 0.0 to 0f, 2.0 to 1f, 4.0 to 0.5f, bend = Bend(0.25f, 0.75f))
                val curve = assertNotNull(mapper.curve(holder, target, mapOf(effect.id to 7)), "${stored.type} ${setting.id}")
                assertEquals(EffectSettingScale.of(setting).law, curve.law)
                engine.setAutomation(curve)
                sent++
            }
        }
        assertEquals(emptyList(), engine.refusedAutomationCalls)
        assertEquals(sent, engine.calls.count { it.startsWith("setAutomation(") })
    }

    // --- The points ----------------------------------------------------------------------------------------------------

    @Test
    fun aValueIsInTheUnitOfTheSetterTheCurveReplaces() {
        val curves = playing(
            project
                .withAutomation(AutomationProjects.drumsVolume, project.curve(AutomationProjects.drumsVolume, 0.0 to 0.5f).let { it.copy(points = it.points.replacingAt(0, it.points[0].copy(value = -6f))) })
                .withAutomation(AutomationProjects.drumsPan, project.curve(AutomationProjects.drumsPan, 0.0 to 0.25f))
                .withAutomation(AutomationProjects.master, project.curve(AutomationProjects.master, 0.0 to 0.8f))
                .withAutomation(AutomationProjects.drive, project.curve(AutomationProjects.drive, 0.0 to 0.6f)),
        )
        val (volume, pan, drive, _, master) = curves
        assertTrue(abs(volume.points.values[0] - 10f.pow(-6f / 20f)) < 1e-6f, "a fader's -6 dB is the gain ${volume.points.values[0]}")
        assertEquals(-0.5f, pan.points.values[0])
        assertEquals(0.6f, drive.points.values[0])
        assertEquals(0.8f, master.points.values[0])

        // Silence is the gain 0, at the bottom of the fader's travel.
        val silent = project.withAutomation(AutomationProjects.drumsVolume, project.curve(AutomationProjects.drumsVolume, 0.0 to 0f))
        assertEquals(0f, playing(silent).first().points.values[0])
        assertEquals(0f, playing(silent).first().points.travels[0])
        assertEquals(GainDb(GainDb.MAX).toLinear(), playing(silent).first().high)
    }

    @Test
    fun theLawAndTheRangeAreThoseOfTheSettersUnit() {
        val (volume, pan, drive, gain, master) = playing()
        assertEquals(TravelLaw.Fader, volume.law)
        assertEquals(listOf(TravelLaw.Linear, -1f, 1f), listOf(pan.law, pan.low, pan.high))
        assertEquals(listOf(TravelLaw.Linear, 0f, 1f), listOf(master.law, master.low, master.high))
        assertEquals(listOf(TravelLaw.Linear, 0f, 1f), listOf(drive.law, drive.low, drive.high))
        assertEquals(listOf(-18f, 18f), listOf(gain.low, gain.high))
        val tone = playing(project.with(AutomationProjects.tone, 0.0 to 0f, 4.0 to 1f)).first { it.kind == EngineCurveKind.Effect && it.param == 2 }
        assertEquals(listOf(TravelLaw.Logarithmic, 500f, 20_000f), listOf(tone.law, tone.low, tone.high))
        assertTrue(abs(tone.points.values[0] - 500f) < 0.01f && abs(tone.points.values[1] - 20_000f) < 0.5f, "a frequency stays in Hz: ${tone.points.values.toList()}")
    }

    @Test
    fun aTravelIsTheControlsAndAStraightStretchIsTheMiddleBend() {
        val bent = project.with(AutomationProjects.drumsVolume, 0.0 to 0.25f, 4.0 to 0.75f, 8.0 to 0.5f, bend = Bend(0.2f, 0.9f))
        val straight = project.with(AutomationProjects.drumsVolume, 0.0 to 0.25f, 4.0 to 0.75f, 8.0 to 0.5f)
        val points = playing(bent).first().points
        assertEquals(3, points.count)
        assertEquals(listOf(0.0, 4.0, 8.0), points.beats.toList())
        for ((index, travel) in listOf(0.25f, 0.75f, 0.5f).withIndex()) assertTrue(abs(points.travels[index] - travel) < 1e-5f, "travel $index is ${points.travels[index]}")
        // The last point has no stretch after it, so no bend: it is sent as the straight one.
        assertEquals(listOf(0.2f, 0.2f, 0.5f), points.bendX.toList())
        assertEquals(listOf(0.9f, 0.9f, 0.5f), points.bendY.toList())
        val plain = playing(straight).first().points
        assertEquals(listOf(0.5f, 0.5f, 0.5f), plain.bendX.toList())
        assertEquals(listOf(0.5f, 0.5f, 0.5f), plain.bendY.toList())
    }

    @Test
    fun anUntouchedCurveKeepsItsPointsAndAChangedOneGetsNewOnes() {
        val first = playing()
        val again = playing()
        for (index in first.indices) assertSame(first[index].points, again[index].points)
        assertEquals(first, again)

        // An edit of the pan leaves the four other curves the objects they were.
        val edited = project.with(AutomationProjects.drumsPan, 0.0 to 0.5f, 4.0 to 0f)
        val after = playing(edited)
        assertNotSame(first[1].points, after[1].points)
        for (index in listOf(0, 2, 3, 4)) assertSame(first[index].points, after[index].points, "curve $index was packed again")

        // A switch keeps the points; a track that moved keeps them at its new index.
        val off = edited.withAutomation(AutomationProjects.drumsPan, checkNotNull(edited.automation(AutomationProjects.drumsPan)).copy(on = false))
        assertEquals(4, playing(off).size)
        assertSame(after[1].points, playing(edited)[1].points)
        val moved = edited.copy(tracks = persistentListOf(edited.tracks[1], edited.tracks[0], edited.tracks[2]))
        assertSame(after[0].points, playing(moved)[0].points)
        assertEquals(1, playing(moved)[0].target)
    }
}
