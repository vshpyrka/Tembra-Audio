# Contract: owning skills, the review and the threads

Constitution Principle VIII: Kotlin and Compose code is written and reviewed under the Chris
Banes skills, routed through `using-chrisbanes-skills` (research R27). Part A names the owner
and its rules for each package of this feature, part B the review that every phase ends with,
part C what runs on which thread and how that is shown.

## A. Skill contracts by package

| Package or files | Owning skill | Rules held in this feature |
|---|---|---|
| `core.drums` (model), the new edits in `core.project` | `kotlin-api-design` | Single-field domain types are value classes (`Swing`, `KitRef`); fixed sets are enums with their wire names; one top-level type per file; pure functions live on the type they read (`Pattern.withBars`, `Pattern.cleared`) or in a named object when they take several (`PatternPlacement`, `PatternFill`); no new `expect`/`actual`; ids arrive as constructor defaults from `IdGenerator`, as the existing edits do |
| `ProjectEditor`, `ProjectSession.coalesces` and `applyToEngine`, `EffectsEngineSync.apply`, `ProjectChange` readers, `EditRejection` copy, `PadsUiState` readers, `DestinationContent` | `kotlin-control-flow` | Every `when` over a sealed type or an enum stays exhaustive without `else`; a branch that uses a subtype's fields reads them through the smart cast; guard clauses return early instead of nesting; the clip's kind is decided once (`findClip` or `findPatternClip`) and passed on, not asked again |
| `DrumsAudio`, `DrumTable`, both actuals, `FakeAudioEngine` | `kotlin-api-design` | The seam speaks domain types (`DrumKit`, `DrumSound`, `HitLevel`), the actuals translate to indices; out-values are caller-owned mutable snapshots, as `TransportSnapshot` is; slow calls are `suspend` and switch dispatcher inside the actual |
| `DrumsEngineSync`, `DrumsAckWatcher`, `PadsViewModel`, `PadsViewStore` | `kotlin-concurrency-and-flow` | Work is launched in the owner's scope (the session's, `viewModelScope`), never in `init` of a type without one and never in `GlobalScope`; `uiState` is one `StateFlow` built with `stateIn(WhileSubscribed)` from the session's flows; one-shot messages are state with an acknowledgement, not a `SharedFlow`; kit loading is cancellable and is not restarted by a second drum track |
| `PadsScreen`, `PadsScreenContent`, `PadsViewModel` | `compose-state-and-effects` | Three seams: wiring, state holder, plain content; nothing below the wiring composable sees a ViewModel; callbacks are one remembered `PadsCallbacks`; effects are keyed by what they read (`LaunchedEffect(follow, playing)` for Follow, which writes state once per bar, never per frame); the snackbar is shown from state |
| `StepField`, `PatternOverview`, `SoundPad`, `BarChips`, `PatternClipPainter`, `TrackLane` | `compose-performance` | Telemetry is read in draw lambdas only (the deferred-reads reference); parameters are immutable or stable (`BarSteps`, `PatternMiniature`, `ImmutableList`); no state is written in the draw or layout phase; the field is one draw node, and a tap's overlay is read in draw, so a step changes without recomposition; lambdas passed down are remembered |
| `SoundPad`, `StepField`, `PatternOverview`, `BarChips`, `KitPicker`, `PatternPicker`, `PadsButton`, `PatternClipHandle`, `AddTrackMenu` | `compose-component-design` | `modifier` is the first optional parameter and is applied to the root once; state in, events out; no boolean that switches a component into another component (the two forms are two layouts of the same parts, not a flag on one); variable content is a slot only where a caller supplies it (none here beyond the menus' entries); sizes come from the caller's constraints |
| The form change, the bar change, the pulses | `compose-animations` | `AnimatedContent` renders each branch from the target its lambda receives; `contentKey` keeps a recomposition with new hits from animating; pulses are drawn from time, not animated state; reduce motion gives `EnterTransition.None` and no pulse |
| The step field's keys, the Tab order, `padsKeyHandling`, the shortcuts | `compose-focus-navigation` | One focus target for the field; keys are consumed only when handled; `onKeyEvent`, not the preview pass, so text fields and menus win; focus survives a change of form and of bar (the cursor is state, not a requester per step); the focus ring is drawn for the cursor's step |
| `uiTest` and the previews of `ui.pads` | `compose-ui-testing-patterns` | Tests drive `PadsScreenContent` with state and scripted telemetry; assertions are on semantics and bounds, not on pixels, except the screenshot matrix; `mainClock.autoAdvance = false` for the marks; keys and pointer kinds are injected as such (mouse, touch); every interactive element is found by its tag |
| Every Gradle command | `gradle-run` | No bare `./gradlew` from an agent session; the wrapper's ledger is quoted in the evidence. `tracepulse` is handed artifacts built that way (`--no-build`, `--apk`); `profile generate`, which starts the wrapper itself, is the one run outside it (plan, Complexity Tracking 6) |

## B. The review at the end of each phase

1. List the files the phase added or changed (`git diff --name-only <phase start>..HEAD`,
   scoped to `app/`).
2. For each file, load its owning skill by the table above (and a second one only where an
   independent decision of that skill is in the file) and read the file against the skill's
   rules and the rows above.
3. Write the findings to `specs/014-drum-sequencer/evidence/skill-review.md`: one section per
   phase, one row per finding (file, skill, rule, what was found, what was done). A phase with
   no finding says so and names the files read.
4. Fix every finding in the same phase, or record why it stands (a rule the constitution or a
   contract overrides) with a pointer to that text.
5. Run the lanes the fixes touch through `gradle-run`, with `--warning-mode all`.
6. In the final review of the whole diff, produce the compose compiler report
   (`./gradlew :shared:ui:assembleRelease -PcomposeReports=true` through `gradle-run`; the
   report is written under `shared/ui/build/compose_compiler/` and copied to
   `specs/014-drum-sequencer/evidence/compose-report/`) and read it as the evidence for
   `compose-performance`: every composable this feature adds that is restartable but not
   skippable, and every unstable parameter of one, is either fixed or explained in
   `skill-review.md` (the constitution's quality gate).

The review is done by reading the code, not by asserting compliance; a row that says "no issue"
without naming what was checked does not count.

## C. Threads

| Part | Deliverable | Pass condition |
|---|---|---|
| The callback | `drum_scheduler`, `drum_voices`, the drain of `drum_triggers`, the wrap, the match and the read of a head | In `TEMBRA_RT_SOURCES` (the trace poison holds: no trace scope in any of them); `drum_alloc_test` with the allocation hook shows no allocation; no mutex is taken; every loop is bounded by 64 tracks, 256 pattern clips (the scheduler), 1 024 clips (the arrangement's, which the repeat's needs and the take of heads at a wrap run over), 128 needs, 32 events, 16 voices, 64 taps, the block's frames, and the wraps in a block by `frames / 480 + 1` (ABI rule 13); a head's entry is found by the source's serial (a handle is reused after a close, rule 15), one lookup per source over at most 128 entries (amended 2026-12-15 by the thread audit, T162: the code's bounds, which the first text stated too tightly) |
| The streamer thread | `RepeatHeads` built and handed over, for the armed rule and for a pending one; the park requests after a wrap, a tempo-following clip's served as one stretcher run with its head | Never holds `commands_` while decoding; a head is immutable once handed over; the armed rule's heads stay until the pending rule has taken over; the callback gives an object back through the exchange's fifo once it names it nowhere, and only the builder frees it, under the streamer's work mutex (`repeat_heads_test`) |
| Host threads | `tembra_drum_sound_load` (decode, resample), `set_drums`, `set_repeat`, `drum_trigger`, `drums_read`; the heads built by `tembra_transport_play` beside its prime | The bounds of the ABI contract's table; `drum_trigger` holds its mutex for a push only; `set_repeat` wakes the streamer without waiting for a pass in progress (amended 2026-12-15, T162: it waited for the streamer's work mutex, `disk_streamer_test` "wake never waits for a pass in progress"); Play with a rule stays within the 50 ms target of the synchronous prime (009 research R5), measured in `evidence/head-build.md` |
| The blocking dispatcher | `loadDrumSound` × 32, `Res.readBytes` | `DrumsEngineSyncTest` asserts the dispatcher; never the main thread |
| The main thread | Edits, `DrumTableMapper`, `setDrums`, `triggerDrum`, `setRepeat`, the UI | `pads.stepToggle` and `pads.stepPaint` within a frame in sessions; `setDrums` is a 52 KB copy under a host mutex the callback never takes |
| Measurement builds only | `DrumsAckWatcher`'s poll | Absent when `PerfBuild.PERF_ENABLED` is false (a test with the flag off records no call to `readDrums` from it) |

**The callback.** Nothing Kotlin is on it. It reads the table and the rule through triple
buffers, the heads through the repeat exchange's fifo and the taps through a fifo (amended
2026-12-15, T162: the heads were said to come through a triple buffer); it writes the drum state through a seqlock and the
counters through atomics. It never decodes, never resamples, never traces and never waits. A
kit sample is reached through a pointer that is valid for the engine's life.

**The draw phase.** The sounding step, the pulses, the overview's mark and the sounding bar's
chip are computed in draw lambdas from one telemetry read per frame. They write no snapshot
state. The only state the playhead changes is the bar on show under Follow, written by an
effect once per bar and never while a pointer is down on the steps (`FollowBar`; plan,
Complexity Tracking 5: the one telemetry reader that is not a draw or layout lambda).
