package audio.tembra.ui

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getStackTraceAddresses
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException

/**
 * Hands every unhandled Kotlin exception to [report] before the app ends (crash reporting, docs/crash-reporting.md).
 * The Swift shell calls it once, after it starts Firebase, with a [report] that records the exception through
 * Crashlytics, so this module has no Firebase dependency (constitution v1.4.0). Without it the crash report would show
 * only the abort, with no Kotlin type or message. The hook then ends the app the way Kotlin does when no hook is set:
 * since Kotlin 1.6 a hook that returns lets the program go on, so it must terminate itself.
 */
@OptIn(ExperimentalNativeApi::class)
fun installKotlinCrashReporter(report: (name: String, reason: String, addresses: List<Long>) -> Unit) {
    setUnhandledExceptionHook { throwable ->
        reportUnhandledException(throwable, report)
        terminateWithUnhandledException(throwable)
    }
}

/**
 * Passes [throwable]'s qualified type name, its message (empty when it has none) and its stack's return addresses,
 * which Crashlytics symbolicates with the app's dSYM, to [report]. A [report] that throws is ignored, so the app still
 * ends with the original exception rather than the reporter's.
 */
@OptIn(ExperimentalNativeApi::class)
internal fun reportUnhandledException(
    throwable: Throwable,
    report: (name: String, reason: String, addresses: List<Long>) -> Unit,
) {
    try {
        report(throwable::class.qualifiedName ?: "Kotlin exception", throwable.message.orEmpty(), throwable.getStackTraceAddresses())
    } catch (_: Throwable) {
        // Nothing to do: the caller terminates with the original exception next.
    }
}
