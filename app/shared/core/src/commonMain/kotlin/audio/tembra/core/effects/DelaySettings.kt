package audio.tembra.core.effects

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The delay's settings (feature 013, spec FR-034; contracts/effect-dsp.md "Settings", kind 5): a time that is either
 * in time with the project ([sync], a [note] value that follows the tempo) or free ([timeMs], 1…2 000 ms), Feedback
 * 0…0.95, Damping 0…1, ping-pong and Mix 0…1. Both times are stored, so the one not in use returns as it was;
 * [withSync] switches between them. Field order is the wire order.
 */
@Serializable
data class DelaySettings(
    @SerialName("sync") val sync: Boolean = true,
    @SerialName("note") val note: NoteValue = NoteValue.Quarter,
    @SerialName("timeMs") val timeMs: Float = 350f,
    @SerialName("feedback") val feedback: Float = 0.35f,
    @SerialName("damping") val damping: Float = 0.3f,
    @SerialName("pingPong") val pingPong: Boolean = false,
    @SerialName("mix") val mix: Float = 0.3f,
) : EffectSettings {

    override val type: EffectType get() = EffectType.Delay

    /**
     * sync, time (free, ms), time (in time), feedback, damping, ping-pong, mix. The time in time is the [note] value in
     * beats of [signature]'s unit (a quarter note is two beats where the signature counts eighths): the engine
     * multiplies it by its own frames per beat, so a tempo change needs no call and a change of the beat unit does.
     */
    override fun values(signature: TimeSignature): FloatArray =
        floatArrayOf(if (sync) 1f else 0f, timeMs, note.beatsOf(signature).toFloat(), feedback, damping, if (pingPong) 1f else 0f, mix)

    override fun clamped(): DelaySettings =
        copy(timeMs = Time.clamp(timeMs), feedback = Feedback.clamp(feedback), damping = Damping.clamp(damping), mix = Mix.clamp(mix))

    /**
     * These settings with Sync switched [on] or off (spec FR-034). On takes the note value nearest to the free time at
     * the project's [tempo]; off keeps the note's time at that tempo, at most 2 000 ms. Switching to what it already
     * is changes nothing.
     */
    fun withSync(on: Boolean, tempo: Tempo, signature: TimeSignature): DelaySettings = when {
        on == sync -> this
        on -> copy(sync = true, note = NoteValue.nearest(timeMs, tempo, signature))
        else -> copy(sync = false, timeMs = Time.clamp(note.millisecondsAt(tempo, signature).toFloat()))
    }

    companion object {
        /** The free time; in time with the project the knob steps through the ten [NoteValue]s instead. */
        val Time: EffectSetting = EffectSetting.of<DelaySettings>(
            id = "timeMs", name = "Time", range = 1f..2000f, default = 350f, law = SettingLaw.Logarithmic, unit = SettingUnit.Milliseconds,
            read = { it.timeMs }, write = { settings, value -> settings.copy(timeMs = value) },
            // In time with the project the delay reads its note value, not this (feature 015, spec FR-050).
            used = { !it.sync },
        )
        val Feedback: EffectSetting = EffectSetting.of<DelaySettings>(
            id = "feedback", name = "Feedback", range = 0f..0.95f, default = 0.35f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.feedback }, write = { settings, value -> settings.copy(feedback = value) },
        )
        val Damping: EffectSetting = EffectSetting.of<DelaySettings>(
            id = "damping", name = "Damping", range = 0f..1f, default = 0.3f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.damping }, write = { settings, value -> settings.copy(damping = value) },
        )
        val Mix: EffectSetting = EffectSetting.of<DelaySettings>(
            id = "mix", name = "Mix", range = 0f..1f, default = 0.3f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.mix }, write = { settings, value -> settings.copy(mix = value) },
        )

        /** The four knobs in the contract's order. */
        val Settings: List<EffectSetting> = listOf(Time, Feedback, Damping, Mix)
    }
}
