# The repeat over 500 passes (feature 014, T159; spec SC-005)

Measured on 2026-12-30 with the measurement build of main `d30b5fc6` (app code of `2a3ca989`), run conditions applied, muted.
This is the part of SC-005 the engine counts itself. **Not checked: that the tone has no dip over 10 ms and that no hit is missing or
doubled in the sound.** That needs a recording (`tools/measure-drum-timing.py --tone 440 --passes 500`), as do quickstart §8 steps
7 to 10; both are still owed on both devices.

## Pixel 6 Pro (`19021FDEE001AH`, Android 17)

**Inexact passages 0 over about 515 passes.**

- The project: a 20 s 440 Hz tone (48 kHz mono) opened as an audio track, which follows the tempo and so plays time-stretched; a drum
  track with a one-bar pattern (kick on steps 1, 5, 9, 13, closed hat on 1, 3, 7, 16) and a reverb (default preset) on it; 240 BPM in
  4/4, so one pass is one second; Loop on. The app was started afresh, so its counters began at zero.
- It played for about 515 s without a stop: at the end the transport still read "playing", with the playhead inside the first bar.
- The number of passes is the playing time over the bar's length, not a count: no counter of passes exists. The trace agrees:
  the tone's stretcher was positioned 517 times.

| Counter at the end | Value |
|---|---|
| `audio.inexactPassages` | 0 |
| `audio.lateHits` | 0 |
| `audio.xruns` | 0 |
| `audio.starvation` | 0 |
| `audio.overBudget` | 0 |
| `audio.brokenOutput` | 0 |
| `audio.masterClips` | 0 |
| longest callback | 532 µs |

Each was sampled once a second (535 samples) and the first six and the clips never left 0. They were read as counter tracks of a Perfetto trace:
they carry the health file's values, and the file itself cannot be pulled from a build that is not debuggable.

## iPhone 14 (iOS 27.2.1)

**Inexact passages 0 over about 511 passes.** Driven by a temporary XCUITest that is not in the repository, on a `Perf` build of
`d30b5fc6`, 2026-12-30, 19:07 to 19:17.

- The project: the effects load project (`--tembra-effects-load=1`: eight tracks of loops that follow the tempo, 26 effects, the first
  track's rack an equaliser, a compressor and a reverb) with a drum track added on Pads (one bar, kick on steps 1, 5, 9, 13); 240 BPM in 4/4,
  Loop on. **Not the 440 Hz tone the task names**: heavier than it, but without the tone for the dip check.
- It played for about 511 s, from the tap on Play to the health file's writing; at the end the transport still showed Pause and
  the playhead stood inside the first bar. The number of passes is the time over the bar's length, not a count.

`engine-health.json`, written while it still played (counters since the app's start):

| Field | Value |
|---|---|
| `inexact_passages` | 0 |
| `late_hits` | 0 |
| `xruns` | 0 |
| `starvation` | 0 |
| `over_budget` | 0 |
| `overload_notices` | 0 |
| `broken_output` | 0 |
| `master_clips` | 0 |
| `callbacks` | 25,456 |
| `avg_us` / `max_us` | 2,008 / 4,833 |

The load project was deleted afterwards. The first attempt, on a copy of the phone's demo project, stopped at its first step: that demo was saved
by a build of the 015-automation branch (document format 3), which main (format 2) lists as unavailable and does not duplicate.
