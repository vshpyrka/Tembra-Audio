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
worth of hidden hits, an offset, an unknown kit) byte for byte: the file itself in the JVM lane
(`DrumProjectGoldenFileTest` in `androidHostTest`, as `DemoProjectGoldenFileTest` reads its
file) and the same text as a constant in `commonTest` (`DrumProjectGolden`) on both platforms;
a version 2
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

1. `start` = the project's bar line at or before `atBeats`, when the whole bar from it is free
   on the track; otherwise the first bar line after it from which a whole bar is free. (A clip
   that a signature change left between bar lines can cover part of a bar: FR-028.)
2. `end` = the project's end (the end of its last clip of either kind) rounded up to a bar line,
   when that is at least four bars after `start`; otherwise `start` + four bars.
3. `end` = min(`end`, the start of the next clip on the track). Step 1 guarantees at least one
   free bar, so the clip is never shorter than one. The edit is refused only at the limit of
   256 pattern clips (`PatternClipLimitReached`).

### 2.3 Length, duplicate, split, move

| Edit | Result | Refused when |
|---|---|---|
| `SetPatternClipLength` | The end at the given beat | Less than one bar (`PatternClipTooShort`); not a whole number of bars from the clip's start (`PatternClipOffBarLine`; the clip's own bar lines, which are the project's for every clip that starts on one); into the next clip (`SpanOccupied`) |
| `DuplicatePatternClip` | A copy with a new id directly after the clip, the same pattern content, `offsetBars` and name; its length is the original's, shortened to the next clip's start | Less than one bar free (`PatternClipTooShort`); 256 clips (`PatternClipLimitReached`) |
| `SplitClip` on a pattern clip | Two clips that meet at the clip's bar line (whole bars from its start) nearest `atBeats` strictly inside the clip; the right half's `offsetBars = (offsetBars + leftBars) mod bars` | `atBeats` outside (`SplitOutsideClip`); no bar line inside (`NoBarLineInside`); 256 clips |
| `MoveClip` on a pattern clip | A new start and track; pattern, length, offset unchanged | The target is not a drum track (`ClipKindMismatch`); the span is taken (`SpanOccupied`) |
| `DeleteClip` on a pattern clip | The clip and its pattern are gone | — |

The UI never sends a value the editor has to correct: `PatternClipSpan.endFor` snaps a wanted
end to the clip's bar lines and clamps it before `SetPatternClipLength` is made;
`PatternClipSpan.nextEnd` and `previousEnd` give "]", "[" and the placement buttons the next and
the previous such line (one bar away, except from an end that a signature change left between
two); and the move's start is snapped to a bar line of the project by Timeline (FR-021), after
which the clip's bar lines are the project's again.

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
| `PaintHit` | A `PaintHit` on the same clip, whatever its sound. The step field calls `closeEditGroup()` when the last pointer that painted lifts or is taken away by the system, and sends a tap made by another pointer while a paint is under way as a `PaintHit` too: one drag is one step, and paints under way together are one step together (FR-038). Any other edit, an undo or a redo between two `PaintHit`s ends the group by the rule itself (the entry before the next `PaintHit` is then not a `PaintHit`), so it is a step of its own and the paint that goes on begins a new one |
| `SetSwing` | A `SetSwing` on the same track (a completed drag is one step: FR-050) |
| `SetSoundGain` | A `SetSoundGain` on the same track and sound (FR-048) |
| Every other new edit | Never |

An applied edit whose result is the project instance it was given (§2.4: a `SetHit` or a
`PaintHit` that changes nothing) is not an entry: `ProjectSession.edit` returns before the
history, the save and the engine. This is new in the session, which pushed every applied edit
until this feature (`ProjectSession.edit`), and it holds for every edit, old and new.

Undo and redo are the session's (`undo()`, `redo()`); the bar on show, the selected sound, the
mode, Loop and Follow are never in the history (FR-061). When a step undone or redone changes
something that is not on show, Pads names it from `ProjectChange`, as feature 013 does:

| Change | Shown as |
|---|---|
| `PatternChanged` of a clip that is not on show | "Undid a change to Pattern 2" with "Show" |
| `PatternChanged` of the pattern on show, in a bar that is not | The bar on show turns to the first changed bar; no message |
| `DrumSettingChanged` | "Undid: kit", "…: swing", "…: Snare level" (and "Redid…") |
| `ClipsChanged`, `TracksChanged` | "Undid a change on Timeline", also when the step removes the pattern on show or its track: the pattern on show is then resolved again (FR-005) and the message says why it changed |

The exhaustive `when`s over `ProjectEdit` (`ProjectEditor.apply`, `ProjectSession.coalesces`,
`ProjectSession.applyToEngine`, `EffectsEngineSync.apply`), over `ProjectChange`
(`EffectsCopy`, `RackController`, `TimelineViewModel`) and over `EditRejection`
(`TimelineCopy`) gain their branches without an `else`.

## 4. The session

### 4.1 What is sent, and when

| Event | Calls on the engine, in order |
|---|---|
| A project with a drum track opens, `padsVisible(true)` with a project open, or the first drum track is added, whichever comes first | The kits, if not loaded: 32 × `loadDrumSound` on the blocking dispatcher; then `kitsReady`. The load's duration is logged (FR-049: within 1 s on the reference devices). While it runs, `play()` of a project with a drum track waits for it to end; a project without a drum track plays at once, loaded or not |
| `openTransport` and every `restore` (open, undo, redo) | `setDrums(table, withNextArrangement = true)` when the project has drums or had them, then `setArrangement`, then the racks as today |
| An edit that changes which track is at which index (`AddTrack`, `AddDrumTrack`, `MoveTrack`, `DeleteTrack`, the imports that add tracks) | `setDrums(…, withNextArrangement = true)`, then `setArrangement` |
| An edit of a pattern, a pattern clip, a kit, the swing or a sound's setting | `setDrums(table)` alone |
| `SetTimeSignature` | The tempo and the click as today, then `setDrums(table)` (the grid) |
| A track's `SetSoloed`, `SetMuted`, gain, pan, rack | As today; the drum table does not carry them |
| The last drum track is removed | `setDrums(null, withNextArrangement = true)`, then `setArrangement` |
| `SplitClip`, `MoveClip`, `DeleteClip` | By the clip's kind: of a pattern clip `setDrums(table)` alone, of an audio clip `setArrangement` as today |
| The transport is closed (another screen holds the engine) | Nothing: a closed transport holds no table. The one that opens next gets the table paired, with new tokens |
| The kits' load ended with sounds missing | `SessionMessage.DrumSoundsFailed(count)` once; `kitsReady` turns true all the same, and the missing sounds are silent |

`pushArrangement` sees a drum track as a track without clips. `DrumTableMapper` gives each
track a token that is stable for the track's id within a transport and packs a clip's steps
once per `Pattern` instance. The table's `version` rises by one with every send.

### 4.2 Taps and auditions

`ProjectSession.triggerSound(track, sound, level)` → `triggerDrum(index, sound, level)`: for a
tap on a sound's pad (Normal, FR-046). `ProjectSession.auditionHit(track, sound, level)` is the
same call made only while the transport is stopped: for a hit that was
added or whose level changed (its level; a paint: once, for the first step it adds, and each
of two paints under way together once; a tap made during a paint as any tap, although it is
recorded as a `PaintHit`; FR-041). Nothing is
triggered while a count-in or a take runs, and nothing while `kitsReady` is false: a pad touched
before the kits are loaded is silent and asks nothing of the engine (FR-049).

### 4.3 The repeat

- `setRepeat(clipId)` is called by Pads with the pattern on show while Pads is on show and Loop
  is on, and with `null` otherwise. The session derives the `RepeatRule` from the clip and the
  grid and sends it; it sends it again when an edit, an undo or a signature change alters the
  clip's start, length, offset or period, and `setRepeat(null)` when the clip ceases to exist.
- A change of the pattern on show while a span sounds is sent with `atSpanEnd = true` (FR-055).
  Every other re-send (the same clip with another start, length, offset or period) goes without
  it. The session never waits and never reads the clock for either: while a rule is armed the
  engine holds the new one as pending and keeps the armed one wrapping until the new one's
  heads are ready (ABI rule 16), so a change close to a span's end may take effect one
  repetition later and costs no passage (FR-057). The engine also decides the two cases the
  session cannot see: a re-send that replaces a rule still waiting for a span end waits for it
  too, and a rule whose clip no longer holds the playhead (the clip shortened or moved from
  under it) takes over by the jump to the clip's start.
- Pause and Stop keep the rule: the engine disarms it and `play()` arms it again before the
  clock starts.
- `play()` with a rule and the playhead outside the clip seeks to the clip's start first
  (FR-055); inside the clip it plays from where it is.
- `padsVisible(false)` clears the rule (FR-057); `padsVisible(true)` disarms (FR-004). The rule
  is cleared before a count-in can start: Record is not on Pads, and Timeline has no rule.
- The rule lives in the engine, and `padsVisible` is called by the shell's navigation alone,
  never by `AppLifecycleObserver`: a locked screen or a backgrounded app changes nothing
  (FR-057).

### 4.4 Guards

- While `capturing`, every new edit of this feature (every `DrumEdit`) is not made:
  `ProjectSession.edit` returns before the editor, the history, the save and the engine, and
  shows nothing, as feature 010 does for the clip edits it makes unavailable during a take
  (they are disabled where they are offered, and no message names them; FR-013). The ways into
  the sequencer are disabled in the UI, so the session's rule is the second line of defence
  for a caller that slipped through.
- `ShellViewModel.leaveGuarded`: no question between two destinations that host the transport;
  the stop-and-leave dialog from Pads to the four others while playing; the take's dialog on
  entering Pads while capturing (FR-004).
- The overload notice of feature 013 covers drums. The condition in
  `ProjectSession.audioHealthRead` that skips a project without a sounding effect lets a project
  with a drum track through as well (`Project.hasDrums`), so drums alone can raise it. For such
  a project `EffectsCopy.overload` reads "This device can't keep up with all the drums and
  effects. Mute a track or turn some effects off to stop the crackling."; a project without
  drums keeps feature 013's sentence. `EffectsCopy.overload` is a constant today, read by
  `TimelineViewModel` and by six assertions of feature 013's tests; it becomes
  `overload(hasDrums)`, and those callers pass the project's `hasDrums`. Pads shows the notice
  as Timeline does (`PadsMessage.Overloaded`, then `session.overloadNoticeShown()`), once per
  project.
- A refused edit made on Pads ("Add pattern" or "Duplicate" with no bar free or at 256 pattern
  clips, FR-014, FR-023) is shown there as `PadsMessage.Refused` with the sentence Timeline
  uses for the same `EditRejection` (`TimelineCopy`).

## 5. View state

`PadsViewStore` loads `ProjectViewState.pads` when a project opens and saves through
`ProjectSession.saveViewState` when the pattern on show, the selected sound, the bar on show,
Loop or Follow changes (debounced as zoom is). Timeline writes a request before it calls
`ShellViewModel.openPads()`; Pads consumes it once. A request for a track without a pattern
clip resolves to that track's `NoPattern` (FR-005) and is not saved as the last on show. In the
other direction `PadsViewModel` leaves a `Selection` in `PadsViewStore.timelineSelection` after
its own "Add drum track" (`TrackSelected` of the new track), "Add pattern" and "Duplicate"
(`ClipSelected` of the new clip), and `TimelineViewModel` takes it once; after the same edits
made on Timeline it sets its selection itself (FR-008, FR-023, FR-024). None of it is in the
document or the history (FR-064).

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
loading from each of its three starts and once only, a failed load), `DrumTableMapperTest`,
`ProjectSessionRepeatTest` (§4.3: the rule and its re-sends, `atSpanEnd` for another pattern
alone, the seek before Play, and that `flushSave()`, the call the app's lifecycle makes on
`ON_STOP`, leaves the rule alone), `ProjectSessionDrumsTest` (taps, auditions, nothing sent
before `kitsReady`, coalescing with two paints under way and a tap between, guards, the
overload notice raised by a project whose only load is drums). In `:shared:data`: the view
state's round trip, re-identification, the card's length.
