import SwiftUI
import UIKit
import TembraShared

/// Hosts the Compose Multiplatform UI. All screens live in the shared Kotlin module.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(
            developerView: launchArgument(prefix: "--tembra-developer-view="),
            tunerTestSignal: launchArgument(prefix: "--tembra-tuner-test-signal="),
            tunerNoiseGate: launchArgument(prefix: "--tembra-tuner-noise-gate="),
            metronomeSyncopation: launchArgument(prefix: "--tembra-metronome-syncopation="),
            projectsSeed: launchArgument(prefix: "--tembra-projects-seed="),
            stressTracks: launchArgument(prefix: "--tembra-stress-tracks="),
            effectsLoad: journeyArgument(prefix: "--tembra-effects-load="),
            padsLoad: journeyArgument(prefix: "--tembra-pads-load="),
            automationLoad: journeyArgument(prefix: "--tembra-automation-load=")
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/// Debug builds accept `--tembra-developer-view=<value>` (spec FR-022 of feature 002), `--tembra-tuner-test-signal=<value>`
/// (spec FR-032 of feature 003), `--tembra-tuner-noise-gate=<value>` (spec FR-023 of feature 006) and
/// `--tembra-metronome-syncopation=<value>` (spec FR-037 of feature 004) and `--tembra-projects-seed=<count>` (feature 009,
/// T121) and `--tembra-stress-tracks=<count>` (feature 012, the stress journey's project) on the command line; Release
/// and Perf pass nil for all six.
private func launchArgument(prefix: String) -> String? {
    #if DEBUG
    return CommandLine.arguments.first { $0.hasPrefix(prefix) }.map { String($0.dropFirst(prefix.count)) }
    #else
    return nil
    #endif
}

/// Debug and measurement builds accept `--tembra-effects-load=1` (feature 013, the effects journey's 26-effect load
/// project), `--tembra-pads-load=1` (feature 014, the pads journey's load project) and `--tembra-automation-load=1`
/// (feature 015, the automation journey's load project with 33 curves; contracts/perf-instrumentation.md):
/// each journey's second phase is measured on the Perf configuration, which is not a debug build, so these arguments are
/// also read there (the `PERF` condition is set by that configuration alone). Release passes nil.
private func journeyArgument(prefix: String) -> String? {
    #if DEBUG || PERF
    return CommandLine.arguments.first { $0.hasPrefix(prefix) }.map { String($0.dropFirst(prefix.count)) }
    #else
    return nil
    #endif
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
            // Feature 011 (spec FR-004): no window smaller than 360 × 480 points, where a window can be resized. A phone's
            // window is its screen, which in landscape is under 480 points tall (390 on an iPhone 14): a minimum there made
            // the Compose view taller than the screen, and SwiftUI centred it, cutting the toolbar off above and the
            // transport bar below (the owner's finding of 2026-11-09). On a phone the frame holds no minimum.
            .frame(minWidth: WindowMinimum.frameMinimum?.width, minHeight: WindowMinimum.frameMinimum?.height)
            .background(WindowMinimum().frame(width: 1, height: 1).allowsHitTesting(false))
    }
}
