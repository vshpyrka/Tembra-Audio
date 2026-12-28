---

description: "Task list for feature 009, Timeline Arranger"
---

# Tasks: Timeline Arranger

**Input**: Design documents from `/specs/009-timeline-arranger/`

**Prerequisites**: plan.md, spec.md (clarified 2026-10-13, FR-001–FR-064, FR-008a), research.md (R1–R19), data-model.md (§1–§8), contracts/ (engine-c-abi-v6.md, project-document.md, project-storage.md, timeline-audio-kotlin.md, project-session.md, timeline-screen.md, projects-library-screen.md, perf-instrumentation.md, design-system-additions.md), quickstart.md.

**Tests**: Required. Constitution III (test-first, non-negotiable) and spec FR-061: every implementation task is preceded by the test that fails without it. Lanes, always with `--warning-mode all` from `app/` and always through the `gradle-run` skill wrapper (Constitution VIII): `./gradlew engineHostTest` (Catch2, host), `./gradlew checkAndroidHost` (JVM), `./gradlew checkIos -Ptembra.iosSimulator="iPhone 17"` (simulator), `./gradlew checkAndroidDevice` or `gradlew-device <serial>` (device), `./gradlew :androidApp:connectedDebugAndroidTest` (app module), `cd app/perf && uv run pytest` (pipeline). Kotlin tests never link the engine; they use `FakeAudioEngine` (extended here), `FakeProjectRepository`, `FakeAudioFilePicker`, `FakeBackgroundPlaybackHost`, `FakeMetronomePreferences`. The real engine is exercised only by the `:shared:engine` device and simulator lanes.

**Skills** (Constitution VIII): before writing or reviewing any Kotlin or Compose task below, route through `using-chrisbanes-skills` and load the owner named by the task's contract: `kotlin-concurrency-and-flow` and `kotlin-api-design` for the session, seams and domain types (contracts/project-session.md, timeline-audio-kotlin.md, project-document.md), `kotlin-control-flow` for the `when`s over edits, events and pick results, `compose-state-and-effects` for every screen wiring, `compose-component-design` for every component (contracts/timeline-screen.md, projects-library-screen.md, design-system-additions.md), `compose-performance` for the draw-phase playhead and lane painting, `compose-focus-navigation` for the keyboard map, `compose-ui-testing-patterns` for every `uiTest` class, `gradle-run` for every Gradle command.

**Organization**: Setup adds the catalogue entries, enables the vendored decoders, the perf names, anchors, tokens, glyphs, fixtures and the demo audio. Foundational builds what every story needs: the document and its pure rules, the engine's transport/timeline/mixer modules behind C ABI revision 6, the Kotlin `TimelineAudio` seam, the repository and import pipeline, the `ProjectSession`, the generic design-system pieces, the navigation changes and DI. Each user story is then an independently testable increment: US1 (play the demo with the playhead) is the MVP; US2 tracks and import; US3 ruler, zoom and grid; US4 clip editing and undo; US5 the metronome at the project tempo; US6 track settings and the effects placeholder; US7 the Projects library and persistence; US8 adaptive, pointer, keyboard and screen-reader proof. Polish carries the benchmark journey, the baseline profile, documentation, licences and the labelled sessions.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: US1–US8 from spec.md
- Every task names its files; paths are repository-relative

## Path Conventions

Gradle root `app/`. `CORE` = `app/shared/core/src/commonMain/kotlin/audio/tembra/core`, `CORE_TEST` = `app/shared/core/src/commonTest/kotlin/audio/tembra/core`; `ENG` = `app/shared/engine/src/commonMain/kotlin/audio/tembra/engine`, `ENG_TEST` = `app/shared/engine/src/commonTest/kotlin/audio/tembra/engine`; `DATA` = `app/shared/data/src/commonMain/kotlin/audio/tembra/data`, `DATA_TEST` = `app/shared/data/src/commonTest/kotlin/audio/tembra/data`; `UI` = `app/shared/ui/src/commonMain/kotlin/audio/tembra/ui`, `UI_TEST` = `app/shared/ui/src/commonTest/kotlin/audio/tembra/ui`, `UI_UITEST` = `app/shared/ui/src/uiTest/kotlin/audio/tembra/ui`; `ENGINE` = `app/engine`; `PERF` = `app/perf-benchmarks/src/main/kotlin/audio/tembra/perf`; `IOSPERF` = `app/iosApp/TembraPerfTests`; `PIPE` = `app/perf/tracepulse`.

---

## Phase 1: Setup (catalogue, decoders, perf names, anchors, tokens, glyphs, fixtures, demo audio)

**Purpose**: the dependency set, the engine build inputs, the fixed name catalogues and the assets every later task depends on (research R16, R18, R19; contracts/perf-instrumentation.md, design-system-additions.md).

- [X] T001 In `app/gradle/libs.versions.toml` add `kotlinx-collections-immutable = "0.4.0"`, the library `kotlinx-collections-immutable = { module = "org.jetbrains.kotlinx:kotlinx-collections-immutable", version.ref = "kotlinx-collections-immutable" }`, and the plugin `kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }`; comment each with "research R19"
- [X] T002 In `app/shared/core/build.gradle.kts` apply `alias(libs.plugins.kotlin.serialization)` and add `api(libs.kotlinx.serialization.json)` and `api(libs.kotlinx.collections.immutable)` to `commonMain.dependencies`; in `app/shared/data/build.gradle.kts` apply the same plugin and add `implementation(libs.kotlinx.serialization.json)`; confirm the convention plugin's "core depends on nothing" guard in `app/build-logic/src/main/kotlin/` is amended to allow these two Kotlin-only libraries, with the rule text updated
- [X] T003 [P] In `ENGINE/src/core/miniaudio_impl.cpp` remove `MA_NO_DECODING`, `MA_NO_WAV`, `MA_NO_FLAC`, `MA_NO_MP3` (keep `MA_NO_DEVICE_IO`, `MA_NO_ENCODING`, `MA_NO_GENERATION`); in `ENGINE/third_party/README.md` note the decoders are compiled in since feature 009; verify `ma_decoder_config` has `seekPointCount` in the vendored `miniaudio.h` and record the result in research R5 (if absent, record the MP3-cache fallback as the decision)
- [X] T004 [P] In `ENGINE/CMakeLists.txt` add `CONFIGURE_DEPENDS` globs for `src/transport/*.cpp`, `src/timeline/*.cpp`, `src/mixer/*.cpp` (empty globs are fine; the real-time files join `TEMBRA_RT_SOURCES` in `ENGINE/tests/CMakeLists.txt` when they are created: T047, T049, T050); in `app/shared/engine/build.gradle.kts` add the three folders to the engine task inputs
- [X] T005 [P] In `app/shared/engine/perf-catalogue.txt` add `TIMELINE_PROJECT_OPEN timeline timeline.projectOpen`, `TIMELINE_WAVEFORM timeline timeline.waveform`, `TIMELINE_PLAYHEAD_FRAME timeline timeline.playheadFrame`, `TIMELINE_CLIP_SPLIT timeline timeline.clipSplit`, `TIMELINE_PROJECT_SAVE timeline timeline.projectSave`, `TIMELINE_LIBRARY_OPEN timeline timeline.libraryOpen`, `TRANSPORT_PLAY transport transport.play`, `TRANSPORT_SEEK transport transport.seek`, `ENGINE_PRIME engine engine.prime`, `AUDIO_AVG_US counter audio.avgUs`, `AUDIO_STARVATION counter audio.starvation`, `AUDIO_CLIPS_ACTIVE counter audio.clipsActive`; add `TRANSPORT` to `ENG/perf/PerfFamily.kt`, the entries to `ENG/perf/PerfSection.kt` and `ENG/perf/PerfCounter.kt`, the `TRANSPORT` keyword to `familyKeyword` in `ENG_TEST/perf/PerfSectionCatalogueTest.kt`; run `./gradlew :shared:engine:generateTraceNames -Ptembra.updateTraceNames=true` and commit `ENGINE/include/tembra_trace_names.h`
- [X] T006 [P] In `UI/perf/PerfAnchors.kt` add the 20 constants of contracts/perf-instrumentation.md (`nav.item.projects`, `screen.projects`, `projects.search`, `projects.card.demo`, `nav.item.timeline`, `screen.timeline`, `timeline.toolbar.addTrack`, `timeline.toolbar.split`, `timeline.toolbar.undo`, `timeline.ruler`, `timeline.lane.0`, `timeline.clip.first`, `timeline.track.menu.0`, `timeline.track.menu.settings`, `timeline.settings.close`, `transport.play`, `transport.skipStart`, `transport.metronome`, `transport.readout`, `dialog.stopAndLeave.confirm`) and to `all`; update the count in `UI_TEST/perf/PerfAnchorsCatalogueTest.kt` to 33; mirror them in `PERF/journeys/Anchors.kt` and `IOSPERF/Anchors.swift` (waveform readiness is the `stateDescription` "ready" on `screen.timeline`, not an anchor)
- [X] T007 [P] Run `app/tools/fetch-material-symbols.sh content_cut undo redo skip_previous skip_next fast_rewind fast_forward grid_on zoom_in zoom_out search sort content_copy library_music expand_more expand_less more_vert audio_file playlist_add mic piano`; add a `TembraIcon` value per glyph in `UI/theme/TembraIcon.kt`; extend `app/shared/ui/src/androidHostTest/kotlin/audio/tembra/ui/theme/IconAssetsTest.kt` with the new files
- [X] T008 [P] In `design/stitch/theme.json` add `dawSemanticColors.trackTints` (six entries: the existing `lavender` and `rose` values plus `dustyRose`, `peach`, `mint`, `violet` sampled from `design/stitch/screens/mixer-timeline/tablet-split-console/screenshot.jpg` lanes 3–6 and rounded to the palette's lightness), `clipCaptionBand`, `playheadChip`, `selectionOutline`, `unavailableClip` with a provenance comment; create `UI_TEST/theme/TimelineTokensTest.kt` asserting `DawColors.trackTints.size == 6` and each token resolves; extend `app/shared/ui/src/androidHostTest/kotlin/audio/tembra/ui/theme/ThemeJsonParityTest.kt` for the new names (red); then add the tokens to `UI/theme/DawColors.kt` and the sizes `laneHeightCompact` 88 dp, `laneHeightExpanded` 96 dp, `rulerHeight` 44 dp, `toolbarHeight` 48 dp, `transportHeightCompact` 64 dp, `transportHeightExpanded` 72 dp, `headerColumnWidth` 200 dp, `cardOverviewHeight` 56 dp to `UI/theme/TembraSpacing.kt` (green); record `TembraShapes.clip = medium` in `UI/theme/TembraShapes.kt`
- [X] T009 [P] Create `specs/009-timeline-arranger/fixtures/make_fixtures.py` (Python, stdlib + `ffmpeg` on PATH for FLAC/MP3) writing to the same folder: `tone-48k-stereo.wav`, `tone-44k1-mono-16.wav`, `tone-8bit-8k.wav`, `tone-float32-192k.wav`, `silence-5s.wav`, `tone-4ch.wav`, `tone.flac`, `tone.mp3`, `long-31min.wav` (generated at test time, not committed; the script writes it to a temp dir on request); commit the small files and a `fixtures/README.md` naming each file's purpose and licence (generated, project-owned)
- [X] T010 [P] Create `app/tools/make-demo-audio.py` synthesising four 16-bar loops at 124 BPM in 4/4 (drums, bass, keys, pad; 30.97 s each, 48 kHz, 16-bit, mono drums/bass, stereo keys/pad) into `app/shared/ui/src/commonMain/composeResources/files/demo/{drums,bass,keys,pad}.wav`; commit the files and the script; note in `app/README.md` that `files/demo/` is regenerated by the script
- [X] T011 [P] In `app/THIRD_PARTY_LICENSES.md` add the `kotlinx-collections-immutable` row (Apache-2.0, 0.4.0) and amend the miniaudio row ("decoders for WAV, FLAC, MP3 and the resampler compiled in since feature 009; public domain / MIT-0")
- [X] T012 Run `./gradlew :shared:core:compileKotlinIosSimulatorArm64 :shared:data:compileKotlinIosSimulatorArm64 engineHostTest --warning-mode all` and confirm the dependency set resolves, the engine still builds with decoders enabled and every existing test stays green

---

## Phase 2: Foundational (document, engine transport, seam, storage, session, generic components, navigation, DI)

**Purpose**: everything more than one story needs, each guarded by a test written first. No stream opens on a host machine: the renderers run against `FakeAudioDevice`; device and simulator lanes cover the real engine and the pickers.

**⚠️ CRITICAL**: no user story work starts until T074, T075 and T076 are green.

### Tests (write first, watch them fail)

- [X] T013 [P] Create `ENGINE/tests/tempo_map_test.cpp`: `framesPerBeat(124, 48000) == 23225.806…`, `beatsToFrame`/`frameToBeats` round-trip within 1e-9 beats, bar and beat-in-bar for 4/4, 6/8 and 7/8, beat unit 8 halves the frames per beat
- [X] T014 [P] Create `ENGINE/tests/transport_clock_test.cpp`: `advance(n)` accumulates; a seek request applies at the next `applyPending()`; playing/stopped flags; position never negative
- [X] T015 [P] Create `ENGINE/tests/spsc_fifo_test.cpp`: power-of-two capacity, `write`/`read` partial counts, `available()`, no overwrite when full (returns 0 written), producer and consumer on two threads for one million frames with no loss
- [X] T016 [P] Create `ENGINE/tests/disk_streamer_test.cpp` with a `FakeDecoder` (in-memory ramp): `prime(position)` fills each source to capacity or EOF; `stream()` refills while the consumer drains; a source whose fifo runs dry increments `starved`; `stop()` joins; seek re-primes from the new frame; sources within 2 s of the position are primed first
- [X] T017 [P] Create `ENGINE/tests/clip_source_test.cpp` on the fixtures from T009 (path from `TEMBRA_FIXTURES_DIR`): WAV 48k stereo, 44.1k mono (output at 48k: frame count within ±2 of `frames × 48000 / 44100`), 8-bit 8k, float32 192k, FLAC and MP3 open with the right `tembra_clip_info`; `seek(frame)` lands within one output frame on WAV and FLAC and within one MP3 frame (1152 samples) on MP3; the 4-channel WAV is reported with `channels == 4`
- [X] T018 [P] Create `ENGINE/tests/track_strip_test.cpp`: a gain step from 1.0 to 0.5 ramps linearly over 10 ms ± one block at 96, 256 and 1024 frames with no sample discontinuity > 0.01; `audible = 0` ramps to silence; mono input duplicates to both channels at unity; stereo passes through
- [X] T019 [P] Create `ENGINE/tests/master_bus_test.cpp`: sum of two strips, master ramp over 10 ms, clamp to ±1.0 on a +6 dB sum, silence in when nothing active
- [X] T020 [P] Create `ENGINE/tests/transport_renderer_test.cpp` driving `render()` at 96/256/1024 frames with `FakeDecoder` sources: a clip at beat 4 at 124 BPM starts at frame 92903 (±0); mid-clip start after a seek into the clip; a clip split at an arbitrary beat renders sample-identical to the whole; two clips overlapping after a tempo change give the later precedence; pause releases over 5 ms; seek while playing resumes within 100 ms of audio; the arrangement swap applies at a block boundary; the anchored metronome (a `MetronomeRenderer` with a 4/4 grid) emits beat 1 on the same frame as the clip start at beat 0 and stays within one frame over ten rendered minutes; the metronome enabled while stopped renders silence (FR-038); enabling it mid-playback produces the first click on the next beat boundary; a track strip's rendered gain matches its target within 0.1 dB after the ramp (SC-006); `TransportRecord` is published every block
- [X] T021 [P] Create `ENGINE/tests/audio_decoder_test.cpp`: `inspect` on every fixture returns format, channels, rate, frames; a text file and a truncated WAV return `ERR_DECODE`
- [X] T022 [P] Create `ENGINE/tests/overview_builder_test.cpp`: the base level has `ceil(frames/256)` buckets with int8 min/max per channel matching a brute-force computation; levels 1024/4096/16384 are the min/max of their children; the header's `completed_base_buckets` is updated at least every 10 s of audio (verify on a 31-minute generated WAV with a hook that reads the header mid-build); a silent file yields all-zero buckets; a 5-minute stereo 48 kHz WAV builds in under 1.5 s on the host (SC-007 budget is 3 s on a phone; the host bound is the early warning)
- [X] T023 [P] Extend `ENGINE/tests/engine_core_state_test.cpp` with `FakeAudioDevice`: `tembra_transport_open` only from IDLE; while TRANSPORT the tuner, tone, sample play, `metronome_start` and `metronome_preview` return `ERR_STATE`; `metronome_set_grid` and `select_sound` succeed in TRANSPORT; `transport_close` from any TRANSPORT substate returns to IDLE and is idempotent; `clip_source_open` works in IDLE and TRANSPORT; a referenced source is not closed
- [X] T024 [P] Extend `ENGINE/tests/engine_info_test.cpp` to expect ABI 6 and version "0.5.0"; extend `ENGINE/tests/trace_poison_test.cpp` so the four new RT files (`clip_source.cpp`, `track_strip.cpp`, `master_bus.cpp`, `transport_renderer.cpp`) are expected in the poison build once T047, T049 and T050 add them to `TEMBRA_RT_SOURCES` (the negative try_compile still fails)
- [X] T025 [P] Create `CORE_TEST/project/ProjectTest.kt`, `TrackTest.kt`, `ClipTest.kt`, `BeatsTest.kt`, `GainDbTest.kt`, `PercentTest.kt`, `MusicalKeyTest.kt`, `InstrumentLabelTest.kt`, `GridSizeTest.kt`, `AudioAssetTest.kt`: the constraints of data-model.md §1 verbatim — project name 1–60 trimmed, description ≤ 120, track name 1–40 with empty reverting to "Track N", `colorIndex` 0–5, `GainDb` −∞…+6.0 with readouts "+0.8dB"/"−2.4dB"/"−∞" and `toLinear()`, `Percent` 0–100, 24 keys with "F#maj"/"Dmin" names, 12 labels, `GridSize.beatsOf(signature)`, `offset + length ≤ frames`, `lengthFrames > 0`, `Track.nextName`
- [X] T026 [P] Create `CORE_TEST/project/TempoMapTest.kt`: beats ↔ seconds ↔ frames at 40, 124, 240 BPM in 4/4, 6/8 and 7/8; `barOf`, `beatInBar`; `Project.lengthBeats`/`lengthSeconds` for none, one and several clips; `audibleTracks` truth table (no solo; one solo; several solos; muted + soloed silent)
- [X] T027 [P] Create `CORE_TEST/project/ProjectEditorTest.kt`: every `ProjectEdit` subtype per data-model.md §1 — add track defaults and naming; rename and label; gain/mute/solo; move up/down at the ends rejected; delete track clears solo; import to track and as new tracks (one edit) placing the clip at the playhead, or at the first free position after it when the playhead lies inside a clip (FR-044); split inside only, > 0.01 s from edges, both halves' offsets and lengths, same name; move stops against neighbours and never before 0; cross-track move needs a free span else `Rejected`; delete clip; tempo and signature changes leave beats unchanged; master volume; project rename/description/key validation; every rejection reason named
- [X] T028 [P] Create `CORE_TEST/project/EditHistoryTest.kt`: push/undo/redo; capacity 50 drops the oldest; a push after undo clears redo; `canUndo`/`canRedo`
- [X] T029 [P] Create `CORE_TEST/project/PlaybackPolicyTest.kt`: every row of contracts/project-session.md's policy table, including "InterruptionEnded never resumes" and "Stopped + Interrupted → Stopped"
- [X] T030 [P] Create `CORE_TEST/project/LibraryQueryTest.kt`: All/Recent (seven days from an injected now), LastEdited desc / Name asc case-insensitive, substring query on name and description case-insensitive, "M of N" and "N projects" texts, empty result
- [X] T031 [P] Create `CORE_TEST/timeline/TimelineViewportTest.kt`, `RulerLabelsTest.kt`, `SnapTest.kt`, `ClipHitTest.kt`, `TimeFormatTest.kt`: beats ↔ x mapping; `zoomAround` keeps the centroid fixed; clamps at fit (whole project and ≥ 32 bars) and closest (one beat ≥ width); FR-014 label rules swept over 40 zoom levels (no two labels in a row overlap, bars every power of two, "bar.beat" then sixteenths, minutes → seconds → tenths → hundredths, ticks one level below); snap for every `GridSize` incl. `Off`; clip hit vs empty vs marker; "00:42.20" and "5.1" formats with hundredths truncated, never rounded (30.9677 s → "00:30.96")
- [X] T032 [P] Create `DATA_TEST/projects/ProjectDocumentCodecTest.kt`: round trip of the demo and a 32-track project; `fixtures/demo-project.json` golden text equality (key order, indentation); unknown keys ignored; `formatVersion: 2` refused with `DocumentTooNew`; `-Infinity` gain; full-precision `startBeats`; the no-path regex guard; `SerialDescriptor` element order equals the contract's field table
- [X] T033 [P] Create `DATA_TEST/projects/ProjectDocumentMigrationsTest.kt` (a registered fake migration 0→1 runs; 1 is a no-op) and `ProjectValidatorTest.kt` (duplicate ids, missing asset entry, `offset + length > frames`, tempo/signature out of range, > 64 tracks, > 1024 clips, names out of length — each named)
- [X] T034 [P] Create `DATA_TEST/projects/OkioProjectRepositoryTest.kt` on `FakeFileSystem`: create → open → save round trip with staging and rename; `library()` rebuilds a missing or stale index and emits after every save; `duplicate` names "<name> copy", "<name> copy 2", new project/track/clip ids, same asset ids, overviews copied; `delete` removes both folders and clears `openProjectId`; `installDemo` idempotent, `restoreDemo` replaces; `sizeOnDevice` excludes the cache; unused assets deleted only through `save(project, retiredAssets)`; `viewState(id)`/`saveViewState(id, ProjectViewState)` round-trip zoom and grid through `view.json` and never touch `project.json`
- [X] T035 [P] Create `DATA_TEST/projects/AudioImporterTest.kt` with a scripted `TimelineAudio.inspect`: WAV/FLAC/MP3 accepted; 4 channels → `TooManyChannels`; 31 min → `TooLong`; undecodable → `Unreadable`; a 600 MB source → `TooLarge` before decoding; the same bytes twice → one asset, two results; multiple pick with a refusal in the middle returns all results in order; the staging file never survives a failure; the overview build is requested once per new asset
- [X] T036 [P] Create `DATA_TEST/projects/WaveformOverviewReaderTest.kt` (parses a generated `.peaks`; partial `completed_base_buckets`; `levelFor(framesPerPixel)` picks 256/1024/4096/16384), `CardOverviewBuilderTest.kt` (48 spans; peak after gain and mute; loudest track's colour; empty project → empty), `AutosaveSchedulerTest.kt` (virtual time: 500 ms debounce, 2 s cap, `flush`, coalescing while a save is in flight), `DemoProjectInstallerTest.kt` (document content: 124 BPM, 4/4, "Dmin", four tracks with labels, five clips, length 30.9677 s shown as "00:30.96")
- [X] T037 [P] Extend `ENG_TEST/FakeAudioEngineTest.kt` for the transport members of contracts/timeline-audio-kotlin.md: every call recorded with its arguments, `audioState` Transport after `openTransport` and Idle after `closeTransport`, scripted `inspectResults`, `failNextPlay`, `transportScript`, the fake `.peaks` writer
- [X] T038 [P] Create `UI_TEST/session/ProjectSessionTest.kt` with `FakeAudioEngine`, `FakeProjectRepository`, `FakeBackgroundPlaybackHost`, `FakeMetronomePreferences`, `StandardTestDispatcher`: `open(id)` calls `openTransport`, `openClipSource` per asset, `setTempo`, `setMaster`, `setArrangement`, `setGrid`, `setOpen` in that order; a missing file lands in `missingAssets`; gain edit → `setTrack` only; a solo change → `setTrack` for every track; tempo edit → `setTempo` then `setArrangement`; undo/redo re-push; import opens sources before the arrangement; retirement closes sources and passes `retiredAssets`; `Interrupted`/`FocusLost`/`OutputRouteLost`/host stop → `pause` then `release`, never a resume; `confirmLeave` true pauses and waits for Stopped, false leaves playing; opening another project pauses first; autosave 500 ms / 2 s with virtual time; an app-background signal (`AppLifecycleObserver.onStop`) flushes the pending save at once (FR-046); messages for refusals and start failure
- [X] T039 [P] Create `UI_TEST/session/ArrangementMapperTest.kt` (truth table → `audible`; `GainDb` → linear; clips ordered per track; 65 tracks → a `SessionMessage`, not a crash) and `UI_TEST/session/MetronomeBridgeTest.kt` (grid from the global settings and the project tempo/signature; sound selection forwarded; `setMetronome` toggles)
- [X] T040 [P] Create `UI_TEST/navigation/ShellViewModelGuardTest.kt`: `select(Tuner)` while the guard reports playing awaits `confirmLeave`; `true` navigates, `false` stays; no prompt when stopped; no prompt between Timeline and `TrackSettingsKey`; `back()` from `TrackSettingsKey` returns to Timeline without a prompt; `back()` from Timeline to Home prompts while playing; `backStack` is `List<NavKey>`
- [X] T041 [P] Create `UI_UITEST/designsystem/TembraMenuTest.kt`, `TembraTooltipTest.kt`, `TembraTextFieldTest.kt`, `TembraDialogTest.kt`, `TembraCardTest.kt`: semantics (roles, labels, `maxLength` enforcement, error text), hover and focus through an injected `MutableInteractionSource`, 44 dp rows, dialog actions, frozen clock
- [X] T042 [P] Create `app/shared/engine/src/androidDeviceTest/kotlin/audio/tembra/engine/NativeAudioEngineTransportTest.kt` and `app/shared/engine/src/iosTest/kotlin/audio/tembra/engine/NativeAudioEngineTransportTest.kt`: `openTransport` → Transport; two generated WAV sources open with the right `AudioInfo`; a two-clip arrangement; `play` → `readTransport` positions advance monotonically; `seek(8.0)` lands within 0.05 beats; `pause` keeps the position; `closeTransport` → Idle; tuner start refused while Transport; `inspect` on the three formats; `buildOverview` writes a header with magic `TPK1`
- [X] T043 [P] Create `app/shared/engine/src/androidDeviceTest/kotlin/audio/tembra/engine/TransportTimingEndToEndTest.kt` (and the iOS twin): over 10 s of real playback `audible_seconds` advances within 2 % of wall time and the health counters report zero `starvation`
- [X] T044 [P] Create `app/shared/ui/src/iosTest/kotlin/audio/tembra/ui/platform/IosAudioFilePickerTest.kt` (injected picker result: `pickOne` returns one `PickedFile` whose opener yields the bytes; `pickMany` preserves order; cancel → `Cancelled`; security-scoped access released after the copy) and `app/androidApp/src/androidTest/kotlin/audio/tembra/android/AudioFilePickerHostTest.kt` (fake launcher: `pickOne` resolves on `onResult(uri)`, `pickMany` on a list, null → `Cancelled`; MIME list passed through); rename `AndroidBackgroundPlaybackHostTest.kt` expectations to `PlaybackForegroundService` with the notification title and subtitle

### Implementation

- [X] T045 [P] Create `ENGINE/src/transport/tempo_map.h` (`tembra::TempoMap`: bpm, beatsPerBar, beatUnit, rate; `framesPerBeat`, `beatsToFrame`, `frameToBeats`, `barOf`, `beatInBar`) and `ENGINE/src/transport/transport_clock.h` (`TransportClock`: `int64_t frame`, `bool playing`, atomic seek request, `advance`, `applyPending`); T013, T014 pass
- [X] T046 [P] Create `ENGINE/src/timeline/spsc_fifo.h` (`SpscFifo<float>`, power-of-two, `write`/`read` partial, `available`, cache-line separated indices, never blocks); T015 passes
- [X] T047 [P] Create `ENGINE/src/timeline/audio_decoder.{h,cpp}` (`AudioDecoder` over `ma_decoder`: `inspect(path, info)`, `open(path, outRate, seekPoints = 1000 for MP3)` wrapped in `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_LOAD_CLIP)`, `read(frames, out)`, `seek(frame)`, `channels`, `frames`; `Decoder` interface for the test fake) and `ENGINE/src/timeline/clip_source.{h,cpp}` (`ClipSource`: decoder, `SpscFifo`, `primedFrom`, `eof`, `starved`, `pop(frames, out)` RT-safe); add `src/timeline/clip_source.cpp` to `TEMBRA_RT_SOURCES` in `ENGINE/tests/CMakeLists.txt`; T017, T021 pass
- [X] T048 Create `ENGINE/src/timeline/disk_streamer.{h,cpp}` (`DiskStreamer`: one `std::thread`, `prime(position, sources, window = 2 s)` synchronous, `stream()` loop refilling free space per active source, 10 ms sleep when all full, `requestReprime`, `stop()` joins; `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_PRIME)` around `prime`); T016 passes (depends on T046, T047)
- [X] T049 [P] Create `ENGINE/src/mixer/gain_ramp.h` (`GainRamp`: target, current, per-block linear step for 10 ms at the rate), `ENGINE/src/mixer/track_strip.{h,cpp}` (`TrackStrip::process(in, channels, out, frames)`), `ENGINE/src/mixer/master_bus.{h,cpp}` (`MasterBus::add`, `finish(out, frames)` with master ramp and ±1 clamp); add `src/mixer/track_strip.cpp` and `src/mixer/master_bus.cpp` to `TEMBRA_RT_SOURCES` in `ENGINE/tests/CMakeLists.txt`; T018, T019 pass
- [X] T050 Create `ENGINE/src/timeline/arrangement_snapshot.h` (POD `ArrangementSnapshot` with `TrackState[64]`, `ClipState[1024]`, counts; `validate(sources)` returning `tembra_error`; `sortClipsByTrackAndStart()`), `ENGINE/src/transport/transport_record.h` (`TransportRecord`), and `ENGINE/src/transport/transport_renderer.{h,cpp}` implementing contracts/engine-c-abi-v6.md "Renderer rules" with `TripleBuffer<ArrangementSnapshot>`, `TripleBuffer<TempoMap>`, `TripleBuffer<TrackStateUpdate>`, atomic play/pause/seek commands, per-clip `TrackStrip` routing into `MasterBus`, the anchored `MetronomeRenderer*` voice summed after the bus, `Seqlock<TransportRecord>`, `blocksRendered()`; add `src/transport/transport_renderer.cpp` to `TEMBRA_RT_SOURCES` in `ENGINE/tests/CMakeLists.txt`; T020 and T024 pass (depends on T045–T049)
- [X] T051 Create `ENGINE/src/timeline/overview_builder.{h,cpp}` (`OverviewBuilder::build(path, outPath)` writing the `.peaks` format with int8 min/max per channel at 256/1024/4096/16384 and a header flush every 10 s of audio; `TEMBRA_TRACE_SCOPE` not used — called from Kotlin's IO thread which traces); T022 passes (depends on T047)
- [X] T052 Extend `ENGINE/src/core/engine_core.{h,cpp}`: `TEMBRA_AUDIO_TRANSPORT` state; `openTransport`/`closeTransport` owning a `TransportRenderer` created in `onOutputOpened` at the stream rate (retired like the metronome renderer), a `DiskStreamer`, a `ClipSource` table under the `commands_` mutex with reference checks; `render()` dispatches to the transport renderer when TRANSPORT; the existing tone/sample/metronome paths unchanged; `setTransportTempo/Arrangement/Track/Master/Metronome`, `transportPlay` (prime then start), `transportPause`, `transportSeekBeats` (re-prime, resume), `readTransport` computing `audible_seconds` with the output latency; `inspect` and `buildOverview` as free functions; extend `ENGINE/src/core/audio_health.{h,cpp}` with `avg_us`, `starvation`, `clips_active`; T023 passes
- [X] T053 Create `ENGINE/src/transport/transport_abi.cpp` and `ENGINE/src/timeline/timeline_abi.cpp` (the `tembra_transport_*`, `tembra_clip_source_*`, `tembra_audio_inspect`, `tembra_audio_overview_build` forwarders with argument checks) and extend `ENGINE/include/tembra_engine.h` to revision 6 exactly as contracts/engine-c-abi-v6.md (states, structs, enums, functions, health fields, revision comment naming `specs/009-timeline-arranger/contracts/engine-c-abi-v6.md`); `ENGINE/src/engine_info.cpp` → 0.5.0 / ABI 6; `ENGINE/src/metronome/metronome_abi.cpp` allows `set_grid`/`select_sound` in TRANSPORT; T024 passes; `./gradlew engineHostTest` green
- [X] T054 Extend `ENGINE/android/src/main/cpp/tembra_jni.cpp` with `nativeTransportOpen/Close/SetTempo/SetArrangement(ByteBuffer)/SetTrack/SetMaster/SetMetronome/Play/Pause/SeekBeats/Read(long[], double[])`, `nativeClipSourceOpen/Close`, `nativeAudioInspect(String, int[], long[])`, `nativeAudioOverviewBuild(String, String)`; the arrangement buffer is read directly as the C struct (`GetDirectBufferAddress`); update `app/shared/engine/src/nativeInterop/cinterop/tembra_engine.def` if it lists headers explicitly
- [X] T055 [P] Create `CORE/project/ProjectId.kt`, `TrackId.kt`, `ClipId.kt`, `AudioAssetId.kt`, `Beats.kt`, `GainDb.kt`, `Percent.kt`, `MusicalKey.kt`, `InstrumentLabel.kt`, `GridSize.kt`, `ZoomLevel.kt`, `AudioFormat.kt`, `AudioAsset.kt`, `Clip.kt`, `Track.kt`, `Project.kt`, `ProjectDocument.kt`, `IdGenerator.kt` per data-model.md §1 (`@Serializable`, explicit `@SerialName`, `@JvmInline value class` for the single-field types, persistent collections; `kotlin-api-design`); T025 passes
- [X] T056 [P] Create `CORE/project/TempoMap.kt` and `CORE/project/ProjectDerived.kt` (`lengthBeats`, `lengthSeconds`, `audibleTracks`, `unusedAssets`, `Track.nextName`); T026 passes
- [X] T057 Create `CORE/project/ProjectEdit.kt` (sealed) with one file per subtype that carries behaviour (`AddTrack.kt`, `RenameTrack.kt`, `SetLabel.kt`, `SetGain.kt`, `SetMuted.kt`, `SetSoloed.kt`, `MoveTrack.kt`, `DeleteTrack.kt`, `ImportClips.kt`, `SplitClip.kt`, `MoveClip.kt`, `DeleteClip.kt`, `SetTempo.kt`, `SetTimeSignature.kt`, `SetMasterVolume.kt`, `RenameProject.kt`, `SetDescription.kt`, `SetKey.kt`), `EditResult.kt`, `EditRejection.kt`, `ProjectEditor.kt` (exhaustive `when`, `kotlin-control-flow`); T027 passes (depends on T055, T056)
- [X] T058 [P] Create `CORE/project/EditHistory.kt`; T028 passes
- [X] T059 [P] Create `CORE/project/PlaybackState.kt`, `PlaybackEvent.kt`, `PlaybackTransition.kt`, `PlaybackPolicy.kt` (pure, exhaustive); T029 passes
- [X] T060 [P] Create `CORE/project/LibraryQuery.kt`, `LibraryFilter.kt`, `LibrarySort.kt`, `LibrarySummary.kt` (the pure card fields the query sorts and filters); T030 passes
- [X] T061 [P] Create `CORE/timeline/TimelineViewport.kt`, `RulerLabels.kt`, `RulerRow.kt`, `RulerLabel.kt`, `Snap.kt`, `ClipHit.kt`, `TimeFormat.kt`; T031 passes
- [X] T062 [P] Create `ENG/TimelineAudio.kt`, `ArrangementSnapshot.kt`, `TrackRender.kt`, `ClipRender.kt`, `ClipSourceHandle.kt`, `ClipSourceResult.kt`, `TransportOpenResult.kt`, `PlayResult.kt`, `TransportSnapshot.kt`, `AudioInfo.kt`; extend `ENG/AudioState.kt` (+ `Transport`), `ENG/AudioHealth.kt` (+3), `ENG/AudioEngine.kt` (`: TimelineAudio`); extend `ENG/FakeAudioEngine.kt` per contracts/timeline-audio-kotlin.md; T037 passes
- [X] T063 Extend `app/shared/engine/src/androidMain/kotlin/audio/tembra/engine/NativeAudioEngine.android.kt` with the transport natives, `ArrangementBuffer.kt` (direct `ByteBuffer` marshalling of the C layout), focus `Gain` on `openTransport`, `FocusLost`/`Interrupted` mapping, `BecomingNoisyReceiver` registration; extend `app/shared/engine/src/iosMain/kotlin/audio/tembra/engine/NativeAudioEngine.ios.kt` with the cinterop calls, `activateForPlayback()` and the latency report; `inspect`, `buildOverview`, `openClipSource` on `Dispatchers.IO`; T042, T043 pass on the device and simulator lanes (depends on T053, T054, T062)
- [X] T064 [P] Create `DATA/projects/ProjectDocumentCodec.kt` (the `Json` configuration of contracts/project-document.md), `ProjectDocumentMigrations.kt`, `DocumentTooNew.kt`, `ProjectValidator.kt`, `ValidationFailure.kt`; commit `specs/009-timeline-arranger/fixtures/demo-project.json`; T032, T033 pass
- [X] T065 [P] Create `DATA/projects/WaveformOverview.kt`, `WaveformOverviewReader.kt`, `OverviewStatus.kt`, `CardOverview.kt`, `CardOverviewBuilder.kt`, `AutosaveScheduler.kt`; T036 passes (except the installer case)
- [X] T066 Create `DATA/projects/ProjectRepository.kt`, `ProjectFolder.kt`, `LibraryIndex.kt`, `LibraryEntry.kt`, `OpenedProject.kt`, `ProjectViewState.kt` (zoom and grid, device-side `view.json`), `OkioProjectRepository.kt` (stage-then-rename, index rebuild, `library()` flow, `duplicate`, `delete`, `sizeOnDevice`, `setOpen`, `save(project, retiredAssets)`, `viewState`/`saveViewState`), `FakeProjectRepository.kt` (in `commonMain`); T034 passes (depends on T064, T065)
- [X] T067 Create `DATA/projects/AudioImporter.kt`, `ImportResult.kt`, `ImportRefusal.kt`, `PickedFile.kt` (SHA-256 through `HashingSource`, 500 MB guard → `TooLarge`, inspect, dedup, rename, overview build wrapped in `PerfTrace.section(TIMELINE_WAVEFORM)`); `DemoProjectInstaller.kt` and the `DemoAudioSource.kt` interface (contracts/project-storage.md; the Compose resource reader bound in `:shared:ui`); T035 and the installer case of T036 pass (depends on T066)
- [X] T068 [P] Create `UI/platform/AudioFilePicker.kt`, `AudioPickRequest.kt`, `AudioPickResult.kt`; delete `UI/platform/SoundFilePicker.kt`, `SoundPickResult.kt`, `SoundPickFailure.kt` and update the metronome's `MetronomeViewModel.importCustomSound` and `UI_TEST/metronome/MetronomeViewModelTest.kt` (constructor and picker fake) to `pickOne(AudioPickRequest(wavTypes))`; delete `UI_TEST/platform/FakeSoundFilePicker.kt` and create `UI_TEST/platform/FakeAudioFilePicker.kt`; implement `app/shared/ui/src/iosMain/kotlin/audio/tembra/ui/platform/IosAudioFilePicker.kt` (`UIDocumentPickerViewController`, `allowsMultipleSelection`, security-scoped copy) and in `:androidApp` `AudioFilePickerHost.kt` + `AndroidAudioFilePicker.kt` (`OpenDocument` and `OpenMultipleDocuments` launchers registered in `MainActivity.kt`); rename `MetronomeForegroundService` → `PlaybackForegroundService` with `PlaybackNotification(title, subtitle)` in `app/androidApp/src/main/kotlin/audio/tembra/android/` and `AndroidManifest.xml`; T044 passes; the metronome's existing tests stay green
- [X] T069 [P] Create `UI/designsystem/TembraMenu.kt`, `MenuItemSpec.kt`, `TembraTooltip.kt`, `TembraTextField.kt`, `TembraDialog.kt`, `DialogAction.kt`, `TembraCard.kt` per contracts/design-system-additions.md (`compose-component-design`: root modifier, slots, primitives); T041 passes
- [X] T070 Create `UI/session/ProjectSession.kt`, `SessionState.kt`, `SessionMessage.kt`, `ArrangementMapper.kt`, `ClipSourceRegistry.kt`, `OverviewTracker.kt`, `MetronomeBridge.kt`, `PlaybackGuard.kt`, `DialogRequest.kt`, `TransportTelemetry.kt`, `AppStartup.kt` per contracts/project-session.md (`kotlin-concurrency-and-flow`: one injected `sessionScope`, named launch sites, no `init` launches, `Channel` + `receiveAsFlow` for messages and dialog requests; `PerfTrace.section(TRANSPORT_PLAY / TRANSPORT_SEEK / TIMELINE_PROJECT_OPEN / TIMELINE_PROJECT_SAVE)` around the respective paths); T038, T039 pass (depends on T057–T062, T066, T067)
- [X] T071 Extend `UI/navigation/ShellUiState.kt` (`backStack: List<NavKey>`), `UI/navigation/ShellViewModel.kt` (guarded `select`/`back` through `PlaybackGuard`), `UI/navigation/TembraNavDisplay.kt` (second `entry<TrackSettingsKey>` placeholder content until US2), `UI/navigation/NavigationShellContent.kt` (hosts `StopAndLeaveDialog` from the session's `DialogRequest`); create `UI/designsystem/StopAndLeaveDialog.kt` (actions tagged `dialog.stopAndLeave.confirm` and `dialog.stopAndLeave.cancel`) and `UI/tracksettings/TrackSettingsKey.kt`; T040 passes
- [X] T072 Extend `UI/di/AppBindings.kt` (`ProjectRepository`, `AudioImporter`, `ProjectSession`, `TimelineAudio` seam cast, `AudioFilePicker`, `@Named("session") CoroutineScope`, `DemoAudioSource`) and `UI/di/AppGraph.kt`; `app/androidApp/src/main/kotlin/audio/tembra/android/AndroidAppGraph.kt` and `app/shared/ui/src/iosMain/kotlin/audio/tembra/ui/IosAppGraph.kt` provide the pickers; `UI/App.kt` starts the session once (`LaunchedEffect(session) { startup.start() }`) and installs `UI/session/AppLifecycleObserver.kt` (a `LifecycleEventObserver` on `LocalLifecycleOwner` that calls `session.flush()` on `ON_STOP`, FR-046) plus `UI/projects/LibraryViewStateHolder.kt` (`@SingleIn(AppScope)`; search, filter, sort kept while the app runs, FR-053)
- [X] T073 Update `UI/navigation/DestinationContent.kt` so Timeline and Projects still render their placeholders (replaced in US1 and US7), and change `UI_UITEST/navigation/NavigationShellTest.kt` to use Profile as its placeholder destination; keep `UI_TEST/navigation/DestinationTest.kt` passing by updating the placeholder expectations when the screens land (US1, US7)
- [X] T074 Run `./gradlew engineHostTest checkAndroidHost --warning-mode all`: every Phase 2 host test green, zero warnings
- [X] T075 Run `./gradlew checkIos -Ptembra.iosSimulator="iPhone 17" --warning-mode all`: the same set plus `IosAudioFilePickerTest` and `NativeAudioEngineTransportTest` green
- [X] T076 Run `./gradlew checkAndroidDevice :androidApp:connectedDebugAndroidTest --warning-mode all` on the Pixel 6 Pro (awake, unlocked): `NativeAudioEngineTransportTest`, `TransportTimingEndToEndTest`, `AudioFilePickerHostTest`, `AndroidBackgroundPlaybackHostTest` green

**Checkpoint**: Foundation ready; user story implementation can begin.

---

## Phase 3: User Story 1 - Play a project and watch the playhead (Priority: P1) 🎯 MVP

**Goal**: Timeline shows the demo project with waveforms and plays it: transport bar, playhead across ruler and lanes, the position/length readout, pause, skip-to-start, ruler tap and silent scrub, master volume, playback under screen lock, the stop-and-leave dialog (spec FR-001–FR-012, FR-008a, FR-027–FR-030 drawing, FR-045, FR-047).

**Independent Test**: quickstart §3 on both platforms; `transport_renderer_test` and `TransportTimingEndToEndTest` prove the timing; `TimelineScreenTest` proves the screen.

### Tests for User Story 1 (write first, watch them fail)

- [X] T077 [P] [US1] Create `UI_TEST/timeline/TimelineViewModelTest.kt` (US1 cases): first state from a fake session shows the demo project, `isFirstContentReady` once every visible overview is `Ready`; `play`/`pause`/`skipToStart`/`stepBar` forward to the session; `seekAt(x)` snaps through the viewport and sets `following = true`; `scrubStart/Move/End` pause silently and resume per clarification 4; `setMasterVolume`; the readout fields "00:00.00 / 00:30.96"; `message` mapping
- [X] T078 [P] [US1] Create `UI_TEST/transport/TransportUiStateTest.kt` (derived labels, enabled flags, metronome toggle state) and `UI_TEST/timeline/TimelineLayoutTest.kt` (Compact < 600, Medium 600–839, Landscape ≥ 600 & < 480 tall, Expanded ≥ 840 & ≥ 480; iPhone Duo end rail → Compact)
- [X] T079 [P] [US1] Create `UI_UITEST/transport/TransportBarTest.kt` (semantics of every button, readout text from scripted telemetry at 1 Hz, master slider adjustable with arrow keys in 1 % steps and Page keys in 10 % steps, hover/focus via injected interaction sources, play toggles to pause), `UI_UITEST/timeline/TimelineRulerTest.kt` (labels rendered for a given viewport, tap → `onSeek(beats)`, drag → scrub callbacks, the playhead chip text "5.1"), `UI_UITEST/timeline/TrackLaneTest.kt` (US1: clips drawn with caption and waveform columns from a fake overview; placeholder while `Building`; unavailable style), `UI_UITEST/timeline/PlayheadOverlayTest.kt` (position from `ScriptedTransportTelemetry` read in draw; moves under reduce motion), `UI_UITEST/timeline/TimelineScreenTest.kt` (US1: the demo at Compact and Expanded with frozen clock; semantics before pixels; `screen.timeline` tag; first-content report)
- [X] T080 [P] [US1] Create `UI_UITEST/timeline/ScriptedTransportTelemetry.kt` (a `TransportTelemetry` fed by a script of snapshots per frame time) and `UI_UITEST/designsystem/StopAndLeaveDialogTest.kt` (title, text, both actions by tag `dialog.stopAndLeave.confirm`/`.cancel`, result)

### Implementation for User Story 1

- [X] T081 [P] [US1] Create `UI/timeline/TimelineUiState.kt`, `TimelineCallbacks.kt`, `TimelineLayout.kt`, `TimelineCopy.kt`, `TimelineSheet.kt`, `Selection.kt`, `TimelineTestTags.kt`; `UI/transport/TransportUiState.kt`, `TransportCallbacks.kt`; T078 passes
- [X] T082 [P] [US1] Create `UI/transport/TransportButton.kt`, `TimeReadout.kt` (a `Canvas` that reads the telemetry in draw and paints the text with `drawText` in `tabularTimecode`; a `Text` recomposed per frame is forbidden by the telemetry rule; semantics text updated at 1 Hz from `UiState`), `MasterVolumeSlider.kt` (on `TembraSliderDefaults`), `MetronomeToggle.kt`, `TransportBar.kt` (reuses the metronome's `PlayPauseButton` with `testTag = PerfAnchors.TRANSPORT_PLAY`); T079's `TransportBarTest` passes
- [X] T083 [P] [US1] Create `UI/timeline/components/TimelineRuler.kt`, `TempoPill.kt`, `SignaturePill.kt` (pills read-only in US1; tap wired in US5), the ruler painter using `RulerLabels`, the playhead chip, tap/drag handling; T079's `TimelineRulerTest` passes
- [X] T084 [P] [US1] Create `UI/timeline/components/ClipPainter.kt` (DrawScope extension: rounded block in the track tint, caption band, waveform columns from `WaveformOverview.levelFor`, selection outline, unavailable style), `TrackLane.kt` (one `Canvas` per lane; US1: draw + tap; gestures completed in US3/US4), `TrackRow.kt`, `TrackList.kt` (LazyColumn), `TrackHeaderCompact.kt` and `TrackHeader.kt` (US1: colour dot, name, chip, M/S display; toggles wired in US2); T079's `TrackLaneTest` passes
- [X] T085 [P] [US1] Create `UI/timeline/components/PlayheadOverlay.kt` (reads `TransportTelemetry` inside `drawBehind`/`Canvas` with `rememberFrameTick(playing)` under `PerfTrace.section(TIMELINE_PLAYHEAD_FRAME)`; `stateDescription` from the 10 Hz `UiState` position); T079's `PlayheadOverlayTest` passes
- [X] T086 [US1] Create `UI/timeline/TimelineViewModel.kt` (`@Inject @ContributesIntoMap(AppScope::class) @ViewModelKey`; collects `ProjectSession.state`, owns viewport/selection/sheet view state, exposes `uiState: StateFlow<TimelineUiState>`, `messages`, `telemetry`; intents of US1), `TimelineScreenContent.kt` (toolbar placeholder row, ruler, track list, overlay, transport bar per `TimelineLayout`), `TimelineScreen.kt` (wiring; `ReportFirstContentDrawn(state.isFirstContentReady)`; `DisposableEffect(viewModel) { onDispose { viewModel.flushSave() } }`), `components/EmptyTimeline.kt`; replace the placeholder in `UI/navigation/DestinationContent.kt`; update `DestinationTest` expectations; T077 and T079's `TimelineScreenTest` pass (depends on T081–T085)
- [X] T087 [US1] Wire the demo in `UI/session/AppStartup.kt` and `UI/session/ProjectSession.kt`: `AppStartup.start()` installs the demo on first launch (`installDemo()`), opens the most recently opened project or the demo (FR-002, FR-047), and the session reports `TIMELINE_PROJECT_OPEN`; extend `UI_TEST/session/ProjectSessionTest.kt` so that first launch opens the demo and a later launch the last opened project
- [X] T088 [US1] Wire background playback and the dialog end to end in `UI/session/ProjectSession.kt`, `UI/navigation/NavigationShellContent.kt` and `app/androidApp/src/main/kotlin/audio/tembra/android/PlaybackForegroundService.kt`: the session calls `keepAlive()` before `play()` and `release()` after `Pausing → Stopped`; the Android notification shows "Playing" / project name; the shell's dialog host renders `StopAndLeaveDialog` from `DialogRequest`; T040 and T080 remain green; manual check quickstart §3 steps 5–6 on the Pixel and the iPhone
- [X] T089 [US1] Run quickstart §3 on the Pixel 6 Pro, the iPhone 14, the iPhone 17 simulator and the iPad simulator; record the output and screen for SC-002/SC-003 (play within 100 ms, playhead within 30 ms on a wired route); store the first screenshots `android-compact-demo-stopped.png`, `android-compact-demo-playing.png`, `ios-compact-demo-playing.png`, `ios-expanded-demo-playing.png` under `specs/009-timeline-arranger/screenshots/` with a `NOTES.md` row each

**Checkpoint**: the demo project plays with a truthful playhead on both platforms; the MVP is demonstrable.

---

## Phase 4: User Story 2 - Build the project from tracks (Priority: P1)

**Goal**: add, rename, label, gain, mute, solo, reorder and delete tracks; import audio into a track or as new tracks (one or many files); the track settings form (spec FR-019–FR-026, FR-044, User Story 2 scenarios).

**Independent Test**: quickstart §4 steps 1–6 on both platforms; `ProjectEditorTest`, `AudioImporterTest` and `TimelineScreenTest` (US2 cases) prove the rules.

### Tests for User Story 2 (write first, watch them fail)

- [X] T090 [P] [US2] Extend `UI_TEST/timeline/TimelineViewModelTest.kt`: `addTrack` selects the new track; `selectTrack`; header `toggleMute/toggleSolo`; `setGain` from the header; track menu actions `moveUp/moveDown/deleteTrack(confirm)`; `addAudio(toTrack)` and `addAudioAsNewTrack` call the picker (`pickOne` / `pickMany`) and the session import; no selection + toolbar "Add audio…" behaves as new track; refusals surface as one message
- [X] T091 [P] [US2] Create `UI_TEST/tracksettings/TrackSettingsViewModelTest.kt`: fields from the session's track; `rename` (empty reverts to "Track N"), `setLabel` (12 + None), `setGain`, mute, solo, `deleteTrack`; each field one edit; unknown track id → closes
- [X] T092 [P] [US2] Create `UI_UITEST/timeline/TrackHeaderTest.kt` (compact and expanded: semantics "Track 2, Guitar, −2.4 dB, muted", M/S toggles, menu entries incl. unavailable Move up at the top, hover/focus), `UI_UITEST/timeline/GainReadoutTest.kt` (readout text, drag sets, arrows 0.5 dB, Page keys 6 dB, double tap → 0 dB, "−∞" at silence), `UI_UITEST/timeline/InstrumentLabelMenuTest.kt` (12 labels + None), `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` (US2: the nested screen with the form and the transport bar; back)

### Implementation for User Story 2

- [X] T093 [P] [US2] Create `UI/timeline/components/GainReadout.kt`, `InstrumentChip.kt`, `InstrumentLabelMenu.kt` (on `TembraMenu`), `TrackMenu.kt` (Track settings, Add audio…, Move up, Move down, Delete track), `DeleteTrackDialog.kt`; wire M/S toggles and the gain drag into `TrackHeader.kt`/`TrackHeaderCompact.kt`; T092's header, gain and menu tests pass
- [X] T094 [P] [US2] Create `UI/timeline/components/TimelineToolbar.kt` (US2: "+ Track", "Add audio…", "Add audio as new track" and the overflow; scissors/undo/redo wired in US4, grid/zoom in US3) with `PerfAnchors.TIMELINE_ADD_TRACK`
- [X] T095 [US2] Extend `UI/timeline/TimelineViewModel.kt` with the US2 intents (session edits; picker calls through `AudioFilePicker`; import through the session; message for refusals); T090 passes
- [X] T096 [US2] Create `UI/tracksettings/TrackSettingsViewModel.kt`, `TrackSettingsUiState.kt`, `TrackSettingsCallbacks.kt`, `TrackSettingsForm.kt` (name `TembraTextField` maxLength 40, `InstrumentLabelMenu`, gain slider + `GainReadout`, M/S toggles, Delete track), `TrackSettingsScreen.kt` (title = track name, `TransportBar` at the bottom, back); replace the placeholder entry in `TembraNavDisplay.kt`; T091 and T092's screen test pass (the Effects section arrives in US6)
- [X] T097 [US2] Run quickstart §4 steps 1–6 and the multiple-file import on the Pixel 6 Pro and the iPhone 14 with WAV, FLAC and MP3 files from `fixtures/` copied to the devices; confirm refusals name the reason; screenshots `android-compact-track-settings.png`, `ios-compact-import-refused.png`

**Checkpoint**: a project can be built from tracks and imported audio and reopens identically after relaunch.

---

## Phase 5: User Story 3 - Find the way around time: ruler, zoom and grid (Priority: P1)

**Goal**: adaptive ruler labels, pinch/wheel/trackpad zoom with the readout and "Fit project", horizontal and vertical scrolling with pinned ruler and headers, follow-the-playhead, the grid picker and snapping (spec FR-013–FR-018).

**Independent Test**: quickstart §5 on both platforms; `RulerLabelsTest` and `TimelineViewportTest` prove the rules; `TrackLaneGestureTest` proves the gestures.

### Tests for User Story 3 (write first, watch them fail)

- [X] T098 [P] [US3] Extend `UI_TEST/timeline/TimelineViewModelTest.kt`: `zoomAround`, `zoomStep(+/−)`, `fitProject`, `scrollBy` suspends following, `setGrid`, zoom and grid persisted through the session's `saveViewState` (device-side, non-undo, never in the document), ruler taps snap per grid, the viewport clamps
- [X] T099 [P] [US3] Create `UI_UITEST/timeline/TrackLaneGestureTest.kt` (pinch → `onZoom(centroid, factor)`; plain horizontal drag → `onScroll`; wheel → scroll, modifier + wheel → zoom; trackpad pinch → zoom) and `UI_UITEST/timeline/GridPickerTest.kt`, `ZoomReadoutTest.kt`; extend `TimelineScreenTest` with the widest and closest zoom renders and the pinned ruler/header check at Expanded

### Implementation for User Story 3

- [X] T100 [P] [US3] Create `UI/timeline/components/GridPicker.kt` (on `MenuPill`: Bar, 1/4, 1/8, 1/16, Off) and `ZoomReadout.kt` ("1×", tap → menu with "Fit project"); add them to `TimelineToolbar.kt` (overflow in Compact)
- [X] T101 [US3] Implement the gesture layer in `UI/timeline/components/TrackLane.kt` and `TimelineRuler.kt` (`detectTransformGestures` for pinch, horizontal drag → scroll, `onPointerEvent(Scroll)` with the modifier → zoom, trackpad pinch) wrapped in `PerfTrace.animation(TIMELINE_ZOOM / TIMELINE_SCROLL)`; `TrackList.kt` keeps the ruler pinned and, at Expanded, the header column pinned; follow-the-playhead paging in `TimelineViewModel`; T098, T099 pass
- [X] T102 [US3] Run quickstart §5 on the Pixel 6 Pro (touch), the iPad simulator with a trackpad, and Android desktop mode with a mouse; capture ten zoom levels of the ruler into `screenshots/android-ruler-zoom-<n>.png`

**Checkpoint**: the timeline is navigable at every zoom with correct labels and snapping.

---

## Phase 6: User Story 4 - Split, move and delete clips, and undo it all (Priority: P2)

**Goal**: clip selection, split at the playhead, long-press move along and across tracks with constraints, delete, undo/redo from the toolbar and shortcuts (spec FR-031–FR-035).

**Independent Test**: quickstart §4 steps 7–8; `ProjectEditorTest` and `transport_renderer_test` prove the sound; `TrackLaneGestureTest` (US4) proves the gestures.

### Tests for User Story 4 (write first, watch them fail)

- [X] T103 [P] [US4] Extend `UI_TEST/timeline/TimelineViewModelTest.kt`: `selectClip`, `clearSelection`, `canSplit` rules (no selection, playhead outside, within 0.01 s of an edge → false), `split` goes through the session as `SplitClip` under `PerfTrace.section(TIMELINE_CLIP_SPLIT)`, `moveClipStart/Move/End` builds a `MoveClip` only on release with the snapped start and the target track, rejected moves snap back with no edit, `deleteClip`, `undo`/`redo` availability from the session
- [X] T104 [P] [US4] Extend `UI_UITEST/timeline/TrackLaneGestureTest.kt`: tap selects; plain drag on a clip scrolls (clip stays); long press → lift state then drag → `onMove`; release → `onMoveEnd`; under reduce motion the lift snaps without animation (FR-060); keyboard S / Delete / Backspace on the focused lane; and `UI_UITEST/timeline/ClipMenuTest.kt`

### Implementation for User Story 4

- [X] T105 [US4] Complete the clip gestures in `UI/timeline/components/TrackLane.kt` (long-press-then-drag move with the lifted clip drawn by `ClipPainter` at the drag position, auto-scroll at the edges, drop target highlighting of the lane under the finger), `ClipMenu.kt` (Delete clip), scissors/undo/redo in `TimelineToolbar.kt` with `PerfAnchors.TIMELINE_SPLIT`/`TIMELINE_UNDO`; US4 intents in `TimelineViewModel.kt`; T103, T104 pass
- [X] T106 [US4] Run quickstart §4 steps 7–8 on the Pixel 6 Pro and the iPhone 14; record a split's before/after output and compare sample-identical (SC-005); screenshots `android-compact-clip-selected.png`, `android-compact-clip-split.png`

**Checkpoint**: clips can be split, moved, deleted and every edit undone, during playback too.

---

## Phase 7: User Story 5 - Play along with the metronome at the project tempo (Priority: P2)

**Goal**: the transport's metronome toggle drives the Metronome destination's click at the project tempo and signature; the tempo dialog and signature menu from the ruler; the metronome settings sheet reusing the metronome's components; the standalone destination unchanged (spec FR-036–FR-040).

**Independent Test**: quickstart §6; `transport_renderer_test` (anchored click) and `MetronomeBridgeTest` prove the timing and the shared settings.

### Tests for User Story 5 (write first, watch them fail)

- [X] T107 [P] [US5] Extend `UI_TEST/timeline/TimelineViewModelTest.kt`: `toggleMetronome` (persisted per project, non-undo), `openTempoDialog`/`setTempo(dragging)`/`commitTempo` (one undo step on release, ruler redraw), `tapTempo` through `TapTempoSequence`, `openSignatureMenu`/`setTimeSignature`, `openMetronomeSettings` (sheet state) and its changes going to `MetronomePreferences`
- [X] T108 [P] [US5] Create `UI_UITEST/timeline/TempoDialogTest.kt` (dial, two steppers, slider, tap button with `timeline.*` tags), `MetronomeSettingsSheetTest.kt` (picker, tiles, cells, style; tempo and signature read-only), `TempoPillTest.kt`/`SignaturePillTest.kt`; extend `UI_UITEST/transport/TransportBarTest.kt` with the toggle's long press

### Implementation for User Story 5

- [X] T109 [P] [US5] Create `UI/timeline/components/TempoDialog.kt` (reusing `TempoDial`, `TempoStepper`, `TempoSlider`, `TapTempoButton` with overridden `testTag`s) and `MetronomeSettingsSheet.kt` (`ModalBottomSheet` with `ClickSoundPicker`, `SubdivisionTiles`, `AccentCells`, `StyleMenu`; read-only tempo/signature row); wire `TempoPill`/`SignaturePill` taps and the toggle's long press; T108 passes
- [X] T110 [US5] Extend `UI/timeline/TimelineViewModel.kt` with the US5 intents and the `MetronomeBridge` interactions (toggle on during playback anchors at the next beat through the session's `setMetronome`; tempo commit → `SetTempo` edit; signature → `SetTimeSignature`); T107 passes
- [X] T111 [US5] Run quickstart §6 on both platforms including the ten-minute recordings at 40, 124 and 240 BPM in 4/4 and 7/8 (SC-004) and the "same settings in the Metronome destination" check; screenshots `android-compact-tempo-dialog.png`, `ios-compact-metronome-sheet.png`

**Checkpoint**: the click is locked to the project and configured through the metronome's own controls.

---

## Phase 8: User Story 6 - Open a track's settings and the place for its effects (Priority: P3)

**Goal**: the Effects placeholder section; the inline expansion at Expanded with one track open at a time; back returns to the same scroll and zoom; a resize across 840 dp moves the open settings between the two forms with edits intact (spec FR-041–FR-043).

**Independent Test**: quickstart §7 step 1; `TrackSettingsScreenTest` (US6 cases) and `TimelineScreenTest` (inline row).

### Tests for User Story 6 (write first, watch them fail)

- [X] T112 [P] [US6] Extend `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt`: the "Effects" heading with exactly one sentence `TimelineCopy.effectsLater` and no controls; `UI_UITEST/tracksettings/TrackSettingsInlineRowTest.kt` (expanded: chevron expands under the header, a second track collapses the first, the form inside); extend `TimelineViewModelTest` with `expandTrack`/`collapse` and the Compact ↔ Expanded hand-off keeping the draft (`TrackSettingsDraft` moves between the nested entry and the inline row)

### Implementation for User Story 6

- [X] T113 [P] [US6] Create `UI/tracksettings/EffectsPlaceholder.kt` and add it to `TrackSettingsForm.kt`; create `UI/tracksettings/TrackSettingsInlineRow.kt` and the chevron in `TrackHeader.kt`; `TrackRow.kt` renders the inline row at Expanded for `expandedTrack`
- [X] T114 [US6] Implement the layout hand-off in `UI/timeline/TimelineViewModel.kt`, `UI/tracksettings/TrackSettingsViewModel.kt`, `UI/session/ProjectSession.kt` and a new `UI/tracksettings/TrackSettingsDraft.kt`: `TimelineViewModel` owns `expandedTrack` and the draft is shared through `ProjectSession.settingsDraft`, so a window crossing 840 dp opens the inline row or pushes `TrackSettingsKey` with the same draft; back from the nested screen restores scroll and zoom (kept in the ViewModel); T112 passes
- [X] T115 [US6] Run quickstart §7 step 1 on the Pixel Fold emulator (closed → open) and a desktop-mode window; screenshots `android-expanded-settings-inline.png`, `ios-expanded-settings-inline.png`

**Checkpoint**: settings open as a screen or inline, the effects placeholder is in place.

---

## Phase 9: User Story 7 - Keep projects: the library (Priority: P3)

**Goal**: the Projects destination lists every project with cards, search, filters and sort; create, open/resume, rename, describe, key, duplicate, delete, restore demo; autosave and resume on launch; the portable document proven across platforms (spec FR-046–FR-054).

**Independent Test**: quickstart §7 steps 2–4; `OkioProjectRepositoryTest`, `ProjectDocumentCodecTest` and `ProjectsScreenTest` prove it.

### Tests for User Story 7 (write first, watch them fail)

- [X] T116 [P] [US7] Create `UI_TEST/projects/ProjectsViewModelTest.kt`: entries from a fake repository; `setQuery`/`setFilter`/`setSort` combinations and the count text; the query, filter and sort live in `LibraryViewStateHolder` and survive a ViewModel recreation (FR-053); `open(id)` → session open then shell select Timeline; `newProject` → create → open; menu intents (rename validation 1–60, description ≤ 120, key 24 + None, duplicate, delete with confirm, delete of the open project opens the next most recent or creates one, restore demo); `isFirstContentReady` under `PerfTrace.section(TIMELINE_LIBRARY_OPEN)`
- [X] T117 [P] [US7] Create `UI_TEST/projects/RelativeTimeTest.kt` ("2 m ago", "Yesterday 22:40", "3 days ago", the date beyond a week) and `ProjectsLayoutTest.kt` (one column < 840, two ≥ 840, three ≥ 1200)
- [X] T118 [P] [US7] Create `UI_UITEST/projects/ProjectsScreenTest.kt` (six cards: demo badge, active badge with Resume, with and without description/key; search with results and without; filter chips; sort; menu open; dialogs), `ProjectCardTest.kt` (merged semantics, hover elevation, focus, Enter opens), `ProjectOverviewChartTest.kt` (48 bars at compact, a line at expanded, tints per span, empty project)

### Implementation for User Story 7

- [X] T119 [P] [US7] Create `UI/projects/components/ProjectCard.kt`, `ProjectBadge.kt`, `ProjectStat.kt`, `ProjectCardMenu.kt`, `ProjectOverviewChart.kt`, `LibrarySearchField.kt`, `LibraryFilterChips.kt`, `SortMenu.kt`, `RelativeTime.kt`, `RenameProjectDialog.kt`, `DescribeProjectDialog.kt`, `KeyPickerDialog.kt`, `DeleteProjectDialog.kt`; T118's card and chart tests pass
- [X] T120 [US7] Create `UI/projects/ProjectsViewModel.kt`, `ProjectsUiState.kt`, `ProjectsCallbacks.kt`, `ProjectsLayout.kt`, `ProjectsCopy.kt`, `ProjectsDialog.kt`, `ProjectsScreenContent.kt`, `ProjectsScreen.kt`; replace the placeholder in `DestinationContent.kt`; update `DestinationTest`; T116–T118 pass
- [X] T121 [US7] Prove portability: copy a project folder from the Pixel to the iPhone simulator's documents (and the reverse) and open it (identical arrangement and sound); run the force-quit loop of quickstart §7 step 4 twenty times on each platform; seed 200 projects with a debug launch argument (`tembra.projects.seed=200`, parsed like the existing debug extras) and time `timeline.libraryOpen` (≤ 1 s) and a search keystroke (one frame) on the Pixel 6 Pro and the iPhone 14 (SC-010); record results in `screenshots/NOTES.md`; screenshots `android-compact-library.png`, `android-expanded-library.png`, `ios-expanded-library.png`, `android-compact-library-search-empty.png`

**Checkpoint**: projects persist, reopen and are managed from the library.

---

## Phase 10: User Story 8 - Fits every window, pointer, keyboard and screen reader (Priority: P3)

**Goal**: the four layouts verified on every device and simulator, the keyboard map, hover and tooltips, screen-reader semantics, the largest font and reduce motion (spec FR-055–FR-060).

**Independent Test**: quickstart §9 on every attached device and simulator, with the state matrix of FR-062 captured.

### Tests for User Story 8 (write first, watch them fail)

- [X] T122 [P] [US8] Create `UI_UITEST/timeline/TimelineKeyboardTest.kt` (space, Home, ←/→ grid step, Shift+←/→ bar, S, Delete/Backspace, undo/redo shortcuts, +/−, M/O, Tab order toolbar → headers → clips → transport; declare per lane whether keyboard tests run, never a silent return) and `UI_UITEST/projects/ProjectsKeyboardTest.kt`
- [X] T123 [P] [US8] Create `UI_UITEST/timeline/TimelineSemanticsTest.kt` (track, clip, playhead, readout, master volume descriptions and `progressBarRangeInfo`; `testTag` on every control; meters absent) and `UI_UITEST/timeline/TimelineLargeFontTest.kt` (font scale 2.0: no clipped text, chips wrap, readout intact, three lanes visible at 360 dp)

### Implementation for User Story 8

- [X] T124 [US8] Implement the keyboard map and focus order in `UI/timeline/TimelineKeyHandling.kt` (a `Modifier.onPreviewKeyEvent` owner on the screen root dispatching to callbacks; `compose-focus-navigation`), tooltips on every icon-only control (`TembraTooltip`), hover states on clips (`ClipPainter` hover tint) and the ruler's hover time; T122, T123 pass
- [X] T125 [US8] Capture the full matrix of spec FR-062 on Android (Pixel 6 Pro, Pixel Fold emulator tabletop and open, desktop-mode 1200 dp window) and iOS (iPhone 17, iPhone 14, iPad, iPhone Duo end rail): demo stopped and playing, widest and closest zoom, selected clip and split result, grid picker open, settings screen and inline, tempo dialog, metronome sheet, empty project, unavailable clip, import refusal, stop-and-leave dialog, library with six cards, card menu, search with/without results, largest font; TalkBack and VoiceOver walkthroughs noted; everything under `specs/009-timeline-arranger/screenshots/` with `NOTES.md` rows

**Checkpoint**: every layout and input path verified on every available target.

---

## Phase 11: Polish & Cross-Cutting (benchmark journey, baseline profile, docs, licences, sessions)

**Purpose**: the instrumentation the constitution requires, the regenerated profile, documentation and the labelled sessions (contracts/perf-instrumentation.md; quickstart §10).

- [X] T126 [P] Create `PERF/journeys/TimelineJourney.kt` (the ten steps of contracts/perf-instrumentation.md with `UiObject2.pinchOpen/pinchClose` on `timeline.lane.0`), `PERF/TimelineJourneyBenchmark.kt`, add `"timeline"` to `PERF/PerfMetrics.sectionsOf` with the ten sections, `TimelineJourney().run(device)` to `BaselineProfileGenerator.journeys()`, `fun timeline()` to `ProfileComparisonBenchmark.kt`; extend `PERF/journeys/StressJourney.kt` (open the demo, play with the click on, scroll five seconds, confirm the stop-and-leave dialog by `dialog.stopAndLeave.confirm`, then the existing steps, `writeHealth` last)
- [X] T127 [P] Create `IOSPERF/Journeys/TimelineJourney.swift` and `IOSPERF/TimelinePerfTests.swift`; add the `"timeline"` case and a `section(name, category:)` variant (engine names on `"engine"`) to `IOSPERF/Metrics.swift`; extend `IOSPERF/Journeys/StressJourney.swift` in parallel with Android; add the files to `app/iosApp/iosApp.xcodeproj/project.pbxproj`; both journeys wait for `screen.timeline`'s `stateDescription == "ready"` before playing
- [X] T128 [P] Pipeline: add `timeline` to `PIPE/config.py` `DEFAULT_JOURNEYS`, `app/tracepulse.yml`, `PIPE/catalogue.py` `JOURNEYS_MEASURED`, `PIPE/orchestrate_android.py` `BENCHMARK_CLASS_OF`, `PIPE/collect_android.py` `_JOURNEY_OF_CLASS`/`_REQUIRED`/`_COMPARISON_METHODS`, `PIPE/collect_ios.py` `_TEST_JOURNEYS` and `order`, `PIPE/report.py` `_JOURNEY_ORDER`; add the three audio counters to `PIPE/catalogue.py` `_AUDIO` (gate 50 % / screening 10 %, `floor_abs` 100 µs for `avgUs`), `PIPE/traces_android.py` `AUDIO_COUNTER_KEYS`, `PIPE/collect_ios.py` `_HEALTH_KEYS`, `app/perf/tests/fixtures/engine-health.json`; update `app/perf/tests/test_config.py` and every test asserting the four-journey list; `uv run pytest` green
- [X] T129 [P] Extend `UI/perf/EngineHealthJson.kt` and `UI/perf/AudioHealthTicker.kt` with `avgUs`, `starvation`, `clipsActive`; extend their tests
- [X] T130 Append `timeline Laudio/tembra/ui/timeline/TimelineScreenKt;` and `projects Laudio/tembra/ui/projects/ProjectsScreenKt;` to `app/androidApp/baseline-profile-coverage.txt` (host lane red), then `cd app/perf && uv run tracepulse profile generate --device pixel6`; commit `app/androidApp/src/main/generated/baselineProfiles/baseline-prof.txt` and `startup-prof.txt`; run `profile verify` and `profile compare --journeys timeline` and record the summaries in `specs/009-timeline-arranger/evidence/profile.md`
- [X] T131 Build the measurement artefacts through `gradle-run` (`./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf`) and run one trial round `uv run tracepulse run --device pixel6 --label 009-timeline --rounds 1 --no-publish --no-build --apk … --test-apk …`: the `timeline` journey completes, its sections and the three counters appear, `audio.starvation` and `audio.xruns` read 0; fix the journey or anchors until it does; repeat the trial on the iPhone 14 with `DEVELOPER_DIR` for Xcode 27.1 beta and `--no-build --xctestrun …`
- [X] T132 [P] Run `./gradlew :shared:ui:assemble -PcomposeReports=true`; store the report under `specs/009-timeline-arranger/evidence/compose-report/` and explain every new composable that is not skippable in `evidence/compose-report.md`
- [X] T133 [P] Documentation: `app/README.md` rows for the transport, clip streaming, mixer strips, the project document, repository, session, timeline, transport, track settings and projects packages and the demo audio script; `ENGINE/README.md` (transport, timeline and mixer modules, the streamer thread, the RT-source list, ABI 6 "Adding a function" note); `app/perf/README.md` ("What a round measures" with `timeline`, the `BENCHMARK_CLASS_OF` location fix, the stress change and the counters); `specs/007-performance-pipeline/contracts/metric-catalogue.md` and `tracing-facade.md` (journeys column, `transport` family, counters); `design/stitch/README.md` (tokens added for the track palette)
- [X] T134 Run every lane one last time with `--warning-mode all` (`engineHostTest`, `checkAndroidHost`, `checkIos` on the iPhone 17 and iPad simulators, `checkAndroidDevice` on the Pixel 6 Pro, `:androidApp:connectedDebugAndroidTest`, `uv run pytest`): all green, zero compiler and lint warnings, one type per file, no composable nested in another's file (grep for a second `@Composable fun` per file under `ui/timeline`, `ui/transport`, `ui/tracksettings`, `ui/projects`)
- [X] T135 Run quickstart §8 (interruptions and routing) on the Pixel 6 Pro and the iPhone 14 — incoming call, YouTube in split screen, headphones, Bluetooth, ten minutes screen off, the dialog — and the SC-013 walkthrough (a person who has not used the app creates a project, adds two labelled tracks, imports a file onto each, splits a clip, balances with gain and plays with the metronome on, timed, target under three minutes); record the outcomes in `specs/009-timeline-arranger/screenshots/NOTES.md`
- [X] T136 Prepare the pull request: screenshots and `NOTES.md`, the compose report, the profile evidence, the trial-round summary, the principle each non-obvious decision serves (plan Complexity #1–#3, research R5, R8, R9, R13) and the skill contracts per public composable and coroutine owner; after the merge run the labelled sessions `uv run tracepulse run --device pixel6 --label 009-timeline --rounds 5`, the same on `iphone14` and on the Pixel 7 Pro by serial from the second Mac, then `uv run tracepulse sync && uv run tracepulse report --open`; attach the report and note the expected `stress` duration step at the label boundary

---

## Phase 12: Design iteration D1 (2026-10-26, the owner's review of the release build on every target)

**Goal**: The six findings of the owner's review (spec Clarifications, session 2026-10-26): the tempo pill in the toolbar and the
signature in the metronome sheet (the ruler shows bars only), a speaker button with a popup master slider on phones, a visible
snap grid behind a "Snap" picker, two always-visible zoom controls to compare on different devices, a legible playhead chip.
Recording stays out (FR-064): its own spec next, before the mixer (T145).

**Independent Test**: On a 360 dp phone the ruler's first bar and the playhead chip are never covered; the transport bar shows a
speaker button whose popup slider reads the percentage; choosing "Snap: Bar" draws bar lines over the lanes at once; the zoom
buttons and the overview strip each zoom and scroll the same viewport; the chip text contrasts at 4.5:1. Every lane green on
every target with zero warnings.

### Components (disjoint files; parallel)

- [X] T137 Spec: Clarifications session 2026-10-26 and the D1 amendments of FR-007, FR-009, FR-013, FR-015, FR-018, FR-036,
  FR-037, FR-039, FR-055 and the design-evidence rows (`specs/009-timeline-arranger/spec.md`)
- [X] T138 [P] Transport bar on phones: below 600 dp of bar width `UI/transport/TransportBar.kt` shows a 44 dp speaker button
  (tag `transport.master.button`, state description "80 percent") in place of the inline `MasterVolumeSlider`; tapping it opens
  `UI/transport/MasterVolumePopup.kt` (new): a card anchored above the bar with the same slider at 200 dp, the percentage as
  text, closed by a tap outside, Escape or Back; from 600 dp the slider stays inline and shows its percentage (FR-004, FR-007).
  The readout budget drops the slider's minimum. Tests first in `UI_UITEST/transport/TransportBarTest.kt` (the 360 and 411 dp
  tests, a popup open/close/adjust test, semantics) and `UI_UITEST/transport/MasterVolumePopupTest.kt` (new); KDoc FR ids fixed
- [X] T139 [P] Snap grid and chip: `UI/timeline/components/TrackLane.kt` draws, over the faint per-bar lines, the snap lines at
  `TimelineUiState.grid` in `daw.gridOverlay` (none for Off, FR-018); `UI/timeline/components/SnapSheet.kt` (new): a modal
  sheet "Snap to grid" with the five `GridSize` rows, the current one checked, tags `timeline.snapSheet` and
  `timeline.snapSheet.<name>`, rendered for `TimelineSheet.GridMenu`; `UI/timeline/components/TimelineRuler.kt` draws the chip
  text in a theme colour contrasting with `daw.playheadChip` at 4.5:1 and a 1 dp outline (FR-009). Tests first:
  `UI_UITEST/timeline/TrackLaneTest.kt` (snap lines per grid value), `TimelineRulerTest.kt` (chip colour by pixel),
  `UI_UITEST/timeline/SnapSheetTest.kt` (new); `GridPickerTest` KDoc FR id fixed
- [X] T140 [P] Zoom controls: `UI/timeline/components/ZoomButtons.kt` (new; "−", the level label, "+"; the label fits the
  project on tap; tags `timeline.zoom.out`, `timeline.zoom.level`, `timeline.zoom.in`) and `UI/timeline/components/
  OverviewStrip.kt` (new; 24 dp on compact, 28 dp otherwise: the whole project at the fit scale with clip blocks in the track
  colours, the playhead line, a window for the visible span with 8 dp edge handles; drag inside scrolls, drag an edge zooms
  around the opposite edge, a tap outside centres the window; tag `timeline.overview`, window `timeline.overview.window`);
  `ZoomControl { Buttons, OverviewStrip }` in `CORE/project/ZoomControl.kt` (new), remembered per device in the app
  preferences (`DATA`, default Buttons) and exposed as `TimelineUiState.zoomControl` with `setZoomControl` in
  `TimelineViewModel.kt` (FR-015). Tests first: `UI_UITEST/timeline/ZoomButtonsTest.kt`, `OverviewStripTest.kt` (new),
  `UI_TEST/timeline/TimelineViewModelTest.kt` (the preference round-trip); `ZoomReadoutTest` KDoc FR id fixed

### Integration (after T138–T140 merge)

- [X] T141 `UI/timeline/components/TimelineToolbar.kt` and `UI/timeline/TimelineScreenContent.kt`: the tempo pill (tag
  `timeline.toolbar.tempo`) in the toolbar at every width (compact and landscape: between redo and the overflow button; full
  layouts: at the right end before the overflow) opening the tempo dialog; `RulerPills` and the signature leave the ruler (the
  Expanded header-column slot stays empty so the canvas aligns with the lanes); `UI/timeline/components/
  MetronomeSettingsSheet.kt` shows the tempo read-only and a `TimeSignatureMenu` (tag `timeline.metronomeSheet.signature`)
  wired to `onTimeSignature` (FR-037, FR-039); the overflow menu holds "Add audio…", "Add audio as new track",
  "Snap: <value>" (opens the SnapSheet), "Zoom control: Buttons" and "Zoom control: Overview strip" (the current one marked)
  and "Metronome settings"; the five grid items and the zoom items go; full layouts show the `GridPicker` pill as "Snap
  <value>", drop the `ZoomReadout` and gain an overflow with the two "Zoom control" items (FR-055); the chosen control renders
  (`ZoomButtons` in a new right slot of `TimelineRuler`, or `OverviewStrip` between the lanes and the transport bar);
  `TimelineViewModel.scrubEnd` and `split` snap to the grid (FR-011, FR-032); tags in `TimelineTestTags.kt`, KDoc FR ids of
  `RulerPills`, `TempoDialog`, `PlayheadOverlay`, `MetronomeToggle`, `ViewportGestures` fixed. Tests: `TimelineScreenTest`,
  `TimelineRulerTest`, `TimelineSemanticsTest`, `TimelineKeyboardTest` (tab order), `MetronomeSettingsSheetTest`,
  `TimelineLargeFontTest` (three tracks and the ruler still visible with the strip), `TimelineViewModelTest`;
  `checkAndroidHost` and `checkIos` green with zero warnings
- [X] T142 Lanes on every target with `--warning-mode all` (`checkAndroidHost`, `checkIos` on the iPhone 18 Pro, iPad and Duo
  simulators, `checkAndroidDevice` on all six Android targets); the screenshot matrix rows the change touches (compact and
  expanded, both zoom controls) re-captured under `specs/009-timeline-arranger/screenshots/` with a D1 section in `NOTES.md`;
  one commit `feat(timeline): design iteration D1 …`
- [X] T143 Release build installed on every target with the zoom control set per device for the owner's comparison (Buttons on
  the Pixel 6 Pro, Pixel Tablet, iPhone 18 Pro and iPad; Overview strip on the Pixel 7 Pro, OPPO, Redmi, fold emulator, iPhone
  Duo and iPhone 14), the assignment recorded in `NOTES.md`

### After the owner's verdict

- [X] T144 Remove the zoom control the owner did not choose, its preference and its tests; spec FR-015 names the survivor.
  Verdict 2026-10-27 (spec Clarifications): the overview strip stays. Removed `UI/timeline/components/ZoomButtons.kt`,
  `ZoomLabel.kt`, `CORE/project/ZoomControl.kt`, `UI_UITEST/timeline/ZoomButtonsTest.kt` and `CORE_TEST/project/
  ZoomControlTest.kt`, the tags `timeline.zoom.out/.level/.in` and `timeline.toolbar.overflow.zoomControl.<id>`, the
  "Zoom control", "Zoom in", "Zoom out", "Fit project" and level copy, `TimelineRuler`'s right-controls slot and
  `TimelineCallbacks.onFitProject` (no caller left; the ViewModel's `fitProject` stays); pinch, wheel, trackpad and the
  "+"/"−" keys remain the other zoom paths
- [X] T151 The strip's side inset and the show/hide preference (spec FR-015, FR-055; the owner's verdict on D1):
  `UI/timeline/components/OverviewStrip.kt` takes `sideInsets` (default `OverviewStripDefaults.sideInsets()`: per side the
  larger of the 16 dp page margin and `WindowInsets.systemGestures`), applied before the tag so the node, its semantics
  and its gestures cover the inset strip; `DATA/timeline/TimelinePreferences.kt` becomes `overviewStripShown`
  (`timeline.overviewStrip`, a boolean, shown while absent; a write removes the stale `timeline.zoomControl`) in
  `DataStoreTimelinePreferences.kt` and `FakeTimelinePreferences.kt`; `TimelineUiState.overviewStripShown`,
  `TimelineViewModel.setOverviewStripShown`, `TimelineCallbacks.onOverviewStripShown` wired in `TimelineScreen.kt`;
  one overflow row "Overview strip" (tag `timeline.toolbar.overflow.overviewStrip`, checked while shown) in both overflow
  lists of `TimelineToolbar.kt`; `TimelineScreenContent.kt` composes the strip only while shown. Tests:
  `UI_UITEST/timeline/OverviewStripTest.kt` (the default inset), `TimelineScreenTest` (show, hide, no node, no check),
  `TimelineLargeFontTest`, `TimelineRulerTest`, `TimelineSemanticsTest`, `TimelineKeyboardTest`,
  `UI_UITEST/designsystem/TembraMenuTest.kt`, `UI_TEST/timeline/TimelineViewModelTest.kt`,
  `DATA_TEST/timeline/DataStoreTimelinePreferencesTest.kt` (new); the journeys' comments
  (`PERF/journeys/TimelineJourney.kt`, `IOSPERF/Journeys/TimelineJourney.swift`) and `IOSPERF/ScreenshotMatrix.swift`
  (the zoom states drag the window's right handle); the baseline profiles regenerated on the Pixel 6 Pro
- [X] T152 The rerun on every target after the verdict (2026-10-27): the lanes green on all nine test targets on `8e89c7f`
  and again on `b9a3816` (three chains at once from the main checkout and detached worktrees, `--warning-mode all`, zero
  warnings), the 37 D1 captures redone (`5841a41`: the strip in every state, the six `*-overview-strip` files replaced by
  `*-strip-hidden`, the zoom states driven by the window's handles) and the 17 rail/header-column ones again after T153
  (`6e15d19`), the release build of `b9a3816` installed and running on all ten targets; the lanes and install tables are
  in `screenshots/NOTES.md`.
- [X] T153 The strip was inset twice beside chrome that already keeps the back-gesture zone off it (seen in the captures
  after the zoom verdict, 5841a41 and `screenshots/NOTES.md`: 84 pt short of the iPhone Duo's end rail, 30 dp from the
  Pixel Tablet's and the fold's rail, 20 pt instead of 16 after the iPad's header column), because T151's
  `asPaddingValues()` read the raw window insets. `UI/timeline/components/OverviewStrip.kt` takes `margin` (default the
  16 dp page margin) and `gestureInsets` (default `WindowInsets.systemGestures`) in place of `sideInsets`, and pads with
  `windowInsetsPadding` (the horizontal zones less the margin, which honours what the ancestors consumed) and then the
  margin: each side is inset by max(margin, zone − consumed); `OverviewStripDefaults.sideInsets()` is gone. The
  consumption rule: whatever already covers a side consumes that side's zone. `UI/navigation/NavigationShellContent.kt`
  consumes `systemGestures` at the start beside a rail (the scaffold layout consumes nothing; the content's padding
  consumes only the safe-drawing sides it applies) and, in `EndRailFrame`, the end's safe-drawing and gesture insets the
  rail covers; `UI/timeline/TimelineScreenContent.kt` consumes the 200 dp header column it pads the strip by. Tests:
  `UI_UITEST/timeline/OverviewStripTest.kt` (a zero margin and zone for the beat arithmetic; exactly 16 dp under a 200 dp
  consumed start), `UI_UITEST/navigation/NavigationShellTest.kt` (16 dp from the content beside the rail and the end rail)
- [ ] T145 `/speckit-constitution`: recording before the mixer (its own input level meter on the track header); then
  `/speckit-specify` the recording feature

### Owed by D1 (constitution: every new interaction is instrumented; feature 008: the profile follows the startup path)

- [X] T146 Perf: the `timeline` journey opens the master popup, drags its slider and closes it, and (with the strip chosen)
  drags the overview window once, on both platforms (`PERF/journeys/TimelineJourney.kt`, `IOSPERF/Journeys/
  TimelineJourney.swift`, the journey contract in `contracts/perf-instrumentation.md`); the baseline profiles regenerated on
  the Pixel 6 Pro (`cd app/perf && uv run tracepulse profile generate --device pixel6`) because the Timeline's start-up
  composition changed (`app/androidApp/src/main/generated/baselineProfiles/`), with `profile verify` green
- [X] T147 Bug found by T140's author: opening another project rebuilds `TimelineViewState` and drops `metronomeSettings`
  until the metronome preferences next change, so the metronome sheet can show defaults after a project switch; re-seed
  the settings from the preferences on open (`UI/timeline/TimelineViewModel.kt`), with a `TimelineViewModelTest` case

### Found by D1, for the owner to prioritise

- [ ] T148 The ruler's playhead chip at beat 0 is cut in half by the canvas's left edge (`UI/timeline/components/
  TimelineRuler.kt`): keep the chip inside the canvas when the playhead is within half a chip of either edge
- [ ] T149 On Medium windows (600–839 dp) at twice the font size the full toolbar does not fit; FR-055's fallback to the
  compact toolbar "when it fits" is not built (`UI/timeline/components/TimelineToolbar.kt`, `TimelineLayout.kt`)
- [X] T150 Undo becomes available after the tempo dialog's Done without a change, or after the long press on the
  metronome toggle (seen on iOS while capturing D1; the tempo stays 124). Not iOS-only: the captures after the zoom verdict
  saw the tempo dialog's Done with no change light Undo on the Pixel Tablet too, while the two strip toggles leave it off.
  Find which of `tempoCommit` and the toggle's long press records an empty undo step (`UI/timeline/TimelineViewModel.kt`)
  and cover it in `TimelineViewModelTest`. Cause: `tempoCommit`. `ProjectEditor` answered a `SetTempo` to the tempo the
  project has with a new copy, which the session records as a step; it now hands the project back as it was given. The
  long press only opened the metronome sheet (a tap since `6549498`), which edits nothing: its captures follow the tempo
  dialog's in the matrix. Tests in `ProjectEditorTest`, `TimelineViewModelTest`, `PadsViewModelTest`
- [ ] T154 At 360 dp the metronome sheet's "Standard" pill sits under the system's gesture handle at the bottom edge (seen
  in D1 and again in the captures after the zoom verdict): for the owner to decide whether the sheet clears the
  navigation-bar inset (`UI/timeline/components/MetronomeSettingsSheet.kt`)
- [X] T155 The owner's fixes of 2026-11-10: a scrolling lead-in before 0:00 clear of the back-gesture zone (FR-016;
  `TimelineViewport.leadInPx`, `TrackList` reports it; tests in `TimelineViewportTest`, `RulerLabelsTest`,
  `TimelineViewModelTest`, `TimelineRulerTest`, `OverviewStripTest`, `PlaceAcrossLayoutsTest`), and the transport
  bar's controls centred from 600 dp (`TransportBarTest.theWideBarCentresItsControls`), and the compact header's name
  started past 0:00 so the playhead at rest does not cross it (FR-016; `TrackHeaderCompact.nameStart`, `TrackHeaderTest`)
- [X] T156 The overview strip's gestures (spec FR-015; the owner's request of 2026-11-11, the 8 dp edge handles being hard
  to grab): `UI/timeline/components/OverviewStrip.kt` treats a press anywhere on the strip alike, a drag locked to its first
  direction once past the touch slop (sideways scrolls by the finger's distance with no jump; vertical zooms around the
  window's centre, 2x per 60 dp), a tap outside the window centres it, a double tap animates the fit of the project over
  about 300 ms and a press stops it; the handles stay drawn; `TimelineViewport.zoomToVisible(start, spanBeats)` replaces
  `zoomToSpan` and `TimelineViewModel.zoomTo` calls it, the fit wired as `onFit` (`TimelineCallbacks`, `TimelineScreen`,
  `TimelineScreenContent`). Tests: `OverviewStripTest`, `TimelineViewportTest`, `TimelineViewModelTest`. The `timeline`
  journey gains two steps on both platforms (`PERF/journeys/TimelineJourney.kt`, `IOSPERF/Journeys/TimelineJourney.swift`),
  measured in `timeline.zoom`: drag the strip up from its centre by a third of the screen height and back down, then
  double-tap it and wait for the fit; `IOSPERF/ScreenshotMatrix.swift` sets its zoom states by a vertical drag and a
  double tap instead of the handles; the baseline profile regenerated on the Pixel 6 Pro

---

## Phase 13: D2: clips follow the tempo (2026-12-04)

**Goal**: The owner's decision of 2026-12-04 (spec Clarifications, session 2026-12-04; FR-027, FR-027a, FR-036; constitution
v1.3.7; `contracts/clip-tempo.md`): every clip remembers the tempo it was made at and a "Follow tempo" switch, on by default; a
clip that follows keeps its length in beats and its audio is time-stretched with the pitch kept; the playhead stays on its beat
when the tempo changes. Pitch change stays out (FR-064). Tests first, as everywhere.

**Independent Test**: In the demo project change the tempo from 124 to 160 and play: the clips stay on the click and on their
bars, no clip overlaps another, the pitch is unchanged; at 124 the output equals the unstretched render exactly; a clip with
"Follow tempo" off keeps its own speed and may overlap its neighbour; the switch off and on again restores the clip; an old
project document opens sounding as it did. Every lane green on every target with zero warnings.

### Engine (C++, `app/engine`; ABI revision 11)
- [x] T157 Engine: `tembra_clip_state` gains `tempo_bpm` and `reserved` (40 bytes, `TEMBRA_ENGINE_ABI_VERSION 11u`), the speed is
  project BPM / `tempo_bpm` (1 when 0), the stretching (Signalsmith Stretch) runs on the streamer thread and the control thread's
  prime, the callback only compares the speed a source was primed for and asks for another prime, `tembra_transport_set_tempo`
  keeps the beat position. Catch2 tests first: the output at the clip's own tempo equals the unstretched render exactly; at another
  tempo a following clip keeps its length in beats and its pitch (a sine's frequency measured); a split pair renders as the whole;
  a tempo change while playing keeps the beat; no allocation or lock on the callback. Licence row in `THIRD_PARTY_LICENSES.md`
  (FR-063). Files in `contracts/engine-c-abi-v6.md` and `contracts/clip-tempo.md`.

### Domain and document (`:shared:core`, `:shared:data`)
- [x] T158 [P] Domain: `Clip.tempo` and `Clip.followsTempo`, `Project.clipTempoMap(clip)`, `clipLengthBeats` through it, `SetFollowsTempo`,
  `ClipTemplate.toClip(id, startBeats, tempo)`; split, the parts a take leaves, the card overview and the waveform convert positions
  inside a clip through `clipTempoMap`, positions on the timeline through `project.tempoMap`; the halves and the remaining parts keep
  `tempo` and `followsTempo`. Tests in `CORE_TEST/project/` first (the 0.01 s split edge in timeline seconds, `UnknownClip`, an overlap
  created by the switch moves nothing, undo).
- [x] T159 [P] Document: the two clip fields in `ProjectDocumentCodec` (fields 6 and 7 of `Clip`), the fill-in before the typed decode
  (124 for the bundled demo loops by `DemoProject.BUNDLED_ASSET_IDS`, the project's `tempo` otherwise, `followsTempo` absent = true),
  a clip `tempo` outside 40 to 240 refuses the document, the golden file regenerated; the demo project's clips made at 124. Tests in
  `DATA_TEST` first (`contracts/project-document.md` "Clip tempo", the field-numbering test).

### Session and UI (`:shared:ui`, `:shared:engine`)
- [x] T160 Session: `ClipRender.tempoBpm` written by `ArrangementMapper`, `ArrangementBuffer` (Android) and `NativeAudioEngine.ios.kt`; clip ends
  and source sharing measured in timeline time; two clips continue one source only when they meet in time, in the audio and at one
  speed; `SetFollowsTempo` pushes the arrangement and never coalesces; the playhead stays on its beat across a tempo change; a tempo
  change is refused while a take or its count-in runs. Tests in `UI_TEST/session/` and `ENG_TEST` first (`contracts/project-session.md`).
- [x] T161 UI: the clip's context menu row "Follow tempo" (checked, between Split and Delete, the existing row style, no new visual design),
  disabled while a take runs, one undo step, its tag in `TimelineTestTags`; the same row in the toolbar's overflow while a clip is selected (touch); `TimelineCopy`; `TimelineViewModel` intent. Tests in
  `UI_TEST/timeline/TimelineViewModelTest.kt` and `UI_UITEST/timeline/` first (`contracts/timeline-screen.md`).

### Performance (constitution: every feature instruments itself)
- [ ] T162 Perf: `ENGINE_STRETCH` / `engine.stretch` in `app/shared/engine/perf-catalogue.txt` (then `tembra_trace_names.h`) around one stretched prime;
  the `timeline` journey gains step 8e on both platforms (change the demo's tempo to 160, play four bars, change it back; watch
  `audio.starvation`, expected 0): `PERF/journeys/TimelineJourney.kt`, `IOSPERF/Journeys/TimelineJourney.swift`, `PerfMetrics.sectionsOf("timeline")`,
  `Metrics.sections(of: "timeline")`, `PIPE` catalogue and its pytest assertions, `specs/007-performance-pipeline/contracts/metric-catalogue.md`,
  `app/perf/README.md`; the baseline profile regenerated and committed (feature 008's rule: a journey changed).
  **2026-12-04**: done but for the baseline profile, which needs a physical Android device (none was attached).

### Verification and after the merge
- [ ] T163 Lanes and device verification on every attached target (`checkAndroidHost`, `checkIos`, `checkAndroidDevice`, `engineHostTest`, with
  `--warning-mode all`), quickstart §6 step 3 on a phone, a tablet and an iPhone and iPad (the tempo change over playback, the switch,
  an old project document), a release build installed on every target, screenshots of the clip menu with the row at compact and
  expanded widths and in phone landscape (FR-062); owner listening check at 90 and 160 BPM for artefacts on the demo's loops.
  **2026-12-04**: lanes, two Android emulators and the iPhone 18 Pro simulator done (`evidence/clip-tempo.md`); the release build is on the
  owner's iPhone, its UI test waits for the passcode (iOS asks for it after an update). Open: the listening check, a physical Android device, the iPad.
- [ ] T164 After the merge: the labelled performance session on every available device (`uv run tracepulse run --device pixel6|iphone14 --label
  clips-follow-tempo --rounds 5`; SC-014), `timeline` journey with `engine.stretch` and zero underruns and zero starvation on the
  reference devices; record it in the feature's verification notes.

---

## Phase 14: The metronome sheet's labelled rows (2026-12-05)

**Goal**: the owner's request (FR-039 amended 2026-12-05; `contracts/timeline-screen.md`, feature 010's `contracts/timeline-recording-ui.md`): the metronome sheet opens fully expanded and scrolls, every setting stands in a labelled row (label at the start, control at the end, wrapping at large fonts; only "Subdivision" read aloud, the other controls announce their own names), the count-in pill shows only its value, the style pill reads "None" when no style matches, and every dropdown takes the click sound pill's plain look (`MenuPillLook.Plain`) with the tempo row as tall as the others (44 dp).

- [X] T165 `MetronomeSettingsSheet` (`rememberBottomSheetState(initialValue = Hidden, enabledValues = setOf(Hidden, Expanded))`, as `SnapSheet` does; the deprecated `skipPartiallyExpanded` would break the warning gate), `CountInMenu`, `StyleMenu(placeholder)`, `TimeSignatureMenu(look)`, `MenuPill(look)`, `TimelineCopy` (`MetronomeSettingsSheetTest`, `TimeSignatureMenuTest`)
- [X] T166 Contracts: `contracts/timeline-screen.md`, feature 010's `contracts/timeline-recording-ui.md`; spec FR-039
- [X] T167 `audio.tembra.ui.timeline.*` (295 tests) and `audio.tembra.ui.metronome.*` on the iPhone 18 Pro simulator; `:shared:ui:compileAndroidMain` with no warnings; release builds on the desktop emulator, the iPhone 18 Pro and iPad mini simulators and the iPhone 14
- [ ] T168 Retake the metronome sheet captures (phone, tablet, phone landscape, large font) and check whether the fully expanded sheet clears the gesture handle at 360 dp (T154)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: no dependencies; T012 proves the toolchain before Phase 2.
- **Foundational (Phase 2)**: depends on Setup; blocks every story. The gates are T074 (host), T075 (simulator), T076 (device).
- **User stories (Phases 3–10)**: all depend on Phase 2. US1 is the MVP; US2 needs US1's screen skeleton (toolbar, headers); US3 needs US1's ruler and lanes; US4 needs US3's lane gestures; US5 needs US1's transport bar and US3's ruler pills; US6 needs US2's settings form; US7 needs only Phase 2 and US1's session wiring (it can run in parallel with US2–US6); US8 needs every screen.
- **Polish (Phase 11)**: depends on all stories; T130 (profile) after T125; T136 after everything.

### Within Each User Story

Tests first and failing → components (parallel) → ViewModel/intents → wiring → device check and screenshots.

### Parallel Opportunities

- Phase 1: T003–T011 in parallel after T001–T002.
- Phase 2 tests T013–T044 all in parallel; implementation groups in parallel: engine (T045–T047, T049 then T048, T050–T054), domain (T055–T061), seam (T062 then T063), data (T064–T065 then T066–T067), platform (T068), design system (T069); then T070–T073 in sequence.
- US1: T077–T080 parallel; T081–T085 parallel; then T086–T089.
- US7 can run alongside US2–US6 by a second worker.
- Polish: T126–T129, T132, T133 in parallel.

---

## Parallel Example: User Story 1

```bash
# Tests together:
Task: "TimelineViewModelTest (US1 cases) in UI_TEST/timeline/TimelineViewModelTest.kt"
Task: "TransportBarTest, TimelineRulerTest, TrackLaneTest, PlayheadOverlayTest, TimelineScreenTest in UI_UITEST/…"
Task: "ScriptedTransportTelemetry and StopAndLeaveDialogTest in UI_UITEST/…"

# Components together:
Task: "TransportBar and its parts in UI/transport/"
Task: "TimelineRuler, TempoPill, SignaturePill in UI/timeline/components/"
Task: "ClipPainter, TrackLane, TrackRow, TrackList, TrackHeader(Compact) in UI/timeline/components/"
Task: "PlayheadOverlay in UI/timeline/components/"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1 (Setup) and Phase 2 (Foundational) — the engine transport, the document, the session.
2. Phase 3 (US1): the demo plays with a truthful playhead on both platforms.
3. **STOP and VALIDATE**: quickstart §3, SC-001 to SC-003 recordings, the dialog and background checks.

### Incremental Delivery

US1 (play) → US2 (tracks and import) → US3 (ruler and zoom) → US4 (editing and undo) → US5 (metronome) → US6 (settings and effects placeholder) → US7 (library, can run in parallel from US2 onward) → US8 (adaptive proof) → Polish (journey, profile, docs, sessions). Each story is demonstrable on its own and never breaks the previous one.

### Parallel Team Strategy

After Phase 2: worker A on US1 → US3 → US4; worker B on US7 → US2 → US6; worker C on US5 after US1 and US3, then US8 and the perf journey.

---

## Notes

- [P] = different files, no dependency on an unfinished task.
- Every Gradle command goes through `gradle-run`; every Kotlin/Compose task through its routed skill.
- Commit after each task or logical group through the spec-kit hook; conventional messages.
- Research R5's MP3 verification (T003) is the one place a storage decision can still change; it touches `AudioDecoder` and `ProjectFolder` only.
- Never add pan, meters, a limiter, recording, effects fields or a second view: they belong to 010, 011 and later features.
- Follow-up outside this feature (analysis F23): the constitution's release-branch device smoke test (launch, open the demo project, press play, playhead moves) becomes buildable once US1 lands; it belongs to the CI work, not to these tasks.
