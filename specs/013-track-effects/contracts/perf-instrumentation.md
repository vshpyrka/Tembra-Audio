# Contract: performance instrumentation — sections, counters, anchors, the `effects` journey, the profile, the sessions

The constitution's "every feature instruments itself" for feature 013, in the shape feature
012 gave it. Spec "Performance instrumentation declared by this feature"; FR-049, FR-056;
SC-004, SC-005. Research R19, R23. The checklist every row below follows is
`app/perf/README.md` ("Adding a journey", "Adding a section").

## Catalogue (`shared/engine/perf-catalogue.txt`; no family added)

| Enum | Family | Name | Emitted from |
|---|---|---|---|
| `TIMELINE_RACK_OPEN` | timeline | `timeline.rackOpen` | `Modifier.traceFirstDraw` on the section's header: the first frame with the rack drawn, on the settings screen and in the inline row |
| `TIMELINE_MASTER_RACK_OPEN` | timeline | `timeline.masterRackOpen` | the same on the master's screen |
| `TIMELINE_EFFECT_ADD` | timeline | `timeline.effectAdd` | `RackController.add` to the new card's first draw |
| `TIMELINE_CURVE_DRAG` | timeline | `timeline.curveDrag` | `PerfTrace.animation` around a handle's `drag` (`CurveHandle`) |
| `TIMELINE_KNOB_DRAG` | timeline | `timeline.knobDrag` | `PerfTrace.animation` around a knob's `drag` (`Knob`'s default `section`; `PanKnob` keeps `timeline.panTurn`) |
| `TIMELINE_CURVE_GLIDE` | timeline | `timeline.curveGlide` | `PerfTrace.animation` around `CurveGlide.glideTo` |
| `TIMELINE_CARD_MOVE` | timeline | `timeline.cardMove` | `RackController.move` to the settled layout |
| `ENGINE_SETTING_APPLY` | engine | `engine.settingApply` | `TEMBRA_TRACE_SCOPE` in `effects_abi.cpp`'s setters (not real-time code) |
| `ENGINE_RACK_PROCESS` | engine | `engine.rackProcess` | `effect_timing_test` only: the callback's files are on the poison list and never trace; its cost in sessions is the callback load |
| `AUDIO_BROKEN_OUTPUT` | counter | `audio.brokenOutput` | `tembra_audio_health.broken_output` |
| `AUDIO_OVERLOAD_NOTICES` | counter | `audio.overloadNotices` | the session, when a screen shows the notice |

`PerfSection` gains nine entries and `PerfCounter` two; `tembra_trace_names.h` is regenerated
(`-Ptembra.updateTraceNames=true`) and `trace_shim_test` expects 63 names.
`audio.brokenOutput` travels `transport_renderer` → `AudioHealth::setMixCounters` → the C
struct → JNI and cinterop → `AudioHealth.brokenOutput` → `AudioHealthPublisher` (once a
second) → `EngineHealthJson`; the pipeline maps both counters in `traces_android.py`
(`AUDIO_COUNTER_KEYS`), `collect_ios.py` (`_HEALTH_KEYS`) and `catalogue.py` (`_AUDIO`, gate:
any value above zero), and attaches the audio counters to the `effects` journey as well as
`stress`. Section gates need no entry (`sum_ms` 20 % with a 1 ms floor, by pattern).

## Anchors (`ui/perf/PerfAnchors.kt`, mirrored in `journeys/Anchors.kt` and `Anchors.swift`)

Twenty-three, 67 → 90 in `PerfAnchorsCatalogueTest`: `timeline.track.menu.effects`,
`mixer.master.fx`, `effects.section`, `effects.rack.on`, `effects.undo`, `effects.redo`,
`effects.add`, `effects.picker.<type>`, `effects.card.<i>`, `effects.card.header.<i>`,
`effects.card.on.<i>`, `effects.card.menu.<i>`, `effects.card.menu.<i>.<entry>`,
`effects.plot.<i>`, `effects.handle.<i>.<handle>`, `effects.knob.<i>.<setting>`,
`effects.chip.<i>.<choice>`, `effects.band.<i>.<b>`, `effects.band.on.<i>.<b>`,
`effects.reduction.<i>`, `screen.masterEffects`, `masterEffects.close`,
`projects.card.effectsLoad`. `<i>` is the card's place in the rack, `<type>` the wire name,
`<handle>` and `<setting>` the DSP contract's names in lower camel case.

## Journey `effects` (new, both platforms)

Phase `effects` (trace `journey.effects`):

1. Open Projects; open the demo project from its card; play.
2. The first track's "…" → "Effects" (`timeline.rackOpen`).
3. "Add effect" → Distortion (`timeline.effectAdd`); turn the Drive knob up and back over two
   seconds (`timeline.knobDrag`, `engine.settingApply`); tap Clip, then Tube
   (`timeline.curveGlide`).
4. Add a Parametric EQ; drag its third node in a loop for two seconds (`timeline.curveDrag`).
5. Add a Compressor; drag its threshold handle left and back.
6. Add a Reverb; drag the ring's end out and back.
7. Add a Delay; drag its first echo across three note values; move the Delay up and down
   again (`timeline.cardMove`; the one step added to the spec's list, so that the section it
   declares is measured).
8. Switch each effect off and on; switch the rack off and on.
9. Back; open the mixer; tap "FX" on the master strip (`timeline.masterRackOpen`); add a
   Compressor; Back; close the mixer.
10. Undo until Undo is unavailable; pause; skip to the start.

Phase `effects-load` (trace `journey.effectsLoad`): the app is launched with the load
project's argument (Android extra `tembra.effects.load=1`, iOS `--tembra-effects-load=1`),
which makes `EffectsLoadProjectSeeder` build SC-005's project once under a fixed id (eight
tracks each playing a demo loop; an equaliser and a compressor on every track; a reverb on
tracks 1, 4 and 7, a delay on 2, 5 and 8, a distortion on 3 and 6; an equaliser and a
compressor on the master: 26 effects). Open it from `projects.card.effectsLoad`; play; open
the first track's effects; pause, skip to the start and play again; drag the equaliser's
second node for thirty seconds; pause. The loops are 31 s long, so the drag begins at their
start; the journey pauses for that skip because a seek while the project plays leaves every
clip dry for the callbacks its reader needs to arrive at the new place (feature 009's seek),
and the starvation counter counts each of them (the round of 2026-11-29 on the Pixel 6 Pro
read 8 to 48 a pass, all within a second of that seek and none in the thirty seconds after
it). The `stress`, `timeline` and `mixer` journeys are unchanged.

On a phone one card is open at a time, so each added card is the open one; the drivers wait
for the card's plot (`effects.plot.<i>`) before touching it and use `withShortIdleWaits`, as
the mixer's journey does while meters animate.

Required sections (`collect_android._REQUIRED`, `collect_ios._REQUIRED_SECTIONS`): the
seven `timeline.*` sections and `engine.settingApply`. Counters read in both phases:
under-runs, starvation, master clips, broken output, overload notices, peak and average
callback load.

Files: `perf-benchmarks/…/journeys/EffectsJourney.kt`, `EffectsJourneyBenchmark.kt`,
`PerfMetrics.kt`; `iosApp/TembraPerfTests/Journeys/EffectsJourney.swift`,
`EffectsPerfTests.swift`, `Metrics.swift`, `iosApp.xcodeproj`; `tracepulse.yml`;
`perf/tracepulse/config.py`, `catalogue.py`, `orchestrate_android.py`, `orchestrate_ios.py`
(`JOURNEY_TEST_CLASSES`), `collect_android.py`, `collect_ios.py`, `traces_android.py`,
`report.py`, the two schemas, their tests; `ui/projects/EffectsLoadProjectRequest.kt`,
`EffectsLoadProjectSeeder.kt`; `MainActivity.kt` and `ContentView.swift` (the argument, as
the stress project's).

## Engine timing (the host test target)

`effect_timing_test` (`[effects][timing]`): one 256-frame block through a rack of the five
effects at their defaults, 2 000 blocks of pink noise, measured with a steady clock inside
`TEMBRA_TRACE_SCOPE(engine.rackProcess)`: the median under 10 % of the block's duration
(0.53 ms), no block over 50 %; four times those bounds when `GITHUB_ACTIONS` is set, as the
mixer's timing test widens. A second case measures each effect alone and prints the table
the plan's evidence quotes. The effects sources are built at `-O2` in every configuration
(ABI contract, Build), so the figure means the same on the host and in a debug app.

## Baseline profile

Timeline is a primary destination and gains main interactions: `BaselineProfileGenerator`
gains the `effects` journey's first phase, `ProfileComparisonBenchmark` an `effects()` case,
`androidApp/baseline-profile-coverage.txt` the line
`effects Laudio/tembra/ui/effects/EffectRackSectionKt;`; both profiles are regenerated with
`tracepulse profile generate --device pixel6` and committed (feature 008's rule).

## Labelled sessions after the merge

`uv run tracepulse run --device pixel6 --label 013-track-effects --rounds 5`, then
`iphone14`, the Pixel 7 Pro, the Pixel Tablet and the desktop emulator; `sync`, `report
--open`. Expected on the reference devices: the three drag and glide sections within one
frame at the 95th percentile (SC-004); `audio.brokenOutput` 0; under-runs and starvation 0 in
both phases; the peak callback load of `effects-load` under 70 % (SC-005); the startup family
within the gate; every SUSPECT or CONFIRMED onset explained in `evidence/perf-session.md`.

## The main-thread query

On the labelled Android round: no main-thread slice over 8 ms inside `journey.effects` or
`journey.effectsLoad` that begins in one of this feature's sections; `engine.settingApply`
under 50 µs at the median; the result goes into `evidence/main-thread-audit.md` (skills
contract §C).

## Tests

`PerfSectionCatalogueTest`, `PerfAnchorsCatalogueTest` (90), `trace_shim_test` (63),
`BaselineProfileCoverageTest`, `uv run pytest` (the journey in every table, the two counters'
gates, the required sections), the perf build (`-Ptembra.perf=true :androidApp:assemblePerf
:perf-benchmarks:assemblePerf`) carrying the names.
