import FirebaseCore
import FirebaseCrashlytics
import SwiftUI
import TembraShared

@main
struct iOSApp: App {
    init() {
        // Crash reporting (docs/crash-reporting.md): only a build that carries the owner's GoogleService-Info.plist
        // starts Firebase; the Info.plist flag keeps collection off outside the Release configuration.
        guard Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil else { return }
        FirebaseApp.configure()
        // An unhandled Kotlin exception would otherwise reach Crashlytics as a bare abort: record its type, message and
        // stack addresses (symbolicated with the app's dSYM) before the Kotlin runtime ends the app.
        KotlinCrashReportingKt.installKotlinCrashReporter { name, reason, addresses in
            let exception = ExceptionModel(name: name, reason: reason)
            exception.stackTrace = addresses.map { StackFrame(address: UInt(truncatingIfNeeded: $0.int64Value)) }
            Crashlytics.crashlytics().record(exceptionModel: exception)
        }
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                // Audio opened with the app from the Files app becomes a new project (feature 011, spec FR-026a).
                .onOpenURL { url in MainViewControllerKt.openFile(url: url) }
                // A test-only switch: an unattended soak (feature 010, T096) keeps the phone awake through a 30-minute
                // take with no touches. Without the argument the system's Auto-Lock applies, as a take survives the lock.
                .onAppear {
                    if CommandLine.arguments.contains("-tembra.keepScreenOn") { UIApplication.shared.isIdleTimerDisabled = true }
                }
        }
        // The shortcut catalogue's Command chords in the menu bar (feature 011, spec FR-022).
        .commands { ShortcutCommands() }
    }
}
