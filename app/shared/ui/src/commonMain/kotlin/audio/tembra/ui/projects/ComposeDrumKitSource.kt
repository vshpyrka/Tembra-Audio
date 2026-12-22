package audio.tembra.ui.projects

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.data.projects.DrumKitSource
import audio.tembra.ui.resources.Res

/**
 * The four kits' sounds from the bundled Compose resources (`files/kits/<kit>/<sound>.wav`, written by
 * `tools/make-drum-kits.py`; feature 014, contracts/drum-sounds-and-timing.md §3).
 */
object ComposeDrumKitSource : DrumKitSource {
    override suspend fun bytes(kit: DrumKit, sound: DrumSound): ByteArray = Res.readBytes(path(kit, sound))

    /** Where [sound] of [kit] lies among the resources: the kit's and the sound's wire names. */
    fun path(kit: DrumKit, sound: DrumSound): String = "files/kits/${kit.wireName}/${sound.wireName}.wav"
}
