# Contract: performance instrumentation

What this feature adds to the tracing catalogue, the counters, the anchors and the journeys, and
how it is measured (constitution, Development Workflow: every feature instruments itself; the
spec's section "Performance instrumentation declared by this feature"; SC-006, SC-007, SC-015;
research R13, R31). The pipeline is feature 007's (`app/perf/README.md`, § "Adding a journey, a
section, a counter", whose point 4 is a further phase of a journey); the pattern followed is
feature 014's `pads` journey. Counts are on 014's figures (research R1).

## Catalogue (`shared/engine/perf-catalogue.txt`)

```text
# Feature 015: automation (specs/015-automation/contracts/perf-instrumentation.md).
AUTOMATION_LANE_OPEN automation automation.laneOpen
AUTOMATION_POINT_ADD automation automation.pointAdd
AUTOMATION_POINT_DRAG automation automation.pointDrag
AUTOMATION_LANE_FRAME automation automation.laneFrame
AUTOMATION_WRITE_FRAME automation automation.writeFrame
AUTOMATION_PASS_END automation automation.passEnd
AUTOMATION_EDIT_TO_SOUND automation automation.editToSound
ENGINE_AUTOMATION_RENDER engine engine.automationRender
AUDIO_AUTOMATION_LATE counter audio.automationLate
AUDIO_AUTOMATION_CURVES_MAX counter audio.automationCurvesMax
```

`PerfFamily` gains `AUTOMATION` (with its keyword in `PerfSectionCatalogueTest` and its entry in
`SECTION_FAMILIES` of `perf/tracepulse/catalogue.py`). Counts: `PerfSection` 57 → 65, `PerfCounter`
20 → 22, the catalogue 77 → 87 lines; `engine/include/tembra_trace_names.h` is regenerated
(`:shared:engine:generateTraceNames -Ptembra.updateTraceNames=true`).

## Emitters

| Section | Kind | Opened and closed by |
|---|---|---|
| `automation.laneOpen` | Two slices under one name, summed | `AutomationController.openLane` / `show` around the store's change; `Modifier.traceFirstDraw` on the lane that opens |
| `automation.pointAdd` | Two slices, summed | `AutomationController.addPoint` around the edit; the lane's next draw after its curve changed |
| `automation.pointDrag` | `PerfTrace.section`, once per frame of a drag | Around the controller's `movePoints` (placement, the edit, the engine call); the journey drags one point and, in the load phase, a selection of a hundred |
| `automation.laneFrame` | `PerfTrace.section`, once per drawn frame | Around the lane's draw block while the project plays, and around a live control's draw read (`LiveValue.read` and the handle's draw) |
| `automation.writeFrame` | `PerfTrace.section`, once per frame | Around the recorder's append and the lane's draw of the growing stretch |
| `automation.passEnd` | Two slices, summed | The recorder's end of pass (thinning, the splice, the edit); the lane's next draw after it |
| `automation.editToSound` | An interval, measurement builds only | `AutomationAckWatcher`: opened when `setAutomation` is published, closed when `readAutomation`'s `applied` reaches it (polled at display rate while one is open; one interval at a time) |
| `engine.automationRender` | `TEMBRA_TRACE_SCOPE`, the engine's test target only | `automation_render_timing_test.cpp` |

A per-frame section's cost per frame is its sum over its count. Outside a measurement build none of
this runs.

## Counters

The path of every health counter: the renderer's atomic → `EngineCore::readAudioHealth` →
`tembra_audio_health` (offsets 72 and 76) → JNI and cinterop → `AudioHealth` → `AudioHealthTicker`
→ `AudioHealthPublisher` → `EngineHealthJson`.

| Counter | Pipeline key | Gate |
|---|---|---|
| `audio.automationLate` | `automation_late` | Absolute, limit 0 (the model of `broken_output`) |
| `audio.automationCurvesMax` | `automation_curves_max` | Informational, 50 % (the model of `clips_active`): 0 in every earlier journey, 33 in `automation-load` |

Keys are added to `AUDIO_COUNTER_KEYS` (`traces_android.py`), `_HEALTH_KEYS` (`collect_ios.py`) and
`_AUDIO` (`catalogue.py`).

## Anchors

The identifiers of `automation-ui.md` §13: 11 constants and 12 builders in `PerfAnchors`, aliased
by `AutomationTestTags`, mirrored by hand in `perf-benchmarks/…/journeys/Anchors.kt` and
`iosApp/TembraPerfTests/Anchors.swift`; `PerfAnchorsCatalogueTest`'s count rises by them.

## Journey `automation`

On both platforms (`AutomationJourney.kt` with `AutomationJourneyBenchmark`;
`AutomationJourney.swift` with `AutomationPerfTests`), from the start destination, the script the
spec declares:

1. Open Projects, open the demo project from its card, press play.
2. Choose "Automation" in the first track's menu (`automation.laneOpen`).
3. Tap the line at two places (`automation.pointAdd`).
4. Drag the first point to the foot and back over two seconds (`automation.pointDrag`,
   `automation.editToSound`).
5. Step it four times with the point bar.
6. Drag the bend handle up and down.
7. Mark both points with a held touch and a drag sideways, and move them.
8. Open the list and choose Pan; add four points; close the lane.
9. Open the mixer; choose "Record moves" in the first fader's menu; ride the fader over two bars
   and release (`automation.writeFrame`); pause (`automation.passEnd`).
10. Tap "Show"; play across the written stretch (`automation.laneFrame`); move the fader by hand;
    tap "Turn on".
11. Choose "Effects" in the first track's menu, add a Reverb, choose "Record moves" in its Mix
    knob's menu, play, turn the knob and release, pause.
12. Choose "Master automation", add two points, close the row.
13. Undo until the project is as it was, and skip to the start.

The demo project gains no automation (FR-064), so the earlier journeys' histories stay comparable;
none of them is changed.

### Phase `automation-load`

`AutomationJourney.runLoad` / `testAutomationLoad`: launch with the load argument (`--es
tembra.automation.load 1`; on iOS `--tembra-automation-load=1`, read through `journeyArgument`),
wait for the project `automationLoad`, open the first track's lane on Volume, press play, and for
thirty seconds drag one of its points up and down every two seconds; then select a hundred points
of the eighth track's lane and drag them for five seconds; pause; write the engine's health.

`AutomationLoadProject` (in `ui/projects/`, beside `EffectsLoadProject`, whose tracks and racks it
reuses): eight tracks and 26 effects with a curve of 64 points on the volume, the pan and two
effect settings of every track and on the master volume, 33 curves (SC-007); each curve alternates
ramps, bends and sudden changes so that every one moves for the whole length. The eighth track's
volume curve holds 400 points for the selection drag. `AutomationLoadProjectSeeder` and
`AutomationLoadProjectRequest` follow the effects pair, wired in `App.kt`, `AppBindings`,
`AppGraph`, `MainActivity`, `MainViewController` and `ContentView`; debug and measurement builds
only.

### Required sections

| Phase | Required | Expected (may be missing on iOS, where an early one-shot section can be lost) |
|---|---|---|
| `automation` | `automation.pointAdd`, `automation.pointDrag`, `automation.laneFrame`, `automation.writeFrame`, `automation.passEnd`, `automation.editToSound` | `automation.laneOpen` |
| `automation-load` | `automation.pointDrag`, `automation.laneFrame` | `automation.laneOpen` |

Both phases read the audio counters; the journey joins `AUDIO_JOURNEYS`.

## Files

| Place | Change |
|---|---|
| `shared/engine/perf-catalogue.txt`, `PerfFamily`, `PerfSection`, `PerfCounter`, `AudioHealth`, `AudioHealthPublisher`, `EngineHealthJson` | The names above; two health fields |
| `shared/ui/…/perf/PerfAnchors.kt`, `ui/automation/AutomationTestTags.kt`, `ui/session/AutomationAckWatcher.kt` | The anchors; the watcher |
| `shared/ui/…/projects/` | `AutomationLoadProject.kt`, `AutomationLoadProjectSeeder.kt`, `AutomationLoadProjectRequest.kt` and their wiring |
| `perf-benchmarks/…/perf/` | `journeys/AutomationJourney.kt`, `AutomationJourneyBenchmark.kt` (two `@Test`s), `Anchors.kt`, `PerfMetrics.sectionsOf("automation")`, `BaselineProfileGenerator.journeys()`, `ProfileComparisonBenchmark` (one `@Test`), `ScreenshotMatrix.kt` |
| `iosApp/TembraPerfTests/` | `Journeys/AutomationJourney.swift`, `AutomationPerfTests.swift`, `AutomationHealthPass.swift`, `Anchors.swift`, `Metrics.swift`, `ScreenshotMatrix.swift`; four entries in `project.pbxproj` for each new file |
| `tracepulse.yml`, `perf/tracepulse/config.py` | `journeys` gains `automation` |
| `perf/tracepulse/catalogue.py` | `JOURNEYS_MEASURED`, `JOURNEY_PHASES["automation"] = ("automation-load",)`, `AUDIO_JOURNEYS`, `SECTION_FAMILIES`, the two audio keys and their gates |
| `perf/tracepulse/orchestrate_android.py`, `orchestrate_ios.py` | `BENCHMARK_CLASS_OF`, `PHASE_METHOD_OF`, `JOURNEY_TEST_CLASSES`; the health pass's class, which is one hard-coded name today, becomes a name per journey |
| `collect_android.py`, `collect_ios.py`, `traces_android.py` | The class, phase and section maps, the required and expected sections, the two counter keys |
| `report.py`, `overview.py` | The journey order |
| `perf/tracepulse/schema/round-record.schema.json`, `comparison.schema.json` | The journey enums |
| `perf/tests/` | `test_catalogue.py` and the collectors' fixtures: an `automation` round for each platform |
| `app/perf/README.md`, `app/README.md`, `CLAUDE.md` | The journey, the load argument, the fixtures' generator and the measuring tool |

## Engine timing

`engine/tests/automation_render_timing_test.cpp` renders blocks of 256 frames of one track with
moving curves on its volume, its pan and eight settings of four effects, inside
`TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_AUTOMATION_RENDER)`, prints the mean and the largest
duration, and fails when the mean exceeds 5 % of the block's period on the host. The same test is
run with every curve flat and without curves; the three figures are recorded in
`evidence/automation-render.md` (FR-052: flat and none do not differ beyond the run's own spread).

## Baseline profile

Timeline is a primary destination and gains main interactions: the profile is regenerated with the
`automation` journey in `BaselineProfileGenerator.journeys()` and committed in this feature (`uv
run tracepulse profile generate --device pixel6`, then `profile compare` and `profile verify`).
`androidApp/baseline-profile-coverage.txt` gains lines for
`audio/tembra/ui/automation/AutomationLaneKt`, `…/automation/AutomationController`,
`…/automation/ControlMenuKt`, `…/session/AutomationEngineSync`, `…/session/AutomationRecorder` and
`audio/tembra/core/automation/AutomationCurve`.

## Labelled sessions after the merge

`uv run tracepulse run --device pixel6 --label 015-automation --rounds 5 --no-build --apk …
--test-apk …` on artifacts built through `gradle-run` (`./gradlew -Ptembra.perf=true
:androidApp:assemblePerf :perf-benchmarks:assemblePerf`), the same for `iphone14` with `--xctestrun
…`, by serial for the other attached devices, and `--simulators` for the booted simulators
(non-reference series, gates inactive), each with the device's run conditions applied, then
`tracepulse sync` and `report`; the report is the pull request's evidence. A target that is not
measured is named with its reason. Read on the reference devices:

| Measure | Bound | How it is read |
|---|---|---|
| The startup family | No regression beyond the pipeline's gate (SC-015) | The pipeline |
| `automation.pointDrag`, `automation.laneFrame`, `automation.writeFrame`, per frame | Within one frame at the device's refresh rate, 16.7 ms or 8.3 ms (SC-006, SC-015) | By hand: the section's sum over its count and the phase's `frames.p99_ms`, written into `evidence/perf-session.md` (the pipeline gates sums, not frames) |
| `automation.laneOpen`, `automation.pointAdd`, `automation.passEnd` | Recorded; the pipeline's 20 % gate with its 1 ms floor guards them from then on | The pipeline |
| `automation.editToSound` | Recorded against one block plus 10 ms (FR-029: at once); the pipeline's gate guards it from then on | The pipeline's section figures |
| `audio.xruns`, `audio.starvation`, `audio.brokenOutput`, `audio.automationLate` in both phases | 0 (SC-005, SC-007) | The pipeline |
| Peak callback load in `automation-load` | Under 70 % (SC-007) | `audio.maxUs` against the burst |
| The journeys of earlier features | No regression beyond the gate (SC-015) | The pipeline |

SC-007's ten minutes are run once per reference device by hand with the load project (quickstart);
the thirty seconds of `automation-load` are the repeated measure.

## Off the main thread

Nothing of this feature needs another thread: the mapper and the editor run on the caller's thread
of `session.edit`, inside `automation.pointDrag` where the bound holds them; thinning runs per
stretch at its release, inside `automation.passEnd`'s first slice for the last one. If the
session's figures show `pointDrag` over a frame for a curve near 4 000 points, the fix is in the
mapper (packing only the changed run), not a thread.

## Tests

`PerfSectionCatalogueTest` (65, 22, 87; the `automation` keyword), `PerfAnchorsCatalogueTest`,
`AudioHealthTelemetryTest` (22 counters), `EngineHealthJson`'s test, the pipeline's `pytest` suite
with an `automation` round fixture for each platform, `trace_poison_test` (the new real-time
sources), `trace_shim_test` (the new names), and a `commonTest` for `AutomationAckWatcher` with a
recording sink: one interval at a time, closed on the acknowledgement, nothing outside a
measurement build.
