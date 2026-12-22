package audio.tembra.data.projects

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound

/**
 * The bundled drum sounds (`files/kits/<kit>/<sound>.wav` Compose resources; feature 014,
 * contracts/drum-sounds-and-timing.md §3) as the bytes of their WAV files, bound in `:shared:ui` so this module never
 * depends on Compose, as [DemoAudioSource] is. A resource inside an application package has no path, which is why the
 * engine is handed bytes.
 */
interface DrumKitSource {
    /** The WAV file of [sound] in [kit], whole. Throws when the file cannot be read. */
    suspend fun bytes(kit: DrumKit, sound: DrumSound): ByteArray
}
