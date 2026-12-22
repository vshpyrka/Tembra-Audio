package audio.tembra.ui.projects

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The launch argument of feature 014's load project (contracts/perf-instrumentation.md, phase `pads-load`; T134):
 * parsed like the other debug requests: "1" asks for the project, anything else for nothing.
 */
class PadsLoadProjectRequestTest {

    @Test
    fun oneAsksForTheProjectAndEverythingElseForNothing() {
        assertEquals(PadsLoadProjectRequest, PadsLoadProjectRequest.parse("1"))
        assertEquals(PadsLoadProjectRequest, PadsLoadProjectRequest.parse(" 1 "))
        assertNull(PadsLoadProjectRequest.parse(null))
        assertNull(PadsLoadProjectRequest.parse(""))
        assertNull(PadsLoadProjectRequest.parse("0"))
        assertNull(PadsLoadProjectRequest.parse("true"))
    }
}
