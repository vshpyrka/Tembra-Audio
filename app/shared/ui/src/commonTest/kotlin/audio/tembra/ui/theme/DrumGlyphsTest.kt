package audio.tembra.ui.theme

import audio.tembra.core.drums.DrumSound
import kotlin.test.Test
import kotlin.test.assertEquals

/** Each of a kit's eight sounds has a glyph of its own, the hand-drawn one of its name (feature 014, T056; data-model §6). */
class DrumGlyphsTest {

    @Test
    fun everySoundHasItsOwnDrumGlyph() {
        val glyphs = DrumSound.entries.associateWith { it.icon }
        assertEquals(DrumSound.entries.size, glyphs.values.toSet().size, "two sounds share a glyph: $glyphs")
        for ((sound, glyph) in glyphs) assertEquals("Drum${sound.name}", glyph.name, "the glyph of ${sound.name}")
    }
}
