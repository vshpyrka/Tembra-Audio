# Feature 014 (Drum Sequencer): implementation notes

Written by the main agent only. Each section records what was run, on which target, and what
was skipped with its reason (the owner's rule: name any target skipped).

## Base (T001, 2026-12-08)

- Branch `014-drum-sequencer`. `origin/main` had moved from `b66907f0` to `77585328`
  (Crashlytics, PR #52, among others) and was merged in as `4432a3d4`, kept local.
  - `.specify/memory/constitution.md` stays at v1.6.1; main's v1.4.0 exception (the closed
    Google libraries of Firebase Crashlytics, Principle VI) is carried over in the text.
  - `CLAUDE.md`: this branch's rule 3 (a pattern's place in bar and step counts) and Pads
    navigation text, main's rule 4 (the Firebase exception) and migrated-Stitch note.
  - The two Firebase files (`app/androidApp/google-services.json`,
    `app/iosApp/iosApp/GoogleService-Info.plist`) are git-ignored and were not staged.
- Baseline lanes through `gradle-run` with `--warning-mode all`, before any change:
  - `engineHostTest`: BUILD SUCCESSFUL, no failed task, no warning. Gradle reused the result
    (the test task was UP-TO-DATE against the merged inputs), so the suite was not executed
    again by this call; its first fresh execution on this branch is T007's.
  - `checkAndroidHost`: BUILD SUCCESSFUL, no failed task, no warning (122 tasks: 12 executed,
    4 from cache, 106 up-to-date).
- The four readings and the three decisions of the second analysis were settled on 2026-12-08
  (spec, Clarifications); nothing of them is open.
- The look of the hits, the glyphs and the Pads screen is the owner's to accept: it is shown on
  the first build (T166), and the glyph previews are in `glyphs/` (T004).

## Targets on 2026-12-08 (quickstart §2)

| Target | State at the start | Note |
|---|---|---|
| Pixel 6 Pro (`19021FDEE001AH`) | not attached | the owner connects the phones after the emulator work |
| Pixel 7 Pro | not attached | as above |
| Pixel Tablet | not attached | as above |
| OPPO CPH2239 | not attached | as above |
| Redmi Note 5 | not attached | as above |
| Pixel 9 Pro Fold emulator (`Pixel_9_Pro_Fold`) | AVD present, not running | started for its lane, shut down after |
| `Tembra_Desktop_API37`, `Tembra_Desktop_API34` | AVDs present, not running | one at a time, shut down after |
| iPhone 18 Pro simulator | booted | |
| iPad Pro 13-inch (M5) simulator | present, shut down | |
| iPad Pro 11-inch (M5) simulator | present, shut down | |
| iPhone Duo simulator | present, shut down | |
| iPhone 14 (physical) | connected | release build, perf session, the listening steps with the owner |

No emulator is created for this feature. The SD card (`/Volumes/External`) is mounted.

## Phase 2: foundation, lanes (T043, T044; 2026-12-14)

| Lane | Target | Result |
|---|---|---|
| `checkAndroidHost` | JVM | BUILD SUCCESSFUL, no warning: core 851 tests, data 209, engine 97, ui 957, androidApp 26; 2 140 tests, 0 failures |
| `checkIos` | iPhone 18 Pro simulator | BUILD SUCCESSFUL, no warning: core 851, data 218, engine 152, ui 2 115; 3 336 tests, 0 failures |
| `:shared:engine:checkAndroidDevice` | Pixel 9 Pro Fold emulator (`emulator-5554`, Android 16) | BUILD SUCCESSFUL, no warning: 152 tests, 0 failures, 1 skipped (`NativeAudioEngineEffectsTest.theMonitoredInputComesBackAsEchoesThroughTheArmedTracksDelay`, an assumption of that test; the reason was not looked into); `NativeAudioEngineDrumsTest` ran with its 4 tests |
| `engineHostTest` | host (Catch2) | 568 of 568 passed |
| `python3 -m unittest discover -s tools/tests` | host | 65 tests, OK; `make-effect-fixtures.py --check` exit 0 |

- The first `checkIos` failed to compile (`PadsViewModel.kt`: an expression-bodied `suspend fun`
  over `collectLatest` has the type `Nothing`, which Kotlin/Native wants written out); a block
  body fixed it. The JVM compile had accepted it.
- The emulator was started for the engine's device tests with audio and `hw.gpu.mode = host`,
  given the run conditions (`apply-device-run-conditions.sh`, stay-awake) and shut down after
  the lane (`adb emu kill`).
- The iPhone 18 Pro simulator, which was booted when the work began, was found shut down after
  `checkIos`; the lane boots the simulator it needs by itself, and nothing here started or
  stopped it by hand.
- **Skipped and why**: T044's `checkAndroidDevice` on the Pixel 6 Pro (`19021FDEE001AH`): no
  physical Android device is attached; it waits for the owner's phones, with every other
  physical-device row of this feature.
- `OpenPads` and the chords 4, 5 and 6 landed with T051 (the navigation), not with a later
  keyboard task.
- T020's red was observed by mutation: with the session's drum rules disabled, 19 of the 28
  session drum tests failed, and the run then hung in a test that waits for a state that never
  comes; it was stopped, the rules restored and the tests ran green.

## Phase 3: the Pads screen (US1; 2026-12-14)

What was built: the step field (`StepField` with its geometry, its state, its pointer rules and
its haptic), the sound pads and their grid, the overview, the three empty cases, the toolbar,
the first cut of the layout (the focus form), the plain screen content and the wiring, with
`PadsScreen` in the navigation's place for Pads.

- **Tempo dialog.** The pill opens Timeline's `TempoDialog`. Timeline's tempo logic moved into
  `ui/timeline/TempoEditor.kt`, which both view models use; Timeline's own tempo tests stayed
  green without a change.
- **Order of work.** The view model's tempo tests, the clock's `beatsIntoStep` test and the
  geometry and contrast tests were written before their code and seen red. The Compose
  components (T055 to T058) were written before their `uiTest` classes (T048 to T050), which is
  not the order the constitution asks for. Their red was therefore observed by mutation: eight
  deliberate faults in the components (a press the system takes away taps; a mouse ticks; a tap
  shows nothing until the state returns; a pulse of 500 ms; the field and the overview marked
  while another bar sounds; the wrong sentence for a track without a pattern; no pad marked
  selected) made 12 tests fail on the iPhone 18 Pro simulator, each fault caught by at least
  one; restored, the same run was green.
- **A pointer the system takes away.** The iOS lane's test input sends nothing for `cancel()`
  (the paint's group never ended in the test, while a real `touchesCancelled` does reach a
  pointer input). The rule is held on every platform by the host test `StepFieldGesturesTest`,
  which drives the plain `StepFieldGestures`; the two `uiTest` cases that cancel run where the
  test input can (`testInputCancelsPointers`: Android yes, iOS no).
- **The look** of the hits, the pads, the overview and the toolbar is the first build's and is
  the owner's to accept (T166); nothing in the design system's tokens was changed.

## Gradle runs (through `gradle-run`, workflows `9325e03cd6189518aa3ecbb7ee491301` and `acc11991f03e7acb6bc699d199723b52`)

Every question asked of Gradle with its bounded answer; the number in brackets is the run's
log index. "Red" marks a run that was expected to fail and did. Rows 1 to 132 ran in the first
workflow, which a restart of the Mac took with its logs on 2026-12-15 (row 132); from row 133
the second, whose indexes start again at 0001 ("new").

| # | Question | Answer |
|---|---|---|
| 1 | Does `generateTraceNames` write the 77 lines of the names table? | SUCCESS |
| 2 | Does the engine's Catch2 suite pass with the 77-name table and the revision-11 guard? | 519 passed |
| 3 | Does `checkAndroidHost` pass with the perf catalogue's additions? | SUCCESS, 112 tasks |
| 4 | Do the drum model's core tests fail before the model exists? | Red, as expected [0006] |
| 5 | Do the core host tests pass with the drum model? | SUCCESS [0007] |
| 6 | Do the data module's drum tests fail before the codec knows drums? | Red, as expected [0008] |
| 7 | Does the data module compile? | SUCCESS [0009] |
| 8 | Do the data host tests pass? | FAILED, one test [0010] |
| 9 | Do they pass after the fix? | SUCCESS, 209 tests [0011] |
| 10 | Do the ui host tests pass? | SUCCESS, 879 tests in 86 classes [0012] |
| 11 | Does the fake engine's drums test fail before the fake has drums? | Red, as expected [0013] |
| 12 | Do the engine module's host tests pass? | SUCCESS, `FakeAudioEngineDrumsTest` 7 [0014] |
| 13 | Does `DrumTableBufferTest` pass? | SUCCESS, 4 tests [0015] |
| 14 | Does the ui host test source compile? | FAILED: `INITIALIZER_TYPE_MISMATCH` in `DrumProjects.kt:32` [0016] |
| 15 | Does it compile after the fix? | SUCCESS [0017] |
| 16 | Do the core, data and ui host tests pass? | SUCCESS: core 851 in 90 classes, data 209 in 27, ui 914 in 89 [0018] |
| 17 | With the session's drum rules disabled, do the session's drum tests fail (mutation)? | Red: 19 of 28 failed, then a hang; stopped [0019] |
| 18 | Restored, do they pass? | SUCCESS [0020] |
| 19 | Do the core, data, engine and ui host tests pass after the review fixes? | SUCCESS, 66 tasks [0021] |
| 20 | Do the navigation tests fail before Pads is a destination? | Red, as expected [0022] |
| 21 | Do the ui host tests pass with the Pads destination? | SUCCESS [0023] |
| 22 | Do the ui device test sources compile? | FAILED: `ShellPadsTest.kt:172` [0024] |
| 23 | Do they compile after the fix? | SUCCESS [0025] |
| 24 | Does `:shared:engine:engineHostTest` (the whole Catch2 suite, the bit-exact guard included) pass on the final tree of the drums' engine half? | exit 0, "100% tests passed, 0 tests failed out of 568", 1m 9s [0026, 0027] |
| 25 | Do the Pads view model's and the view store's tests fail to compile before `PadsViewModel` and `PadsViewStore` exist? | FAILED for another reason (`Unresolved reference 'RecordButtonState'`, a missing import in the test) [0028] |
| 26 | Do they, once the test's imports are right? | Red, as expected: `Unresolved reference 'PadsViewStore'` [0029] |
| 27 | Do the JNI bridge and the iOS actual of the engine facade compile against ABI revision 12? | BUILD SUCCESSFUL in 10s, no warning [0030] |
| 28 | Does the ui host test source compile with `PadsViewModel`, `PadsViewStore` and the state types? | SUCCESS, 9s [0031] |
| 29 | Do the Pads view model's and view store's host tests pass? | FAILED, 1 of 26 [0032] |
| 30 | Do they, once the undo expectations follow the contract? | exit 0: `PadsViewModelTest` 27, `PadsViewStoreTest` 6 [0033] |
| 31 | Does `checkAndroidHost` pass on the tree with the drum engine half, the session's drum rules, Pads in the navigation and the Pads view model? | exit 0, BUILD SUCCESSFUL in 15s, no warning; 2 140 tests, 0 failures [0034] |
| 32 | Does `checkIos` pass on the iPhone 18 Pro simulator with ABI revision 12, the drums' iOS facade and the new shared tests? | exit 1, BUILD FAILED in 14s: `PadsViewModel.kt:413:25 Return type 'Nothing' needs to be specified explicitly` [0035] |
| 33 | Does the ui module compile for the iOS simulator once the view-state saver has a block body? | exit 0 [0036] |
| 34 | Does `checkIos` pass after that fix? | exit 0, BUILD SUCCESSFUL in 1m 48s, no warning; 3 336 tests, 0 failures [0037] |
| 35 | Do the engine module's instrumented tests, `NativeAudioEngineDrumsTest` among them, pass on the Pixel 9 Pro Fold emulator against the real engine at ABI revision 12? | exit 0, BUILD SUCCESSFUL in 1m 18s, no warning; 152 tests, 0 failures, 1 skipped [0038] |
| 36 | Does the pattern clock's test of the time into a step fail to compile before `PatternClock.beatsIntoStep` exists? | Red, as expected: `Unresolved reference 'beatsIntoStep'` [0039] |
| 37 | Do the pattern clock's tests, the step field's geometry test and the step colours' contrast test pass, with the step field compiled? | exit 0, BUILD SUCCESSFUL in 19s, no warning [0040] |
| 38 | Do the Pads view model's tempo tests fail to compile before the view model has the tempo intents? | Red, as expected: `Unresolved reference 'tempoDragging'` [0041] |
| 39 | Do the Pads and Timeline view models' host tests pass with the shared tempo editor? | exit 0, BUILD SUCCESSFUL in 12s, no warning [0042] |
| 40 | Does the ui module compile for Android with the Pads screen, its components and the Pads branch of the navigation? | exit 0, BUILD SUCCESSFUL in 8s, no warning [0043] |
| 41 | Do the ui module's device test sources (the Pads UI tests among them) and the app's instrumented test sources compile for Android? | exit 0 with one warning: `RETURN_VALUE_NOT_USED_COERCION` at `StepFieldGestureTest.kt:351`; fixed [0044] |
| 42 | Do the device test sources compile without warnings, do the ui host tests pass, and does the ui module compile for the iOS simulator with its tests? | exit 0, BUILD SUCCESSFUL in 17s, no warning [0045] |
| 43 | Do the Pads UI tests and the transport bar's tests pass on the iPhone 18 Pro simulator? | exit 1: 106 tests, 1 failure, `StepFieldGestureTest.aPaintTheSystemTakesAwayEndsAsALiftDoesAndKeepsWhatItChanged` (expected (1, 1), actual (1, 0): the lane's test input sends nothing for `cancel()`) [0046] |
| 44 | Do the step field's pointer rules pass as a host test, and do the device test sources still compile? | exit 0, BUILD SUCCESSFUL in 10s, no warning [0047] |
| 45 | With eight deliberate mutations in the Pads components, do the Pads tests fail on the iPhone 18 Pro simulator? | Red: exit 1, 12 tests failed, each mutation caught [0048] |
| 46 | With the components restored, do all the Pads tests and the transport bar's tests pass on the iPhone 18 Pro simulator? | exit 0, BUILD SUCCESSFUL in 23s, no warning [0049] |
| 47 | Does `checkAndroidHost` pass on the tree with the Pads screen, its components, the shared tempo editor and the new host tests? | exit 0, BUILD SUCCESSFUL in 5s, no warning; core 852, data 209, engine 97, ui 985, androidApp 26: 2 169 tests, 0 failures [0050] |
| 48 | Does `checkIos` pass on the iPhone 18 Pro simulator with the Pads screen and its UI tests? | exit 0, BUILD SUCCESSFUL in 1m 12s, no warning; core 852, data 218, engine 152, ui 2 186: 3 408 tests, 0 failures [0051] |
| 49 | After the review fixes, do the ui host tests pass and do the device and iOS test sources compile? | exit 0, BUILD SUCCESSFUL in 20s, no warning [0052] |
| 50 | Does `checkAndroidDevice` (every module's instrumented tests, the Pads UI tests and the leak test's Pads case among them) pass on the Pixel 9 Pro Fold emulator? | exit 1, BUILD FAILED in 13m 2s, no warning: core 852, data 218, engine 152, ui 2 179 with 1 failure and 6 skipped (`TooltipCoverageTest`, which needs a hover device); the failure stopped the lane before the app module [0053] |
| 51 | Does `ClickSoundPickerTest`, whose focus ring case failed in the full device lane, pass when it runs alone on the Pixel 9 Pro Fold emulator? | exit 1: 27 tests, the same 1 failure [0054] |
| 52 | With the focus ring case entering keyboard mode first, does `ClickSoundPickerTest` pass alone on the Pixel 9 Pro Fold emulator? | exit 0, BUILD SUCCESSFUL in 23s, no warning: 27 tests, 0 failures, the case ran [0055] |
| 53 | Do the app module's instrumented tests, the leak test's Pads case among them, pass on the Pixel 9 Pro Fold emulator? | exit 1 in 1s: the task is `connectedDebugAndroidTest` in `:androidApp`, not `connectedAndroidDeviceTest` [0056] |
| 54 | Do the app module's instrumented tests (`connectedDebugAndroidTest`), the leak test's Pads case among them, pass on the Pixel 9 Pro Fold emulator? | exit 0, BUILD SUCCESSFUL in 37s, no warning: 57 tests, 0 failures, 15 skipped (the desktop-window classes); `MemoryLeakTest.padsOpenedAndLeftIsCollected` ran and passed [0057] |
| 55 | Do Phase 4's tests, written first, fail to compile on the names the Timeline's drum tracks have not yet got (the red observation of T061 to T063)? | exit 1, BUILD FAILED in 4s: `:shared:ui:compileAndroidHostTest` and `:shared:ui:compileAndroidDeviceTest` both fail with `TOO_MANY_ARGUMENTS` for the `TimelineViewModel` constructor at `TimelineViewModelDrumsTest.kt:82` (the eighth parameter, the Pads view store, does not exist yet) [0058] |
| 56 | Does `:shared:ui` main code compile for Android with Phase 4's Timeline drum track changes, without warnings? | exit 1 in 3s: `Unresolved reference 'isDrum'` at `TimelineViewModel.kt:420`, a missing extension import [0059] |
| 57 | Does `:shared:ui` main code compile for Android after the missing extension imports were added? | exit 1 in 2s: `OVERLOAD_RESOLUTION_AMBIGUITY` on `HOVER_ALPHA`, the clip painter's constant made internal beside the ruler's private one [0060] |
| 58 | Does `:shared:ui` main code compile for Android after the clip painter's hover constant was renamed? | exit 0, BUILD SUCCESSFUL in 7s, no warning [0061] |
| 59 | Do the Timeline's and the track settings' host tests, with Phase 4's drum track tests, pass, and do the device and iOS test sources and the iOS main code compile without warnings? | exit 0, BUILD SUCCESSFUL in 15s, no warning: `:shared:ui:testAndroidHostTest` 1 014 tests, 0 failures, 0 skipped (`TimelineViewModelDrumsTest` 24, `TrackSettingsViewModelDrumsTest` 5); `compileAndroidDeviceTest`, `compileKotlinIosSimulatorArm64` and `compileTestKotlinIosSimulatorArm64` green [0062] |
| 60 | Do the Timeline, track settings, mixer, Pads and navigation UI tests, with Phase 4's drum track tests (T062, T063), pass on the iPhone 18 Pro simulator? | exit 1, BUILD FAILED in 45s: 688 tests, 1 failure, `OverviewStripTest.aPatternClipIsABlockAtItsStartAndLengthInItsTracksColour` (the test put its block over beats 40 to 72, under the window the strip draws over beats 20 to 60; a fault of the test) [0063] |
| 61 | With the overview test's block moved clear of the window, do the Timeline, track settings, mixer, Pads and navigation UI tests pass on the iPhone 18 Pro simulator? | exit 0, BUILD SUCCESSFUL in 48s, no warning: 688 tests, 0 failures, 0 skipped (`TimelinePatternClipTest` 22, `TimelineScreenTest` 34, `TrackHeaderTest` 21, `TrackSettingsScreenTest` 24, `MixerStripTest` 15, `OverviewStripTest` 21, `ShellPadsTest` 5) [0064] |
| 62 | Does `checkAndroidHost` pass on the tree with Phase 4 (the Timeline's drum tracks), without warnings? | exit 0, BUILD SUCCESSFUL in 12s, no warning: 2 198 tests, 0 failures, 0 skipped (core 852, engine 97, data 209, ui 1 014, app 26) [0065] |
| 63 | Does `checkIos` pass on the iPhone 18 Pro simulator on the tree with Phase 4 (the Timeline's drum tracks), without warnings? | exit 0, BUILD SUCCESSFUL in 1m 14s, no warning: 3 475 tests, 0 failures, 0 skipped (core 852, engine 152, data 218, ui 2 253); with it the Pads UI tests ran on the simulator on the tree after Phase 3's review fixes [0066] |
| 64 | Does `checkAndroidDevice` (every module's instrumented tests, Phase 4's Timeline drum track UI tests among them) pass on the Pixel 9 Pro Fold emulator? | exit 1, BUILD FAILED in 13m 8s, no warning: core 852, data 218 and engine 152 tests green; ui 2 246 tests, 2 failures, 6 skipped: `TimelinePatternClipTest.whereAStepIsNarrowerThanThreePixelsTheMarksMergeIntoColumns` (the test compared columns that lie under the caption's glyph) and `TrackSettingsScreenTest.aDrumTracksSettingsNameItsKitAndOpenTheSequencer` (the test asked for 44 dp to the pixel at a density of 2.4375, where the row is 107 px, 43.9 dp); both faults of the tests; the app module's task did not run after the failure [0067] |
| 65 | Do `TimelinePatternClipTest` and `TrackSettingsScreenTest` pass on the Pixel 9 Pro Fold emulator after the two test fixes (the merged-marks columns read outside the caption glyph, the kit row's height by `assertHeightIsAtLeast`)? | exit 0, BUILD SUCCESSFUL in 31s, no warning: 46 tests, 0 failures, 0 skipped [0068] |
| 66 | Do the app module's instrumented tests (the leak checks with Pads opened and left among them) pass on the Pixel 9 Pro Fold emulator, which the failed UI module's task kept from running in the lane? | exit 0, BUILD SUCCESSFUL in 34s, no warning: 57 tests, 0 failures, 15 skipped (the desktop-window cases, which skip on this emulator) [0069] |
| 67 | Does the debug app install on the Pixel 9 Pro Fold emulator for the by-hand walk of quickstart sections 5 and 6? | exit 0, BUILD SUCCESSFUL in 3s: installed on one device [0070] |
| 68 | Do Phase 5's tests (`PadsLayoutTest` on the host; `PadsSizeMatrixTest`, `PadsGridFormTest`, `PadsFormChangeTest` and `PadsControlsTest` in the simulator's test compile) fail before the layout, the grid form and the controls row exist? | exit 1 in 14s, as wanted: both test compiles fail, first on `Unresolved reference 'Grid'` in `PadsLayoutTest.kt:36` [0071] |
| 69 | Does `:shared:ui` compile with the two forms, and does `PadsLayoutTest` pass on the host? | exit 0, BUILD SUCCESSFUL in 28s, no warning: 15 tests, 0 failures [0072] |
| 70 | Do the Pads UI tests (size matrix, grid form, form change, controls and the earlier ones) pass on the iPhone 18 Pro simulator? | exit 1 in 16s: the simulator's test compile fails, `'val' cannot be reassigned` (the tests' own `density` field is hidden by the test scope's) [0073] |
| 71 | With the tests' density field renamed, do the Pads UI tests pass on the iPhone 18 Pro simulator? | exit 1, BUILD FAILED in 38s: 145 tests, 2 failures, both test faults: `PadsControlsTest.anOverflowEntryOfASwitchTurnsItAtOnceAndShowsItsState` (the menu row's check lies in the unmerged tree) and `PadsSizeMatrixTest.atTheLargestFontScaleTheSameSetShowsWithNothingClipped` (`transport.metronome is 29 x 44 px` at 320 × 480 dp with the largest fonts: the transport bar's own limit, see Phase 5) [0074] |
| 72 | After the two test corrections, do all Pads UI tests pass on the iPhone 18 Pro simulator? | exit 0, BUILD SUCCESSFUL in 28s, no warning: 145 tests, 0 failures, 0 skipped [0075] |
| 73 | Does the whole host lane pass with Phase 5's forms, without a compiler warning? | exit 0, BUILD SUCCESSFUL in 5s, no warning: 2 213 tests (2 187 in the shared modules, 26 in the app), 0 failures [0076] |
| 74 | Does `checkIos` pass on the iPhone 18 Pro simulator with Phase 5's forms? | exit 0, BUILD SUCCESSFUL in 1m 19s, no warning: 3 518 tests, 0 failures, 0 skipped [0077] |
| 75 | Does `checkIos` pass on the iPad Pro 13-inch (M5) simulator? | exit 0, BUILD SUCCESSFUL in 1m 22s, no warning: 3 518 tests, 0 failures, 0 skipped [0078] |
| 76 | Does `checkIos` pass on the iPad Pro 11-inch (M5) simulator? | exit 0, BUILD SUCCESSFUL in 1m 21s, no warning: 3 518 tests, 0 failures, 0 skipped [0079] |
| 77 | Does the device lane pass on the `Tembra_Desktop_API37` emulator (`emulator-5582`) with Phase 5's forms? | exit 1, BUILD FAILED in 14m 41s: core 852 and data 218 tests, 0 failures; engine 152 tests, 3 failures (two timing cases and the take with a count-in: the load of the whole lane on a headless emulator, see row 79); UI 2 289 tests, 3 failures in `PadsMarksTest` (the probe, see Phase 5) and 2 skipped; `:androidApp`'s task did not run (row 81) [0080] |
| 78 | Do the Pads UI tests pass on the iPhone 18 Pro simulator after the review's edits (the pad's label, the overflow sheet, the two new cases, the marks probe)? | exit 0, BUILD SUCCESSFUL in 39s, no warning: 147 tests, 0 failures, 0 skipped [0081] |
| 79 | Do the engine module's device tests pass on the desktop emulator (`emulator-5582`) when they run alone? | exit 0, BUILD SUCCESSFUL in 1m 8s: 152 tests, 0 failures, 0 skipped [0082] |
| 80 | Do the Pads tests of the UI module pass on the desktop emulator (`emulator-5582`) after the review's edits and the marks probe's correction? | exit 0, BUILD SUCCESSFUL in 1m 53s, no warning: 147 tests, 0 failures, 0 skipped [0083] |
| 81 | Do the app module's device tests pass on the desktop emulator (`emulator-5582`), which the lane did not reach? | exit 0, BUILD SUCCESSFUL in 2m 23s, no warning: 57 tests, 0 failures, 0 skipped [0084] |
| 82 | Does the JVM host lane pass after Phase 5's review edits? | exit 0, BUILD SUCCESSFUL in 4s (three modules up to date, the UI module's 1 029 cases and the app's 26 ran), no warning: 2 213 tests, 0 failures, 0 skipped [0085] |
| 83 | Does the iOS simulator lane pass on the iPhone 18 Pro after Phase 5's review edits? | exit 0, BUILD SUCCESSFUL in 1m 23s, no warning: 3 520 tests, 0 failures, 0 skipped [0086] |
| 84 | Does the debug app install on the desktop emulator (`emulator-5582`) for the walk of quickstart section 7? | exit 0, BUILD SUCCESSFUL in 2s: installed on one device [0087] |
| 85 | Does the new pad label arrangement test fail to compile before the type exists (the red step)? | exit 1 in 3s, as wanted: `:shared:ui:compileAndroidHostTest` fails [0088] |
| 86 | Do the pad label arrangement cases and the other Pads host tests pass with the arrangement in place? | exit 0, BUILD SUCCESSFUL in 11s, no warning: 79 tests, 0 failures, 0 skipped [0089] |
| 87 | Does the debug app with the pad label's name-alone arrangement build and install on the desktop emulator (`emulator-5582`)? | exit 0, BUILD SUCCESSFUL in 5s: installed on one device [0090] |
| 88 | Do the Pads tests of the UI module still pass on the desktop emulator (`emulator-5582`) with the pad label's name-alone arrangement? | exit 0, BUILD SUCCESSFUL in 1m 44s, no warning: 151 tests (the 147 and the arrangement's four), 0 failures, 0 skipped [0091] |
| 89 | Do the Pads tests pass on the iPhone 18 Pro simulator with the pad label's name-alone arrangement? | exit 0, BUILD SUCCESSFUL in 39s, no warning: 151 tests, 0 failures, 0 skipped [0092] |
| 90 | Does engineHostTest pass with the repeat (rule, wrap, heads, audible position) in the engine, with the real-time units still compiling against the poisoned tracing facade and no warning? | exit 0, BUILD SUCCESSFUL in 1m 16s, no warning: "100% tests passed, 0 tests failed out of 608" (71.72 s) [0093] |
| 91 | Do the Kotlin tests of the repeat (RepeatSpanTest, FakeAudioEngineDrumsTest, ProjectSessionRepeatTest, the Loop tests of PadsViewModelTest) fail before RepeatSpan, RepeatRule, setRepeat and the Loop intent exist? | exit 1, BUILD FAILED in 3s: `compileAndroidHostTest` of `:shared:core`, `:shared:engine` and `:shared:ui` failed, the red step [0094] |
| 92 | Do the host tests of the three shared modules pass with RepeatSpan, RepeatRule, setRepeat, the session's repeat and the Loop switch in place, without a warning? | exit 0, BUILD SUCCESSFUL in 18s, no warning: core 859, engine 100, ui 1 061 tests, 0 failures, 0 skipped (RepeatSpanTest 7, FakeAudioEngineDrumsTest 10, ProjectSessionRepeatTest 17, PadsViewModelTest 41) [0095] |
| 93 | With three faults put in on purpose (no atSpanEnd, no seek to the clip's start on Play, a rule held while Pads is not on show), do ProjectSessionRepeatTest and PadsViewModelTest fail? | exit 1, BUILD FAILED in 9s: six tests failed, two for each fault; the three files were restored from their copies afterwards [0096] |
| 94 | Do the Pads UI tests (the marks across a wrap, the Loop switch in the controls row, the rest of the package) and the playhead overlay's tests pass on the iPhone 18 Pro simulator, with the common tests of the repeat, without a warning? | exit 0, BUILD SUCCESSFUL in 1m 5s, no warning: 191 tests, 0 failures, 0 skipped; the new wrap and Loop cases are among them. They passed at their first run: the marks and the playhead already read the position that carries the wrap, so their red step was the compile failure of row 91 alone [0097] |
| 95 | Does the whole host lane (checkAndroidHost) pass with the repeat and the Loop switch in place, without a warning? | exit 0, BUILD SUCCESSFUL in 7s, no warning: core 859, engine 100, data 209, ui 1 061, androidApp 26; 2 255 tests, 0 failures, 0 skipped [0098] |
| 96 | Does the whole iOS lane (checkIos) pass on the iPhone 18 Pro simulator with the repeat and the Loop switch in place, without a warning? | exit 0, BUILD SUCCESSFUL, no warning: core 859, engine 158, data 218, ui 2 339; 3 574 tests, 0 failures, 0 skipped. The three real-engine repeat cases ended before they opened a transport (`no output unit in this simulator process (DeviceFailed)`), as the real-engine drum cases do there [0099] |
| 97 | Do the engine module's device tests, the real-engine repeat tests among them, pass on the Android 17 desktop emulator with the JNI function of the repeat compiled, without a warning? | exit 1, BUILD FAILED in 1m 23s: 158 tests, 1 failure, `NativeAudioEngineRecordingTest.armsRecordsATakeWithTheCountInAndDisarms` at its check of the output latency (the snapshot said 0 ns, in the first audio session after the emulator's cold start). The three real-engine repeat cases passed, and the JNI function compiled [0100] |
| 98 | Does NativeAudioEngineRecordingTest, whose count-in test failed on the output latency in the lane before, pass when run alone on the Android 17 desktop emulator? | exit 0, BUILD SUCCESSFUL in 12s (the latency read 95 ms) [0101] |
| 99 | Run a second time, do all of the engine module's device tests pass on the Android 17 desktop emulator (is the recording test's failure on the output latency a matter of timing)? | exit 0, BUILD SUCCESSFUL, no warning: 158 tests, 0 failures, 0 skipped [0102] |
| 100 | Before the session refuses a repeat while Pads is not on show, do the two new cases (a clip named after the shell's leave) fail and every other repeat and Pads view-model test still pass? | exit 1, BUILD FAILED in 6s: exactly `PadsViewModelTest.betweenTheShellsLeaveAndTheScreensEndNothingIsRepeated` and `ProjectSessionRepeatTest.leavingPadsClearsTheRuleAndTheAppsLifecycleLeavesItAlone` failed (the red step) [0103] |
| 101 | With the session refusing a repeat while Pads is not on show but the shell not yet saying that Pads left when audio is opened, does only the new opened-files case fail? | exit 1, BUILD FAILED in 16s: only `OpenedFilesFlowTest.audioOpenedWhilePadsIsOnShowLeavesPadsAsEveryOtherWayOutDoes` failed (its line had been taken out for this run and was put back) [0104] |
| 102 | Do all host tests of :shared:ui pass with the session refusing a repeat while Pads is not on show and the shell saying that Pads left on every way out, without a warning? | exit 0, BUILD SUCCESSFUL in 12s, no warning: 1 063 tests, 0 failures, 0 skipped [0105] |
| 103 | Do all device tests of :shared:ui (the Pads package with the marks across a wrap and the Loop switch, the playhead overlay, the shell) pass on the Android 17 desktop emulator, without a warning? | exit 1, BUILD FAILED in 13m 30s: 2 334 tests, 3 failures, 2 skipped. The three are `PadsFormChangeTest`'s cases that read the sounding step's outline ("the sounding step is not marked"): the test's own one-row probe, see Phase 6 [0106] |
| 104 | Do PadsFormChangeTest and PadsMarksTest pass on the desktop emulator with the two-row outline probe they now share? | exit 0, BUILD SUCCESSFUL in 30s, no warning (the two classes hold 5 and 17 cases) [0107] |
| 105 | With the old one-row probe put back, does PadsFormChangeTest fail alone on the desktop emulator as it did in the lane (so the probe, not the lane's load, is the cause)? | exit 1 in 18s, as expected: 5 tests, the same 3 failures, each saying "a dp is 1.5 px here"; the corrected file was restored afterwards [0108] |
| 106 | Does the engine module's host test compile fail on RepeatRule.orNull before it exists (the red step)? | exit 1 in 1s, as wanted: `:shared:engine:compileAndroidHostTest` fails [0109] |
| 107 | Does the JVM host lane pass with RepeatRule.orNull in place and used by the session, and the session's gate and the shell's fix of the review, without a warning? | exit 0, BUILD SUCCESSFUL in 16s, no warning: core 859, engine 101, data 209, ui 1 063, androidApp 26 = 2 258 tests, 0 failures, 0 skipped [0110] |
| 108 | Does checkIos pass on the iPhone 18 Pro simulator at the end of Phase 6 (RepeatRule.orNull, the session's gate, the shared outline probe), without a warning? | exit 0, BUILD SUCCESSFUL in 1m 56s, no warning: core 859, engine 159, data 218, ui 2 341 = 3 577 tests, 0 failures, 0 skipped; no simulator left booted [0111] |
| 109 | Does the engine's C++ host suite pass at the end of Phase 6? | exit 0, BUILD SUCCESSFUL in 691ms: `:shared:engine:engineHostTest` UP-TO-DATE, so the answer is row 90's: no engine source changed since that run [0112] |
| 110 | Do the device tests of the core, engine and data modules and of the app pass on the Android 17 desktop emulator at the end of Phase 6 (the UI module's ran in the lane before), without a warning? | exit 0, BUILD SUCCESSFUL in 4m 1s, no warning: core 859, engine 159, data 218, androidApp 57 = 1 293 tests, 0 failures, 0 skipped; the real-engine repeat cases printed 12.1 ms (`play()`) and 25.3 ms (`setRepeat` while playing) [0113] |
| 111 | Does the debug app with the repeat and the Loop switch build and install on the desktop emulator (emulator-5582) for the walk of quickstart section 8? | exit 0, BUILD SUCCESSFUL in 2s: installed on one device [0114] |
| 112 | Do Phase 7's view-model tests fail to compile before the view model has chooseKit, setSwing, setSoundGain, toggleMute and toggleSolo (the red step of T097)? | exit 1, BUILD FAILED in 2s: `:shared:ui:compileAndroidHostTest` fails, as wanted [0115] |
| 113 | Do the view-model tests pass with the kit, swing, level, mute and solo intents and the mode's reset? | exit 0, BUILD SUCCESSFUL in 11s, no warning: `PadsViewModelTest` 49 tests, 0 failures [0116] |
| 114 | Do the plain gesture rules' new cases fail to compile before the field has a mode, a held press and a secondary click (the red step of T098's step-field half)? | exit 1, BUILD FAILED in 2s: `:shared:ui:compileAndroidHostTest` fails, as wanted [0117] |
| 115 | Do the plain gesture rules pass with the Level mode, the held press and the secondary click? | exit 0, BUILD SUCCESSFUL in 10s, no warning (`StepFieldGesturesTest`) [0118] |
| 116 | Do the UI module's host tests compile and pass with the kit picker, the mode switch, the swing stepper, the sound controls and the fader's compact form in place? | exit 1, BUILD FAILED in 2s: `:shared:ui:compileAndroidMain`, a restricted suspending call in the fader's drag (`Fader.kt:223`, my change) [0119] |
| 117 | The same question after the fix (the drag is called in the pointer scope itself) | exit 0, BUILD SUCCESSFUL in 14s, no warning [0120] |
| 118 | Do the layout rule's host tests pass with the focus form's level rule (88 dp for the name)? | exit 0, BUILD SUCCESSFUL in 4s, no warning: `PadsLayoutTest` 16 tests, 0 failures [0121] |
| 119 | Do the Pads UI tests (Level mode, level menu, kit picker, mode switch, swing stepper, sound controls, swing marks) and the fader's own tests pass on the iPhone 18 Pro simulator? | exit 1, BUILD FAILED in 12s: `:shared:ui:compileTestKotlinIosSimulatorArm64`, a matcher of my new `PadsSoundsTest` did not compile [0122] |
| 120 | The same question after the matcher's fix | exit 1, BUILD FAILED in 42s: 226 tests, 5 failures (M and S 36 dp wide in the size matrix, twice; the wheel case; the menu's Escape case; the muted pad's probe) and 3 warnings (unused results in the new tests) [0123] |
| 121 | After the 44 dp targets of M, S and the level, the wheel case's pointer and the menu's closing case: do the Pads UI tests and the fader's pass on the iPhone 18 Pro simulator? | exit 1, BUILD FAILED in 47s: 226 tests, 1 failure (the muted pad's probe read no alpha), the 3 warnings still [0124] |
| 122 | With the muted pad read through its alpha and the three unused results used: do the Pads UI tests and the fader's pass on the iPhone 18 Pro simulator without a warning? | exit 0, BUILD SUCCESSFUL in 37s, no warning: 226 tests, 0 failures, 0 skipped [0125] |
| 123 | Does the whole Android host lane pass with Phase 7 (kit, mode, levels, swing, the sounds' controls) and no warning? | exit 0, BUILD SUCCESSFUL in 13s, no warning: core 859, engine 101, data 209, UI 1 079, app 26 tests, 0 failures, 0 skipped [0126] |
| 124 | Do the four new cases (a level menu, a kit menu and a sound's menu and sheet that must stay closed; a stroke across a bar's turn) fail on the iPhone 18 Pro simulator before the fix (the red step of the review's findings)? | exit 1, BUILD FAILED in 25s: the three menu cases fail, as wanted; the bar's case passes [0127] |
| 125 | With the pointer handling keyed on the bar as I first wrote it, does the case of a bar that turns under a pressed finger fail on the iPhone 18 Pro simulator (its red step)? | exit 0, BUILD SUCCESSFUL in 29s: it passes, so the keying costs a press nothing [0128] |
| 126 | With the pointer handling keyed on the bar as I first wrote it, and the case now telling a tap at the turn from a tap at the lift: does the case of a bar that turns under a pressed finger fail on the iPhone 18 Pro simulator? | exit 0, BUILD SUCCESSFUL in 20s: it passes again; what I suspected is no defect (review, Phase 7, checked) [0129] |
| 127 | With the menus' state keyed on what closes them (the kit menu, a sound's menu and sheet, the level menu): do the Pads UI tests and the fader's pass on the iPhone 18 Pro simulator without a warning? | exit 0, BUILD SUCCESSFUL in 45s, no warning [0130] |
| 128 | Does the whole iOS lane pass on the iPhone 18 Pro simulator with Phase 7 and no warning? | exit 0, BUILD SUCCESSFUL in 1m 33s, no warning: core 859, engine 159, data 218, UI 2 389 tests (3 625), 0 failures, 0 skipped [0131] |
| 129 | Does the whole Android host lane still pass after the review's fixes (the menus' state, the 44 dp targets) with no warning? | exit 0, BUILD SUCCESSFUL in 12s, no warning [0132] |
| 130 | Do the UI module's device tests pass on the Android 17 desktop emulator (emulator-5582) with Phase 7? | exit 1, BUILD FAILED in 13m 43s: 2 382 tests, 1 failure: `PadsSizeMatrixTest` at 1 366 × 1 024 dp, "pads.sound.menu.kick is 51 x 53 px, under 44 dp" (the row's whole pixels did not add up at the host's density of 1.2 and the last control gave way) [0133] |
| 131 | With the row's level taking the rounding slack: do the Pads UI tests pass on the Android 17 desktop emulator (emulator-5582), the size matrix among them? | exit 1, BUILD FAILED in 2m: 219 tests, 1 failure, the same message as row 130 [0134] |
| 132 | What are the bounds of a grid row's parts on the Android 17 desktop emulator at 1366 x 1024 dp, where the size matrix reports the menu's button 51 px wide (a diagnostic run with the bounds in the message)? | no answer: the session ended during the run and the Mac restarted, which emptied the temporary folder with workflow `9325e03cd6189518aa3ecbb7ee491301` and its logs; that workflow cannot be finished. The runs from here are workflow `acc11991f03e7acb6bc699d199723b52`, its logs numbered from 0001 [0135] |
| 133 | The same question, on the emulator cold-booted again after the restart | exit 1, BUILD FAILED in 2m 27s: the case ran out of `runTest`'s one minute before any assertion [new 0001] |
| 134 | On the warm emulator: what are the bounds of a grid row's parts at 1366 x 1024 dp, where the size matrix reports the menu's button 51 px wide? | exit 1, BUILD FAILED in 2m 20s: out of time again; my diagnostic built its message for every node it checked, six tree queries each, not only on a failure [new 0002] |
| 135 | With the diagnostic built only on failure: what are the bounds of a grid row's parts at 1366 x 1024 dp on the desktop emulator, or does the size matrix now pass? | exit 1, BUILD FAILED in 59s: at a density of 1.195 the controls' place is 272 px; M 53, S 53, the level its whole 115 (5 + 105 + 5), the menu the 51 left. The `weight` never reached the row: the fader puts a caller's modifier on the box inside its tooltip, not on its root [new 0003] |
| 136 | With the level's weight on a box of its own: does the size matrix pass on the desktop emulator (density 1.195)? | exit 0, BUILD SUCCESSFUL in 1m 5s, no warning [new 0004] |
| 137 | Do all the Pads UI tests pass on the Android 17 desktop emulator (emulator-5582) after the level's own box? | exit 0, BUILD SUCCESSFUL in 2m 8s: 219 tests, 0 failures [new 0005] |
| 138 | Do the app module's device tests pass on the Android 17 desktop emulator with Phase 7? | exit 0, BUILD SUCCESSFUL in 2m 21s, no warning: 57 tests, 0 failures [new 0006] |
| 139 | Does the debug app with Phase 7 build and install on the desktop emulator (emulator-5582) for the walk of quickstart section 9? | exit 0, BUILD SUCCESSFUL in 2s: installed on one device [new 0007] |
| 140 | Does the new case for a tall window (the grid's rows right under the header) fail on the iPhone 18 Pro simulator before the fix (its red step)? | exit 1, BUILD FAILED in 45s: red, "the first row lies 182.0 px under the header" [new 0008] |
| 141 | With the rows' layout taking the height its column gives: do the Pads UI tests and the fader's pass on the iPhone 18 Pro simulator, the tall window's case among them? | exit 0, BUILD SUCCESSFUL in 45s, no warning [new 0009] |
| 142 | Do all the Pads UI tests pass on the desktop emulator with the grid's rows under the header? | exit 0, BUILD SUCCESSFUL in 2m 32s, no warning: 220 tests, 0 failures [new 0010] |
| 143 | Does the debug app with the grid fix build and install on the desktop emulator for the rest of the walk? | exit 0, BUILD SUCCESSFUL in 3s: installed on one device [new 0011] |
| 144 | Does the whole Android host lane pass on Phase 7's final state (the level's own box, the grid's rows under the header) with no warning? | exit 0, BUILD SUCCESSFUL in 4s, no warning [new 0012] |
| 145 | Does the whole iOS lane pass on the iPhone 18 Pro simulator on Phase 7's final state with no warning? | exit 0, BUILD SUCCESSFUL in 1m 31s, no warning: core 859, engine 159, data 218, UI 2 390 tests (3 626), 0 failures, 0 skipped [new 0013] |
| 146 | Do Phase 8's new view-model cases fail against empty intents (their red step)? | exit 1, BUILD FAILED in 13s: 58 cases, 5 failed as wanted (the placement's buttons, duplicate, its refusal, the pattern's length, Follow); the picker's groups, the pill with the track's name, a pattern chosen and "Add pattern" already passed on Phase 6's code [new 0014] |
| 147 | With the duplicate, pattern length, bar, Follow and placement intents written: does the view model's test pass on the JVM without a warning? | exit 1, BUILD FAILED in 12s: 1 failure, the placement case, whose undo left "Undid a change on Timeline" on show (the case now reads that message first) [new 0015] |
| 148 | With the placement case reading the undo's message first: does the view model's test pass on the JVM without a warning? | exit 0, BUILD SUCCESSFUL in 4s, no warning [new 0016] |
| 149 | With the bar chips, Follow, the bar's page, the picker, the length, the placement and Timeline's Duplicate and pattern scissors written: do the Pads and Timeline drum view-model tests pass on the JVM without a warning? | exit 0, BUILD SUCCESSFUL in 13s, no warning: PadsViewModelTest 58, TimelineViewModelDrumsTest 28 (4 new), 0 failures [new 0017] |
| 150 | Do the Pads UI tests (the bar chips, Follow, the picker, the length, the placement among them) and Timeline's pattern clip and screen tests pass on the iPhone 18 Pro simulator without a warning? | exit 1, BUILD FAILED in 1m 5s: 307 tests, 5 failures. Three were the new tests' own (the pills' drawn text is no semantics, the bar chip's surface is in the unmerged tree); `PadsSizeMatrixTest`'s largest font found the bar's page clipping the last line of steps by 1 px (see the Phase 8 section) [new 0018] |
| 151 | With T106's last cases (the project's limit, an undo that turns the bar, hits a signature hides, the three rejection sentences): do the Pads and Timeline drum view-model tests pass on the JVM without a warning? | exit 0, BUILD SUCCESSFUL in 12s, no warning: PadsViewModelTest 61, TimelineViewModelDrumsTest 29, 0 failures; these four cover behaviour earlier phases built and passed on their first run [new 0019] |
| 152 | With the pages clipped at the sides only, the pills checked by their names and the chip's surface found in the unmerged tree: do the Pads UI tests and Timeline's pattern clip and screen tests pass on the iPhone 18 Pro simulator without a warning? | exit 0, BUILD SUCCESSFUL in 52s, no warning: 310 tests, 0 failures [new 0020] |
| 153 | Do all the Pads UI tests (Phase 8's chips, Follow, picker, length and placement among them) pass on the desktop emulator without a warning? | exit 0, BUILD SUCCESSFUL in 2m 38s, no warning: 250 tests, 0 failures [new 0021] |
| 154 | Do Timeline's pattern clip and screen tests (Duplicate in the menu and the overflow, the pattern scissors) pass on the desktop emulator without a warning? | exit 0, BUILD SUCCESSFUL in 32s, no warning: 60 tests, 0 failures [new 0022] |
| 155 | Does the debug app with Phase 8 build and install on the desktop emulator for the walk of quickstart §10? | exit 0, BUILD SUCCESSFUL in 5s: installed on one device [new 0023] |
| 156 | Does the whole Android host lane pass on Phase 8's final state (chips, Follow, the bar's page, picker, length, placement, Timeline's Duplicate and pattern scissors) with no warning? | exit 0, BUILD SUCCESSFUL in 4s, no warning: core 859, UI 1 096 tests, 0 failures [new 0024] |
| 157 | Does the whole iOS lane pass on the iPhone 18 Pro simulator on Phase 8's final state with no warning? | exit 0, BUILD SUCCESSFUL in 1m 59s, no warning: core 859, engine 159, data 218, UI 2 429 tests (3 665), 0 failures, 0 skipped; no simulator left booted [new 0025] |
| 158 | Do Phase 9's new core and view-model cases (the beats, Fill, Clear, Clear pattern) fail against an empty preset list and empty intents (their red step)? | exit 1 as intended, 15s: BeatPresetsTest 2 failures (the thirteen names, the counts per signature), PadsViewModelTest 7 failures (every new case but the take's) [new 0026] |
| 159 | With the thirteen beats and the four intents written: do BeatPresetsTest and the view model's test pass on the JVM without a warning? | exit 1, 13s: one failure, `noToolChangesThePatternWhileATakeRuns`: "Pattern cleared" was announced for a clear the session had not made during a take (found and fixed) [new 0027] |
| 160 | Does the take case, with Add pattern and Duplicate first, fail before the view model's edit learns that a drum edit is not made during a take (its red step)? | exit 1 as intended, 4s: a clip that was never added was left selected for Timeline [new 0028] |
| 161 | With the view model's edit answering a drum edit as not made during a take: do BeatPresetsTest and the view model's test pass on the JVM without a warning? | exit 0, 8s, no warning: BeatPresetsTest 6, PadsViewModelTest 69, 0 failures [new 0029] |
| 162 | With Beats, Fill and Clear, Clear pattern and their wiring written: does the UI module's whole JVM test task pass without a warning? | exit 0, 12s, no warning: UI 1 104 tests, 0 failures [new 0030] |
| 163 | Do the Pads UI tests (the new tools test, the real controls at three widths, the sounds' menus) and the shell's Pads cases (Clear pattern's snackbar and Undo) pass on the iPhone 18 Pro simulator without a warning? | exit 1, 1m 5s: 276 tests, 2 failures: Loop is 68.2 dp wide and declares 64 (the switch's target is the design system's 48 dp, not 44); the shell's case looked for the overflow entry, but the shell's Pads takes its window class from the test's window, where Clear pattern stands in the row (both fixed) [new 0031] |
| 164 | With Loop's declared width corrected, the width check listing every offender, Clear pattern's entry unavailable while nothing is editable and the shell case reaching Clear pattern where the window puts it: do the Pads UI tests and the shell's Pads cases pass on the iPhone 18 Pro simulator without a warning? | exit 0, 52s, no warning: 277 tests, 0 failures; no simulator left booted [new 0032] |
| 165 | Do all the Pads UI tests (Phase 9's tools and the real controls at three widths among them) and the shell's Pads cases pass on the desktop emulator without a warning? | exit 0, 2m 47s, no warning: 271 tests, 0 failures. The filter named the `pads` package only, so the shell's cases did not run here; row 166 ran them [new 0033] |
| 166 | With each signature's beats made once: do the shell's Pads cases (Clear pattern's snackbar and Undo among them) pass on the desktop emulator without a warning? | exit 0, 29s, no warning: 6 tests, 0 failures [new 0034] |
| 167 | Does the debug app with Phase 9 build and install on the desktop emulator for the walk of quickstart §11? | exit 0, 5s: installed on one device [new 0035] |
| 168 | Does the whole Android host lane pass on Phase 9's final state (the thirteen beats, Fill and Clear, Clear pattern, the real controls' widths) with no warning? | exit 0, 5s, no warning: core 865, engine 101, data 209, UI 1 104 tests, 0 failures [new 0036] |
| 169 | Does the whole iOS lane pass on the iPhone 18 Pro simulator on Phase 9's final state with no warning? | exit 0, BUILD SUCCESSFUL in 2m 6s, no warning: core 865, engine 159, data 218, UI 2 451 tests (3 693), 0 failures, 0 skipped; no simulator left booted [new 0037] |
| 170 | Do Phase 10's new catalogue cases (the Pads scope, Timeline's pattern clip keys) and the view model's cursor cases fail against the stub intents and the catalogue without them (their red step)? | exit 1 before any test ran: `:shared:ui:compileAndroidHostTest` failed in the Kotlin compiler with no source line in the summary [new 0038] |
| 171 | Do the shared UI module's common and UI test sources compile for the iOS simulator against Phase 10's stubs, and if not, which source lines does the compiler name? | exit 1: `ShortcutCatalogueTest.kt:119` "Prohibited vararg parameter type 'Key'" (a value class) and `PadsPointerTest.kt:99` "Unresolved reference 'rightClick'"; both fixed [new 0039] |
| 172 | With the Key vararg replaced and rightClick imported, do the UI module's test sources now compile for the iOS simulator against Phase 10's stubs? | exit 0, no warning [repeat 0040] |
| 173 | Now that the tests compile, do Phase 10's catalogue cases and the view model's cursor cases fail against the stubs (their red step), and only those? | exit 1 as intended: the four cursor cases, the two new catalogue cases and `everyActionIsInTheCatalogueOnce` (the new actions have no entry yet) fail; nothing else [repeat 0041] |
| 174 | Do Phase 10's new UI cases (Pads keyboard, semantics, pointer and reduce motion, the shell's digit keys, the pattern clip's actions and Duplicate key) fail on the iPhone 18 Pro simulator against the stubs where they test what is not built yet (their red step)? | exit 1, 63 tests, 19 failed: as intended the twelve keyboard cases (the field takes no focus), the two pulse cases under reduce motion, the clip's actions and Ctrl+D; two faults of the tests themselves, fixed: the shell's walk reached the Tuner, whose view model the test graph does not build, and the hover cases moved the mouse through `onRoot()` while a tooltip made a second root. The semantics cases and the bar and form cases under reduce motion passed already (built in Phases 5 to 9) [new 0042] |
| 175 | With the catalogue's Pads and pattern clip entries, the bracket keys, the Timeline's three pattern targets and the view model's cursor intents, do the catalogue and view model cases pass on the JVM with no warning? | exit 0, no warning: 185 tests (shortcuts, Pads and Timeline view models), 0 failures [new 0043] |
| 176 | With the step field's focus, keys and ring, the root's key handling, the pattern clip's actions and no pulses under reduce motion, do Phase 10's UI cases pass on the iPhone 18 Pro simulator with no warning? | exit 0, no warning: 63 tests (keyboard, semantics, pointer, reduce motion, the shell's Pads cases, the pattern clip), 0 failures [repeat 0044] |
| 177 | Does the whole iOS lane pass on the iPad Pro 13-inch (M5) simulator on Phase 10's state with no warning? | exit 0, BUILD SUCCESSFUL in 1m 47s, no warning: core 865, engine 159, data 218, UI 2 489 tests (3 731), 0 failures, 0 skipped; no simulator left booted [new 0045] |
| 178 | Do the shared modules' device tests and the app's own device tests (desktop windows, mouse and keys) pass on Tembra_Desktop_API34, Android 14 without a touchscreen, on Phase 10's state with no warning? | exit 1 before any test ran: `:shared:engine:compileAndroidDeviceTest` failed inside the Kotlin compiler's Build Tools API with no source line [new 0046] |
| 179 | Which source lines does the compiler name when the engine's device tests are compiled outside the Build Tools API, which hid them? | none: exit 0, the sources compile; the only warnings are the deprecated property's own (`kotlin.compiler.runViaBuildToolsApi`, passed for this run alone) [new 0047] |
| 180 | Now that the engine's device tests compile (they did outside the Build Tools API), do the shared modules' and the app's device tests pass on Tembra_Desktop_API34 with no warning? | exit 1 in 13m 46s, no warning: core 865, engine 159 (1 skipped), data 218 passed; UI 2 482 with 4 failed, 8 skipped. Failed: `PadsFormChangeTest.anEditMadeJustBeforeTheChangeIsKept` and `PadsKeyboardTest.inTheGridFormTheRingIsInTheSelectedSoundsRow` (the outline probe: the test host lowers the density to 0.749 px a dp, so the 2 dp stroke is 1.5 px and in the grid form, whose rows lie at fractional pixels, covers no pixel row whole), `PadsGridFormTest.whereEightRowsDoNotFitTheyScrollUnderTheHeader` (a 1 px scroll range at 700 dp: the rows' height rounded a pixel past the column), `PadsKeyboardTest.theFieldTakesNoOtherKey` (the field had passed Shift+Left and Escape, and Android's default handling of a key nobody takes moved the focus). The app's own device tests did not run (the UI task failed first) [new 0048] |
| 181 | With the outline probe reading the stroke's whole band, the grid rows held within the column when they fit, and the no-other-key case taking the passed keys, do the Pads UI tests pass on Tembra_Desktop_API34? | yes: exit 0 in 2m 46s, 303 tests, 0 failed, 0 skipped, no warning [new 0049] |
| 182 | Do the app's own device tests (desktop windows, mouse, keys, memory leaks) pass on Tembra_Desktop_API34 on Phase 10's state? | no: exit 1, 57 tests, 1 failed: `MemoryLeakTest.aRecreatedAndClosedMainWindowIsCollected`, LeakCanary 2.14 finding the destroyed window's `AndroidComposeView` held by `InputMethodManager.mNextServedView` (1.1 MB). LeakCanary lists exactly this field as a known Android leak for SDK 15 to 33 ("the InputMethodManager leaks a reference to it until a new view asks for keyboard input"), not 34, so it reports it as the app's [new 0050] |
| 183 | Does the recreated-main-window leak case fail again on Tembra_Desktop_API34 when it runs alone? | yes, the same trace: it is not an order effect [new 0051] |
| 184 | Without Pads in its walk of the destinations (a local experiment, restored after), does the recreated-main-window leak case pass on Tembra_Desktop_API34? | no, the same leak without Pads: the sequencer's screen is not its cause. It passed on Tembra_Desktop_API37 this morning (Phase 9's state); `main` was not run on API 34 [new 0052] |
| 185 | Does the debug app of Phase 10's state install on Tembra_Desktop_API34 for the walk of quickstart §12? | yes, exit 0 [new 0053] |
| 186 | Red step: does Enter on the focused, selected pattern clip fail to open its pattern (FR-018), as the walk on Tembra_Desktop_API34 found, while the other two new cases pass? | all three failed with no click at all: in a test the input mode is touch, where a clickable takes no focus; the cases needed keyboard mode [new 0054] |
| 187 | Red step, in keyboard input mode now: does only Enter on the focused, selected pattern clip fail (it selects instead of opening), the other two new cases passing? | exit 0, 31 tests: the Android lane declares no keyboard input mode (`supportsKeyboardInputMode = false`, its key-driven cases are covered on iOS), so the three returned before their keys. The red step moves to the iOS simulator [new 0055] |
| 188 | Red step on the iPhone 18 Pro simulator, where the key cases run: does only Enter on the focused, selected pattern clip fail (it selects instead of opening)? | yes, as intended: 31 tests, 1 failed, `enterOnTheFocusedSelectedClipOpensThePattern` (expected `open(p1)`, was `select(p1)`) [new 0056] |
| 189 | Green step on the iPhone 18 Pro simulator: with a key's click told apart, does Enter on the focused, selected pattern clip open its pattern, every pattern clip case passing? | yes: exit 0 in 29 s, 31 tests, 0 failed; no simulator left booted [new 0057] |
| 190 | Does the debug app with the pattern clip's key click install on Tembra_Desktop_API34 for the walk? | yes, exit 0 [new 0058] |
| 191 | With a key's click told apart in the pattern clip, do the pattern clip's pointer cases (tap, second tap, double click, secondary click, handle) still pass on Tembra_Desktop_API34? | yes: exit 0, 31 tests, 0 failed (the key cases return early on this lane); the emulator was stopped after [new 0059] |
| 192 | Do the shared modules' and the app's device tests pass on Tembra_Desktop_API37 (Android 17 desktop, user 10) on Phase 10's final state with no warning? | yes: exit 0 in 18 min 27 s, no warning; core 865, engine 159, data 218, UI 2 485 (2 skipped), app 57, `MemoryLeakTest` included; the emulator was stopped after [new 0060] |
| 193 | Does the engine's Catch2 suite pass on the macOS host with T132's drum timing test (one track under 5 % of a 256-frame block's period, no late hit) and no warning? | yes: exit 0, 610 of 610 tests passed, no warning; the timing test alone afterwards: one track 16.5 µs mean (0.31 %), four tracks 53.4 µs (1.00 %), `evidence/pattern-render.md` [new 0061] |
| 194 | Do T134's tests (DrumsAckWatcherTest, PadsLoadProjectTest, PadsLoadProjectSeederTest, PadsLoadProjectRequestTest) pass on the JVM with the watcher and the load project in place, with no warning? | no: everything compiled with no warning, and one of 43 failed: `PadsLoadProjectTest` compared the kept tracks of two builds by id, and each build draws its own ids (a fault of the test) [new 0062] |
| 195 | Do T134's tests pass on the JVM once PadsLoadProjectTest compares the kept tracks by content (each build draws its own ids), with no warning? | yes: exit 0, 43 of 43 (watcher 6, load project 4, seeder 4, request 1, `DrumsEngineSyncTest` 15, `ProjectSessionDrumsTest` 13), no warning [new 0063] |
| 196 | Does the benchmark module compile in a measurement build with T140's PadsJourney, PadsJourneyBenchmark and the pads sections in PerfMetrics, with no warning? | yes: exit 0, `:perf-benchmarks:compilePerfKotlin` executed, no warning [new 0064] |
| 197 | Do the JVM host lane (checkAndroidHost) and the Android app's debug and measurement Kotlin compile pass with Phase 11's watcher, load project and launch extra, with no warning? | yes for what ran: exit 0, no warning; `:androidApp:compileDebugKotlin` with the `tembra.pads.load` extra compiled; 2 326 tests, 0 failed (core 865, engine 101, data 209 up to date from an earlier run with unchanged inputs; UI 1 125 and the app's 26 run). The measurement variant was not in this run (it needs `-Ptembra.perf=true`); it is built with T143's `assemblePerf` [new 0065] |
| 198 | Does the benchmark module compile in a measurement build with the pads journey in BaselineProfileGenerator and ProfileComparisonBenchmark and the journey's removal of leftover drum tracks, with no warning? | yes: exit 0, `:perf-benchmarks:compilePerfKotlin` executed, no warning [new 0066] |
| 199 | Does BaselineProfileCoverageTest now fail, naming exactly the five pads lines, until the profile is regenerated with the pads journey (T147)? | yes, the expected red: exit 1, `committedProfileCoversEveryRule` failed with "baseline profile does not cover: pads (…PadsScreenContentKt;), pads.field (…StepFieldKt;), pads.model (…PadsViewModel;), pads.sync (…DrumsEngineSync;), pads.pattern (…core/drums/Pattern;)", nothing else; the host lane stays red on this one case until T147 on the Pixel 6 Pro [new 0067] |
| 200 | Does the benchmark module compile in a measurement build once the pads journey swipes the track list to its end before removing a leftover drum track, with no warning? | yes: exit 0, `:perf-benchmarks:compilePerfKotlin` executed, no warning [new 0068] |
| 201 | Does the benchmark module compile in a measurement build once the pads journey brings the pattern clip into view before the Timeline step, with no warning? | yes: exit 0, `:perf-benchmarks:compilePerfKotlin` executed, no warning [new 0069] |
| 202 | Does the benchmark module compile in a measurement build with the Pads set (T146's fourteen states) in the Android ScreenshotMatrix, with no warning? | yes: exit 0, `:perf-benchmarks:compilePerfKotlin` executed, no warning [new 0070] |
| 203 | Do the measurement APKs (app and benchmarks) build with no warning now that PadsLoadProject's withDrums and full are private? | yes: exit 0, `:androidApp:assemblePerf :perf-benchmarks:assemblePerf` with `-Ptembra.perf=true` in 46 s, no warning (log 0071) |
| 204 | Does :shared:ui compile with the Compose compiler reports on (the stability and skippability evidence for T163), with no warning? | yes: exit 0, `:shared:ui:compileAndroidMain -PcomposeReports=true --rerun` in 12 s, no warning; the report covers the whole module (349 composables, 425 classes), filtered into `evidence/compose-report/` (log 0072) |
| 205 | Does the new StepGridTest case (one grid instance per signature) fail before the change, as a test written first should? | yes: exit 1, `:shared:core:testAndroidHostTest --tests …StepGridTest`, `aSignatureAlwaysGivesTheSameGrid` the one failure (log 0073) |
| 206 | Does StepGridTest pass, the new one-instance case included, once StepGrid.of returns a shared grid per signature? | yes: exit 0, the same task in 4 s, no warning (log 0074) |
| 207 | Does the iOS lane (checkIos) pass on the iPhone 18 Pro simulator with the whole feature, the StepGrid change included, with no warning? | yes: exit 0 in 165 s, no warning; 3 750 tests, 0 failed (core 866, engine 159, data 218, UI 2 507, every module's results written by this run) (log 0075) |
| 208 | Does the new streamer test (wake never waits for a pass in progress) fail before the change, while the rest of the engine's host tests pass? | yes: exit 1, `engineHostTest`; the one failure is `disk_streamer_test.cpp:202`, the test's 20 ms check on `wake()` (thread audit F3) (log 0076) |
| 209 | Do all the engine's host tests pass, the wake test included, once wake() sets an atomic flag without the work mutex? | yes: exit 0, 611 of 611 in 73 s, no warning (log 0077) |
| 210 | With CI's flags (warnings as errors, --warning-mode fail), do the JVM host lane and the R8 release build pass, with BaselineProfileCoverageTest's known five pads lines the only failure until T147? | yes: exit 1 for that one test alone (`BaselineProfileCoverageTest.committedProfileCoversEveryRule`, `:androidApp:testDebugUnitTest`), no warning under `--warning-mode fail`; the shared modules' host tests 2 301, none failed; the app's 26, one failed; with `--continue` the release APK was built through R8 in the same run (log 0078) |
| 211 | Do the measurement app and the benchmark APKs build with no warning after the anchors' comment and the screenshot matrix's two new reasons? | yes: exit 0 in 32 s, no warning (log 0079) |
| 212 | Does the device lane (checkAndroidDevice) pass on the Android 17 desktop emulator (emulator-5582, user 10) with the whole feature, and if not, which tests fail? | yes: exit 0 in 981 s, no warning; core 866, data 218, engine 159, UI 2 500 (2 skipped by their own guards: `AndroidBackTest.backReturnsToTimelineThenFinishesTheActivity`, `LaidOutWindowSizeTest.containerSizeFollowsAnInPlaceRotation`), none failed; the lane covers the four shared modules, not `:androidApp` (log 0080) |
| 213 | After the final review's test-map fixes (four dead functions removed; tests for BarSteps, PatternTiming, the render records' hash and text, the miniature's text and the seven drum failures' messages), does the JVM host lane pass with no warning, apart from BaselineProfileCoverageTest's known failure? | no: one new failure besides the known one, `PatternTimingTest.itsTextNamesTheClipAndTheTempo`: the text read `clip=ClipId(value=pattern-1)`, a value class's own text, where it meant the id; 2 306 shared tests ran, no warning (log 0081) |
| 214 | Does the UI module's host lane pass, PatternTimingTest included, once PatternTiming's text names the bare clip id? | yes: exit 0 in 13 s, no warning (log 0082) |
| 215 | Do the engine's host tests still all pass with RepeatRule::sameBeats removed? | yes: 611 of 611, no warning (log 0083) |
| 216 | Do the app's own instrumented tests (:androidApp:connectedDebugAndroidTest, MemoryLeakTest included) pass on the Android 17 desktop emulator with the whole feature? | yes: exit 0 in 139 s, no warning; 57 of 57, the five `MemoryLeakTest` cases among them (log 0084) |
| 217 | Does the iOS lane (checkIos) pass on the iPad Pro 13-inch (M5) simulator with the whole feature and the final review's fixes (the new PadsKeyboardTest case included), with no warning? | no: one failure, the new case `PadsKeyboardTest.atTheRootTheFieldsKeysAskForNothingAndGoOn` (`[start]`: Home at the screen's root is the Timeline's skip to start, which the case had not expected); the rest passed: core 866, engine 159, data 219, UI 2 511 of 2 512; no warning (log 0085) |
| 218 | Does PadsKeyboardTest pass on the iPad Pro 13-inch simulator once the root case expects Home to skip to start and the other field keys to go on? | yes: 13 of 13, exit 0 in 27 s, no warning; contracts/pads-ui.md §8 amended to name Home among the root's Timeline keys (log 0086) |
| 219 | Does the iOS lane (checkIos) pass on the iPhone Duo simulator with the whole feature and the final review's fixes, with no warning? | yes: exit 0 in 113 s, no warning; 3 756 tests, none failed (core 866, engine 159, data 219, UI 2 512) (log 0087) |
| 220 | On the Pixel 9 Pro Fold emulator opened (inner screen), do the device lane (checkAndroidDevice) and the app's instrumented tests pass with the whole feature, and if not, which tests fail? | no: exit 1 in 953 s, no warning; core 866, data 219, engine 159 and the app 57 (15 skipped) passed; the UI module failed 11 of 2 505, all Pads tests, from three causes (Phase 12: the Fold emulator) (log 0088) |
| 221 | On the Fold emulator's inner screen, before the layout fix, do the host, grid, pointer and menu tests pass with the corrected test helpers, and does the new 390 dpi size case fail with a pad under 44 dp? | yes: 55 run, the host, form change, grid, pointer and step field classes all passed; the size matrix failed its new case (the kick's pad 108 × 106 px at 420 × 360 dp, 390 dpi) and its two 740 × 360 cases (106 px), as expected (log 0089) |
| 222 | On the Fold emulator's inner screen, after the layout fix, do the size matrix (with its new 390 dpi case) and the other affected Pads tests all pass? | yes for every class that exists: 55 passed (size matrix 5 of 5); the sixth class named, `PadsFocusFormTest`, does not exist (a wrong name in the filter) and failed to load (log 0090) |
| 223 | On the Fold emulator's inner screen, after the three fixes, do all of the UI module's device tests pass? | yes: exit 0 in 866 s, no warning; 2 510 run, none failed, 6 skipped themselves (log 0091) |
| 224 | On the Fold emulator's outer screen (closed, about 443 x 994 dp), do the device lane (checkAndroidDevice) and the app's instrumented tests pass with the whole feature and the three Fold fixes? | yes: exit 0 in 1 084 s, no warning; core 866, data 219, engine 159, UI 2 510 (6 skipped themselves), the app 57 (15 skipped: the desktop-window cases); none failed (log 0092) |
| 225 | Do the measurement APKs (app and benchmarks) build with the Fold fixes, with no warning? | yes: exit 0 in 32 s, no warning (log 0093) |
| 226 | On the Android 14 desktop emulator (Tembra_Desktop_API34), do the device lane (checkAndroidDevice) and the app's instrumented tests pass with the whole feature and the Fold fixes, and if not, which tests fail? | no: exit 1 in 965 s, no warning; core 866, data 219, engine 159 (1 skipped) passed; UI 2 510 run, 8 skipped, 1 failed: `PadsSizeMatrixTest.whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp` ("the window does not hold the box at 390 dpi expected:<2.4375> but was:<1.9611112>": this test window is 824 × 706 px, too small for 420 × 360 dp at 390 dpi); the app 57 run, 1 failed: `MemoryLeakTest.aRecreatedAndClosedMainWindowIsCollected`, the platform's `InputMethodManager.mNextServedView` holding the destroyed window's view (known on API 34, LeakCanary's matcher for it stops at SDK 33; nothing of this feature in the trace) (log 0094) |
| 227 | On the Android 14 desktop emulator, without the layout fix, does the new 390 dpi case at 336 x 288 dp fail with a pad under 44 dp while its host keeps 2.4375? | yes: the host kept 2.4375 and the case failed, "the kick pad is 107 x 106 px in 2/4 at 336 × 288 at 390 dpi"; `PadsHostTest` 4 of 4 passed (log 0095) |
| 228 | On the Android 14 desktop emulator, with the layout fix back, do the whole size matrix and the host test pass? | yes: exit 0 in 53 s, no warning; size matrix 5 of 5, host test 4 of 4 (log 0096) |
| 229 | On the Android 17 desktop emulator, do the Pads classes the Fold fixes touched (host, size matrix, form change, grid, pointer, step field gestures) pass? | yes: exit 0 in 88 s, no warning; 55 run, none failed (log 0097) |
| 230 | On the iPhone 18 Pro simulator, do the Pads classes the Fold fixes touched (host, size matrix, form change, grid, pointer, step field gestures) pass, with no warning? | yes: exit 0 in 55 s, no warning; 55 run, none failed (log 0098) |
| 231 | Does :androidApp:assembleRelease build this branch's release APK with no warnings, for installing on every attached Android device and the desktop emulator? | yes: BUILD SUCCESSFUL, no warning, no failed task (workflow bd84a29a, log 0001) |
| 232 | Do the perf APK and the benchmarks APK build with the regenerated baseline profile and the journeys' labelOf change, with no warnings, for the Pixel 6 Pro's profile check and round? | yes: exit 0 in 30 s, no warning, no failed task (workflow bd84a29a, log 0002) |
| 233 | Does the benchmarks APK build with the Pads journey's closeOverflowSheet fix, with no warnings, for rerunning the Pads journey on the Pixel 6 Pro? | yes: exit 0 in 14 s, no warning, no failed task (workflow bd84a29a, log 0003) |
| 234 | Do the perf APK and the benchmarks APK build from PR #60's head (main's dependency updates merged in), with no warnings, for the Pixel 6 Pro's Pads-only round and comparison? | yes: exit 0 in 59 s, no warning, no failed task (workflow bd84a29a, log 0004) |

## Phase 3: the device lane on the Fold emulator (2026-12-14)

- Target: the `Pixel_9_Pro_Fold` AVD (Android 16), started headless for the lane and shut down
  after it. The Pixel 6 Pro half of T059 and of T044 waits for the phone.
- The whole lane ran on the tree after the Phase 3 review fixes. Every Pads UI test passed,
  the two cancelled-pointer cases among them (`testInputCancelsPointers` is true on Android),
  and so did `ShellPadsTest`.
- One failure, not of this feature: `ClickSoundPickerTest.theFocusRingDrawsOverTheSelectionPlate`
  (added by `9a053a45`, the metronome's gliding selection, whose device lanes were never run).
  It asked a tile for the focus in touch mode, where Android leaves a clickable unfocusable, so
  the ring it looked for was never drawn. The test now enters keyboard mode first, as every other
  focus test does (`enterKeyboardMode`), and returns on a lane without one. No product code
  changed. It passes alone on the emulator; the full lane was not repeated for it.
- The failure stopped Gradle before `:androidApp`, so that module ran on its own afterwards
  (row 54).
- Still owed on iOS: the Pads UI tests on the tree after the review fixes. They compiled there
  (row 49) and ran on Android; the simulator run comes with Phase 4's lane.

## Phase 4: the beat is a track on the timeline (US2; 2026-12-14)

What was built: the drum track on Timeline (the pads button where the arm toggle is, "Open drum
sequencer" and "Add pattern" in the track's menus on Timeline and in the mixer), the pattern
clip (its block, the caption with the pads glyph, the miniature of the eight sounds, the
dividers where the pattern begins again), its node with the tap, the double tap and the menu,
the handle at its end, the "+ Track" menu, the kit row in the track's settings, the pattern
clips' blocks in the overview strip, and the view model's intents and state for all of it.

- **Targets.** Host lane (row 62), the iPhone 18 Pro simulator (rows 61 and 63), the
  `Pixel_9_Pro_Fold` AVD (rows 64 to 66), started headless for the lane and the walk and shut
  down after them. Not run: the Pixel 6 Pro and the Pixel Tablet (not attached; T071's device
  half waits for them, as T044's and T059's do), the iPhone 14 (the walk on a phone waits with
  them), the iPad simulators and `Tembra_Desktop_API37` (their turn is T081, the story of the
  two forms).
- **The emulator's two failures were the tests'** (row 64). The merged-marks case read its
  columns in the clip's first 30 px, under the caption's glyph, whose pixels differ from column
  to column at this density; it now reads the fourth repetition and also holds the column
  before the hit. The kit row's case compared the height with 44 dp to the pixel; it now uses
  the test API's `assertHeightIsAtLeast`, as the other screens' cases do. The two classes then
  passed on the emulator (row 65); the other 2 244 UI tests were not run again after these two
  test-only edits.
- **By hand on the emulator** (quickstart §5 steps 1 to 4 and §6 steps 1 to 3 and 6, the inner
  screen, 852 × 883 dp, driven through adb by the tags): the empty state and "Add drum track";
  the focus form with the kick selected; four kick steps and two snare steps entered by taps,
  each shown in the overview; Play, then Timeline while it played: no stop and no dialog, the
  track "Drums 2" at the end with the pads button, one clip "Pattern 1" of 17 bars with its
  miniature and dividers; "+ Track" opened the menu with "Audio track" and "Drum track"; the
  selected clip showed its handle, "]" twice made 19 bars, the handle dragged two bars back
  made 17, and three presses of Undo gave 19, 18 and 17 again, one step each; after a force
  stop and a new start the track, the clip of 17 bars, the six hits and the selected sound
  were as they had been left. Not judged there: the sound (the emulator's audio was not
  listened to), haptics, and the mixer's strip (held by `MixerStripTest`).
- **Seen on the walk, fixed.** The Pads toolbar gave the pattern pill and the spacer after it
  equal shares of the free room, so Undo, Redo, the tempo and the overflow stood short of the
  toolbar's end on a wide screen and the pill could be cut while room stayed free. The pill now
  stands in a box that takes the free room; `PadsScreenContentTest` holds the pill at the start
  and the actions at the end.
- **Seen on the walk, left as specified.** The demo project's first pattern clip is 17 bars
  long, not 16: its audio ends a fraction of a millisecond after bar 17's line, and FR-015 rounds
  the last clip's end up to a bar line. A tolerance there would be a change of the rule and is
  the owner's to ask for.
- **Deviations from the task list.** T061's cases live in a class of their own,
  `TimelineViewModelDrumsTest` (24 cases), not as additions to `TimelineViewModelTest.kt`, and
  the kit row's view model cases in `TrackSettingsViewModelDrumsTest` (5), so the audio rules'
  files stay as they were. The handle's edge scroll lives with the handle
  (`PatternClipHandle.kt`), not in `LanesBox.kt`. Enter, "]" and "[" are handled in the
  Timeline's key node directly until the shortcut catalogue lists them (US8, T128).
  "Duplicate" and the scissors for a pattern clip are T112's (US6). The mouse case of the
  handle's drag moves 20 px twice, since a mouse drags from its first move.
- **A double tap** is counted by the node itself: a click that follows the press of the last
  click within the double-tap time. A press that became a scroll or a lift is no first tap, and
  a key's click is never a second. The change was made after the simulator's last run of
  `TimelinePatternClipTest` and ran first on the emulator (rows 64 and 65).
- **T070** (the journeys' extra tap on "Audio track") is written in the six scripts and not yet
  run: the measurement builds and the `recording` and `stress` journeys on the Pixel 6 Pro and
  the simulator are owed.

## Phase 5: easy on a phone, complete on a tablet (US3; 2026-12-14)

What was built: `PadsLayout` (the rule of data-model §5 as one pure function), the two forms
behind one `AnimatedContent` (the focus form and the grid form: eight rows under a header that
numbers the beats), the controls row with its slots and its overflow sheet, the pad's label in
the arrangement its room allows, and the `PADS_FORM_CHANGE` section.

- **Targets.** Host lane (rows 73 and 82); the iPhone 18 Pro, iPad Pro 13-inch (M5) and iPad Pro
  11-inch (M5) simulators (rows 74 to 76, and 78 and 83 after the review's edits);
  `Tembra_Desktop_API37` as `emulator-5582` (rows 77 and 79 to 81), started headless for the
  lane and the walk. Not run: the Pixel 6 Pro and the Pixel Tablet (not attached: T081's
  device half waits for them with T044's, T059's and T071's), the iPhone 14 (no form of its
  own to show beyond the simulator's; its turn comes with the phones), the Fold emulator (its
  inner screen, 852 × 883 dp, was seen in the focus form in 4/4 on Phase 4's walk, as research
  R17 says; `PadsSizeMatrixTest` holds that size).
- **The device lane's failures on the desktop emulator** (row 77) were not the product's.
  Three engine cases (`MetronomeTimingEndToEndTest`, spacings of 485 to 517 ms;
  `TransportTimingEndToEndTest`, one fifo starvation; `NativeAudioEngineRecordingTest`, the take
  with a count-in) failed under the load of the whole lane on a headless emulator and passed
  when the module ran alone (row 79). Three `PadsMarksTest` cases failed on their own probe: at
  this emulator's density of 1.5 a step's top edge is drawn at a half pixel (85.5) while the
  step's node sits on whole pixels (86), so the one row the test read was half covered by the
  outline. The probe now reads two rows; the 147 Pads cases then passed (rows 80 and 88). With
  `--continue` Gradle still left `:androidApp`'s task out after the two failures; it ran on its
  own (row 81). The other 2 142 UI cases were not run again on the emulator after the probe's
  correction and the label's arrangement, both of which touch `ui/pads` alone.
- **A note for the owner, not changed:** on a density of 1.5 the steps' edges fall on half
  pixels (the field divides its width in floats), so a hairline can look a touch softer there
  than on a density of 2 or 3. Snapping the steps to whole pixels would change every step's
  width by up to a pixel and is a decision about the look.
- **By hand on the desktop emulator** (quickstart §7 step 4; a free-form window resized with
  `am task resize`, read through the accessibility tree by tag, captures in
  `phase5-desktop/`): in 4/4 the grid form in a window 1 108 dp wide (1 012 dp beside the 96 dp
  rail) and the focus form at 1 106 and 1 100 dp; in 2/4 the grid at 728 dp (632 beside the
  rail) and the focus form at 722 dp; in 5/4 the grid at 1 298 dp (1 202 beside the rail) and
  the focus form at 1 290 dp. The pattern's hits, the selected sound and the bar stayed through
  every change of size and of signature; the metronome sheet stayed open across a resize.
- **Not reachable there:** the window shorter than 480 dp. The app's own minimum window size on
  Android is 360 × 480 dp (feature 011's manifest entry), so a desktop window stops at 480 dp,
  where it is not yet short and the grid stays, its rows 48 dp tall and scrolling under the
  header (six of eight on show in 5/4). The short window's rule is held by `PadsLayoutTest` and
  `PadsSizeMatrixTest` and is seen on a phone held sideways, which waits for the Pixel 6 Pro.
- **Seen on the walk, fixed.** In those 48 dp rows the pad shows its glyph before its name on
  one line, and "Closed Hat" was cut to "Closed H…" in the 96 dp pad (FR-036: nothing clips).
  The pad now shows the name alone where the glyph beside it would cut the name short
  (`PadLabelArrangement`, its rule held by `PadLabelArrangementTest`, written first and seen
  red in row 85); the other seven keep their glyphs. This is a choice about the look, made to
  keep the rule, and the owner's to change: the alternatives are a wider pad column (data-model
  §5 fixes it at 96 dp) or a smaller name.
- **The iPads by eye** wait for T146's captures (`padsGrid`, `padsFocusTablet`): Xcode 27.1 has
  no Simulator window to rotate or tap by hand, so a look at an iPad goes through the
  screenshot matrix's XCUITest, which gets its Pads states in that task. The forms at the
  iPads' sizes (834 and 1 032 dp upright, the grid sideways, 3/4 on the 13-inch upright) are
  held by `PadsSizeMatrixTest`, which ran on both iPad simulators.
- **The transport bar at 320 dp with the largest fonts** is at its own limit: its metronome
  button is 29 dp wide there (row 71). That is feature 009's bar, not this feature's layout;
  `PadsSizeMatrixTest` names the case (`barAtItsLimit`) and holds everything else at that size.
- **T081 stays open** for the Pixel 6 Pro and the Pixel Tablet (lanes and the walk of
  quickstart §7 steps 1 to 3 and 5).

## Phase 6: build the beat against the song (US4; 2026-12-14 and 2026-12-15)

What was built: the repeat in the engine (the rule and its span, the wrap inside a block with
its two 5 ms fades of the clips' audio, the click and the drums going back with the clock, the
heads that make a wrap exact and the builder that decodes them on the streamer thread and for
Play, the pending rule and the jump for another pattern, `repeat_armed`, the span and the
passes in the drum state, `inexact_passages` in the health struct), `tembra_transport_set_repeat`
through JNI and cinterop, `RepeatRule` and `TimelineAudio.setRepeat`, `RepeatSpan` in core, the
session's rule (`ProjectSession.setRepeat`, `RepeatEngineSync`), the Loop intent of the view
model and the Loop switch in the controls row.

- **Targets.** Host (rows 90 to 93, 95, 100 to 102, 106, 107, 109); the iPhone 18 Pro
  simulator (rows 94, 96, 108); `Tembra_Desktop_API37` as `emulator-5582`, started headless
  for the lanes and the walk and shut down after them (rows 97 to 99, 103 to 105, 110, 111:
  every module's device tests, the UI module's 2 334 cases among them). Not run: the Pixel 6
  Pro, the Pixel Tablet and the other phones (not attached: T095's device half, with
  quickstart §8 by ear, waits for them as T044's, T059's, T071's and T081's do); the iPhone 14
  (attached; the repeat is heard there by the owner with the phones, and the engine's
  real-engine cases run in a test process the device lane does not have on iOS); the iPads,
  the Duo and the Fold emulator (no layout of their own in this phase: the Loop switch is one
  control of the row that `PadsControlsTest` holds at 320, 360, 504 and 1 184 dp).
- **The red steps, as they were.** The engine's cases (T083 to T085) were written with the
  engine's code in one sitting, so their red was never seen alone: six first-run failures were
  faults of the tests themselves, and the bite was shown afterwards by five faults put into
  the engine on purpose, each of which failed cases of the three files. The Kotlin cases were
  seen red as a compile failure (row 91) and then by three faults put in on purpose, which
  failed six cases (row 93). The marks' and the playhead's wrap cases passed at their first
  run (row 94): the marks and the line are stateless functions of the position the engine
  wraps, and nothing in them changed. The session's gate and the shell's line of the review
  were seen red properly (rows 100 and 101).
- **The Loop control's look is a reading, not a design.** The contract gives one line
  ("`TembraToggle` with the `Repeat` glyph and the name "Loop""), and the design export of the
  sequencer shows no Loop control. Built: the glyph, 20 dp, before the design system's switch;
  the glyph in the `secondary` colour while Loop is on and `onSurfaceVariant` while it is off;
  "Loop" as the switch's name for a screen reader and in its hint, no visible word; 64 dp wide
  in the row, at every window width. The owner's to change (a visible word would cost about
  40 dp of a phone's row, which the kit and the mode will share with it from Phase 7).
- **The simulator gives no real-engine figure.** In `checkIos` the engine's three real-engine
  repeat cases end before they open a transport ("no output unit in this simulator process"),
  as the drum cases of Phase 2 do, so on iOS the repeat is proved by the engine's host suite
  (the same C++), by the compile of the cinterop actual and by the common tests against the
  fake; a device hears it in quickstart §8.
- **Two failures on the emulator that are not the product's.** Row 97:
  `NativeAudioEngineRecordingTest.armsRecordsATakeWithTheCountInAndDisarms` read an output
  latency of 0 ns in the first audio session after the emulator's cold start (the snapshot's
  alignment was the input's alone, 10 256 frames); alone and in the lane's later runs it read
  95 ms and passed (rows 98, 99, 110). The same case failed under the whole lane's load in
  Phase 5 (row 77). It is feature 010's test of the device's reported latency and does not
  touch the repeat, whose three cases passed in every run. Row 103: three cases of
  `PadsFormChangeTest` did not find the sounding step's outline. Their probe read one row of
  pixels 1 dp under the step's top edge, the fault `PadsMarksTest` had in Phase 5: at this
  emulator's density of 1.5 the outline's edge falls on a half pixel. The controls row that
  Loop brought in this phase moved the form by its height, which moved the steps' edges onto
  such a place. The two classes now share one probe that reads two rows (`outlinedIn`, row
  104); with the old probe put back the three cases failed alone as well (row 105), so the
  cause is the probe and neither the lane's load nor the screen.
- **The first arm times** are in `evidence/head-build.md`: 10, 19 and 12 ms from `play()` to
  the armed state, 26, 31 and 25 ms from `setRepeat` while playing, in three runs on the
  emulator; the phones' figures are owed.
- **Found in the review and fixed** (`evidence/skill-review.md`, Phase 6): the session now
  refuses a clip while Pads is not on show by the shell's word, so a screen that is still
  fading out cannot set the rule again; audio opened with the app while Pads is on show tells
  the session that Pads left; what the engine accepts as a rule is written once
  (`RepeatRule.orNull`); and five places of the plan's documents that described the heads'
  lifetime by a two-block rule now say what the engine does (the callback gives an object
  back, the builder frees it).
- **The walk of quickstart §8 on the emulator** (the debug app, row 111, in the desktop's
  small window of 390 × 435 dp, the demo project at 124 BPM, sound off, so everything here was
  seen and nothing heard; captures in `screenshots/phase6-desktop/`). The transport's
  readout was read through the accessibility tree, which gives whole seconds:
  - with the demo's audio tracks playing, "Add drum track" on Pads at about 14 s put a pattern
    clip from bar 8 (13.55 s) and the playhead went on from where it was; with Loop on the
    readout stayed at 14 and 15 s for 40 s of playback, the bar from 13.55 to 15.48 s (the
    capture shows 00:13.72 with the sounding step outlined and the two hits added meanwhile);
  - Loop off: 15, 17, 19 s, straight on; Loop on again at 27 s inside the clip: 27 and 28 s,
    the bar the playhead was in (27.09 to 29.03 s);
  - paused, "Skip to start", Play: playback started in the clip's first bar (14 s) and stayed;
  - to Timeline during the repeat: 15, 17, 19 s, straight on; back to Pads at 23 s: 23 s and
    no jump, the bar from 23.23 s;
  - "Forward one bar" during the repeat: the next bar repeated (26 s); "Back one bar" twice,
    two and a half seconds apart, went to that bar's start each time, as on Timeline.
  Not walked: the audio of all of it (steps 1 and 2 by ear, the fades, the tails), the lock
  screen (step 6's first half), the tempo change of step 8, and steps 5, 7, 9 and 10, whose
  controls (the picker, the length, the beats, the placement) come with Phases 8 and 9; they
  are walked there.
- **T095 stays open** for the Pixel 6 Pro (`checkAndroidDevice` there, the arm times on a
  phone and on the iPhone 14 for `evidence/head-build.md`) and for quickstart §8 by ear,
  which is the owner's.

## Phase 7: a kit, a feel and levels of their own (US5; 2026-12-15)

What was built: the kit picker (a pill and a menu of the four kits, an unknown kit named and
listed disabled above them), the mode switch "Steps" and "Level", the Level column of the
step field (a tap steps a hit Normal, Accent, Soft; a long press or a secondary click on a
hit opens the level menu at the step in both modes), the swing's stepper "Swing N %" (a drag,
the wheel, the arrow and Page keys, Home and a double tap to 0; in the controls row from where
it fits, in the overflow's sheet otherwise), each sound's controls (M and S as a track
header's, the level as the fader's new compact form, the sound's menu with "Level…" and its
sheet where the row has no room), and the view model's intents with their undo messages.

- **Lanes** (rows 112 to 145): the JVM host lane (rows 123, 129, 144), `checkIos` on the
  iPhone 18 Pro simulator (rows 128 and 145), the Pads UI tests on the simulator (rows 122,
  127, 141) and on `Tembra_Desktop_API37` as `emulator-5582` (rows 137, 142), the whole UI
  module's device tests there once (row 130: 2 382 tests, one failure, fixed in rows 131 to
  136) and the app module's (row 138). The emulator was started for this phase and shut down
  after the walk; the iPhone simulator is booted and shut down by each Gradle run.
- **Not run here, and why**: the device lane and the walk on the Pixel 6 Pro and the other
  phones wait for the owner to connect them (T104's device half); the four kits' sound, the
  open hat choked by the closed one and the crash ringing on are to be heard, and the emulator
  plays with sound off, so they and the Studio kit's verdict (research R9 names the fallback)
  are the owner's; the secondary click on a step was not tried by hand (the emulator's `input`
  has no secondary button), the simulator's UI tests cover it.
- **Found by the lanes and fixed**: M and S were 36 dp nodes (the size matrix, row 120); at a
  density of 1.2 the row's whole pixels came to one more than its place and the menu's button
  lost 2 px (rows 130, 135), because the fader keeps a caller's modifier off its root, so the
  level's `weight` never reached the row; and in a window taller than eight rows need, the
  grid's rows stood 166 dp under their beat numbers on the emulator (the walk; 182 px on the simulator, row 140), because the rows'
  layout reported a height below the one its column gave it and Compose centred it. Each is a
  finding of `evidence/skill-review.md`, Phase 7.
- **The walk of quickstart §9 on the emulator** (the debug app, rows 139 and 143, the window
  maximised, Pads' area 1 824 × 1 072 dp beside the rail, the demo project, sound off: seen, not heard; captures in
  `screenshots/phase7-desktop/`):
  - "Add drum track" on Pads, then a beat tapped in (kick on the beats, snare on 2 and 4,
    closed hat on the eighths, an open hat on the last eighth); Play;
  - the kit menu while playing: four rows, the track's kit checked; Vintage, Electro, Lo-Fi
    and Studio chosen in turn, the pill named each ("Kit, Vintage" and so on); playback went on;
  - Swing: a drag of 175 px gave 54 % (2 dp a percent at a density of 1.5, after the slop), a
    drag back 50 %, a long one 100 % and no further; stopped, the step field's pixels were the
    same at 0, 50 and 100 % (a difference of the three captures over the field's area: none);
  - the snare's level dragged to −25.5 dB (its bar shorter, the readout on it), the snare muted
    and the kick soloed: both switches on and lit in the track's tint, the snare's pad dimmed
    and named "Snare, muted"; a tap on the muted pad selected it (its sound is the owner's to
    hear);
  - Level mode: three taps on the kick's first hit drew it Accent (the whole step and its
    mark), Soft (a third), Normal (two thirds); a long press on the hit of step 5 opened the
    level menu with its corner at the finger and Normal checked, Accent drew the step whole;
    a long press on an empty step opened nothing and added nothing.
- **The owner's to decide**: the look of the compact level, of the swing's stepper and of M
  and S in a row is my reading of contracts/pads-ui.md §4 and §7 (the design export shows a
  "Kit" pill, a "SWING 16%" readout and a decibel figure under a sound's name, no fader); no
  existing look was changed.


## Phase 8: longer patterns and variations (US6; 2026-12-15)

What was built: the bar chips under the step field and above the transport bar ("1" to "4",
none for one bar; the bar on show selected, the sounding bar outlined in the playhead's colour
from the telemetry in the draw phase), the bar's page change (the new bar comes in from its
side with a fade, at once under reduce motion), Follow (the bar on show turns with the sound
once a bar, never while a finger is on the steps), the pattern picker (the patterns by drum
track in time order with the bars they touch, the one on show checked, then "Add pattern" and
"Duplicate"), the "Pattern length" menu (1, 2 or 4 bars), the placement ("On Timeline: bars
9–16" with "−" and "+", one bar each), and on Timeline "Duplicate" in a pattern clip's menu and
in the toolbar's overflow after "Edit pattern", and the scissors for a selected pattern clip
(the bar line nearest the playhead).

- **Lanes** (rows 146 to 157): the view model's cases red first (row 146) and green (rows 148,
  149, 151); the Pads and Timeline UI tests on the iPhone 18 Pro simulator (rows 150, 152) and
  on `Tembra_Desktop_API37` as `emulator-5582` (rows 153, 154); the JVM host lane (row 156) and
  `checkIos` (row 157). The emulator was started for this phase and shut down after the walk.
- **Not run here, and why**: the device lane and the walk on the Pixel 6 Pro wait for the
  owner to connect it (T113's device half); the whole UI module and the app module were not run
  on the emulator this phase (Phase 8 changed the Pads and Timeline packages only, whose tests
  ran there in full); the clip menu's "Duplicate" needs a secondary click, which the emulator's
  `input` has no button for, so the walk used the overflow's and the UI tests on both platforms
  cover the menu.
- **Found by the lanes and fixed**: the bar's page clipped itself as a layer and cut the last
  line of steps by one pixel at the largest font (`PadsSizeMatrixTest`, row 150), now cut at
  its sides only in the draw phase; and, found in review, the first-draw trace of `pads.open`
  would have run again for every bar turned, now on the page's root. Findings 1 to 5 of
  `evidence/skill-review.md`, Phase 8.
- **The walk of quickstart §10 on the emulator** (the debug app, row 155, the window
  maximised, the demo project, sound off: seen, not heard; captures in
  `screenshots/phase8-desktop/`):
  - "Add drum track" on Pads (its first clip "On Timeline: bars 1–17"); kick on 1, snare on 5;
    "2 bars": the chips "1" and "2" appeared under the field, and bar 2 held the kick on 1 and
    the snare on 5, a copy of bar 1 (its steps named "Kick, bar 2, step 1 of 16");
  - Play with bar 1 on show and Follow off: at 2.3 s chip "2" carried the playhead's outline
    and bar 1 stayed on show; Follow on: the bar on show alternated with the sound; a finger
    held on a step for 12 s kept bar 1 on show across three bar lines (samples at 2.4, 4.5,
    6.7 and 8.8 s), and after it lifted the bar turned again (14.9, 17.0, 19.1 s: 2, 1, 2);
  - "4 bars", a closed hat on step 9 of bar 4, then "1 bar": no chips, steps named without a
    bar; undo brought the four bars back with bar 4's hat (the bar on show turned to the first
    bar the undo changed, bar 2), a second undo took the hat away (bar 4 on show), a third the
    four bars (two chips): one undo step each;
  - hats on steps 13 and 16 of bar 1, then 3/4 from the transport's metronome sheet: twelve
    steps ("step 12 of 12"), both hats hidden; 4/4 again: both back;
  - "Add pattern" from the picker: "Pattern 2 · bars 18–21" after Pattern 1, shown, empty;
    "Duplicate" from the picker: the copy at bars 22–25, shown, and selected on Timeline;
  - Timeline: the overflow listed Snap, Edit pattern, Duplicate, Overview strip, Full screen;
    its Duplicate put a copy at bar 26, selected; Pattern 1 selected with the playhead at
    00:16.00 (bar 9, beat 2 at 124 BPM): the scissors were available and cut it at bar 9
    into 8 and 9 bars, the right half selected.
- **The owner's to decide**: the chips' look (56 dp wide, the selected one in the kit pill's
  fill), the placement's "−" and "+" glyphs and Follow's word beside its switch are my reading
  of contracts/pads-ui.md §4 and §9; no existing look was changed.

## Phase 9: start from a beat, and the quick tools (US7; 2026-12-15)

What was built: thirteen beats written for this project (`BeatPresets`: Rock, Pop, Hip-Hop,
House, Funk, Reggaeton, Drum and Bass and Ballad for 4/4; Waltz for 3/4, Slow Six for 6/8,
March for 2/4, Five for 5/4, Seven for 7/8; one or two bars each, no closed and open hat on the
same step), "Beats" in the controls row (a pill and a menu of the project signature's beats; a
beat replaces the pattern's hits and length in one undo step, the kit, the swing and the clip
staying), a sound's menu with "Fill" (its three choices "Every step", "Every 2nd step", "Every
4th step", each in every bar, in place of that sound's hits) and "Clear", and "Clear pattern"
(at once, then "Pattern cleared" with "Undo"). Under 600 dp Beats and Clear pattern are the
overflow's entries, Clear pattern's acting at once and unavailable while a take runs.

- **Lanes** (rows 158 to 169): the beats' and the view model's cases red first (row 158), the
  take case red again for the defect it found (row 160), then green (row 161); the UI module's
  JVM tests (row 162); the Pads UI tests and the shell's Pads cases on the iPhone 18 Pro
  simulator (rows 163, 164) and on `Tembra_Desktop_API37` as `emulator-5582` (rows 165, 166);
  the JVM host lane (row 168) and `checkIos` (row 169). The emulator was started for this phase
  and shut down after it.
- **Not run here, and why**: the device lane, the walk and SC-002's timed entry on the Pixel
  6 Pro at 360 dp wait for the owner to connect it (T120's device half); hearing each of the
  thirteen beats once is the owner's (the emulator's sound is off by the run conditions).
- **Found by the tests and fixed**: (1) during a take the session does not make a drum edit,
  but the view model took the silence for success: "Clear pattern" said "Pattern cleared" for
  a clear that was not made, and "Add pattern" and "Duplicate" left a clip that was never made
  selected for Timeline (rows 159, 160); the view model's edit now answers a drum edit during a
  take as not made. (2) Loop declared 64 dp to the row's rule and is 68 dp (the switch's target
  is the design system's 48 dp), found by the new check that every control fits the width it
  declares (row 163); it declares 72 dp, which changes no window's split. (3) The shell's case
  looked for Clear pattern in the overflow, but the shell's Pads takes its window class from the
  test's window; the case now reaches it where that window puts it (row 164).
- **The walk of quickstart §11 on the emulator** (the debug app, row 167, the window maximised,
  the demo project with a drum track added on Pads, sound off: seen, not heard; captures in
  `screenshots/phase9-desktop/`):
  - the controls row holds all nine at this width, Beats and Clear pattern last; "Beats" listed
    the eight 4/4 beats in their order; the menu shows seven and a half rows (the design
    system's menus stop at 360 dp and scroll, eight rows take 368), and a scroll brought
    "Ballad" fully into view;
  - "Hip-Hop": two bars, the chips "1" and "2", bar 1 as written (kick accents on step 1 and 11
    with a normal hit on 8, snare accents on 5 and 13, hats on every second step); Play, then
    "Rock" while playing: the pattern changed without a stop (pause shown, the sounding step
    outlined), one bar, the chips gone; undo brought Hip-Hop and its two bars back, a second
    undo the empty one-bar pattern;
  - SC-002's entry from the empty pattern in the grid form: kick on 1 and 9, snare on 5 and 13,
    the closed hat's menu, "Fill", "Every 2nd step": 7 touches (the phone's focus form needs two
    more, selecting the snare and the hat: 9 of the 12 allowed); then the hat's "Clear": no hat
    left, the kicks kept;
  - "Clear pattern": every hit gone at once, the snackbar "Pattern cleared" with "Undo"; Undo
    brought the four hits back and the snackbar went;
  - from the transport's metronome sheet, 3/4, 6/8, 2/4, 5/4 and 7/8 in turn: 12, 12, 8, 20 and
    14 steps a bar, and "Beats" listed one beat each: Waltz, Slow Six, March, Five, Seven;
    "Seven" in 7/8 put the kick on steps 1 and 9, the snare on 5 and 13 and the hats on every
    second step; then 4/4 again.
- **Found and not fixed here**: the metronome sheet, Timeline's and the one Pads opens from the
  transport bar, does not close on Escape (Back closes it); contract 011's keyboard rule 4 has
  Escape close a sheet. It is older than this feature and belongs with Phase 10's keyboard work.
- **The owner's to decide**: Beats and Clear pattern are drawn as the row's pills, like the kit
  and the length, since the Stitch screens show neither; the beats themselves are mine and are
  for the owner to hear; the design system's 360 dp menu height leaves Beats' eighth row behind
  a scroll. No existing look was changed.

## Phase 10: pointer, keyboard, screen reader, every window (US8; 2026-12-15)

### Lanes

| Lane | Target | Result |
|---|---|---|
| Phase 10's UI cases | iPhone 18 Pro simulator | 63 passed (row 176) |
| `checkIos` | iPad Pro 13-inch (M5) simulator | 3 731 passed: core 865, engine 159, data 218, UI 2 489 (row 177) |
| TembraDesktopTests XCUITest (menu commands, keys with ⌘4, pointer, window minimum) | iPad Pro 13-inch (M5) simulator | 4 passed, `** TEST SUCCEEDED **` (xcodebuild, outside Gradle) |
| `checkAndroidDevice` and `:androidApp:connectedDebugAndroidTest` | `Tembra_Desktop_API34` | core 865, engine 159 (1 skipped), data 218 passed; UI 2 482 with 4 failed (rows 180), fixed and the Pads package rerun, 303 passed (row 181); the app's 57 with 1 failed, `MemoryLeakTest.aRecreatedAndClosedMainWindowIsCollected` (rows 182 to 184, below) |
| `checkAndroidDevice` and `:androidApp:connectedDebugAndroidTest` on Phase 10's final state | `Tembra_Desktop_API37` (user 10) | 3 784 passed: core 865, engine 159, data 218, UI 2 485 (2 skipped), the app's 57 with `MemoryLeakTest` (row 192) |

### The memory leak on Android 14

LeakCanary finds the destroyed main window's `AndroidComposeView` held by
`InputMethodManager.mNextServedView` after the window is recreated and closed. LeakCanary 2.14's
own list of Android leaks names exactly this field ("When we detach a view that receives keyboard
input, the InputMethodManager leaks a reference to it until a new view asks for keyboard input")
for SDK 15 to 33, so on 34 it counts it as the app's. It fails alone and with Pads taken out of
the test's walk, and passed on `Tembra_Desktop_API37` this morning; `main` was not run on API 34.
For the owner: whether to add the matcher for SDK 34 to the debug build's LeakCanary
configuration, or to keep the case off this emulator.

### Quickstart §12 by hand on `Tembra_Desktop_API34` (no touchscreen)

The app in a 1 300 × 800 dp window (`am task resize`), Pads in its grid form, driven by adb key
events and, for the pointer, as far as adb reaches:

- **Pointer (§12.1).** adb's `input mouse` sends no button state, and the field takes a mouse
  press only with the primary button down (a real click always has it), so those clicks did
  nothing. The emulator's pointing device, a QEMU Virtio Tablet, runs in Android 14's POINTER
  mode, which moves the cursor like a touchpad (by relative gestures; the cursor stayed at the
  display's centre), so no sent event aims a click at a step either (`adb root` was used for the
  attempt and undone). Clicks, press-and-drag, right-click menus, the wheel, the handle's pointer,
  hover and tooltips are held on this emulator by `PadsPointerTest` and the pattern clip's and
  the app's desktop mouse tests, which inject real mouse events with buttons.
- **Tab (§12.2).** From the root: the toolbar (pattern, Undo, tempo; Redo and More skipped while
  unavailable), the controls (kit, Steps, Level, Loop, swing, length, Beats, Shorter, Longer,
  Follow, Clear pattern), each sound's row (pad, M, S, level, menu), the field as one stop, the
  transport bar, then the navigation rail. No chips: the pattern had one bar.
- **The field's keys.** Right ×3 and Enter set a Normal hit on Kick 4; Right ×4 and 3 an Accent
  on Kick 8; Down selected Snare; Home and Enter, End and 2 set Snare 1 and 16; the ring stood on
  the cursor's step in the selected sound's row. L turned Loop off, M and O muted and soloed
  Snare (and off again), Delete removed Snare 16 and Ctrl+Z brought it back (Redo then
  available); Space played and paused; the focus stayed in the field throughout.
- **Destinations.** Ctrl+1 to Ctrl+6 opened Timeline, Tuner, Metronome, Pads, Projects and
  Profile in their places (the Tuner's microphone request answered by `pm grant`).
- **The shortcut sheet.** Meta+/ opens the system sheet; under "Current app" a "Pads" group
  follows Metronome with the field's keys and L, M, O
  (`us8-shortcut-sheet-api34.png`).
- **Timeline.** Tab reaches the pattern clip after its track's header. Enter selected it, "]"
  made it 18 bars and "[" twice 16 (then "]" back to 17), Ctrl+D put a copy at bar 18 and
  selected it, Ctrl+Z took the copy back. **Found:** a second Enter on the focused, selected clip
  only selected it again, where FR-018 asks Enter to open it: the clip's own click took the key.
  Fixed (rows 186 to 191, review finding 7); on the reinstalled app the second Enter opens Pads
  with the focus on its root.
- **Reduce motion (§12.4).** The emulator's animator duration scale is 0, which the app reads as
  reduce motion: while playing, the sounding step is outlined in every row and nothing pulses.

TalkBack on the Pixel 6 Pro and VoiceOver on the iPhone 14 (§12.3) wait for the physical
devices.

## Phase 11: stays in time and stays smooth (US9; 2026-12-15)

### The pads journey on the iPhone 18 Pro simulator (T141, outside Gradle)

The Perf configuration's test bundle built with `xcodebuild build-for-testing -scheme TembraPerf -configuration Perf`
(its build phase runs Gradle for the framework; only the three `ld` warnings of the TembraPerfTests target that
predate the feature, "building for iOS-simulator-16.0 but linking with dylib … built for newer version 17.0"), then
`test-without-building` per test:

- `PadsHealthPass/testPadsPhase` (the journey's fourteen steps, unmeasured, writing the engine's health):
  - Run 1 failed: "tapping perf anchor 'timeline.track.menu.4' did not bring 'timeline.track.menu.delete'". A drum
    track an earlier session left was the fifth track, below the overview strip on a phone, where a tap does not
    reach its menu button. Both journeys (Android and iOS) now swipe the track list to its end and take a track only
    when it lies on screen above the strip; both bring the pattern clip into view before the Timeline step.
  - Runs 2 and 3 failed: "the control's sheet did not close". A drag down from the sheet's frame, then a tap on the
    scrim at half the frame's top, both missed: on iOS the sheet's tagged element reports the whole popup window, so
    the tap landed in the status bar. The journey now taps the scrim halfway between the screen's top and the sheet's
    title (`pads.overflowSheet.title`), at least 80 pt down.
  - Run 4 passed (110 s), no step left out. The class's teardown (`leaveUnfinished`) had removed the drum tracks the
    failed runs left.
- `PadsHealthPass/testPadsLoadPhase` passed (76 s): the load project opened, painted, played and saved.

### Android (T139, T140)

- The benchmark module compiles with the journey, the benchmark, the profile generator's and the comparison's pads
  entries and the matrix's Pads set (rows 198 to 203).
- `BaselineProfileCoverageTest` fails until the profile is generated again on the Pixel 6 Pro (T147): it names the
  five lines this phase added to `baseline-profile-coverage.txt` (row 199), as it should. The host lane is red on this
  one case until then.
- On `Tembra_Desktop_API37` the Macrobenchmark harness stops before the journey begins, `IllegalStateException:
  Failed to cancel background dexopt job, result: ''` (`MacrobenchmarkScope.cancelBackgroundDexopt`): the desktop
  image does not answer the harness's dexopt command. The journey's run on an emulator moves to the Fold emulator with
  T153; its measured run is the Pixel 6 Pro's (T148).

## Phase 12: polish (2026-12-15)

### Screenshot states (T146, T157's simulator part)

iOS, `ScreenshotMatrix/testPadsStates` and `testPadsLargestFont` (`TEST_RUNNER_TEMBRA_STATES=pads,padsLargestFont`),
the simulators' status bars set to the demo values (`xcrun simctl status_bar … override --time 9:41 …`):

| Simulator | Captured (`ios/<device>/<device>-<state>.png`) | Left out, why |
|---|---|---|
| iPhone 18 Pro | `padsEmpty`, `padsBeats`, `padsFocus`, `padsFocusLevel`, `padsKitPicker`, `padsThreeFour`, `padsSevenEight`, `padsTwoBars`, `padsFocusLandscape`, `timelineDrumCompact`, `padsLargestFont` (11) | `padsGrid`, `padsFocusTablet`, `timelineDrumExpanded`: not a phone's |
| iPad Pro 13-inch (M5) | `padsEmpty`, `padsBeats`, `padsFocusTablet` (upright), `padsGrid` (turned sideways), `padsKitPicker`, `padsThreeFour`, `padsSevenEight`, `padsTwoBars`, `timelineDrumExpanded`, `padsLargestFont` (10) | the phone-only states |
| iPad Pro 11-inch (M5) | `padsFocusTablet` (upright), as T146 names it | the run took this state alone |

- Both tests passed on every simulator (iPhone 174 s and 64 s, 13-inch iPad 169 s and 59 s, 11-inch iPad 65 s).
- The test had no step for the grid on an iPad: a 13-inch iPad upright shows the focus form, so `padsGrid` was never
  taken. It now turns a tablet sideways for it, relaunching the app in landscape as the phone's sideways state does
  (Compose keeps the portrait accessibility frames after a rotation).
- XCUITest saves a sideways screen in the panel's portrait orientation; `padsFocusLandscape` and `padsGrid` were
  turned upright with `sips -r -90` (feature 013 kept its sideways capture as saved).
- Each picture shows what its state names. The small grey dot at the top right of every Perf capture is the
  measurement build's engine-health button (`devtools.writeHealth`); a Debug or Release build has none.

Android, `ScreenshotMatrix#captureStates` with `-e tembra.screenshots.states pads` (the task text's
`-e tembra.screenshots pads` is the older spelling; the matrix reads `tembra.screenshots.states`) on the Android 17
desktop emulator (`Tembra_Desktop_API37`, user 10; a display of 2880 × 1800 pixels at 240 dpi, the app in a freeform
window of 1280 × 800 dp):

| Target | Captured (`android/desktop-api37/desktop-api37-<state>.png`) | Left out, why |
|---|---|---|
| Desktop emulator, API 37 | `padsEmpty`, `padsBeats`, `padsGrid`, `padsKitPicker`, `padsThreeFour`, `padsSevenEight`, `padsTwoBars`, `timelineDrumExpanded`, `padsLargestFont` | `padsFocus`, `padsFocusLevel`, `padsFocusLandscape`, `padsFocusTablet` (a desktop window is wider than the focus form's), `timelineDrumCompact` (a compact window, under 600 dp): the Pixel 6 Pro and a tablet take them when the owner connects them (T157's device part) |

- The run passed (one test, `OK (1 test)`). The captures are of the whole display; the copies here are cropped to the
  app's window (480,300 to 2400,1500 in display pixels) and losslessly recompressed, 40 to 176 KB each.
- The matrix used to list `timelineDrumCompact` as left out "(see the failures)" with no failure: its reason map had no
  entry for the two Timeline states. It now says which window each needs (`ScreenshotMatrix.kt`, `padsLeftOut`).

### README images (T164)

`docs/screenshots/pads-ios-iphone18pro-focus.png` (from `ios/iphone18pro/iphone18pro-padsFocus.png`) and
`docs/screenshots/pads-ios-ipadpro13-grid.png` (from `ios/ipadpro13/ipadpro13-padsGrid.png`), shown in the root
README's Pads section like Timeline's pair (240 and 736 wide). In these two copies only, the measurement build's grey
health dot was filled with the bar's own background (a box of 26 × 28 and 18 × 20 pixels at the top right); the
captures under `ios/` stay as taken.


### Lanes (T153, T154, T155, 2026-12-15)

| Lane | Target | Result |
|---|---|---|
| `checkIos` | iPhone 18 Pro simulator | 3 750 passed (row 207); after the final review's fixes the same code ran on the two below |
| `checkIos` | iPad Pro 13-inch (M5) simulator | 3 755 of 3 756: the final review's new keyboard case expected Home at the root to go on, and it skips to start as on Timeline (row 217); the case corrected, contracts/pads-ui.md §8 amended, `PadsKeyboardTest` 13 of 13 (row 218) |
| `checkIos` | iPhone Duo simulator (iOS 27.1) | 3 756 passed (row 219) |
| `TembraDesktopTests` XCUITest (menu commands, keys with ⌘4, pointer, window minimum) | iPad Pro 13-inch (M5) simulator | 4 passed, `** TEST SUCCEEDED **` (xcodebuild, outside Gradle); its log's 11 warnings are the toolchain's (the test target's iOS 16.0 against XCTest's 17.0 at link, two Compose names in the framework header Swift cannot map, one XCTest thread-priority notice), none in the feature's sources |
| `checkAndroidDevice` | `Tembra_Desktop_API37` (user 10) | 3 743 run, 3 741 passed: core 866, data 218, engine 159, UI 2 500 of which 2 skip themselves in a free-form window (`assumeFalse`) (row 212) |
| `:androidApp:connectedDebugAndroidTest` | `Tembra_Desktop_API37` | 57 passed, `MemoryLeakTest`'s five among them (row 216) |
| `engineHostTest`, `checkAndroidHost`, CI's flags | the Mac | 611 (rows 209, 215); the shared modules' 2 306 and the app's 26 with `BaselineProfileCoverageTest` red until T147 (rows 210, 213, 214) |

Not run, and why:

- **T153, the Pixel 9 Pro Fold emulator, and T154's second half, `Tembra_Desktop_API34`**: the Mac has 5.8 GB
  free. The Fold's data partition is 6 GB and API 34's is 10 GB; `app/README.md` says an AVD boots with 10 to 12 GB
  free and not with less. Freeing room means deleting caches this session did not make, which waits for the owner.
- **T140's dry run** (`PadsJourneyBenchmark` with `androidx.benchmark.dryRunMode.enable`): the API 37 desktop image
  refuses Macrobenchmark before the journey starts ("Failed to cancel background dexopt job"), so it needs the Fold
  emulator or the Pixel 6 Pro.
- Every emulator and simulator this session started is shut down (the API 37 emulator, the iPhone 18 Pro with its
  status bar cleared, the iPads and the Duo).

## Phase 12: on the iPhone 14 (2026-12-15)

The physical iPhone 14 (iOS 27.2.1, updated since the last session; Xcode 27.1). After the update iOS refused to launch
the app ("its profile has not been explicitly trusted by the user"); the owner trusted the developer certificate again
and turned on UI Automation, after which everything below ran.

| What | How | Result |
|---|---|---|
| Release build (T156's iPhone part) | `tools/release-ios.sh --device <the phone>`: Release configuration, installed over the earlier build without `--clean` | built, installed, launched and still running after the launch; smoothness by hand stays the owner's (quickstart §5 to §12) |
| The kits' load (T160's iPhone part, FR-049) | the Release app started cold through `devicectl … launch --console`; the owner opened Pads, added a drum track, and after a second cold start tapped the kick's pad as soon as Pads showed | 32 of 32 sounds in 24 ms (cold, Pads opened) and in 3 ms (cold into the project with a drum track, files still cached); the kick sounded at once, no error: `evidence/kit-load.md` |
| The pads journey on the phone, phase `pads` | the measurement build (`xcodebuild build-for-testing`, scheme TembraPerf, configuration Perf, for the phone), then `test-without-building -only-testing:TembraPerfTests/PadsHealthPass/testPadsPhase` | passed in 141 s; its health file (`evidence/iphone14/pads-engine-health.json`): late hits 0, inexact passages 0, at most 4 drum voices, no xrun, none over budget, no starvation, callbacks 76 µs on average and 214 µs at most |
| Phase `pads-load` | `…/PadsHealthPass/testPadsLoadPhase` (the load project: feature 013's eight tracks and 26 effects with four full drum tracks, the kick's row painted on and off for 30 s while it plays) | passed in 89 s; `evidence/iphone14/pads-load-engine-health.json`: late hits 0, inexact passages 0, at most 64 drum voices (summed over the four drum tracks), no xrun, none over budget, callbacks 1.8 ms on average and 5.2 ms at most |

- Both files were read off the phone right after their pass (`devicectl device copy from`, `Documents/engine-health.json`,
  written 16:02 and 16:04). Their `"journey": "stress"` is the writer's fixed label since feature 007, not the journey
  that ran.
- Not run here: the measured round (T168) and the `pads` check through the pipeline, which keep their rounds on the
  perf data card (`/Volumes/External`), not mounted today; VoiceOver (T130, T166) and the recorded timing (T158) are
  the owner's.

## Phase 12: the Fold emulator (T153, 2026-12-15)

The `Pixel_9_Pro_Fold` AVD (Android 16), headless with audio, run conditions applied, opened (device state 2, the
inner screen: 2 076 × 2 152 px at 390 dpi, about 851 × 883 dp). Started for these runs and shut down after them.

### The inner screen

The first run of the whole lane (row 220) passed core (866), data (219), engine (159) and the app (57, 15 of them
skipped: the desktop-window cases, which assume a free-form window) and failed 11 of the UI module's 2 505. Every one was
a Pads test, and every one passed on the API37 desktop emulator and the iOS simulators. Three causes, each found before
anything was changed (the arithmetic below was reproduced in 32-bit floats as Compose computes it):

1. **The tests' host (8 failures).** `PadsHost` lowers the density until a box bigger than the window fits. On the inner
   screen the grid's 1 012 dp box fit at 2.0513835, where its 2 076 whole pixels read back, inside the layout, as
   1 011.99994 dp: under the grid form's line, so Pads rightly showed the focus form and every test that asked for the
   grid (`PadsFormChangeTest` 4, `PadsGridFormTest` 2, `PadsPointerTest` 1, the size matrix's form-per-size case) found
   none. On the desktop window (1.5) and the iPhone's (1.1917) the pixels read back whole by chance. The host now steps
   the density down until both sides read back at least at their dp (`fittedDensity`), with `PadsHostTest` (four plain
   cases, the inner screen's numbers among them).
2. **The layout (2 failures, a product fix).** At 390 dpi 8 dp are 19.5 px, and every gap of the pads' column and the
   foot are made 20 on their own. With the pads beside the steps at the least height that holds them, the form's
   height counted in dp left the pads 1.25 px short: the kick's pad was 106 px, 43.5 dp, at 740 × 360 dp, under the
   44 dp every pad keeps (FR-032, FR-036). The focus form now gives the pads beside the steps never less than their lines at
   the form's pad height in whole pixels (`FocusForm`, the `Beside` branch); they may reach a pixel or two into the
   20 px foot. A new case, `PadsSizeMatrixTest.whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp`, asks the
   host for 390 dpi in 2/4, so every target runs it: at 420 × 360 dp red before the fix (a pad of 106 px, row 221),
   green after it (row 222); moved later the same day to 336 × 288 dp, which the Android 14 desktop emulator's smaller
   test window also holds (rows 226 to 228).
3. **A test's menu check (1 failure).** `StepFieldGestureTest`'s secondary click opens the level menu 26 dp from the
   window's top, inside the 48 dp Material keeps a dropdown from a phone window's top, so the list rested lower than
   the 24 dp the Pads helper `assertMenuAt` allowed. The desktop window has no such margin. The test now measures
   where a list may lie with feature 011's `MenuLimitsProbe` and holds the menu to the shared rule
   (`assertMenuAtPointer`), as the Effects tests do; the helper had no other caller and is gone.

After the three fixes the UI module ran whole again on the inner screen: 2 510 tests, none failed, 6 skipped
themselves (row 223).

### The outer screen

Folded closed (`cmd device_state state 0`): 1 080 × 2 424 px at 390 dpi, about 443 × 994 dp, a phone. The whole lane
passed there (row 224): core 866, data 219, engine 159, UI 2 510 (6 skipped themselves), the app 57 (15 skipped: the
desktop-window cases), with `MemoryLeakTest` among the app's.

### The pads journey's dry run (T140)

Opened again, the measurement APKs of row 225 installed, `am instrument -w -e class audio.tembra.perf.PadsJourneyBenchmark
-e androidx.benchmark.dryRunMode.enable true -e androidx.benchmark.suppressErrors EMULATOR,DEBUGGABLE`: `OK (2 tests)`,
`padsJourney` and `padsLoadJourney`. The run across the forms and back is skipped on the inner screen, which never
offers the grid form (851 dp, under the 1 012 dp of 4/4); it runs where the device offers it, the Pixel Tablet (T169).
The API 37 desktop image still refuses Macrobenchmark before any journey (Phase 11), so this is the journey's first run
on Android; its measured run is the Pixel 6 Pro's (T148, T168).

### The Android 14 desktop emulator (T154's second half)

`Tembra_Desktop_API34` (port 5580), headless, run conditions applied, started for these runs and shut down after.
The whole lane (row 226): core 866, data 219, engine 159 (1 skipped), UI 2 510 (8 skipped), the app 57. Two failures:

- `PadsSizeMatrixTest.whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp`, the case written for the Fold the same
  afternoon: this emulator's test window is 824 × 706 px, too small for 420 × 360 dp at 390 dpi, so the host lowered
  the density ("expected:<2.4375> but was:<1.9611112>"). The case moved to 336 × 288 dp, the least width with the pads
  beside the steps and whole pixels at 39/16 px a dp (819 × 702 px). Red without the layout fix on this emulator, the
  host keeping 2.4375 ("the kick pad is 107 x 106 px", row 227), green with it (row 228).
- `MemoryLeakTest.aRecreatedAndClosedMainWindowIsCollected`: the platform's `InputMethodManager.mNextServedView` holds
  the destroyed window's `AndroidComposeView`. A known Android 14 leak that LeakCanary's matcher for it no longer
  covers past SDK 33; nothing of this feature is in the trace, and it was seen on this image before this feature.

The classes the three fixes touched then ran on the Android 17 desktop emulator (row 229) and the iPhone 18 Pro
simulator (row 230): 55 of 55 on each, the stricter menu check (2 dp) among them.

### The measured round on the iPhone 14 (T168's iPhone part)

The perf data's card was mounted in the afternoon. The local `perf-history` branch is still the copy from before the
history was rewritten (106 commits of its own, 121 on GitHub's; every file it holds is also on GitHub's, which has 15
more), so `sync` refuses to fast-forward it and a publish would push onto a diverged branch. The rounds therefore ran
with `--no-publish`: recorded under the card's `rounds/`, nothing pushed.

- Round `20261215T142321Z` and round `20261215T145423Z` (`--no-build --xctestrun`, the measurement build of this
  morning): startup, facade, tuner and metronome passed, then `timeline` failed both times, its retry too: "the
  metronome settings sheet did not close". No journey was recorded.
- The cause, from the failure's screen recording: the step that closes the sheet drags from a point 2 % down the
  sheet's tagged node (`timeline.metronomeSheet`), and the Notification Centre came down over the app, then the
  screen that looks like the Lock Screen (the owner saw the phone "lock" and unlocked it). iOS opens it only for a
  touch at the screen's top edge, while the sheet's top shows 240 pt down: the node spans the window since main made
  the sheet open fully expanded only (9f1998db, 2026-12-05, after the last iPhone round of 2026-12-04). Android closes
  the sheet with Back and is not affected. Nothing of this feature touches the sheet.
- The fix is in the journey's helper (`Anchors.swift`, `toggleMetronomeClick`): the drag starts in the sheet's header
  row, at the switch's height and left of it. The timeline and stress journeys use it.
- With the helper fixed, the measurement build for the phone was built again and `TimelinePerfTests` ran alone on it
  (`test-without-building -only-testing:TembraPerfTests/TimelinePerfTests`): the sheet now closes, 16 iterations
  went past it, but each iteration took about 225 s, and XCTest stopped the test at its one-hour allowance. The time
  goes to the tempo step that main added with clips following the tempo (feature 009, D2, after the last iPhone
  round): the tempo dialog's stepper tapped 36 times up to 160 BPM and 36 back, each tap about 1.5 s of XCUITest's
  queries on this phone. A round runs 20 iterations of every journey (the collector takes no other count), so the
  timeline journey needs about 75 minutes there and cannot end inside the hour. Whether to shorten the step or to
  raise the journey's allowance is the owner's call (it changes what the journey measures, or how long a round takes).
- The round then ran without `timeline` (`--journeys startup,tuner,metronome,recording,mixer,effects,pads,windowing,stress`).
- Round `20261215T163616Z` (4 h 33 min): startup, tuner, metronome, recording, mixer, effects and its load phase ran
  through, then `pads` failed twice, its retry too: "Test exceeded execution time allowance of 1 hour" after 17 of its
  20 iterations. A round that fails records no journey, so nothing of it was kept but its result bundles and logs.
- The cause, from the two logs (`xcodebuild-test-pads.log`, `-pads-failed1.log`): an iteration took 202 s, steadily
  (198 to 209). 130 s are the pass itself, the contract's fourteen steps at XCUITest's pace on this phone (57 taps on
  steps, 35 undos, 8 strokes and drags, the 15.5 s of eight passes playing). The other 70 s pass between the end of
  the measurement and the next launch with nothing in the log: XCTest reading the iteration's signposts. The mixer
  journey shows the same 70 s (its iterations 123 s), the effects journey 7 s (115 s): the two that keep a section open
  on every frame for a minute and more (`pads.stepFrame` while Pads plays, `timeline.mixerFrame` while the mixer is
  open, with `timeline.playheadFrame`) pay for it there. Twenty iterations and the first launch come to about 72
  minutes, and `TembraPerf.xctestplan` gives every test an hour (set by the mixer feature, b61e6dee, when its journey
  needed it).
- The fix leaves the contract's steps and sections as they are: `PadsPerfTests.testPads` asks for 80 minutes
  (`executionTimeAllowance`), the test plan's maximum rises to 4,800 s to let it through, and every other test keeps
  the hour (the timeline journey's question stays open). `orchestrate_ios` gives one invocation 90 minutes, which the
  80 fit under; its note on the longest invocations names the pads phase. The measurement build was built again
  (TEST BUILD SUCCEEDED; its run file reads `MaximumTestExecutionTimeAllowance` 4800, the default 3600).
- Then `--journeys pads,windowing,stress`, the three the round had not reached, on that build.
- Round `20261215T211407Z` (5 h 53 min): `pads` passed, its 20 iterations in 4,245 s (71 minutes, inside the 80).
  Then `pads-load` met the phone's prompt for its passcode, which iOS asks again before it lets UI Automation start
  some hours after it was given; the pipeline asked again every five minutes for 2 h 10 min until the owner entered
  it, and `pads-load`, `windowing` and `stress` then passed. Collection refused the round all the same: "journey pads
  is missing its sections: `pads.stepPaint`, `engine.padToSound`, `engine.editToSound`". No journey was recorded.
- What XCTest delivered for `testPads`: 7 of the 12 sections the test declares (`pads.open`, `pads.stepToggle`,
  `pads.stepFrame`, `pads.kitChange`, `timeline.patternClipDraw`, `timeline.playheadFrame`, `timeline.projectSave`),
  in 19 of 20 iterations (the 19th held 13 metrics where the first held 19, and XCTest dropped it). Missing besides
  the three: `transport.play`, and `pads.formChange`, which only the iPad's pass makes. `testPadsLoad` delivered all
  seven of its own, `pads.stepPaint` and `engine.editToSound` among them, so the app emits both on the phone.
- The four missing sections are the ones whose intervals all fall in steps 4 to 6, from 18 s to 53 s of a pass that
  is measured from 5 s to 131 s (the closed hat's pad and its painted row, Play, the edits while it plays); every
  section delivered recurs after 54 s (`pads.open` in step 13, `pads.stepToggle` in steps 6 and 8, the kits, the
  Timeline). Round `20261215T163616Z` shows the same on this phone for the effects journey (`timeline.rackOpen` and
  `timeline.knobDrag`, early in a pass measured for about 100 s, the two the simulator also lost; `collect_ios` already
  reports their absence without failing), while the mixer journey (about 47 s measured) and the two load phases
  (about 45 s) delivered every section. The recording journey's two absent sections are its own: on the phone the
  monitor toggle is not shown, and its play button only pauses the take.
- Tested on the phone with one measured pass each (`TEST_RUNNER_TEMBRA_PERF_ITERATIONS=1 xcodebuild
  test-without-building -only-testing:TembraPerfTests/PadsPerfTests/testPads`, 2026-12-16):
  - On the round's build, one pass delivered the same seven sections and none of the four: every pass loses them,
    not only a test of twenty.
  - On a diagnostic build with Compose's frame-phase signposts left off (`enableTraceOSLog()` not called;
    `MainViewController.kt` was changed for that build only and restored byte for byte after it; built with
    `xcodebuild build-for-testing` outside Gradle into a separate derived-data folder, no warning in the feature's
    sources), the same pass also delivered `pads.stepPaint` and `engine.editToSound`. `engine.padToSound`, the
    earliest of them (about 18 s into the pass), and `transport.play` stayed absent. XCTest's read after the
    measurement grew from 66 s to 122 s.
  - So XCTest measures a section only when its intervals fall in the part of the iteration its signpost collection
    keeps, and the signposts drawn on every frame (Compose's phases above all, while Pads plays) take most of it. On
    the simulator (feature 013) the app's log still held the effects journey's lost sections, so the limit is in
    XCTest's collection, not in the phone's log. Root access to pull the phone's log (`log collect --device-udid`) was
    not available to confirm it there.
- With the pads journey's requirement lifted in memory, the round's other three phases collect cleanly (`pads-load`
  20 iterations, `windowing` 19, `stress` 20): the three pads sections are the round's only blocker. The phone has the
  Release build again (`tools/release-ios.sh --no-build --no-launch`).
- The owner's decisions (2026-12-16 morning): the recommended option for the pads journey's sections; tests that run
  too long are split and their parts run one after another (rather than a longer allowance or a shorter journey);
  and for the history, "use the latest current results".
  - `collect_ios`: the pads journey on iOS requires the five sections every phone pass delivered; `pads.stepPaint`,
    `engine.padToSound` and `engine.editToSound` are reported when absent, as `pads.formChange` and the effects
    journey's two are. The load phase still requires the painted row; Android requires all eight.
  - `orchestrate_ios`: the timeline journey and the pads journey's first phase run in two parts of ten iterations
    each, one invocation after another (`JOURNEY_PARTS`, `timeline-part1`, `timeline-part2`, …), each asked for its
    share through `TEST_RUNNER_TEMBRA_PERF_ITERATIONS`; the parts' measurements are joined into one journey of twenty
    before collection (`collect_ios.join_parts`). Each part takes about 40 minutes, inside the hour. Yesterday's
    80-minute allowance for `testPads` and the test plan's 4,800 s maximum are gone: every test has the hour again.
  - The round itself runs in groups, each a round of its own, one after another, so a failure or a wait at the
    passcode costs that group only: `pads`; `startup,tuner,metronome`; `timeline`; `recording,mixer`; `effects`;
    `windowing,stress`. A round of some journeys runs no facade self-check (it opens a round of every journey only).
  - The pipeline's suite: 472 passed, 1 skipped; the one failure, `test_inject`'s startup patch, is the known stale
    patch (it fails without these changes too).
  - History: the local `perf-history` branch now matches GitHub's exactly (fetched, then reset in its worktree
    `app/perf/.history`); the copy from before the rewrite is kept as the local branch `perf-history-pre-rewrite-backup`
    (317b5eb7). Every record file of that copy is on GitHub's; the three whose bytes differ differ only by the team
    suffix the rewrite masked. The rounds still run with `--no-publish`; whether to push their records waits on the
    owner.
- The round in groups (2026-12-16, the measurement build rebuilt with the changes above: TEST BUILD SUCCEEDED, the
  known toolchain warnings only, the run file's allowances 3,600 s; `--no-publish`, records under the card's `rounds/`):
  - `20261216T064219Z` pads (08:42–10:41): both parts passed (10 iterations each, 2,188 s and 2,259 s), the load
    phase too; recorded. XCTest kept 7 and 8 of the parts' iterations (15 of 20, badge `short-iterations`): the
    others held 13 metrics where the first held 19, the kit change and its five animation columns missing, the kits
    step (54–61 s into a pass) at the edge of what XCTest keeps. Absent and reported: `pads.formChange`,
    `pads.stepPaint`, `engine.padToSound`, `engine.editToSound`.
  - `20261216T084141Z` startup, tuner, metronome (10:41–11:03): recorded. The gate: tuner `cpu.instructions_k` +37 %
    (15.5 M against 10.8–12.3 M in the 013 rounds), its CPU time and duration within their range, metronome's
    instructions +14 % with its CPU time a little lower; the phone's iOS build is the 013 rounds' (24B156). Nothing
    of this feature runs in those journeys (the acknowledgement watcher polls only while an interval is open); the
    changes main took after the last iPhone round (2026-12-04: #43, #45 Compose 1.13, #46, #52 Crashlytics, whose
    `FirebaseApp.configure()` runs at every launch of a measurement build that carries the owner's configuration) are
    the candidates. Not settled.
  - `20261216T090401Z` timeline: part 1 passed (10 iterations, 2,456 s); part 2 was refused at 11:45 by the phone,
    "not trusted" three times two minutes apart, and the round with it (exit 2, no record). `20261216T094935Z`
    recording+mixer the same at 11:49. The denials stopped by about 11:58 (the owner was at the phone).
  - `20261216T095355Z` effects (11:53–13:07; two denied attempts, then through): recorded, `timeline.rackOpen` and
    `timeline.knobDrag` absent as on the simulator. The gate: effects-load `transport.play` +790 % (median 15.5 ms,
    11.7–17.6, against 1.67–1.77 in every 013 round) and `timeline.projectOpen` +38 % (32.5 ms; the 013 rounds already
    gave 23.4 or 32.2 by round, so within its two levels). `audio.starvation` 8 in the effects phase's health reading,
    0 in every 013 round.
  - `20261216T110715Z` windowing, stress (13:07–14:10): recorded; stress 19 of 20 iterations kept. The gate:
    windowing `transport.play` +600 % (11.8 ms against 1.7–1.8), stress `audio.starvation` 4 (0 in every 013 round);
    xruns 0, over-budget 0, the callback's peak 128 µs (119–144 before), the I/O proc's p99 2.40 ms (2.26–2.29).
  - Play is slower wherever it is measured, and clips gave silence in place of audio in two journeys, with the audio
    thread on time: a clip source not primed when playback needs it (the synchronous prime at play, starvation
    counting parked sources) fits both. Read so far: the prime's code for unstretched clips is unchanged here; every
    arrangement push invalidates the primed position (already so at 3619fd30, which the 013 rounds measured); the
    new `repeatSync.bind` publishes through the repeat slots and wakes the streamer, without the command that makes
    play leave the prime to the streamer. Main's changes since 3619fd30 on this path: clips following the tempo
    (2c652172: stretch reader, prime plan, disk streamer) and the stop at the end of the last clip (57050674). Which
    change it is needs main's build measured against this branch's on the phone (stress and windowing), not done.
  - The two refused groups ran again after the others (14:10–16:48). `20261216T121031Z` timeline: both parts passed
    (2,527 s and 2,479 s; the second's first attempt failed to launch the runner, "Failed to read socket ID from
    device", and the run once more passed), 19 of 20 iterations kept; recorded. The gate: duration +224 %, CPU time
    +89 %, instructions +51 %, memory at the end +16 %, all from the tempo step main added to the journey after the
    last iPhone round (72 stepper taps a pass, about 150 s), so not comparable with the 013 rounds.
    `20261216T133927Z` recording, mixer: recorded. The gate: mixer `transport.play` +678 %, recording
    `memory.peak_kb` +21 %.
  - Every journey of the configuration is now recorded on the iPhone 14 (`--no-publish`, six records under the card's
    `rounds/`): pads and pads-load, startup, tuner, metronome, timeline, recording, mixer, effects and effects-load,
    windowing, stress. The Release build is back on the phone (`tools/release-ios.sh --no-build --no-launch`). T168
    stays open for the Pixel 6 Pro's round and the publish.
- 2026-12-21, the owner approved publishing and the main-against-branch comparison ("Yes please"). The six iPhone
  records were checked for the signing team id and any bundle id (none in them, as in the published 013 records),
  parked under `data/unpublished/` and published with `tracepulse publish`: perf-history `70ecc6b3..a35321e9`, six
  commits, local and origin equal. The Mac restarted in between (Xcode is now 27.3, the iPhone still iOS 27.2.1
  24B156) and took the scratchpad with it: the measurement build and the gradle-run ledger of workflow
  `acc11991f03e7acb6bc699d199723b52` are gone (`managed workflow ledger is unavailable`), so that workflow cannot be
  finished either; Gradle runs continue in workflow `bd84a29a8b7916777d1355dcb7bd9beb`.
- The comparison, main without this branch against the branch, on the iPhone 14 (2026-12-21, both measurement builds
  made with Xcode 27.3 from `77585328`, the main this branch merged, in a detached worktree, and from this checkout;
  label `ab-main-77585328`, `ab-branch-4432a3d4`; local, not published). The phone was at 40 % at the first try
  (refused, `battery_level` under 0.5) and charged on the Mac's cable for 15 minutes.
  - Xcode 27.3 waits for the app's animations to end before many steps and gives up after 60 s ("App animations
    complete notification not received, will attempt to continue", 180 times in main's windowing), on a Timeline that
    shows nothing moving: windowing took 3,161 s where it took 770 s with Xcode 27.1. The signposted sections are timed
    inside the app and are not affected; the durations are.
  - Main's windowing (18 of 20 iterations kept): `transport.play` median 11.65 ms (10.85–13.50), the branch's on
    12-16 11.77 ms (10.64–13.60), the 013 rounds at `3619fd30` 1.7–1.8 ms. The slower Play is main's, not this
    branch's, and not the toolchain's: it came with `2c652172` (clips follow the tempo; its tempo change while stopped
    now seeks and re-primes, and a source's "still primed" check now also compares the speed) or `57050674` (the stop
    at the end of the last clip), the two commits between them that touch the engine or the session.
  - Main's stress failed twice after 45 s, "the metronome settings sheet did not close", so main's round has no
    record; the starvation count of 12-16 is not compared yet.
  - The branch's round `20261221T185955Z_ab-branch-4432a3d4` succeeded (windowing 2,376 s, stress 2,716 s, 18 of 20
    iterations kept by XCTest in each): windowing `transport.play` median 11.99 ms (11.12–13.99) against main's 11.65
    under the same toolchain, CPU time equal (8.51 s against 8.42 s a pass); stress `audio.starvation` 4 again, as on
    12-16. Main's stress failed on main's own journey helper: since 9f1998db the step that closes the metronome sheet
    drags from the screen's top edge and pulls down the Notification Centre (this branch fixed `toggleMetronomeClick`
    in `Anchors.swift`). That fix alone, four lines of test code, was put into main's worktree, the measurement build
    built again and main's stress run alone, to compare the starvation.
  - Main's stress with that helper (`20261221T203025Z_ab-main-77585328`, 22:30–23:23): passed, XCTest kept 2 of 20
    iterations; `audio.starvation` 0, as in the 013 rounds, against 4 in both runs of the branch (12-16 with Xcode
    27.1, 12-21 with 27.3). Xruns, over-budget and the callback's times are alike on both. At the health dump main
    has 4 clips active and 2 master clips, the branch 0 and 4 (the 013 rounds 1 and 2): the journey's last seconds
    play differently. The silent blocks in stress are this branch's; the slower Play is main's.
  - Read without finding the cause: the plain path of `ClipSource` (`popStream` is main's `pop`; `park`, `holds` and
    `prime` differ only for heads and stretched clips), `readersDone` (moves the head epoch, which plain pops ignore),
    the drum table published with an added track, and the cleared repeat rule that `record()` now sends before every
    take. Next: an engine test that plays a 24-clip arrangement and replays the stress journey's edits while it plays
    (an added track, a take started and stopped, two undos), counting starvation per step, against main.
  - The Release build is back on the iPhone. Main's worktree (`77585328`, with the four-line test fix only) stays in
    the scratchpad for a bisect of the Play regression (`57050674` against `2c652172`).
- 2026-12-22, the stress journey's silent blocks found: they are **main's**, not this branch's.
  - The rounds' own step logs (`xcresulttool get test-results activities` on both `stress.xcresult`) show that the
    journey never opens the 24-track stress project on the iPhone: its card is not there within the 5 seconds the
    journey waits, and it falls back to the demo project (4 tracks, 31 s) in both builds. On the demo the take runs
    from +11.2 s to +15.3 s after Play on main and from +12.9 s to +17.1 s on the branch, and the health dump comes at
    +31.6 s on main and at +33.5 s on the branch: "+ Track" is a menu since feature 014 (FR-007), one more step.
  - The demo ends 31 s after Play, where the session's end watcher stops it the way `57050674` made it (main, "playback
    stops by itself at the end of the last clip"): `stopAtEnd()` sends Pause and then Seek to where the run began, at
    once. When both reach the callback in one block, `TransportRenderer::renderBlock` applies the seek first (its step
    2 asks the sources for the new position while the clock still plays) and the pause after it (step 3 starts the 5 ms
    release), so the release renders from the run's start, where every source is parked: one starved pop per clip
    there, 4 on the demo, and the release is silent instead of a fade. Main's dump came just before the end (4 clips
    active, 0 starved), the branch's just after it (0 active, 4 starved): the "difference" is when the dump was taken.
  - Held by an engine test against both engines (host build with CMake in the scratchpad, outside Gradle): a pause and a
    seek sent together after one second of four playing clips give `starvation` 4 and a release peak of 0.000 on the
    branch and on main `77585328` alike, every run. A real-time replay of the journey's edits on the demo (a callback
    thread at 256 frames) counts nothing until that stop. The test fails until the engine is fixed, so it is not in
    this branch; it is kept for a fix on main (`stress_edits_test.cpp` in the session scratchpad and in main's worktree).
  - The effects journey's 8 of 12-16 is the same stop twice: its health pass (`health-effects.xcresult` of round
    `20261216T095355Z`) plays the demo at +22.6 s and again at +67.8 s and writes the health at +124 s, after both runs
    reached the demo's end; 2 × 4 clips.
  - So the gate's `audio.starvation` finding of 12-16 is not this feature's regression. The fix belongs to main (the
    renderer should let a pause that comes with a seek fade out what played, and the seek take the clock after it),
    owner to decide where.
- 2026-12-22, T147 on the Pixel 6 Pro (now on the Mac's USB, Android 17, run conditions applied): the first
  `uv run tracepulse profile generate --device pixel6` failed (exit 3, committed profile files restored) in
  `BaselineProfileGenerator.journeys`: "the tempo pill reads 'null', not 160 BPM" (`TimelineJourney.setTempo`, the
  tempo step main added in `05bcf773`, which had never run on this phone: its last round is 013's of 12-02). The pill
  is the same code as main's (`TempoPill`/`RulerPill` untouched by this branch, no version changes), but on this phone
  the accessibility tree splits it: a `uiautomator dump` shows the node tagged `timeline.toolbar.tempo` with no
  description and no text, a child carrying "Tempo 124 beats per minute" and a separate unlabelled `Button` of the
  same bounds. Fix in the journeys' test code only: `Anchors.labelOf(tag)` reads a tagged node's description or text,
  or the first description under it; `TimelineJourney.setTempo` and `PadsJourney.barMillis` (which read
  `pads.toolbar.tempo` the same way and fell back to 124 BPM quietly) use it. For the owner, with T130's TalkBack pass:
  whether TalkBack reads the pill as one labelled button on Android 17 (the split tree suggests it may not; main's code).
- 2026-12-22, T147 continued: the second `profile generate --device pixel6` (with `Anchors.labelOf`) passed: exit 0,
  `:androidApp:generateBaselineProfile` BUILD SUCCESSFUL in 54 min 45 s, coverage test BUILD SUCCESSFUL; the Gradle
  output read by hand (`app/perf/data/profile-generate/20261222T083906Z_19021FDEE001AH/{generate,coverage}.log`): no
  line with "warn" in either. 45,557 rules in `baseline-prof.txt`, 30,847 in `startup-prof.txt`; covered app.start,
  app.activity, shell, timeline, tuner, metronome, projects, mixer, effects, pads, pads.field, pads.model, pads.sync,
  pads.pattern. Gradle rows 231-232 build the perf artifacts on them; `profile verify` on the perf APK: profile present
  (16,214 bytes), recognised (result 1), optimised (speed-profile).
- `profile compare --device pixel6 --no-build` with every journey (9 x 20 iterations) timed out in its first state
  (`none`, rc 124, the orchestrator's 90-minute window for one state): timeline 40 min (the 160 BPM step makes an
  iteration about 2 min), startup 1 min, effects at iteration 15 when the window closed; nothing was wrong, the scope
  was. 012 compared `mixer` alone and 013 `effects` alone (`data/comparisons/`), so 014's comparison is `--journeys
  pads`, run after the round, its iterations chosen from the round's Pads iteration time so a state fits 90 minutes.
- 2026-12-22, T168 on the Pixel 6 Pro: round `20261222T111252Z_014-drum-sequencer` (`--no-publish`, paused by the
  owner from 14:58 to 18:23 between mixer and effects, the round's process stopped with SIGSTOP in the cooldown and
  resumed after the run conditions were checked) failed in its eighth class: `PadsJourneyBenchmark#padsJourney`
  failed twice ("perf anchor 'pads.loop' not found at rest within 10000 ms"; attempt 1 after 15 good iterations,
  attempt 2 in its first), so the record holds no journey. Startup, tuner (attempt 2; attempt 1 "screen.tuner not
  found" at its start), metronome, timeline, recording, mixer and both effects phases had run all 20 iterations. Cause,
  from the phone's logcat (20:41:03): the journey tapped beat 0 in the beats menu (its own pop-up window), the entry
  left the tree within 150 ms, so `tapFor(.., gone = true)` returned, and the Back pressed at 03.844 reached the
  pop-up window, removed at 03.894, not the overflow sheet; `withControl` waited 2 s for the sheet without checking
  and the sheet hid `pads.loop`. "Could not detect idle state" in the log: the phone was busy, which widens the window.
  A walk by hand through the same steps closed the sheet every time. Fix in the journey only:
  `PadsJourney.closeOverflowSheet` presses Back while the sheet stands, at most three times, each followed by the 2 s
  wait, and fails loudly when it stays (Gradle row 233). The app is not at fault: the sheet closes on a Back that
  reaches it.
- 2026-12-22/23, after PR #60 merged (6fffe5fb), on the perf APK and the benchmarks APK of PR #60's head (Gradle row
  234; the build is recorded as `a2f1d13d2fb9 (dirty)`, the dirt being this file), run conditions applied before each
  step, `--no-publish`:
  - Pads-only round `20261222T195020Z_014-drum-sequencer` (`tracepulse run --device pixel6 --journeys pads`, 21:50 to
    23:20 by the Mac's clock): succeeded, `pads` and `pads-load` with 20 iterations each, thermal 30.5, battery 100.
    The Pads journey's fix of row 233 held: both phases ran through with no retry. One gate line above its limit:
    `app.size_bytes` +22.5 % (limit 2 %), 32,937,561 bytes against a median of about 26.9 MB over the five baseline
    rounds (012's three of 11-13, 013's two of 12-01/12-02), so about 6.0 MB more. The 32 bundled kit sounds
    (`composeResources/files/kits`) are 1.8 MB of it. The rest is not attributed here: main's Android changes since
    013's rounds (Crashlytics with Firebase, present in local builds through the git-ignored `google-services.json`;
    compileSdk 37.2, Compose 1.13 and Material 3, Oboe 1.11.2, Kotlin 2.5.0, Metro 1.6.1) were not measured apart, for
    the owner to decide whether the size limit's baseline moves. The other gate lines are inactive (fewer than 5 clean
    rounds for the new Pads metrics).
  - Pads-only profile comparison `20261222T212037Z_19021FDEE001AH` (`tracepulse profile compare --device pixel6
    --journeys pads --iterations 10`, 23:20 to 00:21, each state within the 90-minute window): exit 0, no metric
    confirmed (Mann-Whitney p < 0.01) in either direction. Frames p50 7.7 / 7.8 ms, p90 10.5 / 10.5 ms, p99 14.7 /
    14.5 ms (none / profile); journey 104.2 / 106.3 s; the largest unconfirmed moves are `pads.stepFrame` sum +22.6 %
    (71.6 / 87.8 ms over about 3,820 frames), `timeline.projectSave` sum -13.0 % and `pads.open` sum -10.9 %; memory
    at the end +11.4 %, peak -0.3 %. `startup.ttid_ms` is not measured in a Pads-only comparison. The same picture as
    the scoped comparisons of 010 (recording), 012 (mixer) and 013 (effects): on a journey the profile's gain is not
    visible in the frames; the confirmed gains of 008 (startup -15 to -18 %, tuner p99 -25 to -29 %) came from the cold
    paths. With the profile verified on the perf APK (row 232's note), T147 is done; the phone keeps the comparison's
    perf build (installed 2026-12-22 23:51), which serves as the app until the release build goes back on it.
  - The full round of T168 (about 7.5 hours) waits for the owner's word.
- 2026-12-24/25, T168's round on the Pixel 6 Pro at the owner's word ("Yes please"; every journey, `--no-publish`),
  on the same perf APK and benchmarks APK (Gradle row 234; `git diff a2f1d13d origin/main -- app` is empty, so main's
  app code is the one built), run conditions applied before each start. The SD card first had room made on it at the
  owner's word: the traces of the failed round `20261222T111252Z` and the `none/` state of the timed-out comparison
  `20261222T093519Z` deleted, their records and logs kept.
  - First start `20261224T144808Z_014-drum-sequencer` (16:48 by the Mac's clock) stopped at 21:29 with exit 1: the
    card under `data/rounds` unmounted during Pads' second phase (`os.makedirs` raised FileNotFoundError on the
    round's folder; the card reader showed its link off; the Mac had not slept). The nine classes it reached (startup,
    tuner, metronome, timeline, recording, mixer, both effects phases, Pads' first phase) had all passed on their
    first attempt. A stopped round records no journeys; its traces were deleted for room, its logs kept.
  - Second start `20261224T223031Z_014-drum-sequencer` (00:30 to 06:52, after the owner reseated the card; the Mac had
    restarted in between): succeeded, all twelve journeys with 20 iterations each, thermal 27.2, battery 100, network
    none. One retry: the effects journey's first attempt failed when the phone's shared storage answered ENOTCONN
    ("Transport endpoint is not connected") as the benchmark library wrote its shell script under
    `/storage/emulated/0/Android/media/audio.tembra.perf/`; the second attempt passed. Badge `noisy`: the recording
    journey's `memoryRssAnonLastKb` has a COV of 0.185 against the 0.15 allowance; its 20 values alternate between
    about 86 and 147 MB with no climb (where the GC stands at the end of a pass, not a leak). With the badge the round
    is not clean and does not join later gate baselines.
  - Frames, medians of p50 / p90 / p99 in ms: tuner 5.7 / 8.3 / 16.7, metronome 5.4 / 8.5 / 11.4, timeline 8.7 /
    12.3 / 21.3, recording 7.8 / 11.0 / 14.4, mixer 9.1 / 12.2 / 14.7, effects 7.6 / 10.7 / 14.6, effects-load 7.7 /
    11.9 / 14.3, pads 7.8 / 10.4 / 14.4, pads-load 6.7 / 9.0 / 12.9, windowing 7.0 / 9.6 / 16.1, stress 8.5 / 11.3 /
    14.3. Pads and pads-load agree with the Pads-only round of 12-22.
  - The gate: 15 of 360 lines above their limit (137 within, 208 inactive), against the five baseline rounds of
    11-13 to 12-02, all older than the journeys' and main's changes of 12-03 to 12-22:
    - Timeline, 11 lines: journey +172 % (34.0 to 92.6 s), `engine.prime` count 2 to 78 and sum about 1.0 to
      3,438 ms, `transport.play` count 1 to 2, `transport.seek` count 3 to 5, `timeline.playheadFrame` count +41 % and
      sum +36 %, frames p99 14.6 to 21.3 ms. Main's `05bcf773` (12-04) added step 8e to the journey: the tempo to 160
      BPM and back with 72 stepper taps, a skip to the start on each side, four bars played at 160. The extra primes
      (76 for 72 taps and the play, about 44 ms each) fit main's tempo change while stopped, which seeks and re-primes
      (the comparison of 12-21 above). The journey is not the one the baseline measured, as on the iPhone on 12-16.
    - `transport.play`: per play about 3.5 ms in the timeline (two plays) and 5.9 ms in stress (one), against
      2.7–3.6 ms. The slower Play is main's (the comparison of 12-21), smaller here than on the iPhone.
    - Not attributed: `recording/timeline.takeFrame` sum 77 to 127 ms over the same 674 frames (012's rounds gave
      107 and 111, 013's 76 and 77); `stress/timeline.mixerFrame` sum 137 ms against a baseline median of 105 (95–131
      over the five); tuner journey 1.61 to 1.98 s and `tuner.frame` count 37 to 60, with the tuner journey unchanged
      and the tuner screen changed on main (`e5b92858`, `5c139063`, 12-04/05: animated string cards and switches).
    - `app.size_bytes` +22 %, as in the Pads-only round.
  - Audio health: xruns, starvation and dropped meter frames are 0 in every journey but effects, which has 2 xruns
    in one pass (the 12th), 4 starvations in each of the 5th and 6th, and `meter_frames_dropped` rising from 40 to
    1,128 over passes 9 to 20 (the counter carries across passes; 013's round of 12-01 rose the same way from pass
    17). 013's effects rounds had no xrun and no starvation. Whether these starvations are the pause-and-seek
    starvation above is not checked.
  - The phone afterwards: no touch held, no trace processor left, battery 100, 32.1 °C; the perf build stays on it.
    On 12-25, at the owner's word ("Synchronize reports publish them"), this record and the Pads-only round
    `20261222T195020Z` were published (perf-history `a35321e9..d980e55b`, after the six iPhone group rounds of
    12-16), `tracepulse sync` and `report` ran, and the Pages report was deployed (`perf-report.yml`, green).
    T168's rounds are done on both reference devices; it stays open for the tasks before it.
- 2026-12-25, the drum sequencer hidden from release builds at the owner's word ("hide drum sequencer in the app from
  the UI, I need more testing manually"; branch `014-hide-drum-sequencer`). Debug and measurement builds keep it, so
  the UI tests, the perf journeys and the baseline profile go on through Pads; a release build (the Play track's)
  shows five navigation items. `DrumSequencerInRelease` in `pads/DrumSequencerShown.kt` brings it back. Hidden, no
  route reaches Pads: Ctrl/⌘+4, "+ Track" (adds an audio track at once), the drum header's button (its place
  stays), the track and mixer strip menus, the pattern clip's menu, double tap, Enter and assistive action, the
  overflow's "Edit pattern", the track settings' kit row (it still names the kit), the shortcut sheet, Android's
  Meta+/ list and the iPad's menu bar. Drum tracks and pattern clips already in a project still play, move, change
  length, duplicate and delete. At the owner's word the hidden build was not installed on any device; the phones
  keep the builds they have.

## The remaining device tests on the merged main (2026-12-30)

Started on main 2a3ca989 (PR #70 merged). Another session fast-forwarded this checkout to d30b5fc6 (PR #69: the root README
and `docs/screenshots` only; `git diff 2a3ca989 d30b5fc6 -- app` is empty) at 12:03, so everything below is the app code of
2a3ca989. One device at a time until 19:05, then up to four targets at once at the owner's word (each section names what ran beside it);
`tools/apply-device-run-conditions.sh` before each lane, capture or round; Gradle through
`gradle-run`, workflow `d6e5516fbd4757149298be03856dc7e0`. The app-module lanes ran with
`-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true`, so AGP did not uninstall the app and its projects.
No box of `tasks.md` was ticked.

### Pixel 6 Pro (`19021FDEE001AH`, Android 17, 1440 x 3120 at 560 dpi): the device lane (T044, T059, T071, T095, T104, T113, T120, T148)

| Log | Question | Answer |
|---|---|---|
| 0001 | Is every shared module's device lane green on the Pixel 6 Pro at main 2a3ca989, with no Gradle or compiler warning? | no: `:shared:ui` 2 failures; core, engine and data green; no warning in the wrapper's summary (42 min 30 s) |
| 0002 | Do the two `:shared:ui` failures repeat when only those classes run? | yes, both, the same messages |
| 0003 | Is the app module's device lane green on the Pixel 6 Pro, MemoryLeakTest included? | no: 1 failure; `MemoryLeakTest` 5 of 5 passed; no warning in the summary |
| 0004 | Does the `KeyboardShortcutsHelperTest` failure repeat when only that class runs? | yes, the same message |

Counts (tests / failures / skipped): core 867 / 0 / 0, engine 159 / 0 / 0, data 219 / 0 / 0, UI 2 541 / 2 / 6, the app
57 / 1 / 15. The six UI skips are `TooltipCoverageTest`'s desktop-window cases; the app's 15 are, by their names, desktop-window
cases too.

The failing tests, verbatim (each failed in the full lane and again alone):

- `audio.tembra.ui.pads.PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dpAndNothingOverlapsLeavesTheScreenOrScrollsSideways`:
  `pads.sound.menu.kick is 61 x 63 px, under 44 dp, in 4 beats of 4 steps at 1012.0.dp × 700.0.dp`. The test stops at the
  first size that fails, so the sizes and signatures after it are not checked on this phone.
- `audio.tembra.ui.navigation.ShellPadsTest.backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere`: `the gestures
  changed neither scroll nor zoom: DpRect(left=30.0.dp, top=524.0.dp, right=330.0.dp, bottom=548.0.dp)`. It stops at its own
  setup check, before Pads is opened, so it says nothing about the scroll and zoom on return. Its pinch and swipe use pixel
  offsets; that they are too small at 560 dpi is a guess, not checked.
- `audio.tembra.android.KeyboardShortcutsHelperTest.theSystemListHasOneGroupPerScopeWithEveryChord`: `Everywhere
  expected:<9> but was:<8>`. The test counts `ShortcutCatalogue.all`; dff1c059 (12-27) hid Profile's shortcut from the list and
  did not change this test.

### Pixel 6 Pro: the pads journey, the load project and the kits (T143, T160's kit-load cases)

- **The `pads` round** `20261230T105205Z_014-pads-check` (label `014-pads-check`, `--no-publish`, measurement build of `d30b5fc6`, 20
  iterations of each phase): succeeded, no quality badge, battery 100, 28.2 °C. Every section the task asks for is in the trace.
  `pads`: `pads.open`, `stepToggle`, `stepPaint`, `stepFrame`, `kitChange`, `timeline.patternClipDraw`, `engine.padToSound`,
  `engine.editToSound`; `pads-load`: `stepPaint` and `stepFrame`. `pads.formChange` is 0, as expected on a phone that is not turned.
  Late hits, inexact passages, xruns, starvation, callbacks over budget, overload notices and dropped meter frames are 0 in all 40
  iterations. The master clipped 247 to 322 times per iteration in `pads` (the demo's own tracks plus the drums) and never in
  `pads-load`. The one gate above its limit is `app.size_bytes` +47 % (see `evidence/size-and-startup.md`). The record is local, not
  published.
- **Two minutes of the load project** (quickstart §13 step 2; measurement build, Pads open, a stroke over a row of four steps about every
  1.8 s, 68 strokes, sent with `adb shell input swipe`): xruns 0, late hits 0, inexact passages 0, starvation 0, over budget 0,
  no overload notice, 64 drum voices, longest callback 1 519 µs. Read from the app's counters in a Perfetto trace, which
  carry the health file's values: the measurement build is not debuggable, so the file itself cannot be pulled. That there is no
  audible break was not checked (muted).
- **The kits' load**: three cases, 10 to 12 ms; `evidence/kit-load.md`.
- The step on the Redmi Note 5: see that phone's section below.

### Pixel 6 Pro: the forms (T081) and the captures (T157)

Quickstart §7 through adb on the measurement build; the overflow, sizes and forms are read from the accessibility tree.

| Check | Result |
|---|---|
| Upright at 411 dp (the phone's own) and at 360 dp (`wm density 640`, reset afterwards): eight pads, overview, 16 steps, controls and transport bar together, nothing past the screen's sides | seen at both widths; at 360 dp every pad and step is at least 44 dp |
| Sideways in 4/4 | steps in rows of eight, the overview gone |
| Sideways in 2/4 | still the focus form |
| Turned four times while the pattern played (snare selected, Level mode) | it played on: xruns, late hits, inexact passages and starvation 0; the sound and the mode as they were |
| Largest font (`font_scale 2.0`) | nothing off the screen, but four of the eight pad names end in an ellipsis (Closed Hat, Open Hat, Low Tom, High Tom). Whether that counts as "clipped" is the owner's call |

Seen besides, not judged: sideways, the step rows run on under the transport bar and need a vertical scroll. In 4/4 the first row of
steps is whole and the second is cut; with two bars only the top of the first row shows (`padsFocusLandscape`).

Captures: `android/pixel6pro/`, 11 states of `ScreenshotMatrix` with the demo-mode status bar; the notification, bell and
do-not-disturb icons painted out. The dot at the right edge is the measurement build's "write engine health" control. `padsGrid`,
`padsFocusTablet` and `timelineDrumExpanded` need a wider window. The first run failed after three states (`perf anchor 'pads.steps' not
found at rest within 10000 ms`, right after a beat was picked from the "Beats" sheet); the same command passed at once when repeated.
Holding the captures against the design reference is left to the owner, and `docs/screenshots` was renewed by PR #69.

### Pixel 7 Pro (`33241FDH3000NZ`, Android 17): the device lane (T149)

Main `d30b5fc6`, 2026-12-30 from 19:17, through `gradle-run` (same workflow), run conditions applied; for its first minutes a measurement round ran
on the Pixel 6 Pro, and later the lanes of the Pixel Tablet, the OPPO and the Redmi beside it. **Not green: 3 failures, each repeated alone.**

| Log | Question | Answer |
|---|---|---|
| 0010 | Is every shared module's device lane green on the Pixel 7 Pro at main d30b5fc6, with no Gradle or compiler warning? | no: `:shared:ui` 2 failures; no warning in the summary (44 min 49 s) |
| 0011 | Is the app module's device lane green on the Pixel 7 Pro, MemoryLeakTest included? | no: 1 failure; `MemoryLeakTest` 5 of 5 passed |
| 0012 | Do the two `MetronomeScreenTest` failures repeat when only that class runs? | yes, both |
| 0013 | Does the `KeyboardShortcutsHelperTest` failure repeat when only that class runs? | yes |

Counts (tests / failures / skipped): core 867 / 0 / 0, engine 159 / 0 / 1, data 219 / 0 / 0, UI 2 541 / 2 / 6, the app 57 / 1 / 15.

- `audio.tembra.ui.metronome.MetronomeScreenTest.thePhoneFormFitsWithoutScrollingFromThePocketLine`: `Phone 360.0.dp × 618.0.dp, 4/4: the
  column scrolls expected:<0.0> but was:<2.0>`
- `audio.tembra.ui.metronome.MetronomeScreenTest.theStackedFormFitsWithoutScrollingFromThePocketLine`: `Stacked 504.0.dp × 618.0.dp, 4/4: the
  column scrolls expected:<0.0> but was:<2.0>`. Both belong to the metronome, not to this feature; each stops at its first bad size.
- `audio.tembra.android.KeyboardShortcutsHelperTest.theSystemListHasOneGroupPerScopeWithEveryChord`: as on the Pixel 6 Pro.
- Skipped besides the usual 6 and 15: `NativeAudioEngineEffectsTest.theMonitoredInputComesBackAsEchoesThroughTheArmedTracksDelay` ("the input
  fell to digital silence before the delay could hear it"), so the monitored echo is not checked on this phone.
- `PadsSizeMatrixTest` and `ShellPadsTest`, which failed on the Pixel 6 Pro, pass here.

### iPhone 18 Pro simulator (iOS 27.0): the recording and stress journeys (T070's simulator half)

Round `20261230T175815Z_014-add-track-menu` (`--simulators --journeys recording,stress --no-publish`, a `Perf` build of `d30b5fc6`, the only
simulator booted): succeeded, **both journeys reached their last step** through the "+ Track" menu.

- 3 iterations instead of 20 (`TEST_RUNNER_TEMBRA_PERF_ITERATIONS=3`): this step checks the way through, not the figures. XCTest kept 1 of
  the recording journey's 3 (it drops iterations whose signpost set differs) and all 3 of the stress journey's.
- Sections recorded in every kept iteration: `recording`: `timeline.playheadFrame`, `timeline.projectSave`, `timeline.takeFrame`,
  `timeline.waveform`, `transport.recordStop`; `stress`: `metronome.load`, `timeline.mixerFrame`, `timeline.playheadFrame`, `timeline.scroll`,
  `tuner.frame`, `tuner.load`, `tuner.modeSwitch`.
- `stress`: xruns, late hits, inexact passages, starvation and callbacks over budget 0; input overruns 3 (median).
- A first round with 20 iterations stopped after the recording journey, which had passed, because the volume that holds the perf data was full. Lanes on
  four Android devices ran beside this round.

### OPPO CPH2239 (`O7PBYLZP4HMBW8S4`, ColorOS, API 30, 360 x 800 dp): the device lane (T151)

2026-12-30, 19:37 to 20:16. **Not run through Gradle:** a lane held the checkout, so the test APKs that `gradle-run` had built
(app code of `d30b5fc6`) were installed and run with `am instrument`, the same tests and the same counts; this run therefore says nothing about
warnings. The lanes of the Pixel 7 Pro, the Pixel Tablet and the Redmi and the simulator round ran beside it.

**Not green: 8 failures.** Counts (tests / failures / skipped): core 867 / 0 / 0, engine 159 / 1 / 1, data 219 / 0 / 0, UI 2 541 / 5 / 8, the app
57 / 2 / 15. The UI and app failures repeated when only their classes ran.

- `audio.tembra.engine.MetronomeTimingEndToEndTest.ticksAreFiveHundredMillisecondsApartAndTheFirstArrivesQuickly`: `start latency
  157.033692 ms`; for its repeat see below.
- `audio.tembra.ui.metronome.MetronomePhoneLayoutTest`, three tests: `thePhoneSettingsAndTheTransportKeepThePageMargin` (`the settings' left
  inset: expected 16.0.dp, was 1.0.dp`), `theStackedDialCardKeepsThePageMargin` (`the dial card's left inset: expected 16.0.dp, was 1.0.dp`),
  `thePhoneDialCardSpansTheWholeWidth` (`the dial card's left edge: expected 0.0.dp, was -15.0.dp`). The test's box is 390 dp wide and this
  phone 360 dp: the 15 dp are half the difference, so this is the test on a narrow phone, not the app.
- `audio.tembra.ui.pads.PadsSizeMatrixTest.whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp`: `the window does not hold the box at 390 dpi
  expected:<2.4375> but was:<2.1423612>`: the test's own setup, the phone is too small for it.
- `audio.tembra.ui.pads.PadsSizeMatrixTest.everyStepPadAndControlIsAtLeast44dpAndNothingOverlapsLeavesTheScreenOrScrollsSideways`:
  `pads.sound.menu.kick is 34 x 36 px, under 44 dp, in 3 beats of 4 steps at 890.0.dp × 1000.0.dp`. The box is scaled down to the phone's window: at
  720 px for 890 dp, 44 dp are 35.6 px, and the test allows one pixel less. The Pixel 6 Pro's failure (61 px where 44 dp are 62.6 px) misses by
  the same 1.6 px. Rounding at a scaled density is likely, not proved; the button at a real tablet's density is not covered by either.
- `audio.tembra.android.KeyboardShortcutsHelperTest.theSystemListHasOneGroupPerScopeWithEveryChord`: as on the other phones.
- `audio.tembra.android.MemoryLeakTest.aStoppedPlaybackServiceIsCollected`: one leak, `PlaybackForegroundService` (95 bytes) held by the
  static field `android.content.res.ResourcesImpl.mAppContext` through `ContextImpl.mOuterContext`. The holder is the phone's framework, and the test passes
  on both Pixel phones: probably ColorOS's own. The other four leak tests pass.

What ColorOS refuses: the brightness settings over adb (the phone was not dimmed, by agreement). Skipped: the performance-hint session
("this system offers no hint sessions"), six `TooltipCoverageTest` cases (window too small), two trackpad gestures (Android 14 and later) and the
app's 15 free-form window tests.

The timing test's repeat on the OPPO: passed 3 of 3 when only its class ran (the Pixel Tablet's lane still running on its own).

### Redmi Note 5 (`e9446ac2`, MIUI, API 28): the device lane and the load project (T152, T143's step on this phone)

2026-12-30, 19:56 to 20:24, run like the OPPO's lane with the built test APKs and `am instrument`, not through Gradle, beside the other phones' lanes.

**Not green: 2 failures.** Counts (tests / failures / skipped): core 867 / 0 / 0, engine 159 / 0 / 2, data 219 / 0 / 0, UI 2 541 / 1 / 8, the
app 57 / 1 / 15; `MemoryLeakTest` 5 of 5 passed.

- `audio.tembra.ui.timeline.PlayheadOverlayTest.acrossAWrapOfTheRepeatTheLineGoesBackToTheSpansStart`: `runTest did not complete within
  the testTimeout of 1m`, again when only its class ran. No wrong position was reported. The test reads pictures of the screen for every frame of half
  a beat; that this phone is too slow for its minute is likely, not checked. So the playhead at the repeat's wrap is not verified here.
- `audio.tembra.android.KeyboardShortcutsHelperTest.theSystemListHasOneGroupPerScopeWithEveryChord`: as on the other phones.
- Skipped: the monitored echo ("the input is digital silence on this device"), the performance-hint session, six `TooltipCoverageTest` cases, two
  trackpad gestures (Android 14 and later) and the app's 15 free-form window tests.

**The load project** (quickstart §13 step 2; measurement build of `d30b5fc6`, Pads open, Loop on, 65 strokes over a row of four steps in 122 s,
sent with `adb shell input swipe`): the overload notice came **once** in the 55 pictures taken (one about every 2 s), on Pads, in the last quarter of the
two minutes: "This device can't keep up with all the drums and effects. Mute a track or turn some effects off to stop the crackling." It was gone in the
next picture. The transport kept playing and later strokes were drawn, so the app stayed usable. The health counters could not be read on
this phone, and whether it crackled was not checked (muted).

### The builds, and the measurements kept elsewhere (T159, T161)

| Log | Question | Answer |
|---|---|---|
| 0005 | The measurement and benchmark APKs of `d30b5fc6` | built |
| 0006 | The release APK of `d30b5fc6` | built; its Crashlytics upload tasks ran too (`google-services.json` is on this Mac), so a mapping file and native symbols were very likely sent to the project's Firebase |
| 0007, 0008 | The release APK of `164227b0` without the upload tasks (dry run, then the build) | built, nothing uploaded |
| 0009 | The measurement and benchmark APKs of `164227b0` | built |

- **T161** (size, startup, memory against main before this feature): `evidence/size-and-startup.md`. The kits add 1.81 MB; startup, memory and
  frame times unchanged on the Pixel 6 Pro; no iPhone was measured for startup and memory.
- **T159, the measured part**: `evidence/repeat.md` (about 515 passes on the Pixel 6 Pro, about 511 on the iPhone 14, inexact passages 0 on
  both) and `evidence/head-build.md` (Pixel 6 Pro; the scripted distances, seek and tempo timings have no log line in the code to read, and the
  iPhone 14's timings were not taken).
- The iPhone 14 now carries a `Perf` build of `d30b5fc6` in place of the build it had. Its demo project was saved in format 3 by a build of the
  015-automation branch; this build lists it as unavailable, and the file was not changed.

### Pixel Tablet (`3621105H803UFX`, 1280 x 800 dp): the device lane, the form checks and the captures (T150, T081's part, T157)

2026-12-30. The lane ran like the OPPO's, with the built test APKs and `am instrument`, not through Gradle: sideways 19:37 to 20:25, upright 20:25 to
20:54, beside the other phones' lanes. **Not green either way.** Counts (tests / failures / skipped):

| | core | engine | data | UI | app |
|---|---|---|---|---|---|
| Sideways | 867 / 0 / 0 | 159 / 0 / 0 | 219 / 0 / 0 | 2 541 / 1 / 0 | 57 / 3 / 0 |
| Upright | 867 / 0 / 0 | 159 / 0 / 0 | 219 / 0 / 0 | 2 541 / 0 / 8 | 57 / 2 / 0 |

`MemoryLeakTest` passed 5 of 5 both ways. The failures:

- `audio.tembra.ui.designsystem.TooltipCoverageTest.tuner` (sideways): `Tuner: controls without a tooltip: [Guitar, Cello]`, again alone in a full-screen
  window. The case needs a window of 1200 x 780 dp, so of today's Android devices only this one runs it. The tuner's, not this feature's.
- `audio.tembra.android.WindowResizeAudioTest.aPlayingProjectKeepsGoingThroughFiftyWindowChanges` (both ways): `the transport stopped at change 31`, then
  32, and alone 29 and 30. In the last run the failure came 34 s after the audio stream started, and the demo is 31 s long; the test assumes its fifty
  changes take less. Likely the end of the project and not an interruption; not proved.
- `audio.tembra.android.desktop.WindowFocusReturnTest.theFocusedHeaderKeepsFocusAndThePlayheadKeepsGoing` (sideways; passed upright): the transport did
  not play in the lane; alone, 4 of 4 failed with `no control tagged transport.play appeared`. The test asks for a window of 1200 x 800 dp, the
  whole height of this display, so the transport bar likely lies under the taskbar. Not proved.
- `audio.tembra.android.KeyboardShortcutsHelperTest.theSystemListHasOneGroupPerScopeWithEveryChord` (both ways): as on the phones.

**The forms** (quickstart §7 step 3; measurement build of `d30b5fc6`, app full screen, the four-track load project):

- Sideways the grid form with all eight rows, upright the focus form with larger pads.
- Rotated twice while the pattern played: Snare, Level and bar 4 stayed chosen, the transport kept playing, and over the 25 s of the trace xruns,
  starvation, late hits, inexact passages and callbacks over budget were all 0 (longest callback 857 µs). Not listened to.
- The largest font (captures only): upright the pad names are whole; sideways "Closed Hat", "Open Hat", "Low Tom" and "High Tom" are cut with an ellipsis.

**The captures**: 17 files in `android/pixel-tablet/` (9 sideways, 8 with `upright` in the name), the notification and do-not-disturb icons painted out. A first
run was thrown away: the app had opened in a small desktop window. Holding them against the design reference is left to the owner.

### Skipped in this pass

- Left alone at the owner's word: T156, T158, T160's recorded taps, T166, T167, T169.
- Everything that needs listening, a recording, a screen reader or judgement, among it T159's check of the repeat for dips, the OPPO's dimming by hand
  and T157's comparison with the design reference.
- T081's and T157's iOS simulators and `Tembra_Desktop_API37`: not run again; their earlier captures and results stand above.
- T161's startup and memory on an iPhone, and the head-build timings on the iPhone 14.
- The Pixel Tablet's, OPPO's and Redmi's lanes ran outside Gradle, so they say nothing about warnings.

### Three faults in the app found by the device tests, fixed (2026-12-31)

Branch `fix/pinch-and-metronome-fit` from main `6f753268`. Each has a new test that failed on the Pixel 7 Pro before its fix.

- **A pinch on the timeline with the first finger on the empty lane and the second on a clip did nothing.** `viewportGestures` gave the gesture up at
  any consumed change, the second finger's coming down among them. A finger coming down no longer counts; a consumed move still does, so a clip's lift keeps its
  gesture. Test: `TrackLaneGestureTest.aPinchAcrossAClipsEdgeZoomsWhicheverFingerLandsFirst`.
- **The metronome's accent cells wrapped onto a second row at some densities** (3/4 on the Pixel 7 Pro set to 450 dpi). The cells shared the row's whole
  pixels and the `FlowRow` found no room for the last one; they now stand in plain rows. In the app at 450 dpi 3/4 and 7/8 each keep one row.
  Test: `AccentCellsTest.theCellsKeepOneRowAtEveryDensityWhereEachHas44dp`.
- **The metronome scrolled by 2 px at its Pocket line.** The parts round up to pixels: at 420 dpi they need more than 618 dp, and at 260 dpi, the worst of the 18
  densities measured, 620.3 dp. `MetronomeLayout.PocketBelow` is 621 dp, was 618. Test:
  `MetronomeScreenTest.atThePocketLineTheColumnFitsAtEveryStandardDensity`.

| Target | Metronome package (246 tests) | Timeline package (388 tests) |
|---|---|---|
| Pixel 7 Pro | 246 passed, `MetronomeScreenTest` among them | 388 passed |
| Pixel 6 Pro | 246 passed | 388 passed upright; 7 failed in a run with the phone lying sideways, a window too low for those tests |
| Pixel Tablet | 246 passed | 388 passed |
| Redmi Note 5 | 246 passed | not run |
| OPPO | 243 passed; `MetronomePhoneLayoutTest` x3 failed on its own setup, fixed on `fix/device-lane-tests` | not run |

The iOS simulator passed both packages (632 tests). The devices' timeline runs came before the line went from 619 to 621 dp, which touches the metronome only. The
Pads menu button is left as it is. No full lane was run.

### Two of the failures fixed afterwards (2026-12-30)

- `KeyboardShortcutsHelperTest`: it expected every entry of the catalogue, "Open Profile" too, which every build hides since `dff1c059`; it now
  expects `ShortcutCatalogue.shown`. Test only.
- `TooltipCoverageTest.tuner`: the instrument buttons have been icons again since `c9580e9d` and showed no name; hover and keyboard focus now show "Guitar" and
  "Cello" (`TembraTooltipOverlay` in `TunerSelectorControls.kt`).
- Gradle, workflow `f58adcc12eeda7155b8175128306af2b`, log 0001: "Do the debug app and the :androidApp and :shared:ui device test APKs build with both fixes
  and no warning?" Yes.
- Run with `am instrument`: the shortcuts test passed on the Pixel Tablet and the Pixel 7 Pro, `TooltipCoverageTest` 6 of 6 on the Pixel Tablet (sideways,
  full screen), the tuner's 250 UI tests on the Pixel 7 Pro. Not run on the other phones or on iOS.

### The tests' own failures fixed, and what turned out to be the app's (2026-12-31)

Branch `fix/device-lane-tests` from main `6f753268`; tests only, no app code changed. Causes were measured first, with temporary log lines that
are gone again. Run conditions applied before the runs; test APKs built through `gradle-run`, the device runs with `am instrument`.

| Test | Cause, as measured | Fix |
|---|---|---|
| `PadsSizeMatrixTest.everyStepPad…` | The test's scaled density. The sound column (228 dp), the pad (96) and M and S (44 each) round on their own and the menu gets the rest: 61 px at 1.4229, 34 px at 0.809, the two recorded figures. | A lowered density goes on down to a quarter (`PadsHost`, `wholeTargets`), where those sizes are whole pixels; the tolerance stays 1 px |
| `PadsSizeMatrixTest.whereAGapIsHalfAPixel…` | 819 px at 390 dpi do not fit a 720 px wide phone | Runs at 310 dpi (651 px, the same 1.25 px loss) everywhere, and at 390 dpi too where it fits. With the old fault put back in `FocusForm` it fails on the OPPO (pad 84 px high), as it should |
| `ShellPadsTest.backOnPads…` | Not the touch slop. At 560 dpi the first finger landed on the empty lane and the second on the clip, and that pinch does nothing (app finding 1) | Both fingers land on the clip, in dp from its edge |
| `MetronomePhoneLayoutTest`, 3 tests | A 390 dp host is centred in a 360 dp window, 15 dp of it outside | Bounds are read within the host |
| `WindowResizeAudioTest` | The demo's end: the playhead kept time with the clock to 29.96 s and stopped at 31 s, after 32 changes of about 0.9 s | The fifty changes run in passes, each played from the start and left after 20 s |
| `WindowFocusReturnTest` | The window ended at y = 1672 on a display 1600 px high whose taskbar starts at 1488: the transport bar was off the screen | `DesktopWindow.resizeTaskDpOnScreen` keeps the window above the taskbar |
| `PlayheadOverlayTest` (repeat's wrap) | The test copied the whole picture once per column: 4 s a frame on the Redmi, the picture itself 0.08 s | One copy per picture |

Results, whole classes (`PadsSizeMatrixTest`, `ShellPadsTest`, `MetronomePhoneLayoutTest`, `PlayheadOverlayTest`, 19 tests):

| Target | Result |
|---|---|
| Pixel 6 Pro, Pixel 7 Pro, OPPO, Redmi Note 5 | 19 of 19 on each |
| iOS simulator | 19 of 19 |
| Pixel Tablet, `WindowResizeAudioTest` and `WindowFocusReturnTest` (3 tests) | 3 of 3 sideways, twice, and 3 of 3 upright |

The four UI classes were not rerun on the Pixel Tablet, and no full lane was run.

**The app's, not changed; each waits for the owner's word:**

1. **A pinch on the timeline does nothing when the first finger is on the empty lane and the second on a clip.** Pixel 6 Pro and Pixel 7 Pro, 1 of 1 each: the
   overview's window stays 300 dp wide; both fingers on the clip, or the clip first, zoom it to 113 dp. `viewportGestures` gives a gesture up when any
   change is consumed before the slop; that the clip's tap handling consumes the second finger's down is read from the code, not traced.
2. **The metronome's accent cells wrap into two rows at some densities.** Seen in the app on the Pixel 7 Pro set to 450 dpi: 3/4 puts its third cell on a second
   row and the dial shrinks; 4/4 stays in one row there, and 3/4 does at the phone's own 420 dpi. In a 360 dp wide test box 4/4 wraps at 250, 290, 370,
   410, 450, 530, 570 and 610 dpi. `AccentCells` counts the 4 dp gap rounded to whole pixels (11 of 11.25) and gives the cells all the rest; the row
   apparently counts the gap larger.
3. **`MetronomeScreenTest`'s 2 px scroll** (`thePhoneFormFits…`, `theStackedFormFits…`; still failing on the Pixel 7 Pro): at 420 dpi and exactly 618 dp of
   height the column is 2 px too tall, on the Pixel 6 Pro set to that density too; at 619 dp it fits. The form needs 617.3 dp by
   `MetronomeLayout.PocketBelow`'s own count, and its parts round up. Raising the line to 619 dp would end it.
4. **The Pads menu button** is at most 0.75 px short of 44 dp at the standard densities (43.7 dp at 450 dpi, 43.8 at 420) and 1.5 px at a few odd ones (391,
   431 dpi). Worked out from the layout's sums, not measured on a device.

### The full device lane on main (2027-01-01)

Main `f8c62286`, built from a clean checkout of it, so the uncommitted instrument icons in the working copy were not in it and are not tested. No code was changed.
Quickstart §3's run conditions were applied to every device first; the devices ran side by side. Passed / failed / skipped:

| Target | core | engine | data | UI | app, with `MemoryLeakTest` |
|---|---|---|---|---|---|
| Pixel 6 Pro | 867/0/0 | 158/**1**/0 | 219/0/0 | 2538/0/6 | 42/0/15 |
| Pixel 7 Pro | 867/0/0 | 158/0/1 | 219/0/0 | 2538/0/6 | 42/0/15 |
| Pixel Tablet, sideways | 867/0/0 | 159/0/0 | 219/0/0 | 2544/0/0 full screen | 57/0/0 |
| Pixel Tablet, upright | 867/0/0 | 159/0/0 | 219/0/0 | 2538/0/6 full screen | 57/0/0 |
| OPPO CPH2239 | 867/0/0 | 157/**1**/1 | 219/0/0 | 2536/0/8 | 41/**1**/15, second run |
| Redmi Note 5 | 867/0/0 | 157/0/2 | 219/0/0 | 2536/0/8 | 42/0/15 |
| iPhone 18 Pro simulator, `checkIos` | 867/0/0 | 159/0/0 | 219/0/0 | 2551/0/0 | none |

**Failures on the devices:**

- Pixel 6 Pro, `TransportTimingEndToEndTest.audibleSecondsFollowWallTimeWithoutStarvation`: `fifo starvation during playback (6 after settling, rose at [] s)
  expected:<0> but was:<6>`. Alone it passed 3 of 3. The cause was not looked for.
- OPPO, `MetronomeTimingEndToEndTest.ticksAreFiveHundredMillisecondsApartAndTheFirstArrivesQuickly`: `start latency 160.470154 ms`. Alone it passed 3 of 3. It
  failed on 2026-12-30 too.
- OPPO, `MemoryLeakTest.aStoppedPlaybackServiceIsCollected`: `leakcanary.NoLeakAssertionFailedError: Application memory leaks were detected:` the static
  `ResourcesImpl.mAppContext` → `ContextImpl.mOuterContext` → `PlaybackForegroundService`. The same leak as on 2026-12-30, held by ColorOS's framework; the
  other devices pass.
- OPPO, first app run only: `MemoryLeakTest.padsOpenedAndLeftIsCollected` (`no control tagged nav.item.pads appeared`) and
  `aRecreatedAndClosedMainWindowIsCollected` (`no control tagged nav.item.tuner appeared`). ColorOS's "Use USB to" panel had opened over the app when the phone
  reconnected. With the panel closed both passed in the second run, the one in the table.

**The Pixel Tablet's UI tests ran twice.** The tablet was in its desktop mode, so the first run opened in a floating window: upright (576 × 921 dp) 2536/0/8,
sideways (921 × 576 dp) 2526/10/8. Run again full screen, all ten passed; the table has those runs. The ten, in the 1843 × 1056 px window:

| Test | Message |
|---|---|
| `SecondaryClickTest.bothTrackHeaderFormsOpenTheTrackMenuAtThePointerAndDoNotSelect` | `the menu (Offset(418.0, 323.0) – Offset(738.0, 931.0) px) is not at the pointer Offset(418.0, 627.0) px` |
| `SecondaryClickTest.aProjectCardOpensItsMenuAtThePointerAndDoesNotOpenTheProject` | `the menu (Offset(478.0, 511.0) – Offset(798.0, 1023.0) px) is not at the pointer Offset(478.0, 767.0) px` |
| `MixerStripTest.aSecondaryClickOpensTheTrackMenuAtThePointer` | `the menu (Offset(418.0, 267.0) – Offset(738.0, 875.0) px) is not at the pointer Offset(418.0, 567.0) px` |
| `TembraMenuAtPointerTest.aCornerOfTheListIsAtThePointerWhicheverWayItOpens` | `a list (Rect.fromLTRB(398.0, 307.0, 718.0, 819.0)) has not room on both sides of a pointer in Rect.fromLTRB(358.0, 267.0, 2201.0, 1131.0): the window is too small for this case` |
| `EffectsNarrowWindowTest.aSecondaryClickOpensTheCardsMenuWithACornerAtThePointerInsideTheWindow` | `Cannot start a mouse gesture outside the Compose root bounds, mouse position is Offset(216.0, 1112.0) and bounds are Rect.fromLTRB(0.0, 0.0, 1843.0, 1056.0)` |
| `EffectsLargeFontTest.at360DpEveryOpenCardItsHeaderAndTheTransportBarAreWhole` | `Assert failed: The component with TestTag = 'effects.knob.0.drive' is not displayed!` |
| `EffectsLargeFontTest.atTheLargestFontEveryOpenCardItsHeaderAndTheTransportBarAreWhole` | `Assert failed: The component with TestTag = 'effects.chip.0.tube' is not displayed!` |
| `MetronomeSettingsSheetTest.theSheetOpensFullyExpanded` | `the style pill DpRect(left=661.0.dp, top=496.0.dp, right=765.0.dp, bottom=540.0.dp) is cut off by the window (bottom 528.0)` |
| `TrackSettingsInlineRowTest.theChevronOpensTheInlineRowUnderTheHeaderAndAnotherTrackReplacesIt` | `expected:<[expand(t1), expand(t2), expand(null)]> but was:<[expand(t1), expand(t2)]>` |
| `TunerScreenLayoutTest.reduceMotionStillMovesNeedle` | `needle did not move under reduce motion: Color(0.1254902, 0.10980392, 0.17254902, 1.0, sRGB IEC61966-2.1) -> Color(0.1254902, 0.10980392, 0.17254902, 1.0, sRGB IEC61966-2.1)` |

Whether any of the ten also shows a fault a person would meet in so low a window was not looked into.

**Skipped by the tests themselves:**

- `TooltipCoverageTest`, 6: needs a window of 1200 × 780 dp. Ran and passed on the tablet sideways in full screen only.
- `TrackpadGesturesTest`, 2, on the OPPO and the Redmi: needs Android 14.
- The app module's 15 free-form window tests on the four phones: no such windows there. They ran and passed on the tablet.
- `AndroidBackTest` and `LaidOutWindowSizeTest` in the tablet's floating window; passed full screen.
- `OutputCallbackHintTest` on the OPPO and the Redmi: no hint sessions.
- `NativeAudioEngineEffectsTest.theMonitoredInputComesBackAsEchoesThroughTheArmedTracksDelay` on the Redmi and the Pixel 7 Pro: the microphone gave digital silence.

**Not run:** the desktop emulators, the iPad's `TembraDesktopTests`, any test lane on the iPhone 14, `checkAndroidHost`, `engineHostTest`, and everything that needs
listening, a recording, a screen reader or judgement.

**Gradle**, workflow `06bd995add4a25f6efe84751c6275cb7`:

- "Do the app and all five modules' device test APKs build from a clean main f8c62286 with no warnings?" Yes.
- "Does checkIos pass on the iPhone 18 Pro simulator on a clean main f8c62286?" Yes: 3,796 passed, 0 failed, 0 skipped.
- "Does the Android release build of a clean main f8c62286 build with no warnings?" Yes.

The Android device runs themselves went through `am instrument`, not `checkAndroidDevice`.

**Afterwards** the release build of this main was installed on the four phones, the Pixel Tablet and the iPhone 14, without launching it. The projects on the
Android devices were compared with copies made before the app tests and are unchanged, and the settings changed for the runs were put back. One is left: the OPPO's
`usb_remeber_selection` went from 1 to 0 when its USB panel opened or was closed, and ColorOS refuses to have it set over adb.
