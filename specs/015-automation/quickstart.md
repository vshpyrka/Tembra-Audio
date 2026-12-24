# Quickstart: validating automation (feature 015)

How to prove the feature works, story by story, on every target. It is a run guide: what to build,
what to run and what must be seen or heard. Types are in [data-model.md](data-model.md), rules in
[contracts/](contracts/). Commands run from `app/` unless a path says otherwise.

## 1. Prerequisites and the branch

- Branch `015-automation`, in its own worktree, cut from `014-drum-sequencer` at `4432a3d4`.
  **Feature 014's code must be merged into this branch before any task of `app/` starts** (research
  R1): the engine header at revision 12, `Track.drums`, format version 2, the `pads` journey. The
  first task reads this plan's figures (revision 13, health at 80 bytes, version 3, 65 sections, 22
  counters, 87 catalogue lines) against the merged code and corrects them where 014 moved.
- The toolchain of `app/README.md`: the Gradle wrapper, the default `Xcode.app`, the NDK and CMake
  the build pins; `cd perf && uv sync` for the pipeline; the SD card mounted for `tracepulse run`
  and `profile generate`; Python 3 for the tools.
- For §14: a cable or an interface that records the device's output (loopback).

## 2. Every target and what runs on it (the owner's rule: name any target skipped)

Check the targets on the day (`adb devices -l`, `xcrun simctl list devices`). No emulator is
created for this feature (the owner's rule of 2026-11-10): a target that is missing is asked for or
named as skipped.

| Target | Lanes and checks |
|---|---|
| Pixel 6 Pro (reference, `pixel6`) | Device lane, the lane at 360 and 411 dp and sideways, screenshots, release build, perf session, TalkBack, the listening and loopback steps |
| Pixel 7 Pro | Device lane, release build, perf session by serial |
| Pixel Tablet | Device lane, three lanes open with the header column, the desktop window's resize across 600 and 840 dp, screenshots, release build, perf session by serial |
| OPPO CPH2239, Redmi Note 5 | Device lane, release build; the Redmi is the slow device for the load project (§13); no perf |
| Pixel 9 Pro Fold emulator | Device lane, a lane across fold and unfold, release build |
| Desktop emulators (`Tembra_Desktop_API37`, `Tembra_Desktop_API34`), one at a time | Device lane, the pointer and keyboard pass of §12 (API 34 has no touchscreen), a free-form window resized with a lane open and a point held, release build |
| iPhone 18 Pro, iPad Pro 13-inch, iPhone Duo simulators | `checkIos`, the screenshot matrix, the keyboard pass on the iPad, release build |
| iPhone 14 (reference, `iphone14`) | Release build, perf session, VoiceOver, the listening and loopback steps |

One Android target per sub-agent, serialised by the device lock; never touch a device while a lane
or a round runs.

## 3. Run conditions on devices (the owner's rules of 2026-10-25)

`tools/apply-device-run-conditions.sh <serial>` before any lane, capture or perf round on a
physical Android device (the OPPO is dimmed by hand); the iPhone 14 is dimmed by the perf runner
and silenced by hand; the Mac stays muted. Device UI tests run behind the black
`Theme.Tembra.DeviceTest` window. The only steps that make a sound are those marked "listen" in §5
to §13 and the loopback of §14, announced before they start.

## 4. Build, test lanes, gates

| Lane | Command | Must show |
|---|---|---|
| Tools | `python3 -m unittest discover -s tools/tests` | The automation oracle's own tests, `make-automation-fixtures.py --check`, `measure-automation.py`'s synthetic cases, the existing effect oracle and fixtures |
| Engine | `./gradlew engineHostTest` | The Catch2 list of the ABI contract; `engine_info_test` (13); the health struct at 80 bytes; `trace_shim_test` (87 names); `trace_poison` with the automation's real-time files; `automation_realtime_test`; `automation_render_timing_test` inside its bound; `effects_renderer_test`'s checksums unchanged |
| JVM | `./gradlew checkAndroidHost` | The `commonTest` lists of the document, toolkit and UI contracts; the demo golden unchanged and the automation golden; `PerfSectionCatalogueTest` (65, 22, 87); `PerfAnchorsCatalogueTest`; `AutomationAllocationTest`; `IconAssetsTest`; `ThemeJsonParityTest`; `BaselineProfileCoverageTest` |
| Simulator | `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` (then the iPad and the Duo) | The same plus every `uiTest` class of the UI contract and `NativeAudioEngineAutomationTest` (the bridge: arguments, refusals, the state record) |
| Device | `tools/gradlew-device.sh <serial> checkAndroidDevice` per Android target | The same `uiTest` classes and bridge test; `MemoryLeakTest` with a lane opened and closed and a nested screen left through "Show automation" |
| Perf | `./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`; `cd perf && uv run pytest` | The eight sections and two counters in the build; the pipeline with the `automation` journey and its phase |
| Compose report | `./gradlew :shared:ui:assembleRelease -PcomposeReports=true`, the report copied from `shared/ui/build/compose_compiler/` to `specs/015-automation/evidence/compose-report/` | Every new or changed composable skippable, or its exception explained in `evidence/skill-review.md`; `LaneUi`, `LiveValue` and `LiveSettings` stable |
| Warnings | Every command with `--warning-mode all` | Zero |

Every Gradle command an agent starts goes through `gradle-run`. `tracepulse run` and `profile
compare` are given the measurement artifacts built that way (`--no-build --apk … --test-apk …`),
and `profile verify` the release artifact; `tracepulse profile generate` starts the wrapper itself,
which makes it the one exception (plan, Complexity Tracking 6).

Delegation as in features 012 to 014: lanes, captures and per-device rounds to sub-agents, one
target each, with §3 and the exact failing test names back.

## 5. US1 — fade a track by drawing its volume (P1)

On a phone and a simulator, release builds, the demo project:

1. Choose "Automation" in the first track's menu. The row grows, the clips dim, a dashed line
   stands at the fader's value with the help line; nothing else on the screen moves but the rows
   below.
2. Tap the line twice. Two points appear, the second selected with its readout; the line is solid
   and tinted. The sound has not changed.
3. Drag the first point to the bottom. Its readout follows; the place label reads bar and beat.
4. Open the mixer at half height and play across the two points (listen). The fader moves with the
   playhead, its readout counts, and the level rises as drawn; the fader carries the filled dot.
   Move the fader by hand: it stays where it is put, its mark becomes a ring and the curve turns
   grey; the switch in the lane's header turns the automation on again.
5. Undo three times (the lane empties, then the dashed line returns), redo; close the lane ("…"
   carries a dot; the menu reads "Automation · 1").
6. Leave to Projects, reopen the project and play: the fade is there and the lane is closed.

Automated: `AutomationEditorTest`, `AutomationDocumentTest`, `TimelineAutomationTest`,
`AutomationLaneGestureTest`, the `automation` journey's steps 1 to 8.

## 6. US2 — record the moves of a fader or a knob (P1)

1. Add a Distortion to the first track. Hold a finger on its Tone knob without moving: the menu
   opens; choose "Record moves". A ring in the record colour surrounds the knob.
2. Play, turn the knob up over two bars and release, pause (listen while turning: the sound follows
   the knob as it does without automation).
3. The notice "Recorded: Tone, Track 1" shows; tap "Show": Timeline is in front with the lane on
   Tone and the written stretch in view. The knob is no longer armed and carries the dot; played
   again, it turns with its curve.
4. Count the points: a steady two-bar sweep has at most eight. Play the passage (listen): it sounds
   as it was played.
5. Undo once: the whole pass is gone and Tone is as it was.
6. In a lane's header on Volume tap "Record moves", open the mixer at half height, play and ride
   the fader: the curve grows in the record colour at the playhead while the old one turns grey.
7. Release with points ahead: the curve returns to the old one within a sixteenth note; release
   past the last point: the value holds.
8. During a count-in "Record moves" is unavailable and an armed setting is disarmed.

Automated: `AutomationRecorderTest`, `AutomationSpliceTest`, `ThinPointsTest`, `ControlMenuTest`,
the journey's steps 9 to 11.

## 7. US3 — easy and safe with a finger on a phone (P1)

On the Pixel 6 Pro at 360 dp (display size set for the check) with a curve of twenty points:

1. Scroll, fling, stop a fling and pinch with fingers that start on the lane, on the line and on
   points: the timeline moves and zooms, no point changes (the undo button stays as it was).
2. Tap away from the line: nothing is added and a selection clears.
3. Tap a point: it grows and the point bar takes the header's place. Drag it to the top and the
   bottom: it stops 12 dp inside the lane, the readout stays clear of the finger.
4. Step it with "+" and "−" by 0.5 dB; hold "Later": it repeats and stops at its neighbour.
5. Open a second track's lane: the first closes.
6. Turn the phone sideways: the lane is 112 dp, its strip stands in the track's place, and every
   control still has its 44 dp.

Automated: `AutomationLaneGestureTest` (SC-002's thousand gestures), `PointBarTest`,
`TimelineAutomationTest`.

With five people who have not seen the feature (the owner arranges it): a fade-in over four bars
within 60 seconds at 360 dp without instructions (SC-001); one minute of scrolling and zooming over
an open lane changes nothing (SC-002); a curve someone else recorded is found and removed within 60
seconds (SC-010). Four of five succeed; the notes go to `specs/015-automation/evidence/people.md`.

## 8. US4 — any knob of any effect, and the pan (P2)

1. On a track with a Reverb and a Parametric EQ open the lane and its list: "Volume", "Pan", then
   the two effects; open the equaliser: twelve settings, "Band 1 · Frequency" to "Band 4 · Width".
2. Choose Pan and draw a sweep from left to right; choose the reverb's Mix and draw a rise; choose
   band 3's Frequency and draw a sweep. The list now shows "Pan" with its dot and the two knobs
   under "Automated", each with its dot.
3. Play with the track's effects open (listen): the Mix knob turns, the equaliser's node travels
   along the plot, the reverb's curve changes, each with its dot, none eased behind the sound.
4. Hold a finger on the Decay knob and choose "Show automation": Timeline is in front with the lane
   on Decay, a dashed line, playback untouched.
5. Set band 3 to a cut: its Gain lane (if it has a curve) turns grey with "Not in use: this band is
   a cut".

Automated: `SettingListTest`, `LiveControlTest`, `AutomationMapperTest`,
`automation_effect_test.cpp`.

## 9. US5 — the hand still wins (P2)

1. On a track with a volume curve, play and move its fader (listen): the fader stays where the hand
   left it, the notice reads "Automation off: Volume, Track 1", the mark is a ring, the lane's
   curve is grey.
2. Tap "Turn on": the fader glides to the curve.
3. Move the fader again and undo once: the value and the switch come back together.
4. Switch the automation off and on in the lane's header while playing (listen): no click either
   way.
5. Choose a preset on an effect whose Mix has a curve: Mix's automation goes off only if the preset
   changes Mix; the curve is kept.
6. Choose "Clear automation": the curve is gone at once, the setting keeps the value it had, "Undo"
   brings the curve back.

Automated: `AutomationHandOverTest` (SC-009), `AutomationEditorTest`, `AutomationEngineSyncTest`.

## 10. US6 — shape the line (P2)

1. Draw a rise over four bars. Drag its bend handle up and down: the stretch bows both ways and
   never leaves the two points' values; double-tap the handle: straight.
2. Tap the bent line: the new point lands on the curve and the shape on both sides is unchanged.
3. Drag a point onto its neighbour: they share the place; play across it (listen): a sudden change
   without a click.
4. Hold a finger on empty lane and drag over three points: they are marked, the bar reads "3
   points"; move them down together, delete them, undo.
5. "Select all", then "−" four times: the whole curve steps down and stops at the foot.

Automated: `AutomationLaneGestureTest`, `AutomationEditorTest`, the `Bend` tests,
`automation_strip_test.cpp`.

## 11. US7 — fade out the whole song on the master (P2)

1. Choose "Master automation" in the toolbar's menu: a Master row appears after the last track with
   its lane on "Master volume", scale 0 to 100 %.
2. Draw a fall to 0 % over the last four bars; play to the end with the mixer open (listen): the
   master fader falls with it and the song fades to silence.
3. Hold a finger on the master's fader and choose "Show automation": the row is in view.
4. Close the lane: the row leaves. Reopen the project: the fade plays and no row is shown.

Automated: `TimelineAutomationTest`, `AutomationDocumentTest`, `automation_strip_test.cpp` (the
master).

## 12. US8 — pointer, keyboard, screen reader, every window (P3)

1. With a mouse alone (a desktop emulator, the iPad simulator): open a lane from the track's
   secondary-click menu, click the line twice, press and drag a point, hover for a readout, press
   and drag on empty lane to mark, click a point and click a later one with Shift held to mark the
   run without a drag, double click to delete, secondary click on the lane for "Add point here" and
   on a point for "Delete".
2. With the keyboard alone: "U", "N" twice with the playhead moved between, Tab to the lane, Left
   and Right, Up and Down, Shift with the arrows, Space and then Shift with Space two points on to
   mark a run, Delete, Escape twice. The shortcut sheet shows the "Automation" group.
3. TalkBack on the Pixel 6 Pro and VoiceOver on the iPhone 14: the lane reads "Track 1, Volume
   automation, 4 points, on"; each point reads its number, place and value ("Track 1, Volume
   automation, point 2 of 4, bar 9 beat 1, minus 6 decibels"); adjust one point's value, "Move
   later", "Add point after", and mark a run with "Select up to here" on a later point; a fader
   reads "automated". Nothing is announced by itself while the project plays.
4. Resize a desktop window across 600 dp and 840 dp with a lane open and a point held: the lane
   stays, the held point stays under the pointer, a second lane closes when the window drops under
   600 dp.
5. The screenshot set (§15).

Automated: `AutomationLaneKeysTest`, `AutomationLaneSemanticsTest`, `ControlMenuTest`,
`TimelineAutomationTest`.

## 13. US9 — true to the beat and smooth under load (P3)

1. `./gradlew engineHostTest`: `automation_timing_test` (places at four block sizes, chase, the
   repeat's wrap, the tempo), `automation_strip_test`, `automation_effect_test`.
2. Start playback inside a fade and after a jump of the playhead (listen): the level is right from
   the first sound; no click.
3. Change the tempo from 124 to 160 to 90 with a lane open: every point stays on its bar.
4. The load project (`adb shell am start -n com.tembraaudio/audio.tembra.android.MainActivity --es
   tembra.automation.load 1`; on iOS `--tembra-automation-load=1`): play for ten minutes with a
   lane open while a point is dragged now and then, on the Pixel 6 Pro and the iPhone 14
   (measurement builds, the `perf` build type and the `Perf` configuration: the only release-like
   builds that carry the load project), one of the ten minutes with the screen locked, then once on
   the Redmi. Zero underruns and starvation, `automationLate` 0, `automationCurvesMax` 33, peak
   callback load under 70 % on the two reference devices (SC-007); the Redmi's figures are
   recorded, not gated.

## 14. Measurements (loopback; announce before starting)

The measurement project is made by hand on each device and kept for the runs: 120 BPM in 4/4 and
one track on which the sine that `python3 tools/measure-automation.py --tone tone.wav` writes (two
bars, four seconds, of 440 Hz at −12 dBFS) is placed three times, at bar 2, at bar 6 and at bar 12.
The track's volume curve is placed with Snap on and the point bar, so that every place and value is
exact: two points at bar 2 beat 2, on 0 dB and on −24 dB (the sudden change one beat after the
first clip's start, for `--step`); two points at bar 5, on −24 dB and on 0 dB, a point at bar 6 on
0 dB and one at bar 8 on −24 dB (the fade over the second clip, for `--ramp`); two points at bar
11, on −24 dB and on −∞, a point at bar 12 on −∞ and one at bar 13 on +6 dB (silence to +6 dB in
two seconds under the third clip, the sweep of 012's check, for `--zipper`). Each recording holds
one clip, played from the bar before it, with the device's output recorded as feature 012's
loopback check records it (012 quickstart §8):

| Measure | Command | Bound |
|---|---|---|
| A two-bar fade from 0 to −24 dB | `tools/measure-automation.py --ramp ramp.wav --from-db 0 --to-db -24 --bars 2 --bpm 120` | Within 0.5 dB of the drawn curve at every tenth of a beat (SC-003) |
| A sudden change one beat after a clip's start | `tools/measure-automation.py --step step.wav --bpm 120` | Within 1 ms of the beat (SC-005) |
| A fast volume sweep under a 440 Hz tone | `tools/measure-automation.py --zipper sweep.wav --hz 440` | No step above a hand's (the figure of the same sweep made by hand in 012's check) |
| The two platforms | The `--ramp` figures of the Pixel 6 Pro and the iPhone 14 side by side | Within 0.1 dB (SC-003) |

The figures go to `specs/015-automation/evidence/loopback.md`.

## 15. Screenshots (FR-063, SC-012)

The captures of `automation-ui.md` §15 through `ScreenshotMatrix.kt` and `ScreenshotMatrix.swift`,
on the Pixel 6 Pro, the Pixel Tablet, the Fold emulator and a desktop emulator, and on the iPhone
18 Pro, iPad Pro and iPhone Duo simulators, into
`specs/015-automation/screenshots/{android,ios}/<device>/` with a `NOTES.md` per platform. Each is
read for clipped text, overlap and a control under 44 dp.

## 16. Performance

1. Build the measurement artifacts through `gradle-run` (§4).
2. `cd perf && uv run tracepulse profile generate --device pixel6`, commit the profile and the
   coverage file's new lines; `profile compare` and `profile verify`.
3. After the merge: the labelled sessions of `perf-instrumentation.md` (`--label 015-automation
   --rounds 5`) on the Pixel 6 Pro and the iPhone 14, by serial for the other devices,
   `--simulators` for the simulators; `tracepulse sync`, `tracepulse report --open`.
4. Write `specs/015-automation/evidence/perf-session.md`: the per-frame figures of `pointDrag`,
   `laneFrame` and `writeFrame` against the frame time, `editToSound`, the counters, the startup
   family and the earlier journeys.

## 17. Skill review

At the end of each phase, part B of `skills-and-audit.md`: the files, their owning skills, the
findings in `evidence/skill-review.md`, the fixes, the lanes; at the end the compose compiler
report.

## 18. Stitch sync and documents that follow

- After the owner has seen the lane on a device: upload the designed states (a lane with a fade,
  the point bar, the list, the Master row, the marks) to the Tembra Audio Stitch project by the
  upload workflow of `design/stitch/README.md`, re-pull, and add the lane's parts to `DESIGN.md`
  (FR-063).
- `app/README.md` (the module table: `core.automation`, `ui.automation`, `engine/src/automation`),
  `engine/README.md` (revision 13), `app/perf/README.md` (the journey), `CLAUDE.md` (the fixtures'
  generator, the measuring tool, the load argument),
  `specs/009-timeline-arranger/contracts/project-document.md` (the version rule),
  `docs/research/daw-internals.md` (automation as built: values by place, the correction).

## 19. Troubleshooting

| Symptom | Look at |
|---|---|
| A fixture test fails after a formula changed | `python3 tools/make-automation-fixtures.py`, commit both files; never edit them by hand |
| `effects_renderer_test` checksums differ | A path that should be behind "this target has an entry" runs without one; the checksums are never re-recorded |
| A control moves but the sound does not | `FakeAudioEngine`'s log in `AutomationEngineSyncTest`: was the curve sent, is the setting in use, is a hand holding it |
| A hand-over does not happen for a double tap to the default | The caller's `moved` set (`document-and-session.md` §5, rule 7) |
| A lane takes the timeline's scroll | The handler consumed before the slop on something that is not a selected point or a bend handle (`automation-ui.md` §4) |
| The strip's menu opens instead of the control's on a secondary click | `ControlMenuRegions`: the control's bounds were not registered |
| `automationLate` above zero | An effect's control tick was skipped: read `automation_effect_test` and the rack's chunking |
| A run stopped from outside leaves the phone without touch | `app/perf/README.md` § After a run that was stopped |
