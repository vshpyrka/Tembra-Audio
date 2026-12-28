package audio.tembra.ui.projects

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The launch argument of feature 015's load project (contracts/perf-instrumentation.md "The load project"), parsed
 * like the other debug requests: "1" asks for the project, anything else for nothing.
 */
class AutomationLoadProjectRequestTest {

    @Test
    fun oneAsksForTheProjectAndEverythingElseForNothing() {
        assertEquals(AutomationLoadProjectRequest, AutomationLoadProjectRequest.parse("1"))
        assertEquals(AutomationLoadProjectRequest, AutomationLoadProjectRequest.parse(" 1 "))
        assertNull(AutomationLoadProjectRequest.parse(null))
        assertNull(AutomationLoadProjectRequest.parse(""))
        assertNull(AutomationLoadProjectRequest.parse("0"))
        assertNull(AutomationLoadProjectRequest.parse("true"))
    }
}
