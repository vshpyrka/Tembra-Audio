# The pattern render's cost (T137)

What the audio callback spends on the drums in one 256-frame block (contracts/perf-instrumentation.md
"Engine timing"; spec SC-007's engine side; constitution Principle I), measured by
`app/engine/tests/drum_timing_test.cpp` (T132) on 2026-12-15.

## How

- The test renders 2 000 blocks of 256 frames (10.7 s at 48 kHz) through the transport renderer, the
  harness of `transport_renderer_test` with the test kits, each inside
  `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_PATTERN_RENDER)`. That scope is written in the test and
  nowhere else: the renderer, `src/drums/drum_scheduler.cpp` and `src/drums/drum_voices.cpp` are on
  the poisoned real-time list (`tests/CMakeLists.txt`, `TEMBRA_RT_SOURCES`), so they cannot trace,
  and `trace_poison_test` builds them that way. `engine.patternRender` therefore has one emitter, the
  test.
- The load: each drum track holds one clip of a four-bar pattern whose every step holds all eight
  sounds (levels Soft, Normal and Accent in turn), at 240 BPM and swing 100. A step lasts 3 000
  frames, so most blocks start a step's eight hits and every block mixes the voices still sounding.
- Each block counts at its quickest of up to three passes from the same start through a new renderer
  (a block the scheduler interrupted is quick in another pass); a pass whose mean is inside the bound
  ends the measurement. The mean must be at most 5 % of the block's period (266.7 µs), four times
  that on a hosted CI runner.
- The host build is the one `engineHostTest` makes: no build type (no optimisation) and no
  flush-to-zero around the render call (the callback sets it in `EngineCore::onRender`). Both make
  the figures larger than the callback's, not smaller.

## Figures

Apple M4 Max, macOS 27.2.1, `tembra_engine_tests "[drums][timing]"` after `engineHostTest`
(gradle-run log 0061, NOTES row 193):

| Drum tracks | mean, µs | mean, of the block | largest, µs | largest, of the block |
|---|---|---|---|---|
| 1 | 16.5 | 0.31 % | 31.6 | 0.59 % |
| 4 | 53.4 | 1.00 % | 107.2 | 2.01 % |

No late hit in either. One track is a sixteenth of the bound; four cost about 3.2 times one.

## Outcome

Inside the bound with room: nothing in `drum_scheduler.cpp` or `drum_voices.cpp` was changed for
cost. On the devices the pattern's cost is part of the callback load the sessions read
(`audio.max_callback_us`, `audio.avg_us`), which the `pads-load` phase holds with four such tracks
beside feature 013's 26 effects.
