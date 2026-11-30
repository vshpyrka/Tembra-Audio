# The baseline profile with the effects journey (T157)

Timeline is a primary destination and this feature adds main interactions to it, so the Android baseline
profile is regenerated and committed in the feature (feature 008's rule; contract:
[perf-instrumentation.md](../contracts/perf-instrumentation.md), "Baseline profile").

## Generated

`uv run tracepulse profile generate --device 127.0.0.1:7101` on 2026-11-30 at commit `c8d6b0b9` with the
coverage line added: the Pixel 6 Pro (Android 17, API 37) through the Pi's tunnel, battery 100 %, 29.8 °C,
60 Hz, airplane mode.

- The plugin's `:androidApp:generateBaselineProfile` took 29 min 5 s: the generator's two tests ran (the
  startup collection, and the journeys' collection with the effects journey's first phase among the seven),
  the eighteen benchmark tests were filtered out, none failed.
- `baseline-prof.txt`: 39 246 rules (35 569 before; 5 662 lines added, 1 985 removed).
  `startup-prof.txt`: 27 887 rules (27 502 before; 1 415 added, 1 030 removed).
- Under `audio/tembra/ui/effects/` the baseline profile holds 1 095 rules and under `audio/tembra/ui/curve/`
  148; the startup profile holds 32 of the first.
- `BaselineProfileCoverageTest` passes on the generated files with the new line
  `effects Laudio/tembra/ui/effects/EffectRackSectionKt;`. Covered: app.start, app.activity, shell,
  timeline, tuner, metronome, projects, mixer, effects.

Committed as `432e566e`.

A generation's Gradle call is given three hours since `442de038` (a build's one hour did not hold the worst
case of fifteen passes of seven journeys); this one needed half an hour.

## Verified

`uv run tracepulse profile verify --device 127.0.0.1:7101 --apk …/androidApp-perf.apk` on the same phone,
the `perf` build of `432e566e`:

- the APK carries `assets/dexopt/baseline.prof`: 14 091 bytes, 0.1 % of the APK (budget 3 %);
- the phone recognised it (the installer's broadcast: result 1, installed);
- after the forced optimisation pass the app is compiled from it (`speed-profile`).

## Compared

`uv run tracepulse profile compare --device 127.0.0.1:7101 --journeys effects --no-build --apk … --test-apk …`
on the same phone and the same `perf` build, 2026-11-30: the effects journey's first phase, twenty passes
with the compilation reset (`none`: what a direct install runs until the system has optimised the app) and
twenty compiled from the profile (`profile`). Comparison `20261130T110639Z_127.0.0.1-7101`; its record
names the commit `f010211d` (dirty): the APKs are those of `432e566e`, the commit after it holds documents
only, and the working tree held the pipeline's own fix below, not yet committed when the command that
finished the comparison started.

Twenty-nine series. Three changes are confirmed (two-sided Mann–Whitney, p < 0.01), all three for the
better; none is confirmed for the worse.

| Series | `none` | `profile` | Change | p |
|---|---|---|---|---|
| `timeline.projectSave`, sum over a pass's saves (43) | 576.0 ms | 510.8 ms | −11.3 % | 0.0016 |
| `timeline.rackOpen`, sum (one opening) | 0.33 ms | 0.30 ms | −9.4 % | 0.0001 |
| frames, 99th percentile | 14.47 ms | 14.29 ms | −1.2 % | 0.0095 |

Not confirmed: the journey's duration (97.2 s → 96.3 s, p 0.035), the frames' median (7.95 → 8.00 ms) and
90th percentile (10.68 → 10.59 ms), the memory at the end (129 420 → 123 836 kB, p 0.23), and the drags and
glides, whose sums are the same to the millisecond (`curveDrag` 28 826 and 28 824 ms, `knobDrag` 11 540 and
11 537 ms): they last as long as the journey's gestures do, whatever compiled the code.

The journey runs in one process for a minute and a half, so code the profile compiles ahead is compiled
by the runtime within the first seconds without it. What the profile changes shows where code runs once or
seldom (the rack's first opening, the saves) and in the frames' tail. The headline of a whole comparison,
the cold start's first frame, belongs to the `startup` journey, which this comparison of one journey did
not run.

How it ran. The first state took 54 min 33 s on the phone. During it the tunnel's ssh process ended (the
on-demand `remote-phones.sh up` holds one connection and nothing restarts it); the run, detached on the
phone, went on, and the tunnel was opened again 28 minutes after the state had ended. The tunnel does not
carry a state's traces (a gigabyte; an `adb pull` above some 4 MB is cut), which the pipeline expects: it
then fetches the benchmark JSON alone. That fallback listed the phone while it was still off adb's list
after the cut pull, read nothing and ended the command with a traceback, with the state's 9.6 MB result
on the phone. Fixed in `57717b06`: the phone is waited for, the JSON comes in pieces of a megabyte checked
against the phone's checksum, and `profile compare --resume <id>` finishes a cut comparison. The
comparison was resumed with it: `none` was collected from the phone (ten pieces) and not measured again,
`profile` was measured (51 min 52 s) and its JSON came the same way. No trace of either state is on this
machine; the comparison does not read them.

## Regenerated after the card's fix (`64073e7f`)

`64073e7f`, found on the screenshot set the same afternoon, changes one covered file, `EffectCard.kt` (a new
function, `HeaderAndBody`, and the lambdas of `EffectCard` numbered anew), so the profile was generated again
and committed as `c791ce79`. It is the profile in the release builds on the five Android devices since that
evening.

- 39 051 baseline rules (39 246 before; 1 289 lines added, 1 484 removed) and 27 404 startup rules (27 887
  before; 299 added, 782 removed). Under `audio/tembra/ui/effects/` 1 062 rules, under `audio/tembra/ui/curve/`
  148; the startup profile holds 32 of the first. Fifty rules name `EffectCardKt` (41 before), `HeaderAndBody`
  among them.
- `BaselineProfileCoverageTest` passes on the files (7 tests).
- `profile verify` on the `perf` build with this profile: `assets/dexopt/baseline.prof` present (14 029 bytes,
  0.1 %), recognised (result 1), the app compiled from it (`speed-profile`).
- Not compared again: the comparison above is of the profile of `432e566e`.

How it was generated. `profile generate` runs Gradle's connected test, which holds one adb connection for the
whole collection, and the tunnel's link to the phone dropped under it twice that afternoon (`device offline`
after 18 and 11 minutes; the pipeline restored the committed files both times; the morning's run of 29
minutes had got through). The device step was therefore run detached, and everything else by the plugin:

1. The generation variants the failed runs had built (`androidApp-nonMinifiedRelease.apk`,
   `perf-benchmarks-nonMinifiedRelease.apk`, the code of `64073e7f`) installed with adb.
2. `am instrument -e class audio.tembra.perf.BaselineProfileGenerator -e androidx.benchmark.enabledRules
   BaselineProfile -e androidx.benchmark.suppressErrors DEBUGGABLE -e additionalTestOutputDir …` under `nohup`
   on the phone (airplane mode, 60 Hz, run conditions), its end awaited through short polls: both tests
   passed in 35 min 17 s.
3. The two texts the tests wrote (`…_startup-startup-prof-….txt`, 2.9 MB; `…_journeys-baseline-prof-….txt`,
   4.4 MB) fetched in gzipped pieces and checked against the phone's checksums.
4. The texts put where the plugin's collect task puts a run's
   (`perf-benchmarks/build/intermediates/baselineprofiles/nonMinifiedRelease/`, under their device names), and
   `./gradlew -Ptembra.perf=true :androidApp:generateBaselineProfile -x
   :perf-benchmarks:connectedNonMinifiedReleaseAndroidTest -x
   :perf-benchmarks:collectNonMinifiedReleaseBaselineProfile`: the plugin's `mergeBaselineProfile` and
   `copyBaselineProfileIntoSrc` wrote the two files. The same command on the morning's collected texts, run
   first, found both tasks up to date against the committed files: the path gives what a whole run gives.

With the phone on USB, `uv run tracepulse profile generate --device pixel6` does all of this in one command.
