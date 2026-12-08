package audio.tembra.ui

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getUnhandledExceptionHook
import kotlin.native.setUnhandledExceptionHook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Kotlin side of iOS crash reporting (docs/crash-reporting.md): what an unhandled Kotlin exception hands to the Swift
 * reporter. The hook's own termination is checked end to end with a test crash, since it ends the process.
 */
@OptIn(ExperimentalNativeApi::class)
class KotlinCrashReportingTest {
    private class Reported(val name: String, val reason: String, val addresses: List<Long>)

    private fun reportOf(throwable: Throwable): Reported {
        var reported: Reported? = null
        reportUnhandledException(throwable) { name, reason, addresses -> reported = Reported(name, reason, addresses) }
        return assertNotNull(reported, "the reporter was not called")
    }

    @Test
    fun reportsTheTypeTheMessageAndTheStackAddresses() {
        val thrown = runCatching { error("engine gone") }.exceptionOrNull()!!

        val reported = reportOf(thrown)

        assertEquals("kotlin.IllegalStateException", reported.name)
        assertEquals("engine gone", reported.reason)
        assertTrue(reported.addresses.isNotEmpty(), "no stack addresses for Crashlytics to symbolicate")
    }

    @Test
    fun reportsAnEmptyReasonWithoutAMessage() {
        val reported = reportOf(RuntimeException())

        assertEquals("", reported.reason)
    }

    @Test
    fun aFailingReporterDoesNotThrow() {
        // The hook goes on to end the app with the original exception; a reporter failure must not replace it.
        reportUnhandledException(IllegalArgumentException("original")) { _, _, _ -> error("reporter broke") }
    }

    @Test
    fun installSetsTheHook() {
        val previous = getUnhandledExceptionHook()
        try {
            setUnhandledExceptionHook(null)

            installKotlinCrashReporter { _, _, _ -> }

            assertNotNull(getUnhandledExceptionHook(), "no unhandled-exception hook after install")
        } finally {
            setUnhandledExceptionHook(previous)
        }
    }
}
