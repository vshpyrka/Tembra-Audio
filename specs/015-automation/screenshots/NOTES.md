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

What else stays the owner's: the look of the lane, the points, the marks and the point bar on
the first build (T061, T159) and the Stitch upload (T160).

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
