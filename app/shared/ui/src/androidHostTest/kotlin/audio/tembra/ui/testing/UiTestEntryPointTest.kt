package audio.tembra.ui.testing

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every Compose UI test of the module starts at the module's own `runComposeUiTest` (`uiTest`, this package), which ends
 * a test's content on the UI thread (2026-11-25). Compose's own entry points leave what a body has not finished to the
 * thread that runs the test, and on Android that ends the process when the UI thread draws meanwhile; an editor's
 * auto-import offers them under the same name. Runs on the JVM host because it reads repository files.
 */
class UiTestEntryPointTest {

    private val sources = File(System.getProperty("tembra.repoRoot"), "app/shared/ui/src")
    private val own = File(sources, "uiTest/kotlin/audio/tembra/ui/testing/RunComposeUiTest.kt")

    /** Compose's `runComposeUiTest`, `runAndroidComposeUiTest` and `runEmptyComposeUiTest`, by name or through the v2 package's star. */
    private val composesOwn = Regex("""androidx\.compose\.ui\.test(\.v2)?\.run\w*ComposeUiTest\b|androidx\.compose\.ui\.test\.v2\.\*""")

    @Test
    fun onlyTheModulesEntryPointCallsComposes() {
        assertTrue(own.isFile, "the module's entry point has moved: $own")
        val others = sources.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it != own && composesOwn.containsMatchIn(it.readText()) }
            .map { it.relativeTo(sources).path }
            .sorted()
            .toList()
        assertEquals(emptyList(), others, "these start a Compose UI test without audio.tembra.ui.testing.runComposeUiTest")
    }
}
