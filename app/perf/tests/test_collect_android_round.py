"""The Android collector turns Macrobenchmark 1.5.0 `benchmarkData.json` files into
journey results keyed by the catalogue (contracts/metric-catalogue.md): one journey
per benchmark class, 20 samples per metric, sections by name, and the `noisy` /
`thermal` badges from the JSON's own statistics."""

import json
import os

import pytest

from tracepulse.collect_android import CollectError, collect_round, journey_of, map_benchmark
from tracepulse.config import DEFAULT_CONFIG_PATH, load_config

FIXTURE = os.path.join(os.path.dirname(__file__), "fixtures", "benchmarkData-1.5.json")


@pytest.fixture
def cfg():
    return load_config(DEFAULT_CONFIG_PATH)


def test_journey_of_benchmark_class():
    assert journey_of("audio.tembra.perf.StartupBenchmark") == "startup"
    assert journey_of("audio.tembra.perf.TunerJourneyBenchmark") == "tuner"
    assert journey_of("audio.tembra.perf.MetronomeJourneyBenchmark") == "metronome"
    assert journey_of("audio.tembra.perf.TimelineJourneyBenchmark") == "timeline"
    assert journey_of("audio.tembra.perf.StressJourneyBenchmark") == "stress"
    assert journey_of("audio.tembra.perf.MixerJourneyBenchmark") == "mixer"
    assert journey_of("audio.tembra.perf.WindowingJourneyBenchmark") == "windowing"
    assert journey_of("audio.tembra.perf.EffectsJourneyBenchmark") == "effects"
    assert journey_of("audio.tembra.perf.PadsJourneyBenchmark") == "pads"
    with pytest.raises(CollectError):
        journey_of("audio.tembra.perf.ScrollBenchmark")


EFFECTS_SECTIONS = ("timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag",
                    "timeline.knobDrag", "timeline.curveGlide", "timeline.cardMove", "engine.settingApply")
LOAD_SECTIONS = ("timeline.rackOpen", "timeline.curveDrag", "engine.settingApply")


def _effects_benchmark(method, trace_section, sections):
    """One test of `EffectsJourneyBenchmark` in the fixture's shape: the metronome's frames and memory, the journey's
    own trace section and the sections the phase asks Macrobenchmark for."""
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    source = next(b for b in raw["benchmarks"] if b["className"].endswith(".MetronomeJourneyBenchmark"))
    sample = source["metrics"]["journey.metronomeSumMs"]
    metrics = {key: value for key, value in source["metrics"].items() if key.startswith("memory") or key == "frameCount"}
    metrics[f"{trace_section}SumMs"] = sample
    metrics[f"{trace_section}Count"] = source["metrics"]["journey.metronomeCount"]
    for name in sections:
        metrics[f"{name}SumMs"] = sample
        metrics[f"{name}Count"] = source["metrics"]["journey.metronomeCount"]
    return dict(source, name=method, className="audio.tembra.perf.EffectsJourneyBenchmark", metrics=metrics)


def _effects_file(tmp_path, benchmarks, name="effects-benchmarkData.json"):
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    raw["benchmarks"] = benchmarks
    path = tmp_path / name
    path.write_text(json.dumps(raw))
    return str(path)


def test_the_effects_class_yields_the_journey_and_its_load_phase(cfg, tmp_path):
    # Feature 013 (contracts/perf-instrumentation.md "Journey `effects`"): one class, a test per phase; the load
    # phase's test is recorded as `effects-load`, and each test's own trace section is its duration, not a section.
    path = _effects_file(tmp_path, [_effects_benchmark("effectsJourney", "journey.effects", EFFECTS_SECTIONS),
                                    _effects_benchmark("effectsLoadJourney", "journey.effectsLoad", LOAD_SECTIONS)])
    journeys = {j.journey: j for j in collect_round([path], cfg).journeys}
    assert set(journeys) == {"effects", "effects-load"}
    for name, sections in (("effects", EFFECTS_SECTIONS), ("effects-load", LOAD_SECTIONS)):
        metrics = journeys[name].metrics
        assert journeys[name].iterations == 20
        assert {"frames.p50_ms", "frames.p90_ms", "frames.p99_ms", "frames.overrun_p90_ms", "memory.peak_kb",
                "memory.end_kb", "journey.duration_ms"} <= set(metrics), name
        assert {f"section.{s}.sum_ms" for s in sections} <= set(metrics), name
        assert not any(key.startswith("section.journey.") for key in metrics), "the journey's own section is its duration"


def test_an_effects_round_needs_its_eight_sections_and_its_load_phase_three(cfg, tmp_path):
    from tracepulse.collect_android import _REQUIRED
    assert {f"section.{s}.sum_ms" for s in EFFECTS_SECTIONS} <= set(_REQUIRED["effects"])
    assert {f"section.{s}.sum_ms" for s in LOAD_SECTIONS} <= set(_REQUIRED["effects-load"])
    assert "section.timeline.cardMove.sum_ms" not in _REQUIRED["effects-load"]
    # A first phase measured without the glide's section (a driver that never tapped a chip) fails the collection.
    partial = _effects_file(tmp_path, [_effects_benchmark("effectsJourney", "journey.effects",
                                                          [s for s in EFFECTS_SECTIONS if s != "timeline.curveGlide"])])
    with pytest.raises(CollectError, match="section.timeline.curveGlide.sum_ms"):
        collect_round([partial], cfg)
    # The first phase alone is a round of its own: a release baseline builds no load project and skips the phase.
    alone = _effects_file(tmp_path, [_effects_benchmark("effectsJourney", "journey.effects", EFFECTS_SECTIONS)], name="alone-benchmarkData.json")
    assert [j.journey for j in collect_round([alone], cfg).journeys] == ["effects"]


PADS_FIXTURE = os.path.join(os.path.dirname(__file__), "fixtures", "pads-benchmarkData.json")
PADS_SECTIONS = ("pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.kitChange",
                 "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound")
PADS_LOAD_SECTIONS = ("pads.stepPaint", "pads.stepFrame")


def _pads_file(tmp_path, keep):
    """The pads fixture with only the benchmarks `keep` names, each stripped of what `keep` maps it to drop."""
    with open(PADS_FIXTURE) as fh:
        raw = json.load(fh)
    benchmarks = []
    for benchmark in raw["benchmarks"]:
        if benchmark["name"] not in keep:
            continue
        drop = keep[benchmark["name"]]
        benchmark["metrics"] = {k: v for k, v in benchmark["metrics"].items() if not any(k.startswith(d) for d in drop)}
        benchmarks.append(benchmark)
    raw["benchmarks"] = benchmarks
    path = tmp_path / "pads-benchmarkData.json"
    path.write_text(json.dumps(raw))
    return str(path)


def test_the_pads_class_yields_the_journey_and_its_load_phase(cfg, tmp_path, caplog):
    # Feature 014 (contracts/perf-instrumentation.md "Journey `pads`"): one class, a test per phase; the load phase is
    # recorded as `pads-load`. The fixture is a phone's round: the focus form alone, so no form change, which is
    # reported and does not fail the round.
    with caplog.at_level("WARNING", logger="tracepulse.collect_android"):
        journeys = {j.journey: j for j in collect_round([PADS_FIXTURE], cfg).journeys}
    assert list(journeys) == ["pads", "pads-load"]
    for name, sections in (("pads", PADS_SECTIONS), ("pads-load", PADS_LOAD_SECTIONS)):
        metrics = journeys[name].metrics
        assert journeys[name].iterations == 20
        assert {"frames.p50_ms", "frames.p99_ms", "memory.peak_kb", "journey.duration_ms"} <= set(metrics), name
        assert {f"section.{s}.sum_ms" for s in sections} <= set(metrics), name
        assert not any(key.startswith("section.journey.") for key in metrics), "the journey's own section is its duration"
    assert "section.pads.formChange.sum_ms" not in journeys["pads"].metrics
    warnings = [r.getMessage() for r in caplog.records]
    assert any("pads:" in w and "pads.formChange" in w for w in warnings)
    assert not any("pads-load:" in w for w in warnings), "the load phase expects no form change"


def test_a_pads_round_needs_its_eight_sections_and_its_load_phase_two(cfg, tmp_path):
    from tracepulse.collect_android import _EXPECTED, _REQUIRED
    assert {f"section.{s}.sum_ms" for s in PADS_SECTIONS} <= set(_REQUIRED["pads"])
    assert {f"section.{s}.sum_ms" for s in PADS_LOAD_SECTIONS} <= set(_REQUIRED["pads-load"])
    assert "section.pads.open.sum_ms" not in _REQUIRED["pads-load"]
    assert _EXPECTED == {"pads": ("section.pads.formChange.sum_ms",)}
    assert not set(_EXPECTED["pads"]) & set(_REQUIRED["pads"])
    # A journey whose pad tap never reached the engine fails the collection; so does a load phase that painted nothing.
    with pytest.raises(CollectError, match="section.engine.padToSound.sum_ms"):
        collect_round([_pads_file(tmp_path, {"padsJourney": ("engine.padToSound",)})], cfg)
    with pytest.raises(CollectError, match="pads-load.*section.pads.stepPaint.sum_ms"):
        collect_round([_pads_file(tmp_path, {"padsJourney": (), "padsLoadJourney": ("pads.stepPaint",)})], cfg)
    # The first phase alone is a round of its own.
    assert [j.journey for j in collect_round([_pads_file(tmp_path, {"padsJourney": ()})], cfg).journeys] == ["pads"]


def test_a_windowing_round_needs_its_three_sections():
    # Feature 011 (contracts/perf-instrumentation.md): the trial round fails when a section is absent from the trace.
    from tracepulse.collect_android import _REQUIRED
    for key in ("section.shell.windowRelayout.sum_ms", "section.shell.shortcutNavigate.sum_ms",
                "section.timeline.contextMenu.sum_ms"):
        assert key in _REQUIRED["windowing"]


def test_collect_round_yields_one_journey_per_class_with_twenty_samples(cfg):
    result = collect_round([FIXTURE], cfg)
    journeys = {j.journey: j for j in result.journeys}
    assert set(journeys) == {"startup", "tuner", "metronome", "stress"}
    for j in result.journeys:
        assert j.iterations == 20
        for key, m in j.metrics.items():
            assert len(m.samples) == 20, (j.journey, key)
            assert m.source == "macrobenchmark"
    startup = journeys["startup"].metrics
    assert set(startup) == {"startup.ttid_ms", "startup.ttfd_ms"}
    assert startup["startup.ttid_ms"].unit == "ms"
    assert startup["startup.ttid_ms"].summary["median"] == pytest.approx(
        sorted(startup["startup.ttid_ms"].samples)[9:11][0] * 0.5 + sorted(startup["startup.ttid_ms"].samples)[9:11][1] * 0.5)


def test_frames_memory_journey_and_sections_map_to_catalogue_keys(cfg):
    result = collect_round([FIXTURE], cfg)
    tuner = {j.journey: j for j in result.journeys}["tuner"].metrics
    assert set(tuner) == {
        "frames.p50_ms", "frames.p90_ms", "frames.p99_ms", "frames.overrun_p90_ms",
        "memory.peak_kb", "memory.end_kb", "journey.duration_ms",
        "section.tuner.modeSwitch.sum_ms", "section.tuner.modeSwitch.count",
        "section.tuner.load.sum_ms", "section.tuner.load.count",
    }
    assert tuner["memory.peak_kb"].unit == "kB" and tuner["frames.overrun_p90_ms"].unit == "ms"
    assert tuner["section.tuner.modeSwitch.count"].unit == "count"
    assert tuner["section.tuner.modeSwitch.count"].samples == [1.0] * 20
    # per-iteration percentiles of each iteration's own frames, not the pooled P-values
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    frames = next(b for b in raw["benchmarks"] if b["name"] == "tunerJourney")["sampledMetrics"]["frameDurationCpuMs"]
    first = sorted(frames["runs"][0])
    assert tuner["frames.p50_ms"].samples[0] == pytest.approx(first[29] + (first[30] - first[29]) * 0.5)
    assert tuner["frames.p99_ms"].samples[0] >= tuner["frames.p90_ms"].samples[0] >= tuner["frames.p50_ms"].samples[0]
    metronome = {j.journey: j for j in result.journeys}["metronome"].metrics
    assert metronome["section.metronome.tempoChange.count"].samples == [10.0] * 20
    assert "journey.duration_ms" in metronome


def test_unknown_single_metric_keys_are_reported_not_silently_dropped(cfg, caplog):
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    ttid = raw["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
    raw["benchmarks"][0]["metrics"]["somethingNewMs"] = ttid
    raw["benchmarks"][0]["metrics"]["frameCount"] = ttid  # advisory: read by the quality checks, never a series
    with caplog.at_level("WARNING", logger="tracepulse.collect_android"):
        mapped = map_benchmark(_benchmark(raw["benchmarks"][0]), cfg)
    assert "startup.ttid_ms" in mapped.metrics and "somethingNewMs" not in mapped.metrics
    assert "frameCount" not in mapped.metrics
    assert any("somethingNewMs" in r.message for r in caplog.records)
    assert not any("frameCount" in r.message for r in caplog.records), "an advisory key is not noise in the session log"


def test_noisy_badge_above_cov_max_with_raw_key_overrides(cfg, tmp_path):
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    # ttfd is honestly noisy (fixture cov ~0.2) but carries an override of 0.45 in tracepulse.yml: clean
    clean = collect_round([FIXTURE], cfg)
    assert clean.badges == [] and clean.thermal_seconds == 0.0
    raw["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]["coefficientOfVariation"] = 0.2
    noisy_path = tmp_path / "noisy-benchmarkData.json"
    noisy_path.write_text(json.dumps(raw))
    noisy = collect_round([str(noisy_path)], cfg)
    assert noisy.badges == ["noisy"]


def test_thermal_badge_from_throttle_sleep(cfg, tmp_path):
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    raw["benchmarks"][2]["thermalThrottleSleepSeconds"] = 3.5
    path = tmp_path / "thermal-benchmarkData.json"
    path.write_text(json.dumps(raw))
    result = collect_round([str(path)], cfg)
    assert result.badges == ["thermal"] and result.thermal_seconds == 3.5


def test_missing_required_family_is_an_error(cfg, tmp_path):
    with open(FIXTURE) as fh:
        raw = json.load(fh)
    del raw["benchmarks"][1]["metrics"]["memoryRssAnonMaxKb"]
    path = tmp_path / "partial-benchmarkData.json"
    path.write_text(json.dumps(raw))
    with pytest.raises(CollectError, match="memory.peak_kb"):
        collect_round([str(path)], cfg)


def _benchmark(raw_benchmark):
    from tracepulse.collect_android import _parse_benchmark
    return _parse_benchmark(raw_benchmark)
