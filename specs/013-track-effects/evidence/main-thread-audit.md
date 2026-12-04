# Main-thread audit (feature 013, T168; contracts/skills-and-audit.md §C)

The rule feature 012 began: the main thread composes, lays out, draws and handles input, and every engine call it
makes is bounded: an atomic store, one seqlock copy, or a short section under a mutex no long command holds. This file
holds the five parts of the contract's table. Parts 1 to 3 are filled from the code and from the lanes named; parts 4
and 5 need the reference phone, which was reserved during this run. Part 5 was filled on 2026-12-04 from the labelled
session (T172); part 4 is still open.

Written on 2026-11-23 against commit `c7216962` plus this review's fixes (`423c9509`, `e42590fb`, `a2a5e59f`). Line
numbers are of that state.

## 1. Construction: every engine call the feature makes

The Kotlin side reaches the effects through the nine members of `EffectsAudio` (`:shared:engine`, ABI revision 9). A
search of `:shared:ui`, `:shared:data`, `:shared:core` and `:androidApp` for the nine names finds call sites in three
files only, all in `ui.session`; no screen, ViewModel or composable calls the engine. `RackController`, the two
ViewModels and the cards call `ProjectSession` (`edit`, `undo`, `redo`, `closeEditGroup`, `watchEffect`,
`unwatchEffect`, `overloadNoticeShown`) and read `effectTelemetry`.

| Call (`EffectsAudio`) | Call site | Who, when | Thread | Bound in the engine |
|---|---|---|---|---|
| `createEffect` | `EffectsEngineSync.kt:187` | `apply` for an `AddEffect`; `restore` for each effect an undo or redo brings back (at most the eight of one rack per step); `bind` for every effect of the project when a transport opens | main for an edit and for undo/redo; `EngineDispatchers.blocking` for the bind (`ProjectSession.kt:722`) | `EngineCore::createEffect` takes `effects_` only (`engine_core.cpp`, "Effects" section); `EffectPool::create` allocates and zero-fills the effect's buffers on the calling thread (`effect_pool.cpp:106-169`): for a delay two lines of 524 288 floats, 4.19 MB |
| `destroyEffect` | `EffectsEngineSync.kt:202` | `apply` for a `RemoveEffect`, after its rack was sent; `pushRacks` for the effects no rack names after a track was deleted or an undo | main | `effects_`; a generation bump, eight compare-and-swaps over the watch slots and a mark; the memory is freed by a later host call, two blocks after the callback let go (`effect_pool.cpp:171-190`, `:87-104`) |
| `setRack` | `EffectsEngineSync.kt:308` | every change of a rack's chain: add, remove, move, after an arrangement that moved track indices (up to 65 targets, each at most twice), undo/redo, the bind | main; blocking for the bind | `effects_`; at most eight handles resolved, the 65-rack table copied into the triple buffer (`effect_pool.cpp:192-213`) |
| `setRackOn` | `EffectsEngineSync.kt:313` | a rack's switch; before a rack's chain whenever the switch differs | main; blocking for the bind | lock-free: one atomic store (`effect_pool.cpp:217-222`) |
| `setEffectOn` | `EffectsEngineSync.kt:193`, `:209` | an effect's switch; right after the create of an effect that is off | main; blocking for the bind | lock-free: one atomic store into the handle's block |
| `setEffectParam` | `EffectsEngineSync.kt:229` | each value of an effect that differs after a settled edit, when at most four differ: a knob or handle drag, at the display's rate | main | lock-free: one atomic store and the block's version (`effect_params.h:37-40`) |
| `setEffectParams` | `EffectsEngineSync.kt:227` | the same when more than four values differ: a preset, a reset, an undo | main | lock-free: up to 24 stores between two stores of the version; a second writer of a whole set is waited out by a spin of that length (`effect_params.h:46-50`, `:78-87`) |
| `watchEffect` | `EffectWatchSlots.kt:66` | a compressor card opens or leaves (`ProjectSession.kt:532`, `:537`); after every step that may have changed a handle (`:732`, `:749`); before a watched effect is destroyed | main | lock-free: one atomic store (`effect_pool.cpp:257-263`) |
| `readEffects` | `ProjectSession.kt:1101` | `EffectTelemetry.read` from draw lambdas, once per distinct frame time however many cards read; the 10 Hz mirror of a meter's semantics | main (draw phase) | one seqlock copy of the 80-byte `tembra_effect_levels` into one scratch per engine; no allocation (`effect_pool.h:177-183`; JNI shim `nativeEffectsRead`; iOS one struct allocated once) |

A tenth call belongs to this feature although it is not an effects call:

| Call | Call site | Who, when | Thread | Bound in the engine |
|---|---|---|---|---|
| `AudioEngine.audioHealth()` | `ui/perf/AudioHealthTicker.kt:36` | once a second while the root composition lives, **in every build since this feature** (the session's overload watch, spec FR-056); before it only measurement builds composed the ticker | main | atomic loads, the platform stream's xrun count sampled on the calling thread, and the capture counters under `commands_` **tried, not waited for** since `e42590fb` |

**A finding of this audit, fixed.** At `c7216962` `EngineCore::readAudioHealth` took `commands_` with a `lock_guard`
for feature 010's capture counters. Record-stop holds that mutex for up to a second and play's prime, the open and the
close of the transport for tens of milliseconds, so the main thread of every release build could stall behind them
once a second: the pass condition "none takes `commands_`" did not hold for the feature's tenth call. The new case
"the health read of the overload watch returns within a millisecond while another thread holds the command mutex"
measured 203 ms before the change and passes after it; the read now tries the mutex and keeps the capture counters of
the reading before when a command holds it (skill review, finding 2-2).

**What the pass condition asks, and what holds by construction.**

- Settings, switches, watch and read are atomic stores or the seqlock copy on the main thread: holds, by the code
  cited above. None of the six takes any mutex.
- Create, destroy and rack are under `effects_` and never under `commands_`: holds. `effects_` is taken in five
  places of the shipped code (and in one test seam): the three calls and the pool's `open` and `close` inside `openTransport` and `closeTransportLocked`,
  where `commands_` is already held (`commands_` before `effects_`, never the other way). So a create on the main
  thread can wait for another effects call or for the pool's open or close, each a bounded sweep of 520 slots, and
  never for a command.
- "Under a millisecond on the main thread for one edit": by construction one edit is one create at most (an add) plus
  a few stores. **Not established here for a phone**: the figure rests on `NativeAudioEngineEffectsCostTest` (part 3),
  which has run on an emulator only.
- "On the blocking dispatcher for the bind": holds (`ProjectSession.kt:715-733`). A project without effects is bound
  on the caller's thread (`:717`): it makes no create, only a `setRackOn` store for each rack that is off.

**Two paths that make more than one create on the main thread**, both by the session contract, neither measured on a
device in this run:

- Undo or redo of a step that brings effects back (`EffectsEngineSync.restore`, called at `ProjectSession.kt:970`):
  a deleted track that returns creates its whole rack, up to eight effects, on the main thread. At the contract's
  bound that is under 8 ms; with eight delays it is eight allocations of 4.19 MB (2.38 MB since 2026-11-24, below).
- The end of a bind (`ProjectSession.kt:731`): the effects added while the bind ran on the blocking dispatcher are
  created on the main thread when it returns. A handful at most.

**What the actuals allocate.** Android: nothing per call; the shim copies settings and handles to its stack and the
read fills the reader's arrays and two reused scratch arrays (`NativeAudioEngine.android.kt`, "Effects"). iOS: the
frame-rate calls (`setEffectParam`, the switches, `watchEffect`, `readEffects`) allocate nothing; `createEffect`,
`setRack` and `setEffectParams` copy their array into a `memScoped` arena, one native allocation per call. That
departs from the letter of §A ("the actuals allocate nothing per call") for three calls that happen a few times per
edit, never per frame, and it keeps two threads (the bind and the main thread) off a shared scratch (skill review,
finding 2-5).

## 2. Engine tests (`engineHostTest`)

Run through the `gradle-run` wrapper on 2026-11-23 on this Mac (Apple M4 Max): `./gradlew engineHostTest
--warning-mode all`. At `c7216962`: 475 of 475 Catch2 cases. With this review's two engine fixes and their two new
cases: **477 of 477**, 59 s, zero warnings. The `overview_builder_test` flake named in the task did not occur in the
three green runs; the two other runs were the red halves of the new cases.

| What it proves | Test (file, case) | Result |
|---|---|---|
| None of the nine waits for `commands_` | `effects_abi_test.cpp`, "every one of the nine effect functions returns within a millisecond while another thread holds the command mutex" (the mutex held 200 ms; each call timed alone; a delay's create under 50 ms, its own allocation) | pass |
| The health read does not either | `effects_abi_test.cpp`, "the health read of the overload watch returns within a millisecond while another thread holds the command mutex" (added by this review) | pass (203 ms before `e42590fb`) |
| A setter racing a close is harmless | `effects_abi_test.cpp`, "setters that race the transport's close store into blocks that outlive it and end refused" | pass |
| A whole set of settings is taken whole | `effect_params_test.cpp`, "whole sets written from four threads reach a reader as one write or not at all"; "presets pushed from four threads are applied by a rack as one whole set each"; "a set that is being written is left alone and read at the next block" | pass |
| A stale handle is refused | `effect_params_test.cpp`, "a handle is a slot and a generation: a stale generation and an unknown handle are refused" | pass |
| A destroyed effect is not freed under the callback | `effect_pool_test.cpp`, "a destroyed effect is freed by a later host call two rendered blocks after the callback last saw it"; `effect_rack_test.cpp`, "a removed effect is held until it has faded out and freed two blocks after the rack let it go" | pass |
| Racks that exchange effects settle | `effect_rack_test.cpp`, "racks that exchange their effects in one table each let go of their own and take the other's" (added by this review) | pass (failed before `423c9509`) |
| No trace in the real-time files (the poison build) | `tests/CMakeLists.txt:94-131`: `engine_core.cpp`, `transport_renderer.cpp`, the strips, the meter and every `src/effects/*.cpp` but `effects_abi.cpp` and `effect_pool.cpp` compile a second time with the tracing facade poisoned; `trace_poison_test.cpp`, "the real-time sources build with the tracing facade poisoned" and "a translation unit that traces under the poison fails to compile" | pass |
| No allocation on the callback (the allocation hook) | `effect_fuzz_test.cpp`, "each of the five effects allocates nothing in apply, setFramesPerBeat, process, reset and readings"; "ten thousand random setting changes across the five effects on pink noise: every sample finite and within 4.0, and not one allocation"; `effect_rack_test.cpp`, "a rack of the engine's five effects under the allocation hook: sound, settings, a new order, the switches and a reset allocate nothing"; the hook itself: "the allocation hook counts what the armed thread allocates and frees, and nothing else" | pass |
| Any frame count | `effect_rack_test.cpp`, "cutting the blocks anywhere changes no sample of a rack's sound, a change of order included"; `TransportRenderer::render` cuts a callback into blocks of at most 4096 frames (`transport_renderer.cpp:123-126`) | pass |

Two limits of this evidence. The allocation hook sees `operator new`; a direct `malloc` would not be counted, and a
search of `src/effects` finds none. The hook arms the rack and the effects, not the renderer: that
`transport_renderer.cpp`'s new paths (`prepareRacks`, `renderInput`, `finishBus`, `allFinite`, `toStereo`) allocate
nothing rests on reading them: they use the renderer's vectors sized at construction and call nothing that allocates.

## 3. Facade tests

`NativeAudioEngineEffectsCostTest` (in `:shared:engine` `androidDeviceTest` and `iosTest`): with the transport open,
1 000 `setEffectParam` and reads on the main thread, median under 50 µs, 99th percentile under 1 ms, worst under
10 ms, measured once more when the worst passes 1 ms (the mixer's handling); ten delays created on the main thread,
median under 1 ms, none over 8 ms. `NativeAudioEngineBlockingDispatchTest.theEffectCallsDoNotDispatch`: the effect
calls leave the counting dispatcher's count unchanged.

I ran neither lane in this run. What `screenshots/NOTES.md` records:

| Target | Date | Result |
|---|---|---|
| `Pixel_9_Pro_Fold` emulator (API 36), `checkAndroidDevice` | 2026-11-23 | `:shared:engine` 134 of 134, the cost and dispatch tests among them; the printed medians were not kept |
| iPhone 18 Pro simulator (iOS 27.0), `checkIos` | 2026-11-23 | `:shared:engine` 135 green. The simulator's bare test process cannot open a transport, so the settings and reads are timed against a closed transport (refused by state, the same lock-free path) and the ten creates are skipped (`iosTest/…/NativeAudioEngineEffectsCostTest.kt:86-87` prints that it skipped them) |
| Pixel 6 Pro, Pixel 7 Pro, Pixel Tablet, OPPO CPH2239, Redmi Note 5, iPad and Duo simulators, desktop emulators, iPhone 14 | | not run |

So the contract's "on every Android target and simulator" is met on one emulator and, for the settings half, on one
simulator. A create's cost has been measured on no phone and on no iOS target.

## 4. Debug guard: `StrictMode` on the Pixel 6 Pro

**Open.** The reference phone was reserved for the first implementation's comparison during this run and was not
touched; no device lane and no five-minute effects session ran on it, so no `StrictMode` log exists for this build.
To close it: `adb logcat -v threadtime -s StrictMode` beside the `:shared:ui` device lane and a five-minute session
(a rack added to on a track and on the master, every kind of knob and handle dragged, a preset, a move, undo and
redo, the project playing), as feature 012's audit did. `StrictMode` would not have shown the health read's wait: a
mutex wait is not a disk or network violation.

## 5. Traces

The query of contracts/perf-instrumentation.md, run on 2026-12-04 over every trace of the effects journey in the
Pixel 6 Pro's labelled session (`evidence/perf-session.md`): five rounds of the measurement build of `d973aad3`,
twenty passes of each phase, 200 Perfetto traces, Android 17 at 60 Hz. The condition: no main-thread slice over 8 ms
inside `journey.effects` or `journey.effectsLoad` that begins in one of this feature's sections, and
`engine.settingApply` under 50 µs at the median.

How it was read. The phase is the benchmark's own slice (`journey.effects`, `journey.effectsLoad`), on the
instrumentation runner's thread of the test process. The app's main-thread slices are its top-level ones (depth 0) on
`com.tembraaudio`'s main thread; a slice counts when it begins inside the phase and inside one of the eight sections
(`timeline.rackOpen`, `masterRackOpen`, `effectAdd`, `curveDrag`, `knobDrag`, `curveGlide`, `cardMove`,
`engine.settingApply`), on whichever track the section was emitted.

**`engine.settingApply` holds.** 104 000 calls in the first phase: median 6.2 µs, 99th percentile 13.1 µs, 22 over
50 µs, the longest 1.77 ms. 78 900 in the load phase: median 5.6 µs, 99th percentile 10.9 µs, 21 over 50 µs, the
longest 125 µs.

**The 8 ms bound does not hold as written.** Every slice over 8 ms that begins in a section begins in one of the
three gesture sections, which span a whole drag or glide; none begins in `rackOpen`, `masterRackOpen`, `effectAdd`,
`cardMove` or `engine.settingApply`. They are of two kinds:

| | First phase (100 passes) | Load phase (100 passes) |
|---|---|---|
| Frames (`Choreographer#doFrame`) over 8 ms | 14 653 (`curveDrag`, `curveGlide`, `knobDrag`) | 10 918 (`curveDrag`, `curveGlide`) |
| of them over 16.7 ms | 89, the longest 27.5 ms; 45 passes with none, 36 with one, 19 with two to five | 54, the longest 26.1 ms; 50 passes with none, 46 with one, 4 with two |
| `timeline.projectSave` over 8 ms | 1 692 (600 over 16.7 ms, the longest 29.4 ms) | 1 000 (703 over 16.7 ms, the longest 50.9 ms) |

- **The project saves are not main-thread work.** `ProjectSession.persist` wraps the suspending
  `repository.save` in the section, so the main thread's slice spans the save while the main thread goes on drawing:
  the frames are nested inside it. In the eight longest saves of one pass (19 to 35 ms) the main thread ran for 3 to
  10 ms, its frames included.
- **The frames over 8 ms are within the phone's frame.** 8 ms is the frame at 120 Hz (SC-004's 8.3 ms); the session
  ran at 60 Hz, where the frame is 16.7 ms. The main thread draws about 2 570 frames a pass while a gesture section
  is open in the first phase and 1 570 in the load phase (counted in one pass of each), so roughly one in sixteen
  takes 8 to 16.7 ms. At the phone's own frame, 143 frames of the 200 passes went over it, about one in 3 000.
- **What those frames do.** In one pass of the first phase, the 133 frames over 8 ms during gestures spent their
  time drawing (888 of 1 292 ms in `traversal`) and recomposing (240 ms). Of the first phase's 89 frames over
  16.7 ms, 62 begin in a glide, 14 in a handle's drag and 13 in a knob's. In the pass with the most, all five spent
  most of their time (72 of 97 ms) drawing a second window, `Pop-Up Window`, and 73 ms of the five went to
  `postAndWait`, the main thread waiting for the render thread. That window is the effect picker, a `DropdownMenu`
  drawn in a window of its own: in a pass read in full, it is drawn while the picker opens before each add and again
  for 0.17 s from the add on, its closing animation, which overlaps the new card's curve gliding in; it is drawn in
  the six glides that start with an add and in neither of the two that a chip starts. The load phase's 54 frames
  over 16.7 ms all begin in its thirty-second drag; in one pass its two spent their time recording the activity's
  draw (19 ms) and recomposing (15 ms) while the 26 effects played. No engine call is in any of these frames: the
  longest `engine.settingApply` of the session is 1.77 ms, and the median 6 µs.

So the feature's engine calls stay off the main thread's critical path, and the drags keep within the phone's 60 Hz
frame in all but about one frame in 3 000. At 120 Hz, the frame SC-004 also names, frames as long as these would
miss it about one time in sixteen during a drag; no 120 Hz session has been run.

Outside the sections, inside the first phase, 1 843 frames went over 16.7 ms (about 18 a pass, the longest 48.7 ms);
in one pass they came at changes of screen: the picker opening, the frame after a new card's first draw, the mixer
and the master's effects screen opening. The load phase has 283 (about 3 a pass, the longest 35.3 ms). They are not
the query's, and they are recorded in `evidence/perf-session.md` under "To watch".

## 2026-11-24: the create of a delay, measured on a device

The facade test (`NativeAudioEngineEffectsCostTest.tenDelaysAreCreatedOnTheMainThreadWithinTheBounds`) ran on a
physical device for the first time, the Pixel Tablet (Android 17, kernel 6.1), and failed: a median of 4.8 ms for
one create of a delay on the main thread, against the contract's 1 ms. The emulator had passed it. The cost was the
kernel's: two rings rounded up to a power of two, 4.19 MB, filled with zeros page by page.

Changed in `engine/src/effects/delay_line.h` (T186): the ring has its exact length (2.38 MB a delay), is not filled (a
read never reaches behind the watermark, so nothing unwritten is read), and asks the kernel for all its pages in one
call where there is one (`MADV_POPULATE_WRITE`, Linux 5.14 and later), before the store per page that remains the
guarantee. On the tablet, outside the app: 2.2 ms as before, 1.0 ms at the exact length written page by page, 0.6 ms
in one call. Through the facade test afterwards: median 0.90 ms, worst 2.3 ms over ten creates; a thousand settings
and reads on the main thread: median 1.5 µs, worst 57 µs.

What stays true: one page costs the kernel about a microsecond on these phones, so a create of a delay cannot be much
under 0.6 ms on the calling thread whatever the code does. Kernels older than 5.14 (the OPPO's and the Redmi's)
refuse the one call and pay page by page.

2026-11-25, the same test inside the whole engine module (after 130 other tests, the phones warm): 1.40 ms on the
Pixel Tablet and 1.23 ms on the Pixel 7 Pro (both kernel 6.1); with the old kernels 2.3 ms on the Redmi Note 5 and
3.8 ms on the OPPO CPH2239. "Under a millisecond" does not hold for a delay on any of them. The contracts now say
what was measured, and the test holds 3 ms where the kernel has the one call and 6 ms where it has not. One added
delay therefore costs the main thread 1 to 4 ms once, on the tap that adds it; the bind of a project runs its
creates on the blocking dispatcher. If the owner wants the main thread to pay nothing, the way is to give a new
delay its pages on another thread and let the callback pass the sound dry until they are there (a new engine call
and a readiness flag): not built, a decision for the owner.

