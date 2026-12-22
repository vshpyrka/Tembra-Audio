"""The metric catalogue (contracts/metric-catalogue.md) is code: every key exists
per platform with unit, source, direction, comparability, a default gate limit and
a screening gate; tracepulse.yml may override limits and disable keys, never add one.
"""

import pytest

from pathlib import Path

from tracepulse.catalogue import (
    CATALOGUE, SECTION_FAMILIES, CatalogueError, Metric, apply_overrides, keys_for, lookup, metrics_for,
)

ENGINE_CATALOGUE = Path(__file__).resolve().parents[2] / "shared" / "engine" / "perf-catalogue.txt"


ANDROID_KEYS = {
    "startup.ttid_ms", "startup.ttfd_ms",
    "frames.p50_ms", "frames.p90_ms", "frames.p99_ms", "frames.overrun_p90_ms",
    "memory.peak_kb", "memory.end_kb",
    "journey.duration_ms",
    "app.size_bytes",
    "audio.callbacks", "audio.last_callback_us", "audio.max_callback_us",
    "audio.over_budget", "audio.xruns", "audio.realtime",
    "audio.avg_us", "audio.starvation", "audio.clips_active",
    "audio.input_overruns", "audio.record_backlog", "audio.take_alignment_ms", "audio.monitor_delay_ms",
    "audio.master_clips", "audio.meter_frames_dropped",
    "audio.broken_output", "audio.overload_notices",
    "audio.late_hits", "audio.inexact_passages", "audio.drum_voices",
}

IOS_KEYS = {
    "startup.ttid_ms", "startup.ttfd_ms",
    "frames.hitch_ratio_ms_per_s", "frames.hitch_count", "frames.fps_deficit",
    "memory.peak_kb", "memory.end_kb",
    "cpu.time_ms", "cpu.instructions_k",
    "journey.duration_ms",
    "app.size_bytes", "app.size_uncompressed_bytes",
    "audio.callbacks", "audio.last_callback_us", "audio.max_callback_us",
    "audio.over_budget", "audio.xruns", "audio.realtime",
    "audio.avg_us", "audio.starvation", "audio.clips_active",
    "audio.input_overruns", "audio.record_backlog", "audio.take_alignment_ms", "audio.monitor_delay_ms",
    "audio.master_clips", "audio.meter_frames_dropped",
    "audio.broken_output", "audio.overload_notices",
    "audio.late_hits", "audio.inexact_passages", "audio.drum_voices",
    "audio.ioproc_p99_us",
}


def test_every_contract_key_exists_per_platform():
    assert set(keys_for("android")) == ANDROID_KEYS
    assert set(keys_for("ios")) == IOS_KEYS


def test_every_entry_is_fully_described():
    for (platform, key), metric in CATALOGUE.items():
        assert isinstance(metric, Metric)
        assert metric.platform == platform and metric.key == key
        assert metric.unit, key
        assert metric.source, key
        assert metric.family in {"startup", "frames", "memory", "cpu", "journey", "section", "app", "audio"}, key
        assert metric.higher_is_worse is True, key
        assert isinstance(metric.comparable, bool), key
        # exactly one gate limit kind and, unless single-valued, exactly one screening gate kind
        assert (metric.gate_limit_pct is None) != (metric.gate_limit_abs is None), key
        if metric.single_valued:
            assert metric.screening_pct is None and metric.screening_abs is None, key
        else:
            assert (metric.screening_pct is None) != (metric.screening_abs is None), key


def test_contract_values_spot_checks():
    ttid = lookup("android", "startup.ttid_ms")
    assert ttid.unit == "ms" and ttid.gate_limit_pct == 15 and ttid.screening_pct == 3
    assert ttid.source.startswith("macrobenchmark") and ttid.comparable is False
    assert lookup("ios", "startup.ttid_ms").source.startswith("xcresult")
    assert lookup("android", "frames.overrun_p90_ms").gate_limit_abs == 2.0
    assert lookup("android", "frames.overrun_p90_ms").screening_abs == 2.0
    hitch = lookup("ios", "frames.hitch_ratio_ms_per_s")
    assert hitch.gate_limit_abs == 5 and hitch.screening_abs == 2 and hitch.unit == "ms/s"
    assert lookup("ios", "frames.fps_deficit").gate_limit_abs == 5
    assert lookup("ios", "memory.end_kb").screening_pct == 5
    assert lookup("ios", "cpu.time_ms").gate_limit_pct == 20
    size = lookup("android", "app.size_bytes")
    assert size.single_valued and size.gate_limit_pct == 2 and size.unit == "bytes"
    assert lookup("ios", "app.size_uncompressed_bytes").gate_limit_pct == 2
    assert lookup("android", "audio.xruns").comparable is True
    assert lookup("android", "audio.xruns").gate_limit_pct == 50
    assert lookup("ios", "audio.ioproc_p99_us").comparable is False
    assert lookup("ios", "audio.realtime").gate_limit_abs == 0.5  # any 0/1 flip flags


def test_section_keys_resolve_by_pattern_on_both_platforms():
    for platform in ("android", "ios"):
        s = lookup(platform, "section.tuner.modeSwitch.sum_ms")
        assert s.family == "section" and s.unit == "ms" and s.comparable is True
        assert s.gate_limit_pct == 20 and s.screening_pct == 5
        c = lookup(platform, "section.tuner.modeSwitch.count")
        assert c.unit == "count" and c.screening_pct == 10 and c.comparable is True
    with pytest.raises(CatalogueError):
        lookup("android", "section.tuner.modeSwitch.p99_ms")


def test_shell_family_sections_resolve_and_unknown_families_raise():
    # Feature 011 (contracts/perf-instrumentation.md): window changes and shortcut navigation are the shell family.
    assert "shell" in SECTION_FAMILIES
    for platform in ("android", "ios"):
        for name in ("shell.windowRelayout", "shell.shortcutNavigate", "timeline.contextMenu"):
            s = lookup(platform, f"section.{name}.sum_ms")
            assert s.family == "section" and s.unit == "ms" and s.comparable is True, name
    with pytest.raises(CatalogueError, match="section family"):
        lookup("android", "section.madeUp.windowRelayout.sum_ms")


def test_section_families_match_the_engine_catalogue():
    families = set()
    for line in ENGINE_CATALOGUE.read_text().splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        _, family, signpost = line.split()
        if family != "counter":
            families.add(family)
            assert signpost.split(".")[0] == family, signpost
    assert families == set(SECTION_FAMILIES)


def test_unknown_key_or_platform_raises():
    with pytest.raises(CatalogueError):
        lookup("android", "cpu.time_ms")
    with pytest.raises(CatalogueError):
        lookup("macos", "startup.ttid_ms")


def test_overrides_change_limits_and_disable_but_never_add():
    table = apply_overrides(limits_pct={"startup.ttid_ms": 1}, disabled=["memory.end_kb"])
    assert table[("android", "startup.ttid_ms")].gate_limit_pct == 1
    assert table[("ios", "startup.ttid_ms")].gate_limit_pct == 1
    assert table[("android", "memory.end_kb")].enabled is False
    assert table[("ios", "memory.end_kb")].enabled is False
    assert CATALOGUE[("android", "startup.ttid_ms")].gate_limit_pct == 15, "the base table is immutable"
    with pytest.raises(CatalogueError, match="not in the catalogue"):
        apply_overrides(limits_pct={"startup.made_up_ms": 1})
    with pytest.raises(CatalogueError, match="not in the catalogue"):
        apply_overrides(disabled=["frames.made_up"])


def test_metrics_for_platform_respects_disabled():
    table = apply_overrides(disabled=["cpu.instructions_k"])
    keys = {m.key for m in metrics_for("ios", table)}
    assert "cpu.instructions_k" not in keys and "cpu.time_ms" in keys


def test_recording_counters_gates_and_journeys():
    """Feature 010: input overruns flag any increase, the backlog has a 2048-frame floor, the rest a 2 ms floor."""
    for platform in ("android", "ios"):
        overruns = CATALOGUE[(platform, "audio.input_overruns")]
        assert overruns.gate_limit_abs == 1.0 and overruns.screening_abs == 1.0 and "stress" in overruns.journeys
        backlog = CATALOGUE[(platform, "audio.record_backlog")]
        assert backlog.gate_limit_pct == 50 and backlog.floor_abs == 2048.0 and backlog.unit == "frames"
        for key in ("audio.take_alignment_ms", "audio.monitor_delay_ms"):
            metric = CATALOGUE[(platform, key)]
            assert metric.gate_limit_pct == 20 and metric.floor_abs == 2.0 and metric.unit == "ms"
    assert "recording" in CATALOGUE[("android", "frames.p50_ms")].journeys
    assert "recording" in CATALOGUE[("ios", "journey.duration_ms")].journeys


def test_mixer_counters_gates_and_journeys():
    """Feature 012: master clips flag any increase; dropped meter frames have a 20 % gate over a floor of 2; the mixer journey is measured."""
    for platform in ("android", "ios"):
        clips = CATALOGUE[(platform, "audio.master_clips")]
        assert clips.gate_limit_abs == 1.0 and clips.screening_abs == 1.0 and "stress" in clips.journeys
        dropped = CATALOGUE[(platform, "audio.meter_frames_dropped")]
        assert dropped.gate_limit_pct == 20 and dropped.floor_abs == 2.0 and dropped.unit == "count"
    assert "mixer" in CATALOGUE[("android", "frames.p50_ms")].journeys
    assert "mixer" in CATALOGUE[("ios", "journey.duration_ms")].journeys


def test_effects_counters_gates_and_journeys():
    """Feature 013 (contracts/perf-instrumentation.md): broken output flags any value above zero; overload notices are
    informational and flag any increase; the audio counters belong to both phases of the effects journey and to stress."""
    from tracepulse.catalogue import AUDIO_JOURNEYS, JOURNEY_PHASES, JOURNEYS_MEASURED, with_phases
    from tracepulse.gate import decide
    assert AUDIO_JOURNEYS[:3] == ("stress", "effects", "effects-load")
    for platform in ("android", "ios"):
        broken = CATALOGUE[(platform, "audio.broken_output")]
        assert broken.gate_limit_abs == 0.0 and broken.gate_limit_pct is None and broken.unit == "count"
        assert broken.screening_abs == 1.0 and broken.comparable is True
        # From five clean rounds at zero, one replaced block in the round's median is above the limit; zero is not.
        assert decide([0.0] * 5, 1.0, broken.gate_limit_pct, broken.gate_limit_abs, [])["state"] == "above_limit"
        assert decide([0.0] * 5, 0.0, broken.gate_limit_pct, broken.gate_limit_abs, [])["state"] == "within_limit"
        notices = CATALOGUE[(platform, "audio.overload_notices")]
        assert notices.gate_limit_abs == 1.0 and notices.screening_abs == 1.0 and notices.unit == "count"
        for key in ("audio.xruns", "audio.starvation", "audio.master_clips", "audio.max_callback_us", "audio.avg_us",
                    "audio.broken_output", "audio.overload_notices"):
            assert CATALOGUE[(platform, key)].journeys == AUDIO_JOURNEYS, key
    assert CATALOGUE[("ios", "audio.ioproc_p99_us")].journeys == ("stress",), "the HAL trace pass drives the stress journey only"
    # The journey and its load phase are measured: every journey-wide family names both.
    assert JOURNEY_PHASES["effects"] == ("effects-load",)
    for name in ("effects", "effects-load"):
        assert name in JOURNEYS_MEASURED
        assert name in CATALOGUE[("android", "frames.p50_ms")].journeys
        assert name in CATALOGUE[("ios", "journey.duration_ms")].journeys
        assert name in lookup("android", "section.timeline.curveDrag.sum_ms").journeys
    assert with_phases(["startup", "effects", "stress"]) == ["startup", "effects", "effects-load", "stress"]
    assert with_phases(["mixer"]) == ["mixer"]


def test_the_effects_sections_resolve_in_the_existing_families():
    # Feature 013 adds no family (research R23): seven timeline sections, and the setting apply and the rack's process
    # time in the engine family.
    for platform in ("android", "ios"):
        for name in ("timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag",
                     "timeline.knobDrag", "timeline.curveGlide", "timeline.cardMove", "engine.settingApply", "engine.rackProcess"):
            section = lookup(platform, f"section.{name}.sum_ms")
            assert section.family == "section" and section.gate_limit_pct == 20 and section.floor_abs == 1.0, name
    names = {line.split()[2] for line in ENGINE_CATALOGUE.read_text().splitlines() if line.strip() and not line.startswith("#")}
    assert {"timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag", "timeline.knobDrag",
            "timeline.curveGlide", "timeline.cardMove", "engine.settingApply", "engine.rackProcess",
            "audio.brokenOutput", "audio.overloadNotices"} <= names


def test_report_orders_the_journeys_in_navigation_order():
    from tracepulse.report import _JOURNEY_ORDER
    from tracepulse.overview import JOURNEY_ORDER
    order = ["startup", "tuner", "metronome", "timeline", "recording", "mixer", "effects", "effects-load", "pads", "pads-load",
             "stress", "windowing"]
    assert sorted(_JOURNEY_ORDER, key=_JOURNEY_ORDER.get) == order
    assert JOURNEY_ORDER == order, "the overview's columns follow the same order"


def test_every_table_names_the_effects_journey():
    """Feature 013 ("Adding a journey", app/perf/README.md): the journey in every registration, its phase where a
    registration is per recorded journey, and nowhere else."""
    import json
    from tracepulse import collect_android, collect_ios, config, orchestrate_android, orchestrate_ios
    assert "effects" in config.DEFAULT_JOURNEYS and "effects-load" not in config.DEFAULT_JOURNEYS
    assert config.DEFAULT_JOURNEYS.index("effects") < config.DEFAULT_JOURNEYS.index("stress"), "stress stays last"
    assert orchestrate_android.BENCHMARK_CLASS_OF["effects"] == "EffectsJourneyBenchmark"
    assert orchestrate_ios.JOURNEY_TEST_CLASSES["effects"] == "EffectsPerfTests"
    assert collect_android.journey_of("audio.tembra.perf.EffectsJourneyBenchmark") == "effects"
    assert "effects" in collect_android.COMPARISON_METHODS and "effects-load" not in collect_android.COMPARISON_METHODS
    assert collect_ios.journey_of_test("TembraPerfTests/EffectsPerfTests/testEffectsJourney()") == ("effects", None)
    assert collect_ios.journey_of_test("TembraPerfTests/EffectsPerfTests/testEffectsLoadJourney()") == ("effects-load", None)
    schemas = Path(collect_android.__file__).parent / "schema"
    record = json.loads((schemas / "round-record.schema.json").read_text())
    enum = record["properties"]["journeys"]["items"]["properties"]["journey"]["enum"]
    assert "effects" in enum and "effects-load" in enum
    comparison = json.loads((schemas / "comparison.schema.json").read_text())
    assert "effects" in comparison["properties"]["journeys"]["items"]["enum"]
    assert "effects" in comparison["properties"]["metrics"]["additionalProperties"]["properties"]["journey"]["enum"]


def test_the_drum_counters_gates_and_journeys():
    """Feature 014 (contracts/perf-instrumentation.md): late hits and inexact passages must read 0 (SC-005, SC-008) and
    are flagged on any value above the baseline's zero, as broken output is; the voices sounding at once are
    informational, as the active clips are. Both phases of the pads journey read every audio counter."""
    from tracepulse.catalogue import AUDIO_JOURNEYS, JOURNEY_PHASES, JOURNEYS_MEASURED, with_phases
    assert AUDIO_JOURNEYS == ("stress", "effects", "effects-load", "pads", "pads-load")
    assert JOURNEY_PHASES == {"effects": ("effects-load",), "pads": ("pads-load",)}
    for platform in ("android", "ios"):
        for key in ("audio.late_hits", "audio.inexact_passages"):
            metric = CATALOGUE[(platform, key)]
            assert metric.gate_limit_abs == 0.0 and metric.gate_limit_pct is None and metric.screening_abs == 1.0, key
            assert metric.unit == "count" and metric.comparable is True and metric.family == "audio", key
        voices = CATALOGUE[(platform, "audio.drum_voices")]
        assert voices.gate_limit_pct == 50 and voices.screening_pct == 10 and voices.unit == "count"
        for key in ("audio.late_hits", "audio.inexact_passages", "audio.drum_voices", "audio.xruns", "audio.starvation"):
            assert CATALOGUE[(platform, key)].journeys == AUDIO_JOURNEYS, key
    for name in ("pads", "pads-load"):
        assert name in JOURNEYS_MEASURED
        assert name in CATALOGUE[("android", "frames.p50_ms")].journeys
        assert name in CATALOGUE[("ios", "journey.duration_ms")].journeys
    assert with_phases(["effects", "pads", "stress"]) == ["effects", "effects-load", "pads", "pads-load", "stress"]


def test_the_pads_sections_resolve_in_their_family():
    # Feature 014 adds the family `pads` (six sections) and three sections to existing families.
    assert "pads" in SECTION_FAMILIES
    for platform in ("android", "ios"):
        for name in ("pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.formChange", "pads.kitChange",
                     "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound", "engine.patternRender"):
            section = lookup(platform, f"section.{name}.sum_ms")
            assert section.family == "section" and section.unit == "ms" and section.comparable is True, name
            assert "pads" in section.journeys and "pads-load" in section.journeys, name
    names = {line.split()[2] for line in ENGINE_CATALOGUE.read_text().splitlines() if line.strip() and not line.startswith("#")}
    assert {"pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.formChange", "pads.kitChange",
            "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound", "engine.patternRender",
            "audio.lateHits", "audio.inexactPassages", "audio.drumVoices"} <= names


def test_the_automation_sections_resolve_in_their_family():
    # Feature 015 adds the family `automation` (seven sections) and one section to the engine's family; the journey that
    # measures them joins the tables with its own task (T136).
    assert "automation" in SECTION_FAMILIES
    for platform in ("android", "ios"):
        for name in ("automation.laneOpen", "automation.pointAdd", "automation.pointDrag", "automation.laneFrame",
                     "automation.writeFrame", "automation.passEnd", "automation.editToSound", "engine.automationRender"):
            section = lookup(platform, f"section.{name}.sum_ms")
            assert section.family == "section" and section.unit == "ms" and section.comparable is True, name
    names = {line.split()[2] for line in ENGINE_CATALOGUE.read_text().splitlines() if line.strip() and not line.startswith("#")}
    assert {"automation.laneOpen", "automation.pointAdd", "automation.pointDrag", "automation.laneFrame",
            "automation.writeFrame", "automation.passEnd", "automation.editToSound", "engine.automationRender",
            "audio.automationLate", "audio.automationCurvesMax"} <= names


def test_every_table_names_the_pads_journey():
    """Feature 014 ("Adding a journey", app/perf/README.md): the journey in every registration, its phase where a
    registration is per recorded journey, and nowhere else."""
    import json
    from tracepulse import collect_android, collect_ios, config, orchestrate_android, orchestrate_ios
    assert "pads" in config.DEFAULT_JOURNEYS and "pads-load" not in config.DEFAULT_JOURNEYS
    assert config.DEFAULT_JOURNEYS.index("effects") < config.DEFAULT_JOURNEYS.index("pads") < config.DEFAULT_JOURNEYS.index("stress")
    assert orchestrate_android.BENCHMARK_CLASS_OF["pads"] == "PadsJourneyBenchmark"
    assert orchestrate_android.PHASE_METHOD_OF["pads"] == "padsJourney"
    assert orchestrate_android.PHASE_METHOD_OF["pads-load"] == "padsLoadJourney"
    assert orchestrate_ios.JOURNEY_TEST_CLASSES["pads"] == "PadsPerfTests"
    assert orchestrate_ios.HEALTH_PASS_TESTS["pads"] == ("PadsHealthPass", "testPadsPhase")
    assert orchestrate_ios.HEALTH_PASS_TESTS["pads-load"] == ("PadsHealthPass", "testPadsLoadPhase")
    assert collect_android.journey_of("audio.tembra.perf.PadsJourneyBenchmark") == "pads"
    assert "pads" in collect_android.COMPARISON_METHODS and "pads-load" not in collect_android.COMPARISON_METHODS
    assert collect_ios.journey_of_test("TembraPerfTests/PadsPerfTests/testPads()") == ("pads", None)
    assert collect_ios.journey_of_test("TembraPerfTests/PadsPerfTests/testPadsLoad()") == ("pads-load", None)
    schemas = Path(collect_android.__file__).parent / "schema"
    record = json.loads((schemas / "round-record.schema.json").read_text())
    enum = record["properties"]["journeys"]["items"]["properties"]["journey"]["enum"]
    assert "pads" in enum and "pads-load" in enum
    comparison = json.loads((schemas / "comparison.schema.json").read_text())
    assert "pads" in comparison["properties"]["journeys"]["items"]["enum"]
    assert "pads" in comparison["properties"]["metrics"]["additionalProperties"]["properties"]["journey"]["enum"]
