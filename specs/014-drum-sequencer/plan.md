# Implementation Plan: Drum Sequencer

**Branch**: `014-drum-sequencer` | **Date**: 2026-12-08 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/014-drum-sequencer/spec.md` (with the
clarifications of 2026-12-07: independent pattern copies, three hit levels, the focus form on
upright tablets; and those of 2026-12-08, the owner's decisions on the findings of the two
runs of `/speckit-analyze`), read against constitution v1.6.1.

## Summary

A project gains **drum tracks**: tracks that play one of four built-in kits of eight sounds
instead of audio, and hold **pattern clips** on their lane, each with a pattern of one, two or
four bars of sixteenth-note steps at three hit levels. **Pads**, the fourth of six destinations,
is the drum sequencer of the open project: it shows one pattern in a focus form (one sound's
steps as large pads, on phones and narrow windows) or a grid form (all eight rows, where a bar
fits at 44 dp a step), carries Timeline's transport bar without Record, and repeats the bars of
the pattern on show while its Loop switch is on. The document gets one optional field,
`Track.drums`, and is written at format version 2 only when a drum track exists, so earlier
versions of the app refuse such a project instead of losing its drums, and every project without
drums saves byte for byte as before. Thirteen pure edits join the editor; move, split and delete
are reused by clip id. The engine (C ABI revision 12) receives the drums as one fixed table
through a triple buffer, computes every hit from its absolute beat inside the callback, plays it
through sixteen fixed voices per track into the track's existing path (rack, strip, meter, bus),
starts pad taps from a small lock-free queue at the next block whether the transport plays or
not, and wraps the playhead inside a block at the end of the repetition, reading every other
track from a head decoded ahead of time. The step field is one draw node with one semantics node
per step and one pointer handler that taps, paints and follows several fingers; marks and pulses
are read in the draw phase. Timeline draws pattern clips with a miniature, a handle, Duplicate
and a "+ Track" menu. A `pads` journey with a load phase, ten sections, three counters and a
regenerated baseline profile ship with the feature. No dependency is added. Technology evidence:
[research.md](research.md) R1–R28.

## Technical Context

**Language/Version**: Kotlin 2.5.0 (common, Android, iOS Native), C++20 for the engine, Swift
for the iOS shell and the XCUITest journeys, Python 3 for the tools and the performance pipeline.

**Primary Dependencies**: Compose Multiplatform 1.13.0 (material3 1.13.0), Navigation 3 1.2.0,
material3-adaptive 1.3.0, Metro 1.6.1, kotlinx.serialization JSON, kotlinx.collections.immutable,
Oboe 1.11.2 (Android), AVAudioEngine/RemoteIO (iOS), miniaudio (decoder and resampler, already
linked). **Nothing is added** (research R28).

**Storage**: the project document `project.json` (format version 1 or 2 by content, research R3)
and the per-project `view.json` (a new `pads` object); 32 bundled WAV files (about 2 MB) under
`composeResources/files/kits/`.

**Testing**: `kotlin.test` + Turbine with `FakeAudioEngine` in `commonTest`; `runComposeUiTest`
in the `uiTest` source set (simulator and device); Catch2 3.16.0 for the engine
(`engineHostTest`); Macrobenchmark and XCUITest journeys through `tracepulse`; `unittest` for the
tools (`python3 -m unittest discover -s tools/tests`, also in CI).

**Target Platform**: Android (minSdk 26) and iOS, phones, tablets, foldables, desktop windows
and devices without a touchscreen (feature 011's range).

**Project Type**: mobile app: Kotlin Multiplatform control plane and Compose UI over one shared
C++ real-time engine.

**Performance Goals**: every hit within 1 ms of its place and the same on both platforms
(SC-004); 500 exact passages of the repeat (SC-005); a pad tap heard within 80 ms and a tapped
step shown within one frame, 95 of 100 (SC-006); the three per-frame sections within one frame
(SC-007); the load project with four full drum tracks for two minutes with zero underruns and
zero late hits (SC-008); startup within the gate (SC-012).

**Constraints**: nothing Kotlin on the audio callback; no allocation, lock, I/O or tracing in it;
every loop bounded by fixed capacities; musical positions in beats, a pattern's places as bar
and step counts (Principle V); permissive licences only;
kits at most 3 MB of download (SC-011); every target at least 44 dp (SC-003); zero compiler
warnings; every Gradle command the agent starts through `gradle-run` (the one run a tool
starts itself is Complexity Tracking 6).

**Scale/Scope**: 64 tracks, up to 256 pattern clips in a project, patterns of up to 4 bars × 20
steps × 8 sounds, 4 kits × 8 sounds, 16 voices per drum track; about 75 functional requirements,
9 user stories, 12 success criteria; one new UI package, one new core package, one new engine
directory, five C functions.

## Constitution Check

*GATE: passed before Phase 0 research; re-checked after Phase 1 design (below).*

| Principle | Check | Status |
|---|---|---|
| I. Real-Time Engine Isolation | Hits are scheduled, voiced and wrapped in C++ inside the callback from a fixed table (triple buffer), a fixed fifo of taps and immutable heads the callback gives back to the thread that built them; Kotlin sends the table, the rule and taps, and never times anything. No allocation, lock, I/O or trace in the new callback code: `src/drums` real-time files join `TEMBRA_RT_SOURCES`, and an allocation-hook test renders a full table. Decoding (kits, heads) runs on host threads. | Pass |
| II. Shared Kotlin Control Plane, Compose Multiplatform UI | One engine, one facade: `DrumsAudio` joins `AudioEngine` with JNI and cinterop actuals, no new `expect`. MVVM: `PadsViewModel` with one `StateFlow<PadsUiState>`; the sounding step and the pulses are read from `TransportTelemetry` in draw lambdas, never through a `StateFlow`. One reader is not a draw or layout lambda: `FollowBar` turns the bar on show from a frame-loop effect (Complexity Tracking 5). | Pass, with one justified entry |
| III. Test-First | Each story starts with failing tests: `commonTest` for the model, edits, codec, beats and clocks; ViewModel and session tests on `FakeAudioEngine`; `uiTest` for both forms, the gestures, keys and semantics; Catch2 for scheduling at three block sizes, voices, the trigger and 500 wraps. No Kotlin test needs a device's audio: all use `FakeAudioEngine`, except the two `NativeAudioEngineDrumsTest`s in `:shared:engine`'s device and simulator source sets, which drive the bridge itself as `NativeAudioEngineTest` has since feature 009: the exception the principle names since v1.6.1. They assert the crossing (arguments, error codes, records), and the timing and the sound stay with Catch2. No public function is added without a test, and no touched module's coverage falls (T163). | Pass |
| IV. Adaptive, Input-Agnostic UI | The form follows the component's measured size, not a device class; every target is at least 44 dp at every window size and in six signatures (a size test over the matrix); every action has a pointer, a keyboard and a screen-reader path; hover, focus ring, tooltips and reduce motion follow the existing components; only theme tokens are used. | Pass |
| V. Document Model in Beats | Clip starts and lengths are beats. A hit's place is a bar and a step (a sixteenth note) and a clip's offset a whole number of bars: the counts the principle names for a drum pattern since v1.6.0 (R4), because a beat is a quarter in x/4 and an eighth in x/8 while a step stays a sixteenth. The engine converts them through the time signature and the tempo map at render time; nothing is stored in samples or seconds; every change is a pure `ProjectEdit` with snapshot undo; the file is versioned, a project without drums is unchanged, and a project with drums is refused, not damaged, by an earlier version. | Pass |
| VI. Simplicity | No dependency added. Each new mechanism reuses an existing form (triple buffer, fifo, click voices, prime path). The first four entries of Complexity Tracking are the places where the simplest form was not enough (the fifth and the sixth belong to rows II and VIII). Kits are own work or CC0, each sound in the inventory. | Pass, with four justified entries |
| VII. Code Organisation | One top-level type per file; new packages `core.drums`, `ui.pads`, engine directory `src/drums`; `internal` by default; no screen takes a ViewModel below its wiring composable; the exhaustive `when`s stay without `else`. | Pass |
| VIII. Skill-Guided Kotlin and Compose Implementation | Routed through `using-chrisbanes-skills` (R27); the owning skill and its rules per package, and a review task per phase that writes `evidence/skill-review.md`, are in contracts/skills-and-audit.md; every Gradle command the agent starts runs through `gradle-run`, the perf artifacts are built there and handed to `tracepulse` with `--no-build`; `tracepulse profile generate` has no such switch and starts the wrapper itself (Complexity Tracking 6). | Pass, with one justified entry |
| Technology & Architecture Constraints | Pads is the fourth of six destinations and carries the transport bar without Record (v1.5.0); design tokens from `design/stitch` (no token added); Navigation 3, Metro, Room and DataStore untouched; JSON project file. | Pass |
| Development Workflow & Quality Gates | Build order: 014 after effects, the repeat of a pattern's bars on Pads only (v1.5.0). The feature ships its sections, counters, anchors, journey and baseline profile and is measured with a labelled session after the merge. Zero warnings; lanes on every attached target; the compose compiler report is produced and read in the final review (T163); the pull request names the principle behind each non-obvious decision and carries the screenshots (T168). | Pass |

**Post-design re-check (after Phase 1)**: the data model and the six contracts were written
against the table above and change no row. Four places where the design read the spec rather
than repeated it were flagged for `/speckit-analyze` and settled by the owner on 2026-12-08
(spec, Clarifications): a hit's place as a bar and a step (R4), for which the constitution was
amended to v1.6.0 and FR-062 reworded; the grid form from about 1 010 dp of the sequencer's own
width for 4/4 (R17), now FR-031's own figure; hits in the active pad colour (R23), now
FR-070's; and the time a passage of the repeat takes to prepare (R11), now FR-057's 200 ms. The
same analysis changed the design in five places: a rule that replaces an armed rule waits for
its heads while the armed one keeps wrapping, and a head is matched per source, so no edit
costs an exact passage (R11); the kits load from the first of three moments and taps wait for
them (R8); a track opened without a pattern shows its own empty state (data-model §9); the
selection Pads leaves for Timeline (data-model §4.2); and paints under way together are one
undo step (data-model §1.9). The gate passes.

**Second analysis (2026-12-08)**: the same day's second run found three conflicts with the
constitution and closed them. Principle III's sentence on the real engine was amended (v1.6.1)
to name the bridge's tests; `FollowBar` and `profile generate` are entries 5 and 6 of
Complexity Tracking; and T163 checks the coverage rule. It also corrected the design in four
places: the grid's width is the sequencer's own, beside the rail, and the grid needs a window
at least 480 dp tall, so every tablet held upright and every phone shows the focus form (R17);
the repeat's rules for a span under 10 ms, a clip that begins inside the span, a stretched
clip's continuation, a rule set while paused and a rule whose clip leaves the playhead (R11;
ABI rules 13 to 16); a kit set per transport rate and Play held only for a project with a drum
track (R8); and an edit that changes nothing leaves no history entry
(contracts/document-and-session.md §3).

## Project Structure

### Documentation (this feature)

```text
specs/014-drum-sequencer/
├── plan.md              # this file
├── research.md          # Phase 0: R1–R28
├── data-model.md        # Phase 1: document, seam, engine structures, UI state, rules
├── quickstart.md        # Phase 1: how to run and check every story
├── contracts/
│   ├── engine-c-abi-v12.md        # five functions, five structs, renderer rules
│   ├── drum-sounds-and-timing.md  # kits, voices, levels, swing, the repeat, measurements
│   ├── document-and-session.md    # wire form, version rule, edits, session, view state
│   ├── pads-ui.md                 # Pads, both forms, gestures, keys, semantics, Timeline
│   ├── perf-instrumentation.md    # sections, counters, anchors, journey, profile
│   └── skills-and-audit.md        # owning skills, review procedure, threads
├── checklists/requirements.md
└── tasks.md             # Phase 2 (/speckit-tasks; not written by this command)
```

### Source Code (repository root)

```text
app/
├── engine/
│   ├── include/tembra_engine.h             + revision 12 (five functions, five structs, health 72 bytes)
│   ├── include/tembra_trace_names.h        regenerated
│   ├── CMakeLists.txt                      + glob for src/drums
│   ├── src/drums/                          NEW
│   │   ├── drum_table.h                    the table as the callback reads it
│   │   ├── drum_kits.{h,cpp}               host: decode, resample, own 32 samples
│   │   ├── drum_voices.{h,cpp}             RT: 16 voices a track, ramps, re-hit, hat choke
│   │   ├── drum_scheduler.{h,cpp}          RT: the hits of a segment from absolute beats
│   │   ├── drum_triggers.h                 RT: the fifo of pad taps
│   │   └── drums_abi.cpp                   host forwarders (not real-time)
│   ├── src/transport/
│   │   ├── repeat_rule.h, repeat_span.h    the rule and the span the playhead is in
│   │   ├── repeat_heads.{h,cpp}            host: the heads and their builder
│   │   ├── transport_renderer.{h,cpp}      + drum source, stopped path, wrap, fade
│   │   ├── transport_clock.h, transport_record.h   + wrap, the path-aware position
│   │   └── transport_abi.cpp               + set_repeat
│   ├── src/timeline/clip_source.{h,cpp}, disk_streamer.{h,cpp}   + heads
│   ├── src/core/audio_health.{h,cpp}, engine_core.{h,cpp}        + three counters, ownership
│   ├── tests/                              drums_renderer, drum_table, drum_scheduler,
│   │                                       drum_voices, drum_trigger, drum_kits, drum_alloc,
│   │                                       repeat_span, repeat_wrap, repeat_heads, drums_abi,
│   │                                       drum_timing (+ CMake list, RT sources)
│   └── README.md                           revision 12
├── engine/android/src/main/cpp/tembra_jni.cpp   + five functions, health array
├── shared/core/src/commonMain/kotlin/audio/tembra/core/
│   ├── drums/                              NEW: DrumSound, DrumKit, KitRef, HitLevel, Swing,
│   │                                       StepGrid, StepAddress, Pattern, PatternClip, Drums,
│   │                                       SoundSetting, PatternFill, Beat, BeatPresets,
│   │                                       PatternClock, PatternOnShow, RepeatSpan, PatternMiniature
│   └── project/                            Track (+drums), 13 edits, ProjectEditor, ProjectDerived
│                                           (ClipSpan), ProjectChange, ProjectLimits, EditRejection,
│                                           ProjectDocument (versionOf)
├── shared/engine/src/
│   ├── commonMain/…/engine/                DrumsAudio, DrumTable, DrumsSnapshot, RepeatRule,
│   │                                       TimelineAudio (+setRepeat), AudioEngine, FakeAudioEngine,
│   │                                       AudioHealth; perf: PerfFamily.PADS, PerfSection +10,
│   │                                       PerfCounter +3, AudioHealthPublisher
│   ├── androidMain/…                       NativeAudioEngine.android, DrumTableBuffer
│   ├── iosMain/…                           NativeAudioEngine.ios
│   └── perf-catalogue.txt                  + 13 lines
├── shared/data/src/commonMain/…/projects/  ProjectDocumentCodec (version by content), migrations,
│                                           ProjectValidator, ValidationFailure, ProjectViewState
│                                           (+pads), OkioProjectRepository (re-identify pattern
│                                           clips, card length), FakeProjectRepository, DrumKitSource
├── shared/ui/src/commonMain/
│   ├── kotlin/audio/tembra/ui/
│   │   ├── pads/                           NEW: PadsScreen, PadsViewModel, PadsUiState,
│   │   │                                   PadsCallbacks, PadsScreenContent, PadsLayout, StepField,
│   │   │                                   StepFieldState, SoundPad, SoundRow, PatternOverview,
│   │   │                                   BarChips, PatternToolbar, PatternControls, KitPicker,
│   │   │                                   PatternPicker, PadsEmptyState, PadsViewStore, PadsCopy,
│   │   │                                   PadsTestTags, StepHaptics, PadsKeyHandling, …
│   │   ├── session/                        ProjectSession (+setRepeat, padsVisible),
│   │   │                                   DrumsEngineSync, DrumTableMapper, SessionState,
│   │   │                                   PlaybackGuard, ArrangementMapper
│   │   ├── timeline/                       TrackUi, PatternClipUi, TimelineViewModel,
│   │   │                                   TimelineCallbacks, TimelineKeyHandling, TimelineCopy;
│   │   │                                   components/: TrackLane, PatternClipPainter,
│   │   │                                   PatternClipHandle, PadsButton, AddTrackMenu, TrackMenu,
│   │   │                                   ClipMenu, TimelineToolbar, TrackHeader(Compact),
│   │   │                                   OverviewStrip
│   │   ├── navigation/                     Destination (+Pads), DestinationContent,
│   │   │                                   TembraNavDisplay, ShellViewModel
│   │   ├── shortcuts/                      ShortcutScope.Pads, ShortcutAction, PadsShortcuts,
│   │   │                                   catalogue, dispatcher, copy, targets
│   │   ├── tracksettings/, mixer/          the kit row; a drum track's menu on the strip
│   │   ├── projects/                       ComposeDrumKitSource, PadsLoadProject(+Seeder)
│   │   ├── designsystem/, theme/           PointerShapes (+resize), TembraIcon (+9), DrumGlyphs
│   │   └── perf/PerfAnchors.kt             + the anchors of the contract
│   └── composeResources/                   files/kits/<kit>/<sound>.wav (32), drawable (glyphs)
├── shared/*/src/{commonTest,uiTest,…}/     tests beside each change
├── shared/ui/src/{androidMain,iosMain}/    SystemShortcutList, IosShortcutBridge, PointerShapes
├── androidApp/                             launch extra, baseline profile and its coverage file
├── iosApp/                                 ShortcutCommands (the iPad menu), launch argument,
│                                           TembraPerfTests (PadsJourney, PadsPerfTests, Anchors,
│                                           Metrics, ScreenshotMatrix), project file
├── perf-benchmarks/…/perf/                 PadsJourney, PadsJourneyBenchmark, Anchors,
│                                           PerfMetrics, BaselineProfileGenerator,
│                                           ProfileComparisonBenchmark, ScreenshotMatrix
├── perf/                                   tracepulse (the registration points of README
│                                           § Adding a journey, its schema), tests
├── tools/                                  make-drum-kits.py, kits/manifest.json,
│                                           make-drum-glyphs.py, measure-drum-timing.py, tests/
├── THIRD_PARTY_LICENSES.md                 + Bundled sounds
└── README.md                               module map, commands
```

**Structure Decision**: the four shared modules and the engine keep their roles. The feature
adds one package to `:shared:core` (`core.drums`, the pure model and its arithmetic), one to
`:shared:ui` (`ui.pads`), one directory to the engine (`src/drums`), and extends `ui.session`,
`ui.timeline`, `ui.navigation` and `ui.shortcuts` in place. The repeat lives in
`engine/src/transport` and on `TimelineAudio`, not under drums, because the later loop regions
reuse it. Nothing moves; no module is added.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 1. A wrap of the playhead inside the callback with a pre-read head per source (the engine's first non-linear playback) | FR-053 to FR-057: the repeat must be exact to the sample, with every other track sounding across it, and SC-005 counts 500 passages without a gap | A seek at the span's end leaves every streamed track silent for up to 100 ms per pass (measured behaviour of today's seek); pre-rendering the span costs up to 30 s of audio per track |
| 2. The format version written depends on the content (1 without drums, 2 with) | FR-063 forbids silent loss in an earlier version, and FR-062 and SC-009 require a project without drums to save exactly as before | Version 2 always: an earlier version loses every project the new one touches. Version 1 always: `ignoreUnknownKeys` drops the drums and the next autosave makes the loss permanent |
| 3. One pointer handler and one draw node for the whole step field, with semantics nodes that carry no input | FR-038's paint is one gesture across many steps with several fingers at once; FR-037 and SC-007 want a tap and the sounding mark inside one frame for up to 160 steps | A clickable composable per step cannot own a drag that crosses steps, and 160 nodes recompose and redraw separately; Timeline's lane already uses this form for clips |
| 4. `Track.drums` is a nullable field, not a closed track type (`kotlin-api-design` prefers a sealed kind) | The wire shape of every existing track must not change (FR-062), and everything a drum track shares with an audio track works untouched (FR-009) | A sealed `Track` changes the JSON of every document or needs a content-sniffing serializer, and touches every reader of `clips` in sixteen files; the validator and the editor hold the one rule the type would have held (a drum track has no audio clips) |
| 5. `FollowBar` reads the sounding bar from `TransportTelemetry` in a frame-loop effect, not in a draw or layout lambda (Principle II: 60–120 Hz telemetry is read inside draw or layout lambdas) | FR-034: with Follow on, the bar on show turns when the sounding bar changes. The bar on show is state (it decides which steps are composed, which chip is selected and what the screen reader names), and it changes once a bar, not once a frame | A state write from a draw or layout lambda is a back-write into the frame that is being produced (`compose-performance`); a `StateFlow` of the position is what the principle forbids. The effect reads once a frame and writes only when the bar changes, never while a pointer is down on the field, as feature 012's `MixerLevelMirror` does for what a screen reader hears of the meters (a state written from an effect only when its value changes) |
| 6. `tracepulse profile generate` starts the Gradle wrapper itself, outside `gradle-run` (Principle VIII: every agent-initiated Gradle command runs through the wrapper) | Feature 008's rule: Pads is a new primary destination, so the baseline profile is regenerated and committed here (T147). The tool builds and runs the generator in one step and has no `--no-build` | Changing the tool is outside this feature (it would touch feature 008's pipeline and its tests); skipping the profile breaks the release build's gate. The run is the only one: `profile compare` and `profile verify` take artifacts built through `gradle-run`, and the Gradle output of `generate` is read for warnings by hand and noted (T147) |

## Workflow notes carried into `/speckit-tasks`

- **Order**: (1) the model, the codec and the edits in `:shared:core`; (2) the engine: table,
  scheduler, voices, kits, trigger, ABI 12, both actuals and `FakeAudioEngine`; (3) the session
  sync and the kit tool with the 32 files; (4) Pads in the focus form with the transport bar
  (stories 1 and 3 on a phone); (5) Timeline: drum tracks, pattern clips, the handle, Duplicate
  (story 2); (6) the grid form and the size matrix (story 3); (7) the repeat in the engine and
  Loop on Pads (story 4); (8) kits, swing, sound settings (story 5); (9) pattern length, bars,
  variations (story 6); (10) Beats, Fill, Clear (story 7); (11) pointer, keyboard, screen reader,
  shortcuts (story 8); (12) instrumentation, journeys, the baseline profile, the timing tool and
  the measurements (story 9); (13) documents, Stitch, screenshots.
- **The smallest useful cut** is steps 1 to 4 with one kit: a drum track whose one-bar pattern
  is edited on Pads and plays in time with the project. The repeat (step 7) is the largest
  single risk and is built behind the rule's absence: without a rule the engine is exactly
  today's.
- **Tests first**, per phase: the codec tests (golden unchanged, version by content, a version 2
  file refused by a codec pinned at 1) before `Track.drums`; the editor's tests before each
  edit; `drum_scheduler_test` (frames equal to `beatsToFrame` at 96, 256 and 1 024 frames a
  block, over a tempo change and a wrap) before the scheduler; `repeat_wrap_test` (500 passes,
  bit-exact against the unwrapped render of the same audio) before the wrap; the size matrix
  `uiTest` before `PadsLayout`.
- **Threads**: nothing new runs on the callback except the code in `src/drums` and the wrap;
  kit decoding and head building run on host threads; the table is mapped on the caller's
  thread of `session.edit`; the acknowledgement poll exists only in measurement builds
  (contracts/skills-and-audit.md part C).
- **Skill review**: one task at the end of each phase, by the procedure of
  contracts/skills-and-audit.md part B, written to `evidence/skill-review.md`.
- **Every target**: the lanes run on every attached device and simulator (quickstart §2); no
  emulator is created; a target that is skipped is named with its reason. The grid form needs
  the Pixel Tablet or an iPad held sideways, or a desktop window; the phones and every tablet
  held upright show the focus form.
- **Sounding steps** (the owner's ears or a loopback recording): the kits' quality and balance,
  hit timing against the click, the repeat's passage, the pad's latency, the hat choke.
- **With the owner**: the look of hits, pads and the miniature at the first build (the rule on
  visual changes); SC-001 with three people who have not seen the screen; SC-002's ten entries;
  the four readings were settled on 2026-12-08 (spec, Clarifications), the look itself stays
  the owner's to accept on a build.
- **Stitch**: the two concept screens are replaced by screens that match the app (phone focus
  form, tablet grid form, Timeline with a pattern clip) only with the owner's OK, after the look
  is accepted; `design/stitch` is re-pulled then.
