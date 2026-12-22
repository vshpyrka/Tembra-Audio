"""The metric catalogue (specs/007-performance-pipeline/contracts/metric-catalogue.md).

Keys are code: one `Metric` per (platform, key). `tracepulse.yml` may override a
gate limit or disable a key through `apply_overrides`; it can never add one.
All metrics are higher-is-worse. `section.<name>.sum_ms` / `.count` resolve by
pattern because the section names come from `app/shared/engine/perf-catalogue.txt`.
"""

from dataclasses import dataclass, replace
from typing import Dict, Iterable, List, Mapping, Optional, Tuple

PLATFORMS = ("android", "ios")
FAMILIES = ("startup", "frames", "memory", "cpu", "journey", "section", "app", "audio")
JOURNEYS_MEASURED = ("tuner", "metronome", "timeline", "recording", "mixer", "effects", "effects-load", "pads", "pads-load",
                     "stress", "windowing")
# Feature 013: a journey may be measured in phases. A further phase is a test of its own in the journey's test class,
# launched its own way (`effects-load` with the load project's argument), and is recorded as a journey of its own, so
# every series of it keeps its catalogue key. `tracepulse.yml` and `--journeys` name the journey only: its phases run,
# are collected and are reported with it. Feature 014's `pads` has its `pads-load` (the load project's four drum tracks).
JOURNEY_PHASES: Dict[str, Tuple[str, ...]] = {"effects": ("effects-load",), "pads": ("pads-load",)}
# The journeys whose rounds read the engine's audio-health counters: `stress` since feature 007, both phases of
# `effects` since feature 013 (under-runs, starvation, master clips, broken output, overload notices, and the peak and
# average callback load), and both phases of `pads` since feature 014 (with late hits, inexact passages and voices).
AUDIO_JOURNEYS = ("stress", "effects", "effects-load", "pads", "pads-load")
# The section families of app/shared/engine/perf-catalogue.txt (its second column, counters aside): a section key is
# `section.<family>.<name>.<suffix>`. SHELL is feature 011's (window relayout, shortcut navigation), PADS feature 014's
# (the drum sequencer's opening, steps, frames, form and kit changes), AUTOMATION feature 015's (a lane's open, its
# points, its frames and the passes that record moves).
SECTION_FAMILIES = ("tuner", "metronome", "timeline", "transport", "engine", "shell", "pads", "automation")


class CatalogueError(Exception):
    """An unknown key, platform or family, or an override that would add a key."""


def with_phases(journeys: Iterable[str]) -> List[str]:
    """`journeys` in their order, each followed by its further phases: what a round of them records."""
    out: List[str] = []
    for journey in journeys:
        out.append(journey)
        out.extend(JOURNEY_PHASES.get(journey, ()))
    return out


@dataclass(frozen=True)
class Metric:
    key: str
    platform: str
    family: str
    source: str
    unit: str
    journeys: Tuple[str, ...]
    comparable: bool = False
    gate_limit_pct: Optional[float] = None
    gate_limit_abs: Optional[float] = None
    floor_abs: Optional[float] = None  # a change under this never counts, for the gate or the detector's screening
    gate_scale_pct: Optional[float] = None  # an absolute limit grows to this share of a large baseline
    screening_pct: Optional[float] = None
    screening_abs: Optional[float] = None
    single_valued: bool = False
    enabled: bool = True
    note: str = ""
    since: str = ""  # ISO instant from which the source applies; earlier rounds' values are not loaded

    @property
    def higher_is_worse(self) -> bool:
        return True


def _m(platform: str, key: str, family: str, source: str, unit: str, journeys, **kw) -> Metric:
    return Metric(key=key, platform=platform, family=family, source=source, unit=unit,
                  journeys=tuple(journeys), **kw)


_ANDROID: List[Metric] = [
    _m("android", "startup.ttid_ms", "startup", "macrobenchmark StartupTimingMetric.timeToInitialDisplayMs",
       "ms", ("startup",), gate_limit_pct=15, screening_pct=3,
       note="the start screen's first frame: Timeline since 2026-10-17, Home before; on Android every cold launch "
            "begins with the shader cache dropped, so it includes compiling that frame's GPU pipelines"),
    _m("android", "startup.ttfd_ms", "startup", "macrobenchmark StartupTimingMetric.timeToFullDisplayMs",
       "ms", ("startup",), gate_limit_pct=15, screening_pct=3,
       note="app-declared through ReportDrawnWhen on Android (since feature 009, Timeline with its project open "
            "and waveform overviews read); OS-defined on iOS, which never waits for a project"),
    _m("android", "frames.p50_ms", "frames", "macrobenchmark FrameTimingMetric.frameDurationCpuMs P50",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=25, screening_pct=3),
    _m("android", "frames.p90_ms", "frames", "macrobenchmark FrameTimingMetric.frameDurationCpuMs P90",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=25, screening_pct=5),
    _m("android", "frames.p99_ms", "frames", "macrobenchmark FrameTimingMetric.frameDurationCpuMs P99",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=25, screening_pct=8),
    _m("android", "frames.overrun_p90_ms", "frames", "macrobenchmark FrameTimingMetric.frameOverrunMs P90",
       "ms", JOURNEYS_MEASURED, gate_limit_abs=2.0, screening_abs=2.0, gate_scale_pct=25,
       note="per-frame percentiles on Android; hitch-based on iOS"),
    _m("android", "memory.peak_kb", "memory", "macrobenchmark MemoryUsageMetric(Max, RssAnon)",
       "kB", JOURNEYS_MEASURED, gate_limit_pct=15, screening_pct=3),
    _m("android", "memory.end_kb", "memory", "macrobenchmark MemoryUsageMetric(Last, RssAnon)",
       "kB", JOURNEYS_MEASURED, gate_limit_pct=15, screening_pct=5, since="2026-10-11T20:10:00Z",
       note="resident anonymous memory at the end of the journey on Android (heap size before 2026-10-11, "
            "which varied 4-16 % between rounds); physical-memory delta on iOS"),
    _m("android", "journey.duration_ms", "journey", "macrobenchmark TraceSectionMetric around the journey",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=20, screening_pct=5),
    _m("android", "app.size_bytes", "app", "apk", "bytes", (),
       gate_limit_pct=2, single_valued=True, note="perf APK bytes on Android; thinned IPA variant on iOS"),
]

_IOS: List[Metric] = [
    _m("ios", "startup.ttid_ms", "startup", "xcresult XCTApplicationLaunchMetric(waitUntilResponsive: false)",
       "ms", ("startup",), gate_limit_pct=15, screening_pct=3),
    _m("ios", "startup.ttfd_ms", "startup", "xcresult XCTApplicationLaunchMetric(waitUntilResponsive: true)",
       "ms", ("startup",), gate_limit_pct=15, screening_pct=3,
       note="OS-defined responsiveness on iOS; app-declared on Android"),
    _m("ios", "frames.hitch_ratio_ms_per_s", "frames", "xcresult animation signpost hitch time ratio",
       "ms/s", JOURNEYS_MEASURED, gate_limit_abs=5, screening_abs=2,
       note="hitch-based on iOS; per-frame percentiles on Android"),
    _m("ios", "frames.hitch_count", "frames", "xcresult animation signpost hitch count",
       "count", JOURNEYS_MEASURED, gate_limit_pct=25, screening_pct=25),
    _m("ios", "frames.fps_deficit", "frames", "xcresult animation signpost frame rate, stored as max(0, 60 - fps)",
       "fps", JOURNEYS_MEASURED, gate_limit_abs=5, screening_abs=2),
    _m("ios", "memory.peak_kb", "memory", "xcresult XCTMemoryMetric Memory Peak Physical",
       "kB", JOURNEYS_MEASURED, gate_limit_pct=15, screening_pct=3),
    _m("ios", "memory.end_kb", "memory", "xcresult XCTMemoryMetric Memory Physical (delta)",
       "kB", JOURNEYS_MEASURED, gate_limit_pct=15, screening_pct=5,
       note="physical-memory delta on iOS; resident anonymous memory at the end of the journey on Android"),
    _m("ios", "cpu.time_ms", "cpu", "xcresult XCTCPUMetric CPU Time",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=20, screening_pct=5),
    _m("ios", "cpu.instructions_k", "cpu", "xcresult XCTCPUMetric CPU Instructions Retired",
       "kI", JOURNEYS_MEASURED, gate_limit_pct=20, screening_pct=5),
    _m("ios", "journey.duration_ms", "journey", "xcresult XCTClockMetric",
       "ms", JOURNEYS_MEASURED, gate_limit_pct=20, screening_pct=5),
    _m("ios", "app.size_bytes", "app", "thinning-report compressed size of the iPhone14,7 variant",
       "bytes", (), gate_limit_pct=2, single_valued=True,
       note="thinned IPA variant on iOS; perf APK bytes on Android"),
    _m("ios", "app.size_uncompressed_bytes", "app", "thinning-report uncompressed size (advisory)",
       "bytes", (), gate_limit_pct=2, single_valued=True),
    _m("ios", "audio.ioproc_p99_us", "audio", "xctrace Audio Client/Server instruments, client I/O-proc duration p99 (audio-hal-io-cycle-client)",
       "us", ("stress",), gate_limit_pct=50, screening_pct=10, note="advisory; iOS only"),
]

_AUDIO = (
    ("audio.callbacks", "count", dict(gate_limit_pct=50, screening_pct=10)),
    # an empty engine renders in 2-17 us; under 100 us (2 % of the 5 333 us budget at 256 frames) is not a change
    ("audio.last_callback_us", "us", dict(gate_limit_pct=50, screening_pct=10, floor_abs=100.0)),
    ("audio.max_callback_us", "us", dict(gate_limit_pct=50, screening_pct=10, floor_abs=100.0)),
    ("audio.over_budget", "count", dict(gate_limit_pct=50, screening_pct=10)),
    ("audio.xruns", "count", dict(gate_limit_pct=50, screening_pct=10)),
    ("audio.realtime", "flag", dict(gate_limit_abs=0.5, screening_abs=0.5)),
    # Feature 009 (ABI revision 6): the transport's counters. The mean callback is under the same 100 us floor as the
    # last and the max; starvation is expected to read 0 and is flagged on any increase (screening of one count).
    ("audio.avg_us", "us", dict(gate_limit_pct=50, screening_pct=10, floor_abs=100.0)),
    ("audio.starvation", "count", dict(gate_limit_abs=1.0, screening_abs=1.0)),
    ("audio.clips_active", "count", dict(gate_limit_pct=50, screening_pct=10)),
    # Feature 010 (ABI revision 7): the recording counters. Input overruns are expected to read 0 and are flagged on
    # any increase; the record backlog (frames) has a 2048-frame floor; the take alignment and the monitor delay
    # (ms) are informational, under a 2 ms floor.
    ("audio.input_overruns", "count", dict(gate_limit_abs=1.0, screening_abs=1.0)),
    ("audio.record_backlog", "frames", dict(gate_limit_pct=50, screening_pct=10, floor_abs=2048.0)),
    ("audio.take_alignment_ms", "ms", dict(gate_limit_pct=20, screening_pct=5, floor_abs=2.0)),
    ("audio.monitor_delay_ms", "ms", dict(gate_limit_pct=20, screening_pct=5, floor_abs=2.0)),
    # Feature 012 (ABI revision 8): the mixer counters. Master clips are informational and flagged on any increase, as
    # starvation is; dropped meter frames are expected to read 0 on the reference devices (20 % gate, a floor of 2).
    ("audio.master_clips", "count", dict(gate_limit_abs=1.0, screening_abs=1.0)),
    ("audio.meter_frames_dropped", "count", dict(gate_limit_pct=20, screening_pct=5, floor_abs=2.0)),
    # Feature 013 (ABI revision 9): the effects counters. The blocks the output guard replaced by silence are expected
    # to read 0 and are flagged on any value above the baseline's zero (a limit of 0; one count for the detector); the
    # overload notices a screen showed are informational and flagged on any increase, as master clips are.
    ("audio.broken_output", "count", dict(gate_limit_abs=0.0, screening_abs=1.0)),
    ("audio.overload_notices", "count", dict(gate_limit_abs=1.0, screening_abs=1.0)),
    # Feature 014 (ABI revision 12): the drum counters. Late hits and inexact passages must read 0 (SC-005, SC-008)
    # and are flagged on any value above the baseline's zero, as broken output is; the most voices sounding at once
    # are informational, as the active clips are.
    ("audio.late_hits", "count", dict(gate_limit_abs=0.0, screening_abs=1.0)),
    ("audio.inexact_passages", "count", dict(gate_limit_abs=0.0, screening_abs=1.0)),
    ("audio.drum_voices", "count", dict(gate_limit_pct=50, screening_pct=10)),
)
for _key, _unit, _gates in _AUDIO:
    _ANDROID.append(_m("android", _key, "audio", "perfetto counter track (last value)", _unit, AUDIO_JOURNEYS,
                       comparable=True, **_gates))
    _IOS.append(_m("ios", _key, "audio", "engine-health engine-health.json", _unit, AUDIO_JOURNEYS,
                   comparable=True, **_gates))

CATALOGUE: Dict[Tuple[str, str], Metric] = {
    (m.platform, m.key): m for m in _ANDROID + _IOS
}

_SECTION_SUFFIXES = {
    # a section of a few hundredths of a millisecond swings by tens of percent; under a millisecond is not a change
    "sum_ms": ("ms", dict(gate_limit_pct=20, screening_pct=5, floor_abs=1.0)),
    "count": ("count", dict(gate_limit_pct=20, screening_pct=10)),
}
_SECTION_SOURCE = {
    "android": "macrobenchmark TraceSectionMetric(name, Mode.Sum)",
    "ios": "xcresult XCTOSSignpostMetric(subsystem: audio.tembra, name:)",
}


def _section_metric(platform: str, key: str) -> Optional[Metric]:
    parts = key.split(".")
    if len(parts) < 3 or parts[0] != "section":
        return None
    suffix = parts[-1]
    if suffix not in _SECTION_SUFFIXES:
        return None
    if parts[1] not in SECTION_FAMILIES:
        raise CatalogueError(f"section family {parts[1]!r} of {key!r} is not in perf-catalogue.txt ({SECTION_FAMILIES})")
    unit, gates = _SECTION_SUFFIXES[suffix]
    return _m(platform, key, "section", _SECTION_SOURCE[platform], unit, JOURNEYS_MEASURED,
              comparable=True, **gates)


def lookup(platform: str, key: str,
           table: Optional[Mapping[Tuple[str, str], Metric]] = None) -> Metric:
    """The `Metric` for (platform, key); section keys resolve by pattern."""
    if platform not in PLATFORMS:
        raise CatalogueError(f"unknown platform {platform!r} (expected one of {PLATFORMS})")
    table = CATALOGUE if table is None else table
    metric = table.get((platform, key))
    if metric is not None:
        return metric
    section = _section_metric(platform, key)
    if section is not None:
        return section
    raise CatalogueError(f"metric {key!r} is not in the catalogue for {platform}")


def keys_for(platform: str) -> List[str]:
    """Concrete (non-section) keys of one platform, in catalogue order."""
    if platform not in PLATFORMS:
        raise CatalogueError(f"unknown platform {platform!r} (expected one of {PLATFORMS})")
    return [key for (p, key) in CATALOGUE if p == platform]


def metrics_for(platform: str,
                table: Optional[Mapping[Tuple[str, str], Metric]] = None) -> List[Metric]:
    """Enabled concrete metrics of one platform from `table` (default: the base catalogue)."""
    table = CATALOGUE if table is None else table
    return [m for (p, _), m in table.items() if p == platform and m.enabled]


def apply_overrides(limits_pct: Optional[Mapping[str, float]] = None,
                    limits_abs: Optional[Mapping[str, float]] = None,
                    disabled: Iterable[str] = (),
                    screening_pct: Optional[Mapping[str, float]] = None,
                    screening_abs: Optional[Mapping[str, float]] = None,
                    ) -> Dict[Tuple[str, str], Metric]:
    """A copy of the catalogue with per-key overrides applied on every platform
    that has the key. A key no platform has raises `CatalogueError`: the
    configuration may not add metrics."""
    table = dict(CATALOGUE)
    known = {key for (_, key) in CATALOGUE}

    def targets(key: str) -> List[Tuple[str, str]]:
        if key not in known:
            raise CatalogueError(f"metric {key!r} is not in the catalogue; tracepulse.yml cannot add keys")
        return [(p, k) for (p, k) in table if k == key]

    for key, pct in (limits_pct or {}).items():
        for pk in targets(key):
            table[pk] = replace(table[pk], gate_limit_pct=float(pct), gate_limit_abs=None)
    for key, value in (limits_abs or {}).items():
        for pk in targets(key):
            table[pk] = replace(table[pk], gate_limit_abs=float(value), gate_limit_pct=None)
    for key, pct in (screening_pct or {}).items():
        for pk in targets(key):
            table[pk] = replace(table[pk], screening_pct=float(pct), screening_abs=None)
    for key, value in (screening_abs or {}).items():
        for pk in targets(key):
            table[pk] = replace(table[pk], screening_abs=float(value), screening_pct=None)
    for key in disabled:
        for pk in targets(key):
            table[pk] = replace(table[pk], enabled=False)
    return table
