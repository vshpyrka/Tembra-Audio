# Implementation Plan: Automation

**Branch**: `015-automation` | **Date**: 2026-12-22 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/015-automation/spec.md` (with the clarifications of
2026-12-22: a hand takes a setting over and switches its automation off; curves stay in place when
clips are edited; the lane lies over the clips; "Record moves" arms one setting for one pass; no
trim or offset in this version), read against constitution v1.6.1.

## Summary

Every fader and knob of a project can follow a **curve** along the song: a track's volume and pan,
every knob setting of every effect, the master volume and the master's effects. A track's row on
Timeline grows into a **lane** that shows one setting's curve over the dimmed clips; a tap on the
line adds a point, a selected point is dragged or stepped with a point bar, a stretch is bent with
one handle, and two points at one place make a sudden change. "Record moves" on any control writes
what the hand plays during one pass and leaves it as one undo step. A change by hand always wins:
it switches that setting's automation off, with a notice that offers to turn it on again. The
document gains optional `automation` holders on the track, the project and each effect, written at
format version 3 only when a curve exists, so earlier versions refuse such a project instead of
losing its fades and every project without automation saves byte for byte as before; curves of
settings a version does not know are kept and written back untouched. Seven pure edits join the
editor and five existing ones hand a setting over. A stretch is one quadratic segment whose bend is
its control point, so splitting it is exact; the value of a curve at a place is one small
definition held three times (Kotlin, C++, a Python oracle) by generated fixtures. The engine (C ABI
revision 13) receives the curves that play as immutable objects behind one table by value,
evaluates them by place inside the callback, and writes the exact value at every 32-frame control
step plus a correction that falls to zero after any discontinuity as the control's own smoothing
does under a hand (10 ms on a strip and the master, the setting's smoother in an effect): ramps are heard where
they are drawn, sudden changes begin on their sample without a click, playback from any place
starts right, and a flat curve costs one comparison. Controls draw their curve's value at the
audible position in the draw phase; nothing is read back from the engine. The curve toolkit of
feature 013 gains the bend, a thinning method and a shared handle drawing, and everything a lane
draws or measures goes through it. An `automation` journey with a load phase, eight sections, two
counters and a regenerated baseline profile ship with the feature. No dependency is added. The plan
is written on feature 014's contracts; implementation starts when 014's code is in this branch.
Technology evidence: [research.md](research.md) R1–R35.

## Technical Context

**Language/Version**: Kotlin 2.5.0 (common, Android, iOS Native), C++20 for the engine, Swift for
the iOS shell and the XCUITest journeys, Python 3 for the tools and the performance pipeline.

**Primary Dependencies**: Compose Multiplatform 1.13.0 (material3 1.13.0), Navigation 3,
material3-adaptive 1.3.0, Metro 1.6.1, kotlinx.serialization JSON 1.13.0,
kotlinx.collections.immutable, Oboe 1.11.2 (Android), AVAudioEngine/RemoteIO (iOS). **Nothing is
added** (research R34).

**Storage**: the project document `project.json` (format version 1, 2 or 3 by content, research
R5). Nothing is added to `view.json` or to the preferences: lanes, selection and arming are view
state that a project opens without (FR-062).

**Testing**: `kotlin.test` + Turbine with `FakeAudioEngine` in `commonTest`; `runComposeUiTest` in
the `uiTest` source set (simulator and device); Catch2 for the engine (`engineHostTest`);
Macrobenchmark and XCUITest journeys through `tracepulse`; `unittest` for the tools (`python3 -m
unittest discover -s tools/tests`, also in CI), which hold the automation fixtures to their oracle.

**Target Platform**: Android (minSdk 26) and iOS, phones, tablets, foldables, desktop windows and
devices without a touchscreen (feature 011's range).

**Project Type**: mobile app: Kotlin Multiplatform control plane and Compose UI over one shared C++
real-time engine.

**Performance Goals**: a sudden change within 1 ms of its place and a ramp within 1 ms of where it
is drawn, at every block size (FR-046, SC-005); the heard value within 0.5 dB or 1 % of the travel
of the drawn one and the platforms within 0.1 dB (SC-003); a recorded pass within 1 % of the travel
and 20 ms, at most sixteen points a bar (SC-004); a dragged point, an open lane and a written move
each within one frame (SC-006); the load project with 33 moving curves for ten minutes with zero
underruns and a peak callback load under 70 % (SC-007); startup and the earlier journeys within the
pipeline's gate (SC-015).

**Constraints**: nothing Kotlin on the audio callback; no allocation, lock, I/O or tracing in it;
every loop bounded by fixed capacities; points in beats, values in the control's own unit
(Principle V); permissive licences only; every touch target at least 44 dp; nothing existing
restyled without the owner (rule of 2026-11-10); zero compiler warnings; every Gradle command the
agent starts through `gradle-run` (the one run a tool starts itself is Complexity Tracking 6).

**Scale/Scope**: 64 tracks; up to 6 369 curves in a project (every track's volume, pan and eight
equalisers, and the master), each of up to 4 000 points; 65 functional requirements, 9 user
stories, 15 success criteria; one new core package, one new UI package, one new engine directory,
three C functions, seven edits.

## Constitution Check

*GATE: passed before Phase 0 research; re-checked after Phase 1 design (below).*

| Principle | Check | Status |
|---|---|---|
| I. Real-Time Engine Isolation | Curves are evaluated in C++ inside the callback from one table by value (triple buffer) and immutable curve objects the host builds and frees two rendered blocks after they leave the table. Kotlin sends curves and plain values and never times a change. Nothing is allocated, locked, logged or traced on the callback (`TEMBRA_RT_SOURCES`, `automation_realtime_test`); loops are bounded by one target's entries, the block's steps and a 12-step search. Values depend on the place alone, so any frame count per callback gives the same sound. One engine, no per-platform DSP. | Pass |
| II. Shared Kotlin Control Plane, Compose Multiplatform UI | One facade: `AutomationAudio` joins `AudioEngine` with JNI and cinterop actuals, no new `expect`. The module graph is unchanged: model and arithmetic in `:shared:core`, the seam in `:shared:engine`, the codec in `:shared:data`, session and UI in `:shared:ui`. MVVM: lanes and marks arrive in the existing ViewModels' one `StateFlow`; values that move at display rate are read in draw lambdas (`LiveValue`, `LiveSettings`) and never pass through a flow. The recorder's two reads of the transport outside a draw lambda are Complexity Tracking 4. | Pass (entry 4) |
| III. Test-First | Each story starts with failing tests: `commonTest` for the curve, the scales, the splice, the codec, the edits, the hand-over, the recorder and the sync, all on `FakeAudioEngine` with a scripted transport; `uiTest` for the lane's gestures, keys and semantics and for the controls; Catch2 for the evaluation against fixtures, the timing at four block sizes, the table and the allocation rule, written before the engine code. The real engine appears in Kotlin only in `NativeAudioEngineAutomationTest` in `:shared:engine`'s device and simulator source sets, which asserts the crossing (the exception the principle names since v1.6.1). No public function is added without a test and no touched module's coverage falls. | Pass |
| IV. Adaptive, Input-Agnostic UI | The lane's arrangement follows the window's size (three arrangements; one lane at a time under 600 dp wide or 480 dp tall), never a device class. Every control has 44 dp at every size. Every action has a pointer, a keyboard and a screen-reader path (`automation-ui.md` §4, §7, §8); the lane, a custom control, carries its own semantics. Tokens are the design system's; the new ones are sizes. Screenshots at compact and expanded widths on Android and the iOS simulator are the list of FR-063. | Pass |
| V. Document Model in Beats | A point's place is in beats and its value in the control's unit; nothing is stored in samples, seconds or fractions of travel. The document is the one source of truth: the engine's table is derived from it by a pure mapper after every edit. Edits are pure functions, undo is snapshots, the format is versioned by content with identity steps and keeps what it does not know. A pass in progress is held beside the document until it ends (Complexity Tracking 3). | Pass (entry 3) |
| VI. Simplicity | No dependency is added. Each mechanism reuses an existing form: the triple buffer and the retire rule, `GainRamp`, the effects' control clock, the curve toolkit, `RackViewStore`'s pattern, the effects journey's. Entries 1, 2, 5, 7 and 8 of Complexity Tracking are the places where the simplest form was not enough. No trim, no modes, no per-clip automation, no total point limit beyond the spec's. | Pass |
| VII. Code Organisation | One top-level type per file; new packages `core.automation` and `ui.automation`, the engine directory `src/automation`; `internal` by default; no screen takes a ViewModel below its wiring composable; the exhaustive `when`s stay without `else`; no wildcard import; no TODO without an issue. | Pass |
| VIII. Skill-Guided Kotlin and Compose Implementation | Routed through `using-chrisbanes-skills` (R33). The owning skill and its rules for every package, the review task that ends each phase and writes `evidence/skill-review.md`, and the compose compiler report are in contracts/skills-and-audit.md. Every Gradle command runs through `gradle-run`, with the one exception of Complexity Tracking 6. | Pass (entry 6) |
| Technology & Architecture Constraints | The stack is unchanged. The transport bar on every DAW screen is untouched. There is no Effects destination: an effect setting's lane opens on Timeline from the track's settings. Pads is unchanged; its repeat's wrap is a jump of the place for the curves. Design tokens come from `design/stitch`. Nothing is linked into the binary. | Pass |
| Development Workflow & Quality Gates | Build order: 015 follows the drum sequencer, whose code is merged into this branch before the first task (research R1). The feature ships its sections, counters, anchors, journey and baseline profile and is measured with a labelled session after the merge (contracts/perf-instrumentation.md). Zero warnings, screenshots on both platforms, a skill contract for every public composable and every class that owns a coroutine (contracts/skills-and-audit.md part A). | Pass |

**Post-design re-check (after Phase 1)**: the data model and the seven contracts were written
against the table above and change no row. Five places where the design had to read the spec rather
than repeat it were recorded for `/speckit-analyze` (research R35), which settled each in the
plan's reading on 2026-12-22, so that the spec now says them (its Clarifications, the session after
the analysis): SC-004's two bounds on a recorded pass can disagree, and the count per bar wins;
FR-048's "not by a glide" meets FR-047's exception for a delay's time and a reverb's pre-delay,
which keep 013's 60 ms glide after a seek while playing; FR-058's element per point is a node per
point that stands 12 dp clear of its neighbour, with every point reached by the keys; FR-008's menu
key does not exist on Apple keyboards; FR-024's point bar needs two rows in the 200 dp header
column. None blocks the gate. The plan's own dependency is stated where the first task meets it:
014's code is not in this branch, and the figures taken from its contracts (ABI revision 12, health
at 72 bytes, format version 2, 57 sections, 20 counters, 77 catalogue lines) are checked against
the merged code before anything else. The gate passes.

## Project Structure

### Documentation (this feature)

```text
specs/015-automation/
├── plan.md              # this file
├── research.md          # Phase 0: R1–R35
├── data-model.md        # Phase 1: document, seam, engine structures, UI state, rules
├── quickstart.md        # Phase 1: how to run and check every story
├── contracts/
│   ├── engine-c-abi-v13.md             # three functions, three structs, renderer rules
│   ├── automation-sound-and-timing.md  # the value of a curve, laws, what is heard, fixtures
│   ├── document-and-session.md         # wire form, version rule, edits, recorder, notices
│   ├── automation-ui.md                # lane, gestures, keys, semantics, marks, menu, words
│   ├── curve-toolkit-additions.md      # Bend, ThinPoints, drawCurveHandle
│   ├── perf-instrumentation.md         # sections, counters, anchors, journey, profile
│   └── skills-and-audit.md             # owning skills, review procedure, threads
├── checklists/requirements.md
└── tasks.md             # Phase 2 (/speckit-tasks; not written by this command)
```

### Source Code (repository root)

```text
app/
├── engine/
│   ├── include/tembra_engine.h             + revision 13 (three functions and structs, health 80 bytes)
│   ├── include/tembra_trace_names.h        regenerated
│   ├── CMakeLists.txt                      + glob for src/automation, the RT sources, the tests
│   ├── src/automation/                     NEW
│   │   ├── automation_curve.h              the immutable curve object
│   │   ├── automation_table.h              the table the callback reads
│   │   ├── automation_host.{h,cpp}         host: validation, objects, publish, retire
│   │   ├── curve_eval.h, travel_laws.h     RT: the value at a place, the four laws
│   │   ├── correction.h                    RT: the offset that falls to zero in 10 ms
│   │   ├── strip_automation.{h,cpp}        RT: a strip's and the master's stepped path
│   │   ├── effect_feed.h                   RT: an effect's fed parameters
│   │   └── automation_abi.cpp              host forwarders (not real-time)
│   ├── src/mixer/                          gain_ramp.h (+rampTo), track_strip, master_bus
│   ├── src/effects/                        effect.h (+feed), the five effects' control steps,
│   │                                       effect_rack (values handed to apply)
│   ├── src/transport/transport_renderer.{h,cpp}   + the table's take, the place, asleep, jumps
│   ├── src/core/audio_health.{h,cpp}, engine_core.{h,cpp}   + two counters, ownership
│   ├── tests/                              automation_eval, automation_abi, automation_table,
│   │                                       automation_strip, automation_effect, automation_timing,
│   │                                       automation_realtime, automation_render_timing,
│   │                                       fixtures/automation_fixtures.h (generated)
│   └── README.md                           revision 13
├── engine/android/src/main/cpp/tembra_jni.cpp   + three functions, health array
├── shared/core/src/commonMain/kotlin/audio/tembra/core/
│   ├── automation/                         NEW: AutomationCurve, AutomationPoint, AutomationTarget,
│   │                                       SettingKey, TrackAutomation, MasterAutomation,
│   │                                       EffectAutomation (+ three serializers), SettingScale,
│   │                                       TravelLaw, VolumeScale, PanScale, MasterVolumeScale,
│   │                                       EffectSettingScale, AutomationSplice, AutomationWrite,
│   │                                       PointPlacement, ProjectAutomation (lookups)
│   ├── curve/                              Bend, BendPair, ThinPoints, MutableCurve (+bendTo)
│   ├── effects/                            Effect (+automation), EffectSerializer,
│   │                                       EffectSetting (+usedBy)
│   ├── timeline/                           RowGeometry, RowKind, LaneLayout
│   └── project/                            Track, Project (+holders), 7 edits, SetGain, SetPan,
│                                           SetMasterVolume, AdjustEffect, SetEffectSettings
│                                           (hand-over), ProjectEditor, ProjectChange,
│                                           AutomationChange, EditRejection, ProjectDocument
│                                           (versionOf), FaderTaper (steps moved here)
├── shared/engine/src/
│   ├── commonMain/…/engine/                AutomationAudio, EngineCurve, EngineCurveKind,
│   │                                       EnginePoints, AutomationSnapshot, AudioEngine,
│   │                                       FakeAudioEngine, AudioHealth; perf:
│   │                                       PerfFamily.AUTOMATION, PerfSection +8, PerfCounter +2,
│   │                                       AudioHealthPublisher
│   ├── androidMain/…                       NativeAudioEngine.android, AutomationBuffer
│   ├── iosMain/…                           NativeAudioEngine.ios
│   ├── {androidDeviceTest,iosTest}/…       NativeAudioEngineAutomationTest (the bridge)
│   └── perf-catalogue.txt                  + 10 lines
├── shared/data/src/commonMain/…/projects/  ProjectDocumentCodec (version by content, step 2 → 3),
│                                           the validator's forgiving reads
├── shared/ui/src/commonMain/kotlin/audio/tembra/ui/
│   ├── automation/                         NEW: AutomationViewStore, AutomationViewState,
│   │                                       AutomationController, AutomationCallbacks, LaneUi,
│   │                                       LaneListUi, ControlAutomationUi, AutomationMark,
│   │                                       AutomationLane, LaneDraw, LaneGestures, LaneSemantics,
│   │                                       LaneKeyHandling, LaneHeader, LaneStrip, LaneColumn,
│   │                                       PointBar, SettingList, ControlMenu, ControlMenuRegions,
│   │                                       AutomationMarkModifier, AutomationCopy,
│   │                                       AutomationTestTags, AutomationUiMapper, PointReadout
│   ├── session/                            ProjectSession (+recorder, notice, telemetry),
│   │                                       AutomationEngineSync, AutomationMapper, WorkingCurve,
│   │                                       AutomationRecorder, AutomationTelemetry, LiveValue,
│   │                                       LiveSettings, AutomationNotice, AutomationAckWatcher,
│   │                                       SessionState, EffectsEngineSync (handles read)
│   ├── timeline/                           TrackUi, TimelineUiState, TimelineViewModel,
│   │                                       TimelineCallbacks, TimelineKeyHandling, TimelineCopy,
│   │                                       TimelineScreen(Content); components/: TrackList (Master
│   │                                       row), TrackRow (heights), TrackLane (dimmed), TrackMenu,
│   │                                       TrackHeader(Compact), TimelineToolbar, GainReadout
│   ├── mixer/, tracksettings/, effects/    marks, menus and live values on MixerStrip, MasterStrip,
│   │                                       GainSlider, PanSlider, KnobField, EffectCard,
│   │                                       EffectPlot, transport/MasterVolumeSlider; `moved` at
│   │                                       every hand's call
│   ├── designsystem/                       Fader, Knob, PanKnob (+live),
│   │                                       OnSecondaryClick (regions)
│   ├── curve/                              CurveHandleDraw (drawCurveHandle, out of CurveHandle);
│   │                                       the gallery's two pages
│   ├── shortcuts/                          ShortcutAction, catalogue, sheet group "Automation"
│   ├── projects/                           AutomationLoadProject(+Seeder, +Request)
│   ├── theme/                              TembraSpacing (lane sizes), TembraIcon (missing glyphs)
│   └── perf/PerfAnchors.kt                 + the anchors of the contract
├── shared/*/src/{commonTest,uiTest,…}/     tests beside each change
├── androidApp/                             launch extra, baseline profile and its coverage file
├── iosApp/                                 launch argument, TembraPerfTests (AutomationJourney,
│                                           AutomationPerfTests, AutomationHealthPass, Anchors,
│                                           Metrics, ScreenshotMatrix), project file
├── perf-benchmarks/…/perf/                 AutomationJourney, AutomationJourneyBenchmark, Anchors,
│                                           PerfMetrics, BaselineProfileGenerator,
│                                           ProfileComparisonBenchmark, ScreenshotMatrix
├── perf/                                   tracepulse (the registration points of README
│                                           § Adding a journey, a section, a counter; its schema),
│                                           tests
├── tools/                                  automation_oracle.py, make-automation-fixtures.py,
│                                           measure-automation.py, tests/
└── README.md                               module map, commands
specs/015-automation/fixtures/automation-project.json   the golden document
```

**Structure Decision**: the four shared modules and the engine keep their roles. The feature adds
one package to `:shared:core` (`core.automation`, the pure model and its arithmetic), one to
`:shared:ui` (`ui.automation`), one directory to the engine (`src/automation`), and extends
`core.curve`, `core.project`, `ui.session`, `ui.timeline`, `ui.designsystem` and the mixer's and
the effects' packages in place. The recorder and the engine sync live in `ui.session` because the
session owns the engine and outlives a screen; the view store is app-scoped because four screens
read it. Nothing moves except the fader's step figures, from `FaderScale` in the UI module into
core, where the editor's arithmetic needs them; no module is added.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| 1. A lane's points are drawn by one node and handled by one pointer handler, not by the toolkit's `CurveHandle` composable per point (`compose-component-design`: an element is a component) | A curve may hold 4 000 points, and a lane lets a drag through unless it starts on a selected point (FR-021), where a `CurveHandle` claims every drag on its 44 dp box and returns home on a double tap | A `CurveHandle` per point lays out and attaches input for thousands of nodes on every scroll frame, against SC-006, and would take the timeline's scroll wherever a point lies. The handle's drawing is shared instead (`drawCurveHandle`) |
| 2. A point has a semantics node of its own only when it stands 12 dp clear of the previous one (FR-058 asks for an element per point) | Thousands of adjustable nodes inside a few hundred dp cannot be told apart by touch exploration and cost a layout each | A node per point without a limit: the accessibility tree of a dense curve would hold 4 000 overlapping targets. Every point is still reached by the keys and by zooming in; FR-058 allows it since the analysis of 2026-12-22 (R35) |
| 3. A pass's moves are held beside the document until the pass ends (Principle V: the document is the one source of truth; an edit is a pure function of it) | FR-036 makes a pass one undo step, FR-041 exempts a setting that is being written from the hand-over, and FR-033's return can be computed only at the release | An edit per move, joined into one step: each would switch the curve off (FR-041) or need a flag that says "not this time" on every value edit, and the history would hold a half-written curve at any moment an undo arrives. The working curve never reaches a file |
| 4. The recorder reads the transport when a move arrives and once a frame while a stretch is open, outside a draw or layout lambda (Principle II) | A move must be placed where the engine takes it (FR-032), and a wrap of the repeat must end a stretch (FR-037); neither is a drawing | Placing moves from the 10 Hz position would be wrong by up to 100 ms, against SC-004's 20 ms. The reads write no UI state: the growing curve is read by the lane's draw lambda from the recorder's arrays |
| 5. `Track.automation` and `Project.masterAutomation` are nullable holders, and the format version follows the content (`kotlin-api-design` prefers a value that is always present) | A project without automation must save byte for byte as before (the golden files, 009's contract), and an earlier version must refuse a project with curves instead of dropping them (FR-060) | An always-present holder changes every document and both golden files; one fixed version 3 makes every project unreadable by the previous release for no content |
| 6. `tracepulse profile generate` starts the Gradle wrapper itself, outside `gradle-run` (Principle VIII) | Feature 008's rule: Timeline gains main interactions, so the profile is regenerated here, and that command has no switch to take prebuilt artifacts | Skipping the regeneration breaks 008's rule; changing the tool is outside this feature. Every other run uses artifacts built through `gradle-run` |
| 7. The strips gain a second, stepped path and the five effects' control steps change (Principle VI: settled code is left alone) | FR-046: a ramp must be heard within 1 ms of where it is drawn. The existing smoothers trail a moving target by 5 to 10 ms | Targets sent ahead of time are exact only on a steady ramp and start a sudden change early; rendering the whole graph in 32-frame pieces costs every track fifteen times the calls. Without a curve both paths are untouched and the checksum tests stand |
| 8. The value of a curve is written three times: Kotlin, C++ and a Python oracle (Principle VI: no duplication) | The callback must evaluate without Kotlin (Principle I); the lane, the controls and the recorder must evaluate without the engine; SC-003 needs both to agree | Reading values back from the engine adds an ABI path and 10 ms of lag to every control, and leaves the lane to draw from a second definition anyway. Generated fixtures hold the three to one oracle, as 013's hold the effects |

## Workflow notes carried into `/speckit-tasks`

- **Before anything**: merge feature 014's code into this branch, then read this plan's figures
  against it (the ABI revision, the health struct's size and offsets, the format version, the
  catalogue's counts, the files both features change: `TrackMenu`, both track headers, `TrackLane`,
  the toolbar's overflow, `TimelineViewModel`, the shortcut catalogue) and correct the plan where
  014 moved. No task of `app/` starts before that.
- **Order**: (1) the toolkit's additions, the model, the scales, the oracle and the fixtures, the
  codec and the edits in `:shared:core` and `:shared:data`; (2) the engine: evaluation, table, ABI
  13, strips and master, the effects' feed, counters, both actuals and `FakeAudioEngine`; (3) the
  session's mapper and sync, and the live values; (4) the lane on Timeline for volume: store,
  controller, row heights, drawing, gestures, header, point bar, the track menu's entry (stories 1
  and 3); (5) the controls: live drawing, marks, the menu, "Show automation"; (6) the recorder and
  "Record moves" (story 2); (7) the list, pan and the effects' settings (story 4); (8) the
  hand-over's notice, the switch, "Clear automation" (story 5); (9) the bend, the marked stretch,
  "Select all" (story 6); (10) the Master row (story 7); (11) pointer, keyboard, screen reader,
  shortcuts, window sizes (story 8); (12) the timing tests at four block sizes, the load project,
  the measuring tool, instrumentation, the journey and the baseline profile (story 9); (13)
  documents, screenshots, Stitch.
- **The smallest useful cut** is steps 1 to 4: a fade drawn on a track's volume that plays in time
  and is saved. The engine's stepped path (step 2) is the largest single risk and is built behind
  the table's absence: without a curve the engine is exactly 014's.
- **Tests first**, per phase: the fixtures and `Bend`'s tests before `AutomationCurve.valueAt`; the
  codec tests (goldens unchanged, version by content, a version 3 file refused by a codec pinned at
  2, kept curves byte for byte) before the holders; the editor's and the hand-over's tests before
  each edit; `automation_eval_test` and `automation_timing_test` (the same output at 96, 256, 1 024
  and 4 096 frames a block) before the renderer changes; `AutomationLaneGestureTest`'s thousand
  gestures before the lane's handler; `AutomationRecorderTest` before the recorder.
- **Threads**: nothing new runs on the callback except the code in `src/automation` and the changed
  control steps; curves are built and freed on host threads; the mapper, the editor, the recorder
  and thinning run on the main thread inside the per-frame sections; the acknowledgement poll
  exists only in measurement builds (contracts/skills-and-audit.md part C).
- **Skill review**: one task at the end of each phase, by the procedure of
  contracts/skills-and-audit.md part B, written to `evidence/skill-review.md`.
- **Every target**: the lanes run on every attached device and simulator (quickstart §2); no
  emulator is created; a target that is skipped is named with its reason.
- **Sounding steps** (the owner's ears or a loopback recording): a fade against its drawn curve, a
  sudden change on its beat, a fast sweep for zipper noise, a ride of a fader while it is written,
  the two platforms side by side.
- **With the owner**: the look of the lane, the points, the marks and the point bar at the first
  build (the rule on visual changes: nothing existing is restyled, and the new parts are shown
  before they are settled); SC-001, SC-002's minute and SC-010's search with five people who have
  not seen the screen; the four readings the analysis of 2026-12-22 chose by itself (research R35),
  confirmed or reversed.
- **Stitch**: the lane's states are uploaded to the Tembra Audio Stitch project and `DESIGN.md`
  gains the lane's parts only after the owner has accepted the look on a build (FR-063);
  `design/stitch` is re-pulled then.
