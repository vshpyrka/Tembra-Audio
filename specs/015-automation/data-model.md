# Data Model: Automation (feature 015)

Phase 1 of the plan. Types, fields, rules and state transitions for the document, the engine seam,
the engine's own structures and the UI. Wire forms and call rules are in `contracts/`. Paths are
relative to `app/`. Names that feature 014 defines (`Track.drums`, format version 2, ABI revision
12) are taken from its contracts (research R1).

## 1. Document (`:shared:core`)

### 1.1 Fields added to existing types

| Type | Field | Type | Default | Notes |
|---|---|---|---|---|
| `Track` | `automation` | `TrackAutomation?` | `null` | Appended after `drums`. Never an empty holder: the editor stores `null` when nothing is left |
| `Project` | `masterAutomation` | `MasterAutomation?` | `null` | Appended after `masterEffects`. The same rule |
| `Effect` | `automation` | `EffectAutomation` | `EffectAutomation.None` | Third constructor argument after `settings`; written by `EffectSerializer` only when it holds something |

Nothing else in `Project`, `Track`, `Clip` or the effect settings changes. A clip carries no
automation and no edit of a clip touches a curve (FR-017).

### 1.2 Holders (package `audio.tembra.core.automation`)

| Type | Fields | Rules |
|---|---|---|
| `TrackAutomation` | `volume: AutomationCurve?`, `pan: AutomationCurve?`, `kept: PersistentList<JsonObject>` | At least one of the three holds something |
| `MasterAutomation` | `volume: AutomationCurve?`, `kept: PersistentList<JsonObject>` | The same. A master has no pan, so none can be stored |
| `EffectAutomation` | `curves: PersistentMap<SettingKey, AutomationCurve>`, `kept: PersistentList<JsonObject>` | Every key is one of the effect type's knob settings. `None` is the empty one |

`kept` holds the curve objects whose setting this version does not know, exactly as they were read;
they are written back after the known curves, in the order read (research R5). Nothing reads them:
they are not listed, not counted, play nothing and are never changed by an edit. They leave only
with their owner (a deleted track, a removed effect).

### 1.3 Curve, point, bend

| Type | Fields | Rules |
|---|---|---|
| `AutomationCurve` | `on: Boolean`, `points: PersistentList<AutomationPoint>` | 1 to 4 000 points; places never decrease; at most two points share a place; every value lies in its setting's range |
| `AutomationPoint` | `beats: Beats`, `value: Float`, `bend: Bend? = null` | `beats` is at or after zero. `value` is in the control's own unit (1.5). `bend` shapes the stretch that follows this point; `null` is straight; it means nothing on the last point and is `null` there |
| `Bend` (package `audio.tembra.core.curve`) | `x: Float`, `y: Float` | Both in 0…1. `(0.5, 0.5)` is straight and is never stored: the editor stores `null` for it |

`AutomationCurve.valueAt(beats, scale): Float` is the definition of research R4 (contract
`automation-sound-and-timing.md` §1). `AutomationCurve.valueBefore(beats, scale)` is the value just
before a place, which differs from `valueAt` only at a sudden change.

A setting has at most one curve (FR-001): the holders have one place for each. A curve never holds
zero points: removing the last point removes the curve (FR-025). There is no trim and no offset: a
curve holds values, never differences (FR-043).

### 1.4 Addresses

| Type | Form | Meaning |
|---|---|---|
| `AutomationTarget` (sealed) | `TrackVolume(track: TrackId)` | A track's fader |
| | `TrackPan(track: TrackId)` | A track's pan |
| | `MasterVolume` | The master volume |
| | `EffectKnob(rack: RackTarget, effect: EffectId, key: SettingKey)` | One knob setting of one effect of a track's or the master's rack |
| `SettingKey` | `name: String`, `band: Int? = null` | `name` is 013's `EffectSetting.id` (`"drive"`, `"frequency"`); `band` 0…3 for an equaliser's settings, `null` otherwise |

`AutomationTarget.owner: RackTarget` is the track or the master a setting belongs to: the row its
lane opens on. `Project.automation(target)`, `Project.scale(target)` and `Project.plain(target)`
answer `null` for an address that does not resolve (an unknown track or effect, a key the effect's
type does not have).

### 1.5 The automatable settings and their scales (FR-002)

`SettingScale` (interface, `core.automation`): `range`, `default`, `law: TravelLaw`,
`travelOf(value)`, `valueAt(travel)`, `step(value, steps)`, `page(value, pages)`, `format(value)`,
`words(value)`, `shownAs(value): Int`, `settlesOnDefault`, `centred`. `TravelLaw` is `Linear`,
`Logarithmic`, `RatioCubic` or `Fader`. `shownAs` is the same number for two values exactly when
`format` writes them alike (the value counted in the readout's last figure): a readout drawn at
every frame compares it before it writes its words again (FR-040; added with Phase 3's review,
2026-12-23).

| Setting | Scale | Unit of a point's value | Range | Default | Step / page | Settles |
|---|---|---|---|---|---|---|
| Track volume | `VolumeScale` (`Fader`: 012's `FaderTaper`) | dB; `-Infinity` is silence | −∞…+6 | 0 | 0.5 / 6 dB | yes |
| Track pan | `PanScale` (`Linear`) | pan, −100 left to 100 right | −100…100 | 0 | 1 / 10 | yes |
| Master volume | `MasterVolumeScale` (`Linear`) | percent | 0…100 | 80 | 1 / 10 | no |
| Distortion: drive, tone, mix, output | `EffectSettingScale` over 013's `EffectSetting` | the setting's own | 013's | 013's | 013's | no |
| Equaliser, each of four bands: frequency, gain, width | the same | the same | 013's | 013's | 013's | gain only |
| Compressor: threshold, ratio, attack, release, knee, make-up | the same | the same | 013's | 013's | 013's | no |
| Reverb: decay, pre-delay, damping, mix | the same | the same | 013's | 013's | 013's | no |
| Delay: free time (`timeMs`), feedback, damping, mix | the same | the same | 013's | 013's | 013's | no |

`centred` is true for the two settings that swing to both sides of their default, the track's pan
and an equaliser band's gain, and false for every other, the volume included: a lane tints a
centred setting between its curve and the default's line and every other down to the lane's foot
(FR-014).

The largest number of curves a project can hold is 64 × (2 + 8 × 12) + 1 + 8 × 12 = 6 369: every
track with volume, pan and eight equalisers, and the master.

Not automatable, so no address can name them (FR-003): any switch or choice (a distortion's
character, a band's on, type and slope, a delay's sync, note and ping-pong), the rack and effect
switches, mute and solo, a drum track's kit, swing and sound levels, tempo, signature, metronome,
anything of a clip.

`EffectSetting.usedBy(settings: EffectSettings): Boolean` (added to 013's type) is false for a
band's gain while the band's type is a cut and for a delay's free time while "Sync" is on; a curve
on a setting its effect is not using plays nothing and is drawn grey (FR-050).

The plain value of a setting, where it rounds: a track's pan and the master volume are whole
numbers in the document, so a value taken from a curve (a switch going off, a cleared curve) is
rounded to the nearest whole number; a track's gain and an effect's settings keep the number.

### 1.6 Format version (research R5; contract `document-and-session.md`)

`ProjectDocument.CURRENT_VERSION = 3`. `ProjectDocument.versionOf(project)`:

| Content | Written |
|---|---|
| Any holder of 1.2 holds a curve or a kept object | 3 |
| Else, a track has `drums` | 2 |
| Else | 1 |

Reading: 1 → 2 → 3 through identity steps; a higher number is `DocumentTooNew`. A project that
never gains a curve is written byte for byte as before this feature.

### 1.7 Limits, validation, rejections

| Rule | Where it is held | Result |
|---|---|---|
| 4 000 points in a curve (FR-020) | `AddAutomationPoint`, `RecordAutomation` | `EditRejection.AutomationPointLimit`. The recorder never sends such a pass: it thins a setting's stretches further until the curve fits, and leaves the setting unwritten, with the limit's message, when the points outside the written stretches already fill the curve |
| The setting resolves | every automation edit | `EditRejection.UnknownAutomationSetting` (an unknown track or effect is reported as today: `UnknownTrack`, `UnknownEffect`) |
| A curve exists | `SetAutomationOn`, `ClearAutomation`, moves, removals, bends | `EditRejection.NoAutomation` |
| Order of places, at most two at one place, values in range, bend in 0…1 | `MoveAutomationPoints`, `SetAutomationBend`, `RecordAutomation` | `EditRejection.AutomationOutOfRange` |
| A range of points lies in the curve | moves, removals, bends | `EditRejection.AutomationOutOfRange` |

A document that breaks a rule of 1.3 is read forgivingly where the meaning is clear, as an effect's
settings are (`clamped()`): a value outside its range is held to the range, a bend outside 0…1 is
held to it, a third point at one place and a point that would go back in place are dropped, a curve
without points is no curve, points beyond 4 000 are dropped from the end. A curve object of a known
setting that cannot be read at all is `Malformed`.

The UI never offers what the editor refuses (a place is held by `PointPlacement` before the edit is
made); the rejections guard the pure function.

### 1.8 Edits (`audio.tembra.core.project`, one data class per file)

| Edit | Fields | Result |
|---|---|---|
| `AddAutomationPoint` | `target`, `beats: Beats` | A point at `beats` with the line's value there, the stretch it lands on split by `Bend.split` so both parts keep their shape. Without a curve: a curve that is on, with one point at the setting's stored value |
| `MoveAutomationPoints` | `target`, `first: Int`, `points: PersistentList<AutomationPoint>` | The points from `first` on are replaced by as many given ones |
| `RemoveAutomationPoints` | `target`, `first: Int`, `count: Int`, `at: Beats` | The points are removed and the point before them loses its bend. If none is left the curve is removed and, if it was on, the setting's stored value becomes the curve's value at `at` |
| `SetAutomationBend` | `target`, `index: Int`, `bend: Bend?` | The bend of the stretch after point `index` |
| `SetAutomationOn` | `target`, `on: Boolean`, `at: Beats` | The switch. Going off, the stored value becomes the curve's value at `at` |
| `ClearAutomation` | `target`, `at: Beats` | The curve is removed; if it was on, the stored value becomes its value at `at` |
| `RecordAutomation` | `writes: PersistentList<AutomationWrite>` | Each write is spliced in, in order (`AutomationSplice`); the curve is on afterwards |

`AutomationWrite(target, from: Beats, to: Beats, points: PersistentList<AutomationPoint>)`: the
points lie from `from` to `to` in order, the first at `from`. `AutomationSplice.apply(curve, plain,
write, scale)`, pure and shared by the editor and the recorder:

1. Keep the old points before `from`. If the old curve's value just before `from` (or `plain`, the
   stored value, for a setting without a curve) differs from the first written value, keep it as a
   point at `from`: a sudden change to the written value.
2. Then the written points.
3. Then the old points after `to`. The old stretch that `to` cuts keeps its shape: the last written
   point takes the bend of the cut's right part.

Existing edits that hand a setting over (FR-041):

| Edit | Change |
|---|---|
| `SetGain`, `SetPan`, `SetMasterVolume` | When the setting's curve is on, it is switched off in the same result |
| `AdjustEffect`, `SetEffectSettings` | A new field `moved: PersistentSet<SettingKey> = persistentSetOf()`, the settings the hand changed (contract `document-and-session.md` §5, rule 7); each one's curve, when on, is switched off in the same result |

No other existing edit touches a curve. `DeleteTrack`, `RemoveEffect` and their undo carry the
curves with what they remove; `MoveEffect`, `SetEffectOn`, `SetRackOn`, `SetMuted`, `SetSoloed`
leave them as they are (FR-061, FR-050).

### 1.9 `ProjectChange`

Added: `AutomationChanged(target: AutomationTarget, what: AutomationChange)`, with
`AutomationChange` one of `Points`, `Switched(on: Boolean)`, `Cleared`. `between` reports it before
a rack's changes, in this order: the tracks' holders in the later document's order (volume, pan,
then each effect's curves in rack order), then the master's. A curve that is gone with its track or
its effect is not reported: the track's or the effect's own change is.

| Before → after | `what` |
|---|---|
| A curve where none was, or other points (a pass too) | `Points` |
| Only `on` differs | `Switched(on)` |
| No curve where one was | `Cleared` |

`between` serves undo and redo, where every kind is worded alike ("Volume automation, Track 1",
FR-030). A pass and a hand-over are announced by the session's notice (4.3), which knows the edit
that made the step.

## 2. Engine seam (`:shared:engine`, package `audio.tembra.engine`)

| Type | Form | Notes |
|---|---|---|
| `AutomationAudio` (interface, joined into `AudioEngine`) | `setAutomation(curve: EngineCurve)`, `setAutomationTable(curves: List<EngineCurve>, withNextArrangement: Boolean)`, `readAutomation(into: AutomationSnapshot)` | Any thread but the callback; no call blocks on the callback |
| `EngineCurve` | `target: Int` (0…63, 64 the master), `kind: EngineCurveKind`, `effect: Int`, `param: Int`, `law: TravelLaw`, `low: Float`, `high: Float`, `points: EnginePoints` | `effect` and `param` are 0 unless the kind is `Effect`. No points removes the curve (`setAutomation` only) |
| `EngineCurveKind` | `Volume`, `Pan`, `Effect` | The master's volume is `Volume` on target 64 |
| `EnginePoints` | `count: Int`, `beats: DoubleArray`, `values: FloatArray`, `travels: FloatArray`, `bendX: FloatArray`, `bendY: FloatArray` | Built by the mapper, never changed afterwards; `equals` is identity |
| `AutomationSnapshot` | `published: Int`, `applied: Int`, `curves: Int` | Filled by `readAutomation`; one instance reused |
| `AudioHealth` | + `automationLate: Int`, `automationCurvesMax: Int` | Appended after 014's three fields |

A point's `values` entry is in the unit of the setter the curve replaces, so that a curve at rest
writes exactly what the setter would: a linear gain for a track's volume (`GainDb.toLinear()`),
−1…1 for pan (`Pan.toLinear()`), 0…1 for the master (`percent / 100`), the setting's own unit for
an effect. `low` and `high` are in the same unit, except for the `Fader` law, which needs none.

`FakeAudioEngine` records `setAutomation(target, kind, effect, param, points)` and
`setAutomationTable(count, withNextArrangement)` as it records every call, keeps the table so a
test can ask what plays, and serves a scripted `AutomationSnapshot`.

## 3. Engine (C++, `engine/src/automation/`)

| Structure | Holds | Thread |
|---|---|---|
| `AutomationCurve` (heap, immutable) | The header (kind, law, range) and its points (24 bytes each: `double beats`, `float value`, `float travel`, `float bend_x`, `float bend_y`) | Built and freed by the host; read by the callback through the table |
| `AutomationTable` (by value, about 102 KB) | `count`, `serial` (the arrangement it belongs to), up to 6 400 entries of 16 bytes (`target`, `kind`, `effect`, `param`, pointer), sorted by target then kind then effect; the first entry and the count of each of the 65 targets | Host writes into a `TripleBuffer`; the callback reads its own copy |
| `AutomationHost` | The host's map from (target, kind, effect, param) to the live curve object; the retire list (objects freed two rendered blocks after the table without them was published); the host mutex | Host only |
| `CurveCursor` (one per table entry, callback-owned, 16 bytes) | The index of the stretch the playhead is in, and the last value written | Callback |
| `Correction` (two per strip follower) | `value`, `step`, `left`: an offset that falls to zero in a straight line over 10 ms | Callback |
| `StripAutomation` (one per strip, and the master) | The entries of its volume and pan curves, their corrections, whether either moves in this segment | Callback |
| `EffectFeed` (one per effect instance) | For each of the 24 parameters: the entry feeding it or none, and whether its smoother still has a way to the curve (the offset itself is the smoother's, `SettingSmoother::follow`) | Callback |
| `TravelLaws` | `valueAt(law, travel, low, high)`; the fader's knots | Pure functions |
| `CurveEval` | `valueAt(curve, cursor, beats)`, `movesIn(curve, cursor, from, to)`, `nextJump(curve, cursor, from, to)` | Pure functions, callback-safe |

The contract `engine-c-abi-v13.md` gives the C structs with their sizes and the renderer's rules.

## 4. Session and UI state (`:shared:ui`)

### 4.1 View state (`ui.automation.AutomationViewStore`, per project, never saved)

| Field | Type | Meaning |
|---|---|---|
| `lanes` | `PersistentList<RackTarget>` | The rows whose lane is open, in the order they were opened |
| `shown` | `PersistentMap<RackTarget, AutomationTarget>` | The setting each row's lane shows, and showed last while the project is open (FR-062) |
| `selection` | `PointSelection?` | `target`, `first`, `count`: a run of points of one lane |
| `cursor` | `PointCursor?` | `target`, `index`: the point the keys are on |
| `armed` | `PersistentSet<AutomationTarget>` | The settings "Record moves" is on for |
| `request` | `ShowRequest?` | `target`, an optional stretch (`from`, `to`) to bring into view; cleared by Timeline when it has acted on it |

Rules held by the store: one lane at a time where the window is narrower than 600 dp or shorter
than 480 dp (the lane opened last stays); a selection, a cursor and an armed setting whose target
stops resolving are dropped; closing a lane drops its selection and cursor and leaves its setting
armed (FR-031); a project that is opened starts empty.

### 4.2 What a screen is given

| Type | Fields |
|---|---|
| `LaneUi` | `owner: RackTarget`, `target`, `title` ("Volume", "Band 3 · Frequency"), `ownerName`, `curve: AutomationCurve?`, `scale: SettingScale`, `plain: Float`, `on`, `armed`, `unused` (FR-050), `selection: PointSelection?`, `cursor: Int?`, `value: Float` (at the polled position), `locked` (a take or a count-in runs), `colorIndex` |
| `LaneListUi` | The entries of FR-012: `LaneEntryUi(target, label, mark)` for volume and pan, "Automated" entries, `LaneEffectUi(effect, label, entries)` in rack order |
| `AutomationMark` | `None`, `On`, `Off` |
| `ControlAutomationUi` | `target`, `mark`, `armed`, `hasCurve`, `on`: what a control needs for its mark and its menu |
| `PointReadout` | `value: String`, `place: String` ("9.1", "9.1.3" between beats) |

`TimelineUiState` gains `masterLane: LaneUi?` (present only while the master's lane is open,
FR-006), and `TrackUi` gains `automationCount: Int` (its curves, FR-007) and `lane: LaneUi?`.
`StripUi` (volume and pan), `MasterUi` and `EffectUi` (one per knob setting) gain a
`ControlAutomationUi`.

### 4.3 Session

| Type | Fields | Notes |
|---|---|---|
| `AutomationNotice` (sealed) | `HandedOver(targets: ImmutableList<AutomationTarget>, step: Int)`, `Recorded(targets, from: Beats, to: Beats, step: Int)`, `Cleared(target, step: Int)`, `CurveFull(target, serial: Int)` | `SessionState.automationNotice`, state that the screen in front shows and acknowledges, as `effectsOverloaded` is. `step` is `SessionState.historyStep` at the time, which tells two notices of the same settings apart; `serial` does that for two full curves' notices, which leave no step |
| `Stretch` (recorder, private) | `target`, `from: Beats`, the samples (`beats`, `travel`) in two growing arrays, `gripped: Boolean` | One per written setting while it is held |
| `WorkingCurve` (recorder) | `of(document, target, writes): AutomationCurve?` | The document's curve with this pass's finished stretches spliced in; what the engine and the lane follow until the pass ends. The recorder keeps the ones it made for a document and a number of finished stretches, so a move fits nothing in again |
| `LiveValue` | `fun interface { fun read(frameNanos: Long): Float }` | From `AutomationTelemetry.valueOf(target)`; `null` for a setting that follows no curve |
| `LiveSettings` | `fun interface { fun read(frameNanos: Long, into: FloatArray) }` | An effect's values in ABI order with the followed ones laid over the stored |

## 5. Layout rules (research R21; contract `automation-ui.md`)

| Layout | Closed row | Row with an open lane | Where the lane's controls are |
|---|---|---|---|
| Expanded (≥ 840 dp wide, ≥ 480 dp tall) | 96 dp | 272 dp | In the header column under the track's header: name and value 44, controls 44, point bar 88 (two rows) |
| Narrower, ≥ 480 dp tall | 56 + 88 dp | 56 + 48 + 168 dp | A strip of 48 dp between the track's strip and the lane; the point bar takes the controls' place while points are selected |
| Shorter than 480 dp | as today | 48 + 112 dp | The same strip in place of the track's, led by the track's colour and name |

The Master row exists only while its lane is open and is laid out as a track's row with an open
lane; its header shows "Master". A lane is as wide as the track's lane and scrolls and zooms with
it. Extremes of the travel lie 12 dp inside the lane's top and bottom (FR-013). The lane's height
does not grow with the font (FR-053).

`RowGeometry(rows: List<RowKind>, layout)` answers `top(index)`, `height(index)`, `rowAt(y)` and
`total`; `RowKind` is `Track`, `TrackWithLane`, `MasterLane`.

## 6. Tokens and icons

| Token (`TembraSpacing`) | Value |
|---|---|
| `automationLane`, `automationLaneShort` | 168 dp, 112 dp |
| `automationLaneStrip` | 48 dp |
| `automationLaneInset` | 12 dp |
| `automationPoint` (a point at rest), `automationReach` (how near a touch counts), `automationNodeGap` | 8 dp, 22 dp, 12 dp |
| `automationBendMin` (the shortest stretch that shows a bend handle) | 44 dp |

No colour is added: the curve and its tint use the track's colour as 013's plots do, grey is
`onSurfaceVariant`, the armed ring and a growing curve use the record colour. Glyphs for the lane's
header and the point bar come from the app's set where it has them; a missing one is fetched with
`tools/fetch-material-symbols.sh` and added as a `TembraIcon` value (the list is in
`automation-ui.md`).

## 7. Preferences and per-project view state

None. Nothing of this feature is written to `view.json` or to the preferences (FR-062).

## 8. Performance names (contract `perf-instrumentation.md`)

| Kind | Names |
|---|---|
| Sections, family `automation` (new) | `automation.laneOpen`, `automation.pointAdd`, `automation.pointDrag`, `automation.laneFrame`, `automation.writeFrame`, `automation.passEnd`, `automation.editToSound` |
| Section, family `engine` | `engine.automationRender` |
| Counters | `audio.automationLate`, `audio.automationCurvesMax` |
| Journey and phase | `automation`, `automation-load` |

`PerfSection` 57 → 65, `PerfCounter` 20 → 22, `perf-catalogue.txt` 77 → 87 lines, on 014's figures.

## 9. State transitions

**A setting's automation**

| From | Event | To |
|---|---|---|
| No curve | First point added; a pass writes it | On |
| On | The switch; a change by hand (FR-041) | Off, the stored value set |
| Off | The switch; "Turn on" of a notice; a pass writes it | On |
| On or off | "Clear automation"; the last point removed; the track or the effect removed | No curve |
| Any | Undo, redo | The state of that step |

**A lane**: closed → open on a setting (the track menu, a control's menu, "Master automation", "U",
a notice's "Show") → another setting of the same row (the list) → closed (Close, the menu entry,
"U", Escape with nothing selected, the row removed, a second lane opened in a small window).

**"Record moves" for one setting**

| From | Event | To |
|---|---|---|
| Idle | "Record moves" (not during a take or a count-in) | Armed |
| Armed | The control is gripped while the project plays | Writing: the curve leaves the engine, a stretch begins |
| Writing | A move | Writing: the value goes to the engine and into the stretch |
| Writing | The playhead jumps | Writing: the stretch ends where playback left, a new one begins |
| Writing | Release (keys: 500 ms after the last step) | Armed: the stretch is thinned, the working curve is published |
| Armed or writing | Playback pauses, stops or ends | Idle: one `RecordAutomation`, the notice. Without a stretch: armed stays |
| Armed | "Record moves" again; a count-in starts; the setting is removed; the project is closed | Idle, nothing written |

**A point**: unselected → selected (tap, long press, a marked stretch, "Select all", the keys) →
moving (drag, steps, the point bar) → selected → unselected (a tap elsewhere, Escape) or removed
(Delete, a double tap on it, the bar).
