# Engine timing: what one render block of a rack costs (T022, T074)

The table `effect_timing_test` (`[effects][timing]`, `app/engine/tests/effect_timing_test.cpp`) prints,
copied as printed. Contract: [perf-instrumentation.md](../contracts/perf-instrumentation.md) "Engine
timing". It is a host figure: the reference devices' own are the labelled sessions' (SC-005).

## The measurement

- One 256-frame block at 48 kHz lasts 5 333 µs. The bounds: the median block under 10 % of that
  (533 µs), no block over 50 % (2 667 µs); four times both when `GITHUB_ACTIONS` is set.
- Timed, with a steady clock inside `TEMBRA_TRACE_SCOPE(engine.rackProcess)`: what the callback does
  for one rack in one render block, that is the pool's table read, the rack's `prepare()`, its
  `process()` over 256 frames and the pool's `endBlock()`, with flush-to-zero set as
  `EngineCore::onRender` sets it. 2 000 blocks of pink noise at −18 dBFS rms (peaks at −6 dBFS) after
  40 blocks to settle; the noise is made outside the timed stretch.
- The worst block: the 2 000 blocks are run up to three times with the same noise through a new rack,
  and each block counts at its quickest. A block that is slow because of what it computes is slow every
  time; one during which the scheduler took the thread is not. A pass whose worst block is inside the
  bound ends the measurement: every figure below is of one pass, since no block came near 2 667 µs.
- The effects' sources are built at `-O2` (engine `CMakeLists.txt`); the test and its harness are not
  optimised (the host build passes no flag), which is in the figures.

## The machine

Measured on 2026-11-23 at commit `76774e34` plus the timing test: Apple M4 Max (Mac16,5; 12
performance and 4 efficiency cores), 64 GB, macOS 27.2.1 (26B131), Apple clang 21.0.0
(clang-2100.3.34.2), arm64. Run directly, `tembra_engine_tests "[effects][timing]"`, on a machine
that was not kept idle for it.

## The table

| One 256-frame block through | median, us | median, of the block | worst, us | worst, of the block |
|---|---|---|---|---|
| Distortion, defaults | 32.6 | 0.61 % | 44.3 | 0.83 % |
| Parametric EQ, defaults | 0.1 | 0.00 % | 0.2 | 0.00 % |
| Compressor, defaults | 2.2 | 0.04 % | 20.9 | 0.39 % |
| Reverb, defaults | 3.8 | 0.07 % | 16.2 | 0.30 % |
| Delay, defaults | 1.0 | 0.02 % | 6.4 | 0.12 % |
| Parametric EQ, four bands sounding (Vocal Presence) | 6.6 | 0.12 % | 13.8 | 0.26 % |
| The rack of five, defaults | 39.6 | 0.74 % | 50.8 | 0.95 % |
| The rack of five, the reference chain's presets | 45.5 | 0.85 % | 168.7 | 3.16 % |

## Reading it

- **The bound holds with room**: the rack of five at its defaults takes 0.74 % of a block at the
  median against 10 %, and 0.95 % at the worst against 50 %.
- **The default equaliser is flat** and does no work (it passes its input untouched), so the bound is
  also asserted for the reference chain's presets (Warm Tube, Vocal Presence, Punchy, Small Room,
  Slapback), where all five work: 0.85 % and 3.16 %.
- **The distortion is the cost**: four times the rate through two half-band stages each way is
  five sixths of the rack.
- **Medians repeat, worst blocks do not.** Over three runs on this machine the medians of the two
  racks were 39.5, 39.6 and 36.2 µs and 45.2, 45.5 and 41.5 µs; their worst blocks ranged from 50.8 to
  68.6 µs and from 56.3 to 168.7 µs, which is the machine and not the code.
- The test takes about half a second.
