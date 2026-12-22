"""The iOS round (research D6): one `xcodebuild build-for-testing` per session, then
per round `devicectl` uninstall + install + warm-up launch, one `xcodebuild
test-without-building` per journey, each with its result bundle and its log under
the round, `xcresulttool get test-results metrics` and `export attachments` for
each; simulators go through `simctl`; the bundle id carries the team suffix from
Config.xcconfig."""

import json
import os
import re
import shutil

import pytest

from conftest import Completed, FakeClock, TableRunner
from tracepulse.config import DEFAULT_CONFIG_PATH, load_config
from tracepulse.devices import Device
from tracepulse.orchestrate_android import BuildError, JourneyFailed, Refused
from tracepulse.orchestrate_ios import (
    ITERATIONS_ENV, JOURNEY_PARTS, JOURNEY_TIMEOUT_S, Invocation, IosRoundOptions, bundle_id_with_team,
    build_for_testing, doctor, find_attachment, part_iterations, round_invocations, run_round, xctestrun_path,
)

FIXTURES = os.path.join(os.path.dirname(__file__), "fixtures")
UDID = "00008110-001049660E3A401E"
SIM_UDID = "4CD6879C-8FBA-4CEF-B4EC-31968D0144B0"
IPHONE = Device(device_id=UDID, platform="ios", kind="device", model="iPhone 14", alias="iphone14", os_version="27.0.1", os_build="24A446")
SIM = Device(device_id=SIM_UDID, platform="ios", kind="simulator", model="iPhone 17 (simulator)", os_version="26.5", reference=False)


def _ok(text=""):
    return Completed(0, text)


@pytest.fixture
def cfg(tmp_path):
    root = tmp_path / "app"
    (root / "iosApp" / "Configuration").mkdir(parents=True)
    (root / "iosApp" / "Configuration" / "Config.xcconfig").write_text("TEAM_ID=A1B2C3D4E5\nBUNDLE_ID=com.tembraaudio\nAPP_NAME=Tembra Audio\n")
    shutil.copy(DEFAULT_CONFIG_PATH, root / "tracepulse.yml")
    return load_config(str(root / "tracepulse.yml"))


def _xcode_rules(cfg, round_dir, refused=False, simulator=False, fail_journey=False, sdk="27.1"):
    """The tool calls a round makes and the files they leave behind."""
    derived = os.path.join(round_dir, "DerivedData")

    def bft(cmd):
        products = os.path.join(derived, "Build", "Products")
        sdk = "iphonesimulator26.5" if "Simulator" in cmd[cmd.index("-destination") + 1] else "iphoneos27.0"
        os.makedirs(os.path.join(products, "Perf-" + sdk.rstrip("0123456789."), "Tembra Audio.app"), exist_ok=True)
        os.makedirs(os.path.join(products, "Perf-" + sdk.rstrip("0123456789."), "TembraPerfTests-Runner.app"), exist_ok=True)
        with open(os.path.join(products, f"TembraPerf_TembraPerf_{sdk}-arm64.xctestrun"), "w") as fh:
            fh.write("plist")
        return _ok("** TEST BUILD SUCCEEDED **\n")

    def twb(cmd):
        bundle = cmd[cmd.index("-resultBundlePath") + 1]
        os.makedirs(bundle, exist_ok=True)
        if fail_journey:
            return Completed(65, "Test Case 'TunerPerfTests.testTunerJourney()' failed\n** TEST FAILED **\n")
        return _ok("** TEST SUCCEEDED **\n") if not refused else Completed(65, "** TEST FAILED **\n")

    def metrics(cmd):
        src = "xcresult-metrics-simulator.json" if simulator else "xcresult-metrics.json"
        with open(os.path.join(FIXTURES, src)) as fh:
            return _ok(json.dumps(_as_its_part(cmd, json.load(fh))))

    def summary(cmd):
        if refused:
            return _ok(json.dumps({"testFailures": [{"testIdentifier": "TembraPerfTests/TunerPerfTests/testTunerJourney()",
                                                      "message": "PERF-REFUSED: thermal_state=serious limit=nominal"}]}))
        if fail_journey:
            return _ok(json.dumps({"testFailures": [{"testIdentifier": "TembraPerfTests/TunerPerfTests/testTunerJourney()",
                                                      "message": "XCTAssertTrue failed - perf anchor 'tuner.meter' not found within 10.0 s"}]}))
        return _ok(json.dumps({"testFailures": []}))

    def attachments(cmd):
        out = cmd[cmd.index("--output-path") + 1]
        os.makedirs(out, exist_ok=True)
        shutil.copy(os.path.join(FIXTURES, "preflight-refused.json" if refused else "preflight.json"),
                    os.path.join(out, "preflight.json"))
        return _ok()

    def copy_health(cmd):
        dest = cmd[cmd.index("--destination") + 1]
        assert dest.endswith("engine-health.json"), "devicectl copy wants the destination file, not its directory"
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        shutil.copy(os.path.join(FIXTURES, "engine-health.json"), dest)
        return _ok()

    def container(cmd):
        d = os.path.join(round_dir, "container", "Documents")
        os.makedirs(d, exist_ok=True)
        shutil.copy(os.path.join(FIXTURES, "engine-health.json"), os.path.join(d, "engine-health.json"))
        return _ok(os.path.join(round_dir, "container") + "\n")

    def launch(cmd):
        # `--json-output <file>` (the audio-trace pass) gets the pid the real tool writes
        if "--json-output" in cmd:
            with open(cmd[cmd.index("--json-output") + 1], "w") as fh:
                json.dump({"result": {"process": {"processIdentifier": 4242}}}, fh)
        return _ok()

    def xctrace_record(cmd):
        # system-wide with the two HAL instruments: the 27.1 beta xctrace cannot attach to any process on the phone
        assert "--all-processes" in cmd and "--attach" not in cmd and "--launch" not in cmd and "--template" not in cmd
        assert cmd[cmd.index("--instrument") + 1] == "Audio Client" and "Audio Server" in cmd
        os.makedirs(cmd[cmd.index("--output") + 1], exist_ok=True)
        return _ok()

    def xctrace_export(cmd):
        # the phone's client-side table is empty; the HAL server's per-client table carries the cycles
        xpath = cmd[cmd.index("--xpath") + 1]
        name = "audio-ioproc-empty.xml" if "client-io-cycle-ioproc" in xpath else "audio-io-cycle-client.xml"
        with open(os.path.join(FIXTURES, name)) as fh:
            return _ok(fh.read())

    def devicectl_list(cmd):
        out = cmd[cmd.index("--json-output") + 1]
        with open(os.path.join(FIXTURES, "devicectl-list.json")) as fh, open(out, "w") as dst:
            dst.write(fh.read())
        return _ok()

    return [
        (["xcrun", "xcodebuild", "-version"], _ok("Xcode 26.6\nBuild version 17F60\n")),
        (["xcrun", "--sdk", "iphoneos", "--show-sdk-version"], _ok(sdk + "\n")),
        (lambda cmd: cmd[:4] == ["xcrun", "devicectl", "list", "devices"], devicectl_list),
        (["xcrun", "simctl", "list", "devices", "booted", "-j"], _ok(json.dumps({"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-26-5": [{"udid": SIM_UDID, "name": "iPhone 17", "state": "Booted"}]}}))),
        (lambda cmd: cmd[:2] == ["xcodebuild", "build-for-testing"], bft),
        (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], twb),
        (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "metrics"], metrics),
        (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "summary"], summary),
        (lambda cmd: cmd[:4] == ["xcrun", "xcresulttool", "export", "attachments"], attachments),
        (lambda cmd: cmd[:5] == ["xcrun", "devicectl", "device", "copy", "from"], copy_health),
        (lambda cmd: cmd[:4] == ["xcrun", "devicectl", "device", "uninstall"], _ok()),
        (lambda cmd: cmd[:4] == ["xcrun", "devicectl", "device", "install"], _ok()),
        (lambda cmd: cmd[:5] == ["xcrun", "devicectl", "device", "process", "launch"], launch),
        (lambda cmd: cmd[:5] == ["xcrun", "devicectl", "device", "process", "terminate"], _ok()),
        (lambda cmd: cmd[:4] == ["xcrun", "devicectl", "device", "info"], _ok(json.dumps({"result": {"lockState": {"passcodeRequired": False}}}))),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "get_app_container"], container),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "uninstall"], _ok()),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "install"], _ok()),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "privacy"], _ok()),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "launch"], _ok()),
        (lambda cmd: cmd[:3] == ["xcrun", "simctl", "terminate"], _ok()),
        (lambda cmd: cmd[:3] == ["xcrun", "xctrace", "record"], xctrace_record),
        (lambda cmd: cmd[:3] == ["xcrun", "xctrace", "export"], xctrace_export),
    ]


def _as_its_part(cmd, data):
    """What `xcresulttool get test-results metrics` gives for a part's bundle (`<journey>-part<k>.xcresult`, one of
    `JOURNEY_PARTS`' parts): the part's share of each metric's twenty measurements; any other bundle's data as it is."""
    match = re.search(r"/([a-z-]+)-part(\d+)\.xcresult$", cmd[cmd.index("--path") + 1])
    if match is None:
        return data
    shares = part_iterations(20, JOURNEY_PARTS[match.group(1)])
    start = sum(shares[:int(match.group(2)) - 1])
    for entry in data:
        for run in entry["testRuns"]:
            for metric in run["metrics"]:
                metric["measurements"] = metric["measurements"][start:start + shares[int(match.group(2)) - 1]]
    return data


def _measured(runner):
    """The measured run's invocations in the order they ran: (what `-only-testing` named, the whole command)."""
    out = []
    for cmd in runner.commands():
        if cmd[:2] != ["xcodebuild", "test-without-building"]:
            continue
        only = next(a for a in cmd if a.startswith("-only-testing:"))[len("-only-testing:TembraPerfTests/"):]
        if not only.startswith(("AudioTracePass", "EffectsHealthPass", "PadsHealthPass")):
            out.append((only, cmd))
    return out


def _bundle(cmd):
    return os.path.basename(cmd[cmd.index("-resultBundlePath") + 1])


def test_bundle_id_gains_the_team_suffix(cfg):
    assert bundle_id_with_team(cfg) == "com.tembraaudioA1B2C3D4E5"


def test_build_for_testing_once_per_session_and_the_xctestrun_is_found(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    path = build_for_testing(cfg, IPHONE, runner, os.path.join(round_dir, "DerivedData"), "Perf")
    cmd = runner.calls[0]["cmd"]
    assert cmd[:2] == ["xcodebuild", "build-for-testing"]
    assert "-project" in cmd and cmd[cmd.index("-project") + 1].endswith("iosApp/iosApp.xcodeproj")
    assert cmd[cmd.index("-scheme") + 1] == "TembraPerf" and cmd[cmd.index("-configuration") + 1] == "Perf"
    assert cmd[cmd.index("-destination") + 1] == f"platform=iOS,id={UDID}"
    assert "-allowProvisioningUpdates" in cmd and cmd[cmd.index("-derivedDataPath") + 1] == os.path.join(round_dir, "DerivedData")
    assert runner.calls[0]["cwd"] == os.path.join(cfg.root, "iosApp")
    assert path.endswith(".xctestrun") and xctestrun_path(os.path.join(round_dir, "DerivedData")) == path


def test_the_measured_run_is_one_invocation_per_journey_in_the_configured_order(cfg):
    """One `xcodebuild test-without-building` per journey: in one invocation for the whole round XCTest's measurement
    service has more to read the longer the runner has lived (iPhone 14, 2026-12-01: the windowing journey took 60
    minutes as the run's second test and 13.5 as its first, and the effects journey's load phase stood still at its
    first Play in three full rounds of three)."""
    invocations = round_invocations(cfg, cfg.journeys)
    assert [i.name for i in invocations] == ["facade", "startup", "tuner", "metronome", "timeline-part1",
                                             "timeline-part2", "recording", "mixer", "effects", "effects-load",
                                             "pads-part1", "pads-part2", "pads-load", "windowing", "stress"]
    by_name = {i.name: i for i in invocations}
    assert by_name["startup"] == Invocation("startup", "TembraPerfTests/StartupPerfTests")
    assert by_name["stress"].only == "TembraPerfTests/StressPerfTests" and by_name["stress"].skip == ()
    # the facade's self-checks measure no journey and open a round of every journey only
    assert by_name["facade"] == Invocation("facade", "TembraPerfTests/FacadeSelfCheckTests", journey=False)
    assert [i.name for i in round_invocations(cfg, ["recording", "stress"])] == ["recording", "stress"]
    # a `--journeys` list runs in the order it gives
    assert [i.only for i in round_invocations(cfg, ["windowing", "startup"])] == [
        "TembraPerfTests/WindowingPerfTests", "TembraPerfTests/StartupPerfTests"]


def test_a_phase_runs_by_itself_and_is_left_out_of_its_journeys_run(cfg):
    """Feature 013: the effects journey's class holds two tests, and each is an invocation of its own."""
    journey, phase = round_invocations(cfg, ["effects"])
    assert journey == Invocation("effects", "TembraPerfTests/EffectsPerfTests",
                                 skip=("TembraPerfTests/EffectsPerfTests/testEffectsLoadJourney",))
    assert phase == Invocation("effects-load", "TembraPerfTests/EffectsPerfTests/testEffectsLoadJourney")
    # Feature 014: the pads journey's class holds two tests the same way; its first runs in parts (below).
    first, second, phase = round_invocations(cfg, ["pads"])
    skip = ("TembraPerfTests/PadsPerfTests/testPadsLoad",)
    assert first == Invocation("pads-part1", "TembraPerfTests/PadsPerfTests", skip=skip, part_of="pads", iterations=10)
    assert second == Invocation("pads-part2", "TembraPerfTests/PadsPerfTests", skip=skip, part_of="pads", iterations=10)
    assert phase == Invocation("pads-load", "TembraPerfTests/PadsPerfTests/testPadsLoad")


def test_a_long_journey_runs_its_iterations_in_parts_one_after_another(cfg):
    """The iPhone 14 cannot end twenty iterations of the timeline journey (about 225 s each, the tempo step of
    feature 009's D2) or of the pads journey's first phase (202 s, XCTest reading its signposts for 70 s after each
    pass) inside the hour a test has (`TembraPerf.xctestplan`). The owner's call (2026-12-16): such a test runs in
    parts, one invocation after another, each asked for its share of the iterations, instead of a longer allowance
    or a shorter journey."""
    assert JOURNEY_PARTS == {"timeline": 2, "pads": 2}
    assert ITERATIONS_ENV == "TEST_RUNNER_TEMBRA_PERF_ITERATIONS"
    assert part_iterations(20, 2) == [10, 10]
    assert part_iterations(5, 2) == [3, 2] and part_iterations(7, 3) == [3, 2, 2]
    assert part_iterations(1, 2) == [1], "no part without an iteration"
    first, second = round_invocations(cfg, ["timeline"])
    assert first == Invocation("timeline-part1", "TembraPerfTests/TimelinePerfTests", part_of="timeline", iterations=10)
    assert second.name == "timeline-part2" and second.measures == "timeline" and first.measures == "timeline"
    assert [i.iterations for i in round_invocations(cfg, ["timeline"], iterations=5)] == [3, 2]
    # Iterations too few to share are one invocation, asked for nothing through the environment.
    assert round_invocations(cfg, ["timeline"], iterations=1) == [Invocation("timeline", "TembraPerfTests/TimelinePerfTests")]
    assert round_invocations(cfg, ["tuner"])[0].measures == "tuner"


def test_the_parts_run_with_their_share_and_are_collected_as_one_journey(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["tuner", "timeline"], xctestrun="x.xctestrun", audio_trace=False))
    tests = [c for c in runner.calls if c["cmd"][:2] == ["xcodebuild", "test-without-building"]]
    assert [_bundle(c["cmd"]) for c in tests] == ["tuner.xcresult", "timeline-part1.xcresult", "timeline-part2.xcresult"]
    assert [c["env"] for c in tests] == [None, {ITERATIONS_ENV: "10"}, {ITERATIONS_ENV: "10"}]
    assert all("-only-testing:TembraPerfTests/TimelinePerfTests" in c["cmd"] for c in tests[1:])
    for name in ("timeline-part1", "timeline-part2"):
        assert os.path.isfile(os.path.join(round_dir, f"xcodebuild-test-{name}.log")), name
        assert os.path.isfile(os.path.join(round_dir, "attachments", name, "preflight.json")), name
    with open(os.path.join(round_dir, "xcodebuild-test-timeline-part2.log")) as fh:
        assert f"# {ITERATIONS_ENV}=10" in fh.read(), "the log says what the part was asked for"
    with open(os.path.join(round_dir, "metrics.json")) as fh:
        entries = json.load(fh)
    timeline = [e for e in entries if "TimelinePerfTests" in e["testIdentifier"]]
    assert len(timeline) == 1, "the parts are one test"
    assert {len(m["measurements"]) for m in timeline[0]["testRuns"][0]["metrics"]} == {20}
    by_name = {j.journey: j for j in outcome.journeys}
    assert set(by_name) == {"tuner", "timeline"} and by_name["timeline"].iterations == 20
    assert outcome.badges == []


def test_a_part_that_fails_twice_ends_the_round_and_its_reason_names_the_part(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"] and "timeline-part2.xcresult" in " ".join(cmd),
                     lambda cmd: (os.makedirs(cmd[cmd.index("-resultBundlePath") + 1], exist_ok=True),
                                  Completed(65, "** TEST FAILED **\n"))[1]))
    runner = TableRunner(rules)
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                  IosRoundOptions(journeys=["timeline", "stress"], xctestrun="x.xctestrun", audio_trace=False))
    assert exc.value.journey == "timeline-part2"
    assert exc.value.reason == "timeline-part2: xcodebuild test-without-building rc=65"
    assert [_bundle(cmd) for _only, cmd in _measured(runner)] == [
        "timeline-part1.xcresult", "timeline-part2.xcresult", "timeline-part2.xcresult"], "nothing runs after it"
    assert os.path.isdir(os.path.join(round_dir, "timeline-part2-failed1.xcresult"))


def test_a_journey_without_a_test_class_is_refused_before_anything_runs(cfg):
    with pytest.raises(BuildError) as exc:
        round_invocations(cfg, ["tuner", "not-a-journey"])
    assert "not-a-journey" in str(exc.value)


def test_a_subset_round_runs_only_the_journeys_test_classes(cfg, tmp_path):
    """`--journeys tuner` runs TunerPerfTests alone: the classes left out cannot refuse the round (the thermal gate is
    per test, and the 20-minute recording journey leaves the phone hot for whatever follows it)."""
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    xctestrun = build_for_testing(cfg, IPHONE, runner, os.path.join(round_dir, "DerivedData"), "Perf")
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["tuner"], xctestrun=xctestrun, audio_trace=False))
    (only, twb), = _measured(runner)
    assert only == "TunerPerfTests" and not any(a.startswith("-skip-testing") for a in twb)
    assert [j.journey for j in outcome.journeys] == ["tuner"]


def test_each_invocation_has_its_own_bundle_log_attachments_and_time_limit(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun", audio_trace=False))
    measured = _measured(runner)
    names = ["facade", "startup", "tuner", "metronome", "timeline-part1", "timeline-part2", "recording", "mixer",
             "effects", "effects-load", "pads-part1", "pads-part2", "pads-load", "windowing", "stress"]
    assert [_bundle(cmd) for _only, cmd in measured] == [f"{name}.xcresult" for name in names]
    assert [only for only, _cmd in measured] == [
        "FacadeSelfCheckTests", "StartupPerfTests", "TunerPerfTests", "MetronomePerfTests", "TimelinePerfTests",
        "TimelinePerfTests", "RecordingPerfTests", "MixerPerfTests", "EffectsPerfTests",
        "EffectsPerfTests/testEffectsLoadJourney", "PadsPerfTests", "PadsPerfTests", "PadsPerfTests/testPadsLoad",
        "WindowingPerfTests", "StressPerfTests"]
    effects = next(cmd for only, cmd in measured if only == "EffectsPerfTests")
    assert "-skip-testing:TembraPerfTests/EffectsPerfTests/testEffectsLoadJourney" in effects
    for name in names:
        assert os.path.isfile(os.path.join(round_dir, f"xcodebuild-test-{name}.log")), name
        assert os.path.isfile(os.path.join(round_dir, "attachments", name, "preflight.json")), name
    # 90 minutes an invocation, where the single invocation of the whole round had four hours
    assert JOURNEY_TIMEOUT_S == 90 * 60
    limits = {c["timeout"] for c in runner.calls if c["cmd"][:2] == ["xcodebuild", "test-without-building"]}
    assert limits == {JOURNEY_TIMEOUT_S}
    # one summary, one export and one metrics query a bundle; the facade's bundle is asked for no metrics
    assert runner.count("xcresulttool", "get", "test-results", "summary") == len(names)
    assert runner.count("xcresulttool", "export", "attachments") == len(names)
    assert runner.count("xcresulttool", "get", "test-results", "metrics") == len(names) - 1
    assert runner.index_of("xcresulttool", "get", "test-results", "metrics", "facade.xcresult") == -1
    kinds = [a["kind"] for a in outcome.artifacts]
    assert kinds.count("xcresult") == len(names) and kinds.count("xcodebuild_log") == len(names)
    assert kinds.count("metrics_json") == 1


def test_the_metrics_are_joined_from_every_bundle_each_giving_its_own_journey(cfg, tmp_path):
    """Every bundle is asked for its metrics, and of what it answers only the tests of its own journey are taken."""
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["tuner", "startup"], xctestrun="x.xctestrun", audio_trace=False))
    with open(os.path.join(round_dir, "metrics.json")) as fh:
        entries = json.load(fh)
    classes = [e["testIdentifier"].split("/")[1] for e in entries]
    assert classes and set(classes) == {"TunerPerfTests", "StartupPerfTests"}
    assert classes == sorted(classes, key=["TunerPerfTests", "StartupPerfTests"].index), "in the order the journeys ran"
    assert len(entries) == len({e["testIdentifier"] for e in entries}), "no test twice"
    assert [j.journey for j in outcome.journeys] == ["startup", "tuner"]


def test_a_bundle_that_gives_no_metrics_is_a_failed_collection(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    rules.insert(0, (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "metrics"] and
                     "tuner.xcresult" in " ".join(cmd), Completed(1, "", "Error: root ID is missing")))
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, TableRunner(rules), FakeClock(), round_dir,
                  IosRoundOptions(journeys=["startup", "tuner"], xctestrun="x.xctestrun", audio_trace=False))
    assert exc.value.journey == "collection" and "tuner" in exc.value.reason
    assert exc.value.outcome.failure_reason.startswith("collection: tuner")


def test_a_journey_that_fails_twice_ends_the_round_there_and_its_reason_names_it(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    failing = "metronome.xcresult"
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"] and failing in " ".join(cmd),
                     lambda cmd: (os.makedirs(cmd[cmd.index("-resultBundlePath") + 1], exist_ok=True),
                                  Completed(65, "** TEST FAILED **\n"))[1]))
    rules.insert(0, (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "summary"] and
                     failing in " ".join(cmd),
                     Completed(0, json.dumps({"testFailures": [{
                         "testIdentifier": "TembraPerfTests/MetronomePerfTests/testMetronomeJourney()",
                         "message": "XCTAssertTrue failed - perf anchor 'metronome.tempo' not found within 10.0 s"}]}))))
    runner = TableRunner(rules)
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert exc.value.journey == "metronome"
    assert exc.value.reason == ("metronome: TembraPerfTests/MetronomePerfTests/testMetronomeJourney(): XCTAssertTrue failed - "
                                "perf anchor 'metronome.tempo' not found within 10.0 s")
    assert exc.value.outcome.status == "failed" and exc.value.outcome.failure_reason == exc.value.reason
    assert exc.value.outcome.journeys == []
    assert [only for only, _cmd in _measured(runner)] == ["FacadeSelfCheckTests", "StartupPerfTests", "TunerPerfTests",
                                                          "MetronomePerfTests", "MetronomePerfTests"], \
        "the failed journey runs once more, and nothing runs after its second failure"
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-metronome-failed1.log"))
    assert os.path.isdir(os.path.join(round_dir, "metronome-failed1.xcresult"))
    assert runner.index_of("xcresulttool", "get", "test-results", "metrics") == -1
    assert runner.index_of("xctrace", "record") == -1
    # what ran before it stays under the round, and the failed round's fingerprint is the phone's latest preflight
    assert os.path.isdir(os.path.join(round_dir, "tuner.xcresult"))
    assert exc.value.outcome.fingerprint["thermal_state"] == "nominal"


def test_a_journey_that_fails_once_is_run_again_and_the_round_goes_on(cfg, tmp_path, capsys):
    """2026-12-02 11:50: a round's first test failed inside XCTest ("Failed to determine whether continuity display is
    enabled"); the same invocation run again passes, as an Android journey's second attempt does."""
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))
    failed_once = []

    def once(cmd):
        if "facade.xcresult" in " ".join(cmd) and not failed_once:
            failed_once.append(cmd)
            os.makedirs(cmd[cmd.index("-resultBundlePath") + 1], exist_ok=True)
            return Completed(65, "Failed to determine whether continuity display is enabled: Timed out while checking for "
                                 "continuity enablement.\n** TEST EXECUTE FAILED **\n")
        return real_twb(cmd)

    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], once))
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert outcome.status == "succeeded"
    assert [only for only, _cmd in _measured(runner)][:2] == ["FacadeSelfCheckTests", "FacadeSelfCheckTests"]
    assert "running facade once more" in capsys.readouterr().out
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-facade-failed1.log"))
    assert os.path.isdir(os.path.join(round_dir, "facade-failed1.xcresult")) and os.path.isdir(os.path.join(round_dir, "facade.xcresult"))
    paths = [a["path"] for a in outcome.artifacts]
    assert os.path.join(round_dir, "facade-failed1.xcresult") in paths and os.path.join(round_dir, "facade.xcresult") in paths


def test_an_invocation_that_outlasts_its_limit_fails_the_round_with_the_journey_and_the_limit(cfg, tmp_path):
    """The runner ends a tool at its time limit with status 124, as it did the single four-hour invocation of
    2026-12-01 (`xcodebuild test-without-building rc=124`, with nothing to say which journey)."""
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"] and "effects-load.xcresult" in " ".join(cmd),
                     Completed(124, "", "timed out after 5400s")))
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, TableRunner(rules), FakeClock(), round_dir,
                  IosRoundOptions(journeys=["effects"], xctestrun="x.xctestrun", audio_trace=False))
    assert exc.value.journey == "effects-load"
    assert exc.value.reason == "effects-load: no result within 90 minutes (xcodebuild test-without-building was ended)"


def _with_the_effects_tests(rules, health_after):
    """The round's rules with `EffectsPerfTests`' two tests in the metrics (the fixture's tuner shape plus the phases'
    signpost sections) and an `engine-health.json` whose peak callback says which test wrote it last: [health_after]
    maps the last `-only-testing` selector that ran (None for the measured run) to that peak."""
    ran = [None]
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))

    def twb(cmd):
        only = [a for a in cmd if a.startswith("-only-testing:TembraPerfTests/EffectsHealthPass")]
        result = real_twb(cmd)
        if only and result.returncode == 0:
            ran[0] = only[0].rsplit("/", 1)[-1]
        return result

    def section(name):
        return {"displayName": f"Duration ({name})", "identifier": f"com.apple.dt.XCTMetric_OSSignpost-{name}.duration",
                "unitOfMeasurement": "s", "measurements": [0.012] * 20}

    def metrics(cmd):
        with open(os.path.join(FIXTURES, "xcresult-metrics.json")) as fh:
            data = json.load(fh)
        tuner = next(e for e in data if "TunerPerfTests" in e["testIdentifier"])
        plain = [m for m in tuner["testRuns"][0]["metrics"] if "OSSignpost" not in m["identifier"]]
        for test, sections in (("testEffectsJourney", ("timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd",
                                                       "timeline.curveDrag", "timeline.knobDrag", "timeline.curveGlide",
                                                       "timeline.cardMove", "engine.settingApply")),
                               ("testEffectsLoadJourney", ("timeline.rackOpen", "timeline.curveDrag", "engine.settingApply"))):
            data.append({"testIdentifier": f"TembraPerfTests/EffectsPerfTests/{test}()", "testName": f"{test}()",
                         "testRuns": [dict(tuner["testRuns"][0], metrics=plain + [section(s) for s in sections])]})
        return _ok(json.dumps(_as_its_part(cmd, json.loads(json.dumps(data)))))

    def copy_health(cmd):
        dest = cmd[cmd.index("--destination") + 1]
        with open(os.path.join(FIXTURES, "engine-health.json")) as fh:
            health = json.load(fh)
        health["health"]["max_us"] = health_after[ran[0]]
        with open(dest, "w") as fh:
            json.dump(health, fh)
        return _ok()

    return [
        (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], twb),
        (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "metrics"], metrics),
        (lambda cmd: cmd[:5] == ["xcrun", "devicectl", "device", "copy", "from"], copy_health),
    ] + rules


def test_each_phase_of_the_effects_journey_gets_its_own_health_reading(cfg, tmp_path):
    """Feature 013 (contracts/perf-instrumentation.md: the counters are read in both phases). The app writes one
    `engine-health.json`; after the measured run it is the stress journey's, so each phase is driven once more by
    `EffectsHealthPass` and the file is pulled after it."""
    round_dir = str(tmp_path / "r1")
    rules = _with_the_effects_tests(_xcode_rules(cfg, round_dir), {None: 1900, "testEffectsPhase": 2500, "testEffectsLoadPhase": 3700})
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert [j.journey for j in outcome.journeys] == ["startup", "tuner", "metronome", "timeline", "effects", "effects-load", "stress"]
    cmds = runner.commands()
    assert not any("EffectsHealthPass" in only for only, _cmd in _measured(runner)), "the measured run never runs the passes"
    # the stress journey is the measured run's last invocation: the file pulled after it is its own
    measured = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/StressPerfTests")
    first = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/EffectsHealthPass/testEffectsPhase")
    second = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/EffectsHealthPass/testEffectsLoadPhase")
    audio_pass = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/AudioTracePass")
    pulls = [i for i, c in enumerate(cmds) if c[:5] == ["xcrun", "devicectl", "device", "copy", "from"]]
    assert len(pulls) == 3 and measured < pulls[0] < first < pulls[1] < second < pulls[2] < audio_pass
    by_name = {j.journey: j for j in outcome.journeys}
    for name, peak in (("stress", 1900.0), ("effects", 2500.0), ("effects-load", 3700.0)):
        metric = by_name[name].metrics["audio.max_callback_us"]
        assert metric.samples == [peak] * 20 and metric.source == "engine-health", name
        assert {"audio.xruns", "audio.starvation", "audio.master_clips", "audio.broken_output", "audio.overload_notices",
                "audio.avg_us"} <= set(by_name[name].metrics), name
    assert "audio.ioproc_p99_us" not in by_name["effects-load"].metrics, "the HAL trace is the stress journey's"
    for name in ("engine-health.json", "effects-engine-health.json", "effects-load-engine-health.json"):
        assert os.path.isfile(os.path.join(round_dir, name)), name
    assert sum(1 for a in outcome.artifacts if a["kind"] == "engine_health") == 3


PADS_HEALTH_TESTS = (("testPads", ("pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.kitChange",
                                    "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound")),
                     ("testPadsLoad", ("pads.stepPaint", "pads.stepFrame")))


def _with_the_pads_tests(rules, health_after):
    """As `_with_the_effects_tests`, for `PadsPerfTests`' two tests and the passes of `PadsHealthPass`."""
    ran = [None]
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))

    def twb(cmd):
        only = [a for a in cmd if a.startswith("-only-testing:TembraPerfTests/PadsHealthPass")]
        result = real_twb(cmd)
        if only and result.returncode == 0:
            ran[0] = only[0].rsplit("/", 1)[-1]
        return result

    def section(name):
        return {"displayName": f"Duration ({name})", "identifier": f"com.apple.dt.XCTMetric_OSSignpost-{name}.duration",
                "unitOfMeasurement": "s", "measurements": [0.008] * 20}

    def metrics(cmd):
        with open(os.path.join(FIXTURES, "xcresult-metrics.json")) as fh:
            data = json.load(fh)
        tuner = next(e for e in data if "TunerPerfTests" in e["testIdentifier"])
        plain = [m for m in tuner["testRuns"][0]["metrics"] if "OSSignpost" not in m["identifier"]]
        for test, sections in PADS_HEALTH_TESTS:
            data.append({"testIdentifier": f"TembraPerfTests/PadsPerfTests/{test}()", "testName": f"{test}()",
                         "testRuns": [dict(tuner["testRuns"][0], metrics=plain + [section(s) for s in sections])]})
        return _ok(json.dumps(_as_its_part(cmd, json.loads(json.dumps(data)))))

    def copy_health(cmd):
        dest = cmd[cmd.index("--destination") + 1]
        with open(os.path.join(FIXTURES, "engine-health.json")) as fh:
            health = json.load(fh)
        health["health"]["drum_voices"] = health_after[ran[0]]
        with open(dest, "w") as fh:
            json.dump(health, fh)
        return _ok()

    return [
        (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], twb),
        (lambda cmd: cmd[:5] == ["xcrun", "xcresulttool", "get", "test-results", "metrics"], metrics),
        (lambda cmd: cmd[:5] == ["xcrun", "devicectl", "device", "copy", "from"], copy_health),
    ] + rules


def test_each_phase_of_the_pads_journey_gets_its_own_health_reading(cfg, tmp_path):
    """Feature 014 (contracts/perf-instrumentation.md: both phases read the audio counters): each phase is driven once
    more by `PadsHealthPass` after the measured run, and the file pulled after it carries the drum counters."""
    from tracepulse.orchestrate_ios import HEALTH_PASS_TESTS
    assert HEALTH_PASS_TESTS == {"effects": ("EffectsHealthPass", "testEffectsPhase"),
                                 "effects-load": ("EffectsHealthPass", "testEffectsLoadPhase"),
                                 "pads": ("PadsHealthPass", "testPadsPhase"),
                                 "pads-load": ("PadsHealthPass", "testPadsLoadPhase")}
    round_dir = str(tmp_path / "r1")
    rules = _with_the_pads_tests(_xcode_rules(cfg, round_dir), {None: 4, "testPadsPhase": 12, "testPadsLoadPhase": 48})
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["pads"], xctestrun="x.xctestrun", audio_trace=False))
    assert [only for only, _cmd in _measured(runner)] == ["PadsPerfTests", "PadsPerfTests", "PadsPerfTests/testPadsLoad"]
    assert [j.journey for j in outcome.journeys] == ["pads", "pads-load"], "the phase is recorded with its journey"
    assert {j.iterations for j in outcome.journeys} == {20}, "the two parts are one journey of twenty"
    first = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/PadsHealthPass/testPadsPhase")
    second = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/PadsHealthPass/testPadsLoadPhase")
    assert 0 <= first < second
    assert runner.index_of("xcodebuild", "test-without-building", "EffectsHealthPass") == -1, "no effects journey, no effects pass"
    by_name = {j.journey: j for j in outcome.journeys}
    for name, voices in (("pads", 12.0), ("pads-load", 48.0)):
        metrics = by_name[name].metrics
        assert metrics["audio.drum_voices"].samples == [voices] * 20 and metrics["audio.drum_voices"].source == "engine-health", name
        assert metrics["audio.late_hits"].samples == [0.0] * 20 and metrics["audio.inexact_passages"].samples == [0.0] * 20, name
    for name in ("pads-engine-health.json", "pads-load-engine-health.json"):
        assert os.path.isfile(os.path.join(round_dir, name)), name


def test_a_round_of_the_effects_journey_alone_runs_its_class_and_both_passes(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _with_the_effects_tests(_xcode_rules(cfg, round_dir), {None: 3600, "testEffectsPhase": 2500, "testEffectsLoadPhase": 3700})
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["effects"], xctestrun="x.xctestrun", audio_trace=False))
    assert [only for only, _cmd in _measured(runner)] == ["EffectsPerfTests", "EffectsPerfTests/testEffectsLoadJourney"]
    assert [j.journey for j in outcome.journeys] == ["effects", "effects-load"], "the phase is recorded with its journey"
    by_name = {j.journey: j for j in outcome.journeys}
    assert by_name["effects"].metrics["audio.max_callback_us"].samples == [2500.0] * 20
    assert by_name["effects-load"].metrics["audio.max_callback_us"].samples == [3700.0] * 20


def test_a_failed_health_pass_costs_the_phase_its_audio_series_only(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _with_the_effects_tests(_xcode_rules(cfg, round_dir), {None: 1900, "testEffectsPhase": 2500, "testEffectsLoadPhase": 3700})
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"] and
                     any(a.endswith("EffectsHealthPass/testEffectsLoadPhase") for a in cmd), Completed(65, "** TEST FAILED **\n")))
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["effects"], xctestrun="x.xctestrun", audio_trace=False))
    by_name = {j.journey: j for j in outcome.journeys}
    assert outcome.status == "succeeded"
    assert "audio.max_callback_us" in by_name["effects"].metrics
    assert not any(key.startswith("audio.") for key in by_name["effects-load"].metrics)
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-health-effects-load.log"))


def test_a_release_round_runs_no_health_pass(cfg, tmp_path):
    # A Release build has no "write engine health" control: a pass would pull whatever file an earlier build left.
    round_dir = str(tmp_path / "r1")
    rules = _with_the_effects_tests(_xcode_rules(cfg, round_dir), {None: 1900})
    runner = TableRunner(rules)
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
                        IosRoundOptions(journeys=["effects"], xctestrun="x.xctestrun", configuration="Release", audio_trace=False))
    assert runner.index_of("xcodebuild", "test-without-building", "EffectsHealthPass") == -1
    assert not any(key.startswith("audio.") for j in outcome.journeys for key in j.metrics)


def test_round_runs_install_warm_up_test_and_collects(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    xctestrun = build_for_testing(cfg, IPHONE, runner, os.path.join(round_dir, "DerivedData"), "Perf")
    outcome = run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun=xctestrun))
    cmds = runner.commands()
    uninstall = runner.index_of("devicectl", "device", "uninstall", "app", "com.tembraaudioA1B2C3D4E5")
    install = runner.index_of("devicectl", "device install", "app")
    launch = runner.index_of("devicectl", "device", "process", "launch", "--terminate-existing", "com.tembraaudioA1B2C3D4E5")
    test = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/StartupPerfTests")
    first = runner.index_of("xcodebuild", "test-without-building")
    assert 0 <= uninstall < install < launch < first < test
    assert "-only-testing:TembraPerfTests/FacadeSelfCheckTests" in cmds[first], "the facade's self-checks open a full round"
    # `--device` goes before the bundle id: `process launch` hands everything after the bundle to the app
    assert cmds[launch][:7] == ["xcrun", "devicectl", "device", "process", "launch", "--device", UDID]
    assert cmds[launch][-1] == "com.tembraaudioA1B2C3D4E5"
    # the warm-up ends the launched process by the pid devicectl reported (terminate takes a pid only)
    terminate = runner.index_of("devicectl", "device", "process", "terminate", "--pid", "4242")
    assert launch < terminate < test
    twb = cmds[test]
    assert twb[twb.index("-xctestrun") + 1] == xctestrun
    assert twb[twb.index("-destination") + 1] == f"platform=iOS,id={UDID}"
    assert twb[twb.index("-resultBundlePath") + 1] == os.path.join(round_dir, "startup.xcresult")
    assert "-only-testing:TembraPerfTests/StartupPerfTests" in twb
    assert runner.index_of("xcresulttool", "get", "test-results", "metrics", "--compact") > test
    assert runner.index_of("xcresulttool", "export", "attachments") > first
    assert [j.journey for j in outcome.journeys] == ["startup", "tuner", "metronome", "timeline", "stress"]
    assert outcome.fingerprint["thermal_state"] == "nominal" and outcome.fingerprint["network_state"] == "none"
    assert outcome.fingerprint["os_version"] == "27.0.1" and outcome.fingerprint["battery_level"] == 0.83
    assert outcome.checks and all(c["passed"] for c in outcome.checks)
    assert {a["kind"] for a in outcome.artifacts} >= {"xcresult", "engine_health", "audio_trace"}
    stress = next(j for j in outcome.journeys if j.journey == "stress")
    assert stress.metrics["audio.callbacks"].summary["median"] == 1200.0 and stress.metrics["audio.callbacks"].source == "engine-health"
    assert outcome.app_size_bytes is None, "size is opt-in on iOS"
    # The measured run names its journeys' classes and no other: never the audio-trace pass (which runs alone while
    # xctrace records), the 30-minute recording soak (feature 010, T096: by hand only), the cold-launch hitch driver
    # or the effects health passes.
    measured_classes = {only.split("/")[0] for only, _cmd in _measured(runner)}
    assert not measured_classes & {"AudioTracePass", "RecordingSoakTests", "ColdLaunchHitchTests", "EffectsHealthPass", "PadsHealthPass"}
    # Features 013 and 014: a round that measured neither journey (this fixture's metrics predate them) runs no health pass.
    assert runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/EffectsHealthPass") == -1
    assert runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/PadsHealthPass") == -1
    audio_pass = runner.index_of("xcodebuild", "test-without-building", "-only-testing:TembraPerfTests/AudioTracePass")
    record = runner.index_of("xctrace", "record", "--all-processes", f"--device {UDID}")
    launch_for_trace = runner.index_of("devicectl", "device", "process", "launch", "--json-output",
                                       os.path.join(round_dir, "audio-trace-launch.json"))
    assert test < launch_for_trace < audio_pass and record > launch_for_trace
    assert cmds[audio_pass][cmds[audio_pass].index("-resultBundlePath") + 1] == os.path.join(round_dir, "audio-pass.xcresult")
    assert stress.metrics["audio.ioproc_p99_us"].source == "xctrace" and stress.metrics["audio.ioproc_p99_us"].summary["median"] > 0
    # both exports stay under the round: the empty client table says the server's view fed the series
    assert os.path.isfile(os.path.join(round_dir, "audio-ioproc.xml")) and os.path.isfile(os.path.join(round_dir, "audio-io-cycle-client.xml"))
    assert runner.index_of("xctrace", "export", "audio-hal-client-io-cycle-ioproc") < runner.index_of("xctrace", "export", "audio-hal-io-cycle-client")


def test_refusal_inside_the_runner_refuses_the_round(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir, refused=True))
    with pytest.raises(Refused) as exc:
        run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert "thermal_state" in str(exc.value)


UNTRUSTED = Completed(65, "Failed to install or launch the test runner. (Underlying Error: The application could not be launched "
                          "because the Developer App Certificate is not trusted ... its profile has not been explicitly trusted by the user.)")


def test_untrusted_runner_profile_refuses_the_round_after_waiting_it_out(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], UNTRUSTED))
    runner, clock = TableRunner(rules), FakeClock()
    with pytest.raises(Refused) as exc:
        run_round(cfg, IPHONE, runner, clock, round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert "runner_trusted" in str(exc.value) and "VPN & Device Management" in str(exc.value)
    assert sum(1 for c in runner.commands() if c[:2] == ["xcodebuild", "test-without-building"]) == 3
    assert clock.sleeps.count(120) == 2, "two waits between the three attempts"
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-facade-attempt1.log")) and \
        os.path.isfile(os.path.join(round_dir, "xcodebuild-test-facade-attempt2.log"))


def test_a_passing_denial_of_the_runner_costs_the_round_one_wait(cfg, tmp_path):
    """SpringBoard denied trusted runner products for minutes at a time on 2026-10-12; the second attempt measures."""
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))
    attempts = []

    def flaky(cmd):
        attempts.append(cmd)
        return UNTRUSTED if len(attempts) == 1 else real_twb(cmd)

    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], flaky))
    runner, clock = TableRunner(rules), FakeClock()
    outcome = run_round(cfg, IPHONE, runner, clock, round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert outcome.status == "succeeded" and clock.sleeps.count(120) == 1
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-facade-attempt1.log"))
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-facade.log")) and \
        os.path.isdir(os.path.join(round_dir, "facade.xcresult"))


PASSCODE = Completed(65, "TembraPerfTests-Runner encountered an error (The test runner failed to initialize for UI testing. "
                         "(Underlying Error: Timed out while enabling automation mode.))")


def test_a_journey_waits_at_the_phones_passcode_prompt_and_goes_on_when_it_is_answered(cfg, tmp_path, capsys):
    """2026-12-02 01:32: the ninth invocation of a round met "Enter iPhone Passcode for XCTest: Enable UI Automation"."""
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))
    asked = []

    def prompt_then_answered(cmd):
        if "recording.xcresult" in " ".join(cmd) and len(asked) < 3:
            asked.append(cmd)
            return PASSCODE
        return real_twb(cmd)

    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], prompt_then_answered))
    runner, clock = TableRunner(rules), FakeClock()
    outcome = run_round(cfg, IPHONE, runner, clock, round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert outcome.status == "succeeded"
    assert clock.sleeps.count(300) == 3, "one wait of five minutes for each time the prompt stood unanswered"
    said = capsys.readouterr().out
    assert said.count("the phone asks for its passcode to enable UI Automation (recording)") == 3
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-recording-passcode.log"))
    assert os.path.isdir(os.path.join(round_dir, "recording.xcresult"))


def test_a_passcode_prompt_nobody_answers_fails_the_round_after_twelve_hours(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], PASSCODE))
    runner, clock = TableRunner(rules), FakeClock()
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, runner, clock, round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert exc.value.reason.startswith("facade: "), "the round fails on the invocation that was never let in"
    assert clock.sleeps.count(300) == 12 * 3600 // 300


def test_a_denial_in_the_middle_of_the_round_is_waited_out_for_that_journey(cfg, tmp_path):
    """The wait is each invocation's own: a journey (here a journey's second part) denied two hours into a round is
    tried again, by itself."""
    round_dir = str(tmp_path / "r1")
    rules = _xcode_rules(cfg, round_dir)
    real_twb = next(resp for match, resp in rules if callable(match) and match(["xcodebuild", "test-without-building"]))
    denied = []

    def flaky(cmd):
        if "timeline-part2.xcresult" in " ".join(cmd) and not denied:
            denied.append(cmd)
            return UNTRUSTED
        return real_twb(cmd)

    rules.insert(0, (lambda cmd: cmd[:2] == ["xcodebuild", "test-without-building"], flaky))
    runner, clock = TableRunner(rules), FakeClock()
    outcome = run_round(cfg, IPHONE, runner, clock, round_dir,
                        IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun", audio_trace=False))
    assert outcome.status == "succeeded" and clock.sleeps.count(120) == 1
    assert [_bundle(cmd) for _only, cmd in _measured(runner)].count("timeline-part1.xcresult") == 1
    assert [_bundle(cmd) for _only, cmd in _measured(runner)].count("timeline-part2.xcresult") == 2
    assert [only for only, _cmd in _measured(runner)].count("TunerPerfTests") == 1
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-timeline-part2-attempt1.log"))
    assert os.path.isfile(os.path.join(round_dir, "xcodebuild-test-timeline-part2.log"))
    assert next(j for j in outcome.journeys if j.journey == "timeline").iterations == 20


def test_anchor_failure_is_a_failed_round(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir, fail_journey=True))
    with pytest.raises(JourneyFailed) as exc:
        run_round(cfg, IPHONE, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))
    assert "tuner.meter" in exc.value.reason and exc.value.outcome.status == "failed"


def test_simulator_round_uses_simctl_and_the_simulator_destination(cfg, tmp_path):
    round_dir = str(tmp_path / "r1")
    runner = TableRunner(_xcode_rules(cfg, round_dir, simulator=True))
    xctestrun = build_for_testing(cfg, SIM, runner, os.path.join(round_dir, "DerivedData"), "Perf")
    assert runner.calls[0]["cmd"][runner.calls[0]["cmd"].index("-destination") + 1] == f"platform=iOS Simulator,id={SIM_UDID}"
    outcome = run_round(cfg, SIM, runner, FakeClock(), round_dir, IosRoundOptions(journeys=cfg.journeys, xctestrun=xctestrun))
    assert runner.index_of("simctl", "install", SIM_UDID) >= 0 and runner.index_of("simctl", "launch", SIM_UDID) >= 0
    assert runner.index_of("simctl", "privacy", SIM_UDID, "grant", "microphone", "com.tembraaudioA1B2C3D4E5") > \
        runner.index_of("simctl", "install", SIM_UDID), "a fresh install is granted the microphone before the run"
    assert runner.index_of("devicectl", "device", "install") == -1
    assert runner.index_of("simctl", "get_app_container", SIM_UDID, "com.tembraaudioA1B2C3D4E5", "data") >= 0
    assert outcome.badges == ["simulator"]
    assert not any(k.startswith("frames.") for j in outcome.journeys for k in j.metrics)
    assert runner.index_of("xctrace", "record") == -1, "a simulator has no HAL to trace"


def test_a_round_of_some_journeys_runs_only_their_test_classes(cfg, tmp_path):
    # `--journeys windowing` on the iPhone 14 used to run the whole target and filter afterwards (feature 011 trial,
    # 2026-11-04: an hour on the other journeys, one of which hung): a subset now runs its own classes alone.
    round_dir = str(tmp_path / "r-subset")
    runner = TableRunner(_xcode_rules(cfg, round_dir))
    xctestrun = build_for_testing(cfg, IPHONE, runner, os.path.join(round_dir, "DerivedData"), "Perf")
    run_round(cfg, IPHONE, runner, FakeClock(), round_dir,
              IosRoundOptions(journeys=["windowing", "startup"], xctestrun=xctestrun, audio_trace=False))
    assert [only for only, _cmd in _measured(runner)] == ["WindowingPerfTests", "StartupPerfTests"]


def test_doctor_checks_pairing_xcode_support_and_lock_state_only(cfg, tmp_path):
    runner = TableRunner(_xcode_rules(cfg, str(tmp_path / "r")))
    checks = doctor(cfg, IPHONE, runner)
    names = [c.name for c in checks]
    assert names == ["xcode", "device_attached", "xcode_supports_device", "unlocked"]
    assert all(c.ok for c in checks)
    sim_checks = doctor(cfg, SIM, TableRunner(_xcode_rules(cfg, str(tmp_path / "s"))))
    assert [c.name for c in sim_checks] == ["xcode", "simulator_booted"]


def test_find_attachment_resolves_through_the_export_manifest(tmp_path):
    """The real export layout: UUID file names, the human name only in manifest.json."""
    shutil.copy(os.path.join(FIXTURES, "attachments-manifest.json"), tmp_path / "manifest.json")
    with open(os.path.join(FIXTURES, "attachments-manifest.json")) as fh:
        entries = json.load(fh)
    newest = max((a for e in entries for a in e["attachments"]), key=lambda a: a["timestamp"])
    for e in entries:
        for a in e["attachments"]:
            (tmp_path / a["exportedFileName"]).write_text('{"schema":1,"thermal_state":"nominal","battery_level":1,"network_state":"wifi","simulator":true,"refusal":null}')
    found = find_attachment(str(tmp_path), "preflight.json")
    assert found == str(tmp_path / newest["exportedFileName"])
    assert find_attachment(str(tmp_path), "engine-health.json") is None
    assert find_attachment(str(tmp_path / "missing"), "preflight.json") is None


def test_doctor_refuses_an_xcode_older_than_the_phones_ios(cfg, tmp_path):
    """iOS 27.0.1 on the phone with a 26.5 SDK: XCUITest launches die with CoreDevice
    10004 although devicectl works, so the check names the DEVELOPER_DIR fix."""
    checks = doctor(cfg, IPHONE, TableRunner(_xcode_rules(cfg, str(tmp_path / "r"), sdk="26.5")), scratch_dir=str(tmp_path))
    support = next(c for c in checks if c.name == "xcode_supports_device")
    assert not support.ok and "DEVELOPER_DIR" in support.detail and "27.0.1" in support.detail and "26.5" in support.detail
    ok = doctor(cfg, IPHONE, TableRunner(_xcode_rules(cfg, str(tmp_path / "r2"), sdk="27.1")), scratch_dir=str(tmp_path))
    assert next(c for c in ok if c.name == "xcode_supports_device").ok
    with pytest.raises(Refused):
        run_round(cfg, IPHONE, TableRunner(_xcode_rules(cfg, str(tmp_path / "r3"), sdk="26.5")), FakeClock(),
                  str(tmp_path / "r3"), IosRoundOptions(journeys=cfg.journeys, xctestrun="x.xctestrun"))


def test_the_inputs_a_device_can_synthesize():
    from tracepulse.orchestrate_ios import synthesized_inputs
    from tracepulse.devices import Device
    assert synthesized_inputs(Device("u1", "ios", "physical", "iPhone 14")) == (False, False)
    assert synthesized_inputs(Device("u2", "ios", "simulator", "iPhone 18 Pro")) == (False, True)
    assert synthesized_inputs(Device("u3", "ios", "simulator", "iPad Pro 13-inch (M5)")) == (True, True)
