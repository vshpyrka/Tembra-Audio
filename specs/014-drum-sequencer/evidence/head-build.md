# The repeat's heads: how long a rule takes to arm (feature 014, FR-057)

A repeat rule is armed once the heads for its span's start are built and handed to the
callback (contracts/engine-c-abi-v12.md, rule 15). Two paths build them:

- **Play.** `tembra_transport_play` builds the heads for the span at the playhead on the
  control thread, beside the synchronous prime, before the clock starts. Its bound is the
  prime's target of 50 ms (feature 009, research R5; contracts/skills-and-audit.md §C).
- **A rule set while playing.** The streamer thread builds them from the order the callback
  publishes, a few sources at a pass. The rule waits meanwhile and playback runs straight on;
  FR-057 names 200 ms as the time within which a choice made close to a span's end may be
  heard one repetition later.

## What is measured

The real-engine tests of the engine module (`NativeAudioEngineDrumsTest`, Android device
lane and iOS) print the time from the Kotlin call to the first read of the drum state
(`readDrums`) that says `repeatArmed`. The figure therefore holds the call itself, the
build, the callback block that takes the heads and the test's poll of 5 ms: it is an upper
bound of the arm time as the app's own code would see it, and it is coarse by up to that
poll and one block.

The fixture (`openForRepeat`): 240 BPM, a rule over one bar (4 beats, one second), three
tracks, two clips of 8 s at 48 kHz mono starting at beat 0, one plain and one that follows
the tempo (recorded at 200 BPM, so it is stretched), and a drum pattern of four kicks. Two
heads are built for a span start: one through a decoder alone, one through a decoder and a
stretcher. Each holds `min(kFifoFrames, span)` = 16 384 frames.

## First figures (2026-12-15)

Target: `Tembra_Desktop_API37`, the Android 17 desktop emulator on the development Mac
(Apple silicon, `emulator-5582`, headless, host GPU), debug build of the engine's test APK,
the whole engine module's device lane running (158 tests, 159 in the third run). Three runs of
the lane.

| Path | Run 1 | Run 2 | Run 3 | Bound |
|---|---|---|---|---|
| `play()` with a rule set while stopped, until armed (two heads built before the clock started) | 10.1 ms | 18.7 ms | 12.1 ms | 50 ms for the call itself |
| `setRepeat` while playing, until armed (a plain and a stretched head on the streamer thread) | 25.8 ms | 30.9 ms | 25.3 ms | 200 ms (FR-057) |

In both runs of `aRuleSetWhilePlayingIsArmedOnceBuiltAndTenReplacementsCostNoPassage` the ten
replacements of the rule, each made 50 ms before a span's end, cost no passage
(`inexactPassages` 0, `lateHits` 0, `brokenOutput` 0), and `aRuleOverOneBarIsArmedByPlayAndWraps`
counted two passes or more in three seconds with the playhead inside the span.

## What these figures are and are not

- They are an emulator's, on a fast host processor: a floor, not the phones' figures. The
  build is a seek and 16 384 frames of decoding a source, and for a tempo-following clip a
  stretcher's warm-up besides (research R11), so it grows with the number of sources a span
  start needs and with the device's storage and processor.
- Both figures stand well inside their bounds here (the play path at a fifth to two fifths of
  50 ms with the first block and the poll included, the streamer path at an eighth to a sixth
  of 200 ms).
- The iPhone 18 Pro simulator gave no figure: the test process of `checkIos` has no output
  unit there (`DeviceFailed`), so the three real-engine repeat tests end before they open a
  transport, as the real-engine drum tests of Phase 2 do. On iOS the figure comes from a
  device.

## Pixel 6 Pro (2026-12-30, T095's device half)

`19021FDEE001AH`, Android 17, main 2a3ca989, debug build of the engine's test APK, one run of the whole device lane
(gradle-run log 0001; engine module 159 tests, no failure), run conditions applied. The `repeat armed` lines of logcat:

| Path | Pixel 6 Pro | Bound |
|---|---|---|
| `play()` with a rule set while stopped, until armed | 63.6 ms | 50 ms for the call itself |
| `setRepeat` while playing, until armed (a plain and a stretched head) | 78.5 ms | 200 ms (FR-057) |

The second is inside FR-057's 200 ms. The first is above 50 ms, but it is not the call alone: it also holds the first block and the test's
5 ms poll (see "What is measured"), so this figure neither shows nor rules out that Play stays inside its 50 ms on this phone.

## Pixel 6 Pro, measurement build (2026-12-30, part of T159)

Main `d30b5fc6`, `perf` build, the project of `repeat.md` (one bar at 240 BPM, a tempo-following tone, a drum track with a reverb, Loop on),
read from Perfetto traces.

| What | Section | Figure | Bound |
|---|---|---|---|
| Play with a rule set: the app's whole Play call, the transport's start included | `transport.play` | 1.6 to 8.1 ms, 11 calls | 50 ms |
| Positioning the tempo-following clip's stretcher (its seek and warm-up), once per pass, 517 times | `engine.stretch` | median 9.9 ms, 95 % within 12.4 ms, longest 15.2 ms | 341 ms, for the whole of serving what follows the head |

The second is the costly part of serving what follows a head, not all of it: the decoding and the wait for the streamer thread's turn
are outside the section. That no head ran out is shown by `audio.starvation` and `audio.inexactPassages`, both 0 over the 515 passes.

**A gap in the instrumentation.** contracts/perf-instrumentation.md says each head-build time is written to the log in a measurement build.
No such line exists in the code; only the engine's device tests print an arm time. So the rest of T159's timings cannot be taken from
any build of `d30b5fc6`, on either device, without a code change.

## Owed

| What | Where | Task |
|---|---|---|
| The figure on the iPhone 14 | needs a log line in the app (see the gap above): the engine's tests run on the simulator only | T095's device half |
| On both reference devices: Loop switched on and the pattern's length changed at scripted distances from a span's end, with plain and with tempo-following clips; the time from a seek and from a tempo change to heads handed over (inside the 200 ms grace of rule 15); the whole time to serve what follows a tempo-following clip's head (inside the head's 341 ms) | needs the log lines first; quickstart §14 | T159 |
| The time of Play with a rule set (inside 50 ms) | iPhone 14 | T159 |
