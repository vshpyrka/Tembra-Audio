---

description: "Task list for feature 014, Drum Sequencer"
---

# Tasks: Drum Sequencer

**Input**: Design documents from `/specs/014-drum-sequencer/`

**Prerequisites**: plan.md, spec.md (clarified 2026-12-07, FR-001–FR-075), research.md
(R1–R28), data-model.md (§1–§9), contracts/ (engine-c-abi-v12.md, drum-sounds-and-timing.md,
document-and-session.md, pads-ui.md, perf-instrumentation.md, skills-and-audit.md),
quickstart.md. Constitution v1.6.0 (the drum sequencer is feature 014; Pads is the fourth of
six destinations and carries the transport bar without Record; a pattern's places are stored as
bar and step counts, Principle V). The findings of `/speckit-analyze` of 2026-12-08 are worked
into the spec (Clarifications, Session 2026-12-08), the plan, the contracts and this list.

**Tests**: Required. Constitution III (test-first, non-negotiable): every implementation task
is preceded by the test that fails without it. Lanes, always with `--warning-mode all` from
`app/` and always through the `gradle-run` skill wrapper (Constitution VIII): `python3 -m
unittest discover -s app/tools/tests` (the kits, the timing tool, the existing oracle),
`./gradlew engineHostTest` (Catch2, host), `./gradlew checkAndroidHost` (JVM), `./gradlew
checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` (simulator; also the iPad and the Duo),
`app/tools/gradlew-device.sh <serial> checkAndroidDevice` (one Android target per agent), `cd
app/perf && uv run pytest`. Kotlin tests of the model, the session, the ViewModels and the UI
never link the engine: `FakeAudioEngine` (extended with the drums half),
`FakeProjectRepository`, `ScriptedTransportTelemetry`. The one exception is the bridge's own
tests in the device and simulator source sets (`NativeAudioEngineTest` and T019's
`NativeAudioEngineDrumsTest`), which exist to drive the real engine through JNI and cinterop,
as they have since feature 009. **Every device run
applies quickstart §3 first** (`tools/apply-device-run-conditions.sh <serial>`; the black
`Theme.Tembra.DeviceTest` window); the steps that make a sound are quickstart §5, §8, §9 and
§14, announced before they start. Serials are those of quickstart §2, checked on the day with
`adb devices -l`; no emulator is created.

**Bit-exactness** (plan, workflow notes): T007's "a project without drums and without a repeat
rule is bit-exact to revision 11" is written before the renderer is touched and stays green in
every later task.

**Threads** (contracts/skills-and-audit.md §C): nothing new runs on the callback except
`src/drums`' real-time files and the wrap; the allocation hook lands with the first voice
(T018); kit decoding and head building run on host threads; `DrumsAckWatcher` exists only in
measurement builds (T134, T138); the audit file is T162.

**Skills** (Constitution VIII; contracts/skills-and-audit.md §A, §B): before writing or
reviewing any Kotlin or Compose task below, route through `using-chrisbanes-skills` and load
the owner named for the task's package: `kotlin-api-design` for `core.drums`, the edits and the
seam; `kotlin-control-flow` for the editor and every exhaustive `when`;
`kotlin-concurrency-and-flow` for `DrumsEngineSync`, `DrumsAckWatcher`, `PadsViewModel` and
`PadsViewStore`; `compose-state-and-effects` for the screen's three seams;
`compose-performance`, `compose-component-design`, `compose-animations` and
`compose-focus-navigation` for every composable in `ui.pads` and the Timeline changes;
`compose-ui-testing-patterns` for every `uiTest` class; `gradle-run` for every Gradle command.
Each phase ends with a review task that records its findings in
`specs/014-drum-sequencer/evidence/skill-review.md`.

**Delegation**: lane runs per target, screenshot captures and per-device perf rounds are tasks
for sub-agents, one target each, given the serial, the exact commands, quickstart §3 and the
instruction to report failing test names verbatim; the engine, the model, the session, the
step field and every review stay with the main agent.

**Readings settled** (spec, Clarifications, Session 2026-12-08): a hit's place and a clip's
offset are bar and step counts (FR-062; constitution v1.6.0), the grid form begins at about
1 010 dp for 4/4 (FR-031), hits are drawn in the active pad colour (FR-070), and a change that
needs a passage of the repeat prepared less than 200 ms before a span's end takes effect one
repetition later (FR-057). What stays the owner's is the look itself: the glyphs (T004), the
hits' colour on a build (T055, T166) and the Stitch upload (T167).

**Organization**: Setup fixes the names, the glyphs, the build lists, the copy and the
bit-exactness guard. Foundational builds what every story needs behind tests: the drum model,
the document at its two versions, the thirteen edits, the drums in the engine under C ABI
revision 12 (table, scheduler, voices, kits, taps), the Kotlin seam, the session's sync and the
32 kit files. Each user story is then an independently testable increment: US1 (Pads with a
drum track, the focus form on a phone, taps and paints that sound and play with the project)
is the MVP; US2 the drum track and its pattern clips on Timeline; US3 the two forms at every
window size; US4 the repeat; US5 kits, levels, swing and sound settings; US6 longer patterns,
bars, duplicates and splits; US7 Beats, Fill and Clear; US8 pointer, keyboard, screen reader
and reduce motion; US9 timing and load. Polish carries the journeys, the pipeline, the profile,
the lanes and release builds on every target, the measurements, the audit and review evidence,
the documents that follow, the Stitch sync and the labelled sessions.

**US1 without the repeat**: until US4 lands, play on Pads runs through the pattern clip as on
Timeline (the pattern repeats along its clip, which is at least four bars long, FR-015); the
Loop switch and the wrap of the playhead arrive with US4, and US1's scenario 4 is met in its
full form then.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: US1–US9 from spec.md
- Every task names its files; paths are repository-relative

## Path Conventions

Gradle root `app/`. `CORE` = `app/shared/core/src/commonMain/kotlin/audio/tembra/core`,
`CORE_TEST` = `app/shared/core/src/commonTest/kotlin/audio/tembra/core`; `ENG` =
`app/shared/engine/src/commonMain/kotlin/audio/tembra/engine`, `ENG_TEST` =
`app/shared/engine/src/commonTest/kotlin/audio/tembra/engine`, `ENG_DEVTEST` =
`app/shared/engine/src/androidDeviceTest/kotlin/audio/tembra/engine`, `ENG_IOSTEST` =
`app/shared/engine/src/iosTest/kotlin/audio/tembra/engine`, `ENG_ANDROID` =
`app/shared/engine/src/androidMain/kotlin/audio/tembra/engine`, `ENG_IOS` =
`app/shared/engine/src/iosMain/kotlin/audio/tembra/engine`; `DATA` =
`app/shared/data/src/commonMain/kotlin/audio/tembra/data`, `DATA_TEST` =
`app/shared/data/src/commonTest/kotlin/audio/tembra/data`; `UI` =
`app/shared/ui/src/commonMain/kotlin/audio/tembra/ui`, `UI_TEST` =
`app/shared/ui/src/commonTest/kotlin/audio/tembra/ui`, `UI_UITEST` =
`app/shared/ui/src/uiTest/kotlin/audio/tembra/ui`, `UI_HOSTTEST` =
`app/shared/ui/src/androidHostTest/kotlin/audio/tembra/ui`, `UI_ANDROID` =
`app/shared/ui/src/androidMain/kotlin/audio/tembra/ui`, `UI_IOS` =
`app/shared/ui/src/iosMain/kotlin/audio/tembra/ui`, `RES` =
`app/shared/ui/src/commonMain/composeResources`; `ENGINE` = `app/engine`; `DR` =
`app/engine/src/drums`; `TR` = `app/engine/src/transport`; `TL` = `app/engine/src/timeline`;
`ETEST` = `app/engine/tests`; `TOOLS` = `app/tools`; `PERF` =
`app/perf-benchmarks/src/main/kotlin/audio/tembra/perf`; `IOSPERF` =
`app/iosApp/TembraPerfTests`; `PIPE` = `app/perf/tracepulse`; `ANDROID` =
`app/androidApp/src/main/kotlin/audio/tembra/android`; `EVID` =
`specs/014-drum-sequencer/evidence`; `SHOTS` = `specs/014-drum-sequencer/screenshots`.

---

## Phase 1: Setup (base, catalogue, anchors, glyphs, build lists, copy, bit-exactness guard)

**Purpose**: the fixed names and lists every later task depends on, and the guard that the
renderer without drums never changes (research R1, R23, R26; contracts/perf-instrumentation.md,
engine-c-abi-v12.md "Build").

- [ ] T001 Confirm the base: `git fetch origin`; if `origin/main` has moved past `b66907f0`, merge it into `014-drum-sequencer` keeping `.specify/memory/constitution.md` at v1.6.0 (if PR #52 has merged, carry its v1.4.0 exception over under 1.6.0) and `specs/014-drum-sequencer/`; check `git status` for the two Firebase files before any commit hook (`.git/info/exclude`); run `./gradlew engineHostTest` and `./gradlew checkAndroidHost` green through `gradle-run` before any other task; create `SHOTS/NOTES.md` with the base commit and the attached targets (`adb devices -l`, `xcrun simctl list devices booted`), naming any target of quickstart §2 that is missing; record in the same file that the four readings were settled on 2026-12-08 (spec, Clarifications) and that the look of the hits is shown to the owner on the first build (T166)
- [ ] T002 In `app/shared/engine/perf-catalogue.txt` add the thirteen lines of data-model §8 (`PADS_OPEN pads pads.open`, `PADS_STEP_TOGGLE pads pads.stepToggle`, `PADS_STEP_PAINT pads pads.stepPaint`, `PADS_STEP_FRAME pads pads.stepFrame`, `PADS_FORM_CHANGE pads pads.formChange`, `PADS_KIT_CHANGE pads pads.kitChange`, `TIMELINE_PATTERN_CLIP_DRAW timeline timeline.patternClipDraw`, `ENGINE_PAD_TO_SOUND engine engine.padToSound`, `ENGINE_EDIT_TO_SOUND engine engine.editToSound`, `ENGINE_PATTERN_RENDER engine engine.patternRender`, `AUDIO_LATE_HITS counter audio.lateHits`, `AUDIO_INEXACT_PASSAGES counter audio.inexactPassages`, `AUDIO_DRUM_VOICES counter audio.drumVoices`) under a "Feature 014" comment; add `PADS` to `ENG/perf/PerfFamily.kt`, the ten entries to `ENG/perf/PerfSection.kt`, the three to `ENG/perf/PerfCounter.kt`; add `lateHits`, `inexactPassages`, `drumVoicesMax` (default 0) to `ENG/perf/AudioHealth.kt` and map them in `ENG/perf/AudioHealthPublisher.kt` and `UI/perf/EngineHealthJson.kt`; regenerate `ENGINE/include/tembra_trace_names.h` (`./gradlew generateTraceNames -Ptembra.updateTraceNames=true`); update `ENG_TEST/perf/PerfSectionCatalogueTest.kt` (57 sections, 20 counters, 77 lines, the `pads` keyword in `familyKeyword()`, the thirteen names), `ENG_TEST/perf/AudioHealthTelemetryTest.kt` (twenty counters) and the name counts in `ETEST/trace_shim_test.cpp`
- [ ] T003 In `UI/perf/PerfAnchors.kt` add the 34 constants and 16 builders of contracts/perf-instrumentation.md "Anchors" (`nav.item.pads`, `screen.pads`, `pads.empty.*`, `pads.toolbar.*`, `pads.picker.*`, `pads.kit`, `pads.mode.*`, `pads.loop`, `pads.follow`, `pads.swing`, `pads.length`, `pads.beats`, `pads.clearPattern`, `pads.placement*`, `pads.overview`, `pads.steps`, `timeline.addTrack.*`, `timeline.track.menu.pads`, `timeline.track.menu.addPattern`, `timeline.patternClip.*`, `timeline.toolbar.overflow.editPattern`, `timeline.toolbar.overflow.duplicate`; `padsSound`, `padsSoundMute`, `padsSoundSolo`, `padsSoundLevel`, `padsSoundMenu`, `padsSoundMenuEntry`, `padsStep`, `padsStepMenuEntry`, `padsBar`, `padsKitEntry`, `padsLengthEntry`, `padsBeat`, `padsPickerEntry`, `timelinePadsButton`, `timelinePatternClip`, `timelinePatternMenuEntry`); update the count in `UI_TEST/perf/PerfAnchorsCatalogueTest.kt`; mirror the names in `PERF/journeys/Anchors.kt` and `IOSPERF/Anchors.swift`
- [ ] T004 [P] Run `app/tools/fetch-material-symbols.sh grid_view` and add `TembraIcon.GridView` in `UI/theme/TembraIcon.kt`; write `TOOLS/make-drum-glyphs.py` (modelled on `TOOLS/make-nav-glyphs.py`, with `--preview <dir>`) that writes eight 24 dp vector drawables `RES/drawable/ic_drum_kick_24.xml`, `ic_drum_snare_24.xml`, `ic_drum_clap_24.xml`, `ic_drum_closed_hat_24.xml`, `ic_drum_open_hat_24.xml`, `ic_drum_low_tom_24.xml`, `ic_drum_high_tom_24.xml`, `ic_drum_crash_24.xml`; add `TembraIcon.DrumKick`, `DrumSnare`, `DrumClap`, `DrumClosedHat`, `DrumOpenHat`, `DrumLowTom`, `DrumHighTom`, `DrumCrash`; add the nine files to `UI_HOSTTEST/theme/IconAssetsTest.kt`; put the previews in `SHOTS/glyphs/` for the owner's look (the rule on visual changes)
- [ ] T005 [P] In `ENGINE/CMakeLists.txt` add `file(GLOB TEMBRA_DRUMS_SOURCES CONFIGURE_DEPENDS src/drums/*.cpp)` to `target_sources` and `set_source_files_properties(src/drums/drum_scheduler.cpp PROPERTIES COMPILE_OPTIONS "-ffp-contract=off")` (contracts/engine-c-abi-v12.md, "Engine structures"); in `ETEST/CMakeLists.txt` add to the test list `drums_renderer_test.cpp`, `drum_table_test.cpp`, `drum_scheduler_test.cpp`, `drum_voices_test.cpp`, `drum_trigger_test.cpp`, `drum_kits_test.cpp`, `drums_abi_test.cpp`, `drum_alloc_test.cpp`, `repeat_span_test.cpp`, `repeat_wrap_test.cpp`, `repeat_heads_test.cpp`, `drum_timing_test.cpp` (each added as an empty file with one pending case so the list builds), and to `TEMBRA_RT_SOURCES` `src/drums/drum_scheduler.cpp` and `src/drums/drum_voices.cpp` (created as empty translation units here)
- [ ] T006 Add `UI/pads/PadsCopy.kt` with every string of contracts/pads-ui.md: "Pads", the three empty-state sentences and their actions ("Open Projects", "Add drum track", "Add pattern"), the sound names (Kick, Snare, Clap, Closed Hat, Open Hat, Low Tom, High Tom, Crash), the kit names (Studio, Vintage, Electro, Lo-Fi) and "Unknown kit: %s", "Steps", "Level", "Loop", "Follow", "Swing %d %%", "Pattern length", "1 bar", "2 bars", "4 bars", "Beats" and the thirteen beat names, "On Timeline: bars %d–%d", "Shorter by one bar", "Longer by one bar", "Clear pattern", "Pattern cleared", "Undo", "Fill", "Every step", "Every 2nd step", "Every 4th step", "Clear", "Level…", "Soft", "Normal", "Accent", "Remove", "Pattern %d", "%s · bars %d–%d", "Duplicate", the undo messages of contracts/document-and-session.md §3, the semantics formats of contracts/pads-ui.md §9 ("%s, step %d of %d, %s", "%s, bar %d, step %d of %d, %s", "plays the sound", "Overview of bar %d"); in `UI/timeline/TimelineCopy.kt` add "Audio track", "Drum track", "Drum sequencer", "Open drum sequencer", "Edit pattern", "Kit: %s", the pattern clip's announcement ("%s, pattern, %s, bar %d, %d bars") and the texts for the nine new `EditRejection`s of data-model §1.8 as constants (their branches in the exhaustive `when` arrive with the enum values in T027)
- [ ] T007 In `ETEST/drums_renderer_test.cpp` write the first case, "a project without drums and without a repeat rule is bit-exact to revision 11": render feature 009's fixture arrangement with one rack of feature 013, a stretched clip, one pause and resume and one seek for 2 s at block sizes 96, 256 and 1024 through `ETEST/renderer_harness.h`, and compare the output with checksums recorded now from the untouched renderer and stored in `ETEST/fixtures/revision11_checksums.h`; the case stays in the list for every later engine task

---

## Phase 2: Foundational (the model, the document, the edits, drums in the engine, ABI 12, the seam, the session, the kits)

**Purpose**: everything more than one story needs, each guarded by a test written first. No
stream opens on a host machine: the scheduler and the voices are tested as objects and the
renderer runs against the harness; the device and simulator lanes cover the real engine
(research R2 to R10, R12 to R14; contracts/engine-c-abi-v12.md rules 1 to 12,
drum-sounds-and-timing.md §1 to §5, document-and-session.md §1 to §4, §6). Most of FR-071's
device-free tests and the sound's own tests are written here.

**⚠️ CRITICAL**: no user story work starts until T043 and T044 are green.

### Tests (write first, watch them fail)

- [ ] T008 [P] `CORE_TEST/drums/StepGridTest.kt` (the six rows of data-model §1.6: `beatsPerBar`, `stepsPerBeat`, `beatsPerStep`, `stepsPerBar` 16, 12, 8, 20, 12, 14) and `CORE_TEST/drums/PatternTest.kt` (a hit set, replaced and removed; `bars` 1, 2, 4 only; a step at or beyond the bar's count is kept and reported hidden; `cleared()`; equal patterns are equal and share structure after one edit) and `CORE_TEST/drums/PatternLengthTest.kt` (FR-027 through `withBars`: 1 → 2 and 2 → 4 copy bar `b mod oldBars` into each new bar `b`, hidden hits included; 1 → 4; 4 → 2 and 2 → 1 drop the later bars; the same length returns the same instance; a length other than 1, 2 or 4 is refused)
- [ ] T009 [P] `CORE_TEST/drums/PatternSerializerTest.kt` (the canonical form of data-model §1.4: one string per bar, `.` `s` `n` `a`, trailing empty steps not written, a sound without hits has no key, keys in the kit's order, exactly `bars` strings; the reader accepts up to 20 characters, missing strings as empty, extra ones dropped, an unknown sound key dropped, any other character `Malformed`) and additions to `DATA_TEST/projects/ProjectDocumentCodecTest.kt` (contracts/document-and-session.md §1.4: the demo golden unchanged; a project without drums encodes with `formatVersion` 1 and equals its pre-feature text; with a drum track `formatVersion` 2, decoded equal, encoded to the same text again; a version 2 text given to a codec built with current version 1 is `DocumentTooNew`; a hand-made version 1 text with `drums` is read with its drums; an unknown kit string kept through a round trip; the wire orders of `Drums`, `SoundSetting`, `PatternClip` and the pattern in `fieldOrderIsTheContractsWireOrder`; a project whose last drum track is deleted encodes with 1 again) and `app/shared/data/src/androidHostTest/kotlin/audio/tembra/data/projects/DrumProjectGoldenFileTest.kt` (byte for byte against `specs/014-drum-sequencer/fixtures/drum-project.json`, in the JVM lane as `DemoProjectGoldenFileTest` reads its file) with the same text as the constant `DATA_TEST/projects/DrumProjectGolden.kt`, decoded and encoded again by the codec test on both platforms
- [ ] T010 [P] `CORE_TEST/drums/PatternPlacementTest.kt` (FR-015 by contracts/document-and-session.md §2.2: the project's bar line at or before the playhead when the whole bar from it is free; otherwise the first bar line from which a whole bar is free, also beside a clip that a signature change left between bar lines; the end at the project's end rounded up to a bar when at least four bars away, otherwise four bars; never past the next clip, never under one bar; in 4/4, 3/4 and 7/8), `CORE_TEST/drums/PatternClipSpanTest.kt` (`endFor`: snapped to the clip's own bar lines, whole bars from its start, which are the project's for every clip that starts on one; at least one bar, at most the next clip's start; `nextEnd` and `previousEnd` for "]", "[", "+" and "−": one bar from a whole-bar length, the next and the previous line from an end that a signature change left between two) and `CORE_TEST/drums/PatternFillTest.kt` (`every` with n 1, 2, 4 counted from each bar's first step, Normal hits, the sound's other hits removed, hidden ones included; `clear` of one sound leaves the others)
- [ ] T011 [P] `CORE_TEST/project/ProjectEditorDrumsTest.kt`: each of the thirteen edits of data-model §1.9 with its result, its undo and its redo through `EditHistory`; `AddDrumTrack` (FR-008: appended, "Drums" then "Drums 2" with "Drums" counting as 1, the Drums label, the next palette colour, 0 dB, centre, the first kit, swing 0, eight default sounds, one clip by FR-015 with an empty one-bar pattern named "Pattern N"); the names of FR-014 (a new clip is "Pattern N" with N one more than the highest in the project; a duplicate and both halves of a split keep the name); `AddPatternClip` (placed by FR-015, refused only at 256 clips, never too short); `DuplicatePatternClip` (directly after, an equal pattern of its own, shortened to the room, refused under one bar); `SetPatternClipLength` (a whole number of bars from the clip's start; for a clip that a signature change left between bar lines its own lines are accepted and a project bar line that is not one of them is refused); `SetHit` and `PaintHit` (`level = null` removes; an edit that changes nothing returns the same project instance); `SetPattern` and `SetPatternLength` (`offsetBars` modulo the new `bars`); `SetKit`, `SetSwing`, `SetSoundGain`, `SetSoundMuted`, `SetSoundSoloed`; the reused `MoveClip` (a drum track only, the span free, the pattern unchanged), `SplitClip` (the clip's bar line, whole bars from its start, nearest `atBeats` strictly inside, both halves with their own equal pattern, the right half's `offsetBars = (offsetBars + leftBars) mod bars`, together playing as the original) and `DeleteClip`; every rejection of data-model §1.8 (`NotADrumTrack`, `ClipKindMismatch` for `ImportToTrack`, `RecordTake` and an audio clip moved to a drum track, `PatternClipLimitReached` at 256, `PatternClipTooShort`, `NoBarLineInside`, `StepOutOfRange`, `PatternLengthInvalid`, `SwingOutOfRange`, `SoundGainOutOfRange`, `SpanOccupied`); `SetTimeSignature` changes no pattern, clip or offset
- [ ] T012 [P] `CORE_TEST/project/ProjectChangeDrumsTest.kt` (`between` gives `PatternChanged(clipId)` for hits or bars, `DrumSettingChanged(trackId)` for kit, swing and a sound's setting, `ClipsChanged` for an added, moved, resized, split, duplicated or deleted pattern clip), `CORE_TEST/project/ProjectDerivedDrumsTest.kt` (`Track.isDrum`, `Track.spans` over both kinds, `findPatternClip`, `trackOf` for both kinds, `patternClipCount`, `lengthBeats` over both kinds) and `DATA_TEST/projects/ProjectValidatorDrumsTest.kt` (each `ValidationFailure` of data-model §1.8: `DrumTrackHasAudioClips`, `SoundSettingsIncomplete`, `SwingOutOfRange`, `SoundGainOutOfRange`, `PatternBarsInvalid`, `PatternClipOutOfRange`, `TooManyPatternClips`; a pattern clip id that repeats another id)
- [ ] T013 [P] `CORE_TEST/drums/PatternClockTest.kt` (`stepAt(audibleBeats, clip, grid, swing)`: the bar and step inside the clip, none outside; an odd step begins `swing / 100 × beatsPerStep / 3` later; across a repetition; with `offsetBars`; in 6/8), `CORE_TEST/drums/PatternOnShowTest.kt` (every event of FR-005 by data-model §9: a clip request; a track request by FR-010's order: under the playhead, the next after it, the last before it, and for a track without a clip `NoPattern` of that track, which is not kept as the last on show and which a resolve without a request replaces by the steps that follow; the last on show when its clip exists; the clip under the playhead on the uppermost drum track; the earliest clip of the uppermost drum track that has any; `NoPattern` of the uppermost drum track when no drum track has a clip; `NoDrumTrack`) and `CORE_TEST/drums/PatternMiniatureTest.kt` (equal patterns give equal miniatures; the packed levels; `periodBeats` and `offsetBeats` for the grid)
- [ ] T014 [P] `ETEST/drum_table_test.cpp` (contracts/engine-c-abi-v12.md: `static_assert`s for `sizeof(tembra_drum_track) == 52`, `sizeof(tembra_pattern_clip) == 192`, `sizeof(tembra_drum_table) == 52504`, `sizeof(tembra_drum_state) == 32` and the field offsets; every `TEMBRA_ERR_ARGUMENT` case of `tembra_transport_set_drums` with nothing published; a NULL table; `TEMBRA_ERR_STATE` outside the transport state; a table sent with `with_next_arrangement` is not applied before its arrangement at any interleaving of the two publishes and the block, and a track's `token` change releases its voices)
- [ ] T015 [P] `ETEST/drum_scheduler_test.cpp` (renderer rules 3 and 4: hit frames equal `beatsToFrame` of the closed form for six signatures, tempos 40, 97.3, 120 and 240, swings 0, 33, 50 and 100, at block sizes 96, 256 and 1024; `offset_beats`; the cut end of a clip; a step at or beyond `steps_per_bar` is silent; the hit at the frame playback starts at is yielded; no hit is yielded twice or skipped across consecutive segments; ten minutes at 120 BPM: the last hit's frame equals the closed form; a tempo change is followed from its block; at most 32 events a track a segment)
- [ ] T016 [P] `ETEST/drum_voices_test.cpp` (rules 5 to 8 and 11; contracts/drum-sounds-and-timing.md §4: Accent, Normal and Soft at 0, −4 and −12 dB within 0.5 dB; a re-hit releases the ringing instance in 3 ms with no sample step above the release's own; a Closed Hat releases the Open Hat of its track and nothing else is ever cut; the 10 ms ramps of a sound's gain and of `audible_mask`; a sound that is not audible keeps running at gain 0; at most 16 voices; a kit change mid-voice keeps the old sample to its end; pause ends every voice after the 5 ms release and nothing returns on resume or after a seek)
- [ ] T017 [P] `ETEST/drum_trigger_test.cpp` (rules 9 and 10: a tap while stopped and while playing starts at the next block's first frame; a muted sound is heard when tapped; a tap for a track that is not a drum track is dropped; 65 taps without a block between: 64 served, one `TEMBRA_ERR_STATE`; `triggers_served`; the stopped path without a sounding voice is bit for bit today's; a tapped voice passes the rack and the strip) and `ETEST/drum_kits_test.cpp` (`tembra_drum_sound_load`: a 48 kHz mono 16-bit WAV, a second load of a filled slot is `TEMBRA_OK` and changes nothing, a 44.1 kHz file is resampled, a non-WAV or empty or longer-than-6 s file is `TEMBRA_ERR_DECODE`, `kit ≥ 4` or `sound ≥ 8` is `TEMBRA_ERR_ARGUMENT`)
- [ ] T018 [P] `ETEST/drums_abi_test.cpp` (state errors of the three drum functions; `tembra_drums_read` zeros while closed and `table_version` acknowledged after a block; `sizeof(tembra_audio_health) == 72` with `late_hits` at offset 60, `inexact_passages` at 64, `drum_voices_max` at 68 and the first 60 bytes unchanged; a hit whose sound has no sample is counted in `late_hits`; rule 12: a table published between two blocks with a new hit behind the rendered position does not sound it in this pass, one ahead sounds at its frame, and neither is counted), the moved size asserts in `ETEST/audio_health_test.cpp`, `ETEST/mixer_abi_test.cpp` and `ETEST/effects_abi_test.cpp` (72), `ETEST/engine_info_test.cpp` (revision 12), the bridge's revision in `ENG_DEVTEST/NativeAudioEngineTest.kt` and `ENG_IOSTEST/NativeAudioEngineTest.kt` (`assertEquals(12, engine.abiVersion())`; they run in the device and simulator lanes), and `ETEST/drum_alloc_test.cpp` (with the allocation hook on: a full table of four drum tracks with every step filled, taps and a table publish every block allocate nothing on the render path)
- [ ] T019 [P] `ENG_TEST/FakeAudioEngineDrumsTest.kt` (the records of data-model §2: `loadDrumSound(studio,kick)`, `setDrums(tracks=1,clips=2,v=7)`, `setDrums(tracks=1,clips=2,v=8,paired)`, `setDrums(null)`, `triggerDrum(0,kick,normal)`; `lastDrums`; the scripted `drumsSnapshot` and a scripted failing load), `ENG_DEVTEST/NativeAudioEngineDrumsTest.kt` and `ENG_IOSTEST/NativeAudioEngineDrumsTest.kt` (the real engine: load a synthetic WAV built in the test, open the transport, set a table with one track and one clip, play 0.5 s, `readDrums` acknowledges the version, `triggerDrum` raises `triggersServed`, the health's three new fields read 0, `DrumTableBuffer`'s bytes equal the struct's layout on Android)
- [ ] T020 [P] `UI_TEST/session/DrumTableMapperTest.kt` (a project to a `DrumTable`: indices, a token stable for a track id within a transport, kit index with an unknown kit as 0, swing, linear gains, `audibleMask` by mute and solo, clips with `offsetBeats = offsetBars × beatsPerBar`, the packed steps two bits a sound, the grid numbers; a clip's packed steps are the same instance while its `Pattern` is), `UI_TEST/session/DrumsEngineSyncTest.kt` (the call orders of contracts/document-and-session.md §4.1 on `FakeAudioEngine`: the kits loaded on the blocking dispatcher at the first of a project with a drum track opening, `padsVisible(true)` with a project open and the first drum track being added, once only whichever came first and never for a project without drums that Pads has not shown; `kitsReady`; the load's duration logged; a failed load reported once; `setDrums(…, paired)` before `setArrangement` for `AddTrack`, `AddDrumTrack`, `MoveTrack`, `DeleteTrack`, open, undo and redo; `setDrums` alone for a pattern, clip, kit, swing or sound edit; the grid after `SetTimeSignature`; `setDrums(null, paired)` when the last drum track goes; the version rising by one) and `UI_TEST/session/ProjectSessionDrumsTest.kt` (`triggerSound` → `triggerDrum`; an audition only while stopped; nothing sent by `triggerSound` while `kitsReady` is false; `PaintHit`s coalesced until `closeEditGroup()`, those on two sounds of one clip and a tap sent as `PaintHit` between them included (one history entry, FR-038), `SetSwing` and `SetSoundGain` coalesced as `SetGain`; `play()` waits for `kitsReady`; `padsVisible(true)` disarms; every new edit refused while `capturing`; the overload notice: `effectsOverloaded` raised from `audioHealthRead` for a project whose only load is a drum track, not raised for a project with neither drums nor a sounding effect, shown once per project)
- [ ] T021 [P] Additions to `DATA_TEST/projects/OkioProjectRepositoryTest.kt` (`reidentified` gives pattern clips new ids; the summary's `trackCount` counts drum tracks and `lengthSeconds` covers pattern clips, FR-074) and `DATA_TEST/projects/ProjectViewStatePadsTest.kt` (the `pads` object of data-model §7 round-trips; a missing object is the defaults `sound = kick`, `bar = 0`, `loop = true`, `follow = false`; an old `view.json` without it still reads zoom and grid)
- [ ] T022 [P] `TOOLS/tests/test_drum_kits.py` (standard library; contracts/drum-sounds-and-timing.md §1 and §2 on the committed files: 32 files at the named paths, PCM WAV 48 000 Hz mono 16 bit, the onset within 48 samples, the last 5 ms faded to silence, the peak between −6 and −1 dBFS, the per-sound length limits, at most 2.6 MB together, the reference bar's RMS within 3 dB across the four kits; `TOOLS/kits/manifest.json` names exactly the 32 files with matching SHA-256, an origin and a licence each, and a pinned source for every recorded or derived sound)

### Implementation

- [ ] T023 [P] The fixed sets and value types of data-model §1.5 and §1.6, one type per file in `CORE/drums/`: `DrumSound.kt` (eight values with wire names `kick`, `snare`, `clap`, `closedHat`, `openHat`, `lowTom`, `highTom`, `crash`), `DrumKit.kt` (`Studio`, `Vintage`, `Electro`, `LoFi` with wire names `studio`, `vintage`, `electro`, `lofi`), `KitRef.kt` (value class over the wire name; `kit: DrumKit?`), `HitLevel.kt` (`Soft` 0.251, `Normal` 0.631, `Accent` 1.0; `next()` in the order Normal → Accent → Soft → Normal), `Swing.kt` (value class, 0..100), `StepGrid.kt` (`of(timeSignature)`), `StepAddress.kt` (T008 green for the grid)
- [ ] T024 `CORE/drums/Pattern.kt` (`bars`, `hits: PersistentMap<StepAddress, HitLevel>`, `with`, `without`, `withBars`, `cleared`, `isHidden`), `CORE/drums/PatternSerializer.kt` (hand-written, as `CORE/effects/EffectSerializer.kt` is), `CORE/drums/SoundSetting.kt`, `CORE/drums/SoundSettings.kt` (eight by `DrumSound`; `audible(sound)`), `CORE/drums/PatternClip.kt` (`id`, `startBeats`, `lengthBeats`, `offsetBars`, `name`, `pattern`) and `CORE/drums/Drums.kt` (`kit`, `swing`, `sounds`, `patternClips`), with the wire orders of contracts/document-and-session.md §1.1 (T008's pattern half and T009's serializer half green)
- [ ] T025 `CORE/project/Track.kt` (`drums: Drums? = null` appended after `effects`), `CORE/project/ProjectDocument.kt` (`CURRENT_VERSION = 2`, `versionOf(project)`: 2 when any track has `drums`, otherwise 1), `DATA/projects/ProjectDocumentCodec.kt` (`encode` writes `versionOf`; the current version a parameter with the constant as default, for T009), `DATA/projects/ProjectDocumentMigrations.kt` (the identity step 1 → 2), `DATA/projects/ProjectValidator.kt` and `DATA/projects/ValidationFailure.kt` (the seven failures of data-model §1.8 and pattern clip ids in the duplicate-id check), `CORE/project/ProjectLimits.kt` (`MAX_PATTERN_CLIPS = 256`); write `specs/014-drum-sequencer/fixtures/drum-project.json` from the codec (two drum tracks, hidden hits, an `offsetBars`, an unknown kit) and freeze it (T009 and T012's validator half green; `DemoProjectGoldenFileTest` unchanged)
- [ ] T026 [P] `CORE/project/ProjectDerived.kt` (`Track.isDrum`, `ClipSpan` in `CORE/project/ClipSpan.kt`, `Track.spans`, `spanIsFree` and `firstFreeStart` over spans, `findPatternClip`, `trackOf` for both kinds, `patternClipCount`, `hasDrums`, `lengthBeats` over both kinds, `nextDrumTrackName`, `nextPatternName`), `CORE/drums/PatternPlacement.kt`, `CORE/drums/PatternClipSpan.kt`, `CORE/drums/PatternFill.kt` (T010 and T012's derived half green)
- [ ] T027 The thirteen edits, one file each in `CORE/project/`: `AddDrumTrack.kt`, `AddPatternClip.kt`, `DuplicatePatternClip.kt`, `SetPatternClipLength.kt`, `SetHit.kt`, `PaintHit.kt`, `SetPattern.kt`, `SetPatternLength.kt`, `SetKit.kt`, `SetSwing.kt`, `SetSoundGain.kt`, `SetSoundMuted.kt`, `SetSoundSoloed.kt` (fields of data-model §1.9; ids as constructor defaults from `IdGenerator`); the nine new values in `CORE/project/EditRejection.kt`; their branches and the kind-dependent rules of `MoveClip`, `SplitClip` and `DeleteClip` in `CORE/project/ProjectEditor.kt` (contracts/document-and-session.md §2; the clip's kind decided once, `findClip` then `findPatternClip`; `ImportToTrack`, `RecordTake` and `SetFollowsTempo` refuse the other kind); in the same change, so that the build stays green, the branches of the other three exhaustive `when`s over `ProjectEdit` (`UI/session/ProjectSession.kt` `coalesces`: `PaintHit` with a `PaintHit` on the same clip, whatever its sound, `SetSwing` on the same track, `SetSoundGain` on the same track and sound, the rest false; `applyToEngine`: left to T039; `UI/session/EffectsEngineSync.kt` `apply`: nothing for the new edits) and the nine rejections' branches in `UI/timeline/TimelineCopy.kt`'s `when`, over the texts of T006 (T011 green)
- [ ] T028 `CORE/project/ProjectChange.kt` (`PatternChanged(clipId)`, `DrumSettingChanged(trackId)`; `between` compares `drums` per track and puts pattern clips under `ClipsChanged`) and the branches of its three readers without an `else`: `UI/effects/EffectsCopy.kt`, `UI/effects/RackController.kt`, `UI/timeline/TimelineViewModel.kt` (the Timeline message "Undid a change to %s" for a pattern; T012's change half green)
- [ ] T029 [P] `CORE/drums/PatternClock.kt` (`stepAt`), `CORE/drums/PatternOnShow.kt` (`resolve(project, request, last, playheadBeats)` with `PadsRequest` as a sealed type in `CORE/drums/PadsRequest.kt`: `Clip(id)`, `Track(id)`; a requested track without a clip gives `NoPattern` of that track, FR-005) and `CORE/drums/PatternMiniature.kt` (T013 green)
- [ ] T030 `ENGINE/include/tembra_engine.h`: `TEMBRA_ENGINE_ABI_VERSION 12u`, the revision-12 clause in the header's top comment with the pointer to contracts/engine-c-abi-v12.md, the six constants, the structs `tembra_drum_track`, `tembra_pattern_clip`, `tembra_drum_table`, `tembra_drum_state`, the declarations of `tembra_drum_sound_load`, `tembra_transport_set_drums`, `tembra_drum_trigger`, `tembra_drums_read` (`tembra_repeat_rule` and `tembra_transport_set_repeat` join the same revision in T088; until then `tembra_drum_state`'s repeat fields read 0), and `tembra_audio_health` at 72 bytes (`late_hits` in the free word at offset 60, then `inexact_passages`, `drum_voices_max`); `DR/drum_table.h` (the table as the callback reads it, with the arrangement serial in the reserved word); `ENGINE/src/core/audio_health.h`, `audio_health.cpp` and `engine_core.cpp` (`readAudioHealth`); `ENGINE/src/engine_info.cpp` (12) (the size cases of T014 and T018 green; the two `NativeAudioEngineTest`s read 12 in the next device and simulator lane)
- [ ] T031 [P] `DR/drum_kits.h` and `DR/drum_kits.cpp` (32 slots of mono float PCM at 48 kHz, filled once under `samples_`; `WavDecoder`, `SoundResampler` for another rate; a pointer and a length for the callback, valid for the engine's life) (T017's kits half green)
- [ ] T032 [P] `DR/drum_scheduler.h` and `DR/drum_scheduler.cpp` (`DrumEvent { uint32_t offset; uint8_t sound, level; }`; from a table, a tempo map and a segment `[a, b)` the hits of rule 3, every beat from `origin` with whole-number factors, the swing delay for odd steps, at most 32 events a track ordered by offset, overflow counted; no allocation, lock or trace) (T015 green)
- [ ] T033 [P] `DR/drum_voices.h`, `DR/drum_voices.cpp` (16 voices a track: per sound a sounding and a releasing instance, the 3 ms raised-cosine release, the hat rule, the level gains, the two 10 ms ramps a sound, the audition flag that takes `audible` as 1, mono render into a scratch, the largest count of sounding voices) and `DR/drum_triggers.h` (`DrumTrigger` of 12 bytes in an `SpscFifo` of 64 with a host mutex on the producer side) (T016's voice cases green; its pause, resume and seek cases go green with T034)
- [ ] T034 `TR/transport_renderer.h` and `TR/transport_renderer.cpp`: the table taken in the block prologue after the arrangement, applied only when the arrangement's serial has reached the table's, rendered from the renderer's own copy (rule 1); a drum track's source in `renderSegment` (voices into `clipScratch_` as one mono channel, then the mono clip's path; the idle path without a voice or an event; rule 2); the taps drained in the prologue (rule 9); the stopped path through `renderSegment` when a voice sounds (rule 10); pause, seek and close (rule 11); `late_hits` and `drum_voices_max` (rule 12); `DR/drums_abi.cpp` (`tembra_transport_set_drums` with the argument checks and the serial stamp, `tembra_drum_trigger`, `tembra_drums_read` through a seqlock, `tembra_drum_sound_load` forwarding to `DrumKits`); `ENGINE/src/core/engine_core.h` and `engine_core.cpp` (ownership of the kits, the triple buffer, the fifo, 64 `DrumVoices`); `ENGINE/README.md` (revision 12 and a "Drums" section) (T014, T016, T017, T018 and T007 green)
- [ ] T035 `ENG/DrumsAudio.kt` (the four members of data-model §2), `ENG/DrumTable.kt`, `ENG/DrumTrackRender.kt`, `ENG/PatternClipRender.kt`, `ENG/DrumsSnapshot.kt`, `ENG/AudioEngine.kt` (`: …, EffectsAudio, DrumsAudio`), `ENG/FakeAudioEngine.kt` (the records, `lastDrums`, `drumsSnapshot`, `drumSoundLoads`) (T019's fake half green)
- [ ] T036 `app/engine/android/src/main/cpp/tembra_jni.cpp` (`nativeLoadDrumSound(kit, sound, byte[])`, `nativeSetDrums(ByteBuffer, boolean)`, `nativeTriggerDrum(track, sound, level)`, `nativeReadDrums(long[], double[])`; the health array from 14 to 17), `ENG_ANDROID/DrumTableBuffer.kt` (one reused direct `ByteBuffer` of 52 504 bytes laid out as the struct, as `ArrangementBuffer.kt` does) and `ENG_ANDROID/NativeAudioEngine.android.kt` (the four members; `loadDrumSound` on the blocking dispatcher; the health's three fields)
- [ ] T037 [P] `ENG_IOS/NativeAudioEngine.ios.kt` (one `tembra_drum_table` and one `tembra_drum_state` from `nativeHeap`, allocated once; `loadDrumSound` pins the byte array for the call; the health's three fields)
- [ ] T038 [P] `DATA/projects/DrumKitSource.kt` (an interface: the bytes of one sound of one kit, as `DemoAudioSource.kt` is), `UI/projects/ComposeDrumKitSource.kt` (`Res.readBytes("files/kits/<kit>/<sound>.wav")`) and its binding in `UI/di/AppBindings.kt`
- [ ] T039 `UI/session/DrumTableMapper.kt`, `UI/session/DrumsEngineSync.kt` (`bind`, `apply(before, after, edit)`, `restore`, `unbind`, `trigger`; the kit loading in the session's scope, cancellable, started by the first of the three events of contracts/document-and-session.md §4.1 and by none after it, its duration logged), `UI/session/SessionState.kt` (`kitsReady`), `UI/session/PlaybackGuard.kt` (`capturing`), `UI/session/ArrangementMapper.kt` (a drum track is a track without clips) and `UI/session/ProjectSession.kt` (`applyToEngine` by contracts/document-and-session.md §4.1, `restore` in the paired order, `triggerSound`, which sends nothing while `kitsReady` is false, the audition rule of §4.2, `padsVisible`, `play()` waiting on `kitsReady`, the guard of §4.4; `audioHealthRead`'s condition `project.anyEffectSounding || project.hasDrums`; `SessionMessage` for a failed kit load) and `UI/effects/EffectsCopy.kt` (`overload(hasDrums)`: feature 013's sentence, and for a project with a drum track the sentence of §4.4) (T020 green)
- [ ] T040 [P] `DATA/projects/ProjectViewState.kt` (the `pads` object; `PadsViewState` in `DATA/projects/PadsViewState.kt` with the defaults of data-model §7), `DATA/projects/OkioProjectRepository.kt` (`reidentified` for pattern clips; the summary's count and length from both kinds) and `DATA/projects/FakeProjectRepository.kt` (T021 green)
- [ ] T041 [P] `TOOLS/make-drum-kits.py`: the generators for Vintage and Electro (research R9: the kick as a resonator near 50 to 56 Hz with a pitch jump at the attack; the snare as two resonators near 240 and 480 Hz with enveloped noise; the clap as band-passed noise in three bursts about 10 ms apart with a tail; hats and the crash from six detuned squares at 205.3, 304.4, 369.6, 522.7, 540 and 800 Hz through band-pass and high-pass filters; toms as decaying sines near 90 and 190 Hz with a falling pitch; Electro harder and shorter), the trim, fade, level and write step that holds every row of contracts/drum-sounds-and-timing.md §1, fixed seeds, the reference bar's loudness report, `--check`; run with `uv run --with numpy --with soundfile`
- [ ] T042 The Studio and Lo-Fi kits in `TOOLS/make-drum-kits.py`: the sources from `github.com/sfzinstruments/virtuosity_drums` (kick, snare, closed and open hat from one hi-hat, low and high tom, crash) and `github.com/sfzinstruments/body_percussion` (clap), each pinned by commit and SHA-256 and downloaded into a new empty directory outside the repository (read with `python3 -I`; the licence file of each repository checked to say CC0 1.0 on the day and quoted in the manifest), the Lo-Fi derivation from the Studio sounds; write the 32 files to `RES/files/kits/<kit>/<sound>.wav` and `TOOLS/kits/manifest.json`; add the section "Bundled sounds" to `app/THIRD_PARTY_LICENSES.md` (one row per kit: origin, licence, the sources' repositories, a pointer to the manifest) (T022 green)
- [ ] T043 Gate: `python3 -m unittest discover -s app/tools/tests`, `./gradlew engineHostTest` and `./gradlew checkAndroidHost` green through `gradle-run` with `--warning-mode all`: every test of T008 to T022, T007's bit-exact case, `trace_poison` with the two real-time drum files, the demo golden unchanged
- [ ] T044 Gate: `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` and `app/tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice` (the Pixel 6 Pro, after quickstart §3) green: both `NativeAudioEngineDrumsTest`s on the real engine, the existing lanes unchanged
- [ ] T045 Skill review of Phase 2 by contracts/skills-and-audit.md §B (`kotlin-api-design` for `CORE/drums` and the seam, `kotlin-control-flow` for the editor and the `when`s, `kotlin-concurrency-and-flow` for `DrumsEngineSync`); findings and fixes in `EVID/skill-review.md`

**Checkpoint**: a project can hold drum tracks, is written at the right version and refused by
an older reader; the engine plays a table of patterns in time, taps included, on both
platforms; the session keeps the engine in step with every edit; the four kits are in the app.

---

## Phase 3: User Story 1 - Make a beat in a minute (Priority: P1) 🎯 MVP

**Goal**: Pads is the fourth destination and shows the drum sequencer of the open project with
Timeline's transport bar without Record; an empty state offers "Add drum track"; the focus form
shows eight sound pads, an overview and the selected sound's steps; a tap toggles a step and a
drag paints a row, each heard while stopped, with a haptic tick; play runs the beat with the
project, the sounding step marked; Undo and Redo are on the toolbar; everything is saved with
the project (spec US1; FR-001 to FR-006, FR-008, FR-025, FR-026 for Normal, FR-029's toolbar,
FR-032, FR-037, FR-038, FR-041 to FR-043, FR-046, FR-051, FR-052, FR-061 to FR-064).

**Independent Test**: quickstart §5 on the Pixel 6 Pro and the iPhone 18 Pro simulator: open
the demo project, open Pads, add the drum track, tap four kick steps and two snare steps, press
play, add hats while it plays, pause, close and reopen the app, and see and hear what remains.

### Tests for User Story 1 (write first, watch them fail)

- [ ] T046 [P] [US1] Additions to `UI_TEST/navigation/ShellViewModelTest.kt` (six destinations in the order Timeline, Tuner, Metronome, Pads, Projects, Profile; `hostsTransport` true for Timeline and Pads; Timeline ↔ Pads while playing asks nothing and keeps the transport attached; Pads → Tuner, Metronome, Projects or Profile while playing asks the stop-and-leave dialog; entering Pads while `capturing` asks as every destination does; `go(Pads)` calls `session.padsVisible(true)` and leaving calls `padsVisible(false)`; Back on Pads selects Timeline; `openPads()`) and `UI_UITEST/navigation/ShellPadsTest.kt` (six icon-only items in the bar and in the rail, the Pads item with the `GridView` glyph, the name and tooltip "Pads" and the tag `nav.item.pads`; no dialog between Timeline and Pads; Timeline's scroll and zoom kept after Back)
- [ ] T047 [P] [US1] `UI_TEST/pads/PadsViewModelTest.kt` (Turbine, `FakeAudioEngine`: `NoProject`, `NoDrumTrack`, `NoPattern` and `Sequencer` by the session's state, each with the transport state and Record hidden; a track asked for that has no clip gives `NoPattern` naming that track, until a pattern is added there or Pads opens again without a request; `addDrumTrack` sends `AddDrumTrack` at the playhead, shows the new pattern and leaves `TrackSelected` of the new track in the store's `timelineSelection`; `addPattern` shows the new clip and leaves `ClipSelected` of it; `Sequencer`'s fields of data-model §4.2; a tap sends `SetHit` Normal or null and, while stopped, `triggerDrum` with the hit's level; a paint sends `PaintHit`s and one `closeEditGroup()`, auditions once; `selectSound` selects and triggers at Normal, also when muted; `undo` and `redo`, with the message "Undid a change on Timeline" ("Redid…") for a `ClipsChanged` or `TracksChanged` that leaves the pattern on show as it was; `PadsMessage.Overloaded` while the session's `effectsOverloaded` is up, and `overloadNoticeShown()` once the screen reports it shown; `editable` false while `capturing`; the pattern on show resolved again when its clip is deleted or undone away) and `UI_TEST/pads/PadsViewStoreTest.kt` (the state of the open project loaded from `ProjectViewState.pads` and saved on change; a request from Timeline consumed once; a `Selection` left for Timeline taken once; neither is saved)
- [ ] T048 [P] [US1] `UI_UITEST/pads/StepFieldGestureTest.kt` (contracts/pads-ui.md §6.2 in the Steps mode: a tap on an empty step calls `onStepTap` and draws the hit in the same frame through the overlay; a tap on a hit removes it; a touch drag along the row paints Normal on empty steps when the first was empty and removes hits when it held one, calls `onPaintStart` once, `onPaint` per step reached and `onPaintEnd` once; other rows never change; two fingers on two steps both act; two paints under way together call `onPaintStart` once and `onPaintEnd` once, when the last painting pointer lifts, and a tap by another pointer during a paint is reported through `onPaint` (FR-038: one undo step); every step is at least 44 × 44 dp; each step has a semantics node with its tag `pads.step.<sound>.<n>` and no pointer input of its own)
- [ ] T049 [P] [US1] `UI_UITEST/pads/PadsMarksTest.kt` (`ScriptedTransportTelemetry`, `mainClock.autoAdvance = false`: the sounding step outlined at scripted positions; a hit's pulse for 120 ms from its step's start; a sound pad's pulse on its sound's audible hits and on a tap; the overview's mark; nothing marked outside the clip; the field does not recompose between frames, by a counter in the test) and `UI_UITEST/pads/PadsHapticsTest.kt` (a recording `HapticFeedback` through `LocalHapticFeedback`: one `SegmentFrequentTick` for each step a touch changes, none for a mouse, a key or playback)
- [ ] T050 [P] [US1] `UI_UITEST/pads/PadsEmptyStatesTest.kt` (contracts/pads-ui.md §3: the three sentences with their one action each, `NoPattern` naming the track it was asked for, no steps shown, the transport bar in place without Record) and `UI_UITEST/pads/PadsScreenContentTest.kt` (the `Sequencer` state at 360 × 740 dp: the toolbar with the pattern's name, Undo, Redo and the tempo pill, eight sound pads with glyph and name and the selected one marked, the overview, sixteen steps in four rows of four with the first step of every beat numbered, the transport bar without Record; every tag of `PadsTestTags` that this story builds present: the root, the toolbar's four, the eight sound pads, the overview, the steps; the tags of the controls, the sound controls and the bar chips are asserted with what builds them: T075, T098 and T107); extend `app/androidApp/src/androidTest/kotlin/audio/tembra/android/MemoryLeakTest.kt` with "Pads opened and left"

### Implementation for User Story 1

- [ ] T051 [US1] Navigation (contracts/pads-ui.md §1): `UI/navigation/Destination.kt` (`Pads` as the fourth entry with `TembraIcon.GridView`; `hostsTransport` for Timeline and Pads), `UI/navigation/DestinationContent.kt` (the exhaustive `when` gains its `Pads` branch, which shows the design system's `EmptyState` with the destination's name until T058 puts `PadsScreen` there), `UI/navigation/TembraNavDisplay.kt` (the entry), `UI/navigation/ShellViewModel.kt` (`leaveGuarded` asks only towards a destination that does not host the transport and, while `capturing`, towards any destination but Timeline; `go` calls `padsVisible`, the only caller: nothing in the app's lifecycle does; `back` from Pads to the start destination; `openPads()`), `UI/navigation/ShellShortcutTargets.kt` if it lists destinations (T046 green)
- [ ] T052 [US1] The state types of data-model §4.2, one per file in `UI/pads/`: `PadsUiState.kt` (sealed: `NoProject`, `NoDrumTrack`, `NoPattern`, `Sequencer`, each with `transport`), `PadsMode.kt`, `SoundUi.kt`, `KitUi.kt`, `PlacementUi.kt`, `BarSteps.kt` (immutable, 8 × `stepsPerBar` levels), `StepCursor.kt`, `PadsMessage.kt`, `PatternGroupUi.kt`, `BeatUi.kt`, `PadsCallbacks.kt` (every intent of contracts/pads-ui.md as one stable holder), `PadsTestTags.kt` (aliases of `PerfAnchors`); T053 to T057 build on these types
- [ ] T053 [P] [US1] `UI/pads/PadsViewStore.kt` (`@SingleIn(AppScope)`: the open project's `PadsViewState`, loaded when a project opens, saved through `ProjectSession.saveViewState` on change, debounced as zoom is; the pending `PadsRequest` and the pending `timelineSelection: Selection?`, two hand-overs that are never saved and are each taken once) and its binding in `UI/di/AppBindings.kt` (T047's store half green)
- [ ] T054 [US1] `UI/pads/PadsViewModel.kt`: one `StateFlow<PadsUiState>` from the session's state and the store with `stateIn(WhileSubscribed)`; `PatternOnShow.resolve` on open, on a request (a track without a clip: its `NoPattern`) and when the clip on show ceases to exist; `timelineSelection` left in the store after its own add drum track and add pattern; the messages from `ProjectChange` ("Undid a change on Timeline" among them) and the overload notice from `effectsOverloaded`, reported shown through `session.overloadNoticeShown()`; the intents for this story (add drum track, add pattern, tap, paint start, paint, paint end, select sound, undo, redo, message dismissed); the mode and the cursor as its own state; `PerfTrace.section(PADS_OPEN)` around the opening (the first slice); no launch in `init` (T047 green)
- [ ] T055 [P] [US1] `UI/pads/StepFieldGeometry.kt` (a step's rectangle and the step under a position for `columns` and the beat gaps), `UI/pads/StepFieldState.kt` (the tap overlay and the per-pointer paint state, plain holders the draw lambda reads), `UI/pads/StepField.kt` (one `drawBehind` for every step by data-model §6: the ground `surfaceLevel1` or `canvasLevel0` by beat, the `surfaceLevel2Border` outline, the beat's number, a hit as a `winePadActive` fill of a third, two thirds or the whole step with a top mark; the sounding step's `playhead` outline and the pulses read from `TransportTelemetry` through `rememberFrameTick` inside `PerfTrace.section(PADS_STEP_FRAME)`; one transparent box per step with semantics and tag; one `pointerInput` for tap and paint with each pointer followed separately; the two slices of `PADS_STEP_TOGGLE` and `PADS_STEP_PAINT`, the draw slice armed by the handler) and `UI/pads/StepHaptics.kt` (T048, T049 green)
- [ ] T056 [P] [US1] `UI/theme/DrumGlyphs.kt` (`DrumSound.icon`, the eight glyphs of T004), `UI/pads/SoundPad.kt` (`winePad` at rest, `winePadMid` selected, the pulse towards `winePadActive` drawn from time; glyph and name; muted shown as muted; the press selects and triggers at the press; `modifier` first optional parameter, applied to the root), `UI/pads/SoundPadGrid.kt` (eight pads in the kit's order, 4 × 2) and `UI/pads/PatternOverview.kt` (a picture of all eight rows of the bar on show with the selected sound's row and the sounding step marked in the draw phase; `clearAndSetSemantics` with "Overview of bar %d")
- [ ] T057 [P] [US1] `UI/pads/PadsEmptyState.kt` (the design system's `EmptyState` for the three cases), `UI/pads/PatternToolbar.kt` (the pattern's name as a pill, Undo, Redo, `TempoPill`, an overflow button; the picker's list arrives in US6) and `UI/effects/NestedTransport.kt` (a `record: RecordButtonState` parameter so that Pads passes `Hidden`; the nested screens keep their value) with its case in `UI_UITEST/transport/TransportBarTest.kt`
- [ ] T058 [US1] `UI/pads/PadsLayout.kt` (the first cut: the focus form with steps in rows of four; the full rule is T076), `UI/pads/FocusForm.kt` (sound pads, overview, the selected sound's name, the step field), `UI/pads/PadsScreenContent.kt` (plain: `state`, `callbacks`, `telemetry`, `modifier`; an exhaustive `when` over `PadsUiState`; the transport bar at the bottom in every case; `Modifier.traceFirstDraw(PADS_OPEN)` on the step field) and `UI/pads/PadsScreen.kt` (wiring: the ViewModel, `PadsCallbacks` remembered once, `MetronomeSheetHost`, `TempoDialog` from the pill, the snackbar from state, the overload notice included) and the `Pads` branch of `UI/navigation/DestinationContent.kt` (`PadsScreen` in the placeholder's place) (T050 green)
- [ ] T059 [US1] Lanes through `gradle-run`: `./gradlew checkAndroidHost`, `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"`, `app/tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice`; then quickstart §5 by hand on the Pixel 6 Pro and the simulator (the listening steps announced; SC-002's entry needs Fill and is counted in T120); T007 still green; the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T060 [US1] Skill review of Phase 3 by contracts/skills-and-audit.md §B (`compose-state-and-effects` for the three seams, `compose-performance` for `StepField`, `PatternOverview` and `SoundPad`, `compose-component-design` for the components, `kotlin-concurrency-and-flow` for the ViewModel and the store, `compose-ui-testing-patterns` for the five test classes); findings in `EVID/skill-review.md`

**Checkpoint**: a beat can be made on a phone and plays in time with the project on both
platforms; it survives closing the app. The playhead does not wrap yet (US4).

---

## Phase 4: User Story 2 - The beat is a track on my timeline (Priority: P1)

**Goal**: a drum track is a track on Timeline with a pads button where the arm toggle is; its
pattern clips are drawn with a miniature, selected, moved to bar lines and resized by a handle;
"+ Track" offers "Audio track" and "Drum track"; the clip opens the sequencer by a double tap,
Enter or "Edit pattern"; gain, pan, mute, solo, effects and the mixer treat it as any track
(spec US2; FR-007, FR-009 to FR-013, FR-015 to FR-021, FR-024 for the menu, FR-074).

**Independent Test**: quickstart §6 steps 1 to 3 and 6: with the beat of US1, open Timeline,
play from the start, shorten the pattern clip by its handle, move it two bars later, change the
drum track's gain and add an effect, add a second drum track from "+ Track", and return to the
sequencer from the header.

### Tests for User Story 2 (write first, watch them fail)

- [ ] T061 [P] [US2] Additions to `UI_TEST/timeline/TimelineViewModelTest.kt`: `TrackUi.drum` and `patternClips` (`PatternClipUi` with name, start, length, miniature, bars) from the project; `addDrumTrack` sends `AddDrumTrack` at the playhead, selects the new track (`Selection.TrackSelected`), leaves a `PadsRequest.Clip` and calls `openPads`; `openPads(trackId)` leaves `PadsRequest.Track`; `openPattern(clipId)`; `addPattern(trackId)` selects the new clip (`Selection.ClipSelected`); a `Selection` left in `PadsViewStore.timelineSelection` becomes the selection and is taken once; a pattern clip's move is snapped to a bar line whatever Snap says and returns when dropped on an audio track, as an audio clip does on a drum track; the handle's drag is view state (`handleDrag`) snapped by `PatternClipSpan.endFor` and becomes one `SetPatternClipLength` on release, nothing on cancel; `clipLonger` and `clipShorter` to the clip's next and previous bar line (`PatternClipSpan.nextEnd`, `previousEnd`; one bar for a whole-bar clip) within the limits; "Add audio…" with a drum track selected adds a new track; files dropped on a drum lane are treated as dropped on empty space; "A" and arming do nothing on a drum track and Record with a drum track selected adds and arms an audio track; while `capturing` the ways into the sequencer, "Drum track", "Add pattern" and pattern clip edits are unavailable
- [ ] T062 [P] [US2] `UI_UITEST/timeline/TimelinePatternClipTest.kt` (the miniature: a mark per hit in eight rows, a divider at every repetition, the `GridView` glyph before the name; a tap selects; a second tap on the selected clip within the double-tap time and a double click call `onOpenPattern`; the handle at the selected clip's end with a 44 dp touch area and the tag `timeline.patternClip.handle`, its drag calling the handle callbacks and never scrolling the timeline except past an edge; "]" and "[" and Enter with a pattern clip selected; a clip that a signature change left between bar lines: the handle's drag and the two keys go to its own bar lines; a secondary click opens the menu with "Edit pattern", "Split" and "Delete"; the lane's semantics for the clip "Pattern 1, pattern, Drums, bar 1, 8 bars")
- [ ] T063 [P] [US2] Additions to `UI_UITEST/timeline/TrackHeaderTest.kt` (a drum track's header in both forms carries `PadsButton` named "Open drum sequencer" in `ArmButton`'s place and size, 36 dp in a 44 dp target in the 200 dp header and 44 dp in the 56 dp one, and no arm toggle), `UI_UITEST/timeline/TimelineScreenTest.kt` ("+ Track" opens a menu with "Audio track" and "Drum track", as does the empty project's invitation; a drum track's menu holds Track settings, Effects, Drum sequencer, Add pattern, Move up, Move down, Delete track and no "Add audio…"; the toolbar's overflow offers "Edit pattern" while a pattern clip is selected), `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` (a drum track's settings carry the row "Kit: Studio" that opens the sequencer) and `UI_UITEST/mixer/MixerStripTest.kt` (a drum track's strip with the same menu, meters and rack door as any track)

### Implementation for User Story 2

- [ ] T064 [US2] `UI/timeline/PatternClipUi.kt`, `UI/timeline/TrackUi.kt` (`drum`, `patternClips`; `armed` false for a drum track), `UI/timeline/HandleDrag.kt` and `UI/timeline/TimelineViewState.kt` (`handleDrag`), `UI/timeline/TimelineCallbacks.kt` (`onAddDrumTrack`, `onOpenPads`, `onOpenPattern`, `onAddPattern`, the four handle callbacks, `onClipLonger`, `onClipShorter`), `UI/timeline/TimelineTestTags.kt` (the new aliases); T065 to T067 build on these types
- [ ] T065 [P] [US2] `UI/timeline/components/PatternClipPainter.kt` (`DrawScope.drawPatternClip`: the block and name as a clip's, the glyph, the miniature per repetition from `PatternMiniature` with Accent taller and opaque and Soft at 40 %, a divider at every repetition, columns merged where a step is narrower than 3 px, inside `PerfTrace.section(TIMELINE_PATTERN_CLIP_DRAW)`), `UI/timeline/components/TrackLane.kt` (the `Canvas` draws whichever kind the track has; one transparent box per visible pattern clip: tap selects, the second tap opens, long press or mouse drag lifts, secondary click opens the menu) and `UI/timeline/components/OverviewStrip.kt` (blocks for pattern clips)
- [ ] T066 [P] [US2] `UI/timeline/components/PadsButton.kt` (the `GridView` glyph, the track's tint, `size` as `ArmButton` takes it, a tooltip), `UI/timeline/components/TrackHeader.kt` and `TrackHeaderCompact.kt` (the button in the arm toggle's place for a drum track), `UI/timeline/components/TrackMenu.kt` (a drum track's seven entries with the ids `pads` and `addPattern`; reused by `UI/mixer/MixerStrip.kt`) and `UI/tracksettings/TrackSettingsForm.kt` (the kit row)
- [ ] T067 [P] [US2] `UI/timeline/components/AddTrackMenu.kt` (a `TembraMenu` with "Audio track" and "Drum track", tags `timeline.addTrack.audio` and `timeline.addTrack.drum`), `UI/timeline/components/TimelineToolbar.kt` ("+ Track" opens it; the overflow's "Edit pattern" for a selected pattern clip in "Follow tempo"'s place), `UI/timeline/components/EmptyTimeline.kt` (the same two choices) and `UI/timeline/components/ClipMenu.kt` (a pattern clip's entries "Edit pattern", "Split", "Delete"; "Duplicate" joins in US6)
- [ ] T068 [US2] `UI/timeline/components/PatternClipHandle.kt` (44 dp touch area centred on the selected clip's end, drawn 4 dp wide, the drag as callbacks, a hover state), `UI/designsystem/PointerShapes.kt` with `UI_ANDROID/designsystem/PointerShapes.android.kt` and `UI_IOS/designsystem/PointerShapes.ios.kt` (`resizeHorizontal`), the edge scroll that follows the drag in `UI/timeline/LanesBox.kt`, and `UI/timeline/TimelineKeyHandling.kt` (Enter, "]" and "[" for a selected pattern clip; their catalogue entries arrive in US8) (T062 green)
- [ ] T069 [US2] `UI/timeline/TimelineViewModel.kt`: the mapping to `TrackUi` and `PatternClipUi`; `addTrack` split into `addAudioTrack` and `addDrumTrack`; the selection after its own edits (`Selection.TrackSelected` of a new drum track, `Selection.ClipSelected` of a new pattern clip) and `PadsViewStore.timelineSelection` collected and taken once (FR-008, FR-024); `openPads`, `openPattern` and `addPattern` through `PadsViewStore` and `ShellViewModel.openPads()`; the pattern clip's move rule and the return of a clip dropped on a lane of the other kind; the handle's intents; `clipLonger` and `clipShorter` through `PatternClipSpan.nextEnd` and `previousEnd`; FR-012 for "Add audio…" and for drops (`UI/drop/DropOutcome.kt` where the lane's kind is read); FR-013 for "A", arming and Record on a drum track and the disabled entries while `capturing`; `UI/timeline/TimelineScreen.kt` wiring (T061, T063 green)
- [ ] T070 [US2] The scripts that tapped "+ Track" for an audio track (contracts/perf-instrumentation.md § Journeys that tap "+ Track"; FR-007): add the tap on `Anchors.TIMELINE_ADD_TRACK_AUDIO` after `device.tap(Anchors.TIMELINE_ADD_TRACK)` in `PERF/journeys/RecordingJourney.kt` and after the `tapIfPresent` in `PERF/journeys/StressJourney.kt` (only when the button was there); the same with `Anchors.timelineAddTrackAudio` in `IOSPERF/Journeys/RecordingJourney.swift`, `IOSPERF/Journeys/StressJourney.swift`, `IOSPERF/RecordingSoakTests.swift` and both places of `IOSPERF/ScreenshotMatrix.swift`; no step, wait or section of theirs changes otherwise; build the measurement artifacts through `gradle-run` (`./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`) and run the two journeys once on the Pixel 6 Pro (`cd app/perf && uv run tracepulse run --device pixel6 --label 014-add-track-menu --journeys recording,stress --no-publish --no-build --apk … --test-apk …`, quickstart §3 first) and the two XCUITest journeys once on the iPhone 18 Pro simulator; record in `SHOTS/NOTES.md` that each reaches its last step with its required sections
- [ ] T071 [US2] Lanes through `gradle-run` (`checkAndroidHost`, `checkIos` on the iPhone 18 Pro simulator, the device lane on the Pixel 6 Pro); quickstart §6 steps 1 to 3 and 6 on the Pixel 6 Pro and the simulator; a project made here opened on the other platform (SC-009); T007 still green; the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T072 [US2] Skill review of Phase 4 (`compose-performance` for `PatternClipPainter` and `TrackLane`, `compose-component-design` for `PadsButton`, `PatternClipHandle` and `AddTrackMenu`, `kotlin-control-flow` for the kind-dependent branches in `TimelineViewModel`); findings in `EVID/skill-review.md`

**Checkpoint**: the beat is a track of the song: seen, moved, resized and mixed on Timeline, and
one tap away from the sequencer.

---

## Phase 5: User Story 3 - Easy on a phone, complete on a tablet (Priority: P1)

**Goal**: the focus form uses every window it is given (rows of four or eight, growing pads,
the overview giving way first); the grid form appears wherever a bar fits at 44 dp a step
beside the sounds; controls move between the row and the overflow by width; a resize or a
rotation, across the forms too, keeps the pattern, the sound, the bar, the mode and the
playback (spec US3; FR-031 to FR-036, SC-003).

**Independent Test**: quickstart §7: a beat of twelve hits across three sounds on a 360 dp
phone without a wrong step; the phone turned; the same project on the Pixel Tablet sideways and
upright; a desktop window resized across the grid's threshold while the pattern plays.

### Tests for User Story 3 (write first, watch them fail)

- [ ] T073 [P] [US3] `UI_TEST/pads/PadsLayoutTest.kt`: a table over data-model §5: the grid form exactly from 1 012 dp (4/4), 822 (3/4), 840 (6/8), 632 (2/4), 1 202 (5/4), 938 (7/8) and the focus form one dp below each; the sound column 228 dp and the level in the row from 96 dp more; the step's width and its height 44 to 64; focus rows of four when the step area is taller than wide and of eight otherwise, a last row shorter where the bar does not divide (3/4, 7/8, 5/4); the sound pads' arrangement; the order of FR-036 as the height falls (the overview gone, then pads and steps at 44 dp, then scrolling); never a step or a pad under 44 × 44 dp
- [ ] T074 [P] [US3] `UI_UITEST/pads/PadsSizeMatrixTest.kt` (contracts/pads-ui.md §11): `PadsScreenContent` at 320 × 480, 360 × 740, 411 × 891, 740 × 360, 600 × 960, 840 × 600, 890 × 1 000, 1 012 × 700, 1 280 × 800 and 1 366 × 1 024 dp in the six signatures: the form by data-model §5; every step, every sound pad and every other node with a click action (found by the action, not from a list of tags, so that every control a later story adds is held by the same case) at least 44 × 44 dp by its bounds; no two bounds overlapping, nothing outside the root, no horizontal scroll; at 360 × 740 the eight pads, the overview, the sixteen steps and the transport bar displayed together without scrolling (the bar chips join this assertion with a two-bar pattern in T107); the same set at the largest font scale with nothing clipped
- [ ] T075 [P] [US3] `UI_UITEST/pads/PadsGridFormTest.kt` (eight rows in the kit's order, each with its pad, the place for its controls and the bar's steps (M, S and the menu are asserted in T098, with what builds them); the header row numbering the beats; the wider gap and the shading between beats; rows scrolling under the header when eight do not fit; a touch that moves up or down first scrolls and changes nothing; a paint along a row), `UI_UITEST/pads/PadsFormChangeTest.kt` (a width change across the threshold in both directions keeps the pattern on show, the selected sound, the bar on show, the mode and the scripted playback; an edit made just before is kept) and `UI_UITEST/pads/PadsControlsTest.kt` (the row's rule with test slots at 360, 599, 600, 700, 839, 840 and 900 dp: as many as fit in FR-029's order and the rest in the overflow, on each side of both limits; the real controls join it story by story, T087, T098, T107 and T116, and the full set of FR-035 at 360 dp is asserted once the last has, in T116)

### Implementation for User Story 3

- [ ] T076 [US3] `UI/pads/PadsLayout.kt` in full (`from(width, height, grid)`: the grid threshold `228 + stepsPerBar × 44 + (stepsPerBar − beats) × 2 + (beats − 1) × 8 + 32`, the focus form's columns, the sound pads' arrangement, the sizes, the shrink order) and `UI/pads/PadsForm.kt` (the result type) (T073 green)
- [ ] T077 [P] [US3] `UI/pads/GridForm.kt`, `UI/pads/GridHeaderRow.kt`, `UI/pads/SoundRow.kt` (the pad at 96 dp, the place for the sound's controls, the row's steps) and the grid half of `UI/pads/StepField.kt` (`columns` = the bar's steps, eight rows in one draw node, a vertical-first touch not consumed so the rows scroll) (T075's grid half green)
- [ ] T078 [P] [US3] `UI/pads/FocusForm.kt` and `UI/pads/SoundPadGrid.kt`: rows of eight and the pads beside the steps where the window is wider than tall; pads, steps and overview growing with the room; the overview not composed when the height is short; the scroll above the transport bar as the last resort
- [ ] T079 [P] [US3] `UI/pads/PatternControls.kt` (the controls row that takes as many controls as fit in FR-029's order, the rest in the overflow; under 600 dp exactly the set of FR-035; a slot list that US4 to US7 fill) and `UI/pads/PadsOverflowMenu.kt` (entries, and a small sheet for entries that hold a value) (T075's controls half green)
- [ ] T080 [US3] `UI/pads/PadsScreenContent.kt`: one `BoxWithConstraints` around the area between the controls and the chips; the form through `AnimatedContent` keyed by the target its lambda receives, with `contentKey` so that new hits do not animate; `PADS_FORM_CHANGE` from the layout's change to the new form's first complete draw (`UI/perf/TraceWindowRelayout.kt`'s pattern); the system bars' insets; nothing under them (T074, T075 green)
- [ ] T081 [US3] Lanes through `gradle-run` on the Pixel 6 Pro (`19021FDEE001AH`), the Pixel Tablet (`3621105H803UFX`), the iPhone 18 Pro, iPad Pro 13-inch and iPad Pro 11-inch (M5) simulators and `Tembra_Desktop_API37` (`emulator-5582`); quickstart §7 by hand, the focus form on a tablet held upright seen on the Pixel Tablet (800 dp) and the 11-inch iPad (834 dp) and the grid on the 13-inch iPad both ways, with the Fold emulator's inner screen named as showing the focus form (research R17); the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T082 [US3] Skill review of Phase 5 (`compose-component-design` for the two forms as two layouts of the same parts, `compose-animations` for the form change, `compose-performance` for the grid's draw node); findings in `EVID/skill-review.md`

**Checkpoint**: every window from 320 dp to a tablet shows a form in which every pad and step
can be hit; nothing is lost in a resize.

---

## Phase 6: User Story 4 - Build the beat against the song (Priority: P2)

**Goal**: with Loop on, playback on Pads repeats the repetition of the pattern the playhead is
in, cut by the clip: the hits on the frame, the other tracks the same on every pass apart from
two 5 ms fades, tails ringing on, the click kept to the bars, the readout following; Play from
outside the clip starts at its start; another pattern takes over at a span's end; a change of
the pattern on show, of its length or of its clip never costs a passage and takes effect one
repetition later when it comes in a span's last 200 ms; Loop off, Timeline or a locked screen
change nothing audible (spec US4; FR-053 to FR-057, FR-030's tempo pill, SC-005).

**Independent Test**: quickstart §8 on the Pixel 6 Pro and the iPhone 18 Pro simulator: a
project with audio tracks and a pattern clip at bar 9; the playhead inside it, open Pads, play
and edit hits while it repeats; change the pattern's length and the tempo from the pill; Loop
off and on; go to Timeline and back while it plays.

### Tests for User Story 4 (write first, watch them fail)

- [ ] T083 [P] [US4] `ETEST/repeat_span_test.cpp` (renderer rule 13: `k = floor((p − origin) / period)` and the span `[max(clip_start, origin + k × period), min(clip_end, origin + (k + 1) × period))` for the first, a middle and a cut last repetition, with an offset, in 4/4, 3/4 and 7/8; no span outside the clip; no span while a count-in or a take runs; `sizeof(tembra_repeat_rule) == 32` with four doubles `clip_start_beats`, `clip_end_beats`, `period_beats`, `offset_beats`; `tembra_transport_set_repeat`: `TEMBRA_ERR_ARGUMENT` for `clip_end_beats ≤ clip_start_beats`, `period_beats < 1`, an `offset_beats` outside `[0, period_beats)` and a value that is not finite; NULL clears the rule and a pending one; `TEMBRA_ERR_STATE` outside the transport state and while a take or a count-in runs) and `CORE_TEST/drums/RepeatSpanTest.kt` (the same span cases for the UI's marks)
- [ ] T084 [P] [US4] `ETEST/repeat_wrap_test.cpp` (rule 14; contracts/drum-sounds-and-timing.md §6: over 500 passes the first hit of a pass begins exactly one span after the first hit of the pass before, 0 frames; the other tracks' audio is sample for sample the same on every pass outside the 240 frames before `E` and after `S`, against the unwrapped render; a crash and a reverb's tail ring across the wrap; the click is re-anchored and keeps to the bars; a hit at `S` sounds on every pass and a hit at or after `E` never; `passes` counts; a table published on every pass (a pattern edit) leaves every pass exact and `inexact_passages` at 0; block sizes 96, 256 and 1024 and a span shorter than a block; with the allocation hook on the wrap allocates nothing; T007 unchanged without a rule)
- [ ] T085 [P] [US4] `ETEST/repeat_heads_test.cpp` (rules 15 to 17: a rule is armed only once heads for its span's `S` are handed over, and `repeat_armed` says so; a span that ends before that does not wrap; `min(kFifoFrames, E − S)` frames a source, at the clip's speed for a tempo-following clip; a span no longer than a head plays from heads alone; after a wrap each source is parked with a request for the frame after its head; an entry is taken only when the source's serial, its frame at `S` and its speed are the callback's own, and the entry of a handle that was closed and opened again is not taken; a seek and a new tempo taken 1 ms before `E`: the wrap is made, the first hit of the pass is at its frame, the sources they moved park as after a seek, and `inexact_passages` stays; an arrangement that moves one clip inside the grace parks that clip alone and is not counted; a source without an entry at a wrap more than `kRepeatGraceFrames` (9 600) after any of the three is counted once; a rule set while stopped is armed by `tembra_transport_play`; Loop off, on and a cleared rule leave a linear stream with no gap; a replacing rule (rule 16): with the same span start it is the rule in the next block, with another start once its heads are there, without a jump and with `passes` going on, and the armed rule wraps sample for sample meanwhile (100 replacements at random distances from `E`, the builder held back by the test in some: `inexact_passages` 0 and no source parked at any wrap); a rule set with `at_span_end` takes over at the first span end at which heads for its `clip_start_beats` are there, the clock at that frame, `passes` from 0; a second pending rule replaces the first and a cleared rule drops both; `TransportRecord`'s last wrap and `tembra_transport_read`'s audible position in the span's last and first milliseconds; a head is immutable once handed over, the armed rule's heads stay while a rule is pending, and a head is retired two blocks after the callback lets go)
- [ ] T086 [P] [US4] `UI_TEST/session/ProjectSessionRepeatTest.kt` (contracts/document-and-session.md §4.3 on `FakeAudioEngine`: `setRepeat(clipId)` derives the rule from the clip and the grid and records `setRepeat(8.0..24.0 period 4.0 offset 0.0)`; it is sent again when an edit, an undo or a signature change alters the clip's start, length, offset or period, and `setRepeat(null)` when the clip ceases to exist; a change of the pattern on show while a span sounds is sent with `atSpanEnd = true` and every other re-send without it; `play()` with a rule and the playhead outside the clip seeks to the clip's start first, inside it plays from where it is; `padsVisible(false)` clears the rule, and `flushSave()`, the call the app's lifecycle makes on `ON_STOP`, leaves it alone (FR-057: a locked screen or a backgrounded app changes nothing); no rule while a count-in or a take runs), additions to `ENG_TEST/FakeAudioEngineDrumsTest.kt` (the two `setRepeat` records, `lastRepeat`) and to `ENG_DEVTEST/NativeAudioEngineDrumsTest.kt` and `ENG_IOSTEST/NativeAudioEngineDrumsTest.kt` (the real engine: a rule over a one-bar span at 240 BPM, play 3 s, `readDrums` shows `repeatArmed` and at least two `passes`; the time from `setRepeat` to `repeatArmed` is logged; a second rule for the same clip with another period, set 50 ms before a span's end in each of ten passes, leaves `inexactPassages` at 0)
- [ ] T087 [P] [US4] Additions to `UI_TEST/pads/PadsViewModelTest.kt` (Loop is on by default and saved with the view state; while Pads is on show and Loop is on the session holds `setRepeat(patternOnShow)`, otherwise `null`; a new pattern on show sends the new clip; opening Pads while playing calls no seek; nothing but leaving Pads, Loop off and a pattern that is gone clears the rule; the tempo pill's change reaches `SetTempo`), to `UI_UITEST/pads/PadsMarksTest.kt` (the sounding step, the pad pulses and the overview's mark across a scripted wrap in both forms), to `UI_UITEST/timeline/PlayheadOverlayTest.kt` (the playhead across a scripted wrap) and to `UI_UITEST/pads/PadsControlsTest.kt` (the Loop toggle with the `Repeat` glyph, the name "Loop", its on and off state and the tag `pads.loop`)

### Implementation for User Story 4

- [ ] T088 [US4] `ENGINE/include/tembra_engine.h` (`tembra_repeat_rule`, `tembra_transport_set_repeat(const tembra_repeat_rule* rule, uint32_t at_span_end)` under revision 12), `TR/repeat_rule.h` (the rule as the callback reads it, through a triple buffer), `TR/repeat_span.h` (the span of rule 13 as a pure function of a rule, a tempo map and a position) and `TR/transport_abi.cpp` (the function with its argument and state checks) (T083's engine half green)
- [ ] T089 [US4] The wrap in `TR/transport_renderer.h` and `TR/transport_renderer.cpp` (`renderPlaying` cuts the block at `E` while armed; the clock set to `S` in `TR/transport_clock.h`; the click re-anchored to the beat of `S` in the same block; `passes` incremented; the rest of the block rendered from `S`; clip audio faded over the 240 frames before `E` and after `S`, before the rack; drum voices and racks untouched; no span during a count-in or a take) with the rule's absence leaving every path as it is (T084 and T007 green)
- [ ] T090 [US4] `TR/repeat_heads.h` and `TR/repeat_heads.cpp` (one object per span start holding, by source handle, an entry for every source `planPrime` needs within `kFifoFrames` of `S`: the source's serial, its frame at `S`, its speed and the frames), `TL/disk_streamer.h` and `TL/disk_streamer.cpp` (the build on the streamer thread through a decoder of its own, never holding `commands_` while decoding; built again when the span's start, the tempo or the arrangement changes, for the armed rule and for a pending one; the hand-over; the armed rule's heads kept until a pending rule has taken over; the park requests after a wrap; the retirement), `TL/clip_source.h` and `TL/clip_source.cpp` (the serial, given at construction from a counter that never repeats; the read from a head at the wrap), and in `TR/transport_renderer.cpp` the arming on `tembra_transport_play`, the match of an entry by serial, frame and speed, the replacing rule of rule 16 in both its forms, `kRepeatGraceFrames` counted from the block that took a seek, a new tempo or a new arrangement, and `inexact_passages` for every other wrap at which a needed source has no entry; add `src/transport/repeat_heads.cpp`'s callback-side reader to `TEMBRA_RT_SOURCES` in `ETEST/CMakeLists.txt` if it is a translation unit of its own
- [ ] T091 [US4] `TR/transport_record.h` (the last wrap: `from`, `to`, the frames rendered since) and the audible position through the wrap in `tembra_transport_read` (`TR/transport_abi.cpp`); `repeat_armed`, `passes` and the span's beats in `tembra_drums_read` (`DR/drums_abi.cpp`); the section "The repeat" in `ENGINE/README.md` (T085 green)
- [ ] T092 [US4] `ENG/RepeatRule.kt` (`clipStartBeats`, `clipEndBeats`, `periodBeats`, `offsetBeats`), `ENG/TimelineAudio.kt` (`fun setRepeat(rule: RepeatRule?, atSpanEnd: Boolean = false)`), `ENG/FakeAudioEngine.kt` (the records, `lastRepeat`), `app/engine/android/src/main/cpp/tembra_jni.cpp` (`nativeSetRepeat(double, double, double, double, boolean, boolean)`, the last flag: clear), `ENG_ANDROID/NativeAudioEngine.android.kt` and `ENG_IOS/NativeAudioEngine.ios.kt` (T086's engine half green on the host; the device and simulator halves in T095)
- [ ] T093 [US4] `CORE/drums/RepeatSpan.kt` (the span for the UI, T083's Kotlin half green) and `UI/session/ProjectSession.kt` (`setRepeat(clipId: ClipId?)` holding the clip on repeat; the rule derived with period `bars × beatsPerBar` and offset `offsetBars × beatsPerBar`; sent again after every edit, undo, redo and signature change that alters it; `null` when the clip is gone; `atSpanEnd = true` for another pattern on show alone and every other re-send without it, the session never waiting for the engine or reading the clock for either; `play()`'s seek to the clip's start from outside; `padsVisible(false)` clears) (T086 green)
- [ ] T094 [US4] `UI/pads/PatternControls.kt` (the Loop `TembraToggle` with `TembraIcon.Repeat` in the controls row at every width), `UI/pads/PadsViewModel.kt` (`loop` in the state and the store; `session.setRepeat` when Pads comes on show, when Loop or the pattern on show changes and when Pads leaves) and the marks in `UI/pads/StepField.kt` and `UI/pads/PatternOverview.kt` reading the audible position of the telemetry, which already carries the wrap (T087 green)
- [ ] T095 [US4] Lanes through `gradle-run`: `./gradlew engineHostTest`, `./gradlew checkAndroidHost`, `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"`, `app/tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice`; quickstart §8 by hand on the Pixel 6 Pro and the simulator (listening announced); the arm times logged by T086's real-engine tests written to `EVID/head-build.md` as the first figures against FR-057's 200 ms; quickstart §8 steps 7 and 8 among those by hand; the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T096 [US4] Skill review of Phase 6 (`kotlin-api-design` for `RepeatRule` and `setRepeat`, `kotlin-concurrency-and-flow` for the session's rule, `compose-performance` for the marks across a wrap) and the streamer-thread and callback rows of contracts/skills-and-audit.md §C read against `repeat_heads` and the wrap; findings in `EVID/skill-review.md`

**Checkpoint**: the beat is built against the song: the repeat is gapless, exact and leaves
nothing behind when it is off.

---

## Phase 7: User Story 5 - Choose the kit and shape the feel (Priority: P2)

**Goal**: four kits chosen on Pads and heard from the next hits; the Level mode and the level
menu give every hit Soft, Normal or Accent; swing from 0 to 100 % moves every second step
later; each sound has a level, mute and solo; the closed hat stops the open one (spec US5;
FR-026, FR-039, FR-040, FR-044 to FR-050).

**Independent Test**: quickstart §9 on the Pixel 6 Pro and the iPhone 18 Pro simulator: with a
beat playing, choose each kit, make the snare on beat 4 an accent and two hats soft, turn the
snare down 6 dB, mute the hats, solo the kick, set swing to 50 %, and hear each change within
the next pass.

### Tests for User Story 5 (write first, watch them fail)

- [ ] T097 [P] [US5] Additions to `UI_TEST/pads/PadsViewModelTest.kt`: `chooseKit` sends `SetKit` and the state's `kit` follows; a project whose kit is unknown shows "Unknown kit: <name>" and plays the first kit; the mode switches between Steps and Level and is not in the history, and it is Steps whenever the sequencer opens: after Level and a visit to Timeline, and after another project opens (FR-039); in Level a tap on a hit sends `SetHit` with the next level in the order Normal → Accent → Soft → Normal and, while stopped, auditions at that level; a tap on an empty step does nothing; the level menu's four entries (`Soft`, `Normal`, `Accent`, remove); `setSwing` sends coalescing `SetSwing`s and one `closeEditGroup()` at the gesture's end, a double tap sends 0; `setSoundGain` likewise per sound, a double tap sends 0 dB, the range a track gain's; `toggleMute` and `toggleSolo` send `SetSoundMuted` and `SetSoundSoloed`; a muted sound's pad still triggers; the undo messages "Undid: kit", "Undid: swing", "Undid: Snare level" and their "Redid" forms from `DrumSettingChanged`
- [ ] T098 [P] [US5] Additions to `UI_UITEST/pads/StepFieldGestureTest.kt` (Level mode by contracts/pads-ui.md §6.2: a tap on a hit steps its level and draws it in the same frame, a tap on an empty step and a drag change nothing; a long press on a hit and a secondary click open the level menu at the step in both modes; the three levels drawn as a third, two thirds and the whole step), to `UI_UITEST/pads/PadsMarksTest.kt` (with swing 100 the sounding mark follows the sound while the steps' drawing does not move) and to `UI_UITEST/pads/PadsControlsTest.kt` (the kit pill and its menu of four with `pads.kit` and `padsKitEntry(kit)`, an unknown kit's name disabled above them; the two-segment mode switch; the Swing stepper's readout "Swing N %", its drag, wheel, arrow keys and double tap; Swing in the overflow's sheet under 600 dp); `UI_UITEST/pads/PadsSoundsTest.kt` (a grid row's M, S, compact `Fader` and menu; in the focus form the selected sound's M, S and level beside its name; "Level…" in the menu where the row has no room; several pads pressed together each call the trigger at the press; a muted pad drawn muted)

### Implementation for User Story 5

- [ ] T099 [P] [US5] `UI/pads/KitPicker.kt` (a pill with the kit's name that opens a `TembraMenu` of the four kits, the current one checked, an unknown kit's name shown disabled above them)
- [ ] T100 [P] [US5] `UI/pads/ModeSwitch.kt` (two segments "Steps" and "Level"), `UI/pads/LevelMenu.kt` (Soft, Normal, Accent, Remove, anchored at a step) and the Level column of contracts/pads-ui.md §6.2 in `UI/pads/StepField.kt` (the mode as a parameter; the long press and the secondary click in both modes)
- [ ] T101 [P] [US5] `UI/pads/SwingStepper.kt` (the readout "Swing N %", 0 to 100 in whole numbers, a drag, the wheel, the arrow keys, a double tap to 0; `onSwing` during the gesture and `onSwingDone` at its end)
- [ ] T102 [P] [US5] `UI/pads/SoundControls.kt` (M and S as `TembraToggle`s like a track header's, the design system's `Fader` in its compact form with a track gain's scale and readout, a double tap to 0 dB, `onGain` and `onGainDone`), `UI/pads/SoundMenu.kt` (the entry "Level…" and its small sheet; Fill and Clear join in US7), their place in `UI/pads/SoundRow.kt` and in `UI/pads/FocusForm.kt`
- [ ] T103 [US5] `UI/pads/PadsViewModel.kt` (the intents of T097 and the messages), `UI/pads/PatternControls.kt` (the kit picker and the mode switch in the row at every width, Swing in the row from where it fits and in the overflow's sheet otherwise), `UI/pads/PadsOverflowMenu.kt` and `UI/pads/PadsScreenContent.kt` (the level menu's host) (T097, T098 green)
- [ ] T104 [US5] Lanes through `gradle-run` (`checkAndroidHost`, `checkIos` on the iPhone 18 Pro simulator, the device lane on the Pixel 6 Pro); quickstart §9 by hand, listening announced; the four kits played to the owner for the Studio kit's verdict (research R9 names the fallback) with the answer in `SHOTS/NOTES.md`
- [ ] T105 [US5] Skill review of Phase 7 (`compose-component-design` for `KitPicker`, `SwingStepper`, `SoundControls` and `LevelMenu`: slots and callbacks rather than flags, `modifier` on the root; `compose-state-and-effects` for the menu and sheet state); findings in `EVID/skill-review.md`

**Checkpoint**: the beat has a sound and a feel of its own, all of it stored with the track.

---

## Phase 8: User Story 6 - Longer patterns and variations (Priority: P2)

**Goal**: a pattern of one, two or four bars shown one bar at a time with bar chips and Follow;
a pattern clip duplicated and split so that a variation can be edited without changing the
original; every pattern of the project reachable from the pattern picker; a signature change
hides and returns steps without losing a hit (spec US6; FR-014, FR-019, FR-022 to FR-024,
FR-027 to FR-030, FR-034).

**Independent Test**: quickstart §10: lengthen a one-bar beat to two bars, change the second
bar, play both; duplicate the clip on Timeline, edit the copy on Pads and hear the original
unchanged; split a clip; change the signature to 3/4 and back.

### Tests for User Story 6 (write first, watch them fail)

- [ ] T106 [P] [US6] Additions to `UI_TEST/pads/PadsViewModelTest.kt` (`setPatternLength` sends one `SetPatternLength`; `bars` and the bar on show, which falls back to the last bar when the pattern gets shorter; `showBar`; Follow in the state and the store; the picker's pill with the name of the pattern on show, and with its track's name before it when the project has more than one drum track (FR-030); the picker's groups by drum track in time order with labels "Pattern 2 · bars 9–16"; `showPattern(clipId)`; `addPattern` sends `AddPatternClip` at the playhead on the track of the pattern on show and shows the new clip; `duplicatePattern` sends `DuplicatePatternClip`, shows the copy and leaves `ClipSelected` of it in the store's `timelineSelection` (FR-023); the placement "On Timeline: bars 9–16" with "−" and "+" sending `SetPatternClipLength` by `PatternClipSpan.previousEnd` and `nextEnd`, each disabled at its limit; after a signature change the hidden hits are not in `BarSteps` and return with the signature; an undo that changes a bar that is not on show turns the bar, one that changes a pattern that is not on show gives "Undid a change to Pattern 2" with "Show") and to `UI_TEST/timeline/TimelineViewModelTest.kt` (`duplicateClip` for a selected pattern clip, which selects the copy; the scissors enabled for a selected pattern clip only with the playhead inside it and one of the clip's bar lines inside, sending `SplitClip` at the playhead; the rejection texts for `PatternClipTooShort`, `NoBarLineInside` and `PatternClipLimitReached`)
- [ ] T107 [P] [US6] `UI_UITEST/pads/PadsBarsTest.kt` (`BarChips` absent for one bar and "1", "2" or "1" to "4" otherwise, above the transport bar in both forms; the chip on show selected; the sounding bar's chip marked from the scripted telemetry without recomposition; a chip's tap turns the bar; with Follow on the bar on show turns with the sound once a bar and never while a pointer is down on the steps; steps numbered within the bar; at 360 × 740 dp with a two-bar pattern the chips, the eight pads, the overview, the sixteen steps and the transport bar displayed together without scrolling, FR-035), `UI_UITEST/pads/PatternPickerTest.kt` (the pill opens a menu with the groups, the entries, then "Add pattern" and "Duplicate", tagged `pads.toolbar.picker`, `padsPickerEntry(n)`, `pads.picker.addPattern` and `pads.picker.duplicate`) and additions to `UI_UITEST/pads/PadsControlsTest.kt` (the "Pattern length" menu with "1 bar", "2 bars", "4 bars"; the placement with its two buttons named "Shorter by one bar" and "Longer by one bar"; Follow; each in the overflow under 600 dp) and to `UI_UITEST/timeline/TimelinePatternClipTest.kt` ("Duplicate" in the clip's context menu and in the toolbar's overflow; the scissors on a selected pattern clip)

### Implementation for User Story 6

- [ ] T108 [P] [US6] `UI/pads/BarChips.kt` (one chip per bar, 44 dp targets, the selected state, the sounding bar's mark drawn from `TransportTelemetry` in the draw phase)
- [ ] T109 [P] [US6] `UI/pads/PatternPicker.kt` (the pill and its `TembraMenu` from `PatternGroupUi`) taking the name pill's place in `UI/pads/PatternToolbar.kt`
- [ ] T110 [P] [US6] `UI/pads/PatternLengthMenu.kt` (three entries, the current one checked) and `UI/pads/PlacementControl.kt` (the readout with "−" and "+")
- [ ] T111 [US6] `UI/pads/PadsViewModel.kt` (the intents of T106; the bar on show and Follow), `UI/pads/FollowBar.kt` (an effect that reads the sounding bar once a frame and calls `onShowBar` only when it changes, never while a pointer is down on the field), `UI/pads/PatternControls.kt` and `UI/pads/PadsOverflowMenu.kt` (pattern length, placement and Follow in FR-029's order), `UI/pads/PadsScreenContent.kt` (the bar's change as an `AnimatedContent` page keyed by the bar its lambda receives; the chips' place) (T106's Pads half and T107's Pads half green)
- [ ] T112 [US6] Timeline: `UI/timeline/components/ClipMenu.kt` and `UI/timeline/components/TimelineToolbar.kt` ("Duplicate" for a pattern clip), `UI/timeline/TimelineViewModel.kt` (`duplicateClip`, which selects the copy; the scissors' rule and `SplitClip` for a pattern clip; the three rejection messages) and `UI/timeline/TimelineCallbacks.kt` (`onDuplicateClip`) (T106, T107 green)
- [ ] T113 [US6] Lanes through `gradle-run` (`checkAndroidHost`, `checkIos` on the iPhone 18 Pro simulator, the device lane on the Pixel 6 Pro); quickstart §10 by hand on both
- [ ] T114 [US6] Skill review of Phase 8 (`compose-animations` for the bar's page change, `compose-state-and-effects` for `FollowBar` as the one state the playhead writes, `compose-performance` for `BarChips`); findings in `EVID/skill-review.md`

**Checkpoint**: verse and fill: patterns of several bars and independent copies along the
timeline.

---

## Phase 9: User Story 7 - Start from a beat, and the quick tools (Priority: P3)

**Goal**: "Beats" fills the pattern on show from a short list for the project's signature;
"Fill" and "Clear" act on one sound, "Clear pattern" on all, each one undo step (spec US7;
FR-058 to FR-060).

**Independent Test**: quickstart §11: a new drum track, a beat chosen from Beats and played,
one sound filled every second step and another cleared, the pattern cleared and the clearing
undone.

### Tests for User Story 7 (write first, watch them fail)

- [ ] T115 [P] [US7] `CORE_TEST/drums/BeatPresetsTest.kt` (contracts/document-and-session.md §2.6: the thirteen names; each beat has one or two bars, no step at or beyond its signature's count and at least one hit; `forSignature` returns at least eight for 4/4 and at least one for 3/4, 6/8, 2/4, 5/4 and 7/8 and nothing for any other; `asPattern()` gives the rows as hits with their levels)
- [ ] T116 [P] [US7] Additions to `UI_TEST/pads/PadsViewModelTest.kt` (`beats` for the project's signature; `chooseBeat` sends one `SetPattern` that replaces hits and length and is heard through the next `setDrums`, and one undo restores both; `fill(sound, n)` sends `SetPattern` with `PatternFill.every`; `clearSound` with `PatternFill.clear`; `clearPattern` sends `SetPattern` with `cleared()` at once and shows "Pattern cleared" with "Undo") and `UI_UITEST/pads/PadsToolsTest.kt` (the Beats menu with `pads.beats` and `padsBeat(n)`; a sound's menu with "Fill" → "Every step", "Every 2nd step", "Every 4th step" and "Clear"; the "Clear pattern" button and its snackbar; Beats and Clear pattern in the overflow under 600 dp) and, the last controls being in, additions to `UI_UITEST/pads/PadsControlsTest.kt` (the real controls in the row and in the overflow at 360, 599, 600, 839, 840 and 900 dp; at 360 dp exactly the set of FR-035 in the row)

### Implementation for User Story 7

- [ ] T117 [P] [US7] `CORE/drums/Beat.kt` (`name`, `signature`, `bars`, `rows` as step strings in the pattern's wire alphabet; `asPattern()`) and `CORE/drums/BeatPresets.kt` (4/4: Rock, Pop, Hip-Hop, House, Funk, Reggaeton, Drum and Bass, Ballad; 3/4: Waltz; 6/8: Slow Six; 2/4: March; 5/4: Five; 7/8: Seven; `forSignature`) (T115 green)
- [ ] T118 [P] [US7] `UI/pads/BeatsMenu.kt` (a menu from `BeatUi`), the entries "Fill" with its three choices and "Clear" in `UI/pads/SoundMenu.kt`, and `UI/pads/ClearPatternButton.kt`
- [ ] T119 [US7] `UI/pads/PadsViewModel.kt` (the intents of T116 and the message), `UI/pads/PatternControls.kt` and `UI/pads/PadsOverflowMenu.kt` (Beats and Clear pattern in FR-029's order), `UI/pads/PadsScreen.kt` (the snackbar's "Undo" calling `undo`) (T116 green)
- [ ] T120 [US7] Lanes through `gradle-run` (`checkAndroidHost`, `checkIos` on the iPhone 18 Pro simulator, the device lane on the Pixel 6 Pro); quickstart §11 by hand, each of the thirteen beats played once (listening announced); SC-002's entry (kick on beats 1 and 3, snare on 2 and 4, closed hat on every second step, from the empty pattern) counted and timed once on the Pixel 6 Pro at 360 dp: at most 12 touches and 20 seconds, the ten entries by one tester staying the owner's check (T166); the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T121 [US7] Skill review of Phase 9 (`kotlin-api-design` for `Beat` and `BeatPresets`, `compose-component-design` for the menus); findings in `EVID/skill-review.md`

**Checkpoint**: a beat in two taps, and the repetitive entries done by a menu.

---

## Phase 10: User Story 8 - Pointer, keyboard, screen reader, every window (Priority: P3)

**Goal**: everything on Pads and every pattern clip action is reachable with a mouse alone and
with a keyboard alone; the step field is one Tab stop with its own keys; the primary modifier
with 1 to 6 selects the six destinations; a screen reader announces every step, pad and clip
and stays silent about the playhead; reduce motion removes the pulses and the animated changes
(spec US8; FR-040, FR-065 to FR-069, SC-010).

**Independent Test**: quickstart §12: on `Tembra_Desktop_API34` (no touchscreen) make a
twelve-hit beat with the mouse only and again with the keyboard only; with TalkBack on the
Pixel 6 Pro add a hit and change its level; with reduce motion on, play a beat.

### Tests for User Story 8 (write first, watch them fail)

- [ ] T122 [P] [US8] `UI_UITEST/pads/PadsKeyboardTest.kt` (contracts/pads-ui.md §8: the Tab order toolbar, controls, sounds, the step field as one stop, bar chips, transport bar; in the field Left and Right move the cursor one step and stop at the bar's ends, Up and Down change the sound in both forms, Home and End, Enter toggles, "1", "2", "3" set Soft, Normal, Accent and add the hit to an empty step, Delete and Backspace remove it, Page Up and Page Down turn the bar; each key is consumed and no other is; the cursor's step carries the focus ring; focus stays in the field across a change of form and of bar; at the root "L" switches Loop and "M" and "O" mute and solo the selected sound; Space, undo and redo arrive through `NestedTimelineShortcuts`; with the tempo dialog's text field focused no key but Escape acts)
- [ ] T123 [P] [US8] `UI_UITEST/pads/PadsSemanticsTest.kt` (contracts/pads-ui.md §9: a step is a switch "Kick, step 5 of 16, on, Accent" and, in a pattern longer than one bar, "Kick, bar 2, step 5 of 16, off", with the custom actions "Soft", "Normal", "Accent", "Remove"; a pad is a button with name, selected, muted, soloed and "plays the sound"; a sound's level is an adjustable value with the gain's readout; chips, mode, Loop and Follow carry their state; the kit and the swing announce their value; the overview is one image "Overview of bar 1" without children; nothing changes in the semantics tree as the scripted playhead moves) and additions to `UI_UITEST/timeline/TimelinePatternClipTest.kt` (a pattern clip's actions "Edit pattern", "Duplicate", "Longer by one bar", "Shorter by one bar", "Delete"; the primary modifier with D duplicates the selected pattern clip)
- [ ] T124 [P] [US8] `UI_UITEST/pads/PadsReduceMotionTest.kt` (with `TembraTheme.motion.reduceMotion`: the sounding step is still outlined, no hit or pad pulse is drawn, the bar and the form change without an animation) and `UI_UITEST/pads/PadsPointerTest.kt` (a mouse: a click toggles; a press and a move paints at once, without the touch slop; a secondary click opens the level menu; the wheel scrolls the grid's rows; every icon-only control and M, S, Loop and Follow show a hover state and a `TembraTooltip`; no haptic tick)
- [ ] T125 [P] [US8] Additions to `UI_TEST/shortcuts/ShortcutCatalogueTest.kt` (the scope `Pads` with its title "Pads"; `OpenPads` on the primary modifier with 4, `OpenProjects` on 5, `OpenProfile` on 6; the Pads keys of contracts/pads-ui.md §8; Timeline's Enter "Edit pattern", "]" "Longer by one bar", "[" "Shorter by one bar" and the primary modifier with D "Duplicate"; no chord used twice in a scope), to `UI_UITEST/navigation/ShellPadsTest.kt` (the primary modifier with 1 to 6 selects the six destinations) and to `app/iosApp/TembraDesktopTests/KeyboardTests.swift` (the iPad's menu command for Pads and its chord)

### Implementation for User Story 8

- [ ] T126 [US8] `UI/pads/StepField.kt` (the field as one focusable whose `onKeyEvent` handles and consumes exactly the keys of contracts/pads-ui.md §8; the cursor from `StepCursor` drawn with the design system's focus ring; a `FocusRequester` that keeps focus across a change of form and of bar), `UI/pads/PadsKeyHandling.kt` (`Modifier.padsKeyHandling`, a `KeyInputModifierNode` at the screen's root for "L", "M", "O", silent while `LocalTextInputFocus` reports a text field), `UI/pads/PadsViewModel.kt` (the cursor's intents) and `UI/pads/PadsScreenContent.kt` (the Tab order by focus groups; `NestedTimelineShortcuts` for Space, undo and redo) (T122 green)
- [ ] T127 [P] [US8] `UI/shortcuts/ShortcutScope.kt` (`Pads`), `UI/shortcuts/ShortcutAction.kt` (`OpenPads` and the Pads keys), `UI/shortcuts/PadsShortcuts.kt`, `UI/shortcuts/ShortcutCatalogue.kt`, `UI/shortcuts/ShortcutDispatcher.kt`, `UI/shortcuts/ShortcutCopy.kt` (`scopeTitle`), `UI/shortcuts/ShortcutTargets.kt`, `UI/shortcuts/ShellShortcuts.kt` (4, 5, 6), `UI/shortcuts/TimelineShortcuts.kt` and `UI/timeline/TimelineKeyHandling.kt` (Enter, "]" and "[", which T068 handles there, move behind the catalogue's dispatch, and the primary modifier with D joins them), `UI_ANDROID/shortcuts/SystemShortcutList.kt`, `UI_IOS/shortcuts/IosShortcutBridge.kt` and `app/iosApp/iosApp/ShortcutCommands.swift` (T125 green)
- [ ] T128 [US8] Semantics by contracts/pads-ui.md §9: the step boxes in `UI/pads/StepField.kt` (role, state description, the four custom actions), `UI/pads/SoundPad.kt`, `UI/pads/SoundControls.kt`, `UI/pads/BarChips.kt`, `UI/pads/KitPicker.kt`, `UI/pads/SwingStepper.kt`, `UI/pads/ModeSwitch.kt`, and the pattern clip's five actions in `UI/timeline/components/TrackLane.kt` (T123 green)
- [ ] T129 [US8] Reduce motion and the pointer: `UI/pads/StepField.kt` (no pulse under `TembraTheme.motion.reduceMotion`; a mouse paints at once), `UI/pads/SoundPad.kt` and `UI/pads/BarChips.kt` (no pulse), `UI/pads/PadsScreenContent.kt` (the bar's and the form's change as a snap), hover states and `TembraTooltip`s on every icon-only control of `UI/pads/PatternToolbar.kt`, `UI/pads/PatternControls.kt`, `UI/pads/SoundControls.kt` and `UI/pads/PlacementControl.kt` (T124 green)
- [ ] T130 [US8] Lanes through `gradle-run`: `checkAndroidHost`; `app/tools/gradlew-device.sh emulator-5580 checkAndroidDevice` on `Tembra_Desktop_API34` (no touchscreen) and, after it is closed, `emulator-5582` on `Tembra_Desktop_API37`; `checkIos` on the iPad Pro 13-inch simulator; the `TembraDesktopTests` scheme on the iPad simulator; quickstart §12 by hand, with TalkBack on the Pixel 6 Pro; VoiceOver on the iPhone 14 with the owner, named in `SHOTS/NOTES.md` if it was not done
- [ ] T131 [US8] Skill review of Phase 10 (`compose-focus-navigation` for the field's one stop, the cursor and the key handling, `compose-ui-testing-patterns` for the four test classes, `kotlin-control-flow` for the shortcut `when`s); findings in `EVID/skill-review.md`

**Checkpoint**: Pads is complete without a touchscreen and with a screen reader.

---

## Phase 11: User Story 9 - Stays in time and stays smooth (Priority: P3)

**Goal**: the feature measures itself: the three "to the first block" intervals, the pattern
render's cost, the three audio counters, a `pads` journey and a `pads-load` phase on both
platforms, registered in the pipeline; a tool that measures recorded hits against the click
(spec US9 and the spec's performance declaration; the bounds of FR-041 and FR-045; SC-004 to
SC-008, SC-012; the constitution's rule that every feature instruments itself).

**Independent Test**: quickstart §13: the load project (`--es tembra.pads.load 1`, on iOS
`--tembra-pads-load=1`) played for two minutes on the Pixel 6 Pro while rows are painted, with
no audible break and a health file that shows zero underruns, late hits and inexact passages;
one `pads` round on a reference device with every required section present.

### Tests for User Story 9 (write first, watch them fail)

- [ ] T132 [P] [US9] `ETEST/drum_timing_test.cpp` (contracts/perf-instrumentation.md "Engine timing": blocks of 256 frames of one drum track with every step of a four-bar pattern filled at 240 BPM and swing 100, inside a `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_PATTERN_RENDER)` written in the test around the render call, the section's one emitter: the renderer itself never traces; prints the mean and the largest duration; fails when the mean exceeds 5 % of the block's period; the same with four such tracks, printed)
- [ ] T133 [P] [US9] `TOOLS/tests/test_measure_drum_timing.py` (synthetic files written by the test: the onsets found; the recorder's clock fitted as a straight line with the slope in parts per million; hits found and expected, missing and extra; the largest residual in milliseconds; the first pass against the last; `--swing`; `--with-click` separating a kick below 200 Hz from a click above 1.5 kHz; `--tone 440` finding a 12 ms dip and passing a clean file; `--compare` of two `--json` results within and beyond 1 ms; `--taps` with 100 synthetic tap and onset pairs; exit status 0 and 1)
- [ ] T134 [P] [US9] `UI_TEST/session/DrumsAckWatcherTest.kt` (a recording trace sink and `FakeAudioEngine`'s scripted `drumsSnapshot`: one interval each for `engine.padToSound`, `engine.editToSound` and `pads.kitChange`, opened at the call and closed when `triggersServed` or `tableVersion` acknowledges it; with `PerfBuild.PERF_ENABLED` false no interval and no call to `readDrums` from the watcher) and `UI_TEST/projects/PadsLoadProjectTest.kt` (the project `padsLoad`: feature 013's load project with four drum tracks appended, one four-bar pattern each with every step filled, built through `ProjectEditor.apply`, accepted by `ProjectValidator`)
- [ ] T135 [P] [US9] In `app/perf/tests/`: `test_catalogue.py` (the journey `pads` in `JOURNEYS_MEASURED`, `JOURNEY_PHASES["pads"] == ("pads-load",)`, `AUDIO_JOURNEYS`, the family `pads` in `SECTION_FAMILIES`, the three audio keys), `test_config.py`, `test_orchestrate_android.py`, `test_orchestrate_ios.py`, `test_collect_android.py` and `test_collect_ios.py` (the class, phase and section maps; the required sections of both phases and `pads.formChange` as expected; a `pads` round fixture for each platform under `app/perf/tests/fixtures/`)

### Implementation for User Story 9

- [ ] T136 [P] [US9] `TOOLS/measure-drum-timing.py` (standard library; the three forms of contracts/drum-sounds-and-timing.md §7 with `--bpm`, `--signature`, `--steps`, `--bars`, `--swing`, `--passes`, `--with-click`, `--tone`, `--within`, `--json`, `--compare`, `--taps`) (T133 green)
- [ ] T137 [US9] The pattern render's cost, without a trace call on the callback: no scope is written in `TR/transport_renderer.cpp` or in `DR` (Principle I and contracts/skills-and-audit.md §C: the real-time sources never trace, and `trace_poison` holds it for `DR/drum_scheduler.cpp`, `DR/drum_voices.cpp` and the renderer); `engine.patternRender` is emitted by `ETEST/drum_timing_test.cpp` alone. Run T132's test, bring the scheduler's and the voices' cost under its bound in `DR/drum_scheduler.cpp` and `DR/drum_voices.cpp` if it is over, and record the two figures, one track and four, in `EVID/pattern-render.md` (T132 green)
- [ ] T138 [US9] `UI/session/DrumsAckWatcher.kt` (measurement builds only: a 1 ms poll of `readDrums` on a host dispatcher while an interval is open; `PerfTrace.animation` intervals for `ENGINE_PAD_TO_SOUND`, `ENGINE_EDIT_TO_SOUND` and `PADS_KIT_CHANGE`), its use in `UI/session/DrumsEngineSync.kt` and `UI/session/ProjectSession.kt` behind `PerfBuild.PERF_ENABLED`, and a check that each of the ten sections of data-model §8 has its emitter (`PADS_OPEN` T054 and T058, `PADS_STEP_TOGGLE`, `PADS_STEP_PAINT` and `PADS_STEP_FRAME` T055, `PADS_FORM_CHANGE` T080, `TIMELINE_PATTERN_CLIP_DRAW` T065, `ENGINE_PATTERN_RENDER` T132's test, the three here) (T134's watcher half green)
- [ ] T139 [P] [US9] `UI/projects/PadsLoadProject.kt`, `UI/projects/PadsLoadProjectRequest.kt`, `UI/projects/PadsLoadProjectSeeder.kt` (debug and measurement builds), the binding in `UI/di/AppBindings.kt`, the extra `tembra.pads.load` in `ANDROID/MainActivity.kt` and the argument `--tembra-pads-load=1` in `app/iosApp/iosApp/ContentView.swift` and `UI_IOS/MainViewController.kt` (T134's project half green)
- [ ] T140 [P] [US9] `PERF/journeys/PadsJourney.kt` (the fourteen steps of contracts/perf-instrumentation.md "Journey `pads`", a second run with one change across the forms and back where the device offers the grid form, and `runLoad`), `PERF/PadsJourneyBenchmark.kt` (two `@Test`s) and `PERF/PerfMetrics.kt` (`sectionsOf("pads")`)
- [ ] T141 [P] [US9] `IOSPERF/Journeys/PadsJourney.swift` (the fourteen steps; on an iPad, where the grid form shows, the second run that ends with one rotation across the forms and back for `pads.formChange`; the load phase), `IOSPERF/PadsPerfTests.swift` (`testPads`, `testPadsLoad`), `IOSPERF/Metrics.swift` (`sections(of:)`, `engineSections(of:)`) and the new files in `app/iosApp/iosApp.xcodeproj/project.pbxproj`
- [ ] T142 [US9] The pipeline's registration points (`app/perf/README.md` § Adding a journey): `app/tracepulse.yml` and `PIPE/config.py` (`journeys` gains `pads`), `PIPE/catalogue.py`, `PIPE/orchestrate_android.py` and `PIPE/orchestrate_ios.py` (`BENCHMARK_CLASS_OF`, `PHASE_METHOD_OF`, `JOURNEY_TEST_CLASSES`), `PIPE/collect_android.py`, `PIPE/collect_ios.py`, `PIPE/traces_android.py`, `PIPE/report.py`, `PIPE/overview.py`, `PIPE/schema/round-record.schema.json` and `PIPE/schema/comparison.schema.json`; `cd app/perf && uv run pytest` green; the `timeline`, `mixer` and `effects` journeys unchanged, `recording` and `stress` changed by T070's one tap alone (T135 green)
- [ ] T143 [US9] Lanes through `gradle-run` (`engineHostTest`, `checkAndroidHost`, `checkIos` on the iPhone 18 Pro simulator, `python3 -m unittest discover -s app/tools/tests`); quickstart §13 steps 2 and 3 by hand on the Pixel 6 Pro (two minutes of the load project; the health file's three zeros) and on the Redmi Note 5 (`e9446ac2`), where the overload notice may appear, on Pads and once, and the app stays usable; one `pads` journey run on the Pixel 6 Pro from the measurement build, built through `gradle-run` (`./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`) and handed to the pipeline (`cd app/perf && uv run tracepulse run --device pixel6 --label 014-pads-check --journeys pads --no-publish --no-build --apk … --test-apk …`), to see every required section in the trace; the result, every target run and anything skipped in `SHOTS/NOTES.md`
- [ ] T144 [US9] Skill review of Phase 11 (`kotlin-concurrency-and-flow` for `DrumsAckWatcher`: its scope, its cancellation and its absence outside measurement builds); findings in `EVID/skill-review.md`

**Checkpoint**: the feature can be measured on both platforms and holds its load.

---

## Phase 12: Polish & Cross-Cutting Concerns

**Purpose**: the profile, the captures, every target, the measurements, the audit, the
documents that follow, the design sync and the sessions (quickstart §14 to §18).

- [ ] T145 [P] `PERF/BaselineProfileGenerator.kt` (`journeys()` gains the `pads` journey), `PERF/ProfileComparisonBenchmark.kt` (one `@Test` for Pads) and the lines for `audio/tembra/ui/pads/PadsScreenContentKt`, `audio/tembra/ui/pads/StepFieldKt`, `audio/tembra/ui/pads/PadsViewModel`, `audio/tembra/ui/session/DrumsEngineSync` and `audio/tembra/core/drums/Pattern` in `app/androidApp/baseline-profile-coverage.txt` (`BaselineProfileCoverageTest` fails until T147)
- [ ] T146 [P] The fourteen screenshot states of FR-072 by contracts/pads-ui.md §11 (`padsEmpty`, `padsFocus`, `padsFocusLandscape`, `padsFocusLevel`, `padsGrid`, `padsFocusTablet`, `padsTwoBars`, `padsKitPicker`, `padsBeats`, `padsThreeFour`, `padsSevenEight`, `timelineDrumCompact`, `timelineDrumExpanded`, `padsLargestFont`) in `PERF/ScreenshotMatrix.kt` (`-e tembra.screenshots pads`) and `IOSPERF/ScreenshotMatrix.swift` (`TEMBRA_STATES`); `padsFocusTablet` is a tablet held upright that is narrower than the grid form needs: the Pixel Tablet and the iPad Pro 11-inch (M5) simulator, not the 13-inch iPad, which shows the grid both ways (FR-031, FR-072)
- [ ] T147 Regenerate the baseline profile on the Pixel 6 Pro with the perf data's volume mounted: `cd app/perf && uv run tracepulse profile generate --device pixel6`, then `uv run tracepulse profile compare --device pixel6` and `uv run tracepulse profile verify --device pixel6`; commit `app/androidApp/src/main/generated/baselineProfiles/` and the coverage file; reinstall the app afterwards (generate uninstalls it); `profile generate` starts the Gradle wrapper itself and has no `--no-build`, so it is the one Gradle run of this feature that does not pass through `gradle-run` (quickstart §4): read its Gradle output for warnings by hand and note the run in `SHOTS/NOTES.md`
- [ ] T148 [P] Every lane on the Pixel 6 Pro (`19021FDEE001AH`) after quickstart §3: `app/tools/gradlew-device.sh 19021FDEE001AH checkAndroidDevice` with `--warning-mode all`, including `MemoryLeakTest`; failing test names verbatim in `SHOTS/NOTES.md`
- [ ] T149 [P] The same on the Pixel 7 Pro (`33241FDH3000NZ`)
- [ ] T150 [P] The same on the Pixel Tablet (`3621105H803UFX`), sideways and upright, with a Demo copy for anything a test deletes
- [ ] T151 [P] The same on the OPPO CPH2239 (`O7PBYLZP4HMBW8S4`), dimmed by hand, with what ColorOS refuses named
- [ ] T152 [P] The same on the Redmi Note 5 (`e9446ac2`), with the overload notice's behaviour noted
- [ ] T153 [P] The same on the Pixel 9 Pro Fold emulator (`emulator-5554`), inner and outer screen, with audio
- [ ] T154 [P] The same on `Tembra_Desktop_API37` (`emulator-5582`, after `adb -s emulator-5582 shell am switch-user 10`) and then on `Tembra_Desktop_API34` (`emulator-5580`), one at a time
- [ ] T155 [P] `./gradlew checkIos -Ptembra.iosSimulator=…` on the iPhone 18 Pro, the iPad Pro 13-inch (M5) and the iPhone Duo simulators, and the `TembraDesktopTests` scheme on the iPad simulator
- [ ] T156 Release builds on every attached target: `./gradlew :androidApp:assembleRelease` through `gradle-run`, then `app/tools/release-android.sh --no-build`; `app/tools/release-ios.sh` (xcodebuild, whose build phase runs Gradle for the framework itself); quickstart §5 to §12 once on a release build per form factor, judging smoothness there only; SC-010's journey on the device without a touchscreen; any target of quickstart §2 that was skipped named with its reason in `SHOTS/NOTES.md`
- [ ] T157 Captures of T146's states into `SHOTS/` on the Pixel 6 Pro, the Pixel Tablet (a Demo copy; upright for `padsFocusTablet`), the iPhone 18 Pro, the iPad Pro 13-inch and, for `padsFocusTablet`, the iPad Pro 11-inch (M5) simulators with the demo-mode status bar, notification icons painted out; each capture held against its design reference (`design/stitch/DESIGN.md`, `theme.json` and the two concept screens) with the differences listed in `SHOTS/NOTES.md` for the pull request; the README's images into `docs/screenshots`
- [ ] T158 Timing (SC-004; quickstart §14, announced as a sounding step): a ten-minute recording of the output on the Pixel 6 Pro and on the iPhone 14 of a kick on every beat with the click on, `app/tools/measure-drum-timing.py rec.wav --bpm 120 --signature 4/4 --steps "x...x...x...x..." --with-click --within 1.0 --json` on each, `--compare` of the two, and the swing run with `--swing 50`; results and the recordings' checksums in `EVID/timing.md`
- [ ] T159 The repeat (SC-005; quickstart §14): 500 passes with a 440 Hz tone clip on an audio track and a reverb on another, `--tone 440 --passes 500`, on both reference devices; `audio.inexactPassages` 0 in the health file; the heads' build time with Loop switched on and with the pattern's length changed at scripted distances from a span's end, with plain and tempo-following clips, completing `EVID/head-build.md` against FR-057's 200 ms; quickstart §8 steps 7 and 8 recorded once on each device (no dip of the tone at a change of the pattern's length; at a tempo change and a moved playhead just before a span's end the kicks stay on the grid); results in `EVID/repeat.md`
- [ ] T160 A pad's latency and the load (SC-006, SC-008; quickstart §14): `engine.padToSound` from a round plus the health file's output latency, and once per reference device 100 taps recorded by a second phone's microphone at the screen through `--taps`; two minutes of the load project per reference device; results in `EVID/latency-and-load.md`; the kits' load (FR-049): its logged duration on both reference devices from a cold start with the demo project and Pads opened, within 1 second, and a pad tapped the moment Pads first shows, in `EVID/kit-load.md`
- [ ] T161 The download and what a project without drums pays (SC-011, SC-012): the release APK and the iOS archive before and after (the kits add at most 3 MB), and startup and memory of the demo project against the last session on `main`; results in `EVID/size-and-startup.md`
- [ ] T162 The thread audit by contracts/skills-and-audit.md §C: each of its six rows read against the code with file and line for the pass condition, written to `EVID/thread-audit.md`; `ETEST/drum_alloc_test.cpp` and `trace_poison` green
- [ ] T163 The final review over the whole diff (`git diff --name-only main...HEAD -- app/`) by contracts/skills-and-audit.md §B, completing `EVID/skill-review.md`; the compose compiler report (`./gradlew :shared:ui:assembleRelease -PcomposeReports=true` through `gradle-run`, copied from `app/shared/ui/build/compose_compiler/` to `EVID/compose-report/`), read as the evidence for `compose-performance`: every composable this feature adds that is restartable but not skippable, and every unstable parameter of one, fixed or explained there (the constitution's quality gate); zero warnings with CI's flags (`-Ptembra.warningsAsErrors=true --warning-mode fail` for `checkAndroidHost` and the release build); `python3 tools/make-effect-fixtures.py --check` and `uv run --with numpy --with soundfile tools/make-drum-kits.py --check` from `app/`; no new dependency in `app/gradle/libs.versions.toml` and no licence outside the constitution's list, the bundled sounds recorded in `app/THIRD_PARTY_LICENSES.md` (FR-073); nothing of FR-075's exclusions built (no live entry of taps into a pattern, no step size but the sixteenth, no pattern beyond four bars, no loop region or loop control on Timeline)
- [ ] T164 [P] Documents: `app/README.md` (the module map and the "where does X go" table for `core.drums`, `ui.pads` and `src/drums`; the kit tool, the glyph tool, the timing tool, the launch argument, the `pads` screenshot states), `app/engine/README.md` (the sections T034 and T091 wrote, revision 12, "Drums" and "The repeat", read once more against the final code), `app/perf/README.md` (the `pads` journey and its phase), `CLAUDE.md` (the commands for the kits, the glyphs, the timing tool and the load project), the repository's `README.md` (the feature and its images)
- [ ] T165 [P] The amendments the spec lists, made in place with a dated note that points to this feature's requirement: `specs/002-adaptive-navigation-shell/spec.md` (FR-002), `specs/009-timeline-arranger/spec.md` (FR-004, FR-008a, FR-019, FR-026, FR-027, FR-035, FR-044, FR-049, FR-057, FR-064) and `specs/009-timeline-arranger/contracts/project-document.md` (the version rule: written at 2 only with a drum track), `specs/010-timeline-recording/spec.md` (FR-001, FR-008, FR-018), `specs/011-large-screens-desktop/spec.md` (FR-017, FR-022, FR-026)
- [ ] T166 With the owner, each answer recorded in `SHOTS/NOTES.md` and carried into the documents it changes: the look of the hits in the active pad colour on a build (the colour itself was decided on 2026-12-08, FR-070), the figures of `EVID/head-build.md` and `EVID/kit-load.md` against FR-057's 200 ms and FR-049's second, the overload notice's sentence for a project with drums, the Studio kit's quality, the eight drum glyphs, the look of Pads in both forms on a release build (the rule on visual changes), the checks only a person can make (quickstart §5, §8 and §9 by ear; VoiceOver on the iPhone 14), SC-001 (at least three people who have never seen the screen each make a beat of four hits and hear it repeat within 60 seconds, told nothing) and SC-002 (on a 360 dp phone the named beat in at most 12 touches and 20 seconds, nine of ten entries without a wrong step)
- [ ] T167 With the owner's OK, the Stitch sync of quickstart §18: the phone focus form, the tablet grid form and Timeline with a pattern clip uploaded as new screens, the two concept screens hidden, `design/stitch` re-pulled by its README's steps, and the note on the hit's colour in `design/stitch/DESIGN.md` (decided 2026-12-08, FR-070)
- [ ] T168 Before the pull request, with the perf data's volume mounted and quickstart §3 applied: one round per reference device on artifacts built through `gradle-run` (`cd app/perf && uv run tracepulse run --device pixel6 --label 014-drum-sequencer --no-build --apk … --test-apk …`, then `--device iphone14` with `--no-build --xctestrun …`), `uv run tracepulse sync`, `uv run tracepulse report`; when the owner asks for it, the branch pushed and the pull request opened with the lanes' results, `EVID/` and the round's report, and, as the constitution's gates ask, with the principle named behind each non-obvious decision (the counts of Principle V, the wrap and its heads under Principle I, the two forms) and T157's screenshots beside the design reference
- [ ] T169 After the merge: the labelled sessions on artifacts built through `gradle-run` from the merged `main` (`uv run tracepulse run --device pixel6 --label 014-drum-sequencer --rounds 5 --no-build --apk … --test-apk …`, the same for `iphone14` with `--xctestrun …`, and by serial for the Pixel 7 Pro and the Pixel Tablet, whose session includes the grid-form run and `pads.formChange`; started one after another; the OPPO and the Redmi, which the pipeline cannot measure, named as skipped), `uv run tracepulse sync && uv run tracepulse report --open`; the gates of contracts/perf-instrumentation.md "Labelled sessions after the merge" checked one by one in `EVID/perf-session.md`; a regression beyond a gate opens a follow-up before the feature is called done

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: starts at once. T001 first; T002 before T003 (the anchors' test reads
  the catalogue's count); T004 to T006 beside them; T007 before any engine change.
- **Foundational (Phase 2)**: needs Setup. Blocks every story. Inside it: the tests T008 to
  T022 first; then the model (T023 → T024 → T025 → T026, T027 → T028, T029), the engine (T030
  → T031, T032, T033 → T034), the seam (T035 → T036, T037), the session (T038, T039, T040),
  the kits (T041 → T042), the gates (T043, T044) and the review (T045).
- **US1 (Phase 3)**: needs Foundational. The MVP. T051 gives `Pads` a placeholder that T058
  replaces; T052's types before T053 to T057.
- **US2 (Phase 4)**: needs US1 (the screen Timeline opens, `PadsViewStore`'s request,
  `ShellViewModel.openPads()`). T064's types before T065 to T067. T070, the one tap added to
  the scripts of earlier features, follows T067 and T069 (the menu is behind the button) and
  is the last change before the story's lanes.
- **US3 (Phase 5)**: needs US1 (the focus form's parts). Independent of US2.
- **US4 (Phase 6)**: the engine half (T083 to T085, T088 to T091) needs only Foundational and
  can start beside US1; the Loop switch (T094) needs US1 and US3's controls row (T079).
- **US5, US6, US7 (Phases 7 to 9)**: each needs US1 and US3's controls row; US6's Timeline
  half (T112) needs US2. Independent of each other and of US4.
- **US8 (Phase 10)**: needs US1 to US3 and whichever of US4 to US7 exist: it adds keys,
  semantics and hover to the controls that are there, and is repeated for a control that
  lands later.
- **US9 (Phase 11)**: the tool and the engine timing (T132, T133, T136, T137) need only
  Foundational; the journey needs US1 to US7 (its fourteen steps use all of them).
- **Polish (Phase 12)**: needs every story that is to ship. T147 needs T140 and T145; T157
  needs T146; T158 to T161 need T156's builds; T168 needs T147 and everything before it;
  T169 needs the merge.

### User Story Dependencies

```text
Setup → Foundational → US1 ─┬→ US2 ─────────────┐
                            ├→ US3 ─┬→ US5 ─────┤
                            │       ├→ US6 ─────┼→ US8 → US9 (journey) → Polish
                            │       ├→ US7 ─────┤
   Foundational → US4 engine ───────┴→ US4 Loop ┘
```

### Within Each User Story

- The tests of a story are written first and seen to fail; a task that ends "(T0nn green)"
  is done when that test passes.
- State types and components before the ViewModel's wiring; the wiring before the lanes.
- Tasks that add to the same file run in the order given: `PadsViewModelTest.kt` and
  `PadsViewModel.kt` across US1, US4 to US8; `StepField.kt` in T055, T077, T094, T100, T126,
  T128, T129; `PatternControls.kt` in T079, T094, T103, T111, T119, T129; `PadsOverflowMenu.kt`
  in T079, T103, T111, T119; `PadsScreenContent.kt` in T058, T080, T103, T111, T126, T129;
  `SoundMenu.kt` in T102, T118; `DestinationContent.kt` in T051, T058; `TimelineViewModel.kt`
  in T028, T069, T112; `TimelineKeyHandling.kt` in T068, T127; `ProjectSession.kt` in T027,
  T039, T093, T138; `transport_renderer.cpp` in T034, T089, T090; and the test files
  `PadsControlsTest.kt` in T075, T087, T098, T107, T116, `PadsMarksTest.kt` in T049, T087,
  T098, `StepFieldGestureTest.kt` in T048, T098, `TimelinePatternClipTest.kt` in T062, T107,
  T123 and `TimelineViewModelTest.kt` in T061, T106.
- Each story ends with its lanes and its skill review before the next priority starts.

### Parallel Opportunities

- Setup: T004 and T005 beside T002, T003 (in that order) and T006.
- Foundational: all fifteen test tasks T008 to T022 together; then three tracks side by side:
  the model (T023 to T029), the engine (T030 to T034) and the kits (T041, T042); T037, T038
  and T040 beside T036 and T039.
- US1: the five test tasks T046 to T050; then T052, and after it T053, T055, T056, T057
  together.
- US2: T061 to T063; then T064, and after it T065 to T067 together.
- US3: T073 to T075; then T077 to T079.
- US4: T083 to T087; the engine tasks beside US1 to US3's UI work.
- US5: T099 to T102. US6: T108 to T110. US7: T117 and T118. US8: T122 to T125, and T127
  beside T126. US9: T132 to T135; then T136, T139, T140 and T141.
- Polish: the eight lane tasks T148 to T155, one sub-agent and one target each; T145, T146,
  T164 and T165 beside them.
- After US3, US5, US6 and US7 can be built by different people, with the shared files above
  merged in the order given.

---

## Parallel Example: User Story 1

```bash
# The tests of User Story 1, written together (each in its own file):
Task: "Additions to ShellViewModelTest.kt and the new ShellPadsTest.kt (T046)"
Task: "PadsViewModelTest.kt and PadsViewStoreTest.kt (T047)"
Task: "StepFieldGestureTest.kt (T048)"
Task: "PadsMarksTest.kt and PadsHapticsTest.kt (T049)"
Task: "PadsEmptyStatesTest.kt, PadsScreenContentTest.kt and the MemoryLeakTest case (T050)"

# After T051 (navigation) and T052 (the state types in UI/pads/), the parts that share no file:
Task: "PadsViewStore.kt and its binding (T053)"
Task: "StepFieldGeometry.kt, StepFieldState.kt, StepField.kt, StepHaptics.kt (T055)"
Task: "DrumGlyphs.kt, SoundPad.kt, SoundPadGrid.kt, PatternOverview.kt (T056)"
Task: "PadsEmptyState.kt, PatternToolbar.kt, NestedTransport.kt (T057)"

# Then, in order: PadsViewModel.kt (T054), the screen (T058), the lanes (T059), the review (T060).
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1: Setup (the names, the glyphs, the build lists, the bit-exactness guard).
2. Phase 2: Foundational, to the two gates T043 and T044. This is the larger half of the
   feature: the document, the edits, the drums in the engine and the kits.
3. Phase 3: User Story 1.
4. **Stop and validate**: quickstart §5 on the Pixel 6 Pro and the iPhone 18 Pro simulator. A
   beat can be made, heard, played with the project and saved. It can be shown to the owner
   here: the look of Pads is theirs to accept before more is built on it (T166's first item
   can be brought forward).

A smaller first cut inside the MVP, if the kits' sources take long: T041 alone gives Vintage
and Electro, enough for every test and for quickstart §5 with one kit; T042 follows.

### Incremental Delivery

1. Setup + Foundational → the engine plays patterns; nothing is visible yet.
2. US1 → a beat on a phone (the MVP).
3. US2 → the beat is a track on Timeline. US3 → every window size. These three are the P1 set
   and the first state worth a release build on every target.
4. US4 → the repeat, the feature's largest risk: its engine half is started early (beside
   US1) so that `repeat_wrap_test` and the head build time are known long before the merge.
5. US5, US6, US7 → sound and feel, longer patterns, the quick tools, in any order.
6. US8 → pointer, keyboard, screen reader. US9 → the measurements.
7. Polish → the profile, every target, the evidence, the documents, the pull request, and the
   labelled sessions after the merge.

Each step leaves the lanes green and T007 unchanged: a project without drums renders as it
did before the feature.

### Parallel Team Strategy

With more than one implementer after Foundational: one takes US1 → US3 (the screen), one the
engine half of US4 and then US9's tool and timing, and sub-agents take the lane runs. After
US3 the three P2/P3 control stories (US5, US6, US7) split by person, each owning its new
component files; the shared files named under "Within Each User Story" are edited in task
order. The main agent keeps the engine, the model, the session, the step field and every
review (see "Delegation" at the top).

---

## Notes

- Tasks marked [P] touch different files and depend on no unfinished task.
- A task's "(T0nn green)" names the test that proves it; a task without one is proved by its
  phase's lanes.
- Every Gradle command goes through `gradle-run`, with `--warning-mode all`; zero warnings is
  a gate.
- No emulator is created; a missing target is named, and the owner is asked to connect the
  device.
- Commits and pushes happen when the owner asks or when a spec-kit hook runs; before any hook,
  `git status` is checked for the two Firebase files and `reference/`.
- The four readings the plan had flagged were settled on 2026-12-08 (spec, Clarifications,
  Session 2026-12-08; constitution v1.6.0 for the first). The look stays the owner's to accept
  on a build: the glyphs (T004), Pads and the hits' colour (T166), the Stitch upload (T167).
- Kotlin tests run on `FakeAudioEngine`; the two bridge test classes in the device and
  simulator source sets are the named exception (see "Tests" at the top).
- `tracepulse profile generate` (T147) is the one Gradle run that cannot pass through
  `gradle-run`; every other build of a measurement or release artifact does, and is handed on
  with `--no-build`.
- Listening steps (quickstart §5, §8, §9, §14) are announced before they start, on a device
  whose music stream the run conditions have silenced only for the lanes.
