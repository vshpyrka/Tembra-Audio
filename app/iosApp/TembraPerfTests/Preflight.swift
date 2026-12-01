import Network
import UIKit
import XCTest

/// The device checks the host cannot read (spec FR-004): thermal state (must be nominal; a warm phone is first given
/// time to cool, `waitUntilCool`) and battery level (at least the minimum on devices; not checked on simulators)
/// refuse the round with a failure message starting `PERF-REFUSED:`; the network state is recorded, never refused.
/// Everything lands in the `preflight.json` attachment the collector exports.
enum Preflight {
    static let batteryMinimum: Float = 0.5

    // A test that follows a long one finds the phone warm. The iPhone 14 on 2026-11-29: `fair` after the twenty minutes
    // of the effects journey's load phase, `serious` after the forty-three of its first phase, so that nine rounds of
    // nine passed their first test and were refused at their second; twenty minutes later each next round began
    // nominal. So a phone that is not nominal is given time to cool before the preflight decides, with nothing of the
    // app running; a round still measures nothing on a phone that is warm.

    /// The longest one test waits for the phone to cool.
    static let coolingLimit: TimeInterval = 20 * 60
    /// What all the tests of one run may wait together: a phone that does not cool refuses the run, it does not hold it.
    static let coolingBudget: TimeInterval = 40 * 60
    static let coolingPoll: TimeInterval = 10
    private static var coolingSpent: TimeInterval = 0

    /// Waits until the thermal state is nominal, for at most `coolingLimit` and what is left of `coolingBudget`;
    /// `beforeWaiting` runs once, only when there is something to wait for. Answers the seconds waited.
    @discardableResult
    static func waitUntilCool(beforeWaiting: () -> Void = {}) -> TimeInterval {
        let first = ProcessInfo.processInfo.thermalState
        let allowed = min(coolingLimit, coolingBudget - coolingSpent)
        if first == .nominal || allowed <= 0 { return 0 }
        beforeWaiting()
        let began = Date()
        while ProcessInfo.processInfo.thermalState != .nominal && Date().timeIntervalSince(began) < allowed {
            Thread.sleep(forTimeInterval: coolingPoll)
        }
        let waited = Date().timeIntervalSince(began)
        coolingSpent += waited
        NSLog("TembraPerf: the phone was %@; waited %.0f s for it to cool, it is %@ now",
              thermalName(first), waited, thermalName(ProcessInfo.processInfo.thermalState))
        return waited
    }

    struct Result {
        let thermalState: String
        let batteryLevel: Float
        let networkState: String
        let simulator: Bool
        var refusal: String?

        var json: String {
            let refusalField = refusal.map { "\"refusal\":\"\($0)\"" } ?? "\"refusal\":null"
            return "{\"schema\":1,\"thermal_state\":\"\(thermalState)\",\"battery_level\":\(batteryLevel),\"network_state\":\"\(networkState)\",\"simulator\":\(simulator),\(refusalField)}"
        }
    }

    static func run() -> Result {
        let thermal = thermalName(ProcessInfo.processInfo.thermalState)
        #if targetEnvironment(simulator)
        let simulator = true
        let battery: Float = 1
        #else
        let simulator = false
        UIDevice.current.isBatteryMonitoringEnabled = true
        let battery = UIDevice.current.batteryLevel
        #endif
        var result = Result(thermalState: thermal, batteryLevel: battery, networkState: currentNetworkState(), simulator: simulator, refusal: nil)
        if thermal != "nominal" {
            result.refusal = "thermal_state=\(thermal) limit=nominal"
        } else if !simulator && battery >= 0 && battery < batteryMinimum {
            result.refusal = "battery_level=\(battery) limit=\(batteryMinimum)"
        }
        return result
    }

    static func thermalName(_ state: ProcessInfo.ThermalState) -> String {
        switch state {
        case .nominal: return "nominal"
        case .fair: return "fair"
        case .serious: return "serious"
        case .critical: return "critical"
        @unknown default: return "unknown"
        }
    }

    /// `none`, `wifi`, `cellular` or `unknown` from one path-monitor update.
    static func currentNetworkState() -> String {
        let monitor = NWPathMonitor()
        let group = DispatchGroup()
        var state = "unknown"
        group.enter()
        var reported = false
        monitor.pathUpdateHandler = { path in
            guard !reported else { return }
            reported = true
            if path.status != .satisfied {
                state = "none"
            } else if path.usesInterfaceType(.wifi) || path.usesInterfaceType(.wiredEthernet) {
                state = "wifi"
            } else if path.usesInterfaceType(.cellular) {
                state = "cellular"
            } else {
                state = "unknown"
            }
            group.leave()
        }
        monitor.start(queue: DispatchQueue(label: "audio.tembra.perf.network"))
        _ = group.wait(timeout: .now() + 2)
        monitor.cancel()
        return state
    }
}
