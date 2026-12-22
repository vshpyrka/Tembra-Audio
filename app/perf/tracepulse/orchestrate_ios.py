"""The iOS round (research D6): Apple's stock tooling only.

Per session one `xcodebuild build-for-testing` (scheme TembraPerf, configuration
Perf) into the round's DerivedData; per round a fresh install through `devicectl`
(simulators: `simctl`), one unmeasured warm-up launch, then one `xcodebuild
test-without-building` per journey (`round_invocations`), each with its own
result bundle and log under the round, and for each bundle `xcresulttool get
test-results summary` (failures; `PERF-REFUSED:` refuses the round), `export
attachments` (`preflight.json` → the fingerprint) and `get test-results metrics`
(the per-iteration values), and the end-of-journey `engine-health.json` pulled
from the app container. The host cannot read thermal
state or battery level, so the preflight inside the runner checks them. Every tool
call goes through the injectable `Runner`.
"""

import glob
import json
import logging
import os
import shutil
import tempfile
import threading
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Sequence, Tuple

from .catalogue import JOURNEY_PHASES, with_phases
from .collect_android import CollectError
from .collect_ios import (
    collect_round, engine_health, join_parts, journey_of_test, metric_entries, parse_preflight, phase_tests,
    refusal_from_failures,
)
from .config import Config
from .devices import Device
from .orchestrate_android import BuildError, Check, JourneyFailed, Refused, RoundOutcome
from .records import JourneyResult, MetricResult
from .runner import Clock, Completed, Runner

logger = logging.getLogger("tracepulse.orchestrate_ios")

BUILD_TIMEOUT_S = 3600
# One invocation: one journey, phase or part (or a short pass). The longest on the iPhone 14 are the effects journey's
# first phase (47 minutes), the stress journey (43), measured on 2026-11-30 and 2026-12-01, and each part of the
# timeline journey and of the pads journey's first phase (about 40, `JOURNEY_PARTS`); a test that hangs is ended by its
# own one-hour allowance (`TembraPerf.xctestplan`), so the window is 90 minutes, as Android's instrumentation has.
# Until 2026-12-01 the whole round was one invocation with a four-hour limit, and no round of all ten journeys
# finished in it: see `round_invocations`.
JOURNEY_TIMEOUT_S = 5400
# A journey whose iterations do not end inside a test's hour on the iPhone 14 runs them in parts: its test in as many
# fresh invocations, one after another, each asked for its share of the iterations through the runner's environment
# (`ITERATIONS_ENV`, read by `Metrics.iterationCount`), and the parts' measurements joined in order before collection
# (`collect_ios.join_parts`). On 2026-12-15 an iteration of the timeline journey took about 225 s there (the tempo
# step that clips following the tempo added, feature 009's D2) and one of the pads journey's first phase 202 s (XCTest
# reads its signposts for 70 s after each pass): twenty and the first launch come to about 75 and 72 minutes. The
# owner chose parts over a longer allowance or a shorter journey (2026-12-16).
JOURNEY_PARTS = {"timeline": 2, "pads": 2}
ITERATIONS_ENV = "TEST_RUNNER_TEMBRA_PERF_ITERATIONS"
TOOL_TIMEOUT_S = 300
# One unmeasured stress journey (~25 s of taps) plus the runner's attach and set-up; xctrace stops by itself.
AUDIO_TRACE_SECONDS = 75
AUDIO_TRACE_TEST = "AudioTracePass"
# The cold-launch hitch driver runs only by hand under a system-wide Hitches recording; a round never runs it.
COLD_LAUNCH_HITCH_TEST = "ColdLaunchHitchTests"
# The 30-minute recording soak (feature 010, T096) runs only by hand; a round never runs it.
RECORDING_SOAK_TEST = "RecordingSoakTests"
# The phases of the journeys that read the audio-health counters besides stress, each driven once, unmeasured, by a
# test of its own (class, method): run after the measured run, one test at a time, each followed by a pull of
# `engine-health.json` (`_phase_health`). The effects journey's two phases since feature 013, the pads journey's since
# feature 014.
HEALTH_PASS_TESTS = {
    "effects": ("EffectsHealthPass", "testEffectsPhase"),
    "effects-load": ("EffectsHealthPass", "testEffectsLoadPhase"),
    "pads": ("PadsHealthPass", "testPadsPhase"),
    "pads-load": ("PadsHealthPass", "testPadsLoadPhase"),
}
# The tracing facade's two self-checks (a section measured by name, an animation interval): a round of every
# configured journey runs them first, as the whole-target run did; a round of some journeys leaves them out.
FACADE_SELF_CHECK_TEST = "FacadeSelfCheckTests"
FACADE_SELF_CHECK = "facade"

# The XCTest class that drives each journey. A round runs the classes of its journeys and no other (`--journeys
# recording` runs one), so a class left out cannot refuse the round (the thermal gate is per test, and a 20-minute
# recording journey leaves the phone at "serious" for whatever follows it).
JOURNEY_TEST_CLASSES = {
    "startup": "StartupPerfTests",
    "tuner": "TunerPerfTests",
    "metronome": "MetronomePerfTests",
    "timeline": "TimelinePerfTests",
    "recording": "RecordingPerfTests",
    "stress": "StressPerfTests",
    "windowing": "WindowingPerfTests",
    "mixer": "MixerPerfTests",
    "effects": "EffectsPerfTests",
    "pads": "PadsPerfTests",
}


@dataclass(frozen=True)
class Invocation:
    """One `xcodebuild test-without-building` of a round's measured run: the journey or phase it measures (its name
    is the name of its result bundle and its log), what `-only-testing` selects and what `-skip-testing` leaves out
    of that. `journey` is false for the facade's self-checks, which measure no journey. A part of a journey measured
    in parts (`JOURNEY_PARTS`) is named `<journey>-part<k>`, names its journey in `part_of` and the iterations it is
    asked for in `iterations`; any other invocation runs the test's own count."""
    name: str
    only: str
    skip: Tuple[str, ...] = ()
    journey: bool = True
    part_of: Optional[str] = None
    iterations: Optional[int] = None

    @property
    def measures(self) -> str:
        """The journey or phase whose measurements this invocation gives."""
        return self.part_of or self.name


def part_iterations(iterations: int, parts: int) -> List[int]:
    """`iterations` shared out over at most `parts` parts, the larger shares first, none empty."""
    shares = [iterations // parts + (1 if k < iterations % parts else 0) for k in range(parts)]
    return [share for share in shares if share > 0]


def round_invocations(cfg: Config, journeys: Sequence[str], iterations: Optional[int] = None) -> List[Invocation]:
    """The measured run of a round of `journeys`: one invocation per journey, in the order given (the configured
    order unless `--journeys` says otherwise; `stress` is configured last, as on Android), and one more for each
    further phase of a journey measured in phases, each phase's test by itself and left out of its journey's run.
    A journey in `JOURNEY_PARTS` is as many invocations of its test, one after another, sharing the round's
    `iterations` (the configured count unless given). A round of every configured journey begins with the facade's
    self-checks.

    One invocation per journey because one for the whole round does not hold on a phone. XCTest's measurement
    service (`MetricMeasurementHelper`, which reads the signposts for `measure(metrics:)`) has more to read the longer
    its runner has lived: on the iPhone 14 the windowing journey took 13.5 minutes as the run's first test
    (2026-11-30) and 60 as its second (2026-12-01), 44.6 of them waiting for the app to be idle, and in all three
    full rounds of those two days the effects journey's load phase stood still at its first Play, two to three hours
    in, until its one-hour allowance ended it, with the service at 99 % of a core (a `cpu_resource` report each time,
    a jetsam event once). The same phase by itself, in a fresh invocation, passes in 21 minutes. A fresh invocation
    also gives each journey its own time limit, its own log while the round runs, and a fixed order."""
    target = cfg.ios.test_target
    phases_of = phase_tests()
    iterations = cfg.collection.iterations if iterations is None else iterations
    invocations: List[Invocation] = []
    if set(journeys) >= set(cfg.journeys):
        invocations.append(Invocation(FACADE_SELF_CHECK, f"{target}/{FACADE_SELF_CHECK_TEST}", journey=False))
    for journey in journeys:
        cls = JOURNEY_TEST_CLASSES.get(journey)
        if cls is None:
            raise BuildError(f"the journey {journey!r} has no XCTest class (orchestrate_ios.JOURNEY_TEST_CLASSES)")
        phases = JOURNEY_PHASES.get(journey, ())
        for phase in phases:
            if phase not in phases_of:
                raise BuildError(f"the phase {phase!r} of {journey!r} has no XCTest method (collect_ios._TEST_PHASES)")
        own = tuple(f"{target}/{phases_of[p][0]}/{phases_of[p][1]}" for p in phases if phases_of[p][0] == cls)
        shares = part_iterations(iterations, JOURNEY_PARTS.get(journey, 1))
        if len(shares) > 1:
            invocations.extend(Invocation(f"{journey}-part{k}", f"{target}/{cls}", skip=own, part_of=journey,
                                          iterations=share) for k, share in enumerate(shares, start=1))
        else:
            invocations.append(Invocation(journey, f"{target}/{cls}", skip=own))
        invocations.extend(Invocation(p, f"{target}/{phases_of[p][0]}/{phases_of[p][1]}") for p in phases)
    return invocations
# A "not trusted" runner launch is retried this many times, this far apart, before the round refuses.
TRUST_RETRIES = 2
TRUST_RETRY_WAIT_S = 120
# The two HAL instruments of the `Audio System Trace` template, without its kernel instruments: 35 MB for 75 s
# system-wide instead of 0.5 GB, and the only tables the pipeline reads (`traces_ios`).
AUDIO_TRACE_INSTRUMENTS = ("Audio Client", "Audio Server")


@dataclass(frozen=True)
class IosRoundOptions:
    journeys: Sequence[str]
    iterations: int = 20
    no_build: bool = False
    xctestrun: Optional[str] = None
    configuration: str = "Perf"
    size: bool = False
    keep_build: bool = False
    audio_trace: bool = True


# ============================================================
# helpers
# ============================================================

def _xcconfig(cfg: Config) -> Dict[str, str]:
    path = os.path.join(cfg.root, "iosApp", "Configuration", "Config.xcconfig")
    values: Dict[str, str] = {}
    if os.path.isfile(path):
        with open(path) as fh:
            for line in fh:
                line = line.strip()
                if "=" in line and not line.startswith("//"):
                    key, value = line.split("=", 1)
                    values[key.strip()] = value.strip()
    return values


def team_id(cfg: Config) -> str:
    return _xcconfig(cfg).get("TEAM_ID", "")


def bundle_id_with_team(cfg: Config) -> str:
    """The device bundle identifier: `${BUNDLE_ID}${TEAM_ID}` as the Xcode project builds it."""
    return f"{cfg.ios.bundle_id}{team_id(cfg)}"


def _destination(device: Device) -> str:
    return f"platform=iOS Simulator,id={device.device_id}" if device.kind == "simulator" else f"platform=iOS,id={device.device_id}"


def _project(cfg: Config) -> str:
    return os.path.join(cfg.root, cfg.ios.project)


def _ios_dir(cfg: Config) -> str:
    return os.path.dirname(_project(cfg))


def xctestrun_path(derived_data: str) -> str:
    candidates = sorted(glob.glob(os.path.join(derived_data, "Build", "Products", "*.xctestrun")))
    if not candidates:
        raise BuildError(f"no .xctestrun under {derived_data}/Build/Products")
    return candidates[-1]


def _app_path(xctestrun: str, cfg: Config) -> str:
    """The built app next to the xctestrun (Build/Products/<Configuration>-<sdk>/<App>.app)."""
    products = os.path.dirname(xctestrun)
    apps = sorted(glob.glob(os.path.join(products, "*", "*.app")))
    apps = [a for a in apps if not a.endswith("-Runner.app") and "/PlugIns/" not in a]
    if not apps:
        raise BuildError(f"no .app under {products}")
    return apps[-1]


# ============================================================
# doctor: what the host can check
# ============================================================

def doctor(cfg: Config, device: Device, runner: Runner, scratch_dir: Optional[str] = None) -> List[Check]:
    checks: List[Check] = []
    res = runner.run(["xcrun", "xcodebuild", "-version"], timeout=TOOL_TIMEOUT_S)
    checks.append(Check("xcode", res.returncode == 0, res.stdout.strip().replace("\n", " ") or res.stderr.strip()))
    if device.kind == "simulator":
        res = runner.run(["xcrun", "simctl", "list", "devices", "booted", "-j"], timeout=TOOL_TIMEOUT_S)
        booted = device.device_id in res.stdout
        checks.append(Check("simulator_booted", booted, f"{device.device_id} {'booted' if booted else 'not booted'}"))
        return checks
    out = os.path.join(scratch_dir or os.path.expanduser("~"), ".tracepulse-devicectl.json")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    res = runner.run(["xcrun", "devicectl", "list", "devices", "--json-output", out, "--quiet"], timeout=TOOL_TIMEOUT_S)
    attached = res.returncode == 0 and os.path.isfile(out) and device.device_id in open(out).read()
    checks.append(Check("device_attached", attached, f"{device.device_id} {'paired and attached' if attached else 'not found by devicectl'}"))
    checks.append(_xcode_supports_device(device, runner))
    res = runner.run(["xcrun", "devicectl", "device", "info", "lockState", "--device", device.device_id, "--json-output", "-"], timeout=TOOL_TIMEOUT_S)
    locked = None
    try:
        data = json.loads(res.stdout or "{}")
        locked = bool(data.get("result", {}).get("lockState", {}).get("passcodeRequired", False))
    except ValueError:
        locked = None
    if locked is None:
        checks.append(Check("unlocked", res.returncode == 0, "lock state unreadable; the runner's preflight decides"))
    else:
        checks.append(Check("unlocked", not locked, "unlocked" if not locked else "locked: unlock the iPhone and keep it awake"))
    return checks


def _major(version: str) -> int:
    try:
        return int(version.split(".")[0])
    except ValueError:
        return 0


def _xcode_supports_device(device: Device, runner: Runner) -> Check:
    """XCUITest launches through CoreDevice fail with "process identifier could
    not be determined" (10004) when the phone's iOS is newer than the selected
    Xcode's SDK, although `devicectl` still installs and launches the app. Point
    DEVELOPER_DIR at an Xcode whose SDK major is at least the phone's iOS major."""
    res = runner.run(["xcrun", "--sdk", "iphoneos", "--show-sdk-version"], timeout=TOOL_TIMEOUT_S)
    sdk = res.stdout.strip() if res.returncode == 0 else ""
    if not sdk or not device.os_version:
        return Check("xcode_supports_device", True, "SDK or device iOS version unknown; the test launch decides")
    supported = _major(device.os_version) <= _major(sdk)
    detail = f"iOS {device.os_version} on the phone, SDK {sdk} in the selected Xcode"
    if not supported:
        detail += (": this Xcode cannot launch XCUITests on the phone; select a newer one, e.g. "
                   "DEVELOPER_DIR=/Applications/Xcode-<version>.app/Contents/Developer uv run tracepulse run …")
    return Check("xcode_supports_device", supported, detail)


# ============================================================
# build, install, warm-up, test
# ============================================================

def build_for_testing(cfg: Config, device: Device, runner: Runner, derived_data: str, configuration: str,
                      log_path: Optional[str] = None) -> str:
    cmd = ["xcodebuild", "build-for-testing", "-project", _project(cfg), "-scheme", cfg.ios.scheme,
           "-configuration", configuration, "-destination", _destination(device),
           "-derivedDataPath", derived_data, "-allowProvisioningUpdates"]
    res = runner.run(cmd, cwd=_ios_dir(cfg), timeout=BUILD_TIMEOUT_S)
    if log_path:
        os.makedirs(os.path.dirname(log_path), exist_ok=True)
        with open(log_path, "w") as fh:
            fh.write(f"# {' '.join(cmd)}\n# rc={res.returncode}\n\n{res.stdout}\n--- stderr ---\n{res.stderr}")
    if res.returncode != 0:
        raise BuildError(f"xcodebuild build-for-testing failed (rc={res.returncode}); see {log_path or 'the output'}")
    return xctestrun_path(derived_data)


def _devicectl(cfg: Config, device: Device, runner: Runner, *args: str, timeout: int = TOOL_TIMEOUT_S) -> Completed:
    """`xcrun devicectl device <verb> <noun> --device <id> ...`: the device option goes before the
    positionals, because `process launch` passes everything after the bundle id to the app as its
    arguments (a trailing `--device` was swallowed and the launch refused)."""
    verb, noun, *rest = args
    return runner.run(["xcrun", "devicectl", "device", verb, noun, "--device", device.device_id, *rest], timeout=timeout)


def install(cfg: Config, device: Device, runner: Runner, app_path: str) -> None:
    bundle = bundle_id_with_team(cfg)
    if device.kind == "simulator":
        runner.run(["xcrun", "simctl", "uninstall", device.device_id, bundle], timeout=TOOL_TIMEOUT_S)
        res = runner.run(["xcrun", "simctl", "install", device.device_id, app_path], timeout=TOOL_TIMEOUT_S)
    else:
        _devicectl(cfg, device, runner, "uninstall", "app", bundle)
        res = _devicectl(cfg, device, runner, "install", "app", app_path, timeout=600)
    if res.returncode != 0:
        raise BuildError(f"install of {app_path} failed (rc={res.returncode}): {res.stderr.strip() or res.stdout.strip()}")
    if device.kind == "simulator":
        # The tuner listens; a fresh install would ask for the microphone over the first journey.
        # A phone has no such switch: the runner answers the alert once per round (PerfJourneyTestCase).
        runner.run(["xcrun", "simctl", "privacy", device.device_id, "grant", "microphone", bundle], timeout=TOOL_TIMEOUT_S)


def warm_up(cfg: Config, device: Device, runner: Runner, clock: Clock) -> None:
    bundle = bundle_id_with_team(cfg)
    if device.kind == "simulator":
        runner.run(["xcrun", "simctl", "launch", device.device_id, bundle], timeout=TOOL_TIMEOUT_S)
        clock.sleep(8)
        runner.run(["xcrun", "simctl", "terminate", device.device_id, bundle], timeout=TOOL_TIMEOUT_S)
    else:
        with tempfile.TemporaryDirectory() as tmp:
            _res, pid = _launch(cfg, device, runner, os.path.join(tmp, "launch.json"))
        clock.sleep(8)
        if pid is not None:  # devicectl terminates by pid only
            _devicectl(cfg, device, runner, "process", "terminate", "--pid", str(pid))


def synthesized_inputs(device: Device) -> Tuple[bool, bool]:
    """Whether XCUITest synthesizes a pointer and ⌘ keys on [device]: both on an iPad; ⌘ keys on any simulator; neither on
    a physical iPhone ("Pointer events are not supported for this device"; typed ⌘2 opened nothing on the iPhone 14,
    where the iPhone simulator opens the Tuner, 2026-11-04)."""
    pad = "iPad" in device.model
    return pad, pad or device.kind == "simulator"


def test_without_building(cfg: Config, device: Device, runner: Runner, xctestrun: str, result_bundle: str,
                          log_path: str, only: str, skip: Sequence[str] = (),
                          env: Optional[Dict[str, str]] = None) -> Completed:
    """One invocation: the class or the test `only` names (`<target>/<Class>[/<method>]`), without the tests `skip`
    names, into its own result bundle, with its output kept as `log_path`. `env` is added to xcodebuild's environment
    (its `TEST_RUNNER_` variables reach the test runner without the prefix) and written at the top of the log."""
    cmd = ["xcodebuild", "test-without-building", "-xctestrun", xctestrun, "-destination", _destination(device),
           "-resultBundlePath", result_bundle, f"-only-testing:{only}"]
    cmd += [f"-skip-testing:{test}" for test in skip]
    res = runner.run(cmd, env=env, cwd=_ios_dir(cfg), timeout=JOURNEY_TIMEOUT_S)
    with open(log_path, "w") as fh:
        for key, value in (env or {}).items():
            fh.write(f"# {key}={value}\n")
        fh.write(f"# {' '.join(cmd)}\n# rc={res.returncode}\n\n{res.stdout}\n--- stderr ---\n{res.stderr}")
    return res


_TRUST_MARKERS = ("not been explicitly trusted", "Developer App Certificate is not trusted",
                  "Developer App certificate is not trusted")


def _untrusted(res: Completed) -> bool:
    return res.returncode != 0 and any(m in res.stdout or m in res.stderr for m in _TRUST_MARKERS)


# The phone shows "Enter iPhone Passcode for XCTest: Enable UI Automation" and the runner gives up after a minute.
# It asked after an iOS update and again seventeen hours after the passcode was last entered (2026-12-01 08:28, then
# 2026-12-02 01:32, in the ninth invocation of a round). Only a person at the phone can answer, so an invocation waits
# for them instead of failing a round whose earlier journeys have already run: it tries again every five minutes for
# up to twelve hours, and says so each time.
_AUTOMATION_MARKER = "Timed out while enabling automation mode"
# An invocation that fails is run this many times in all before the round fails, as an Android journey is (2026-12-02
# 11:50: a round's first test failed inside XCTest, "Failed to determine whether continuity display is enabled: Timed
# out while checking for continuity enablement", on a phone that had just refused the runner twice as not trusted).
JOURNEY_ATTEMPTS = 2
AUTOMATION_RETRY_WAIT_S = 300
AUTOMATION_RETRY_LIMIT_S = 12 * 3600


def _awaits_passcode(res: Completed) -> bool:
    return res.returncode != 0 and (_AUTOMATION_MARKER in res.stdout or _AUTOMATION_MARKER in res.stderr)


def _xcresulttool(runner: Runner, *args: str) -> Completed:
    return runner.run(["xcrun", "xcresulttool", *args], timeout=TOOL_TIMEOUT_S)


def _failures(runner: Runner, result_bundle: str) -> List[Dict[str, Any]]:
    res = _xcresulttool(runner, "get", "test-results", "summary", "--path", result_bundle, "--compact")
    try:
        data = json.loads(res.stdout or "{}")
    except ValueError:
        return []
    failures = data.get("testFailures") or []
    return [{"testIdentifier": f.get("testIdentifier") or f.get("testName", ""), "message": f.get("failureText") or f.get("message", "")}
            for f in failures]


def _pull_engine_health(cfg: Config, device: Device, runner: Runner, round_dir: str,
                        name: str = "engine-health.json") -> Optional[str]:
    """The app's `engine-health.json` as it stands now, copied under the round as `name`; None when there is none."""
    bundle = bundle_id_with_team(cfg)
    dest = os.path.join(round_dir, name)
    if device.kind == "simulator":
        res = runner.run(["xcrun", "simctl", "get_app_container", device.device_id, bundle, "data"], timeout=TOOL_TIMEOUT_S)
        container = res.stdout.strip()
        src = os.path.join(container, "Documents", "engine-health.json")
        if res.returncode == 0 and os.path.isfile(src):
            with open(src) as fh, open(dest, "w") as out:
                out.write(fh.read())
            return dest
        return None
    # `--destination` names the file to write; a directory fails with "Is a directory" (verified on iOS 27.0.1).
    res = _devicectl(cfg, device, runner, "copy", "from", "--source", "Documents/engine-health.json",
                     "--domain-type", "appDataContainer", "--domain-identifier", bundle, "--destination", dest)
    return dest if res.returncode == 0 and os.path.isfile(dest) else None


def _launched_pid(launch_json: str) -> Optional[int]:
    try:
        with open(launch_json) as fh:
            return int(json.load(fh)["result"]["process"]["processIdentifier"])
    except (OSError, ValueError, KeyError, TypeError):
        return None


def _launch(cfg: Config, device: Device, runner: Runner, launch_json: str) -> "Tuple[Completed, Optional[int]]":
    """Launch the app on a phone (terminating a running copy) and learn its pid from devicectl's JSON."""
    bundle = bundle_id_with_team(cfg)
    res = _devicectl(cfg, device, runner, "process", "launch", "--terminate-existing", "--json-output", launch_json, bundle)
    return res, (_launched_pid(launch_json) if res.returncode == 0 else None)


def _audio_trace(cfg: Config, device: Device, runner: Runner, clock: Clock, round_dir: str,
                 xctestrun: str) -> Optional[str]:
    """The audio-trace pass (research spike 3, US5), after the measured runs on a phone: launch the app with
    `devicectl` so its engine is already running, record the HAL system-wide with xctrace's two audio instruments
    for a fixed time limit and drive one unmeasured stress journey through `AudioTracePass`, which attaches to the
    running process (and launches it if the `devicectl` launch failed). System-wide rather than `--attach <pid>`:
    the Xcode 27.1 beta's xctrace finds no process on an iOS 27.0.1 phone by pid or name ("Cannot find process
    for provided pid", every round of 2026-10-12), an attached recording with Xcode 26.6's xctrace reaches only the
    first 10 s of the HAL's stream, and neither fills the client-side table (`traces_ios`); the phone is otherwise
    idle, so the HAL's only client is the app. Never `--launch`, which hung in spike 3. The trace lands under the
    round as `audio.trace`; `traces_ios` reads the I/O-proc p99 from it. Simulators have no HAL: nothing to trace.
    A pass that fails costs the round nothing but the series."""
    if device.kind == "simulator":
        return None
    res, pid = _launch(cfg, device, runner, os.path.join(round_dir, "audio-trace-launch.json"))
    if pid is None:
        logger.warning("audio-trace pass: the app did not launch (%s); AudioTracePass launches it", res.stderr.strip())
    path = os.path.join(round_dir, "audio.trace")
    record = ["xcrun", "xctrace", "record"]
    for instrument in AUDIO_TRACE_INSTRUMENTS:
        record += ["--instrument", instrument]
    record += ["--device", device.device_id, "--all-processes", "--time-limit", f"{AUDIO_TRACE_SECONDS}s",
               "--no-prompt", "--output", path]
    outcome: Dict[str, Completed] = {}
    recorder = threading.Thread(target=lambda: outcome.update(record=runner.run(record, timeout=AUDIO_TRACE_SECONDS + TOOL_TIMEOUT_S)))
    recorder.start()
    clock.sleep(5)  # xctrace is recording before the journey's first tap
    log = os.path.join(round_dir, "xcodebuild-audio-pass.log")
    test_without_building(cfg, device, runner, xctestrun, os.path.join(round_dir, "audio-pass.xcresult"), log,
                          only=f"{cfg.ios.test_target}/{AUDIO_TRACE_TEST}")
    recorder.join()
    recorded = outcome.get("record")
    if recorded is None or recorded.returncode != 0 or not os.path.isdir(path):
        logger.warning("audio-trace pass: xctrace did not record (%s); no audio.trace this round",
                       (recorded.stderr.strip() if recorded else "no result"))
        return None
    return path


def _measured_invocation(cfg: Config, device: Device, runner: Runner, clock: Clock, round_dir: str, xctestrun: str,
                         invocation: Invocation) -> Tuple[Completed, str, str]:
    """One invocation of the measured run, its result bundle (`<name>.xcresult`) and its log
    (`xcodebuild-test-<name>.log`) under the round.

    SpringBoard denies a runner launch as "not trusted" in two shapes: for good, until the developer profile is
    trusted in Settings, and for a few minutes at a time on an otherwise trusted phone (2026-10-12: the same runner
    products were denied at 11:37 and launched at 11:41, denied at 12:14 and 12:15 and launched at 12:21). An
    invocation waits that out before the round refuses; the denied attempts' logs stay under the round."""
    result_bundle = os.path.join(round_dir, f"{invocation.name}.xcresult")
    log = os.path.join(round_dir, f"xcodebuild-test-{invocation.name}.log")
    env = {ITERATIONS_ENV: str(invocation.iterations)} if invocation.iterations is not None else None
    res = test_without_building(cfg, device, runner, xctestrun, result_bundle, log, only=invocation.only,
                                skip=invocation.skip, env=env)
    for attempt in range(1, TRUST_RETRIES + 1):
        if not _untrusted(res):
            break
        logger.warning("the phone denied the runner as not trusted (%s, attempt %d of %d); retrying in %d s",
                       invocation.name, attempt, TRUST_RETRIES + 1, TRUST_RETRY_WAIT_S)
        os.replace(log, os.path.join(round_dir, f"xcodebuild-test-{invocation.name}-attempt{attempt}.log"))
        shutil.rmtree(result_bundle, ignore_errors=True)
        clock.sleep(TRUST_RETRY_WAIT_S)
        res = test_without_building(cfg, device, runner, xctestrun, result_bundle, log, only=invocation.only,
                                    skip=invocation.skip, env=env)
    waited = 0
    while _awaits_passcode(res) and waited < AUTOMATION_RETRY_LIMIT_S:
        print(f"  the phone asks for its passcode to enable UI Automation ({invocation.name}); it has been asked for "
              f"{waited // 60} min, trying again in {AUTOMATION_RETRY_WAIT_S // 60} min", flush=True)
        os.replace(log, os.path.join(round_dir, f"xcodebuild-test-{invocation.name}-passcode.log"))
        shutil.rmtree(result_bundle, ignore_errors=True)
        clock.sleep(AUTOMATION_RETRY_WAIT_S)
        waited += AUTOMATION_RETRY_WAIT_S
        res = test_without_building(cfg, device, runner, xctestrun, result_bundle, log, only=invocation.only,
                                    skip=invocation.skip, env=env)
    return res, result_bundle, log


def _bundle_metrics(runner: Runner, result_bundle: str, invocation: Invocation) -> List[Dict[str, Any]]:
    """The metrics of one invocation's result bundle: the entries of the tests that measure its journey or phase."""
    res = _xcresulttool(runner, "get", "test-results", "metrics", "--path", result_bundle, "--compact")
    try:
        data = json.loads(res.stdout or "null")
    except ValueError:
        data = None
    if data is None:
        raise CollectError(f"{invocation.name}: xcresulttool gave no metrics for {os.path.basename(result_bundle)}")
    return [entry for entry in metric_entries(data)
            if (journey_of_test(entry.get("testIdentifier") or entry.get("identifier") or "") or (None,))[0] == invocation.measures]


# ============================================================
# the round
# ============================================================

def run_round(cfg: Config, device: Device, runner: Runner, clock: Clock, round_dir: str,
              options: IosRoundOptions) -> RoundOutcome:
    os.makedirs(round_dir, exist_ok=True)
    checks = doctor(cfg, device, runner, scratch_dir=round_dir)
    if any(not c.ok for c in checks):
        raise Refused(checks)
    artifacts: List[Dict[str, str]] = []
    derived = os.path.join(round_dir, "DerivedData")
    if options.xctestrun:
        xctestrun = options.xctestrun
    elif options.no_build:
        raise BuildError("--no-build needs --xctestrun <path> on iOS")
    else:
        log = os.path.join(round_dir, "xcodebuild-build.log")
        xctestrun = build_for_testing(cfg, device, runner, derived, options.configuration, log)
        artifacts.append({"kind": "xcodebuild_log", "path": log})
    app_path = _app_path(xctestrun, cfg) if os.path.exists(xctestrun) else xctestrun.replace(".xctestrun", ".app")
    try:
        install(cfg, device, runner, app_path)
    except BuildError:
        raise
    warm_up(cfg, device, runner, clock)

    fingerprint: Dict[str, Any] = {"os_version": device.os_version or "unknown"}
    if device.os_build:
        fingerprint["os_build"] = device.os_build

    def check_records() -> List[Dict[str, Any]]:
        records = [c.as_record() for c in checks]
        for name in ("thermal_state", "battery_level"):
            if name in fingerprint:
                records.append({"name": name, "passed": True, "value": fingerprint[name],
                                "limit": "nominal" if name == "thermal_state" else 0.5})
        return records

    def failed(reason: str) -> RoundOutcome:
        return RoundOutcome(status="failed", checks=check_records(), fingerprint=fingerprint, journeys=[], badges=[],
                            artifacts=artifacts, failure_reason=reason, build_type=options.configuration)

    # The measured run: one invocation per journey (`round_invocations` says why). An invocation that fails is run
    # once more, as an Android journey is; a second failure ends the round, and what the invocations before it
    # measured stays under the round and is not recorded.
    measured: List[Tuple[Invocation, str]] = []
    for invocation in round_invocations(cfg, options.journeys, options.iterations):
        for attempt in range(1, JOURNEY_ATTEMPTS + 1):
            began = clock.now()
            res, result_bundle, log = _measured_invocation(cfg, device, runner, clock, round_dir, xctestrun, invocation)
            logger.info("measured run: %s ended with %d after %d s", invocation.name, res.returncode, clock.now() - began)
            # A runner the phone will not launch is a device precondition, not a measurement: refuse, publish nothing.
            if _untrusted(res):
                raise Refused(checks + [Check("runner_trusted", False,
                                              "the TembraPerfTests runner's profile is not trusted on the phone: Settings → "
                                              "General → VPN & Device Management → trust the developer profile, then rerun")])
            failures = _failures(runner, result_bundle)
            attachments_dir = os.path.join(round_dir, "attachments", invocation.name)
            _xcresulttool(runner, "export", "attachments", "--path", result_bundle, "--output-path", attachments_dir)
            preflight = find_attachment(attachments_dir, "preflight.json")
            if preflight:  # every test attaches one; the fingerprint keeps the latest
                fingerprint.update(parse_preflight(preflight))
            refusal = refusal_from_failures(failures)
            if refusal is not None:
                raise Refused(checks + [Check(refusal.check, False, refusal.message)])
            if res.returncode == 0 and not failures:
                artifacts.append({"kind": "xcresult", "path": result_bundle})
                artifacts.append({"kind": "xcodebuild_log", "path": log})
                break
            if failures:
                reason = f"{failures[0]['testIdentifier']}: {failures[0]['message']}"
            elif res.returncode == 124:
                reason = (f"no result within {JOURNEY_TIMEOUT_S // 60} minutes (xcodebuild test-without-building was "
                          f"ended)")
            else:
                reason = f"xcodebuild test-without-building rc={res.returncode}"
            reason = f"{invocation.name}: {reason}"
            # A passcode prompt nobody answered in twelve hours is not run again.
            if attempt == JOURNEY_ATTEMPTS or _awaits_passcode(res):
                artifacts.append({"kind": "xcresult", "path": result_bundle})
                artifacts.append({"kind": "xcodebuild_log", "path": log})
                raise JourneyFailed(invocation.name, reason, failed(reason))
            # The failed attempt's bundle, log and attachments are kept beside the next one's under their own names.
            kept = f"{invocation.name}-failed{attempt}"
            print(f"  {reason}; running {invocation.name} once more", flush=True)
            kept_bundle = os.path.join(round_dir, f"{kept}.xcresult")
            kept_log = os.path.join(round_dir, f"xcodebuild-test-{kept}.log")
            if os.path.exists(result_bundle):
                os.replace(result_bundle, kept_bundle)
            if os.path.exists(log):
                os.replace(log, kept_log)
            if os.path.isdir(attachments_dir):
                os.replace(attachments_dir, os.path.join(round_dir, "attachments", kept))
            artifacts.append({"kind": "xcresult", "path": kept_bundle})
            artifacts.append({"kind": "xcodebuild_log", "path": kept_log})
        if invocation.journey:
            measured.append((invocation, result_bundle))

    metrics_json = os.path.join(round_dir, "metrics.json")
    simulator = device.kind == "simulator"
    try:
        # A journey measured in parts gives one bundle a part, joined in order into one test of all its iterations.
        parts: Dict[str, List[List[Dict[str, Any]]]] = {}
        for invocation, result_bundle in measured:
            parts.setdefault(invocation.measures, []).append(_bundle_metrics(runner, result_bundle, invocation))
        entries: List[Dict[str, Any]] = []
        for bundles in parts.values():
            entries.extend(join_parts(bundles) if len(bundles) > 1 else bundles[0])
        with open(metrics_json, "w") as fh:
            json.dump(entries, fh)
        artifacts.append({"kind": "metrics_json", "path": metrics_json})
        pointer, keyboard = synthesized_inputs(device)
        collected = collect_round(metrics_json, cfg, simulator=simulator, iterations=options.iterations,
                                  pointer=pointer, keyboard=keyboard,
                                  instrumented=options.configuration != "Release")
    except CollectError as exc:
        raise JourneyFailed("collection", str(exc), failed(f"collection: {exc}")) from exc

    wanted = with_phases(options.journeys)
    journeys = [j for j in collected.journeys if j.journey in wanted]
    health_path = _pull_engine_health(cfg, device, runner, round_dir)
    if health_path:
        artifacts.append({"kind": "engine_health", "path": health_path})
        _attach_engine_health(journeys, "stress", health_path)
    if options.configuration != "Release":  # a Release build has no "write engine health" control
        for phase, path in _phase_health(cfg, device, runner, round_dir, xctestrun, journeys).items():
            artifacts.append({"kind": "engine_health", "path": path})
            _attach_engine_health(journeys, phase, path)
    trace = _audio_trace(cfg, device, runner, clock, round_dir, xctestrun) if options.audio_trace else None
    if trace:
        artifacts.append({"kind": "audio_trace", "path": trace})
        from .traces_ios import ioproc_p99_from_trace
        p99 = ioproc_p99_from_trace(runner, trace, round_dir)
        stress = next((j for j in journeys if j.journey == "stress"), None)
        if p99 is not None and stress is not None:
            merged = dict(stress.metrics)
            merged["audio.ioproc_p99_us"] = MetricResult(unit="us", samples=[p99] * stress.iterations, source="xctrace")
            journeys[journeys.index(stress)] = JourneyResult(journey="stress", iterations=stress.iterations, metrics=merged)

    return RoundOutcome(status="succeeded", checks=check_records(), fingerprint=fingerprint, journeys=journeys,
                        badges=collected.badges, artifacts=artifacts, app_size_bytes=None,
                        build_type=options.configuration)


def _unit_of(key: str) -> str:
    from .catalogue import lookup
    return lookup("ios", key).unit


def _attach_engine_health(journeys: List[JourneyResult], name: str, health_path: str) -> None:
    """The `audio.*` values of one pulled `engine-health.json` onto the journey `name`, in place: one reading, repeated
    for each of the journey's iterations. Nothing when the round did not measure that journey."""
    journey = next((j for j in journeys if j.journey == name), None)
    if journey is None:
        return
    merged = dict(journey.metrics)
    for key, value in engine_health(health_path).items():
        merged[key] = MetricResult(unit=_unit_of(key), samples=[value] * journey.iterations, source="engine-health")
    journeys[journeys.index(journey)] = JourneyResult(journey=name, iterations=journey.iterations, metrics=merged)


def _phase_health(cfg: Config, device: Device, runner: Runner, round_dir: str, xctestrun: str,
                  journeys: Sequence[JourneyResult]) -> Dict[str, str]:
    """The counters of the effects journey (feature 013) and the pads journey (feature 014), read in both phases of
    each (their contracts/perf-instrumentation.md). The app writes one `engine-health.json`, and after the measured run
    it holds what the last health-writing test left (the stress journey's: these journeys' tests write none). So each
    phase the round measured is driven once more, unmeasured, by its test in `HEALTH_PASS_TESTS`, which taps "write
    engine health" while the phase's project still plays, and the file is pulled after it as
    `<phase>-engine-health.json`. The measured run never names those classes. A pass that fails costs the round
    nothing but the phase's `audio.*` series."""
    pulled: Dict[str, str] = {}
    for phase, (test_class, method) in HEALTH_PASS_TESTS.items():
        if not any(j.journey == phase for j in journeys):
            continue
        log = os.path.join(round_dir, f"xcodebuild-health-{phase}.log")
        res = test_without_building(cfg, device, runner, xctestrun, os.path.join(round_dir, f"health-{phase}.xcresult"), log,
                                    only=f"{cfg.ios.test_target}/{test_class}/{method}")
        if res.returncode != 0:
            logger.warning("health pass for %s failed (rc=%s, see %s); no audio series for that phase",
                           phase, res.returncode, log)
            continue
        path = _pull_engine_health(cfg, device, runner, round_dir, name=f"{phase}-engine-health.json")
        if path:
            pulled[phase] = path
    return pulled


def find_attachment(directory: str, name: str) -> Optional[str]:
    """`xcresulttool export attachments` writes `<uuid>.<ext>` files and a `manifest.json`
    whose `suggestedHumanReadableName` is `<name>_<index>_<uuid>.<ext>` (verified on the
    iPhone 17 simulator, round 20261008T212602Z): resolve through the manifest, newest
    attachment first; fall back to a file literally named `name`."""
    if not os.path.isdir(directory):
        return None
    stem, _ext = os.path.splitext(name)
    manifest = os.path.join(directory, "manifest.json")
    if os.path.isfile(manifest):
        try:
            with open(manifest) as fh:
                entries = json.load(fh)
        except ValueError:
            entries = []
        candidates = []
        for entry in entries:
            for att in entry.get("attachments", []):
                human = att.get("suggestedHumanReadableName", "")
                if human == name or human.startswith(stem + "_") or human.startswith(stem + "."):
                    candidates.append((att.get("timestamp", 0), att.get("exportedFileName", "")))
        for _ts, exported in sorted(candidates, reverse=True):
            path = os.path.join(directory, exported)
            if os.path.isfile(path):
                return path
    direct = os.path.join(directory, name)
    return direct if os.path.isfile(direct) else None
