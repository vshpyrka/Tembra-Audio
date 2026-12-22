# Research: Drum Sequencer (feature 014)

Phase 0 of the plan. Every decision below was taken from the code as it stands on
`014-drum-sequencer` at `169c51f3` (cut from `main` at `b66907f0`), read on 2026-12-07 and
2026-12-08, and from the sources named in each section. Library facts: Context7 returned nothing
on Compose haptics in the three commands the project rule allows (no quota error), so R21 rests
on the Compose UI 1.13.0 iOS klib in the Gradle cache and the Android SDK's `api-versions.xml`,
read locally; no other library question arose, because no dependency is added (R28).

Paths are relative to `app/` unless they start with `specs/`, `design/` or `docs/`.

## R1. What the code offers and what stands in the way

**Decision**: build on five existing mechanisms and add two.

| Need | What exists | Verdict |
|---|---|---|
| Sample-accurate events from beats | `TransportClock::frame` is the only position; `TempoMap::beatsToFrame` rounds once; `renderPlaying` already cuts a block at clip edges and at the pre-roll's end | Reused: hits are computed per segment from absolute beats (R6) |
| A track's signal through rack, strip, meter, bus | `renderSegment` writes a clip to `clipScratch_`, then rack and strip | Reused: a drum track's voices are written where a clip's frames are (R6) |
| Host to callback without a lock | `TripleBuffer<ArrangementSnapshot>` (about 74 KB), `MixParams` atomics, `SpscFifo` | Reused: one more triple buffer and one more fifo (R6, R10) |
| One-shots in memory | the click's `ClickSet` and two voices with a 3 ms raised-cosine release; `WavDecoder`, `SoundResampler` | Reused as the pattern for kits and voices (R7, R8) |
| Objects the callback may hold | retired and freed two rendered blocks later | Not reused as it stands. A kit's samples are never freed while the engine lives (R8), so nothing of theirs is retired. The repeat's heads are given back explicitly (R11): the callback may read from one for a whole pass, so it returns the pointer through a fifo when it names it nowhere, and the builder frees it |
| A one-shot beside an open transport | none: `previewClick` and `playSample` return `TEMBRA_ERR_STATE` in the `TRANSPORT` state | **Added** (R10) |
| A loop, cycle or wrap | none anywhere in transport, clock, renderer, clip source or streamer | **Added** (R11) |

**Rationale**: the engine's own rule (`transport_renderer.h`: "no allocation, lock, I/O or
tracing here … every loop is bounded by the block size and the arrangement's fixed capacities")
is met by fixed tables and fixed voices; nothing new is invented where a proven piece exists.

**Alternatives**: a separate drum engine beside the transport (two clocks to keep in step, the
drift FR-051 forbids); rendering patterns to audio files and playing them as clips (an edit
would take a render and a prime, far outside FR-041's 50 ms, and FR-075 excludes turning a
pattern into audio).

## R2. A drum track is a `Track` with one new optional field, `drums`

**Decision**: `Track` gains `drums: Drums? = null`, appended after `effects`. `Drums` holds the
kit (a wire name, kept when unknown), the swing, the eight sounds' settings and the track's
pattern clips. A drum track's `clips` list is always empty; the editor and the validator hold
FR-012. `PatternClip` has `id` (a `ClipId`, in the one id set of tracks, clips and effects),
`startBeats`, `lengthBeats`, `offsetBars`, `name` and its own `pattern`.

**Rationale**: `Clip` requires `assetId`, `offsetFrames`, `lengthFrames` and `tempo`; sixteen
main files and both engine actuals read them; the codec's raw pass `withClipTempos` writes a
`tempo` into every object of a track's `clips`; `ProjectValidator` reports `MissingAsset` for a
clip without one; the format has no polymorphism. A second list leaves all of that untouched,
and a project without drums encodes byte for byte as today. Everything a drum track shares with
an audio track (name, label, colour, gain, pan, mute, solo, rack, order, the mixer strip) needs
no change at all, which is FR-009.

**Alternatives**: a sealed `Clip` (changes every clip's JSON or needs a serializer that sniffs
content, and every reader of `assetId`); a sealed track kind replacing `clips` (breaks the wire
shape of every existing document); a top-level `drumTracks` list (breaks the one track order).
The cost of the choice, a nullable field instead of a closed type, is in Complexity Tracking #4.

## R3. The document carries the lowest format version that can hold it (FR-063)

**Decision**: `ProjectDocument.CURRENT_VERSION` becomes 2. `encode` writes `formatVersion: 2`
when any track has `drums` and 1 otherwise (`ProjectDocument.versionOf(project)`). A version 1
document is read through an identity migration step 1 → 2.

**What a version of the app from before this feature does**, established from
`ProjectDocumentCodec.decode`: it refuses any `formatVersion` above 1 with `DocumentTooNew` and
lists the project as unavailable ("saved by a newer version of the app"); it never opens it and
never saves over it. Had `drums` been added at version 1, `ignoreUnknownKeys = true` would drop
it on read and the next autosave would write the track without it, as an ordinary empty audio
track: the silent loss FR-063 forbids.

**Rationale**: FR-062 and SC-009 require that a document from before this feature "opens, plays
and saves exactly as before"; with the version chosen by content that holds to the byte, the demo
golden and `specs/009-timeline-arranger/fixtures/demo-project.json` do not change, and an earlier
version still opens every project that has no drums.

**Alternatives**: version 2 for every document (an earlier version would lose access to every
project the new one saves, drums or not); staying at version 1 (silent loss); keeping unknown
content whole as feature 013 does for an unknown effect (protects only versions that already
have that code, which the versions in question do not).

## R4. A hit's place is a step number

**Decision**: a pattern stores `bars` (1, 2 or 4) and its hits as (sound, bar, step) → level,
where a step is a whole number of sixteenth notes from the bar's first, 0 to 19 (twenty is the
5/4 bar, the longest), whatever the signature is at the moment. In memory a persistent map; on
the wire, per sound, one string per bar with one character per step (`.` empty, `s`, `n`, `a`),
written by a hand-made serializer as `EffectSerializer` is. A clip's start and length are doubles
in beats of the signature's unit, like every clip's; its offset into the pattern is a whole number
of bars (`offsetBars`), because every offset comes from a cut at a bar line (FR-022) and a count
of bars, like a step, means the same after a change of signature.

**Rationale**: FR-028 keeps hits "counted from that bar's first step" across a signature change,
and the beat's unit changes with the signature (a sixteenth is 0.25 beat in 4/4 and 0.5 in 6/8,
`GridSize.beatsOf`). A step number is exact, needs no rewrite on `SetTimeSignature`, and a hidden
hit is simply a step at or beyond the bar's current count. A sixteenth note is a quarter of a
quarter note: the place is musical time, never frames or seconds (Principle V). A full four-bar
pattern is 32 short lines of JSON instead of 3 840.

**Alternatives**: a double in beats of the signature's unit (rewritten on every change of unit,
compared as floats); one JSON object per hit.

**Settled 2026-12-08** (was flagged for `/speckit-analyze`): the analysis found that this broke
the constitution as it stood ("a pattern's hits are stored in beats"), and that a step is not a
fixed fraction of a beat, by this section's own rationale. The owner chose the counts: the
constitution was amended to v1.6.0 (Principle V names a pattern's bar and step and a clip's
offset in bars as the one kind of position stored as a count) and FR-062 now says the same.

## R5. Thirteen new edits, three reused

**Decision**: new `ProjectEdit`s, one file each in `core.project`: `AddDrumTrack`,
`AddPatternClip`, `DuplicatePatternClip`, `SetPatternClipLength`, `SetHit`, `PaintHit`,
`SetPattern`, `SetPatternLength`, `SetKit`, `SetSwing`, `SetSoundGain`, `SetSoundMuted`,
`SetSoundSoloed`. `MoveClip`, `SplitClip` and `DeleteClip` are reused: the clip id decides
whether the audio rule or the pattern rule applies. `PaintHit` is "the same change as `SetHit`,
made by a continuous gesture", exactly as `AdjustEffect` stands to `SetEffectSettings`, so that
the session can coalesce a drag into one undo step; `SetSwing` and `SetSoundGain` coalesce as
`SetGain` does. Fill, Clear and a Beat are pure functions on `Pattern` whose result travels in
`SetPattern`.

**Rationale**: `ProjectSession.coalesces` and `applyToEngine`, `ProjectEditor.apply` and
`EffectsEngineSync.apply` are exhaustive `when`s without `else`; every new type costs four
branches, so the list is kept to the distinct rules. Timeline's gestures (`onMoveClip`,
`onSplit`, `onDeleteClip`) stay as they are for both kinds of clip. `ProjectChange` gains
`PatternChanged` and `DrumSettingChanged`, so that a step not on show can be named (FR-061).

**Alternatives**: one edit per menu entry (fill, clear, beat: three more types and twelve more
branches for one rule, "replace the pattern"); separate move, split and delete edits for pattern
clips (duplicated callbacks through Timeline).

## R6. The engine schedules hits from absolute beats, one table per publish

**Decision**: a `tembra_drum_table` of 52 504 bytes: per track (64) whether it is a drum track,
a token, the kit, the swing, eight linear gains and an audible mask; up to 256 pattern clips,
each with its track, start, length and offset in beats, its bars and 4 × 20 step words (two bits
per sound); the grid's steps per bar and beats per step; a version. It is published whole through
a `TripleBuffer`, as the arrangement is, and taken once per block. For each segment
`renderPlaying` cuts, and each pattern clip that overlaps it, the callback computes the steps
whose frame `tempo.beatsToFrame(beat)` lies in `[a, b)` and hands them to the track's voices as
at most 32 events with their offsets; the voices are written to `clipScratch_` as one mono
channel, and the track continues on the path of a mono clip (rack, strip with the constant-power
law, meter, bus).

**Rationale**: beats are always derived from the one frame counter, so a hit computed from its
absolute beat (the clip's origin plus whole multiples, never a running sum) cannot drift however
long the project plays or repeats, and the same double-precision arithmetic, compiled without
floating-point contraction, gives the same frames on both platforms (FR-051). A publish costs one copy of 52 KB
on the host (the arrangement's is 41 KB today); the callback sees an edit at its next block
(FR-041). The table carries its own grid, so a change of signature cannot leave the hits on one
grid and the bars on another for a block.

**Alternatives**: appending the drums to `tembra_arrangement` (changes a revision-11 struct and
re-sends 41 KB, re-sorts and invalidates the streamer on every step tap); one atomic per step
(no consistent view when a whole pattern is replaced); a queue of scheduled hits filled by
Kotlin (Kotlin on the timing path: Principle I).

## R7. Voices: two per sound per drum track, fixed

**Decision**: every track owns 16 voice states, preallocated for all 64 tracks (a voice is a
sample pointer, a position and three ramps). Per sound: the sounding instance and one releasing
instance. A re-hit moves the sounding instance to the releasing slot with a 3 ms raised-cosine
release and starts at position 0 (FR-047 "start again without a click"); a Closed Hat releases
the Open Hat of its track the same way. Levels are gains: Accent 1.0, Normal 0.631 (−4 dB), Soft
0.251 (−12 dB) (FR-026). A sound's level and its mute or solo are two targets per sound, each
with a 10 ms ramp (FR-048's 20 ms). A sounding voice keeps its sample to the end when the kit
changes; new hits take the new kit (FR-045, no click). The track's token releases its voices
when another track takes its index (a move or a deletion).

**Rationale**: it is the click's own voice rule (`MetronomeRenderer::startVoice`) per sound, so
no voice is ever stolen and nothing is allocated; "sounds overlap and none is cut off" holds
between sounds, and the highest count a counter can read is 16 per track. Voices ring past a
pattern clip's end, as a rack rings past an audio clip's: FR-016's "stop at the clip's end" is
read as "no hit begins at or after it".

**Alternatives**: a shared pool with stealing (a cymbal cut by a busy hat line); unlimited
overlap of one sound (unbounded at 240 BPM with every step filled).

## R8. Kits are bundled 48 kHz mono 16-bit WAV one-shots, loaded on first need

**Decision**: 32 files under `shared/ui/src/commonMain/composeResources/files/kits/<kit>/
<sound>.wav`, read with `Res.readBytes` behind a `DrumKitSource` interface (as
`DemoAudioSource` is) and handed to the engine as bytes by `tembra_drum_sound_load` (the
tuner's `loadSample` precedent: a resource inside an APK has no path). The engine decodes with
`WavDecoder` and keeps the four kits at 48 kHz for its own life; a transport that opens at
another rate gets a set at that rate, resampled once with `SoundResampler` as a custom click
sample is, and kept as well. They are loaded at the first of three moments: a project with a
drum track opens, Pads comes on show with a project open, or the first drum track is added. The
session holds Play of a project with a drum track while the load runs (a project without one
never waits) and sends no tap or audition before `SessionState.kitsReady`, so nothing is asked
of an empty slot; the load's duration is logged and held against FR-049's one second on the
reference devices.

**Rationale**: a kit change is then one index in the table (FR-045's 200 ms); startup and every
project without drums pay nothing until Pads is opened (SC-012), and by the time a first drum
track's first step is tapped the load, begun when Pads came on show, is done; mono keeps one
pan law for the track and halves the download. Budget: about 5 s of sound per kit, 0.5 MB, 2 MB
in all against FR-049's 3 MB, about 4 MB of floats in memory while a project with drums is or
was open.

**Alternatives**: synthesising in the engine as the click is (no acoustic kit worth the name);
loading a kit when it is chosen (a decode on the way to the first sound); stereo (twice the
size for a crash and a clap); FLAC (a decoder path for 1 MB saved).

## R9. Where the 32 sounds come from

**Decision**: one tool, `tools/make-drum-kits.py`, writes all four kits and a manifest
(`tools/kits/manifest.json`: for every sound its origin, licence, source file and checksum).

- **Vintage** and **Electro**: synthesised by the tool from published figures (own work, the
  script is the provenance, as `make-demo-audio.py` is for the demo). Vintage follows the
  analogue recipes: a kick as a resonator near 50 to 56 Hz with a pitch jump at the attack; a
  snare as two resonators near 240 and 480 Hz plus enveloped noise; a clap as band-passed noise
  in three bursts about 10 ms apart with a tail; hats and the crash from six detuned squares
  through band-pass and high-pass filters; toms as decaying sines near 90 and 190 Hz with a
  falling pitch. Electro uses the same generators with harder attacks, a shorter, lower kick and
  a noisier snare.
- **Studio**: CC0 recordings, trimmed to the onset, faded, levelled and converted by the tool.
  Kick, snare, closed and open hat, the two toms and the crash from Virtuosity Drums
  (`github.com/sfzinstruments/virtuosity_drums`, `LICENSE` CC0 1.0, FLAC at 48 kHz); the clap
  from `github.com/sfzinstruments/body_percussion` (readme: CC0). Each file is pinned by commit
  and SHA-256 in the manifest.
- **Lo-Fi**: derived by the tool from the Studio sounds (band-limited, saturated, a little
  slower, with a noise floor): own work on CC0 material.

`THIRD_PARTY_LICENSES.md` gains a "Bundled sounds" section with one row per kit that points to
the manifest (FR-049, SC-011). A standard-library test in `tools/tests` checks the committed
files: format, size budget, peak, a fade to silence at the end, the loudness of one reference
pattern per kit within 3 dB of the others, and that the manifest names all 32.

**Rationale and licence evidence** (read at each source on 2026-12-07): CC0 confirmed for
Versilian's VCSL (all eight sounds, but a concert bass drum, not a kit kick), the Sonic Pi
samples (no clap), Karoryfer's kits and Virtuosity Drums (no clap) and `body_percussion`.
Rejected: SM Drums and The Open Source Drumkit (no licence text at the maker), FreePats'
MuldjordKit and DrumGizmo's kits (CC BY), Salamander and AVL (CC BY-SA), Hydrogen's kits (GPL).
An independently synthesised sound copies no recording (17 U.S.C. § 114(b)); other jurisdictions
were not checked. The synthesis figures are from the TR-808 Service Notes (an OCR text) and
Werner, Abel and Smith (DAFx-14, ICMC 2014). Kit names stay descriptive (FR-044): Roland applied
for marks on "TR-808" and "TR-909".

**Alternatives**: all four synthesised (no convincing acoustic kit); all four sampled (the
vintage and electronic characters would have to be sampled from another maker's machine, which
FR-049 forbids); Freesound (CC0 only sound by sound, a page to record for each).

**Open, for the owner's listening pass**: whether the Studio sounds are good enough; the
fallback is Karoryfer's Big Rusty Drums (CC0, same roles) with the same clap.

## R10. A pad tap gets a path of its own

**Decision**: `tembra_drum_trigger(track, sound, level)` puts a 12-byte command into an SPSC
fifo of 64 (the producer side under a small host mutex, since any host thread may call); the
callback drains it at each block's prologue and starts the voices at the block's first frame,
whether the transport plays or not. While it is stopped, a track with a sounding voice is
rendered through `renderSegment` without clips and without pattern hits, as the monitored input
already is (`renderInput`). A triggered voice ignores its sound's mute and solo (FR-046) and
passes the track's rack, strip and the master. The audition of a step edit (FR-041) is the same
call with the hit's level.

**Rationale**: the callback already runs while the transport is open and stopped (it applies
seeks and monitoring there), so no stream has to start: the cost from touch to the first frame
is one block plus the output latency, which leaves most of FR-046's 80 ms to the device. The
engine counts served triggers, and the count is how the "pad to sound" section is closed (R26).

**Alternatives**: the tuner's sample player (refused in the transport state, and it would bypass
the track); an atomic per sound (two taps in one block would be one).

## R11. The repeat: a rule for the engine, a head for every source

**Facts**: the clock is linear and jumps only at a block prologue (a seek); a `ClipSource` is a
forward-only stream of 16 384 frames (341 ms) that parks on a backward frame; the streamer
learns of a need only after the callback asks and sleeps up to 10 ms; a seek while playing
renders zeros until the source is primed and raises the starvation counter; the click's phase is
anchored only at the prologue; `readTransport` extrapolates the audible position linearly.

**Decision**:

1. **A rule, not a span.** `tembra_transport_set_repeat` takes the clip's start and end, the
   pattern's period and the clip's offset, in beats (NULL clears). The callback itself finds the
   repetition the playhead is in, clipped to the clip, and at that span's end frame cuts the
   segment, sets the clock to the span's start and re-anchors the click inside the same block
   (the `clickCut` and pre-roll splits are the precedents). Before the clip the playhead runs
   into the first span; after it nothing wraps.
2. **A head per source.** On the streamer thread, for every source `planPrime` needs within
   341 ms of the span's start, the first 16 384 frames from there are decoded through a second
   decoder at the clip's speed into an immutable `RepeatHeads` object, handed over through a
   fifo of pointers and given back through a second one when the callback names it nowhere (the
   orders it works from travel the other way through a triple buffer). The heads are the same on every pass, so they
   are built once per span start and rebuilt only when the span's start, the tempo or the
   arrangement changes. Each entry names its source (by a serial that is never reused), the
   source frame it begins at and its speed, and the callback takes an entry only when all three
   are what it computes for the wrap. A change that leaves a clip where it was therefore leaves
   its head good: a pattern edit, a longer span from the same start, an edit to another clip. At
   the wrap the callback reads those sources from their heads and parks each with a request for
   what follows its head, which the existing prime path has the head's 341 ms to serve; a span
   no longer than a head plays from heads alone, and one under 480 frames never wraps, which
   bounds the wraps in a block. A clip that follows the tempo is stretched, and a prime
   restarts the stretcher (`StretchReader::prime`), so what follows its head is produced by
   priming at the head's first frame and discarding the head's length: head and continuation
   are then one run. A source first needed later in the span (a clip that begins inside it) has
   no head and needs none: the callback asks for it at the wrap as `requestSources` does.
3. **The fade.** Clip audio is faded out over the last 5 ms before the wrap and in over the
   first 5 ms after it, before the rack; drum voices and rack tails are state and ring across
   (FR-056).
4. **Arming.** A rule set while stopped or paused is armed by `transportPlay`, which builds
   the heads before it starts the clock, whether or not it primes the sources (it skips that
   prime when the position is already primed). That build stands beside the synchronous prime
   and is held against the same 50 ms target (009 research R5); should tempo-following clips
   take it past that on a reference device, it moves to the streamer thread and the first span
   end wraps only when the heads were ready, which FR-057 allows. Pause and stop disarm. A rule
   set while playing
   with no rule armed is armed when the heads for the span the playhead is in are ready; a span
   that ends before that does not wrap. Once armed, every span end wraps. A source needed at
   the span's start without a good entry at a wrap parks as after a seek and is heard when the
   prime path has served it. That can follow only from the playhead being moved into another
   repetition, a new tempo, or a clip added or moved, each inside the build time. A seek and a
   tempo change interrupt the other tracks by themselves today (`requestSources` parks every
   source that no longer holds its frame), so a passage within 9 600 frames (200 ms) after the
   callback took a seek, a new tempo or a new arrangement is not counted; any other wrap at
   which a source needed within `kFifoFrames` of the span's start has no matching entry is
   counted in `inexact_passages`, and that count is the engine's own failures alone (FR-056).
5. **A replacing rule.** A rule sent while the project plays and a rule is armed is held as
   pending beside it, and the armed rule keeps wrapping, exactly, until the pending one's heads
   are ready. It takes over in place, in a block prologue with no jump, when it was sent
   without `at_span_end` and has a span at the playhead (the same clip with another period,
   length or offset: a pattern length, a beat, the placement buttons). It takes over by a jump
   to its clip's start, at the first span end at which its heads are ready, when it was sent
   with `at_span_end` (another pattern on show, FR-055) or has no span at the playhead (the
   clip shortened or moved from under it). Which of the two is decided in every block from
   where the playhead is, and a pending rule that replaces one waiting for a span end waits for
   it too, so no pending rule is left without a way. A change close to a span's end may
   therefore take effect one repetition later and never costs a passage (FR-057).
6. **The readout.** `readTransport` moves the rendered position back by the latency along the
   path the playhead took, so the audible position is right across a wrap.

**Rationale**: with a rule the engine chooses the span, so entering the clip, a bar step during
the repeat and a locked screen need no Kotlin polling and no decision on a stale position. A
head keeps a source a plain linear stream: switching Loop off, or leaving Pads, clears the rule
and nothing has to be undone (FR-057). Building the heads once makes a pass cost one ordinary
prime per source.

**Alternatives**: the streamer unrolling the loop into the ring (breaks the contiguous-run
invariant of `pop` and `holds`, and Loop off near the wrap leaves the wrong audio queued); a
second source per clip primed at the start (twice the rings and a full prime per pass); a plain
seek at the wrap (a gap of up to 100 ms in every other track); pre-rendering the whole span (up
to 30 s per track); a wrap with parked sources whenever the rule had changed close to the end
(the first plan: an edit could then cost a passage with the other tracks dropping out, and the
`pads` journey, which changes the pattern's length during the repeat, could fail its zero gate
without a defect; dropped after `/speckit-analyze`).

**Settled 2026-12-08** (was flagged for `/speckit-analyze`): FR-057 now says that a change
which needs a passage prepared and comes less than 200 ms before a span's end may take effect
one repetition later, playback going on as it was until then. The build time is a few
milliseconds for unstretched WAV sources and has to be measured for clips that follow the tempo
(a `StretchReader` warm-up per clip); `evidence/head-build.md` records it against the 200 ms.

**Closed 2026-12-08** (second `/speckit-analyze`): a pending rule could be left waiting for
ever when the playhead was not in a span of it, a span had no shortest length, a clip that
begins inside the span was counted on every pass, and a tempo-following clip could not meet
"sample for sample" because every prime restarts its stretcher. Items 2, 4 and 5 above and ABI
rules 13, 15 and 16 now say what happens in each case.

## R12. Three counters; the health struct grows to 72 bytes

**Decision**: `tembra_audio_health` gains `late_hits` in the free word at offset 60, then
`inexact_passages` and `drum_voices_max` (72 bytes). A late hit is a hit that could not begin
at its frame: the segment's fixed list of hits was full, or its sound had no sample loaded. An
inexact passage is a wrap at which a source needed within `kFifoFrames` of the span's start
has no matching entry, the 200 ms after a seek, a new tempo or a new arrangement aside (ABI
rule 15).

**Rationale**: both are zero by construction; the counters prove it on devices, where a test
cannot run. The size asserts (`audio_health_test`, `mixer_abi_test`, `effects_abi_test`), the
JNI's `jlong[14]`, `AudioHealth`, `PerfCounter` (17 → 20), `AudioHealthPublisher`,
`EngineHealthJson` and the pipeline's key lists follow, as they did for `broken_output`.

## R13. The Kotlin seam

**Decision**: a new interface `DrumsAudio` in `:shared:engine` (`loadDrumSound`, `setDrums`,
`triggerDrum`, `readDrums`), which `AudioEngine` extends beside `EffectsAudio`; `setRepeat`
joins `TimelineAudio`, because the repeat is an ability of the transport that the later loop
regions reuse. `DrumTable` is a plain class of small arrays; the Android actual fills one reused
direct `ByteBuffer` laid out as the C struct (as `ArrangementBuffer` does), the iOS actual one
struct from `nativeHeap`. `FakeAudioEngine` records `setDrums(tracks=1,clips=2,v=7)`,
`triggerDrum(0,kick,normal)`, `setRepeat(8.0..24.0 period 4.0 offset 0.0)` and
`loadDrumSound(studio,kick)`, and keeps `lastDrums`.

**Rationale**: the conventions of the seam as it is (one `private external fun` per C function,
out-structs flattened into arrays the caller owns, slow calls hopping to the blocking
dispatcher). No new `expect`/`actual`.

## R14. The session

**Decision**: a `DrumsEngineSync` beside `EffectsEngineSync` (`bind`, `apply`, `restore`,
`unbind`, `trigger`): it loads the kits on first need, maps the project to a `DrumTable`
(`DrumTableMapper`, which reuses a pattern's packed steps while the `Pattern` instance is the
same, so a paint allocates one small array per edit) and pushes it after every edit that
changes drums, tracks or the signature. A change that alters which track is at which index
is sent before the arrangement and marked to take effect with it, so that the callback never
renders one block with new indices and an old table (ABI rule 1). `ProjectSession` gains
`setRepeat(clipId: ClipId?)`, which keeps the rule in step with edits, undo and the tempo, and
`padsVisible(visible)`, which disarms as leaving Timeline does and clears the rule on leaving.
`SessionState` gains `kitsReady`. The overload notice of feature 013 is reused with words that
name drums and effects; its trigger counts a project with a drum track as it counts one with a
sounding effect, and Pads shows it as Timeline does (spec, Edge Cases).

**Rationale**: the session already owns the transport's attach and detach and every engine
push; `pushArrangement` is untouched except that a drum track is a track without clips there.

## R15. Navigation: a sixth destination that hosts the transport

**Decision**: `Destination.Pads` is the fourth entry; `hostsTransport` is true for Timeline and
Pads. `ShellViewModel.leaveGuarded` asks only on a move to a destination that does not host the
transport, so Timeline ↔ Pads never stops playback and never shows the dialog (FR-004); it also
asks when a count-in or a take runs and the target is not Timeline (`PlaybackGuard.capturing`),
which is 010 FR-022 for Pads. Back on Pads goes to the start destination, whose ViewModel and
scroll survive because the start key never leaves the back stack. `ShellViewModel.openPads()`
is the way in from Timeline; what to show travels in the view store (R16). Nested entries stay
Timeline's.

**Rationale**: the doc comment on `hostsTransport` already names Pads; the transport is detached
by `transportHostVisible(false)` only, so nothing else changes for the engine.

## R16. The Pads screen: three seams, one view store, `view.json`

**Decision**: `PadsScreen` (wiring), `PadsViewModel` (one `StateFlow<PadsUiState>`) and
`PadsScreenContent` (plain), in the new package `ui.pads`. The device-side state of FR-064 (the
pattern on show, the selected sound, the bar on show, Loop, Follow) lives in a `PadsViewStore`
(`@SingleIn(AppScope)`, as `RackViewStore` is), is loaded from and saved to the project's
`view.json` through a new `pads` object in `ProjectViewState`, and is where Timeline leaves its
request ("open on this clip" or "on this track"). Which pattern is on show is the pure function
`PatternOnShow.resolve` in `:shared:core` (FR-005, FR-010). The transport bar is the existing
`TransportBar` fed by `NestedTransport` with Record hidden; the tempo pill opens the existing
`TempoDialog`; the metronome sheet is `MetronomeSheetHost`.

**Rationale**: the nested screens of features 012 and 013 already show how a second host of the
transport bar is built; `view.json` is where zoom and grid are (never in the document).

**Alternatives**: the view state in the ViewModel alone (lost when the app is closed, against
FR-064); a DataStore key (app-wide, not per project).

## R17. The form follows the component's own size

**Decision**: `PadsLayout.from(width, height, grid, shortWindow)` inside a
`BoxWithConstraints`, as `TimelineLayout`, `RackLayout` and the transport bar do. The grid form
is chosen when the window is at least 480 dp tall (`shortWindow` false, the shell's own line,
as `TunerLayout` takes it) and `width ≥ soundColumn + stepsPerBar × 44 + gaps + 32`, with
`soundColumn = 228 dp`
(a 96 dp pad, M, S and the menu at 44 dp each), a 2 dp gap between steps, 8 dp between beats.
That is 1 012 dp for 4/4, 822 for 3/4, 840 for 6/8, 632 for 2/4, 1 202 for 5/4 and 938 for 7/8.
The level joins the row from 96 dp more. In the focus form the step pads stand in rows of four
when their area is taller than wide and in rows of eight otherwise, and every pad grows with the
room; FR-036's order (overview, pad size, scroll) is a function of the height left.

**Rationale**: the window's size class says nothing about a pane or a desktop window resized by
hand; the rule must also hold in a `uiTest` at any size.

**Settled 2026-12-08** (was flagged for `/speckit-analyze`): FR-031 gave "about 880 dp" for
4/4, the width for a 96 dp column holding the pad alone, while FR-033 requires M, S and the menu
in every row and FR-065 makes each 44 dp, which needs 228 dp. The owner kept the two MUSTs:
FR-031 now names about 1 010 dp. The width is that of the component, so the navigation rail's
96 dp come off the window first: the Pixel Tablet (1 280 dp, 1 184 beside the rail), an 11-inch
iPad (1 210, 1 114), an iPad mini (1 133, 1 037) and larger tablets held sideways show the
grid; a 13-inch iPad held upright (1 032, 936), a Pixel 9 Pro Fold's inner screen (about 890),
the Pixel Tablet and an 11-inch iPad held upright (800 and 834) show the focus form with larger
pads. FR-072's capture of the focus form on an upright tablet is made on the Pixel Tablet and
on the 11-inch iPad simulator.

**Corrected 2026-12-08** (second `/speckit-analyze`): the paragraph above first put a 13-inch
iPad held upright on the grid's side, taking the window's width for the component's. The owner
accepted that every tablet held upright shows the focus form in 4/4, and added the height
condition: without it a phone held sideways (a 96 dp rail beside about 820 dp) would show the
grid of a 2/4 bar, which needs 632 dp.

## R18. One draw node per step field, one semantics node per step

**Decision**: `StepField` draws all its steps in one `drawBehind` and lays out one transparent
box per step that carries the semantics (a switch with its sound, number, state and level, the
level actions) and the test tag, with no pointer input of its own. One `pointerInput` on the
field handles every pointer by geometry: a tap toggles (Steps) or advances the level (Level); a
press that moves along the row paints, its kind decided by the first step; a long press or a
secondary click opens the level menu; each finger is followed separately. In the grid form a
movement that is vertical first is not consumed, so the rows scroll (FR-038). The same component
serves both forms (`columns` is the bar's step count in the grid and 4 or 8 in the focus form).

**Rationale**: it is Timeline's lane pattern (`TrackLane`: one `Canvas`, one transparent box per
clip). A paint is one gesture across many steps, which a gesture per step cannot own; up to 160
steps plus the sounding mark redraw as one node, and a tap changes the frame in the draw phase
of the same frame (FR-037's one frame).

**Alternatives**: a composable per step (160 pointer inputs, a paint handed from pad to pad);
one canvas without semantics nodes (no switch per step for a screen reader: FR-067).

## R19. Marks and pulses are read in the draw phase

**Decision**: the sounding step is a pure function, `PatternClock.stepAt(audibleBeats)` in
`:shared:core`, of the transport telemetry read in the field's and the overview's draw lambdas
through `rememberFrameTick(active = playing)`, as `PlayheadOverlay` does. It includes the swing,
so the mark follows the sound. A hit's pulse and a pad's pulse are functions of the time since
the step's (or the tap's) start, drawn in the same lambda; nothing per frame goes through a
`StateFlow` or recomposes. The bar on show and the form change through `AnimatedContent` keyed
by its lambda's target. Under `TembraTheme.motion.reduceMotion` the pulses are not drawn and the
two transitions are none; the sounding mark stays (FR-068).

**Rationale**: Principle II's telemetry rule and the deferred-reads reference of
`compose-performance`; `Animatable` is not needed because nothing here is interrupted by a
gesture.

## R20. Keyboard and focus

**Decision**: the step field is one focusable surface (one Tab stop, FR-066) with a cursor that
the ViewModel owns as part of the selection (the cursor's row is the selected sound in both
forms, so "M" and "O" act on what the cursor shows). Its `onKeyEvent` matches a new
`ShortcutScope.Pads` and consumes exactly the keys it handles; the cursor is drawn as the focus
ring of its step. "L", "M" and "O" are matched at the screen's root; Space, undo and redo come
through a `NestedTimelineShortcuts` target, as on the nested screens. `OpenPads` takes the
primary modifier with 4, Projects and Profile move to 5 and 6. Timeline gains Enter, "]", "["
and the duplicate chord for a selected pattern clip. The shortcut sheet, the iPad menu and
Android's system list follow from `ShortcutScope.entries`.

**Rationale**: `compose-focus-navigation`: one focusable with its own keys where the items are
a grid; focus restored by the cursor, not by 160 requesters. Screen readers move through the
steps' semantics nodes independently of the keyboard cursor.

## R21. Haptics

**Decision**: `LocalHapticFeedback` in common code behind `StepHaptics` in `ui.pads`:
`HapticFeedbackType.SegmentFrequentTick`, one per step a touch changes, never for a pointer, a
key or the playhead (FR-042). Android: `SEGMENT_FREQUENT_TICK` exists since API 34, below it
Compose falls back; iOS: Compose's `CupertinoHapticFeedback` on the selection generator. The
system's setting governs; the app adds none.

**Rationale**: the app uses no haptics today (a search of `shared`, `androidApp` and `iosApp`
finds none), so nothing is to be kept in step.

## R22. Timeline

**Decision**:

- `TrackUi` gains `drum: Boolean` and `patternClips`; `PatternClipUi` (id, name, start, length,
  offset, a `PatternMiniature`) stands beside `ClipUi`, and the lane's `Canvas` draws whichever
  the track has (`DrawScope.drawPatternClip` beside `drawClip`).
- The miniature is drawn per repetition in the draw phase: a mark per hit in eight rows, taller
  and brighter for Accent, fainter for Soft, a divider at each repetition; where a step is
  narrower than 3 px the marks merge into columns. A pads glyph stands in the caption band, so a
  pattern clip is told apart at every zoom (FR-017).
- A drum track's header shows `PadsButton` in `ArmButton`'s place and size (FR-010).
- "+ Track" opens a `TembraMenu` with "Audio track" and "Drum track" (FR-007).
- A second tap on a selected pattern clip within the platform's double-tap time opens it; the
  first tap still selects at once (no delay is added to selection).
- A selected pattern clip shows a 44 dp handle at its end; the drag is view state (as a clip
  drag is) and becomes one `SetPatternClipLength` on release (FR-020). `PointerShapes` gains a
  horizontal resize shape.
- The scissors send `SplitClip` with the playhead; the editor cuts a pattern clip at the nearest
  bar line inside it (FR-022).

**Rationale**: every existing gesture, the selection and the overview strip work on ids and
spans, which both kinds of clip have; nothing in the mixer is keyed on a kind of track.

## R23. Colours and glyphs

**Decision**: no token is added. The eight sound pads use `winePad` at rest, `winePadMid` when
selected and `winePadActive` for the pulse. An empty step is `surfaceLevel1`, or `canvasLevel0`
in every second beat (the shading of FR-033), with the `surfaceLevel2Border` outline; a hit is
filled with `winePadActive` (a third of the step for
Soft, two thirds for Normal, the whole step with a top mark for Accent) and pulses towards
`roseLight`; the sounding step is outlined in `playhead`. The Pads item and the header's button
use Material Symbols' `grid_view`, the glyph of the concept's navigation bar, fetched with
`tools/fetch-material-symbols.sh`. The eight sounds get hand-drawn glyphs from a new
`tools/make-drum-glyphs.py`, as the Tuner and Metronome items have.

**Rationale**: measured contrast (WCAG relative luminance, computed from `DawColors`):
`winePadActive` is 3.09:1 on `surfaceLevel1` and 3.32:1 on `canvasLevel0`, but only 2.80:1 on
`surfaceLevel2`, which is why the lighter surface levels are not used as a step's ground;
`winePad` is at most 1.68:1 on any of them.

**Settled 2026-12-08** (was flagged for `/speckit-analyze`): FR-070 named "the pad at rest" for
hits, which cannot meet FR-040's 3:1 against an empty step. It now names the active pad colour
for hits and keeps the pad-at-rest colour for the sound pads. The look is still the owner's to
judge at the first build (the owner's rule on visual changes).

## R24. Beats

**Decision**: `BeatPresets` in `core.drums`, written by hand as step strings: for 4/4 Rock, Pop,
Hip-Hop, House, Funk, Reggaeton, Drum and Bass, Ballad; one each for 3/4 (Waltz), 6/8 (Slow
Six), 2/4 (March), 5/4 (Five) and 7/8 (Seven). Own work; a test holds each to its signature.

## R25. Measuring hits and passages on a device

**Decision**: `tools/measure-drum-timing.py recording.wav --bpm N --signature 4/4 --steps
"x...x...x...x..." [--swing N] [--passes N] [--json]`: onsets against the expected step times
from the first onset, the largest offset, the drift of the last pass against the first, and
missing or doubled hits; standard library, with synthetic-file tests in `tools/tests`.

**Rationale**: `measure-take-alignment.py` knows whole beats only, merges hits closer than 60 ms
and takes no expected pattern. The proof of FR-051 and FR-056 is the engine's offline test
(exact frames at three block sizes, 500 wraps); the recording shows that a device adds nothing
(SC-004, SC-005).

## R26. Instrumentation

**Decision**: a new family `pads` with six sections, one section in `timeline`, three in
`engine`, three counters, the anchors, the `pads` journey with a `pads-load` phase on both
platforms and the regenerated baseline profile, all listed in
contracts/perf-instrumentation.md. The three sections that end at "the first block" (pad to
sound, edit to sound, kit change) are `PerfTrace.animation` intervals, as feature 010's count-in
is: opened at the intent and closed when a poll of `readDrums`, once a millisecond and only in a
measurement build, sees the callback's acknowledgement (the served count or the table's
version). `engine.patternRender` is emitted by the engine's timing test only, as
`engine.rackProcess` is.

**Rationale**: the callback's files are on the trace poison list and never trace, so the end of
such a section has to be observed from a host thread; the animation interval is the facade's one
form that may span a suspension (an async section on Android from API 29, a signpost interval on
iOS), and `platformTraceSink.android.kt` documents exactly this use. A section "from an intent
to a first draw" is two slices of one name summed, as `timeline.effectAdd` is. The registration
points are the ones `app/perf/README.md` lists.

**Limit**: these three sections end at the block, not at the loudspeaker. SC-006's 80 ms is the
section plus the output latency the transport reports, and one recording per reference device
(quickstart §14) checks the sum.

## R27. Skills (Principle VIII)

**Decision**: routed through `using-chrisbanes-skills` on 2026-12-07; `compose-performance`
(with its deferred-reads reference), `compose-focus-navigation`, `compose-component-design`,
`compose-state-and-effects`, `compose-animations`, `kotlin-api-design`, `kotlin-control-flow`
and `compose-ui-testing-patterns` were read for the plan. contracts/skills-and-audit.md names
the owning skill and its rules per package and adds a review task per phase.

## R28. Dependencies

**Decision**: none added to the app. The kit tool runs with `uv run --with numpy --with
soundfile` on a developer's machine (as `make-demo-audio.py` runs with numpy); its output is
committed, and neither library is shipped or needed in CI.
