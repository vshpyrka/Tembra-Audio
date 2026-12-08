# Contract: the document, the edits and the session

How drums are written and read, what every edit does, and what the session sends to the engine
and when. Spec FR-005, FR-007 to FR-028, FR-058 to FR-064, FR-074, SC-009; research R2 to R5,
R13 to R16, R24. Types and fields: [data-model.md](../data-model.md) §1, §2, §4, §7. Paths are
relative to `app/`.

## 1. The document

### 1.1 Wire form

A drum track in `tracks` (everything before `drums` is an audio track's form, with `clips`
empty):

```json
{
  "id": "…", "name": "Drums", "label": "drums", "colorIndex": 2, "gainDb": 0.0,
  "muted": false, "soloed": false, "clips": [], "pan": 0.0, "effects": { … },
  "drums": {
    "kit": "studio",
    "swing": 0,
    "sounds": [ { "gainDb": 0.0, "muted": false, "soloed": false }, … eight … ],
    "patternClips": [
      { "id": "…", "startBeats": 0.0, "lengthBeats": 16.0, "offsetBars": 0, "name": "Pattern 1",
        "pattern": { "bars": 1, "rows": { "kick": ["n.......n"], "snare": ["....n.......n"] } } }
    ]
  }
}
```

The key orders above are the wire orders (009's `project-document.md` rule 8) and are pinned by
`fieldOrderIsTheContractsWireOrder`, which gains `Drums`, `SoundSetting`, `PatternClip` and the
pattern's two keys. The pattern's canonical form is data-model §1.4.

### 1.2 The version rule

| Writer | Document | `formatVersion` written |
|---|---|---|
| This version | No track has `drums` | 1, byte for byte as before |
| This version | Any track has `drums` | 2 |

| Reader | `formatVersion` 1 | `formatVersion` 2 |
|---|---|---|
| A version from before this feature (`CURRENT_VERSION` 1) | Opens | Refused with `DocumentTooNew`; the project is listed as saved by a newer version; it is never opened and never written (FR-063) |
| This version (`CURRENT_VERSION` 2) | Opens through the identity step 1 → 2 | Opens |
| A later version | By its own migrations | By its own migrations |

A project whose last drum track is deleted is written at version 1 again, and an earlier version
opens it. `decode` returns the in-memory document at `CURRENT_VERSION` as it does today; the
number on disk is chosen only by `ProjectDocument.versionOf(project)` in `encode`.

This amends `specs/009-timeline-arranger/contracts/project-document.md` rule 7: the written
version is the lowest that can hold the content, where it said the current one. The amendment
is made in that file with this feature.

### 1.3 Reading

- The raw pass `withClipTempos` and the raw checks are unchanged: they reach `tracks[].clips[]`
  only, which a drum track leaves empty.
- An unknown `kit` string is kept (`KitRef`); nothing is reported.
- A `rows` key that is not a sound's wire name is dropped (`ignoreUnknownKeys` in spirit: a
  later version's ninth sound does not break this one, and is lost on save, as rule 3 says of
  unknown keys); an unknown character in a row is `Malformed`.
- After the typed decode `ProjectValidator` holds data-model §1.8.

### 1.4 Tests that pin the format

`ProjectDocumentCodecTest`: the demo golden and `DemoProjectGoldenFileTest` unchanged; a project
without drums encodes with version 1 and equals its pre-feature text; a project with drums
encodes with version 2, decodes to an equal project and encodes to the same text again; the
golden `specs/014-drum-sequencer/fixtures/drum-project.json` (two drum tracks, six signatures'
worth of hidden hits, an offset, an unknown kit) byte for byte on both platforms; a version 2
text given to a codec built with `CURRENT_VERSION = 1` (the codec takes the number as a
parameter in the test) is `DocumentTooNew`; a version 1 text with a `drums` key (hand-made) is
read with its drums by this version; malformed rows; every validation failure of §1.8.

## 2. The editor

All rules are pure functions of the project and the edit; a rejection changes nothing.

### 2.1 Names and defaults

- A drum track is named "Drums" when no track has that name, otherwise "Drums N" with N one
  more than the highest in use, "Drums" counting as 1 (FR-008). Its label is
  `InstrumentLabel.Drums`, its colour `(last.colorIndex + 1) % 6`.
- A pattern clip is named "Pattern N", N one more than the highest "Pattern N" among all pattern
  clips of the project; a duplicate and both halves of a split keep the name (FR-014).

### 2.2 Placing a new pattern clip (`PatternPlacement.forNew`, FR-015)

1. `start` = the bar line at or before `atBeats`. If a clip of the track covers that bar, the
   first bar line after it that is not covered.
2. `end` = the project's end (the end of its last clip of either kind) rounded up to a bar line,
   when that is at least four bars after `start`; otherwise `start` + four bars.
3. `end` = min(`end`, the start of the next clip on the track). Step 1 guarantees at least one
   free bar, so the clip is never shorter than one. The edit is refused only at the limit of
   256 pattern clips (`PatternClipLimitReached`).

### 2.3 Length, duplicate, split, move

| Edit | Result | Refused when |
|---|---|---|
| `SetPatternClipLength` | The end at the given beat | Less than one bar; not on a bar line; into the next clip (`SpanOccupied`) |
| `DuplicatePatternClip` | A copy with a new id directly after the clip, the same pattern content, `offsetBars` and name; its length is the original's, shortened to the next clip's start | Less than one bar free (`PatternClipTooShort`); 256 clips (`PatternClipLimitReached`) |
| `SplitClip` on a pattern clip | Two clips that meet at the pattern bar line nearest `atBeats` strictly inside the clip; the right half's `offsetBars = (offsetBars + leftBars) mod bars` | `atBeats` outside (`SplitOutsideClip`); no bar line inside (`NoBarLineInside`); 256 clips |
| `MoveClip` on a pattern clip | A new start and track; pattern, length, offset unchanged | The target is not a drum track (`ClipKindMismatch`); the span is taken (`SpanOccupied`) |
| `DeleteClip` on a pattern clip | The clip and its pattern are gone | — |

The UI never sends a value the editor has to correct: `PatternClipSpan.endFor` snaps and clamps
a wanted end before `SetPatternClipLength` is made, and the move's start is snapped to a bar
line by Timeline (FR-021).

### 2.4 Pattern edits

| Edit | Result | Refused when |
|---|---|---|
| `SetHit`, `PaintHit` | The level at the address, or its removal; an edit that would change nothing is accepted and returns the same project instance (no history entry) | `bar ≥ bars` or `step ≥ 20` (`StepOutOfRange`) |
| `SetPattern` | The clip's pattern replaced; `offsetBars` modulo the new `bars` | `bars` not 1, 2 or 4 |
| `SetPatternLength` | FR-027's copy or cut, hidden hits included | `bars` not 1, 2 or 4 (`PatternLengthInvalid`) |

Pure functions whose result travels in `SetPattern`: `PatternFill.every(pattern, sound, n,
grid)` (Normal hits on every `n`-th step of every bar counted from its first, all other hits of
that sound removed, hidden ones included, FR-059), `PatternFill.clear(pattern, sound)`,
`Pattern.cleared()` (FR-060) and `Beat.asPattern()` (FR-058).

### 2.5 The time signature

`SetTimeSignature` changes no pattern, no clip and no offset: steps and bars are counts
(research R4). What changes is derived: the grid, which hits are hidden, the beats a bar and a
period last, and so where a clip's repetitions fall.

### 2.6 Beats (`BeatPresets`)

`Beat(name, signature, bars, rows)`, written as step strings in the pattern's wire alphabet.
4/4: Rock, Pop, Hip-Hop, House, Funk, Reggaeton, Drum and Bass, Ballad; 3/4: Waltz; 6/8: Slow
Six; 2/4: March; 5/4: Five; 7/8: Seven. Tests: each has one or two bars, no step at or beyond
its signature's count, at least one hit; `BeatPresets.forSignature` returns at least eight for
4/4 and at least one for each other signature.

## 3. History

| Edit | Coalesces with the entry before it |
|---|---|
| `PaintHit` | A `PaintHit` on the same clip and sound; the gesture's end calls `closeEditGroup()` (one drag, one step: FR-038) |
| `SetSwing` | A `SetSwing` on the same track (a completed drag is one step: FR-050) |
| `SetSoundGain` | A `SetSoundGain` on the same track and sound (FR-048) |
| Every other new edit | Never |

Undo and redo are the session's (`undo()`, `redo()`); the bar on show, the selected sound, the
mode, Loop and Follow are never in the history (FR-061). When a step undone or redone changes
something that is not on show, Pads names it from `ProjectChange`, as feature 013 does:

| Change | Shown as |
|---|---|
| `PatternChanged` of a clip that is not on show | "Undid a change to Pattern 2" with "Show" |
| `PatternChanged` of the pattern on show, in a bar that is not | The bar on show turns to the first changed bar; no message |
| `DrumSettingChanged` | "Undid: kit", "…: swing", "…: Snare level" (and "Redid…") |
| `ClipsChanged`, `TracksChanged` | "Undid a change on Timeline" |

The exhaustive `when`s over `ProjectEdit` (`ProjectEditor.apply`, `ProjectSession.coalesces`,
`ProjectSession.applyToEngine`, `EffectsEngineSync.apply`), over `ProjectChange`
(`EffectsCopy`, `RackController`, `TimelineViewModel`) and over `EditRejection`
(`TimelineCopy`) gain their branches without an `else`.

## 4. The session

### 4.1 What is sent, and when

| Event | Calls on the engine, in order |
|---|---|
| A project with a drum track opens, or the first drum track is added | The kits, if not loaded: 32 × `loadDrumSound` on the blocking dispatcher; then `kitsReady` |
| `openTransport` and every `restore` (open, undo, redo) | `setDrums(table, withNextArrangement = true)` when the project has drums or had them, then `setArrangement`, then the racks as today |
| An edit that changes which track is at which index (`AddTrack`, `AddDrumTrack`, `MoveTrack`, `DeleteTrack`, the imports that add tracks) | `setDrums(…, withNextArrangement = true)`, then `setArrangement` |
| An edit of a pattern, a pattern clip, a kit, the swing or a sound's setting | `setDrums(table)` alone |
| `SetTimeSignature` | The tempo and the click as today, then `setDrums(table)` (the grid) |
| A track's `SetSoloed`, `SetMuted`, gain, pan, rack | As today; the drum table does not carry them |
| The last drum track is removed | `setDrums(null, withNextArrangement = true)`, then `setArrangement` |

`pushArrangement` sees a drum track as a track without clips. `DrumTableMapper` gives each
track a token that is stable for the track's id within a transport and packs a clip's steps
once per `Pattern` instance. The table's `version` rises by one with every send.

### 4.2 Taps and auditions

`ProjectSession.triggerSound(track, sound, level)` → `triggerDrum(index, sound, level)`: for a
tap on a sound's pad (Normal, FR-046), and, while the transport is stopped, for a hit that was
added or whose level changed (its level; a paint: once, for its first step; FR-041). Nothing is
triggered while a count-in or a take runs.

### 4.3 The repeat

- `setRepeat(clipId)` is called by Pads with the pattern on show while Pads is on show and Loop
  is on, and with `null` otherwise. The session derives the `RepeatRule` from the clip and the
  grid and sends it; it sends it again when an edit, an undo or a signature change alters the
  clip's start, length, offset or period, and `setRepeat(null)` when the clip ceases to exist.
- A change of the pattern on show while a span sounds is sent with `atSpanEnd = true` (FR-055).
- `play()` with a rule and the playhead outside the clip seeks to the clip's start first
  (FR-055); inside the clip it plays from where it is.
- `padsVisible(false)` clears the rule (FR-057); `padsVisible(true)` disarms (FR-004). The rule
  is cleared before a count-in can start: Record is not on Pads, and Timeline has no rule.
- The rule lives in the engine: a locked screen or a backgrounded app changes nothing (FR-057).

### 4.4 Guards

- While `capturing`, every new edit of this feature is refused by the session with the message
  feature 010 uses for clip edits (FR-013), and the ways into the sequencer are disabled in the
  UI.
- `ShellViewModel.leaveGuarded`: no question between two destinations that host the transport;
  the stop-and-leave dialog from Pads to the four others while playing; the take's dialog on
  entering Pads while capturing (FR-004).
- The overload notice of feature 013 covers drums: its text names "drums or effects".

## 5. View state

`PadsViewStore` loads `ProjectViewState.pads` when a project opens and saves through
`ProjectSession.saveViewState` when the pattern on show, the selected sound, the bar on show,
Loop or Follow changes (debounced as zoom is). Timeline writes a request before it calls
`ShellViewModel.openPads()`; Pads consumes it once. None of it is in the document or the
history (FR-064).

## 6. The repository

- `OkioProjectRepository.reidentified` gives pattern clips new ids with the rest.
- The summary's `trackCount` counts drum tracks and `lengthSeconds` comes from
  `Project.lengthBeats` over both kinds of clip (FR-074); the card's overview picture is not
  changed.
- `PadsLoadProject` (debug and measurement builds, id `padsLoad`): feature 013's load project
  with four drum tracks appended, one four-bar pattern each with every step filled, built with
  `ProjectEditor.apply` and saved; seeded by the launch argument `tembra.pads.load` (Android
  extra) or `--tembra-pads-load=1` (iOS).

## 7. Tests

`commonTest` in `:shared:core`: `StepGridTest` (six signatures), `PatternTest`,
`PatternSerializerTest`, `PatternFillTest`, `PatternLengthTest`, `PatternPlacementTest`,
`PatternClipSpanTest`, `PatternClockTest` (the sounding step with swing, across a repetition
and a wrap), `RepeatSpanTest`, `PatternOnShowTest` (every event of FR-005), `BeatPresetsTest`,
`ProjectEditorDrumsTest` (every edit with its undo and redo and every rejection), the codec
tests of §1.4, `ProjectChangeDrumsTest`, `ProjectDerivedDrumsTest`. In `:shared:ui`
(`commonTest`, on `FakeAudioEngine`): `DrumsEngineSyncTest` (the call orders of §4.1, the kit
loading, a failed load), `DrumTableMapperTest`, `ProjectSessionRepeatTest` (§4.3),
`ProjectSessionDrumsTest` (taps, auditions, coalescing, guards). In `:shared:data`: the view
state's round trip, re-identification, the card's length.
