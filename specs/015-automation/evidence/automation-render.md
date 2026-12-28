# The cost of automation in the engine, and how hard a curve steps (feature 015, T131)

2026-12-28, on the development Mac (Apple M4 Max), from the host build of the engine's tests
(`:shared:engine:engineHostTest`: the effects' and the automation's sources at `-O2`, as in
every configuration; the renderer and the mixer unoptimised, as that lane builds them).

No trace call is on the callback: `transport_renderer.cpp` and `src/automation` write no scope
(`trace_poison` holds the real-time sources to it), and `engine.automationRender` is emitted by
`tests/automation_render_timing_test.cpp` alone, around the render call.

## 1. Timing (FR-052, contracts/perf-instrumentation.md "Engine timing")

One track with four effects, blocks of 256 frames (5 333 µs), 2 000 blocks a run, each block at
its quickest of up to three passes. Seven runs of `[automation][timing]`; the mean of a block:

| The track's curves | Mean, µs (seven runs) | Mean, of the block | Largest block, µs |
|---|---|---|---|
| Moving: its volume, its pan and eight settings of the four effects | 62.5 to 64.7 | 1.17 % to 1.21 % | 127 to 150 |
| The same ten curves, flat | 49.1 to 51.3 | 0.92 % to 0.96 % | 107 to 160 |
| No curve, the flat curves' values as plain settings | 49.2 to 53.4 | 0.92 % to 1.00 % | 83 to 163 (one run 4 261: the thread was taken away) |

- The bound is a mean of 5 % of the block's period; moving curves cost 1.2 %. Nothing had to be
  brought under it: `strip_automation.cpp` and the effects' fed control steps were left as they
  were for the cost.
- Flat against none: the difference in a run lies between -2.1 µs and +0.9 µs, inside the spread
  of either row from run to run (2 to 4 µs). A curve whose setting does not change costs what the
  plain setting costs: it steps no strip and feeds no effect, which the test asserts.
- Ten moving curves cost about 14 µs a block over the plain settings, 0.26 % of the block.

## 2. No step harder than a hand's (SC-005, FR-047)

T126's cases move every knob across its whole range three ways: a one-second ramp, a sudden
change down and a sudden change up, once by the knob's curve and once by hand through the pool's
setter, sixty calls a second, each call reaching the effect at the control tick the curve's value
does. The figure is the largest step of the curve's render over the largest of the hand's.

| | Ramp, at most | Sudden change, as committed before T131 | Sudden change, now |
|---|---|---|---|
| Distortion (4 knobs) | 0.40 (mix) | 16.9 (mix) | 1.000 (output) |
| Equaliser (12 knobs) | 0.43 (band 2, gain) | 6.2 (band 2, frequency) | 1.000 (band 4, frequency) |
| Compressor (6 knobs) | 0.92 (threshold) | 3.5 (make-up) | 1.007 (attack) |
| Reverb (4 knobs) | 0.93 (pre-delay) | 12.4 (decay) | 0.998 (pre-delay) |
| Delay (4 knobs) | 0.76 (time) | 4.0 (damping) | 1.003 (time) |

The bound is 1.05. A track's volume and pan and the master volume passed as they were
(`automation_strip_test.cpp`).

**What was wrong.** After a sudden change an effect's setting was written as the curve's value
plus an offset that fell to zero in a straight line over 10 ms, in the setting's own unit. A hand's
change goes through the setting's smoother instead: a part of what is left in each control period
(one pole, 5 ms), along the quantity the setting is smoothed in. A level in dB that rises in a
straight line makes its largest steps at the top, where the smoother has almost arrived; a
frequency or a width in a straight line of hertz crosses most of its octaves in the first period.
22 of the 30 knobs stepped harder by their curve than by hand.

**What changed** (the fed control step, T131):

- `effects/setting_smoother.h`, `effects/log_smoother.h`: `follow(exact)` and
  `follow(exact, against)`. A fed setting's smoother holds the curve's value plus what is left of
  its way to the curve; the way loses the part a step towards a target covers and lands as a step
  does. Its target is the curve's value, as a hand's would be. `pin` keeps the value in the
  setting's range while the curve goes on under a way.
- `automation/effect_feed.h`: the feed says the exact value of the tick's period and whether it
  continues the last one (`tickOf`, `FedTick`); it keeps only that a way is left (`took`), which
  keeps the setting stepped at its ticks until the way is gone, at every block size. The straight
  10 ms `Correction` is now a strip's and the master's alone, where it is the hand's own ramp.
- `effects/effect.h` (`stepSetting`, `landSetting`), `effects/compressor_effect.cpp` (the ratio,
  along the slope), `effects/reverb_effect.cpp` (the decay, along its inverse).
- A setting that is not fed steps as before: feature 013's bit-exact checksums were not
  re-recorded and pass.

**What that means for the listener.** A sudden change on an effect's setting is the sound of the
same change by hand, tick for tick (`automation_effect_test.cpp`, "a sudden change is begun within
one tick and reached as a hand's change is"): within 2 % of its way after 20 ms (FR-047) and on
the curve after about 55 ms, where the straight line was there after 10 ms. The contract's rules
9 and 10 and the table of what is heard say it as built
(`contracts/engine-c-abi-v13.md`, `contracts/automation-sound-and-timing.md` §4; research R10).

**How the test was held to the change.** With the engine's sources as committed before T131 and
the test as it is now, five of the seven `[automation][smooth]` cases fail with the figures of the
third column; with the change, all pass. The hand's calls were first made on the frame itself, one
control period later than the curve's value arrives: against a tone the largest step then falls
on another phase of the tone and the two renders are no longer comparable to a twentieth (a mix
read 2.7 times a hand's with identical values at the ticks). The hand now sends each value one
control period before its frame, as the feed does.

## 3. The whole suite

`tembra_engine_tests`: 689 cases, all passed (run from the lane's binary; the lane itself is
recorded in `screenshots/NOTES.md`).
