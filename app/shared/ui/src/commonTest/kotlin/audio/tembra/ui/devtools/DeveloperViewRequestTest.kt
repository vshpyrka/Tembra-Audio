package audio.tembra.ui.devtools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The launch-argument parser of the developer views (spec FR-022, contracts/developer-view.md; feature 013 FR-042,
 * contracts/curve-toolkit.md §C). A release build's shell passes no argument, which is no view.
 */
class DeveloperViewRequestTest {

    @Test
    fun parsesTheTokenPreviewArgument() {
        assertEquals(DeveloperView.TokenPreview, DeveloperViewRequest.parse("token-preview").view)
    }

    @Test
    fun parsesTheCurveGalleryArgument() {
        assertEquals(DeveloperView.CurveGallery, DeveloperViewRequest.parse("curve-gallery").view)
    }

    @Test
    fun everyViewHasAnArgumentOfItsOwn() {
        val arguments = DeveloperView.entries.map { it.argument }
        assertEquals(arguments.distinct(), arguments)
        for (view in DeveloperView.entries) assertEquals(view, DeveloperViewRequest.parse(view.argument).view)
    }

    @Test
    fun noArgumentMeansNoView() {
        assertNull(DeveloperViewRequest.parse(null).view)
    }

    @Test
    fun unknownArgumentsMapToNoView() {
        assertNull(DeveloperViewRequest.parse("nonsense").view)
    }
}
