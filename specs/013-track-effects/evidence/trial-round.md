# The trial round of the `effects` journey (T156)

What the journey's first complete round on the reference Android phone measured, what it showed that the
feature had to answer, and what was changed for it. Contract:
[perf-instrumentation.md](../contracts/perf-instrumentation.md), "Journey `effects`". A trial round is not
published and gates nothing; the labelled sessions after the merge are T172's.

## The round

`uv run tracepulse run --device pixel6 --label 013-track-effects-fable --journeys effects --rounds 1
--no-publish --no-build --apk … --test-apk …`, the measurement build of commit `6b35234f`.

- Pixel 6 Pro, Android 17 (`CP3A.261005.002.A1`), on USB, 60 Hz, airplane mode, battery 100 %, 24.6 °C.
- Round `20261129T190542Z_013-track-effects-fable`, 2026-11-29 21:05 to 22:59 (1 h 54 min): status
  `succeeded`, badge `noisy`, all 85 gate entries inactive (no clean history under this label).
- Both phases ran their twenty passes; every required section is present (the seven `timeline.*` sections
  and `engine.settingApply`); `audio.brokenOutput` is 0 in every pass of both phases; no under-run, no
  input overrun, no master clip, no overload notice, the callback's thread real-time in every pass.

Two earlier attempts did not get this far, both for reasons outside the feature's code: on 2026-11-25 the
journey lost taps on the mixer sheet while it slid (the journey's taps now wait for their control to stand
still), and on 2026-11-26 the pull of the load phase's traces was cut by a drop of the USB link (the
pipeline now makes a pull again). Both are in `screenshots/NOTES.md`.

## The figures

Median of twenty passes, with the 90th percentile and the largest where they say more.

| | `effects` (the demo, 4 clips, a rack built up to five effects) | `effects-load` (8 clips, 26 effects) |
|---|---|---|
| Pass | 138.7 s | 38.9 s |
| Frame time, median / 90th / 99th percentile | 7.8 / 10.5 / 13.9 ms | 8.2 / 11.3 / 14.3 ms |
| Frame overrun, 90th percentile (negative: early) | −4.1 ms | −3.3 ms |
| Callback, average | 108 µs | 674 µs |
| Callback, longest of a pass (median; largest pass) | 616 µs; 919 µs | 1 572 µs; 2 014 µs |
| Callbacks over the burst's 2 ms | 0 | 1 in each of two passes |
| Under-runs | 0 | 0 |
| Starvation | 0 | 24 (8 to 48) |
| Memory, peak | 176 MB | 146 MB |
| `timeline.rackOpen` | 0.33 ms | 0.33 ms |
| `timeline.masterRackOpen` | 0.28 ms | n/a |
| `timeline.effectAdd`, twelve adds | 14.3 ms | n/a |
| `timeline.cardMove`, four moves | 1.5 ms | n/a |
| `engine.settingApply` | 6.6 ms for 1 036 settings (6.4 µs each) | 4.4 ms for 769 (5.7 µs each) |
| `timeline.projectSave` | 481 ms in 42 saves | 445 ms in 20 saves |

The three drag and glide sections (`timeline.curveDrag`, `knobDrag`, `curveGlide`) span their gestures, so
their sums are the gestures' own lengths (28.6 s, 11.5 s and 2.5 s a pass); what a drag costs a frame is in
the frame times above: the 99th percentile frame of both phases is inside one 16.7 ms frame (SC-004), with
one pass of forty at 25.9 ms.

One badge: `noisy`, which a round carries when the passes of a metric that is not a section scatter by more
than 15 % (coefficient of variation). Here two of the first phase's did: its 99th percentile frame (0.18:
the one pass at 25.9 ms against 13.9 ms) and the memory at the journey's end (0.20: 109 to 188 MB from pass
to pass; the peak scatters by 0.04).

## Finding 1: the starvation was the journey's own seek

SC-005 asks for zero starvation while the load project plays; the round read 8 to 48 a pass.

The load phase played, opened the first track's rack and then tapped "skip to start" so that the 31-second
loops would last the thirty-second drag. That tap is a seek while the project plays. Feature 009's
transport answers such a seek in the callback: the clock moves at once and each clip's reader is asked for
the new place, and until its reader has arrived a clip plays silence and counts one starvation a
callback. Eight clips over one to six callbacks give the 8 to 48.

The twenty traces agree: `audio.starvation` rises once a pass, in the second after that seek
(the counter is sampled once a second), and not again in the thirty seconds of playing and dragging that
follow. Nothing starved because of the 26 effects.

Changed: the journey now pauses, skips to the start and plays again (a seek while stopped is primed
before Play is answered), on both platforms; the contract says so. After the change, on the same phone
(2026-11-30, the load phase alone, twenty passes, three traces read): no starvation in any of the three.
The iPhone 14's round of the same day read 0 as well (below).

The same check found that the Android journey could not tell whether the project played: it read the
play button's description, which UiAutomator finds on a child of the tagged node, not on the node itself,
so its "pause if playing" never paused. It reads the button's glyph now (`transport.play.icon.PauseFilled`).
A screen reader is not affected: it puts the node and its child together.

## Finding 2: the longest callback on the Pixel 6 Pro is the phone's clock, and it is over SC-005's line

SC-005 asks for a peak callback load under 70 %. In the load phase the callback took 674 µs on average,
34 % of the 2 ms burst, and the longest callback of a pass took 1.43 to 2.01 ms: 72 to 101 %. One callback
was over the burst in each of two passes of twenty. No under-run was counted, and nothing was heard to
check: a round plays with the music stream silent.

What the traces say (the scheduler's record of the callback's thread, `AAudio_…`, from Play to the end of
a pass):

- The thread runs on the four small cores for 97 % of its time, at 0.9 to 1.3 GHz for most of it. A run
  there lasts 0.79 ms on average; on a middle core 0.39 ms, on a big one 0.24 ms.
- The work of one callback does not vary: on a small core the median run times the clock's frequency is
  the same at every frequency step from 0.93 to 1.8 GHz, about 1.0 ms at 1 GHz (0.56 ms at the cores'
  1.8 GHz, 1.04 ms at 0.93 GHz).
- The long callbacks are the moments the small cores' clock stands at its two lowest steps, 574 and
  738 MHz. In one pass 45 of 17 941 callbacks after the last Play took more than 1.4 ms (0.25 %), and the
  twelve longest ran at 574 MHz (nine), 738 MHz (two) and 930 MHz (one).
- The first second after Play holds a jump of its own (the longest callback so far goes from about 0.1 ms
  to 1.0 to 1.7 ms). Probably the racks going from idle to working within one callback on a clock that
  was low while the thread had little to do; this was not looked into further.

So the 26 effects cost what the host's table predicts and no more, and the peak is a matter of where and
how fast Android runs a thread that keeps well inside its deadline.

Tried and not kept: Oboe's performance hint (`AudioStream::setPerformanceHintEnabled(true)`, ADPF on this
phone), with the same journey on the same phone the same morning (three traces of each read for the
longest callback, two of each for the rest). The hint's
deadline is the burst, and a callback at 40 % of it gives the system nothing to speed up for: the thread's
share on the middle cores rose from 2.4 to 9.6 %, the callbacks over 1.4 ms were 36 and 46 of 17 900
against 45 and 67, and the longest were 1.98 and 1.91 ms against 1.86 and 1.81 ms. The change touched every
sound the app makes on Android and moved nothing that matters, so it is not in the code.

The iPhone 14 is far inside the line (below): 8.6 % on average, 22 % at the longest.

Open, for the owner (T152's ten minutes on a release build are still to be played; this was a measurement
build with tracing on, during the journey's drags):

- a performance-hint session of the engine's own with a deadline well under the burst, so that the system
  holds a faster clock or a larger core for the thread: the middle cores' longest runs were 1.0 to 1.1 ms,
  under the line. It costs battery and needs tuning on each phone;
- lighter effects: taking the host table's figure for each effect, the two distortions (their fourfold
  rate) and the nine equalisers are about three quarters of the load project's cost;
- or another measure for Android than the single longest callback, such as no callback over the burst and
  an average under a stated share.

Since 2026-11-30 the first of these is in the engine: a session with a target of 30 % of the burst, opened
and reported from a host thread. In three passes of the load phase on this phone the longest callback was
42 to 56 % of the burst, for 0.19 W more while that project plays; the demo without effects is not moved.
The measurements, the trial with a target of half the burst and what is still to be confirmed by a labelled
round: [callback-hint.md](callback-hint.md).

## The iPhone 14

`uv run tracepulse run --device iphone14 --label 013-track-effects-fable --journeys effects --rounds 1
--no-publish`, the pipeline's own `Perf` build of `6b35234f` with the working tree's changes of 2026-11-30
(the journey's pause before its skip, the cooling wait; the record says `dirty`).

- iPhone 14, iOS 27.2.1 (`24B156`), on USB, battery 100 %, thermal state `nominal` at both tests' starts.
- Round `20261130T080616Z_013-track-effects-fable`, 2026-11-30 10:06 to 11:18 (1 h 12 min): status
  `succeeded`, no badge. `testEffectsLoadJourney` passed in 1 205 s, `testEffectsJourney` in 2 537 s, twenty
  passes each.

| | `effects` | `effects-load` |
|---|---|---|
| Pass | 97.4 s | 43.4 s |
| Callback, average (of its 21.3 ms period) | 149 µs (0.7 %) | 1 836 µs (8.6 %) |
| Callback, longest | 1 418 µs (6.6 %) | 4 700 µs (22 %) |
| Callbacks over their period, under-runs, starvation, broken output | 0 | 0 |
| Meter frames dropped | 3 | 0 |
| Memory, peak | 351 MB | 301 MB |
| CPU time a pass | 42.7 s | 23.2 s |

The audio figures are one reading a phase (the health pass after the measured run plays the phase once
more and reads the engine's counters), not twenty. The period: 2 030 callbacks in the load phase's 43.4 s,
which is 1 024 frames at 48 kHz.

What this round does not hold:

- No frame health. XCTest reports the two animation intervals (`timeline.curveDrag`,
  `timeline.curveGlide`) with a frame rate of 53 to 58 a second, no hitch and a frame COUNT of 0 in every
  pass, and the collector records no frames family for an interval without frames. On iOS
  `timeline.curveDrag` sums 0.39 s a pass (0.37 s in the load phase) against the 28.6 s and 25.6 s of the
  same gestures on the Pixel 6 Pro; why XCTest counts no frame in them is not known. SC-004 on the iPhone
  is not shown by this journey's figures.
- `timeline.rackOpen` and `timeline.knobDrag` of the first phase: sections the journey emits once, in its
  first seconds, which XCTest's signpost metric does not return (the collector's known exception); the load
  phase has its `rackOpen` (0.20 ms).

The thirteen attempts of the night before and why nine of them were refused (one phase warmed this phone
past `nominal` for the other while it charged) are in `screenshots/NOTES.md`. In this round the phone, fully charged,
was still nominal when the second test began, so the cooling wait added on 2026-11-30 did not have to wait:
it has not been seen to work on a warm phone yet.
