package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectFixtures
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Builders shared by the automation tests of `:shared:core`: points and curves in one line, and a project of two
 * tracks and a master with every kind of effect and no curve yet.
 */
internal object AutomationFixture {
    val track1: TrackId = ProjectFixtures.trackId(1)
    val track2: TrackId = ProjectFixtures.trackId(2)
    val eq: EffectId = EffectId("fx-eq")
    val compressor: EffectId = EffectId("fx-comp")
    val later: EffectId = EffectId("fx-later")
    val delay: EffectId = EffectId("fx-delay")
    val reverb: EffectId = EffectId("fx-reverb")
    val drive: EffectId = EffectId("fx-drive")

    val volume1: AutomationTarget = AutomationTarget.TrackVolume(track1)
    val pan1: AutomationTarget = AutomationTarget.TrackPan(track1)
    val master: AutomationTarget = AutomationTarget.MasterVolume

    fun knob(effect: EffectId, name: String, band: Int? = null, rack: RackTarget = RackTarget.Track(track1)): AutomationTarget.EffectKnob =
        AutomationTarget.EffectKnob(rack, effect, SettingKey(name, band))

    fun point(beats: Double, value: Float, bend: Bend? = null): AutomationPoint = AutomationPoint(Beats(beats), value, bend)

    fun curve(vararg points: AutomationPoint, on: Boolean = true): AutomationCurve = AutomationCurve(on, points.toList().toPersistentList())

    /** A curve object of a setting this version does not know, as the document holds it. */
    fun kept(setting: String): JsonObject = buildJsonObject {
        put("setting", setting)
        put("on", false)
    }

    /**
     * Track 1 with an equaliser, a compressor and an effect of an unknown type; track 2 with a delay that follows the
     * tempo; the master with a reverb and a distortion. The plain values are the defaults: 0 dB, the centre, 80 %.
     */
    fun project(): Project {
        val first = ProjectFixtures.track(1, ProjectFixtures.clip(1, 0.0)).copy(
            effects = EffectRack(
                chain = persistentListOf(
                    Effect(eq, settings = EqSettings.Default),
                    Effect(compressor, settings = CompressorSettings()),
                    Effect(later, settings = UnknownEffectSettings("shimmer", buildJsonObject { put("type", "shimmer") })),
                ),
            ),
        )
        val second = ProjectFixtures.track(2).copy(effects = EffectRack(chain = persistentListOf(Effect(delay, settings = DelaySettings()))))
        return ProjectFixtures.project(first, second).copy(
            masterEffects = EffectRack(chain = persistentListOf(Effect(reverb, settings = ReverbSettings()), Effect(drive, settings = DistortionSettings()))),
        )
    }
}
