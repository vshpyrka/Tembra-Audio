package audio.tembra.ui.pads

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How a pad arranges its glyph and its name (feature 014; spec FR-036: nothing clips at any supported window size):
 * the glyph over the name where the height holds both, the glyph before the name on one line in a low pad, and the
 * name alone where the glyph beside it would cut the name short, as "Closed Hat" would be in the grid's 96 dp pad.
 */
class PadLabelArrangementTest {

    @Test
    fun theGlyphStandsOverTheNameWhereTheHeightHoldsBoth() {
        assertEquals(PadLabelArrangement.Stacked, PadLabelArrangement.of(width = 88, height = 96, stackedHeight = 52, inlineWidth = 90))
        assertEquals(PadLabelArrangement.Stacked, PadLabelArrangement.of(width = 88, height = 52, stackedHeight = 52, inlineWidth = 90))
    }

    @Test
    fun aPadOfNoGivenHeightStacks() {
        assertEquals(PadLabelArrangement.Stacked, PadLabelArrangement.of(width = 88, height = null, stackedHeight = 52, inlineWidth = 60))
    }

    @Test
    fun inALowPadTheGlyphStandsBeforeTheNameWhereBothFitOnTheLine() {
        assertEquals(PadLabelArrangement.Inline, PadLabelArrangement.of(width = 88, height = 48, stackedHeight = 52, inlineWidth = 60))
        assertEquals(PadLabelArrangement.Inline, PadLabelArrangement.of(width = 88, height = 48, stackedHeight = 52, inlineWidth = 88))
    }

    @Test
    fun inALowPadANameThatTheGlyphWouldCutShortStandsAlone() {
        assertEquals(PadLabelArrangement.NameAlone, PadLabelArrangement.of(width = 88, height = 48, stackedHeight = 52, inlineWidth = 89))
        assertEquals(PadLabelArrangement.NameAlone, PadLabelArrangement.of(width = 88, height = 48, stackedHeight = 52, inlineWidth = 140))
    }
}
