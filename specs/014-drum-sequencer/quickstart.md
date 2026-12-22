# Quickstart: Drum Sequencer (feature 014)

How to build, run and check the feature, story by story. The rules behind each check are in
the contracts: [engine-c-abi-v12.md](contracts/engine-c-abi-v12.md),
[drum-sounds-and-timing.md](contracts/drum-sounds-and-timing.md),
[document-and-session.md](contracts/document-and-session.md),
[pads-ui.md](contracts/pads-ui.md),
[perf-instrumentation.md](contracts/perf-instrumentation.md),
[skills-and-audit.md](contracts/skills-and-audit.md); the types are in
[data-model.md](data-model.md). Commands run from `app/`; every Gradle command of an agent
session goes through the `gradle-run` skill.

## 1. Prerequisites and the branch

- Branch `014-drum-sequencer`, cut from `main` at `b66907f0`, with constitution v1.6.1 on it
  (v1.5.0 of 2026-12-07, v1.6.0 and v1.6.1 of 2026-12-08 were all made here). Merge `main` in
  first if it has moved; if PR #52 has merged by then, its constitution change (v1.4.0) meets
  this branch's v1.6.1 (keep 1.6.1 and carry its exception over).
- The toolchain of `app/README.md`: the Gradle wrapper, the default `Xcode.app`, the NDK and
  CMake the build pins; `cd perf && uv sync` for the pipeline; the SD card mounted for
  `tracepulse run` and `profile generate`; Python 3 for the tools; `uv` with `numpy` and
  `soundfile` only to regenerate the kits.
- For §14: a cable or an interface that records the device's output, and a second device's
  microphone for the tap check.

## 2. Every target and what runs on it (the owner's rule: name any target skipped)

Check the targets on the day (`adb devices -l`, `xcrun simctl list devices`). No emulator is
created for this feature (the owner's rule of 2026-11-10): a target that is missing is asked
for or named as skipped.

| Target | Lanes and checks |
|---|---|
| Pixel 6 Pro (reference, `pixel6`) | device lane, the focus form at 360 / 411 dp and sideways, screenshots, release build, perf session, TalkBack, the listening and recording steps |
| Pixel 7 Pro (reference) | device lane, release build, perf session by serial |
| Pixel Tablet (reference for the grid form) | device lane, the grid form sideways and the focus form upright, the rotation across the forms, screenshots, release build, perf session by serial with the grid-form run |
| OPPO CPH2239, Redmi Note 5 | device lane, release build; the Redmi is the slow device for the load project (§13); no perf |
| Pixel 9 Pro Fold emulator | device lane, the inner screen (the focus form: about 890 dp, under the grid's width), fold postures, release build |
| Desktop emulators (`Tembra_Desktop_API37`, `Tembra_Desktop_API34`), one at a time | device lane, a free-form window resized across the grid's threshold while a pattern plays, the pointer and keyboard pass of §12 (API 34 has no touchscreen), release build, perf session on API 37 |
| iPhone 18 Pro, iPad Pro 13-inch, iPhone Duo simulators | `checkIos`, the screenshot matrix, the grid form on the iPad held sideways and the focus form upright (1 032 dp, 936 beside the rail), the keyboard pass on the iPad, release build |
| iPad Pro 11-inch (M5) simulator | the focus form on a tablet held upright (834 dp) and its capture `padsFocusTablet`, the rotation across the forms |
| iPhone 14 (reference, `iphone14`) | release build, perf session, VoiceOver, the listening and recording steps |

One Android target per sub-agent, serialised by the device lock; never touch a device while a
lane or a round runs.

## 3. Run conditions on devices (the owner's rules of 2026-10-25)

`tools/apply-device-run-conditions.sh <serial>` before any lane, capture or perf round on a
physical Android device (the OPPO is dimmed by hand); the iPhone 14 is dimmed by the perf
runner and silenced by hand; the Mac stays muted. Device UI tests run behind the black
`Theme.Tembra.DeviceTest` window. The only steps that make a sound are those marked "listen"
in §5, §8, §9 and §14, announced before they start.

## 4. Build, test lanes, gates

| Lane | Command | Must show |
|---|---|---|
| Tools | `python3 -m unittest discover -s tools/tests` | the kits' checks (format, budget, loudness, manifest), the timing tool's synthetic cases, the existing oracle and fixtures |
| Engine | `./gradlew engineHostTest` | the Catch2 list of the ABI contract; `engine_info_test` (12); the health struct at 72 bytes; `trace_shim_test` (77 names); `trace_poison` with the drums' real-time files; `drum_alloc_test`; `drum_timing_test` inside its bound |
| JVM | `./gradlew checkAndroidHost` | the `commonTest` lists of the document and UI contracts; the demo golden unchanged and the drum golden; `PerfSectionCatalogueTest` (57, 20, 77); `PerfAnchorsCatalogueTest`; `IconAssetsTest`; `ThemeJsonParityTest`; `BaselineProfileCoverageTest` |
| Simulator | `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` (then the iPad and the Duo) | the same plus every `uiTest` class of the UI contract and `NativeAudioEngineDrumsTest` |
| Device | `tools/gradlew-device.sh <serial> checkAndroidDevice` per Android target | the same `uiTest` classes and engine tests; `MemoryLeakTest` with Pads opened and left |
| Perf | `./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`; `cd perf && uv run pytest` | the ten sections and three counters in the build; the pipeline with the `pads` journey and its phase |
| Compose report | `./gradlew :shared:ui:assembleRelease -PcomposeReports=true`, the report copied from `shared/ui/build/compose_compiler/` to `specs/014-drum-sequencer/evidence/compose-report/` | every new composable skippable, or its exception explained in `evidence/skill-review.md`; `PadsUiState`, `BarSteps`, `PatternMiniature`, `PadsCallbacks`, `PatternClipUi` stable |
| Warnings | every command with `--warning-mode all` | zero |

Every Gradle command an agent starts goes through `gradle-run`. `tracepulse run` and `profile
compare` are given the measurement artifacts built that way (`--no-build --apk … --test-apk
…`), and `profile verify` the release artifact (`--apk …`); `tracepulse profile generate` starts
the wrapper itself and has no such switch, which makes it the one exception (plan, Complexity
Tracking 6).

Delegation as in features 012 and 013: lanes, captures and per-device rounds to sub-agents, one
target each, with §3 and the exact failing test names back.

## 5. US1 — make a beat in a minute (P1)

1. Open the demo project, tap the Pads item (the fourth). Expect the empty state "This project
   has no drum track yet." with "Add drum track", and the transport bar without Record.
2. Tap "Add drum track". Expect the focus form with the kick selected, eight sound pads, an
   empty bar of 16 steps, Loop on.
3. Tap four kick steps, select the snare by its pad (listen: it plays), tap two steps, select
   the closed hat and drag along its steps. Expect each tap in the frame of the touch, one
   haptic tick per changed step, the sound of each added hit while stopped.
4. Press play (listen). Expect the beat repeating in time with the project's click, the
   sounding step marked, the pads pulsing.
5. Undo eight times, redo eight times. Expect each tap and the whole drag as one step each.

Automated: `ProjectEditorDrumsTest`, `PadsViewModelTest`, `StepFieldGestureTest`,
`PadsMarksTest`, `DrumsEngineSyncTest`, `drum_scheduler_test`, `drum_trigger_test`. With the
owner: SC-001 (three people who have not seen the screen) and SC-002 (ten entries of the
reference beat on a 360 dp phone).

## 6. US2 — the beat is a track on my timeline (P1)

1. Go to Timeline while the beat plays. Expect no stop and no dialog, a "Drums" track at the
   end with the pads button where the arm toggle is on audio tracks, and one pattern clip with
   its miniature repeating to the project's end.
2. Tap "+ Track". Expect a menu with "Audio track" and "Drum track".
3. Select the pattern clip; drag its handle two bars shorter, then press "]" twice. Expect the
   end on bar lines, the change heard on release, one undo step each.
4. Choose "Duplicate", then double tap the copy. Expect Pads with the copy's pattern on show;
   change a hit; go back: only the copy's miniature changed.
5. Move the playhead into the clip and use the scissors; drag one half to another bar; try to
   drag it onto an audio track (it returns).
6. Close the project, open it again; expect everything as it was. Mute, solo, pan, gain and an
   effect on the drum track behave as on any track; the mixer shows its strip.

Automated: `TimelinePatternClipTest`, the additions to `TimelineViewModelTest`,
`PatternPlacementTest`, `PatternClipSpanTest`, the codec tests, `ShellPadsTest`.

## 7. US3 — easy on a phone, complete on a tablet (P1)

1. Pixel 6 Pro upright (360 and 411 dp wide): the eight pads, the overview, the 16 steps, the
   chips and the transport bar are visible together; nothing scrolls sideways.
2. The same phone sideways: steps in rows of eight; the overview gives way before anything
   else when the height is short. Set the project to 2/4: still the focus form, although the
   bar would fit in one row (the grid needs a window at least 480 dp tall).
3. Pixel Tablet sideways (1 280 dp wide, 1 184 beside the rail): the grid form, eight rows, the
   beats set apart; upright (800 dp): the focus form with larger pads. Rotate while a pattern
   plays: no interruption, the same sound, bar and mode. The iPad Pro 13-inch shows the grid
   sideways and the focus form upright in 4/4 (1 032 dp, 936 beside the rail); set the project
   to 3/4 to see the grid upright there (it needs 822 dp). The iPad Pro 11-inch held upright
   (834 dp) shows the focus form in 4/4.
4. A desktop window dragged across the threshold of data-model §5 for 4/4 (a window of about
   1 108 dp: 1 012 dp beside the 96 dp rail), then the project set to 2/4 (the grid from 632 dp
   of the sequencer's width) and to 5/4 (from 1 202 dp); the same window made shorter than
   480 dp: the focus form at any width.
5. The largest system font size: nothing clipped.

Automated: `PadsSizeMatrixTest` (twelve sizes, six signatures), `PadsLayout`'s table test,
`PadsControlsTest`.

## 8. US4 — build the beat against the song (P2)

1. With audio tracks playing, open Pads. Expect the playhead not to move; at the end of the
   repetition it is in, playback continues at that repetition's start (listen: no gap, no
   click, the other tracks faded for an instant, reverb tails ringing on).
2. Edit hits while it repeats. Expect each change in the same or the next pass.
3. Switch Loop off: playback runs on past the repetition. Switch it on again.
4. Press Play with the playhead outside the clip: it starts at the clip's start.
5. Choose another pattern in the picker during the repeat: playback moves to its clip when the
   sounding span ends (possibly one repetition later when it is chosen in the span's last
   200 ms). Then choose another pattern and at once another length for it: the same.
6. Lock the screen during the repeat: it goes on. Go to Timeline: playback runs straight on.
7. During the repeat choose "2 bars", then "1 bar", then a beat of another length, each at
   several places of the repetition and once just before its end. Expect no gap and no drop of
   the other tracks at any of them; a choice made just before the end may be heard one
   repetition later, which is right, while a gap is not (FR-057).
8. During the repeat change the tempo, and move the playhead with the transport bar's buttons.
   Expect what Timeline does at these two: the other tracks are interrupted for an instant and
   come back; the drums and the click keep their place, also when the repetition ends right
   after (FR-056).
9. While the clip's last bar repeats, tap "−" in the placement control, so that the bar no
   longer belongs to the clip: the bar that is sounding ends (once more at most), then playback
   continues at the clip's start; no gap (FR-055).
10. Pause during the repeat, choose another pattern, press Play: playback starts at that
    pattern's clip and its first repetition already repeats.

Automated: `repeat_span_test`, `repeat_wrap_test`, `repeat_heads_test`, `RepeatSpanTest`,
`ProjectSessionRepeatTest`.

## 9. US5 — choose the kit and shape the feel (P2)

1. Choose each kit while the beat plays (listen: the new sounds from the next hits, no click).
2. Set Swing to 50 % and to 100 %: every second step moves later, the grid's drawing does not
   change, the sounding mark follows the sound.
3. Change a sound's level; mute and solo sounds; tap a muted sound's pad (it is heard).
4. Play an open hat followed by a closed hat (the open one stops); a crash over a busy hat line
   (it rings on).
5. Level mode: tap hits through Normal, Accent, Soft; long press a hit for the menu.

Automated: `drum_voices_test`, `drum_kits_test`, `PatternClockTest`, `test_drum_kits.py`.
With the owner: whether the Studio kit is good enough (research R9 names the fallback).

## 10. US6 — longer patterns and variations (P2)

1. Choose "2 bars": the second bar is a copy of the first; chips "1" and "2" appear; the chip
   of the sounding bar is marked. Switch Follow on: the bar on show turns with the sound, but
   not while a finger is on the steps.
2. Choose "4 bars", edit bar 4, then "1 bar": the later bars are gone, one undo step each.
3. Change the signature to 3/4 and back to 4/4: the hits on steps 13 to 16 are hidden and
   return.
4. "Add pattern" from the picker: a new clip after the others by FR-015.

Automated: `PatternLengthTest`, `StepGridTest`, `PatternTest`, `PatternOnShowTest`.

## 11. US7 — start from a beat, and the quick tools (P3)

1. "Beats": eight styles for 4/4; choose one (heard at once while playing); undo restores the
   pattern and its length.
2. A sound's menu: "Fill" with "Every 2nd step", then "Clear".
3. "Clear pattern": every hit gone, "Pattern cleared" with "Undo".
4. Each of the other five signatures offers at least one beat.

Automated: `BeatPresetsTest`, `PatternFillTest`, `PadsViewModelTest`.

## 12. US8 — pointer, keyboard, screen reader, every window (P3)

1. Desktop emulator API 34 (no touchscreen): click toggles, press-and-drag paints, right-click
   opens the level menu and the clip's menu, the wheel scrolls the rows, the handle shows a
   resize pointer, every control shows hover and a tooltip.
2. Keyboard: Tab through the toolbar, the controls, the sounds, the steps (one stop), the chips
   and the transport bar; every key of the UI contract's §8; the modifier with 1 to 6; the
   shortcut sheet's "Pads" group; on Timeline Enter, "]", "[" and the duplicate chord.
3. TalkBack on the Pixel 6 Pro and VoiceOver on the iPhone 14: "Kick, step 5 of 16, on,
   Accent" with its actions; the pad, the level, the chips; a pattern clip on Timeline; nothing
   spoken as the playhead moves.
4. Reduce motion on: the sounding step is still marked; no pulse; bar and form change at once.

Automated: `PadsKeyboardTest`, `PadsSemanticsTest`, `PadsReduceMotionTest`, `PadsHapticsTest`,
the shortcut catalogue's tests; SC-010's journey passes on the device without a touchscreen.

## 13. US9 — stays in time and stays smooth (P3)

1. The measurements of §14 on the reference devices.
2. The load project: launch with `--es tembra.pads.load 1` (iOS: `--tembra-pads-load=1`), open
   Pads, play for two minutes while painting rows. Expect no audible break; afterwards the
   health file shows zero underruns, zero late hits, zero inexact passages (SC-008). On the
   Redmi Note 5 the overload notice may appear, on Pads, once; the app stays usable.
3. A project without drums: startup, memory and the earlier journeys as before (SC-012).

## 14. Measurements

Recorded on the Pixel 6 Pro and the iPhone 14 (and the Pixel 7 Pro and the Pixel Tablet where
a cable is at hand); results go to `specs/014-drum-sequencer/evidence/`.

| Check | How | Pass |
|---|---|---|
| Hits against the click (SC-004) | A project with one drum track (kick on every beat, Studio) and the click on; record the output for ten minutes; `tools/measure-drum-timing.py rec.wav --bpm 120 --signature 4/4 --steps "x...x...x...x..." --with-click --within 1.0 --json` | Every kick within 1 ms of its click; the last pass no later than the first |
| The two platforms (SC-004) | The two `--json` results through `--compare` | Within 1 ms step by step |
| Swing | The same with `--swing 50` and a hat on every step | Within 1 ms |
| The repeat (SC-005) | A 440 Hz tone clip on an audio track, a reverb on another, a two-bar pattern; 500 passes (about 33 minutes at 120 BPM, or 240 BPM and one bar for 8 minutes); `--tone 440 --passes 500` | No dip over 10 ms, no missing or doubled hit; `audio.inexactPassages` 0 |
| A pad's latency (SC-006) | `engine.padToSound` from a session plus the output latency in the health file; once per device, a second phone's microphone at the screen and `--taps` | At least 95 of 100 within 80 ms |
| The heads' build time (FR-057) | Loop switched on, and the pattern's length changed, at scripted distances from a span's end, with plain and with tempo-following clips; the session's log of arm times. Also: the time from a seek and from a tempo change to heads handed over (the 200 ms grace of ABI rule 15 must cover it), the time to serve what follows a tempo-following clip's head (inside the head's 341 ms), and the time of Play with a rule set | Under 200 ms on the reference devices, Play within 50 ms; recorded in `evidence/head-build.md` |
| The kits' load (FR-049) | A cold start, the demo project opened, Pads opened (the load starts with Pads); a cold start into a project with a drum track (the load starts with the project); the session's log of each load. Then, in the project with the drum track, a tap on a pad the moment Pads shows | Within 1 s on the reference devices; the tap is silent or sounds, never an error; recorded in `evidence/kit-load.md` |
| The download (SC-011) | The release APK and the iOS archive before and after | The kits add at most 3 MB |

## 15. Screenshots (FR-072)

`ScreenshotMatrix` on Android (`-e tembra.screenshots pads`) and on the simulators
(`TEMBRA_STATES` with the states of the UI contract's §11): the empty state; the focus form
upright, sideways, in Level; the grid form on the tablet sideways and the focus form upright
(the Pixel Tablet and the iPad Pro 11-inch simulator); a two-bar pattern; the kit picker;
Beats; 3/4 and 7/8; Timeline with a drum track and a selected pattern clip at compact and
expanded width; the largest font size. Tablet captures use a Demo copy; README images go to
`docs/screenshots`.

## 16. Performance

- Regenerate the baseline profile on the Pixel 6 Pro (`cd perf && uv run tracepulse profile
  generate --device pixel6`, which builds through the wrapper itself: §4), then `profile
  compare --device pixel6 --no-build --apk … --test-apk …` and `profile verify --device pixel6
  --apk …` on artifacts built through `gradle-run`; commit the profile and the coverage file.
  The generator's journey comes first (T145): `generate` uninstalls the app, so the lanes and
  the captures on that phone follow it.
- Before the pull request: one round per reference device with `--label 014-drum-sequencer`,
  on artifacts built through `gradle-run` (`--no-build --apk … --test-apk …`).
- After the merge: the labelled sessions of the performance contract (`--rounds 5`, on
  artifacts built through `gradle-run`) on every available device and simulator, the
  simulators as non-reference series (`--simulators`), every target that is not measured named
  with its reason; `tracepulse sync`, `tracepulse report --open`; the gates of that contract;
  the report is the pull request's evidence.

## 17. Skill review

At the end of each phase, the procedure of the skills contract's part B; the result in
`specs/014-drum-sequencer/evidence/skill-review.md`.

## 18. Stitch sync and the documents that follow

- With the owner's OK and after the look is accepted on a build: upload the phone focus form,
  the tablet grid form and Timeline with a pattern clip as new screens, hide the two concept
  screens, re-pull `design/stitch` (its README's steps), and note in `DESIGN.md` that hits use
  the active pad colour (the owner's decision of 2026-12-08, FR-070).
- `app/README.md` (the module map, the kit tool, the timing tool, the launch argument),
  `app/engine/README.md` (revision 12), `app/perf/README.md` (the `pads` journey),
  `CLAUDE.md` (the commands), `specs/009-timeline-arranger/contracts/project-document.md`
  (the version rule), `THIRD_PARTY_LICENSES.md` (Bundled sounds).
- The amendments the spec lists for specs 002, 009, 010 and 011 are made in those files.

## 19. Troubleshooting

- **No sound from the drums, the audio tracks play**: the kits are not loaded
  (`SessionState.kitsReady`); the health file shows late hits; look for a failed
  `loadDrumSound` in the log.
- **A project is listed as saved by a newer version**: an earlier build of the app is installed
  (`main` and this branch share `com.tembraaudio`); install this branch's build.
- **The repeat does not begin at the first end**, or a new pattern length is heard one
  repetition late: the heads were not ready (FR-057, research R11); the change takes effect one
  repetition later; `evidence/head-build.md` has the figures.
- **A pad is silent right after the app starts**: the kits are still loading (FR-049, up to a
  second after Pads first shows); `evidence/kit-load.md` has the figures.
- **A step does not answer a touch after a stopped UI test**: injected pointers left down
  (`adb shell dumpsys input`, `app/perf/README.md` § After a run that was stopped).
- **The grid form does not appear on a tablet**: the sequencer's area, which is the window
  less the 96 dp navigation rail, is narrower than data-model §5's threshold for the signature
  (1 012 dp for 4/4, FR-031's "about 1 010 dp"), or the window is under 480 dp tall. Every
  tablet held upright shows the focus form in 4/4 by the owner's decision.
- **A recording shows a steady drift of every hit**: the recorder's clock, not the app's; use
  `--with-click`, which compares the hits with the click of the same recording.
