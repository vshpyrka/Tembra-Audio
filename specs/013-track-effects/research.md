# Research: Track and Master Effects (feature 013)

Phase 0 of the plan. Each decision has its rationale and the alternatives weighed. Code
references are paths under `app/` as read on 2026-11-11 at `c441639c`; line numbers will
drift. Library facts were fetched with Context7 the same day (the sources are named where
used). The spec was clarified on 2026-11-11: effects only; racks inside the track settings and
on a master screen; one card open at a time on phones; built-in presets; pause silences rings.

## R1. The rack is a section of the track settings form; the master's rack is one more nested screen

**Decision**: `EffectRackSection` replaces `EffectsPlaceholder` in `TrackSettingsForm`
(`ui/tracksettings/TrackSettingsForm.kt:105`), which both forms already share: the settings
screen under 840 dp (`TrackSettingsScreenContent`, the form in a vertical scroll above the
transport bar) and the inline row from 840 dp (`TrackSettingsInlineRow`, an item of the track
list's `LazyColumn`, `ui/timeline/components/TrackList.kt:144-153`). The master's rack is
`MasterEffectsScreen`, a nested Navigation 3 entry built on the settings screen's frame.
`ShellUiState.trackSettings` becomes `nested: NavKey?` holding `TrackSettingsKey(trackId,
section)` or `MasterEffectsKey`; `TembraNavDisplay` gains one `entry`; the callback chain
`NavigationShell → NavigationShellContent → TembraNavDisplay → DestinationContent →
TimelineScreen` gains `onOpenMasterEffects`.

**Rationale**: the owner's clarification (spec FR-001 to FR-005) and constitution v1.3.6.
The form is the one place both window forms already render, so the rack inherits the 840 dp
hand-off, the transport bar, the arm and the take rules without a new mechanism (FR-005 asks
the master's screen to follow the same rules, which a second entry of the same kind does by
construction). One nested slot instead of two keeps `back()` and `select()` as they are.

**Alternatives**: a `ModalBottomSheet` for the master's rack (scrims the transport bar, which
FR-005 needs usable); the master's rack inside the mixer sheet (a plot and six knobs do not
fit a 224 dp half sheet); a second optional field on `ShellUiState` (two fields that are never
both set).

## R2. One controller for both hosts; card state in a store that outlives the row

**Decision**: `RackController`, a plain class built by `TrackSettingsViewModel` and by
`MasterEffectsViewModel`, maps the project and the view state to `RackUi` and owns every
intent. `RackViewStore` (application scope, cleared when another project opens) holds the
open cards, the selected band and the screens' scroll per target. `RackLayout.from(width,
height)` decides columns, how many cards may be open and where the plot sits.

**Rationale**: the inline row is disposed when it scrolls out of the track list and its
ViewModel is re-pointed by `open()`; the 840 dp hand-off carries only `TrackSettingsDraft`
(name, label, gain). State kept in `remember` or in the ViewModel's own view state would be
lost on both (FR-006, FR-007). A plain controller keeps one ViewModel per screen (Principle
II) and one implementation of the intents.

**Alternatives**: a `RackViewModel` (a third ViewModel inside a screen that already has one);
view state in `ProjectSession` (a thousand-line class that should not learn about cards).

## R3. The curve toolkit is hand-written, pure Kotlin in `:shared:core`, over flat arrays

**Decision**: the mathematics lives in `audio.tembra.core.curve`: an immutable `Curve` and a
reusable `MutableCurve` over a `ByteArray` of segment kinds and a `FloatArray` of
coordinates, with the abilities of FR-040 as members and every per-frame call writing
`into:` a caller's scratch. Drawing, handles and the glide live in `audio.tembra.ui.curve`.
No dependency is added (contracts/curve-toolkit.md).

**Rationale**: the owner asked for "separate logic that can draw such curves"; `:shared:core`
is where logic without Compose or audio belongs, and feature 014's lanes will evaluate the
same curves in the model. Flat arrays keep a 120 Hz drag free of allocation. The one library
that models cubic curves for Compose, `androidx.graphics:graphics-shapes` 1.1.0, does not
fit: `Morph`'s only constructor takes two `RoundedPolygon`s, which must be closed and
contiguous; `Cubic.pointOnCurve` and its bounds are `internal`; nothing projects a point onto
a curve or reads a height at a position (class files of 1.1.0 in the Gradle cache; AndroidX
release notes through Context7). The primer's methods are a few hundred lines.

**Alternatives**: `graphics-shapes` (above); curves as lists of point objects (an allocation
per point per frame); the toolkit in `:shared:ui` (feature 014's model code could not use it).

## R4. Curves are drawn with a reused `Path`; a jump is a curve-space glide on one `Animatable`

**Decision**: each plot keeps one `Path` per curve in `remember` and rewrites it in the draw
lambda (`rewind`, then `moveTo` / `lineTo` / `quadraticTo` / `cubicTo` through
`PlotTransform`). A jump of the settings starts `CurveGlide`: an `Animatable<Float>` from 0
to 1 over `TembraMotion.standardDuration` with `standardEasing`, read in the draw phase; the
frame drawn is `CurveMorph.at(progress)` for the curves and a linear blend for points, bars
and markers. A new jump prepares a morph from the frame then on screen. While a control of
the card is held, and under reduce motion, the plot snaps. Handles are `CurveHandle` boxes
placed with `offset { }`.

**Rationale**: `Path.rewind()` "clears any lines and curves from the path but keeps the
internal data structure for faster reuse" and state read in `drawBehind` or `drawWithContent`
skips composition and layout (Compose graphics documentation, Context7). `Animatable` is the
API for interruption: a new `animateTo` continues from the current value
(`compose-animations`; the pattern of `TapTempoButton.kt:91`). The glide is in curve space
because a jump may change a choice (Tube to Clip, Bell to Low cut) for which there is no
setting in between, and one mechanism then serves presets, chips, resets and undo (FR-044).
`TembraMotion.effectiveDuration` already folds the platform's `MotionDurationScale` in
(`ui/theme/TembraMotion.kt:12-21`).

**Alternatives**: interpolating the settings and rebuilding the curve each frame (undefined
for choices); `animate*AsState` (cannot start from an in-between shape); drawing handles on
the canvas and hit-testing them (no focus, no semantics per handle; `compose-focus-navigation`
asks for a focusable surface).

## R5. Racks run before the strip on a stereo scratch; the strip keeps the source's pan law

**Decision**: in `renderSegment` a track with a rack that sounds writes its clip (or zeros)
to a stereo scratch, the rack processes it in place, and `TrackStrip::processStereo` applies
the two ramps with the law of the source: constant power per side for a mono source, balance
for a stereo one. A track without a sounding rack takes today's path untouched. The master's
rack runs on the bus buffer between the sum and the master gain; `MasterBus::finish` is split
for it. The click stays after the clamp (contracts/engine-c-abi-v9.md, renderer rules 1, 4).

**Rationale**: today the law is chosen by the clip's channel count inside
`TrackStrip::process` (`engine/src/mixer/track_strip.cpp:40-56`): mono is duplicated with the
constant-power law, stereo uses balance. If a stereo rack output were handed to the strip as
"stereo", a mono guitar panned left would drop by up to 3 dB the moment an equaliser was
added. Applying the mono law's side gains to the two channels of a rack fed by a mono source
gives exactly the old result for anything the rack leaves centred. The untouched path makes
"a project without effects is bit-exact" a test. `MasterBus::finish` multiplies and clamps in
one loop into `out` (`master_bus.cpp:18-30`), so it must be split; the click is added after
it (`transport_renderer.cpp:481-494`) and so passes no effect (FR-010).

**Alternatives**: mono racks for mono tracks (half the cost, but every effect in two
variants and a reverb that cannot widen a mono track, FR-031); racks after the fader (a
compressor would then react to the fader).

## R6. Tracks ring out; the monitored input joins its track; effects are pooled and retired

**Decision**: (a) a track with no active clip is still processed with zeros until its rack
is idle. (b) The monitored input is added to the armed track's scratch before its rack
instead of going to the bus through `MonitorStrip`. (c) `EffectPool` (host side, under a new
`EngineCore::effects_` mutex) creates and prepares effects off the callback; a `RackTable`
value (65 targets × 8 slot numbers) is published through a `TripleBuffer`; a destroyed effect
is freed two rendered blocks after the callback last saw it. (d) The callback applies a new
table by ramping the leaving and moved effects out, adopting the order, and ramping the
entering and moved ones in.

**Rationale**: (a) `renderSegment` only advances the strip of a track without an active clip
(`transport_renderer.cpp:203-206`), which would cut a reverb at the clip's end. (b)
`renderMonitor` sums the input straight into the bus, following the armed track's gain and
audibility only (`:135-142`); FR-054 asks for the track's effects, fader, pan, mute and solo.
The input now also follows the track's pan, which it did not in feature 010. (c) The engine
has no command queue; structure reaches the callback as values in triple buffers and heap
objects are retired by `retireSourceLocked` / `sweepRetiredSourcesLocked`
(`engine_core.cpp:928-945`); the callback never frees. A mutex of its own keeps rack edits
from waiting behind `commands_`, which record-stop holds for up to a second (012 research
R4). (d) A presence ramp per effect makes add, remove, move and the switch one mechanism and
keeps the others' reverb tails alive, where cross-fading two whole chains would need every
effect's state twice (FR-051).

**Alternatives**: processing all 65 racks every block (64 × 8 slots of silence); a retire
queue from the callback (a second mechanism); running old and new chains side by side for a
cross-fade (state duplicated).

## R7. Settings travel over a per-effect block of atomics with a version, never a lock

**Decision**: 520 `EffectParams` blocks (24 atomic floats, the switch, a version that is odd
during a multi-value write, a generation) live for the engine's life; a handle is a slot and
its generation. Setters store and return; the callback copies a block whose version is even
and changed, once per render block.

**Rationale**: a knob drag calls the engine on the main thread sixty to a hundred and twenty
times a second; feature 012 found the mixer's old path waiting behind a mutex and moved to
`MixParams` atomics (`engine/src/mixer/mix_params.h:31-38`). A triple buffer allows one
writer; atomics allow any thread. Permanent blocks mean a late setter can never touch freed
memory, and the generation refuses a stale handle. The latest value is the only one that
matters, so no queue is needed; the odd-even version gives a preset's 24 values to the
callback as one set.

**Alternatives**: the `effects_` mutex for settings (a drag waiting behind a create);
pointer-chasing to the effect's own block (a use-after-free window on destroy).

## R8. Equaliser: cookbook biquads, `double` state, the plot from the same coefficients

**Decision**: one or two transposed direct-form II biquads per band from the Audio EQ
Cookbook; Butterworth sections for the cuts (one at 12, two at 24 dB per octave); `double`
state; coefficients interpolated linearly toward a new target. Kotlin computes the same
coefficients and the exact magnitude at 241 frequencies plus the bands' own, and draws
through them (contracts/effect-dsp.md).

**Rationale**: the project's research names "RBJ biquad cookbook for filters"
(`docs/DAW-App-Research-Report.md` §8) and the analysed apps build 12 and 24 dB cuts from
second- and fourth-order sections. Because the plot evaluates the digital filters it draws
what is heard, including the warping near 20 kHz (SC-003). Single precision loses accuracy
below 100 Hz at 48 kHz; `double` state costs nothing on arm64. Stable biquads form a convex
set in `(a1, a2)`, so a linear path between two stable filters stays stable. Twenty-four
points per octave plus each band's frequency keep the interpolation error of a `Q = 12` peak
under 0.2 dB.

**Alternatives**: reusing the tuner's or the click's biquads (private, other forms, one on
the analysis thread); a state-variable filter (smoother under fast sweeps but its response
would need its own derivation for the plot).

## R9. Compressor: feed-forward in the log domain; the knee is a quadratic segment

**Decision**: the static curve of the DSP contract (identity, a parabola across the knee,
the ratio's line) on the stereo-linked peak in dB, the reduction smoothed with attack and
release one-poles, make-up added; no look-ahead. The plot draws line, quadratic Bézier, line.

**Rationale**: the textbook design (Giannoulis, Massberg, Reiss, "Digital Dynamic Range
Compressor Design", JAES 2012) is zero-latency and its knee is a second-order polynomial in
dB, which a quadratic Bézier segment with its control point at the threshold reproduces
exactly: the curve on screen is the gain computer, not a picture of it (FR-037). Linking the
sides keeps the image still (FR-028).

**Alternatives**: look-ahead (latency against FR-052); an RMS detector (slower meter, no
gain for a first version).

## R10. Distortion: a saturator made of lines and parabolas, level-held, four times oversampled

**Decision**: the DSP contract's `S`: per side a line, a parabolic knee and a flat ceiling,
with softness and asymmetry per character growing over the first quarter of Drive; a level
factor that pins the −12 dB peak; 4× oversampling with two linear-phase half-band stages and
the dry path delayed by the same whole number of frames `L` (at most 12); the shaper skipped
at Drive 0.

**Rationale**: every piece of `S` is a line or a quadratic segment, so the transfer curve is
drawn exactly and the handle on it is the sound's own curve (the owner's wish: Bézier curves
used to configure the effect). The level factor satisfies FR-023 (−0.5 to +2.5 dB at −12 dB
over the Drive range, computed in the oracle) and makes Drive change the character rather
than the loudness. Hard corners alias; the research names oversampling. Linear-phase stages
with a delayed dry path keep Mix free of comb filtering and make Drive 0 a pure delay of `L`
frames (FR-023's "unchanged").

**Alternatives**: `tanh` (not an exact curve, and not the identity at Drive 0);
anti-derivative anti-aliasing without oversampling (its half-sample average costs 12 dB at
20 kHz); minimum-phase oversampling (no fixed latency, but a phase shift that combs with the
dry signal unless the mix moves into the oversampled domain).

**Flag for `/speckit-analyze`**: `L` is at most 0.25 ms and uncompensated. SC-006's rack of
five (one distortion) is within its 1 ms; a rack of five or more distortions is not.

## R11. Reverb: a feedback delay network with per-line absorption; exact zeros when it has died away

**Decision**: pre-delay, four all-pass diffusers, eight delay lines with a Householder
feedback matrix and one one-pole absorption filter per line designed from Decay and from the
highs' decay; the diffusers' direct path in the wet output. An idle gate fades to exact
zeros after the ring time plus half a second.

**Rationale**: the research offers "feedback-delay-network or Freeverb-style reverb"
(`docs/research/kmp-architecture-tools.md` §9.6). With absorption gains computed per line
length, every line decays at the rate Decay names, so the plot's end point is the measured
60 dB time (SC-003, within 15 %), and Damping becomes a second decay time the plot can draw.
Freeverb's fixed combs give neither. A recursive filter never reaches zero by itself; FR-055
and SC-008 ask for exact silence, and an idle effect that is skipped is also what lets
twenty-six effects fit the budget.

**Alternatives**: Freeverb (decay not settable in seconds); convolution (an FFT library and
latency).

## R12. Delay: interpolated lines with a gliding time; the engine follows the tempo itself

**Decision**: two 6.2 s lines read with linear interpolation at a time smoothed over 60 ms;
feedback through a one-pole low-pass; ping-pong by cross-feeding. In time with the project,
Kotlin sends the note value in beats and the engine multiplies by its frames per beat every
block.

**Rationale**: a smoothed read position slides the echoes instead of clicking when the time
or the tempo changes (FR-036). The renderer already holds the tempo (`tempo_`,
`transport_renderer.h:213`, refreshed per block), so a tempo change needs no call and
Principle V's "converted through the tempo map at render time" holds. 6.2 s covers the
longest case (a half note in a signature of eighths at 40 BPM). `reset()` moves a watermark
instead of filling 2.4 MB on the callback.

**Alternatives**: Kotlin sending milliseconds on every tempo change (works, but the document
value and the sound could disagree for a block and every delay needs a call); cross-fading
two read heads (no pitch slide, twice the reads).

## R13. Numbers: flush denormals for the callback, guard the output, grow the health struct

**Decision**: `FlushDenormals` sets flush-to-zero and denormals-are-zero around
`EngineCore::onRender` and restores them. After the master's rack a block with a value that
is not a number is replaced by zeros, every rack is reset and `broken_output` is counted;
the existing clamp bounds the rest. `tembra_audio_health` grows from 56 to 64 bytes.

**Rationale**: the engine sets no floating-point mode today and x86-64 is a shipped ABI;
feedback tails decay into denormals that cost a hundred times a normal multiply
(`docs/DAW-App-Research-Report.md` §8). The guard is the cheap, certain half of FR-055; the
fuzz test is the other half. The health struct has no padding left
(`engine/include/tembra_engine.h:187-202`), so the counter and a reserved word are appended
and the two size assertions move.

**Alternatives**: a tiny offset added in every feedback path (per effect, easy to forget);
`-ffast-math` (changes the arithmetic of the whole engine).

## R14. Pause freezes the racks; a seek while stopped resets them

**Decision**: nothing changes at pause: the 5 ms release still fades the mixed output and
the stopped transport still writes zeros without processing tracks, so the racks' state
stands still and play continues the rings. A seek that arrives while stopped sets a flag that
resets every rack before the next block; a seek during playback resets nothing.

**Rationale**: the owner's answer (spec FR-053) and feature 009's 10 ms promise, which the
existing release already keeps (`transport_renderer.cpp:441-469`). Freezing is free, and it
is why a paused project uses no power.

**Alternatives**: processing racks while stopped so tails ring (the owner chose silence).

## R15. Readings: eight watch slots, one seqlock record, drawn per frame

**Decision**: a card that shows live readings asks the session for a slot;
`tembra_effects_watch` names the effect; the callback writes its deepest reduction and input
peak per block into one 80-byte record; the card's draw lambda reads it once per frame time
through `EffectTelemetry`; a 10 Hz mirror serves semantics.

**Rationale**: the mixer's pattern, unchanged (`MixTelemetry`, `rememberFrameTick`,
`MixerSheet.kt:191-197`, `MixerLevelMirror`): Principle II forbids `StateFlow` for it. Only
open compressor cards need readings and a phone shows one; eight slots cover a tablet's
grid. A ninth card simply has no marker.

**Alternatives**: readings for every compressor in the mix record (a 520-entry record no
one reads).

## R16. The document gains two fields at version 1; an unknown effect is kept as it was read

**Decision**: `Track.effects` after `pan` and `Project.masterEffects` after `countIn`, both
with defaults; `CURRENT_VERSION` stays 1. `EffectSerializer` decodes an effect as a
`JsonObject`, maps the five known types and keeps anything else in `UnknownEffectSettings`.
Ranges are the validator's and the editor's, never a constructor's.

**Rationale**: `pan` and `countIn` were appended without a version step (012 research R7;
`core/project/ProjectDocument.kt:16`). A sealed hierarchy with the default discriminator
would throw on an unknown `type` and the codec turns any such exception into a document that
cannot be opened; a throwing `init` does the same (`ProjectDocumentCodec.kt:33-63`). FR-038
asks for the opposite, so the serializer is written by hand, and rule 3 of 009's document
contract ("unknown content is not preserved") gets its one exception. `:shared:core` already
exposes `kotlinx-serialization-json`, so `JsonObject` adds no dependency.

**Alternatives**: a version step with a migration (nothing to migrate: the default is the
empty rack); dropping unknown effects (a project opened once by an older build would lose
them on the next save).

## R17. Seven edits, two of them for settings; an undone step is named from the two documents

**Decision**: the edits of the session contract. `AdjustEffect` (a continuous gesture)
coalesces with the previous adjustment of the same effect until the group closes;
`SetEffectSettings` (a chip, a preset, a reset) never does. `ProjectChange.between` names an
undone or redone step by comparing the two snapshots.

**Rationale**: the session coalesces by the last edit's type and key
(`ui/session/ProjectSession.kt:814-821`) and has no begin and commit; two types let that
`when` tell a drag from a click without a flag, as `SetGain` and `SetPan` already rely on
`closeEditGroup()` at release. The history stores whole documents and no edit
(`core/project/EditHistory.kt`), so the message of FR-015 comes from a pure comparison and
the history stays as it is.

**Alternatives**: one settings edit with a `continuous` flag (a Boolean the three `when`s
would have to read); labels stored beside each snapshot (a second list to keep in step with
capacity, undo and redo).

## R18. The session keeps the engine in step by edit, by bind and by difference

**Decision**: `EffectsEngineSync` (session contract): fast paths per edit, a full push when a
transport is bound, a re-send of racks after the arrangement moves indices, and a difference
of two documents for undo and redo. Calls are synchronous; only the bind's many creates run
on the blocking dispatcher, inside the existing bind.

**Rationale**: `applyToEngine` is driven by the edit's type and there is no diffing mapper
(`ProjectSession.kt:705-716`); the engine forgets everything when a transport opens (pans
are re-pushed at `:568-580`); `restore` re-pushes after undo (`:773-786`). The rack follows
the same three paths. A create allocates and touches at most 2.4 MB, under a millisecond,
and takes a mutex no long call holds, so one edit may run on the main thread; a project with
forty effects may not, hence the bind off it (the cost test of the session contract proves
both).

**Alternatives**: a reconciling coroutine that makes the engine match the document
asynchronously (an ordering problem between a create in flight and the next drag, for a
millisecond's gain); suspending setters (the edit path is synchronous by design).

## R19. Three implementations of the mathematics, one oracle; effects compiled optimised

**Decision**: `tools/effects_oracle.py` states the formulas and the presets;
`tools/make-effect-fixtures.py` writes a C++ header and a Kotlin test file from it; Kotlin
tests hold the plot to the oracle, Catch2 tests hold the rendered sound to it. The effects'
sources are built at `-O2` in every configuration and timed by `effect_timing_test`.

**Rationale**: SC-003 compares a Kotlin curve with a C++ sound, and Kotlin tests must not
link the engine (Principle III). A third statement of the same formulas, in the language the
repository already uses for measurement scripts, gives both sides one expected table and a
readable reference. `engineHostTest` passes no build type
(`shared/engine/build.gradle.kts:73-105`), so a timing test of unoptimised per-sample code
would measure nothing, and a debug app with five effects would crackle on a slow phone for
the same reason.

**Alternatives**: a Kotlin test reading a file the C++ tests wrote (couples two lanes);
golden numbers typed by hand; a second optimised test executable (the source property is one
line).

## R20. One knob for every setting: `Knob`, grown from `PanKnob` on `Fader`'s model

**Decision**: `Knob` in `ui.designsystem` over a 0…1 travel with `step`, `page`, `home`,
`origin` and a `PerfSection`; `PanKnob` becomes its caller. `KnobField` adds the name and the
value.

**Rationale**: `PanKnob` is typed to `Pan` throughout (`ui/designsystem/PanKnob.kt:62-71`);
`Fader` with `FaderScale` already shows the generic shape and animates its double-tap return
(`Fader.kt:66-90`). The spec keeps one control for every continuous setting (FR-018); the
gestures, keys, hover, focus ring and semantics are then written once and the pan knob's
tests guard the refactoring.

**Alternatives**: a second, effect-only knob (two rotary controls to keep alike); sliders
(the design's phone screen mixes three controls; the spec chose the knob).

## R21. Doors: the track menu's entry, `e`, the master strip's button, the mixer window's bridge

**Decision**: `TrackMenu` gains "Effects" (reading "Effects · N") at its three call sites;
`ShortcutAction.TrackEffects` on `e`; `TimelineViewModel.openTrackEffects` selects the track
and either expands it inline and closes the mixer sheet, or asks the shell for
`TrackSettingsKey(id, Effects)`. `FxButton` replaces the master strip's 36 dp spacer row
(`ui/mixer/MasterStrip.kt:69-70`). `WindowCapabilities.openMasterEffects()` serves the mixer's
own window.

**Rationale**: FR-057 to FR-060. `e` is free in the Timeline scope
(`ui/shortcuts/ShortcutCatalogue.kt:27-46`). The spacer exists to line the master's fader up
with the strips' Solo and Mute, so a 36 dp button there costs the fader nothing (by the
layout's arithmetic 128 dp of throw remain at the smallest half sheet; `MasterStripTest`
asserts `MinThrow`). The sheet lies over the whole lanes box
(`TimelineScreenContent.kt:230-231`) and would hide the inline row (FR-058). The mixer's
window has no navigation; its callbacks are inert copies, so the button there needs the one
bridge the windows share.

**Alternatives**: a 44 dp button (the fader falls to exactly its minimum, below it at larger
fonts); a button on every strip (the owner's answer names the master's only).

## R22. Nested screens get their own messages, undo buttons and the four chords

**Decision**: the settings screen and the master's screen each gain a `SnackbarHost` fed by
their ViewModel's own messages (removed with Undo, undone and redone steps, the overload
notice); the inline row forwards its messages to the Timeline's host. Both screens show Undo
and Redo in the section's header and handle undo, redo, play and skip-to-start through the
shortcut catalogue. The overload notice is a flag in `SessionState`, shown once. The
removal's "Undo" is good while the removal is the project's latest step: any host, the
Timeline's included, takes the message down when another step becomes the latest
(amended 2026-11-23, the review's 6-1).

**Rationale**: the session's message channel has one consumer, the Timeline
(`ui/timeline/TimelineScreen.kt:44-56`); a nested screen has no host today and its messages
would wait for the user to go back. With the Timeline's entry out of composition its
shortcut registration is gone too, and FR-015 asks for undo by keyboard wherever a rack is
edited. A flag, unlike a message, can be shown by whichever screen is in front.

**Alternatives**: sharing the session's channel (each message reaches one collector at
random).

## R23. Instrumentation in the existing families; a seeded load project

**Decision**: nine sections and two counters in the `timeline`, `engine` and `counter`
families; twenty-three anchors; the `effects` journey with a second phase that opens a
project built by `EffectsLoadProjectSeeder` from a launch argument
(contracts/perf-instrumentation.md).

**Rationale**: a family is an enum entry in Kotlin and a list in the pipeline; the rack is
part of the Timeline's screens, so its sections are the Timeline's. `engine.rackProcess`
cannot be a trace scope in the callback (the poison list); it is measured in the host test
and the sessions read the callback load instead. The stress project already arrives by a
launch argument and a seeder (`ui/projects/StressProjectSeeder.kt`), which is the cheapest
way to give a journey 26 effects without 26 taps.

**Alternatives**: an `effects` family (seven files for a label); building the load project
by the driver (minutes per iteration).

## R24. The gallery is a second developer view

**Decision**: `DeveloperView.CurveGallery("curve-gallery")` and one more branch in
`DeveloperViewScreen` (curve contract §C).

**Rationale**: the token preview's mechanism (`ui/devtools/DeveloperView.kt`,
`MainActivity.kt:56-60`, `ContentView.swift:12`) is debug-only on both platforms and already
tested; FR-042 names it.

## R25. No token is added; six glyphs are

**Decision**: the UI contract's colours from `DawColors` and the Material scheme as they
are; `bolt`, `equalizer`, `compress`, `waves`, `repeat`, `power_settings_new` through the
fetch script.

**Rationale**: `DESIGN.md` already gives lavender to "automation curve lines, frequency
nodes" and the grid tints to measurement overlays; a new `DawColors` entry would have to
match `theme.json` (`ThemeJsonParityTest`). The design's rose on some cards is not followed
(spec, design table).

## R26. Skills are contracts per package; the thread audit continues feature 012's

**Decision**: contracts/skills-and-audit.md: the owning skill and the rules per package, a
review task per phase with `evidence/skill-review.md`, and the five-part thread audit
extended to the effect calls.

**Rationale**: Principle VIII binds the plan's choices and asks a plan that adds public
composables to name their contracts; the mixer's audit established that engine calls from
the main thread must be bounded, and this feature adds nine.

## R27. Verification on every target; presets by ear; the documents that follow

**Decision**: the lanes, the release build and the screenshots on every target the
repository knows (quickstart §2), each skipped target named; no emulator is created (the
owner's rule of 2026-11-10). The presets' values are tuned with the owner as a design
iteration after the first build. Tasks carry the amendments the spec lists: specs 002, 009,
010 and 012; 009's document contract; `docs/research/kmp-code-architecture.md` (the `Effects`
and `EffectDetail` keys); the `hostsTransport` comment in `Destination.kt`; `engine/README.md`;
`app/README.md`; `DESIGN.md` and the Stitch project; `CLAUDE.md`'s command list (the fixture
tool, the gallery's argument).

**Rationale**: the constitution's definition of done and the owner's standing rules; the
amendment v1.3.6 named these follow-ups.

## R28. Dependencies

**Decision**: none added. Used as they are: Kotlin 2.4.21, Compose Multiplatform 1.12.2,
Navigation 3 1.2.0, lifecycle 2.11.0, Metro 1.5.1, kotlinx.serialization 1.12.0,
kotlinx.collections.immutable 0.5.2, coroutines 1.11.0, Catch2 3.16.0; the engine's
`TripleBuffer`, `Seqlock` and `GainRamp`.

**Rationale**: Principle VI. The DSP is the project's own work written from published
methods (the Audio EQ Cookbook; Giannoulis, Massberg and Reiss; Jot's absorption filters;
the Bézier primer), so the licence inventory gains no entry (FR-071).
