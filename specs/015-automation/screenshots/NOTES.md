# Feature 015 (Automation): implementation notes

Written by the main agent only. Each section records what was run, on which target, and what
was skipped with its reason (the owner's rule: name any target skipped).

## Base (T001, 2026-12-22)

- Branch `015-automation` in the worktree `.claude/worktrees/automation`, cut from
  `014-drum-sequencer` at `4432a3d4`. Feature 014 is not in `origin/main` (no pull request yet);
  its implementation is on `014-drum-sequencer`, committed and pushed on 2026-12-22 as `8eb9bc33`
  with `origin/main` (`164227b0`: Kotlin and Compose 1.13.1, activity 1.13.1, fragment 1.9.2)
  merged in as `a2f1d13d`. That branch was merged here as `889cd74b`, kept local. The two
  branches had changed no file in common, so the merge had no conflict;
  `specs/015-automation/` and `.specify/memory/constitution.md` (v1.6.1) are as they were.
- What 014 still has open on that branch (27 of 169 tasks): the physical-device lanes, the
  listening and timing measurements, the baseline profile, the owner's look, the Stitch sync
  and the sessions. Every code task is marked. When 014 moves again, its branch (or `main`,
  once it is merged there) is merged in here again.
- The plan's figures read against the merged code; none had moved, so `plan.md`,
  `data-model.md`, the contracts and `tasks.md` stand as written:

  | Figure | Plan | Merged code |
  |---|---|---|
  | `TEMBRA_ENGINE_ABI_VERSION` | 12 | 12 (`engine/include/tembra_engine.h:52`) |
  | `sizeof(tembra_audio_health)`, last three fields | 72; offsets 60, 64, 68 | 72; `late_hits` 60, `inexact_passages` 64, `drum_voices_max` 68 |
  | `ProjectDocument.CURRENT_VERSION`, `Track.drums` | 2, appended last | 2; `drums` is the track's last field |
  | Sections, counters, catalogue lines | 57, 20, 77 | 57, 20, 77 (`PerfSectionCatalogueTest`) |
  | `PerfAnchors.all` | "the anchors' count" | 143 (`PerfAnchorsCatalogueTest`) |
  | `ProjectSession.edit` returns early for an unchanged project | yes | yes (`result.project === current.present`) |
  | `StepHaptics` | exists | `ui/pads/StepHaptics.kt` |
  | Files both features change | seven | all present in 014's form (`TrackMenu`, `TrackHeader`, `TrackHeaderCompact`, `TrackLane`, `TimelineToolbar`, `TimelineViewModel`, `ShortcutCatalogue`) |

- Baseline lanes through `gradle-run` with `--warning-mode all`, before any change (rows 2 and 3
  of "Gradle runs" below):
  - `engineHostTest`: BUILD SUCCESSFUL, 611 of 611 Catch2 tests passed, no warning shown.
  - `checkAndroidHost`: BUILD SUCCESSFUL over `:shared:core`, `:shared:engine`, `:shared:data`,
    `:shared:ui` and `:androidApp`, no failed task, no warning shown (121 tasks: 71 executed,
    41 from the build cache, 9 up to date; cached compile tasks do not print their warnings
    again, so this is not the zero-warnings proof, which T154 takes with CI's flags).
- `app/local.properties` (git-ignored, `sdk.dir` only) did not exist in this worktree and was
  created; without it Gradle stops while it configures `tembra.android.native`. The two
  Firebase files are absent here, so every build of this worktree runs with crash reporting
  off.

## Setup (T002 to T007, 2026-12-22)

- **T002** The catalogue has its ten lines (65 sections, 22 counters, 87 lines); `PerfFamily.AUTOMATION`;
  `AudioHealth.automationLate` and `automationCurvesMax` reach the publisher and
  `engine-health.json` (`automation_late`, `automation_curves_max`); `tembra_trace_names.h`
  regenerated (87 names). The pipeline's `SECTION_FAMILIES` has `automation`, with a test that
  the eight sections resolve; the journey and the two audio keys join the pipeline with T136.
- **T003** 11 constants and 12 builders in `PerfAnchors` (166 anchors), mirrored in
  `perf-benchmarks/…/journeys/Anchors.kt` and `iosApp/TembraPerfTests/Anchors.swift`. The two
  mirrors are not compiled by a host lane; they are first built with the journey (T133, T134).
- **T004** Eight sizes in `TembraSpacing`, pinned by `AutomationTokensTest`. No colour is added.
  Glyphs of contracts/automation-ui.md §14, **for the owner's look** (the rule on visual
  changes; shown on the first build, T061, and again at T159):

  | Use | Glyph | Source |
  |---|---|---|
  | "Automation" in the track menu and the lane's leading mark | `TembraIcon.Automation`, Material Symbols "timeline" (three points joined by a line) | **fetched** (`ic_timeline_24.xml`) |
  | The point bar's "Delete point" | `TembraIcon.Delete`, Material Symbols "delete" | **fetched** (`ic_delete_24.xml`); the menus' Delete entries keep `Remove` ("−") as they are, but the point bar already uses "−" for "Lower" |
  | The point bar's "Lower" and "Raise" | `Remove` ("−"), `Add` ("+") | reused |
  | The point bar's "Earlier" and "Later" | `ArrowLeft`, `ArrowRight` | reused |
  | The lane's Close | `Close` | reused |
  | The lane's menu | `MoreVert` | reused |
  | The ring of "Record moves" | drawn, as `ArmButton` and `RecordButton` draw theirs, in the record colour | no glyph |

  Both fetched files come from the pinned commit through `tools/fetch-material-symbols.sh`
  and are in `IconAssetsTest`'s list.
- **T005** `src/automation/*.cpp` is globbed into the engine and built at `-O2`;
  `strip_automation.cpp` (empty until T036) is in the trace poison's real-time list; the eight
  test files are in the test list. Seven of them hold one hidden case (`[.][pending]`), which
  no run counts, until their tasks fill them.
- **T007** `automation_timing_test.cpp`: "a project without automation is bit-exact to
  revision 12". Two renders of two seconds, each at block sizes 96, 256, 1 024 and 4 096: 014's
  guard arrangement with a drum track (a swung two-bar pattern of five sounds at three levels,
  one sound muted), and the same with the stretched clip and the engine's five effects on the
  master. A second case shows that the drum track is in the render (the same arrangement
  without its table gives other bits). The eight checksums are in
  `engine/tests/fixtures/revision12_checksums.h`, recorded from the engine's sources of
  `889cd74b` with Apple clang 21.0.0 (clang-2100.5.3.3) on macOS 27.3. Seen failing first with
  the checksums unrecorded (row 5 below), then green (row 6).
- **T006** `AutomationCopyTest` holds every string of contracts/automation-ui.md §12, §5 and
  §7, the notices, the steps, the shortcut group and the four rejections' texts, and with them
  the shape of `AutomationCopy`. It names types that arrive with T024 to T031, so the shared
  UI's tests do not compile from this commit until T031, as the task list plans; the core's,
  the data's and the engine's lanes are not affected.
- The red states of T002 to T004 were compile failures (an enum entry, a constant or a size
  that did not exist yet) and were not run as such; their tests were written before the code.
- Lanes after the setup: `engineHostTest` 613 of 613; `checkAndroidHost` green, no warning
  shown; `python3 -m unittest discover -s app/tools/tests` 80 tests OK.
- **A failure that comes with the base, not with this feature**: `cd app/perf && uv run pytest`
  gives 473 passed, 1 skipped, 1 failed: `test_inject.py::test_shipped_patches_apply_to_this_repository`.
  `regressions/r1-startup.patch` adds an `init()` to `iOSApp.swift`, which has had one of its
  own since the crash-reporting change (`b008d337`, in `main`), so the patch no longer
  applies. Nothing of 015 touches either file. It is repaired where the pipeline's suite
  becomes this feature's gate (T136, T139), or earlier if the owner wants it on `main`.

## Targets on 2026-12-22 (quickstart §2)

| Target | State at the start | Note |
|---|---|---|
| Pixel 6 Pro (`19021FDEE001AH`) | attached by USB | not touched: the owner said the physical devices follow the emulator work, and the phone may belong to the 014 session |
| Pixel 7 Pro, Pixel Tablet, OPPO CPH2239, Redmi Note 5 | not attached | the owner connects the phones after the emulator work |
| `Tembra_Desktop_API37` (`emulator-5582`) | running since 11:05, not started by this session, with another build of `com.tembraaudio` in front | not this session's to shut down; asked for before it is used |
| `Tembra_Desktop_API34`, Pixel 9 Pro Fold emulator | AVDs present, not running | started one at a time for their lanes, shut down after |
| iPhone 18 Pro, iPad Pro 13-inch (M5), iPad Pro 11-inch (M5), iPhone Duo simulators | present, shut down | booted for their lanes, shut down after |
| iPhone 14 (physical, iOS) | paired, available | release build, perf session and the listening steps with the owner, after the emulator work |

No emulator is created for this feature. The SD card (`/Volumes/External`) is mounted. Xcode
27.3.

## Readings that wait for the owner's word (the analysis of 2026-12-22; T061, T159)

The analysis chose these four by itself. Each is built as written here and is to be confirmed
or reversed by the owner:

1. **The tint under a volume curve** runs down to the lane's foot (FR-014); only the two
   centred settings, pan and an equaliser band's gain, are tinted towards the default's line.
   Shown with the first captures (T061).
2. **A pass goes on in the background** (FR-036): when the app leaves the foreground, playback
   and the pass that is being written continue; the pass ends when playback pauses, stops or
   reaches its end.
3. **"Turn on" works whatever was edited since** (FR-041): the notice's action switches on
   those of its settings that still have a curve that is off, also after other edits.
4. **A pass onto a full curve is left unwritten** (the spec's Edge Cases): when the points
   outside the written stretch already fill the curve's 4,000, the setting is not written and
   the limit's message is shown.

Two wordings the copy's test (T006) had to settle where the documents give a format and no case,
also for the owner to confirm or change:

5. **Two settings of two rows are counted.** "Automation off: Volume and Pan, Track 1" names
   one row, so two settings that do not share theirs (a pass over two tracks' faders) read
   "Recorded: 2 settings", as more than two do.
6. **The master volume is named with its row like every other setting**: "Automation off:
   Master volume, Master", "Undone: Master volume automation, Master" (the formats of
   contracts/automation-ui.md §12 with the row's name "Master").

A reading the model had to settle (T026):

7. **Which settings an effect "is not using"** (FR-050). The spec names two: a band's gain
   while the band is a cut, and a delay's free time while "Sync" is on. `EffectSetting.usedBy`
   holds exactly those two. A notch's gain and a shelf's or a cut's width are not read by their
   band either, but the spec does not name them and the copy has only "this band is a cut", so
   their curves keep playing into a parameter the band does not read (no sound changes) and
   their lanes show no notice. To be confirmed, or widened with a wording for each.

What else stays the owner's: the look of the lane, the points, the marks and the point bar on
the first build (T061, T159) and the Stitch upload (T160).

## Phase 2, the model and the session (T008 to T042, 2026-12-22)

What was built as written is in the tasks. What differs from a document's wording, or was
decided where the documents leave room:

| Where | What was done | Why |
|---|---|---|
| The forgiving read (data-model §1.7) | The holders' serialisers in `:shared:core` mend a curve as it is read (`AutomationCurve.clamped`); `ProjectValidator` only describes the rules | A document's curve is then valid before anything else sees it, and `:shared:data` needs no second pass |
| `AutomationCurve` | Its constructor accepts anything and never throws; `holds(scale)` and `clamped(scale)` say and make what a document may hold | The reader and the editor both need a curve that is not valid yet |
| A read curve | A point whose place or value is no number is dropped; of two curve objects for one known setting the first is read; a curve without `on` is malformed | data-model §1.7 names the mending and leaves these three cases open |
| An unknown effect's `automation` | Kept as it was read, and it does not raise the document's version by itself | Nothing of this version is in it |
| Pan and master volume from a curve | The value taken when a curve is switched off or cleared is rounded to the nearest whole number | Both are whole numbers in the document |
| `AutomationSplice`, `PointPlacement` | The splice compares places exactly; a placement's neighbours are given as (place, full), and a tie between a grid line and a neighbour follows `Snap` | The documents give the rules and no representation |
| A bend outside 0…1 | Cannot be constructed (`Bend` holds both inside), so `AutomationOutOfRange` is never answered for a bend | The refusal is unreachable rather than tested |
| `AddAutomationPoint` | Beside a point at the same place the new one is the later of the two and takes that point's bend; a place that is negative or no number is refused with `AutomationOutOfRange` | data-model §1.8 gives the common case |
| `AutomationMark`, `AutomationNotice` | Created with T031, because T006's copy test names both; T052 and T069 find them present | A test that does not compile holds nothing |
| The copy | An unknown knob's key reads "Setting"; an empty notice counts "0 settings"; `points(1)` is "1 point" | Not reachable through the screens, but the functions are total |
| The seam's answers | `setAutomation` and `setAutomationTable` return nothing, as the drums' calls do; the two native facades keep `internal setAutomationResult` and `setAutomationTableResult` for the device tests; `FakeAudioEngine` applies the engine's argument rules and lists what it refused | The session never branches on a refusal, the crossing's tests must see each code |
| iOS (T040) | The curves and points are written as typed fields into native-heap arrays the facade keeps and replaces by larger ones, not into pinned Kotlin arrays | cinterop gives the structs as types; a pinned byte array would need the offsets by hand |
| A host test beyond the list | `AutomationBufferTest` holds the Android buffers' layout (32 and 24 bytes, every offset, the order of a table's points, growth) on the JVM | The layout is otherwise seen only on a device |
| **A paired table goes before its arrangement** (contracts/document-and-session.md §5) | For an edit that moves the tracks, the session sends `setAutomationTable(all, withNextArrangement = true)` just before `setArrangement`, as it sends the drum table. The contract's table says "as today, then" | The engine stamps a paired table with the serial of the next arrangement published (ABI 13, renderer rule 1): sent after its arrangement it would wait for one that does not come |
| **Undo, redo** (the same table's last row) | The table goes last and unpaired, after every value the step restored (rule 2), unless the step changed the tracks' order: then it is paired before the arrangement, and sent once more afterwards when an effect that came back has a curve (its handle exists only then) | "restore, then a paired table" cannot be met for the same reason, and an effect's curve needs the handle `restore` creates |
| **A transport that opens** | The strips' curves go paired with the first arrangement; the knobs' curves follow in a second table once the racks are bound, which happens off the caller's thread | An effect's handle does not exist before |
| **A table equal to what the engine holds is not sent** | `AddTrack` at the end, `AddEffect`, `MoveEffect` and an undo that touched no curve send no table; a project without a curve never makes an automation call | Rule 3 and research R13 ("the smallest update"); the engine's entries are by index and handle, which these leave as they are |
| The plain value (rule 2) | Sent whenever a playing curve leaves by one of automation's own edits, and also when such an edit changed the stored value of a curve that was not playing (off, or of a setting its effect does not use) | The second case is not in the table; without it the engine would keep the old value behind |
| The audible place (§8) | `audiblePositionSeconds` through the project's tempo while the project plays, the stopped playhead otherwise; `ProjectSession.audiblePosition()` gives it to the callers that make `at` | The edits are built by the screens' controllers, so the session offers the place instead of filling it in |
| `AutomationTelemetry` | A reader keeps its curve until the project is another object, so a read allocates nothing; `AutomationTelemetryAllocationTest` (JVM) holds that, beside `AutomationTelemetryTest` | T023 asks that neither read allocates; `commonTest` cannot measure it |
| `held` | `AutomationMapper.playing` takes the settings a hand is writing; the sync passes none until the recorder exists (US2) | The recorder's task wires it |

Not seen red first: the tests of T009 to T015 and T023 were written together with their code
(some after it), so their red state is by construction and was not observed. The exceptions are
T006 and T007, which were red before their code, and the failures in the table below.

## Gradle runs (through `gradle-run`, workflow `3af576824835b5133fe157745afb3d81`)

Every Gradle command of this feature, in order, with the question it answered. Broad lanes are
run by a read-only owner agent; the main agent runs the narrow ones. From the worktree's root
the wrapper is given `./app/gradlew -p app …`.

| # | Log | Scope | Question | Command | Answer |
|---|---|---|---|---|---|
| 1 | 0001 | broad | Does engineHostTest (Catch2, host) pass on the merged 014 base before any 015 change? | `engineHostTest --warning-mode all` | BUILD FAILED in 9 s while configuring: "Android SDK not found: set sdk.dir in app/local.properties or ANDROID_HOME". No test ran. Fixed by creating the git-ignored `app/local.properties` |
| 2 | 0002 | broad | the same | `engineHostTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 25 s; 611 tests, 0 failed; no warning shown |
| 3 | 0003 | broad | Does checkAndroidHost (JVM lane) pass with zero warnings on the merged 014 base before any 015 change? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL in 29 s; no failed task; no warning shown (71 executed, 41 from cache, 9 up to date) |
| 4 | 0004 | targeted | Does generateTraceNames rewrite tembra_trace_names.h for the 87 catalogue lines? | `:shared:engine:generateTraceNames -Ptembra.updateTraceNames=true --warning-mode all` | BUILD SUCCESSFUL in 1 s; the header holds 87 names |
| 5 | 0005 | targeted | With the automation sources and test files in the list, does engineHostTest build, and is the only failing test T007's bit-exact case whose checksums are not recorded yet? | `engineHostTest --warning-mode all` | Built; FAILED as expected: eight failed checks, all at `automation_timing_test.cpp:190` (the checksum of each block size of both renders), nothing else |
| 6 | 0006 | targeted | With T007's checksums recorded, does engineHostTest pass in full (the 611 earlier tests, the guard's two cases, trace_poison with strip_automation.cpp, the trace name count of 87)? | `engineHostTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 15 s; 613 tests, 0 failed; no warning shown |
| 7 | 0007 | targeted | Does checkAndroidHost pass with zero warnings after T002 to T004 (65 sections, 22 counters, 87 lines; 166 anchors; the eight automation sizes; the two new glyphs)? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL in 20 s over the five modules; no warning shown (27 executed, 84 up to date) |
| 8, 9 | 0008, 0009 | targeted | Does `:shared:core`'s host lane pass with the bend, the curve and the scales (T009, T010, T025, T026)? | `:shared:core:checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL both times, no warning shown; the second after the fixtures' cases were added |
| 10 | 0010 | targeted | What does the encoder write for the version-3 golden document? | one test of `:shared:data` that printed it, removed afterwards | The golden file of T012 |
| 11, 12 | 0011, 0012 | targeted | Do `:shared:core` and `:shared:data` pass with the holders and format version 3 (T012, T027)? | `:shared:core:checkAndroidHost :shared:data:checkAndroidHost --warning-mode all` | FAILED twice on expectations of existing tests that the new fields changed (`CountInSerializerTest`, `ProjectDocumentCodecTest`'s field order) |
| 13 | 0013 | targeted | the same, with those expectations brought up to the new fields | the same | BUILD SUCCESSFUL, no warning shown |
| 14, 15 | 0014, 0015 | targeted | Does `:shared:core` pass with the lookups, the splice and the placement (T011, T028)? | `:shared:core:checkAndroidHost --warning-mode all` | FAILED twice on the new tests' own expectations (hand-computed values) |
| 16 | 0016 | targeted | the same | the same | BUILD SUCCESSFUL, no warning shown: `ProjectAutomationTest` 13, `AutomationSpliceTest` 15, `PointPlacementTest` 8 |
| 17 | 0017 | targeted | Does `:shared:core` pass with the seven edits and the hand-over (T013, T014, T029, T030)? | `:shared:core:checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning shown: `AutomationEditorTest` 25, `AutomationHandOverTest` 8, `AutomationClipIndependenceTest` 2 |
| 18 | 0018 | targeted | Do 200 random automation edits and their undos return the first document (SC-008)? | `:shared:data:checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning shown: `AutomationRandomEditsTest` 1 |
| 19 | 0019 | targeted | Do `:shared:core` and `:shared:ui` pass with the named change and automation's words (T015, T031)? | `:shared:core:checkAndroidHost :shared:ui:checkAndroidHost --warning-mode all` | FAILED: `NO_ELSE_IN_WHEN` at `DrumsEngineSync.kt:123`, whose `when` over the edits lacked the seven new ones (so did `EffectsEngineSync`'s) |
| 20 | 0020 | targeted | the same | the same | BUILD SUCCESSFUL in 15 s, no warning shown: `AutomationCopyTest` 26 (red since T006), `ProjectChangeAutomationTest` 8; the UI lane 1 159 tests, 0 failed |
| 21 | 0021 | targeted | Does a bend read and cut without allocating (`CurveAllocationTest`'s new case)? | `:shared:ui:testAndroidHostTest --tests audio.tembra.ui.curve.CurveAllocationTest --warning-mode all` | BUILD SUCCESSFUL: 8 of 8 |
| 22 | 0022 | targeted | Do the host lanes of `:shared:engine` and `:shared:ui` pass with the automation seam, the fake's automation half and the Android buffer (T022's fake half, T038, T039's Kotlin)? | `:shared:engine:checkAndroidHost :shared:ui:checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL in 16 s, no warning shown: `FakeAudioEngineAutomationTest` 11, `AutomationBufferTest` 5 |
| 23 | 0023 | targeted | Does the UI lane pass with the mapper, the engine sync and the telemetry in the session (T023, T041, T042)? | `:shared:ui:checkAndroidHost --warning-mode all` | FAILED to compile the tests: an import of `replacingAt`, which is a member of the list |
| 24 | 0024 | targeted | the same | the same | FAILED: nine cases of `AutomationEngineSyncTest`. One cause for eight: a project that is being opened is not the history's yet, so the knobs' table after the racks were bound was not sent. The ninth expected the master at 100 %, the project's default is 80 % |
| 25 | 0025 | targeted | the same, with both corrected | the same | FAILED: `AutomationTelemetryAllocationTest` read −16 bytes, the meter's own slack; the test now allows the slack `CurveAllocationTest` allows and has a case that shows the meter sees a reader made for every read |
| 26 | 0026 | targeted | Do the host lanes of the four shared modules pass with the session's automation and no warning? | `:shared:core:checkAndroidHost :shared:data:checkAndroidHost :shared:engine:checkAndroidHost :shared:ui:checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning shown: `AutomationMapperTest` 15, `AutomationEngineSyncTest` 21, `AutomationTelemetryTest` 8, `AutomationTelemetryAllocationTest` 3 |
| 27 | 0027 | targeted | Would compiling `:shared:engine`'s iOS Kotlin build the C++ engine (dry run)? | `:shared:engine:compileKotlinIosSimulatorArm64 :shared:engine:compileTestKotlinIosSimulatorArm64 --dry-run --warning-mode all` | Yes (`buildEngineIosSimulatorArm64` comes first), so the iOS half of T040 is compiled once the engine's C++ is complete |
| 28 | 0028 | targeted | Does compiling `:shared:ui`'s device-test Kotlin (the `uiTest` sources) build the C++ engine (dry run)? | `:shared:ui:compileAndroidDeviceTest --dry-run` | No native task in the list |
| 29, 30 | 0029, 0030 | targeted | Do the lane's state types (T052), the UI mapper and the strip model compile? | `:shared:ui:compileAndroidHostTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | FAILED once (a missing import), then BUILD SUCCESSFUL, no warning shown |
| 31 | 0031 | broad | Does engineHostTest pass in full with the engine's automation under ABI 13 (T016 to T021, T032 to T037)? | `engineHostTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 19 s; 673 tests, 0 failed; no compiler warning in the log |
| 32, 33 | 0032, 0033 | targeted | Do the seam's iOS actual, its iOS tests and its Android device tests compile against the ABI 13 header, and does the JNI library build (T039, T040)? | `:shared:engine:compileKotlinIosSimulatorArm64 :shared:engine:compileTestKotlinIosSimulatorArm64 :shared:engine:compileAndroidDeviceTest :engine:android:assembleDebug`, then `:engine:android:externalNativeBuildDebug` | BUILD SUCCESSFUL both; the built library carries the three automation functions |
| 34 | 0034 | targeted | Do `:shared:engine`'s tests pass on the iPhone 18 Pro simulator? | `:shared:engine:checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --warning-mode all` | FAILED: `NativeAudioEngineTest.reportsNameAndVersion` expected ABI 12; both platforms' tests now expect 13 |
| 35, 36 | 0035, 0036 | targeted | the same (35 was piped by mistake, 36 is its standalone repeat with `--rerun-tasks`) | the same | BUILD SUCCESSFUL: `NativeAudioEngineAutomationTest` 5, `FakeAudioEngineAutomationTest` 11 on the simulator. The linker prints "warning: could not open ~/.konan/…/cache/…" lines for the test binary's debug symbols: the machine's Kotlin/Native cache, not this feature's code |
| 37 | 0037 | targeted | Do `:shared:engine`'s device tests pass on the Pixel 6 Pro (T022, T039)? | `gradlew-device.sh 19021FDEE001AH :shared:engine:connectedAndroidDeviceTest --warning-mode all` | FAILED: JUnit 4 refused `NativeAudioEngineAutomationTest` ("Method … should be void": its five cases were written `= runBlocking { … }` and returned a value); the other 26 suites green |
| 38 | 0038 | targeted | the same, with the five cases declared `(): Unit = runBlocking { … }` | the same | BUILD SUCCESSFUL in 134 s, no warning: 27 suites, 176 tests, 0 failed, 0 skipped on the Pixel 6 Pro (API 37); the five automation cases ran against the engine through JNI (0.24 to 0.49 s each) |
| 39 | 0039 | targeted | Do `RowGeometryTest` and the automation store's and controller's tests pass? | `:shared:core:testAndroidHostTest --tests …RowGeometryTest :shared:ui:testAndroidHostTest --tests "audio.tembra.ui.automation.*" --warning-mode all` | `RowGeometryTest` 8 of 8; FAILED in `:shared:ui`: four cases set up wrongly (below) and one warning in a test |
| 40 | 0040 | targeted | the same for `:shared:ui`, the four cases set right | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.automation.*" --warning-mode all` | BUILD SUCCESSFUL, no warning: `AutomationViewStoreTest` 12, `AutomationControllerTest` 19, `AutomationCopyTest` |
| 41 | 0041 | targeted | Does `:shared:ui` compile with Timeline's automation wiring? | `:shared:ui:compileAndroidHostTest --warning-mode all` | FAILED on one line of `AutomationLane.kt`, a file an agent was still writing; nothing of the wiring was named |
| 42 | 0042 | targeted | the same, the agents' three composables on disk | `:shared:ui:compileAndroidHostTest --warning-mode all` | FAILED: a local `alpha` in `TrackLane.kt` hid `Paint.alpha` inside `apply`; renamed `strength` |
| 43 | 0043 | targeted | Do Timeline's, the mixer's and automation's host tests pass with the wiring? | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.timeline.*" --tests "audio.tembra.ui.mixer.*" --tests "audio.tembra.ui.automation.*" --warning-mode all` | 231 tests, 1 failed: `AutomationAllocationTest.aFrameOfASettingWithoutACurveAllocatesNothing`, the lane agent's own, still being written; no warning. `TimelineViewModelAutomationTest` 13, `AutomationControllerTest` 19, `AutomationViewStoreTest` 12, `AutomationCopyTest` 26, `MixerWindowViewModelTest` 4 |
| 44 | 0044 | targeted | Do the host-test and the device-test sources of `:shared:ui` compile? | `:shared:ui:compileAndroidHostTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | FAILED inside Kotlin's incremental compiler ("FqNames can't be derived from DirtyData"), no source named: two builds had compiled into one build directory at once |
| 45 | 0045 | targeted | the same | the same | FAILED on `AutomationLaneGestureTest.kt:176` alone (`vararg` of `Offset`), the lane agent's test in progress |
| 46 | 0046 | targeted | Does `ThinPointsTest` fail against a stub that keeps every point? | `:shared:core:testAndroidHostTest --tests "audio.tembra.core.curve.ThinPointsTest" --warning-mode all` | FAILED as meant: 11 of 14 cases red (the three that hold for any marks stay green) |
| 47 | 0047 | targeted | Does it pass against the reduction? | the same | BUILD SUCCESSFUL, 14 of 14, no warning |
| 48 | 0048 | targeted | Does the thinning allocate nothing after its first use, and do the tokens' and the layout's new cases pass? | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.curve.CurveAllocationTest" --tests "audio.tembra.ui.theme.AutomationTokensTest" --tests "audio.tembra.ui.timeline.TimelineLayoutTest" --warning-mode all` | BUILD SUCCESSFUL, no warning |
| 49 | 0049 | targeted | Do `:shared:ui`'s device-test sources compile? | `:shared:ui:compileAndroidDeviceTest --warning-mode all` | FAILED on `AutomationLaneGestureTest.kt:177` alone, as row 45 |
| 50 | 0050 | targeted | the same, with the gallery's thinning panel | the same | FAILED on one import of mine: `Tempo` lives in `core.metronome`, not `core.project` (`TimelineAutomationTest.kt:32`) |
| 51 | 0051 | targeted | the same | the same | exit 0; the one `w:` line is Kotlin's "Detected multiple Kotlin daemon sessions" (an agent's build beside this one), not a source warning |
| 52 | 0052 | targeted | Does `engineHostTest` pass with the engine agent's final files? | `engineHostTest --warning-mode all` | UP-TO-DATE: Gradle found the engine's sources as they were when the agent's own run passed 680 of 680 with no warning (its workflow, finished) |
| 53 | 0053 | targeted | Does the engine's device test pass on the Pixel 6 Pro with the final engine? | `tools/gradlew-device.sh 19021FDEE001AH :shared:engine:connectedAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 2m 14s, the JNI library rebuilt, no warning |
| 54 | 0054 | targeted | Does the engine's device test pass on all five attached Android devices with the final engine? | `:shared:engine:connectedAndroidDeviceTest --warning-mode all` (bare: every attached device at once) | FAILED on three of five. Pixel 6 Pro and Pixel 7 Pro: every suite green. OPPO: 120 of 176 received, then "Test failed with status -1" on `aToneReportsToneAsSoonAsItsStartReturns`; adb's log has 36 "127.0.0.1:7104: connection terminated: read failed" lines in those two minutes, so the tunnel dropped the phone, not the engine. Pixel Tablet: `TransportTimingEndToEndTest.audibleSecondsFollowWallTimeWithoutStarvation`, "fifo starvation during playback (5 after settling)". Redmi Note 5: the same case, "xruns during playback expected:<0> but was:<1>". Rows 55 and 60 run each device alone |
| 55 | 0055 | targeted | Does the engine's device test pass on the Pixel Tablet alone? | `tools/gradlew-device.sh 127.0.0.1:7103 :shared:engine:connectedAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 2m 39s: the starvation of row 54 did not come back with the tablet run alone |
| 56 | 0056 | targeted | With the infinite-place defect put back, do the new cases fail? | `:shared:core:testAndroidHostTest --tests …AutomationCurveTest :shared:engine:testAndroidHostTest --tests …FakeAudioEngineAutomationTest :shared:data:testAndroidHostTest --tests …AutomationReadingTest --continue --warning-mode all` | FAILED as meant: `aPlaceIsFinite`, `whatADocumentHoldsIsReadForgivingly`, `aPointAtNoFinitePlaceIsDropped`. `:shared:engine:compileAndroidHostTest` did not compile for a reason of the tool's: Kotlin's incremental compiler ("FqNames can't be derived from DirtyData"), gone in the next run |
| 57 | 0057 | targeted | With the fake engine's old rule put back, does its test fail on the place that is not finite? | `:shared:engine:testAndroidHostTest --tests …FakeAudioEngineAutomationTest --warning-mode all` | FAILED as meant: `theEnginesArgumentRulesRefuseACurveAndLeaveTheOneBeforeIt` |
| 58 | 0058 | broad | After the Phase 2 review's fixes, do the host lanes of the four shared modules pass with no warning? | `:shared:core:testAndroidHostTest :shared:engine:testAndroidHostTest :shared:data:testAndroidHostTest :shared:ui:testAndroidHostTest --continue --warning-mode all` | BUILD SUCCESSFUL: core 1 026 tests, engine 118, data 241, ui 1 266, no failure, no warning. It also compiled the mixer window's wiring and `AutomationCopy.pointReadout` for the first time |
| 59 | 0059 | targeted | With the table looked at only when an effect starts or stops using a setting, do the `:shared:ui` host tests pass and do the device tests of `:shared:ui` and `:androidApp` compile? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest :androidApp:compileDebugAndroidTestKotlin --continue --warning-mode all` | exit 0, no warning (`MemoryLeakTest.aLaneOpenedAndClosedIsCollected` compiled for the first time) |
| 60 | 0060 | targeted | Does the engine's device test pass on the Redmi Note 5 alone? | `tools/gradlew-device.sh 127.0.0.1:7105 :shared:engine:connectedAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 2m 22s: 176 tests, 2 skipped, no failure; the xrun of row 54 did not come back |
| 61 | 0061 | targeted | Does the engine's device test pass on the OPPO CPH2239 alone? | `tools/gradlew-device.sh 127.0.0.1:7104 :shared:engine:connectedAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 2m 43s: 176 tests, 1 skipped (`OutputCallbackHintTest`, which needs Android 13), no failure, the connection held |
| 62 | 0062 | targeted | Do the lane's, the header's, the live controls', the Timeline's automation, the curve gallery's and the tooltip screen tests pass on the Pixel 6 Pro, and the host's `PointReadoutTest`? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:testAndroidHostTest --tests "audio.tembra.ui.automation.PointReadoutTest" :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=<the seven classes> --continue --warning-mode all` | BUILD FAILED in 2m 37s: host `PointReadoutTest` 5 of 5; on the phone 92 tests, 10 failures, 7 skipped (`TooltipCoverageTest`, by its own rule: it needs a window of desktop size). The ten are listed under "The lane's screen tests, first runs" |
| 63 | 0063 | targeted | After the tests' corrections, which of the lane's, the header's, the live controls' and the Timeline's automation cases still fail on the Pixel 6 Pro, and what does the header's value text report? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=<the five automation classes> --warning-mode all` | BUILD FAILED in 1m 59s: 72 tests, 2 failures, both `LaneHeaderTest`'s "the value was shortened", now with the layout's figures: a value 138 px wide whose handed-out paragraph is 756 px wide |
| 64 | 0064 | targeted | Do the automation screen tests, the curve gallery's and the tooltip coverage (with an open lane) pass on the Android 17 desktop emulator? | `tools/gradlew-device.sh emulator-5582 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=<the seven classes> --warning-mode all` | BUILD FAILED in 1m 35s: 92 tests, none skipped, 1 failure. The seven `TooltipCoverageTest` cases ran and passed (`timelineWithAnOpenLane` for the first time), `LaneHeaderTest` passed with the new probe. The failure: `LiveControlTest.aMarkChangesNoBoundsAndIsNoTarget`, 64.666664 dp against 64.66667 dp at this density (the same width read from two places); the test now compares whole pixels |
| 65 | 0065 | broad | Is checkAndroidHost green in full with Phase 3 and the thinning in the tree, without a warning? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning: `:shared:core` 1026, `:shared:data` 241, `:shared:engine` 118, `:shared:ui` 1271, `:androidApp` 26, no failure (T043's last third) |
| 66 | 0066 | broad | Are engineHostTest and checkIos on the iPhone 18 Pro simulator green with Phase 3 and the thinning in the tree, without a warning? | `engineHostTest checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --continue --warning-mode all` | BUILD FAILED in 2m 57s. `engineHostTest` up to date (its green run stands for these sources). On the simulator `:shared:core` 1026, `:shared:data` 249, `:shared:engine` 176 green; `:shared:ui` 2716 tests, 2 failures: `TimelineAutomationTest.theRulerTheLaneWithBothStripsAndAnotherRowAreInViewAboveTheTransportBar` (my test measured from the screen's top; its window of 411 by 891 dp is centred on the iPhone's 402 by 874 and begins above it) and `CurveGalleryTest.aDragAcrossTheThinningPlotDrawsAStrokeAndADragAlongItScrollsThePage` (the zigzag's first leg was steep enough to be a drag down the page there: 13 samples, the stroke before it). Both are the tests'; the lane's test measures from its own window now and the zigzag is flatter. The linker's "could not open ~/.konan/.../cache/..." lines of rows 35 and 36 again |
| 67 | 0067 | broad | Is checkIos on the iPhone 18 Pro simulator green after the two tests' corrections? | `checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 2m 5s: `:shared:core` 1026, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 2716, no failure; no compiler warning (the linker's cache lines again) |
| 68 | 0068 | broad | Is checkAndroidDevice green on the Pixel 6 Pro with Phase 3 and the thinning in the tree, without a warning? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --continue --warning-mode all` | BUILD FAILED in 40m 49s. `:shared:core` 1026 and `:shared:engine` 176 green. `:shared:data` 249 tests, 3 failures, all in `AutomationReadingTest`: Android's regular expressions refuse a closing brace that is not escaped (`PatternSyntaxException`), which the JVM and iOS take; the four patterns of that test escape it now. `:shared:ui` 2710 tests, 7 skipped (`TooltipCoverageTest`, by its own `assumeTrue` for a window wide enough: its cases run on the desktop emulator and the tablet), 2 failures: `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` and `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…` (rows 69 and 70). `:androidApp` is not part of this lane |
| 69 | 0069 | targeted | Do ShellPadsTest and PadsSizeMatrixTest pass on the Pixel 6 Pro when run alone? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=audio.tembra.ui.navigation.ShellPadsTest,audio.tembra.ui.pads.PadsSizeMatrixTest --warning-mode all` | BUILD FAILED: 12 tests, the same 2 failures ("the gestures changed neither scroll nor zoom"; "pads.sound.menu.kick is 61 x 63 px, under 44 dp, in 4 beats of 4 steps at 1012.0.dp × 700.0.dp") |
| 70 | 0070 | targeted | Do ShellPadsTest and PadsSizeMatrixTest fail on the Pixel 6 Pro at the last commit `b19d2ccd` too, without Phase 3? | the same task and classes, built from a throwaway detached worktree of `b19d2ccd` in the session's scratchpad (removed afterwards) | BUILD FAILED: 12 tests, the same 2 failures with the same messages. **Both come from the base** (feature 014's tests, whose Pixel 6 Pro half had not been run), not from this feature; see "Two of feature 014's tests fail on the Pixel 6 Pro" below |
| 71 | 0071 | targeted | Do the new cases for the review's findings fail before the fixes (thinning three at one place, the mixer window's tick, the lane's two-finger tap)? | `tools/gradlew-device.sh 19021FDEE001AH :shared:core:testAndroidHostTest --tests …ThinPointsTest :shared:ui:testAndroidHostTest --tests …MixerWindowViewModelTest :shared:ui:connectedAndroidDeviceTest -P…class=…AutomationLaneGestureTest --continue --warning-mode all` | BUILD FAILED, as it should: `ThinPointsTest` 16 tests, 1 failure (three at one place: 6 kept where 4 were due); `MixerWindowViewModelTest` 5 tests, 1 failure (`Pan(0)` where `Pan(50)` was due at beat 4); `AutomationLaneGestureTest` on the Pixel 6 Pro 16 tests, 1 failure ("two fingers on the line, finger 1 lifted first, added a point") |
| 72 | 0072 | targeted | Do ThinPointsTest and SettingScaleTest (core) and MixerWindowViewModelTest and AutomationViewStoreTest (ui host) pass with the review fixes, without a warning? | `:shared:core:testAndroidHostTest --tests …ThinPointsTest --tests …SettingScaleTest :shared:ui:testAndroidHostTest --tests …MixerWindowViewModelTest --tests …AutomationViewStoreTest --warning-mode all` | BUILD FAILED: `SettingScaleTest` 15 green; `ThinPointsTest` 16 tests, 1 failure, the older case of the thousand random walks, which held every point of a shared place to be kept and met three at one place in its first walk. The case follows the new rule now (the first and the last of a place, none between) |
| 73 | 0073 | targeted | The same after the random walks' case follows the first-and-last rule? | the same | BUILD SUCCESSFUL, no warning: `ThinPointsTest` 16, `SettingScaleTest` 15, `MixerWindowViewModelTest` 5, `AutomationViewStoreTest` 12, no failure |
| 74 | 0074 | targeted | Do the lane's screen tests pass on the Pixel 6 Pro with the review fixes? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=AutomationLaneGestureTest,LaneHeaderTest,TimelineAutomationTest,LiveControlTest,AutomationLaneDrawTest,CurveGalleryTest --warning-mode all` | BUILD FAILED in 2m 32s: 91 tests, 1 failure, the new `LaneHeaderTest.aPlayingValueWiderThanTheComposedOneIsGivenItsRoomOnce` ("the playing value has 63 px of the 164 it needs"). The room was given; the test read the node's bounds, which were those of the composed text inside the room, because the value's semantics stood inside the layout that makes the room. The semantics stand outside it now, so the node's bounds are the value's whole place. The two-finger cases, the closing row's case and the gliding value's case passed |
| 75 | 0075 | targeted | Does LaneHeaderTest pass on the Pixel 6 Pro once the value's node bounds are its whole place? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=audio.tembra.ui.automation.LaneHeaderTest --warning-mode all` | BUILD SUCCESSFUL in 42s: 20 tests, no failure, no warning |
| 76 | 0076 | broad | Is checkAndroidHost green in full with the Phase 3 review's fixes in the tree, without a warning? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning: `:shared:core` 1030, `:shared:data` 241, `:shared:engine` 118, `:shared:ui` 1272, `:androidApp` 26, no failure |
| 77 | 0077 | broad | Is checkIos green on the iPhone 18 Pro simulator with Phase 3 and its review's fixes? | `checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL: `:shared:core` 1030, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 2723, no failure. The log's only "warning:" lines are the linker's about the `~/.konan` cache (object files built for a newer simulator than the link targets), as in the runs before; none from Kotlin or Gradle. The simulator was booted by the lane and shut down after it |
| 78 | 0078 | broad | Is checkAndroidDevice on the Pixel 6 Pro green with Phase 3 and its review's fixes, apart from the two feature-014 cases that fail at the last commit too? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --continue --warning-mode all` | BUILD FAILED in 40m 59s, by those two alone, no warning: `:shared:core` 1030, `:shared:data` 249 (`AutomationReadingTest` 12, green since `19912ddf`), `:shared:engine` 176 (`NativeAudioEngineAutomationTest` 5), all green; `:shared:ui` 2717 tests, 7 skipped (`TooltipCoverageTest`, a phone has no hover), 2 failures: `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` and `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…`, the base's (rows 69 and 70). No touch left down (`dumpsys input`) |
| 79 | 0079 | targeted | Do the Phase 4 host tests (AutomationViewStoreTest, AutomationRecorderTest, AutomationNoticeTest, AutomationControllerTest) compile and pass, without a warning? | `:shared:ui:testAndroidHostTest --tests …AutomationViewStoreTest --tests …AutomationRecorderTest --tests …AutomationNoticeTest --tests …AutomationControllerTest --warning-mode all` | BUILD FAILED in 13 s at `:shared:ui:compileAndroidHostTest`: the four modules' main code compiled at the first try; `AutomationTelemetryAllocationTest` gives the telemetry's place as a trailing lambda, which the new last parameter `written` took. `place` is the last parameter again |
| 80 | 0080 | targeted | the same | the same | BUILD SUCCESSFUL, no warning: `AutomationControllerTest` 24, `AutomationViewStoreTest` 15, `AutomationNoticeTest` 3, `AutomationRecorderTest` 25, no failure |
| 81 | 0081 | targeted | Does AutomationRecorderTest fail when the recorder no longer takes a volume move (a check that the tests bite, since they passed at their first run)? | `:shared:ui:testAndroidHostTest --tests …AutomationRecorderTest --tests …AutomationNoticeTest`, with `is SetGain -> edit` in `AutomationRecorder.take` for this run only | BUILD FAILED, as it should: 14 of the recorder's 25 cases and the notice's wording case fail. The line was put back (the file is the one of row 80, compared) |
| 82 | 0082 | broad | Is checkAndroidHost green with the Phase 4 session, recorder and controller in the tree, and do the device tests (ControlMenuTest among them) compile, without a warning? | `checkAndroidHost :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD FAILED by one test: `:shared:ui` 1 308 tests, 1 failure, `AutomationToolkitOnlyTest.nothingIsMeasuredOrInterpolatedBesideTheToolkit`, which found `getDistance()` in the new `ControlMenu.kt` (a held finger's stray past the slop). The other modules green; `:shared:ui:compileAndroidDeviceTest` compiled, no warning. The stray is now measured along each axis, as the controls' own drags begin |
| 83 | 0083 | targeted | Does AutomationToolkitOnlyTest pass with the per-axis stray check, and does ControlMenuTest pass on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:testAndroidHostTest --tests …AutomationToolkitOnlyTest :shared:ui:connectedAndroidDeviceTest -P…class=audio.tembra.ui.automation.ControlMenuTest --continue --warning-mode all` | BUILD SUCCESSFUL, no warning: `AutomationToolkitOnlyTest` 6, `ControlMenuTest` 13 on the Pixel 6 Pro, no failure |
| 84 | 0084 | targeted | Do the app's own device tests (the shell's and MemoryLeakTest with its wait for the closed lane) pass on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --warning-mode all` | BUILD SUCCESSFUL, no warning: 58 tests in 20 classes, no failure; `MemoryLeakTest` 6 (the lane opened and closed among them). The run uninstalls the app from the phone |
| 85 | 0085 | targeted | Does RackControllerTest pass with the adjust edit naming the settings the hand changed? | `:shared:ui:testAndroidHostTest --tests …effects.RackControllerTest --warning-mode all` | BUILD SUCCESSFUL in 13 s, no warning, no failure |
| 86 | 0086 | targeted | Do the shared UI's main, host test and device test sources compile with the controls wrapped in their menus? | `:shared:ui:compileAndroidHostTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | BUILD FAILED in 19 s: Kotlin's incremental compiler stopped with its own internal error ("FqNames can't be derived from DirtyData.dirtyLookupSymbols"), no error of the sources |
| 87 | 0087 | targeted | Do the host test sources compile when the task is rerun from scratch, after that internal error? | `:shared:ui:compileAndroidHostTest --rerun --warning-mode all` | BUILD SUCCESSFUL, no warning |
| 88 | 0088 | targeted | Do the shared UI's host tests pass with the controls wrapped in their menus, and do the device tests compile? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL, no warning: 1 316 tests, no failure |
| 89 | 0089 | targeted | On the Pixel 6 Pro, do the control menu, live control, knob, pan knob, fader, mixer, effect card, track header and track settings UI tests pass with the controls wrapped in their menus? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=<19 classes> --warning-mode all` | BUILD SUCCESSFUL in 7 m 12 s, no warning: 271 tests in 19 classes, no failure; no touch left down afterwards |
| 90 | 0090 | targeted | Do the main and host-test sources compile without warnings after T073's edits? | `:shared:ui:compileAndroidHostTest --warning-mode all` | BUILD FAILED: "No value passed for parameter 'place'" in three tests that give `AutomationTelemetry` its place as a trailing lambda; the new `writing` parameter had been put after it. Moved before `place` |
| 91 | 0091 | targeted | the same, with the device tests | `:shared:ui:compileAndroidHostTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 18 s, no warning |
| 92 | 0092 | targeted | Do the seven JVM classes touched by T066's remainder pass? | `:shared:ui:testAndroidHostTest --tests <seven classes> --warning-mode all` | BUILD FAILED by two of 121, both the tests' own: a case expected one place on a curve that has two points already, and the mixer window's case ended on a state change it did not drain (its fixture takes the main dispatcher away inside the test) |
| 93 | 0093 | targeted | Does the whole `:shared:ui` host suite pass without warnings after T073's view-model side and T066's new cases? | `:shared:ui:testAndroidHostTest --warning-mode all` | BUILD SUCCESSFUL, no warning: 1 329 tests, no failure (13 new; `AutomationToolkitOnlyTest` 6) |
| 94 | 0094 | targeted | Do the main, host-test and device-test sources compile without warnings after T067's UI tests? | `:shared:ui:compileAndroidHostTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL in 18 s, no warning |
| 95 | 0095 | targeted | Do T067's UI classes (lane header, lane draw, Timeline automation, Show automation, lane gestures, the Timeline's messages) pass on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=<six classes> --warning-mode all` | BUILD FAILED in 2 m 28 s, no warning: 88 tests, 6 failures, all the tests' own. Four cases of `ShowAutomationTest` asked for the setting's name as the whole description (the flows had worked: the lane stood on Pan and on Volume); its short-window case looked for a pan knob the short sheet's strips do not have; `LaneHeaderTest`'s playing-value case still set the strip at 200 dp, where four controls leave the name nothing. `AutomationLaneDrawTest` (with the three new cases of the stretch), `TimelineAutomationTest` (with the five new ones), `AutomationLaneGestureTest` and `ShowTimelineMessageTest` green |
| 96 | 0096 | targeted | Do LaneHeaderTest and ShowAutomationTest pass with those three corrections? | the same with two classes | BUILD FAILED: 33 tests, 1 failure (`LaneHeaderTest` 28 green). In the 740 × 360 dp window a secondary click on the first strip's fader opened no menu |
| 97 | 0097 | targeted | Does it pass when the short window's case takes a strip that lies inside the screen? | the same with `ShowAutomationTest` | BUILD FAILED: no fader of the four strips was found inside the screen |
| 98 | 0098 | targeted | With the short window's navigation in a rail, and if not, where are the faders? | the same | BUILD FAILED, with the answer: the sheet is 644 by 115 dp (from 133 to 248 dp of the 360), and every strip's fader is clipped away whole (bounds 0, 0, 0, 0). See "The mixer sheet in a 740 × 360 dp window" below |
| 99 | 0099 | targeted | Does ShowAutomationTest pass with the short window's request made through the controller's command? | the same | BUILD SUCCESSFUL in 31 s, no warning: 5 tests, no failure; no touch left down |
| 100 | 0100 | targeted | Does MemoryLeakTest, with the nested screen left through "Show automation", pass on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest -P…class=audio.tembra.android.MemoryLeakTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 16 s, no warning: 7 tests, no failure (the new case 10 s: the track's menu, Settings, a touch held on the pan control, "Show automation", the lane, Close) |
| 101 | 0101 | targeted | Is the `:shared:ui` host suite still green, without a warning, with T067's tests and the header's reordered modifiers in the tree? | `:shared:ui:testAndroidHostTest --warning-mode all` | BUILD SUCCESSFUL, no warning: 1 329 tests, no failure |
| 102 | 0102 | targeted | Does the debug app build and install on the Pixel 6 Pro, for the walk by hand of quickstart §5 and §6? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL, no warning (commit `be1428ed`) |
| 103 | 0103 | targeted | Do the rack's cases pass with a card's values on show beside its stored settings, and does the device test source set compile? | `:shared:ui:testAndroidHostTest --tests …RackControllerTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | BUILD SUCCESSFUL, no warning: `RackControllerTest` 64, no failure, the three new cases among them |
| 104 | 0104 | targeted | Do the session, automation, rack and Timeline automation host tests pass with the Phase 4 review's changes? | `:shared:ui:testAndroidHostTest --tests …session.* --tests …automation.* --tests …RackControllerTest --tests …TimelineViewModelAutomationTest :shared:ui:compileAndroidDeviceTest --warning-mode all` | BUILD FAILED in 13 s: one test line still built a `ShowRequest` from two places (the main source set compiled) |
| 105 | 0105 | targeted | The same, with that line corrected | the same | BUILD SUCCESSFUL, no warning: 487 tests, no failure (`AutomationRecorderTest` 33, `AutomationAllocationTest` 8 with the live control frame and the writing frame, `AutomationNoticeTest` 4, `AutomationControllerTest` 26) |
| 106 | 0106 | targeted | A proving run: with the recorder's fixes put back to the old lines, which recorder cases fail? | `:shared:ui:testAndroidHostTest --tests …AutomationRecorderTest --warning-mode all` | BUILD FAILED, as it should: five of 33 (the three seek cases, the full curve's second notice, the full curve's notice after "Recorded"). The two cases for a hand that was down before Play passed against the old lines, so they proved nothing yet |
| 107 | 0107 | targeted | A proving run: with those two cases sharpened (no curve sent while the hand rests, the value on show past the return) and the grip forgotten again, do they fail? | the same | BUILD FAILED, as it should: those two of 33, each on "the stretch ended under a hand that still holds it" |
| 108 | 0108 | targeted | Before the recorder thins the lines beside a capped bar again: does the calm-beside-busy case fail? | the same | BUILD FAILED, as it should: that one of 34 ("at beat 2.90625, in a calm bar, the curve is at 0.5091906 of the travel and the hand was at 0.5192703") |
| 109 | 0109 | targeted | With those lines thinned again, do the session, automation, rack and Timeline automation host tests pass, and does the device test source set compile? | as row 104 | BUILD SUCCESSFUL, no warning: 488 tests, no failure (`AutomationRecorderTest` 34) |
| 110 | 0110 | targeted | On the Pixel 6 Pro, before the value's room is constant: do the strip's two new cases fail while the other touched UI classes pass? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=…LaneHeaderTest,…LiveControlTest,…ShowAutomationNoticesTest,…ControlMenuTest,…AutomationLaneDrawTest,…EffectCardTest,…ShowAutomationTest,…TimelineAutomationTest --warning-mode all` | BUILD FAILED: 112 tests, four failures. The strip's two new cases, as they should ("the parts' places with −∞ on the button, after +0.0dB"); `LiveControlTest`'s new case for the value under a knob (0.31 of the pixels differ: looked into at row 111); and `TimelineAutomationTest` named in the wrong package, so not run. Green: `ControlMenuTest` 16 with the mouse's case, `AutomationLaneDrawTest` 15, `ShowAutomationNoticesTest` 5, `EffectCardTest` 17, `ShowAutomationTest` 5, `LaneHeaderTest` 28 of 30, `LiveControlTest` 22 of 23. No touch left down |
| 111 | 0111 | targeted | On the Pixel 6 Pro, with the value's constant room: do `LaneHeaderTest`, `ControlMenuTest` and `TimelineAutomationTest` pass, and what do the two captures of `LiveControlTest`'s case for the value under a knob look like? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=…LaneHeaderTest,…LiveControlTest,…ControlMenuTest,…automation.TimelineAutomationTest --warning-mode all` | BUILD FAILED: 89 tests, one failure. Green: `LaneHeaderTest` 30 (the strip's two cases with them), `ControlMenuTest` 16 (the regions' owner now stored by `onPlaced`), `TimelineAutomationTest` 20. `LiveControlTest` 22 of 23: the case's two captures, written into its message as a picture of signs for this one run, showed the playing "1.4 kHz" drawn 20 px to the left of the composed one and cut at its room's edge, the "1" gone. A defect of the new code, not of the test: the value's draw block stood inside the layout that gives a longer value its room, so it measured the middle from the composed words' width. No touch left down |
| 112 | 0112 | targeted | On the Pixel 6 Pro, with a playing value drawn in its whole room (the draw outside the layout): do `LiveControlTest`, `LaneHeaderTest` and `EffectCardTest` pass? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=…LiveControlTest,…LaneHeaderTest,…EffectCardTest --warning-mode all` | BUILD FAILED: 70 tests, one failure. Green: `LaneHeaderTest` 30, `EffectCardTest` 17. `LiveControlTest` 22 of 23: the same case, now 0.12 of the pixels (0.31 before), so the value is no longer cut; what was left went at row 113 |
| 113 | 0113 | targeted | On the Pixel 6 Pro, with the playing words under a knob measured in the composed text's own alignment: does `LiveControlTest` pass? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -P…class=…LiveControlTest --warning-mode all` | BUILD SUCCESSFUL: 23 tests, no failure. The case carried a measuring probe in its message for this run; it passed, the probe was taken out again and the file is as it was before row 111. No touch left down. `LaneHeaderTest` and `EffectCardTest` have not run again since this last change (it touches the centred value alone, which the lane's header does not use) |
| 114 | 0114 | targeted | Does the debug app, with the review's fixes, the value's room and the drawn value's fix, build without warnings and install on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL, no warning; installed and started. The walk by hand of quickstart §6 steps 6 to 8 on this build is still to do |
| 115 | 0115 | broad | Does the whole Android host lane pass with no warning at commit `251f60eb` (T074)? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL, no warning: `:shared:ui` 1 341 tests and `:androidApp` 26, no failure, none skipped; `:shared:core`, `:shared:engine` and `:shared:data` up to date from their last green runs (their sources had not changed) |
| 116 | 0116 | targeted | A proving run before the thinning's new rule: do the new cases for a slow hand's small stairs fail, and only those? | `:shared:core:testAndroidHostTest --tests …ThinPointsTest :shared:ui:testAndroidHostTest --tests …AutomationRecorderTest --continue --warning-mode all` | BUILD FAILED, as it should: `ThinPointsTest` 5 of 18, the new and the rewritten cases ("stairs of 0.004 under a tolerance of 0.009 expected:<2> but was:<128>"); `AutomationRecorderTest` 1 of 36 ("a steady four-bar fade keeps two to eight points, kept 257"). The case for a value that stood and then jumped far passes on the old lines too, as it is meant to |
| 117 | 0117 | targeted | With a pair at one place a sudden change only when it is larger than the tolerance: do the curve tests of `:shared:core` and the session, automation, curve and devtools host tests of `:shared:ui` pass? | `:shared:core:testAndroidHostTest --tests …core.curve.* :shared:ui:testAndroidHostTest --tests …ui.session.* --tests …ui.automation.* --tests …ui.curve.* --tests …ui.devtools.* --continue --warning-mode all` | BUILD FAILED: 613 tests, three failures, each a test that still held the old rule: an endless jump now ends at its two ends (40 expected), the random walks measured a point between the first and the last of one place, and a run of two key steps of half a decibel is now a line (−5.57 dB where −5.5 was asked to the hundredth, 0.1 % of the travel) |
| 118 | 0118 | targeted | The same, with those three tests corrected to the rule | the same | BUILD SUCCESSFUL, no warning: 613 tests, no failure (`:shared:core` curve 156 with `ThinPointsTest` 18; `:shared:ui` 457 with `AutomationRecorderTest` 36) |
| 119 | 0119 | targeted | Does the debug app with the thinning's new rule build without warnings and install on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL, no warning; the fader's ride of row 114's build, repeated on it, is 5 points where it was 25 |
| 120 | 0120 | broad | Does the whole Android device lane pass on the Pixel 6 Pro with the Phase 4 fixes and the thinning's new rule (T074), apart from feature 014's two cases that fail at the base? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --continue --warning-mode all` | BUILD FAILED on those two alone, no warning, 42 min: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 839 with 2 failures (`ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere`, `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…`, both feature 014's and failing at the base) and 7 skipped (`TooltipCoverageTest`, a phone has no pointer); no touch left held on the phone afterwards |
| 121 | 0121 | targeted | Do the app module's own device tests pass on the Pixel 6 Pro with the Phase 4 fixes (T074)? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --warning-mode all` | BUILD SUCCESSFUL, no warning: 59 tests in 20 classes, no failure, 15 skipped (the desktop window's cases, which a phone leaves out: `AndroidWindowCapabilitiesTest` 3, `PointerShapesDesktopTest` 3, `PointerOnDesktopTest` 2, `WindowResizeAudioTest` 2 and one each of `MinimumWindowTest`, `SingleWindowTest`, `WindowForegroundTest`, `FullScreenTest`, `WindowFocusReturnTest`). The run uninstalls the app from the phone, and with it the demo project the walk by hand had drawn on |
| 122 | 0122 | broad | Does the iOS lane pass on the iPhone 18 Pro simulator with the Phase 4 fixes and the thinning's new rule (T074)? | `checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --continue --warning-mode all` | BUILD FAILED on one case, 2 m 44 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249 green; `:shared:ui` 2 845 tests, 1 failure, `ControlMenuTest.aFingerThatMovesAfterTheMenuOpenedClosesItAndTheControlFollows` ("the control's menu is open under a finger that moved on the FADER"). The first run of Phase 4's screen tests on a simulator: rows 78 to 121 ran them on the phone, where the case is green. No warning from Kotlin or Gradle (the linker's lines about the `~/.konan` cache again) |
| 123 | 0123 | targeted | With a probe in that case's message: does the control get the finger's moves at all once its menu is open, on the simulator? | `:shared:ui:iosSimulatorArm64Test --tests …ControlMenuTest -Ptembra.iosSimulator="iPhone 18 Pro" --warning-mode all` | BUILD FAILED on the same case, the other 15 green; the probe read `moves=0, value 0.5 -> 0.5`: under the simulator's test scene an open menu is a layer of the same scene, and the scene gives the control under it no further moves of a touch that was already down. Not the app's doing as far as the test can tell, so the case is held on the app whole instead (the walk below) and the probe is taken out again |
| 124 | 0124 | targeted | Does ControlMenuTest pass on the iPhone 18 Pro simulator now that the held-then-moved case is held only where the test input reaches a control under its menu? | `:shared:ui:iosSimulatorArm64Test --tests …ControlMenuTest -Ptembra.iosSimulator="iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL: 16 tests, 0 failures. The case returns at once on this lane by the trait `testInputReachesAControlUnderItsMenu` (`uiTest/…/automation/TouchUnderAMenu.kt`, false on iOS, true on Android); the walk of `ScreenshotMatrix.swift` holds the rule on the app whole. No Kotlin or Gradle warning; the known `~/.konan` cache lines of the linker |
| 125 | 0125 | targeted | Does ControlMenuTest still pass on the Pixel 6 Pro with the per-platform trait in place (the held-then-moved case runs there)? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=…ControlMenuTest --warning-mode all` | BUILD SUCCESSFUL in 48 s: 16 tests, 0 failures, 0 skipped; no warning; no touch left held (`dumpsys input`) |
| 126 | 0126 | broad | Does the whole Android host lane pass at the end of Phase 4, with the thinning's new rule and the per-platform trait in place (T074)? | `checkAndroidHost --continue --warning-mode all` | BUILD SUCCESSFUL in 6 s (everything compiled by the runs before it; the five test tasks ran): `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui` 1 343, `:androidApp` 26, no failure, nothing skipped; no warning |
| 127 | 0127 | targeted | Do the engine's C++ tests still pass at the end of Phase 4, among them the case that a project without automation is bit-exact to revision 12 (T007)? | `engineHostTest --warning-mode all` | BUILD SUCCESSFUL, both tasks up to date: no engine source has changed since the lane last ran green, so T007 stands as it did |
| 128 | 0128 | broad | Does the whole iOS lane pass on the iPhone 18 Pro simulator at the end of Phase 4, with the per-platform trait in place (T074)? | `checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 1 m 53 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 845, no failure; no Kotlin or Gradle warning; no simulator left booted |
| 129 | 0129 | broad | Does the whole iOS lane pass on the iPad Pro 13-inch (M5) simulator at the end of Phase 4 (a tablet's layout: pinned headers, the lane beside the header column)? | `checkIos -Ptembra.iosSimulator="iPad Pro 13-inch (M5)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 53 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 845, no failure; no warning; no simulator left booted |
| 130 | 0130 | broad | Does the whole iOS lane pass on the iPad mini (A17 Pro) simulator at the end of Phase 4 (a medium window)? | `checkIos -Ptembra.iosSimulator="iPad mini (A17 Pro)" --continue --warning-mode all` | BUILD SUCCESSFUL in 1 m 55 s, the four modules' test tasks ran and passed (their counts were not read before the next lane wrote its own); no warning |
| 131 | 0131 | broad | Does the whole iOS lane pass on the iPhone Duo simulator at the end of Phase 4 (the folding phone)? | `checkIos -Ptembra.iosSimulator="iPhone Duo" --continue --warning-mode all` | BUILD SUCCESSFUL: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 845, no failure; no warning; no simulator left booted |
| 132 | 0132 | broad | Does the Android device lane pass on the Pixel 9 Pro Fold emulator, opened to its inner display, at the end of Phase 4? | `tools/gradlew-device.sh emulator-5554 checkAndroidDevice --continue --warning-mode all` (AVD `Pixel_9_Pro_Fold`, Android 16, `cmd device_state state 2`: 2076 × 2152 px at 390 dpi, about 852 × 883 dp, the Expanded layout with the header column) | BUILD SUCCESSFUL in 17 m 16 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 839 with 7 skipped, no failure (feature 014's two tests that fail on the Pixel 6 Pro pass here); no warning; no touch left down; the posture reset and the emulator shut down afterwards |
| 133 | 0133 | targeted | Do `:shared:ui`'s host tests pass with Phase 5 as written by the helper agents and put together on `015-automation` (`f3e9f6b4`)? | `:shared:ui:testAndroidHostTest --continue --warning-mode all` | BUILD SUCCESSFUL in 18 s: 1 383 tests, no failure, none skipped; no warning |
| 134 | 0134 | targeted | Do the automation package's screen tests pass on the Pixel 6 Pro at `f3e9f6b4`? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation --continue --warning-mode all` | **295 tests, 1 failure**: `PointBarTest.theReadoutIsReadAsTextAndOnce` found the readout twice in the unmerged tree (the node that says it and the text inside it). The thousand gestures, the held touch, the rest on the default, the strip's widths and the Timeline's cases passed; no touch left down |
| 135 | 0135 | targeted | Do `:shared:ui`'s host tests pass with the Phase 5 review's fixes? | as row 133 | **Did not compile**: one new test line asked the project for a track with a function it does not have (`AutomationControllerTest.kt:590`) |
| 136 | 0136 | targeted | The same, the track found by its id | as row 133 | **9 failures**, all in `AutomationControllerTest`, all the tests' own: six moved points in a lane that was not open, which the new rule (only what is selected moves, and a selection stands only in an open lane) refuses; three still held the old behaviour (a point selected during a take, a move of a point other than the selected one, a nudge on a bar grid) |
| 137 | 0137 | targeted | The same, the test bed's move made the lane's own (open lane, selection, move) and the three cases put on the new rules | as row 133 | BUILD SUCCESSFUL in 9 s: 1 389 tests, no failure, none skipped; no warning |
| 138 | 0138 | targeted | Do the automation package's screen tests pass on the Pixel 6 Pro with the Phase 5 review's fixes? | as row 134 | BUILD SUCCESSFUL in 5 m 11 s: 304 tests, no failure, none skipped; no warning; no touch left down |
| 139 | 0139 | broad | Does `checkAndroidHost` pass in full with Phase 5 and its review's fixes, and is T007 still green? | `checkAndroidHost engineHostTest --continue --warning-mode all` | BUILD SUCCESSFUL: `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui` 1 389, `:androidApp` 26, no failure; no warning. `engineHostTest` was up to date from its last green run: Phase 5 changes nothing under `engine/` |
| 140 | 0140 | broad | Does the whole iOS lane pass on the iPhone 18 Pro simulator with Phase 5 and its review's fixes? | `checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 54 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 959, no failure, none skipped; no Kotlin or Gradle warning (the linker's 351 lines about the konan cache, as before); no simulator left booted |
| 141 | 0141 | targeted | Does the debug app build and install on the Pixel 6 Pro for the walk by hand of quickstart §7? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 11 s, installed; no warning |
| 142 | 0142 | broad | Does the Android device lane pass on the Pixel 6 Pro with Phase 5 and its review's fixes, feature 014's two base failures aside? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --continue --warning-mode all` | BUILD FAILED in 44 m 7 s on those two alone: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249 green; `:shared:ui` 2 954 with 2 failures, `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` and `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…`, the two that fail at the base (rows 68 to 70), and 8 skipped (`TooltipCoverageTest`'s, which need a pointer that hovers); no warning; no touch left down |
| 143 | 0143 | targeted | Do the app's own device tests pass on the Pixel 6 Pro with Phase 5? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --continue --warning-mode all` | BUILD SUCCESSFUL in 1 m 18 s: 59 tests, no failure, the desktop window's 15 skipped; no warning. The run removes the app from the phone |
| 144 | 0144 | broad | Does checkIos pass on the iPad Pro 13-inch (M5) simulator with Phase 5 (a tablet's layout)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPad Pro 13-inch (M5)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 32 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 959, no failure, none skipped; no Kotlin warning; no simulator left booted |
| 145 | 0145 | broad | Does checkIos pass on the iPhone Duo simulator with Phase 5 (the fold on iOS)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPhone Duo" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 9 s: the same four counts, no failure; no Kotlin warning; no simulator left booted |
| 146 | 0146 | broad | Does checkIos pass on the iPad mini (A17 Pro) simulator with Phase 5 (a small tablet)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPad mini (A17 Pro)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 10 s: the same four counts, no failure; no Kotlin warning; no simulator left booted |
| 147 | 0147 | broad | Does the Android device lane pass on the Pixel 9 Pro Fold emulator, opened, with Phase 5? | `tools/gradlew-device.sh emulator-5554 checkAndroidDevice --continue --warning-mode all` (`cmd device_state state 2` first) | BUILD SUCCESSFUL in 17 m 59 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 2 954, no failure, `TooltipCoverageTest`'s 8 skipped; feature 014's two cases that fail on the Pixel 6 Pro pass here; no warning; no touch left down |
| 148 | 0148 | targeted | Do the automation screen tests pass on the Pixel 9 Pro Fold emulator, closed, with Phase 5? | `tools/gradlew-device.sh emulator-5554 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation --continue --warning-mode all` (`cmd device_state state 0` first) | BUILD SUCCESSFUL in 2 m 6 s: 304 cases, no failure, none skipped; no warning; no touch left down. The emulator was shut down afterwards |
| 149 | 0149 | targeted | Do the automation, timeline and design-system screen tests (with the tooltip coverage) pass in the Android 17 desktop emulator with Phase 5? | `tools/gradlew-device.sh emulator-5582 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.timeline,audio.tembra.ui.designsystem --continue --warning-mode all` | BUILD SUCCESSFUL in 7 m 21 s: 896 cases, no failure, none skipped: `TooltipCoverageTest`'s 8, which a phone skips, run here; no warning; no touch left down |
| 150 | 0150 | targeted | Do the app's own device tests, the desktop window's among them, pass in the Android 17 desktop emulator with Phase 5? | `tools/gradlew-device.sh emulator-5582 :androidApp:connectedDebugAndroidTest --continue --warning-mode all` | BUILD FAILED in 3 m 5 s: 59 tests, none skipped, 1 failure, `WindowResizeAudioTest.aPlayingProjectKeepsGoingThroughFiftyWindowChanges` ("the transport stopped at change 40"), feature 011's; see rows 151 and 152 |
| 151 | 0151 | targeted | Does `WindowResizeAudioTest` fail again in the Android 17 desktop emulator when it runs alone? | the same with `-Pandroid.testInstrumentationRunnerArguments.class=audio.tembra.android.WindowResizeAudioTest` | It does: "the transport stopped at change 36". The metronome's case took 43 s for its fifty changes, 0.87 s a change, on a screen this feature does not touch, and the demo project is 31 s long: the changes outlast it. The emulator had `animator_duration_scale` at 1 (the other two scales at 0) |
| 152 | 0152 | targeted | Does `WindowResizeAudioTest` pass in the Android 17 desktop emulator with all three animation scales at 0, its recorded state? | the same after `settings put global animator_duration_scale 0` | BUILD SUCCESSFUL: 2 tests, no failure, 32.5 s and 30.9 s. The failure of rows 150 and 151 was the emulator's setting (features 011 and 012 record "window animations off" for it), not this feature's code; the setting is left at 0. The emulator was shut down afterwards |
| 153 | 0153 | targeted | Do the automation, timeline and design-system screen tests pass in the Android 14 desktop emulator (16:9, no touchscreen) with Phase 5? | `tools/gradlew-device.sh emulator-5580 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.timeline,audio.tembra.ui.designsystem --continue --warning-mode all` | Stopped by this session after 106 cases, 25 of them failed with "No compose hierarchies found in the app": the emulator stood on its lock screen after the boot (woken, the keyguard not dismissed), so the tests' windows did not come in front. Not a result |
| 154 | 0154 | targeted | The same, with the emulator unlocked (`wm dismiss-keyguard`)? | the same | BUILD SUCCESSFUL in 3 m 51 s: 896 cases, no failure, `TooltipCoverageTest`'s 8 skipped there; no warning; no touch left down. The emulator was shut down afterwards |
| 155 | 0155 | targeted | Do the shared UI module's host tests compile and pass with Phase 6's list model, list and timeline cases (three of the four writers)? | `./gradlew :shared:ui:testAndroidHostTest --continue --warning-mode all` | BUILD SUCCESSFUL in 19 s: 1 420 cases, no failure, `LaneListMappingTest`'s 18 and `AutomationControllerTest`'s 61 among them; no warning |
| 156 | 0156 | targeted | Do the automation screen tests pass on the Pixel 6 Pro with the list, the header and the timeline cases? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation --continue --warning-mode all` | BUILD FAILED in 6 m 11 s on 3 of 369 cases, all three new ones of `TimelineAutomationTest` that say the list has gone after a setting was chosen: the file holds the clock still, the menu leaves by its own transition and the row was still composed 700 ms on. The test's wait, not the list: the list's own test and the header's, on a running clock, see it closed. The three cases now take the clock frame by frame until the row has left (`assertTheListHasGone`). No touch left down |
| 157 | 0157 | targeted | The host tests with all four writers' work (the live sliders and plot too)? | as row 155 | BUILD SUCCESSFUL in 19 s; no warning |
| 158 | 0158 | targeted | The automation and navigation screen tests on the Pixel 6 Pro with all of Phase 6? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.navigation --continue --warning-mode all` | BUILD FAILED in 6 s in `:shared:ui:compileAndroidDeviceTest`, inside the Kotlin compiler's incremental step ("The following FqNames can't be derived from DirtyData.dirtyLookupSymbols: audio.tembra.ui.mixer.StripUi"): no error of the sources. No test ran |
| 159 | 0159 | targeted | The same, with that task's outputs cleaned first (`:shared:ui:cleanCompileAndroidDeviceTest`)? | the same with the clean task before it | BUILD FAILED in 6 s on a wrong import of mine in the new case of `ShowAutomationTest` (`RackTarget` lies in `core.effects`); the compiler's own fault did not come back. No test ran |
| 160 | 0160 | targeted | With the import corrected, do the automation and navigation screen tests pass on the Pixel 6 Pro with all of Phase 6? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.navigation --continue --warning-mode all` | BUILD FAILED in 7 m 37 s on 4 of 483 cases: feature 014's `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` (fails at the base on this phone, rows 68 to 70) and three of `LiveControlTest`'s new slider cases, which did not find the handle where they looked. The list's, the header's and the timeline's cases pass, the Decay knob's "Show automation" through the app's own screens among them. No touch left down |
| 161 | 0161 | targeted | Where does the live handle stand in those three cases (the messages now say)? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=audio.tembra.ui.automation.LiveControlTest --continue --warning-mode all` | BUILD FAILED in 1 m 3 s, the same three: the handle is seen at 0.870 of the track where 0.909 was looked for |
| 162 | 0162 | targeted | Diagnostic (a temporary case and a temporary print, both removed after): where does Material itself place a handle composed at five values, and which widths does the live handle's layer use? | the same | A handle composed at 0 dB stands on the same pixels (742 to 799) as the live handle whose source says 0 dB: the slider is right. The test's probe was wrong: it took the handle's place from the node's bounds, which Material makes 20 dp wider than the slider's layout (260 dp around 240), and the device scales the node's picture when those bounds reach past the window |
| 163 | 0163 | targeted | Do the live control tests pass with the probe measuring the handle against the rail it sees? | the same | BUILD SUCCESSFUL in 1 m 5 s: 32 cases, no failure; no warning |
| 164 | 0164 | targeted | Do the shared UI module's host tests pass with the Phase 6 review's fixes (the slider under a hand in a pass, the settings' sliders at the playhead, the plot's edits from the value on show, the source of a setting that comes into use, the list's branch)? | `./gradlew :shared:ui:testAndroidHostTest --warning-mode all` | BUILD FAILED in 9 s in `:shared:ui:compileAndroidMain`: the slider's new "finished" callback ended in a safe call and so returned `Unit?` where `() -> Unit` is wanted. No test ran |
| 165 | 0165 | targeted | The same, with that callback's last line a plain call? | the same | BUILD SUCCESSFUL in 26 s: 1 422 cases, no failure (`AutomationTelemetryTest` 9, `TrackSettingsViewModelTest` 32); no warning |
| 166 | 0166 | targeted | Do `LiveControlTest`, `DistortionPlotTest` and `SettingListTest` pass on the Pixel 6 Pro with the fixes and their new cases? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=audio.tembra.ui.automation.LiveControlTest,audio.tembra.ui.effects.DistortionPlotTest,audio.tembra.ui.automation.SettingListTest --warning-mode all` | BUILD SUCCESSFUL in 2 m 31 s: 83 cases (34, 29 and 20), no failure; no warning. No touch held after it |
| 167 | 0167 | broad | T092: do `engineHostTest` and `checkAndroidHost` pass in full on Phase 6's code with the fixes? | `./gradlew engineHostTest checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL in 3 s, most of it up to date after row 165: `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui` 1 422, `:androidApp` 26, no failure; no warning. `engineHostTest` was up to date, the phase having changed nothing of the engine: run again by itself in a later row |
| 168 | 0168 | broad | T092: does `checkIos` pass in full on the iPhone 18 Pro simulator with the fixes? | `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro" --warning-mode all` | BUILD FAILED in 3 m 3 s on one case of 3 044 in `:shared:ui`: `SettingListTest.aRowWithoutACurveReadsItsPlainLabelAndShowsNoMark`, "the row of Pan, which has no curve. Expected <Nothing>, actual <Ring>". The same class had passed on the Pixel in row 166 |
| 169 | 0169 | targeted | What does the mark probe see on the simulator in that row (its message made to say so)? | `./gradlew :shared:ui:iosSimulatorArm64Test -Ptembra.iosSimulator="iPhone 18 Pro" --tests "audio.tembra.ui.automation.SettingListTest" --warning-mode all` | FAILED as before, now with what it saw: "columns 12 to 23 of the row's middle line are drawn on (11 of them), the mark is looked for from 5 to 12, the row is 160 x 48 px". The test's own fault: on the simulator's test window a dp is one pixel, so the probe's last column, 11.5 dp rounded up, was the first column of the label "Pan". The row is as the contract has it (the mark from 4 to 12 dp, the label from 12 dp) |
| 170 | 0170 | targeted | The same, with the probe ending in the column before the one where the label begins, at any density? | the same | BUILD SUCCESSFUL: 20 cases, no failure |
| 171 | 0171 | broad | T092: does `checkIos` pass in full on the iPhone 18 Pro simulator with the probe corrected? | as row 168 | BUILD SUCCESSFUL in 2 m 13 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 3 044, no failure, none skipped; no warning in the log, this time not even the konan cache's linker lines |
| 172 | 0172 | targeted | Does the debug app build and install on the Pixel 6 Pro for the walk of quickstart §8? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 11 s, installed on the Pixel 6 Pro; no warning |
| 173 | 0173 | targeted | Before the fix: does the new case fail because a card's values on show stand still while the project plays, and does the settings form's second moment already pass? | `./gradlew :shared:ui:testAndroidHostTest --tests "audio.tembra.ui.effects.RackControllerTest" --tests "audio.tembra.ui.tracksettings.TrackSettingsViewModelTest" --warning-mode all` | BUILD FAILED on the one new case, as meant: `aCardsValuesOnShowFollowTheListenerWhileTheProjectPlays`, "a tenth of a second on, halfway up the rise: 0.2 is not 0.5". The settings form's 32 cases pass, the second moment among them: the form maps again with the transport's mirror |
| 174 | 0174 | targeted | Do the shared UI module's host tests pass with the rack mapped again ten times a second while it follows a playing project? | `./gradlew :shared:ui:testAndroidHostTest --warning-mode all` | BUILD SUCCESSFUL in 19 s: 1 423 cases, no failure; no warning |
| 175 | 0175 | broad | T092: does `engineHostTest` pass when made to run, and `checkAndroidHost` in full, with the rack's beat? | `./gradlew engineHostTest --rerun checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL in 1 m 17 s: the engine's 680 C++ cases ran and passed (76 s), the automation's among them; `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui` 1 423, no failure; no warning |
| 176 | 0176 | broad | T092: does `checkAndroidDevice` pass in full on the Pixel 6 Pro on Phase 6's code with the review's fixes and the rack's beat? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --warning-mode all` | BUILD FAILED in 50 m 46 s on feature 014's two cases that fail at the base, with the messages of "Two of feature 014's tests fail on the Pixel 6 Pro" above (`ShellPadsTest.backOnPadsShows…`, `PadsSizeMatrixTest.everyStepPad…`) and nothing else: `:shared:core` 1 032, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 3 040 with those 2 failures and 8 skipped; no warning; no touch left held |
| 177 | 0177 | targeted | Before the fix: do the two new cases fail because an equaliser's band rows and a closed card's picture show the stored settings instead of the values on show? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.class=audio.tembra.ui.effects.EffectRackSectionTest --warning-mode all` | BUILD FAILED on the two new cases of 32, as meant: the row read "3 · Bell · 2.5 kHz · +0.0dB" for "3 · Bell · 5 kHz · +6.0dB", and the picture differed from that of the same settings stored by 2 592 pixels |
| 178 | 0178 | targeted | With the fix: do the rack section's, the card's and the equaliser plot's screen tests pass on the Pixel 6 Pro, the two new cases among them? | the same with `…class=…EffectRackSectionTest,…EffectCardTest,…EqPlotTest,…EffectsSemanticsTest,…EffectsLargeFontTest` | BUILD SUCCESSFUL in 3 m 41 s: 32, 17, 35, 8 and 10 cases, no failure; no warning; no touch left held |
| 179 | 0179 | broad | T092: do `checkAndroidHost` and `checkIos` (iPhone 18 Pro simulator) pass in full with the rack's beat and the band rows and closed card's picture on the values on show? | `./gradlew checkAndroidHost checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL in 3 m 10 s. Host: `:shared:ui` 1 423 and `:androidApp` 26 ran; `:shared:core` 1 032, `:shared:engine` 118 and `:shared:data` 241 stand from row 175, their sources unchanged. Simulator: `:shared:ui` 3 047 ran; `:shared:core` 1 032, `:shared:engine` 176 and `:shared:data` 249 stand from row 171. No failure, none skipped; no Kotlin warning (the linker's 351 lines about objects it does not find in the Kotlin/Native cache come with every new link of the test binary, as before) |
| 180 | 0180 | targeted | T092: do the app module's own device tests pass on the Pixel 6 Pro on Phase 6's code? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 21 s: 59 cases, no failure, 15 skipped as in row 143; no warning; no touch left held. The run removes the app from the phone, as before |
| 181 | 0181 | broad | Does `checkIos` pass on the iPad Pro 13-inch (M5) simulator with Phase 6 and its fixes (a tablet's layout)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPad Pro 13-inch (M5)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 16 s, all four modules' tests run; the counts were not read before the next run wrote over them; no warning |
| 182 | 0182 | broad | Does `checkIos` pass on the iPhone Duo simulator with Phase 6 and its fixes (the fold on iOS)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPhone Duo" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 17 s: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249, `:shared:ui` 3 047, no failure, none skipped; no warning |
| 183 | 0183 | broad | Does `checkIos` pass on the iPad mini (A17 Pro) simulator with Phase 6 and its fixes (a small tablet)? | `./gradlew checkIos "-Ptembra.iosSimulator=iPad mini (A17 Pro)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 15 s: the same four counts, no failure, none skipped; no warning; no simulator left booted |
| 184 | 0184 | broad | Does the Android device lane pass on the Pixel 9 Pro Fold emulator, opened, with Phase 6 and its fixes? | `tools/gradlew-device.sh emulator-5554 checkAndroidDevice --continue --warning-mode all` (`cmd device_state state 2` first) | BUILD SUCCESSFUL in 18 m 40 s: `:shared:core` 1 032, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 3 042, no failure, `TooltipCoverageTest`'s 8 skipped; feature 014's two cases pass there, as before; no warning; no touch left held |
| 185 | 0185 | targeted | Do the automation, effects and track-settings screen tests pass on the Pixel 9 Pro Fold emulator, closed, with Phase 6 and its fixes? | `tools/gradlew-device.sh emulator-5554 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.effects,audio.tembra.ui.tracksettings --continue --warning-mode all` (`cmd device_state state 0` first) | No result: stopped by me after ten minutes. Closing the fold had put the emulator to sleep behind its lock screen, and every case failed in four seconds with "No compose hierarchies found in the app" (112 by then). The emulator's state, mine to have checked |
| 186 | 0186 | targeted | With the closed fold awake and unlocked: do the automation, effects and track-settings screen tests pass on the Pixel 9 Pro Fold emulator, closed, with Phase 6 and its fixes? | the same (`input keyevent KEYCODE_WAKEUP`, `wm dismiss-keyguard` first) | BUILD SUCCESSFUL in 6 m 27 s: 820 cases, no failure, none skipped; no warning; no touch left held. The emulator was shut down afterwards |
| 187 | 0187 | targeted | Do the automation, effects, track-settings, timeline and design-system screen tests (with the tooltip coverage) pass in the Android 17 desktop emulator with Phase 6 and its fixes? | `tools/gradlew-device.sh emulator-5582 :shared:ui:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.package=audio.tembra.ui.automation,audio.tembra.ui.effects,audio.tembra.ui.tracksettings,audio.tembra.ui.timeline,audio.tembra.ui.designsystem --continue --warning-mode all` | No result: I had started it behind an `adb` command in one shell line, which the wrapper's rule forbids (its command is to stand alone), and stopped it within a minute. Row 188 is its standalone repeat. Row 180 was started the same way by mistake and is repeated standalone in a later row |
| 188 | 0188 | targeted | The same, standing alone | the same | BUILD SUCCESSFUL in 9 m 5 s: 1 415 cases, no failure, none skipped (the tooltip coverage runs there); no warning; no touch left held. I had put the emulator's `animator_duration_scale` back to 0, its recorded state, which a cold boot had at 1 again. The emulator was shut down afterwards |
| 189 | 0189 | targeted | Do the automation, effects, track-settings, timeline and design-system screen tests pass in the Android 14 desktop emulator with Phase 6 and its fixes? | `tools/gradlew-device.sh emulator-5580 :shared:ui:connectedAndroidDeviceTest` with the same five packages, `--continue --warning-mode all` (`wm dismiss-keyguard` first) | BUILD SUCCESSFUL in 7 m 9 s: 1 415 cases, no failure, 8 skipped, which the result file counts and does not name (at row 154 they were the tooltip coverage's); no warning. This emulator's `dumpsys input` prints no `TouchStatesByDisplay` line, so the touch state was not read. The emulator was shut down afterwards |
| 190 | 0190 | targeted | Do the automation, effects and track-settings screen tests pass on the Pixel 7 Pro (through the tunnel) with Phase 6 and its fixes? | `tools/gradlew-device.sh 127.0.0.1:7102 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (`remote-phones.sh up` and the run conditions first) | BUILD SUCCESSFUL in 16 m 54 s: 820 cases, no failure, none skipped; no warning; no touch left held |
| 191 | 0191 | targeted | Row 180 again, standing alone: do the app module's own device tests pass on the Pixel 6 Pro on Phase 6's code? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --warning-mode all` | BUILD SUCCESSFUL in 1 m 18 s: 59 cases, no failure, 15 skipped; no warning. The same counts as row 180 |
| 192 | 0192 | targeted | Does the shared UI module compile with Phase 7 merged, and do its host tests pass? | `:shared:ui:testAndroidHostTest --warning-mode all` | BUILD FAILED: compiled; 1 478 cases, 1 failure, `AutomationTelemetryAllocationTest.readingALiveValueAllocatesNothing` ("10000 reads of two live values allocated 471744 bytes"); two warnings, `PersistentSet.add` deprecated in `PlotState.home` (replaced by `adding`) |
| 193 | 0193 | targeted | Does `AutomationTelemetryAllocationTest` pass when its class runs alone? | the same task with `--tests` of that class | BUILD FAILED: the same case, 464 256 bytes; no warning. Not the lane's order, then |
| 194, 195, 198 | 0194, 0195, 0198 | targeted | Scratch probes (a test class written for the question and deleted after it): which part of a live value's read allocates, warm, cold, and in which of its first calls? | the same task with `--tests` of the probe, which ends in `fail(…)` to print its figures | BUILD FAILED three times, as written. Warm, nothing allocates (every part reads the meter's own 40 bytes). Cold, a thousand reads of the distortion's drive allocate 52 776 bytes and of a track's volume 128. In windows of 160 reads after the fix, every window reads the meter's 24 bytes but for a few of 56 to 350 bytes more in the first six thousand calls, which are the JVM's own |
| 196 | 0196 | targeted | Before the fix: does the test, measuring cold as well as warm over all four kinds of scale, fail on the boxed ends of the range? | the same task with `--tests` of the class | BUILD FAILED: 257 600 bytes in 2 000 cold reads of four live values |
| 197 | 0197 | targeted | With the conversions on plain numbers: do the core and the shared UI modules' host tests pass? | `:shared:core:testAndroidHostTest :shared:ui:testAndroidHostTest --continue --warning-mode all` | BUILD FAILED: core 1 032 cases, no failure; UI 1 478 cases, 1 failure, the same case at 784 bytes: the JVM's own few bytes of row 198, which a cold measurement cannot shed. The cold measurement was given up for rows 199 on |
| 199, 200 | 0199, 0200 | targeted | With `-XX:-EliminateAllocations` on the lane: do the four allocation classes pass, and does the telemetry's fail without the core fix? | the same task with `--tests` of the four classes, then of the one with the core fix set aside (`git apply -R` of its patch) | BUILD SUCCESSFUL twice: 31 cases, and without the fix 3 cases, green. That flag alone does not keep a box that is only unboxed again |
| 201 | 0201 | targeted | Seen red: without the core fix, with escape analysis, allocation removal and box removal off (`-XX:-DoEscapeAnalysis -XX:-EliminateAllocations -XX:-EliminateAutoBox`), does the telemetry allocation test fail? | the same task with `--tests` of the class | BUILD FAILED, as it should: 10 000 reads of four live values allocate 1 264 960 bytes, of two effects' live settings 701 568 |
| 202 | 0202 | targeted | With the core fix and the three flags: do the core and the shared UI host tests pass, all four allocation classes and Phase 7's cases among them? | `:shared:core:testAndroidHostTest :shared:ui:testAndroidHostTest --continue --warning-mode all` | BUILD SUCCESSFUL: UI 1 478 cases, no failure, none skipped (the four allocation classes 31 cases); core up to date from row 197 (1 032 cases, no failure); no warning |
| 203 | 0203 | targeted | Do the automation, effects, track-settings and mixer screen tests pass on the Pixel 6 Pro with Phase 7 merged? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest` with the four packages, `--warning-mode all` (run conditions first) | BUILD FAILED in 17 m 12 s: 965 cases, 3 failures, none skipped; no warning; no touch left held. The three are `LiveControlTest`'s glides of the two sliders (the gain slider's stopped and playing, the pan slider's stopped): the handle shows the curve's value on the first frame ("it has gone 1.0001363 of the way after frame 1"). The fader's and the knob's glides pass |
| 204, 207 | 0204, 0207 | targeted | Diagnosis with temporary logging (`println`, taken out again): what is a slider's handle told on the first frame of its glide? | the same task with one case of `LiveControlTest` | BUILD FAILED twice, as expected. The handle's layer is asked when the frame's time is written and again while the composition is applied, both before the composition's effects tell the glide to set out, and the slider kept that answer for the frame |
| 205, 206 | 0205, 0206 | targeted | With the fix's first two parts (the slider asks again after a composition; the glide takes where the handle stood from before the composition): do the live control cases pass on the Pixel 6 Pro? | the same task with the class `LiveControlTest` | BUILD FAILED twice: 50 cases, 1 failure each time, the new `aGainSliderThatAlreadyDrawsFromItsSourceGlidesWhenItsAutomationGoesOn`; the three of row 203 pass. The new case seen red |
| 208 | 0208 | targeted | With the source's write count in snapshot state and the place of the frame before kept: do all live control cases pass on the Pixel 6 Pro? | the same task with the class `LiveControlTest` | BUILD SUCCESSFUL in 1 m 31 s: 50 cases, no failure, none skipped; no warning |
| 209 | 0209 | targeted | With the old guards in `RackController.handle` and `returned`: do the controller's new cases for an armed knob's return and a handle moved onto the stored value fail? | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.effects.RackControllerTest" --warning-mode all` | BUILD FAILED, as it should: 78 cases, 2 failures, `anArmedKnobsReturnToTheValueItsSettingHoldsIsASampleOfThePass` ("the return to the value the setting holds was not written") and `aHandleMovedOntoTheValueItsSettingHoldsHandsTheSettingOver` ("left the gain with its curve"). The fixed file was put back from a copy |
| 210 | 0210 | targeted | With the review's fixes 1 to 4 (the plot names what a handle's gesture moved, an armed knob's report is the pass's, plain range ends in the slider's layer, the recorder's stretch and the percent scale): do the core and UI host tests pass without a warning? | `:shared:core:testAndroidHostTest :shared:ui:testAndroidHostTest --warning-mode all` | BUILD SUCCESSFUL: `:shared:ui` 1 482 cases, no failure, none skipped; `:shared:core` up to date (1 032, run 0197); no warning |
| 211 | 0211 | targeted | With the old `automationNoticeShown`: does the new case for a hand-over whose settings all follow their curves again fail? | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.session.AutomationNoticeTest" --warning-mode all` | BUILD FAILED, as it should: 21 cases, 1 failure, `aHandOverWhoseSettingsAllFollowTheirCurvesAgainIsTakenDownUnshown` ("Automation off" would be said of a setting whose automation is on). The fixed file was put back from a copy |
| 212 | 0212 | broad | Does the whole host lane pass without a warning with Phase 7 and the review's five fixes? | `checkAndroidHost --warning-mode all` | BUILD SUCCESSFUL: `:shared:ui` 1 483 cases, no failure, none skipped; the other modules' host tasks ran or were up to date; no warning |
| 213 | 0213 | broad | Does `checkAndroidDevice` pass in full on the Pixel 6 Pro with Phase 7 and the review's five fixes? | `tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice --warning-mode all` (run conditions first) | BUILD FAILED on feature 014's two cases that fail at the base (`ShellPadsTest.backOnPadsShows…`, `PadsSizeMatrixTest.everyStepPad…`, with the messages of "Two of feature 014's tests fail on the Pixel 6 Pro" above) and nothing else: `:shared:core` 1 032, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 3 148 with those 2 failures and 8 skipped, `EqPlotTest`'s two new cases among the green; no touch left held. The session stopped at its usage limit while this ran and the Mac was restarted before it came back: the wrapper's summary went with its ledger, so the run's length and its warning count are not on record (the result files end at 14:41 on 2026-12-24, about fifty minutes after the start) |
| 214 | 0001 of a new workflow (`668a…`; the first one's ledger did not outlive the restart, rows from here on count its logs from 0001) | targeted | Do the app module's own device tests pass on the Pixel 6 Pro with Phase 7 and its review fixes? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:connectedDebugAndroidTest --warning-mode all` (run conditions applied again, 2026-12-27) | BUILD SUCCESSFUL in 1 m 30 s: 59 cases, 15 skipped as before, no failure; no warning; no touch left held. The run took the place of a measurement build that a performance round of feature 014 (another session's, 2026-12-25) had left on the phone, and removed the app at its end |
| 215 | 0002 | targeted | Does the debug app of Phase 7 install on the Pixel 6 Pro for the walk of quickstart §9? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 5 s; no warning |
| 216 | 0003 | broad | Does the iOS lane pass on the iPhone 18 Pro simulator with Phase 7 and the review's five fixes? | `./gradlew checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL in 3 m 10 s: `:shared:core` 1 032, `:shared:data` 249, `:shared:engine` 176, `:shared:ui` 3 153, no failure, none skipped. No compiler warning; the test binaries were linked anew and the linker's debug-map step wrote its 1 339 lines "could not open …/.konan/…/klib/cache/…", the lines every fresh link of a test binary on this Mac has written (they name Kotlin's own cache, not this code) |
| 217 | 0004 | targeted | Before the fix found by the walk: do the two new cases for a hand-over message that should go when its setting follows its curve again fail? | `:shared:ui:testAndroidHostTest --tests "audio.tembra.ui.automation.AutomationControllerTest" --warning-mode all` | BUILD FAILED, as it should: `aHandOversMessageGoesWhenAnUndoGivesItsSettingTheCurveBack` and `aHandOversMessageGoesWhenTheLanesSwitchTurnsItsSettingOn`, nothing else |
| 218 | 0005 | targeted | With the hand-over message passing when its settings follow their curves again: do the UI module's host tests pass without a warning? | `:shared:ui:testAndroidHostTest --warning-mode all` | BUILD SUCCESSFUL in 28 s: 1 485 cases, no failure, none skipped; no warning |
| 219 | 0006 | targeted | Does the debug app with that fix install on the Pixel 6 Pro? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 5 s; no warning |
| 220 | 0007 | targeted | Do the automation, effects and track-settings screen tests pass on the Pixel Tablet (through the tunnel) with Phase 7 and its fixes? | `tools/gradlew-device.sh 127.0.0.1:7103 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (the run conditions first) | BUILD SUCCESSFUL in 16 m 38 s: 901 cases (the three packages' host cases run on the device too), no failure, none skipped; no warning; no touch left held |
| 221 | 0008 | targeted | Do the automation, effects and track-settings screen tests pass on the OPPO CPH2239 (through the tunnel, Android 11) with Phase 7 and its fixes? | `tools/gradlew-device.sh 127.0.0.1:7104 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (the run conditions first; the brightness setting refused as always) | BUILD FAILED in 5 m 36 s, broken off: the tunnel dropped the phone for a moment and the run ended at 379 of 901 cases ("Test run failed to complete"). Of the 379, one failure of its own, `LaneHeaderTest.theShortArrangementLeadsWithTheTracksColourAndItsName` (the disc read as the strip's ground), and `SettingListTest.everyRowIsATouchTargetHigh` ended with status −1 as the link went; no warning. The test process left running on the phone was stopped by me; no touch left held |
| 222 | 0009 | targeted | With the test strip placed at the window's start, do `LaneHeaderTest` and `SettingListTest` pass on the OPPO CPH2239 (360 dp window)? | the same task with the two classes | BUILD SUCCESSFUL in 2 m 59 s: 90 cases, no failure, none skipped; no warning; no touch left held, no test process left |
| 223 | 0010 | targeted | Does Phase 8 (bends, neighbours, the marked stretch, Select all) compile in `:shared:ui` with its screen tests, and do the host tests pass? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 24 s at the first compile: 1 503 host cases, no failure, none skipped. Three warnings, all in `AutomationLaneGestureTest.kt` (lines 216, 222, 245): `PersistentList.set` and `removeAt` are deprecated for `replacingAt` and `removingAt`; replaced |
| 224 | 0011 | broad | With Phase 8 in, do the host lane and the engine's C++ tests pass and does everything compile without a warning, the screen tests included? | `checkAndroidHost engineHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 13 s: every module's host lane ran or was up to date, the screen tests compiled; no warning. `engineHostTest` was up to date (the phase changes nothing in the engine); row 225 makes it run |
| 225 | 0012 | broad | With Phase 8 in, does the iOS lane pass on the iPhone 18 Pro simulator, and do the engine's C++ tests (the strip's sudden change among them) pass when made to run? | `./gradlew checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" :shared:engine:engineHostTest --rerun --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 53 s: `:shared:ui` 3 204 cases, no failure, none skipped (the other three modules up to date from row 216: core 1 032, data 249, engine 176); the engine's C++ tests made to run, 680 of 680 passed (`automation_strip_test`'s three sudden-change cases among them). No compiler warning; only the known konan-cache linker lines (351) |
| 226 | 0013 | targeted | Does the debug app with Phase 8 install on the Pixel 6 Pro for the walk by hand? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 12 s; no warning |
| 227 | 0014 | targeted | Do the host tests pass and do the device-test sources compile without warnings after the Phase 8 review repairs? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD FAILED in 38 s, inside the Kotlin compiler and not in the sources: `:shared:ui:compileAndroidHostTest` stopped with `IllegalStateException: The following FqNames can't be derived from DirtyData.dirtyLookupSymbols: audio.tembra.core.curve.Bend`, its incremental state. The screen tests' compile in the same run went through, without a warning. Row 228 compiles the task anew |
| 228 | 0015 | targeted | Does the host test compile succeed when the incremental state that failed inside the Kotlin compiler is rebuilt, and do the host tests pass with the device-test sources compiling without warnings? | `:shared:ui:compileAndroidHostTest --rerun :shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 14 s: 1 503 host cases, no failure, none skipped; no warning |
| 229 | 0016 | targeted | Do the lane's gesture, draw and header test classes pass on the iPhone 18 Pro simulator after the Phase 8 review repairs? | `:shared:ui:iosSimulatorArm64Test --tests` for `AutomationLaneGestureTest`, `AutomationLaneDrawTest` and `LaneHeaderTest`, `"-Ptembra.iosSimulator=iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 57 s: 153 cases (47, 27 and 79), no failure, none skipped; the two cases of a gesture that is taken away return at once there, as a test's touch cannot be cancelled on iOS. Only the known konan-cache linker lines |
| 230 | 0017 | targeted | Do the UI module's host tests pass and the device-test sources compile without warnings with the controller's level rule by travel and the stale-tap guard? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 23 s: 1 503 host cases, no failure, none skipped; no warning |
| 231 | 0018 | targeted | Do the lane's gesture, draw and header test classes pass on the Pixel 6 Pro, the cancelled bend drag and the cancelled marking among them? | `tools/gradlew-device.sh 19021FDEE001AH :shared:ui:connectedAndroidDeviceTest` with the three classes, `--continue --warning-mode all` | BUILD SUCCESSFUL in 4 m 35 s: 154 cases (48, 27 and 79), no failure, none skipped; the two cases of a gesture that is taken away run for real here. No warning; no touch left held, no test process left |
| 232 | 0019 | broad | With the Phase 8 review repairs in, does the whole iOS lane pass on the iPhone 18 Pro simulator? | `./gradlew checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 41 s: `:shared:ui` 3 213 cases, no failure, none skipped (nine more than row 225: the review's cases; the other three modules up to date). No compiler warning; only the known konan-cache linker lines |
| 233 | 0020 | targeted | Does the debug app with the Phase 8 review repairs install on the Pixel 6 Pro for the walk by hand? | `tools/gradlew-device.sh 19021FDEE001AH :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 5 s; no warning |
| 234 | 0021 | targeted | Does Phase 9 (the Master row, the master's marks and menu, the master's effects) compile in `:shared:ui` with its screen tests, and do the host tests pass? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 23 s at the first compile: 1 539 host cases (36 more than row 230), no failure, none skipped; no warning |
| 235 | 0022 | broad | With Phase 9 in, do the host lane, the iOS lane on the iPhone 18 Pro simulator and the engine's C++ tests (the master's cases of the strip among them, made to run) pass without a warning? | `./gradlew checkAndroidHost checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" :shared:engine:engineHostTest --rerun --continue --warning-mode all` | BUILD SUCCESSFUL in 3 m: host core 1 032, data 241, engine 118, ui 1 539; iOS `:shared:ui` 3 281 cases (68 more than row 232), no failure, none skipped (core 1 032, data 249 and engine 176 up to date from row 216); the engine's C++ tests made to run, 680 of 680 passed. No compiler warning; only the known konan-cache linker lines |
| 236 | 0023 | targeted | Before the repair: do the two new cases that hold a shown row clear of the mixer's half-height sheet fail for the reason the simulator walk of quickstart §11 showed? | `:shared:ui:iosSimulatorArm64Test --tests "…TimelineAutomationTest.withTheMixerAtHalfHeight*" "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD FAILED as it should: 2 cases, 2 failures. "the mixer's sheet (from 422.0.dp) lies over the row's lane (to 870.0.dp)" for the last track's row; "…lies over the Master row (top=470, bottom=742)" for the master's |
| 237 | 0024 | broad | With the list's foot making room for the mixer's sheet and the track settings' snackbar inset restored, do the host tests and the whole iOS lane on the iPhone 18 Pro simulator pass, the two new cases among them, without a warning? | `:shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --continue --warning-mode all` | BUILD FAILED in 2 m 55 s, for two reasons. iOS ui 3 283 cases, 1 failure: the Master row's case now passes, the last track's does not ("the mixer's sheet (from 422.0.dp) lies over the row's lane (to 550.0.dp)"): the list went as far up as it could while the row was still at its closed height, and the row then grew 128 dp behind the sheet. The host tests did not run: the Kotlin compiler's incremental state failed as in row 190 ("The following FqNames can't be derived from DirtyData.dirtyLookupSymbols"), which `--rerun` puts right; no compiler warning |
| 238 | 0025 | targeted | With the Phase 9 review's repairs (a shown row followed while it grows, the mixer sheet stepping back for "Master automation", the shared lane ground, the percentages drawn from the source, the new cases), does `:shared:ui` compile without a warning with its screen tests, and do the host tests pass? | `:shared:ui:compileAndroidHostTest --rerun :shared:ui:testAndroidHostTest :shared:ui:compileAndroidDeviceTest --continue --warning-mode all` | BUILD SUCCESSFUL in 23 s, at the first compile: host 1 546 cases, none failed, none skipped (`AutomationAgreementTest` 1, `NestedTransportTest` 8, `TimelineViewModelTest` 112, `MixerWindowViewModelTest` 17, `MasterEffectsViewModelTest` 20); no warning |
| 239 | 0026 | broad | With the Phase 9 review's repairs, does the whole iOS lane pass on the iPhone 18 Pro simulator, the new screen-test cases among them, without a warning? | `checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --continue --warning-mode all` | BUILD FAILED in 2 m 52 s: iOS ui 3 301 cases, 1 failure, none skipped, no compiler warning. The last track's row again: "the mixer's sheet (from 422.0.dp) lies over the row's lane (to 424.0.dp)". The list now follows the growing row, and stopped two pixels short: I had let the follow end within 2 px of the row's height, for a rounding the row does not have (it rounds its one height, as the follow now does) |
| 240 | 0027 | targeted | With the follow ending at the row's exact height in pixels, do the Timeline's automation screen tests pass on the iPhone 18 Pro simulator, the last track's row clear of the mixer sheet among them? | `:shared:ui:iosSimulatorArm64Test --tests "audio.tembra.ui.automation.TimelineAutomationTest" "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL in 45 s: 60 cases, none failed, none skipped; no compiler warning (the linker's "could not open ~/.konan/…" lines of row 35 again) |
| 241 | 0028 | targeted | Does the debug app with Phase 9 and its review's repairs install on the Pixel 6 Pro for the walk by hand of quickstart §11? | `tools/gradlew-device.sh <Pixel 6 Pro> :androidApp:installDebug --warning-mode all` | BUILD SUCCESSFUL in 21 s, installed on the Pixel 6 Pro (Android 17); no warning |
| 242 | 0029 | broad | On the final code of Phase 9 with its review's repairs, do the host lane, the iOS lane on the iPhone 18 Pro simulator and the engine's C++ tests pass without a warning? | `checkAndroidHost checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" :shared:engine:engineHostTest --rerun --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 28 s. Host: core 1 032, data 241, engine 118, ui 1 546. iPhone 18 Pro simulator: core 1 032, data 249, engine 176, ui 3 301. C++: 680 of 680. No failure, none skipped, no warning |
| 243 | 0030 | broad | Does the whole device lane pass on the Pixel 6 Pro with Phases 8 and 9 and their reviews' repairs, without a warning? | `tools/gradlew-device.sh <Pixel 6 Pro> checkAndroidDevice --continue --warning-mode all` | BUILD FAILED in 2 m 46 s, not in a test: `:shared:ui:compileAndroidDeviceTest` stopped in the Kotlin compiler's incremental state ("The following FqNames can't be derived from DirtyData.dirtyLookupSymbols: …Percent, …ControlAutomation"), the third time in this feature (rows 190 and 237), so the ui module's tests did not run. The other three modules' device tests passed on the Pixel: core 20, data 3, engine 5 |
| 244 | 0031 | targeted | Does the new case (a finger on the list keeps it from the row to show, and the request is answered) pass on the iPhone 18 Pro simulator with the rest of the Timeline's automation screen tests? | `:shared:ui:iosSimulatorArm64Test --tests "audio.tembra.ui.automation.TimelineAutomationTest" "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD SUCCESSFUL in 48 s: 61 cases, none failed, none skipped; no compiler warning |
| 245 | 0032 | targeted | With the follow's handler for a scroll taken by a finger removed on purpose, does the new case fail on the iPhone 18 Pro simulator for the reason it names? | `:shared:ui:iosSimulatorArm64Test --tests "…TimelineAutomationTest.aFingerOnTheList*" "-Ptembra.iosSimulator=iPhone 18 Pro" --warning-mode all` | BUILD FAILED as it should: 1 case, 1 failure, "the request was not answered once: []. Expected [revealed], actual []". The handler was put back before anything else ran |
| 246 | 0033 | broad | With the ui module's device tests compiled anew, do they and the app's own tests pass on the Pixel 6 Pro with Phases 8 and 9 and their reviews' repairs, without a warning? | `tools/gradlew-device.sh <Pixel 6 Pro> :shared:ui:compileAndroidDeviceTest --rerun :shared:ui:connectedAndroidDeviceTest :androidApp:connectedDebugAndroidTest --continue --warning-mode all` | BUILD FAILED in 48 m 11 s on feature 014's two base failures alone, with their messages of the base (the table of T001): `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` and `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…`. The ui module: 3 297 cases, those 2 failed, 8 skipped. The app's own tests: 59 cases, none failed, 15 skipped. No compiler warning. No touch left held on the phone |
| 247 | 0034 | broad | With main merged into the feature branch (`db46fee3`), do the host lane and the iOS lane on the iPhone 18 Pro simulator pass without a warning? | `checkAndroidHost checkIos "-Ptembra.iosSimulator=iPhone 18 Pro" --continue --warning-mode all` | BUILD SUCCESSFUL in 3 m 9 s. Host: ui 1 552 (main's six with this branch's 1 546), the other modules up to date. iPhone 18 Pro simulator: ui 3 324. No failure, none skipped, no compiler warning |
| 248 | 0035 | broad | Does the iOS lane pass on the iPad Pro 13-inch (M5) simulator with Phases 7 to 9 and main merged in? | `checkIos "-Ptembra.iosSimulator=iPad Pro 13-inch (M5)" --continue --warning-mode all` (piped into a filter by mistake, against the wrapper's rule; its outcome is read from the result files and the wrapper's ledger, and the lanes after it are run alone again) | BUILD SUCCESSFUL in 2 m 23 s: core 1 032, data 249, engine 176, ui 3 324; no failure, none skipped, no compiler warning |
| 249 | 0036 | broad | Does the iOS lane pass on the iPhone Duo simulator with Phases 7 to 9 and main merged in? | `checkIos "-Ptembra.iosSimulator=iPhone Duo" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 27 s: core 1 032, data 249, engine 176, ui 3 324; no failure, none skipped |
| 250 | 0037 | broad | With main merged in, do the engine's C++ tests pass and does the iOS lane pass on the iPad mini (A17 Pro) simulator? | `:shared:engine:engineHostTest --rerun checkIos "-Ptembra.iosSimulator=iPad mini (A17 Pro)" --continue --warning-mode all` | BUILD SUCCESSFUL in 2 m 25 s: C++ 680 of 680; the simulator's core 1 032, data 249, engine 176, ui 3 324; no failure, none skipped, no compiler warning |
| 251 | 0038 | targeted | Does the debug app of the merged tree install on the Pixel 6 Pro, whose copy the app's own tests removed? | `tools/gradlew-device.sh <Pixel 6 Pro> :androidApp:installDebug --warning-mode all` (the phone now attached through the tunnel as `127.0.0.1:7101`, no longer by USB) | BUILD SUCCESSFUL; the app is on the phone again |
| 252 | 0039 | targeted | Do the automation, effects and track-settings screen tests pass on the Pixel 7 Pro with Phases 8 and 9 and main merged in? | `tools/gradlew-device.sh 127.0.0.1:7102 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (the run conditions first) | BUILD SUCCESSFUL in 21 m 23 s: 1 028 cases, no failure, none skipped, no compiler warning; no touch left held |
| 253 | 0040 | targeted | Do the automation, effects and track-settings screen tests pass on the Pixel Tablet with Phases 8 and 9 and main merged in? | `tools/gradlew-device.sh 127.0.0.1:7103 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (the run conditions first) | BUILD SUCCESSFUL in 18 m 46 s: 1 028 cases, no failure, none skipped, no compiler warning; no touch left held |
| 254 | 0041 | targeted | Do the automation, effects and track-settings screen tests pass on the OPPO CPH2239 (Android 11) with Phases 7 to 9 and main merged in? | `tools/gradlew-device.sh 127.0.0.1:7104 :shared:ui:connectedAndroidDeviceTest` with the three packages, `--continue --warning-mode all` (the run conditions first; the brightness setting refused as always) | BUILD SUCCESSFUL in 16 m 58 s: 1 028 cases, no failure, none skipped, no compiler warning; the tunnel held this time; no touch left held |

## Where the work stood when the session's usage limit was reached (2026-12-22, late)

- Committed: Phases 1 and 2 except what is named next. The engine half (T016 to T021, T032 to T037) is `a3dce8a9`.
- Not marked: T022 and T039 wait for `NativeAudioEngineAutomationTest` on an Android target (written and compiled,
  never run; the Fold emulator was started for it and shut down again unused). T043, T044 (the phase's gates on
  every lane) and T045 (the skill review) are not done.
- The engine's `automation_late` is reported but never counted (rule 13 says it "proves it on devices"): the
  measurement is still to be written in `transport_renderer` with a test.
- The engine agent's note for the owner: a flat curve equals the plain setting bit for bit on strips and effects
  from the first sample, but not for the master's first 480 frames, where the plain master gain ramps from 1
  (feature 012) and a curve starts on its value (rule 11). The test asserts exactly that.
- Phase 3, uncommitted and unfinished in the working tree: the state types of T052 (compiled), `LaneLayout`,
  `RowKind`, `RowGeometry` with `RowGeometryTest` (never compiled or run), `AutomationViewStore` and
  `AutomationController` (never compiled, no tests yet), the automation fields of `StripUi`. Two agents had just
  begun T056/T057/T048/T049 (the lane) and T058/T059/T050 (the header and the live controls) and were stopped
  before they reported; whatever they left in their files is unreviewed.
- Decision taken for Phase 3, to be confirmed at T061: in a window with the pinned header column a row with an open
  lane already takes the Column layout's height (272 dp) with `LaneStrip` under the track's header in the column,
  instead of "the strip layout at every width"; `LaneColumn` replaces the strip there in US8.
- Both started targets were shut down (the iPhone 18 Pro simulator, the Fold emulator). The gradle-run workflow
  `3af576824835b5133fe157745afb3d81` is still open.

## The session of 2026-12-23 (the owner's "Please continue, all devices are connected")

### A correction to row 35/36: the iOS simulator did not exercise the engine

`NativeAudioEngineAutomationTest`'s five cases report green on the iPhone 18 Pro simulator, but each prints "no
output unit in this simulator process (DeviceFailed) … skipped" and returns before its body: the bare
`simctl spawn --standalone` process the Kotlin/Native test binary runs in has no audio output unit, and every iOS
engine test has skipped this way since features 003 and 009. So row 36 proves that the cinterop crossing of the
three automation functions compiles and links, and nothing more. What really runs the iOS crossing is the app
itself on a simulator and on the iPhone 14: quickstart §5 by hand at T061 and the perf journey of US9. The Android
crossing is proved by row 38 (T022 and T039 are marked on it).

### Targets attached (`adb devices -l`, `devicectl`)

Pixel 6 Pro `19021FDEE001AH` (USB, API 37); through the tunnel Pixel 7 Pro `127.0.0.1:7102` (API 37), Pixel Tablet
`127.0.0.1:7103` (API 37), OPPO CPH2239 `127.0.0.1:7104` (API 30), Redmi Note 5 `127.0.0.1:7105` (API 28);
`127.0.0.1:7101` (the Pixel 6 Pro's tunnel twin) is offline and not used; iPhone 14 over the wire. Run conditions
were applied on the Pixel 6 Pro before row 37.

Later the same day the tunnel had closed (`remote-phones.sh status`: "tunnel: closed", only the Pixel 6 Pro listed)
and was opened again with the owner's `~/Tools/adb-remote-phones/laptop/remote-phones.sh up`: the four phones came
back, the offline twin `127.0.0.1:7101` was disconnected again. `app/tools/apply-device-run-conditions.sh` was then
run on all five: applied on the three Pixels; the OPPO refused both brightness settings (dim it by hand, as
CLAUDE.md says) and the Redmi refused `cmd notification set_dnd on` (API 28). `stay_on_while_plugged_in` reads 15
on the Pixels and 7 on the OPPO and the Redmi; all five awake and unlocked before row 53.

### Phase 3 (US1), decisions taken while building

- **Who wrote what.** The main session: the state types, the store, the controller, `RowGeometry`, the rows and
  Timeline's wiring. Two agents in parallel: the lane (T056, T057, T048, T049) and the header with the live
  controls (T058, T059 less `StripUi`, T050 less the tooltip coverage). A third finishes the engine's
  `automation_late` count. Their reports are recorded below when they arrive.
- **The store reconciles when it is read** (`AutomationViewStore.state(project)`): a lane whose row is gone closes,
  a selection or a cursor is kept only while its lane is open on that setting and its points exist, and a
  remembered setting that no longer resolves (its effect was removed) is forgotten, so the lane shows the row's
  volume again. A change made to the store before a project's first read is emptied by that read.
- **A selection lives only in an open lane.** Closing a lane drops its selection and cursor and keeps what the row
  showed and what is armed.
- **Tests after the code.** `AutomationViewStoreTest` (12) and `AutomationControllerTest` (19) were written after
  the store and the controller, so they were not seen red for the reason they exist; row 39's four failures were
  mistakes of the tests' setup (an update before the first read; a selection expected in a closed lane;
  `historyStep` read as a count of undo steps, which it is not: it counts every settled edit, so a drag's one
  undo step is proved through `undo()`).
- **The controller speaks through a callback** given at construction (`report: (AutomationNotice) -> Unit`):
  Timeline's ViewModel turns a notice into `TimelineMessage.Automation(notice, words)` in its own channel. The
  store needs no binding in `AppBindings.kt` (T053 names one): it is `@Inject @SingleIn(AppScope)` as
  `RackViewStore` is, and Metro finds it by its constructor.
- **Where a point may rest while Snap is off** (`PointGrid`): the Timeline's Snap, and the beats 4 dp span at the
  present zoom (`4 / pixelsPerBeat`, the viewport's zoom being dp for a beat).
- **Values on show.** `TrackUi.gainDb`, `TrackUi.pan`, `StripUi.gainDb` and `StripUi.pan` are the curve's value at
  the 10 Hz position while the setting follows a curve, the stored ones otherwise (research R24); the per-frame
  value is drawn from `LiveValue`. The mixer window's ViewModel takes the application's store too and maps at
  the session's audible position, so its strips do not show the curve's value at 0:00.
- **A clip under an open lane is not the selection.** While a track's lane is open the ViewModel shows the track
  as selected in place of its clip (FR-017), and `TrackLane(dimmed = true)` composes no node for a clip: no
  semantics, no focus, no menu, no handle. The clips are drawn through one layer at 35 %, the grid and a growing
  take stay as they are.
- **The lane lies over the clips in one box** that carries the timeline's scroll and zoom (`viewportGestures`),
  which take what the automation lane leaves.
- **One transition** (`updateTransition(lane != null)`, the theme's `effectiveDuration` and standard easing) gives
  one fraction, read in the row's `layout {}` (its height) and in the lane's draw (the clips' strength), so a
  frame of it composes nothing. On closing, the lane's content goes at once and the height and the brightness
  run back.
- **The vertical clip drag asks `RowGeometry`**: `clipLift` no longer divides by one pitch but calls a function the
  list gives each row (`rowNear(top(i) + height(i) / 2 + dy) - i`), which is the old answer where every row has
  one height. `TrackLane` keeps `rowPitch` for callers without a list (`TrackLaneGestureTest`).
- **The drop target was left on the list's own layout** (`listState.layoutInfo.visibleItemsInfo`), where T055 says
  it asks `RowGeometry`: the lazy list's measured items already are the rows as laid out, with the scroll, a
  transition in flight and the inline settings under a row, none of which `RowGeometry` knows.
- **`TimelineCallbacks.kt` is unchanged** (T060 names it): automation's commands travel beside it as the one
  `AutomationCallbacks` the ViewModel holds for its life, so `TimelineScreen` has nothing to remember.
- **Pinned headers (Expanded) until US8**: `LaneLayout.Column` (a 272 dp row, the lane beside the header column)
  with `LaneStrip` under the track's header in the 200 dp column; every other window `LaneLayout.Strip` until
  US3 adds `Short`. To be confirmed by the owner at T061.

### The two agents' reports on the lane and on the header (Phase 3)

Both finished; their screen tests compile and, at the time of writing, have run on no target and were not seen
red. What they decided, and what they left:

- **The lane** (`AutomationLane.kt`, `LaneDraw.kt`, `LaneGestures.kt`, `ui/curve/CurveHandleDraw.kt`). A dragged
  point jumps under the finger once the touch slop is passed. The lane sends the beats the finger wants and the
  controller places them (Snap, the neighbours). `onSettle()` is called once, also when the gesture is cancelled.
  A secondary press is ignored. Of two points at one place a touch takes the later. A tap in the lead-in adds at
  beat 0. The discs go out as one `drawRawPoints`. The guide line of a dragged point is drawn from the lane's top
  only, not up to the ruler: continuing it wants a layer of Timeline's, which the lane does not own. `grid`, `live`
  and `writing` are parameters already and unused until US2/US3. The pixel test allows 0.75 px and its lanes are
  320 dp wide. Two small allocations remain per touch-down (finding the nearest point); a `nearest` on
  `MutableCurve` would remove them. Not built, by scope: everything outside US1 (the mouse's column, a held touch,
  bend handles, keys, a point's own semantics). No test asserts the three perf sections
  (`AUTOMATION_LANE_OPEN`, `AUTOMATION_POINT_ADD`, `AUTOMATION_LANE_FRAME`) and two-finger gestures over a lane are
  untested: both are owed to US9's and US3's tasks.
- **`AutomationToolkitOnlyTest`** (host, 6 cases) reads every `.kt` under `ui/automation/` and refuses `Path(`, most
  `drawLine(`, and curve arithmetic written by hand (`hypot`, `sqrt`, `pow`, `lerp`, squares), so the lane draws
  through the curve toolkit alone (FR-070).
- **The header** (`LaneHeader.kt`, `LaneStrip.kt`, `AutomationMarkModifier.kt`) and the live controls (`Fader`,
  `GainReadout`, `MixerStrip` and its row, sheet and window). The switch is named "Automation". The setting button
  is `surfaceContainerHigh` with 4 dp corners and no tooltip. `LaneStrip` packs from the leading edge. The
  unavailable switch is a workaround, 0.38 alpha with `disabled()` semantics and the change swallowed, because
  `TembraToggle` has no `enabled` parameter; the component was left as it is (a follow-up for the design system,
  to be asked of the owner, not taken here). `AutomationCopy.switchState` has no reader yet. On a mixer strip the
  mark's words are in the semantics only, since the strip's fader is the upright form without a readout. Not done,
  by scope: `live` and the mark on the track header's `GainReadout` (T072), the pan knob, the sliders,
  `MasterStrip`.
- **Mine, beside them.** `MixerWindowUiState.playing`, `MixerWindowViewModel.automationValues` and the two call
  sites that pass `values` and `playing` to the strips (the agents added the parameters with defaults; without the
  wiring the mixer's faders would not have moved). `AutomationCopy.pointReadout` owns the readout's words
  ("−6.0 dB · 3.1.1"), which the lane's file had written for itself. `TimelineViewModelAutomationTest` is its own
  file beside `TimelineViewModelTest`. `LaneUi.title` comes from `AutomationCopy.listed`. `TrackList` takes a
  hoisted `listState` and a `dropZoneAt`.

### The engine counts what it wrote late (rule 13), and reads a point on its frame

**On devices.** With this engine `:shared:engine:connectedAndroidDeviceTest` is green on all five Android devices
when each runs alone (rows 53, 55, 60, 61 and the Pixel 7 Pro's part of row 54). Run on all five at once (row 54) it
failed on three: the OPPO's connection dropped, and the real-time health case
`audibleSecondsFollowWallTimeWithoutStarvation` saw starvation on the Pixel Tablet and one xrun on the Redmi. Neither
came back alone a few minutes later, on the same build. The cause under the all-at-once run is not established; the
later lanes of this feature run one device at a time.

`automation_late` was reported and never counted; it is now a
measurement: a follower remembers what it has seen of its curve (`CurveCursor::seen`) and, when a block passes a
sudden change, counts it if the change was written more than `kLateFrames` (48) after its frame
(`lateChanges` in `curve_eval.h`; the followers' `takeLate()`, `TransportRenderer::countLate`, the health record).
Readings taken, for the owner to see:

- Two points at one place with the same value are no sudden change and are never counted.
- 48 frames at every sample rate (1 ms at 48 kHz), not a time.
- The count is a lower bound when one write passes more than four points.
- **A bug found on the way and fixed.** A point lying exactly on a frame was read one frame early where
  `frame / framesPerBeat` rounds a double step short (beat 3.25 at 130 BPM): `valueAtFrame` reads the frame the
  point lies on. Kept, with its test.
- The test-only seams (`holdBackForTest`, `holdFollowerBackForTest`) exist under `TEMBRA_BUILD_TESTS` alone.

### Thinning (T063, T068)

- `ThinPoints` is a **class**, where contracts/curve-toolkit-additions.md writes `ThinPoints.within(…)` as on an
  object: the stack of spans it keeps between calls has to belong to someone, so there is one instance per
  thread that thins (the recorder's, the gallery's), and after its first use a call allocates nothing
  (`CurveAllocationTest.thinningARunAllocatesNothingAfterItsFirstUse`).
- Distance is vertical (the value's), as the contract says; two neighbours at one place are both kept; `atMost`
  doubles the tolerance until the count fits and keeps sudden changes regardless.
- **A reading of the contract's "a sine of one period keeps at most twelve".** At the default tolerance (0.9 % of
  the travel) that holds up to a swing of about 0.38 of the travel; a sine over half the travel keeps 15 and over
  the whole travel 17. `ThinPointsTest` asserts 5..12 for a swing of 0.3 and says so. If twelve is meant for a
  full-travel sine, the tolerance has to rise to about 2 %: the owner's word at T074's listening step.
- The gallery's fourth panel, "Thinning", draws a stroke by hand or a built-in sweep, the kept points as beads
  and "Kept 11 of 161 points", with the tolerance on a slider (0…10 %). A developer view only.

### Phase 2's skill review (T045)

`specs/015-automation/evidence/skill-review.md`, section "Phase 2": seventeen findings, all fixed, one of them a
defect (a point at an infinite place passed the document's rules and would have had the engine refuse the whole
table). Beside the skills: a knob's drag no longer walks every curve of the project at each step, and the
contract's row on undo and redo (document-and-session.md §5) now says what the session does: the table is paired
with the arrangement only when the step changed the tracks' order.

### Small things

- `python3 -m unittest discover -s tools/tests` from `app/`: 125 tests, OK (the first third of T043).

### The lane's screen tests, first runs (Phase 3; rows 62 and 63)

The two agents' screen tests and mine had been compiled but never run before row 62. Ten cases failed on the Pixel 6 Pro. In each the test's own assumption was wrong; nothing in the lane, the header or the controls was changed for them.

| Case | What it said | What it was | What was done |
|---|---|---|---|
| `AutomationLaneDrawTest.theSelectedPointIsAHandleWithItsReadoutAndAGuideLine` | "a handle is drawn with no point selected" | the probe swept the whole lane for the handle's colour; at the leading edge the tint lies over the scale's labels and gives a mixed colour that passes for it | the probe looks in the two points' columns |
| `AutomationLaneDrawTest.theReadoutOfAPointAtTheTopStandsBesideItNeverUnderIt` | "the guide line goes on under the point" | the same: a sweep of the lane's whole width under the point, where the tint lies over the default's line | the probe looks in the point's column |
| `AutomationLaneDrawTest.aLaneOnAFrequencyLiesByItsLogarithmicLaw` | expected "20.0 kHz", was "20 kHz" | the test guessed the wording; `SettingUnit.Hertz` writes a whole number of kilohertz without a decimal, as the effects' own controls do | the expectation |
| `LaneHeaderTest.whilePlayingTheValueIsDrawnFromItsSourceAndWrittenAgainOnlyWhenItChanges`, `LiveControlTest.whilePlayingTheFadersHandleIsDrawnFromItsSourceWithoutComposingAgain` (and the readout's twin) | "11 reads in 12 frames" | the source is read in the draw phase, which follows the frame that asked for it; after twelve advanced frames the twelfth's draw may be still to come | at least one read fewer than frames is accepted (the mixer's own test accepts four to six for five) |
| `LaneHeaderTest.whereThereIsRoomTheNameIsWrittenWhole`, `…whereTheStripIsNarrowTheNameIsShortenedAndNeverAControl` | "the value was shortened" | `hasVisualOverflow` on the layout a test is handed for a plain text: that layout is measured again at the widest the text could have had (756 px for a value 138 px wide, row 63), so it always reads as cut off | the test asks for one line as wide as the words ask (`isWhole`), and its message carries the figures |
| `TimelineAutomationTest.choosingItGrowsTheRowAndShowsTheLaneWithItsHeader` | description "Volume" expected, was "Volume, +0.0dB, choose a setting" | my test asked for the whole description where it meant a part | `substring = true` |
| `TimelineAutomationTest.theTrackMenuOffersAutomationAfterEffects` | "Automation comes right after Effects" | my test compared one entry's bottom with the next one's top; the entries' 48 dp touch areas overlap on the menu's 38.4 dp step | the order is read from the tops, one step apart |
| `TimelineAutomationTest.aScriptedPlaybackRunsOnWhileTheLaneOpens` | "and is drawn on after it" | advancing the test's clock does not draw by itself; the read comes with the next drawn frame | a capture has the pending frame drawn, and the time the transport was read with must be a later frame's |

`AutomationLaneGestureTest` (13 cases) and `CurveGalleryTest` passed at once.

### Two of feature 014's tests fail on the Pixel 6 Pro (rows 68 to 70)

The first full device lane of this feature on the Pixel 6 Pro (row 68) ended with two failures in `:shared:ui` that
are not this feature's:

| Case | What it says |
|---|---|
| `ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere` | "the gestures changed neither scroll nor zoom: DpRect(left=30.0.dp, top=524.0.dp, right=330.0.dp, bottom=548.0.dp)" |
| `PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dp…` | "pads.sound.menu.kick is 61 x 63 px, under 44 dp, in 4 beats of 4 steps at 1012.0.dp × 700.0.dp" |

Both fail the same way alone (row 69) and at the last commit `b19d2ccd`, built from a throwaway worktree without
Phase 3 (row 70). They are feature 014's own tests on the branch this one was cut from; its Pixel 6 Pro half had not
been run before. Their causes were not looked for here: the second reads like a rounding at the density the test
fits its 1012 dp window with on a 1440 px display (61 px of the 62.6 px that 44 dp are there), the first uses
places in pixels. **Nothing was changed for them in this branch**: feature 014 is being worked on in the main
checkout, and a fix belongs there. Until then the Pixel 6 Pro's device lane of this branch ends with these two, and
every later row says so. **For the owner.**

`TooltipCoverageTest`'s seven cases are skipped on a phone by their own `assumeTrue` (they need a window wide
enough for the expanded layout); they ran on the Android 17 desktop emulator in row 64.

### Phase 3's skill review (T062; rows 71 to 76 and the rows after them)

`specs/015-automation/evidence/skill-review.md`, section "Phase 3": two defects, eight breaks of a rule, four small
things and three notes on the thinning, from a read-only agent's reading; each fixed with its test first where it
has behaviour, one left with its end named (the setting button has no action until US4's list, T089).

- **The mixer window did not follow a curve while the project played** (a pan that follows a curve stood still
  there; the fader was right). It has the 10 Hz tick the Timeline has.
- **A two-finger tap on a lane was taken as a tap** when the second finger lifted first: it added a point, selected
  one or cleared the selection. More than one finger is the timeline's now, whatever the order.
- **What is seen while a row closes changed**, in a part that is new: the lane and its strip used to go at the
  first frame, the clips jumped up and the row shrank over bare ground; now they stay on show, taking nothing, until
  the row has shrunk over them. **For the owner's eye with the lane's first captures (T061).**
- The header's playing value: no state is written in the draw phase any more (the source is read where the text's
  place is measured too), and its words are written again only when a figure of the readout changes; for that every
  scale says which values read alike (`SettingScale.shownAs`, data-model.md §1.5).
- Thinning: of three or more samples at one place the first and the last are kept, so no place gets a third point;
  the doubling of the tolerance ends for a run with an endless height; the contract's table lists all three members.
- Read from the report and left for their own tasks: the compose compiler's report will list `TimelineViewport`,
  `TimeSignature` and `SettingScale` as unstable where a composable takes them directly, since `:shared:core` is
  built without the Compose compiler (part B step 6); a second finger that takes over a held point's drag was not
  traced (Phase 5).

### The gates marked on rows 76 to 78 (T043, T044)

- T043: the tools' tests (125, noted under "Small things"), `engineHostTest` (680 of 680, rows 52 and 66) and
  `checkAndroidHost` (row 76) are green.
- T044 is marked with two things said plainly. The Pixel 6 Pro's lane (row 78) is green in `:shared:core`,
  `:shared:data` and `:shared:engine`, where `NativeAudioEngineAutomationTest`'s five cases run on the real engine,
  and in `:shared:ui` except for the two tests of feature 014 that fail at the base as well (rows 69 and 70): the
  task as a whole therefore ends "BUILD FAILED" until those are put right where feature 014 is worked on. And the iOS
  half (row 77) is green with the engine's five cases skipping themselves, as every engine test does in the
  simulator's bare process (the correction to rows 35 and 36): the iOS crossing is run by the app itself, by hand at
  T061 and on the iPhone 14.
- `:androidApp:connectedDebugAndroidTest` (the shell's tests and `MemoryLeakTest`), which `checkAndroidDevice` leaves
  out, is row 84: 58 tests green on the Pixel 6 Pro.

### Phase 4 (US2): "Show" and the pass on screen (T066, T067, T073; rows 90 to 100)

Decisions taken while building, each one for the owner to overrule:

- **Who acts on a request.** "Show automation" and a notice's "Show" leave a `ShowRequest` in the automation store.
  The Timeline's screen hands it to its ViewModel in a composition effect, so a request made on a nested screen waits
  until that screen has stepped back and the Timeline is composed again. The nested track settings screen steps back
  on `showRequested`; the row's own inline form closes and an open mixer sheet drops to its half height, or closes
  where it has one height, inside `TimelineViewModel.showAutomation`; the mixer's own window stays as it is.
- **What comes into view.** With a written stretch the view is zoomed and scrolled to it with a tenth of its length
  free at each side, and following is off; without one the view follows the playhead's place, as after a tap on the
  ruler. The row is scrolled to only when it is not in view whole at its open height.
- **Who shows a notice.** The session holds one notice; the first screen in front whose `noticeShown(notice)` returns
  true shows it, so two screens never show the same one. The Timeline, the nested track settings screen and the
  mixer's window show it; the master effects screen gets it with its own story (Phase 9).
- **The mixer's window has a snackbar now**, Material's own as on the other screens, at the foot of the window: a new
  element there, since the window had nothing to say before.
- **"Show" answers to its own tag** (`automation.notice.show`) through `TaggedSnackbarVisuals`; the Timeline's own
  messages keep `timeline.denied.action`. The snackbar's look is Material's, unchanged.
- **"Record moves" in the lane's header** (new, for T061): a 44 dp target with a ring of 8 dp radius and a dot of
  3 dp drawn in `onSurfaceVariant`, in the record colour while its setting is armed, with the header's hover disc and
  a tooltip; at 38 % while a take or a count-in runs.
- **The header column has its own arrangement, pulled forward from T119.** Four controls do not fit one row of the
  200 dp column, so `LaneColumn` puts the setting button on a row of its own above the switch, "Record moves" and
  Close: two rows of 44 dp, which is what `RowGeometry.ROW_COLUMN_OPEN` already keeps under the track's header. The
  strip keeps its one row from 320 dp. T119 finds the column there and adds what Phase 10 asks of it.
- **The stretch being written** is drawn in the record colour over the lane, read from the recorder at each frame in
  the draw phase (no composition, no allocation: `LaneFrame.writeStretch` thins the samples to half a pixel and
  starts at the first one in view). The part of a played curve under it is drawn grey without its tint, the rest
  keeps the row's colour (FR-035). While a pass holds a setting's curve its lane takes no tap and no drag, and the
  controller refuses point edits on it; other lanes are free.
- **Where the tests of "Show" live.** The cases that need the app's own screens behind them are
  `uiTest/…/navigation/ShowAutomationTest.kt` (the shell over the demo project with the real view models), not
  `TimelineAutomationTest`, which is given plain state: the notice with "Show", "Record moves", the take's lock with
  the growing take in the row, and the row brought into view are there. A control's menu is opened with a secondary
  click in these cases; the held touch is `ControlMenuTest`'s and the leak test's.

Three things the tests taught:

- A fixture that takes the main dispatcher away inside `runTest` (`MixerWindowViewModelTest`) fails with
  "Dispatchers.Main was accessed when … unset" when a test ends on a state change it did not drain: `runCurrent()`
  after the last call.
- `assertContentDescriptionContains(text)` asks for the whole description unless `substring = true`.
- A test window wider than the phone's screen hangs over its edges: a node out there exists but takes no pointer.

### The mixer sheet in a 740 × 360 dp window (for the owner; feature 012's, not changed here)

Row 98 measured it: in the shell with the navigation rail, a 740 × 360 dp window leaves the lanes box 115 dp, the
sheet's one height there, and at that height every strip's fader is clipped away whole, so nothing of a fader can be
touched and no control's menu can be opened from the sheet. "Show automation" from the sheet is therefore proved at
360 × 700 dp through the menu (the sheet drops to half) and at 740 × 360 dp by the request alone (the sheet closes).
Feature 012's own tests give a landscape sheet 300 and 400 dp of lanes. Whether a phone on its side really ends up
with a sheet that low is looked at by hand at T074 (the Pixel 6 Pro on its side is 411 dp high).

### Phase 4's skill review (T075; rows 104 to 113)

The review's findings, what was done about each and what was left standing are in `evidence/skill-review.md`
(Phase 4). What it changed that a person can meet:

- A hand that is already on an armed control when Play is pressed holds the stretch its first move begins; before, the
  stretch ended under the hand half a second after the move, as a run of key steps does.
- A move, a grip or a release in the moment after a seek is written where the seek goes. The engine takes a seek in
  its next block and the transport reads the old place until then, so such a move was written at the place playback
  was leaving.
- The notice of a full curve is shown after "Recorded" and no longer lost to it, and each one is its own notice.
- On a nested screen a notice takes the place of the message the snackbar shows; it used to wait for it to go.
- A calm bar beside a bar that was held to sixteen points could leave the hand by 1.4 % of the travel (a model of
  the thinning over 60 000 shapes found 229 such); the lines that reach into a capped bar are measured again and the
  worst is 0.9 %.

### The walk by hand of quickstart §5 and §6 on the Pixel 6 Pro (T061, T074; rows 102, 114 and 119)

The debug app on the Pixel 6 Pro (USB, Android 17) under the run conditions, driven through adb by the nodes' test
tags, with captures in the session's scratchpad and the saved project read off the phone after each pass. The music
stream is silent under the run conditions, so **nothing was listened to**: the listening steps of §5 and §6 are the
owner's (T159).

| Step | What was seen |
|------|---------------|
| §5 1 to 6 | The lane opens from "Automation" in the track's menu; a tap on the line adds a point, a drag moves it with its readout; the fader in the mixer follows the curve while the project plays and carries its mark; closing and reopening the lane keeps the curve |
| §5, saved | After the app was replaced by a newer build (a new process) the track's menu read "Effects · 1" and "Automation · 2" and both curves were there, point for point |
| §6 1 to 5 | A held touch on the Tone knob opens the menu; "Record moves" puts the ring in the record colour round it; a two-bar sweep while playing ends in "Recorded: Tone, Drums" with "Show", which brings the lane on Tone to the front with the stretch in view; the sweep is 4 points; one Undo takes the pass away |
| §6 6 | "Record moves" in the lane's header arms the volume; with the mixer at half height the stretch grows in the record colour at the playhead and the old curve under it is grey, the rest keeps the track's colour; the fader has the ring |
| §6 7 | Released with points ahead, the curve is back on the old one a sixteenth note later (13.60 to 13.85 beats). Released past the last point (Tone, at 23 s), the last point is the release and nothing follows it |
| §6 8 | With the volume armed, a take on the same track: during the count-in and the take "Record moves" is unavailable and the setting is no longer armed. The phone asked for the microphone, allowed for this one time; the take was undone |

Three findings, each fixed and seen fixed on the phone:

- **The strip's controls moved with the value.** The setting button was as wide as its words, so the switch,
  "Record moves" and Close stepped sideways while a fader was moved with the project stopped ("−∞" to "−20.9dB").
  The value now has the room of its scale's widest reading: the button is 113 dp on "Volume" and 170 dp on
  "Distortion · Tone" whatever the value. A small change to the look of a new part, for the owner with the captures.
- **An effect's knob did not show its curve.** Stopped, the Tone knob read the stored 8 kHz where the curve said
  1.4 kHz, and playing, the words under it did not move with it. A card now shows its settings as the curves have
  them at the playhead, and the words under a knob are drawn from the same source as its pointer: 1.4 kHz stopped,
  2.1 kHz under the hand, 2.9 kHz after the pass.
- **A slow ride was written as stairs.** Five seconds of a steady ride of the fader were 25 points. The recorder
  writes a move that comes more than 40 ms after the one before as two points at one place, the value that stood
  and the one it changed to, and thinning kept every such pair. A slow hand makes nothing else: a four-bar fade was
  257 points in the test written for it. The rule is now that a pair is a sudden change only when it is larger than
  the tolerance (`contracts/curve-toolkit-additions.md` §2); the same ride is 5 points: the grip, the value that
  stood until the first move, the step from silence to the fader's first sounding value, the release and the return.

For the owner to know, nothing done about them:

- The notice of a pass goes after Material's own time; a tap on "Show" ten seconds later found it gone. The lane is
  reached all the same through the control's menu ("Show automation") or the track's.
- The lane's setting button opens nothing yet: the list of settings is Phase 6's (T086, T089). Until then a lane
  comes to another setting through "Show" and "Show automation".
- A run of half-decibel steps from the keys is written as a line below 0 dB (the skill review, W.1).

### The same walk on the iOS app whole (T061, T074; `ScreenshotMatrix/testAutomationWalk`, rows 122 to 125)

The iOS lane's screen tests draw a composable into a test scene; none of them has the engine under the whole app,
and row 123 showed one thing the scene cannot show at all. So quickstart §5 and §6 are also walked on the Debug app
itself by an XCUITest, `testAutomationWalk` in `app/iosApp/TembraPerfTests/ScreenshotMatrix.swift`: it drives the
demo project through the accessibility identifiers, prints the lane's own words after each step
(`AutomationWalk: <step>: <words>`), takes a capture after each, and takes every edit back at the end. It runs only
when `TEMBRA_STATES` names `automationWalk`:

    cd app/iosApp && TEST_RUNNER_TEMBRA_CAPTURE_DIR=<dir> TEST_RUNNER_TEMBRA_STATES=automationWalk \
      TEST_RUNNER_TEMBRA_CAPTURE_PREFIX=iphone18pro xcodebuild test -project iosApp.xcodeproj -scheme TembraPerf \
      -configuration Debug -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build \
      -only-testing:TembraPerfTests/ScreenshotMatrix/testAutomationWalk

Three runs of the Debug build and one of the measurement build on the iPhone 18 Pro simulator (iOS 27.1), each
`TEST SUCCEEDED` in a little over two minutes; the
simulator is a clone that `xcodebuild` makes and removes, so none is left booted. The first run's two taps missed
the line: this simulator's demo project has the Drums fader at +6.0 dB from an earlier session, and the walk had
assumed 0 dB. It now reads the level off the setting button ("Volume, +6.0dB, choose a setting") and finds the
line's row from the fader's taper. The third run, step by step:

| Step | The lane's words, and what the capture shows |
|------|-----------------------------------------------|
| §5.1 | "Drums, Volume automation, no points": the lane under the track's strip, the dashed line at the fader's level |
| §5.2 | Two taps on the line: "2 points, on" |
| §5.3 | The first point dragged to the lane's foot: selected, at the handle's full size, readout "−∞ · 3.2.4" |
| §5.4 | Stopped at the start the fader reads "−∞, automated"; playing, "−35.0dB, automated" and rising along the curve; moved by hand, the lane says "off" and the fader "automation off" at "−7.7dB"; the lane's switch puts it "on" again |
| §6.6, §6.7 | "Record moves" in the lane's header, then one steady sweep of the fader up its throw over two bars while playing: "16 points, on" in the Debug build and "10 points, on" in the measurement build (the lane's one older point after the pass included), the notice with "Show", and after "Show" the same lane with the stretch in view |
| §6.1 | A touch held 0.9 s on Distortion's Tone and then moved on without lifting: "menu open false, Tone 8 kHz -> 20 kHz". **This is FR-008 on the app whole**: the menu has gone and the knob followed the finger (the skill review, W.3) |
| §6.1 to §6.3 | Held again: the menu with "Show automation" and "Record moves"; armed, a turn while playing ends in the notice; "Show" brings the lane to "Drums, Distortion · Tone automation, 5 points, on" |
| End | Every edit taken back with Undo: "Drums, Volume automation, no points" |

What the walk found:

- **A steady sweep was written with three small steps in it by the Debug build, and cleanly by the optimised
  one.** In the Debug build the pass was fifteen points (the project file as the app saved it, copied by the walk):
  three times in the first second of the sweep, at beats 5.77, 6.40 and 7.05, two points stood at one place about
  2 dB apart (0.02 of the travel, some 70 ms of the hand's way). The walk was then run on the measurement build
  (`-configuration Perf`, the scheme's own: optimised, and with the developer control that writes the engine's
  health): the same sweep is seven points, the value that stood until the first move, the step from silence to the
  first sounding value, four points along the hand's way up, which slows towards its end, and the release; with
  the grip before it and the return to the old curve after it the pass is nine. No two points at one place but
  that first step. The engine's counters taken before and after the sweep: 514 callbacks in between, no xrun, no
  starvation, nothing late, the longest callback 377 µs. So SC-004's eight points hold for the sweep on the
  optimised build, and the steps were the Debug build's: a Kotlin/Native debug binary draws the mixer and the lane
  several times slower, and moves that reach the recorder late in a bunch are written where the engine then is,
  which is what was heard. Which thread fell behind in the Debug build was not established; smoothness is judged
  on release builds (CLAUDE.md), and T159 looks at one. The same would show on a device whose main thread stalls
  for 70 ms under a moving hand: a step of the size of the way the hand made meanwhile.
- **A selection outlives a pass over its point.** Before the pass the dragged point was selected ("−∞ · 3.2.4").
  The pass replaced it, and afterwards the capture shows the selection on the pass's first point ("−∞ · 1.4.2"):
  the selection is a run of indices, and it is kept while those indices exist (`AutomationViewState.reconciled`).
  The same holds after an Undo of an added point. Neither the specification nor the contracts say what becomes of
  a selection when something else changes its curve. Decided with Phase 5, whose point bar acts on the selection.
- **For the owner, the look of a new part:** with the setting at the top of its scale the dashed line runs through
  the scale's top label at the lane's leading edge, and that label lies over the dimmed clip's name
  (`first-build/iphone18pro-08-selected-point.png`). Not changed.

**The iPhone 14 was not walked.** The same test was built for the phone (Debug, signed with the owner's team,
which is read from the owner's checkout at run time and written nowhere in this worktree) and installed, and the
phone refused to launch the test runner: "The application could not be launched because the Developer App
Certificate is not trusted", three times over six minutes (the first run and two more without building, two
minutes apart, as the performance rounds retry). It needs the owner's hand on the phone (Settings, General, VPN &
Device Management, the developer's certificate, Trust). On a phone the walk first sets the lowest brightness and
presses the volume down sixteen times, since it plays the project; nothing of it ran. Until then the iOS engine
under the app is seen on the simulator only.

**Targets of Phase 4.** Run: the Pixel 6 Pro (rows 120, 121 and 125, and the walk by hand) and the iPhone 18 Pro
simulator (rows 122 to 124 and 128, and the four walks). Not run yet, and owed together with Phase 5's, whose short
arrangement and one lane at a time are what a fold, a desktop window, a tablet and a phone held sideways differ in:
the emulators `Tembra_Desktop_API37` and `Tembra_Desktop_API34`, and the phones behind the tunnel (Pixel 7 Pro,
Pixel Tablet, OPPO, Redmi), which is closed. The iPad Pro 13-inch, iPad mini and iPhone Duo simulators ran the iOS
lane on Phase 4's code afterwards (rows 129 to 131, all green), and the `Pixel_9_Pro_Fold` emulator, opened, the
Android device lane (row 132, green); they run again with Phase 5. Not run: the iPhone 14, for the reason above.

### The first build's captures, put before the owner (T061, 2026-12-23)

In `first-build/`, sent to the owner in the session on 2026-12-23 with the question whether any new part should
look otherwise. They are of the Debug build; the release build is looked at in T159. Nothing existing was restyled.

| File | Target | What it shows |
|------|--------|---------------|
| `pixel6pro-01-track-menu.png` | Pixel 6 Pro | The track's menu with "Effects · 1" and "Automation · 2" |
| `pixel6pro-02-lane-volume.png` | Pixel 6 Pro | The lane under the track's strip: the setting button with its value, the switch, "Record moves", Close; the curve over the dimmed clips |
| `pixel6pro-03-pass-being-written.png` | Pixel 6 Pro | A pass being written: the stretch in the record colour at the playhead, the old curve grey under it, the fader's ring in the mixer |
| `pixel6pro-04-control-menu.png` | Pixel 6 Pro | The menu of a held touch on a knob: "Show automation", "Record moves" |
| `pixel6pro-05-armed-knob.png` | Pixel 6 Pro | The armed knob with its ring in the record colour |
| `pixel6pro-06-notice-show.png` | Pixel 6 Pro | The notice of a pass, "Recorded: Tone, Drums", with "Show" |
| `pixel6pro-07-lane-tone.png` | Pixel 6 Pro | The lane on "Distortion · Tone" after "Show", with the setting button's constant room for the value (170 dp) |
| `iphone18pro-08-selected-point.png` | iPhone 18 Pro simulator | A selected point at the handle's full size with its readout; the dashed line at the top of the scale through the top label |
| `iphone18pro-09-fader-follows.png` | iPhone 18 Pro simulator | Playing: the fader in the mixer follows the curve and carries the mark; the setting button reads the playing value |
| `iphone18pro-10-control-menu.png` | iPhone 18 Pro simulator | The control menu on iOS |
| `iphone18pro-11-pass-shown.png` | iPhone 18 Pro simulator, measurement build | A recorded two-bar sweep of the fader after "Show", with the return to the old curve a sixteenth later (the dot in the top end corner is the measurement build's developer control; the first copy sent to the owner was the Debug build's, with three small steps in the sweep, see the walk above) |

Waiting for the owner's word, with these: the readings listed under "Readings that wait for the owner's word"
above; the setting button's constant value room; the dashed line through the top label; and the things listed "for
the owner to know" under the two walks.

## Phase 5 (US3): editing by touch on a phone (T076 to T085, 2026-12-24; rows 133 on)

### How it was built

Four helper agents of the session wrote the phase from one brief in a side worktree (the tests of T076 to T079
first, then the bar and the controller's commands, the lane's gestures, the one-lane rule with the short arrangement,
and the menu's count with the dot), and their work was put on `015-automation` as one commit (`f3e9f6b4`). A fifth,
read-only, reviewed it with the skills (T085, `evidence/skill-review.md`); its findings and the first run on the
Pixel were fixed in the commit after it.

### Decisions taken while building, for the owner to know

- **A selection is made on the curve as it is.** It goes when the curve's number of points changes (a point added or
  removed elsewhere, an undo) or when a pass writes the setting, because the places it names would then name other
  points. What is left: a change that ends with the same number of points while nothing is being written.
- **Beside the point bar the setting's value gives way first.** In a strip narrower than its content the order is:
  the setting's name whole with its value and the readout on one line; then the readout in two lines; then without
  the setting's value; then the name shortened. At 360 dp the strip shows "Volume", the five buttons and the readout
  in two lines (capture 01). The name says which setting is edited and stands nowhere else; its playing value is the
  least needed while a point is stepped. Every button keeps 44 dp.
- **During a take the strip is the lane's header, whatever is selected.** FR-038 keeps the automation switch and
  Close working during a take and makes the point bar unavailable; in the strip the bar stands in the place of those
  two, so a bar that could change nothing was hiding the two controls that still can. The bar is back when the take
  is over. contracts/automation-ui.md §5 says so now.
- **Only the selected points move.** A drag whose point was removed under it (Delete under another finger, an undo)
  moves nothing more, where it moved the point that had the removed one's place.
- **"Earlier" and "Later" with Snap on go to the next grid line in that direction** (a reading of FR-024's "one grid
  step"): one step from a line, less from a place between two lines, where every recorded point lies. Before, a
  point at beat 4.6 on a quarter grid went to beat 6 with "Later", past beat 5. To reverse if "one grid step" was
  meant from wherever the point lies.
- **"Earlier" stands to the left of "Later" in every writing direction,** and the two glyphs are not mirrored: the
  timeline runs from the left in every locale. The rest of the bar follows the locale.
- **Among several selected points a step is whole for each or not taken:** a point less than a step from the end of
  the range stops the selection, so the shape between its points is kept (FR-028). No screen selects several yet.
- **The header column has no point bar** until T119, and **hold-to-repeat exists twice** (the bar's and the
  metronome's tempo stepper's, with the same times); making them one changes feature 004's stepper and waits for the
  owner's word.
- **In a window less than 432 dp wide and less than 480 dp tall** an armed track's Record button and input meter
  cannot be reached while its lane is open: the lane's strip stands in the track's place. Closing the lane brings
  them back.

### The walk by hand of quickstart §7 on the Pixel 6 Pro (T084; row 141)

The debug app on the Pixel 6 Pro (USB, Android 17) under the run conditions, the display size set for 360 dp
(`wm density 640`: 360 × 780 dp) and reset afterwards, driven through adb by the nodes' test tags; the saved project
was read off the phone before and after the gestures. Captures in `phase5/`.

| Step | What was seen |
|------|---------------|
| Set-up | The lane opened from "Automation" in the Drums track's menu; twenty taps on the line gave twenty points (the lane reads "Drums, Volume automation, 20 points, on"), each tap adding one point and selecting it |
| 1 | A slow drag and a fling that start on a point, a fling that starts on the line between two points, a slow drag and a fling stopped by a touch that start on the bare lane, a drag up and down that starts on the line: the timeline moved, the saved curve was the same file byte for byte afterwards, nothing was selected and Redo stayed unavailable. **Pinches were not made:** adb has no gesture of two fingers; they are among the thousand gestures of `AutomationLaneGestureTest` and wait for a hand at T159 |
| 2 | A tap away from the line with a point selected cleared the selection and added nothing; the same tap with nothing selected added nothing (20 points) |
| 3 | A tap on a point: it grows, the bar takes the header's place ("Volume", −, the readout in two lines, +, Earlier, Later, Delete) and the readout stands above it. Dragged beyond the lane's top it reads +6.0 dB and stops 12 dp inside (48 px at this size), the readout beside it at the lane's top; dragged beyond the foot it reads −∞ and stops 12 dp inside, the readout above it and the guide line up to the ruler (captures 02, 03) |
| 4 | "+" twice and "−" three times from 0.0 dB: +0.5, +1.0, +0.5, −0.5 dB. "Later" and "Earlier" once: 30.4.4, 31.1, 30.4.4. "Later" held for 1.5 s moved it thirteen sixteenths; held for 6 s more it stopped at its neighbour's place, 33.4.4, and one more press left it there; the saved curve has the two points at one place. One Undo took the whole held run back |
| 5 | "Automation" in the Bass track's menu: the Drums lane closed, the Bass lane opened, and the Drums track's "…" button carries the dot (capture 05) |
| 6 | Sideways at the phone's own display size (891 × 411 dp): the strip stands in the track's place with the track's disc and name before the setting button, the lane is 112 dp, the ruler, the strip, the whole lane and the transport bar are in view together (capture 07); the switch and "Record moves" are 44 dp wide and Close 48, each 48 dp tall. Opening the Drums lane there closed the Bass lane; a tap on a point put the bar in the strip with the setting's name, its value and the readout on one line (capture 08) |

**Found by the walk, for the owner:**

- **At the 360 dp display size the phone sideways has 128 dp for tracks, and a row with its lane is 160 dp**
  (capture 06). The window is 780 × 360 dp; the status bar (28 dp), the toolbar (48), the ruler (44), the overview
  strip (24), the transport bar (64) and the gesture bar (24) leave 128 dp, so 32 dp of the lane need a scroll of the
  list and FR-053's "in view together" does not hold there. It holds from a window about 392 dp tall, and on this
  phone at its own display size (411 dp) with 19 dp to spare. `TimelineAutomationTest`'s 740 × 360 dp window has no
  system bars, which is why it passes. The lane cannot be lower (FR-053's 112 dp), so the room would have to come from
  a part that exists: the overview strip (24 dp) and 8 dp more, or the toolbar. Nothing was changed; it is the
  owner's choice.
- **A selected point near the lane's left edge has its readout over the scale's top label** (capture 01): the
  readout is held inside the lane and stands above the point.
- **In the short lane a point at 0 dB has its readout beside it,** not above: there are 37 dp over it. Beside, it can
  lie over the next point (capture 08).
- At 780 × 360 dp the navigation rail's last item is cut at the window's foot. It is feature 002's rail and not
  changed here.

### Targets of Phase 5 at its close (T084)

| Target | What ran | Result |
|--------|----------|--------|
| JVM host | `checkAndroidHost` (row 139) | Green: 2 806 tests in five modules |
| Engine host (C++) | `engineHostTest` (row 139) | Up to date from its last green run; nothing under `engine/` changed in this phase |
| iPhone 18 Pro simulator | `checkIos` (row 140) | Green: 4 416 tests, the thousand gestures among them (11 s) |
| Pixel 6 Pro (USB, Android 17) | `checkAndroidDevice` (row 142), the app's tests (row 143), the automation package alone (rows 134, 138), quickstart §7 by hand | Green but for feature 014's two base failures |
| iPad Pro 13-inch (M5), iPhone Duo and iPad mini (A17 Pro) simulators | `checkIos` on each (rows 144 to 146) | Green: 4 416 tests each |
| `Pixel_9_Pro_Fold` emulator | `checkAndroidDevice` opened (row 147), the automation package closed (row 148) | Green: 4 411 cases opened, 304 closed |
| `Tembra_Desktop_API37` emulator (Android 17 desktop) | The automation, timeline and design-system packages (row 149), the app's tests (rows 150 to 152) | Green: 896 cases with the tooltip coverage; the app's 59 but for one of feature 011's window tests, which failed on the emulator's animation setting and passes with it put right |
| `Tembra_Desktop_API34` emulator (Android 14 desktop, no touchscreen) | The same three packages (rows 153 and 154) | Green: 896 cases, the tooltip coverage's 8 skipped; the first run was on the lock screen and is no result |
| The phones behind the tunnel (Pixel 7 Pro, Pixel Tablet, OPPO, Redmi) | Not run on Phase 5's code alone | The tunnel is closed; they run with Phase 6, whose code holds this phase's |
| iPhone 14 | Not run | Its test runner is refused until the owner trusts the developer certificate on the phone (Settings, General, VPN & Device Management) |

## Phase 6 (US4): any knob of any effect, and the pan (T086 to T093, 2026-12-24; rows 155 on)

### How it was built

Four helper agents of this session wrote the phase in a side worktree from one brief, tests first: the list's model
and mapping, the list itself with its anchors, and the timeline's and the navigation's cases among three of them, the
live sliders and the plot with the fourth. I brought their work into this worktree, ran it (rows 155 to 163), corrected
three things of the tests' own and one import of mine, and committed it as `3ba47f95`. A read-only agent then reviewed
it with the phase's skills; its findings, what was done about each and the lanes run on the fixes are in
`evidence/skill-review.md`, the fixes in `c7cfd3fd`. The side worktree and its branch are removed.

What the first runs showed that was the tests' own:

- **A menu's row stays composed while the menu leaves** when the test's clock stands still: three cases looked for
  the list's row 700 ms after a choice and found it (row 156). They now step frames until the row has gone, up to a
  bound (`assertTheListHasGone`).
- **A slider's node is wider than its layout.** Material gives the slider's node 20 dp more than the slider is laid
  out with (260 dp around 240), and the Pixel 6 Pro scales a capture of bounds that reach past the window. The probe
  of the handle's place had measured against the node's bounds and saw the handle at 0.870 of the track for 0.909
  (rows 160 to 162); it now measures the handle against the rail in the same picture (row 163).
- **The Kotlin compiler's incremental state failed once** inside `:shared:ui:compileAndroidDeviceTest` with no source
  error ("FqNames can't be derived from DirtyData.dirtyLookupSymbols", row 158) and did not come back after
  `:shared:ui:cleanCompileAndroidDeviceTest` (row 159).

### Decisions taken while building, for the owner to know

- **The list rides in the lane's state** (`LaneUi.settings`), made by the mapper with the lane. Its headings, the
  word "Automated" and the line without effects, are rows of the menu that cannot be chosen.
- **The row of the setting the lane shows is the checked one**, under "Automated" and under its effect alike.
- **The mark in a list's row stands in the row's start padding**, a dot or a ring 8 dp across from 4 dp in, and the
  label begins at 12 dp: the two touch. It is a new part; the capture goes to the owner, who may want room between
  them.
- **The Master row's list says "No effects on the master"**, words the contract did not hold; contract §6 and §12
  hold them now.
- **"Not in use: …" stands in the lane**, at the top of its plot at the start, beside the scale's top label and a
  little smaller than it (10 sp beside 11 sp), not under the header's name: the header is one row under 840 dp.
  Contract §5 says so now.
- **Choosing a setting does not open a closed lane**, and after Undo of a removed effect the lane stays on Volume,
  where it fell back to: the store does not remember what it showed before the effect went.
- **`MenuItemSpec` gained two optional fields**, a modifier for the row and a description for a screen reader; no
  existing menu passes either. `TembraSlider` gained `live`, before its slots.
- **An effect's card shows the values on show**, the curve's at the playhead, beside its stored settings; a turn of a
  knob and a move of a plot's handle are built on the stored settings with only the moved setting taken from what is
  on show.
- **The track settings' two sliders show the value on show** as the fader and the lane do (the review's finding 2);
  before, they showed the stored gain and pan whatever the curve said at the playhead.
- **While a hand holds a slider whose moves a pass writes, the handle stands where the hand has it** (finding 1).
- **A plot's handle is taken from where it is seen** by a drag, the keys, the wheel and a pinch (finding 3).
- **The pan slider's written value is drawn by a part of its own** without the performance section the handles
  have; the selected node's readout on a plot and a tooltip's place still compose about ten times a second while a
  source is followed. Neither is measured yet.
- **A notch's gain and a shelf's or a cut's width count as in use** (the review's 10d): the data model names the
  cut's gain and the synced delay's time alone. Whether the others should turn grey too is the owner's to say; it
  needs words for their lines.

### The walk by hand of quickstart §8 on the Pixel 6 Pro (T092; row 172)

The debug app on the Pixel 6 Pro (USB, Android 17) under the run conditions, driven through adb by the nodes' test
tags, the Drums track of the demo project given a Reverb and a Parametric EQ first. The music stream is silent under
the run conditions: **the step's "listen" was not listened to.** Every edit was undone at the end (sixteen steps of
Undo) and no touch was left held. Captures in `phase6/`.

| Step | What was seen |
|------|---------------|
| 1 | The lane's setting button opens the list: "Volume" with the tick, "Pan", then "Reverb" and "Parametric EQ" with their arrows (capture 01). "Parametric EQ" opens the second list in the first one's place, twelve rows from "Band 1 · Frequency" to "Band 4 · Width", 360 dp tall and scrolled for the last five (capture 02) |
| 2 | Band 3's Frequency chosen in that list: the lane reads "Drums, Parametric EQ · Band 3 · Frequency automation, no points"; two taps on its line and two drags gave a sweep from 67 Hz to the top. Pan: a sweep from "L 100" at bar 4 beat 3 to "R 100" (capture 03; the scale reads R 100, C, L 100). The reverb's Mix: a rise from 25 % to 100 %. The list then has "Pan" with its dot in its own row and, under "Automated", "Reverb · Mix" (ticked, the lane's own) and "Parametric EQ · Band 3 · Frequency", each with its dot (capture 04). A screen reader is given "Pan, automated", "Reverb · Mix, automated" |
| 3 | Playing with the track's effects open: the Mix knob stood at 25 % stopped, 30 % three seconds in and 78 % ten seconds in, its dot beside it, and the reverb's plot rose with it over the grey stored curve (capture 05). With the equaliser's card open the third node stood at the plot's left (67 Hz) stopped and had travelled past the first node eight seconds in (capture 06); the plot's words for a screen reader, stopped at the start, name the value on show ("band 3 bell 67 Hz") |
| 4 | A finger held on the Decay knob while the project played: the menu with "Show automation" and "Record moves" (capture 07, at 12.9 s, the Mix at 99 %). "Show automation": Timeline in front with the lane on "Reverb · Decay", a dashed line at 1.8 s between 10 s and 0.2 s, "Tap the line to add a point", and the project still playing (capture 08, at 27.3 s) |
| 5 | Band 3's Gain chosen and given a point; band 3 made a high cut on its card (its Gain and Width knobs go disabled there): back on Timeline the lane reads "…Band 3 · Gain automation, 1 point, not in use", its line and point grey, "Not in use: this band is a cut" at the top of the plot (capture 09) |
| The hand in a pass (the review's finding 1) | Volume armed in the lane, the project playing, the track's settings open: the gain slider, ringed in the record colour, was dragged slowly to the right. Its handle stood under the finger all the way (capture 10, mid-drag at −14.4 dB) and stayed at −1.3 dB after the lift, with the dot of a curve; the lane then read "Drums, Volume automation, 5 points, on" (capture 11) |

The phone asked twice whether Tembra Audio may send notifications, the app having been installed afresh after row
143's run removed it. The first question was LeakCanary's (below) and was left unanswered with Back; the second was
the app's own at the first Play, and was answered "Allow", as a user who plays would, so that the walk could go on.

### The same walk on the iOS app whole (`ScreenshotMatrix/testAutomationWalkEffects`)

Quickstart §8 is also walked on the Debug app itself by an XCUITest, as §5 to §7 are: `testAutomationWalkEffects` in
`app/iosApp/TembraPerfTests/ScreenshotMatrix.swift`. It gives the first track a Reverb and a Parametric EQ, does
the five steps through the accessibility identifiers, prints the lane's own words after each
(`AutomationWalk: <step>: <words>`), takes a capture after each and undoes everything at the end. It runs only when
`TEMBRA_STATES` names `automationWalkEffects`:

    cd app/iosApp && TEST_RUNNER_TEMBRA_CAPTURE_DIR=<dir> TEST_RUNNER_TEMBRA_STATES=automationWalkEffects \
      TEST_RUNNER_TEMBRA_CAPTURE_PREFIX=iphone18pro xcodebuild test -project iosApp.xcodeproj -scheme TembraPerf \
      -configuration Debug -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build \
      -only-testing:TembraPerfTests/ScreenshotMatrix/testAutomationWalkEffects

Two runs on the iPhone 18 Pro simulator (iOS 27.1), each `TEST SUCCEEDED`, 3 m 18 s and 3 m 58 s; the simulator is
a clone that `xcodebuild` makes and removes. The first run's walk reached into a card that was closed (the rack keeps
one card open at a time) and looked at the Mix before its curve had begun; the walk now opens a card before it asks
for what is inside, and its rises begin a second or two into the project. The second run, step by step:

| Step | Printed |
|------|---------|
| 8.1 | "list: volume true, pan true, effects ["Reverb", "Parametric EQ"]"; "the equaliser lists 12 of 12 settings, first Band 1 · Frequency" (the last row is composed below the list's 360 dp and has no words until it is scrolled to) |
| 8.2 | "chosen: Drums, Parametric EQ · Band 3 · Frequency automation, no points"; then "2 points, on" for the frequency, the pan and the mix; "under Automated: ["Reverb · Mix, automated", "Parametric EQ · Band 3 · Frequency, automated"]; pan reads Pan, automated" |
| 8.3 | "Mix stopped 25 %, playing 25 %, three seconds on 25 %" (see below: the capture of that moment shows 33 %); "the third node stood at x 266 stopped, 267 playing, three seconds on at 292" |
| 8.4 | "after Show automation: Drums, Reverb · Decay automation, no points; still playing true" |
| 8.5 | "gain, the band a bell: …Band 3 · Gain automation, 1 point, on"; "gain, the band a cut: …1 point, not in use" |
| end | "undone, lane Drums, Volume automation, no points" |

### Both walks on the iPhone 14 (physical, iOS 27.2.1)

The owner trusted the developer certificate on the phone on 2026-12-24 and allowed a helper agent for it. I built the
Debug app and the test runner for the phone (`xcodebuild build-for-testing`, the signing team read from the owner's
own checkout at run time and written nowhere), and a helper agent of this session ran the two walks with
`xcodebuild test-without-building -xctestrun …`, which needs no team and no build, exported the captures from the
result bundles and looked at sixteen of them; I looked at two of those myself. The test lowers the screen's
brightness and presses volume-down sixteen times before it starts; that the phone was dim and silent was not seen
from the Mac. Both walks `TEST EXECUTE SUCCEEDED` at the first try, 2 m 19 s and 4 m 30 s.

- **`testAutomationWalkEffects` (§8)** printed on the phone what it prints on the simulator, line for line, but for
  the node's places on the narrower plot (258, 261, 283). The list's rows, "Parametric EQ · Band 3 · Frequency"
  among them, and the header "Parametric EQ · Band 3 · Gain +0.0dB" with its switch, "Record moves" and Close fit in
  390 pt. Its knob read "25 %" to a screen reader while it showed 35 %: the first run's build was made before the
  fix below.
- **`testAutomationWalk` (§5 to §7)** did its §5 steps and §6.1 to §6.3 as on the simulator (the fader read −41.2 dB
  playing and −13.3 dB by hand: this phone's demo has the Drums at 0 dB, the simulator's at +6 dB). **It did not do
  §6.6 and §6.7:** the walk selects a point in §5.3 and never let the selection go, and since Phase 5 the point bar
  stands in the place of the switch and "Record moves" while a point is selected ("no automation.lane.0.switch",
  "no automation.lane.0.record"). The walk's own fault, and the same on the simulator since Phase 5, where it had
  not been run again; it now taps away from the line after §5.3 (the second run, below).
- **The second run, on a build with the fixes below** (both walks `TEST EXECUTE SUCCEEDED` again, 2 m 35 s and
  4 m 30 s). The first walk now does every step: "5.4: switched on again, …2 points, on", "6.6: Drums, Volume
  automation, 23 points, on, notice true", "6.6: after Show, …23 points, on", and the notice "Recorded: Volume,
  Drums" with "Show" stands above the mixer (`phase6/iphone14-walk-6-6-recorded.png`); the tap that lets the
  selection go added and moved nothing (two points before and after it). The sweep of two bars was written as 23
  points on this Debug build, against 10 to 19 on the simulator's: the stairs of a Debug build, as in Phase 4's
  notes. The second walk reads the knob moving: "Mix stopped 25 %, playing 26 %, three seconds on 55 %", and the
  third node "reads 5.9 kHz, 0 dB" where it read 2.5 kHz; under the playing node the band's row reads
  "3 · Bell · 3.3 kHz · +0.0dB" (`phase6/iphone14-walk-8-3-playing-node-after.png`; the first run's capture beside it
  has "2.5 kHz" under a node in the same place).
- **Not explained: the node's frame as XCUITest reads it.** In both runs the third node's frame stood at x 258, 261
  and 283, and in the second its value read a tenth of a second after the last of them says 5.9 kHz, which on the
  plot's axis lies some 10 pt further right. The handle is placed from the frame of the moment
  (`CurveHandle`'s `offset { }`), which no capture of that instant shows; whether the frame iOS hands a test or
  VoiceOver for a node that moves by placement alone is refreshed late was not looked into. For the screen reader's
  pass (T117, T157).
- **On this phone the mixer at half height lies over the lane's foot** (`phase6/iphone14-walk-5-4-playing.png`): the
  point at −∞ is half behind the sheet's top edge and the scale's foot label is cut. On the 844 pt tall phone the
  open row and half a sheet do not both fit; the simulator's taller phone shows the lane whole. Feature 012's sheet
  and Phase 3's row, neither changed here: for the owner to see.

### Found by the walk

- **Fixed: an effect's knob said a stale value to a screen reader while the project played.** The iOS walk reads a
  knob's accessibility value: the Mix read "25 %" four and seven seconds into its rise while it showed 33 % and more.
  The knobs draw each frame's value from the telemetry, but what is composed, the value a screen reader is given
  when it asks (FR-040) and the one a key steps from, came from the rack's state, and nothing mapped that again while
  the project played: Timeline's rows and the mixer window's strips have a ten-a-second mirror, the track settings'
  two sliders ride on the transport's, the rack had none. `RackController.ui` now has a beat of its own, every 100 ms
  while the project plays and a setting of the rack has a curve or a pass writes
  (`aCardsValuesOnShowFollowTheListenerWhileTheProjectPlays`, seen to fail first in row 173: "0.2 is not 0.5"). A
  rack without a curve is not mapped again, so the effects journeys' load is as it was; with a curve, the cards of
  that rack compose ten times a second while it plays, which the measurement phases have yet to weigh. The walks
  above were made before this fix; the knob's words were not read again on a device after it.
- **Fixed: an equaliser's band row and a closed card's small picture showed the stored value.** Seen on the
  iPhone 14's capture of the playing equaliser (`phase6/iphone14-walk-8-3-playing-node.png`): the third node stands
  between 1 kHz and 10 kHz where its curve has taken it, and the row under the plot still reads
  "3 · Bell · 2.5 kHz · +0.0dB". The card gave its rows the stored settings, and the closed card's picture was drawn
  from them too, while the knobs and the plot beside them show the values on show. Both now read `EffectUi.shown`;
  a band's switch is still built on what is stored
  (`anEqualisersRowsReadTheValuesOnShowAndABandsSwitchKeepsWhatIsStored`, `aClosedCardsPictureIsOfTheSettingsOnShow`,
  both seen to fail first in row 177). They change with the rack's beat, ten times a second, and not each frame.
- **LeakCanary during the walk (for the owner; nothing changed).** On the Pixel LeakCanary found one object held
  after it should have gone: the popup of the lane's first list, closed by the choice of an effect's row
  (`evidence/leakcanary-popup-2026-12-24.txt`). The path holds no class of the app: a live layout node's cached
  differ (`NodeChain.cachedDiffer`) holds a list of modifier elements that belongs to the popup's anchor. Read
  against the sources of Compose UI 1.13.1, the lists are taken from one pool for the whole window and a differ
  keeps pointing at a list it used after the list has gone back to the pool; the heap was not opened to confirm
  that reading. The sequence list, effect, setting was then repeated nine times: one more popup was held (the first
  list again, in the third round) and none in the six rounds after, so it does not grow with each use, and 150 kB
  hang on each. A menu the feature did not touch was not put through the same loop, and no report of it was found
  upstream. `MemoryLeakTest` does not open a menu.
- **Quickstart §8 step 2 said the list shows "the three under Automated".** FR-012 and contract §6 put under the
  heading every *other* setting with a curve: the pan keeps its own row with its dot, and the two knobs stand under
  the heading. The quickstart's sentence now says so.
- **For the owner's eye, on a release build (T159):** the dot touches the label in the list's rows (captures 04 and
  `iphone18pro-walk-8-2-automated`); "Parametric EQ · Band 3 · Frequency" fills its row to the list's edge on both
  phones; "Not in use: this band is a cut" begins right after the scale's top label and lies over the clip's name
  (capture 09).

### Targets of Phase 6 at its close (T092)

| Target | What ran | Result |
|--------|----------|--------|
| JVM host | `checkAndroidHost` (rows 175, 179) | Green: core 1 032, engine 118, data 241, ui 1 423, the app 26 |
| Engine host (C++) | `engineHostTest`, made to run (row 175) | Green |
| iPhone 18 Pro simulator | `checkIos` (rows 171, 179); both walks through the app whole | Green: core 1 032, engine 176, data 249, ui 3 047 |
| Pixel 6 Pro (USB, Android 17) | `checkAndroidDevice` (row 176), the app's tests (rows 180, 191), the effects' screen tests with the last fix (row 178), quickstart §8 by hand | Green but for feature 014's two base failures |
| iPad Pro 13-inch (M5), iPhone Duo and iPad mini (A17 Pro) simulators | `checkIos` on each (rows 181 to 183) | Green; the iPad Pro's counts were not read before the next run wrote over them |
| `Pixel_9_Pro_Fold` emulator | `checkAndroidDevice` opened (row 184); the automation, effects and track-settings packages closed (row 186) | Green: 4 499 cases opened, 820 closed |
| `Tembra_Desktop_API37` emulator (Android 17 desktop) | The automation, effects, track-settings, timeline and design-system packages (row 188) | Green: 1 415 cases with the tooltip coverage |
| `Tembra_Desktop_API34` emulator (Android 14 desktop, no touchscreen) | The same five packages (row 189) | Green: 1 415 cases, 8 skipped |
| Pixel 7 Pro (through the tunnel, Android 17) | The automation, effects and track-settings packages (row 190) | Green: 820 cases |
| Pixel Tablet, OPPO CPH2239, Redmi Note 5 (through the tunnel) | Not run on Phase 6's code alone | One phone took seventeen minutes through the tunnel; these three run once with Phase 7, whose code holds this phase's, and are named there |
| iPhone 14 (physical, iOS 27.2.1) | Both walks through the app whole, twice (the second on the fixed build) | Every step done on the second run; one reading not explained (the node's frame, above) |

Each emulator and simulator started for this phase was shut down after its run. The app's own device tests leave the
Pixel 6 Pro without the app; the walks install it again.

## Phase 7 (US5): the hand still wins (T094 to T101, 2026-12-24; rows 192 on)

### How it was built

Four helper agents of this session wrote the phase in a side worktree from one brief, tests first: the session's
notices and the controller's "Clear automation", the hands' calls (rules 6 and 7 of
`contracts/document-and-session.md` §5), the two menus, and the glide to the curve. I read their work against the
tasks and the contract, closed four gaps in it there (below), brought the whole into this worktree, ran it (rows 192
on) and committed it. A read-only agent then reviewed it with the phase's skills; its findings, what was done about
each and the lanes run on the fixes are in `evidence/skill-review.md`. The side worktree and its branch are removed.

The four gaps closed before the merge:

- **A knob returned to the value its setting already holds** was no edit, so a double tap on a knob whose stored
  value is the default while its curve shows another did nothing, against rule 7. The knob now reports it
  (`RackCallbacks.onReturn(id, key)`), and the rack answers with an edit that names the key only where the setting
  follows a curve that shows another value.
- **A plot's handle returned to its defaults** had the same hole; `PlotState.home` now names the settings it moved
  from where they were seen (`RackCallbacks.onHome(id, settings, moved)`).
- **The track settings' gain slider compared a tenth of a decibel with the unrounded value on show**, so a touch
  that changed nothing could count as a change (rule 6). Both sides go through one `sliderGain` now.
- **"Turn on" stayed on offer after another project was opened.** Its message now carries when it is over
  (`AutomationMessage.passed`), and the notice is taken down then.

### A defect of an earlier phase that this phase's first run found

`AutomationTelemetryAllocationTest.readingALiveValueAllocatesNothing` failed at the first host run (row 192) and
again alone (row 193), though nothing of Phase 7 is on the path it measures. What it showed is real and older:
**a knob's travel was read through `ClosedFloatingPointRange<Float>`, whose two ends come boxed**, so every frame of
a knob that follows a curve allocated two to four small objects (about 50 bytes a knob and frame; 126 bytes a call
for the four kinds of setting together, row 201). The host JVM's optimising compiler removes such a box when it has
compiled the path in time, which it had on every run before this one; Android's runtime does not remove it. Rows 194
to 201 are the way there.

- The conversions now work on plain numbers: `SettingLaw.travelOf` and `valueAt` take the two ends as floats,
  `EffectSetting` keeps them, and `PanScale` and `MasterVolumeScale` hold a value against their own two figures.
  The forms that take a range stay for the callers that convert once.
- **The shared UI module's host tests run with `-XX:-DoEscapeAnalysis -XX:-EliminateAllocations
  -XX:-EliminateAutoBox`** (`app/shared/ui/build.gradle.kts`), so that the four `*AllocationTest` classes count what
  the code itself allocates. Without the fix and with the flags the test fails every time (row 201); with both, the
  four classes pass (row 202), feature 013's plots and curves among them.
- The test reads all four kinds of scale now (a track's volume and pan, the master volume, an effect's knob); before
  it read two.

### Decisions taken while building, for the owner to know

- **"Automation cleared" is a notice of the session**, like "Automation off" and the full curve's, and not the
  screen's own message as research R29 first had it: whichever screen is in front shows it once. Its "Undo" is good
  only while the removal is the latest step of its project; after any other step the notice is taken down. R29's "As
  built" paragraph, the contract's §7 and the data model say so.
- **"Turn on" is not refused when the history has moved on** (FR-041 as clarified): it switches on those of the
  notice's settings that still have a curve that is off, as one step, and is over when another project is open.
- **A hand-over is said for a hand's edit only.** A written move, an undo and a redo say nothing.
- **The lane header has a new button, "More"**, between "Record moves" and Close, with the one entry "Clear
  automation" (Phase 8 adds "Select all"). It is a new part for the owner's eye. **At 360 dp wide the short
  arrangement no longer has room for the track's name**: the disc stays, the name is left out, every control keeps
  its 44 dp. From 404 dp the name is back.
- **A control's menu gains "Turn automation off" or "Turn automation on" and "Clear automation"** when its setting
  has a curve, after "Record moves".
- **The glide is a `ValueGlide`, not the toolkit's `CurveGlide`** that T099 names: `CurveGlide` moves a whole curve's
  picture between two shapes, and here one value goes to a target that itself moves while the project plays. It
  glides the difference to the target over the standard duration, so it joins a moving curve without a jump; it sets
  out only when the automation goes on while the control is on show, is there on the next frame under reduce motion,
  and a hand ends it where the handle stands.
- **The pan slider's readout says the curve's value at once** while its handle glides.
- **The master's fader and slider do not glide yet, and the master's effects screen shows no automation notice**:
  both come with Phase 9 (T112).
- **A touch that changes nothing switches nothing off** (rule 6) on the Timeline's header, the mixer and the track
  settings: the value is compared with the one on show. While a setting is armed and the project plays, every move
  counts, since a pass writes it.
- **A preset and "Reset to default" switch off only the automation of the settings whose value on show they
  change** (rule 7), and carry and change no curve (FR-061).

### Found by the Pixel's first run: a slider's handle flashed at the curve's value before its glide

Three glide cases of `LiveControlTest` failed on the Pixel 6 Pro (row 203): when a setting's automation went on, the
handle of the track settings' gain or pan slider showed the curve's value for one frame and only then set out from
where it had stood. The fader and the knob were not affected. The slider moves its handle in a layer, and Compose
runs a layer's block before the composition's effects, so the handle was asked before the glide had been told to
start, and kept that answer for the frame (rows 204 and 207 are the two runs with temporary logging that showed
it). Three changes cured it together (rows 205, 206, 208): the gliding source says when a composition has written to
it and the slider asks again in the same frame; the glide takes the place it starts from in composition; and the
glide keeps the place of the frame before for a source that is asked twice in a frame. Two cases were added for a
slider and a fader that already draw from their source when automation goes on; the slider's was seen to fail first.

### What the review found, and what was done (T101)

The review's record is `evidence/skill-review.md`, "Phase 7". In short:

- **While the project played, a sideways drag of an equaliser's node switched the gain's automation off** and said
  "Automation off" of a setting the hand had not moved. The plot now names the settings its gesture moved
  (`RackCallbacks.onHandle(id, settings, moved)`, a new callback beside `onAdjust`, which stays the knobs'), at rest
  and playing alike.
- **An armed knob's return to the value its setting already holds was lost on a first pass** (Home or a double tap
  on a knob whose stored value is its default, or a ride back to an end stop): the recorder never saw it. Every
  report of a knob that a pass writes is now a sample.
- **At rest, a handle moved onto the value its setting already holds left the curve on.** It hands the setting over
  now, in a step that changes no stored value.
- **A slider that follows a curve read boxed numbers at every frame.** Plain numbers now, measured by a new case of
  `AutomationAllocationTest`; the percent fader scale and the recorder's stretch were given plain ends as well.
- **On the Timeline a notice can wait up to ten seconds behind another message.** A late "Automation off" for a
  setting whose automation is on again is now taken down unshown (the session answers that it has nothing left to
  say; contract §7 holds the sentence). The Timeline's queue itself is left as feature 010 made it.

For the owner to know: a handle's drag still stores the value on show of its other setting (a node dragged to the
side stores the gain its curve showed, under the curve that stays on); and the two JVM-flag and callback changes
above touch a build file and the rack's callback holder.

### The walk by hand of quickstart §9 on the Pixel 6 Pro (T100; rows 215 and 219, 2026-12-27)

The debug app on the Pixel 6 Pro (USB, Android 17) under the run conditions, driven through adb by the nodes' test
tags, on the demo project. The music stream is silent under the run conditions: **the steps' "listen" was not
listened to.** Captures in `phase7/` (`pixel6pro-01` to `-14`).

| Step | What was seen |
|------|---------------|
| 1 | The Drums' volume given a curve from 0 dB at bar 3 down to −40.1 dB at bar 15. Playing from bar 7 with the mixer open, the fader followed it (−13.1 dB at 14.3 s, its dot beside it; capture 01). The fader dragged down by hand: it stayed where the finger left it (−31.6 dB, and still there two seconds on; captures 02 and 03), the notice read "Automation off: Volume, Drums" with "Turn on", the dot became a ring, the curve went grey and the lane's switch off, and the project played on |
| 2 | "Turn on" tapped while playing: the switch on, the curve in the track's colour, the dot again, the fader at the curve's value (−22.2 dB at 18.6 s; capture 04), the notice gone. The glide is shorter than the time between two captures; `LiveControlTest` holds it |
| 3 | At rest the fader moved again: −9.5 dB, off, the notice (capture 05). One Undo: −38.0 dB, the curve's value at the playhead, the switch on and the dot back, together (capture 06, in which the notice still stands: "Found by the walk" below; capture 07 is the same step on the fixed build, the notice gone with the undo) |
| 4 | Playing, the lane's switch off (capture 08: grey curve, ring, the header holding −6.8 dB) and on again (capture 09). No notice either way, the project played on, and the log has no crash and no underrun line |
| 5 | A Distortion on the Drums, its Mix given a curve of one point at 100 %. The preset "Tape Glue", whose Mix is 100 %: no notice, the plot's words "Tape, drive 20 %, mix 100 %", Mix's automation still on (capture 10). The preset "Warm Tube", whose Mix is 80 %: "Automation off: Mix, Drums" with "Turn on" and a ring beside the Mix knob at 80 % (capture 11); the lane then reads "Drums, Distortion · Mix automation, 1 point, off", so the curve is kept |
| 6 | "Clear automation" in the lane's menu: "no points" at once, the header "Distortion · Mix 80 %" and the dashed line at 80 %, "Automation cleared" with "Undo" (capture 12). "Undo": "1 point, off" again and the notice gone (capture 13) |
| The review's finding 1, by hand | A Parametric EQ on the Drums, band 2's Gain given a curve at +9.7 dB over a stored 0 dB. Playing with the card open, band 2's node was dragged to the side: the plot's words went from "band 2 bell 400 Hz 9.7 dB" to "844 Hz 9.7 dB", no notice came, the Gain knob kept its dot (capture 14), and the lane read "1 point, on" afterwards |

Not done by hand: Home on an armed knob during a first pass (the review's finding 2). A double tap cannot be timed
through adb; `RackControllerTest`'s case, seen to fail before the fix (row 209), holds it.

The phone asked whether Tembra Audio may send notifications at the first Play after each start of the app, which
row 214's run had removed and row 215 installed afresh. The question was left unanswered with Back both times; the
project plays behind it.

The edits were undone at the end as far as the app's history went. The volume curve was older than that history
(the app was installed again for the fix in between, row 219), so it was cleared through the lane's menu, which
leaves the Drums' volume where the curve had it at the playhead. That project is the walk's own install's. No touch
was left held.

### Found by the walk

**"Automation off" stayed on show after an undo had made it untrue** (capture 06): the fader was back on its curve
and the lane's switch on, and the notice still said "Automation off: Volume, Drums" and offered "Turn on" for the
rest of its ten seconds. The review's fifth finding was the same untruth for a notice that waits; this is the one
that is already on show. The message is now taken down when every setting it names follows its curve again or has
lost it, by an undo, the lane's switch or "Clear automation" from any screen, as it is when another project opens
(`AutomationController.handedBack`; `contracts/document-and-session.md` §7 says so). Two cases of
`AutomationControllerTest` were seen to fail first (row 217) and pass with it (row 218), and the Pixel shows it
(capture 07). "Turn on" still stays good whatever else is edited meanwhile (FR-041).

### The walk of quickstart §9 on the iPhone 18 Pro simulator (T100, 2026-12-27)

`ScreenshotMatrix.testAutomationWalkHandOver` (new; it runs only when `TEMBRA_STATES` names `automationWalkHandOver`)
on the Debug build with the fix above, the app whole with its engine on the demo project, by
`xcodebuild test -only-testing:TembraPerfTests/ScreenshotMatrix/testAutomationWalkHandOver`: one test, no failure,
179 s. A simulator has no loudspeaker to listen to here: **the "listen" of step 4 was not listened to**, and the
Debug build has no developer control that writes the engine's health, so no health file was kept around the switch
(the measurement build has that control; Phase 11's journey measures this). Six of its fifteen captures are in
`phase7/` (`iphone18pro-walk-9-…`).

| Step | The walk's own words (the fader's value and state as a screen reader hears them, then the lane's) |
|------|------|
| 9.0 | A volume curve drawn on the Drums from the foot up to the top: "Drums, Volume automation, 2 points, on" |
| 9.1 | At rest the fader reads "−∞, automated". Playing, dragged by hand: "−40.0dB, automation off", the same two seconds on, "Turn on" on offer, the lane "2 points, off" (`iphone18pro-walk-9-1-by-hand.png`) |
| 9.2 | "Turn on": 120 ms later the fader reads "−21.9dB, automated", a second on "−6.1dB, automated" (the curve rises there), the lane "2 points, on" |
| 9.3 | At rest, before "+1.4dB, automated"; moved by hand "−14.8dB, automation off" and the lane off; after one Undo "+1.4dB, automated" and the lane on, and no notice left on show (`iphone18pro-walk-9-3-undone.png`) |
| 9.4 | Playing from the start, the lane's switch off: the lane "2 points, off", the fader "−∞, automation off" (the curve's value at that place, which the setting keeps); on again: "2 points, on", "−11.4dB, automated". No notice either way |
| 9.5 | A Distortion's Mix given a curve from 100 % down to the foot ("2 points, on"). "Tape Glue": Mix 100 %, no "Turn on" on offer, the lane still on. "Warm Tube": Mix 80 %, "Turn on" on offer, the lane "2 points, off" |
| 9.6 | "Clear automation": "no points", "Undo" on offer; after "Undo": "2 points, off" |
| End | Every edit undone: the lane "Drums, Volume automation, no points" |

### Found on the OPPO (rows 221 and 222)

`LaneHeaderTest.theShortArrangementLeadsWithTheTracksColourAndItsName` read the strip's ground where the track's disc
should be. It is the case's own ground, not the strip: since this phase's "More" button the short arrangement shows
the track's name from 404 dp on, the case holds its strip at that width whatever the device's, and the OPPO's window
is 360 dp wide. A strip held in the middle of a narrower window is cut by 22 dp at both ends, and the disc, 17 dp
from the strip's start, was not drawn at all. `setStripIn` now places the strip at the window's start
(`wrapContentWidth(Alignment.Start, unbounded = true)` before the required width), so what leads it is drawn on any
device; the cases that only measure (a tablet's and a sideways phone's width) are as they were. The lane header
itself is unchanged.

The run of row 221 ended at 379 of 901 cases when the tunnel dropped the phone for a moment; the phone was back at
once. The three packages run whole on the OPPO with Phase 8, whose code holds this phase's.

### Targets of Phase 7 at its close (T100)

| Target | What ran | Result |
|--------|----------|--------|
| JVM host | `checkAndroidHost` (row 212); `:shared:ui` again with the walk's fix (row 218) | Green: ui 1 485 cases with the fix |
| Engine host (C++) | Not run | The phase changed nothing in the engine or its bridge |
| iPhone 18 Pro simulator | `checkIos` (row 216, before the walk's fix); the walk of quickstart §9 through the app whole, on the build with the fix | Green: core 1 032, data 249, engine 176, ui 3 153; the walk's six steps as specified. The lane with the fix runs with Phase 8 |
| Pixel 6 Pro (USB, Android 17) | `checkAndroidDevice` (row 213), the app's tests (row 214), quickstart §9 by hand (rows 215 and 219) | Green but for feature 014's two base failures |
| Pixel Tablet (through the tunnel, Android 17) | The automation, effects and track-settings packages (row 220) | Green: 901 cases |
| OPPO CPH2239 (through the tunnel, Android 11) | The three packages, broken off by the tunnel at 379 of 901 (row 221); the two classes of its one finding again (row 222) | One failure of a case's own ground, repaired (above); the rest of the three packages runs with Phase 8 |
| Pixel 7 Pro (through the tunnel), `Tembra_Desktop_API37` and `Tembra_Desktop_API34` emulators, iPad Pro 13-inch (M5), iPhone Duo and iPad mini (A17 Pro) simulators | Not run on Phase 7's code alone | They run once with Phase 8, whose code holds this phase's, and are named there |
| `Pixel_9_Pro_Fold` emulator | Not run | The owner's own instance of it has been running since 2026-12-26 with the app in front; I did not start it, so I neither use nor stop it, and a second cannot start beside it. It waits for the owner's word |
| Redmi Note 5 (through the tunnel) | Not run | Offline in the tunnel |
| iPhone 14 (physical) | Not run then; run on 2026-12-28 ("The iPhone 14's three walks", below) | Its walks of quickstart §9 and §10 were to run together once Phase 8 built |

No emulator or simulator of mine was left running: the simulator of the walk was shut down after it.

## Phase 8 (US6): shape the line (T102 to T108, 2026-12-27; rows 223 on)

### How it was built

Three helper agents of this session wrote the phase in a side worktree from one brief, tests first: the controller's
commands and the lane's menu (`setBend`, `deletePoint`, `selectAll`, "Select all"), the gestures (a bend handle's drag
and double tap, a point held at its neighbour's place, the double tap that removes a point, the marked stretch and a
group's drag) and the drawing (the bend handles' rings, the band, the "Bend" page of the developer view
`curve-gallery`). Each part was committed on the side branch as it was handed back; I read the seams between them,
brought the whole into this worktree and ran it (rows 223 on). It compiled at the first try; three deprecated calls
in a test file were the only warnings (row 223).

### The walk of quickstart §10 on the iPhone 18 Pro simulator (T107, 2026-12-27)

`ScreenshotMatrix/testAutomationWalkShape` (new; run with `TEST_RUNNER_TEMBRA_STATES=automationWalkShape`) drives the
Debug app whole, with its engine, on the demo project. A point and a bend handle have no node of their own yet, so
the walk goes by places in the lane and reads what happened from the lane's own words, the point bar and the project
file the app saved after each step. One test, no failure, 147 s; the simulator was shut down after it. Captures under
`phase8/iphone18pro-walk-10-*.png`.

The table is the walk as it was run again after the review's repairs (with `testCurveGallery`: two tests, no
failure, 179 s; the simulator shut down again). The first walk had put its second point at beat 66.75, past the
demo's end at beat 64, where the playhead stops: its step 10.3 pressed Play and crossed nothing. The second point now
stands at beat 53, and the step puts the playhead before it by a tap on the ruler and reads the transport's place
before and after.

| Step | What was done | What the app showed and saved |
|------|---------------|-------------------------------|
| 10.0 | Two taps on the Drums' volume line, the first point dragged down, the second to the top | "Drums, Volume automation, 2 points, on": −26.0 dB at beat 16.75, +6.0 dB at beat 53 |
| 10.1 | The bend handle between them dragged up, then down past the middle, then tapped twice | Up: the stretch stores the bend (0.5, 1.0); down: (0.5, 0.0); after the double tap no bend at all. The finger went past the stretch's own values both ways and the bend stayed at the end of its range: the line never left the two points' values |
| 10.2 | The stretch bent up again and tapped a quarter of the way along | "3 points": the new point at beat 25.75 with −4.0 dB, on the bent line; its two stretches carry the bends (0.5, 0.57) and (0.5, 1.0), the parts of the whole |
| 10.3 | The new point dragged past the last one | It stopped at the last point's place: two points at beat 53, the dragged one first (−7.1 dB), then +6.0 dB, drawn as an upright step. The playhead put before it on the ruler and the project played from 00:22 to 00:29, across the place at 00:25.6 (the listening step: a sudden change without a click; not listened to, the sound is off). The drag undone |
| 10.4 | A touch held 0.9 s on bare lane before the first point and dragged past the last | The three points marked, a band over their span, the bar reads "3 points" and its Delete is named "Delete 3 points". "−" twice: the first point from −26.0 to −27.0 dB. Delete: "no points". Undo: "3 points" |
| 10.5 | The lane's menu, "Select all", "−" four times, then "−" held for ten seconds | "Delete 3 points". Four steps: every point 2 dB lower (−29.0, −7.0, +3.0 dB), the bends as they were. Held: the points at −59.5, −37.5 and −27.5 dB, each 30.5 dB lower, and one more "−" changes nothing |

Two things the walk showed that the cases do not say in so many words:

- **A group stops within a step of the foot, not on it.** A further half decibel would take the lowest point to
  −60.04 dB; one point alone is cut short there and reaches the foot, but a group takes no part of a step
  (`AutomationController.step`: a point the range's end cut short "has not taken the step the others took"), so the
  whole stands still with its lowest point at −59.5 dB. The shape is kept exactly; FR-028's "when any of them reaches
  the end of the range" is met to within one step. For the owner's eye.
- **The first of the three stretches showed no bend handle** while the three points were marked: at the demo's zoom
  it is about 26 pt long, under the 44 dp of FR-027; the second, longer one showed its ring.

The curve gallery's new "Bend" section (a developer view): `phase8/iphone18pro-curve-gallery-bend.png` as it opens
(a straight stretch in its dashed box, the ring on its middle) and `…-bend-bowed.png` after the ring was dragged up
(the stretch bowed, inside the box, the ring on the line).

### What the review found, and what was done (T108; rows 227 on)

The review's record is `evidence/skill-review.md`, "Phase 8". In short:

- **A bend handle on a short stretch was mostly out of reach.** A point within 22 dp took the touch before the
  handle was looked for, and on a stretch of 44 to about 60 dp the handle stands that near both its points: a touch
  inside its ring moved the selected point instead of bending. Of a point and a handle within reach the nearer is
  now the one touched. This changes the writers' rule "a point before a handle" (the contract's §4 orders a point
  before the line only).
- **A bend's drag went on by the stretch's old place after a point had gone** (Delete in the point bar under another
  finger, an undo): the stretch after it was bent. The drag now bends nothing more once the lane's selection or its
  number of points is another than at the touch, and a tap whose point was found on a curve that has changed by the
  lift reports nothing.
- **A double tap on the handle of a stretch that was straight already closed an undo step,** which cut a fader's
  drag elsewhere in two: the lane closed the step a second time, without the controller's condition. It no longer
  does.
- **"A level stretch has no bend" went by stored values in two places and by travel in the third.** Two volume
  points under the fader's foot (−70 and −65 dB, one row of the lane) showed a ring that took the gesture and bent
  nothing. The draw, the drag and the controller go by the setting's travel now.
- **The double tap's rule "the same point, the same handle" was held by no case,** and nothing held that the lane
  draws the marking its handler writes. The test host can now answer a tap on the line as the controller does, and
  there are cases for three quick taps on the line, for a tap on a point and one on the handle beside it, for the
  band on the lane itself, for a bend drag and a marking that are taken away (Android only), and for "Select all"
  in the header column while a pass holds the curve.

Readings taken, for the owner to see (T159):

- **On a low stretch the bend handle has two places.** Where a stretch's two values lie less than about 16 dp apart
  in the lane, the handle's whole travel is shorter than the touch slop, so the first move of a drag already gives
  the fullest bend one way or the other. FR-027 is met as written (the handle stands under the finger, as a point
  does). A drag that counts the finger's travel over a fixed throw would give the steps between.
- **What a double tap removes.** Two quick taps on an unselected point remove it (the first selects it), and with
  several points selected a double tap removes the one under the finger alone (the first tap has narrowed the
  selection). FR-025 says "a selected point" and "the selected points". Both follow from answering every tap at
  once, and both are undone by one undo.
- **A second finger during a marking or a bend's drag** takes the gesture over when the first lifts, as with a
  point's drag since Phase 5.

The Kotlin compiler's incremental state failed once on the way (row 227: `FqNames can't be derived from
DirtyData.dirtyLookupSymbols`), with nothing wrong in the sources; the task compiled anew passes (row 228).

### The walk by hand of quickstart §10 on the Pixel 6 Pro (T107, 2026-12-27; row 233)

The debug build with the review's repairs, driven over adb by the nodes' tags and by places in the lane (a point and
a bend handle have no node of their own before Phase 10); the phone under the run conditions (dimmed, silent, do not
disturb). Captures under `phase8/pixel6pro-walk-10-*.png`. The Drums' volume lane held the rise of the first try (two
points, the first at about −43 dB, the second at +5.0 dB at 12.2.2).

| Step | What was done | What the app showed |
|------|---------------|---------------------|
| 10.1 | The second point tapped; the ring between the two points dragged up, then down past the middle, then tapped twice | The point bar and the point's readout "+5.0dB · 12.2.2"; a ring on the line half way along the stretch. Up: the stretch bows up and the ring rides on it; down: it bows down; the line stays between the two points' values both ways. The double tap: straight, the ring on the middle of the line |
| 10.2 | The stretch bent up again and tapped a quarter of the way along | "3 points": the new point on the bowed line at −11.0 dB · 6.2, selected; the bow on both sides as before. Its longer stretch shows a ring, its shorter one (23 dp) none. The new point's readout stands partly over that ring (the known item of the single point's readout) |
| 10.3 | The new point dragged 30 dp past the last one | It stopped at the last point's place: two points at 12.2.2, the dragged one at −11.2 dB under the other at +5.0 dB, joined by an upright line. The playhead put at 00:19 by a tap on the ruler and the project played to 00:29, across the place at about 00:21.6 (the listening step: a sudden change without a click; not listened to, the sound is off): the header's value read +5.0 dB after it |
| 10.4 | A touch held 0.9 s on bare lane before the first point and drawn past the last | While the finger was down a band lay from where it was held to the finger. At the lift the three points were handles with the band over their span, the bar read "3 points", its Delete "Delete 3 points". "Lower" twice: every point 1 dB lower (the header's value from +5.0 to +4.0 dB). Delete: "no points". Undo: "3 points" again, none selected |
| 10.5 | The lane's menu ("Select all" above "Clear automation"), "Select all", "Lower" four times, then "Lower" held for twelve seconds | "3 points" and "Delete 3 points". Four steps: every point 2 dB lower (+4.0 to +2.0 dB). Held: the curve went down as one until its lowest point stood at the lane's foot, the top one at −11.5 dB (13.5 dB lower, the shape kept), and stood still there |

The first Play of the app's process asked "Allow Tembra Audio to send you notifications?", as in every walk before;
left unanswered with Back, and Play pressed again. After the walk the curve was cleared ("Clear automation") and the
lane closed; no touch was left held.

### Targets of Phase 8 at its review's close (T107, T108)

| Target | What ran | Result |
|--------|----------|--------|
| JVM host | `checkAndroidHost` (row 224); `:shared:ui` again with the review's repairs (rows 228 and 230) | Green: ui 1 503 cases, no warning |
| Engine host (C++) | `engineHostTest`, made to run (row 225) | Green, the strip's sudden change among its cases |
| iPhone 18 Pro simulator | `checkIos` (row 225), and again with the repairs (row 232); quickstart §10 through the app whole, twice (the second with the repairs and a step 10.3 that does play across the place); the curve gallery's Bend section | Green: ui 3 213 cases with the repairs; the walk's steps as specified |
| Pixel 6 Pro (USB, Android 17) | The lane's three changed classes with the repairs (row 231); quickstart §10 by hand on the build with the repairs (row 233) | Green: 154 cases; the walk's steps as specified. **The whole `checkAndroidDevice` and the app's tests have not run on Phase 8's code alone**: they run once Phase 9 is on the branch, on code that holds both, and T107 stays open until then |
| Pixel 7 Pro, Pixel Tablet and OPPO CPH2239 (through the tunnel), `Tembra_Desktop_API37` and `Tembra_Desktop_API34` emulators, iPad Pro 13-inch (M5), iPhone Duo and iPad mini (A17 Pro) simulators | Not run on Phase 8's code alone | Promised here by Phase 7's table; they run with Phase 9's lanes for the same reason as the Pixel's whole lane, and are named there |
| `Pixel_9_Pro_Fold` emulator | Not run | The owner's own instance is still running with the app in front; not mine to use or stop without the owner's word, and a second cannot start beside it |
| Redmi Note 5 (through the tunnel) | Not run | Offline in the tunnel |
| iPhone 14 (physical) | Not run then; run on 2026-12-28 ("The iPhone 14's three walks", below) | Its test runner did not start twice ("Timed out while enabling automation mode"); the cause was found on 2026-12-28 |

No emulator or simulator of mine was left running: the simulator was shut down after each walk.

## Phase 9 (US7): fade out the whole song on the master (T109 to T114, 2026-12-27; rows 234 on)

### How it was built

Three helper agents of this session wrote the phase in a side worktree from one brief, tests first: the Master row
of the track list with the toolbar's entry and the controller's `showMaster`; the master's volume as a control with
its mark, menu, live value and glide on the mixer's master strip, the transport bar's slider and its pop-up, in the
mixer window and under the track settings; and the master's effects screen as a holder of automation (its knobs'
marks and menus, the session's notices). Two of the three were cut off by the session's usage limit and taken up
again where they stood. Each part was committed on the side branch as it was handed back; I brought the whole into
this worktree, gave the master's effects view model its new argument at two test call sites, and ran it (rows 234
on). It compiled at the first try without a warning.

### Decisions taken while building, for the owner to know

- **The Master row is state of the screen, not of the list's item** (`rememberMasterRow`): the row is an item of a
  lazy list and is composed only while in view, and the row that has closed stays until it has shrunk to nothing.
  While it grows the list is scrolled to it at each frame, so it is in view when it has its height (FR-057).
- **Its header is the name alone**, "Master", in the type, colour and place of a track's name: no disc, no mute, no
  solo, no menu, nothing selects. Beside pinned headers it stands in the header column over the lane's controls; in
  a short window the lane's strip leads with the name.
- **The toolbar's entry "Master automation" stands in the overflow menu before "Overview strip"**, with the
  automation glyph, and reads "Master automation · 1" when the master has a curve. It is a new entry, for the
  owner's eye.
- **The row's ground and grid are drawn as a track's lane draws them.** The helpers wrote it from a copy of that
  drawing; since the review (R11) both draw through one function, `drawLaneGround`, and a track's lane draws what it
  drew before.
- **The mark on the master's fader and on the transport bar's slider stands in the control's top-start corner**, as
  on a track's fader, and nothing of either control is placed or sized anew. The contract's §10 says "beside the
  name or value"; the corner is what the tracks' strips do. For the owner's eye at T159.
- **The slider's lit rail follows the curve in the draw phase** while the project plays; its pop-up closes only for
  "Show automation".
- **The Pads screen's transport bar offers no automation of the master volume**: its bar is built without the
  store, as before, and shows the stored volume. The Timeline's, the track settings' and the master's effects' bars
  do. My decision, the owner's to overrule.
- **A touch that changes nothing switches nothing off** (rule 6) on the master's fader and slider too, also where
  the master has no curve; the mark is not yet in the slider's state description (Phase 10).
- **The master's effects screen shows the session's notices** in its own snackbar host, inset by 12 dp like the
  other screens'.
- **What has no test of its own:** T110's "opens the Master row" from a control's menu is tested at the component
  and not through the whole screen; the track settings' bar's wiring of the master volume; the master's effects
  screen has no screen-test case for the notice (its view model has).

### The walk of quickstart §11 on the iPhone 18 Pro simulator (T113, 2026-12-27 and 28)

`ScreenshotMatrix/testAutomationWalkMaster` (new; run with `TEST_RUNNER_TEMBRA_STATES=automationWalkMaster`) drives
the Debug app whole, with its engine, on the demo project (64 beats at 124 BPM, the master volume at 80 %). It goes
by the nodes' names and by places in the lane and on the ruler, and reads what happened from the lane's own words,
the master fader's words in the mixer, the transport's readout and the project file the app saved. It was run twice:
on the phase as it came in (one test, no failure, 126 s), where step 11.3 showed a defect, and on the repaired build
(one test, no failure, 124 s). The table is the second run; the simulator was shut down after each. Captures under
`phase9/iphone18pro-walk-11-*.png`.

| Step | What was done | What the app showed and saved |
|------|---------------|-------------------------------|
| 11.1 | The toolbar's menu, "Master automation" | A fifth row after the four tracks, in view: "Master, Master volume automation, no points"; its setting button reads "Master volume, 80 %" |
| 11.2 | Two taps on the line, near bar 13 and at the end of bar 16, the second point dragged to the foot | "Master, Master volume automation, 2 points, on". Saved: `masterAutomation` with one curve, `"setting": "volume"`, on, 80 % at beat 47.75 and 0 % at beat 63.25 |
| 11.2 | The playhead put at 00:21 on the ruler, the mixer opened, Play (the listening step: every track and the master's effects fade together and the metronome's click does not; announced, not listened to) | The master's fader read "80 percent, automated" stopped, "40 percent, automated" at 00:26, "26 percent, automated" at 00:28. At the project's end the transport stopped and went back to 00:21, where the fader read 80 percent again. The capture shows the mark in the fader's top-start corner |
| 11.3 | The lane closed; in the mixer a held touch on the master's fader, "Show automation" | The menu offered it. The mixer stayed open at half height (its sheet from 432 pt); the Master row opened above it, its lane from 264 pt to 424 pt, where the sheet's handle begins: clear of the sheet. **On the first run the row opened behind the sheet** (below) |
| 11.4 | "Hide master automation"; the app stopped and started again; the playhead put at 00:28, Play | The row left. After the start no Master row is shown; the master's fader read "27 percent, automated" at 00:28 stopped and "5 percent, automated" two seconds of playing on: the fade plays from the saved project |
| end | "Master automation", the lane's menu, "Clear automation", the lane closed | "Master, Master volume automation, no points"; the row left |

**The defect the first run showed, and its repair (US7 scenario 5, FR-010; rows 236 to 240).** "Show automation" from
the mixer leaves the sheet at half height, and the track list runs on under the sheet: the Master row, which is
always the list's last item, opened at the list's foot, behind the sheet, and so did the last tracks' rows since
Phase 7. Two cases were written first and failed for that reason (row 236). The repair came in three steps, each
found by a run: the list's foot is given room of the open sheet's height and "in view" is judged above the sheet
(row 237: the Master row's case passed, the last track's row then grew 128 dp behind the sheet); the reveal follows
a row frame by frame while it grows, for a second at most, and a finger on the list ends it (row 239: two pixels
short); the follow ends at the row's own height to the pixel (row 240). The review found the same defect from the
code an hour after the walk, with its second case: "Master automation" from the toolbar's menu with the sheet at
full height opened the row wholly unseen. That entry now moves the sheet as "Show automation" does when the row
opens.

### The walk by hand of quickstart §11 on the Pixel 6 Pro (T113, 2026-12-28; row 241)

The debug build with the review's repairs, driven over adb by the nodes' tags and by places in the lane and on the
ruler; the phone under the run conditions (dimmed, silent, do not disturb). Captures under
`phase9/pixel6pro-walk-11-*.png`.

| Step | What was done | What the app showed |
|------|---------------|---------------------|
| 11.1 | The toolbar's menu: "Master automation" stands between "Monitor input" and "Overview strip". Chosen | The list went to its foot. After the Pad track a row 272 dp high, ending at the list's foot: the title "Master", the strip with "Master volume 80 %", the switch (not to be used yet), Record moves, More and "Hide master automation", and the lane "Master, Master volume automation, no points" with 100 %, 80 % and 0 % on its scale |
| 11.2 | Two taps on the line at about bars 13 and 16.4, the second point dragged to the foot | "2 points, on"; the point bar read "0 % · 16.4.3"; the switch on. A fall from 80 % to 0 % over the last four bars |
| 11.2 | The playhead put at 00:22 on the ruler, the mixer opened, Play (the same listening step; announced, not listened to) | The readout went from 00:22 to 00:30, the transport stopped and went back to 00:22. Captures while it played: the master's fader at 69 % about two seconds in and at 48 % a second and a half later, its knob lower each time, the mark in its top-start corner, the meters lit; after the end 80 % again and the meters empty |
| 11.3 | The lane closed (the row left); the mixer opened; a touch held 0.9 s on the master's fader; "Show automation" | A menu of four entries, "Show automation" first. The sheet stayed at half height; the Master row opened whole between the list's top and the sheet (from 635 px to the sheet's top at 1587 px, 272 dp), its lane "2 points, on". The accessibility tree gives the lane to 1559 px, where the touch area of the sheet's handle begins, 8 dp above the sheet |
| 11.4 | The app stopped with the row and the mixer open, and started again; the playhead put at 00:28; the mixer opened; Play | No Master row and no mixer after the start: what is on show is not saved. The master's fader stood at 28 % with its mark while stopped, and read 14 % about a second into playing, the meters lit: the fade plays from the saved project |
| 11.4 | With the mixer open, the toolbar's menu: the entry now reads "Master automation · 1". Chosen; then "Hide master automation" | The row opened above the sheet as in 11.3, the sheet staying at half height; Close: the row left, the sheet stayed |
| end | "Master automation", the lane's menu ("Select all" above "Clear automation"), "Clear automation", the lane and the mixer closed | "Master, Master volume automation, no points"; no row, no sheet; no touch left held |

The first Play of each of the app's two processes asked "Allow Tembra Audio to send you notifications?", as in every
walk before; left unanswered with Back, and Play pressed again.

### What the review changed, for the owner to know (T114; `evidence/skill-review.md`, Phase 9)

- **The track list's foot makes room for the mixer's sheet while it is open.** A change to how the existing list
  behaves with the mixer open: its last rows can now be scrolled clear of the sheet, where before they stayed
  behind it. Nothing is drawn differently. It is what lets a row to show come into view above the sheet.
- **A row to show is followed while it grows**, for a second at most; a finger on the list ends the follow.
- **"Master automation" from the toolbar's menu moves the mixer's sheet as "Show automation" does** when the row
  opens: a full-height sheet drops to half, a sheet with one height closes. My decision by FR-006's "in view".
- **Where the half-height sheet leaves less than the row's 272 dp, the row's foot stays behind the sheet**: an
  expanded window keeps 192 dp of lanes above the half sheet, and a phone whose lanes box is under 528 dp keeps
  less than the row. FR-010 fixes what the sheet does; closing it there is the other answer. The owner's decision.
- **The master volume's three percentages** (the mixer's master strip, the transport bar's slider and its pop-up)
  **are drawn at every frame from the volume's source while the curve plays** (FR-040's "every control and readout
  ... at the display's rate"), in the type, colour and place they had; before, they were composed text that stepped
  ten times a second. While a move is recorded the percentage follows the hand. It does not glide during "Turn on":
  it shows the curve's value at once, as the composed text did. No right-to-left case holds its alignment.
- **The Master row's strip in the short arrangement leads with the name alone**: the disc's place is kept, empty, so
  "Master" starts where a track's name does (it showed a disc in the first track's colour).
- **The track settings' rack messages have their 12 dp inset back.** Phase 4 had moved them to the screen's edge
  when it gave the snackbar a tag; the master's effects screen and the track settings now share one inset.
- **Left as they are, for the owner:** a file dropped with the Master row open in a project without tracks lands at
  the snapped beat under the pointer, where the invitation would have put it at the start (R12); the Pads bar offers
  no automation of the master volume and, while the master's curve plays, shows the stored volume, a move of which
  hands the volume over (R14).
- **Noted, nothing done:** an edit that sets the master volume to the value it has, with the curve off, still makes
  an undo step in the project's editor; only the three callers' guards keep that from happening.

### Main merged in (2026-12-28; rows 247 on)

`main` had moved nine commits on since this branch was cut (the drum sequencer hidden from release builds, the
Profile destination hidden, the tuner's instrument icons, feature 014's last records). It was merged into
`015-automation` locally as `db46fee3`, after Phase 9's commit (`5cdb6049`): three conflicts, each where both sides
had added lines at one place (the imports of `TimelineScreenContent.kt` and `TrackSettingsForm.kt`, the KDoc of
`TrackMenu`), both sides kept. Nothing is pushed. The lanes on the merged tree are rows 247 on; the targets that had
waited since Phase 7 ran on it, so their results hold for Phases 7 to 9 and for the merge together.

### Targets of Phase 9 at its close (T107, T113)

| Target | What ran | Result |
|---|---|---|
| JVM host | `checkAndroidHost` on Phase 9's commit (row 242) and on the merged tree (row 247) | Passed both times; ui 1 546, then 1 552 with main's cases |
| C++ engine | `:shared:engine:engineHostTest --rerun` on Phase 9's commit (row 242) | 680 of 680 |
| iPhone 18 Pro simulator | `checkIos` on Phase 9's commit and on the merged tree (rows 242, 247); the walk of quickstart §11 through the app | Passed; ui 3 301, then 3 324; every step of the walk as specified |
| iPad Pro 13-inch (M5) simulator | `checkIos` on the merged tree (row 248) | Passed; ui 3 324 |
| Pixel 6 Pro (USB) | The ui module's device lane and the app's own tests on Phase 9's commit (row 246); the walk of quickstart §11 by hand | Feature 014's two base failures alone; every step of the walk as specified |
| iPhone Duo simulator | `checkIos "-Ptembra.iosSimulator=iPhone Duo" --continue --warning-mode all` on the merged tree (run 0036) | BUILD SUCCESSFUL in 2 m 27 s: core 1 032, data 249, engine 176, ui 3 324; no failure |
| Pixel 7 Pro, Pixel Tablet, OPPO CPH2239 (tunnel) | Not run yet on Phases 8 and 9 | Run conditions applied on the two Pixels; the three packages wait for the next session |
| Android 17 and Android 14 desktop emulators | Not run yet on Phases 8 and 9 | The Android 17 one was started and shut down again unused when the usage limit was reached |
| iPad mini (A17 Pro) simulator | Not run yet on Phases 8 and 9 | Waits for the next session |
| Pixel 9 Pro Fold emulator | Not run | The owner's running instance; no answer yet on using it |
| Redmi Note 5 (tunnel) | Not run | Offline |
| iPhone 14 (physical) | The walks of quickstart §9, §10 and §11 through the app whole, on the merged tree, on 2026-12-28 ("The iPhone 14's three walks", below) | Every step done; the listening steps announced and not listened to |

The listening step of quickstart §11 was announced and not listened to (sound off, the owner's rule).

### The iPhone 14's three walks (physical, iOS 27.2.1; 2026-12-28)

**Why its runner had not started since Phase 7.** Each time a UI test starts, the phone shows a sheet, "Enter iPhone
Passcode for "XCTest" / Enable UI Automation", and waits a minute for the passcode; nobody answered it, and the runner
gave up with "Timed out while enabling automation mode". The phone's lock state had been read as unlocked, which is
true and beside the point: the sheet asks again whatever the lock. It was found by capturing the phone's screen
(`xcrun devicectl device capture screenshot`) fifteen, thirty-five and fifty-five seconds into a start. The remedy
first named to the owner (a switch under Settings, Developer) was a guess and wrong for this phone: no such row was
there. The owner entered the passcode on the sheet once, and the three walks then ran one after another without the
sheet coming back.

The app and the runner were built from the merged tree (`db46fee3` with the two records after it), Debug, with the
signing team read at run time and written nowhere. Each walk is one test of `ScreenshotMatrix` through the app whole;
the saved project file is not read on a physical phone (the runner cannot reach the app's container there), so the
walks' readings are what the screen says.

| Walk | Test, time | What it read |
|---|---|---|
| Quickstart §9, the hand-over rules | `testAutomationWalkHandOver`, 207 s, passed | A hand on the fader: "−40.0dB, automation off", still so two seconds on, "Turn on" offered, the lane "2 points, off". After "Turn on": −13.6 dB just after, +0.1 dB a second on, "automated". A move while stopped: off; one Undo: "+4.1dB, automated", the lane on. The switch off and on again: "automation off", then "−9.8dB, automated". A preset that keeps the setting (Tape Glue) leaves the curve on with no offer; one that changes it (Warm Tube): "Mix 80 %", off, "Turn on" offered. "Clear automation": no points, Undo offered; after Undo "2 points, off" |
| Quickstart §10, the shapes | `testAutomationWalkShape`, 172 s, passed | Two bends and the double tap that makes the line straight; a tap on the bent line: 3 points; a point dragged onto its neighbour: 3 points kept, played across from 00:22 to 00:29; a marked run: "Delete 3 points", two steps down −26.0 to −27.0 dB, deleted to no points, undone to 3; "Select all": four steps down to −29.0 dB; "−" held for ten seconds: −59.5 dB, one more step −59.5 dB (the group stops within a step of the foot, as on the simulator) |
| Quickstart §11, the Master row | `testAutomationWalkMaster`, 134 s, passed | Row 4 "Master, Master volume automation, no points", in view; a fall drawn: "2 points, on"; the master's fader "80 percent, automated" stopped, 38 % at 00:27, 20 % at 00:28, 80 % after the end; "Show automation" from the master's fader with the mixer open: the mixer from 402 pt, the Master row's lane from 243 to 394 pt, clear of the sheet (Phase 9's repair, on the phone); closed, the row left; started again: no Master row, 28 % stopped at 00:27, 3 % two seconds of playing on; cleared at the end |

Captures (a choice of the walks' 37): `phase7/iphone14-walk-9-*.png` (5), `phase8/iphone14-walk-10-*.png` (5),
`phase9/iphone14-walk-11-*.png` (4). Read: the bowed line with its handle and the selected point's readout
(`phase8/iphone14-walk-10-1-bowed-up.png`), the Master row whole above the mixer's half sheet
(`phase9/iphone14-walk-11-3-shown.png`). The listening steps of the three sections were announced and not listened to.

### Targets of Phases 7 to 9 on the merged tree (2026-12-28, rows 247 to 254)

Run and passed: the JVM host, the engine's C++ tests, the iPhone 18 Pro, iPad Pro 13-inch (M5), iPad mini (A17 Pro)
and iPhone Duo simulators, the Pixel 7 Pro, the Pixel Tablet and the OPPO CPH2239 (the three packages each), and the
iPhone 14's three walks. Still to run: the two desktop emulators (five packages each). Not run: the Pixel 9 Pro Fold
emulator (the owner's running instance, no answer yet on using it) and the Redmi Note 5 (offline).
