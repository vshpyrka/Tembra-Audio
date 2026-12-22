package audio.tembra.ui.projects

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The four kits among the bundled resources (feature 014, T019; contracts/drum-sounds-and-timing.md §3): each of the
 * 32 paths `files/kits/<kit>/<sound>.wav` is read through [ComposeDrumKitSource] and is a WAV file by its header. Runs
 * where the resources exist, on the simulator and the device; `tools/tests/test_drum_kits.py` holds the files' content
 * to the contract's rules on the host.
 */
class ComposeDrumKitSourceTest {

    @Test
    fun thePathIsTheKitsAndTheSoundsWireNames() {
        assertEquals("files/kits/studio/kick.wav", ComposeDrumKitSource.path(DrumKit.Studio, DrumSound.Kick))
        assertEquals("files/kits/lofi/closedHat.wav", ComposeDrumKitSource.path(DrumKit.LoFi, DrumSound.ClosedHat))
    }

    @Test
    fun everySoundOfEveryKitIsReadAndBeginsAsAWavFile() = runTest {
        var read = 0
        for (kit in DrumKit.entries) {
            for (sound in DrumSound.entries) {
                val where = ComposeDrumKitSource.path(kit, sound)
                val bytes = ComposeDrumKitSource.bytes(kit, sound)
                assertTrue(bytes.size > WAV_HEADER_BYTES, "$where holds ${bytes.size} bytes")
                assertEquals("RIFF", bytes.decodeToString(0, 4), where)
                assertEquals("WAVE", bytes.decodeToString(8, 12), where)
                read++
            }
        }
        assertEquals(32, read)
    }

    private companion object {
        const val WAV_HEADER_BYTES = 44
    }
}
