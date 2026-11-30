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

## Compared: not yet

`uv run tracepulse profile compare --device pixel6 --journeys effects` (the journey compiled from the
profile against JIT-only and against full compilation) has not run. A comparison pulls its traces from the
phone, which the Pi's tunnel does not carry (`screenshots/NOTES.md`, 2026-11-30): it needs the Pixel 6 Pro
on USB.
