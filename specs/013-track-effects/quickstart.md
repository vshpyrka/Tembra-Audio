# Quickstart: Track and Master Effects (feature 013)

Validation guide for the plan. Commands run from `app/` unless stated; every Gradle command
goes through the `gradle-run` wrapper with `--warning-mode all` (CI:
`-Ptembra.warningsAsErrors=true --warning-mode fail`). Contracts: [engine ABI
v9](contracts/engine-c-abi-v9.md), [the effects' sound and curves](contracts/effect-dsp.md),
[curve toolkit](contracts/curve-toolkit.md), [session](contracts/effects-session.md),
[UI](contracts/effects-ui.md), [perf](contracts/perf-instrumentation.md), [skills and
threads](contracts/skills-and-audit.md); entities in [data-model.md](data-model.md).

## 1. Prerequisites and the branch

- Branch `013-track-effects`, cut from `main` at `dd057318`, with constitution v1.3.6 on it.
  No other feature is in progress; merge `main` in first if it has moved.
- The toolchain of `app/README.md`: the Gradle wrapper, the default `Xcode.app`, the NDK and
  CMake the build pins; `cd perf && uv sync` for the pipeline; the SD card mounted for
  `tracepulse run` and `profile generate`; Python 3 for the oracle and the fixtures.
- Wired headphones for §8 (monitoring is refused on the speaker) and a loopback cable or
  interface for §9 where the device has one.

## 2. Every target and what runs on it (the owner's rule: name any target skipped)

The targets and their ids are those of `specs/012-mixer/quickstart.md` §2; check them on the
day (`adb devices -l`, `xcrun simctl list devices`), since the owner's phones may be attached
through the remote adb setup. No emulator is created for this feature (the owner's rule of
2026-11-10): a target that is missing is asked for or named as skipped.

| Target | Lanes and checks |
|---|---|
| Pixel 6 Pro (reference, `pixel6`) | device lane, screenshots at 360 / 600 / 840 dp via `wm density`, release build, perf session, the thread query, TalkBack, the listening and loopback steps |
| Pixel 7 Pro (reference) | device lane, release build, perf session by serial |
| Pixel Tablet (reference) | device lane, screenshots of the inline form with two columns, release build, perf session by serial |
| OPPO CPH2239, Redmi Note 5 | device lane, release build; the Redmi is the slow device for the overload notice (§13); no perf |
| Pixel 9 Pro Fold emulator | device lane, fold-posture screenshots, release build |
| Desktop emulators (`Tembra_Desktop_API37`, `Tembra_Desktop_API34`), one at a time | device lane, a free-form window resized across 600 and 840 dp with a card open, the pointer pass, the master's "FX" from the mixer's own window, release build, perf session on API 37 |
| iPhone 18 Pro, iPad Pro 13-inch, iPhone Duo simulators | `checkIos`, the screenshot matrix, release build |
| iPhone 14 (reference, `iphone14`) | release build, perf session, VoiceOver, the listening and loopback steps |

One Android target per sub-agent, serialised by the device lock; never touch a device while a
lane or a round runs.

## 3. Run conditions on devices (the owner's rules of 2026-10-25)

`tools/apply-device-run-conditions.sh <serial>` before any lane, capture or perf round on a
physical Android device (the OPPO is dimmed by hand); the iPhone 14 is dimmed by the perf
runner and silenced by hand; the Mac stays muted. Device UI tests run behind the black
`Theme.Tembra.DeviceTest` window. The only steps that make a sound are §5 to §9 where they
say "listen" and §9's loopback, announced before they start.

## 4. Build, test lanes, gates

| Lane | Command | Must show |
|---|---|---|
| Oracle | `python3 -m unittest discover -s tools/tests` | the oracle's own cases; both fixture files are up to date |
| Engine | `./gradlew engineHostTest` | the Catch2 lists of the ABI and DSP contracts; `engine_info_test` (9, `0.8.0`); `trace_shim_test` (63); `trace_poison` with the effects' real-time files; `effect_timing_test` inside its bounds |
| JVM | `./gradlew checkAndroidHost` | the `commonTest` lists of the curve, session and UI contracts; the codec golden; `PerfSectionCatalogueTest`; `PerfAnchorsCatalogueTest` (90); `IconAssetsTest`; `ThemeJsonParityTest`; `BaselineProfileCoverageTest` |
| Simulator | `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` (then the iPad and the Duo) | the same plus every `uiTest` class of the curve and UI contracts and the three `NativeAudioEngineEffects…` tests |
| Device | `tools/gradlew-device.sh <serial> checkAndroidDevice` per Android target | the same `uiTest` classes and engine tests |
| Perf | `./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`; `cd perf && uv run pytest` | the nine sections and two counters in the build; the pipeline with the `effects` journey |
| Compose report | `./gradlew :shared:ui:assembleRelease -PcomposeReports=true` | every new composable skippable; `RackUi`, `EffectUi`, `RackLayout`, `RackCallbacks` stable |
| Warnings | every command with `--warning-mode all` | zero |

Delegation as in feature 012: lanes, captures and per-device rounds to Sonnet-class
sub-agents, one target each, with §3 and the exact failing test names back.

## 5. US1 — an effect on a track (P1) and US4 — a chain (P2)

1. Open the demo project, play, choose "Effects" in the first track's menu: the settings open
   at the section; the music does not stop.
2. "Add effect" → Distortion: the card is open and on; listen: the track is distorted with no
   click. Turn Drive: the sound and the readout follow.
3. The card's switch off and on: plain, then distorted, no click. Undo twice.
4. Add a reverb; "Move up" on it; listen for the difference; undo. Add up to eight: "Add
   effect" is disabled and says why. Remove one: the message offers Undo; take it.
5. The rack's switch: the plain track; again: the same effects as before.
6. Go back, open Projects, reopen the project: the rack is as it was left.
7. `adb shell run-as com.tembraaudio cat files/projects/<id>/project.json` (or the simulator's
   container): `"effects": { "on": …, "chain": [ … ] }` after `"pan"`.

## 6. US2 — the curve and its motion (P1)

With one of each effect in a rack and the project playing:

1. Equaliser: drag node 3: the curve, the readout, the row and the knobs agree; pinch: the
   bump narrows. Double-tap the node: the gain glides to 0 dB.
2. Compressor: drag the threshold handle left and the ratio handle down: the meter moves, the
   marker rides the curve.
3. Distortion: tap Clip: the curve glides to flat tops, the sound switches at once. Tap Tube
   during the glide: it turns from where it is.
4. Reverb: drag the ring's end and the pre-delay marker. Delay: drag the first echo: it steps
   through the note values on the beat lines; change the project's tempo: the echoes follow
   without a click.
5. Undo five times: each curve glides back.
6. Turn on "Remove animations" (Android) or "Reduce Motion" (iOS): chips, presets and undo
   change the curve at once; drags and the meter still move.
7. Record a 120 fps screen capture of steps 1 to 3 on the Pixel 6 Pro and step through it:
   the handle is never more than one frame behind the touch indicator
   (`adb shell settings put system show_touches 1`).

## 7. US3 — the master (P2) and US5 — the doors (P2)

1. Open the mixer, tap "FX" on the master strip: the screen "Master"; add a compressor and
   lower its threshold; listen: every track tightens; the metronome's click is unchanged;
   the master volume still sets the level; Back: the mixer is open as it was and the master
   meter shows the result; the button reads "FX 1" and is lit.
2. On the Pixel Tablet: "Effects" in a track's menu: the inline form opens under the track
   with the cards in two columns; the mixer sheet, if open, closes. `e` with a keyboard does
   the same for the selected track.
3. The track menu reads "Effects · 2" for a track with two.
4. From the settings screen with the project playing, choose the Tuner: the question of
   feature 009.
5. On the desktop emulator: open the mixer in its own window, click the master's "FX": the
   main window comes to the front on the master's screen.
6. Resize a desktop window across 840 dp with a card open: the rack moves between the screen
   and the inline form, the card stays open. A handle held through such a change is the
   automated case of `TrackSettingsInlineRowTest`: it ends as a release with its value kept
   (FR-006).

## 8. US6 — playing through the effects (P2; headphones)

Arm a track that has a distortion and a delay, connect wired headphones, turn monitoring on,
open the track's effects and play: the instrument is heard through both; turn Drive while
playing. Record a take with the settings open; play it back; switch the distortion off: the
take is plain. With the speaker as the output monitoring is still refused (feature 010).

## 9. Measurements (SC-002, SC-003, SC-006)

- **SC-003** is proven without a device by §4's oracle, Kotlin and Catch2 lanes (the table at
  the end of the DSP contract).
- **SC-002** offline: `effect_presence_test`, the sweep cases of each effect's test and
  `effect_fuzz_test`; on the reference devices: listen to a one-second sweep of every knob of
  every effect and to each switch, add, remove and move while a 220 Hz tone and then the demo
  play; record the findings in `evidence/listening.md`.
- **SC-006**, alignment: `effects_renderer_test`'s click case (frames, exact). Monitoring: the
  loopback step of feature 010 with a rack of five on the armed track and two effects on the
  master: `tools/measure-take-alignment.py --monitor loopback.wav`, below 30 ms on both
  reference devices; into `evidence/latency.md`.
- **FR-023**: the oracle's level table for Drive; one listening pass that Drive does not
  change the loudness by much.

## 10. US7 — the gallery (P2)

`adb shell am start -n com.tembraaudio/audio.tembra.android.MainActivity --es
tembra.developer.view curve-gallery`; on the simulator `xcrun simctl launch "iPhone 18 Pro"
com.tembraaudio --tembra-developer-view=curve-gallery`. Drag a point, a handle and the curve;
watch the nearest point and the straight pieces; move the glide slider between a sharp corner
and a rounded one. A release build ignores the argument.

## 11. US8 — presets (P3)

Reverb → menu → Presets → Large Hall: the ring lengthens with a glide, the caption reads
"Large Hall"; turn Mix: "Custom"; undo: "Large Hall" again. The owner's listening pass over
all twenty-one presets is the design iteration's first task; a changed value is changed in
the DSP contract's table and the oracle, and the fixtures are regenerated.

## 12. US9 — windows, pointer, keyboard, screen readers; the screenshots

- Screenshots of FR-070 into `screenshots/android` and `screenshots/ios` with `NOTES.md`:
  iOS through `ScreenshotMatrix` (new states `effects-distortion`, `effects-eq`,
  `effects-compressor`, `effects-reverb`, `effects-delay`, `effects-rack`, `effects-picker`,
  `effects-master`, `effects-landscape`, `effects-inline`, `effects-largest-font`,
  `mixer-fx`, `curve-gallery`); Android by the capture script of the earlier features on the
  Pixel 6 Pro (360 / 600 / 840 dp), the Pixel Tablet, the fold and the desktop window.
- Pointer: hover every knob, handle, switch and chip (hover layer, tooltip); the wheel over a
  knob and over an equaliser node; a secondary click on a card; the values under the pointer.
- Keyboard: Tab through the section in the UI contract's order; arrows, Page Up and Down and
  Home on a knob and on a handle; `e`; undo and redo on the settings screen and the master's.
- TalkBack and VoiceOver: read a rack of two; adjust the equaliser's third node; hear the
  gain-reduction value on request.

## 13. US10 — load, the overload notice, threads, performance

1. Trial round: `cd perf && uv run tracepulse run --device pixel6 --label 013-track-effects
   --rounds 1 --no-publish --no-build --apk … --test-apk …`: both phases complete, every
   required section present, `audio.brokenOutput = 0`.
2. The load project by hand on both reference devices for ten minutes with a rack open
   (launch with the load argument of the perf contract): no dropout heard; the health line
   shows zero under-runs and a peak callback load under 70 % (SC-005).
3. The Redmi Note 5: add effects until the sound breaks up; the notice appears once; nothing
   is switched off.
4. `uv run tracepulse profile generate --device pixel6`; commit both profiles; `profile
   verify`; `profile compare --journeys effects` into `evidence/profile.md`.
5. The thread audit (skills contract §C): the construction table, the engine and facade
   tests, the `StrictMode` log during the device lane and a five-minute effects session, and
   after the merge the query of the labelled round; into `evidence/main-thread-audit.md`.
6. After the merge: the labelled sessions of the perf contract (`--rounds 5`) on `pixel6`,
   `iphone14`, the Pixel 7 Pro, the Pixel Tablet and the desktop emulator; `sync`; `report
   --open`; every onset explained in `evidence/perf-session.md`.

## 14. The skill review (skills contract §B)

At the end of every implementation phase, and once over the whole diff with the compose
report; findings and fixes in `evidence/skill-review.md`.

## 15. Stitch sync and the documents that follow

- Upload the built states (the five cards, the rack on a phone, the inline form on a tablet,
  the master's screen, the picker, the mixer with "FX") as new screens of project
  `12040171611712589599` beside the two "Track Effects Suite" screens; re-pull
  `design/stitch/screens.json` and `screens/track-effects/*`; add the "Effects" component
  entry to `DESIGN.md` (prose only); note the slugs in `design/stitch/README.md`.
- Amend, as the spec's "Where this feature sits" lists: spec 009 (FR-026, FR-035, FR-041,
  FR-042, FR-049) and its `contracts/project-document.md` (the two fields; rule 3's
  exception); spec 010 (FR-016: the monitored input passes the track's effects and pan);
  spec 012 (FR-011, FR-033); spec 002 (the assumption about Effects, superseded);
  `docs/research/kmp-code-architecture.md` (the `Effects` and `EffectDetail` keys, the
  destinations line); the `hostsTransport` comment in `Destination.kt`; `engine/README.md`
  (revision 9, the effects, the corrected mixer line); `app/README.md` (the effects, the
  fixture tool, the gallery's argument); `CLAUDE.md`'s command list.

## 16. Troubleshooting

- A card's curve does not move while a knob turns: the plot read the settings in composition
  instead of through the glide's `snapTo` (the plot tests' held-control case).
- A click on switching an effect: its presence ramp was snapped; `effect_presence_test`
  names the effect.
- A reverb cut at a clip's end: the track was not processed after its clip
  (`effects_renderer_test`, the ring-past-the-clip case).
- A panned mono track changes level when an effect is added: the strip took the balance law
  (`effects_renderer_test`, the panned case).
- The fixtures are stale: `python3 tools/make-effect-fixtures.py` and commit both files.
- The timing test fails on the host: the effects sources lost their `-O2` property
  (`engine/CMakeLists.txt`).
- The device lane collides with a perf round: one target at a time; wait for the lock.
