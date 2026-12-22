# Data Model: Drum Sequencer (feature 014)

Phase 1 of the plan. Decisions and their reasons are in [research.md](research.md); the rules
that other code relies on are in [contracts/](contracts/). Kotlin names are in
`audio.tembra.core.drums` and `audio.tembra.core.project` unless a package is given (the codec,
its migrations, the validator and `ValidationFailure` are in `audio.tembra.data.projects`);
paths are relative to `app/`.

## 1. Document

### 1.1 `Track` (changed)

Wire order: `id`, `name`, `label`, `colorIndex`, `gainDb`, `muted`, `soloed`, `clips`, `pan`,
`effects`, **`drums`** (new, last, optional, absent for an audio track).

| Field | Type | Rule |
|---|---|---|
| `drums` | `Drums?` | `null`: an audio track, exactly as before. Present: a drum track; `clips` MUST be empty (validator `DrumTrackHasAudioClips`; the editor never produces it) |

A drum track's name, label, colour, gain, pan, mute, solo, rack and place in the order are the
existing fields with their existing rules (FR-009).

### 1.2 `Drums`

| Field | Type | Wire | Rule |
|---|---|---|---|
| `kit` | `KitRef` (value class over the wire name) | `"studio"`, `"vintage"`, `"electro"`, `"lofi"`, or any other string | An unknown name is kept as it is; `KitRef.kit` is then `null` and `DrumKit.Studio` plays (FR-063) |
| `swing` | `Swing` (value class, 0..100) | integer | Outside the range: `ValidationFailure.SwingOutOfRange` |
| `sounds` | `SoundSettings` (eight `SoundSetting`, by `DrumSound`) | array of eight objects in the kit's order | Any other count: `SoundSettingsIncomplete` |
| `patternClips` | `PersistentList<PatternClip>` | array, in time order | No two overlap by editing (the editor's rule, as for audio clips); at most 256 in a project |

`SoundSetting`: `gainDb: Float` (silence to +6 dB, default 0), `muted: Boolean`, `soloed:
Boolean`. The level is held as it was written, as a track's `Pan` is: `GainDb`'s constructor
refuses a value above +6 dB and one that is not a number, which would leave
`ValidationFailure.SoundGainOutOfRange` and `EditRejection.SoundGainOutOfRange` without a case,
so the range is the editor's and the validator's rule (`SoundSetting.gainInRange`) and readers
take `SoundSetting.gain: GainDb`, held inside the range (decided in implementation, 2026-12-08).
`SoundSettings.audible(sound)`: not muted, and soloed or no sound of the track soloed
(FR-048).

### 1.3 `PatternClip`

| Field | Type | Rule |
|---|---|---|
| `id` | `ClipId` | Unique among all ids of the project (the one id set); re-identified with the rest when a project is copied |
| `startBeats` | `Double` | ≥ 0; set to a bar line by every edit (FR-015, FR-021) |
| `lengthBeats` | `Double` | At least one bar at the time of the edit (FR-020) |
| `offsetBars` | `Int` | 0 until `pattern.bars`: the pattern's bar that sounds at the clip's start (research R4) |
| `name` | `String` | "Pattern N" when new (N one more than the highest in the project); kept by a duplicate and by both halves of a split (FR-014) |
| `pattern` | `Pattern` | The clip's own; never shared |

### 1.4 `Pattern`

| Field | Type | Rule |
|---|---|---|
| `bars` | `Int` | 1, 2 or 4 (`PatternBarsInvalid`) |
| `hits` | `PersistentMap<StepAddress, HitLevel>` | `StepAddress(sound, bar, step)`: `bar` in 0 until `bars`, `step` in 0..19; a step at or beyond the current bar's count is a hidden hit (FR-028): kept, saved, silent, not shown |

Wire form (hand-written `PatternSerializer`):

```json
"pattern": {
  "bars": 2,
  "rows": {
    "kick":      ["n.......n", "n.....n.n"],
    "snare":     ["....a.......a", "....a.......a..s"],
    "closedHat": ["n.n.n.n.n.n.n.n", "n.n.n.n.n.n.n.n"]
  }
}
```

One string per bar, one character per step from the bar's first: `.` empty, `s` Soft, `n`
Normal, `a` Accent. Canonical form: trailing empty steps are not written, a sound without hits
has no key, the keys stand in the kit's order, and a sound with hits has exactly `bars` strings.
The reader accepts up to 20 characters and fewer or more strings than `bars` (missing ones are
empty, extra ones are dropped); any other character is `Malformed`.

### 1.5 Fixed sets

| Type | Values (wire name) | Notes |
|---|---|---|
| `DrumSound` | `Kick` (`kick`), `Snare` (`snare`), `Clap` (`clap`), `ClosedHat` (`closedHat`), `OpenHat` (`openHat`), `LowTom` (`lowTom`), `HighTom` (`highTom`), `Crash` (`crash`) | The order is the kit's order everywhere: rows, pads, the engine's index 0..7 |
| `DrumKit` | `Studio` (`studio`), `Vintage` (`vintage`), `Electro` (`electro`), `LoFi` (`lofi`) | The order is the picker's and the engine's index 0..3; the first is the default and the stand-in |
| `HitLevel` | `Soft` (−12 dB, 0.251), `Normal` (−4 dB, 0.631), `Accent` (0 dB, 1.0) | Engine codes 1, 2, 3; 0 is empty. Level's tap order: Normal → Accent → Soft → Normal (FR-039) |

### 1.6 The grid (derived, never stored)

`StepGrid.of(timeSignature)`:

| Signature | Beat unit | `beatsPerBar` | `stepsPerBeat` | `beatsPerStep` | `stepsPerBar` |
|---|---|---|---|---|---|
| 4/4 | quarter | 4 | 4 | 0.25 | 16 |
| 3/4 | quarter | 3 | 4 | 0.25 | 12 |
| 2/4 | quarter | 2 | 4 | 0.25 | 8 |
| 5/4 | quarter | 5 | 4 | 0.25 | 20 |
| 6/8 | eighth | 6 | 2 | 0.5 | 12 |
| 7/8 | eighth | 7 | 2 | 0.5 | 14 |

For a pattern clip `c` with `period = bars × beatsPerBar` and `origin = c.startBeats −
c.offsetBars × beatsPerBar`:

- the hit `(sound, bar, step)` of repetition `r` (any integer) lies at
  `origin + r × period + bar × beatsPerBar + step × beatsPerStep + swingDelay(step)`;
- `swingDelay(step) = swing / 100 × beatsPerStep / 3` for an odd `step` (the 2nd, 4th, …) and 0
  for an even one (FR-050);
- it sounds when `step < stepsPerBar`, its sound is audible, and its beat lies in
  `[c.startBeats, c.startBeats + c.lengthBeats)` (FR-016);
- the pattern's bar lines are `origin + k × beatsPerBar`: counted from the clip's start, which is
  on a project bar line unless the signature changed after the clip was placed.

### 1.7 Format version

`ProjectDocument.CURRENT_VERSION = 2`. `ProjectDocument.versionOf(project)`: 2 when any track
has `drums`, otherwise 1; `ProjectDocumentCodec.encode` writes that number. Migration 1 → 2 is
the identity. A document without drums is byte for byte what it was (the goldens do not change).

### 1.8 Limits, validation, rejections

`ProjectLimits.MAX_PATTERN_CLIPS = 256` (the engine table's capacity); `MAX_TRACKS = 64` and
`MAX_CLIPS = 1024` are unchanged and count as before (drum tracks are tracks; pattern clips have
their own limit).

New `ValidationFailure`s: `DrumTrackHasAudioClips`, `SoundSettingsIncomplete`,
`SwingOutOfRange`, `SoundGainOutOfRange`, `PatternBarsInvalid`, `PatternClipOutOfRange` (a
negative start, a length that is not positive, an offset outside the pattern),
`TooManyPatternClips`. Pattern clip ids join the existing duplicate-id check.

New `EditRejection`s: `NotADrumTrack`, `ClipKindMismatch` (audio on a drum track or a pattern
clip on an audio track), `PatternClipLimitReached`, `PatternClipTooShort` (a length under one
bar, or less than one bar free for a duplicate; a new clip is placed where a whole bar is free
and is never too short), `PatternClipOffBarLine` (a length that is not a whole number of bars
from the clip's start; the UI never asks for one), `NoBarLineInside`, `StepOutOfRange`,
`PatternLengthInvalid`, `SwingOutOfRange`, `SoundGainOutOfRange`. `SpanOccupied`, `UnknownClip`,
`UnknownTrack`, `TrackLimitReached` and `SplitOutsideClip` are reused.

### 1.9 Edits

New (one file each; all pure, all through `ProjectEditor.apply`). The thirteen are a family of
their own, `sealed interface DrumEdit : ProjectEdit` (`CORE/project/DrumEdit.kt`), because one
rule holds for all of them and for no other edit: none is made while a count-in or a take runs
(FR-013; contracts/document-and-session.md §4.4), and the session states it once by the type:

| Edit | Fields | Rule |
|---|---|---|
| `AddDrumTrack` | `trackId`, `clipId` (generated defaults), `atBeats` | FR-008: appended; "Drums" or "Drums N"; the Drums label; the next palette colour; the first kit; swing 0; eight default sounds; one pattern clip placed by `PatternPlacement` (FR-015) with an empty one-bar pattern |
| `AddPatternClip` | `track`, `clipId`, `atBeats` | FR-024: a clip by FR-015 with an empty one-bar pattern, named "Pattern N" |
| `DuplicatePatternClip` | `clipId`, `newId` | FR-023: directly after the clip, an equal pattern of its own, same length and offset; shortened to the room, to no less than one bar; refused with `PatternClipTooShort` below that |
| `SetPatternClipLength` | `clipId`, `lengthBeats` | FR-020: a whole number of bars (the end on a bar line counted from the clip's start; otherwise `PatternClipOffBarLine`), at least one (`PatternClipTooShort`), not into the next clip (`SpanOccupied`) |
| `SetHit` | `clipId`, `sound`, `bar`, `step`, `level: HitLevel?` | `null` removes; a tap, a level, a key |
| `PaintHit` | the same | The same change made during a paint; coalesces with the `PaintHit` before it on the same clip until the group is closed, which the step field does when the last pointer that painted lifts. Paints under way together, and a tap made meanwhile (sent as `PaintHit` too), are therefore one history entry (FR-038) |
| `SetPattern` | `clipId`, `pattern` | Replaces hits and bars (a fill, a clear, "Clear pattern", a beat); `offsetBars` is reduced modulo the new `bars` |
| `SetPatternLength` | `clipId`, `bars` | FR-027: a new bar `b` copies bar `b mod oldBars`; shortening drops the later bars; `offsetBars` modulo the new `bars`; the clip's length is unchanged |
| `SetKit` | `track`, `kit: KitRef` | FR-045 |
| `SetSwing` | `track`, `swing` | FR-050; coalesces as `SetGain` does |
| `SetSoundGain` | `track`, `sound`, `gainDb: Float` | FR-048; coalesces as `SetGain` does; above +6 dB or not a number: `SoundGainOutOfRange` |
| `SetSoundMuted` | `track`, `sound`, `muted` | FR-048 |
| `SetSoundSoloed` | `track`, `sound`, `soloed` | FR-048 |

Reused, with a rule that depends on the clip's kind (`Project.findClip` first, then
`findPatternClip`):

| Edit | For a pattern clip |
|---|---|
| `MoveClip(clipId, toTrack, startBeats)` | `toTrack` MUST be a drum track (`ClipKindMismatch`); the span MUST be free; the pattern does not change (FR-021). An audio clip moved to a drum track is `ClipKindMismatch` too |
| `SplitClip(clipId, atBeats, leftId, rightId)` | Cuts at the clip's bar line (whole bars from its start, which are its pattern's bar lines) nearest `atBeats` strictly inside the clip (`NoBarLineInside` when there is none, `SplitOutsideClip` when `atBeats` is outside); both halves get an equal pattern of their own, the right half's `offsetBars` is advanced by the left half's bars, and together they play as the original (FR-022) |
| `DeleteClip(clipId)` | Removes the clip with its pattern (FR-024) |

Unchanged edits refuse the other kind: `ImportToTrack` and `RecordTake` on a drum track are
`ClipKindMismatch`; `SetFollowsTempo` on a pattern clip is `UnknownClip`.

Pure helpers beside the edits: `PatternPlacement.forNew(track, atBeats, projectEndBeats, grid)`
(FR-015), `PatternClipSpan.endFor(clip, wantedEndBeats, nextStart, grid)` (FR-020: the handle's
drag snapped to the clip's bar lines and clamped), `PatternClipSpan.nextEnd(clip, nextStart,
grid)` and `previousEnd(clip, grid)` (the clip's next and previous bar line, or none at a
limit: "]" and "[", and the "+" and "−" of FR-030), `PatternFill.every(pattern, sound, n)`,
`PatternFill.clear(pattern, sound)`, `Pattern.cleared()`, `Pattern.withBars(n)`,
`Beat.asPattern()`.

### 1.10 `ProjectChange` and the derived views

`ProjectChange.between` gains `PatternChanged(clipId)` (hits, bars or the clip's offset) and
`DrumSettingChanged(trackId, setting)` (kit, swing, a sound's setting; `setting: DrumSetting`
is `Kit`, `Swing`, `SoundLevel(sound)`, `SoundMute(sound)` or `SoundSolo(sound)`, which the
message "Undid: Snare level" of contracts/document-and-session.md §3 needs; added in
implementation, 2026-12-08); an added, moved, resized, split,
duplicated or deleted pattern clip is the existing `ClipsChanged`. `ProjectDerived` gains
`Track.isDrum`, `Project.spans(track)` and `Drums.spans` (a `ClipSpan(id, startBeats,
endBeats)` for each clip of either kind, the one input of `spanIsFree` and `firstFreeStart`;
the project is asked because an audio clip's length is its asset's and its tempo's),
`Project.findPatternClip`,
`Project.trackOf(clipId)` for both kinds, `Project.patternClipCount`, `Project.hasDrums` (a
drum track exists: the kits' load and the overload notice ask it) and `Project.lengthBeats`
over both kinds (FR-074).

## 2. Engine seam (Kotlin, `audio.tembra.engine`)

```kotlin
interface DrumsAudio {
    /** Decodes one sound of one kit on a host thread; the engine keeps it for its own life. */
    suspend fun loadDrumSound(kit: DrumKit, sound: DrumSound, wav: ByteArray): Boolean
    /**
     * Publishes the drums of the open project; null removes them. Transport state only. With
     * [withNextArrangement] the table takes effect together with the arrangement set next.
     */
    fun setDrums(table: DrumTable?, withNextArrangement: Boolean = false)
    /** One sound of one drum track at the next block, playing or stopped. */
    fun triggerDrum(track: Int, sound: DrumSound, level: HitLevel)
    fun readDrums(into: DrumsSnapshot)
}
```

`interface AudioEngine : TunerAudio, MetronomeAudio, TimelineAudio, EffectsAudio, DrumsAudio`.
`TimelineAudio` gains `fun setRepeat(rule: RepeatRule?, atSpanEnd: Boolean = false)`.

| Type | Fields |
|---|---|
| `DrumTable` | `version: Int`, `stepsPerBar: Int`, `beatsPerStep: Double`, `tracks: List<DrumTrackRender>`, `clips: List<PatternClipRender>` |
| `DrumTrackRender` | `index: Int` (the track's place in the arrangement), `token: Int`, `kit: Int`, `swing: Int`, `gains: FloatArray` (8, linear), `audibleMask: Int` (bit per sound) |
| `PatternClipRender` | `track: Int`, `startBeats`, `lengthBeats`, `offsetBeats: Double`, `bars: Int`, `steps: ShortArray` (80: bar × 20 + step; two bits per sound) |
| `RepeatRule` | `clipStartBeats`, `clipEndBeats`, `periodBeats`, `offsetBeats: Double` |
| `DrumsSnapshot` (mutable, caller-owned) | `tableVersion: Int`, `triggersServed: Int`, `repeatArmed: Boolean`, `passes: Int`, `spanStartBeats`, `spanEndBeats: Double` |
| `AudioHealth` (+3) | `lateHits`, `inexactPassages`, `drumVoicesMax` |

`FakeAudioEngine` records `loadDrumSound(studio,kick)`, `setDrums(tracks=1,clips=2,v=7)`,
`setDrums(tracks=1,clips=2,v=8,paired)`, `setDrums(null)`, `triggerDrum(0,kick,normal)`,
`setRepeat(8.0..24.0 period 4.0 offset 0.0)`, `setRepeat(8.0..24.0 period 4.0 offset 0.0,
atSpanEnd)`, `setRepeat(null)`; keeps `lastDrums` and `lastRepeat`; scripts `drumsSnapshot` and
`drumSoundLoads` (to fail a load).

## 3. C++ structures (ABI revision 12)

Exact layouts and rules: [contracts/engine-c-abi-v12.md](contracts/engine-c-abi-v12.md).

| Structure | Size | Holds |
|---|---|---|
| `tembra_drum_track` | 52 bytes | `is_drum`, `token`, `kit`, `swing`, `audible_mask` (five `uint32_t`), `gains[8]` (`float`) |
| `tembra_pattern_clip` | 192 bytes | `start_beats`, `length_beats`, `offset_beats` (`double`), `track`, `bars` (`uint32_t`), `steps[4][20]` (`uint16_t`) |
| `tembra_drum_table` | 52 504 bytes | `version`, `clip_count`, `steps_per_bar`, `_reserved`, `beats_per_step` (24 bytes), `tracks[64]`, `clips[256]` |
| `tembra_repeat_rule` | 32 bytes | `clip_start_beats`, `clip_end_beats`, `period_beats`, `offset_beats` |
| `tembra_drum_state` | 32 bytes | `table_version`, `triggers_served`, `repeat_armed`, `passes`, `span_start_beats`, `span_end_beats` |
| `tembra_audio_health` | 72 bytes (was 64) | + `late_hits` (the free word at offset 60), `inexact_passages`, `drum_voices_max` |

Behind the ABI (`engine/src/drums`, `engine/src/transport`):

| Structure | Owner and thread | Notes |
|---|---|---|
| `TripleBuffer<DrumTable>` | written by the host, read by the callback once a block | The newest table wins; it is applied with the arrangement it belongs to (ABI rule 1); the callback acknowledges its `version` |
| `DrumKits` | host: `EngineCore`; read by the callback through raw pointers | 4 × 8 `DrumSample { std::vector<float> pcm; }` at 48 kHz, and one further set for every other rate a transport has opened at (ABI contract); each allocated once, never freed while the engine lives, so a pointer in a voice is always valid |
| `DrumVoices` (one per track, 64) | callback only | 16 `DrumVoice { const float* pcm; uint32_t length, position; float gain; Ramp release; }`, two per sound; per sound a level ramp and an audible ramp (10 ms); the track's `token` |
| `DrumTriggers` | `SpscFifo<DrumTrigger>` of 64, host mutex on the producer side | `DrumTrigger { uint32_t track, token; uint8_t sound, level; }` |
| `RepeatRule` and the pending rule | `TripleBuffer` host → callback | The callback derives the span from the clock; the host never reads the clock to decide |
| `RepeatHeads` | built on the streamer thread (and on the control thread for `tembra_transport_play`), handed over through a fifo, given back by the callback through a second fifo once it names the object nowhere, freed by the builder | For one span start: an entry per source with the source's serial, the source frame it begins at, its speed and `kFifoFrames` (16 384) frames from there. The callback takes an entry only when all three match what it computes at the wrap (ABI rule 15) |

## 4. Session and UI state

### 4.1 Session (`audio.tembra.ui.session`)

| Member | Meaning |
|---|---|
| `SessionState.kitsReady: Boolean` | True once the kits are loaded; false before the load and while it runs. The load starts at the first of: a project with a drum track opens, `padsVisible(true)` with a project open, the first drum track is added. While a load runs and the project has a drum track, `play()` waits for it to end; in every other case Play starts at once, so a project without a drum track never waits. `triggerSound` sends nothing while it is false (FR-049) |
| `ProjectSession.setRepeat(clipId: ClipId?)` | The pattern clip whose repetition repeats; kept in step with edits, undo, the tempo and the signature; `null` clears |
| `ProjectSession.padsVisible(visible: Boolean)` | On entering: disarms (FR-004) and starts the kit load if it has not run. On leaving: clears the repeat (FR-057). Called by the shell's navigation alone, never by the app's lifecycle |
| `SessionState.effectsOverloaded` | Feature 013's flag, unchanged in name: raised for a project with a drum track as for one with a sounding effect (`Project.hasDrums`), and shown once by the screen in front, Pads included |
| `ProjectSession.triggerSound(track: TrackId, sound, level)` | A pad tap: the sound at the next block, playing or stopped. Nothing while `kitsReady` is false, while a count-in or a take runs, and for a track that is no drum track |
| `ProjectSession.auditionHit(track: TrackId, sound, level)` | The audition of a hit just added or given another level (FR-041): `triggerSound` while the transport is stopped, nothing otherwise. The rule lives here so that every screen that sets a hit hears it the same way |
| `SessionMessage.DrumSoundsFailed(count)` | Sent once, after the kits' one load, when `count` of the 32 sounds could not be read or decoded; they are silent and the load is not tried again. The Timeline and Pads show "N drum sounds could not be loaded" (`PadsCopy.soundsFailed`) |
| `ProjectSession(…, drums: DrumsAudio, kits: DrumKitSource, …, log: (String) -> Unit = ::println)` | The seam, the source of the kits' bytes and where the session's log lines go: the one line of this feature is "Drum kits: 32 of 32 sounds loaded in 412 ms" (FR-049's duration), which tests read through `log` |
| `DrumsEngineSync(drums, kits, clock)` | `bind()` (a transport opened: it holds no table, tokens start anew), `apply(before, after, edit)`, `restore(project)` (the table paired with the arrangement set next), `unbind()`, `trigger(project, track, sound, level)`, `suspend fun loadKits(): KitLoad`; owns the table's version. It holds no coroutine scope: the session launches `loadKits` once, at its named site `loadKits`, on the engine's blocking dispatcher, and owns its cancellation (`kotlin-concurrency-and-flow`) |
| `KitLoad` | `loaded`, `total`, `elapsedMillis`; `failed = total - loaded` |
| `DrumTableMapper` | `Project` → `DrumTable`; reuses a clip's packed steps while its `Pattern` instance is the same |
| `PlaybackGuard.capturing: Boolean` | A count-in or a take runs: Pads asks as every destination does (010 FR-022) |

### 4.2 Pads (`audio.tembra.ui.pads`)

`PadsUiState` (sealed): `NoProject`, `NoDrumTrack`, `NoPattern(track: TrackId, trackName)`,
`Sequencer`. Every case carries `transport: TransportUiState` (Record hidden).

`Sequencer`:

| Field | Type | Source |
|---|---|---|
| `clip`, `track` | `ClipId`, `TrackId` | The pattern on show (`PatternOnShow.resolve`) and the drum track it lies on |
| `patternName`, `trackName: String?` | | The track's name only when the project has more than one drum track (FR-030) |
| `trackTint` | `Int` (palette index) | |
| `placement` | `PlacementUi(firstBar, lastBar, canShorten, canLengthen)` | FR-030. `firstBar` is the project bar the clip starts in and `lastBar` the one its last sixteenth lies in, so a clip that a signature change left between bar lines names every bar it touches; the picker's "bars 9–16" is the same pair |
| `kit` | `KitUi(name, known, kit: DrumKit?)` | FR-045, FR-063; `kit` is null for a kit this version does not know |
| `swing` | `Int` | |
| `bars`, `barOnShow` | `Int` | |
| `grid` | `StepGrid` | The project's signature |
| `tempo` | `Tempo` | The project's, for the toolbar's pill (FR-030) |
| `timing` | `PatternTiming` (immutable: the clip's place and length, the grid, the swing, the seconds a beat lasts and the pattern's packed steps) | What the draw phase needs to turn the transport's audible position into the sounding step, the time into it and whether a sound has a hit there (FR-043); the step field, the overview and the sound pads read it with `TransportTelemetry`, so no frame goes through the state |
| `sounds` | `ImmutableList<SoundUi>` (8: `sound`, `gainDb`, `muted`, `soloed`, `audible`) | |
| `selectedSound` | `DrumSound` | View state |
| `steps` | `BarSteps` (immutable; 8 × `stepsPerBar` levels of the bar on show) | The step field and the overview draw from it |
| `mode` | `PadsMode { Steps, Level }` | The ViewModel's; `Steps` whenever the sequencer opens (FR-039) |
| `loop`, `follow` | `Boolean` | View state |
| `cursor` | `StepCursor?` (`step`) | The keyboard's place in the selected sound's row (FR-066) |
| `editable` | `Boolean` | False while a count-in or a take runs (FR-013) |
| `canUndo`, `canRedo`, `playing` | `Boolean` | Session |
| `patterns` | `ImmutableList<PatternGroupUi>` | The picker: per drum track (`track`, `trackName`) its clips in time order as `PatternEntryUi(clip, label, shown)` with "Pattern 2 · bars 9–16" |
| `kitsReady` | `Boolean` | The session's: false until the kits are in the engine (FR-049) |
| `beats` | `ImmutableList<BeatUi>` | For the signature (FR-058) |
| `message` | `PadsMessage?` | "Pattern cleared" with Undo, an undo step named (`Step`, with `show: ClipId?` for "Show"), a refusal (`Refused`, with the sentence of the `EditRejection`: FR-014, FR-023), the overload notice (`Overloaded`), sounds that could not be loaded (`SoundsFailed`) and any other of the session's one-shot messages in its sentence (`Notice`), which go to the one screen in front. Every case of `PadsUiState` carries it, so a step undone that leaves an empty state is still named |

What changes sixty times a second is not state: the sounding step, the pulses and the sounding
bar's chip are drawn from `TransportTelemetry` (contracts/pads-ui.md §6).

`PadsViewStore` (`@SingleIn(AppScope)`) holds, beside the open project's `PadsViewState` (§7)
and the pattern last on show with its track and its start (`lastShown`, in memory only),
two hand-overs that are never saved, each taken once by the other side: the `PadsRequest`
Timeline leaves for Pads (a clip, or a track) and the `Selection` Pads leaves for Timeline
(`timelineSelection`): the new track after "Add drum track", the new clip after "Add pattern"
and "Duplicate" (FR-008, FR-023, FR-024).

### 4.3 Timeline (`audio.tembra.ui.timeline`)

| Type | Change |
|---|---|
| `TrackUi` | + `drum: Boolean`, `patternClips: ImmutableList<PatternClipUi>`; `armed` is always false for a drum track |
| `PatternClipUi` | `id`, `name`, `startBeats`, `lengthBeats`, `miniature: PatternMiniature`, `bars: Int` (the clip's starting bar and length in bars, for semantics; the bar it starts in, and its length counted in its own bars with a last partial bar counted as one) |
| `PatternMiniature` (`core.drums`) | Immutable: `bars`, `stepsPerBar`, `periodBeats`, `offsetBeats`, the packed levels; equal patterns give equal miniatures (a stable draw input) |
| `TimelineViewState` | + `handleDrag: HandleDrag?` (the clip and its end while the handle is dragged; view state, as a clip drag is). `selection` is set by Timeline's own `addDrumTrack` (the new track), `addPattern` and `duplicateClip` (the new clip), and takes `PadsViewStore.timelineSelection` once when it is left there (FR-008, FR-023, FR-024) |
| `TimelineCallbacks` | + `onAddDrumTrack`, `onOpenPads(TrackId)`, `onOpenPattern(ClipId)`, `onAddPattern(TrackId)`, `onDuplicateClip`, `onHandleDrag…` (start, move, end, cancel), `onClipLonger`, `onClipShorter` |

## 5. Layout rules

`PadsLayout.from(width, height, grid, shortWindow)` returns the form and its sizes. `width` and
`height` are those of the sequencer's own area, which is what the navigation rail (96 dp, from
a window of 600 dp), the toolbar, the controls, the chips and the transport bar leave;
`shortWindow` is the shell's own line for a window under 480 dp tall (`LayoutMode`'s
`isShort`), read by `PadsScreen` from the window's size class and passed down with the
window's `WindowWidth`, as `TunerScreen` does. It is a pure function with a table test over
the size matrix and the six signatures (FR-071).

| Rule | Value |
|---|---|
| Grid form when | `width ≥ 228 + stepsPerBar × 44 + (stepsPerBar − beats) × 2 + (beats − 1) × 8 + 32` dp and not `shortWindow`: 1 012 (4/4), 822 (3/4), 840 (6/8), 632 (2/4), 1 202 (5/4), 938 (7/8) of the area's width, 96 dp more of window where the rail stands (about 1 108 dp for 4/4). A phone held sideways is a short window and keeps the focus form in every signature |
| Sound column (grid) | 228 dp: pad 96, M 44, S 44, menu 44; the level joins when the width allows 96 dp more |
| Step (grid) | Width `(width − column − gaps − 32) / stepsPerBar`, at least 44; height 44 to 64 by the room; rows scroll under the header when eight do not fit (FR-033) |
| Steps (focus) | Rows of 4 when the step area is taller than wide, rows of 8 otherwise; each at least 44 × 44 and grown to the room (FR-032) |
| Sound pads (focus) | 4 × 2 when the window is taller than wide, 8 × 1 or a 2 × 4 column beside the steps when wider; at least 44 × 44 |
| Too short (FR-036) | In order: the overview is not shown; pads and steps shrink to 44 dp; the area above the transport bar scrolls |
| Controls (FR-035) | By the window's width, the shell's `WindowWidth`, which `PadsScreen` passes down. Compact (under 600 dp): picker, Undo, Redo, tempo, kit, mode, Loop and chips visible, the rest in the overflow; Expanded (from 840 dp): all visible, the controls row taking a second line where one does not hold them beside the rail; Medium: as many as fit in the row, in FR-029's order |
| Timeline's handle | 44 dp wide touch area centred on the clip's end, drawn 4 dp wide |

## 6. Tokens and icons

No colour, type, spacing or radius token is added (research R23).

| Element | Token |
|---|---|
| Sound pad at rest, selected, pulse | `winePad`, `winePadMid`, `winePadActive` |
| Empty step | `surfaceLevel1`, and `canvasLevel0` in every second beat (the beats' shading), with a `surfaceLevel2Border` outline; the first step of a beat carries its number. No lighter surface level is a step's ground: a hit is 3.09:1 and 3.32:1 against these two and would be 2.80:1 on `surfaceLevel2` (FR-040) |
| Hit | `winePadActive` fill: a third of the step (Soft), two thirds (Normal), the whole step with a top mark (Accent); the pulse moves towards `roseLight`. The levels differ by how much of the step is filled whatever the mark is; the mark's token is one of the existing ones and is settled with the look of the hits on the first build (T166) |
| Sounding step | An outline in `playhead` |
| Pattern clip | Its track's tint, as every clip; marks in the clip's foreground colour |
| Focus ring, hover | The existing `FocusRing` and `hoverArea` |

`TembraIcon` gains `GridView` (the Pads item and the header's button), fetched with
`tools/fetch-material-symbols.sh grid_view`, and eight drum glyphs (`DrumKick`, `DrumSnare`,
`DrumClap`, `DrumClosedHat`, `DrumOpenHat`, `DrumLowTom`, `DrumHighTom`, `DrumCrash`) drawn by
`tools/make-drum-glyphs.py`. `PointerShapes` gains `resizeHorizontal`.

## 7. Preferences and per-project view state

Nothing is added to DataStore. `ProjectViewState` (`view.json` beside `project.json`) gains:

```json
"pads": { "pattern": "<clip id>", "sound": "kick", "bar": 0, "loop": true, "follow": false }
```

`PadsViewState(pattern: ClipId?, sound: DrumSound = Kick, bar: Int = 0, loop: Boolean = true,
follow: Boolean = false)`; a missing object is the defaults; an unknown clip id is ignored
(`PatternOnShow.resolve` falls through to its next case). The mode is not kept. `PadsViewStore`
(`@SingleIn(AppScope)`) holds the state of the open project and the request Timeline leaves
(`PadsRequest.Clip(id)` or `PadsRequest.Track(id)`). It launches nothing, as the racks' store
does: `PadsViewModel` tells it which project is open and writes its state through
`ProjectSession.saveViewState` half a second after the last change, as Timeline saves its
zoom, and at once when Pads is left; each of the two screens writes a copy of the project's
view state, so neither resets what the other keeps.

## 8. Performance names

| Kind | Enum | Family | Name |
|---|---|---|---|
| Section | `PADS_OPEN` | pads | `pads.open` |
| Section | `PADS_STEP_TOGGLE` | pads | `pads.stepToggle` |
| Section | `PADS_STEP_PAINT` | pads | `pads.stepPaint` |
| Section | `PADS_STEP_FRAME` | pads | `pads.stepFrame` |
| Section | `PADS_FORM_CHANGE` | pads | `pads.formChange` |
| Section | `PADS_KIT_CHANGE` | pads | `pads.kitChange` |
| Section | `TIMELINE_PATTERN_CLIP_DRAW` | timeline | `timeline.patternClipDraw` |
| Section | `ENGINE_PAD_TO_SOUND` | engine | `engine.padToSound` |
| Section | `ENGINE_EDIT_TO_SOUND` | engine | `engine.editToSound` |
| Section | `ENGINE_PATTERN_RENDER` | engine | `engine.patternRender` |
| Counter | `AUDIO_LATE_HITS` | counter | `audio.lateHits` |
| Counter | `AUDIO_INEXACT_PASSAGES` | counter | `audio.inexactPassages` |
| Counter | `AUDIO_DRUM_VOICES` | counter | `audio.drumVoices` |

`PerfFamily` gains `PADS`; the catalogue goes from 64 to 77 lines, `PerfSection` from 47 to 57,
`PerfCounter` from 17 to 20. Anchors, the journey and the files that hold the counts:
[contracts/perf-instrumentation.md](contracts/perf-instrumentation.md).

## 9. State transitions

**The pattern on show** (`PatternOnShow.resolve(project, request, last, playheadBeats)`,
FR-005): a request from Timeline (a clip; or a track, by FR-010's order: under the playhead,
the next after it, the last before it, and `NoPattern` of that track when it has no clip) → the
last on show if its clip exists, or else the pattern clip of the same track that now begins
where it began (the left half of a split, the clip a split's undo brings back) → the clip under
the playhead on the uppermost drum track that has one there → the earliest clip of the
uppermost drum track that has any → none (`NoPattern` of the uppermost drum track, or
`NoDrumTrack`). `last` is the clip's id with the track and the start it had when it was put on
show; the two are kept in memory beside the saved id and never saved. A requested track's
`NoPattern` lasts until a pattern clip is on that track (added there, or brought there by undo
or redo: it is then shown) or Pads is opened again, and when the track itself ceases to exist
the rule is applied again without the request; it is not kept as the last on show. Otherwise
the pattern on show is resolved again only when its clip ceases to exist (a deletion, a split,
an undo, another project).

**Kits**: not loaded → loading (a project with a drum track opens, Pads comes on show with a
project open, or the first drum track is added; 32 calls on the blocking dispatcher) → ready
(`kitsReady`), for the engine's life. While the load runs, `play()` of a project with a drum
track waits for it and no tap or audition is sent; a project without a drum track plays at once
in every state.
A failed load is reported once (`SessionMessage`) and the sound is silent.

**A press on the step field**:

```text
idle ── press on a step ──► pressed ── release in place ──────────► tap: SetHit (Steps) or next level (Level)
                               ├── moves along the row (Steps) ───► painting(add | remove): PaintHit per step reached; release closes the group
                               ├── moves across the rows first, grid form ─► scrolling (not consumed)
                               └── held for the long-press time on a hit, or a secondary click ─► level menu
```

Each pointer has its own state; a paint never leaves its row and never changes the bar on show.

**The repeat**:

```text
no rule ── Pads on show, Loop on, a pattern on show ──► rule sent
rule sent ── stopped or paused: Play (seeks to the clip's start when outside it, FR-055) ──► armed before the clock starts
rule sent ── playing: heads ready ──► armed            (a span that ends first runs straight on)
armed ── the clock reaches the span's end ──► wrap in the block, passes + 1, stays armed
armed ── Pause or Stop ──► rule sent (a pending rule becomes the rule)
armed ── the clip's start, length, offset or period changes, the playhead still in a span ──► pending rule; once its heads are ready it is the rule, no jump
armed ── the pattern on show changes, or the clip no longer holds the playhead ──► pending rule; at the first span end with its heads ready: jump to the clip's start
armed ── Loop off, leaving Pads, no pattern ──► no rule (playback runs straight on, FR-057)
armed ── a wrap within 200 ms after a seek, a new tempo or a new arrangement ──► the wrap is made, the sources that action moved park; not counted
armed ── any other wrap at which a source needed near the span's start has no matching head ──► the wrap is made, it parks, inexact passages + 1
```

While a rule is pending the armed one keeps wrapping, exactly. The rule survives a locked
screen and a backgrounded app, because the engine holds it and only the shell's navigation
clears it (FR-057).
