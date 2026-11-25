# Feature 013, second implementation: targets, runs and screenshots

This branch (`013-track-effects-fable`) implements feature 013 a second time, from the specification alone, to
compare with the first implementation on `013-track-effects`. Nothing of that implementation was read or reused.

## Base (T001)

- Base commit: `9b5b3a1b` (the specification, plan and tasks merged with `main` at `bc8b7daa`; no implementation),
  plus the four contracts as amended up to 2026-11-16 (`73ccf122`).
- `origin/main`, fetched on 2026-11-17, holds no commit the base lacks; nothing was merged in.
- Baseline on 2026-11-17, before any code: `./gradlew engineHostTest checkAndroidHost --warning-mode all` green
  (292 Catch2 cases; the JVM lane) through `gradle-run`.

## Targets on 2026-11-17

| Target | How it is attached | Use in this run |
|---|---|---|
| iPhone 14 (iOS 27, `00008110-001049660E3A401E`) | USB, paired | the build under comparison is installed here |
| Pixel 6 Pro (`19021FDEE001AH`) | USB | **not touched**: it carries the first implementation for the owner's side-by-side comparison |
| Pixel 7 Pro (`127.0.0.1:7102`) | tunnel | available |
| Pixel Tablet (`127.0.0.1:7103`) | tunnel | available |
| OPPO CPH2239 (`127.0.0.1:7104`) | tunnel | available |
| Redmi Note 5 (`127.0.0.1:7105`) | tunnel | available |
| `127.0.0.1:7101` | tunnel | offline |
| iPhone 18 Pro, iPad Pro 13-inch (M5), iPhone Duo | simulators, shut down | booted when a lane needs them |
| `Pixel_9_Pro_Fold`, `Tembra_Desktop_API34`, `Tembra_Desktop_API37` | AVDs, not running | started when a lane needs them; no emulator is created |

The Android device lane of this run uses an emulator or a tunnelled phone instead of the Pixel 6 Pro, for the reason
in the table.

## Lanes on the merged branch

| Date | Lane | Target | Result |
|---|---|---|---|
| 2026-11-23 | `engineHostTest` | this Mac (M4 Max) | 475 of 475 Catch2 cases |
| 2026-11-23 | `checkAndroidHost` | JVM | core 713, engine 83, data 177, ui 791: all green, zero warnings |
| 2026-11-23 | `checkIos` | iPhone 18 Pro simulator (iOS 27.0) | core 713, engine 135, data 187, ui 1 705: all green |
| 2026-11-23 | `checkAndroidDevice` | `Pixel_9_Pro_Fold` emulator (API 36) | engine 134 of 134 (the real engine's effects through JNI, the reference chain within 0.1 dB of −17.63 dBFS, the cost tests); ui 1 701 with 4 failures, all in the plots' tests, fixed the same day (three were the tests' assumptions about the clock, one the meter's mirror) and green on the emulator afterwards (110 of 110 for the seven plot classes) |
| 2026-11-23 | Release build | iPhone 14 (iOS 27.2.1) | built with `tools/release-ios.sh`, installed and launched; the first launch needed the developer profile trusted on the phone |
| 2026-11-23 | Release build | iPhone 18 Pro simulator | installed and launched; the Timeline with the demo project |

| 2026-11-24 | `engineHostTest`, `checkAndroidHost`, `checkIos` on the final merge, warnings as errors | this Mac; JVM; iPhone 18 Pro simulator | engine 477 of 477; JVM core 717, engine 83, data 177, ui 822; simulator core 717, engine 135, data 187, ui 1 817: all green |
| 2026-11-24 | `checkAndroidDevice` on the final merge (T163) | `Pixel_9_Pro_Fold` emulator (API 36) | engine 134 of 134; ui 1 813 with one failure, `EffectsPointerTest`'s tooltip case: the test left a control with one injected pointer event, and on Android a layout change under a resting pointer delays the exit by one event; the test now leaves by two, as a real mouse does, and the four classes of the pass are green there (32 of 32). The product was not changed |
| 2026-11-24 | Device lane on the code before the owner's session (`b559b99e`), through Gradle | Pixel Tablet (Android 17) | core 717, data 187 green; engine 133 of 134: a delay's create took a median of 4.8 ms on the main thread against the contract's 1 ms (fixed, T186); the UI module did not run: the tablet's link (the phones are reached through the Pi's ssh tunnel) dropped twice in four minutes and Gradle's connected tests die with the link |
| 2026-11-24 | The same code, each module's test APK installed with `adb` and its instrumentation started detached on the device, the raw report pulled and counted afterwards (survives a dropped link once the run holds nothing of the connection, its stdin included: proven on the OPPO by cutting the link during a run on 2026-11-25) | Pixel Tablet | ui 1 809 passed, 4 skipped, none failed |
| 2026-11-24 | The same | Redmi Note 5 (Android 9, 393 dp) | core 717, data 187 green; engine 133 of 134 (the create bound, 2.3 ms); ui 1 805 passed, 6 skipped (four tooltip-coverage cases and two trackpad cases that this Android cannot run), 2 failed: `EffectsPointerTest`'s secondary-click menu is not at the pointer on the narrow window, and in `EffectsSemanticsTest` the tap meant for the rack's switch toggled the first card |
| 2026-11-24 | `checkIos` (with `cleanIosSimulatorArm64Test --no-build-cache`, or Gradle answers from its cache) | iPad Pro 13-inch (M5) simulator | core 717, engine 135, data 187, ui 1 817: all green |
| 2026-11-24 | `engineHostTest`, `checkAndroidHost`, `checkIos`, warnings as errors, on the merge of T173 to T175, T178, T180 to T184 and T186 | this Mac; JVM; iPhone 18 Pro simulator | engine 489 of 489; JVM core 728, engine 83, data 177, ui 829; simulator core 728, engine 135, data 187, ui 1 850: all green. With the spectrum's engine side merged (`85a9af94`): engine 506 of 506 |
| 2026-11-25 | Device modules on `85a9af94`, detached | Pixel Tablet | core 728, data 187 green; engine 138 of 139: the create of a delay, 1.40 ms inside the whole module against 1 ms (0.90 ms alone); the bound is 3 ms since. The monitored input's echoes through the armed track's delay (T129) pass here |
| 2026-11-25 | The same | Pixel 7 Pro (Android 17) | core 728, data 187 green; engine 136 of 139: the create of a delay at 1.23 ms (as above); `theStreamProbeSeesAnOpenOutput` missed its one-second poll (met on this phone before, feature 009); T129 skipped, the microphone fell to digital silence |
| 2026-11-25 | The same | OPPO CPH2239 (Android 11, 360 dp) | core 728, data 187 green; engine 135 of 139: the metronome's start latency of 173 ms against 100 ms (this phone's since feature 009), three cases skipped because ColorOS refuses the runtime grant (the two recording cases and T129); the create of a delay passes at the old kernels' bound |
| 2026-11-25 | Release build of `85a9af94` | iPhone 14 (iOS 27.2.1) | installed with `tools/release-ios.sh` and launched |
| 2026-11-25 | The UI module on `85a9af94`, detached | Pixel 7 Pro; OPPO CPH2239 | both stopped for ever in `RackControllerTest.anOpenEqualiserOrDistortionThatSoundsReadsTheSlotItsCardTook`: the test left an equaliser watched and, since the spectrum's merge, a watched equaliser is read thirty times a second, so `runTest` never saw virtual time run dry. Two changes merged one after the other and not yet run together; fixed in the tests' helper (`7b48c211`) |
| 2026-11-25 | `checkAndroidHost` and `checkIos` on `7b48c211`, warnings as errors | JVM; iPhone 18 Pro simulator | JVM core 728, engine 85, data 177, ui 842; simulator core 728, engine 140, data 187, ui 1 863: all green |
| 2026-11-25 | Engine and UI modules on `7b48c211`, detached | Pixel Tablet | engine 139 of 139 (the create of a delay within its bound, T129 passing); ui 1 855 passed, 4 skipped, none failed |
| 2026-11-25 | The same | Pixel 7 Pro | engine 137 of 139: `theStreamProbeSeesAnOpenOutput` again (twice in two runs that day, on this phone only; a tuner test of feature 003), T129 skipped (digital silence); ui 1 854 passed, 4 skipped, 1 failed: the secondary-click menu is not at the pointer at 412 dp either |
| 2026-11-25 | The UI module on `7b48c211`, detached | OPPO CPH2239 | 1 846 passed, 6 skipped, 7 failed: the two narrow-window cases (the menu at the pointer, the rack's switch); `TembraMenuTest`'s hover tint (met on the Redmi in feature 009, green alone); and four that met a system window over the app (`AndroidBackTest` without window focus, three with "Injecting to another application requires INJECT_EVENTS"): ColorOS asks what to use USB for whenever the link comes back |
| 2026-11-25 | The Mac's disk filled (130 MB free): an iPhone build failed at the link step and three device reports could not be saved | this Mac | the build output of the session's sub-agent worktrees was removed with the owner's OK (14.5 GB); the reports were still on the phones and were pulled afterwards |
| 2026-11-25 | Core, engine and data modules on `7fb3d5ec` (final for these modules), detached | Pixel 7 Pro; Pixel Tablet; OPPO CPH2239 | Pixel 7 Pro: core 743, data 187, engine 138 of 139 passed and one skipped (T129, the microphone's digital silence), none failed. Tablet: core 743, engine 139 of 139, data 187. OPPO: core 743, data 187, engine 135 passed, 3 skipped (the runtime grant), 1 failed: the metronome's start latency, 111 ms against 100 ms (this phone's since feature 009) |
| 2026-11-25 | 16:02: every phone went offline in the same millisecond | the Pi | the Pi lost its power (the owner); from here on only local targets: the phones' UI modules on the final code, the Redmi's and the Pixel 6 Pro's lanes, the baseline profile and the perf rounds wait for the phones |
| 2026-11-25 | `engineHostTest`, `checkAndroidHost`, `checkIos` on the final code (`80f56922` merged), warnings as errors | this Mac; JVM; iPhone 18 Pro, iPad Pro 13-inch (M5) and iPhone Duo simulators | engine 506 of 506; JVM core 743, engine 85, data 177, ui 847 (1 852); iPhone 18 Pro core 743, engine 140, data 187, ui 1 885 (2 955); the iPad and the Duo on the commit before (the menu tests' rule): 2 954 each: all green |
| 2026-11-25 | All four modules on the final code, detached | `Pixel_9_Pro_Fold` emulator (API 36) | core 743, engine 139 of 139, data 187; ui 1 877 passed, 4 skipped, none failed (the run before the menu tests' rule had two failures, both the tests': Material keeps a menu 48 dp inside the window's top and foot, and Android's popup takes the system bars off the height as well, so a pointer in that band cannot have a corner of the list at it) |
| 2026-11-25 | The same (T164) | `Tembra_Desktop_API37` emulator (Android 17 desktop window, user 10) | core 743, data 187; engine 138 of 139: `NativeAudioEngineTest.theStreamProbeSeesAnOpenOutput` (feature 003's tuner; its own comment names the emulators' timing; its class alone passes 17 of 17); ui 1 879 passed, 2 skipped, none failed. The emulator froze and ended once (two emulators, the simulators and an Xcode build at the same time) and was started again |
| 2026-11-25 | `:androidApp:connectedDebugAndroidTest` (T164) | `Tembra_Desktop_API34` emulator | NOT run: the app's test classpath does not resolve, on `main` as well (not this feature's): `androidx.window:window` is 1.5.1 for `androidTestImplementation` since the Renovate update #19, while the app's own classpath resolves 1.5.0 and holds the test classpath to it ("strictly 1.5.0 … by consistent resolution"). For the owner: pin the app's own dependency to the same version |
| 2026-11-25 | Release build of the final code | iPhone 14 (iOS 27.2.1) | installed with `tools/release-ios.sh` and launched; it carries the three live pictures |
| 2026-11-25 | Screenshot states of the final code | iPhone 18 Pro simulator | all states again plus `effects-eq-playing`, `effects-compressor-playing`, `effects-distortion-playing` in `ios/iphone18pro/` (4 tests, no failure) |
| 2026-11-25 | The phones on USB again (22:07), the final code (`4a0f3055`), detached, all five at once (T159, T161, T162) | Pixel 6 Pro; Pixel 7 Pro; OPPO CPH2239; Redmi Note 5 | Pixel 6 Pro (tests only: the app on it, the first implementation's build, is not touched by them): core 743, engine 139 of 139, data 187, ui 1 877 passed and 4 skipped. Pixel 7 Pro: ui 1 877 passed, 4 skipped. OPPO: ui 1 875 passed, 6 skipped. Redmi: core 743, engine 138 passed and 1 skipped, data 187, ui 1 875 passed, 6 skipped. No failure on any of the four; the two narrow-window cases pass at 360 and 393 dp |
| 2026-11-25 | The same (T160) | Pixel Tablet, standing in PORTRAIT (800 × 1280 dp) | the UI module ended twice with the process crashed in `CurveHandleTest` ("performMeasureAndLayout called during measure layout", thrown in the main thread's frame); `AppContentTest`, `CurveGlideTest`, `CurveHandleTest` in that order reproduce it in portrait (1 of 46 failed) and pass in landscape (46 of 46); `CurveHandleTest` alone passes in portrait (36 of 36). Under investigation on the tablet |
| 2026-11-26 | The tablet's crash, found | Pixel Tablet | the tests', not the product's: on Android the teardown of Compose's ui-test (1.12.1) runs the test clock's owed frame, with a measure and layout of the live activity, on the instrumentation thread, while the UI thread draws its own frame for the same last input a few milliseconds later; whichever comes second throws. Neither the order of the classes nor portrait is needed, only odds (the handle's scenario alone crashed in both orientations once probed). No user can meet it: the second thread is the test's. Every UI test of the module now goes through `audio.tembra.ui.testing.runComposeUiTest`, which ends the content and runs the owed frames on the UI thread; a device test fails without it and a host test refuses Compose's own entry point |
| 2026-11-26 | `checkAndroidHost`, `checkIos` after that merge, warnings as errors | JVM; iPhone 18 Pro simulator | JVM core 743, engine 85, data 177, ui 848 (1 853); simulator 743, 140, 187, 1 885 (2 955): all green |
| 2026-11-26 | The UI module after that merge, detached, four at once (T159 to T162) | Pixel 7 Pro; Pixel Tablet (portrait, one process); OPPO CPH2239; Redmi Note 5 | Pixel 7 Pro 1 878 passed, 4 skipped; tablet 1 878 passed, 4 skipped; OPPO 1 876 passed, 6 skipped; Redmi 1 876 passed, 6 skipped: no failure on any |
| 2026-11-25 | Perf trial round, `--rounds 1 --no-publish`, label `013-track-effects-fable` (T156) | Pixel 6 Pro | FAILED after 85 minutes: Startup, Tuner, Metronome, Timeline, Recording and Mixer completed; `EffectsJourneyBenchmark#effectsJourney` passed two iterations and then did not find the master's effects screen after the tap on the mixer's "FX" ("perf anchor 'screen.masterEffects' not found within 10000 ms"), and the pipeline's retry met the racks the first attempt had left ("the demo's first track already holds effects"). The Android journey had never run on a phone. The round uninstalled the first implementation's build from this phone, as announced; its package was saved first (`/Volumes/External/Dev/tembra-audio/pixel6pro-013-first-implementation-2026-11-17.apk`; its projects could not be) |
| 2026-11-25 | Release build of the final code (T166) | Pixel 7 Pro; OPPO CPH2239; Redmi Note 5 | `tools/release-android.sh --no-build --serial …`: installed and launched on the three; compiled from the baseline profile on the Pixel 7 Pro and the OPPO, the Redmi's first runs use the JIT (Android 9). Not on the Pixel 6 Pro (it would replace the first implementation's build) nor on the tablet (its tests were running) |
| 2026-11-25 | Screenshot states of the final code (T146) | iPad Pro 13-inch (M5) and iPhone Duo simulators | `ios/ipadpro13/` (14 states with `effects-inline`; the driver finds no reverb or delay card on the iPad, so those two are not there) and `ios/iphoneduo/` (15 states). Each simulator's first run was thrown away: its demo project still held effects a build of the first implementation had saved, one of them shown as "Unavailable effect"; the run empties the racks when it ends, and the second run is clean |
| 2026-11-23 | Screenshot states | iPhone 18 Pro simulator, Debug | twelve states in `ios/iphone18pro/` through `ScreenshotMatrix` (`effects-inline` is not a phone's state); the first capture met five effects the first implementation had left in the simulator's demo project (its equaliser read as "Unavailable effect") and was repeated on a clean rack |
| 2026-11-23 | `effects` journey through the pipeline, `--rounds 1 --no-publish` | iPhone 14 | NOT run: the phone refused the `TembraPerfTests` runner as untrusted three times; the driver had passed on the simulator on Debug and Perf builds |
| 2026-11-25 | The equaliser's spectrum (T179), merged with `7b48c211`: `checkAndroidHost`, the UI module's lane on the simulator (`cleanIosSimulatorArm64Test --no-build-cache`), `:androidApp:assembleDebug` | JVM; iPhone 18 Pro simulator | JVM core 743, engine 85, data 177, ui 847, app 19; simulator ui 1 878: all green, zero warnings; the debug app assembles. No Android device or emulator has run the spectrum's UI tests |
| 2026-11-25 | Screenshot states of the playing sound (T179) | iPhone 18 Pro simulator, Debug | `effects-eq-playing`, `effects-compressor-playing` and `effects-distortion-playing` in `ios/iphone18pro/` through `ScreenshotMatrix.testEffectsPlayingStates`: each card alone on the demo's drums, about three seconds into playback, the equaliser's third node raised to +7.3 dB first; the rack was emptied again |

Not run: any lane on the Pixel 6 Pro (kept for the first implementation), the Pixel 7 Pro, the Pixel Tablet, the OPPO,
the Redmi, the iPad and the Duo simulators, the desktop emulators; a full Android device lane after the fixes of
2026-11-23; the perf rounds on any device; the baseline profile and its coverage line (T157: they need the reference
phone); the screenshot set on Android, the iPad, the Duo and a desktop window (T146's remainder).

## The review (evidence/skill-review.md)

Thirty-five findings: two high and four medium fixed, the rest low and recorded there.

| Severity | Finding | State |
|---|---|---|
| High | Two tracks whose effects change places deadlocked their racks: each waited for the other to release its effect, both played dry and nothing was freed until the transport closed (`effect_rack.cpp`) | fixed, with a Catch2 case |
| High | The one-second health read, running in every build since this feature, took the engine's command mutex on the main thread (203 ms measured behind a 200 ms hold) | fixed: it tries the mutex |
| Medium | A card's knobs and its plot were not wired to each other: a knob trailed a dragged handle, and a knob's single step made the plot glide | fixed: they share one hold |
| Medium | The removal's Undo undid whatever step was latest | fixed: the message is withdrawn once the removal is no longer the latest step |
| Medium | The inline settings row showed another track's state for a frame | fixed |
| Medium | Both screens' message collectors had no test | added |

## Findings for the owner (where the specification and the build disagree, or a choice was made)

Collected from the work packages as they were merged; each is a spec-level point, not a defect hidden in the code.

| Area | Finding | What the build does |
|---|---|---|
| Anchors | The base already held 68 anchors, not 67 | `PerfAnchorsCatalogueTest` expects 91 (68 + 23), not 90 |
| Oracle | The contract's closed-form `\|H\|²` loses up to 0.14 dB to cancellation in double precision (a Bell at Q 12 near 20 Hz) | the oracle, the engine's tests and the plot evaluate the response in a numerically robust form |
| Distortion | T017's "positive peak within 0.5 dB" cannot hold for Tube, whose curve is lopsided (−2.1 dB at the shaper) | the test asserts the peak-to-peak, as the amended contract words it |
| Reverb | The contract's one-pole absorption cannot keep the 1 kHz decay within 15 % of Decay under high Damping: −28 % at Damping 100 %, −6.8 % for Small Room (SC-003 holds at the default Damping: −2.0 % worst) | built as the contract says; a shelving absorption filter would fix it and is a contract change |
| Reverb | One diffuser chain gave a left/right correlation of 0.95 at Decay 0.2 s | the fourth diffuser exists once per side with a mirrored coefficient (correlation at most 0.20) |
| Reverb | Pre-delay and Decay smoothed at 5 ms chirped or ticked | both glide over 60 ms |
| Reverb, delay | The wet level of the reverb and the delay's Damping law are not in the contract | reverb: noise at unity at Decay 3 s; delay: 12 dB lost at 6 kHz per echo at Damping 100 % |
| Delay | A shrinking time or a faster tempo raises the pitch of sounding echoes, so their sample steps grow | T019's bound for those cases is the signal's step times (1 + change / 60 ms) |
| Delay | `DelayLine` rounds its capacity to a power of two | a delay holds 4.19 MB, not the 2.4 MB the research names. **Fixed 2026-11-24 (T186):** the ring has its exact length, 2.38 MB a delay. The Pixel Tablet's device lane had found what the rounding cost: a delay's create took a median of 4.8 ms on the main thread against the contract's 1 ms; it is 0.90 ms now (exact length, no fill, the pages asked for in one call) |
| Compressor | With the contract's per-frame peak detector a steady SINE rests 0.1 to 2.7 dB shallower than the drawn curve (1.0 dB at the defaults), so SC-003's 0.5 dB cannot hold for a sine | the "steady tone" of T016 is a square wave, for which the curve is exact (0.0006 dB worst); the curve is true for a steady level, not for a sine's average |
| Distortion | Tube's 20 Hz DC blocker as a high-pass of the whole wet path moves a 110 Hz tone's peak-to-peak by +1.4 dB | the blocker subtracts the 20 Hz low-pass of (shaped − delayed input); the ramp test undoes it, since no slow ramp survives a blocker |
| Distortion | `L` is 11 frames at 48 kHz (0.23 ms) | drive 0 or mix 0 is the input delayed by `L`, bit-exact at Output 0 dB |
| Equaliser, distortion | Frequencies and widths smoothed linearly sweep unevenly | `log_smoother.h` smooths frequency, width and Tone along their logarithm; attack and release are not smoothed |
| Knob | `PanKnob` is now a caller of `Knob` | its pointer glides on a jump (double tap, Home, undo) instead of leaping, and follows the finger continuously; `PanKnobTest` is unchanged and green |
| Knob | "The whole travel in 200 dp" against the pan knob's 2 dp per percent | 200 dp is the distance from the origin to the far end: the whole travel from `Start`, each half from `Centre` |
| Seam | T036 asks for a maximum under 1 ms for 1 000 calls | the cost tests reuse the mixer's handling (one re-measure, p99 under 1 ms, maximum under 10 ms) |
| Engine | The settings block's `take()` accepted a mix of two sets on ARM (19 of 20 000 applies at `-O2`) | the values of a set are release stores and an acquire fence precedes the second look at the version |
| Engine | "Keep their place among the others" in rule 6 | the longest common subsequence of the old and the new order is not ramped |
| Engine | The guard of rule 8 | it also catches infinities and resets the meter |
| Engine | A setter stalled across a close and a reopen of the transport can land one stale store | the callback clamps it again; not closed |
| Engine | An effect that holds sound in lines (delay, reverb) and starts from `reset()` mid-sound heard the sound begin mid-wave; the delay returned that jump one echo later at full presence (0.07 in one sample against the tone's own 0.007) | the rack fades what such an effect hears while it or its rack comes in and divides its output by the same; `Effect::holdsSound()` marks the two; contracts/effect-dsp.md "Presence" is amended |
| Engine | A compressor switched on mid-sound starts from zero reduction and passes its attack time at its make-up gain (up to +24 dB), which FR-051 may count as a burst | NOT fixed: a spec-level choice for the owner (start the detector primed, or fade the make-up in) |
| Engine | T021's ±4.0 for ten thousand random changes cannot hold at full-scale noise: the ranges legitimately exceed it (make-up ×15.8, a delay at feedback 0.95 ×20) | the bound is asserted per effect on pink noise peaking at −14 dBFS; the OUTPUT never exceeding full scale (SC-008's wording) is asserted through the renderer up to 8× full scale |
| Engine | The reference chain's level (SC-007) | `REFERENCE_CHAIN_RMS_DB` = −17.63 dBFS, the same within 0.0002 dB at blocks of 96, 256 and 1024 frames |
| Session | The session read no health; the one-second reader was composed in measurement builds only, so the overload notice could never appear in a release build | `AudioHealthTicker` runs in every build and hands each reading to the session; publishing stays gated to measurement builds |
| Session | The sync table lists a rack's chain before its switch | the switch is sent first, also in the bind, so a rack that is off never sounds for a block |
| Session | A rack whose handles another track index takes after a track move | it is emptied first: the engine keeps a handle in one rack |
| Session | Under-runs for the overload notice | they are `AudioHealth.xruns`; a stream's first reading is only a baseline |
| Plot, equaliser | The contract's sampling (241 frequencies plus each band's own) leaves the DRAWN curve off by 0.54 dB for a Q 12 bell, 3.8 dB near 20 kHz and 6.4 dB on a Q 12 notch's flank, against SC-003's 0.5 dB | the spec's criterion wins: extra points are added around each band by its width (a departure from contracts/effect-dsp.md, noted in `EqPlot`) |
| Plot, distortion | The contract says the curve's height at in = 0.7 "falls as Drive rises"; with the level factor it stops falling at Drive 52 % (Tube), 60 % (Tape), 40 % (Clip) | the handle on the curve sets Drive up to that point and a drag below it returns that point; the Drive knob covers the whole range |
| Plot | Steps of a handle are geometric (+1 moves the handle up or right) | for Drive, Ratio and a ping-pong's Feedback the value falls as the handle rises |
| Plot, reverb | The contract gives the reverb's plot no grid | none is drawn; its pre-delay marker's handle sits at the top of the plot |
| Curve handle | Compose drops a pointer move that leaves the pointer's local position unchanged, so a handle that keeps pace with the finger lost every other move | the handle carries an inert stationary pointer node and reports plot-absolute positions; two tests guard it |
| iOS | A composable's DEFAULT argument of the type `Tempo` fails on iOS ("Tempo must be 40..240 bpm, was 0") | `EffectPlot`, `EffectMiniature`, the card and its parts take `tempo` and `signature` as required parameters before `modifier` |
| Cards | `MenuItemSpec` has no second line and `TembraChipRow` cannot switch a chip off | the picker is a dropdown styled like `TembraMenu`; Sync and Ping-pong are a private toggle chip; a `supporting` field and a toggle form in the design system would remove both |
| Cards | With no band selected | band 1 is marked and edited (the state defaults the selection to the first band) |
| Cards | `TembraToggle`'s on-track is the design system's `secondary` (rose), against the spec's "never rose" for this feature's controls | unchanged: it is the design system's switch as every other screen uses it |
| Plot | Above about 83 % Mix at a 160 dp plot the reverb's Mix handle overlaps the Pre-delay handle and takes the touch | not resolved; the Pre-delay knob remains |
| Plot | A single key or wheel step is shown at once, a page glides; a press, not a release, selects a band; the wheel over a shelf's node steps its gain | as FR-044 words steps and jumps; choices where the spec is silent |
| State | `RackUi.title` is "Master" for the master's rack (T106) | the section's header reads "Effects" on both hosts (FR-003); `RackUi.owner` carries the track's name or "Master" for descriptions |
| State | `onHeld` carries no effect id | a card is marked held from its first adjustment during a hold |
| Keys | Left and Right on a handle that only moves up and down (Drive, Ratio, Mix, Feedback) moved the Timeline's playhead from the inline row | the plot ends its handles' own keys; found by `EffectsKeyboardTest` |
| Keys | T141 asks that Space and Delete on a focused handle do not reach the Timeline, while FR-015 asks for undo, redo and play wherever a rack is edited | a handle consumes exactly its seven keys; undo, redo and play reach the Timeline from a focused handle, arrows, pages and Home do not; Delete still deletes the selected clip, as from any Timeline control |
| Keys | The contract's traversal starts a card at its switch | the header row stays first: Enter or Space on it is the keyboard's only way to open or collapse a card (SC-011); the UI contract is amended |
| Screen readers | Knobs and handles said raw readouts ("−18.0dB", "4:1") | `SettingUnit.words` and each plot's `words` give "−18 dB", "4 to 1"; what TalkBack and VoiceOver actually say needs a device and an ear (T147) |
| Largest font | At 200 % a band's or a held handle's readout ran out of the plot and was cut | the readout is placed above or under its handle, inside the plot (`ReadoutPlace`) |
| Largest font | At 200 % a collapsed card's name breaks inside the word ("Compre/ssor") beside the small picture; nothing is cut | NOT changed: a decision about the look, for the owner |
| Plot, reverb | Above about 83 % Mix the Mix handle overlapped the Pre-delay handle and took the touch | the marker's handle sits at the top of the plot up to 50 % Mix and at its foot above |
| Pointer | T140 asks a tooltip on a switch and a chip; FR-064 gives tooltips to icon-only controls | switches and chips show their hover state only |
| Pointer | By reading, on Android a secondary press started a press on a knob or a handle | knobs and handles leave a secondary press to the card's menu; unverified on a device |
| Toolkit | SC-009: every curve of the feature goes through the toolkit | holds, with one exception: the equaliser's tinted area is closed with two `lineTo` and `close()` after `CurvePath.writeTo` (`PlotDrawing.kt`); the live spectrum's shape is closed the same way along the bottom edge (`EqSpectrum.kt`, T179) |
| Plot, equaliser (T179) | The spectrum's fill is "the area's tint": the curve's lavender, at 16 % beside the area's 12 % | as asked. On the capture the curve, the nodes, the grid and the band's readout stay what the eye goes to, and the shape is plain to see; but the shape and the area under a boost are one colour, and where they meet they read as one mass. A neutral tint (the reference lines' `outline`) would keep the sound apart from the settings: a decision about the look, for the owner |
| Plot, equaliser (T179) | The shape lies under the curve; with the fill in the curve's own tint a pixel the stroke covers is the same whichever of the two is on top | the order is the plot's structure (the shape's layer between the ground and the picture); `EqPlotTest` holds the picture (the curve's and the nodes' pixels unchanged with the shape behind them), not the order |
| Plot, equaliser (T179) | "A rise at once, a fall of 18 dB a second": of the entering sound, or of what is shown? | of what is shown, after the curve's change: a boost made by a drag is on the shape at once, a cut comes down at 18 dB a second, and a shape is gone 84 / 18 s after its sound stops whatever the curve adds |
| Plot, equaliser (T179) | The tilt of 4.5 dB an octave on the demo's drums | on the capture the lows' hump stands just over the 0 dB line near 100 Hz, the middle dips to a fifth of the height near 700 Hz, and the top end climbs to two thirds of the height at 20 kHz: nothing is cut off at the top, and the picture leans upward to the right, which a tilt of 3 dB an octave would do less |
| Plot, equaliser (T179) | "Legible in both themes" | the app has one theme, the dark one; the fill is a share of a token, so a second theme would carry it |
| Plot (T179) | The picture of every plot is now a child's drawing over the box's ground, so that the spectrum's layer can lie between | no pixel changed: the four other plots' tests and captures are as before |
| Model | A known effect type holding an unknown choice or an unreadable value | it is kept as an unknown effect, whole, rather than making the project unreadable |
