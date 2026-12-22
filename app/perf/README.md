# Tembra Audio performance pipeline (`tracepulse`)

Rounds of performance measurements on real devices, a device-keyed history on the `perf-history`
branch, the step-fit detector with statistical confirmation, an informational gate and one
self-contained report for both platforms. Feature 007 (`specs/007-performance-pipeline/`); the
decisions are in its `research.md`, the contracts in `contracts/`.

## Provenance

Adopted on 2026-10-08 from the owner's trace-pulse (`/Volumes/External/Dev/trace-pulse`, commit
`34a84d801f3844c3baff611f2b6d087f5d4eac7f`, working tree with 29 uncommitted edits), `cli/tracepulse/`
and `cli/tests/`. Dropped: the `init` scaffolder and the NIA journey configuration. Kept unchanged: the
Skia step-fit detector, the Mann-Whitney confirmation with Benjamini-Hochberg, the status ratchet, the
test vectors. Extended with: the metric catalogue, round records and the history branch, the
device-keyed store, iOS collection, the gate, sessions, the device-grid report.

## Install

```
cd app/perf && uv sync
```

Python 3.12 through `uv` (`requires-python >=3.9,<3.14`, so the 2015 MacBook Pro's system Python
works too); dependencies PyYAML, scipy (`>=1.13.1,<2`, with `tests/test_mannwhitney_pin.py` pinning
the exact p-values trace-pulse validated under 1.13.1), perfetto 0.57.2 (its trace-processor binary
downloads on first use), Jinja2, jsonschema. None of it ships in the app.

## Device setup

- **Android (Pixel 6 Pro / 7 Pro)**: USB, `adb devices` shows `device`, Developer options on, stay
  awake while charging, manual brightness. The round itself pins the display to 60 Hz, turns airplane
  mode on, wakes the screen and dismisses a credential-less keyguard, keeps the screen on, and restores
  the first two when it ends. A PIN-locked phone is refused (unlock it first). Checks and limits:
  battery ≥ 50 %, temperature ≤ 35 °C (per-device override `battery_temp_max_c`, 40 °C on the Pixel
  6 Pro), ≥ 2 GiB free, JDK 21, Android SDK. A class leaves about 1 GB of traces (20 iterations), which the
  round pulls after the class: over USB in a minute or two, through an ssh tunnel to another Mac's adb (2026-11-09,
  0.6 MB/s) in close to half an hour; the pull window is 40 minutes, and a pull that fails or times out fails
  the round ("ran, but its output did not reach the Mac") instead of leaving a record without journeys.
- **iOS (iPhone 14)**: USB to the Apple Silicon Mac, paired, Developer Mode on, unlocked and awake. The
  first run installs two apps (the measurement build and the `TembraPerfTests` runner); the runner's
  profile must be trusted once on the phone (Settings → General → VPN & Device Management) or the round
  is refused with "not been explicitly trusted" (exit 2). A trusted phone denies a runner launch the
  same way for minutes at a time (2026-10-12: the same products denied at 11:37, launched at 11:41;
  denied at 12:14 and 12:15, launched at 12:21), so a round retries a denied journey twice, two
  minutes apart, before it refuses; the denied attempts' logs stay under the round as
  `xcodebuild-test-<journey>-attempt<n>.log`. The selected Xcode's iOS SDK must be at
  least as new as the phone's iOS: Xcode 26.6 (SDK 26.5) installs and launches the app on an iOS
  27.0.1 phone through `devicectl` but every XCUITest launch dies with CoreDevice error 10004 ("the
  process identifier of the launched application could not be determined"); `doctor` refuses the
  pairing (`xcode_supports_device`). Xcode 27.1, the default `/Applications/Xcode.app` since 2026-10-21,
  covers the phone; another installed Xcode is chosen with `DEVELOPER_DIR=/Applications/<Xcode>.app/
  Contents/Developer uv run tracepulse run …` (the Xcode version lands in the round's fingerprint).
  Thermal state (must be `nominal`) and battery (≥ 50 %) are checked inside the runner, because the
  host cannot read them; the network state is recorded on the round and never refused (turn Wi-Fi off
  before a session anyway).
- **Simulators**: every booted iOS simulator can run the same journeys (`--simulators`); their series
  are marked `simulator` and non-reference, gates stay inactive, and they produce no frames family.
  Android emulators are listed but discouraged (Google: "strongly discouraged" for benchmarks).

## Commands

All from `app/perf/` (or `uv run --project app/perf tracepulse …`). Non-interactive; configuration in
`app/tracepulse.yml` (unknown keys are an error).

```
uv run tracepulse devices                               # attached (adb, devicectl, booted simctl) + registry; marks new ones
uv run tracepulse doctor --device pixel6                # protocol checks only; exit 0 or 2
uv run tracepulse run --device pixel6 --label <feature> [--rounds 5] [--journeys startup,tuner] [--iterations 20]
                                                        # one round (or a session): doctor → build → install → warm-up →
                                                        # journeys → collect → record → publish → sync → analyze → report
uv run tracepulse run --device pixel6 --label <feature> --no-build --apk <app.apk> --test-apk <benchmarks.apk>
                                                        # reuse artifacts built elsewhere (an agent builds through the gradle-run wrapper)
uv run tracepulse run --device iphone14 --label <feature> [--size] [--no-build --xctestrun <path>]
                                                        # one `xcodebuild test-without-building` per journey (below);
                                                        # `--journeys` on iOS runs only those journeys' test classes; the windowing
                                                        # journey's menu and chord steps need a synthesized pointer (iPad) and ⌘ keys
                                                        # (iPad, any simulator), so a physical iPhone records the relayout section only
                                                        # badge short-iterations: XCTest dropped iterations whose signpost set differed from the first
uv run tracepulse run --device iphone14 --label <feature> --journeys effects --no-publish
                                                        # one journey alone, kept off the history branch: `effects` runs both its phases
                                                        # (recorded as `effects` and `effects-load`) and, on iOS, the two health passes
uv run tracepulse run --simulators --label <feature>    # every booted simulator, sequentially
uv run tracepulse run --device pixel6 --label release-baseline --build-type release      # SC-007 comparison (Android)
uv run tracepulse run --device iphone14 --label release-baseline --configuration Release # SC-007 comparison (iOS)
uv run tracepulse size --device iphone14               # archive + thinned export; cached per commit (minutes)
uv run tracepulse publish [--device <id>]              # push records a failed push parked under data/unpublished/
uv run tracepulse sync                                 # pull perf-history, rebuild data/tracepulse.db
uv run tracepulse analyze                              # detections (ratchet) + gate decisions over the rebuilt history
uv run tracepulse report [--open] [--out <file>]       # reports/report.html, self-contained
uv run tracepulse report --public --out <file>      # the page published on GitHub Pages: no host names, no home paths
uv run tracepulse status [--series [--label <label>] [--last N]]  # cache, unpublished records, branch state (+ CoV per series: one label, last N rounds)
uv run tracepulse inject R1 | revert R1 | revert --all  # the regression-injection self-test
uv run tracepulse profile generate --device pixel6      # baseline + startup profile from the journeys into androidApp/src/main/generated/baselineProfiles/
uv run tracepulse profile compare --device pixel6 [--with-full] [--journeys …] [--iterations N] [--no-build --apk … --test-apk …] [--resume <id>]
                                                        # one build, no profile vs shipped profile (+ fully optimised): data/comparisons/<id>/comparison.md
uv run tracepulse profile verify --device pixel6 [--apk …] [--build-type perf|release]
                                                        # the installed build carries, recognises and is compiled from its profile
```

`--json` on any command prints one JSON object on stdout (progress lines go to stderr) for a future CI job.

`--build-type release` on Android is the `perf` Gradle build type (release optimisations, profileable,
debug signing — what Macrobenchmark can install and trace) built with `-Ptembra.perf=release`, which
compiles the instrumentation out (`PerfBuild.PERF_ENABLED` false, no `TEMBRA_TRACING`); the plain
`release` type is unsigned and not profileable, so it cannot be measured. The round's record says
`build_type: release`. On iOS `--configuration Release` is the Release configuration itself (its
Gradle phase passes no `tembra.perf`), and the stress journey skips the absent "write engine health"
control.

Records carry no host name, no home path and no signing team, because `perf-history` is public. Before a record is stored or
published, every string in it is scrubbed (`tracepulse/scrub.py`): a path under the repository becomes
repository-relative (`app/perf/data/rounds/…`), any other `/Users/<name>/…` or `/home/<name>/…` becomes `~/…`, and
the host name, with and without `.local`, becomes the machine id. `machine.hostname` holds that id too:
`machine-` and eight hex digits of a hash of the Mac's hardware UUID (`/etc/machine-id` on Linux), the same on every
round from one machine, or `machine-unknown` when neither can be read. Records written before 2026-11-14 named the
Mac; that day the branch was rewritten once with the same scrub.

Since 2026-12-01 the scrub also takes out the Apple signing team. The Xcode project builds the device bundle
identifier as `${BUNDLE_ID}${TEAM_ID}`, so Xcode's and the phone's texts for a runner that cannot be installed or
launched name the team, and a failed round's `failure_reason` carried it (three rounds of October and one of
2026-11-30, masked at the branch's head on 2026-12-01; the commits before that still hold it). The team read from
`iosApp/Configuration/Config.xcconfig` becomes `<team>` wherever it stands, and so does the ten-character suffix of
any bundle identifier, which holds on a machine without that file. The failure texts a run prints go through the same
mask.

`report --public` drops each round's `machine` (the machine id) and the `artifacts` list (local paths of
traces). In every other string of the embedded data it replaces each machine's host name, with and without `.local`
(case-insensitive), by "build machine", and shortens `/Users/<name>/…` and `/home/<name>/…` to `~/…` (a bare
`/Users/<name>` becomes `~`). Other absolute paths, such as `/Volumes/…`, are left as they are. The public build
refuses to write the file (exit status 2, `refused: …`, naming what it found, not the text around it) when the
rendered page still contains `/Users/`, `/home/`, a machine value or its first host-name label. A local `report`
without the flag keeps everything. The published page is always built with `--public`; tests render the fixture
history with it and fail if the page contains `/Users/`, `/home/` or a round's `machine` value.

### Exit statuses

| Code | Meaning |
|---|---|
| 0 | success — gate flags never change it |
| 2 | refused: a device check failed before measuring; nothing stored or published |
| 3 | round failed: measurement started and did not complete; a `failed` record (no samples) is published |
| 4 | usage or configuration error (unknown device, two devices and none named, `--label` missing, unknown key) |
| 5 | publish failed: the record is kept under `data/unpublished/`; `tracepulse publish` retries |

### Where things live

| What | Where | In git? |
|---|---|---|
| Round records (source of truth) | branch `perf-history`, `records/<device_id>/<round_id>.json` | yes, append-only; never rebase or rewrite it (rewritten once, on 2026-11-14, to remove host names and home paths) |
| Worktree of that branch | `app/perf/.history/` | no |
| Derived cache | `app/perf/data/tracepulse.db` (rebuilt by `sync`) | no |
| Raw artifacts (traces, result bundles, logs) | `app/perf/data/rounds/<round_id>/` (~110 MB per Android round) | no — they stay on the producing machine |
| Session builds | `app/perf/data/sessions/<id>/` | no |
| Rendered report | `app/perf/reports/report.html` | no |
| Public report | `https://vshpyrka.github.io/Tembra-Audio/` (`index.html`, built with `report --public`) and `history-commit.txt`, the `perf-history` commit the page was built from | no — deployed by `.github/workflows/perf-report.yml` |
| Per-device lock | `app/perf/data/locks/<device_id>` | no |

The heavy folders under `app/perf/data/` (`rounds/`, `sessions/`, `comparisons/`, `profile-generate/`) may live
on another volume behind symlinks; the cache, the locks, `devicectl.json` and `injections.json` stay in `data/`
itself. On the owner's MacBook they sit on the SD card since 2026-11-02
(`/Volumes/External/Dev/tembra-audio/perf/data/<folder>`): `sync`, `analyze`, `report`, `status`, `devices`,
`doctor` and `size` work with the card out; `run`, `profile generate` and `profile compare` write a round, a session
or a comparison and need it mounted (with the card out `os.makedirs` fails on the dangling link with "No such file
or directory" before any device is touched).

The Android measurement build is `./gradlew --console=plain -Ptembra.perf=true :androidApp:assemblePerf
:perf-benchmarks:assemblePerf` (log kept under the round or session, never printed in full); the iOS one is
`xcodebuild build-for-testing -scheme TembraPerf -configuration Perf`.

## What a round measures

Six journeys on both platforms, same names: `startup` (cold), `tuner` (open, note readout, By Ear and
back), `metronome` (start, tempo up ×5, down ×5, stop), `timeline` (feature 009: Projects → the demo
card, wait for the waveforms, play eight bars, seek, pinch in and out, split the first clip, open and
close a track's settings, toggle the metronome twice; since design iteration D1, on a phone open the master
volume pop-up (`transport.masterPopup`), drag its slider a little, close it with a tap outside and undo the
change, and with the overview strip as the device's zoom control drag its window a quarter of its width and
back (inside `timeline.scroll`), then drag the strip up from its centre by a third of the screen height and back
down and double-tap it, waiting for the fit (inside `timeline.zoom`; the strip's gestures, 2026-11-11); then pause, skip to start; both D1 steps are skipped where their control is
absent), `recording` (feature 010: Projects → the demo card, add a track, arm it, switch monitoring on and
off, record one bar of count-in plus four bars, stop the take while playback continues, pause, undo twice,
skip to start; the runner grants the microphone first), `mixer` (feature 012: Projects → the demo card, play, open the
mixer sheet from the toolbar or the overflow menu, drag the first fader down by a third and back over a second each
way, turn the first knob 60 dp up and back, solo the second strip and back, mute the third and back, swipe the strip
row to its end and back, drag the master down by a quarter and back, close the sheet, undo until nothing is left,
pause, skip to start), `effects` (feature 013, in two phases. The first, on the demo: play, the first track's "…" →
"Effects", add a Distortion, turn Drive up by 60 dp and back over a second each way, tap Clip and Tube, add a Parametric
EQ and drag its third node round a loop for two seconds, add a Compressor and drag its threshold handle left and back,
add a Reverb and drag the ring's end out and back, add a Delay and drag its first echo across three note values and
back, move the Delay up and down again, switch each effect off and on, then the rack, Back, open the mixer, "FX" on the
master strip, add a Compressor, Back, close the mixer, undo until nothing is left, pause, skip to start. The second,
recorded as the journey `effects-load`: the 26-effect load project the measurement build builds on the launch's
request, `tembra.effects.load=1` on Android and `--tembra-effects-load=1` on iOS, once per install, opened from its
card; play, the first track's effects, the equaliser's second node dragged out and back for thirty seconds, pause; the
demo is then opened again, outside the measurement, so the journeys after it start on the project every journey
starts on. A build that builds no load project, the release baseline, skips the second phase. An attempt can follow
one that died half-way: before its first pass each phase puts its project as it needs it, removing through the
cards' menus whatever effects it finds on the demo's first track and on the master, or re-applying the load project's
first equaliser preset, and a pass that fails clears up after itself (on Android before it reports, by undoing its
steps; on iOS after the class's last test, through the cards' menus, since XCTest lets a stopped test drive the app
no further); the journey's taps wait for their control to stand still and check what they were for, see the note
in `journeys/Anchors.kt`), `pads` (feature 014, in two phases, the same steps on both platforms: the first, on the
demo: Projects, the demo, Pads with its empty state, "Add drum track", eight of the kick's steps while stopped, the
closed hat's pad and its row painted end to end, Play and eight passes of the repeat, four hits added and removed while
it plays, each of the four kits, Level and three hits changed, Swing to 50 % and back (through the overflow on a
phone), "2 bars" and the two bar chips, a beat from Beats, Loop off and on, then the Timeline while it plays: the
pattern clip's handle two bars shorter and back, the clip duplicated, the copy opened with a double tap; pause, undo
until the demo is as it was. Where the device shows the grid form (a tablet, a desktop window) the pass ends with one
turn of the device and back. The second, recorded as the journey `pads-load`: the load project, feature 013's eight
tracks with four full drum tracks, built on the launch's request, `tembra.pads.load=1` on Android and
`--tembra-pads-load=1` on iOS, once per install; Pads on its first drum track, Play, and for thirty seconds the kick's
row painted on and off every two seconds; pause, the strokes undone and the demo opened again outside the measurement.
A build that builds no load project, the release baseline, skips the second phase. Its sections are `pads.*`,
`timeline.patternClipDraw` and the engine's `engine.padToSound` and `engine.editToSound`; these two and
`pads.kitChange` end at the engine's word, which measurement builds watch for (`DrumsAckWatcher`), and
`engine.patternRender` is written by `drum_timing_test` alone; see
`specs/014-drum-sequencer/contracts/perf-instrumentation.md`) and `stress`
(since feature 012 on the 24-track stress
project the measurement build builds on the journey's request, `tembra.stress.tracks=24` on Android and
`--tembra-stress-tracks=24` on iOS, the demo's loops imported six times over through the import path, once per
install; on the demo when the launch built none: the project plays with the click on while the lane scrolls for
five seconds, a short take is recorded, the mixer sheet opens for five seconds of live meters with the lane still
scrolling, one fader drag and closes, the tuner cycle then takes the audio through the stop-and-leave dialog, the
metronome runs while the tuner listens; the engine's audio-health counters are written right after the mixer phase,
while the transport still owns the device (on Android the counter tracks keep their peak over the trace, since the
engine restarts them per stream session) — its duration stepped up at the 009 label boundary, as expected).
20 iterations each. The catalogue
(`tracepulse/catalogue.py`, contract `metric-catalogue.md`) names every series per platform with its unit,
source, gate default and screening gate; families marked non-comparable (startup, frames, memory,
cpu) never share an axis across platforms; sections and audio health are the same instrumentation
on both.

An iOS round's measured run is one `xcodebuild test-without-building` per journey, in the order `tracepulse.yml`
gives them (`orchestrate_ios.round_invocations`): the journey's XCTest class by itself, a further phase's test by
itself and left out of its journey's run, and before them, in a round of every journey, the tracing facade's two
self-checks. Each has its own result bundle (`<journey>.xcresult`), its own log (`xcodebuild-test-<journey>.log`,
written when it ends), its own attachments (`attachments/<journey>/`) and its own limit of 90 minutes; an invocation
that fails is run once more, as an Android journey is (its first attempt's bundle, log and attachments kept as
`<journey>-failed1`), and a second failure ends the round, with the journey in the failure's reason. Until 2026-12-01 the whole round was one
invocation of four hours, and on the iPhone 14 it did not hold: XCTest's measurement service
(`MetricMeasurementHelper`, which reads the signposts behind `measure(metrics:)`) has more to read the longer its
runner has lived. The windowing journey took 13.5 minutes as a run's first test (2026-11-30) and 60 as its second
(2026-12-01), 44.6 of them waiting for the app to be idle; and in all three full rounds of those two days the
effects journey's load phase stood still at its first Play, two to three hours in, until its one-hour allowance
ended it, with a `cpu_resource` report of the service at 99 % of a core each time (the phone's reports:
`xcrun devicectl device info files --device <udid> --domain-type systemCrashLogs`). The same phase alone, in a fresh
invocation, passes in 21 minutes. No full round of ten journeys had finished in the four hours.

A journey whose twenty iterations do not end inside a test's hour (`TembraPerf.xctestplan`) on the iPhone 14 runs
them in parts (`orchestrate_ios.JOURNEY_PARTS`: the timeline journey and the pads journey's first phase, two parts
each since 2026-12-16): its test in that many invocations, one after another, named `<journey>-part<k>` (bundle, log,
attachments), each asked for its share of the iterations through the runner's environment
(`TEST_RUNNER_TEMBRA_PERF_ITERATIONS`, written at the top of its log). Their measurements are joined in order into
one test of twenty before collection (`collect_ios.join_parts`); a section some part has no measurement of is left
out of the journey with a warning, and a part that fails twice ends the round as a journey does. On 2026-12-15 an
iteration took about 225 s there for the timeline journey and 202 s for the pads journey's first phase (XCTest reads
its signposts for 70 s after each pass), about 75 and 72 minutes for twenty with the first launch.

Every invocation launches the test runner anew, and the phone may answer a launch with "Enter iPhone Passcode for
XCTest: Enable UI Automation" (after an iOS update, and again some hours after the passcode was last entered:
seventeen on 2026-12-02, in a round's ninth invocation). The runner gives up after a minute ("Timed out while enabling
automation mode"). Only a person at the phone can answer, so the invocation waits: it runs again every five minutes
for up to twelve hours and prints "the phone asks for its passcode to enable UI Automation (<journey>)" each time;
the round goes on from that journey once the passcode has been entered, and fails only if nobody came. A session of
several rounds takes most of a day: enter the passcode shortly before starting one.

What each platform can and cannot check: Android enforces the whole device protocol from the host
(battery, temperature, 60 Hz, airplane mode, awake, unlocked); iOS checks thermal state and battery
inside the runner, cannot pin the refresh rate or set airplane mode, and records the network state
instead of refusing. The iOS checks are made at each test's start, and a long test leaves the phone
warm for the next (the effects journey's two phases on the iPhone 14, 2026-11-29), so a test first
gives a phone that is not `nominal` time to cool, with the app closed (up to twenty minutes a test
and forty a run, `Preflight.waitUntilCool`), and refuses only when it is still warm after that;
charge the phone before a round, a battery that charges from low warms it too. Android frames are per-frame percentiles (Macrobenchmark); iOS frames are
hitch-based (`XCTOSSignpostMetric` animation intervals) and exist only while the interval holds
frames: the metronome's `tempoChange` is a 0.1 ms state update with no drawn animation on iOS, so its
hitch columns report zero frames in every iteration and the collector drops the family with a warning
instead of publishing a 60 fps "deficit" (the first phone round, `20261011T165432Z`, carries that
artefact; records are never rewritten). The family returns when a journey's interval spans a real
animation. `startup.ttfd_ms` is app-declared on Android (`ReportFirstContentDrawn`) and OS-defined on
iOS. An iOS journey's `journey.duration_ms` is mostly XCUITest's own cost (about a second per element
query on a Compose tree), which is why the metronome journey reads 22 s on the phone against 1.9 s on
the Pixel; it is stable, and comparable only with itself. End-of-journey memory (`memory.end_kb`) is
resident anonymous memory on Android (`MemoryUsageMetric(Last, RssAnon)`) and the physical-memory
delta on iOS. It was the ART heap size until 2026-10-11: the noise baseline showed that value swinging
9–46 MB inside a round and 4–16 % between round medians — it measures when GC last ran, not the app —
so the catalogue entry carries `since: 2026-10-11T20:10:00Z` and the cache loads the Pixel's series from
there (the records keep the old values; a `since` is how a source change avoids showing as a step).

What XCTest delivers of a section, seen on the iPhone 18 Pro simulator with the effects journey on 2026-11-23 (a
Perf build, the app's own signposts recorded beside the run with `xcrun simctl spawn <udid> log stream --signpost
--predicate 'subsystem == "audio.tembra"'`): the app emitted every section the journey exercises (`transport.play`
once, `timeline.rackOpen` once, `timeline.knobDrag` twice at 817 ms, `timeline.curveDrag` ten times at 366–430 ms,
`timeline.effectAdd` twelve times, `timeline.cardMove` four times, `timeline.masterRackOpen` once), and the result
bundle held one measurement per section of **one** interval, not their sum (`timeline.curveDrag` 0.383 s, the
equaliser's), and **none** for the three sections whose only intervals lay in the iteration's first ten seconds
(`transport.play`, `timeline.rackOpen`, `timeline.knobDrag`); an earlier run without the log stream beside it
measured `timeline.curveDrag` at 0.417 s, the length of the compressor's and the reverb's drags more than twenty
seconds in, where the equaliser's four came first at 0.30 s each. Why the early ones are lost was not found. So on iOS a `section.<name>.sum_ms` of a journey that repeats a section is one occurrence, and a
long journey's early one-shot sections may be absent. The iOS collector therefore requires of the effects journey
the six sections it emits again later and reports the two early ones when they are absent
(`collect_ios._EXPECTED_SECTIONS`); the iPhone 14 has not been asked yet whether it does the same. The iOS frames
family has the same limit of one: a journey with several animation sections (the effects journey's `curveDrag`,
`knobDrag` and `curveGlide`) keeps the hitch columns of whichever the result bundle lists last.

A record's `build.type` names the build measured (`perf` / `release`; `Perf` / `Release` on iOS). Only
the measurement build compiles the tracing facade in, so a `release-baseline` round publishes no
`section.*` series: Macrobenchmark reports an absent trace section as 0, and the first two release
rounds on the Pixel (`20261011T204339Z`, `20261011T205838Z`, before the type was recorded) carry those
zeros in their records; the cache ignores the sections of a record without a type in which not one
section was hit, so they never reach a chart or a gate baseline (they did once: the +65 % stress
`modeSwitch` flag on the first round of the second noise session was measured against them).

On a phone a round ends with the audio-trace pass: the app is launched with `devicectl`, `xctrace
record --instrument 'Audio Client' --instrument 'Audio Server' --all-processes` records the HAL
system-wide for 75 s (never `--launch`, which hung in spike 3), and `AudioTracePass` drives one
unmeasured stress journey on the running process; `audio.trace`, `audio-ioproc.xml` and
`audio-io-cycle-client.xml` land under the round and `audio.ioproc_p99_us` (advisory) joins the
stress journey. The measured run never names that class. System-wide rather than `--attach <pid>`, the
spike-3 design: the Xcode 27.1 beta's xctrace finds no process on the iOS 27.0.1 phone by pid or by
name ("Cannot find process for provided pid", every R1 round of 2026-10-12), and an attached
recording with Xcode 26.6's xctrace (which does attach) reaches only the first 10 s of the HAL's
stream. Neither fills the client-side `audio-hal-client-io-cycle-ioproc` table under the real
journey, so the series comes from the HAL server's `audio-hal-io-cycle-client` view of the same
interval (the client I/O-proc as audiomxd times it, ~100 cycles/s). That table names no client on
iOS 27 ("Unknown"), so the pass trusts that the app is the phone's only HAL client — the phone is
otherwise idle during a round. The Xcode 27.1 release's xctrace (2026-10-26) attaches by name
(`--attach 'Tembra Audio'`, a 5 s Time Profiler recording) but still not by pid; whether an attached
HAL recording now covers a whole journey is untested. The two audio instruments alone make 35 MB of
75 s; the `Audio System Trace` template's kernel instruments made 0.5 GB and a full disk refused to
save it.
The first rounds with the pass in this shape (`20261012T093131Z` and `20261012T101350Z`, the last two
R1 rounds): `AudioTracePass` passed under the recording both times, 37.4 and 36.5 MB traces, an empty
client table beside 10 230 and 8 452 server cycles, cycle medians 772 µs and p99 1 547 and 1 976 µs
(max 3.2 ms). The HAL cycles every 5.0 ms on this phone (240 frames at 48 kHz, from the table's
`start` column), so the I/O proc takes 15 % of its budget typically and 30–40 % at the p99 while the
stress journey runs the tuner and the metronome together. Two values make no baseline yet: the gate
reports the series `inactive` until five clean rounds carry it.
Until 2026-10-12 every `devicectl … process
launch` on the phone was refused — `--device` came after the bundle id, where devicectl reads
arguments for the app — and `process terminate` was given `--pid-or-name`, which this devicectl does
not have; both failed silently, so no phone round before the R1 session had a warm-up launch (the
startup median of 20 launches did not notice) and the first R1 round's audio-trace pass could not
start. `--device` now precedes the positionals and the warm-up terminates the pid devicectl reported.

Known Macrobenchmark behaviour (seen on the Pixel, round `20261008T175034Z`): single metrics (memory,
trace sections, frame count) come back with fewer runs than iterations (15 of 20) while the sampled
frame metrics keep all 20; Macrobenchmark intersects single metrics per iteration and drops the
iterations where one is missing. Records keep each metric's real samples and declare the journey's
iteration count.

## Reading the report

`#/` is a grid of device cards (platform, model, `simulator` / `non-reference` badges, last round and
label, open gate flags, onsets in the last session, a one-line headline). A card opens
`#/device/<id>`: one chart per series grouped by family, median line with the interquartile band,
dashed label boundaries (the feature each round ran under), onset markers by status (confirmed ●,
suspect ○, first hint ◌, improved ▼, environment-suspect band), gate flags ◆ with the limit line of
their comparison window, fingerprint changes (OS version, network state) as dashed lines, one sentence
under each chart, the rounds table and "What changed". A chart's "open" goes to
`#/device/<id>/<series>`: the per-round distributions, the detection record and the catalogue note.
The report is one self-contained file (771 314 bytes at 32 rounds across three devices, about 24 kB per
round: per-round aggregates and decisions, never samples) that makes zero network requests and works
from `file://` with the network off (checked in Chrome's developer tools, quickstart §4). The 1 % gate
experiment on 2026-10-11 (`gate.limits_pct` journey.duration_ms and memory.peak_kb at 1 for one round,
`20261011T201444Z`) exited 0, printed `gate: 3 above limit — …` and put the three flags at the top of
the grid; the limits went back to the catalogue defaults afterwards.

The front page opens with "Since the last feature" (2026-11-13), above the device grid. For each reference
device (simulators are left out: their numbers are not a performance reference) it compares the device's newest
feature with the one before it, over succeeded rounds only. A grid has one row per device and one column per
journey; a cell says how many series got worse and by how much at most (`▲ 3 worse, up to +12 %`), how many got
better, "same", "test changed" (the journey's sections differ between the two features) or "no rounds to compare".
Below it, "What got worse" lists each worse series, largest change first, with the plain title, before and after
in readable units, a sparkline of the round medians and, opened, a chart of every iteration; "What got better" is
the same list, collapsed. Since 2026-10-17 (commit `30c1fb25`) the startup journey measures Timeline, the start
destination, where it measured Home before, so a startup "worse" against features measured before that date is
mostly a different screen: on 2026-11-14 that is the Pixel 7 Pro's startup cell (`010-recording` against
`baseline-profiles`), and "Startup from Home to Timeline" at the end of this file splits the rise by phase. The
overview cannot mark startup "test changed", because startup has no sections.
Injected (self-test) rounds and the experiment labels (`report.experiment_labels` in `app/tracepulse.yml`) are
left out of the overview.

The same page is published at https://vshpyrka.github.io/Tembra-Audio/ (built with `report --public`) by
`.github/workflows/perf-report.yml`: on a manual run, on a push to `main` that touches `app/perf/`,
`app/tracepulse.yml` or the workflow, and every hour at minute 17. A push to `perf-history` cannot start it (GitHub
reads workflows from the pushed branch, and that branch holds records only), so the hourly run picks up new rounds:
it compares the head of `perf-history` with `history-commit.txt` on the deployed site and stops when they match.
Manual and push runs always build.

The gate (`gate.py`): per metric, the change of the round's median against the median of the last N
clean rounds (N = `gate.clean_rounds`, 5) in the worse direction, against the catalogue limit
(overridable in `tracepulse.yml`). `above_limit` is a notice in the output and the report, never a
failure; `inactive` names its reason (fewer than N clean rounds, simulator series, disabled); improvements
are never flagged; a clean round succeeded without a `noisy`/`thermal` badge and outside an
environment-suspect group — a gate flag does not make a round unclean. A flag reads in its limit's own
terms: `+18 % (limit 15 %)` for a percentage limit, `+2.5 ms (limit 2 ms)` for an absolute one (frame
overrun, hitches, audio flags); the percentage is taken against the magnitude of the baseline, so a
rise from −0.5 ms to +2 ms is positive. The first live flag was exactly that: Pixel `noise-baseline`
round 8, stress `frames.overrun_p90_ms` +2.5 ms over its 2 ms limit, back within limits in round 9.
Two refinements came out of the noise sessions (catalogue `floor_abs`, `gate_scale_pct`): a
percentage limit on a section flags only a change of at least 1 ms (the stress journey's `tuner.load`
section is 0.03 ms on the iPhone and swung +22 % between rounds), and the absolute overrun limit grows
to 25 % of the baseline when the baseline is large (the tuner journey's overrun P90 is the mode-switch
frame, 48–59 ms across 23 Pixel rounds, which the 2 ms limit flagged every third round); the record's
`limit_abs` is the limit that applied, so the chart's limit line is still the real one. The iPhone
session added two more: the audio callback durations (2–17 µs in an engine that renders nothing yet;
`last_callback_us` swung +175 % between rounds) flag only a change of at least 100 µs, 2 % of the 5 333 µs
budget at 256 frames; and a percentage of a zero baseline was no limit at all — from 0 the gate could
never flag the first xrun — so from 0 any rise past the floor flags, in absolute terms. The detector's
screening gate honours the same floor: the iPhone card's headline had been "last audio callback duration
got 50 % slower (first hint)" for a 2 → 3 µs step.

## Adding a journey, a section, a counter

1. **Section**: add `<ENUM_NAME> <family> <family.camelName>` to `app/shared/engine/perf-catalogue.txt`
   and the entry to `PerfSection` (or `PerfCounter`); run
   `./gradlew :shared:engine:generateTraceNames -Ptembra.updateTraceNames=true` and commit the header;
   wrap the non-composable work (`PerfTrace.section(PerfSection.X) { … }`, `animation` for
   scroll/zoom, `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_X)` in the engine's non-real-time code); list the
   name under the journey that exercises it in `perf-benchmarks/.../PerfMetrics.kt` and
   `iosApp/TembraPerfTests/Metrics.swift`. The parity test and the poison test keep enum, catalogue,
   header and the real-time path honest. Never from the audio callback.
2. **Anchor**: a `testTag` on the control, named in `PerfAnchors` (`:shared:ui`), mirrored in
   `perf-benchmarks/.../journeys/Anchors.kt` and `TembraPerfTests/Anchors.swift`.
3. **Journey**: a class in `perf-benchmarks/.../journeys/` + a benchmark class, a struct in
   `TembraPerfTests/Journeys/` + a test case, the name in `tracepulse.yml` `journeys:` and
   `config.DEFAULT_JOURNEYS` (before `stress`, which runs last: its project then sorts first in Projects), `catalogue.JOURNEYS_MEASURED`, `orchestrate_android.BENCHMARK_CLASS_OF`,
   `orchestrate_ios.JOURNEY_TEST_CLASSES`,
   `collect_android._JOURNEY_OF_CLASS` / `_REQUIRED`, `collect_ios._TEST_JOURNEYS` / `_REQUIRED_SECTIONS` and its `order`,
   `report._JOURNEY_ORDER`, `overview.JOURNEY_ORDER`, the two JSON schemas' journey enums, `PerfMetrics.sectionsOf` and
   `Metrics.sections(of:)`, and the pytest fixtures that enumerate journeys (feature 009 did this for
   `timeline`, feature 010 for `recording`, feature 012 for `mixer`, feature 013 for `effects` and feature 014 for `pads`; the list above is
   complete, and `test_catalogue.test_every_table_names_the_effects_journey` walks it). One journey definition, several
   registrations (feature 008, spec FR-002): the same journey class is also run by
   `BaselineProfileGenerator.journeys()` and gets its own test in `ProfileComparisonBenchmark` (named after
   the journey; add the method to `collect_android.COMPARISON_METHODS` and the benchmark to
   `tests/fixtures/profile/gen_profile_fixtures.py`). When the journey visits a new
   primary destination, append `<label> <class descriptor>` to `androidApp/baseline-profile-coverage.txt`
   and regenerate the profile in the same feature.
4. **A further phase of a journey** (feature 013's `effects-load`: the same journey on another project, from a launch
   of its own): a second test in the journey's benchmark class and in its XCTest class, each with its own launch
   argument and its own trace section; the phase's name under its journey in `catalogue.JOURNEY_PHASES` and in
   `catalogue.JOURNEYS_MEASURED`; its test method in `orchestrate_android.PHASE_METHOD_OF` (a journey with phases
   runs one `am instrument -e class <class>#<method>` per phase, each with its own window, retry, cooldown and pull
   directory `<class>-<method>`); `collect_android._PHASE_OF_METHOD`, `_JOURNEY_SECTION` (the trace section, whose name
   cannot carry the phase's hyphen) and `_REQUIRED`; `collect_ios._TEST_PHASES` (from which the iOS round also learns
   the test to run by itself for the phase), `_REQUIRED_SECTIONS` and `order`;
   `report._JOURNEY_ORDER`, `overview.JOURNEY_ORDER` and the round record schema's journey enum; `PerfMetrics.sectionsOf`
   and `Metrics.sections(of:)` under the trace's name (`effectsLoad`). A phase is recorded as a journey of its own, so
   every series of it keeps its catalogue key; it is never named in `tracepulse.yml` or `--journeys`, it runs, is
   collected and is reported with its journey. A phase that reads the audio counters joins `catalogue.AUDIO_JOURNEYS`
   and, on iOS, gets a test in its journey's health-pass class (`EffectsHealthPass`, `PadsHealthPass`) and an entry
   in `orchestrate_ios.HEALTH_PASS_TESTS` (see "Audio-thread health"). A phase that opens another project ends by reopening the demo, outside its measurement.

## Every feature instruments itself (FR-022, constitution)

Every feature after this one that adds a user-facing interaction or an engine path adds, **in the same
feature**, its performance instrumentation: catalogue sections for its main interactions, journey
anchors, a benchmark journey (new or an extension of an existing one) on both platforms, and any
audio-health counters it needs. Its specification declares which journeys and sections it adds; its
plan and tasks include them. After it merges it is measured with a labelled session on each available
device, and that session's report is part of the pull-request evidence:

```
uv run tracepulse run --device pixel6 --label <feature> --rounds 5
uv run tracepulse run --device iphone14 --label <feature> --rounds 5
ssh <mac2> 'cd …/app/perf && uv run tracepulse run --device <serial> --label <feature> --rounds 5'   # Android from the 2015 Mac
uv run tracepulse sync && uv run tracepulse report --open
```

A single round only attributes an onset to the feature; confirmation needs the detector's later rounds,
so sessions of five are the practice.

A feature that adds a primary destination, a journey or a main interaction also **regenerates the baseline
profile in the same feature** (`uv run tracepulse profile generate --device pixel6`, feature 008, spec FR-012)
and commits the two regenerated files; a feature that adds a destination the journeys visit appends it to
`androidApp/baseline-profile-coverage.txt` first, so the host lane's coverage check names it until the
profile covers it. Regeneration is never part of a round.

## Baseline profiles (feature 008)

A **baseline profile** is the list of the app's hot code paths (startup, the primary destinations, their
interactions) that ships inside the Android app as `assets/dexopt/baseline.prof`; ART compiles those paths
when the app is installed, so the first launches are fast instead of the tenth. The **startup profile** is the
subset recorded during cold start; R8 uses it to lay the startup classes out together in `classes.dex`. Both
are generated from the pipeline's journeys, committed as text, and shipped by every release-like build
(`release` and the `perf` measurement build), which are shrunk with R8 since this feature. The debug build
carries no profile and is not shrunk. iOS has no equivalent and is untouched.

| What | Where |
|---|---|
| the two profiles (generated, committed, never edited by hand) | `androidApp/src/main/generated/baselineProfiles/baseline-prof.txt`, `startup-prof.txt` |
| the coverage rule the host lane checks (`BaselineProfileCoverageTest`) | `androidApp/baseline-profile-coverage.txt` — `<label> <class descriptor>` per line |
| the keep rules of the shrunk build, each with its reason | `androidApp/src/main/keepRules/tembra.keep` |
| the generator and the comparison class | `perf-benchmarks/.../BaselineProfileGenerator.kt`, `ProfileComparisonBenchmark.kt`, `CompareState.kt` |
| comparison outputs and generation logs | `app/perf/data/comparisons/<id>/`, `app/perf/data/profile-generate/<id>/` (git-ignored) |

The three commands share the registry, the device protocol (`doctor`), the measurement state of a round
(airplane mode, pinned refresh rate, screen on — restored afterwards) and the build step, and they **never**
write to the history, the records, the store or the report. Exit statuses: 0 done; 2 refused (a check
failed, nothing ran); 3 failed (started and did not complete; `generate` restores the committed files);
4 usage. A round never generates or evaluates a profile: rounds keep measuring the fully optimised state.

**Generate** — `uv run tracepulse profile generate --device pixel6` (about 3 minutes on the Pixel 6 Pro; needs
API 33+ on a non-rooted device). It backs the two files up, runs
`./gradlew -Ptembra.perf=true :androidApp:generateBaselineProfile` with `ANDROID_SERIAL` naming the device
(the plugin builds and installs the `nonMinifiedRelease` app, drives `BaselineProfileGenerator` until three
iterations add no new rule, merges, and writes the files), then runs the coverage test; on any failure the
backups come back byte for byte and the output names the failing step and the Gradle log. The generator
grants the microphone itself, and on Android 13+ notifications, which the metronome asks for on its first Play (the plugin's install grants neither, and AGP uninstalls the app afterwards); a round's install step grants both too.
**When to regenerate**: when the startup path, a primary destination, a journey or a main interaction
changed, and before a release. **When to commit** the regenerated files: when covered code changed; a
regeneration on an unchanged app differs only in order and in timing-reached rules (0.2–0.8 % of the lines
on 2026-10-12) and is not committed.

**Verify** — `uv run tracepulse profile verify --device pixel6` builds the `perf` APK (or takes `--apk`),
checks it carries `assets/dexopt/baseline.prof` and reports its share of the APK (budget 3 %, FR-013),
installs it, launches once, waits five seconds, and reports whether the device *recognised* the profile
(the installer's broadcast: result 1 installed, 2 already installed, 6 no profile in the APK) and, after the
forced optimisation pass, whether the app is *optimised* from it (`speed-profile`). The same as plain `adb`:

```
adb install -r -t androidApp/build/outputs/apk/perf/androidApp-perf.apk
adb shell am start -W -n com.tembraaudio/audio.tembra.android.MainActivity ; sleep 5
adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n com.tembraaudio/androidx.profileinstaller.ProfileInstallReceiver
adb shell cmd package compile -r bg-dexopt com.tembraaudio
adb shell dumpsys package dexopt | grep -A2 com.tembraaudio        # expect status=speed-profile
```

`--build-type release` inspects the unsigned release APK only (no signing config, so nothing is installed).

**Compare** — `uv run tracepulse profile compare --device pixel6 [--with-full]` measures one `perf` build
in the states `none` (compilation reset: the worst case after a direct install) and `profile` (the shipped
profile compiled ahead of time), each from a fresh install, 20 iterations per journey, about 30 minutes
for the two; `--with-full` adds the fully optimised state the rounds measure as a reference. It writes
`data/comparisons/<id>/comparison.json` (schema `tracepulse/schema/comparison.schema.json`) and
`comparison.md`: one row per series (`<journey>/<metric>`) with the median per state, the change of
`profile` against `none` in percent, its direction (`better`/`worse`), whether a two-sided Mann–Whitney test
confirms it at p < 0.01, and with `full` the share of the none→full gap the profile closes. The headline is
the cold-start first frame: `startup.ttid_ms: <none> → <profile> ms (<change> %, confirmed)`. The command
exits 0 whatever the numbers say; a worse metric is a finding to record in the feature's evidence, not a
reason to change the comparison. `--no-build --apk … --test-apk …` reuses artifacts an agent built through
`gradle-run`.

A comparison reads the benchmark JSON; the traces are a bonus. Where the link does not carry a state's traces (an ssh
tunnel cuts an `adb pull` above some 4 MB), the pull fails three times and the JSON is fetched alone, in pieces of a
megabyte checked against the phone's checksum, once the phone is back on adb's list. A state whose results still do
not arrive ends the command with exit 3 and leaves them on the phone, where they stay until the next run clears
them: `--resume <comparison id>` with the same device, journeys and iterations then finishes that comparison in its
own folder. A state the cut run measured is collected (from the folder, or from the phone when its log's traces are
still there) instead of measured again, the others are measured, and `comparison.json` names the states taken over
in `resumed`. A state whose run failed, or whose log is of another command, is measured anew.

**Keep rules** (`androidApp/src/main/keepRules/tembra.keep`): the shrunk build is accepted only after a round's four
journeys complete on it and every primary destination is screenshot-verified at compact and expanded widths
against the debug build. A rule is added only when such a run fails, with a comment naming the code path
and the symptom; never a `-dontwarn` wildcard, never shrinking turned off for a build. Zero R8 warnings is
part of the warning gate.

## Audio-thread health

`tembra_engine_audio_health` (C ABI revision 7 since feature 010, 6 since feature 009) copies the counters the callback writes
with relaxed atomics: callbacks, last/max/mean callback duration, over-budget count, xruns (Oboe's
counter, sampled off the callback), real-time status, fifo starvation (clips the transport found dry) and
the clips active in the last block. `AudioHealthTicker` publishes the nine once per second through
`PerfTrace.counter` in measurement builds; on Android they become counter tracks in each stress
iteration's trace (`audio.*` series, one sample per iteration), on iOS the stress journey's last tap
writes `engine-health.json`, which the collector pulls from the app container (a file from a revision-5
build reads zeros for the three new fields). `audio.starvation` is expected to read 0 on the reference
devices and flags on any increase.

Feature 010 appended four recording counters (ABI revision 7): `audio.input_overruns` (capture blocks the
record FIFO could not take; expected 0, flagged on any increase like starvation), `audio.record_backlog`
(frames waiting in the record FIFO; 50 % gate with a 2048-frame floor), `audio.take_alignment_ms` and
`audio.monitor_delay_ms` (20 % gate with a 2 ms floor, informational). They travel the same way: Android
counter tracks `audio.inputOverruns`, `audio.recordBacklog`, `audio.takeAlignmentMs`, `audio.monitorDelayMs`
(peak over the trace), iOS `input_overruns`, `record_backlog`, `take_alignment_ms`, `monitor_delay_ms` in
`engine-health.json` (a revision-6 file reads zeros). The `stress` journey records a short take so they are
non-trivial there.

Feature 013 appended two effects counters (ABI revision 9): `audio.broken_output` (the blocks the output guard
replaced by silence; expected 0, with a gate limit of 0, so any round median above the baseline's zero is flagged) and
`audio.overload_notices` (the overload notices a screen showed; informational, flagged on any increase, as master clips
are). Android counter tracks `audio.brokenOutput` and `audio.overloadNotices`, iOS `broken_output` and
`overload_notices` in `engine-health.json` (a revision-8 file reads zeros). Since that feature the audio counters
belong to three journeys (`catalogue.AUDIO_JOURNEYS`): `stress` and both phases of `effects`, where the under-runs
(`audio.xruns`), the starvation, the master clips, the two new counters and the peak and average callback time
(`audio.max_callback_us`, `audio.avg_us`; at 256 frames and 48 kHz a callback has 5 333 µs, so SC-005's 70 % is
3 733 µs) are what the labelled sessions read. On Android each phase's counters come from the traces of its own
instrumentation (`<round>/EffectsJourneyBenchmark-effectsJourney/`, `…-effectsLoadJourney/`), one sample per
iteration. On iOS the app writes one `engine-health.json`, which after the measured run holds what the last
health-writing test left (the stress journey's: it is the last journey of the run, and the effects journey's tests
write none); so after the measured run, and after the stress journey's file is pulled, the round runs
`EffectsHealthPass/testEffectsPhase` and `…/testEffectsLoadPhase` one at a time (`-only-testing`; the measured run
never names the class), each one unmeasured pass
of its phase that taps "write engine health" while the phase's project still plays, and pulls the file after each as
`effects-engine-health.json` and `effects-load-engine-health.json`: one reading per phase, repeated for the phase's
iterations as the stress journey's is. A pass that fails costs the round that phase's `audio.*` series and nothing
else; a Release round, whose build has no such control, runs no pass. The pads journey (feature 014) reads the same
counters in both phases, with three of its own: `audio.late_hits` and `audio.inexact_passages`, which must read 0
(SC-005, SC-008; flagged on any value above the baseline's zero), and `audio.drum_voices`, the most voices sounding at
once (informational). Its phases are pulled the same way, by `PadsHealthPass/testPadsPhase` and `…/testPadsLoadPhase`,
as `pads-engine-health.json` and `pads-load-engine-health.json`; `orchestrate_ios.HEALTH_PASS_TESTS` names every pass.

On Android 13 and later the engine keeps a performance-hint session for the output callback's thread, with a target
of 30 % of the burst (`engine/src/platform/android/callback_hint.h`; measured in
`specs/013-track-effects/evidence/callback-hint.md`). It decides which cores a heavy project's callbacks run on, so a
comparison across it is a comparison of two schedules: `adb shell setprop debug.tembra.hint 0` before the app opens
its output measures without the session, another number sets the target's share of the burst, and an empty value
gives the build's own. The property lasts until the phone restarts; clear it after the measurement. `adb shell dumpsys
performance_hint` lists the session (the app's PID, the callback's thread, `TargetDurationNanos`).

### After a run that was stopped

A benchmark killed from outside (a stopped `am instrument`, a dropped tunnel, a force-stop) leaves two things on the
phone that fail the next run with a message about something else:

- **Its trace processor.** Macrobenchmark's `trace_processor_shell -D --http-port 9001` and a `perfetto
  --background-wait` stay alive, and a parse that was cut short poisons every later one: "Failed unrecoverably while
  parsing in a previous Parse call". `adb shell 'pkill -f trace_processor_shel[l]'` and `adb shell "pkill -f 'perfetto
  --background-wai[t]'"` end them (the brackets keep the pattern from matching the shell that runs it).
- **Its fingers.** A run stopped in the middle of a gesture leaves its injected pointers down in the system's input
  dispatcher, and the display then takes no touch at all, the next run's and a hand's alike: the app draws, answers
  nothing, and no error is logged anywhere ("perf anchor … not found" in the next run). `adb shell dumpsys input`
  shows it under `TouchStatesByDisplay` as `DeviceId(-1): touchingPointers=[…]`; the `input` command cannot end it,
  and a screen-off does not either. The benchmarks' APK carries the step that does:

  ```sh
  adb shell am instrument -w -e class audio.tembra.perf.LiftInjectedPointers -e tembra.liftPointers 2 \
      audio.tembra.perf/androidx.test.runner.AndroidJUnitRunner
  ```

  with the count of pointers the dump shows. It is skipped without the argument, so a round and a profile generation
  never run it.

## Lane times (SC-008)

Measured on 2026-10-11 on the Apple Silicon Mac through `gradle-run`, `--rerun-tasks --warning-mode all`,
configuration cache reused, main (`bc3a7d7`, before this feature, in a detached worktree) against this
branch, both with zero warnings; the second of two steady-state runs each, the first in brackets:

| Lane | Before | After | Tests |
|---|---|---|---|
| `engineHostTest` | 39 s (test time 32.3 s) | 35 s (test time 32.6 s) | 128 → 137 Catch2 cases |
| `checkAndroidHost` | 5.9 s (11.2 s) | 5.3 s (17.7 s with a cold configuration cache) | + perf facade tests |
| `checkIos` | 29.7 s (25.6 s) | 29.2 s (29.4 s) | + perf facade and anchor tests |

Run-to-run spread on this machine is about ±15 %; the feature's extra tests and the two generator tasks
(`generatePerfBuild`, `generateTraceNames`) do not show above it.

## Measurements so far (Pixel 6 Pro, 2026-10-08)

- A round takes 13 m 40 s of device time with `--no-build` (SC-001); the measurement build adds a few
  minutes the first time. Cold start TTID/TTFD median 241.6 ms; tuner journey 1.39 s; metronome
  journey 1.84 s; frames P50 7.2 ms (tuner), peak RSS 88 MB (tuner) / 109 MB (stress); APK 14.9 MB.
- With the instrumented build (round `20261008T175034Z`): `tuner.load` 70 ms, `tuner.modeSwitch` 206 ms
  for two switches, `metronome.tempoChange` 1.7 ms for ten steps, `tuner.frame` 17 frames per journey.
- Quality allowances calibrated on these rounds and the five below: `timeToFullDisplayMs` 0.45,
  `frameCount` 0.75, `journey.tunerSumMs` 0.25 (the tuner journey waits on anchors); section keys are
  outside the `noisy` badge (see `quality_flags`). The first eight Pixel rounds were published with the
  badge under the old rule and so never count as gate baselines; the `noise-baseline` session does.
  `memoryHeapSizeLastKb` carried 0.55 until the end-of-journey memory source changed (see "What a round
  measures").
- iOS: the facade self-check passed on the iPhone 17 simulator (20 measurements of `tuner.modeSwitch`,
  average 127 ms).

## Measurements so far (five-round session, Pixel 6 Pro, 2026-10-11)

`run --device pixel6 --label 007-performance-pipeline --rounds 5`: one build, five rounds of 14 m 30 s,
all succeeded, 20 iterations each, published as they finished (session `20261011T162444Z`). Round
medians across the five rounds, with their spread (coefficient of variation):

| Series | Medians | Spread |
|---|---|---|
| `startup/startup.ttid_ms` | 252.7, 254.3, 254.5, 252.9, 251.8 | 0.4 % |
| `tuner/journey.duration_ms` | 1423, 1422, 1410, 1384, 1389 | 1.1 % |
| `metronome/journey.duration_ms` | 1870, 1772, 1816, 1773, 1886 | 2.6 % |
| `stress/journey.duration_ms` | 4701, 4505, 4575, 4561, 4454 | 1.8 % |
| `tuner/frames.p50_ms` | 6.9, 7.2, 7.2, 7.2, 7.5 | 2.9 % |
| `tuner/memory.peak_kb` | 89 298, 88 864, 89 328, 85 876, 89 928 | 1.6 % |
| `tuner/section.tuner.load.sum_ms` | 72.4, 71.7, 72.3, 71.1, 71.3 | 0.7 % |
| `tuner/section.tuner.modeSwitch.sum_ms` | 207.5, 205.3, 208.3, 204.0, 204.5 | 0.8 % |
| `stress/audio.callbacks` | 152, 210, 201, 166, 156 | 13 % (how many callbacks fell inside the iteration) |
| `stress/audio.max_callback_us` | 14, 18, 12, 13, 17 | — (the slowest callback of the iteration; budget 5 333 µs at 256 frames) |

`audio.xruns` 0 and `audio.realtime` 1 in every iteration; the Android audio counters flow from the
engine through the Perfetto counter tracks (quickstart §6, Android half). APK 14 922 467 bytes in
every round. The SSH half of the cadence (quickstart §7) was not run: the second Mac is not
provisioned; the five-round session ran locally.

## Measurements so far (iPhone 14, iOS 27.0.1, Xcode 27.1, 2026-10-11)

The first complete phone round (`20261011T165432Z_007-performance-pipeline`) took 37 minutes: every
journey, 20 measurements per metric in the result bundle (spike 1 closed on the device), every anchor
found (spike 5 closed: Compose Multiplatform 1.12.1 maps `testTag` to the accessibility identifier on a
phone with the default `accessibilitySyncOptions`), thermal `nominal`, battery 100 %, Wi-Fi on
(recorded, not refused). Medians: cold launch to first frame 523 ms and to responsive 524 ms;
`tuner.load` 111 ms, `tuner.modeSwitch` 135 ms for two switches, `metronome.tempoChange` 0.12 ms for
ten steps; peak physical memory 131 MB in the stress journey and 125 MB in the metronome journey
(in the bundle; the `memory.*` series start with the next round, see the collector note above);
engine health at the end of the stress journey: 304 callbacks, slowest 17 µs, no over-budget
callbacks, no xruns, real-time thread. Journey durations (tuner 7.8 s, metronome 22.3 s, stress 21.8 s)
are XCUITest's element-query cost on the Compose tree, stable and comparable with themselves only.

Getting there took four rounds that are on the branch as failed records: two launch failures under
Xcode 26.6 (CoreDevice 10004; the phone runs iOS 27.0.1, `doctor` now refuses the pairing) and two
rounds lost to the microphone alert that iOS shows once per install (now answered by the runner before
anything is measured).

## Noise baseline (SC-003), both devices, 2026-10-11/12

Ten rounds of an unchanged build under the label `noise-baseline`, twice on the Pixel 6 Pro (session
`20261011T174045Z`, end-of-journey memory still the heap size; session `20261011T211432Z`, resident
anonymous memory) and once on the iPhone 14 (`20261011T174054Z`); all thirty rounds succeeded with
no badge, the Pixel at 32 °C and 100 % battery, the iPhone `nominal` at 100 %, both while the host
ran Gradle lanes and Xcode builds (neither device's series moved with host load). Spread = coefficient
of variation of the ten round medians (`uv run tracepulse --json status --series --label noise-baseline
--last 10`, the global `--json` before the command; the Pixel's first session is reconstructed from the
records because its heap-size values are no longer loaded). The threshold is 3 %.

| Series | Pixel, session 1 | Pixel, session 2 | iPhone |
|---|---|---|---|
| `startup.ttid_ms` | 248.4 ms, 0.75 % | 248.9 ms, 1.06 % | 517.5 ms, 0.36 % |
| `startup.ttfd_ms` | 248.4 ms, 0.75 % | 248.9 ms, 1.06 % | 528.4 ms, 0.56 % |
| `tuner/memory.peak_kb` | 90.5 MB, 1.59 % | 88.9 MB, 2.68 % | 128.0 MB, 2.09 % |
| `metronome/memory.peak_kb` | 98.8 MB, **3.17 %** | 97.5 MB, 2.82 % | 125.1 MB, 0.26 % |
| `stress/memory.peak_kb` | 107.6 MB, 1.71 % | 101.9 MB, 2.49 % | 131.1 MB, 1.47 % |
| `tuner/memory.end_kb` | heap 21.5 MB, **3.87 %** | 86.4 MB, 1.78 % | 125.6 MB, 2.47 % |
| `metronome/memory.end_kb` | heap 32.2 MB, **5.35 %** | 91.9 MB, 2.02 % | 121.4 MB, 0.54 % |
| `stress/memory.end_kb` | heap 26.4 MB, **16.30 %** | 94.4 MB, 1.24 % | 129.4 MB, 1.62 % |

The first Pixel session failed the threshold on every end-of-journey memory series and sat on it for
the metronome's peak: the heap size measures when ART last collected, not the app (see "What a round
measures"), which is why the source changed; with resident anonymous memory every `startup.*` and
`memory.*` series on both devices is under 3 % (worst 2.82 % on the Pixel, 2.47 % on the iPhone). The
journeys themselves: Pixel 1.1–2.6 %, iPhone 0.06–0.07 % (XCUITest's own cost dominates and is very
steady). The iPhone rounds carry no frames family: the only animation interval in the app today
(`metronome.tempoChange`) draws nothing, and the tuner's needle is a per-frame draw-lambda section
(`tuner.frame`), not an interval — the family appears when a feature wraps a drawn animation
(spec US3 scenario 3; a tuner follow-up, not a pipeline one).

What the gate flagged in thirty clean rounds, and what became of it: stress `section.tuner.load.sum_ms`
+22 % twice on the iPhone (a 0.03 ms section → the 1 ms floor); `metronome.tempoChange` +23 % once
(0.12 ms → same floor); `audio.last_callback_us` +175 % once (4 → 11 µs → the 100 µs floor); tuner
`frames.overrun_p90_ms` +2.7…+7.3 ms four times on the Pixel (the mode-switch frame at 48–59 ms → the
limit scales to 25 %); stress `section.tuner.modeSwitch.sum_ms` +28…+65 % five times on the Pixel. That
last one is real and stays: the stress journey's six mode switches sum to one of three plateaus —
280–294, 373–375 or 459–473 ms in all 26 measurement rounds — so the round median jumps by a plateau
depending on how many of the twenty iterations took the slow path; the tuner journey's two switches
(205 ms, 0.8 %) never do. Something in the switch costs about 90 ms more while the metronome is running; the gate
reports the jump truthfully and the tuner's owner has the series. The first flag of the second Pixel
session (+65 %) was also measured against the two release rounds' zero sections, which the cache now
ignores.

## Release baseline (SC-007), both devices, 2026-10-11/12

One round of the uninstrumented build under the label `release-baseline`, compared with the
measurement build's noise-baseline medians above. Pixel 6 Pro (`--build-type release`, rounds
`20261011T204339Z` and `20261011T205838Z`): cold start 238.8 and 241.8 ms against 248.4 / 248.9 ms,
the measurement build **+2.9…+4.2 %** slower depending on the pairing. iPhone 14
(`--configuration Release`, round `20261012T110450Z`, session `20261012T110213Z`): first frame 515.5 ms
and responsive 524.2 ms against 517.5 / 528.4 ms, the measurement build **+0.4 % / +0.8 %**; the rest
of the round reads like a Perf round (tuner journey 7.84 s, peak memory 127.9 / 125.6 / 131.1 MB,
I/O-proc p99 1 708 µs). Both inside the 5 % of SC-007. The Release records carry no `section.*`
series; the two Pixel rounds predate the `build.type` field (see "What a round measures"), the
iPhone's says `Release`. `tools/check-release-strings.sh` passed on 2026-10-11 (tree `264f440`), and the iOS Release
binary of round `20261012T110450Z` (tree `6155d43`, the catalogue unchanged since 2026-10-08) was
scanned again by hand with the script's `strings -a | grep -xF` loop: none of the 16 names. The
first iPhone Release round (`20261012T091328Z`) never measured — the transient trust denial below.

## The injection self-test on the phones (SC-004), 2026-10-12

`inject R1` (a 250 ms spin and a 512 KiB write at launch, `regressions/r1-startup.patch`) on a clean
tree, then `run --label 007-performance-pipeline` on both devices, then `revert R1`. Pixel 6 Pro, six
rounds (session `20261011T233930Z`): cold start 502.2, 497.6, 498.7, 503.9, 502.6, 500.1 ms against
the 248.9 ms baseline, the gate flagging `startup.ttid_ms`/`startup.ttfd_ms` +102 % on the first three
rounds (then the injected rounds became its baseline, as designed); `analyze` reports both startup
series **CONFIRMED +101.4 %** with the onset at the injection round `20261011T233937Z` and the
ground-truth match set, and no other confirmed or suspect event on any series of the Pixel.

iPhone 14, six rounds over four sessions: `20261011T235708Z` 753.1 / 761.8 ms, then `20261012T063936Z`
740.1 / 752.8, `071850Z` 742.1 / 748.4, `075728Z` 749.0 / 756.3, `093131Z` 743.8 / 750.5 and
`101350Z` 747.2 / 763.1 (`startup.ttid_ms` / `startup.ttfd_ms`) against the 517.5 / 528.4 ms
baseline; the gate flagged both series +40…+46 % on the first three rounds and nothing from the
fourth, as on the Pixel. `analyze` after `revert R1`: **`startup.ttid_ms` CONFIRMED +44.3 %,
`startup.ttfd_ms` CONFIRMED +42.8 %**, onset at the injection round `20261011T235708Z`, ground-truth
match set. The detector also confirmed `tuner`, `metronome` and `stress/cpu.instructions_k` +27.5,
+23.0 and +18.4 % at the same onset — about 2.5 G retired instructions more per journey, the spin's
own cost: every iPhone journey iteration relaunches the app before `startMeasuring`, and
`XCTCPUMetric(application:)` still counts them. R1 lists those three series under
`tolerated_side_effects` in the registry, which the ground-truth lookup now honours (no verdict,
neither a hit nor a false alarm); nothing else on either device rose above PRELIMINARY.

What the six rounds cost: after the first one the phone's `testmanagerd` stopped enabling automation
("The test runner failed to initialize for UI testing (Timed out while enabling automation mode)",
two failed rounds, host logs identical to a healthy round) and a `devicectl device reboot` left it at
the lock screen until the user swiped; then round `20261012T083611Z` (unpublished) and the first
Release round were refused `runner_trusted` by a phone that *had* trusted the developer — the denial is
transient, which is why a round now retries it twice two minutes apart; the audio-trace pass of the
first four rounds found no process to attach to, which is why it records system-wide (above).

## Startup from Home to Timeline (Pixel 6 Pro traces, 2026-11-14)

The Pixel 6 Pro's cold start took 177 ms to both first and full display in `baseline-profiles` (2026-10-13),
249 / 349 ms in `010-closeout` (2026-11-05) and 239 / 332 ms in `012-mixer` (2026-11-13): the middle round
median of `startup.ttid_ms` / `startup.ttfd_ms` in each five-round session. There are no Pixel 6 Pro rounds
between the first two. The Pixel 7 Pro moved the same way (about 194 ms, then 257 / 353 ms in `010-recording`).
The startup traces of the three sessions (`StartupBenchmark/*.perfetto-trace`, 295 of the 300 cold launches;
five gave no breakdown) split it by phase. Medians in ms over every traced launch, so they differ from the round
medians by a few ms:

| Phase | `baseline-profiles` (Home) | `010-closeout` | `012-mixer` |
|---|---|---|---|
| Process start, `bindApplication`, activity create and resume, until the first frame begins | 102 | 113 | 111 |
| First frame, main thread: Compose builds, measures and draws the screen | 58 | 91 | 83 |
| First frame, RenderThread: the GPU flush, with Skia compiling its Vulkan pipelines | 18.5 (3 pipelines, 9 ms) | 47 (8, 34 ms) | 45 (8, 32 ms) |
| Time to initial display | 178 | 249 | 238 |
| `timeline.projectOpen`, after the first frame | none | 59 | 56 |
| Time to full display | 178 | 351 | 333 |

Most of the rise is the start screen. Since `30c1fb25` (2026-10-17) the journey waits for Timeline, and
feature 009 made Timeline open the last project at launch and report full display only once that project and
its waveform overviews are read (`ReportFirstContentDrawn`). Home drew in one frame and reported both at once.

- Of the 60 ms added before the first frame is shown, 25 ms is Timeline's larger first composition and measure
  on the main thread (`Compose:recompose` 23 → 32 ms, `measure` 8 → 21 ms) and 26 ms is the RenderThread's
  flush, 23 ms of it pipeline compilation: Timeline's first frame needs eight pipelines where Home needed three,
  and the one for filled rounded rectangles alone takes about 11 ms (circles about 6 ms). The other 9 ms come
  before the first frame: `bindApplication` +6 ms, 4.5 ms of it opening the dex files, and the activity start
  +3 ms. The phone's OS build also changed between the first two sessions (`CP3A.260905.009` →
  `CP3A.261005.002.A1`).
- The pipelines are compiled in every iteration because Macrobenchmark drops the app's shader cache before each
  cold launch (since benchmark 1.2.0-alpha07; `androidx.benchmark.dropShaders.enable=false` turns it off). The
  numbers are a cold start with an empty shader cache, every time. A user's later launches can reuse compiled
  shaders; how much that saves on this phone was not measured.
- Between the first frame and full display (about 95 ms in `012-mixer`) the project open starts 6–17 ms after
  the first frame in every iteration and takes 56 ms. About 29 ms of that is starting the audio output: AAudio's
  `openStream` (8.5 ms) and `startStream` (20 ms), binder calls to `audioserver` from a background thread. Full
  display follows about 27 ms after the open ends, once the waveform overviews are read and drawn.

What the traces rule out:

- Nothing the app does itself holds the main thread before the first frame. The project, the preferences and
  the audio engine are opened after it (`AppStartup` runs from a `LaunchedEffect`, the screens' dependencies are
  built after the first `withFrameNanos`). The main thread's I/O waits before the first frame are 14 ms in
  `baseline-profiles` and 17 ms in `012-mixer`, spread over about 80 short waits.
- `012-mixer` against `010-closeout`: initial display −11 ms, full display −19 ms, every phase flat or faster.
- The startup benchmark compiles the whole app ahead of time (`CompilationMode.Full()`), so the baseline profile
  plays no part in these numbers; `profile compare` measures what it gains.
- iOS is not comparable here. Its startup tests stop at the first frame (`XCTApplicationLaunchMetric(waitUntilResponsive:
  false)`) or at the responsive point, and `ReportFirstContentDrawn` does nothing on iOS, so the iPhone's startup
  never waited for a project. Its 514 → 534 ms (first frame) and 519 → 566 ms (responsive) between
  `baseline-profiles` (one round) and `012-mixer` span an iOS update and were not traced.

Two changes could shorten the Android numbers, and both change behaviour, so neither was made. Full display
could come up to about 30 ms sooner if the session showed the opened project before the audio output starts, or
started the output on the first play, which would move that cost to the first play. The first frame's pipeline
cost only falls with fewer kinds of shapes on Timeline's first frame, which changes how it looks.
