package audio.tembra.ui.projects

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The load project's launch argument (feature 013, contracts/perf-instrumentation.md, phase `effects-load`; T149):
 * parsed like the other debug requests: "1" asks for the project, anything else for nothing.
 */
class EffectsLoadProjectRequestTest {

    @Test
    fun oneAsksForTheProjectAndEverythingElseForNothing() {
        assertEquals(EffectsLoadProjectRequest, EffectsLoadProjectRequest.parse("1"))
        assertEquals(EffectsLoadProjectRequest, EffectsLoadProjectRequest.parse(" 1 "))
        assertNull(EffectsLoadProjectRequest.parse(null))
        assertNull(EffectsLoadProjectRequest.parse(""))
        assertNull(EffectsLoadProjectRequest.parse("0"))
        assertNull(EffectsLoadProjectRequest.parse("2"))
        assertNull(EffectsLoadProjectRequest.parse("true"))
        assertNull(EffectsLoadProjectRequest.parse("yes"))
    }
}
