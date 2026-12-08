# Contract: performance instrumentation of the drum sequencer

What this feature adds to the tracing catalogue, the anchors and the journeys, and how it is
measured (the spec's "Performance instrumentation declared by this feature", SC-006 to SC-008,
SC-012; constitution, Quality Gates; research R12, R26). The pipeline's rules are feature 007's
(`app/perf/README.md` § "Adding a journey, a section, a counter"). Paths are relative to `app/`.

## Catalogue

`PerfFamily` gains `PADS` (keyword `pads`).

| Enum | Family | Name | Emitted from |
|---|---|---|---|
| `PADS_OPEN` | pads | `pads.open` | Two slices summed: `PadsViewModel`'s opening (the request resolved, the first `Sequencer` state built) in `PerfTrace.section`, and the step field's first draw through `Modifier.traceFirstDraw` |
| `PADS_STEP_TOGGLE` | pads | `pads.stepToggle` | Two slices: the tap's handler (the overlay, `session.edit`, the table mapped and sent), and the field's next draw, armed by the handler |
| `PADS_STEP_PAINT` | pads | `pads.stepPaint` | The same two slices for every pointer move of a paint that reaches a new step |
| `PADS_STEP_FRAME` | pads | `pads.stepFrame` | The field's and the overview's draw lambdas while the project plays: the telemetry read, `PatternClock.stepAt`, the mark and the pulses |
| `PADS_FORM_CHANGE` | pads | `pads.formChange` | From `PadsLayout` giving another form to the new form's first complete draw (`traceWindowRelayout`'s pattern of feature 011) |
| `PADS_KIT_CHANGE` | pads | `pads.kitChange` | `PerfTrace.animation` from the choice to the acknowledgement of the table that carries the kit |
| `TIMELINE_PATTERN_CLIP_DRAW` | timeline | `timeline.patternClipDraw` | `DrawScope.drawPatternClip`, one slice per clip per draw |
| `ENGINE_PAD_TO_SOUND` | engine | `engine.padToSound` | `PerfTrace.animation` from the press on a sound's pad to `triggers_served` rising |
| `ENGINE_EDIT_TO_SOUND` | engine | `engine.editToSound` | `PerfTrace.animation` from a step's change while the project plays to the acknowledgement of its table |
| `ENGINE_PATTERN_RENDER` | engine | `engine.patternRender` | `drum_timing_test` alone, around the blocks it renders. No scope is written in the renderer or in `src/drums`: those files are on the poison list and never trace (Principle I); in sessions the pattern's cost is part of the callback load |
| `AUDIO_LATE_HITS` | counter | `audio.lateHits` | `tembra_audio_health.late_hits` through `AudioHealthPublisher` |
| `AUDIO_INEXACT_PASSAGES` | counter | `audio.inexactPassages` | `inexact_passages`: the wraps at which a source needed within `kFifoFrames` of the span's start had no matching head, those within 200 ms after a seek, a new tempo or a new arrangement aside (ABI rule 15) |
| `AUDIO_DRUM_VOICES` | counter | `audio.drumVoices` | `drum_voices_max` |

The three intervals that end at a block are closed by `DrumsAckWatcher` (`ui.session`), which
exists only when `PerfBuild.PERF_ENABLED`: it reads `readDrums` once a millisecond while an
interval is open and never otherwise. One interval per name is open at a time; a tap or an edit
that arrives while its name is open is not traced. Outside a measurement build none of this
runs.

Counts: `PerfSection` 47 → 57, `PerfCounter` 17 → 20, `perf-catalogue.txt` 64 → 77 lines;
`engine/include/tembra_trace_names.h` is regenerated (`-Ptembra.updateTraceNames=true`).

## Anchors

Constants in `PerfAnchors` (34), aliased by `PadsTestTags` and `TimelineTestTags`:

| Constant | Value |
|---|---|
| `NAV_PADS`, `PADS_ROOT` | `nav.item.pads`, `screen.pads` |
| `PADS_OPEN_PROJECTS`, `PADS_ADD_DRUM_TRACK`, `PADS_ADD_PATTERN` | `pads.empty.openProjects`, `pads.empty.addDrumTrack`, `pads.empty.addPattern` |
| `PADS_PICKER`, `PADS_PICKER_ADD`, `PADS_PICKER_DUPLICATE` | `pads.toolbar.picker`, `pads.picker.addPattern`, `pads.picker.duplicate` |
| `PADS_UNDO`, `PADS_REDO`, `PADS_TEMPO`, `PADS_OVERFLOW` | `pads.toolbar.undo`, `pads.toolbar.redo`, `pads.toolbar.tempo`, `pads.toolbar.overflow` |
| `PADS_KIT`, `PADS_MODE_STEPS`, `PADS_MODE_LEVEL`, `PADS_LOOP`, `PADS_FOLLOW` | `pads.kit`, `pads.mode.steps`, `pads.mode.level`, `pads.loop`, `pads.follow` |
| `PADS_SWING`, `PADS_LENGTH`, `PADS_BEATS`, `PADS_CLEAR` | `pads.swing`, `pads.length`, `pads.beats`, `pads.clearPattern` |
| `PADS_PLACEMENT`, `PADS_PLACEMENT_SHORTER`, `PADS_PLACEMENT_LONGER` | `pads.placement`, `pads.placement.shorter`, `pads.placement.longer` |
| `PADS_OVERVIEW`, `PADS_STEPS` | `pads.overview`, `pads.steps` |
| `TIMELINE_ADD_TRACK_AUDIO`, `TIMELINE_ADD_TRACK_DRUM` | `timeline.addTrack.audio`, `timeline.addTrack.drum` |
| `TIMELINE_TRACK_MENU_PADS`, `TIMELINE_TRACK_MENU_ADD_PATTERN` | `timeline.track.menu.pads`, `timeline.track.menu.addPattern` |
| `TIMELINE_PATTERN_CLIP_FIRST`, `TIMELINE_PATTERN_HANDLE` | `timeline.patternClip.first`, `timeline.patternClip.handle` |
| `TIMELINE_OVERFLOW_EDIT_PATTERN`, `TIMELINE_OVERFLOW_DUPLICATE` | `timeline.toolbar.overflow.editPattern`, `timeline.toolbar.overflow.duplicate` |

Builders (16): `padsSound(sound)` (`pads.sound.kick`), `padsSoundMute`, `padsSoundSolo`,
`padsSoundLevel`, `padsSoundMenu` (`pads.sound.mute.kick`, …), `padsSoundMenuEntry(sound,
entry)` (`fill1`, `fill2`, `fill4`, `clear`, `level`), `padsStep(sound, step)`
(`pads.step.kick.0`), `padsStepMenuEntry(entry)` (`soft`, `normal`, `accent`, `remove`),
`padsBar(n)`, `padsKitEntry(kit)`, `padsLengthEntry(bars)`, `padsBeat(n)`,
`padsPickerEntry(n)`, `timelinePadsButton(track)` (`timeline.track.pads.0`),
`timelinePatternClip(n)`, `timelinePatternMenuEntry(entry)` (`edit`, `duplicate`, `split`,
`delete`).

`PerfAnchorsCatalogueTest`'s count rises by these; the Android mirror
(`perf-benchmarks/…/journeys/Anchors.kt`) and the iOS one (`iosApp/TembraPerfTests/
Anchors.swift`) gain the same names.

## Journey `pads`

On both platforms (`PadsJourney.kt` with `PadsJourneyBenchmark`; `PadsJourney.swift` with
`PadsPerfTests`), from the start destination:

1. Open Projects, open the demo project from its card, open Pads (`nav.item.pads`); the empty
   state shows.
2. Tap "Add drum track" (`pads.open`).
3. Tap eight steps of the kick (`pads.stepToggle`; stopped, so each is heard).
4. Select the closed hat (`engine.padToSound`) and paint its row from the first step to the
   last (`pads.stepPaint`).
5. Press play; let eight passes of the repeat go by (`pads.stepFrame`).
6. While it plays, add and remove four hits (`engine.editToSound`).
7. Choose each of the four kits in turn (`pads.kitChange`).
8. Switch to Level and change three hits; switch back to Steps.
9. Set Swing to 50 % and back to 0 (through the overflow where it lives there).
10. Choose "2 bars" and switch between the two bars with the chips.
11. Choose a beat from Beats.
12. Switch Loop off and on.
13. Go to Timeline while it plays (`timeline.patternClipDraw`); drag the pattern clip's handle
    two bars shorter and back; duplicate the clip; open the copy with a double tap
    (`pads.open`).
14. Pause; undo until the project is as it was; return to the start destination.

The journey runs in the form the device shows held as the session holds it: the focus form on
the phones. Where a device offers the grid form (the Pixel Tablet, the iPad simulator, a desktop
window) it runs a second time there and ends with one rotation or resize across the forms and
back (`pads.formChange`).

### Phase `pads-load`

`PadsJourney.runLoad` / `testPadsLoad`: launch with the load argument (`tembra.pads.load`), wait
for the project `padsLoad` (feature 013's load project with four drum tracks, every step of a
four-bar pattern filled), open Pads on the first of them, press play, and for thirty seconds
paint the kick's row on and off every two seconds; pause; write the engine's health.

### Required sections

| Phase | Required | Expected where the form allows |
|---|---|---|
| `pads` | `pads.open`, `pads.stepToggle`, `pads.stepPaint`, `pads.stepFrame`, `pads.kitChange`, `timeline.patternClipDraw`, `engine.padToSound`, `engine.editToSound` | `pads.formChange` (the grid-form run) |
| `pads-load` | `pads.stepPaint`, `pads.stepFrame` | — |

Both phases read the audio counters; the journey joins `AUDIO_JOURNEYS`.

## Files

| Place | Change |
|---|---|
| `shared/engine/perf-catalogue.txt`, `PerfFamily`, `PerfSection`, `PerfCounter`, `AudioHealth`, `AudioHealthPublisher`, `EngineHealthJson` | The names above; three health fields |
| `perf-benchmarks/…/perf/` | `journeys/PadsJourney.kt`, `PadsJourneyBenchmark.kt` (two `@Test`s), `Anchors.kt`, `PerfMetrics.sectionsOf("pads")`, `BaselineProfileGenerator.journeys()`, `ProfileComparisonBenchmark` (one `@Test`), `ScreenshotMatrix.kt` |
| `iosApp/TembraPerfTests/` | `Journeys/PadsJourney.swift`, `PadsPerfTests.swift`, `Anchors.swift`, `Metrics.swift` (`sections(of:)`, `engineSections(of:)`), `ScreenshotMatrix.swift`; the Xcode project's file list |
| `tracepulse.yml` (the pipeline's configuration), `perf/tracepulse/config.py` | `journeys` gains `pads` |
| `perf/tracepulse/catalogue.py` | `JOURNEYS_MEASURED`, `JOURNEY_PHASES["pads"] = ("pads-load",)`, `AUDIO_JOURNEYS`, `SECTION_FAMILIES` (`pads`), the audio keys |
| `perf/tracepulse/orchestrate_android.py`, `orchestrate_ios.py` | `BENCHMARK_CLASS_OF`, `PHASE_METHOD_OF`, `JOURNEY_TEST_CLASSES` |
| `collect_android.py`, `collect_ios.py`, `traces_android.py` | The class, phase and section maps, the required and expected sections, the three counter keys |
| `report.py`, `overview.py` | The journey order |
| `perf/tracepulse/schema/round-record.schema.json`, `comparison.schema.json` | The journey enums |
| `perf/tests/` | `test_catalogue.py` and the collectors' fixtures |

The `timeline`, `mixer` and `effects` journeys are not changed.

## Journeys that tap "+ Track"

"+ Track" opens a menu from this feature on (FR-007), so every script that tapped it for an
audio track taps `timeline.addTrack.audio` (`TIMELINE_ADD_TRACK_AUDIO`) after it. Nothing else
in them changes: the same steps, the same sections, one more tap outside every measured
section, so their histories stay comparable.

| Script | Place |
|---|---|
| `perf-benchmarks/…/journeys/RecordingJourney.kt` | After `device.tap(Anchors.TIMELINE_ADD_TRACK)` |
| `perf-benchmarks/…/journeys/StressJourney.kt` | After `device.tapIfPresent(Anchors.TIMELINE_ADD_TRACK)`, when it was present |
| `iosApp/TembraPerfTests/Journeys/RecordingJourney.swift`, `Journeys/StressJourney.swift` | The same two places |
| `iosApp/TembraPerfTests/RecordingSoakTests.swift` | After `app.tapAnchor(Anchors.timelineAddTrack)` |
| `iosApp/TembraPerfTests/ScreenshotMatrix.swift` | Both places that add the track to arm |

They are changed in the task that puts the menu behind the button, and the `recording` and
`stress` journeys are run once on a device and a simulator before that task closes.

## Engine timing

`engine/tests/drum_timing_test.cpp` renders blocks of 256 frames of one drum track with every
step of a four-bar pattern filled at 240 BPM and swing 100, inside
`TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_PATTERN_RENDER)`, prints the mean and the largest
duration, and fails when the mean exceeds 5 % of the block's period on the host. The same test
with four such tracks gives the figure recorded in `evidence/pattern-render.md`.

## Baseline profile

Pads is a primary destination and Timeline gains main interactions: the profile is regenerated
with the `pads` journey in `BaselineProfileGenerator.journeys()` and committed in this feature
(`uv run tracepulse profile generate --device pixel6`, then `profile compare` and `profile
verify`). `androidApp/baseline-profile-coverage.txt` gains lines for
`audio/tembra/ui/pads/PadsScreenContentKt`, `…/pads/StepFieldKt`, `…/pads/PadsViewModel`,
`…/session/DrumsEngineSync` and `audio/tembra/core/drums/Pattern`.

## Labelled sessions after the merge

`uv run tracepulse run --device pixel6 --label 014-drum-sequencer --rounds 5 --no-build --apk …
--test-apk …` on artifacts built through `gradle-run`, the same for `iphone14` with
`--xctestrun …`, by serial for the Pixel 7 Pro and the Pixel Tablet, and `--simulators` for the
booted simulators (non-reference series, gates inactive), each with the device's run conditions
applied, then `tracepulse sync` and `report`; the report is the pull request's evidence. A
target that is not measured is named with its reason (T169). Gates, on the reference devices:

| Measure | Bound |
|---|---|
| The startup family | No regression beyond the pipeline's gate (SC-012) |
| `pads.stepToggle`, `pads.stepPaint`, `pads.stepFrame` | Within one frame at the device's refresh rate, at the 95th percentile (SC-006, SC-007) |
| `engine.padToSound` plus the reported output latency | At most 80 ms at the 95th percentile (SC-006) |
| `engine.editToSound` | At most 50 ms at the 95th percentile (FR-041) |
| `pads.kitChange` | At most 200 ms (FR-045) |
| `audio.xruns`, `audio.starvation`, `audio.lateHits`, `audio.inexactPassages` in both phases | 0 (SC-005, SC-008) |
| The journeys of earlier features | No regression beyond the gate (SC-012) |

SC-008's two minutes are run once per reference device by hand with the load project (quickstart
§14); the thirty seconds of `pads-load` are the repeated measure.

Two durations are not sections and are measured once per reference device, by the log line each
writes in a measurement build: the kits' load (FR-049: within 1 s; `evidence/kit-load.md`) and
the heads' build for plain and for stretched clips (FR-057: under 200 ms;
`evidence/head-build.md`).

## Off the main thread

Kit loading (32 decodes) runs on the blocking dispatcher: `DrumsEngineSyncTest` asserts the
dispatcher, and the startup family shows that a project without drums pays nothing.
`DrumTableMapper` runs on the caller's thread of `session.edit`: its cost is inside
`pads.stepToggle` and `pads.stepPaint`, where the gate holds it.

## Tests

`PerfSectionCatalogueTest` (57, 20, 77; the `pads` keyword), `PerfAnchorsCatalogueTest`,
`AudioHealthTelemetryTest` (twenty counters), `EngineHealthJson`'s test, the pipeline's
`pytest` suite with a `pads` round fixture for each platform, `trace_poison_test` (the new
real-time sources), `trace_shim_test` (the new names), and a `commonTest` for
`DrumsAckWatcher` with a recording sink: one interval per name, closed on the acknowledgement,
nothing outside a measurement build.
