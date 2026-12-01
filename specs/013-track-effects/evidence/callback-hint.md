# The callback thread's performance hint on Android (SC-005)

SC-005 asks for a peak callback load under 70 %. The trial round on the Pixel 6 Pro did not meet it
([trial-round.md](trial-round.md), Finding 2): the load project's callbacks took a third of the 2 ms burst on
average, and the longest of a pass took 72 to 101 % of it, at the moments the small cores' clock stood at its
lowest steps. Oboe's own hint, whose target is the burst, had moved nothing. The first of the three ways on
named there was tried on 2026-11-30 and kept: a hint session of the engine's own with a target well under
the burst.

## What the engine does now

`engine/src/platform/android/callback_hint.h` wraps the system's performance-hint API (ADPF, Android 13 and
later, looked up at run time). While an output is open, `OboeAudioDevice` keeps a session for the callback's
thread with a target of 30 % of the stream's burst and tells it, at the system's preferred rate (83 ms on
the Pixel 6 Pro), the longest callback since the last report.

- The callback itself reads the clock twice and stores its thread's id and its longest duration in two
  atomics. Nothing of the hint API is called on it: a reporter thread, which lives while an output is open,
  opens the session and reports. A reopened stream (a route change) has a new thread and gets a new session.
- Where the system has no hint sessions (before Android 13; the OPPO on Android 11 and the Redmi on
  Android 9 among the devices here) nothing is started.
- `adb shell setprop debug.tembra.hint <percent>` sets the target's share for a measurement before the app
  opens its output; `0` opens no session.

## Measured on the Pixel 6 Pro

Android 17, the measurement build, through the Pi's tunnel, airplane mode, 60 Hz, the display at its lowest
brightness, the music stream at zero. Each variant: the journey's benchmark started on the phone, passes 2 to
4 of it read (the first is the warm-up), each from its last Play to the trace's end. "Runs" are the
scheduler's record of the callback's thread (`AAudio_…`), about 19 200 a pass in the load phase; the engine's
longest callback is its own counter `audio.maxUs`; the power is the phone's rails in the trace, the three
CPU clusters and all sixteen rails.

The load phase of the `effects` journey (eight tracks, 26 effects, a handle dragged while it plays):

| Variant | Mean run | 99th percentile | Runs over 1.4 ms | Small / middle / big cores | Engine's longest callback, of the burst | CPU rails | All rails |
|---|---|---|---|---|---|---|---|
| no session | 744 to 755 µs | 1 335 to 1 351 µs | 51, 65, 56 | 96 / 3 / 1 % | 2 067, 1 693, 1 624 µs: 103, 85, 81 % | 544 to 548 mW | 1 313 to 1 319 mW |
| target 30 %, opened and reported on the callback (the first trial) | 229 to 230 µs | 635 to 646 µs | 0, 0, 0 | 0 / 90 / 10 % | 902, 874, 789 µs: 45, 44, 39 % | 701 to 718 mW | 1 493 to 1 511 mW |
| target 50 %, the same trial | 239 to 255 µs | 635 to 707 µs | 0, 0, 2 | 7 to 12 / 80 to 83 / 9 to 10 % | 1 057, 1 242, 1 229 µs: 53, 62, 61 % | 656 to 678 mW | 1 444 to 1 461 mW |
| **target 30 %, the reporter thread (what is kept)** | 209 to 215 µs | 620 to 625 µs | 0, 0, 0 | 0 / 90 / 10 % | 1 128, 981, 833 µs: 56, 49, 42 % | 712 to 721 mW | 1 502 to 1 512 mW |

The `timeline` journey (the demo: four tracks, no effect), about 16 000 runs a pass:

| Variant | Mean run | Longest run | Small / middle / big cores | Engine's longest callback | CPU rails | All rails |
|---|---|---|---|---|---|---|
| no session | 124 to 126 µs | 540 to 607 µs | 92 / 6 / 2 % | 266, 176, 341 µs | 549 to 579 mW | 1 297 to 1 338 mW |
| target 30 %, the reporter thread | 122 to 140 µs | 514 to 655 µs | 93 to 95 / 5 to 7 / 0 % | 146, 183, 236 µs | 567 to 598 mW | 1 323 to 1 357 mW |

No under-run and no callback over the burst in any pass with a session; one callback over the burst in the
three passes without.

## What it says

- With the session the system runs the load project's callbacks on the middle cores. The work of a callback
  is the same; it takes 0.21 ms there instead of 0.75 ms, and the longest callback of a pass was 42 to 56 %
  of the burst: under SC-005's line in each of the three passes, where every pass without a session was over
  it.
- It costs power while a heavy project plays: 0.19 W more on the phone's rails (1.32 W to 1.51 W with the
  display at its dimmest), the CPU's share of it 0.17 W. A target of half the burst costs 0.14 W and leaves
  the longest callback nearer the line (53 to 62 %).
- A light project asks for nothing: the demo's callbacks take 0.12 ms, far under the 0.6 ms target, the
  thread stays on the small cores, and the rails read 1 297 to 1 338 mW without and 1 323 to 1 357 mW with
  the session (overlapping; the means 31 mW apart).
- Reporting from a host thread, the longest callback of each 83 ms, does what reporting every callback from
  the callback did.

## What this is not

Three passes a variant on one evening on one phone, with tracing on. SC-005's figure for the record is the
labelled round's twenty passes on the phone over USB (`perf-session.md`, after the merge of this change),
and T152's ten minutes by ear on a release build are still the owner's. Other phones with hint sessions (the
Pixel 7 Pro, the Pixel Tablet) were not measured here; their labelled rounds will show them.

The figures were taken one line of code before the final state: afterwards the callback's two clock reads
were switched off where the system has no hint sessions. Nothing changes where it has them; the device
tests below ran on the final code.

## Checked

- `OutputCallbackHintTest` (the engine module's device tests): with the transport open the system lists a
  session of the test's process with a target under a display frame, and none once it is closed. It passes
  on the Pixel 6 Pro, the Pixel 7 Pro and the Pixel Tablet and is skipped on the OPPO and the Redmi, whose
  systems have no hint sessions.
- The engine module on the five Android devices with the final code (140 tests): Pixel 6 Pro and Pixel
  Tablet 140 passed; Pixel 7 Pro 139 passed, 1 skipped; OPPO 136 passed, 4 skipped; Redmi 138 passed, 2
  skipped. The Redmi's first run failed one test of the metronome (a start latency of 103.6 ms against its
  100 ms bound, on the phone that had just installed the tests); the test passed three times alone and the
  module's second run was clean.
- `engineHostTest` 506 of 506; the Android host lane, the R8 release build, the measurement build and the
  benchmarks under `-Ptembra.warningsAsErrors=true --warning-mode fail`. `checkIos` was not run here: the
  change is under the build's `if(ANDROID)`.

The OPPO's first run of the module stood still for half an hour, and not because of this change: the
release app was open on it and held the audio focus, and ColorOS froze the tests' process (its
`/proc/<pid>/cgroup` read `freezer:/frozen`, every thread in state `D`). With the app closed the module ran
through in three minutes.

Two things went wrong on the way and are fixed or written down in `app/perf/README.md` ("After a run that
was stopped"): a benchmark stopped while it parses a trace leaves its trace processor alive on the phone,
which then fails every later parse; and one stopped in the middle of a gesture leaves its injected fingers
down, after which the display takes no touch at all. `audio.tembra.perf.LiftInjectedPointers` lifts them.
