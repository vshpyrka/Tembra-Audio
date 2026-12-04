# Post-merge performance sessions (T172), 2026-11-30 to 2026-12-04

The labelled sessions the perf contract asks for after the merge of #31 (feature 013, `d973aad3`), on the two
reference phones, read against the sessions before them, with every onset and gate notice explained. Contract:
[perf-instrumentation.md](../contracts/perf-instrumentation.md), "Labelled sessions after the merge". The other three
targets of that list were not run; see "Not run".

## What ran

| Device | Label | Code | Rounds | Notes |
|---|---|---|---|---|
| Pixel 6 Pro (`19021FDEE001AH`) | `013-track-effects` | measurement build of `d973aad3`, the merge of #31, before the callback hint of #33 (round 1 names `ed9176bd`: the same commit before the history rewrite of 2026-12-01, which changed only perf test fixtures and notes) | 5 succeeded: `20261201T095125Z`, `20261201T144859Z`, `20261201T202152Z`, `20261202T002206Z`, `20261202T042612Z`; 1 failed: `20261201T181911Z` | Android 17, USB, 60 Hz, airplane mode, battery 17 to 29 °C; 3 h 28 min to 3 h 33 min a round |
| iPhone 14 (`00008110-001049660E3A401E`) | `013-track-effects` | Perf configuration at `3619fd30`, the head of #35: the app of `d973aad3` plus Android-only changes (#33, #34), and the pipeline's one invocation per journey | 5 succeeded: `20261202T095851Z`, `20261202T164534Z`, `20261203T021149Z`, `20261203T175018Z`, `20261204T061120Z`; 4 failed before #35 | iOS 27.2.1, USB, Wi-Fi, battery 100 %, thermal state nominal at every test's start; 4 h 43 min to 5 h 42 min a round |

Every successful round ran all ten journeys (startup, tuner, metronome, timeline, recording, mixer, effects,
effects-load, stress, windowing) with 20 iterations each. On the iPhone XCTest returns fewer for some journeys:
the timeline's 1 to 10 of 20, the stress journey's 6 to 16, the mixer's 16 and 19 in two rounds and the windowing
journey's 19 in one. That earns every iPhone round the `short-iterations` badge, and it predates this feature; the
iPhone's timeline figures rest on few passes.

### The Pixel 6 Pro's failed round

`20261201T181911Z` failed in the effects journey twice ("FAILURES!!! Tests run: 1, Failures: 1"). The phone was at
31 °C, and its own touchscreen (`sec_touchscreen`, `/dev/input/event3`) was reporting about twelve touches a second
along the top 74 px of the screen, full width, that nobody made: the journey's taps never found their controls at
rest. The touches stopped as the phone cooled. The three rounds after it ran one at a time behind a guard that
started a round only when the touchscreen was quiet and the battery under 29 °C and would have interrupted it,
unpublished, at the first stray touch. It never had to.

### The iPhone 14's failed rounds, and what changed

| Round | Code | Failure |
|---|---|---|
| `20261130T191246Z` | `ed9176bd` | the runner could not be installed: its 7-day provisioning profile had expired |
| `20261201T062413Z` | `0534968b` | "Timed out while enabling automation mode": the phone was asking for its passcode to enable UI Automation |
| `20261201T145843Z` | `f204a09e` | the round's single `xcodebuild` invocation reached the pipeline's 4-hour limit (`rc=124`) |
| `20261202T094259Z` | `ffe048b6` | the first invocation failed inside XCTest: "Failed to determine whether continuity display is enabled: Timed out" |

The third is the one that mattered. A round ran every journey in one `xcodebuild test-without-building`, and
XCTest's on-device measurement service (`MetricMeasurementHelper`, which reads the signposts behind
`measure(metrics:)`) slowed down the longer its runner lived: in three full rounds the effects journey's load
phase stood still at its first Play until its one-hour allowance ended it. #35 (merged 2026-12-02) runs one
invocation per journey with a 90-minute limit, waits at the passcode prompt (trying again every 5 minutes for up
to 12 hours), and runs a failed invocation once more. All five rounds after it succeeded, each with every journey.

Three of them needed a journey run twice:

- Round 1: windowing, after the same continuity timeout as `20261202T094259Z`.
- Round 2: mixer, after "perf anchor 'mixer.strip.pan.0' not found" at the end of its first 53 minutes.
- Round 3: windowing, which stalled (below); its first attempt was stopped by hand after 31 minutes at the owner's
  word and the second passed in 13 minutes.

## The report's verdict

`tracepulse sync` and `analyze` on 2026-12-04 (124 records on six devices; the published page is
https://vshpyrka.github.io/Tembra-Audio/). Of the detections whose onset falls in the 013 rounds, one is
CONFIRMED and none is SUSPECT: `app.size_bytes` on the Pixel 6 Pro. The rest (24 on the Pixel, 28 on the
iPhone) are PRELIMINARY: a step in a single round that the detector has not seen persist.

The gate flags two metrics above their limit on the Pixel's last round, and seven stress metrics on the iPhone's
first three rounds (none on its fourth and fifth). Each notice and its cause:

| Notice | Cause |
|---|---|
| `app.size_bytes` +1.5 %, CONFIRMED (Pixel 6 Pro: 26.90 to 27.29 MB) | the feature itself: five effects in the engine, the effect cards, the curve toolkit and their strings |
| iPhone `stress/*` above limit in rounds 1 to 3: `audio.callbacks` +1 485 to +1 498 %, `audio.max_callback_us` +764 to +892 %, `cpu.instructions_k` +471 to +489 %, `cpu.time_ms` +295 to +342 %, `journey.duration_ms` +196 to +207 %, `memory.end_kb` +61 %, `memory.peak_kb` +79 % | the reference, not the feature. The iPhone's only published stress rounds before these are October's (007 and 008), from before the stress journey played a project (009), recorded a take (010) and opened the 24-track stress project's mixer (012). The five 013 rounds agree with each other (journey 66.8 to 67.0 s, longest callback 119 to 144 µs, no under-run or starvation), and rounds 4 and 5 read within limits once the gate's baseline held three of them |
| Pixel `metronome/memory.peak_kb` +17.8 % (last round; limit 15 %) | the small journeys' peaks rose by about 7 MB: the metronome's from 87.7 to 89.0 MB in every round of the 010 and 012 sessions to 94.2 to 104.8 MB in these five (median 95.3 MB, +7.9 % on 012), the tuner's from 88.0 to 94.6 MB (+7.5 %). The peaks of the journeys that play the demo project moved −3.8 to +3.4 %. The cause is not established here; see "To watch" |
| Pixel `stress/memory.end_kb` +16.1 % (last round; limit 15 %) | the memory at the journey's end: 105.8 to 114.4 MB in the 012 session, 121.1 to 131.4 MB in this one (median 123.1 MB, +13.5 %); the 010 session read 129.6 to 135.5 MB. The same journey's peak moved from 182.0 to 185.1 MB (+1.7 %). The end figure depends on when the collector last ran, and the end figures of the other journeys moved by −5 to +28 MB |
| Pixel `windowing/journey.duration_ms` +15.4 % (PRELIMINARY) | the journey changed after 012's session: since `91b3878e` the journeys open their project card through `tapProjectCard`, which in landscape first scrolls the Projects grid to the demo card. The windowing journey is the one that reaches Projects in landscape: 19.3 to 22.5 s |
| the other PRELIMINARY steps | on the iPhone, the stress journey's steps at round 1 are the October reference of the row above. Otherwise: on the Pixel, memory steps of 4 to 32 % (at the end and at the peak) that point both ways within the session; on the iPhone, CPU steps of 6 to 12 % both ways in the tuner, metronome, windowing and stress journeys, and the health pass's single readings (the effects phases' last callback and dropped meter frames; the stress journey's master clips, 0 to 5 a reading, from a project that clips the master by design: the Pixel counts 14 755 in every pass of both sessions); and single-round section steps (`recording/section.transport.recordStart.sum_ms`: Pixel +43.6 % then −45.5 %, iPhone −93 % then +1 308 %; on the iPhone `effects/…projectSave` −30 % and `effects-load/…curveDrag` +5 %). Nothing persisted |

## Against the previous session (the regression check)

**Pixel 6 Pro**, the five rounds against the ten of the `012-mixer` session (2026-11-13, `827ccf98`, now
`898ae1f0`), medians of the round medians:

| Metric | 012 | 013 | Change |
|---|---|---|---|
| startup ttid / ttfd | 237.5 / 333.6 ms | 229.8 / 326.2 ms | −3.2 % / −2.2 % |
| tuner frames p50 / p99 | 6.05 / 17.49 ms | 5.94 / 16.91 ms | −1.7 % / −3.3 % |
| metronome frames p50 / p99 | 5.66 / 12.29 ms | 5.59 / 12.01 ms | −1.2 % / −2.2 % |
| timeline frames p50 / p99 | 8.83 / 14.63 ms | 8.79 / 14.65 ms | −0.5 % / +0.2 % |
| recording frames p50 / p99 | 8.46 / 14.41 ms | 8.41 / 14.40 ms | −0.5 % / −0.1 % |
| mixer frames p50 / p99 | 9.48 / 14.39 ms | 9.35 / 14.43 ms | −1.3 % / +0.3 % |
| stress frames p50 / p99 | 8.96 / 14.43 ms | 8.92 / 14.50 ms | −0.5 % / +0.5 % |
| windowing frames p50 / p99 | 7.08 / 16.18 ms | 6.95 / 16.29 ms | −1.9 % / +0.7 % |
| memory peak: timeline / mixer / recording / stress | 161.7 / 155.8 / 137.8 / 182.0 MB | 161.2 / 161.2 / 135.1 / 185.1 MB | −0.3 / +3.4 / −2.0 / +1.7 % |
| memory peak: metronome / tuner | 88.3 / 88.0 MB | 95.3 / 94.6 MB | +7.9 / +7.5 % |
| project save, per save: mixer / recording | 12.3 / 16.5 ms | 12.4 / 17.9 ms | +0.6 / +8.7 % |
| APK | 26.90 MB | 27.29 MB | +1.5 % |

No frame percentile of the existing journeys rose by more than 0.7 %; the largest changes are falls (tuner p99
−3.3 %, metronome p99 −2.2 %).

**iPhone 14.** The iPhone's 012 session measured only startup, tuner and metronome (five rounds, 2026-11-13):

| Metric | 012 | 013 | Change |
|---|---|---|---|
| startup ttid / ttfd | 532.1 / 567.0 ms | 535.0 / 569.2 ms | +0.5 % / +0.4 % |
| tuner journey / CPU / memory peak | 8.04 s / 3.40 s / 157.9 MB | 8.05 s / 3.18 s / 158.5 MB | +0.1 / −6.4 / +0.4 % |
| metronome journey / CPU / memory peak | 22.63 s / 6.77 s / 156.7 MB | 22.67 s / 7.22 s / 157.1 MB | +0.2 / +6.7 / +0.3 % |

The timeline, recording, mixer, stress and windowing journeys have no published iPhone round since October to
compare with: these five rounds are their first reference on the phone. The iPhone's records hold no frame times
for any journey.

## The feature's own journey

Median of the five round medians; "longest" is the longest callback of a pass, the median over passes, with the
largest of any pass after it.

| | Pixel 6 Pro, `effects` | Pixel 6 Pro, `effects-load` | iPhone 14, `effects` | iPhone 14, `effects-load` |
|---|---|---|---|---|
| Pass | 97.0 s | 43.4 s | 97.4 s | 43.5 s |
| Frame time p50 / p90 / p99 | 7.99 / 10.70 / 14.36 ms (largest pass p99 27.4 ms) | 8.28 / 11.57 / 14.39 ms (largest 15.07 ms) | not reported | not reported |
| Callback period | 2 ms burst | 2 ms burst | 21.3 ms | 21.3 ms |
| Callback, average | 109 µs (5.5 %) | 667 µs (33 %) | 181 µs (0.8 %) | 1 831 µs (8.6 %) |
| Callback, longest | 665 µs (33 %); 1 280 µs (64 %) | 1 685 µs (84 %); 2 676 µs (134 %) | 1 407 µs (6.6 %); 1 444 µs | 4 708 µs (22 %); 4 757 µs |
| Callbacks over the period | 0 | one, in 8 of the 100 passes (1 to 3 in each round) | 0 | 0 |
| Under-runs, starvation, broken output, overload notices, master clips | 0 | 0 | 0 | 0 |
| Memory peak | 152.0 MB | 139.3 MB | 343.4 MB | 288.5 MB |
| `timeline.rackOpen` | 0.32 ms | 0.32 ms | n/a | 0.19 ms |
| `timeline.masterRackOpen` | 0.31 ms | n/a | 0.10 ms | n/a |
| `timeline.effectAdd` | 14.0 ms for 12 adds | n/a | 0.86 ms | n/a |
| `timeline.cardMove` | 1.5 ms for 4 moves | n/a | 0.45 ms | n/a |
| `engine.settingApply` | 6.8 ms for 1 040 settings (6.5 µs each) | 4.6 ms for 789 (5.8 µs each) | see below | see below |

The iPhone's audio figures are one reading a phase, from the health pass that plays the phase once more after the
measured run, and four rounds have them: in round 2 both health passes met the passcode prompt at 00:19 and the
health pass, unlike the measured invocations, does not wait for it. The iPhone's section sums are what XCTest's
signpost metric returns, which is not every interval: `engine.settingApply` and `timeline.knobDrag` come back
partly or not at all (the collector's known exception, [trial-round.md](trial-round.md)), so they are not read
here.

Against the contract's expectations:

- **SC-004, a drag or glide within one frame.** On the Pixel 6 Pro, at 60 Hz, the rounds' 99th percentile frame
  is 14.3 to 14.5 ms in both phases against the 16.7 ms frame; seven passes of the first phase's hundred read 25
  to 27 ms, none of the load phase's. In the traces, 143 main-thread frames of the 200 passes went over 16.7 ms
  while a drag or glide was open, about one in 3 000 (below). At 120 Hz, which this session did not run, frames as
  long as these would miss the 8.3 ms frame about one time in sixteen. On the iPhone XCTest reports the drag and
  glide intervals without frames, so these figures do not show SC-004 there ([trial-round.md](trial-round.md)).
- **`audio.brokenOutput` 0, under-runs and starvation 0 in both phases:** on both phones, in every round.
- **SC-005, a peak callback load under 70 %.** The iPhone 14 is at 22 %. The Pixel 6 Pro is not: the longest
  callback of a pass is 82 to 90 % of the burst (round medians 1 638 to 1 804 µs), and 8 passes of the 100 have one
  callback over it. These rounds ran the build before the callback hint. The hint, in `main` since
  #33, measured 42 to 56 % on the same phone in three passes ([callback-hint.md](callback-hint.md)); a labelled
  round with it is still to run.
- **The startup family within the gate:** Pixel −3.2 % and −2.2 %, iPhone +0.5 % and +0.4 %.
- **Every SUSPECT or CONFIRMED onset explained:** the one CONFIRMED onset is the APK's size, above.

## The main-thread query

Run over all 200 traces of the effects journey in the Pixel's session; the method and the figures are in
[main-thread-audit.md](main-thread-audit.md), part 5. In short:

- `engine.settingApply` takes 6.2 µs at the median in the first phase and 5.6 µs in the load phase (the contract's
  bound is 50 µs); 43 of 182 900 calls took over 50 µs, the longest 1.77 ms.
- The contract's "no main-thread slice over 8 ms that begins in one of the feature's sections" does not hold as
  written. Every such slice begins inside a drag or glide, and they are frames of 8 to 16.7 ms (about one in sixteen
  drawn during a gesture) and project saves, whose section spans a suspending save while the main thread goes on
  drawing. 8 ms is SC-004's frame at 120 Hz; at the phone's 60 Hz frame, 143 frames of the 200 passes went over,
  about one in 3 000, the longest 27.5 ms. In the first phase most of them come where an add's glide overlaps the
  effect picker's closing animation, and the main thread waits for the render thread to draw both windows; in the
  load phase they are the drag's own frames while 26 effects play. No engine call is in them.

## The iPhone's windowing journey stalled twice

In rounds 3 and 5 the windowing journey's first attempt went slow at the same step. The journey turns the phone
between portrait and landscape four times in about four seconds on the metronome screen while the metronome
plays. Right after the fourth turn the app stopped reporting idle to XCTest, and from then on every tap and turn
waited out XCTest's full 60-second idle timeout ("App animations complete notification not received, will attempt
to continue"), on every screen the journey visited afterwards (projects, timeline, tuner).

- Round 3: from 484 s into the attempt. After 1 706 s it had made 131 of the journey's 211 taps; it was stopped
  and run again, and the second attempt passed in 13 minutes without a single timeout. A screenshot during the
  stall showed the Timeline stopped, with nothing visibly moving.
- Round 5: from 219 s, after the same four turns. It recovered by itself after 22 timeouts and passed in 36
  minutes. The pipeline kept 19 of its 20 passes, and they read like the other rounds' (journey 32.0 s against
  30.5 to 31.9 s), so the record's windowing figures are not inflated by the waits.

Rounds 1, 2 and 4 did not stall. Whether the app or iOS keeps an animation open is not established; the next step
is to reproduce the four turns on the phone outside the pipeline.

## Not run

- The Pixel 7 Pro, the Pixel Tablet and the desktop emulator, the contract's other three targets.
- A labelled round on the Pixel 6 Pro with the callback hint, for SC-005's record on the build that has it.

## To watch

- **Pixel 6 Pro memory.** About 7 MB more at the peak of the metronome and tuner journeys in every 013 round, with
  the peaks of the journeys that play a project unchanged. The next look is a heap dump at the metronome screen on
  the builds before and after #31.
- **The iPhone's health passes and the passcode prompt.** Round 2 lost both effects health readings to it. The
  health passes could wait at the prompt as the measured invocations do.
- **iPhone metronome CPU** +6.7 % (instructions +7.9 %, PRELIMINARY) with the journey's length unchanged, beside
  the tuner's −6.4 %.
- **The Pixel's frames at changes of screen.** Outside the query's sections the first phase has about 18 frames a
  pass over 16.7 ms (the longest 48.7 ms): the picker opening, the frame after a new card's first draw, the mixer and
  the master's effects screen opening. The seven passes whose 99th percentile reached 25 to 27 ms differ elsewhere:
  their main thread drew about four times as many frames of 8 to 16.7 ms outside the gesture sections as the other
  passes did (median 396 against 102), with the same number over 16.7 ms (19 against 18), and one of them drew 506
  frames over 8 ms inside the sections against a usual 137. What kept those frames busy was not looked into.
- **The effect picker closing over the new card's glide.** On the Pixel the picker's dropdown, a window of its own,
  plays its closing animation while the added card's curve glides in. 62 of the first phase's 89 frames over 16.7 ms
  inside a gesture section begin in a glide, and six of the journey's eight glides start with an add. Whether the
  two animations should overlap is a question for the next look at the add.
