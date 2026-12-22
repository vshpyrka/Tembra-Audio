# Thread audit (feature 014, T162; contracts/skills-and-audit.md §C)

Part C of the contract names six places where this feature's code runs, each with a pass condition,
and two paragraphs on the callback and the draw phase. This file reads every pass condition against
the code, claim by claim, with the file and the line that holds it or breaks it.

Written on 2026-12-15 against the working tree of branch `014-drum-sequencer` (every change
uncommitted, over `4432a3d4`); line numbers are of that state, paths are relative to the repository.
The audit ran nothing: no Gradle, no CMake, no test. Where a pass condition rests on a test, the test
is named and its result is the one recorded for the last run of its lane in the numbered run table
of `specs/014-drum-sequencer/screenshots/NOTES.md` ("row" below is that table's number):

- the engine host lane, `engineHostTest`: 610 of 610 on 2026-12-15 (row 193);
- the JVM lane: `DrumsAckWatcherTest` 6 of 6 and `DrumsEngineSyncTest` 15 of 15 (row 195), the whole
  of `checkAndroidHost` 2 326 tests, 0 failed (row 197), both on 2026-12-15;
- the device lane on `Tembra_Desktop_API37`, Phase 10's state: the UI module's 2 485 tests, 2 skipped
  (row 192), which hold the Pads UI tests cited below.

## Verdicts

| Part | Verdict |
|---|---|
| 1. The callback | Meets, with two statements of the pass condition that the code does not match: the wrap's loops run over the arrangement's clips, bounded at 1 024, not 256 (**F1**), and a head's entry is found by a search of up to 128 entries, not by one comparison (**F2**). Every loop is bounded |
| 2. The streamer thread | Meets |
| 3. Host threads | Meets the ABI table's bounds and the tap's mutex scope. Play with a rule: 10 to 19 ms against 50 ms on the desktop emulator, owed on the reference devices. **F3**: `tembra_transport_set_repeat` waits for the streamer's work mutex, a wait the ABI table does not name |
| 4. The blocking dispatcher | Meets |
| 5. The main thread | The copy under a mutex the callback never takes: meets. `pads.stepToggle` and `pads.stepPaint` within a frame in sessions: open, no session has run. Observation **O1** on the mutex |
| 6. Measurement builds only | Meets |
| The callback (paragraph) | Meets, but for one word: the heads come through a fifo, not a triple buffer (**F4**) |
| The draw phase (paragraph) | Meets |

## 1. The callback

> `drum_scheduler`, `drum_voices`, the drain of `drum_triggers`, the wrap, the match and the read of
> a head. In `TEMBRA_RT_SOURCES` (the trace poison holds: no trace scope in any of them);
> `drum_alloc_test` with the allocation hook shows no allocation; no mutex is taken; every loop is
> bounded by 64 tracks, 256 clips, 32 events, 16 voices, 64 taps, the block's frames, and the wraps in
> a block by `frames / 480 + 1` (ABI rule 13); a head's entry is found by the source's handle, one
> comparison per source

**The way in.** The device's callback enters `EngineCore::onRender`
(`app/engine/src/core/engine_core.cpp:351-359`), which calls `EngineCore::render` (`:393-411`) and,
with a transport open, `TransportRenderer::render`, which cuts the callback into blocks of at most
4 096 frames (`app/engine/src/transport/transport_renderer.cpp:220-240`; `kMaxBlockFrames` at
`app/engine/src/transport/transport_renderer.h:83`).

**Where each part is, and its place on the list.**

| Part | Code | Compiled under the poison as |
|---|---|---|
| `drum_scheduler` | `app/engine/src/drums/drum_scheduler.cpp:46-94`, called at `transport_renderer.cpp:630-634` | itself: `app/engine/tests/CMakeLists.txt:152-155` |
| `drum_voices` | `app/engine/src/drums/drum_voices.cpp:60-151`, called at `transport_renderer.cpp:331-374` | itself: `app/engine/tests/CMakeLists.txt:152-155` |
| The drain of `drum_triggers` | `transport_renderer.cpp:345-354` (called at `:851`); `app/engine/src/drums/drum_triggers.h:36-39` | `transport_renderer.cpp` (`app/engine/tests/CMakeLists.txt:134`); the header through `transport_renderer.h:35` |
| The wrap | the decision in the prologue `app/engine/src/transport/transport_repeat.cpp:147-289`; the cut `transport_renderer.cpp:743`; the wrap `transport_repeat.cpp:343-380` | `transport_repeat.cpp` (`app/engine/tests/CMakeLists.txt:136`) |
| The match | `transport_repeat.cpp:291-341`; `RepeatHeads::find` at `app/engine/src/transport/repeat_heads.h:132-137` | `transport_repeat.cpp`; the header through `transport_renderer.h:49` |
| The read of a head | `ClipSource::takeHead` and `pop`, `app/engine/src/timeline/clip_source.cpp:156-162`, `:205-215` | `clip_source.cpp` (`app/engine/tests/CMakeLists.txt:131`) |

The headers that hold callback code (`drum_table.h`, `drum_triggers.h`, `drum_kits.h` for the slot's
read, `repeat_rule.h`, `repeat_span.h`, `repeat_heads.h`) reach the poisoned build through
`transport_renderer.h:32-36` and `:49-51`. `drums_abi.cpp` and `drum_kits.cpp` stay off the list,
as the ABI contract says they should (`specs/014-drum-sequencer/contracts/engine-c-abi-v12.md:101-102`):
both are host code. `repeat_heads.cpp`, which the contract's sentence does not name, is off it too,
and rightly: it holds only the builder (`collect`, `readerFor`, `begin`, `decode`, `finish`,
`build`, `service`, `keepOnly`) and `repeatOrderAt`
(`app/engine/src/transport/repeat_heads.cpp:17-181`), none of which the callback calls; the
callback's side of the heads is the header (`repeat_heads.h:16-17`).

**The trace poison: holds.** `app/engine/tests/CMakeLists.txt:120-155` lists the real-time sources;
`:156-167` compiles them a second time as the object library `tembra_rt_poison` with
`TEMBRA_TRACING=1 TEMBRA_TRACE_POISON=1` and makes the test binary depend on it. Under that define
every tracing function is `__attribute__((unavailable))` (`app/engine/include/tembra_trace.h:18-31`),
so a use of one fails that compile. `:170-182` compiles `trace_poison_negative.cpp` with
`try_compile` and records that it fails, which proves the poison bites;
`app/engine/tests/trace_poison_test.cpp:18-28` holds both. A search of `app/engine/src/drums`,
`app/engine/src/transport`, `clip_source.*` and `engine_core.cpp` finds no `TEMBRA_TRACE` or
`tembra_trace` call; the one in this feature's reach is the streamer's prime
(`app/engine/src/timeline/disk_streamer.cpp:79`), which is off the list. Result: the poisoned build
and both cases passed in the host lane's last run (row 193).

**No allocation: holds.** `app/engine/tests/drum_alloc_test.cpp:40-74` arms the hook around the
renderer's `setDrums`, six taps, a pause, a seek, a play and the render, for 800 blocks of 96, 256,
1 024 and 4 096 frames with four drum tracks whose every step holds all eight sounds (`0xffff`, `:32`), and
checks the count unchanged (`:67`). `:76-125` makes 100 wraps with a plain clip and a clip that
follows the tempo under the drum track, the rule replaced every 211 blocks in place and for a span's
end, the streamer serviced outside the armed scope (`:119`). The hook counts `operator new` and
`operator delete` on the armed thread (`app/engine/tests/alloc_hook.h:1-15`); a search of the
callback's units for `malloc`, `new`, `make_unique`, `push_back`, `resize`, `reserve` and `emplace`
finds none. Result: passed (row 193). Limit: the hook does not see a direct `malloc`, and none is
there.

**No mutex: holds.** None of `transport_renderer.cpp`, `transport_repeat.cpp`, `drum_scheduler.cpp`,
`drum_voices.cpp`, `clip_source.cpp`, `repeat_span.h` or `drum_table.h` names a mutex, a lock or a
condition variable. `drum_triggers.h` has a mutex on the producer's side only: `push` and `reset`
take it (`:30-33`, `:42-45`), `pop` and `pending`, the callback's two, do not (`:36`, `:39`). What the
callback reads instead: atomics (the kit set, `transport_renderer.h:389`; a kit slot,
`app/engine/src/drums/drum_kits.h:39-41`), triple buffers (the table `transport_renderer.h:387`, the
rule `:413`), SPSC fifos (the taps `drum_triggers.h:49`, the heads in and out
`repeat_heads.h:207-208`); what it writes: a seqlock (the drum state `transport_renderer.h:394`),
atomics (the counters `:395-397`) and a triple buffer (its orders to the builder,
`repeat_heads.h:173`, `:206`).

**The bounds.**

| Bound | Constant | The loops it holds |
|---|---|---|
| 64 tracks | `TEMBRA_MAX_TRACKS`, `app/engine/include/tembra_engine.h:244` | `applyDrumTable` `transport_renderer.cpp:307`; `releaseDrumVoices`, `endDrumVoices` `:378`, `:385`; the voices beyond the arrangement's tracks `:778`; `renderStoppedDrums` `:415`, `:426`, `:437`, `:479`; `renderSegment` `:610`, `:613`, `:637`, `:701`; the scheduler's lists `app/engine/src/drums/drum_scheduler.h:64-65` |
| 256 clips | `TEMBRA_DRUM_MAX_CLIPS`, `tembra_engine.h:501` | the pattern clips of `DrumScheduler::collect`, `drum_scheduler.cpp:48`, `:58`. Not the wrap's loops: **F1** |
| 32 events | `DrumScheduler::kMaxEvents`, `drum_scheduler.h:30` | `add` refuses the 33rd and counts it late (`drum_scheduler.cpp:29-32`); its insertion `:36-39`; `renderDrumTrack` `transport_renderer.cpp:363`. Besides: at most 16 step times of a clip per segment (`kMaxStepsPerClip`, `drum_scheduler.h:36`, cut at `drum_scheduler.cpp:70-73`) times 8 sounds (`:88`) |
| 16 voices | `DrumVoices::kVoices`, `app/engine/src/drums/drum_voices.h:21`; `voices_[8][2]` `:101` | `releaseAll`, `endAll` `drum_voices.cpp:95-99`, `:104-109`; the hat rule `:87-89`; `render` `:133-148` |
| 64 taps | `DrumTriggers::kCapacity`, `drum_triggers.h:25` (the fifo's size, `:27`) | the drain stops at 64 whatever arrives meanwhile, `transport_renderer.cpp:349` |
| The block's frames | 4 096, `transport_renderer.h:83`; the cut `transport_renderer.cpp:222-223` | a voice's render `drum_voices.cpp:139`; `renderPlaying`'s stretches, each at least one frame long, `transport_renderer.cpp:711-744`; the fades `transport_repeat.cpp:389-396` |
| Wraps per block | `kRepeatMinSpanFrames` = 480, `app/engine/src/transport/repeat_span.h:20` | see below |

The wraps. A span shorter than 480 frames is no span (`repeat_span.h:71`). After a wrap the next one
is decided only when the frame wrapped to lies at least 240 frames before its span's end
(`transport_repeat.cpp:375`), and that frame is the start of the span it lies in: `S` itself
(`:347`), or for the jump of rule 16 the pending rule's clip start (`:272`, `:349`), where its span
begins because no span begins before its clip's start (`repeat_span.h:41`, `:58-73`). A span that
exists is at least 480 frames long (`:71`), so two wraps lie at least 480 frames apart. The first
may fall on the block's first frame, so a block of n frames holds at most ⌊(n − 1) / 480⌋ + 1
≤ n / 480 + 1 wraps, nine for 4 096. The click's record of the block's wraps has `kMaxBlockFrames / 480 + 2` = 10 places
(`transport_renderer.h:258-259`) and its write is guarded (`transport_repeat.cpp:368`). The engine's
test: `app/engine/tests/repeat_wrap_test.cpp:459`, "a rule whose spans are shorter than 480 frames
never wraps: the block is the linear render", and `:405`, "a span shorter than a block wraps as often
as it ends inside the block" (row 193).

Three loops the contract's list does not name, all bounded:

- the heads taken in a prologue (`transport_repeat.cpp:205-217`): the builder keeps at most
  `RepeatExchange::kMaxAlive` = 8 objects (`repeat_heads.h:163`; `repeat_heads.cpp:103`, `:139`),
  the fifo holds no more than that (`repeat_heads.h:165`), and while the loop runs a builder can add
  only objects for orders it has not built yet, the rule's and the pending rule's, since it builds
  each order once (`repeat_heads.cpp:126-136`) and the callback changes its orders only after the loop
  (`transport_repeat.cpp:288`);
- the needs of an order (`collectRepeatNeeds`, `repeat_heads.h:87-112`): the arrangement's clips times
  at most 128 needs (`:99`), computed only when the place, the tempo or the arrangement changed
  (`transport_repeat.cpp:100`);
- `RepeatOrder::sameWork` and `RepeatHeads::serves`: at most 128 (`repeat_heads.h:66-72`, `:143-149`).

**A head's entry.** `takeRepeatHeads` asks for an entry once per source (`transport_repeat.cpp:311-319`,
"each source once" at `:317`). The key is the source's serial, not its handle, as ABI rule 15 and its
"Engine structures" row decide (a handle is given again after a close, a serial never:
`clip_source.cpp:10-14`; `repeat_heads_test.cpp:176-186`). `RepeatHeads::find` compares the serial,
the frame and the speed of each entry in turn until one matches (`repeat_heads.h:132-137`), over at
most 128 entries (`repeat_heads.cpp:45`, `:90`; `repeat_heads.h:53`). One lookup per source, up to
128 comparisons each: **F2**.

**Verdict.** Meets on the poison, the allocation, the mutex and the boundedness of every loop. The
"256 clips" (F1) and the "one comparison per source" (F2) are not what the code does.

## 2. The streamer thread

> `RepeatHeads` built and handed over, for the armed rule and for a pending one; the park requests
> after a wrap, a tempo-following clip's served as one stretcher run with its head. Never holds
> `commands_` while decoding; a head is immutable once handed over; the armed rule's heads stay until
> the pending rule has taken over; the callback gives an object back through the exchange's fifo once
> it names it nowhere, and only the builder frees it, under the streamer's work mutex
> (`repeat_heads_test`)

**Never holds `commands_` while decoding: holds.** The thread's loop takes the streamer's own
`work_` and nothing else (`app/engine/src/timeline/disk_streamer.cpp:177-187`; the mutex at
`disk_streamer.h:101`); `DiskStreamer` holds no reference to `EngineCore`, so it cannot take the
command mutex. Each pass serves the fifos first and builds heads last, at most four sources a pass
(`disk_streamer.cpp:122-123`; `repeat_heads.cpp:145-148`; `kNeedsPerPass`, `repeat_heads.h:221`). The
one build of heads under `commands_` is Play's, on the control thread
(`engine_core.cpp:928-932`): row 3's.

**A head is immutable once handed over: holds.** The exchange carries an object only as
`const RepeatHeads*` (`repeat_heads.h:176-194`, `:207-208`). Its entries and samples are private and
written only by the builder, a friend (`:151-154`), in `begin` and `decode`
(`repeat_heads.cpp:39-91`), before `finish` hands the object over (`:93-99`); for Play the order id
is set at `:105`, also before. After that the builder only frees it.

**The armed rule's heads stay until the pending rule has taken over: holds.** A rule set beside an
armed one is held as pending and `heads_` is left alone (`transport_repeat.cpp:81-88`); the pending
rule's heads go to `pendingHeads_` (`:210-213`). `heads_` is replaced only when the pending rule
becomes the rule: in place (`:254-268`), by the jump (`:348-362`), or when nothing is armed beside it
any more (`:233-253`); apart from that it goes only when the span at the playhead is not its span
(`:218-222`). Tests: `app/engine/tests/repeat_heads_test.cpp:456` (another span start takes over in
place, the armed rule wrapping sample for sample meanwhile), `:487` (the jump), `:645-729` (100
replacements at random distances from a span's end, a builder held back among them, no passage).

**Given back once named nowhere: holds.** `releaseRepeatHeads` gives an object back only when it is
none of `heads_`, `pendingHeads_` and `reading_` (`transport_repeat.cpp:46-49`). `reading_`, the
object the sources read since the last wrap, changes at a wrap (`:338-340`) and is dropped when the
readers stop (`:51-63`); a source reads a head only under the epoch it took it in
(`clip_source.cpp:205-207`), and the epoch moves on at a wrap and when the views end
(`transport_repeat.cpp:309`, `:52`). An object no place wants is given back at once (`:214-216`). The
fifo of returned objects holds 16 (`repeat_heads.h:165`) and at most 8 exist, so a return is never
refused.

**Only the builder frees, under the work mutex: holds.** `RepeatHeadBuilder::collect` is the one
place an object is freed (`repeat_heads.cpp:17-27`); it runs from `build` (`:102`) and `service`
(`:114`), which run only inside `DiskStreamer::buildRepeatHeads`, `serviceLocked` (through
`serviceOnce` and the thread's loop) and `repeatHeadsAlive`, each under `work_`
(`disk_streamer.cpp:132-135`, `:156-159`, `:177-187`, `:150-154`). One free happens outside the
mutex: at the transport's close the objects still alive go with the builder when the streamer is
destroyed (`engine_core.cpp:718`), after its thread was joined (`:707`) and after the last callback
(`:709`); `RepeatExchange::clear` only forgets the pointers (`repeat_heads.h:198-203`, called at
`transport_renderer.cpp:212`). No other thread runs then, so nothing can race that free. Tests:
`repeat_heads_test.cpp:207-211` (freed by the builder's next pass, held back or not), `:249-252`,
`:572-595` (pause gives the heads back: none alive), `:728` (at most three alive after 100
replacements). Result: passed (row 193).

**The park requests and the stretched clip: as the row describes.** At a wrap a source with an entry
reads it and asks for what follows (`transport_repeat.cpp:323-324`); a source without one parks as
after a seek (`:325-334`). For a stretched stream `follow` asks for the head's own first frame with
the head's length to drop (`clip_source.cpp:189-203`), and the streamer serves it with
`prime(origin, speed, discard)` (`disk_streamer.cpp:110`, `:116`), which seeks the stretcher at the
origin and drops the head's frames in whole calls of the refill's size, as the builder read them
(`clip_source.cpp:35-82`, `:90-108`; the builder's calls `repeat_heads.cpp:76-86`). Test:
`repeat_heads_test.cpp:255`, "a stretched entry is the stretcher's run from a prime at its frame, and
what follows continues that run".

**Verdict.** Meets.

## 3. Host threads

> `tembra_drum_sound_load` (decode, resample), `set_drums`, `set_repeat`, `drum_trigger`,
> `drums_read`; the heads built by `tembra_transport_play` beside its prime. The bounds of the ABI
> contract's table; `drum_trigger` holds its mutex for a push only; Play with a rule stays within the
> 50 ms target of the synchronous prime (009 research R5), measured in `evidence/head-build.md`

| Function | The ABI table's bound | The code | |
|---|---|---|---|
| `tembra_drum_sound_load` | any host thread, never the callback; the `samples_` mutex; decode, resample to 48 kHz, allocate | `app/engine/src/drums/drums_abi.cpp:39-42` → `engine_core.cpp:828-841`: `samples_` is taken twice and briefly, to see whether the slot is filled (`:830-833`) and to store (`:838-839`); the decode and the resample run between, outside it (`app/engine/src/drums/drum_kits.cpp:17-26`). Under the lock `store` resamples the sound for every further rate set (`drum_kits.cpp:41-50`). A shorter hold than the table's text | holds |
| `tembra_transport_set_drums` | `commands_`; one copy of 52 504 bytes into the triple buffer; no allocation | `engine_core.cpp:843-854`: the mutex, the state, the checks (`drums_abi.cpp:15-33`: 64 tracks and at most 256 clips), then `transport_renderer.cpp:82-97`: one `memcpy` of the table into the triple buffer's free slot (`app/engine/src/drums/drum_table.h:28-31`, its size asserted at `:49`) and 64 relaxed stores of the tokens. `drum_alloc_test.cpp:57` calls the renderer's part inside the armed scope | holds |
| `tembra_drum_trigger` | a producer mutex of a few instructions, one push into a fifo of 64; never blocks the callback | arguments before state (`drums_abi.cpp:48-51`), no `commands_` (`engine_core.cpp:867-872`; the renderer by one atomic load, `:775-779`), `transport_renderer.cpp:99-107`, `drum_triggers.h:30-33` | holds |
| `tembra_transport_set_repeat` | `commands_`; 40 bytes through a triple buffer; wakes the streamer | `engine_core.cpp:856-865`: the mutex, the state, a take refused, the publish (`transport_repeat.cpp:27-42`, the rule's 40 bytes asserted at `repeat_rule.h:64`), then `streamer_->wake()` (`:863`), which takes the streamer's work mutex (`disk_streamer.cpp:137-143`) | the letter holds; the wake waits: **F3** |
| `tembra_drums_read` | any thread; a seqlock copy of 32 bytes | `engine_core.cpp:874-881` → `transport_renderer.h:145`; the callback stores only when a field changed (`transport_renderer.cpp:391-408`) | holds |
| The heads of `tembra_transport_play` | beside the prime, under its 50 ms | `engine_core.cpp:918-938`: under `commands_`, only while the callback cannot be reading the sources (`:926`), `repeatOrderAt` (`repeat_heads.cpp:167-181`, which allocates four arrays of 1 024 on this thread) and `buildRepeatHeads` under the work mutex (`disk_streamer.cpp:132-135`), beside the prime (`:927`). Both actuals call it on `Dispatchers.IO` (`app/shared/engine/src/androidMain/kotlin/audio/tembra/engine/NativeAudioEngine.android.kt:372-375`, `app/shared/engine/src/iosMain/kotlin/audio/tembra/engine/NativeAudioEngine.ios.kt:552-553`) | see below |

**`drum_trigger` holds its mutex for a push only: holds.** `DrumTriggers::push` holds `producer_` for
one `fifo_.write` and nothing else (`drum_triggers.h:30-33`). Its only other holder is `reset`
(`:42-45`), called from `TransportRenderer::silence` (`transport_renderer.cpp:175`) while no callback
can run. A full fifo returns false and the tap is refused with `TEMBRA_ERR_STATE`
(`engine_core.cpp:871`); `app/engine/tests/drum_trigger_test.cpp:198`, "65 taps without a block
between: 64 are served and one is refused" (row 193). No test holds the command mutex against a tap,
as `effects_abi_test` does for feature 013's calls; that a tap never waits for it rests on reading
`engine_core.cpp:867-872`.

**Play with a rule within 50 ms: met on the emulator, owed on the reference devices.**
`specs/014-drum-sequencer/evidence/head-build.md`: 10.1, 18.7 and 12.1 ms from the Kotlin call to
the first read that says armed, on `Tembra_Desktop_API37`, a figure that holds the call, the build of
two heads, the first block and a poll of 5 ms. The Pixel 6 Pro and the iPhone 14 have no figure yet
(T095's device half, T159).

**Verdict.** Meets the ABI table's bounds as written and the tap's mutex scope; Play's 50 ms holds on
the emulator and is open on the phones; F3 is a wait the table leaves out.

## 4. The blocking dispatcher

> `loadDrumSound` × 32, `Res.readBytes`. `DrumsEngineSyncTest` asserts the dispatcher; never the main
> thread

- The one load is launched at one site, `ProjectSession.loadKitsOnce`, and runs inside
  `withContext(engineDispatcher)`
  (`app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/session/ProjectSession.kt:779-787`, the
  switch at `:782`), whose default is `EngineDispatchers.blocking` (`:194`), a serial view of
  `Dispatchers.IO` (`app/shared/engine/src/commonMain/kotlin/audio/tembra/engine/EngineDispatchers.kt:15-17`).
- Inside it `DrumsEngineSync.loadKits` reads each of the 32 sounds (4 kits × 8 sounds) through
  `kits.bytes`, which is `Res.readBytes` in the app
  (`app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/projects/ComposeDrumKitSource.kt:13`), and
  hands it to `loadDrumSound`, yielding between two sounds
  (`app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/session/DrumsEngineSync.kt:160-180`). Nothing
  else calls `loadKits`, `loadDrumSound` or `kits.bytes` in the app's code.
- Both actuals switch to the same dispatcher again for the engine call
  (`NativeAudioEngine.android.kt:622-623`, `NativeAudioEngine.ios.kt:855-861`); the JNI shim copies
  nothing back (`app/engine/android/src/main/cpp/tembra_jni.cpp:661-672`).
- The test: `app/shared/ui/src/commonTest/kotlin/audio/tembra/ui/session/DrumsEngineSyncTest.kt:107-118`
  opens a project with a drum track and asserts 32 loads (`:111`), in the kits' order, every one
  recorded on the session's engine dispatcher (`:115`), which `EngineTestDispatcher` records
  (`app/shared/ui/src/commonTest/kotlin/audio/tembra/ui/session/EngineTestDispatcher.kt:14-46`).
  Result: passed (row 195).

The test asserts the engine calls' dispatcher, not the file reads': the fake source records which
sounds were read, not where
(`app/shared/data/src/commonMain/kotlin/audio/tembra/data/projects/FakeDrumKitSource.kt:17-21`).
That `Res.readBytes` runs on the blocking dispatcher rests on the code: it is called inside the same
`withContext` block.

**Verdict.** Meets.

## 5. The main thread

> Edits, `DrumTableMapper`, `setDrums`, `triggerDrum`, `setRepeat`, the UI. `pads.stepToggle` and
> `pads.stepPaint` within a frame in sessions; `setDrums` is a 52 KB copy under a host mutex the
> callback never takes

**Who calls what on it.** An edit reaches `DrumsEngineSync.apply` on the session's thread
(`ProjectSession.kt:1115`, `:1120`, `:1128`, `:1134`), a step of the history and a new transport
`restore` (`:914`, `:1237`), a tap `trigger` (`:761`); `DrumTableMapper` and `RepeatEngineSync` say
"Main thread only" (`DrumTableMapper.kt:26`, `RepeatEngineSync.kt:25`), and the repeat is sent from
`:751`, `:918` and `:1249`. Neither `setDrums` nor `triggerDrum` nor `setRepeat` suspends or switches
thread in either actual (`NativeAudioEngine.android.kt:625-636`, `:385-391`;
`NativeAudioEngine.ios.kt:866-905`, `:565-575`).

**`setDrums` is a 52 KB copy under a host mutex the callback never takes: holds.** On Android the
table is written into one direct buffer allocated once
(`app/shared/engine/src/androidMain/kotlin/audio/tembra/engine/DrumTableBuffer.kt:17`, `:26`) and
handed over by address (`tembra_jni.cpp:675-684`); on iOS into one struct from `nativeHeap`
(`NativeAudioEngine.ios.kt:180`, `:866-900`). The engine takes `commands_`, checks the table and makes
the one copy of 52 504 bytes (row 3). The callback never takes `commands_`: its path from
`EngineCore::onRender` (`engine_core.cpp:351-359`, `:393-411`) through the renderer takes no mutex
(row 1).

**`pads.stepToggle` and `pads.stepPaint` within a frame in sessions: open.** No session of this
feature has run: the round before the pull request (T168) and the labelled sessions after the merge
(T169) are both open, and `specs/014-drum-sequencer/evidence/` holds no `perf-session.md`.

**O1 (observation, not a failure of the condition as written).** The mutex is `commands_`, and other
host commands hold it for longer than a copy: Play's prime and its heads (a target of 50 ms, on the
I/O dispatcher), record-stop's drain (up to a second, `specs/013-track-effects/evidence/main-thread-audit.md:39-40`),
the transport's open and close, and `set_repeat` while it waits for the streamer (F3). A step edit
made while one of those runs waits on the main thread for the rest of it. Feature 013 met the same
question for the health read and moved it to a tried lock; the drum table cannot be dropped that way,
so the sessions' `pads.stepToggle` and `pads.stepPaint` are where it will show, if it does.

**Verdict.** The copy and the mutex: meets. Within a frame: open until T168 and T169.

## 6. Measurement builds only

> `DrumsAckWatcher`'s poll. Absent when `PerfBuild.PERF_ENABLED` is false (a test with the flag off
> records no call to `readDrums` from it)

- The session makes a watcher only in a measurement build: `acks = if (PerfBuild.PERF_ENABLED)
  DrumsAckWatcher(drums, scope, ioDispatcher, ...) else null` (`ProjectSession.kt:321-326`).
  `PERF_ENABLED` is a constant generated from `-Ptembra.perf`
  (`app/shared/engine/build.gradle.kts:109-113`, `:135-136`). `DrumsEngineSync` reaches it only through
  that nullable `acks` (`DrumsEngineSync.kt:83`, `:107`, `:139`, `:150`).
- In the app's code `readDrums` is called by the watcher alone (`DrumsAckWatcher.kt:58`, `:92`,
  `:95`); a search of `app/shared`, `app/androidApp` and `app/iosApp` finds no other caller outside
  the engine module and the tests.
- When there is one, its polls run on the I/O dispatcher the session passes, never on the main thread
  (`DrumsAckWatcher.kt:86-100`; the launch is undispatched only up to its first `delay`). One read of
  its own is on the caller's thread: `padPressed` reads the count before the tap is sent (`:58`), one
  seqlock copy.
- The test: `app/shared/ui/src/commonTest/kotlin/audio/tembra/ui/session/DrumsAckWatcherTest.kt:150-166`
  opens a project with drums through the real session, taps a pad, changes the kit, plays, changes a
  step while playing and pauses, then asserts that the engine saw no `readDrums` at all (`:164`). It
  counts every call, not only the watcher's, so it is the stronger form of the condition. It returns
  at once in a measurement build (`:152`), so the default host lane is what proves it. Result: passed
  (rows 195 and 197).

**Verdict.** Meets.

## The callback (the contract's paragraph)

> Nothing Kotlin is on it. It reads the table, the rule and the heads through triple buffers and the
> taps through a fifo; it writes the drum state through a seqlock and the counters through atomics.
> It never decodes, never resamples, never traces and never waits. A kit sample is reached through a
> pointer that is valid for the engine's life.

- **Nothing Kotlin: holds.** The callback is the platform's thread into `EngineCore::onRender`
  (`engine_core.cpp:351-359`); neither the JNI shim nor the iOS actual calls back into Kotlin (no
  `AttachCurrentThread`, `Call*Method` or `staticCFunction` in `tembra_jni.cpp` or the iOS actual).
- **What it reads.** The table through a triple buffer (`transport_renderer.cpp:771`;
  `transport_renderer.h:387`), the rule through a triple buffer (`transport_repeat.cpp:66`;
  `transport_renderer.h:413`), the taps through a fifo (`drum_triggers.h:36`, `:49`). **The heads
  come through an SPSC fifo of pointers, not a triple buffer** (`repeatExchange_.take()` at
  `transport_repeat.cpp:205`; `repeat_heads.h:176-179`, `:207`): **F4**. It also writes: its orders
  through a triple buffer (`repeat_heads.h:173`, `:206`) and the heads it gives back through a fifo
  (`:182-184`, `:208`).
- **What it writes: holds.** The drum state through a seqlock (`transport_renderer.cpp:406`;
  `transport_renderer.h:394`), the counters through atomics (`transport_renderer.h:395-397`; the
  writes at `transport_renderer.cpp:337`, `:392`, `:633`, `transport_repeat.cpp:337`).
- **Never decodes, resamples, traces or waits: holds.** The decoding is the streamer's and the
  builder's (row 2); a transport at another rate than 48 kHz gets its kit set resampled by the host
  thread that opens it (`engine_core.cpp:663-667`; `drum_kits.cpp:70-80`); the tracing and the waiting
  are row 1's.
- **A kit sample's pointer is good for the engine's life: holds.** A slot is filled once
  (`drum_kits.cpp:41-42`, `:54`) and every sample is kept until the kits go (`drum_kits.h:97`); the kits
  are the engine's for its life (`app/engine/src/core/engine_core.h:268`) and are replaced only by the
  test hook `setDevice`, compiled only into the tests, after the transport is gone
  (`engine_core.cpp:1331-1332`, `:1354-1360`). A voice keeps the
  pointer it started with (`drum_voices.cpp:78`).

## The draw phase (the contract's paragraph)

> The sounding step, the pulses, the overview's mark and the sounding bar's chip are computed in draw
> lambdas from one telemetry read per frame. They write no snapshot state. The only state the playhead
> changes is the bar on show under Follow, written by an effect once per bar and never while a pointer
> is down on the steps (`FollowBar`; plan, Complexity Tracking 5: the one telemetry reader that is not
> a draw or layout lambda).

Paths in this section are under `app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/`.

- **In draw lambdas: holds.** The sounding step and its hits' pulse: `pads/StepField.kt:219-243`, the
  read at `:231`. A pad's pulse: `pads/SoundPad.kt:162-183`, the read at `:165`. The overview's mark:
  `pads/PatternOverview.kt:55-116`, the read at `:104`. The sounding bar's chip: `pads/BarChips.kt:120-138`,
  the read at `:124`. The pulse is a function of time alone (`pads/PadsPulse.kt:12`).
- **One telemetry read per frame: holds.** Each lambda reads with the frame tick's time
  (`designsystem/FrameTick.kt:18-27`); the session's `TransportTelemetry` reads the engine at most
  once per distinct frame time and copies that one snapshot to every reader
  (`session/ProjectSession.kt:227`, `:1408-1414`). `FollowBar` takes its time from the same frame clock
  (`pads/FollowBar.kt:44`), so it shares that read.
- **No snapshot state written: holds.** The lambdas write only into their own remembered
  `TransportSnapshot` objects and, in the step field, into `StepFieldState.armed`, a plain field
  (`pads/StepFieldState.kt:32`, `:75-79`; taken at `pads/StepField.kt:223`). The overlay, the field's
  one snapshot state (`pads/StepFieldState.kt:30`), is written by the pointer handler through `show`
  and `forget` (`:41-48`, `:66-72`; called from `pads/StepFieldGestures.kt:139`, `:174` and
  `pads/StepField.kt:294`) and only read in draw (`pads/StepField.kt:221`). The frame tick is written by
  its own effect, not by a draw (`designsystem/FrameTick.kt:21-25`). Test:
  `app/shared/ui/src/uiTest/kotlin/audio/tembra/ui/pads/PadsMarksTest.kt:213`, "a playing frame draws
  and does not recompose", and the wrap cases (`:334`, `:359`, `:364`) (row 192).
- **Follow, once per bar and never under a finger: holds.** `FollowBar` is an effect keyed by Follow,
  playing, the paused ticks, the telemetry and the press counter (`pads/FollowBar.kt:38-39`); in each
  frame it asks for a bar only when the sounding bar differs from the one it asked for last
  (`:48-51`), and only while no pointer is down on the steps (`:46`). The step field counts its
  pointers into that counter as they change and gives them back when its handling ends
  (`pads/StepField.kt:258`, `:300-301`); the counter is plain, not snapshot state
  (`pads/StepFieldPresses.kt:10-17`). It is placed once, under the screen's content
  (`pads/PadsScreenContent.kt:206-214`). Tests: `PadsBarsTest.kt:194` (the bar turns with the sound
  once a bar), `:211` (no bar turns while a pointer is down; it catches up when it lifts), `:228`
  (Follow off asks for nothing; turned on, it shows the sounding bar) in
  `app/shared/ui/src/uiTest/kotlin/audio/tembra/ui/pads/` (row 192).

## Findings

None of them is fixed here; T162 records them.

**F1. The wrap's loops are bounded by the arrangement's 1 024 clips, not by 256** (row 1). The
pattern clips are bounded at 256 (`TEMBRA_DRUM_MAX_CLIPS`, `tembra_engine.h:501`) and the scheduler
holds to it (`drum_scheduler.cpp:48`). The repeat's loops on the callback run over the arrangement's
clips, `min(arrangement.clipCount, TEMBRA_MAX_CLIPS)` with `TEMBRA_MAX_CLIPS` = 1 024
(`tembra_engine.h:245`; `app/engine/src/timeline/arrangement_snapshot.h:50`): three passes in
`takeRepeatHeads` at every wrap (`transport_repeat.cpp:295-335`) and `collectRepeatNeeds` when the
place, the tempo or the arrangement changed (`repeat_heads.h:91-111`, with an inner search of up to
128 needs at `:99`). Worst case, at the engine's limits: up to 1 024 × 128 comparisons in one order,
and at one wrap up to 1 024 lookups of up to 128 entries (F2), with up to nine wraps in a block of
4 096 frames. Every loop is bounded, so the callback's work is too, but not by the figure the
contract gives; `evidence/skill-review.md:418-421` counts "256 clips times at most 128 sources" and
repeats the slip. No test times a wrap: `drum_timing_test`'s two cases time the pattern's render
without a repeat rule (`app/engine/tests/drum_timing_test.cpp:115`, `:122`;
`evidence/pattern-render.md`). To close: amend the pass condition (and the skill review's line) to
1 024 arrangement clips, or say why 256 is meant.

**F2. A head's entry is found by a search, not by one comparison** (row 1). The pass condition asks
for "one comparison per source". Each source is looked up once (`transport_repeat.cpp:317-319`), and
the lookup compares serial, frame and speed against each entry in turn until one matches
(`repeat_heads.h:132-137`), up to 128 entries (`repeat_heads.h:53`; `repeat_heads.cpp:45`, `:90`).
The key is the serial, not the handle, which is ABI rule 15's own decision and is right (a handle is
reused after a close). Bounded, and small for real projects; but the condition as written does not
hold. To close: amend the condition to "one lookup per source, a search of at most 128 entries", or
give each need's entry its index in the order (the needs and the entries are built in the same
order, `repeat_heads.cpp:106`, `:145-148`, apart from the needs that get no entry) so the match is
one comparison.

**F3. `tembra_transport_set_repeat` waits for the streamer's work mutex, on the main thread**
(rows 3 and 5). After its publish the setter calls `streamer_->wake()` (`engine_core.cpp:863`), and
`wake` takes the streamer's `work_` to set its flag (`disk_streamer.cpp:137-143`). The streamer
holds `work_` for the whole of a pass (`disk_streamer.cpp:179-181`): the primes of the sources the
callback parked (up to 16 384 frames each, `disk_streamer.cpp:106-117`; `clip_source.cpp:73-78`),
every refill, and up to four heads of up to 16 384 frames, through a stretcher for a clip that
follows the tempo (`repeat_heads.cpp:145-148`, `:76-86`). The thread lets the mutex go between two
passes only for the moment from the end of one turn of its loop to the start of the next
(`disk_streamer.cpp:177-187`), and `std::mutex` promises waiters no order, so while there is work
for several passes the setter can wait for more than one. The Kotlin caller is the main thread
(`RepeatEngineSync.kt:25`, `:54-61`; the actuals call through without a switch,
`NativeAudioEngine.android.kt:385-391`, `NativeAudioEngine.ios.kt:565-575`). The rule is sent when
Loop turns, when the pattern's length changes and when another pattern comes on show, and each of
these can happen while the project plays and the repeat wraps, which is when the streamer has the
most to do: after every wrap the sources that took an entry park for what follows
(`transport_repeat.cpp:324`). While the setter waits it also holds `commands_`
(`engine_core.cpp:857`), so a `set_drums` from the next edit waits behind it too (O1). The ABI table's
bound for the call ("takes `commands_`; publishes 40 bytes through a triple buffer and wakes the
streamer") names the wake but not that it can wait. Not measured: no section covers the call
(`drums_abi.cpp` has none), and `evidence/head-build.md` measured the time from the call to armed
(25 to 31 ms on the desktop emulator for two heads), not the call's own return. To close, a decision
for the owner: a wake that does not wait (the callback orders the heads within a block and the
streamer sleeps at most 10 ms, `disk_streamer.h:42`, so the wake only shortens the start), or the
call moved off the main thread, and in either case a test that holds the work mutex and times the
setter, as `effects_abi_test` does for feature 013's calls and `commands_`.

**F4. The contract's paragraph says the heads come through a triple buffer; they come through a
fifo** (the callback's paragraph). The table and the rule do come through triple buffers; the built
heads come through `SpscFifo<const RepeatHeads*>` (`repeat_heads.h:207`, read at
`transport_repeat.cpp:205`), and go back through a second fifo (`repeat_heads.h:208`). The fifo is
right: every built object must reach the callback or come back to be freed, which a triple buffer,
keeping only the newest, would not guarantee. Finding 4 of the skill review
(`evidence/skill-review.md:357`) amended the documents to this and missed this sentence. To close:
"the table and the rule through triple buffers, the heads and the taps through fifos".

**O1** (row 5) is an observation, not a finding: `setDrums` meets its condition, and whether the
command mutex costs a step edit a frame is for the sessions to show.

## What stays open from this audit

| What | Where it closes |
|---|---|
| `pads.stepToggle` and `pads.stepPaint` within a frame | T168, T169 |
| Play with a rule within 50 ms on the Pixel 6 Pro and the iPhone 14 | T095's device half, T159 |

## Resolved the same day (2026-12-15)

- **F1, F2, F4.** `contracts/skills-and-audit.md` §C amended to the code: the callback's loops are
  bounded by 256 pattern clips in the scheduler and by the arrangement's 1 024 clips and 128 needs
  for the repeat; a head's entry is found by the source's serial in one lookup over at most 128
  entries; the heads come through the exchange's fifo. `evidence/skill-review.md` (Phase 6, the
  callback's row) corrected from "256 clips".
- **F3.** The first way: `DiskStreamer::wake` no longer takes the work mutex. Its flag is an
  `std::atomic<bool>` that the loop reads under the mutex in its wait's predicate; `wake` stores it
  and notifies. A pass in progress sees the request when it ends (the loop goes round again after
  a pass that did work); a request that slips between the loop's check and its wait is lost and
  costs that wait, at most `kIdleSleepMillis` (10 ms), which the callback's order of the heads
  within a block already allows. `disk_streamer_test` "wake never waits for a pass in progress"
  holds the mutex in a 200 ms prime (a source whose reads stall 25 ms) and requires `wake` to
  return within 20 ms: it failed before the change and passes after it (`screenshots/NOTES.md`,
  Gradle rows 208 and 209). The §C row of host threads says so. Moving the call off the main
  thread stays possible if the sessions show the command mutex itself costs a frame (O1).
