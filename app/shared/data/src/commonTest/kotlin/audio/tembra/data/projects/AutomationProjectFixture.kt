package audio.tembra.data.projects

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.EffectAutomation
import audio.tembra.core.automation.MasterAutomation
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The project of the golden `specs/015-automation/fixtures/automation-project.json` (feature 015,
 * contracts/document-and-session.md §4): every kind of curve the format can hold. An audio track with a volume curve
 * that fades in from silence and ends in a sudden change, a bent pan curve that is off, an equaliser with curves on
 * two bands (given here against the settings' order, which the document restores), a compressor's ratio, an effect of
 * a type this version does not know with its own `automation` inside, and a kept curve of a setting a track does not
 * have; a drum track with a one-point pan curve at a value between two whole figures; a track without automation; and
 * a master with a curve on its volume, on a reverb, a delay and a distortion, and kept objects of its own.
 */
internal object AutomationProjectFixture {

    fun point(beats: Double, value: Float, bend: Bend? = null): AutomationPoint = AutomationPoint(Beats(beats), value, bend)

    fun curve(on: Boolean, vararg points: AutomationPoint): AutomationCurve = AutomationCurve(on, points.toList().toPersistentList())

    /** A curve object of a setting no version before a later one knows, in the form the document holds it. */
    fun later(setting: String, band: Int? = null, on: Boolean = false, beats: Double = 4.0, value: Double = 0.25): JsonObject = buildJsonObject {
        put("setting", setting)
        band?.let { put("band", it) }
        put("on", on)
        putJsonArray("points") {
            addJsonObject {
                put("beats", beats)
                put("value", value)
            }
        }
    }

    /** A whole effect of a later version, with a curve of its own: kept as one object. */
    val laterEffect: JsonObject = buildJsonObject {
        put("id", "fx-later")
        put("type", "shimmer")
        put("on", true)
        putJsonObject("settings") { put("amount", 0.5) }
        putJsonArray("automation") { add(later("amount", on = true, beats = 8.0, value = 0.75)) }
    }

    fun build(): Project {
        val assetId = AudioAssetId("c".repeat(64))
        val vocal = DataFixtures.track(1, DataFixtures.clip(1, assetId), name = "Vocal").copy(
            effects = EffectRack(
                chain = persistentListOf(
                    Effect(
                        EffectId("fx-eq"),
                        settings = EqSettings.Default,
                        automation = EffectAutomation(
                            curves = persistentMapOf(
                                SettingKey("gain", 3) to curve(false, point(0.0, -3f), point(8.0, 3f)),
                                SettingKey("frequency", 2) to curve(true, point(16.0, 400f, Bend(0.5f, 0.1f)), point(24.0, 6000f)),
                            ),
                        ),
                    ),
                    Effect(
                        EffectId("fx-comp"),
                        on = false,
                        settings = CompressorSettings(),
                        automation = EffectAutomation(curves = persistentMapOf(SettingKey("ratio") to curve(true, point(4.0, 2f), point(12.0, 8f)))),
                    ),
                    Effect(EffectId("fx-later"), settings = UnknownEffectSettings("shimmer", laterEffect)),
                ),
            ),
            automation = TrackAutomation(
                volume = curve(true, point(0.0, Float.NEGATIVE_INFINITY), point(8.0, 0f), point(32.0, 0f), point(32.0, -6f)),
                pan = curve(false, point(0.0, -100f, Bend(0.25f, 1f)), point(16.0, 100f)),
                kept = persistentListOf(later("width")),
            ),
        )
        val drums = DataFixtures.drumTrack(1, DataFixtures.patternClip(1), colorIndex = 1)
            .copy(automation = TrackAutomation(pan = curve(true, point(2.0, 35.5f))))
        val guitar = DataFixtures.track(3, name = "Guitar")
        return Project(
            id = ProjectId("7c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"),
            name = "Automation project",
            tempo = Tempo(120),
            timeSignature = TimeSignature.FourFour,
            assets = persistentMapOf(assetId to DataFixtures.stereoAsset()),
            tracks = persistentListOf(vocal, drums, guitar),
            masterEffects = EffectRack(
                chain = persistentListOf(
                    Effect(
                        EffectId("fx-reverb"),
                        settings = ReverbSettings(),
                        automation = EffectAutomation(
                            curves = persistentMapOf(SettingKey("mix") to curve(true, point(0.0, 0f), point(64.0, 0.4f))),
                            kept = persistentListOf(later("shimmer", band = 1)),
                        ),
                    ),
                    Effect(
                        EffectId("fx-delay"),
                        settings = DelaySettings(sync = false),
                        automation = EffectAutomation(curves = persistentMapOf(SettingKey("timeMs") to curve(true, point(8.0, 125f, Bend(0f, 0f)), point(16.0, 500f)))),
                    ),
                    Effect(
                        EffectId("fx-drive"),
                        settings = DistortionSettings(),
                        automation = EffectAutomation(curves = persistentMapOf(SettingKey("drive") to curve(false, point(1.5, 0.35f)))),
                    ),
                ),
            ),
            masterAutomation = MasterAutomation(
                volume = curve(true, point(0.0, 80f), point(60.0, 80f, Bend(1f, 0f)), point(64.0, 0f)),
                kept = persistentListOf(later("width"), later("tilt", on = true)),
            ),
        )
    }
}
