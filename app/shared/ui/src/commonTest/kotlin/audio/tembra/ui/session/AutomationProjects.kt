package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * A small mix with curves for the session's automation tests (feature 015), written out so a test reads what it
 * opens. Drums (track 0): a distortion and an equaliser. Bass (track 1): a delay that is not in time. Keys (track 2):
 * no effect. Master: a reverb. [mix] holds no curve; [automated] holds six.
 */
internal object AutomationProjects {
    val drums = TrackId("drums")
    val bass = TrackId("bass")
    val keys = TrackId("keys")

    val distortion = EffectId("distortion")
    val equaliser = EffectId("equaliser")
    val delay = EffectId("delay")
    val reverb = EffectId("reverb")

    val drumsRack = RackTarget.Track(drums)
    val bassRack = RackTarget.Track(bass)

    val drumsVolume = AutomationTarget.TrackVolume(drums)
    val drumsPan = AutomationTarget.TrackPan(drums)
    val bassVolume = AutomationTarget.TrackVolume(bass)
    val master = AutomationTarget.MasterVolume
    val drive = AutomationTarget.EffectKnob(drumsRack, distortion, SettingKey("drive"))
    val tone = AutomationTarget.EffectKnob(drumsRack, distortion, SettingKey("tone"))
    val bandGain = AutomationTarget.EffectKnob(drumsRack, equaliser, SettingKey("gain", band = 1))
    val delayTime = AutomationTarget.EffectKnob(bassRack, delay, SettingKey("timeMs"))
    val reverbMix = AutomationTarget.EffectKnob(RackTarget.Master, reverb, SettingKey("mix"))

    /** The mix without a curve. */
    fun mix(id: String = "mix"): Project = Project.new(ProjectId(id), "Mix").copy(
        tracks = persistentListOf(
            Track.new(drums, "Drums", 0).copy(
                effects = EffectRack(chain = persistentListOf(Effect(distortion, settings = DistortionSettings()), Effect(equaliser, settings = EqSettings.Default))),
            ),
            Track.new(bass, "Bass", 1).copy(effects = EffectRack(chain = persistentListOf(Effect(delay, settings = DelaySettings(sync = false))))),
            Track.new(keys, "Keys", 2),
        ),
        masterEffects = EffectRack(chain = persistentListOf(Effect(reverb, settings = ReverbSettings()))),
    )

    /**
     * [mix] with six curves: the drums' volume, their pan and the master's volume, the distortion's drive and the
     * gain of the equaliser's second band, all on, and the bass's volume, which is off. Five play.
     */
    fun automated(id: String = "automated"): Project = mix(id)
        .with(drumsVolume, 0.0 to 0.25f, 8.0 to 0.75f)
        .with(drumsPan, 0.0 to 0.5f, 4.0 to 1f)
        .with(master, 0.0 to 1f, 16.0 to 0.5f)
        .with(drive, 0.0 to 0.2f, 4.0 to 0.8f)
        .with(bandGain, 0.0 to 0.5f, 2.0 to 0.75f)
        .with(bassVolume, 0.0 to 0.5f, 4.0 to 0.25f, on = false)

    /** A curve for [target] through [points], each a place in beats and the control's travel there. */
    fun Project.curve(target: AutomationTarget, vararg points: Pair<Double, Float>, on: Boolean = true, bend: Bend? = null): AutomationCurve {
        val scale = checkNotNull(scale(target)) { "$target names no setting of this project" }
        val last = points.lastIndex
        return AutomationCurve(
            on = on,
            points = points.mapIndexed { index, (beats, travel) -> AutomationPoint(Beats(beats), scale.valueAt(travel), bend.takeIf { index < last }) }.toPersistentList(),
        )
    }

    /** This project with a curve for [target] through [points] ([curve]). */
    fun Project.with(target: AutomationTarget, vararg points: Pair<Double, Float>, on: Boolean = true, bend: Bend? = null): Project =
        withAutomation(target, curve(target, *points, on = on, bend = bend))
}
