package audio.tembra.data.projects

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import okio.IOException

/**
 * In-memory drum sounds for tests, beside the interface so `:shared:ui` tests can use it too: every sound is four
 * bytes naming its place, except those in [unreadable], which cannot be read. [reads] lists what was asked for, in
 * order.
 */
class FakeDrumKitSource(private val unreadable: Set<Pair<DrumKit, DrumSound>> = emptySet()) : DrumKitSource {
    private val _reads = mutableListOf<Pair<DrumKit, DrumSound>>()

    val reads: List<Pair<DrumKit, DrumSound>> get() = _reads

    override suspend fun bytes(kit: DrumKit, sound: DrumSound): ByteArray {
        _reads += kit to sound
        if (kit to sound in unreadable) throw IOException("No sound ${kit.wireName}/${sound.wireName}")
        return byteArrayOf('K'.code.toByte(), kit.ordinal.toByte(), 'S'.code.toByte(), sound.ordinal.toByte())
    }
}
