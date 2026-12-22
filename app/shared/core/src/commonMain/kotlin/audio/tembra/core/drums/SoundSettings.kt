package audio.tembra.core.drums

import audio.tembra.core.project.PersistentListSerializer
import kotlin.jvm.JvmInline
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.Serializable

/**
 * The settings of a drum track's eight sounds, in the kit's order (feature 014, spec FR-048). Serialised as the bare
 * array of eight objects; any other count is a document the validator reports ([complete]), and a sound the list does
 * not reach reads as the default.
 */
@JvmInline
@Serializable
value class SoundSettings(@Serializable(with = PersistentListSerializer::class) val list: PersistentList<SoundSetting>) {

    /** True when there is one setting for each sound. */
    val complete: Boolean get() = list.size == DrumSound.entries.size

    operator fun get(sound: DrumSound): SoundSetting = list.getOrNull(sound.ordinal) ?: SoundSetting.Default

    /** These settings with [setting] for [sound]. */
    fun with(sound: DrumSound, setting: SoundSetting): SoundSettings =
        SoundSettings(DrumSound.entries.map { if (it == sound) setting else this[it] }.toPersistentList())

    /** True when [sound] is heard: not muted, and soloed or no sound of the track soloed (spec FR-048). */
    fun audible(sound: DrumSound): Boolean {
        val setting = this[sound]
        return !setting.muted && (setting.soloed || list.none { it.soloed })
    }

    /** [audible] as the engine reads it: one bit a sound from the kit's first. */
    val audibleMask: Int get() = DrumSound.entries.fold(0) { mask, sound -> if (audible(sound)) mask or (1 shl sound.ordinal) else mask }

    companion object {
        /** Every sound at 0 dB, neither muted nor soloed. */
        val Default: SoundSettings = SoundSettings(DrumSound.entries.map { SoundSetting.Default }.toPersistentList())
    }
}
