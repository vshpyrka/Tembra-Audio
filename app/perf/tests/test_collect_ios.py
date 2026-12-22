"""The iOS collector (contracts/metric-catalogue.md, research D6): `xcresulttool get
test-results metrics` JSON → journeys keyed by the catalogue (20 samples per
metric); the preflight attachment → fingerprint; `PERF-REFUSED:` → refusal and
no record; simulators carry the `simulator` flag and no frames family."""

import json
import os

import pytest

from tracepulse.collect_ios import (
    CollectError, Refusal, collect_round, engine_health, journey_of_test, parse_preflight, refusal_from_failures,
)
from tracepulse.config import DEFAULT_CONFIG_PATH, load_config

FIXTURES = os.path.join(os.path.dirname(__file__), "fixtures")
METRICS = os.path.join(FIXTURES, "xcresult-metrics.json")
METRICS_SIM = os.path.join(FIXTURES, "xcresult-metrics-simulator.json")


@pytest.fixture
def cfg():
    return load_config(DEFAULT_CONFIG_PATH)


def test_journey_of_test_identifier():
    assert journey_of_test("TembraPerfTests/StartupPerfTests/testColdLaunchToFirstFrame()") == ("startup", "ttid")
    assert journey_of_test("TembraPerfTests/StartupPerfTests/testColdLaunchToResponsive()") == ("startup", "ttfd")
    assert journey_of_test("TembraPerfTests/TunerPerfTests/testTunerJourney()") == ("tuner", None)
    assert journey_of_test("TembraPerfTests/MetronomePerfTests/testMetronomeJourney()") == ("metronome", None)
    assert journey_of_test("TembraPerfTests/TimelinePerfTests/testTimelineJourney()") == ("timeline", None)
    assert journey_of_test("TembraPerfTests/RecordingPerfTests/testRecordingJourney()") == ("recording", None)
    assert journey_of_test("TembraPerfTests/StressPerfTests/testStressJourney()") == ("stress", None)
    assert journey_of_test("TembraPerfTests/WindowingPerfTests/testWindowingJourney()") == ("windowing", None)
    assert journey_of_test("TembraPerfTests/FacadeSelfCheckTests/testModeSwitchSectionIsMeasuredByName()") is None


def test_metrics_map_to_catalogue_keys_with_twenty_samples(cfg):
    result = collect_round(METRICS, cfg, simulator=False)
    journeys = {j.journey: j for j in result.journeys}
    assert set(journeys) == {"startup", "tuner", "metronome", "timeline", "stress"}  # the fixtures predate feature 010
    startup = journeys["startup"].metrics
    assert set(startup) == {"startup.ttid_ms", "startup.ttfd_ms"}
    assert len(startup["startup.ttid_ms"].samples) == 20
    assert 500 < startup["startup.ttid_ms"].summary["median"] < 600, "seconds become milliseconds"
    assert startup["startup.ttid_ms"].source == "xcresult" and startup["startup.ttid_ms"].unit == "ms"
    tuner = journeys["tuner"].metrics
    assert set(tuner) == {
        "journey.duration_ms", "cpu.time_ms", "cpu.instructions_k", "memory.peak_kb", "memory.end_kb",
        "section.tuner.load.sum_ms", "section.tuner.modeSwitch.sum_ms", "section.tuner.frame.sum_ms",
    }
    assert 4000 < tuner["journey.duration_ms"].summary["median"] < 5000
    assert 800 < tuner["cpu.time_ms"].summary["median"] < 1100
    assert tuner["cpu.instructions_k"].unit == "kI" and tuner["memory.peak_kb"].unit == "kB"
    assert 10 < tuner["section.tuner.modeSwitch.sum_ms"].summary["median"] < 20
    assert all(j.iterations == 20 for j in result.journeys)


def test_animation_signpost_yields_the_frames_family(cfg):
    result = collect_round(METRICS, cfg, simulator=False)
    metronome = {j.journey: j for j in result.journeys}["metronome"].metrics
    assert "frames.hitch_ratio_ms_per_s" in metronome and "frames.hitch_count" in metronome and "frames.fps_deficit" in metronome
    assert metronome["frames.hitch_ratio_ms_per_s"].unit == "ms/s"
    assert 0 <= metronome["frames.fps_deficit"].summary["median"] <= 3, "max(0, 60 - fps)"
    assert metronome["frames.hitch_count"].samples == [float(i % 3) for i in range(20)]
    assert "section.metronome.tempoChange.sum_ms" in metronome


def test_simulator_rounds_carry_the_flag_and_no_frames_family(cfg):
    result = collect_round(METRICS_SIM, cfg, simulator=True)
    assert result.badges == ["simulator"]
    for j in result.journeys:
        assert not any(k.startswith("frames.") for k in j.metrics), j.journey


def test_signpost_identifier_form_from_xcresulttool(cfg, tmp_path):
    """The real form seen on the simulator: identifier `XCTMetric_OSSignpost-tuner.modeSwitch.duration`,
    display name `Duration (tuner.modeSwitch)`, unit s, 20 measurements."""
    entry = {"testIdentifier": "TembraPerfTests/TunerPerfTests/testTunerJourney()", "testRuns": [{"device": {}, "metrics": [
        {"displayName": "Duration (tuner.modeSwitch)", "identifier": "com.apple.dt.XCTMetric_OSSignpost-tuner.modeSwitch.duration",
         "unitOfMeasurement": "s", "measurements": [0.145, 0.143] * 10},
        {"displayName": "Clock Monotonic Time", "identifier": "com.apple.dt.XCTMetric_Clock.time.monotonic",
         "unitOfMeasurement": "s", "measurements": [4.3] * 20},
        {"displayName": "CPU Time", "identifier": "com.apple.dt.XCTMetric_CPU.time", "unitOfMeasurement": "s", "measurements": [0.9] * 20},
        {"displayName": "CPU Instructions Retired", "identifier": "com.apple.dt.XCTMetric_CPU.instructions_retired", "unitOfMeasurement": "kI", "measurements": [2.0] * 20},
        {"displayName": "Memory Peak Physical", "identifier": "com.apple.dt.XCTMetric_Memory.physical_peak", "unitOfMeasurement": "kB", "measurements": [9.0] * 20},
        {"displayName": "Memory Physical", "identifier": "com.apple.dt.XCTMetric_Memory.physical", "unitOfMeasurement": "kB", "measurements": [1.0] * 20},
    ]}]}
    path = tmp_path / "m.json"
    path.write_text(json.dumps([entry]))
    tuner = collect_round(str(path), cfg, simulator=True).journeys[0].metrics
    assert tuner["section.tuner.modeSwitch.sum_ms"].summary["median"] == pytest.approx(144.0)


def test_cpu_cycles_and_unknown_metrics_are_skipped_not_fatal(cfg, caplog):
    with caplog.at_level("INFO", logger="tracepulse.collect_ios"):
        result = collect_round(METRICS, cfg, simulator=False)
    tuner = {j.journey: j for j in result.journeys}["tuner"].metrics
    assert "cpu.cycles" not in tuner


def test_iterations_xctest_dropped_are_recorded_as_kept(cfg, tmp_path, caplog):
    """XCTest drops a whole iteration whose signpost set differs from the first iteration's; a test whose metrics
    all carry 13 of 20 is recorded with 13 iterations and the round carries the badge, a lone short metric stays
    an error (the test below)."""
    raw = json.load(open(METRICS))
    for metric in raw[2]["testRuns"][0]["metrics"]:
        metric["measurements"] = metric["measurements"][:13]
    path = tmp_path / "metrics.json"
    path.write_text(json.dumps(raw))
    with caplog.at_level("WARNING"):
        result = collect_round(str(path), cfg, simulator=False)
    journeys = {j.journey: j for j in result.journeys}
    short = next(j for j in journeys.values() if j.iterations == 13)
    assert all(len(m.samples) == 13 for m in short.metrics.values())
    assert all(j.iterations == 20 for j in journeys.values() if j is not short)
    assert "short-iterations" in result.badges
    schema = json.load(open(os.path.join(os.path.dirname(__file__), "..", "tracepulse", "schema", "round-record.schema.json")))
    assert "short-iterations" in schema["properties"]["badges"]["items"]["enum"]
    assert "kept 13 of 20 iterations" in caplog.text


def test_missing_measurement_count_is_an_error(cfg, tmp_path):
    with open(METRICS) as fh:
        raw = json.load(fh)
    raw[2]["testRuns"][0]["metrics"][0]["measurements"] = raw[2]["testRuns"][0]["metrics"][0]["measurements"][:5]
    path = tmp_path / "short.json"
    path.write_text(json.dumps(raw))
    with pytest.raises(CollectError, match="5 measurements"):
        collect_round(str(path), cfg, simulator=False, iterations=20)


def test_preflight_attachment_becomes_the_fingerprint():
    fp = parse_preflight(os.path.join(FIXTURES, "preflight.json"))
    assert fp == {"thermal_state": "nominal", "battery_level": 0.83, "network_state": "none"}
    refused = parse_preflight(os.path.join(FIXTURES, "preflight-refused.json"))
    assert refused["thermal_state"] == "serious" and refused["network_state"] == "wifi"


def test_perf_refused_failure_maps_to_a_refusal():
    failures = [{"testIdentifier": "TembraPerfTests/TunerPerfTests/testTunerJourney()",
                 "message": "PERF-REFUSED: thermal_state=serious limit=nominal"}]
    refusal = refusal_from_failures(failures)
    assert isinstance(refusal, Refusal) and refusal.check == "thermal_state" and "serious" in refusal.message
    assert refusal_from_failures([{"testIdentifier": "x", "message": "XCTAssertTrue failed - perf anchor 'tuner.meter' not found"}]) is None


def test_engine_health_json_yields_the_twenty_audio_series():
    series = engine_health(os.path.join(FIXTURES, "engine-health.json"))
    assert series == {"audio.callbacks": 1200.0, "audio.last_callback_us": 850.0, "audio.max_callback_us": 1900.0,
                      "audio.over_budget": 0.0, "audio.xruns": 0.0, "audio.realtime": 1.0,
                      "audio.avg_us": 410.0, "audio.starvation": 0.0, "audio.clips_active": 5.0,
                      "audio.input_overruns": 0.0, "audio.record_backlog": 512.0,
                      "audio.take_alignment_ms": 14.0, "audio.monitor_delay_ms": 9.0,
                      "audio.master_clips": 0.0, "audio.meter_frames_dropped": 1.0,
                      "audio.broken_output": 0.0, "audio.overload_notices": 1.0,
                      "audio.late_hits": 0.0, "audio.inexact_passages": 0.0, "audio.drum_voices": 24.0}



EFFECTS_SECTIONS = ["timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag",
                    "timeline.knobDrag", "timeline.curveGlide", "timeline.cardMove", "engine.settingApply"]
LOAD_SECTIONS = ["timeline.rackOpen", "timeline.curveDrag", "engine.settingApply"]


def _effects_entry(test, sections, seconds):
    metrics = [{"displayName": f"Duration ({name})", "identifier": f"com.apple.dt.XCTMetric_OSSignpost-{name}.duration",
                "unitOfMeasurement": "s", "measurements": [0.01] * 20} for name in sections]
    metrics.append({"displayName": "Clock Monotonic Time", "identifier": "com.apple.dt.XCTMetric_Clock.time.monotonic",
                    "unitOfMeasurement": "s", "measurements": [seconds] * 20})
    return {"testIdentifier": f"TembraPerfTests/EffectsPerfTests/{test}()", "testRuns": [{"device": {}, "metrics": metrics}]}


def test_the_effects_class_yields_the_journey_and_its_load_phase(cfg, tmp_path):
    # Feature 013 (contracts/perf-instrumentation.md "Journey `effects`"): one test class, a test per phase; the load
    # phase's test is recorded as `effects-load` and neither test's metrics overwrite the other's.
    assert journey_of_test("TembraPerfTests/EffectsPerfTests/testEffectsJourney()") == ("effects", None)
    assert journey_of_test("TembraPerfTests/EffectsPerfTests/testEffectsLoadJourney()") == ("effects-load", None)
    path = tmp_path / "e.json"
    path.write_text(json.dumps([_effects_entry("testEffectsLoadJourney", LOAD_SECTIONS, 61.0),
                                _effects_entry("testEffectsJourney", EFFECTS_SECTIONS, 150.0)]))
    result = collect_round(str(path), cfg, simulator=False)
    assert [j.journey for j in result.journeys] == ["effects", "effects-load"], "the journey first, then its phase"
    effects, load = result.journeys
    assert effects.metrics["journey.duration_ms"].summary["median"] == 150_000.0
    assert load.metrics["journey.duration_ms"].summary["median"] == 61_000.0
    assert {f"section.{s}.sum_ms" for s in EFFECTS_SECTIONS} <= set(effects.metrics)
    assert "section.timeline.cardMove.sum_ms" not in load.metrics


def test_an_effects_round_without_one_of_its_sections_is_refused(cfg, tmp_path):
    # A rack that never opened on the master, a card never moved, a curve that never glided or a setting that never
    # reached the engine fails the round; the load phase needs its drag and the setting's apply.
    path = tmp_path / "e.json"
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", [s for s in EFFECTS_SECTIONS if s != "timeline.masterRackOpen"], 150.0)]))
    with pytest.raises(CollectError, match="masterRackOpen"):
        collect_round(str(path), cfg, simulator=False)
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", EFFECTS_SECTIONS, 150.0),
                                _effects_entry("testEffectsLoadJourney", ["timeline.rackOpen", "engine.settingApply"], 61.0)]))
    with pytest.raises(CollectError, match="effects-load.*curveDrag"):
        collect_round(str(path), cfg, simulator=False)
    # The first phase alone is a round: a build that made no load project skips the second test.
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", EFFECTS_SECTIONS, 150.0)]))
    assert [j.journey for j in collect_round(str(path), cfg, simulator=False).journeys] == ["effects"]


def test_a_release_round_is_asked_for_no_section(cfg, tmp_path, caplog):
    # The Release configuration compiles the tracing facade out, and XCTest delivers no measurement of a signpost
    # that was never emitted: the journey's test passes and its round holds the duration alone. Neither the required
    # sections nor the early ones are missed.
    path = tmp_path / "e.json"
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", [], 97.0)]))
    with pytest.raises(CollectError, match="missing its sections"):
        collect_round(str(path), cfg, simulator=False)
    with caplog.at_level("WARNING"):
        result = collect_round(str(path), cfg, simulator=False, instrumented=False)
    assert [j.journey for j in result.journeys] == ["effects"]
    assert set(result.journeys[0].metrics) == {"journey.duration_ms"}
    assert not [r for r in caplog.records if "no measurement of" in r.getMessage()]


def test_an_effects_round_without_its_early_one_shot_sections_is_recorded_with_a_warning(cfg, tmp_path, caplog):
    """The iPhone 18 Pro simulator's two measured runs (2026-11-23): the app's signpost log held `timeline.rackOpen`
    and both `timeline.knobDrag` turns, the result bundle a measurement of neither, though of every section the
    journey emits again later. Such a round is recorded, and says what it lacks."""
    from tracepulse.collect_ios import _EXPECTED_SECTIONS, _REQUIRED_SECTIONS
    late = [s for s in EFFECTS_SECTIONS if s not in ("timeline.rackOpen", "timeline.knobDrag")]
    assert set(_REQUIRED_SECTIONS["effects"]) == {f"section.{s}.sum_ms" for s in late}
    assert set(_EXPECTED_SECTIONS["effects"]) == {"section.timeline.rackOpen.sum_ms", "section.timeline.knobDrag.sum_ms"}
    assert set(_REQUIRED_SECTIONS["effects-load"]) == {"section.timeline.curveDrag.sum_ms", "section.engine.settingApply.sum_ms"}
    path = tmp_path / "e.json"
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", late, 71.0),
                                _effects_entry("testEffectsLoadJourney", ["timeline.curveDrag", "engine.settingApply"], 45.0)]))
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        result = collect_round(str(path), cfg, simulator=True)
    assert [j.journey for j in result.journeys] == ["effects", "effects-load"]
    assert "section.timeline.knobDrag.sum_ms" not in result.journeys[0].metrics
    warnings = [r.getMessage() for r in caplog.records]
    assert any("effects:" in w and "rackOpen" in w and "knobDrag" in w for w in warnings)
    assert any("effects-load:" in w and "rackOpen" in w for w in warnings)
    # With all eight delivered nothing is said.
    caplog.clear()
    path.write_text(json.dumps([_effects_entry("testEffectsJourney", EFFECTS_SECTIONS, 71.0)]))
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        collect_round(str(path), cfg, simulator=True)
    assert not any("no measurement of" in r.getMessage() for r in caplog.records)

def test_phone_identifier_forms_and_a_frameless_animation_interval(cfg, caplog):
    """The first iPhone 14 round (iOS 27.0.1, Xcode 27.1): memory and CPU carry the bundle id
    (`XCTMetric_Memory-com.tembraaudio<TEAM_ID>.physical_peak`), `physical_absolute` and
    `cycles` are skipped, and the tempo change's animation interval held no frame in any
    iteration, so the hitch columns are dropped instead of publishing a 60 fps deficit."""
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        result = collect_round(os.path.join(FIXTURES, "xcresult-metrics-iphone14.json"), cfg, simulator=False)
    journeys = {j.journey: j.metrics for j in result.journeys}
    tuner, metronome = journeys["tuner"], journeys["metronome"]
    assert 120_000 < tuner["memory.peak_kb"].summary["median"] < 140_000
    assert 110_000 < tuner["memory.end_kb"].summary["median"] < 140_000
    assert 2_000 < tuner["cpu.time_ms"].summary["median"] < 4_000 and "cpu.instructions_k" in tuner
    assert not any(k.startswith("frames.") for k in metronome), "no frames in the interval, no frames family"
    assert "frames._count" not in metronome
    assert 0.1 < metronome["section.metronome.tempoChange.sum_ms"].summary["median"] < 0.2
    assert any("contained no frames" in r.message for r in caplog.records)


def _windowing_entry(sections):
    metrics = [{"displayName": f"Duration ({name})", "identifier": f"com.apple.dt.XCTMetric_OSSignpost-{name}.duration",
                "unitOfMeasurement": "s", "measurements": [0.01] * 20} for name in sections]
    metrics.append({"displayName": "Clock Monotonic Time", "identifier": "com.apple.dt.XCTMetric_Clock.time.monotonic",
                    "unitOfMeasurement": "s", "measurements": [40.0] * 20})
    return {"testIdentifier": "TembraPerfTests/WindowingPerfTests/testWindowingJourney()", "testRuns": [{"device": {}, "metrics": metrics}]}


def test_a_windowing_round_without_its_three_sections_is_refused(cfg, tmp_path):
    # As on Android (feature 011, T129): a window change, the right-click menu or a destination chord that left no
    # section fails the round; the iPhone 14 trial's journey once tapped navigation items and recorded no chord.
    path = tmp_path / "w.json"
    path.write_text(json.dumps([_windowing_entry(["shell.windowRelayout", "timeline.contextMenu"])]))
    with pytest.raises(CollectError, match="shortcutNavigate"):
        collect_round(str(path), cfg, simulator=False)
    path.write_text(json.dumps([_windowing_entry(["shell.windowRelayout", "shell.shortcutNavigate", "timeline.contextMenu"])]))
    windowing = collect_round(str(path), cfg, simulator=False).journeys[0]
    assert {"section.shell.windowRelayout.sum_ms", "section.shell.shortcutNavigate.sum_ms",
            "section.timeline.contextMenu.sum_ms"} <= set(windowing.metrics)


def test_an_iphone_windowing_round_needs_no_menu_section(cfg, tmp_path):
    # An iPhone has no pointer to right-click with (XCUITest: "Pointer events are not supported for this device"), so its
    # windowing round records the window change and the chords only.
    path = tmp_path / "w.json"
    path.write_text(json.dumps([_windowing_entry(["shell.windowRelayout", "shell.shortcutNavigate"])]))
    windowing = collect_round(str(path), cfg, simulator=False, pointer=False).journeys[0]
    assert "section.shell.shortcutNavigate.sum_ms" in windowing.metrics
    path.write_text(json.dumps([_windowing_entry(["shell.windowRelayout"])]))
    with pytest.raises(CollectError, match="shortcutNavigate"):
        collect_round(str(path), cfg, simulator=False, pointer=False)


def test_a_physical_iphone_windowing_round_needs_the_relayout_section_only(cfg, tmp_path):
    # A physical iPhone takes neither a synthesized pointer nor synthesized ⌘ keys (the iPhone 14 trial, 2026-11-04: ⌘2
    # was typed and nothing opened; the iPhone simulator opens the Tuner): its round records the window change only.
    path = tmp_path / "w.json"
    path.write_text(json.dumps([_windowing_entry(["shell.windowRelayout"])]))
    windowing = collect_round(str(path), cfg, simulator=False, pointer=False, keyboard=False).journeys[0]
    assert "section.shell.windowRelayout.sum_ms" in windowing.metrics
    path.write_text(json.dumps([_windowing_entry(["timeline.contextMenu"])]))
    with pytest.raises(CollectError, match="windowRelayout"):
        collect_round(str(path), cfg, simulator=False, pointer=False, keyboard=False)


PADS_FIXTURE = os.path.join(os.path.dirname(__file__), "fixtures", "pads-xcresult-metrics.json")
PADS_SECTIONS = ["pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.kitChange",
                 "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound"]


def _pads_entries(drop=(), only=None):
    with open(PADS_FIXTURE) as fh:
        entries = json.load(fh)
    if only is not None:
        entries = [e for e in entries if any(e["testIdentifier"].endswith(f"/{t}()") for t in only)]
    for e in entries:
        for run in e["testRuns"]:
            run["metrics"] = [m for m in run["metrics"] if not any(f"-{d}." in m["identifier"] for d in drop)]
    return entries


def test_the_pads_class_yields_the_journey_and_its_load_phase(cfg, tmp_path, caplog):
    # Feature 014 (contracts/perf-instrumentation.md "Journey `pads`"): one test class, a test per phase; the load
    # phase's test is recorded as `pads-load`. The fixture is the iPad's round, whose grid-form run changes the form.
    assert journey_of_test("TembraPerfTests/PadsPerfTests/testPads()") == ("pads", None)
    assert journey_of_test("TembraPerfTests/PadsPerfTests/testPadsLoad()") == ("pads-load", None)
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        result = collect_round(PADS_FIXTURE, cfg, simulator=True)
    assert [j.journey for j in result.journeys] == ["pads", "pads-load"], "the journey first, then its phase"
    pads, load = result.journeys
    assert pads.metrics["journey.duration_ms"].summary["median"] == 140_000.0
    assert load.metrics["journey.duration_ms"].summary["median"] == 48_000.0
    assert {f"section.{s}.sum_ms" for s in PADS_SECTIONS + ["pads.formChange"]} <= set(pads.metrics)
    assert {"section.pads.stepPaint.sum_ms", "section.pads.stepFrame.sum_ms"} <= set(load.metrics)
    assert not any("no measurement of" in r.getMessage() for r in caplog.records)


# The pads journey's sections whose intervals all fall in its first minute (the closed hat's pad, its painted row, the
# edits while the pattern plays), of which XCTest delivered no measurement on the iPhone 14 (round 20261215T211407Z).
PADS_EARLY = ["pads.stepPaint", "engine.padToSound", "engine.editToSound"]


def test_a_pads_round_needs_its_sections_and_expects_the_form_change(cfg, tmp_path, caplog):
    from tracepulse.collect_ios import _EXPECTED_SECTIONS, _REQUIRED_SECTIONS
    assert set(_REQUIRED_SECTIONS["pads"]) == {f"section.{s}.sum_ms" for s in PADS_SECTIONS if s not in PADS_EARLY}
    assert set(_REQUIRED_SECTIONS["pads-load"]) == {"section.pads.stepPaint.sum_ms", "section.pads.stepFrame.sum_ms"}
    assert set(_EXPECTED_SECTIONS["pads"]) == {f"section.{s}.sum_ms" for s in ["pads.formChange"] + PADS_EARLY}
    path = tmp_path / "p.json"
    # A kit that never changed fails the round; so does a load phase that painted nothing.
    path.write_text(json.dumps(_pads_entries(drop=("pads.kitChange",), only=("testPads",))))
    with pytest.raises(CollectError, match="kitChange"):
        collect_round(str(path), cfg, simulator=False)
    path.write_text(json.dumps(_pads_entries(drop=("pads.stepPaint",))))
    with pytest.raises(CollectError, match="pads-load.*stepPaint"):
        collect_round(str(path), cfg, simulator=False)
    # A phone shows the focus form alone: no form change, which is reported and does not fail the round.
    path.write_text(json.dumps(_pads_entries(drop=("pads.formChange",))))
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        result = collect_round(str(path), cfg, simulator=False)
    assert [j.journey for j in result.journeys] == ["pads", "pads-load"]
    assert any("pads:" in r.getMessage() and "formChange" in r.getMessage() for r in caplog.records)


def test_a_phone_pads_round_without_its_early_sections_is_recorded_with_a_warning(cfg, tmp_path, caplog):
    """Round 20261215T211407Z on the iPhone 14: XCTest delivered seven of the twelve sections `testPads` declares, every
    one of them emitted again after the pass's first minute, and none of the four whose intervals all fall in it (one
    measured pass on a build without Compose's frame signposts gained two of them back). The load phase still measures
    the painted row. Such a round is recorded and says what it lacks; Android requires all eight."""
    path = tmp_path / "p.json"
    entries = _pads_entries(drop=PADS_EARLY + ["pads.formChange"], only=("testPads",))
    entries += _pads_entries(only=("testPadsLoad",))
    path.write_text(json.dumps(entries))
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        result = collect_round(str(path), cfg, simulator=False)
    assert [j.journey for j in result.journeys] == ["pads", "pads-load"]
    pads, load = result.journeys
    assert not {f"section.{s}.sum_ms" for s in PADS_EARLY} & set(pads.metrics)
    assert "section.pads.stepPaint.sum_ms" in load.metrics
    warning = next(r.getMessage() for r in caplog.records if r.getMessage().startswith("pads:"))
    assert all(s.split(".")[1] in warning for s in PADS_EARLY + ["pads.formChange"])
    # With every section delivered nothing is said.
    caplog.clear()
    path.write_text(json.dumps(_pads_entries()))
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        collect_round(str(path), cfg, simulator=False)
    assert not any("no measurement of" in r.getMessage() for r in caplog.records)


def _part(entries, start, stop):
    """The entries as a part of a journey measured in parts gives them: iterations `start` to `stop` of each metric."""
    part = json.loads(json.dumps(entries))
    for e in part:
        for run in e["testRuns"]:
            for m in run["metrics"]:
                m["measurements"] = m["measurements"][start:stop]
    return part


def test_a_journey_measured_in_parts_is_joined_into_one_test_of_all_its_iterations(cfg, tmp_path):
    """A journey that cannot end its iterations inside a test's hour runs them in parts, one invocation after another
    (`orchestrate_ios.JOURNEY_PARTS`); the parts' measurements are joined in order, test by test, as one test of
    them all would have given them."""
    from tracepulse.collect_ios import join_parts
    whole = _pads_entries(only=("testPads",))
    for i, m in enumerate(whole[0]["testRuns"][0]["metrics"]):
        m["measurements"] = [float(i * 100 + n) for n in range(20)]
    joined = join_parts([_part(whole, 0, 10), _part(whole, 10, 20)])
    assert joined == whole
    path = tmp_path / "p.json"
    path.write_text(json.dumps(joined))
    pads = collect_round(str(path), cfg, simulator=True).journeys[0]
    assert pads.iterations == 20 and len(pads.metrics["journey.duration_ms"].samples) == 20


def test_a_metric_one_part_lacks_is_left_out_of_the_joined_test(cfg, tmp_path, caplog):
    """Each part is a test of its own, and XCTest keeps in each the signposts of its first iteration: a section one part
    delivered and the other did not is left out with a warning (a required one then fails the round), and a part
    XCTest shortened by an iteration shortens every metric alike."""
    from tracepulse.collect_ios import join_parts
    whole = _pads_entries(only=("testPads",))
    first = _part(whole, 0, 10)
    second = _part(whole, 10, 19)
    second[0]["testRuns"][0]["metrics"] = [m for m in second[0]["testRuns"][0]["metrics"]
                                           if "-engine.editToSound." not in m["identifier"]]
    with caplog.at_level("WARNING", logger="tracepulse.collect_ios"):
        joined = join_parts([first, second])
    assert any("editToSound" in r.getMessage() and "testPads" in r.getMessage() for r in caplog.records)
    metrics = joined[0]["testRuns"][0]["metrics"]
    assert not any("-engine.editToSound." in m["identifier"] for m in metrics)
    assert {len(m["measurements"]) for m in metrics} == {19}
    path = tmp_path / "p.json"
    path.write_text(json.dumps(joined))
    result = collect_round(str(path), cfg, simulator=True)
    assert result.journeys[0].iterations == 19 and "short-iterations" in result.badges
    second[0]["testRuns"][0]["metrics"] = [m for m in second[0]["testRuns"][0]["metrics"]
                                           if "-pads.kitChange." not in m["identifier"]]
    path.write_text(json.dumps(join_parts([first, second])))
    with pytest.raises(CollectError, match="kitChange"):
        collect_round(str(path), cfg, simulator=True)


def test_a_test_some_part_did_not_measure_is_a_failed_collection():
    from tracepulse.collect_ios import join_parts
    whole = _pads_entries(only=("testPads",))
    with pytest.raises(CollectError, match="testPads.*1 of 2 parts"):
        join_parts([_part(whole, 0, 10), []])
